package com.futebadosparcas.domain.repository

import com.futebadosparcas.domain.model.PasskeyAuthResult
import com.futebadosparcas.domain.model.PasskeyChallengeResult
import com.futebadosparcas.domain.model.RevokeSessionsResult
import com.futebadosparcas.domain.model.SecurityCenterState
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.TotpConfirmResult
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.domain.model.User
import kotlinx.coroutines.flow.Flow

/**
 * Interface de repositório de autenticação.
 * Implementações específicas de plataforma em androidMain/iosMain.
 *
 * Este repositório gerencia:
 * - Estado de autenticação do usuário
 * - Login/logout
 * - Sessão do usuário atual
 */
interface AuthRepository {

    /**
     * Flow que emite o estado de autenticação em tempo real.
     * Emite o ID do usuário quando logado, null quando deslogado.
     */
    val authStateFlow: Flow<String?>

    /**
     * Verifica se há um usuário logado.
     */
    fun isLoggedIn(): Boolean

    /**
     * Retorna o ID do usuário atual.
     */
    fun getCurrentUserId(): String?

    /**
     * Busca os dados completos do usuário atual.
     *
     * Inclui lógica de retry para casos onde o Firebase Auth
     * ainda não sincronizou com o Firestore após login.
     */
    suspend fun getCurrentUser(): Result<User>

    /**
     * Autentica com email e senha. Retorna o uid do usuário em caso de sucesso.
     */
    suspend fun signIn(email: String, password: String): Result<String>

    /**
     * Cria uma conta com email e senha. Retorna o uid do usuário em caso de sucesso.
     */
    suspend fun signUp(email: String, password: String): Result<String>

    /**
     * Atualiza `displayName` no Firebase Auth e `name` em `users/{uid}`.
     */
    suspend fun updateAuthAndProfileName(name: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("updateAuthAndProfileName não implementado"))

    /**
     * Envia e-mail de redefinição de senha para o endereço informado.
     */
    suspend fun sendPasswordResetEmail(email: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("sendPasswordResetEmail não implementado"))

    /**
     * Realiza logout do usuário.
     *
     * Suspend para evitar runBlocking em iOS (deadlock garantido se chamado da main thread).
     */
    suspend fun logout()

    suspend fun signInWithCustomToken(customToken: String): Result<String> =
        Result.failure(UnsupportedOperationException("signInWithCustomToken não implementado"))

    suspend fun generatePasskeyRegistrationOptions(): Result<PasskeyChallengeResult> =
        Result.failure(UnsupportedOperationException("generatePasskeyRegistrationOptions não implementado"))

    suspend fun verifyPasskeyRegistration(
        challengeId: String,
        responseJson: String,
        deviceName: String,
        platform: String
    ): Result<Boolean> =
        Result.failure(UnsupportedOperationException("verifyPasskeyRegistration não implementado"))

    suspend fun generatePasskeyAuthOptions(email: String? = null): Result<PasskeyChallengeResult> =
        Result.failure(UnsupportedOperationException("generatePasskeyAuthOptions não implementado"))

    suspend fun verifyPasskeyAuthentication(
        challengeId: String,
        responseJson: String,
        platform: String
    ): Result<PasskeyAuthResult> =
        Result.failure(UnsupportedOperationException("verifyPasskeyAuthentication não implementado"))

    suspend fun revokeUserPasskey(credentialId: String): Result<Boolean> =
        Result.failure(UnsupportedOperationException("revokeUserPasskey não implementado"))

    suspend fun enrollTotpMfa(): Result<TotpEnrollmentResult> =
        Result.failure(UnsupportedOperationException("enrollTotpMfa não implementado"))

    suspend fun confirmTotpMfa(code: String): Result<TotpConfirmResult> =
        Result.failure(UnsupportedOperationException("confirmTotpMfa não implementado"))

    suspend fun verifyTotpStepUp(code: String): Result<Boolean> =
        Result.failure(UnsupportedOperationException("verifyTotpStepUp não implementado"))

    suspend fun disableTotpMfa(code: String): Result<Boolean> =
        Result.failure(UnsupportedOperationException("disableTotpMfa não implementado"))

    suspend fun regenerateRecoveryCodes(code: String): Result<List<String>> =
        Result.failure(UnsupportedOperationException("regenerateRecoveryCodes não implementado"))

    suspend fun registerCurrentSession(
        sessionId: String?,
        platform: String,
        deviceLabel: String,
        authMethod: String
    ): Result<String> =
        Result.failure(UnsupportedOperationException("registerCurrentSession não implementado"))

    suspend fun revokeAllOtherSessions(keepSessionId: String? = null): Result<RevokeSessionsResult> =
        Result.failure(UnsupportedOperationException("revokeAllOtherSessions não implementado"))

    suspend fun getSecurityCenterState(): Result<SecurityCenterState> =
        Result.failure(UnsupportedOperationException("getSecurityCenterState não implementado"))

    suspend fun verifySecurityReceipt(eventId: String): Result<SecurityReceiptVerificationResult> =
        Result.failure(UnsupportedOperationException("verifySecurityReceipt não implementado"))
}
