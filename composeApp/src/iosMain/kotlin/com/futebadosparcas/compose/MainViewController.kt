package com.futebadosparcas.compose

import androidx.compose.ui.window.ComposeUIViewController
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.monetization.IosAdsBridge
import com.futebadosparcas.compose.monetization.MonetizationHolder
import com.futebadosparcas.compose.monetization.StoreBridge

/**
 * ViewController principal para iOS.
 *
 * Esta função cria o UIViewController que será usado no SwiftUI.
 *
 * #2673 — Safe-area: o `ComposeUIViewController` do Compose Multiplatform já mede as
 * safe areas do sistema (notch, status bar, home indicator, Dynamic Island) e as
 * expõe ao Compose via `WindowInsets.safeDrawing` / `WindowInsets.safeContent`.
 *
 * Mantemos o comportamento padrão (`opaque = true`, conteúdo desenhando edge-to-edge
 * sob as barras) e aplicamos o tratamento de insets no scaffold raiz `App()`
 * (`Modifier.windowInsetsPadding(WindowInsets.safeDrawing)`), seguindo a recomendação
 * oficial de não consumir insets fora do composable raiz. NÃO desabilitamos o
 * encaminhamento de insets, pois isso quebraria o respeito ao notch/cutout (#2691).
 *
 * #4086 — Status bar: o controller do CMP usa o estilo `UIStatusBarStyleDefault`, que
 * resolve pelo trait collection do sistema (com `UIUserInterfaceStyle = Automatic` no
 * Info.plist). Como o app agora segue o sistema (`ThemeMode.SYSTEM` em `App.kt`), a
 * aparência da status bar (clara/escura) acompanha o mesmo modo do app e os glifos
 * contrastam com o fundo edge-to-edge desenhado pelo `Surface` raiz. Não é necessário
 * um `ComposeUIViewControllerDelegate` enquanto não houver rota de tema explícita
 * (LIGHT/DARK) no iOS; quando houver, controlar `preferredStatusBarStyle` aqui.
 */
fun MainViewController() = MainViewController(adsBridge = null, storeBridge = null, socialAuthBridge = null)

/**
 * Sobrecarga mantida para compatibilidade com chamadores sem ponte de auth social.
 */
fun MainViewController(adsBridge: IosAdsBridge?, storeBridge: StoreBridge?) =
    MainViewController(adsBridge = adsBridge, storeBridge = storeBridge, socialAuthBridge = null)

/**
 * Entrada usada pelo Swift (`ContentView`): recebe as pontes dos SDKs nativos (Google Mobile Ads
 * + UMP/ATT, StoreKit 2 e Sign in with Apple / Google), implementadas em `iosApp/iosApp/Services/`.
 */
fun MainViewController(
    adsBridge: IosAdsBridge?,
    storeBridge: StoreBridge?,
    socialAuthBridge: SocialAuthBridge?
) = run {
    MonetizationHolder.ads = adsBridge
    MonetizationHolder.store = storeBridge
    SocialAuthHolder.bridge = socialAuthBridge
    ComposeUIViewController { App() }
}

/**
 * #4426: Encaminha Universal Links e custom scheme URLs (`https://futebadosparcas.com.br/game/{id}`,
 * `/invite/{code}`, `futeba://...`) recebidos pelo SwiftUI `.onOpenURL` para a navegação do Compose.
 */
fun handleIncomingDeepLink(url: String) {
    ComposeDeepLinkBridge.onOpenUrl(url)
}

