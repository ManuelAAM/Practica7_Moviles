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
| **CP-01** | Ruta Feliz | Registro, login, edición de perfil autorizado, envío push admin y recepción con confirmación de lectura. | El usuario recibe el aviso, el estado cambia de `UNREAD` a `READ` solo al confirmarlo, y el historial coincide con Firestore. | Android físico + iOS | `![CP-01](img/cp01_happy_path.png)` |
| **CP-02** | Condición Límite / Alterna | Credenciales incorrectas, payload con datos sensibles, reintento duplicado (`Idempotency-Key`), permiso denegado. | Errores claros sin cierres inesperados; reintento no duplica; con permiso denegado el historial in-app sigue disponible. | Android físico + iOS | `![CP-02](img/cp02_edge_cases.png)` |
| **CP-03** | Regresión (Práctica 2) | Crear, completar y eliminar tareas personales en pestaña **Tareas P2** con dos cuentas distintas. | Cada cuenta solo ve y gestiona sus propias tareas bajo `/users/{uid}/tasks` sin mezclar datos. | Android físico + iOS | `![CP-03](img/cp03_tasks_regression.png)` |
| **CP-04** | Navegación y Ciclo de Vida | Minimizar (Home), recibir push en segundo plano, tocar notificación para abrir detalle; probar apertura con sesión inválida. | Con sesión válida abre el detalle; con sesión inválida o cuenta distinta bloquea acceso y solicita login. | Android físico + iOS | `![CP-04](img/cp04_lifecycle_deeplink.png)` |
| **CP-05** | Accesibilidad | Escala de fuente del sistema al 130%–150%, áreas táctiles ≥ 48dp, `contentDescription` en iconos y contraste WCAG AA. | Ningún texto ni botón se recorta; pantallas hacen scroll limpio; controles accesibles en ambos temas. | Android físico + iOS | `![CP-05](img/cp05_accessibility.png)` |
| **CP-06** | Compatibilidad / Entorno | Cambio entre **Tema Guinda IPN** y **Tema Azul ESCOM**, modo Claro/Oscuro, modo avión (offline) y reconexión. | Temas cambian al vuelo y se persisten; modo offline muestra copia local y sincroniza lecturas al reconectar. | Android físico vs Emulador / iOS | `![CP-06](img/cp06_themes_offline.png)` |

---

## 3. Matriz Específica de Evidencias Requeridas por Práctica 7

> [!NOTE]
> **Distinción obligatoria de entorno:** En cada captura final indica claramente si se ejecutó en **Dispositivo Físico** o **Emulador / Simulador**, versión de SO y soporte de hardware (ej. Google Play Services en Android; Simulador vs iPhone físico con APNs `.p8` en iOS).

### Ejercicio 1 — Autenticación, Perfiles y Autorización Segura (2 Cuentas Normales + 1 Admin)

| # | Prueba Específica | Cuenta(s) | Resultado Esperado | Android (Dispositivo/Emulador) | iOS (Dispositivo/Simulador) |
| :-: | :--- | :--- | :--- | :---: | :---: |
| E1-1 | Registro de 2 cuentas normales y 1 admin | `usuario1`, `usuario2`, `admin` | Cuentas creadas con UID único y rol inicial `user` | `![E1-1 Android](img/e1_01_register_android.png)` | `![E1-1 iOS](img/e1_01_register_ios.png)` |
| E1-2 | Ingreso incorrecto (credenciales inválidas) | `usuario1` | Mensaje de error controlado, sin crash | `![E1-2 Android](img/e1_02_bad_login_android.png)` | `![E1-2 iOS](img/e1_02_bad_login_ios.png)` |
| E1-3 | Restauración de contraseña | `usuario1` | Envío confirmado vía Firebase Auth | `![E1-3 Android](img/e1_03_reset_android.png)` | `![E1-3 iOS](img/e1_03_reset_ios.png)` |
| E1-4 | Consulta y edición de perfil autorizado | `usuario1` | Actualiza nombre/teléfono/grupo/tema sin tocar `role` | `![E1-4 Android](img/e1_04_profile_edit_android.png)` | `![E1-4 iOS](img/e1_04_profile_edit_ios.png)` |
| E1-5 | Asignación de rol `admin` vía Admin SDK CLI | `admin` | Custom claim `{role: "admin", admin: true}` verificado tras refresh | `![E1-5 CLI](img/e1_05_admin_custom_claim.png)` | N/A (Servidor confiable) |
| E1-6 | **Intento real de autoasignación de rol y acceso a otro perfil** | `usuario1` → `usuario2` | **RECHAZADO** por Firestore Rules (`PERMISSION_DENIED`) y Backend (`403`) | `![E1-6 Android](img/e1_06_security_denied_android.png)` | `![E1-6 iOS](img/e1_06_security_denied_ios.png)` |
| E1-7 | Cierre de sesión seguro | `usuario1` | Desvincula dispositivo, rota token y limpia caché local | `![E1-7 Android](img/e1_07_logout_android.png)` | `![E1-7 iOS](img/e1_07_logout_ios.png)` |

### Ejercicio 2 — Envío y Recepción de Notificaciones Push (FCM / APNs)

| # | Prueba Específica | Resultado Esperado | Android (Dispositivo/Emulador) | iOS (Dispositivo/Simulador) |
| :-: | :--- | :--- | :---: | :---: |
| E2-1 | Envío a **1 destinatario** (`single`) | Solo el destinatario seleccionado recibe push e inbox | `![E2-1 Android](img/e2_01_send_single_android.png)` | `![E2-1 iOS](img/e2_01_send_single_ios.png)` |
| E2-2 | Envío a **varios destinatarios** (`multiple`) | Destinatarios seleccionados reciben push; reporte individual por UID | `![E2-2 Android](img/e2_02_send_multi_android.png)` | `![E2-2 iOS](img/e2_02_send_multi_ios.png)` |
| E2-3 | Envío a **todos los autorizados** (`all`) | Todos los activos reciben; cuentas deshabilitadas excluidas | `![E2-3 Android](img/e2_03_send_all_android.png)` | `![E2-3 iOS](img/e2_03_send_all_ios.png)` |
| E2-4 | **Permiso denegado / revocado** | Sin crashes; historial dentro de la app sigue accesible | `![E2-4 Android](img/e2_04_perm_denied_android.png)` | `![E2-4 iOS](img/e2_04_perm_denied_ios.png)` |
| E2-5 | **Primer plano y segundo plano** | Banner en primer plano; notificación de sistema en segundo plano | `![E2-5 Android](img/e2_05_fg_bg_android.png)` | `![E2-5 iOS](img/e2_05_fg_bg_ios.png)` |
| E2-6 | **Apertura con sesión inválida** | `DeepLinkSecurityGuard` bloquea navegación y exige login | `![E2-6 Android](img/e2_06_invalid_session_android.png)` | `![E2-6 iOS](img/e2_06_invalid_session_ios.png)` |
| E2-7 | **Modo sin red y reconexión** | Historial local consultable offline; lecturas pendientes sincronizan al reconectar | `![E2-7 Android](img/e2_07_offline_sync_android.png)` | `![E2-7 iOS](img/e2_07_offline_sync_ios.png)` |
| E2-8 | **Reintento duplicado (Idempotencia)** | Segundo envío con mismo ID retorna `deduplicated: true` (0 envíos extra) | `![E2-8 Android](img/e2_08_idempotency_android.png)` | `![E2-8 iOS](img/e2_08_idempotency_ios.png)` |
| E2-9 | **Renovación de token FCM** | Nuevo token registrado; tokens inválidos eliminados automáticamente | `![E2-9 Android](img/e2_09_token_rotation_android.png)` | `![E2-9 iOS](img/e2_09_token_rotation_ios.png)` |
| E2-10 | **Cambio de cuenta en el mismo teléfono** | Cuenta B NO recibe push ni ve caché privada de Cuenta A | `![E2-10 Android](img/e2_10_account_switch_android.png)` | `![E2-10 iOS](img/e2_10_account_switch_ios.png)` |
