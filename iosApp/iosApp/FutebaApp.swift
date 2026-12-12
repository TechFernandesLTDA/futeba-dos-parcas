import SwiftUI
import ComposeApp
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

@main
struct FutebaApp: App {

    @UIApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { url in
#if canImport(GoogleSignIn)
                    if GIDSignIn.sharedInstance.handle(url) {
                        return
                    }
#endif
                    MainViewControllerKt.handleIncomingDeepLink(url: url.absoluteString)
                }
        }
    }
}
