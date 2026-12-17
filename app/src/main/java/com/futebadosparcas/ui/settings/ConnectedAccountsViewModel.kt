package com.futebadosparcas.ui.settings

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.R
import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.LinkedProviderDetail
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.AuthErrorMapper
import com.google.firebase.auth.FirebaseAuthException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * #3190 + Multi-Account: Estado da tela "Contas conectadas".
 */
sealed interface ConnectedAccountsUiState {
    data object Loading : ConnectedAccountsUiState
    data class Success(
        val providers: List<String>,
        val providerDetails: List<LinkedProviderDetail> = emptyList(),
        val primaryEmail: String? = null,
        val busyProvider: String? = null,
        val duplicateCredentialProvider: String? = null,
    ) : ConnectedAccountsUiState {
        /** Compatibilidade com consumidores legados que checam flag booleana de ocupação. */
        val isLinking: Boolean
            get() = busyProvider != null
    }
}

/** Eventos transitórios (snackbar/toast). */
sealed interface ConnectedAccountsEvent {
    data class ShowSuccess(@StringRes val messageRes: Int) : ConnectedAccountsEvent
    data class ShowError(@StringRes val messageRes: Int) : ConnectedAccountsEvent
}

/**
 * #3190 + Multi-Account: ViewModel da tela "Contas conectadas".
 * Permite vincular/desvincular Google e Apple, definir senha de acesso e orientar unificação
 * quando um provedor OAuth já estiver vinculado a outra conta.
 */
class ConnectedAccountsViewModel(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<ConnectedAccountsUiState>(
        ConnectedAccountsUiState.Loading,
    )
    val uiState: StateFlow<ConnectedAccountsUiState> = _uiState.asStateFlow()

    private val _events = Channel<ConnectedAccountsEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        refreshProviders()
    }

    /** Lista atual de provedores e detalhes vinculados a partir do FirebaseUser. */
    fun refreshProviders(duplicateCredentialProvider: String? = null) {
        val providers = authRepository.getLinkedProviders()
        val details = authRepository.getLinkedProviderDetails()
        val primaryEmail = authRepository.getCurrentUserEmail()
            ?: details.firstNotNullOfOrNull { it.email }
        _uiState.value = ConnectedAccountsUiState.Success(
            providers = providers,
            providerDetails = details,
            primaryEmail = primaryEmail,
            busyProvider = null,
            duplicateCredentialProvider = duplicateCredentialProvider,
        )
    }

    private fun setBusy(providerId: String) {
        val current = _uiState.value as? ConnectedAccountsUiState.Success
        if (current != null) {
            _uiState.value = current.copy(
                busyProvider = providerId,
                duplicateCredentialProvider = null,
            )
        } else {
            _uiState.value = ConnectedAccountsUiState.Success(
                providers = authRepository.getLinkedProviders(),
                providerDetails = authRepository.getLinkedProviderDetails(),
                primaryEmail = authRepository.getCurrentUserEmail(),
                busyProvider = providerId,
            )
        }
    }

    private fun isCredentialAlreadyInUse(error: Throwable?): Boolean {
        if (error == null) return false
        val code = (error as? FirebaseAuthException)?.errorCode.orEmpty()
        if (code == "ERROR_CREDENTIAL_ALREADY_IN_USE" ||
            code == "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"
        ) {
            return true
        }
        val msg = error.message.orEmpty()
        return msg.contains("credential-already-in-use", ignoreCase = true) ||
            msg.contains("ERROR_CREDENTIAL_ALREADY_IN_USE", ignoreCase = true)
    }

    private fun isRequiresRecentLogin(error: Throwable?): Boolean {
        if (error == null) return false
        val code = (error as? FirebaseAuthException)?.errorCode.orEmpty()
        if (code == "ERROR_REQUIRES_RECENT_LOGIN") return true
        return error.message?.contains("requires-recent-login", ignoreCase = true) == true
    }

    /**
     * Vincula conta Google usando o idToken obtido via Credential Manager.
     */
    fun linkGoogleAccount(idToken: String) {
        setBusy(PROVIDER_GOOGLE)
        viewModelScope.launch {
            val result = authRepository.linkGoogleAccount(idToken)
            var duplicateProvider: String? = null
            if (result.isSuccess) {
                _events.send(ConnectedAccountsEvent.ShowSuccess(R.string.connected_accounts_link_success))
            } else {
                val err = result.exceptionOrNull()
                AppLogger.e(TAG, "linkGoogleAccount falhou", err)
                when {
                    isCredentialAlreadyInUse(err) -> {
                        duplicateProvider = PROVIDER_GOOGLE
                    }
                    isRequiresRecentLogin(err) -> {
                        _events.send(ConnectedAccountsEvent.ShowError(R.string.auth_error_requires_recent_login))
                    }
                    else -> {
                        _events.send(ConnectedAccountsEvent.ShowError(R.string.connected_accounts_link_error))
                    }
                }
            }
            refreshProviders(duplicateCredentialProvider = duplicateProvider)
        }
    }

    /**
     * Desvincula conta Google (guard de método primário no repositório).
     */
    fun unlinkGoogleAccount() {
        setBusy(PROVIDER_GOOGLE)
        viewModelScope.launch {
            val result = authRepository.unlinkGoogleAccount()
            if (result.isSuccess) {
                _events.send(ConnectedAccountsEvent.ShowSuccess(R.string.connected_accounts_unlink_success))
            } else {
                val err = result.exceptionOrNull()
                AppLogger.e(TAG, "unlinkGoogleAccount falhou", err)
                val msgRes = if (err?.message == "app/require-primary-method") {
                    R.string.connected_accounts_cannot_unlink
                } else {
                    R.string.connected_accounts_unlink_error
                }
                _events.send(ConnectedAccountsEvent.ShowError(msgRes))
            }
            refreshProviders()
        }
    }

    /**
     * Vincula Conta Apple via OAuthProvider (Custom Tabs).
     */
    fun linkAppleAccount(activity: Activity) {
        setBusy(PROVIDER_APPLE)
        viewModelScope.launch {
            val result = authRepository.linkAppleAccount(activity)
            var duplicateProvider: String? = null
            if (result.isSuccess) {
                _events.send(ConnectedAccountsEvent.ShowSuccess(R.string.connected_accounts_link_apple_success))
            } else {
                val err = result.exceptionOrNull()
                val msg = err?.message.orEmpty()
                val isCancelled = msg.contains("canceled", ignoreCase = true) ||
                    msg.contains("cancelled", ignoreCase = true)
                if (!isCancelled) {
                    AppLogger.e(TAG, "linkAppleAccount falhou", err)
                    when {
                        isCredentialAlreadyInUse(err) -> {
                            duplicateProvider = PROVIDER_APPLE
                        }
                        isRequiresRecentLogin(err) -> {
                            _events.send(ConnectedAccountsEvent.ShowError(R.string.auth_error_requires_recent_login))
                        }
                        else -> {
                            _events.send(ConnectedAccountsEvent.ShowError(R.string.connected_accounts_link_apple_error))
                        }
                    }
                }
            }
            refreshProviders(duplicateCredentialProvider = duplicateProvider)
        }
    }

    /**
     * Desvincula Conta Apple (guard de método primário no repositório).
     */
    fun unlinkAppleAccount() {
        setBusy(PROVIDER_APPLE)
        viewModelScope.launch {
            val result = authRepository.unlinkAppleAccount()
            if (result.isSuccess) {
                _events.send(ConnectedAccountsEvent.ShowSuccess(R.string.connected_accounts_unlink_apple_success))
            } else {
                val err = result.exceptionOrNull()
                AppLogger.e(TAG, "unlinkAppleAccount falhou", err)
                val msgRes = if (err?.message == "app/require-primary-method") {
                    R.string.connected_accounts_cannot_unlink
                } else {
                    R.string.connected_accounts_unlink_apple_error
                }
                _events.send(ConnectedAccountsEvent.ShowError(msgRes))
            }
            refreshProviders()
        }
    }

    /**
     * Define uma senha de acesso (`password`) para conta que já possui e-mail autenticado.
     */
    fun linkEmailPassword(password: String) {
        if (password.length < MIN_PASSWORD_LENGTH) {
            viewModelScope.launch {
                _events.send(ConnectedAccountsEvent.ShowError(R.string.auth_error_weak_password))
            }
            return
        }
        setBusy(PROVIDER_PASSWORD)
        viewModelScope.launch {
            val result = authRepository.linkEmailPassword(password)
            if (result.isSuccess) {
                _events.send(ConnectedAccountsEvent.ShowSuccess(R.string.connected_accounts_set_password_success))
            } else {
                val err = result.exceptionOrNull()
                AppLogger.e(TAG, "linkEmailPassword falhou", err)
                val errorRes = if (err is FirebaseAuthException) {
                    AuthErrorMapper.mapAuthError(err)
                } else if (isRequiresRecentLogin(err)) {
                    R.string.auth_error_requires_recent_login
                } else {
                    R.string.connected_accounts_set_password_error
                }
                _events.send(ConnectedAccountsEvent.ShowError(errorRes))
            }
            refreshProviders()
        }
    }

    fun dismissDuplicateCredentialDialog() {
        val current = _uiState.value as? ConnectedAccountsUiState.Success ?: return
        _uiState.value = current.copy(duplicateCredentialProvider = null)
    }

    companion object {
        private const val TAG = "ConnectedAccountsVM"
        private const val MIN_PASSWORD_LENGTH = 6
        const val PROVIDER_GOOGLE = "google.com"
        const val PROVIDER_APPLE = "apple.com"
        const val PROVIDER_PASSWORD = "password"
    }
}
