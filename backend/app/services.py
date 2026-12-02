"""Core domain services: RBAC profiles, exclusive device binding, and idempotent FCM delivery."""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Any

from .providers import AuthProvider, PushProvider, StoreProvider, VerifiedIdentity
from .validators import (
    ALLOWED_ROLES,
    AuthorizationError,
    NotificationDraft,
    ValidationError,
    validate_device_registration,
    validate_notification_draft,
    validate_notification_id,
    validate_profile_update,
)


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


class ProfileService:
    """Enforces strict UID isolation and least-privilege access to user profiles."""

    def __init__(self, auth: AuthProvider, store: StoreProvider):
        self._auth = auth
        self._store = store

    def get_profile(self, identity: VerifiedIdentity, target_uid: str) -> dict[str, Any]:
        if identity.uid != target_uid and not identity.is_admin:
            raise AuthorizationError(
                "Access denied: normal users can only read their own profile.",
                code="CROSS_PROFILE_ACCESS_DENIED",
                status_code=403,
            )

        profile = self._store.get_user(target_uid)
        if profile is None:
            if identity.uid == target_uid:
                now = utc_now_iso()
                profile = self._store.upsert_user(
                    target_uid,
                    {
                        "uid": target_uid,
                        "email": identity.email or "",
                        "displayName": (identity.email or "Usuario ESCOM").split("@")[0],
                        "phone": "",
                        "academicGroup": "7CV4",
                        "role": identity.role,
                        "status": "active",
                        "themePreference": "IPN_GUINDA",
                        "darkModePreference": "SYSTEM",
                        "createdAt": now,
                        "updatedAt": now,
                    },
                )
            else:
                raise ValidationError("User profile not found.", code="NOT_FOUND", status_code=404)

        # Admin receives only minimal fields needed for administrative functions
        if identity.is_admin and identity.uid != target_uid:
            return {
                "uid": profile.get("uid", target_uid),
                "displayName": profile.get("displayName", ""),
                "email": profile.get("email", ""),
                "role": profile.get("role", "user"),
                "status": profile.get("status", "active"),
                "academicGroup": profile.get("academicGroup", ""),
            }
        return profile

    def update_own_profile(
        self,
        identity: VerifiedIdentity,
        target_uid: str,
        payload: dict[str, Any],
    ) -> dict[str, Any]:
        if identity.uid != target_uid:
            raise AuthorizationError(
                "Access denied: you cannot modify another user's profile.",
                code="CROSS_PROFILE_WRITE_DENIED",
                status_code=403,
            )

        sanitized = validate_profile_update(payload)
        sanitized["updatedAt"] = utc_now_iso()
        return self._store.upsert_user(target_uid, sanitized)

    def list_authorized_users_for_admin(self, identity: VerifiedIdentity) -> list[dict[str, Any]]:
        if not identity.is_admin:
            raise AuthorizationError(
                "Admin privileges required to list authorized recipients.",
                code="ADMIN_REQUIRED",
                status_code=403,
            )

        minimal_directory: list[dict[str, Any]] = []
        for user in self._store.list_users():
            uid = user.get("uid", "")
            if not uid or user.get("status", "active") != "active":
                continue
            devices = self._store.get_user_devices(uid)
            active_tokens = [d for d in devices if d.get("fcmToken")]
            minimal_directory.append(
                {
                    "uid": uid,
                    "displayName": user.get("displayName", ""),
                    "email": user.get("email", ""),
                    "role": user.get("role", "user"),
                    "status": user.get("status", "active"),
                    "activeDeviceCount": len(active_tokens),
                }
            )
        minimal_directory.sort(key=lambda u: (u["role"] != "admin", u["email"].lower()))
        return minimal_directory

    def assign_role(
        self,
        identity: VerifiedIdentity,
        target_uid: str,
        new_role: str,
    ) -> dict[str, Any]:
        if not identity.is_admin:
            raise AuthorizationError(
                "Only a verified administrator can assign roles via Admin SDK custom claims.",
                code="ADMIN_REQUIRED",
                status_code=403,
            )

        normalized = str(new_role or "").strip().lower()
        if normalized not in ALLOWED_ROLES:
            raise ValidationError(f"role must be one of {sorted(ALLOWED_ROLES)}.")

        claims = self._auth.set_user_role_claim(target_uid, normalized)
        self._store.upsert_user(
            target_uid,
            {
                "role": normalized,
                "updatedAt": utc_now_iso(),
            },
        )
        return {"uid": target_uid, "role": normalized, "customClaims": claims}


class DeviceService:
    """Manages FCM device registration, token refresh, logout cleanup, and account-switch isolation."""

    def __init__(self, store: StoreProvider):
        self._store = store

    def register_device(self, identity: VerifiedIdentity, payload: dict[str, Any]) -> dict[str, Any]:
        device_id, fcm_token, platform, app_version = validate_device_registration(payload)

        # Critical security guarantee: if another account previously used this physical device/token,
        # unlink that token from the previous account immediately so no private push leaks across accounts.
        unlinked_previous_accounts = self._store.remove_token_from_other_users(
            fcm_token=fcm_token,
            keep_uid=identity.uid,
        )

        now = utc_now_iso()
        record = self._store.upsert_user_device(
            identity.uid,
            device_id,
            {
                "deviceId": device_id,
                "fcmToken": fcm_token,
                "platform": platform,
                "appVersion": app_version,
                "updatedAt": now,
                "active": True,
            },
        )
        return {
            "device": record,
            "unlinkedPreviousAccountsCount": len(unlinked_previous_accounts),
        }

    def unregister_device(
        self,
        identity: VerifiedIdentity,
        device_id: str | None = None,
        fcm_token: str | None = None,
    ) -> dict[str, Any]:
        removed = 0
        if device_id and device_id.strip():
            self._store.delete_user_device(identity.uid, device_id.strip())
            removed += 1
        if fcm_token and fcm_token.strip():
            removed += self._store.remove_token_for_user(identity.uid, fcm_token.strip())
        return {"uid": identity.uid, "unlinked": removed}


class NotificationService:
    """Handles idempotent notification persistence, recipient resolution, FCM dispatch, and inbox reads."""

    def __init__(self, store: StoreProvider, push: PushProvider):
        self._store = store
        self._push = push

    def _resolve_authorized_recipients(self, draft: NotificationDraft) -> list[dict[str, Any]]:
        all_active_users = {
            u["uid"]: u
            for u in self._store.list_users()
            if u.get("uid") and u.get("status", "active") == "active"
        }

        if draft.target_type == "all":
            selected = list(all_active_users.values())
        else:
            selected = []
            missing_or_unauthorized: list[str] = []
            for uid in draft.recipient_uids:
                user = all_active_users.get(uid)
                if user is None:
                    missing_or_unauthorized.append(uid)
                else:
                    selected.append(user)
            if missing_or_unauthorized:
                raise ValidationError(
                    f"Recipients not found or not authorized: {', '.join(missing_or_unauthorized)}",
                    code="UNAUTHORIZED_RECIPIENTS",
                )

        if not selected:
            raise ValidationError(
                "No authorized active recipients matched the selection.",
                code="NO_AUTHORIZED_RECIPIENTS",
            )

        selected.sort(key=lambda u: u["uid"])
        return selected

    def send_admin_notification(
        self,
        identity: VerifiedIdentity,
        payload: dict[str, Any],
        idempotency_header: str | None = None,
    ) -> tuple[dict[str, Any], int]:
        if not identity.is_admin:
            raise AuthorizationError(
                "Only verified administrators can dispatch push notifications.",
                code="ADMIN_REQUIRED",
                status_code=403,
            )

        draft = validate_notification_draft(payload, idempotency_header=idempotency_header)

        # Idempotency check: never duplicate notification records or re-dispatch FCM on retries
        existing = self._store.get_notification(draft.notification_id)
        if existing is not None:
            return (
                {
                    "deduplicated": True,
                    "notification": existing,
                },
                200,
            )

        recipients = self._resolve_authorized_recipients(draft)
        now = utc_now_iso()

        # Persist master notification and each recipient's authorized inbox BEFORE invoking FCM
        # so the history is authoritative even if a device is offline or permission was denied.
        recipient_tokens_map: dict[str, list[str]] = {}
        token_to_uid: dict[str, str] = {}
        unique_tokens: list[str] = []

        for user in recipients:
            uid = user["uid"]
            devices = self._store.get_user_devices(uid)
            tokens_for_uid: list[str] = []
            for device in devices:
                token = str(device.get("fcmToken", "")).strip()
                if token and token not in token_to_uid:
                    tokens_for_uid.append(token)
                    token_to_uid[token] = uid
                    unique_tokens.append(token)
            recipient_tokens_map[uid] = tokens_for_uid

            self._store.save_inbox_item(
                uid,
                draft.notification_id,
                {
                    "notificationId": draft.notification_id,
                    "recipientUid": uid,
                    "title": draft.title,
                    "body": draft.body,
                    "createdAt": now,
                    "createdByUid": identity.uid,
                    "deliveryStatus": "PENDING" if tokens_for_uid else "NO_ACTIVE_TOKENS",
                    "readStatus": "UNREAD",
                    "isRead": False,
                    "readAt": None,
                    "deepLink": f"escomcloud://notification/{draft.notification_id}",
                },
            )

        base_record: dict[str, Any] = {
            "notificationId": draft.notification_id,
            "targetType": draft.target_type,
            "recipientUids": [u["uid"] for u in recipients],
            "title": draft.title,
            "body": draft.body,
            "createdAt": now,
            "createdByUid": identity.uid,
            "status": "PROCESSING",
            "recipientResults": {},
        }
        self._store.save_notification(draft.notification_id, base_record)

        # Dispatch via FCM Admin SDK with minimal non-sensitive data payload
        data_payload = {
            "notificationId": draft.notification_id,
            "resourceType": "notification",
            "deepLink": f"escomcloud://notification/{draft.notification_id}",
            "createdAt": now,
        }
        delivery_outcomes = self._push.send_multicast(
            tokens=unique_tokens,
            title=draft.title,
            body=draft.body,
            data=data_payload,
        )

        # Aggregate per-recipient outcomes and clean up invalid/unregistered tokens
        outcomes_by_uid: dict[str, list[dict[str, Any]]] = {u["uid"]: [] for u in recipients}
        cleaned_tokens_count = 0

        for outcome in delivery_outcomes:
            uid = token_to_uid[outcome.token]
            if outcome.status == "INVALID_TOKEN":
                cleaned_tokens_count += self._store.remove_token_for_user(uid, outcome.token)
            outcomes_by_uid[uid].append(
                {
                    "status": outcome.status,
                    "messageId": outcome.message_id,
                    "errorCode": outcome.error_code,
                    "tokenSuffix": outcome.token[-8:] if len(outcome.token) >= 8 else "***",
                }
            )

        recipient_results: dict[str, dict[str, Any]] = {}
        accepted_recipients = 0
        for user in recipients:
            uid = user["uid"]
            token_results = outcomes_by_uid[uid]
            accepted_count = sum(1 for r in token_results if r["status"] == "ACCEPTED_BY_FCM")
            invalid_count = sum(1 for r in token_results if r["status"] == "INVALID_TOKEN")
            failed_count = sum(1 for r in token_results if r["status"] not in ("ACCEPTED_BY_FCM", "INVALID_TOKEN"))

            if not token_results:
                summary_status = "NO_ACTIVE_TOKENS"
            elif accepted_count > 0:
                summary_status = "ACCEPTED_BY_FCM"
                accepted_recipients += 1
            elif invalid_count > 0 and failed_count == 0:
                summary_status = "INVALID_TOKEN_CLEANED"
            else:
                summary_status = "FAILED_TRANSIENT"

            recipient_results[uid] = {
                "uid": uid,
                "deliveryStatus": summary_status,
                "readStatus": "UNREAD",  # FCM acceptance NEVER equals user read
                "acceptedTokens": accepted_count,
                "invalidTokensCleaned": invalid_count,
                "failedTokens": failed_count,
                "attempts": token_results,
            }

            # Update recipient's inbox delivery status while preserving readStatus=UNREAD
            self._store.save_inbox_item(
                uid,
                draft.notification_id,
                {"deliveryStatus": summary_status},
            )

        final_record = {
            **base_record,
            "status": "PROCESSED",
            "summary": {
                "totalRecipients": len(recipients),
                "acceptedByFcmRecipients": accepted_recipients,
                "totalTokensAttempted": len(unique_tokens),
                "invalidTokensCleaned": cleaned_tokens_count,
                "note": "ACCEPTED_BY_FCM indicates handoff to FCM transport, NOT user delivery or read confirmation.",
            },
            "recipientResults": recipient_results,
        }
        self._store.save_notification(draft.notification_id, final_record)
        return ({"deduplicated": False, "notification": final_record}, 201)

    def list_admin_history(self, identity: VerifiedIdentity, limit: int = 50) -> list[dict[str, Any]]:
        if not identity.is_admin:
            raise AuthorizationError("Admin privileges required.", code="ADMIN_REQUIRED", status_code=403)
        return self._store.list_notifications(limit=limit)

    def list_user_inbox(self, identity: VerifiedIdentity, limit: int = 50) -> list[dict[str, Any]]:
        return self._store.list_inbox_items(identity.uid, limit=limit)

    def get_user_notification(self, identity: VerifiedIdentity, notification_id: str) -> dict[str, Any]:
        clean_id = validate_notification_id(notification_id)
        item = self._store.get_inbox_item(identity.uid, clean_id)
        if item is None:
            raise ValidationError(
                "Notification resource not found or not authorized for this account.",
                code="NOTIFICATION_NOT_FOUND",
                status_code=404,
            )
        return item

    def mark_user_notification_read(self, identity: VerifiedIdentity, notification_id: str) -> dict[str, Any]:
        clean_id = validate_notification_id(notification_id)
        updated = self._store.mark_inbox_item_read(identity.uid, clean_id, utc_now_iso())
        if updated is None:
            raise ValidationError(
                "Notification resource not found or not authorized for this account.",
                code="NOTIFICATION_NOT_FOUND",
                status_code=404,
            )
        return updated
