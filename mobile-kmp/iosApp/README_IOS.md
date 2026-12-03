# Guía de Compilación y Ejecución en iOS (macOS + Xcode 15+ / iOS 15+)

Esta aplicación comparte el 100% de la lógica de dominio, sincronización offline, validadores de seguridad y UI Compose Multiplatform desde `:composeApp` (`ComposeApp.framework`), mientras delega Firebase Auth, Cloud Firestore y FCM/APNs al adaptador nativo Swift (`IosFirebaseNativeAdapter.swift` + `AppDelegate.swift`).

## Requisitos en macOS (Local, Compartido en Laboratorio o Remoto / CI)
1. **macOS** con **Xcode 15.4+** (iOS SDK 17+ / Deployment Target **iOS 15.0**).
2. **JDK 17+** (para compilar el framework KMP `ComposeApp.framework`).
3. Archivo **`GoogleService-Info.plist`** descargado de tu proyecto Firebase (NUNCA subirlo a Git; existe `GoogleService-Info.plist.example` como referencia).

## Pasos para Compilar el Framework KMP y Ejecutar en Xcode
1. Compilar el framework KMP para Simulador (Apple Silicon) o Dispositivo físico:
   ```bash
   cd mobile-kmp
   # Para Simulador iOS (Apple Silicon):
   ./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64
   # Para iPhone físico (arm64):
   ./gradlew :composeApp:linkDebugFrameworkIosArm64
   ```
2. Crear o abrir el proyecto en Xcode (`File -> New -> Project -> iOS App`, SwiftUI, Bundle ID `mx.ipn.escom.practica7`, iOS 15.0+) apuntando a los archivos en `mobile-kmp/iosApp/iosApp/`.
3. Agregar **Firebase iOS SDK** vía **Swift Package Manager**:
   - URL: `https://github.com/firebase/firebase-ios-sdk` (versión `11.10.0+`)
   - Productos requeridos: `FirebaseCore`, `FirebaseAuth`, `FirebaseFirestore`, `FirebaseMessaging`.
4. En **Signing & Capabilities**:
   - Agregar **Push Notifications** (`aps-environment`) y **Background Modes → Remote notifications**.
5. En **Build Phases → Link Binary With Libraries** (o Framework Search Paths):
   - Enlazar `mobile-kmp/composeApp/build/bin/iosSimulatorArm64/debugFramework/ComposeApp.framework` (o `iosArm64` para iPhone físico).
6. Copiar tu `GoogleService-Info.plist` dentro del target `iosApp` (está protegido por `.gitignore`).
7. Para **notificaciones push reales vía APNs + FCM en iPhone físico**:
   - Subir tu **APNs Auth Key (`.p8`)**, Key ID y Team ID en **Firebase Console → Project Settings → Cloud Messaging → Apple app configuration** (nunca subir el `.p8` al repositorio).

## Diferencias Reales: Simulador iOS vs Dispositivo Físico iPhone
- **Simulador iOS**: ejecuta completamente Firebase Auth, Cloud Firestore (incluyendo pruebas de reglas rechazadas), Temas IPN/ESCOM, Panel Admin para enviar pushes hacia Android, historial sincronizado y caché offline. Sin embargo, el registro APNs remoto con Firebase requiere dispositivo físico con firma Apple Developer y llave `.p8`.
- **iPhone físico**: recibe pushes remotos reales vía `Backend Flask -> FCM -> APNs -> iPhone`, soporta primer plano (`willPresent`), segundo plano y apertura (`didReceive`). Si el usuario fuerza el cierre (*force-quit* deslizando hacia arriba), iOS no ejecuta handlers silenciosos hasta que el usuario reabre la app.
