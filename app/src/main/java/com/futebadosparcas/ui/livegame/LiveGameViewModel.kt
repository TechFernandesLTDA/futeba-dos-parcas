package com.futebadosparcas.ui.livegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.GameEvent
import com.futebadosparcas.domain.model.GameEventType
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.domain.model.LiveClockStatus
import com.futebadosparcas.domain.model.LiveScore
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.model.UserRole
import com.futebadosparcas.domain.permission.PermissionManager
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.domain.repository.LiveGameRepository
import com.futebadosparcas.domain.usecase.livegame.AddGameEventParams
import com.futebadosparcas.domain.usecase.livegame.AddGameEventUseCase
import com.futebadosparcas.domain.usecase.livegame.FinishLiveGameUseCase
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.PeladaHapticEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class LiveGameSnackbarEvent(
    val message: String,
    val undoEventId: String? = null
)

class LiveGameViewModel(
    private val liveGameRepository: LiveGameRepository,
    private val gameRepository: GameRepository,
    private val authRepository: AuthRepository,
    private val addGameEventUseCase: AddGameEventUseCase,
    private val finishLiveGameUseCase: FinishLiveGameUseCase,
    private val permissionManager: PermissionManager? = null,
    private val nowEpochMsProvider: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow<LiveGameUiState>(LiveGameUiState.Loading)
    val uiState: StateFlow<LiveGameUiState> = _uiState.asStateFlow()

    private val _userMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val userMessage: SharedFlow<String> = _userMessage.asSharedFlow()

    private val _snackbarEvents = MutableSharedFlow<LiveGameSnackbarEvent>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<LiveGameSnackbarEvent> = _snackbarEvents.asSharedFlow()

    private val _navigationEvent = MutableSharedFlow<LiveGameNavigationEvent>()
    val navigationEvent: SharedFlow<LiveGameNavigationEvent> = _navigationEvent.asSharedFlow()

    private val _hapticEvents = MutableSharedFlow<PeladaHapticEvent>(extraBufferCapacity = 8)
    val hapticEvents: SharedFlow<PeladaHapticEvent> = _hapticEvents.asSharedFlow()

    private val _serverOffsetMs = MutableStateFlow(0L)
    val serverOffsetMs: StateFlow<Long> = _serverOffsetMs.asStateFlow()

    private val _isClockBusy = MutableStateFlow(false)
    val isClockBusy: StateFlow<Boolean> = _isClockBusy.asStateFlow()

    private val _isSubmittingEvent = MutableStateFlow(false)
    val isSubmittingEvent: StateFlow<Boolean> = _isSubmittingEvent.asStateFlow()

    private var currentGameId: String = ""
    private var currentGame: Game? = null

    private var scoreObserverJob: Job? = null
    private var finishGameJob: Job? = null
    private var clockJob: Job? = null

    private var hasNavigatedToVote: Boolean = false

    private suspend fun emitFeedback(message: String, undoEventId: String? = null) {
        _userMessage.emit(message)
        _snackbarEvents.emit(LiveGameSnackbarEvent(message = message, undoEventId = undoEventId))
    }

    fun loadGame(gameId: String) {
        scoreObserverJob?.cancel()
        currentGameId = gameId
        hasNavigatedToVote = false

        scoreObserverJob = viewModelScope.launch {
            _uiState.value = LiveGameUiState.Loading

            val isAdmin = resolveIsAdmin()

            // Mantém toda a tela reativa sem refazer leituras pontuais a cada placar.
            val gameFlow = gameRepository.getGameDetailsFlow(gameId)
            val scoreFlow = liveGameRepository.observeLiveScore(gameId)
            val teamsFlow = gameRepository.getGameTeamsFlow(gameId)
            val confirmationsFlow = gameRepository.getGameConfirmationsFlow(gameId)

            combine(gameFlow, scoreFlow, teamsFlow, confirmationsFlow) {
                    gameResult,
                    score,
                    teamsResult,
                    confirmationsResult ->
                LiveGameSnapshot(
                    gameResult = gameResult,
                    score = score,
                    teamsResult = teamsResult,
                    confirmationsResult = confirmationsResult
                )
            }
            .catch { e ->
                AppLogger.e("LiveGameViewModel", "Erro no combine de flows", e)
                _uiState.value = LiveGameUiState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar jogo")
                )
            }
            .collect { snapshot ->
                handleLiveGameSnapshot(snapshot, isAdmin)
            }
        }
    }

    private suspend fun handleLiveGameSnapshot(snapshot: LiveGameSnapshot, isAdmin: Boolean) {
        val game = snapshot.gameResult.getOrElse {
            _uiState.value = LiveGameUiState.Error(
                FirestoreErrorMapper.toUserMessage(it.message, "Erro ao carregar jogo")
            )
            return
        }
        val teams = snapshot.teamsResult.getOrElse {
            _uiState.value = LiveGameUiState.Error(
                FirestoreErrorMapper.toUserMessage(it.message, "Erro ao carregar times")
            )
            return
        }
        val confirmations = snapshot.confirmationsResult.getOrElse {
            _uiState.value = LiveGameUiState.Error(
                FirestoreErrorMapper.toUserMessage(it.message, "Erro ao carregar confirmações")
            )
            return
        }
        val score = snapshot.score
        if (score == null) {
            _uiState.value = LiveGameUiState.Loading
            return
        }
        currentGame = game

        val currentUserId = authRepository.getCurrentUserId()
        val isManager = currentUserId != null && (
            currentUserId == game.ownerId ||
                currentUserId in game.coOrganizers ||
                isAdmin
            )
        val isConfirmedPlayer = currentUserId != null && confirmations.any { conf ->
            conf.userId == currentUserId &&
                (conf.status.isBlank() || conf.status == ConfirmationStatus.CONFIRMED.name)
        }
        val canAddEvents = isManager || isConfirmedPlayer

        if (game.status == GameStatus.FINISHED.name && !hasNavigatedToVote) {
            hasNavigatedToVote = true
            _navigationEvent.emit(LiveGameNavigationEvent.NavigateToVote)
        }

        if (teams.size < 2) {
            _uiState.value = LiveGameUiState.Error("Times não definidos.")
            return
        }

        val scoresByTeamId: Map<String, Int> = score.scores.ifEmpty {
            buildMap {
                if (score.team1Id.isNotEmpty()) put(score.team1Id, score.team1Score)
                if (score.team2Id.isNotEmpty()) put(score.team2Id, score.team2Score)
            }
        }

        val teamScores = scoresByTeamId.keys.mapNotNull { teamId ->
            teams.find { it.id == teamId }?.let { team ->
                TeamScore(
                    team = team,
                    score = scoresByTeamId[teamId] ?: 0,
                    players = confirmations.filter { team.playerIds.contains(it.userId) }
                )
            }
        }

        if (teamScores.size < 2) {
            AppLogger.w("LiveGameViewModel") {
                "Vínculo do placar com os times é inválido: " +
                    "scores=${score.scores}, team1Id=${score.team1Id}, " +
                    "team2Id=${score.team2Id}, teams=${teams.map { it.id }}"
            }
            _uiState.value = LiveGameUiState.Error(
                "Placar indisponível: times vinculados não foram encontrados."
            )
            return
        }

        _uiState.value = LiveGameUiState.Success(
            game = game,
            score = score,
            teamScores = teamScores,
            isOwner = isManager,
            isManager = isManager,
            canAddEvents = canAddEvents,
            currentUserId = currentUserId
        )
    }

    private suspend fun resolveIsAdmin(): Boolean {
        val byPermissionManager = runCatching { permissionManager?.isAdmin() == true }
            .getOrDefault(false)
        if (byPermissionManager) return true
        return runCatching {
            authRepository.getCurrentUser().getOrNull()?.getRoleEnum() == UserRole.ADMIN
        }.getOrDefault(false)
    }

    private data class LiveGameSnapshot(
        val gameResult: Result<Game>,
        val score: LiveScore?,
        val teamsResult: Result<List<Team>>,
        val confirmationsResult: Result<List<GameConfirmation>>
    )

    fun finishGame() {
        if (finishGameJob?.isActive == true) return
        finishGameJob = viewModelScope.launch {
            if (currentGameId.isEmpty()) {
                emitFeedback("Erro: ID do jogo não carregado")
                return@launch
            }
            val result = finishLiveGameUseCase(currentGameId)
            if (result.isSuccess) {
                _hapticEvents.tryEmit(PeladaHapticEvent.WHISTLE_TIME_UP)
                emitFeedback("Jogo finalizado com sucesso!")
            } else {
                emitFeedback(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        "Erro ao finalizar jogo"
                    )
                )
            }
        }
    }

    // ========== CONTROLES DO CRONÔMETRO AO VIVO 2027 ==========

    fun togglePauseClock() {
        val currentStatus = (_uiState.value as? LiveGameUiState.Success)?.score?.clockStatus
        val action = if (currentStatus.equals(LiveClockStatus.PAUSED, ignoreCase = true)) {
            CLOCK_ACTION_RESUME
        } else {
            CLOCK_ACTION_PAUSE
        }
        controlClock(action = action)
    }

    fun setPeriod(period: String) {
        controlClock(action = CLOCK_ACTION_SET_PERIOD, period = period)
    }

    fun addStoppageMinutes(deltaMinutes: Int) {
        val currentStoppage = (_uiState.value as? LiveGameUiState.Success)?.score?.stoppageMinutes ?: 0
        val nextStoppage = if (deltaMinutes == 0) 0 else (currentStoppage + deltaMinutes).coerceIn(0, 30)
        controlClock(action = CLOCK_ACTION_ADD_STOPPAGE, stoppageMinutes = nextStoppage)
    }

    fun resetRound() {
        controlClock(action = CLOCK_ACTION_RESET_ROUND)
    }

    fun controlClock(
        action: String,
        period: String? = null,
        stoppageMinutes: Int? = null
    ) {
        if (clockJob?.isActive == true) return
        val state = _uiState.value as? LiveGameUiState.Success
        if (state != null && !state.isManager) {
            viewModelScope.launch {
                emitFeedback("Apenas o organizador ou administrador pode controlar o cronômetro")
            }
            return
        }
        clockJob = viewModelScope.launch {
            if (currentGameId.isEmpty()) {
                emitFeedback("Erro: ID do jogo não carregado")
                return@launch
            }
            _isClockBusy.value = true
            val result = liveGameRepository.controlLiveGameClock(
                gameId = currentGameId,
                action = action,
                period = period,
                stoppageMinutes = stoppageMinutes
            )
            _isClockBusy.value = false
            if (result.isSuccess) {
                val res = result.getOrNull()
                if (res != null && res.serverNowMs > 0L) {
                    _serverOffsetMs.value = res.serverNowMs - nowEpochMsProvider()
                }
                when (action) {
                    CLOCK_ACTION_RESUME -> _hapticEvents.tryEmit(PeladaHapticEvent.GAME_START)
                    CLOCK_ACTION_RESET_ROUND -> _hapticEvents.tryEmit(PeladaHapticEvent.BALANCED_DRAW)
                    else -> _hapticEvents.tryEmit(PeladaHapticEvent.TICK)
                }
            } else {
                AppLogger.e("LiveGameViewModel", "Erro ao controlar cronômetro ($action)", result.exceptionOrNull())
                emitFeedback(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        "Erro ao atualizar o cronômetro"
                    )
                )
            }
        }
    }

    // ========== REGISTRO DE EVENTOS E UNDO 1-TOQUE ==========

    fun addGoal(
        playerId: String,
        playerName: String,
        teamId: String,
        assistedById: String? = null,
        assistedByName: String? = null,
        minute: Int = 0
    ) {
        addEvent(
            eventType = GameEventType.GOAL,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            assistedById = assistedById,
            assistedByName = assistedByName,
            minute = minute,
            successMessage = "Gol de $playerName!",
            errorMessage = "Erro ao adicionar gol"
        )
    }

    fun addOwnGoal(
        playerId: String,
        playerName: String,
        teamId: String,
        beneficiaryTeamId: String? = null,
        minute: Int = 0
    ) {
        val state = _uiState.value as? LiveGameUiState.Success
        val resolvedBeneficiary = when {
            !beneficiaryTeamId.isNullOrBlank() -> beneficiaryTeamId.trim()
            state != null && state.teamScores.size == 2 ->
                state.teamScores.firstOrNull { it.team.id != teamId }?.team?.id
            else -> null
        }

        if (state != null) {
            if (resolvedBeneficiary.isNullOrBlank() ||
                resolvedBeneficiary == teamId ||
                state.teamScores.none { it.team.id == resolvedBeneficiary }
            ) {
                viewModelScope.launch {
                    emitFeedback("Selecione o time beneficiado pelo gol contra")
                }
                return
            }
        }

        addEvent(
            eventType = GameEventType.OWN_GOAL,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            beneficiaryTeamId = resolvedBeneficiary,
            minute = minute,
            successMessage = "Gol contra de $playerName registrado",
            errorMessage = "Erro ao adicionar gol contra"
        )
    }

    fun addSave(playerId: String, playerName: String, teamId: String, minute: Int = 0) {
        addEvent(
            eventType = GameEventType.SAVE,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            minute = minute,
            successMessage = "Defesa de $playerName!",
            errorMessage = "Erro ao adicionar defesa"
        )
    }

    fun addYellowCard(playerId: String, playerName: String, teamId: String, minute: Int = 0) {
        addEvent(
            eventType = GameEventType.YELLOW_CARD,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            minute = minute,
            successMessage = "Cartão amarelo para $playerName",
            errorMessage = "Erro ao adicionar cartão"
        )
    }

    fun addRedCard(playerId: String, playerName: String, teamId: String, minute: Int = 0) {
        addEvent(
            eventType = GameEventType.RED_CARD,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            minute = minute,
            successMessage = "Cartão vermelho para $playerName",
            errorMessage = "Erro ao adicionar cartão"
        )
    }

    fun undoGameEvent(eventId: String) {
        if (eventId.isBlank()) return
        viewModelScope.launch {
            if (currentGameId.isEmpty()) {
                emitFeedback("Erro: ID do jogo não carregado")
                return@launch
            }
            val result = liveGameRepository.deleteGameEvent(currentGameId, eventId)
            if (result.isSuccess) {
                _hapticEvents.tryEmit(PeladaHapticEvent.SCORE_ADJUST)
                emitFeedback("Evento desfeito!")
            } else {
                AppLogger.e("LiveGameViewModel", "Erro ao desfazer evento $eventId", result.exceptionOrNull())
                emitFeedback(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        "Não foi possível desfazer o evento"
                    )
                )
            }
        }
    }

    private fun addEvent(
        eventType: GameEventType,
        playerId: String,
        playerName: String,
        teamId: String,
        assistedById: String? = null,
        assistedByName: String? = null,
        beneficiaryTeamId: String? = null,
        minute: Int = 0,
        successMessage: String,
        errorMessage: String
    ) {
        val state = _uiState.value as? LiveGameUiState.Success
        if (state != null) {
            val team = state.teamScores.firstOrNull { it.team.id == teamId }?.team
            if (team == null || !team.playerIds.contains(playerId)) {
                viewModelScope.launch { emitFeedback("Erro: Jogador não pertence ao time selecionado") }
                return
            }

            // Filtro anti-auto-farm para jogador comum não-gestor
            val currentUid = state.currentUserId
            if (!state.isManager && !currentUid.isNullOrBlank()) {
                if (eventType in SELF_REPORT_RESTRICTED_TYPES && playerId == currentUid) {
                    viewModelScope.launch {
                        emitFeedback("Jogadores não podem auto-registrar gols ou defesas. Peça a outro atleta ou ao organizador.")
                    }
                    return
                }
                if (eventType == GameEventType.GOAL && assistedById == currentUid) {
                    viewModelScope.launch {
                        emitFeedback("Jogadores não podem auto-registrar assistência. Peça a outro atleta ou ao organizador.")
                    }
                    return
                }
            }
        }

        viewModelScope.launch {
            if (currentGameId.isEmpty()) {
                emitFeedback("Erro: ID do jogo não carregado")
                return@launch
            }
            if (minute < 0) {
                emitFeedback("Minuto do evento não pode ser negativo")
                return@launch
            }

            _isSubmittingEvent.value = true
            val result = addGameEventUseCase(
                AddGameEventParams(
                    gameId = currentGameId,
                    eventType = eventType,
                    playerId = playerId,
                    playerName = playerName,
                    teamId = teamId,
                    assistedById = assistedById,
                    assistedByName = assistedByName,
                    minute = minute,
                    beneficiaryTeamId = beneficiaryTeamId
                )
            )
            _isSubmittingEvent.value = false

            if (result.isSuccess) {
                val createdEvent = (result.getOrNull() as Any?) as? GameEvent
                val undoId = createdEvent?.id?.takeIf { it.isNotBlank() }
                _hapticEvents.tryEmit(resolveHapticEventForGameEvent(eventType))
                emitFeedback(message = successMessage, undoEventId = undoId)
            } else {
                AppLogger.e("LiveGameViewModel", errorMessage, result.exceptionOrNull())
                emitFeedback(
                    FirestoreErrorMapper.toUserMessage(
                        result.exceptionOrNull()?.message,
                        errorMessage
                    )
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        scoreObserverJob?.cancel()
        finishGameJob?.cancel()
        clockJob?.cancel()
    }

    companion object {
        const val CLOCK_ACTION_PAUSE = "PAUSE"
        const val CLOCK_ACTION_RESUME = "RESUME"
        const val CLOCK_ACTION_SET_PERIOD = "SET_PERIOD"
        const val CLOCK_ACTION_ADD_STOPPAGE = "ADD_STOPPAGE"
        const val CLOCK_ACTION_RESET_ROUND = "RESET_ROUND"

        private val SELF_REPORT_RESTRICTED_TYPES = setOf(
            GameEventType.GOAL,
            GameEventType.SAVE,
            GameEventType.ASSIST
        )

        internal fun resolveHapticEventForGameEvent(eventType: GameEventType): PeladaHapticEvent = when (eventType) {
            GameEventType.GOAL -> PeladaHapticEvent.GOAL
            GameEventType.OWN_GOAL -> PeladaHapticEvent.OWN_GOAL
            GameEventType.SAVE -> PeladaHapticEvent.SAVE
            GameEventType.YELLOW_CARD -> PeladaHapticEvent.YELLOW_CARD
            GameEventType.RED_CARD -> PeladaHapticEvent.RED_CARD
            else -> PeladaHapticEvent.SCORE_ADJUST
        }
    }
}

sealed class LiveGameUiState {
    object Loading : LiveGameUiState()
    data class Success(
        val game: Game,
        val score: LiveScore,
        val teamScores: List<TeamScore>,
        val isOwner: Boolean,
        val isManager: Boolean = isOwner,
        val canAddEvents: Boolean = isOwner,
        val currentUserId: String? = null
    ) : LiveGameUiState() {
        val team1: Team get() = teamScores[0].team
        val team2: Team get() = teamScores[1].team
        val team1Players: List<GameConfirmation> get() = teamScores[0].players
        val team2Players: List<GameConfirmation> get() = teamScores[1].players
    }
    data class Error(val message: String) : LiveGameUiState()
}

data class TeamScore(
    val team: Team,
    val score: Int,
    val players: List<GameConfirmation>
)

sealed class LiveGameNavigationEvent {
    object NavigateToVote : LiveGameNavigationEvent()
}
