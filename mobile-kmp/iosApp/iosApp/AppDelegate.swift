import UIKit
import UserNotifications
import FirebaseCore
import FirebaseMessaging
import ComposeApp

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, MessagingDelegate {

    let firebaseAdapter = IosFirebaseNativeAdapter()

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        if Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil {
            if FirebaseApp.app() == nil {
                FirebaseApp.configure()
            }
            Messaging.messaging().delegate = self
        }

        UNUserNotificationCenter.current().delegate = self
        firebaseAdapter.startNetworkMonitor()
        return true
    }

    // Forward APNs device token to Firebase Messaging (required for FCM -> APNs routing on iOS)
    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        Messaging.messaging().apnsToken = deviceToken
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        // Expected on iOS Simulator without APNs entitlement; app remains functional via in-app synced history
        print("[Practica7 iOS] APNs registration unavailable: \(error.localizedDescription)")
    }

    // FCM token registration / rotation callback
    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        guard let token = fcmToken, !token.isEmpty else { return }
        IosPushEventBus.shared.onTokenRefreshed(token: token)
    }

    // Foreground push presentation
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let userInfo = notification.request.content.userInfo
        let notificationId = (userInfo["notificationId"] as? String) ?? ""
        if !notificationId.isEmpty {
            IosPushEventBus.shared.onPushReceived(
                notificationId: notificationId,
                title: notification.request.content.title,
                body: notification.request.content.body,
                openedFromSystemTray: false
            )
        }
        completionHandler([.banner, .sound, .badge])
    }

    // User tapped notification from background / terminated state -> DeepLinkSecurityGuard validates ID & session
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let userInfo = response.notification.request.content.userInfo
        let notificationId = (userInfo["notificationId"] as? String) ?? ""
        if !notificationId.isEmpty {
            IosPushEventBus.shared.onPushReceived(
                notificationId: notificationId,
                title: response.notification.request.content.title,
                body: response.notification.request.content.body,
                openedFromSystemTray: true
            )
        }
        completionHandler()
    }
}
