"""Validation and privacy guards for profiles, roles, recipients, and push payloads."""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any

# Fields a normal authenticated user is allowed to edit on their OWN profile
ALLOWED_SELF_PROFILE_FIELDS = frozenset({
    "displayName",
    "phone",
    "academicGroup",
    "themePreference",
    "darkModePreference",
})

# Security-sensitive fields that clients must NEVER modify directly
FORBIDDEN_PRIVILEGE_FIELDS = frozenset({
    "role",
    "admin",
    "roles",
    "customClaims",
    "permissions",
    "uid",
    "email",
    "status",
    "createdAt",
})

ALLOWED_THEMES = frozenset({"IPN_GUINDA", "ESCOM_AZUL"})
ALLOWED_DARK_MODES = frozenset({"SYSTEM", "LIGHT", "DARK"})
ALLOWED_ROLES = frozenset({"user", "admin"})
ALLOWED_TARGET_TYPES = frozenset({"single", "multiple", "all"})
ALLOWED_PLATFORMS = frozenset({"android", "ios"})

NOTIFICATION_ID_REGEX = re.compile(r"^[A-Za-z0-9_-]{8,64}$")
DEVICE_ID_REGEX = re.compile(r"^[A-Za-z0-9._:-]{4,128}$")

# Patterns that indicate sensitive data accidentally placed in a visible push notification
SENSITIVE_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("bearer_or_jwt", re.compile(r"(Bearer\s+[A-Za-z0-9\-._~+/]+=*|eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,})", re.IGNORECASE)),
    ("password_literal", re.compile(r"\b(password|contraseñ?a|passwd|secret_key|api_key|private_key)\s*[:=]", re.IGNORECASE)),
    ("card_number", re.compile(r"\b(?:\d[ -]*?){13,16}\b")),
)


class ValidationError(ValueError):
    """Raised when input fails schema or business validation."""

    def __init__(self, message: str, code: str = "VALIDATION_ERROR", status_code: int = 400):
        super().__init__(message)
        self.message = message
        self.code = code
        self.status_code = status_code


class AuthorizationError(PermissionError):
    """Raised when a user lacks privileges or attempts unauthorized escalation."""

    def __init__(self, message: str, code: str = "FORBIDDEN", status_code: int = 403):
        super().__init__(message)
        self.message = message
        self.code = code
        self.status_code = status_code


@dataclass(frozen=True)
class NotificationDraft:
    notification_id: str
    target_type: str
    recipient_uids: tuple[str, ...]
    title: str
    body: str


def validate_notification_id(notification_id: str) -> str:
    cleaned = (notification_id or "").strip()
    if not NOTIFICATION_ID_REGEX.match(cleaned):
        raise ValidationError(
            "Invalid notificationId format. Use 8-64 alphanumeric, '-' or '_' characters.",
            code="INVALID_NOTIFICATION_ID",
        )
    return cleaned


def validate_profile_update(payload: dict[str, Any]) -> dict[str, Any]:
    """Validate and filter user profile updates, blocking privilege escalation."""
    if not isinstance(payload, dict) or not payload:
        raise ValidationError("Request body must be a non-empty JSON object.")

    attempted_forbidden = sorted(set(payload.keys()) & FORBIDDEN_PRIVILEGE_FIELDS)
    if attempted_forbidden:
        raise AuthorizationError(
            f"Modification of protected fields is forbidden from clients: {', '.join(attempted_forbidden)}",
            code="PRIVILEGE_ESCALATION_BLOCKED",
            status_code=403,
        )

    unknown_fields = sorted(set(payload.keys()) - ALLOWED_SELF_PROFILE_FIELDS)
    if unknown_fields:
        raise ValidationError(
            f"Unsupported profile fields: {', '.join(unknown_fields)}",
            code="UNSUPPORTED_FIELDS",
        )

    sanitized: dict[str, Any] = {}
    if "displayName" in payload:
        name = str(payload["displayName"]).strip()
        if not (2 <= len(name) <= 80):
            raise ValidationError("displayName must be between 2 and 80 characters.")
        sanitized["displayName"] = name

    if "phone" in payload:
        phone = str(payload["phone"]).strip()
        if len(phone) > 25:
            raise ValidationError("phone must be at most 25 characters.")
        sanitized["phone"] = phone

    if "academicGroup" in payload:
        group = str(payload["academicGroup"]).strip()
        if len(group) > 20:
            raise ValidationError("academicGroup must be at most 20 characters.")
        sanitized["academicGroup"] = group

    if "themePreference" in payload:
        theme = str(payload["themePreference"]).strip().upper()
        if theme not in ALLOWED_THEMES:
            raise ValidationError(f"themePreference must be one of {sorted(ALLOWED_THEMES)}.")
        sanitized["themePreference"] = theme

    if "darkModePreference" in payload:
        mode = str(payload["darkModePreference"]).strip().upper()
        if mode not in ALLOWED_DARK_MODES:
            raise ValidationError(f"darkModePreference must be one of {sorted(ALLOWED_DARK_MODES)}.")
        sanitized["darkModePreference"] = mode

    return sanitized


def validate_device_registration(payload: dict[str, Any]) -> tuple[str, str, str, str]:
    if not isinstance(payload, dict):
        raise ValidationError("Device payload must be a JSON object.")

    device_id = str(payload.get("deviceId", "")).strip()
    fcm_token = str(payload.get("fcmToken", "")).strip()
    platform = str(payload.get("platform", "")).strip().lower()
    app_version = str(payload.get("appVersion", "1.0.0")).strip()[:32]

    if not DEVICE_ID_REGEX.match(device_id):
        raise ValidationError("Invalid deviceId format.", code="INVALID_DEVICE_ID")
    if len(fcm_token) < 20 or len(fcm_token) > 4096:
        raise ValidationError("Invalid fcmToken length.", code="INVALID_FCM_TOKEN")
    if platform not in ALLOWED_PLATFORMS:
        raise ValidationError(f"platform must be one of {sorted(ALLOWED_PLATFORMS)}.")

    return device_id, fcm_token, platform, app_version


def validate_visible_text_no_secrets(text: str, field_name: str) -> None:
    for pattern_name, pattern in SENSITIVE_PATTERNS:
        if pattern.search(text):
            raise ValidationError(
                f"Field '{field_name}' appears to contain sensitive data ({pattern_name}). "
                "Do not include secrets, tokens, passwords, or private identifiers in visible push payloads.",
                code="SENSITIVE_PAYLOAD_REJECTED",
            )


def validate_notification_draft(
    payload: dict[str, Any],
    idempotency_header: str | None = None,
    max_title_len: int = 100,
    max_body_len: int = 240,
) -> NotificationDraft:
    if not isinstance(payload, dict):
        raise ValidationError("Notification payload must be a JSON object.")

    raw_id = idempotency_header or payload.get("notificationId") or ""
    notification_id = validate_notification_id(str(raw_id))

    target_type = str(payload.get("targetType", "")).strip().lower()
    if target_type not in ALLOWED_TARGET_TYPES:
        raise ValidationError(f"targetType must be one of {sorted(ALLOWED_TARGET_TYPES)}.")

    raw_uids = payload.get("recipientUids", [])
    if raw_uids is None:
        raw_uids = []
    if not isinstance(raw_uids, list):
        raise ValidationError("recipientUids must be a list of user UIDs.")

    # Deduplicate while preserving deterministic order
    seen: set[str] = set()
    deduped_uids: list[str] = []
    for uid in raw_uids:
        cleaned_uid = str(uid).strip()
        if cleaned_uid and cleaned_uid not in seen:
            seen.add(cleaned_uid)
            deduped_uids.append(cleaned_uid)

    if target_type == "single" and len(deduped_uids) != 1:
        raise ValidationError("targetType 'single' requires exactly 1 recipient UID.")
    if target_type == "multiple" and len(deduped_uids) < 1:
        raise ValidationError("targetType 'multiple' requires at least 1 recipient UID.")

    title = str(payload.get("title", "")).strip()
    body = str(payload.get("body", "")).strip()

    if not title or len(title) > max_title_len:
        raise ValidationError(f"title is required and must be <= {max_title_len} characters.")
    if not body or len(body) > max_body_len:
        raise ValidationError(f"body is required and must be <= {max_body_len} characters.")

    validate_visible_text_no_secrets(title, "title")
    validate_visible_text_no_secrets(body, "body")

    return NotificationDraft(
        notification_id=notification_id,
        target_type=target_type,
        recipient_uids=tuple(deduped_uids),
        title=title,
        body=body,
    )
