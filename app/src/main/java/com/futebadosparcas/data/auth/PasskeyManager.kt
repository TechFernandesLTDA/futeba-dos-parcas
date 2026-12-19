package com.futebadosparcas.data.auth

import android.app.Activity
import android.os.Build
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.util.AppLogger
import kotlinx.coroutines.CancellationException

/**
 * Exceção usada para sinalizar que o usuário fechou ou cancelou a folha nativa de Passkey.
 * Deve ser tratada silenciosamente pela UI (sem exibir erro falso).
 */
class PasskeyCancelledException(
    message: String = "Operação de Passkey cancelada pelo usuário",
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Gerenciador nativo de Passkeys (WebAuthn/FIDO2) via AndroidX Credential Manager.
 *
 * Delega geração e validação de desafios ao [AuthRepository] compartilhado (`:shared`),
 * garantindo paridade criptográfica com Web e iOS.
 */
class PasskeyManager(
    private val authRepository: AuthRepository,
    private val credentialManagerProvider: (Activity) -> CredentialManager = {
        CredentialManager.create(it)
    },
    private val platform: String = PLATFORM_ANDROID,
    private val createRequestFactory: (String) -> CreatePublicKeyCredentialRequest = {
        CreatePublicKeyCredentialRequest(requestJson = it)
    }
) {

    /**
     * Registra uma nova Passkey vinculada à conta autenticada atual.
     *
     * @param activity Activity ativa exigida pelo Credential Manager para exibir a folha biométrica.
     * @param deviceName Rótulo amigável do dispositivo exibido na Central de Segurança.
     * @return [Result.success] com `true` quando validado no backend, ou [Result.failure] em erro/cancelamento.
     */
    suspend fun registerPasskey(
        activity: Activity,
        deviceName: String = defaultDeviceName()
    ): Result<Boolean> {
        val resolvedName = deviceName.trim().ifEmpty { defaultDeviceName() }

        val challengeResult = authRepository.generatePasskeyRegistrationOptions()
        val challenge = challengeResult.getOrElse { error ->
            if (error is CancellationException) throw error
            AppLogger.e(TAG, "Falha ao gerar opções de registro de passkey", error)
            return Result.failure(error)
        }

        return try {
            val request = createRequestFactory(challenge.optionsJson)
            val credentialManager = credentialManagerProvider(activity)
            val response = credentialManager.createCredential(
                context = activity,
                request = request
            ) as? CreatePublicKeyCredentialResponse
                ?: return Result.failure(
                    IllegalStateException("Resposta inesperada ao criar passkey")
                )

            authRepository.verifyPasskeyRegistration(
                challengeId = challenge.challengeId,
                responseJson = response.registrationResponseJson,
                deviceName = resolvedName,
                platform = platform
            )
        } catch (e: CreateCredentialCancellationException) {
            AppLogger.d(TAG) { "Registro de passkey cancelado pelo usuário" }
            Result.failure(PasskeyCancelledException(cause = e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: CreateCredentialException) {
            AppLogger.e(TAG, "Erro do Credential Manager ao registrar passkey: ${e.type}", e)
            Result.failure(e)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro inesperado ao registrar passkey", e)
            Result.failure(e)
        }
    }

    /**
     * Autentica o usuário via Passkey nativa e inicia sessão no Firebase com Custom Token.
     *
     * @param activity Activity ativa exigida pelo Credential Manager.
     * @param email E-mail opcional para filtrar credenciais (modo não-discoverable).
     * @return [Result.success] com o UID autenticado, ou [Result.failure] em erro/cancelamento.
     */
    suspend fun signInWithPasskey(
        activity: Activity,
        email: String? = null
    ): Result<String> {
        val normalizedEmail = email?.trim()?.takeIf { it.isNotEmpty() }
        val challengeResult = authRepository.generatePasskeyAuthOptions(normalizedEmail)
        val challenge = challengeResult.getOrElse { error ->
            if (error is CancellationException) throw error
            AppLogger.e(TAG, "Falha ao gerar opções de login com passkey", error)
            return Result.failure(error)
        }

        return try {
            val option = GetPublicKeyCredentialOption(requestJson = challenge.optionsJson)
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()

            val credentialManager = credentialManagerProvider(activity)
            val response = credentialManager.getCredential(
                context = activity,
                request = request
            )
            val credential = response.credential as? PublicKeyCredential
                ?: return Result.failure(
                    IllegalStateException("Credencial recebida não é uma passkey válida")
                )

            val authResult = authRepository.verifyPasskeyAuthentication(
                challengeId = challenge.challengeId,
                responseJson = credential.authenticationResponseJson,
                platform = platform
            ).getOrElse { error ->
                if (error is CancellationException) throw error
                AppLogger.e(TAG, "Falha ao validar asserção de passkey no backend", error)
                return Result.failure(error)
            }

            if (!authResult.verified || authResult.customToken.isBlank()) {
                return Result.failure(
                    IllegalStateException("Servidor não retornou sessão válida para a passkey")
                )
            }

            authRepository.signInWithCustomToken(authResult.customToken)
        } catch (e: GetCredentialCancellationException) {
            AppLogger.d(TAG) { "Login com passkey cancelado pelo usuário" }
            Result.failure(PasskeyCancelledException(cause = e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            AppLogger.d(TAG) { "Nenhuma passkey encontrada para esta conta neste dispositivo" }
            Result.failure(e)
        } catch (e: GetCredentialException) {
            AppLogger.e(TAG, "Erro do Credential Manager ao autenticar com passkey: ${e.type}", e)
            Result.failure(e)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro inesperado ao autenticar com passkey", e)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "PasskeyManager"
        const val PLATFORM_ANDROID = "android"

        /**
         * Indica se o erro representa cancelamento explícito pelo usuário.
         */
        fun isUserCancellation(error: Throwable?): Boolean =
            error is PasskeyCancelledException ||
                error is CreateCredentialCancellationException ||
                error is GetCredentialCancellationException ||
                error is CancellationException

        /**
         * Rótulo padrão amigável para o aparelho Android atual.
         */
        fun defaultDeviceName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            return when {
                model.isBlank() && manufacturer.isBlank() -> "Android"
                model.startsWith(manufacturer, ignoreCase = true) -> model
                manufacturer.isBlank() -> model
                else -> "$manufacturer $model".trim()
            }
        }
    }
}
