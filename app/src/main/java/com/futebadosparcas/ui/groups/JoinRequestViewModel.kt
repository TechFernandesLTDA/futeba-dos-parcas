package com.futebadosparcas.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.GroupJoinRequest
import com.futebadosparcas.domain.model.GroupJoinRequestNotAllowedException
import com.futebadosparcas.domain.model.GroupJoinRequestStatus
import com.futebadosparcas.domain.repository.GroupRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Estado do request do USUARIO ATUAL em um grupo (issue #517 Phase 2).
 */
sealed class MyJoinRequestState {
    data object Loading : MyJoinRequestState()
    data object NotRequested : MyJoinRequestState()
    data class Pending(val request: GroupJoinRequest) : MyJoinRequestState()
    data class Approved(val request: GroupJoinRequest) : MyJoinRequestState()
    data class Rejected(val request: GroupJoinRequest) : MyJoinRequestState()

    /** Vínculo REMOVED, BLOCKED ou BANNED: não dá para pedir (#4629 item 22). */
    data object NotAllowed : MyJoinRequestState()
    data class Error(val message: String) : MyJoinRequestState()
}

/**
 * ViewModel para join_requests (issue #517 Phase 2).
 *
 * Carrega o request do usuario atual + lista de pending (se owner/admin).
 * Tela usa apenas as partes que precisa.
 *
 * Migrado em 2026-05-07: agora usa `GroupRepository` (shared, cross-platform)
 * em vez de `JoinRequestRepository` (Android-only). iOS e Android compartilham
 * a mesma logica via `nativeAndAndroidMain`.
 */
class JoinRequestViewModel(
    private val groupRepository: GroupRepository,
) : ViewModel() {

    private val _myRequestState =
        MutableStateFlow<MyJoinRequestState>(MyJoinRequestState.Loading)
    val myRequestState: StateFlow<MyJoinRequestState> = _myRequestState.asStateFlow()

    private val _pendingRequests = MutableStateFlow<List<GroupJoinRequest>>(emptyList())
    val pendingRequests: StateFlow<List<GroupJoinRequest>> = _pendingRequests.asStateFlow()

    private val _pendingRequestsError = MutableStateFlow<Throwable?>(null)
    val pendingRequestsError: StateFlow<Throwable?> = _pendingRequestsError.asStateFlow()

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _actioningRequesterId = MutableStateFlow<String?>(null)
    val actioningRequesterId: StateFlow<String?> = _actioningRequesterId.asStateFlow()

    private var myRequestJob: Job? = null
    private var pendingJob: Job? = null

    /**
     * Inicia listener do request do usuario atual neste grupo.
     */
    fun observeMyRequest(groupId: String) {
        myRequestJob?.cancel()
        _myRequestState.value = MyJoinRequestState.Loading
        myRequestJob = groupRepository.observeMyJoinRequest(groupId)
            .onEach { req ->
                _myRequestState.value = when (req?.status) {
                    null -> MyJoinRequestState.NotRequested
                    GroupJoinRequestStatus.PENDING -> MyJoinRequestState.Pending(req)
                    GroupJoinRequestStatus.APPROVED -> MyJoinRequestState.Approved(req)
                    GroupJoinRequestStatus.REJECTED -> MyJoinRequestState.Rejected(req)
                }
            }
            .catch { e ->
                _myRequestState.value = MyJoinRequestState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar pedido")
                )
            }
            .launchIn(viewModelScope)
    }

    /**
     * Inicia listener de pending requests (apenas owner/admin tem rule de read).
     */
    fun observePendingRequests(groupId: String) {
        pendingJob?.cancel()
        pendingJob = groupRepository.observePendingJoinRequests(groupId)
            .onEach { items ->
                _pendingRequestsError.value = null
                _pendingRequests.value = items
            }
            .catch { error ->
                AppLogger.e(TAG, "Erro ao observar pedidos pendentes", error)
                _pendingRequestsError.value = error
            }
            .launchIn(viewModelScope)
    }

    fun requestJoin(groupId: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val result = groupRepository.createJoinRequest(groupId)
                val error = result.exceptionOrNull()
                if (error != null) {
                    _myRequestState.value = if (error is GroupJoinRequestNotAllowedException) {
                        MyJoinRequestState.NotAllowed
                    } else {
                        MyJoinRequestState.Error(
                            FirestoreErrorMapper.toUserMessage(error.message, "Erro ao enviar pedido")
                        )
                    }
                }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun cancelRequest(groupId: String) {
        if (_isSubmitting.value) return
        viewModelScope.launch {
            _isSubmitting.value = true
            try {
                val result = groupRepository.cancelMyJoinRequest(groupId)
                if (result.isFailure) {
                    _myRequestState.value = MyJoinRequestState.Error(
                        FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao cancelar pedido"
                        )
                    )
                }
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    fun approve(groupId: String, requesterId: String) {
        if (_actioningRequesterId.value != null) return
        viewModelScope.launch {
            _actioningRequesterId.value = requesterId
            try {
                val result = groupRepository.approveJoinRequest(groupId, requesterId)
                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    _pendingRequestsError.value = Exception(
                        FirestoreErrorMapper.toUserMessage(error?.message, "Erro ao aprovar pedido"),
                        error
                    )
                }
            } finally {
                _actioningRequesterId.value = null
            }
        }
    }

    fun reject(groupId: String, requesterId: String) {
        if (_actioningRequesterId.value != null) return
        viewModelScope.launch {
            _actioningRequesterId.value = requesterId
            try {
                val result = groupRepository.rejectJoinRequest(groupId, requesterId)
                if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    _pendingRequestsError.value = Exception(
                        FirestoreErrorMapper.toUserMessage(error?.message, "Erro ao rejeitar pedido"),
                        error
                    )
                }
            } finally {
                _actioningRequesterId.value = null
            }
        }
    }

    override fun onCleared() {
        myRequestJob?.cancel()
        pendingJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val TAG = "JoinRequestViewModel"
    }
}
