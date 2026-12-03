"""Flask HTTP API for Practice 7: Firebase ID Token verification, RBAC, devices, and FCM dispatch."""

from __future__ import annotations

import os
from functools import wraps
from typing import Any, Callable

from flask import Flask, g, jsonify, request
from flask_cors import CORS

from .providers import (
    AuthProvider,
    FirebaseAuthProvider,
    FirebasePushProvider,
    FirestoreStoreProvider,
    InvalidTokenError,
    PushProvider,
    StoreProvider,
    initialize_firebase_admin,
)
from .services import DeviceService, NotificationService, ProfileService
from .validators import AuthorizationError, ValidationError


def create_app(
    auth_provider: AuthProvider | None = None,
    store_provider: StoreProvider | None = None,
    push_provider: PushProvider | None = None,
) -> Flask:
    app = Flask(__name__)
    CORS(app, resources={r"/api/*": {"origins": os.getenv("CORS_ALLOWED_ORIGINS", "*")}})

    if auth_provider is None or store_provider is None or push_provider is None:
        firebase_app = initialize_firebase_admin()
        auth_provider = auth_provider or FirebaseAuthProvider(firebase_app)
        store_provider = store_provider or FirestoreStoreProvider(firebase_app)
        batch_size = int(os.getenv("FCM_BATCH_SIZE", "500"))
        push_provider = push_provider or FirebasePushProvider(firebase_app, batch_size=batch_size)

    profile_service = ProfileService(auth=auth_provider, store=store_provider)
    device_service = DeviceService(store=store_provider)
    notification_service = NotificationService(store=store_provider, push=push_provider)

    def require_auth(fn: Callable[..., Any]) -> Callable[..., Any]:
        @wraps(fn)
        def wrapper(*args: Any, **kwargs: Any) -> Any:
            header = request.headers.get("Authorization", "")
            if not header.startswith("Bearer "):
                return jsonify({"error": "UNAUTHORIZED", "message": "Missing Bearer ID token."}), 401
            token = header[len("Bearer ") :].strip()
            try:
                g.identity = auth_provider.verify_id_token(token)
            except InvalidTokenError as exc:
                return jsonify({"error": "INVALID_TOKEN", "message": str(exc)}), 401
            return fn(*args, **kwargs)

        return wrapper

    @app.errorhandler(ValidationError)
    def handle_validation_error(exc: ValidationError) -> Any:
        return jsonify({"error": exc.code, "message": exc.message}), exc.status_code

    @app.errorhandler(AuthorizationError)
    def handle_auth_error(exc: AuthorizationError) -> Any:
        return jsonify({"error": exc.code, "message": exc.message}), exc.status_code

    @app.get("/api/v1/health")
    def health() -> Any:
        return jsonify(
            {
                "status": "ok",
                "service": "practica7-cloud-backend",
                "mode": os.getenv("FIREBASE_MODE", "production"),
            }
        ), 200

    @app.get("/api/v1/auth/me")
    @require_auth
    def auth_me() -> Any:
        ident = g.identity
        return jsonify(
            {
                "uid": ident.uid,
                "email": ident.email,
                "role": ident.role,
                "isAdmin": ident.is_admin,
            }
        ), 200

    @app.get("/api/v1/users/<target_uid>")
    @require_auth
    def get_user_profile(target_uid: str) -> Any:
        data = profile_service.get_profile(g.identity, target_uid)
        return jsonify(data), 200

    @app.patch("/api/v1/users/<target_uid>")
    @require_auth
    def patch_user_profile(target_uid: str) -> Any:
        payload = request.get_json(silent=True) or {}
        updated = profile_service.update_own_profile(g.identity, target_uid, payload)
        return jsonify(updated), 200

    @app.get("/api/v1/admin/users")
    @require_auth
    def list_admin_users() -> Any:
        users = profile_service.list_authorized_users_for_admin(g.identity)
        return jsonify({"users": users, "count": len(users)}), 200

    @app.post("/api/v1/admin/users/<target_uid>/role")
    @require_auth
    def set_user_role(target_uid: str) -> Any:
        payload = request.get_json(silent=True) or {}
        result = profile_service.assign_role(g.identity, target_uid, payload.get("role", ""))
        return jsonify(result), 200

    @app.post("/api/v1/devices/register")
    @require_auth
    def register_device() -> Any:
        payload = request.get_json(silent=True) or {}
        result = device_service.register_device(g.identity, payload)
        return jsonify(result), 200

    @app.post("/api/v1/devices/unregister")
    @require_auth
    def unregister_device() -> Any:
        payload = request.get_json(silent=True) or {}
        result = device_service.unregister_device(
            g.identity,
            device_id=payload.get("deviceId"),
            fcm_token=payload.get("fcmToken"),
        )
        return jsonify(result), 200

    @app.post("/api/v1/admin/notifications/send")
    @require_auth
    def send_notification() -> Any:
        payload = request.get_json(silent=True) or {}
        idempotency_key = request.headers.get("Idempotency-Key")
        result, status_code = notification_service.send_admin_notification(
            g.identity,
            payload,
            idempotency_header=idempotency_key,
        )
        return jsonify(result), status_code

    @app.get("/api/v1/admin/notifications")
    @require_auth
    def list_admin_notifications() -> Any:
        items = notification_service.list_admin_history(g.identity)
        return jsonify({"notifications": items, "count": len(items)}), 200

    @app.get("/api/v1/notifications/inbox")
    @require_auth
    def list_inbox() -> Any:
        items = notification_service.list_user_inbox(g.identity)
        return jsonify({"notifications": items, "count": len(items)}), 200

    @app.get("/api/v1/notifications/inbox/<notification_id>")
    @require_auth
    def get_inbox_notification(notification_id: str) -> Any:
        item = notification_service.get_user_notification(g.identity, notification_id)
        return jsonify(item), 200

    @app.post("/api/v1/notifications/inbox/<notification_id>/read")
    @require_auth
    def mark_inbox_read(notification_id: str) -> Any:
        item = notification_service.mark_user_notification_read(g.identity, notification_id)
        return jsonify(item), 200

    return app
