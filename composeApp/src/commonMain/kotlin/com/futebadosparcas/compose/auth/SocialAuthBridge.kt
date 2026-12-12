package com.futebadosparcas.compose.auth

/**
 * Resultado padronizado de login social nativo (Apple / Google) via ponte Swift/KMP.
 * Mantém o contrato sem tipos específicos de plataforma para exportação limpa ao Swift.
 */
enum class SocialAuthOutcome {
    SUCCESS,
    CANCELLED,
    FAILED,
}

interface SocialAuthBridge {
    val appleSignInAvailable: Boolean
    val googleSignInAvailable: Boolean

    fun signInWithApple(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit)
    fun signInWithGoogle(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit)
}

object SocialAuthHolder {
    var bridge: SocialAuthBridge? = null
}
