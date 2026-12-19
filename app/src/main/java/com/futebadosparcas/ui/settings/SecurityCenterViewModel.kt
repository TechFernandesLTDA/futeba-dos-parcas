package com.futebadosparcas.ui.settings

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.R
import com.futebadosparcas.data.auth.PasskeyManager
import com.futebadosparcas.domain.model.SecurityCenterState
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.PreferencesManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Estado imutável da Central de Segurança (Android).
 */
data class SecurityCenterUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val busyAction: String? = null,
    @StringRes val loadErrorRes: Int? = null,
    val securityState: SecurityCenterState = SecurityCenterState(),
    val pendingTotpEnrollment: TotpEnrollmentResult? = null,
    val generatedRecoveryCodes: List<String> = emptyList(),
    val verifiedReceipts: Map<String, SecurityReceiptVerificationResult> = emptyMap(),
    val verifyingEventId: String? = null,
    val biometricLockEnabled: Boolean = true
) {
    val displayScore: Int
        get() = securityState.securityScore.coerceIn(0, 100)
}

/**
 * Eventos transitórios exibidos em Snackbar na Central de Segurança.
 */
sealed interface SecurityCenterEvent {
    data class ShowSuccess(
        @StringRes val messageRes: Int,
        val formatArg: String? = null
    ) : SecurityCenterEvent

    data class ShowError(
        @StringRes val messageRes: Int,
        val formatArg: String? = null
    ) : SecurityCenterEvent
}

/**
 * ViewModel da Central de Segurança:
 * - Score 0–100 e postura pós-quântica (NIST FIPS 203 ML-KEM-768 + FIPS 204 ML-DSA-65)
 * - Registro e revogação de Passkeys nativas (`CredentialManager`)
 * - Ativação, confirmação, desativação e regeneração de códigos de recuperação 2FA TOTP
 * - Encerramento de todas as outras sessões ativas
 * - Verificação server-side de recibos de auditoria assinados
 * - Toggle do bloqueio biométrico local via [PreferencesManager]
 */
class SecurityCenterViewModel(
    private val authRepository: AuthRepository,
    private val passkeyManager: PasskeyManager,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SecurityCenterUiState(
            isLoading = true,
            biometricLockEnabled = preferencesManager.isBiometricLockEnabled()
        )
    )
    val uiState: StateFlow<SecurityCenterUiState> = _uiState.asStateFlow()

    private val _events = Channel<SecurityCenterEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        loadState()
    }

    /**
     * Carrega ou atualiza o estado completo da Central de Segurança a partir do backend.
     */
    fun loadState(showLoadingSpinner: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = showLoadingSpinner,
                    loadErrorRes = null,
                    biometricLockEnabled = preferencesManager.isBiometricLockEnabled()
                )
            }
            authRepository.getSecurityCenterState()
                .onSuccess { remoteState ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            loadErrorRes = null,
                            securityState = remoteState
                        )
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao carregar Central de Segurança", error)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            loadErrorRes = R.string.security_center_load_error
                        )
                    }
                }
        }
    }

    /**
     * Inicia o registro de uma nova Passkey FIDO2 via AndroidX Credential Manager.
     * Cancelamentos explícitos do usuário são ignorados silenciosamente.
     */
    fun registerPasskey(activity: Activity, deviceName: String) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_PASSKEY_ADD) }
            val result = passkeyManager.registerPasskey(activity, deviceName)
            result
                .onSuccess { verified ->
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    if (verified) {
                        _events.send(SecurityCenterEvent.ShowSuccess(R.string.security_center_passkeys_added))
                        refreshSilently()
                    } else {
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_passkeys_add_error))
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    if (PasskeyManager.isUserCancellation(error)) {
                        if (error is CancellationException) throw error
                        return@onFailure
                    }
                    AppLogger.e(TAG, "Erro ao registrar passkey", error)
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_passkeys_add_error))
                }
        }
    }

    /**
     * Revoga uma Passkey registrada pelo seu `credentialId`.
     */
    fun revokePasskey(credentialId: String) {
        if (_uiState.value.isBusy || credentialId.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_PASSKEY_REVOKE) }
            authRepository.revokeUserPasskey(credentialId)
                .onSuccess { revoked ->
                    _uiState.update { state ->
                        val updatedPasskeys = if (revoked) {
                            state.securityState.passkeys.filterNot { it.credentialId == credentialId }
                        } else {
                            state.securityState.passkeys
                        }
                        state.copy(
                            isBusy = false,
                            busyAction = null,
                            securityState = state.securityState.copy(passkeys = updatedPasskeys)
                        )
                    }
                    if (revoked) {
                        _events.send(SecurityCenterEvent.ShowSuccess(R.string.security_center_passkeys_revoked))
                        refreshSilently()
                    } else {
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_passkeys_revoke_error))
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao revogar passkey", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_passkeys_revoke_error))
                }
        }
    }

    /**
     * Solicita uma nova chave secreta TOTP ao backend para iniciar o enrollment de 2FA.
     */
    fun startTotpEnrollment() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_TOTP_ENROLL) }
            authRepository.enrollTotpMfa()
                .onSuccess { enrollment ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            busyAction = null,
                            pendingTotpEnrollment = enrollment
                        )
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao iniciar enrollment TOTP", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_error))
                }
        }
    }

    fun cancelTotpEnrollment() {
        _uiState.update { it.copy(pendingTotpEnrollment = null) }
    }

    /**
     * Confirma o enrollment do 2FA TOTP com o código de 6 dígitos e expõe os 8 códigos de recuperação.
     */
    fun confirmTotpEnrollment(code: String) {
        val sanitizedCode = code.trim()
        if (!isValidTotpCode(sanitizedCode)) {
            viewModelScope.launch {
                _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_invalid_code))
            }
            return
        }
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_TOTP_CONFIRM) }
            authRepository.confirmTotpMfa(sanitizedCode)
                .onSuccess { result ->
                    if (result.enabled) {
                        _uiState.update { state ->
                            state.copy(
                                isBusy = false,
                                busyAction = null,
                                pendingTotpEnrollment = null,
                                generatedRecoveryCodes = result.recoveryCodes,
                                securityState = state.securityState.copy(
                                    mfaEnabled = true,
                                    recoveryCodesRemaining = result.recoveryCodes.size
                                )
                            )
                        }
                        _events.send(SecurityCenterEvent.ShowSuccess(R.string.security_center_totp_enabled_success))
                        refreshSilently()
                    } else {
                        _uiState.update { it.copy(isBusy = false, busyAction = null) }
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_invalid_code))
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao confirmar 2FA TOTP", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_error))
                }
        }
    }

    /**
     * Desativa o 2FA TOTP após validar o código de 6 dígitos ou código de recuperação.
     */
    fun disableTotp(code: String) {
        val sanitizedCode = code.trim()
        if (sanitizedCode.length < 6) {
            viewModelScope.launch {
                _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_invalid_code))
            }
            return
        }
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_TOTP_DISABLE) }
            authRepository.disableTotpMfa(sanitizedCode)
                .onSuccess { disabled ->
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            busyAction = null,
                            generatedRecoveryCodes = emptyList(),
                            securityState = if (disabled) {
                                state.securityState.copy(mfaEnabled = false, recoveryCodesRemaining = 0)
                            } else {
                                state.securityState
                            }
                        )
                    }
                    if (disabled) {
                        _events.send(SecurityCenterEvent.ShowSuccess(R.string.security_center_totp_disabled_success))
                        refreshSilently()
                    } else {
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_error))
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao desativar 2FA TOTP", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_error))
                }
        }
    }

    /**
     * Regenera os 8 códigos de recuperação do 2FA TOTP, invalidando os anteriores.
     */
    fun regenerateRecoveryCodes(code: String) {
        val sanitizedCode = code.trim()
        if (!isValidTotpCode(sanitizedCode)) {
            viewModelScope.launch {
                _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_invalid_code))
            }
            return
        }
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_TOTP_REGENERATE) }
            authRepository.regenerateRecoveryCodes(sanitizedCode)
                .onSuccess { codes ->
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            busyAction = null,
                            generatedRecoveryCodes = codes,
                            securityState = state.securityState.copy(recoveryCodesRemaining = codes.size)
                        )
                    }
                    _events.send(SecurityCenterEvent.ShowSuccess(R.string.security_center_totp_regenerated))
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao regenerar códigos de recuperação", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_totp_error))
                }
        }
    }

    fun dismissRecoveryCodes() {
        _uiState.update { it.copy(generatedRecoveryCodes = emptyList()) }
    }

    /**
     * Revoga todas as outras sessões ativas no backend, opcionalmente preservando `keepSessionId`.
     */
    fun revokeAllOtherSessions(keepSessionId: String? = null) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyAction = ACTION_REVOKE_SESSIONS) }
            authRepository.revokeAllOtherSessions(keepSessionId)
                .onSuccess { result ->
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    if (result.revoked) {
                        _events.send(
                            SecurityCenterEvent.ShowSuccess(
                                R.string.security_center_sessions_revoked,
                                formatArg = result.revokedCount.toString()
                            )
                        )
                        refreshSilently()
                    } else {
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_sessions_revoke_error))
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao encerrar outras sessões", error)
                    _uiState.update { it.copy(isBusy = false, busyAction = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_sessions_revoke_error))
                }
        }
    }

    /**
     * Verifica no servidor a assinatura híbrida pós-quântica (Ed25519 + ML-DSA-65) de um evento de auditoria.
     */
    fun verifySecurityReceipt(eventId: String) {
        if (eventId.isBlank() || _uiState.value.verifyingEventId == eventId) return
        viewModelScope.launch {
            _uiState.update { it.copy(verifyingEventId = eventId) }
            authRepository.verifySecurityReceipt(eventId)
                .onSuccess { receipt ->
                    _uiState.update { state ->
                        state.copy(
                            verifyingEventId = null,
                            verifiedReceipts = state.verifiedReceipts + (eventId to receipt)
                        )
                    }
                    if (receipt.valid) {
                        _events.send(
                            SecurityCenterEvent.ShowSuccess(
                                R.string.security_center_audit_verified_valid,
                                formatArg = receipt.alg.ifBlank { receipt.standard }
                            )
                        )
                    } else {
                        _events.send(SecurityCenterEvent.ShowError(R.string.security_center_audit_verified_invalid))
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    AppLogger.e(TAG, "Erro ao verificar recibo de auditoria", error)
                    _uiState.update { it.copy(verifyingEventId = null) }
                    _events.send(SecurityCenterEvent.ShowError(R.string.security_center_audit_verify_error))
                }
        }
    }

    /**
     * Persiste a preferência de bloqueio biométrico em armazenamento criptografado local.
     */
    fun setBiometricLockEnabled(enabled: Boolean) {
        preferencesManager.setBiometricLockEnabled(enabled)
        _uiState.update { it.copy(biometricLockEnabled = enabled) }
        viewModelScope.launch {
            _events.send(
                SecurityCenterEvent.ShowSuccess(
                    if (enabled) R.string.security_center_biometric_enabled
                    else R.string.security_center_biometric_disabled
                )
            )
        }
    }

    private suspend fun refreshSilently() {
        authRepository.getSecurityCenterState()
            .onSuccess { remoteState ->
                _uiState.update { it.copy(securityState = remoteState, loadErrorRes = null) }
            }
            .onFailure { error ->
                if (error is CancellationException) throw error
                AppLogger.d(TAG) { "Falha ao atualizar Central de Segurança em background: ${error.message}" }
            }
    }

    private fun isValidTotpCode(code: String): Boolean =
        code.length == 6 && code.all { it.isDigit() }

    companion object {
        private const val TAG = "SecurityCenterVM"
        const val ACTION_PASSKEY_ADD = "passkey_add"
        const val ACTION_PASSKEY_REVOKE = "passkey_revoke"
        const val ACTION_TOTP_ENROLL = "totp_enroll"
        const val ACTION_TOTP_CONFIRM = "totp_confirm"
        const val ACTION_TOTP_DISABLE = "totp_disable"
        const val ACTION_TOTP_REGENERATE = "totp_regenerate"
        const val ACTION_REVOKE_SESSIONS = "revoke_sessions"
    }
}
