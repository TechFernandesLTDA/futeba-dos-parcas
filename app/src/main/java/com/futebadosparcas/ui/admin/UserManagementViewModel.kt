package com.futebadosparcas.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.model.UserRole
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class UserManagementViewModel(
    private val userRepository: UserRepository,
    private val firebaseFunctions: FirebaseFunctions
) : ViewModel() {

    private val _uiState = MutableStateFlow<UserManagementUiState>(UserManagementUiState.Loading)
    val uiState: StateFlow<UserManagementUiState> = _uiState

    private var allUsers: List<User> = emptyList()

    // Rastrear jobs para cancelamento adequado
    private var loadJob: Job? = null
    private var updateRoleJob: Job? = null

    init {
        loadUsers()
    }

    fun loadUsers() {
        // Cancelar carregamento anterior para evitar race conditions
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = UserManagementUiState.Loading
            userRepository.getAllUsers().fold(
                onSuccess = { users ->
                    allUsers = users
                    _uiState.value = if (users.isEmpty()) {
                        UserManagementUiState.Empty
                    } else {
                        UserManagementUiState.Success(users)
                    }
                },
                onFailure = { error ->
                    _uiState.value = UserManagementUiState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "Erro ao carregar usuários")
                    )
                }
            )
        }
    }

    fun searchUsers(query: String) {
        if (query.isBlank()) {
            _uiState.value = if (allUsers.isEmpty()) {
                UserManagementUiState.Empty
            } else {
                UserManagementUiState.Success(allUsers)
            }
            return
        }
        val lowerQuery = query.lowercase().trim()
        val filtered = allUsers.filter {
            it.name.lowercase().contains(lowerQuery) ||
            it.email.lowercase().contains(lowerQuery)
        }
        _uiState.value = if (filtered.isEmpty()) {
            UserManagementUiState.Empty
        } else {
            UserManagementUiState.Success(filtered)
        }
    }

    fun updateUserRole(user: User, newRole: String) {
        // Whitelist derivada do enum canônico (#3185): inclui FIELD_OWNER e
        // remove MODERATOR (role inexistente). Fica à prova de novas roles.
        val validRoles = UserRole.entries.map { it.name }.toSet()
        if (newRole !in validRoles) {
            _uiState.value = UserManagementUiState.Error("Role inválida: $newRole")
            return
        }

        updateRoleJob?.cancel()
        updateRoleJob = viewModelScope.launch {
            try {
                firebaseFunctions
                    .getHttpsCallable("setUserRole")
                    .call(mapOf("uid" to user.id, "role" to newRole))
                    .await()
                loadUsers()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = UserManagementUiState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao atualizar permissão")
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        loadJob?.cancel()
        updateRoleJob?.cancel()
    }
}

sealed class UserManagementUiState {
    object Loading : UserManagementUiState()
    object Empty : UserManagementUiState()
    data class Success(val users: List<User>) : UserManagementUiState()
    data class Error(val message: String) : UserManagementUiState()
}
