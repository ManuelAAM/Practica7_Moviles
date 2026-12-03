# Matriz de Pruebas, Resultados y Evidencias — Práctica 7

## 1. Matriz de Pruebas Automatizadas (CI sin Credenciales Privadas)

| Suite | Comando Reproducible | Alcance Verificado | Estado |
| :--- | :--- | :--- | :---: |
| **Backend Flask + Admin SDK (Test Doubles)** | `cd backend && pytest -v` | Auth (401), RBAC admin (403), bloqueo autoasignación de rol (`403`), bloqueo perfil ajeno (`403`), directorio mínimo admin, envío 1/varios/todos, idempotencia en reintento, limpieza de tokens inválidos (`UNREGISTERED`), rechazo de secretos en payload visible, separación `ACCEPTED_BY_FCM` vs `READ`, desvinculación en cambio de cuenta. | **PASS (12/12 en 2.03s)** |
| **Firestore Security Rules (Emulador Local)** | `cd firebase/rules-tests && npm run test:emulator` | Bloqueo sin autenticación, edición acotada de perfil propio, rechazo de `role="admin"` en create/update, rechazo de lectura/edición de otro UID, rechazo de falsificación de inbox/notifications, confirmación de lectura propia (`isRead`/`readAt`), lectura de directorio por claim admin. | **PASS (6/6 en 10.98s · Emulator v1.22.0)** |
| **KMP Lógica Compartida (`commonTest`)** | `cd mobile-kmp && ./gradlew :composeApp:testDebugUnitTest` | Validación de destinatarios y detección de secretos, `DeepLinkSecurityGuard` (ID inválido, sesión inválida, cuenta ajena, dueño válido), `NotificationSyncEngine` (caché offline, cola de lecturas pendientes, reconexión y aislamiento entre cuentas). | **PASS (BUILD SUCCESSFUL)** |
| **Compilación Android Debug & iOS K/N** | `./gradlew :composeApp:assembleDebug` / `compileKotlinIosSimulatorArm64` | Compilación completa Android API 24+ sin `google-services.json` privado (`composeApp-debug.apk` generado); compilación Kotlin/Native iOS configurada en CI `macos-15`. | **PASS Android · CI macOS listo para iOS** |

---

## 2. Matriz Base de QA Móvil (6 Casos Obligatorios)

| ID | Categoría | Escenario | Criterio de Aceptación | Entorno / Dispositivo | Evidencia |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **CP-01** | Ruta Feliz | Registro (`correousuario1`), envío admin (`single`/`multiple`/`all`) y consulta en bandeja `Avisos`. | Registro con rol `user`, panel admin habilitado por custom claim e historial sincronizado con estado `NO LEÍDA`. | Android físico (Wi-Fi LAN) | ![CP-01 Registro](img/01_register_user_escom_azul.jpg) ![CP-01 Envío](img/06_admin_send_single_recipient.jpg) |
| **CP-02** | Condición Límite / Alterna | Credenciales incorrectas, timeout de red y reintento duplicado (`Idempotency-Key`). | Errores claros sin cierres inesperados; reintento responde `"NO se duplicó"`. | Android físico (Wi-Fi LAN) | ![CP-02 Login](img/02_login_error_ipn_guinda.jpg) ![CP-02 Idempotencia](img/08_admin_send_all_and_idempotency.jpg) |
| **CP-03** | Regresión (Práctica 2) | Crear, completar y consultar tareas personales en **Tareas P2**. | Cada cuenta solo ve y gestiona sus propias tareas bajo `/users/{uid}/tasks`. | Android físico (Wi-Fi LAN) | ![CP-03 Tareas](img/05_tasks_p2_uid_isolation.jpg) |
| **CP-04** | Seguridad / Autorización | Intento real de autoasignar `role="admin"` y leer perfil ajeno (`uid_other_account_probe`). | Firestore Rules rechaza ambos intentos (`PERMISSION_DENIED`) y el historial distingue `UNREAD`. | Android físico + Emulador Rules | ![CP-04 Seguridad](img/03_security_probe_firestore_rejected.jpg) ![CP-04 Auditoría](img/09_admin_dispatch_audit_history.jpg) |
| **CP-05** | Accesibilidad | Temas institucionales contrastados, modo claro/oscuro, áreas táctiles ≥ 48dp y scroll completo. | Controles legibles sin recortes tanto en modo claro como oscuro. | Android físico | ![CP-05 Claro](img/05_tasks_p2_uid_isolation.jpg) ![CP-05 Oscuro](img/10_user_inbox_history.jpg) |
| **CP-06** | Compatibilidad / Entorno | Alternancia entre **Tema Guinda IPN** y **Tema Azul ESCOM**, modo Claro/Oscuro y diagnóstico de red. | Temas cambian al vuelo; tolera timeout de backend sin crashear. | Android físico + CI `macos-15` | ![CP-06 Guinda](img/02_login_error_ipn_guinda.jpg) ![CP-06 Timeout](img/04_security_probe_backend_timeout_diag.jpg) |

---

## 3. Matriz Específica de Evidencias Requeridas por Práctica 7

> [!NOTE]
> **Distinción obligatoria de entorno:** Las capturas en `docs/img/` corresponden a ejecución en **dispositivo físico Android (Wi-Fi LAN)**. Las pruebas de reglas Firestore (`6/6`) y lógica de backend (`12/12`) se ejecutaron localmente en Emulador/Pytest; la verificación iOS está automatizada en CI (`macos-15` `compileKotlinIosSimulatorArm64`) y documentada en `mobile-kmp/iosApp/README_IOS.md` por ausencia de hardware macOS/iPhone local.

### Ejercicio 1 — Autenticación, Perfiles y Autorización Segura

| # | Prueba Específica | Cuenta(s) | Estado / Verificación | Evidencia |
| :-: | :--- | :--- | :--- | :---: |
| E1-1 | Registro de cuentas (`user` inicial) | `correousuario1`, `correousuario2`, `aragon.martinez.manuel.2004` | Verificado en dispositivo físico Android | ![E1-1](img/01_register_user_escom_azul.jpg) |
| E1-2 | Ingreso incorrecto (credenciales inválidas) | `correousuario1` | Verificado en dispositivo físico Android | ![E1-2](img/02_login_error_ipn_guinda.jpg) |
| E1-3 | Asignación de rol `admin` vía Admin SDK (`set_admin_role.py`) | `aragon.martinez.manuel.2004@gmail.com` | Verificado en servidor confiable (`role: 'admin', admin: True`) y reflejado en Panel Admin | ![E1-3](img/06_admin_send_single_recipient.jpg) |
| E1-4 | **Intento real de autoasignación de rol y acceso a otro perfil** | `correousuario1` → `uid_other_account_probe` | **RECHAZADO** (`PERMISSION_DENIED`) en Firestore Rules y Emulador (`6/6`), más backend `pytest` (`12/12`) | ![E1-4](img/03_security_probe_firestore_rejected.jpg) |
| E1-5 | Diagnóstico de red / tolerancia a fallo de backend | `correousuario1` | Sin cierres inesperados ante timeout previo a apertura de firewall | ![E1-5](img/04_security_probe_backend_timeout_diag.jpg) |
| E1-6 | Tareas personales P2 aisladas por UID | `correousuario1` | Verificado en dispositivo físico Android (`/users/fa6Y4q8S.../tasks`) | ![E1-6](img/05_tasks_p2_uid_isolation.jpg) |

### Ejercicio 2 — Envío y Recepción de Notificaciones Push (FCM / APNs)

| # | Prueba Específica | Estado / Verificación | Evidencia |
| :-: | :--- | :--- | :---: |
| E2-1 | Envío a **1 destinatario** (`single`) | Verificado en dispositivo físico Android + backend Flask | ![E2-1](img/06_admin_send_single_recipient.jpg) |
| E2-2 | Envío a **varios destinatarios** (`multiple`) | Verificado en dispositivo físico Android + backend Flask | ![E2-2](img/07_admin_send_multiple_recipients.jpg) |
| E2-3 | Envío a **todos los autorizados** (`all`) y **reintento idempotente** | Verificado: segundo envío con mismo ID responde `"NO se duplicó"` | ![E2-3](img/08_admin_send_all_and_idempotency.jpg) |
| E2-4 | Auditoría de envíos y separación `ACCEPTED_BY_FCM` vs `Lectura=UNREAD` | Verificado en Panel Admin y `pytest` | ![E2-4](img/09_admin_dispatch_audit_history.jpg) |
| E2-5 | Bandeja `Avisos` del usuario con historial sincronizado | Verificado en dispositivo físico Android (`NO LEÍDA`) | ![E2-5](img/10_user_inbox_history.jpg) |
| E2-6 | Validación deep-link sesión inválida, sync offline, token rotation y cambio de cuenta | Verificado en `commonTest` (`CloudDomainLogicTest`) y `pytest` (`12/12`); pruebas de entrega push en tray requieren token FCM registrado tras re-login con puerto 5000 abierto | Ver `backend/tests/` y `commonTest/` |
