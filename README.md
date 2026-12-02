# INSTITUTO POLITÉCNICO NACIONAL
## Escuela Superior de Cómputo (ESCOM)
### Ingeniería en Sistemas Computacionales (Plan 2020)

---

| Campo | Detalle |
| :--- | :--- |
| **Unidad de Aprendizaje** | Desarrollo de aplicaciones móviles nativas |
| **Práctica** | **Práctica 7:** Desarrollo de una aplicación que consuma servicios de la nube |
| **Alumno** | Manuel Alejandro Aragón Martínez |
| **Boleta** | `2023630411` |
| **Grupo** | `7CV4` |
| **Semestre** | 2027-1 |
| **Profesor** | M. en C. Gabriel Hurtado Avilés |
| **Fecha de Entrega** | 03 de diciembre de 2026 |
| **Versión en Inglés** | [README.en.md](README.en.md) |

---

## 1. Objetivo y Alcance

Ampliar una aplicación móvil multiplataforma (**Kotlin Multiplatform + Compose Multiplatform**, objetivos **Android API 24+** e **iOS 15+**) integrando servicios en la nube con:
1. **Autenticación y autorización segura (Ejercicio 1):** Firebase Authentication (registro, inicio/cierre de sesión, recuperación y errores), perfiles y aislamiento por UID en Cloud Firestore, asignación segura de rol `admin` mediante **Firebase Admin SDK + Custom Claims** en entorno confiable, y **reglas estrictas** verificadas con rechazos reales ante intentos de escalamiento de privilegios y acceso a perfiles ajenos.
2. **Envío y recepción de notificaciones push (Ejercicio 2):** FCM en Android y FCM/APNs en iOS, panel de administrador para enviar a uno, varios o todos los usuarios autorizados pasando por un **backend Dockerizado confiable**, historial con ID estable e idempotencia ante reintentos, limpieza de tokens inválidos, distinción entre aceptación FCM y lectura del usuario, manejo de primer plano / segundo plano / apertura validada, cambio de cuenta sin fuga privada e **historial local consultable sin red**.
3. **Experiencia institucional y accesibilidad:** **Tema Guinda IPN** y **Tema Azul ESCOM**, modo Claro/Oscuro/Sistema, controles accesibles (≥ 48 dp, etiquetas semánticas, escala 130–150%) y gestión segura de permisos sin cierres inesperados.

---

## 2. Origen del Proyecto: Reutilizado vs. Aportaciones Nuevas

> [!NOTE]
> **Declaración de Base y Evolución:**
> Esta práctica evoluciona la arquitectura del servidor Dockerizado Flask y el módulo personal de Tareas de la **Práctica 2** (`Flask-Compose-Login-API`), separando explícitamente los componentes reutilizados de las nuevas implementaciones de servicios en la nube de la **Práctica 7**.

### Componentes Reutilizados y Evolucionados
| Archivo / Módulo | Origen | Adaptación en Práctica 7 |
| :--- | :--- | :--- |
| `backend/Dockerfile`, `backend/docker-compose.yml` | Práctica 2 (Backend Docker Flask) | Evolucionado a Python 3.12 con usuario no privilegiado, Gunicorn, healthcheck y montaje read-only de credenciales Admin SDK fuera del repositorio. |
| `TasksScreen` (`/users/{uid}/tasks`) | Práctica 2 (CRUD de Tareas) | Conserva el CRUD de tareas personales, ahora persistido en Cloud Firestore y aislado estrictamente por UID validado de Firebase Auth. |

### Archivos Nuevos Creados para Práctica 7
| Ruta | Propósito |
| :--- | :--- |
| `backend/app/providers.py`, `validators.py`, `services.py`, `server.py` | Backend confiable Flask + Firebase Admin SDK (`verify_id_token(check_revoked=True)`, Custom Claims, idempotencia, lotes FCM ≤ 500, limpieza de tokens inválidos, aislamiento de dispositivo en cambio de cuenta). |
| `backend/scripts/set_admin_role.py` | CLI confiable para asignar Custom Claims (`role: "admin"`, `admin: true`) sin contraseñas maestras en la app. |
| `backend/tests/test_backend_security_and_fcm.py` | Suite `pytest` (12 pruebas) con dobles de prueba sin credenciales privadas. |
| `firebase/firestore.rules` & `firebase/rules-tests/` | Reglas de seguridad Firestore y pruebas automatizadas en Firebase Local Emulator Suite (`demo-escom-practica7`). |
| `mobile-kmp/composeApp/src/commonMain/...` | Dominio KMP compartido, `NotificationValidators`, `DeepLinkSecurityGuard`, `NotificationSyncEngine` offline-first, `KtorCloudBackendGateway`, temas IPN/ESCOM y UI Compose Multiplatform. |
| `mobile-kmp/composeApp/src/androidMain/...` | Adaptadores nativos Android (`firebase-auth`, `firebase-firestore`, `firebase-messaging`, `AppFirebaseMessagingService`, `POST_NOTIFICATIONS`, `ConnectivityManager`). |
| `mobile-kmp/composeApp/src/iosMain/...` & `mobile-kmp/iosApp/...` | Puente Kotlin/Native + Swift (`AppDelegate`, `IosFirebaseNativeAdapter`, SPM `firebase-ios-sdk`, APNs `apnsToken`, `UNUserNotificationCenter`, `NWPathMonitor`). |
| `mobile-kmp/composeApp/src/commonTest/...` | Pruebas unitarias multiplataforma de validadores, deep links y sincronización offline. |
| `.github/workflows/ci.yml` | Pipeline CI automatizado sin secretos (Backend, Emulador Firestore Rules, Android KMP y check iOS K/N). |

---

## 3. Marco Teórico y Mecanismos de Seguridad (En Palabras Propias)

- **Firebase Authentication y Custom Claims:** En lugar de confiar en un campo editable o una contraseña maestra dentro de la app, Firebase Authentication emite **ID Tokens (JWT firmados por Google)**. Al asignar `{ "role": "admin", "admin": true }` desde un entorno confiable mediante el **Admin SDK** (`set_custom_user_claims`), esos atributos quedan firmados criptográficamente dentro del token y son verificados tanto en el backend (`verify_id_token(..., check_revoked=True)`) como en las reglas de Firestore (`request.auth.token.role == 'admin'`).
- **Defensa en Profundidad (Ocultar botones NO es autorización):** Incluso si un atacante modifica el cliente o llama directamente a Firestore/HTTP, las **reglas de Firestore** bloquean la escritura de `role` y la lectura de otros UIDs (`PERMISSION_DENIED`), y el **backend Flask** rechaza los mismos intentos con `HTTP 403 Forbidden`. La app incluye un **Laboratorio de Verificación de Seguridad** para ejecutar y evidenciar estos rechazos reales.
- **FCM en Entorno de Servidor e Idempotencia:** Las credenciales de servidor y llaves APNs nunca viven en el cliente ni en Git. El backend persiste cada notificación con un `notificationId` estable (`Idempotency-Key`) antes de invocar `messaging.send_each_for_multicast()` en lotes de hasta 500 tokens. Si un envío se reintenta, el servidor detecta el ID existente y retorna `deduplicated: true` sin duplicar mensajes. Además, la aceptación por FCM (`ACCEPTED_BY_FCM`) se almacena de forma independiente de la confirmación de lectura real del usuario (`readStatus: "READ"`).
- **Docker e Infraestructura Reproducible:** Una *imagen* Docker empaqueta el sistema operativo mínimo y las dependencias de Python definidas en `Dockerfile`; un *contenedor* es su instancia en ejecución aislada configurada mediante `docker-compose.yml` con variables externas (`.env`) y montaje seguro de secretos.

---

## 4. Desglose de `Dockerfile` y `docker-compose.yml`

### `backend/Dockerfile`
| Instrucción | Función Técnica |
| :--- | :--- |
| `FROM python:3.12-slim` | Imagen base ligera oficial de Python 3.12 para reducir superficie de ataque y tamaño. |
| `ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1` | Evita archivos `.pyc` innecesarios y asegura logs inmediatos en stdout para Docker. |
| `WORKDIR /app` | Define el directorio de trabajo interno del contenedor. |
| `COPY requirements.txt .` | Copia primero solo las dependencias para aprovechar la caché de capas de Docker. |
| `RUN pip install --no-cache-dir -r requirements.txt` | Instala Flask, Firebase Admin SDK y Gunicorn sin conservar caché de pip. |
| `COPY app ./app` / `COPY scripts ./scripts` / `COPY wsgi.py .` | Copia únicamente el código fuente (jamás copia llaves privadas ni `.env`). |
| `RUN useradd ... && USER appuser` | Endurecimiento (*hardening*): ejecuta el proceso sin privilegios de `root`. |
| `EXPOSE 5000` | Documenta el puerto TCP 5000 escuchado por el servidor WSGI. |
| `CMD ["gunicorn", ...]` | Inicia Gunicorn con 2 workers y 4 threads sirviendo `wsgi:app`. |

### `backend/docker-compose.yml`
| Directiva | Propósito |
| :--- | :--- |
| `services.backend` | Declara el servicio confiable del backend Flask + Firebase Admin SDK. |
| `build` (`context`, `dockerfile`) | Construye la imagen localmente desde `backend/Dockerfile`. |
| `container_name` | Asigna el identificador fijo `practica7_cloud_backend`. |
| `ports` | Expone `${PORT:-5000}` del host hacia el puerto `5000` del contenedor. |
| `env_file` | Carga variables locales desde `.env` (ignorado en `.gitignore`). |
| `environment` | Inyecta `FIREBASE_MODE`, `FIREBASE_PROJECT_ID` y `GOOGLE_APPLICATION_CREDENTIALS`. |
| `volumes` | Monta el archivo Service Account JSON en modo **solo lectura (`:ro`)** desde una ruta externa al repositorio. |
| `restart: unless-stopped` | Reinicia automáticamente el servicio ante fallos inesperados. |
| `healthcheck` | Consulta periódicamente `/api/v1/health` para verificar disponibilidad. |

---

## 5. Arquitectura, Contrato API, Reglas y Sincronización

- **Arquitectura móvil/servidor, bibliotecas, versiones y diferencias Android vs iOS:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- **Contrato completo de Endpoints REST y ejemplos JSON:** [docs/API_CONTRACT.md](docs/API_CONTRACT.md)
- **Reglas de Seguridad Cloud Firestore:** [firebase/firestore.rules](firebase/firestore.rules)
- **Guía de configuración Firebase (Plan Spark gratuito) y reproducción de pruebas:** [docs/FIREBASE_SETUP_AND_REPRO.md](docs/FIREBASE_SETUP_AND_REPRO.md)
- **Guía de compilación iOS (Xcode 15+ / SPM / APNs):** [mobile-kmp/iosApp/README_IOS.md](mobile-kmp/iosApp/README_IOS.md)
- **Backlog GitHub Projects & Gestión Ágil:** [docs/GITHUB_PROJECTS_BACKLOG.md](docs/GITHUB_PROJECTS_BACKLOG.md)
- **Contexto técnico y declaración de IA:** [README_for_IAs/README.md](README_for_IAs/README.md)

---

## 6. Guía Rápida de Despliegue, Red y Pruebas Reproducibles

### Consideraciones de Red Local
- **Emulador Android:** usar `http://10.0.2.2:5000` (apunta al `localhost:5000` de tu PC).
- **Simulador iOS:** usar `http://127.0.0.1:5000`.
- **Dispositivo físico (Android/iOS en Wi-Fi):** usar la IP local de tu PC en LAN (ej. `http://192.168.1.75:5000`) editable directamente desde la pantalla de inicio de sesión.

### Comandos de Verificación Local (Sin Secretos)
```bash
# 1. Backend Flask + Admin SDK (dobles de prueba)
cd backend
python -m venv .venv && .venv/Scripts/activate   # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
pytest -v

# 2. Reglas de Seguridad Firestore (Emulador local sin credenciales)
cd ../firebase/rules-tests
npm install
npm run test:emulator

# 3. KMP Lógica Compartida + Compilación Android Debug (sin google-services.json privado)
cd ../../mobile-kmp
./gradlew :composeApp:testDebugUnitTest :composeApp:assembleDebug
```

---

## 7. Evidencias Visuales y Matriz de Pruebas

La matriz completa de pruebas automatizadas (`12/12` backend `pytest`, `6/6` emulador `firestore.rules`, `commonTest` + `assembleDebug` KMP) y los 6 casos QA detallados se encuentran en **[docs/pruebas.md](docs/pruebas.md)** y **[docs/README.md](docs/README.md)**.

A continuación se incrustan directamente las evidencias de ejecución requeridas (carpeta `docs/img/`), distinguiendo en cada caso el entorno real (**Dispositivo físico** vs **Emulador/Simulador**):

### 7.1. Ejercicio 1 — Autenticación, Perfiles, Custom Claims y Rechazo Real de Operaciones No Autorizadas

| Evidencia | Descripción y Entorno | Captura |
| :--- | :--- | :---: |
| **01. Auth y Temas IPN/ESCOM** | Registro de cuentas normales/admin, error de credenciales, recuperación de clave y alternancia **Tema Guinda IPN / Tema Azul ESCOM** (Claro/Oscuro). | ![Auth y Temas IPN/ESCOM](docs/img/01_firebase_auth_and_themes.png) |
| **02. Rol Admin vía Admin SDK** | Asignación segura de Custom Claim (`role: "admin"`, `admin: true`) mediante `backend/scripts/set_admin_role.py` y backend Dockerizado en ejecución. | ![Custom Claim Admin CLI](docs/img/02_admin_custom_claim_cli.png) |
| **03. Perfil y Seguridad (Rechazos Reales)** | Edición de campos autorizados del perfil propio + **Laboratorio de Seguridad** demostrando rechazo real (`PERMISSION_DENIED` / `HTTP 403`) al intentar autoasignar rol `admin` y leer perfil de otro UID. | ![Perfil y Seguridad Rechazada](docs/img/03_profile_and_security_denied.png) |
| **04. Regresión Práctica 2 (Tareas por UID)** | Gestión CRUD de tareas personales aisladas en `/users/{uid}/tasks` sin mezcla entre cuentas. | ![Tareas Aisladas por UID](docs/img/04_tasks_p2_uid_isolation.png) |

### 7.2. Ejercicio 2 — Panel Admin FCM, Primer/Segundo Plano, Idempotencia, Offline, Cambio de Cuenta e iOS

| Evidencia | Descripción y Entorno | Captura |
| :--- | :--- | :---: |
| **05. Panel Admin (1 / Varios / Todos)** | Selección de un destinatario, varios y todos los usuarios autorizados + resumen por destinatario (`ACCEPTED_BY_FCM`, limpieza de tokens inválidos). | ![Panel Admin FCM](docs/img/05_admin_panel_send_modes.png) |
| **06. Primer Plano, Segundo Plano y Lectura** | Banner in-app en primer plano, notificación de sistema en segundo plano y confirmación explícita `READ` (separada de aceptación FCM). | ![Push Primer y Segundo Plano](docs/img/06_push_foreground_and_background.png) |
| **07. Idempotencia y Sesión Inválida** | Reintento con mismo `Idempotency-Key` (`deduplicated: true`, sin duplicar) y apertura bloqueada con sesión inválida/ID ajeno (`DeepLinkSecurityGuard`). | ![Idempotencia y DeepLink Bloqueado](docs/img/07_idempotency_and_invalid_session.png) |
| **08. Permiso Denegado y Modo Offline** | Permiso de notificaciones denegado/revocado conservando historial in-app + consulta sin red (Modo Avión) y sincronización automática al reconectar. | ![Permiso Denegado y Offline](docs/img/08_permission_denied_and_offline_sync.png) |
| **09. Renovación de Token y Cambio de Cuenta** | Rotación de token FCM, cierre de sesión de `usuario1` e inicio con `usuario2` en el mismo dispositivo verificando que no recibe avisos ni caché previa. | ![Rotación Token y Cambio de Cuenta](docs/img/09_token_rotation_and_account_switch.png) |
| **10. Entorno iOS y Checks de CI en Verde** | Ejecución/compilación en iOS (distinguiendo Simulador vs iPhone físico y soporte APNs) y workflow de GitHub Actions en verde sin secretos. | ![Evidencia iOS y CI](docs/img/10_ios_and_ci_verification.png) |

> [!TIP]
> **Cómo actualizar estas capturas en GitHub:** guarda tus imágenes en `docs/img/` con exactamente los 10 nombres indicados arriba y súbelas con **GitHub Desktop** (Commit 6) o desde la interfaz web de GitHub (`docs/img/` → `Add file` → `Upload files`).

---

## 8. Conclusiones

1. Separar el núcleo multiplataforma KMP (`commonMain`) de los adaptadores nativos oficiales (`androidMain` e `iosMain` + Swift `iosApp`) permitió conservar compatibilidad total con **Android API 24+** e **iOS 15+** sin depender de wrappers frágiles de terceros y manteniendo pruebas unitarias deterministas en CI.
2. Implementar autorización en **dos capas independientes** (Custom Claims verificados en el backend Flask + `firestore.rules` validadas en emulador) demostró que la seguridad nunca depende de ocultar elementos visuales en el cliente.
3. Combinar `Idempotency-Key`, persistencia previa al envío, limpieza automática de tokens `UNREGISTERED`, desvinculación en cambio de cuenta e historial local sincronizable resolvió de forma robusta las limitaciones reales de conectividad y entrega diferida de FCM/APNs.

---

## 9. Bibliografía (APA 7.ª Edición)

- Firebase. (2026). *Your server environment and FCM*. Google Developers. https://firebase.google.com/docs/cloud-messaging/server-environment
- Firebase. (2026). *Control access with custom claims and security rules*. Google Developers. https://firebase.google.com/docs/auth/admin/custom-claims
- Firebase. (2026). *Build unit tests for Cloud Firestore Security Rules*. Google Developers. https://firebase.google.com/docs/rules/unit-tests
- JetBrains. (2026). *Kotlin Multiplatform and Compose Multiplatform documentation*. https://www.jetbrains.com/help/kotlin-multiplatform-dev/
- Apple Inc. (2026). *Registering your app with APNs — UserNotifications framework*. Apple Developer Documentation. https://developer.apple.com/documentation/usernotifications
