# Arquitectura Móvil / Servidor — Práctica 7

## 1. Visión General del Ecosistema

La solución separa estrictamente la lógica de negocio multiplataforma (**KMP `commonMain`**), los adaptadores nativos por sistema operativo (**`androidMain`** e **`iosMain` + `iosApp` Swift**), las reglas de seguridad de base de datos (**`firestore.rules`**) y el servidor confiable con **Firebase Admin SDK** (**`backend/` Dockerizado**).

```mermaid
flowchart LR
    subgraph Mobile["Cliente Móvil KMP (Android API 24+ / iOS 15+)"]
        UI["Compose Multiplatform UI\n(IPN Guinda / ESCOM Azul · Claro/Oscuro)"]
        Core["commonMain Domain & Sync\n(Validators, DeepLinkSecurityGuard, Offline Sync)"]
        AndAdapter["androidMain\nFirebase Android SDK + FCM + POST_NOTIFICATIONS"]
        IosAdapter["iosMain + Swift iosApp\nFirebase iOS SDK + APNs/FCM + UNUserNotificationCenter"]
        UI --> Core
        Core --> AndAdapter
        Core --> IosAdapter
    end

    subgraph Firebase["Infraestructura Firebase (Spark Plan)"]
        Auth["Firebase Authentication\n(ID Token + Custom Claims)"]
        FS["Cloud Firestore\n(firestore.rules estrictas por UID y claim admin)"]
        FCM["Firebase Cloud Messaging\n(Android directo / iOS vía APNs)"]
    end

    subgraph Server["Backend Confiable (Docker Flask + Admin SDK)"]
        API["Flask REST API (/api/v1/*)"]
        Guard["verify_id_token(check_revoked=True)\n& Custom Claims Guard"]
        NotifSvc["NotificationService\n(Idempotencia + Lotes <=500 + Limpieza tokens)"]
        CLI["scripts/set_admin_role.py\n(Asignación segura de Custom Claims)"]
        API --> Guard --> NotifSvc
    end

    AndAdapter --> Auth
    IosAdapter --> Auth
    AndAdapter --> FS
    IosAdapter --> FS
    Core -->|"HTTPS/REST + Bearer Firebase ID Token"| API
    NotifSvc -->|"Admin SDK"| FS
    NotifSvc -->|"send_each_for_multicast"| FCM
    FCM -->|"Push remoto"| AndAdapter
    FCM -->|"vía APNs"| IosAdapter
    CLI -->|"set_custom_user_claims"| Auth
```

## 2. Separación: Reutilizado (Práctica 2) vs Nuevo (Práctica 7)

| Componente | Origen | Detalle |
| :--- | :--- | :--- |
| Backend Python Flask + Docker (`Dockerfile`, `docker-compose.yml`) | **Reutilizado y evolucionado de Práctica 2** | Se conservó el patrón de contenedorización Flask + variables `.env`, reemplazando sesiones locales por verificación criptográfica de **Firebase ID Tokens** y **Firebase Admin SDK** (`auth`, `firestore`, `messaging`). |
| Módulo de Tareas Personales (`TasksScreen` / CRUD de tareas) | **Reutilizado y migrado de Práctica 2** | Se conservó el CRUD de tareas del usuario, migrado a Cloud Firestore bajo `/users/{uid}/tasks/{taskId}` con aislamiento estricto por UID validado. |
| Arquitectura KMP (`commonMain` / `androidMain` / `iosMain` + `iosApp`) | **Nuevo (Práctica 7)** | UI compartida en Compose Multiplatform con **Tema Guinda IPN** y **Tema Azul ESCOM**, modo claro/oscuro y adaptadores nativos para Android e iOS. |
| Firebase Auth + Custom Claims + `firestore.rules` + Laboratorio de Seguridad | **Nuevo (Práctica 7)** | Registro, login, recuperación, cierre seguro, perfiles con campos editables acotados, roles por custom claims vía Admin SDK y pruebas reales de rechazo. |
| Panel Admin FCM + Idempotencia + Historial Offline + Ciclo de Vida de Tokens | **Nuevo (Práctica 7)** | Envío a uno/varios/todos, persistencia con `notificationId` estable, limpieza de tokens inválidos, cambio de cuenta sin fuga privada, deep-link validation y sincronización offline-first. |

## 3. Flujo de Envío Push Idempotente y Privacidad

```mermaid
sequenceDiagram
    participant Admin as App Admin (Custom Claim admin=true)
    participant API as Flask Backend (Admin SDK)
    participant DB as Cloud Firestore
    participant FCM as FCM / APNs
    participant User as App Destinatario (Android/iOS)

    Admin->>API: POST /api/v1/admin/notifications/send (Bearer ID Token + Idempotency-Key)
    API->>API: verify_id_token(check_revoked=True) + verificar claim admin
    API->>DB: Consultar /notifications/{notificationId}
    alt Ya existe (Reintento)
        API-->>Admin: 200 OK { deduplicated: true } (0 envíos FCM)
    else Nuevo envío
        API->>DB: Guardar /notifications/{id} y /users/{uid}/inbox/{id} (readStatus=UNREAD)
        API->>FCM: send_each_for_multicast(tokens<=500, payload sin secretos)
        FCM-->>API: Respuesta por token (ACCEPTED_BY_FCM | UNREGISTERED | ERROR)
        API->>DB: Eliminar tokens UNREGISTERED y actualizar deliveryStatus (readStatus sigue UNREAD)
        API-->>Admin: 201 Created con resultados por destinatario
        FCM-->>User: Notificación push (primer plano / segundo plano)
        User->>API: POST /api/v1/notifications/inbox/{id}/read (solo cuando el usuario abre/confirma)
    end
```

## 4. Estrategia de Historial Local Offline y Sincronización

1. **Almacenamiento por UID**: cada cuenta guarda su copia local bajo claves aisladas (`inbox_<uid>`, `pending_reads_<uid>` en `SharedPreferences` en Android y `NSUserDefaults` en iOS).
2. **Lectura sin conexión**: si `NetworkConnectivityGateway` detecta falta de red o falla el fetch remoto, `NotificationSyncEngine` sirve instantáneamente el historial cacheado del UID activo e indica visualmente el modo sin red.
3. **Cola de lecturas pendientes (`pendingReadIds`)**: si el usuario marca una notificación como leída estando sin red, se actualiza localmente de inmediato y el ID se encola; al detectar reconexión (`isOnlineFlow`), el motor reenvía los `POST .../read` al servidor y reconcilia el estado final por `notificationId` (evitando duplicados).
4. **Cierre de sesión y cambio de cuenta**: al ejecutar `signOut()`:
   - Se llama a `/api/v1/devices/unregister` en el backend.
   - Se borra/rota el token FCM en el dispositivo (`deleteToken()`).
   - Se elimina por completo la caché local del UID saliente (`clearUserCache(uid)`).
   - Además, cuando una cuenta nueva inicia sesión en el mismo teléfono, `/api/v1/devices/register` desvincula ese `fcmToken` de cualquier cuenta anterior antes de asignarlo a la cuenta actual.

## 5. Bibliotecas y Versiones Utilizadas

| Capa | Biblioteca / Herramienta | Versión | Propósito |
| :--- | :--- | :--- | :--- |
| KMP / Lenguaje | Kotlin Multiplatform | `2.3.20` | Código compartido Android + iOS |
| UI Compartida | Compose Multiplatform (Material 3) | `1.10.3` | Interfaz declarativa accesible |
| Red KMP | Ktor Client (`core`, `okhttp`, `darwin`, `json`) | `3.1.2` | Consumo REST del backend confiable |
| Asincronía / JSON | `kotlinx-coroutines` / `kotlinx-serialization` | `1.10.2` / `1.8.1` | Concurrencia y serialización segura |
| Android Firebase | Firebase Android BoM (`auth`, `firestore`, `messaging`) | `33.10.0` | Auth, Firestore y FCM nativos Android |
| iOS Firebase | `firebase-ios-sdk` (SPM: Core, Auth, Firestore, Messaging) | `11.10.0+` | Auth, Firestore y FCM/APNs nativos iOS |
| Build Android | Gradle / Android Gradle Plugin | `9.3.1` / `8.13.2` | Compilación Android API 24+ (target 35) |
| Backend Confiable | Python / Flask / `firebase-admin` / Gunicorn | `3.12` / `3.1.0` / `6.7.0` / `23.0.0` | Verificación ID Token, Custom Claims y FCM |
| Pruebas Reglas | Node.js / `@firebase/rules-unit-testing` / `firebase-tools` | `20+` / `3.0.4` | Validación de `firestore.rules` en emulador |

## 6. Diferencias Reales de Hardware y Entrega Push (Android vs iOS)

| Aspecto | Android (API 24+) | iOS (iOS 15+) |
| :--- | :--- | :--- |
| Transporte Push | FCM directo sobre Google Play Services. | Backend → FCM → **APNs (Apple Push Notification service)** → Dispositivo. |
| Permiso | Runtime `POST_NOTIFICATIONS` obligatorio desde Android 13 (API 33+). | `UNUserNotificationCenter.requestAuthorization` obligatorio en todas las versiones iOS 15+. |
| Simulador vs Dispositivo Real | Emulador con **Google Play Image** sí puede recibir FCM real; emulador AOSP sin Play Services no recibe push (la app cae a historial in-app). | **Simulador iOS** ejecuta Auth, Firestore, UI y envío admin, pero **APNs remoto real exige iPhone físico + llave `.p8` de Apple Developer**. |
| App Detenida / Ahorro de Energía | En modo **Doze / App Standby** o si el usuario hizo *Force Stop*, FCM puede diferir o no entregar hasta reabrir la app. No se garantiza entrega instantánea en todos los estados. | Si el usuario hace **Force-Quit** deslizando la app, iOS no ejecuta handlers en segundo plano; la alerta visible depende de APNs y el historial se sincroniza al reabrir. |
