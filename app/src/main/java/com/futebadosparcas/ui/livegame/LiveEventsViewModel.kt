package com.futebadosparcas.ui.livegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.GameEvent
import com.futebadosparcas.domain.model.LIVE_REACTION_EMOJIS
import com.futebadosparcas.domain.model.LiveClockCalculator
import com.futebadosparcas.domain.repository.LiveGameRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LiveEventsViewModel(
    private val liveGameRepository: LiveGameRepository
) : ViewModel() {

    companion object {
        private const val TAG = "LiveEventsViewModel"
    }

    private val _events = MutableStateFlow<List<GameEvent>>(emptyList())
    val events: StateFlow<List<GameEvent>> = _events.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _busyEventIds = MutableStateFlow<Set<String>>(emptySet())
    val busyEventIds: StateFlow<Set<String>> = _busyEventIds.asStateFlow()

    private val _actionMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val actionMessage: SharedFlow<String> = _actionMessage.asSharedFlow()

    private var eventsJob: Job? = null

    fun observeEvents(gameId: String) {
        eventsJob?.cancel()
        eventsJob = viewModelScope.launch {
            liveGameRepository.observeGameEvents(gameId)
                .catch { e ->
                    AppLogger.e(TAG, "Erro ao observar eventos do jogo: ${e.message}", e)
                    _error.value = FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar eventos")
                }
                .collect { eventsList ->
                    _error.value = null
                    _events.value = eventsList
                }
        }
    }

    fun deleteEvent(gameId: String, eventId: String) {
        if (gameId.isBlank() || eventId.isBlank()) return
        if (eventId in _busyEventIds.value) return
        viewModelScope.launch {
            _busyEventIds.update { it + eventId }
            val result = liveGameRepository.deleteGameEvent(gameId, eventId)
            _busyEventIds.update { it - eventId }
            if (result.isSuccess) {
                _actionMessage.emit("Evento removido e placar atualizado.")
            } else {
                AppLogger.e(TAG, "Erro ao remover evento $eventId", result.exceptionOrNull())
                _actionMessage.emit(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        "Não foi possível remover o evento."
                    )
                )
            }
        }
    }

    fun toggleReaction(eventId: String, userId: String, emoji: String) {
        if (eventId.isBlank() || userId.isBlank() || emoji !in LIVE_REACTION_EMOJIS) return
        val previousEvents = _events.value
        // Atualização otimista local
        _events.update { currentList ->
            currentList.map { evt ->
                if (evt.id == eventId) {
                    evt.copy(
                        reactions = LiveClockCalculator.toggleUserReaction(
                            current = evt.reactions,
                            userId = userId,
                            emoji = emoji
                        )
                    )
                } else {
                    evt
                }
            }
        }
        viewModelScope.launch {
            val result = liveGameRepository.toggleLiveEventReaction(
                eventId = eventId,
                userId = userId,
                emoji = emoji
            )
            if (result.isFailure) {
                AppLogger.w(TAG) { "Falha ao alternar reação em $eventId: ${result.exceptionOrNull()?.message}" }
                _events.value = previousEvents
                _actionMessage.emit(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        "Não foi possível enviar sua reação."
                    )
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        eventsJob?.cancel()
        eventsJob = null
    }
}
