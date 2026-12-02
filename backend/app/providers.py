"""Firebase Admin SDK provider abstractions (Auth, Firestore, FCM) for clean DI and testing."""

from __future__ import annotations

import os
from dataclasses import dataclass
from typing import Any, Protocol


@dataclass(frozen=True)
class VerifiedIdentity:
    uid: str
    email: str | None
    role: str
    is_admin: bool
    claims: dict[str, Any]


@dataclass(frozen=True)
class TokenDeliveryResult:
    token: str
    status: str  # ACCEPTED_BY_FCM | INVALID_TOKEN | FAILED_TRANSIENT | FAILED_PERMANENT
    message_id: str | None = None
    error_code: str | None = None
    error_message: str | None = None


class AuthProvider(Protocol):
    def verify_id_token(self, id_token: str) -> VerifiedIdentity: ...
    def set_user_role_claim(self, uid: str, role: str) -> dict[str, Any]: ...


class StoreProvider(Protocol):
    def get_user(self, uid: str) -> dict[str, Any] | None: ...
    def upsert_user(self, uid: str, data: dict[str, Any]) -> dict[str, Any]: ...
    def list_users(self) -> list[dict[str, Any]]: ...
    def get_user_devices(self, uid: str) -> list[dict[str, Any]]: ...
    def upsert_user_device(self, uid: str, device_id: str, data: dict[str, Any]) -> dict[str, Any]: ...
    def delete_user_device(self, uid: str, device_id: str) -> None: ...
    def remove_token_from_other_users(self, fcm_token: str, keep_uid: str) -> list[str]: ...
    def remove_token_for_user(self, uid: str, fcm_token: str) -> int: ...
    def get_notification(self, notification_id: str) -> dict[str, Any] | None: ...
    def save_notification(self, notification_id: str, data: dict[str, Any]) -> None: ...
    def list_notifications(self, limit: int = 50) -> list[dict[str, Any]]: ...
    def save_inbox_item(self, uid: str, notification_id: str, data: dict[str, Any]) -> None: ...
    def get_inbox_item(self, uid: str, notification_id: str) -> dict[str, Any] | None: ...
    def list_inbox_items(self, uid: str, limit: int = 50) -> list[dict[str, Any]]: ...
    def mark_inbox_item_read(self, uid: str, notification_id: str, read_at: str) -> dict[str, Any] | None: ...


class PushProvider(Protocol):
    def send_multicast(
        self,
        tokens: list[str],
        title: str,
        body: str,
        data: dict[str, str],
    ) -> list[TokenDeliveryResult]: ...


class InvalidTokenError(Exception):
    """Raised when a Firebase ID token is missing, malformed, expired, or revoked."""


def initialize_firebase_admin() -> Any:
    """Initialize Firebase Admin SDK once from env credentials or emulator settings."""
    import firebase_admin
    from firebase_admin import credentials

    if firebase_admin._apps:
        return firebase_admin.get_app()

    mode = os.getenv("FIREBASE_MODE", "production").strip().lower()
    project_id = os.getenv("FIREBASE_PROJECT_ID")

    if mode == "emulator":
        options = {"projectId": project_id or "demo-escom-practica7"}
        return firebase_admin.initialize_app(options=options)

    cred_path = os.getenv("GOOGLE_APPLICATION_CREDENTIALS")
    if cred_path and os.path.exists(cred_path):
        cred = credentials.Certificate(cred_path)
        options = {"projectId": project_id} if project_id else None
        return firebase_admin.initialize_app(cred, options=options)

    # Fall back to Application Default Credentials (Cloud Run / GCE / Workload Identity)
    options = {"projectId": project_id} if project_id else None
    return firebase_admin.initialize_app(options=options)


class FirebaseAuthProvider:
    """Verifies Firebase ID tokens and manages server-side custom claims."""

    def __init__(self, app: Any):
        from firebase_admin import auth

        self._auth = auth
        self._app = app

    def verify_id_token(self, id_token: str) -> VerifiedIdentity:
        if not id_token or not id_token.strip():
            raise InvalidTokenError("Missing Firebase ID token.")
        try:
            decoded = self._auth.verify_id_token(id_token, app=self._app, check_revoked=True)
        except Exception as exc:
            raise InvalidTokenError(f"Invalid or revoked ID token: {exc}") from exc

        role = str(decoded.get("role", "user")).lower()
        is_admin = bool(decoded.get("admin") is True or role == "admin")
        if is_admin:
            role = "admin"

        return VerifiedIdentity(
            uid=decoded["uid"],
            email=decoded.get("email"),
            role=role,
            is_admin=is_admin,
            claims=dict(decoded),
        )

    def set_user_role_claim(self, uid: str, role: str) -> dict[str, Any]:
        is_admin = role == "admin"
        claims = {"role": role, "admin": is_admin}
        self._auth.set_custom_user_claims(uid, claims, app=self._app)
        return claims


class FirestoreStoreProvider:
    """Firestore persistence implementation for users, devices, notifications, and inboxes."""

    def __init__(self, app: Any):
        from firebase_admin import firestore

        self._db = firestore.client(app=app)
        self._firestore = firestore

    def get_user(self, uid: str) -> dict[str, Any] | None:
        snap = self._db.collection("users").document(uid).get()
        if not snap.exists:
            return None
        data = snap.to_dict() or {}
        data.setdefault("uid", uid)
        return data

    def upsert_user(self, uid: str, data: dict[str, Any]) -> dict[str, Any]:
        ref = self._db.collection("users").document(uid)
        ref.set(data, merge=True)
        merged = ref.get().to_dict() or {}
        merged.setdefault("uid", uid)
        return merged

    def list_users(self) -> list[dict[str, Any]]:
        results: list[dict[str, Any]] = []
        for snap in self._db.collection("users").stream():
            item = snap.to_dict() or {}
            item.setdefault("uid", snap.id)
            results.append(item)
        return results

    def get_user_devices(self, uid: str) -> list[dict[str, Any]]:
        devices: list[dict[str, Any]] = []
        for snap in self._db.collection("users").document(uid).collection("devices").stream():
            item = snap.to_dict() or {}
            item.setdefault("deviceId", snap.id)
            devices.append(item)
        return devices

    def upsert_user_device(self, uid: str, device_id: str, data: dict[str, Any]) -> dict[str, Any]:
        ref = self._db.collection("users").document(uid).collection("devices").document(device_id)
        ref.set(data, merge=True)
        out = ref.get().to_dict() or {}
        out.setdefault("deviceId", device_id)
        return out

    def delete_user_device(self, uid: str, device_id: str) -> None:
        self._db.collection("users").document(uid).collection("devices").document(device_id).delete()

    def remove_token_from_other_users(self, fcm_token: str, keep_uid: str) -> list[str]:
        """Remove a shared device's FCM token from any previous account to avoid cross-account leakage."""
        unlinked_uids: list[str] = []
        for user_snap in self._db.collection("users").stream():
            uid = user_snap.id
            if uid == keep_uid:
                continue
            devices_ref = self._db.collection("users").document(uid).collection("devices")
            for dev_snap in devices_ref.where("fcmToken", "==", fcm_token).stream():
                dev_snap.reference.delete()
                if uid not in unlinked_uids:
                    unlinked_uids.append(uid)
        return unlinked_uids

    def remove_token_for_user(self, uid: str, fcm_token: str) -> int:
        removed = 0
        devices_ref = self._db.collection("users").document(uid).collection("devices")
        for dev_snap in devices_ref.where("fcmToken", "==", fcm_token).stream():
            dev_snap.reference.delete()
            removed += 1
        return removed

    def get_notification(self, notification_id: str) -> dict[str, Any] | None:
        snap = self._db.collection("notifications").document(notification_id).get()
        return snap.to_dict() if snap.exists else None

    def save_notification(self, notification_id: str, data: dict[str, Any]) -> None:
        self._db.collection("notifications").document(notification_id).set(data, merge=True)

    def list_notifications(self, limit: int = 50) -> list[dict[str, Any]]:
        query = (
            self._db.collection("notifications")
            .order_by("createdAt", direction=self._firestore.Query.DESCENDING)
            .limit(limit)
        )
        return [snap.to_dict() or {} for snap in query.stream()]

    def save_inbox_item(self, uid: str, notification_id: str, data: dict[str, Any]) -> None:
        (
            self._db.collection("users")
            .document(uid)
            .collection("inbox")
            .document(notification_id)
            .set(data, merge=True)
        )

    def get_inbox_item(self, uid: str, notification_id: str) -> dict[str, Any] | None:
        snap = (
            self._db.collection("users")
            .document(uid)
            .collection("inbox")
            .document(notification_id)
            .get()
        )
        return snap.to_dict() if snap.exists else None

    def list_inbox_items(self, uid: str, limit: int = 50) -> list[dict[str, Any]]:
        query = (
            self._db.collection("users")
            .document(uid)
            .collection("inbox")
            .order_by("createdAt", direction=self._firestore.Query.DESCENDING)
            .limit(limit)
        )
        return [snap.to_dict() or {} for snap in query.stream()]

    def mark_inbox_item_read(self, uid: str, notification_id: str, read_at: str) -> dict[str, Any] | None:
        ref = (
            self._db.collection("users")
            .document(uid)
            .collection("inbox")
            .document(notification_id)
        )
        snap = ref.get()
        if not snap.exists:
            return None
        ref.set({"readStatus": "READ", "isRead": True, "readAt": read_at}, merge=True)
        return ref.get().to_dict()


class FirebasePushProvider:
    """Sends FCM messages via Firebase Admin SDK send_each_for_multicast in <=500 batches."""

    INVALID_TOKEN_CODES = frozenset({
        "registration-token-not-registered",
        "invalid-registration-token",
        "invalid-argument",
        "mismatched-credential",
        "UNREGISTERED",
        "INVALID_ARGUMENT",
        "SENDER_ID_MISMATCH",
    })

    def __init__(self, app: Any, batch_size: int = 500):
        from firebase_admin import messaging

        self._messaging = messaging
        self._app = app
        self._batch_size = min(max(batch_size, 1), 500)

    def send_multicast(
        self,
        tokens: list[str],
        title: str,
        body: str,
        data: dict[str, str],
    ) -> list[TokenDeliveryResult]:
        if not tokens:
            return []

        results: list[TokenDeliveryResult] = []
        for idx in range(0, len(tokens), self._batch_size):
            batch = tokens[idx : idx + self._batch_size]
            message = self._messaging.MulticastMessage(
                notification=self._messaging.Notification(title=title, body=body),
                data={str(k): str(v) for k, v in data.items()},
                android=self._messaging.AndroidConfig(
                    priority="high",
                    notification=self._messaging.AndroidNotification(
                        channel_id="escom_cloud_alerts",
                        click_action="ESCOM_NOTIFICATION_OPEN",
                    ),
                ),
                apns=self._messaging.APNSConfig(
                    headers={"apns-priority": "10"},
                    payload=self._messaging.APNSPayload(
                        aps=self._messaging.Aps(
                            sound="default",
                            mutable_content=True,
                        )
                    ),
                ),
                tokens=batch,
            )

            batch_response = self._messaging.send_each_for_multicast(message, app=self._app)
            for token, resp in zip(batch, batch_response.responses):
                if resp.success:
                    results.append(
                        TokenDeliveryResult(
                            token=token,
                            status="ACCEPTED_BY_FCM",
                            message_id=resp.message_id,
                        )
                    )
                else:
                    exc = resp.exception
                    err_code = getattr(exc, "code", None) or exc.__class__.__name__
                    err_msg = str(exc)
                    is_invalid = (
                        err_code in self.INVALID_TOKEN_CODES
                        or isinstance(exc, getattr(self._messaging, "UnregisteredError", ()))
                        or isinstance(exc, getattr(self._messaging, "SenderIdMismatchError", ()))
                    )
                    status = "INVALID_TOKEN" if is_invalid else "FAILED_TRANSIENT"
                    results.append(
                        TokenDeliveryResult(
                            token=token,
                            status=status,
                            error_code=str(err_code),
                            error_message=err_msg,
                        )
                    )
        return results
