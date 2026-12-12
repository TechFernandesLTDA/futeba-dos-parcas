import SwiftUI
import ComposeApp

/// Wraps o `MainViewController` do composeApp (Compose Multiplatform UI compartilhada).
/// O composeApp/iosMain/MainViewController.kt cria um `UIViewController` que renderiza
/// `App()` (commonMain) — mesma UI que Android usa.
struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.all)
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        // Pontes dos SDKs nativos (AdMob + UMP/ATT, StoreKit 2 e Sign in with Apple / Google).
        MainViewControllerKt.MainViewController(
            adsBridge: AdsService.shared,
            storeBridge: StoreService.shared,
            socialAuthBridge: SocialAuthService.shared
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        // No updates needed
    }
}

#Preview {
    ContentView()
}
