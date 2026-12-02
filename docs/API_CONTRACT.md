# Contrato del Backend Confiable (REST API v1)

Base URL local:
- **Emulador Android**: `http://10.0.2.2:5000`
- **Simulador iOS / Host local**: `http://127.0.0.1:5000`
- **Dispositivo físico en red LAN**: `http://<IP_LOCAL_DE_TU_PC>:5000`

Todos los endpoints protegidos requieren el encabezado:
```http
Authorization: Bearer <FIREBASE_ID_TOKEN>
```
El servidor valida el token con `firebase_admin.auth.verify_id_token(token, check_revoked=True)` y comprueba el rol exclusivamente desde los **Custom Claims** firmados (`role == "admin"` o `admin == true`).

---

## Catálogo de Endpoints

| Método | Ruta | Auth | Rol Requerido | Códigos HTTP | Descripción |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/health` | No | Público | `200` | Verifica estado del servicio y modo Firebase. |
| `GET` | `/api/v1/auth/me` | Sí | Cualquiera | `200`, `401` | Devuelve `uid`, `email`, `role` e `isAdmin` verificados. |
| `GET` | `/api/v1/users/<uid>` | Sí | Propio UID o Admin | `200`, `401`, `403`, `404` | Consulta perfil propio (o vista mínima si es admin). Rechaza acceso cruzado con `403`. |
| `PATCH` | `/api/v1/users/<uid>` | Sí | Solo propio UID | `200`, `400`, `401`, `403` | Actualiza solo campos permitidos (`displayName`, `phone`, `academicGroup`, `themePreference`, `darkModePreference`). Rechaza `role`/`admin` con `403 PRIVILEGE_ESCALATION_BLOCKED`. |
| `GET` | `/api/v1/admin/users` | Sí | Admin (Custom Claim) | `200`, `401`, `403` | Lista mínima de usuarios activos autorizados para envío de notificaciones (`uid`, `displayName`, `email`, `role`, `status`, `activeDeviceCount`). |
| `POST` | `/api/v1/admin/users/<uid>/role` | Sí | Admin (Custom Claim) | `200`, `400`, `401`, `403` | Asigna Custom Claim (`user`/`admin`) vía Admin SDK. |
| `POST` | `/api/v1/devices/register` | Sí | Cualquiera | `200`, `400`, `401` | Registra/renueva token FCM del dispositivo y lo **desvincula de cualquier otra cuenta previa**. |
| `POST` | `/api/v1/devices/unregister` | Sí | Cualquiera | `200`, `401` | Desvincula el dispositivo/token al cerrar sesión. |
| `POST` | `/api/v1/admin/notifications/send` | Sí | Admin (Custom Claim) | `201`, `200`, `400`, `401`, `403` | Envía notificación push vía FCM Admin SDK con idempotencia (`Idempotency-Key` / `notificationId`), persistencia en historial y limpieza de tokens inválidos. |
| `GET` | `/api/v1/admin/notifications` | Sí | Admin (Custom Claim) | `200`, `401`, `403` | Historial maestro de envíos con resultados por destinatario. |
| `GET` | `/api/v1/notifications/inbox` | Sí | Cualquiera | `200`, `401` | Historial personal de notificaciones del UID autenticado. |
| `GET` | `/api/v1/notifications/inbox/<id>` | Sí | Propio UID | `200`, `400`, `401`, `404` | Valida existencia y propiedad del `notificationId` antes de navegar desde deep link. |
| `POST` | `/api/v1/notifications/inbox/<id>/read` | Sí | Propio UID | `200`, `400`, `401`, `404` | Registra confirmación real de lectura del usuario (`readStatus = "READ"`, `readAt`). |

---

## Ejemplos JSON de Peticiones y Respuestas

### 1. Envío de Notificación Push (`POST /api/v1/admin/notifications/send`)

**Headers:**
```http
Authorization: Bearer <ADMIN_FIREBASE_ID_TOKEN>
Idempotency-Key: notif_7cv4_aviso_001
Content-Type: application/json
```

**Request Body:**
```json
{
  "notificationId": "notif_7cv4_aviso_001",
  "targetType": "multiple",
  "recipientUids": ["uid_user_a", "uid_user_b"],
  "title": "Aviso Práctica 7 - 7CV4",
  "body": "La revisión en laboratorio inicia a las 10:00 h."
}
```

**Response (`201 Created` — primer envío):**
```json
{
  "deduplicated": false,
  "notification": {
    "notificationId": "notif_7cv4_aviso_001",
    "targetType": "multiple",
    "recipientUids": ["uid_user_a", "uid_user_b"],
    "title": "Aviso Práctica 7 - 7CV4",
    "body": "La revisión en laboratorio inicia a las 10:00 h.",
    "status": "PROCESSED",
    "summary": {
      "totalRecipients": 2,
      "acceptedByFcmRecipients": 2,
      "totalTokensAttempted": 3,
      "invalidTokensCleaned": 1,
      "note": "ACCEPTED_BY_FCM indicates handoff to FCM transport, NOT user delivery or read confirmation."
    },
    "recipientResults": {
      "uid_user_a": {
        "uid": "uid_user_a",
        "deliveryStatus": "ACCEPTED_BY_FCM",
        "readStatus": "UNREAD",
        "acceptedTokens": 1,
        "invalidTokensCleaned": 0,
        "failedTokens": 0
      },
      "uid_user_b": {
        "uid": "uid_user_b",
        "deliveryStatus": "ACCEPTED_BY_FCM",
        "readStatus": "UNREAD",
        "acceptedTokens": 1,
        "invalidTokensCleaned": 1,
        "failedTokens": 0
      }
    }
  }
}
```

**Response (`200 OK` — reintento con mismo `Idempotency-Key`):**
```json
{
  "deduplicated": true,
  "notification": {
    "notificationId": "notif_7cv4_aviso_001",
    "status": "PROCESSED"
  }
}
```

### 2. Rechazo de Autoasignación de Rol (`PATCH /api/v1/users/<uid>`)

**Request Body (usuario normal intentando escalar privilegios):**
```json
{
  "role": "admin"
}
```

**Response (`403 Forbidden`):**
```json
{
  "error": "PRIVILEGE_ESCALATION_BLOCKED",
  "message": "Modification of protected fields is forbidden from clients: role"
}
```
