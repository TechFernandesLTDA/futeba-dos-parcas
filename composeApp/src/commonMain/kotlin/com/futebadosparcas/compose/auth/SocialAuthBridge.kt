package com.futebadosparcas.compose.auth

/**
 * Resultado padronizado de login social nativo (Apple / Google) e operações
 * multi-account via ponte Swift/KMP.
 * Mantém o contrato sem tipos específicos de plataforma para exportação limpa ao Swift.
 */
enum class SocialAuthOutcome {
    SUCCESS,
    CANCELLED,
    FAILED,
}

/**
 * Metadados de um provedor vinculado à conta atual do Firebase Auth
 * (`google.com`, `apple.com`, `password`, `phone`, etc.).
 */
data class LinkedProviderInfo(
    val providerId: String,
    val email: String? = null,
    val phoneNumber: String? = null,
    val displayName: String? = null
)

interface SocialAuthBridge {
    val appleSignInAvailable: Boolean
    val googleSignInAvailable: Boolean

    /** Indica se há uma credencial em colisão (`CREDENTIAL_ALREADY_IN_USE`) pronta para unificação. */
    val hasPendingCollisionCredential: Boolean
        get() = false

    /** Indica se Passkeys nativos (iOS 16+ / Credential Manager) estão disponíveis nesta plataforma. */
    val passkeysAvailable: Boolean
        get() = false

    /** Indica se biometria local (Face ID / Touch ID / biometria do sistema) está disponível. */
    val biometricsAvailable: Boolean
        get() = false

    fun signInWithApple(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit)
    fun signInWithGoogle(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit)

    fun createPasskey(
        optionsJson: String,
        onResult: (outcome: SocialAuthOutcome, responseJsonOrError: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Passkeys nativos indisponíveis neste ambiente.")
    }

    fun authenticateWithPasskey(
        optionsJson: String,
        onResult: (outcome: SocialAuthOutcome, responseJsonOrError: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Login com Passkey indisponível neste ambiente.")
    }

    fun authenticateWithBiometrics(
        reason: String,
        onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Biometria nativa indisponível neste ambiente.")
    }

    fun signInWithCustomToken(
        customToken: String,
        onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Autenticação por token personalizado indisponível neste ambiente.")
    }

    fun getLinkedProviders(): List<LinkedProviderInfo> = emptyList()

    fun getCurrentUserEmail(): String? = null

    fun linkWithApple(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit) {
        onResult(SocialAuthOutcome.FAILED, "Vinculação com Apple indisponível neste ambiente.")
    }

    fun linkWithGoogle(onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit) {
        onResult(SocialAuthOutcome.FAILED, "Vinculação com Google indisponível neste ambiente.")
    }

    fun linkEmailPassword(
        password: String,
        onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Definição de senha indisponível neste ambiente.")
    }

    fun unlinkProvider(
        providerId: String,
        onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Desvinculação indisponível neste ambiente.")
    }

    fun reauthenticateWithProvider(
        providerId: String,
        password: String?,
        onResult: (outcome: SocialAuthOutcome, errorMessage: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Reautenticação indisponível neste ambiente.")
    }

    /**
     * Quando `linkWithApple` ou `linkWithGoogle` retorna `CREDENTIAL_ALREADY_IN_USE`,
     * captura o ID token da sessão atual (`sourceIdToken`), entra na conta existente com a
     * credencial em colisão e devolve o `sourceIdToken` no segundo parâmetro em caso de `SUCCESS`
     * para disparo imediato de `requestAccountMergeViaCallable(sourceIdToken)`.
     */
    fun claimCollidingCredentialForMerge(
        onResult: (outcome: SocialAuthOutcome, sourceIdTokenOrError: String?) -> Unit
    ) {
        onResult(SocialAuthOutcome.FAILED, "Nenhuma credencial pendente para unificação.")
    }

    /**
     * Mantém a tela acesa durante o acompanhamento da partida ao vivo (`isIdleTimerDisabled` no iOS).
     */
    fun setIdleTimerDisabled(disabled: Boolean) {}
}

object SocialAuthHolder {
    var bridge: SocialAuthBridge? = null

    const val CREDENTIAL_ALREADY_IN_USE_MARKER = "CREDENTIAL_ALREADY_IN_USE"
}
