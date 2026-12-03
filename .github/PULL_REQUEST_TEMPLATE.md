## What changed?
<!-- Summarize the technical changes across backend, Firestore rules, KMP shared logic, Android, iOS, and docs. -->
- 

## Why?
<!-- Link the GitHub Issue (e.g., Closes #1), state the problem, acceptance criteria, and UX/security goals. -->
- Closes #

## How was it tested?
<!-- List local commands executed (pytest, Firestore rules emulator, Gradle unit tests, assembleDebug) and manual Android/iOS device verification. -->
- [ ] Backend security & FCM tests (`pytest -v`)
- [ ] Firestore Security Rules tests (`firebase emulators:exec`)
- [ ] KMP shared unit tests & Android Debug build (`./gradlew :composeApp:testDebugUnitTest :composeApp:assembleDebug`)
- [ ] Manual verification on Android / iOS (real device vs simulator clearly distinguished)

## QA evidence (Before vs. After)
<!-- Embed complete, legible screenshots from docs/img/ and link docs/pruebas.md -->
- Full QA matrix & evidence: [docs/pruebas.md](docs/pruebas.md)

| Scenario | Before | After |
| :--- | :--- | :--- |
| Auth & RBAC | N/A | ![Auth Evidence](docs/img/placeholder.png) |
| FCM Push & Inbox | N/A | ![Push Evidence](docs/img/placeholder.png) |

## Risk / rollback
<!-- Describe residual risks (e.g., APNs requires physical iOS device + .p8 key outside repo) and how to safely revert this PR. -->
- Rollback: `git revert <merge-commit-sha>`
