package com.futebadosparcas.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.ui.core.friendlyAuthError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class RegisterViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _registerState = MutableStateFlow<RegisterState>(RegisterState.Idle)
    val registerState: StateFlow<RegisterState> = _registerState

    private var registerJob: Job? = null

    fun registerWithEmailAndPassword(email: String, password: String, name: String) {
        registerJob?.cancel()
        registerJob = viewModelScope.launch {
            _registerState.value = RegisterState.Loading
            val trimmedName = name.trim()
            authRepository.signUp(email, password).fold(
                onSuccess = {
                    if (trimmedName.isNotEmpty()) {
                        // Persiste displayName no Firebase Auth e name em users/{uid},
                        // evitando que o nome informado no cadastro seja perdido.
                        authRepository.updateAuthAndProfileName(trimmedName)
                    }
                    authRepository.getCurrentUser().fold(
                        onSuccess = { user ->
                            val resolvedUser = if (user.name.isBlank() && trimmedName.isNotEmpty()) {
                                user.copy(name = trimmedName)
                            } else {
                                user
                            }
                            _registerState.value = RegisterState.Success(resolvedUser)
                        },
                        onFailure = { error ->
                            _registerState.value = RegisterState.Error(
                                friendlyAuthError(error.message, "Conta criada, mas falha ao carregar perfil")
                            )
                        }
                    )
                },
                onFailure = { error ->
                    _registerState.value = RegisterState.Error(
                        friendlyAuthError(error.message, "Erro ao criar conta")
                    )
                }
            )
        }
    }

    fun resetState() {
        _registerState.value = RegisterState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        registerJob?.cancel()
    }
}

sealed class RegisterState {
    object Idle : RegisterState()
    object Loading : RegisterState()
    data class Success(val user: User) : RegisterState()
    data class Error(val message: String) : RegisterState()
}
