package com.futebadosparcas.ui.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.GroupInvite
import com.futebadosparcas.domain.model.GroupMember
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.GroupRepository
import com.futebadosparcas.domain.repository.InviteRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Estados da tela
sealed class SearchUsersState {
    object Idle : SearchUsersState()
    object Loading : SearchUsersState()
    data class Success(val users: List<User>) : SearchUsersState()
    data class Error(val message: String) : SearchUsersState()
    object Empty : SearchUsersState()
}

sealed class GroupPendingInvitesState {
    object Idle : GroupPendingInvitesState()
    object Loading : GroupPendingInvitesState()
    data class Success(val invites: List<GroupInvite>) : GroupPendingInvitesState()
    data class Error(val message: String) : GroupPendingInvitesState()
}

sealed class GroupMembersState {
    object Idle : GroupMembersState()
    object Loading : GroupMembersState()
    data class Success(val members: List<GroupMember>) : GroupMembersState()
    data class Error(val message: String) : GroupMembersState()
}

sealed class InviteActionState {
    object Idle : InviteActionState()
    data class InviteSent(val message: String) : InviteActionState()
    data class Error(val message: String) : InviteActionState()
}

class InviteViewModel(
    private val userRepository: UserRepository,
    private val inviteRepository: InviteRepository,
    private val groupRepository: GroupRepository
) : ViewModel() {

    private val _searchUsersState = MutableStateFlow<SearchUsersState>(SearchUsersState.Idle)
    val searchUsersState: StateFlow<SearchUsersState> = _searchUsersState.asStateFlow()

    private val _groupPendingInvitesState = MutableStateFlow<GroupPendingInvitesState>(GroupPendingInvitesState.Idle)
    val groupPendingInvitesState: StateFlow<GroupPendingInvitesState> = _groupPendingInvitesState.asStateFlow()

    private val _groupMembersState = MutableStateFlow<GroupMembersState>(GroupMembersState.Idle)
    val groupMembersState: StateFlow<GroupMembersState> = _groupMembersState.asStateFlow()

    private val _inviteActionState = MutableStateFlow<InviteActionState>(InviteActionState.Idle)
    val inviteActionState: StateFlow<InviteActionState> = _inviteActionState.asStateFlow()

    private val _invitingUserIds = MutableStateFlow<Set<String>>(emptySet())
    val invitingUserIds: StateFlow<Set<String>> = _invitingUserIds.asStateFlow()

    private var searchJob: Job? = null
    private var invitesJob: Job? = null
    private var membersJob: Job? = null

    fun searchUsers(query: String, immediate: Boolean = false) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (!immediate && query.isNotBlank()) {
                delay(300)
            }
            _searchUsersState.value = SearchUsersState.Loading
            val result = userRepository.searchUsers(query.trim())
            result.fold(
                onSuccess = { users ->
                    _searchUsersState.value = if (users.isEmpty()) {
                        SearchUsersState.Empty
                    } else {
                        SearchUsersState.Success(users)
                    }
                },
                onFailure = { e ->
                    _searchUsersState.value = SearchUsersState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "buscar usuários")
                    )
                }
            )
        }
    }

    fun loadGroupPendingInvites(groupId: String) {
        invitesJob?.cancel()
        invitesJob = viewModelScope.launch {
            _groupPendingInvitesState.value = GroupPendingInvitesState.Loading
            val result = inviteRepository.getGroupPendingInvites(groupId)
            result.fold(
                onSuccess = { invites ->
                    _groupPendingInvitesState.value = GroupPendingInvitesState.Success(invites)
                },
                onFailure = { e ->
                    _groupPendingInvitesState.value = GroupPendingInvitesState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "carregar convites pendentes")
                    )
                }
            )
        }
    }

    fun loadGroupMembers(groupId: String) {
        membersJob?.cancel()
        membersJob = viewModelScope.launch {
            _groupMembersState.value = GroupMembersState.Loading
            val result = groupRepository.getGroupMembers(groupId)
            result.fold(
                onSuccess = { members ->
                    _groupMembersState.value = GroupMembersState.Success(members)
                },
                onFailure = { e ->
                    _groupMembersState.value = GroupMembersState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "carregar membros do grupo")
                    )
                }
            )
        }
    }

    fun inviteUser(groupId: String, invitedUserId: String) {
        if (invitedUserId in _invitingUserIds.value) return
        viewModelScope.launch {
            _invitingUserIds.value = _invitingUserIds.value + invitedUserId
            try {
                val result = inviteRepository.createInvite(groupId, invitedUserId)
                result.fold(
                    onSuccess = {
                        _inviteActionState.value = InviteActionState.InviteSent("Convite enviado com sucesso!")
                    },
                    onFailure = { e ->
                        _inviteActionState.value = InviteActionState.Error(
                            FirestoreErrorMapper.toUserMessage(e.message, "enviar o convite")
                        )
                    }
                )
            } finally {
                _invitingUserIds.value = _invitingUserIds.value - invitedUserId
            }
        }
    }

    fun resetActionState() {
        _inviteActionState.value = InviteActionState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        searchJob?.cancel()
        invitesJob?.cancel()
        membersJob?.cancel()
    }
}