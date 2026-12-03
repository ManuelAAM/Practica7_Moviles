# Guía de Configuración Firebase (Plan Gratuito Spark) y Reproducción de Pruebas

> [!IMPORTANT]
> **Sin Plan de Pago Requerido:** Esta arquitectura utiliza **Firebase Authentication**, **Cloud Firestore** y **Firebase Cloud Messaging (FCM)** junto con el **backend Flask Dockerizado** (Firebase Admin SDK), por lo que opera al 100% dentro del **plan gratuito Spark de Firebase** sin necesidad de habilitar facturación ni Cloud Functions de pago.

## 1. Configuración en Firebase Console (Sin subir secretos al repositorio)

1. Crea un proyecto en [Firebase Console](https://console.firebase.google.com/) (ej. `escom-practica7-7cv4`).
2. **Authentication → Sign-in method**: habilita **Email/Password**.
3. **Cloud Firestore**: crea la base de datos y publica las reglas de `firebase/firestore.rules`:
   - Desde consola (pegando `firebase/firestore.rules`) o con `firebase deploy --only firestore:rules`.
4. **Registrar App Android**:
   - Package name: `mx.ipn.escom.practica7`
   - Descarga `google-services.json` y colócalo en `mobile-kmp/composeApp/google-services.json` (ignorado por `.gitignore`).
5. **Registrar App iOS**:
   - Bundle ID: `mx.ipn.escom.practica7`
   - Descarga `GoogleService-Info.plist` y colócalo en `mobile-kmp/iosApp/iosApp/GoogleService-Info.plist` (ignorado por `.gitignore`).
   - *(Solo para APNs real en iPhone físico)*: sube tu APNs Auth Key `.p8` en **Project Settings → Cloud Messaging → Apple app configuration** (nunca en el repo).
6. **Cuenta de Servicio para el Backend (Admin SDK)**:
   - Ve a **Project Settings → Service accounts → Generate new private key**.
   - Guarda el archivo JSON **fuera del repositorio** (por ejemplo, `../secrets/serviceAccountKey.json`).

## 2. Levantar el Backend Confiable con Docker

```bash
cd backend
cp .env.example .env
# Edita .env y define:
# FIREBASE_MODE=production
# FIREBASE_PROJECT_ID=<tu-project-id>
# FIREBASE_SERVICE_ACCOUNT_HOST_PATH=C:/ruta/segura/fuera/del/repo/serviceAccountKey.json

docker compose up --build
```

Verifica salud del backend:
```bash
curl http://127.0.0.1:5000/api/v1/health
```

## 3. Crear las 3 Cuentas de Prueba y Asignar Rol Administrador Seguro

1. Desde la app móvil (pestaña **Registrarse**), crea 3 cuentas:
   - **Cuenta Normal 1**: `usuario1.p7@escom.test`
   - **Cuenta Normal 2**: `usuario2.p7@escom.test`
   - **Cuenta Administradora**: `admin.p7@escom.test`
2. Asigna el rol `admin` a la tercera cuenta desde el entorno confiable (NO desde la app ni con contraseña maestra):
   ```bash
   cd backend
   set GOOGLE_APPLICATION_CREDENTIALS=C:\ruta\segura\serviceAccountKey.json
   python scripts/set_admin_role.py --email admin.p7@escom.test --role admin
   ```
3. En la app móvil, con la cuenta `admin.p7@escom.test` abierta, pulsa **"Refrescar rol/token"** en Perfil (o cierra e inicia sesión nuevamente). El ID token incluirá el custom claim `{ "role": "admin", "admin": true }` y se habilitará el **Panel Admin**.

## 4. Guía de Reproducción de Mensajes Push y Escenarios de Seguridad

1. **Autoasignación de rol y acceso a otro perfil (Rechazados)**:
   - Inicia sesión con `usuario1.p7@escom.test`.
   - Ve a **Perfil y Seguridad**, ingresa el UID de `usuario2.p7@escom.test` en el campo del **Laboratorio de Verificación de Seguridad** y pulsa **"Probar autoasignación de rol y acceso a otro perfil"**.
   - Confirma los 4 resultados `[RECHAZADO OK]` (Firestore Rules + Backend Flask).
2. **Envío a 1, varios y todos los autorizados**:
   - Inicia sesión con `admin.p7@escom.test` en un dispositivo/emulador y con `usuario1` / `usuario2` en otro.
   - Envía 1 notificación en modo **Un usuario**, 1 en **Varios usuarios** y 1 en **Todos los autorizados**.
3. **Primer plano, segundo plano y apertura**:
   - Con `usuario1` en pantalla activa → verifica el banner en primer plano y la actualización del historial.
   - Envía la app de `usuario1` a segundo plano (Home) → envía otra notificación → toca la notificación en la barra del sistema → verifica que abre directamente el detalle tras validar ID y sesión.
4. **Apertura con sesión inválida**:
   - Con la app en segundo plano, cierra sesión o ingresa un `notificationId` ajeno en el validador de Deep Link → verifica el bloqueo explícito `"Apertura bloqueada..."`.
5. **Reintento / Duplicado (Idempotencia)**:
   - En el Panel Admin pulsa **"Probar Reintento"** dos veces seguidas con el mismo `notificationId` estable → el primer envío responde `201`, el segundo responde `200` con `deduplicated: true` y el destinatario recibe **solo 1 mensaje**.
6. **Permiso denegado**:
   - Niega o revoca el permiso de notificaciones desde Ajustes → confirma que la app NO crashea y que el historial in-app sigue mostrando todos los avisos sincronizados.
7. **Modo offline y reconexión**:
   - Activa Modo Avión → consulta el historial (muestra copia local) y marca un aviso como leído → desactiva Modo Avión → confirma la sincronización automática y confirmación de lectura en el servidor.
8. **Renovación de token y cambio de cuenta**:
   - En `usuario1`, pulsa **"Rotar token FCM"** → confirma registro del nuevo token.
   - Pulsa **"Cerrar sesión"** en `usuario1` e inicia sesión con `usuario2` en el **mismo teléfono**.
   - Envía una notificación dirigida **solo** a `usuario1` → confirma que `usuario2` NO recibe la notificación ni ve el historial privado de `usuario1`.
