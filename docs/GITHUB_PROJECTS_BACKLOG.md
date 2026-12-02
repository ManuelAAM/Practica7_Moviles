# Backlog GitHub Projects & Gestión Ágil — Práctica 7

> [!NOTE]
> Las estimaciones en puntos de historia (Fibonacci: 1, 2, 3, 5, 8) representan **complejidad relativa**, NO horas de trabajo ni calificación individual.

## Datos del Sprint
- **Iteración:** Sprint 7 (Semana 26 nov – 03 dic 2026)
- **Objetivo del Sprint (Sprint Goal):** Integrar autenticación segura con Firebase Auth + Custom Claims, aislamiento de perfiles en Firestore con reglas verificadas y envío/recepción de notificaciones push FCM/APNs mediante backend confiable en una aplicación KMP (Android e iOS) con historial offline y CI sin secretos.

---

## Historias de Usuario y Criterios de Aceptación

| ID | Historia de Usuario | Prioridad | Puntos | Estado | Iteración | Criterios de Aceptación |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| **US-01** | Como estudiante quiero registrarme, iniciar/cerrar sesión y recuperar contraseña con Firebase Auth para proteger mis datos personales por UID. | P0 (Alta) | 3 | Done | Sprint 7 | Registro con rol `user`, manejo de errores de credenciales, restauración de clave por correo, cierre con limpieza de caché/token. |
| **US-02** | Como usuario normal quiero consultar y editar solo los campos autorizados de mi perfil sin poder escalar privilegios ni ver perfiles ajenos. | P0 (Alta) | 5 | Done | Sprint 7 | `firestore.rules` + backend rechazan `role="admin"` y lectura/escritura cruzada con `PERMISSION_DENIED`/`403`; demostrado con emulador y app. |
| **US-03** | Como administrador verificado por Custom Claims quiero enviar notificaciones push a uno, varios o todos los usuarios autorizados sin duplicar en reintentos. | P0 (Alta) | 8 | Done | Sprint 7 | `scripts/set_admin_role.py` asigna custom claim; endpoint `/api/v1/admin/notifications/send` valida claim, soporta `Idempotency-Key`, limpia tokens inválidos y separa aceptación FCM de lectura. |
| **US-04** | Como usuario móvil (Android/iOS) quiero recibir notificaciones en primer/segundo plano, navegar con validación de sesión y consultar historial sin red. | P0 (Alta) | 5 | Done | Sprint 7 | Primer plano con banner, segundo plano con `DeepLinkSecurityGuard`, permiso denegado conserva historial, cambio de cuenta desvincula token y caché, sincronización al reconectar. |
| **US-05** | Como usuario de ESCOM quiero alternar entre Tema Guinda IPN y Tema Azul ESCOM en modo claro/oscuro con controles accesibles. | P1 (Media) | 2 | Done | Sprint 7 | Paletas IPN/ESCOM con contraste AA, cambio claro/oscuro/sistema persistido, etiquetas semánticas y soporte de escala de fuente 130–150%. |
| **US-06** | Como equipo de ingeniería quiero CI automatizado con pruebas de backend, reglas Firestore en emulador y compilación KMP sin credenciales privadas. | P1 (Media) | 3 | Done | Sprint 7 | GitHub Actions en verde ejecutando `pytest`, `firebase emulators:exec`, `:composeApp:testDebugUnitTest`, `:composeApp:assembleDebug` y check iOS Kotlin/Native. |

---

## Revisión del Incremento (Sprint Review)
- **Trabajo completado:** Backend Dockerizado Flask + Firebase Admin SDK, script seguro de Custom Claims, `firestore.rules` con pruebas en emulador, app KMP (`commonMain`, `androidMain`, `iosMain` + `iosApp` Swift), CI sin secretos y documentación bilingüe.
- **Pendiente de verificación en hardware del estudiante:** Configuración de credenciales personales (`google-services.json`, `GoogleService-Info.plist`, `serviceAccountKey.json` fuera de Git) y captura de evidencias en dispositivo físico Android / entorno macOS-iOS.

## Mejora de Retrospectiva (Sprint Retrospective)
- **Qué funcionó bien:** Aplicar el patrón de adaptadores nativos en KMP junto con inyección de dependencias en el backend permitió validar el 100% de la lógica crítica (RBAC, idempotencia, tokens inválidos, offline sync y deep links) en CI sin exponer llaves privadas.
- **Acción de mejora para el próximo sprint:** Incorporar pruebas instrumentadas UI (Compose UI Test / XCUITest) automatizadas en el pipeline para validar contrastes y flujos visuales con escala de fuente al 150% antes de cada revisión entre pares.
