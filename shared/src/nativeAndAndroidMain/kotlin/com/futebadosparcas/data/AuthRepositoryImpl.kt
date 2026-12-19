package com.futebadosparcas.data

import com.futebadosparcas.domain.model.PasskeyAuthResult
import com.futebadosparcas.domain.model.PasskeyChallengeResult
import com.futebadosparcas.domain.model.RevokeSessionsResult
import com.futebadosparcas.domain.model.SecurityCenterState
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.TotpConfirmResult
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import kotlinx.coroutines.flow.Flow

/**
 * Implementação Android do AuthRepository.
 *
 * Este repositório gerencia o estado de autenticação do usuário,
 * incluindo login, logout e sessão do usuário atual.
 *
 * @param firebaseDataSource Fonte de dados Firebase (específica da plataforma Android)
 */
class AuthRepositoryImpl(
    private val firebaseDataSource: FirebaseDataSource
) : AuthRepository {

    override val authStateFlow: Flow<String?>
        get() = firebaseDataSource.getAuthStateFlow()

    override fun isLoggedIn(): Boolean {
        return firebaseDataSource.isLoggedIn()
    }

    override fun getCurrentUserId(): String? {
        return firebaseDataSource.getCurrentAuthUserId()
    }

    override suspend fun getCurrentUser(): Result<User> {
        return firebaseDataSource.getCurrentAuthUser()
    }

    override suspend fun signIn(email: String, password: String): Result<String> {
        return firebaseDataSource.signInWithEmailPassword(email, password)
    }

    override suspend fun signUp(email: String, password: String): Result<String> {
        return firebaseDataSource.signUpWithEmailPassword(email, password)
    }

    override suspend fun updateAuthAndProfileName(name: String): Result<Unit> {
        return firebaseDataSource.updateAuthAndProfileName(name)
    }

    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return firebaseDataSource.sendPasswordResetEmail(email)
    }

    override suspend fun logout() {
        firebaseDataSource.logout()
    }

    override suspend fun signInWithCustomToken(customToken: String): Result<String> =
        firebaseDataSource.signInWithCustomToken(customToken)

    override suspend fun generatePasskeyRegistrationOptions(): Result<PasskeyChallengeResult> =
        firebaseDataSource.generatePasskeyRegistrationOptions()

    override suspend fun verifyPasskeyRegistration(
        challengeId: String,
        responseJson: String,
        deviceName: String,
        platform: String
    ): Result<Boolean> =
        firebaseDataSource.verifyPasskeyRegistration(challengeId, responseJson, deviceName, platform)

    override suspend fun generatePasskeyAuthOptions(email: String?): Result<PasskeyChallengeResult> =
        firebaseDataSource.generatePasskeyAuthOptions(email)

    override suspend fun verifyPasskeyAuthentication(
        challengeId: String,
        responseJson: String,
        platform: String
    ): Result<PasskeyAuthResult> =
        firebaseDataSource.verifyPasskeyAuthentication(challengeId, responseJson, platform)

    override suspend fun revokeUserPasskey(credentialId: String): Result<Boolean> =
        firebaseDataSource.revokeUserPasskey(credentialId)

    override suspend fun enrollTotpMfa(): Result<TotpEnrollmentResult> =
        firebaseDataSource.enrollTotpMfa()

    override suspend fun confirmTotpMfa(code: String): Result<TotpConfirmResult> =
        firebaseDataSource.confirmTotpMfa(code)

    override suspend fun verifyTotpStepUp(code: String): Result<Boolean> =
        firebaseDataSource.verifyTotpStepUp(code)

    override suspend fun disableTotpMfa(code: String): Result<Boolean> =
        firebaseDataSource.disableTotpMfa(code)

    override suspend fun regenerateRecoveryCodes(code: String): Result<List<String>> =
        firebaseDataSource.regenerateRecoveryCodes(code)

    override suspend fun registerCurrentSession(
        sessionId: String?,
        platform: String,
        deviceLabel: String,
        authMethod: String
    ): Result<String> =
        firebaseDataSource.registerCurrentSession(sessionId, platform, deviceLabel, authMethod)

    override suspend fun revokeAllOtherSessions(keepSessionId: String?): Result<RevokeSessionsResult> =
        firebaseDataSource.revokeAllOtherSessions(keepSessionId)

    override suspend fun getSecurityCenterState(): Result<SecurityCenterState> =
        firebaseDataSource.getSecurityCenterState()

    override suspend fun verifySecurityReceipt(eventId: String): Result<SecurityReceiptVerificationResult> =
        firebaseDataSource.verifySecurityReceipt(eventId)
}
