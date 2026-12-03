"""Automated unit & contract tests for Practice 7 backend using test doubles (no private credentials)."""

from __future__ import annotations

from copy import deepcopy
from typing import Any

import pytest

from app.providers import InvalidTokenError, TokenDeliveryResult, VerifiedIdentity
from app.server import create_app


class FakeAuthProvider:
    def __init__(self) -> None:
        self.tokens: dict[str, VerifiedIdentity] = {
            "tok_admin": VerifiedIdentity(
                uid="uid_admin_01",
                email="admin@escom.ipn.mx",
                role="admin",
                is_admin=True,
                claims={"uid": "uid_admin_01", "role": "admin", "admin": True},
            ),
            "tok_user_a": VerifiedIdentity(
                uid="uid_user_a",
                email="manuel.a@alumno.ipn.mx",
                role="user",
                is_admin=False,
                claims={"uid": "uid_user_a", "role": "user", "admin": False},
            ),
            "tok_user_b": VerifiedIdentity(
                uid="uid_user_b",
                email="student.b@alumno.ipn.mx",
                role="user",
                is_admin=False,
                claims={"uid": "uid_user_b", "role": "user", "admin": False},
            ),
        }
        self.updated_claims: dict[str, dict[str, Any]] = {}

    def verify_id_token(self, id_token: str) -> VerifiedIdentity:
        if id_token not in self.tokens:
            raise InvalidTokenError("Token expired or revoked")
        return self.tokens[id_token]

    def set_user_role_claim(self, uid: str, role: str) -> dict[str, Any]:
        claims = {"role": role, "admin": role == "admin"}
        self.updated_claims[uid] = claims
        return claims


class InMemoryStoreProvider:
    def __init__(self) -> None:
        self.users: dict[str, dict[str, Any]] = {
            "uid_admin_01": {
                "uid": "uid_admin_01",
                "email": "admin@escom.ipn.mx",
                "displayName": "Admin ESCOM",
                "phone": "5511111111",
                "academicGroup": "7CV4",
                "role": "admin",
                "status": "active",
            },
            "uid_user_a": {
                "uid": "uid_user_a",
                "email": "manuel.a@alumno.ipn.mx",
                "displayName": "Manuel A.",
                "phone": "5522222222",
                "academicGroup": "7CV4",
                "role": "user",
                "status": "active",
            },
            "uid_user_b": {
                "uid": "uid_user_b",
                "email": "student.b@alumno.ipn.mx",
                "displayName": "Student B.",
                "phone": "5533333333",
                "academicGroup": "7CV4",
                "role": "user",
                "status": "active",
            },
            "uid_disabled": {
                "uid": "uid_disabled",
                "email": "blocked@alumno.ipn.mx",
                "displayName": "Blocked User",
                "role": "user",
                "status": "disabled",
            },
        }
        self.devices: dict[str, dict[str, dict[str, Any]]] = {
            "uid_user_a": {
                "dev_android_1": {
                    "deviceId": "dev_android_1",
                    "fcmToken": "fcm_token_valid_user_a_android_00001",
                    "platform": "android",
                }
            },
            "uid_user_b": {
                "dev_ios_1": {
                    "deviceId": "dev_ios_1",
                    "fcmToken": "fcm_token_valid_user_b_ios_000000002",
                    "platform": "ios",
                },
                "dev_stale_1": {
                    "deviceId": "dev_stale_1",
                    "fcmToken": "fcm_token_stale_unregistered_0000003",
                    "platform": "android",
                },
            },
            "uid_admin_01": {},
        }
        self.notifications: dict[str, dict[str, Any]] = {}
        self.inboxes: dict[str, dict[str, dict[str, Any]]] = {}

    def get_user(self, uid: str) -> dict[str, Any] | None:
        val = self.users.get(uid)
        return deepcopy(val) if val else None

    def upsert_user(self, uid: str, data: dict[str, Any]) -> dict[str, Any]:
        current = self.users.get(uid, {"uid": uid})
        current.update(deepcopy(data))
        self.users[uid] = current
        return deepcopy(current)

    def list_users(self) -> list[dict[str, Any]]:
        return [deepcopy(u) for u in self.users.values()]

    def get_user_devices(self, uid: str) -> list[dict[str, Any]]:
        return [deepcopy(d) for d in self.devices.get(uid, {}).values()]

    def upsert_user_device(self, uid: str, device_id: str, data: dict[str, Any]) -> dict[str, Any]:
        self.devices.setdefault(uid, {})[device_id] = deepcopy(data)
        return deepcopy(self.devices[uid][device_id])

    def delete_user_device(self, uid: str, device_id: str) -> None:
        self.devices.get(uid, {}).pop(device_id, None)

    def remove_token_from_other_users(self, fcm_token: str, keep_uid: str) -> list[str]:
        removed_uids: list[str] = []
        for uid, dev_map in self.devices.items():
            if uid == keep_uid:
                continue
            to_del = [did for did, d in dev_map.items() if d.get("fcmToken") == fcm_token]
            for did in to_del:
                del dev_map[did]
                if uid not in removed_uids:
                    removed_uids.append(uid)
        return removed_uids

    def remove_token_for_user(self, uid: str, fcm_token: str) -> int:
        dev_map = self.devices.get(uid, {})
        to_del = [did for did, d in dev_map.items() if d.get("fcmToken") == fcm_token]
        for did in to_del:
            del dev_map[did]
        return len(to_del)

    def get_notification(self, notification_id: str) -> dict[str, Any] | None:
        val = self.notifications.get(notification_id)
        return deepcopy(val) if val else None

    def save_notification(self, notification_id: str, data: dict[str, Any]) -> None:
        existing = self.notifications.get(notification_id, {})
        existing.update(deepcopy(data))
        self.notifications[notification_id] = existing

    def list_notifications(self, limit: int = 50) -> list[dict[str, Any]]:
        items = list(self.notifications.values())
        items.sort(key=lambda n: n.get("createdAt", ""), reverse=True)
        return deepcopy(items[:limit])

    def save_inbox_item(self, uid: str, notification_id: str, data: dict[str, Any]) -> None:
        user_inbox = self.inboxes.setdefault(uid, {})
        existing = user_inbox.get(notification_id, {})
        existing.update(deepcopy(data))
        user_inbox[notification_id] = existing

    def get_inbox_item(self, uid: str, notification_id: str) -> dict[str, Any] | None:
        val = self.inboxes.get(uid, {}).get(notification_id)
        return deepcopy(val) if val else None

    def list_inbox_items(self, uid: str, limit: int = 50) -> list[dict[str, Any]]:
        items = list(self.inboxes.get(uid, {}).values())
        items.sort(key=lambda n: n.get("createdAt", ""), reverse=True)
        return deepcopy(items[:limit])

    def mark_inbox_item_read(self, uid: str, notification_id: str, read_at: str) -> dict[str, Any] | None:
        item = self.inboxes.get(uid, {}).get(notification_id)
        if item is None:
            return None
        item["readStatus"] = "READ"
        item["isRead"] = True
        item["readAt"] = read_at
        return deepcopy(item)


class FakePushProvider:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.invalid_tokens: set[str] = {"fcm_token_stale_unregistered_0000003"}

    def send_multicast(
        self,
        tokens: list[str],
        title: str,
        body: str,
        data: dict[str, str],
    ) -> list[TokenDeliveryResult]:
        self.calls.append({"tokens": list(tokens), "title": title, "body": body, "data": dict(data)})
        results: list[TokenDeliveryResult] = []
        for idx, tok in enumerate(tokens):
            if tok in self.invalid_tokens:
                results.append(
                    TokenDeliveryResult(
                        token=tok,
                        status="INVALID_TOKEN",
                        error_code="UNREGISTERED",
                        error_message="Token is no longer registered",
                    )
                )
            else:
                results.append(
                    TokenDeliveryResult(
                        token=tok,
                        status="ACCEPTED_BY_FCM",
                        message_id=f"projects/demo/messages/msg_{idx}",
                    )
                )
        return results


@pytest.fixture()
def env():
    auth = FakeAuthProvider()
    store = InMemoryStoreProvider()
    push = FakePushProvider()
    app = create_app(auth_provider=auth, store_provider=store, push_provider=push)
    app.testing = True
    return app.test_client(), auth, store, push


def auth_header(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


# --- Authentication & Authorization Tests ---

def test_unauthenticated_requests_rejected(env):
    client, _, _, _ = env
    assert client.get("/api/v1/auth/me").status_code == 401
    assert client.get("/api/v1/users/uid_user_a").status_code == 401
    assert client.post("/api/v1/admin/notifications/send", json={}).status_code == 401


def test_invalid_token_rejected(env):
    client, _, _, _ = env
    resp = client.get("/api/v1/auth/me", headers=auth_header("tok_revoked"))
    assert resp.status_code == 401
    assert resp.get_json()["error"] == "INVALID_TOKEN"


def test_normal_user_reads_and_updates_only_allowed_own_fields(env):
    client, _, _, _ = env
    get_resp = client.get("/api/v1/users/uid_user_a", headers=auth_header("tok_user_a"))
    assert get_resp.status_code == 200
    assert get_resp.get_json()["uid"] == "uid_user_a"

    patch_resp = client.patch(
        "/api/v1/users/uid_user_a",
        headers=auth_header("tok_user_a"),
        json={"displayName": "Manuel Updated", "themePreference": "ESCOM_AZUL"},
    )
    assert patch_resp.status_code == 200
    body = patch_resp.get_json()
    assert body["displayName"] == "Manuel Updated"
    assert body["themePreference"] == "ESCOM_AZUL"
    assert body["role"] == "user"


def test_self_privilege_escalation_rejected(env):
    client, _, store, _ = env
    resp = client.patch(
        "/api/v1/users/uid_user_a",
        headers=auth_header("tok_user_a"),
        json={"role": "admin"},
    )
    assert resp.status_code == 403
    assert resp.get_json()["error"] == "PRIVILEGE_ESCALATION_BLOCKED"
    assert store.users["uid_user_a"]["role"] == "user"

    # Also verify non-admin cannot call admin role assignment endpoint
    resp2 = client.post(
        "/api/v1/admin/users/uid_user_a/role",
        headers=auth_header("tok_user_a"),
        json={"role": "admin"},
    )
    assert resp2.status_code == 403
    assert resp2.get_json()["error"] == "ADMIN_REQUIRED"


def test_cross_profile_read_and_write_rejected(env):
    client, _, _, _ = env
    r_read = client.get("/api/v1/users/uid_user_b", headers=auth_header("tok_user_a"))
    assert r_read.status_code == 403
    assert r_read.get_json()["error"] == "CROSS_PROFILE_ACCESS_DENIED"

    r_write = client.patch(
        "/api/v1/users/uid_user_b",
        headers=auth_header("tok_user_a"),
        json={"displayName": "Hacked"},
    )
    assert r_write.status_code == 403
    assert r_write.get_json()["error"] == "CROSS_PROFILE_WRITE_DENIED"


def test_admin_sees_minimal_user_directory_only(env):
    client, _, _, _ = env
    r_denied = client.get("/api/v1/admin/users", headers=auth_header("tok_user_a"))
    assert r_denied.status_code == 403

    r_ok = client.get("/api/v1/admin/users", headers=auth_header("tok_admin"))
    assert r_ok.status_code == 200
    users = r_ok.get_json()["users"]
    uids = {u["uid"] for u in users}
    assert uids == {"uid_admin_01", "uid_user_a", "uid_user_b"}
    assert "uid_disabled" not in uids
    # Phone is private and not exposed in minimal directory
    for entry in users:
        assert "phone" not in entry


# --- FCM Notification Dispatch, Idempotency, Invalid Tokens, and Read Separation ---

def test_non_admin_cannot_send_notifications(env):
    client, _, _, push = env
    resp = client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_user_a"), "Idempotency-Key": "notif_unauth_01"},
        json={"targetType": "single", "recipientUids": ["uid_user_b"], "title": "Hola", "body": "Test"},
    )
    assert resp.status_code == 403
    assert len(push.calls) == 0


def test_send_single_multiple_all_and_clean_invalid_tokens(env):
    client, _, store, push = env

    # 1. Single recipient
    r_single = client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_admin"), "Idempotency-Key": "notif_single_001"},
        json={
            "targetType": "single",
            "recipientUids": ["uid_user_a"],
            "title": "Aviso Individual",
            "body": "Tu entrega fue validada.",
        },
    )
    assert r_single.status_code == 201
    data_single = r_single.get_json()
    assert data_single["deduplicated"] is False
    res_a = data_single["notification"]["recipientResults"]["uid_user_a"]
    assert res_a["deliveryStatus"] == "ACCEPTED_BY_FCM"
    # Critical: FCM acceptance does NOT mark notification as READ
    assert res_a["readStatus"] == "UNREAD"
    assert store.get_inbox_item("uid_user_a", "notif_single_001")["isRead"] is False

    # 2. Multiple recipients (includes user_b who has 1 valid + 1 stale token)
    r_multi = client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_admin"), "Idempotency-Key": "notif_multi_0002"},
        json={
            "targetType": "multiple",
            "recipientUids": ["uid_user_a", "uid_user_b", "uid_user_a"],  # duplicate UID deduplicated
            "title": "Aviso Grupal 7CV4",
            "body": "Revisión de práctica 7 en laboratorio.",
        },
    )
    assert r_multi.status_code == 201
    notif_multi = r_multi.get_json()["notification"]
    assert notif_multi["summary"]["invalidTokensCleaned"] == 1
    assert notif_multi["recipientResults"]["uid_user_b"]["invalidTokensCleaned"] == 1
    assert notif_multi["recipientResults"]["uid_user_b"]["acceptedTokens"] == 1
    # Stale token was removed from store
    remaining_b = [d["fcmToken"] for d in store.get_user_devices("uid_user_b")]
    assert "fcm_token_stale_unregistered_0000003" not in remaining_b

    # 3. All authorized active users (excludes disabled account)
    r_all = client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_admin"), "Idempotency-Key": "notif_all_000003"},
        json={
            "targetType": "all",
            "title": "Comunicado General ESCOM",
            "body": "Horario actualizado para sesiones de prueba.",
        },
    )
    assert r_all.status_code == 201
    all_uids = r_all.get_json()["notification"]["recipientUids"]
    assert "uid_disabled" not in all_uids
    assert set(all_uids) == {"uid_admin_01", "uid_user_a", "uid_user_b"}
    assert len(push.calls) == 3


def test_idempotency_prevents_duplicate_push_on_retry(env):
    client, _, _, push = env
    payload = {
        "targetType": "single",
        "recipientUids": ["uid_user_a"],
        "title": "Alerta Idempotente",
        "body": "Este mensaje solo debe enviarse una vez.",
    }
    headers = {**auth_header("tok_admin"), "Idempotency-Key": "notif_retry_0001"}

    first = client.post("/api/v1/admin/notifications/send", headers=headers, json=payload)
    second = client.post("/api/v1/admin/notifications/send", headers=headers, json=payload)

    assert first.status_code == 201
    assert first.get_json()["deduplicated"] is False
    assert second.status_code == 200
    assert second.get_json()["deduplicated"] is True
    # Only ONE multicast dispatch happened
    assert len(push.calls) == 1


def test_sensitive_visible_payload_rejected(env):
    client, _, _, push = env
    resp = client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_admin"), "Idempotency-Key": "notif_secret_001"},
        json={
            "targetType": "single",
            "recipientUids": ["uid_user_a"],
            "title": "Credencial",
            "body": "Tu password: SuperSecret123",
        },
    )
    assert resp.status_code == 400
    assert resp.get_json()["error"] == "SENSITIVE_PAYLOAD_REJECTED"
    assert len(push.calls) == 0


def test_account_switch_unlinks_token_from_previous_account(env):
    client, _, store, _ = env
    shared_token = "fcm_token_valid_user_a_android_00001"

    # User B logs into the same physical phone and registers the same FCM token
    resp = client.post(
        "/api/v1/devices/register",
        headers=auth_header("tok_user_b"),
        json={
            "deviceId": "dev_android_1",
            "fcmToken": shared_token,
            "platform": "android",
            "appVersion": "1.0.0",
        },
    )
    assert resp.status_code == 200
    assert resp.get_json()["unlinkedPreviousAccountsCount"] == 1

    # Verify User A no longer owns that device token
    tokens_a = [d["fcmToken"] for d in store.get_user_devices("uid_user_a")]
    tokens_b = [d["fcmToken"] for d in store.get_user_devices("uid_user_b")]
    assert shared_token not in tokens_a
    assert shared_token in tokens_b


def test_inbox_isolation_and_read_confirmation(env):
    client, _, _, _ = env
    client.post(
        "/api/v1/admin/notifications/send",
        headers={**auth_header("tok_admin"), "Idempotency-Key": "notif_priv_00001"},
        json={
            "targetType": "single",
            "recipientUids": ["uid_user_a"],
            "title": "Notificación Privada A",
            "body": "Solo visible en el historial de A.",
        },
    )

    # User B cannot open User A's notification via deep-link lookup
    r_b = client.get("/api/v1/notifications/inbox/notif_priv_00001", headers=auth_header("tok_user_b"))
    assert r_b.status_code == 404

    # User A opens it and explicitly marks it READ
    r_a = client.get("/api/v1/notifications/inbox/notif_priv_00001", headers=auth_header("tok_user_a"))
    assert r_a.status_code == 200
    assert r_a.get_json()["readStatus"] == "UNREAD"

    r_read = client.post(
        "/api/v1/notifications/inbox/notif_priv_00001/read",
        headers=auth_header("tok_user_a"),
    )
    assert r_read.status_code == 200
    assert r_read.get_json()["readStatus"] == "READ"
    assert r_read.get_json()["readAt"] is not None
