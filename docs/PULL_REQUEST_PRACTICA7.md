# Pull Request Draft (English) — Practice 7

**Branch:** `docs/qa-evidence-readme` (following `feat/backend-and-firestore-rules` and `feat/kmp-android-ios-ci`)  
**Recommended PR Title:** `docs(qa): add bilingual documentation, QA matrix, AI log and physical-device screenshots`

---

## What changed?
- **Trusted Dockerized Backend (`backend/`):** Evolved the Practice 2 Flask Docker service into a Firebase Admin SDK backend verifying `Authorization: Bearer <Firebase-ID-Token>` (`check_revoked=True`) and cryptographically signed Custom Claims (`role == "admin"` / `admin == true`). Added trusted CLI `scripts/set_admin_role.py`, idempotent FCM dispatch (`Idempotency-Key` + `send_each_for_multicast` in ≤500 batches), automatic `UNREGISTERED` token cleanup, exclusive device binding on account switch, and 12 `pytest` tests using test doubles (no private secrets).
- **Cloud Firestore Security Rules (`firebase/`):** Authored strict per-UID and custom-claim rules in `firebase/firestore.rules` with automated unit tests (`firebase/rules-tests/`) executed on Firebase Local Emulator Suite without private credentials.
- **Kotlin Multiplatform Mobile App (`mobile-kmp/`):**
  - `commonMain`: Shared domain models, `NotificationValidators`, `DeepLinkSecurityGuard`, offline-first `NotificationSyncEngine`, Ktor API client, switchable **IPN Guinda** / **ESCOM Azul** Light/Dark accessible Material 3 UI, evolved Practice 2 personal tasks isolated by UID, in-app **Security Verification Lab**, and Admin FCM Dispatch Panel.
  - `androidMain`: Official Firebase Android SDK (`firebase-auth`, `firebase-firestore`, `firebase-messaging`), `AppFirebaseMessagingService`, `POST_NOTIFICATIONS` runtime handling, and `ConnectivityManager`.
  - `iosMain` + `iosApp`: Kotlin/Native Swift bridge (`IosFirebaseNativeBridge`), `AppDelegate` (APNs `apnsToken` + `MessagingDelegate` + `UNUserNotificationCenterDelegate`), `IosFirebaseNativeAdapter` (Firebase iOS SDK via SPM), and `NWPathMonitor`.
- **CI & Bilingual Documentation:** Added `.github/workflows/ci.yml` (Backend, Firestore Emulator, KMP Android & iOS K/N check without secrets), `README.md`, `README.en.md`, `docs/`, and `README_for_IAs/`.

## Why?
- Closes #<ISSUE_NUMBER>
- Practice 7 requires secure cloud authentication, least-privilege Firestore profiles, server-assigned admin roles via Custom Claims (never client-side role elevation or master passwords), reliable FCM/APNs push notifications through a trusted backend with idempotency and invalid-token cleanup, and offline-accessible notification history across Android (API 24+) and iOS (iOS 15+).

## How was it tested?
- `cd backend && pytest -v` — 12/12 security, RBAC, idempotency, invalid-token cleanup, and account-switch tests passed using test doubles.
- `cd firebase/rules-tests && npm run test:emulator` — Verified Firestore Security Rules in local emulator (self-role escalation and cross-profile access rejected).
- `cd mobile-kmp && ./gradlew :composeApp:testDebugUnitTest :composeApp:assembleDebug` — Verified KMP shared unit tests and Android Debug APK compilation without private credentials.
- Manual device & simulator verification documented in [docs/pruebas.md](pruebas.md).

## QA evidence (Before vs. After)
- Full QA matrix & Android/iOS runtime screenshots: [docs/pruebas.md](pruebas.md)

| Area | Before | After |
| :--- | :--- | :--- |
| Security Rules & Self-Role Escalation | Practice 2 local JWT/SQLite | Rejected by Firestore Rules (`PERMISSION_DENIED`) — ![Security](docs/img/03_security_probe_firestore_rejected.jpg) |
| Admin FCM Dispatch & Idempotency | Not implemented | Single/Multiple/All + deduplicated retry — ![Admin FCM](docs/img/08_admin_send_all_and_idempotency.jpg) |
| User Inbox & Practice 2 Tasks UID Isolation | Local only | Synced cloud inbox (`NO LEÍDA`) & per-UID tasks — ![Inbox](docs/img/10_user_inbox_history.jpg) |

## Risk / rollback
- **Residual risks / environment constraints:** Real iOS remote push delivery (APNs) requires a physical iPhone, Apple Developer signing, and an `.p8` key uploaded to Firebase Console (never committed); iOS Simulator supports Auth, Firestore, security probes, admin dispatch, and synced inbox. Android delivery in Doze/Force-Stop states may be deferred by the OS.
- **Rollback:** Revert the PR merge commit with `git revert -m 1 <merge-commit-sha>` and redeploy prior `firestore.rules` if needed.
