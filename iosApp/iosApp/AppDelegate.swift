import UIKit
import ComposeApp
import FirebaseCore
import FirebaseMessaging
import FirebaseAppCheck
import UserNotifications

class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, MessagingDelegate {

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {

        // Assinatura "Sem anúncios": ouve renovações/reembolsos desde a abertura (StoreKit 2).
        StoreService.shared.startListening()

        // Notificações: o pedido de permissão fica no onboarding ("Permitir"), não na abertura,
        // para o alerta não cobrir a tela de abertura. Aqui só registra para push quem já autorizou.
        UNUserNotificationCenter.current().delegate = self
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            switch settings.authorizationStatus {
            case .authorized, .provisional, .ephemeral:
                DispatchQueue.main.async {
                    application.registerForRemoteNotifications()
                }
            default:
                break
            }
        }

#if DEBUG
        // Bateria de testes (scripts/bateria/ios.sh): projeto demo + emuladores locais.
        // Sem push nem App Check: nada aqui alcança produção.
        if BateriaEmulador.ativo {
            BateriaEmulador.configurar()
            return true
        }
#endif

        // Firebase só inicializa se GoogleService-Info.plist presente (smoke-test mode sem config)
        if Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil {
#if DEBUG
            AppCheck.setAppCheckProviderFactory(AppCheckDebugProviderFactory())
#else
            AppCheck.setAppCheckProviderFactory(FutebaAppCheckProviderFactory())
#endif
            FirebaseApp.configure()
            Messaging.messaging().delegate = self
            PushTokenManager.shared.start()
        } else {
            print("WARNING: GoogleService-Info.plist nao encontrado — Firebase desativado (smoke-test mode)")
        }

        return true
    }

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
        print("Failed to register for remote notifications: \(error)")
    }

    // MARK: - UNUserNotificationCenterDelegate

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound, .badge])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        if let url = deepLinkUrl(from: response.notification.request.content.userInfo) {
            DispatchQueue.main.async {
                MainViewControllerKt.handleIncomingDeepLink(url: url)
            }
        }
        completionHandler()
    }

    private func deepLinkUrl(from userInfo: [AnyHashable: Any]) -> String? {
        for key in ["deepLink", "deep_link", "url", "link"] {
            if let direct = userInfo[key] as? String {
                let trimmed = direct.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmed.isEmpty { return trimmed }
            }
        }
        if let gameId = (userInfo["gameId"] as? String) ?? (userInfo["game_id"] as? String),
           !gameId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "futeba://game/\(gameId.trimmingCharacters(in: .whitespacesAndNewlines))"
        }
        if let groupId = (userInfo["groupId"] as? String) ?? (userInfo["group_id"] as? String),
           !groupId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "futeba://group/\(groupId.trimmingCharacters(in: .whitespacesAndNewlines))"
        }
        if let inviteCode = (userInfo["inviteCode"] as? String) ?? (userInfo["invite_code"] as? String),
           !inviteCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "futeba://invite/\(inviteCode.trimmingCharacters(in: .whitespacesAndNewlines))"
        }
        if let refType = (userInfo["referenceType"] as? String) ?? (userInfo["reference_type"] as? String),
           let refId = (userInfo["referenceId"] as? String) ?? (userInfo["reference_id"] as? String) {
            let trimmedId = refId.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmedId.isEmpty {
                switch refType.lowercased() {
                case "game": return "futeba://game/\(trimmedId)"
                case "group": return "futeba://group/\(trimmedId)"
                case "invite": return "futeba://invite/\(trimmedId)"
                default: break
                }
            }
        }
        return nil
    }

    // MARK: - MessagingDelegate

    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        PushTokenManager.shared.didReceiveRegistrationToken(fcmToken)
    }
}
