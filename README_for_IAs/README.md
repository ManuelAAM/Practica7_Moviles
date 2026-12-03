# README for IAs — Contexto Técnico, Decisiones, Estado y Declaración de IA

Este documento proporciona contexto estructurado para agentes de IA y revisores humanos sobre la arquitectura, decisiones técnicas, estado actual, limitaciones y uso transparente de herramientas de IA en la **Práctica 7**.

---

## 1. Resumen de Arquitectura y Stack

- **Mobile (`mobile-kmp/`):** Kotlin Multiplatform (`2.3.20`) + Compose Multiplatform (`1.10.3`, Material 3) + Ktor (`3.1.2`) + `kotlinx-serialization` + `kotlinx-coroutines`.
  - `commonMain`: modelos de dominio, contratos de gateways, validadores de seguridad (`NotificationValidators`, `DeepLinkSecurityGuard`), motor offline-first (`NotificationSyncEngine`), cliente HTTP Ktor (`KtorCloudBackendGateway`), temas institucionales (`IPN_GUINDA`, `ESCOM_AZUL`, Claro/Oscuro/Sistema) y UI compartida (`Practica7AppRoot`).
  - `androidMain`: adaptadores nativos con **Firebase Android SDK BoM `33.10.0`** (`firebase-auth`, `firebase-firestore`, `firebase-messaging`), `AppFirebaseMessagingService`, `POST_NOTIFICATIONS` en API 33+, `SharedPreferences` aislado por UID y `ConnectivityManager`.
  - `iosMain` + `iosApp` (Swift): protocolo puente `IosFirebaseNativeBridge` + `IosPushEventBus` + `NSUserDefaults` en Kotlin/Native enlazados con **Firebase iOS SDK (SPM `11.10.0+`)**, `AppDelegate` (`UNUserNotificationCenterDelegate`, `MessagingDelegate`, `apnsToken`) y `NWPathMonitor`.
- **Backend Confiable (`backend/`):** Python `3.12` + Flask `3.1.0` + `firebase-admin` `6.7.0` + Gunicorn + Docker Compose.
  - Evolucionado desde el backend Flask Dockerizado de Práctica 2.
  - Verifica `Authorization: Bearer <Firebase-ID-Token>` con `check_revoked=True` y valida el rol administrador exclusivamente a partir de **Custom Claims** (`role == "admin"` / `admin == True`).
  - Asignación de roles desde CLI confiable: `backend/scripts/set_admin_role.py`.
- **Reglas de Seguridad (`firebase/`):** `firestore.rules` + suite automatizada en `firebase/rules-tests/` con `@firebase/rules-unit-testing` sobre Firebase Local Emulator Suite (proyecto `demo-escom-practica7`, sin secretos).

---

## 2. Decisiones Arquitectónicas Clave (ADRs)

1. **Adaptadores Nativos KMP vs Wrappers de Terceros:**
   - Se eligió definir interfaces limpias en `commonMain` e implementarlas directamente con los SDK oficiales de Google (`firebase-bom` en Android y `firebase-ios-sdk` vía SPM en Swift).
   - *Motivo:* Evita incompatibilidades de versiones con Kotlin 2.3 / Gradle 9 / Xcode 15+, facilita pruebas unitarias 100% deterministas en `commonTest` sin credenciales y permite soporte completo de APNs en iOS.
2. **Plugin `google-services` Condicional en Gradle:**
   - En `mobile-kmp/composeApp/build.gradle.kts`, `com.google.gms.google-services` se aplica únicamente si existe `google-services.json` en local.
   - *Motivo:* Garantiza que CI y cualquier clon público compilen `:composeApp:assembleDebug` y ejecuten pruebas unitarias sin incluir secretos ni archivos de proyecto privados en el repositorio.
3. **Backend Dockerizado Propio (Admin SDK) en lugar de Cloud Functions Blaze:**
   - *Motivo:* Permite operar completamente bajo el plan gratuito Spark de Firebase sin tarjeta de crédito, reutilizando y evolucionando la infraestructura Docker de Práctica 2.
4. **Idempotencia y Distinción `ACCEPTED_BY_FCM` ≠ `READ`:**
   - Cada envío usa `notificationId` estable (`Idempotency-Key`), persiste antes de llamar a `send_each_for_multicast` y nunca marca `readStatus = "READ"` al ser aceptado por FCM; solo el usuario autenticado actualiza `readAt` al confirmar lectura.
5. **Aislamiento en Cambio de Cuenta:**
   - Al cerrar sesión se desvincula el dispositivo en backend, se ejecuta `deleteToken()` en FCM y se borra la caché local del UID. Al iniciar sesión otra cuenta, `/api/v1/devices/register` elimina ese `fcmToken` de cualquier otro UID previo.

---

## 3. Estado Actual y Limitaciones Conocidas

- **Implementado y verificado localmente (Windows):**
  - Backend Flask + Admin SDK + CLI `set_admin_role.py` + suite `pytest` con dobles de prueba.
  - `firestore.rules` y suite de pruebas `@firebase/rules-unit-testing`.
  - App KMP completa (`commonMain`, `androidMain`, `iosMain`, `iosApp` Swift) + pruebas `commonTest` + compilación Android Debug APK.
  - Pipeline CI `.github/workflows/ci.yml` (Backend, Firestore Emulator Rules, Android KMP, iOS K/N check).
- **Limitaciones reales de entorno / hardware:**
  - En este equipo Windows no hay macOS ni Xcode instalado; la compilación nativa de `iosApp` y el enlace del framework `ComposeApp.framework` se prepararon siguiendo las reglas de Xcode 15+/SPM y se validan en el job `macos-15` de GitHub Actions y en un entorno macOS (local, compartido o remoto).
  - Las notificaciones push reales en iOS (APNs) requieren un iPhone físico con cuenta Apple Developer y llave `.p8` configurada en Firebase Console; el Simulador iOS permite validar Auth, Firestore, reglas rechazadas, panel admin y sincronización de historial.
  - **Pruebas en dispositivo físico Android (Wi-Fi LAN):** Verificado en tiempo real contra Firebase (`escom-practica7`) y el backend Flask local: registro de 2 cuentas normales + 1 admin promovida con `set_admin_role.py`, errores de credenciales, temas IPN Guinda / ESCOM Azul (claro/oscuro), rechazos reales de Firestore Rules, tareas aisladas por UID, panel admin (single/multiple/all), idempotencia (`deduplicated: true`), auditoría e historial en bandeja `Avisos` (evidencias en `docs/img/`). Se documentó también la necesidad de habilitar el puerto `5000` en Windows Firewall para comunicación LAN y re-loguear cuentas previas para registrar su token FCM.

---

## 4. Declaración de Uso de Herramientas de IA

- **Herramienta utilizada:** Google Antigravity (modelo Gemini).
- **Tareas asistidas:**
  - Análisis integral del pliego de requisitos (`Práctica 07 - Desarrollo de una aplicación que consuma servicios de la nube - 2027-1.pdf`).
  - Diseño arquitectónico del ecosistema KMP + adaptadores nativos Android/iOS + backend Flask Dockerizado con Firebase Admin SDK.
  - Generación de `firestore.rules`, pruebas de emulador, suite `pytest` con dobles de prueba, pruebas KMP `commonTest`, workflow de GitHub Actions y documentación bilingüe.
- **Cómo se verificó el resultado y errores detectados y corregidos:**
  - **Backend (`pytest -v`):** Se ejecutó `python -m compileall` y `pytest -v`. *Error detectado:* en la primera ejecución `pytest` reportó `ModuleNotFoundError: No module named 'app'` porque el directorio raíz `backend/` no estaba en `pythonpath`. *Corrección:* se agregó `backend/pyproject.toml` con `pythonpath = ["."]` y `testpaths = ["tests"]`. Resultado verificado: **12/12 pruebas PASS en 2.03s**.
  - **Firestore Security Rules (`firebase emulators:exec`):** Se ejecutó la suite real contra `cloud-firestore-emulator-v1.22.0` (`demo-escom-practica7`, sin secretos). *Error detectado:* en el primer `npm install`, `@firebase/rules-unit-testing@3.0.4` generó `ERESOLVE` por requerir `peer firebase@"^10.0.0"` frente a `firebase@^11.4.0`. *Corrección:* se fijó `"firebase": "^10.14.1"` en `firebase/rules-tests/package.json`. Resultado verificado: **6/6 pruebas PASS en 10.98s**.
  - **KMP Android (`./gradlew :composeApp:testDebugUnitTest :composeApp:assembleDebug`):** Compilación completa con Gradle 9.3.1, Kotlin 2.3.20, AGP 8.13.2 y Compose Multiplatform 1.10.3 sin `google-services.json` privado. Resultado verificado: **BUILD SUCCESSFUL** (pruebas `commonTest` aprobadas y APK debug generado). Se observaron 2 warnings menores no bloqueantes (parámetro renombrado en `AndroidLocalCacheStore.saveThemePreferences` e icono `Icons.Filled.Send` deprecado a favor de `Icons.AutoMirrored.Filled.Send`), registrados para limpieza futura.

## 5. Reglas de Trabajo para Futuras Sesiones de IA
- **NUNCA** subir ni commitear `.env`, `serviceAccountKey.json`, `google-services.json`, `GoogleService-Info.plist`, `*.p8`, `*.keystore` ni carpetas `build/` / `.gradle/` / `.venv/`.
- **NO** hacer commits ni push a GitHub sin autorización explícita del estudiante.
- Mantener sincronizados `README.md`, `README.en.md`, `docs/pruebas.md` y este archivo cuando se modifique código o arquitectura.
