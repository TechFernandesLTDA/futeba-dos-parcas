package com.futebadosparcas.ui.onboarding

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.R
import com.futebadosparcas.data.auth.PendingAccountMerge
import com.futebadosparcas.data.auth.PendingAccountMergeStore
import com.futebadosparcas.data.repository.AuthRepository as AndroidAuthRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.futebadosparcas.domain.util.CpfValidator
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.FirebaseRegions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * ViewModel para verificacao de CPF.
 *
 * Spec: SPEC_FEATURE_PHONE_CPF_VERIFICATION.md (R3, R6, Fase 3 #446)
 * Fix: SPEC_BUGFIX_2026-05-17_CPF_ANDROID_TOKEN_CLUSTER.md (H1-H3, #1303)
 *
 * Fluxo:
 * 1. Valida CPF client-side (CpfValidator KMP shared)
 * 2. Refresh de token com retry antes do callable (H1+H3)
 * 3. Chama Cloud Function verifyCpf (duplicate check + users_private)
 * 4. Chama Cloud Function setUserVerified (custom claim verified=true)
 * 5. Seta UiState.Success imediatamente apos sucesso server-side (H2)
 * 6. Refresh pós-verify em try/catch isolado e non-fatal (H2+H3)
 */
class CpfVerificationViewModel(
    private val functions: FirebaseFunctions,
    private val auth: FirebaseAuth,
    private val pendingMergeStore: PendingAccountMergeStore = PendingAccountMergeStore.Default,
    private val androidAuthRepository: AndroidAuthRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow<CpfVerificationUiState>(
        CpfVerificationUiState.Idle,
    )
    val uiState: StateFlow<CpfVerificationUiState> = _uiState.asStateFlow()

    private val _pendingMerge = MutableStateFlow<PendingAccountMerge?>(
        pendingMergeStore.getActive(),
    )
    val pendingMerge: StateFlow<PendingAccountMerge?> = _pendingMerge.asStateFlow()

    private var pendingJob: Job? = null

    fun refreshPendingMerge() {
        _pendingMerge.value = pendingMergeStore.getActive()
    }

    /**
     * Tenta refresh do token do usuario com backoff exponencial (ate 3 tentativas).
     *
     * Backoff: 600ms / 1200ms / 1800ms entre tentativas.
     * Se todas as 3 tentativas falharem, propaga a excecao da ultima.
     *
     * Fix H1+H3: portado da saga web #1284/#1301.
     */
    internal suspend fun refreshTokenWithRetry(user: FirebaseUser) {
        repeat(3) { attempt ->
            try {
                user.getIdToken(true).await()
                return
            } catch (e: Exception) {
                if (attempt == 2) throw e
                delay((attempt + 1) * 600L)
            }
        }
    }

    /**
     * Conclui a unificação de conta quando `pendingMerge.status == "ready"`
     * (CPF já verificado na conta anterior — NÃO chama `verifyCpf` para evitar `ALREADY_EXISTS`).
     */
    fun completeReadyMerge() {
        val activeMerge = pendingMergeStore.getActive()
        _pendingMerge.value = activeMerge
        if (activeMerge == null || !activeMerge.isReady) {
            _uiState.value = CpfVerificationUiState.Idle
            return
        }
        val user = auth.currentUser
        if (user == null) {
            _uiState.value = CpfVerificationUiState.Error(
                "Sessao expirou. Faca login novamente.",
                R.string.error_session_expired,
            )
            return
        }

        pendingJob?.cancel()
        pendingJob = viewModelScope.launch {
            _uiState.value = CpfVerificationUiState.Verifying
            val providersToRelink: List<String>
            try {
                refreshTokenWithRetry(user)
                providersToRelink = executeCompleteAccountMerge(
                    requestId = activeMerge.requestId,
                    cpf = null,
                )

                runCatching {
                    functions
                        .getHttpsCallable("setUserVerified")
                        .call(emptyMap<String, Any?>())
                        .await()
                }.onFailure { err ->
                    AppLogger.w("CpfVerification") {
                        "setUserVerified after ready merge failed (non-fatal): ${err.message}"
                    }
                }

                recomputeProfileClaimNonFatal()
            } catch (e: Exception) {
                AppLogger.e("CpfVerification", "completeReadyMerge failed", e)
                _uiState.value = CpfVerificationUiState.Error(parseError(e), parseErrorResId(e))
                return@launch
            }

            pendingMergeStore.clear()
            _pendingMerge.value = null
            transitionAfterMergeOrVerify(user, providersToRelink)
        }
    }

    /**
     * Submete CPF para verificacao server-side (e conclui `completeAccountMerge` se houver `pending_cpf`).
     */
    fun verifyCpf(cpf: String) {
        val activeMerge = pendingMergeStore.getActive()
        _pendingMerge.value = activeMerge
        if (activeMerge != null && activeMerge.isReady) {
            completeReadyMerge()
            return
        }

        if (!CpfValidator.isValid(cpf)) {
            _uiState.value = CpfVerificationUiState.Error(
                "CPF invalido. Confira os digitos.",
                R.string.error_cpf_invalid_digits,
            )
            return
        }
        val user = auth.currentUser
        if (user == null) {
            _uiState.value = CpfVerificationUiState.Error(
                "Sessao expirou. Faca login novamente.",
                R.string.error_session_expired,
            )
            return
        }

        val strippedCpf = CpfValidator.strip(cpf)
        pendingJob?.cancel()
        pendingJob = viewModelScope.launch {
            _uiState.value = CpfVerificationUiState.Verifying
            var providersToRelink: List<String> = emptyList()
            try {
                // H1+H3: refresh pre-chamada com retry/backoff para evitar token stale
                refreshTokenWithRetry(user)

                // Cloud Function valida + checa duplicate + salva users_private
                val verifyResult = functions
                    .getHttpsCallable("verifyCpf")
                    .call(mapOf("cpf" to strippedCpf))
                    .await()

                @Suppress("UNCHECKED_CAST")
                val data = verifyResult.data as? Map<String, Any?>
                val success = data?.get("success") as? Boolean ?: false
                if (!success) {
                    error("verifyCpf returned success=false")
                }

                // Marca usuario como verified=true (custom claim)
                functions
                    .getHttpsCallable("setUserVerified")
                    .call(emptyMap<String, Any?>())
                    .await()

                // Se havia merge pendente (status == "pending_cpf"), conclui a unificação agora
                if (activeMerge != null) {
                    providersToRelink = executeCompleteAccountMerge(
                        requestId = activeMerge.requestId,
                        cpf = strippedCpf,
                    )
                    pendingMergeStore.clear()
                    _pendingMerge.value = null
                }

                recomputeProfileClaimNonFatal()
            } catch (e: Exception) {
                AppLogger.e("CpfVerification", "verifyCpf failed", e)
                _uiState.value = CpfVerificationUiState.Error(parseError(e), parseErrorResId(e))
                return@launch
            }

            transitionAfterMergeOrVerify(user, providersToRelink)
        }
    }

    private suspend fun executeCompleteAccountMerge(
        requestId: String,
        cpf: String?,
    ): List<String> {
        val payload = buildMap<String, Any> {
            put("requestId", requestId)
            cpf?.takeIf { it.isNotBlank() }?.let { put("cpf", it) }
        }
        val mergeResult = functions
            .getHttpsCallable("completeAccountMerge")
            .call(payload)
            .await()

        val dataMap = mergeResult.data as? Map<*, *>
        val rawProviders = dataMap?.get("providersToRelink") as? List<*>
        return rawProviders
            .orEmpty()
            .mapNotNull { (it as? String)?.trim() }
            .filter { it in SUPPORTED_RELINK_PROVIDERS }
            .distinct()
    }

    private suspend fun recomputeProfileClaimNonFatal() {
        try {
            kotlinx.coroutines.withTimeout(3_000L) {
                functions
                    .getHttpsCallable("recomputeMyProfileClaim")
                    .call(emptyMap<String, Any?>())
                    .await()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            AppLogger.w("CpfVerification") {
                "recomputeMyProfileClaim timed out (non-fatal): ${e.message}"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("CpfVerification") {
                "recomputeMyProfileClaim failed (non-fatal): ${e.message}"
            }
        }
    }

    private suspend fun transitionAfterMergeOrVerify(
        user: FirebaseUser,
        providersToRelink: List<String>,
    ) {
        if (providersToRelink.isNotEmpty()) {
            _uiState.value = CpfVerificationUiState.RelinkProviders(
                providersToRelink = providersToRelink,
            )
        } else {
            _uiState.value = CpfVerificationUiState.Success
        }

        warmUpVerifiedToken(user)
    }

    private suspend fun warmUpVerifiedToken(user: FirebaseUser) {
        for (attempt in 0 until 3) {
            try {
                val tokenResult = user.getIdToken(true).await()
                val tokenVerified = tokenResult?.claims?.get("verified") as? Boolean ?: false
                if (!tokenVerified) {
                    AppLogger.w("CpfVerification") {
                        "Post-verify token still missing verified=true on attempt $attempt"
                    }
                }
                break
            } catch (e: Exception) {
                AppLogger.w("CpfVerification") {
                    "Post-verify refresh attempt $attempt failed: ${e.message}"
                }
                if (attempt < 2) delay(500L)
            }
        }
    }

    fun relinkGoogle(idToken: String) {
        val relinkState = _uiState.value as? CpfVerificationUiState.RelinkProviders ?: return
        val repo = androidAuthRepository ?: return
        pendingJob?.cancel()
        pendingJob = viewModelScope.launch {
            _uiState.value = relinkState.copy(busyProvider = PROVIDER_GOOGLE, errorMessage = null)
            val result = repo.linkGoogleAccount(idToken)
            val latest = (_uiState.value as? CpfVerificationUiState.RelinkProviders) ?: relinkState
            if (result.isSuccess) {
                val updatedRelinked = latest.relinkedProviders + PROVIDER_GOOGLE
                if (updatedRelinked.containsAll(latest.providersToRelink)) {
                    _uiState.value = CpfVerificationUiState.Success
                } else {
                    _uiState.value = latest.copy(
                        relinkedProviders = updatedRelinked,
                        busyProvider = null,
                        errorMessage = null,
                    )
                }
            } else {
                _uiState.value = latest.copy(
                    busyProvider = null,
                    errorMessage = "Não foi possível revincular a Conta Google. Você pode fazer isso depois no perfil.",
                )
            }
        }
    }

    fun relinkApple(activity: Activity) {
        val relinkState = _uiState.value as? CpfVerificationUiState.RelinkProviders ?: return
        val repo = androidAuthRepository ?: return
        pendingJob?.cancel()
        pendingJob = viewModelScope.launch {
            _uiState.value = relinkState.copy(busyProvider = PROVIDER_APPLE, errorMessage = null)
            val result = repo.linkAppleAccount(activity)
            val latest = (_uiState.value as? CpfVerificationUiState.RelinkProviders) ?: relinkState
            if (result.isSuccess) {
                val updatedRelinked = latest.relinkedProviders + PROVIDER_APPLE
                if (updatedRelinked.containsAll(latest.providersToRelink)) {
                    _uiState.value = CpfVerificationUiState.Success
                } else {
                    _uiState.value = latest.copy(
                        relinkedProviders = updatedRelinked,
                        busyProvider = null,
                        errorMessage = null,
                    )
                }
            } else {
                val msg = result.exceptionOrNull()?.message.orEmpty()
                val canceled = msg.contains("canceled", ignoreCase = true) ||
                    msg.contains("cancelled", ignoreCase = true)
                _uiState.value = latest.copy(
                    busyProvider = null,
                    errorMessage = if (canceled) null else "Não foi possível revincular a Conta Apple. Você pode fazer isso depois no perfil.",
                )
            }
        }
    }

    fun finishAfterRelink() {
        if (_uiState.value is CpfVerificationUiState.RelinkProviders) {
            _uiState.value = CpfVerificationUiState.Success
        }
    }

    /**
     * Mapeia excecao para mensagem amigavel.
     *
     * #1310 L4: usa FirebaseFunctionsException.code (estavel) em vez de match
     * fragil na message. Fallback para parsing de string apenas quando a
     * excecao NAO e FirebaseFunctionsException (ex.: erro de rede, mocks).
     */
    private fun parseError(e: Exception): String {
        val ffe = e as? FirebaseFunctionsException
            ?: e.cause as? FirebaseFunctionsException
        if (ffe != null) {
            return when (ffe.code) {
                FirebaseFunctionsException.Code.ALREADY_EXISTS ->
                    "Este CPF ja esta cadastrado em outra conta"
                FirebaseFunctionsException.Code.INVALID_ARGUMENT -> "CPF invalido"
                FirebaseFunctionsException.Code.PERMISSION_DENIED ->
                    "CPF ja cadastrado. Entre em contato com o suporte."
                FirebaseFunctionsException.Code.UNAUTHENTICATED ->
                    "Login expirou. Faca login novamente."
                else -> "Erro ao verificar CPF. Tente novamente."
            }
        }

        // Fallback: excecao nao-Functions (rede, runtime). Mantem parsing por
        // string para compatibilidade com casos sem code estruturado.
        val msg = e.message.orEmpty()
        return when {
            msg.contains("already-exists") ->
                "Este CPF ja esta cadastrado em outra conta"
            msg.contains("invalid-argument") -> "CPF invalido"
            msg.contains("permission-denied") ->
                "CPF ja cadastrado. Entre em contato com o suporte."
            msg.contains("unauthenticated") ->
                "Login expirou. Faca login novamente."
            else -> "Erro ao verificar CPF. Tente novamente."
        }
    }

    /**
     * Mapeia excecao para resId de mensagem amigavel (i18n).
     * Espelha [parseError] para permitir traducao em values-en/values-es.
     */
    @StringRes
    private fun parseErrorResId(e: Exception): Int {
        val ffe = e as? FirebaseFunctionsException
            ?: e.cause as? FirebaseFunctionsException
        if (ffe != null) {
            return when (ffe.code) {
                FirebaseFunctionsException.Code.ALREADY_EXISTS ->
                    R.string.error_cpf_already_registered
                FirebaseFunctionsException.Code.INVALID_ARGUMENT -> R.string.error_cpf_invalid
                FirebaseFunctionsException.Code.PERMISSION_DENIED ->
                    R.string.error_cpf_contact_support
                FirebaseFunctionsException.Code.UNAUTHENTICATED ->
                    R.string.error_login_expired
                else -> R.string.error_cpf_verification
            }
        }

        val msg = e.message.orEmpty()
        return when {
            msg.contains("already-exists") -> R.string.error_cpf_already_registered
            msg.contains("invalid-argument") -> R.string.error_cpf_invalid
            msg.contains("permission-denied") -> R.string.error_cpf_contact_support
            msg.contains("unauthenticated") -> R.string.error_login_expired
            else -> R.string.error_cpf_verification
        }
    }

    override fun onCleared() {
        super.onCleared()
        pendingJob?.cancel()
    }

    companion object {
        const val PROVIDER_GOOGLE = "google.com"
        const val PROVIDER_APPLE = "apple.com"
        private val SUPPORTED_RELINK_PROVIDERS = setOf(PROVIDER_GOOGLE, PROVIDER_APPLE)
    }
}

sealed class CpfVerificationUiState {
    object Idle : CpfVerificationUiState()
    object Verifying : CpfVerificationUiState()
    data class RelinkProviders(
        val providersToRelink: List<String>,
        val relinkedProviders: Set<String> = emptySet(),
        val busyProvider: String? = null,
        val errorMessage: String? = null,
    ) : CpfVerificationUiState()
    object Success : CpfVerificationUiState()
    data class Error(val message: String, @StringRes val errorResId: Int? = null) : CpfVerificationUiState()
}
