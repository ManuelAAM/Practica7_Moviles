# INSTITUTO POLITÉCNICO NACIONAL
## Escuela Superior de Cómputo (ESCOM)
### B.Sc. in Computer Systems Engineering (Plan 2020)

---

| Field | Detail |
| :--- | :--- |
| **Course** | Native Mobile Application Development |
| **Assignment** | **Practice 7:** Developing a Mobile Application Consuming Cloud Services |
| **Student** | Manuel Alejandro Aragón Martínez |
| **Student ID (Boleta)** | `2023630411` |
| **Group** | `7CV4` |
| **Semester** | 2027-1 |
| **Instructor** | M. en C. Gabriel Hurtado Avilés |
| **Due Date** | December 3, 2026 |
| **Spanish Version** | [README.md](README.md) |

---

## 1. Overview & Objectives

This repository implements a **Kotlin Multiplatform (KMP) + Compose Multiplatform** mobile application targeting **Android (API 24+)** and **iOS (iOS 15+)** backed by **Firebase Authentication**, **Cloud Firestore**, **Firebase Cloud Messaging (FCM / APNs)**, and a **Dockerized Flask Trusted Backend** using the **Firebase Admin SDK**:

1. **Exercise 1 — Cloud Authentication & Role-Based Authorization:**
   - Sign up, sign in, password reset, sign out, and credential error handling via Firebase Auth.
   - Per-UID isolated profiles and evolved Practice 2 personal tasks in Cloud Firestore.
   - Secure `admin` role assignment exclusively via **Firebase Admin SDK Custom Claims** (`backend/scripts/set_admin_role.py`), with zero hardcoded master passwords in the mobile app.
   - Defense-in-depth enforcement in `firebase/firestore.rules` AND the Flask backend, plus an in-app **Security Verification Lab** executing real unauthorized attempts (self-role escalation and cross-UID profile access) that are demonstrably rejected.
2. **Exercise 2 — Push Notifications (FCM / APNs) & Offline History:**
   - Native Android FCM (`AppFirebaseMessagingService`, `POST_NOTIFICATIONS`) and native iOS Swift FCM/APNs (`AppDelegate`, `MessagingDelegate`, `UNUserNotificationCenterDelegate`).
   - Admin dispatch panel targeting **single**, **multiple**, or **all authorized active users** through the trusted backend.
   - Stable `notificationId` + `Idempotency-Key` preventing duplicate dispatches on retries, automatic cleanup of `UNREGISTERED`/invalid tokens, strict separation between **FCM acceptance (`ACCEPTED_BY_FCM`)** and **user read confirmation (`READ`)**, privacy validation rejecting secrets in visible payloads.
   - Foreground banners, background tap handling with `DeepLinkSecurityGuard` (ID + active session + UID ownership validation), graceful permission denial/revocation (in-app history remains accessible), token rotation, strict account-switch isolation (unlinking previous device token and wiping local cache), and **offline-first local notification history** with automatic reconnection sync.
3. **Institutional Branding & Accessibility:**
   - Switchable **IPN Guinda** and **ESCOM Azul** themes with **Light / Dark / System** support, WCAG AA contrast, ≥ 48 dp touch targets, semantic labels, and scrollable layouts for 130%–150% font scaling.

---

## 2. Reused vs. New Components

- **Reused & Evolved from Practice 2:** Dockerized Flask backend layout (`backend/Dockerfile`, `backend/docker-compose.yml`) and Personal Tasks CRUD (migrated to Firestore `/users/{uid}/tasks` isolated by Firebase UID).
- **New in Practice 7:** KMP shared domain/UI (`mobile-kmp/composeApp`), native Android & iOS Firebase/FCM/APNs adapters, Firebase Admin SDK trusted backend + Custom Claims CLI, Firestore Security Rules + Emulator test suite, offline sync engine, and secret-free GitHub Actions CI.

---

## 3. Repository Structure

```text
practica7-cloud-kmp/
├── backend/                     # Trusted Dockerized Flask + Firebase Admin SDK backend
│   ├── app/                     # Providers, validators, services, HTTP API v1
│   ├── scripts/set_admin_role.py # Trusted CLI to assign Firebase Custom Claims
│   ├── tests/                   # Pytest security, RBAC, idempotency & FCM tests (doubles)
│   ├── Dockerfile & docker-compose.yml
│   ├── .env.example & serviceAccountKey.example.json
├── firebase/                    # Cloud Firestore Security Rules & Emulator tests
│   ├── firestore.rules
│   ├── firebase.json
│   └── rules-tests/             # @firebase/rules-unit-testing (zero private credentials)
├── mobile-kmp/                  # Kotlin Multiplatform (Android API 24+ & iOS 15+)
│   ├── composeApp/src/commonMain/  # Shared domain, sync, Ktor API, IPN/ESCOM Compose UI
│   ├── composeApp/src/androidMain/ # Native Firebase Android SDK & FCM adapters
│   ├── composeApp/src/iosMain/     # Native Kotlin/Native bridge & NSUserDefaults store
│   ├── composeApp/src/commonTest/  # Multiplatform unit tests
│   └── iosApp/                     # SwiftUI host, AppDelegate (APNs/FCM) & SPM Firebase adapter
├── docs/                        # Architecture, API contract, QA matrix, setup & backlog
├── README_for_IAs/              # Architecture decisions, status, limitations & AI disclosure
└── .github/workflows/ci.yml     # Automated CI without private credentials
```

---

## 4. Reproducible Verification Commands (No Private Secrets Required)

```bash
# 1. Backend Security & FCM Tests (Python + Test Doubles)
cd backend
python -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
pytest -v

# 2. Firestore Security Rules Tests (Firebase Local Emulator Suite)
cd ../firebase/rules-tests
npm install
npm run test:emulator

# 3. KMP Unit Tests & Android Debug APK (works without private google-services.json)
cd ../../mobile-kmp
./gradlew :composeApp:testDebugUnitTest :composeApp:assembleDebug
```

---

## 5. Visual Evidence & QA Matrix

Automated test suites (`12/12` backend `pytest`, `6/6` Firestore Emulator rules tests, KMP `commonTest` + Android debug APK) and full QA tables are documented in [docs/pruebas.md](docs/pruebas.md). Runtime screenshots (stored in `docs/img/`):

| # | Observed Scenario (Physical Android Device) | Screenshot |
| :-: | :--- | :---: |
| 01 | User registration (`correousuario1@gmail.com`) with standard `'user'` role under **ESCOM Azul** dark theme | ![Register ESCOM Azul](docs/img/01_register_user_escom_azul.jpg) |
| 02 | Controlled bad-credentials error & LAN backend URL config (`10.100.89.89:5000`) under **IPN Guinda** theme | ![Login Error IPN Guinda](docs/img/02_login_error_ipn_guinda.jpg) |
| 03 | **Security Lab:** real `PERMISSION_DENIED` rejections from Firestore Rules on self-role escalation & cross-UID read | ![Firestore Rules Rejected](docs/img/03_security_probe_firestore_rejected.jpg) |
| 04 | Backend probe timeout diagnostic before opening port 5000 in Windows Firewall (graceful handling, no crash) | ![Backend Timeout Diag](docs/img/04_security_probe_backend_timeout_diag.jpg) |
| 05 | Evolved Practice 2 personal tasks isolated under `/users/fa6Y4q8S.../tasks` in **ESCOM Azul** light theme | ![Tasks UID Isolation](docs/img/05_tasks_p2_uid_isolation.jpg) |
| 06 | **Admin Panel (Custom Claim `admin`):** Single-recipient dispatch (`correousuario1@gmail.com`) under **IPN Guinda** | ![Admin Single Send](docs/img/06_admin_send_single_recipient.jpg) |
| 07 | **Admin Panel:** Multiple-recipient dispatch (`correousuario1` & `correousuario2`) | ![Admin Multiple Send](docs/img/07_admin_send_multiple_recipients.jpg) |
| 08 | **Admin Panel:** Broadcast (`all`) & **Idempotency** retry (`"NO se duplicó"`) | ![Admin All & Idempotency](docs/img/08_admin_send_all_and_idempotency.jpg) |
| 09 | **Admin Dispatch Audit Log (4):** tracking `all`, `multiple`, and `single` with `Lectura=UNREAD` separation | ![Admin Audit Log](docs/img/09_admin_dispatch_audit_history.jpg) |
| 10 | **User Inbox (`Avisos`):** synchronized notification history displaying `NO LEÍDA` state | ![User Inbox History](docs/img/10_user_inbox_history.jpg) |

## 6. Key Documentation Links

- **Architecture, Versions & Android/iOS Hardware Differences:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- **Trusted Backend REST Contract:** [docs/API_CONTRACT.md](docs/API_CONTRACT.md)
- **Free Spark-Plan Firebase Setup & Message Reproduction Guide:** [docs/FIREBASE_SETUP_AND_REPRO.md](docs/FIREBASE_SETUP_AND_REPRO.md)
- **iOS Xcode 15+ / SPM / APNs Build Guide:** [mobile-kmp/iosApp/README_IOS.md](mobile-kmp/iosApp/README_IOS.md)
- **QA Test Matrix & Visual Evidence:** [docs/pruebas.md](docs/pruebas.md) · [docs/README.md](docs/README.md)
- **GitHub Projects Backlog & Sprint Notes:** [docs/GITHUB_PROJECTS_BACKLOG.md](docs/GITHUB_PROJECTS_BACKLOG.md)
- **AI Context & Disclosure:** [README_for_IAs/README.md](README_for_IAs/README.md)

---

## 6. References

- Firebase Cloud Messaging Server Environment: https://firebase.google.com/docs/cloud-messaging/server-environment
- Firebase Auth Custom Claims: https://firebase.google.com/docs/auth/admin/custom-claims
- Firestore Security Rules Unit Testing: https://firebase.google.com/docs/rules/unit-tests
