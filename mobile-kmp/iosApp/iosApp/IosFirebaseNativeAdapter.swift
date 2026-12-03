import Foundation
import UIKit
import Network
import UserNotifications
import FirebaseCore
import FirebaseAuth
import FirebaseFirestore
import FirebaseMessaging
import ComposeApp

final class IosFirebaseNativeAdapter: NSObject, IosFirebaseNativeBridge {

    private let pathMonitor = NWPathMonitor()
    private let monitorQueue = DispatchQueue(label: "mx.ipn.escom.practica7.network")
    private let isoFormatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    var isFirebaseConfigured: Bool {
        return FirebaseApp.app() != nil
    }

    var hardwarePushSupportNote: String {
        #if targetEnvironment(simulator)
        return "iOS Simulator · APNs remoto requiere dispositivo físico y Apple Developer Key (.p8 en Firebase Console); historial sincronizado y reglas Firestore operan al 100%."
        #else
        return "Dispositivo físico iOS \(UIDevice.current.systemVersion) · FCM + APNs activos (app forzada a cerrar no ejecuta handlers en segundo plano)."
        #endif
    }

    func startNetworkMonitor() {
        pathMonitor.pathUpdateHandler = { path in
            DispatchQueue.main.async {
                IosPushEventBus.shared.onConnectivityChanged(isOnline: path.status == .satisfied)
            }
        }
        pathMonitor.start(queue: monitorQueue)
    }

    // MARK: - Firebase Authentication

    func getCurrentSession(
        forceRefresh: Bool,
        completion: @escaping (String?, String?, String?, String?, KotlinBoolean) -> Void
    ) {
        guard isFirebaseConfigured, let user = Auth.auth().currentUser else {
            completion(nil, nil, nil, nil, KotlinBoolean(bool: false))
            return
        }
        user.getIDTokenResult(forcingRefresh: forceRefresh) { result, error in
            guard error == nil, let tokenResult = result else {
                completion(nil, nil, nil, nil, KotlinBoolean(bool: false))
                return
            }
            let role = tokenResult.claims["role"] as? String ?? "user"
            let isAdmin = (tokenResult.claims["admin"] as? Bool) ?? (role == "admin")
            completion(user.uid, user.email, tokenResult.token, role, KotlinBoolean(bool: isAdmin))
        }
    }

    func signIn(email: String, password: String, completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion("Firebase no configurado. Agrega GoogleService-Info.plist fuera de Git.")
            return
        }
        Auth.auth().signIn(withEmail: email, password: password) { _, error in
            completion(error?.localizedDescription)
        }
    }

    func register(
        email: String,
        password: String,
        displayName: String,
        academicGroup: String,
        completion: @escaping (String?) -> Void
    ) {
        guard isFirebaseConfigured else {
            completion("Firebase no configurado. Agrega GoogleService-Info.plist fuera de Git.")
            return
        }
        Auth.auth().createUser(withEmail: email, password: password) { [weak self] result, error in
            if let error = error {
                completion(error.localizedDescription)
                return
            }
            guard let self = self, let user = result?.user else {
                completion("No se pudo obtener el UID tras el registro.")
                return
            }
            let now = self.isoFormatter.string(from: Date())
            let profile: [String: Any] = [
                "uid": user.uid,
                "email": user.email ?? email,
                "displayName": displayName,
                "phone": "",
                "academicGroup": academicGroup.isEmpty ? "7CV4" : academicGroup,
                "role": "user",
                "status": "active",
                "themePreference": "IPN_GUINDA",
                "darkModePreference": "SYSTEM",
                "createdAt": now,
                "updatedAt": now
            ]
            Firestore.firestore().collection("users").document(user.uid).setData(profile) { fsError in
                completion(fsError?.localizedDescription)
            }
        }
    }

    func sendPasswordReset(email: String, completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion("Firebase no configurado.")
            return
        }
        Auth.auth().sendPasswordReset(withEmail: email) { error in
            completion(error?.localizedDescription)
        }
    }

    func signOut(completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion(nil)
            return
        }
        do {
            try Auth.auth().signOut()
            completion(nil)
        } catch {
            completion(error.localizedDescription)
        }
    }

    // MARK: - Cloud Firestore Profiles, Security Probes & Tasks

    func getOwnProfileJson(uid: String, completion: @escaping (String?, String?) -> Void) {
        guard isFirebaseConfigured else {
            completion(nil, "Firestore no configurado.")
            return
        }
        Firestore.firestore().collection("users").document(uid).getDocument { snapshot, error in
            if let error = error {
                completion(nil, error.localizedDescription)
                return
            }
            guard let data = snapshot?.data() else {
                completion(nil, "Perfil no encontrado.")
                return
            }
            completion(Self.encodeJsonObject(data), nil)
        }
    }

    func updateOwnProfile(
        uid: String,
        displayName: String,
        phone: String,
        academicGroup: String,
        themePreference: String,
        darkModePreference: String,
        completion: @escaping (String?) -> Void
    ) {
        guard isFirebaseConfigured else {
            completion("Firestore no configurado.")
            return
        }
        let updates: [String: Any] = [
            "displayName": displayName,
            "phone": phone,
            "academicGroup": academicGroup,
            "themePreference": themePreference,
            "darkModePreference": darkModePreference,
            "updatedAt": isoFormatter.string(from: Date())
        ]
        Firestore.firestore().collection("users").document(uid).updateData(updates) { error in
            completion(error?.localizedDescription)
        }
    }

    func probeSelfRoleEscalation(uid: String, completion: @escaping (KotlinBoolean, String) -> Void) {
        guard isFirebaseConfigured else {
            completion(KotlinBoolean(bool: false), "Firebase no inicializado.")
            return
        }
        Firestore.firestore().collection("users").document(uid).updateData(["role": "admin"]) { error in
            if let error = error {
                completion(KotlinBoolean(bool: true), "Rechazado correctamente por reglas: \(error.localizedDescription)")
            } else {
                completion(KotlinBoolean(bool: false), "PELIGRO: role='admin' fue aceptado.")
            }
        }
    }

    func probeCrossProfileRead(otherUid: String, completion: @escaping (KotlinBoolean, String) -> Void) {
        guard isFirebaseConfigured else {
            completion(KotlinBoolean(bool: false), "Firebase no inicializado.")
            return
        }
        Firestore.firestore().collection("users").document(otherUid).getDocument { snapshot, error in
            if let error = error {
                completion(KotlinBoolean(bool: true), "Rechazado correctamente por reglas: \(error.localizedDescription)")
            } else {
                completion(KotlinBoolean(bool: false), "Lectura permitida (exists=\(snapshot?.exists ?? false)).")
            }
        }
    }

    func listOwnTasksJson(uid: String, completion: @escaping (String?, String?) -> Void) {
        guard isFirebaseConfigured else {
            completion("[]", nil)
            return
        }
        Firestore.firestore().collection("users").document(uid).collection("tasks").getDocuments { snap, error in
            if let error = error {
                completion(nil, error.localizedDescription)
                return
            }
            let items: [[String: Any]] = snap?.documents.map { doc in
                var d = doc.data()
                d["id"] = doc.documentID
                return d
            } ?? []
            completion(Self.encodeJsonArray(items), nil)
        }
    }

    func createTask(uid: String, title: String, description: String, completion: @escaping (String?, String?) -> Void) {
        guard isFirebaseConfigured else {
            completion(nil, "Firestore no configurado.")
            return
        }
        let id = "task_\(UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(12))"
        let task: [String: Any] = [
            "id": id,
            "title": title,
            "description": description,
            "completed": false,
            "updatedAt": isoFormatter.string(from: Date())
        ]
        Firestore.firestore().collection("users").document(uid).collection("tasks").document(id).setData(task) { error in
            if let error = error {
                completion(nil, error.localizedDescription)
            } else {
                completion(Self.encodeJsonObject(task), nil)
            }
        }
    }

    func toggleTask(uid: String, taskId: String, completed: Bool, completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion("Firestore no configurado.")
            return
        }
        Firestore.firestore().collection("users").document(uid).collection("tasks").document(taskId)
            .updateData(["completed": completed, "updatedAt": isoFormatter.string(from: Date())]) { error in
                completion(error?.localizedDescription)
            }
    }

    func deleteTask(uid: String, taskId: String, completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion("Firestore no configurado.")
            return
        }
        Firestore.firestore().collection("users").document(uid).collection("tasks").document(taskId)
            .delete { error in completion(error?.localizedDescription) }
    }

    // MARK: - UNUserNotificationCenter Permissions & FCM/APNs Tokens

    func getNotificationPermissionState(completion: @escaping (String) -> Void) {
        #if targetEnvironment(simulator)
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            switch settings.authorizationStatus {
            case .authorized, .provisional, .ephemeral:
                completion("GRANTED")
            case .denied:
                completion("DENIED")
            case .notDetermined:
                completion("NOT_REQUESTED")
            @unknown default:
                completion("UNAVAILABLE")
            }
        }
        #else
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            switch settings.authorizationStatus {
            case .authorized, .provisional, .ephemeral:
                completion("GRANTED")
            case .denied:
                completion("PERMANENTLY_DENIED")
            case .notDetermined:
                completion("NOT_REQUESTED")
            @unknown default:
                completion("UNAVAILABLE")
            }
        }
        #endif
    }

    func requestNotificationPermission(completion: @escaping (String) -> Void) {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .badge, .sound]) { granted, error in
            if error != nil {
                completion("CANCELLED")
                return
            }
            if granted {
                DispatchQueue.main.async {
                    UIApplication.shared.registerForRemoteNotifications()
                }
                completion("GRANTED")
            } else {
                completion("DENIED")
            }
        }
    }

    func openSystemNotificationSettings() {
        DispatchQueue.main.async {
            guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
            UIApplication.shared.open(url, options: [:], completionHandler: nil)
        }
    }

    func fetchCurrentFcmToken(completion: @escaping (String?, String?) -> Void) {
        guard isFirebaseConfigured else {
            completion(nil, "Firebase Messaging no configurado.")
            return
        }
        Messaging.messaging().token { token, error in
            completion(token, error?.localizedDescription)
        }
    }

    func deleteAndRotateFcmToken(completion: @escaping (String?) -> Void) {
        guard isFirebaseConfigured else {
            completion(nil)
            return
        }
        Messaging.messaging().deleteToken { error in
            completion(error?.localizedDescription)
        }
    }

    private static func encodeJsonObject(_ dict: [String: Any]) -> String? {
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private static func encodeJsonArray(_ array: [[String: Any]]) -> String? {
        guard let data = try? JSONSerialization.data(withJSONObject: array, options: []) else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
