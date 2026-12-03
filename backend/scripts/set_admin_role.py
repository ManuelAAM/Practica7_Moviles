#!/usr/bin/env python3
"""Trusted server-side CLI to assign 'admin' or 'user' role using Firebase Admin SDK Custom Claims.

Reference: https://firebase.google.com/docs/auth/admin/custom-claims

Usage:
    GOOGLE_APPLICATION_CREDENTIALS=/path/to/serviceAccountKey.json \
    python scripts/set_admin_role.py --email admin@escom.ipn.mx --role admin
"""

from __future__ import annotations

import argparse
import sys
from datetime import datetime, timezone

from dotenv import load_dotenv
from firebase_admin import auth, firestore

load_dotenv()

# Ensure parent package is importable when run as a script
sys.path.insert(0, ".")
from app.providers import initialize_firebase_admin  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Assign Firebase Auth Custom Claims (role=admin|user) from a trusted environment."
    )
    target_group = parser.add_mutually_exclusive_group(required=True)
    target_group.add_argument("--uid", help="Firebase Auth UID of the target user")
    target_group.add_argument("--email", help="Email address of the target user")
    parser.add_argument(
        "--role",
        choices=["admin", "user"],
        required=True,
        help="Role to assign via custom claims",
    )
    args = parser.parse_args()

    fb_app = initialize_firebase_admin()

    user_record = (
        auth.get_user(args.uid, app=fb_app)
        if args.uid
        else auth.get_user_by_email(args.email, app=fb_app)
    )

    is_admin = args.role == "admin"
    claims = {"role": args.role, "admin": is_admin}

    # 1. Assign cryptographically signed custom claims in Firebase Auth
    auth.set_custom_user_claims(user_record.uid, claims, app=fb_app)

    # 2. Mirror role metadata in Firestore profile for UI display & directory queries
    db = firestore.client(app=fb_app)
    db.collection("users").document(user_record.uid).set(
        {
            "uid": user_record.uid,
            "email": user_record.email or "",
            "displayName": user_record.display_name or (user_record.email or "Usuario").split("@")[0],
            "role": args.role,
            "status": "active",
            "updatedAt": datetime.now(timezone.utc).isoformat(),
        },
        merge=True,
    )

    print(
        f"[OK] Custom claims updated for uid={user_record.uid} ({user_record.email}): {claims}\n"
        "NOTE: The mobile client must force-refresh its ID token (getIdToken(true)) or re-login "
        "to receive the updated claims."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
