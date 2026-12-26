package com.futebadosparcas.ui.games

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import com.futebadosparcas.R
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.*
import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.PeladaHapticEvent
import com.futebadosparcas.util.GeoUtils
import com.futebadosparcas.util.toKmpAppNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.timeout
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import java.time.temporal.TemporalAdjusters
import com.futebadosparcas.domain.repository.ScheduleRepository
import com.futebadosparcas.domain.model.CancellationReason
import com.futebadosparcas.domain.model.GameWaitlist
import com.futebadosparcas.domain.model.GameInviteLink
import com.futebadosparcas.domain.model.PlayerAttendance
import com.futebadosparcas.data.model.PixKeyType
import com.futebadosparcas.util.toAndroidLocation
import com.futebadosparcas.util.toAndroidField
import com.futebadosparcas.util.toAndroidGameTemplate

class GameDetailViewModel(
    private val gameRepository: GameRepository,
    private val authRepository: AuthRepository,
    private val gameExperienceRepository: com.futebadosparcas.domain.repository.GameExperienceRepository,
    private val scheduleRepository: ScheduleRepository,
    private val groupRepository: com.futebadosparcas.data.repository.GroupRepository,
    private val notificationRepository: com.futebadosparcas.domain.repository.NotificationRepository,
    private val waitlistRepository: com.futebadosparcas.data.repository.WaitlistRepository,
    private val confirmationUseCase: com.futebadosparcas.domain.usecase.ConfirmationUseCase,
    private val permissionManager: com.futebadosparcas.domain.permission.PermissionManager,
    private val finishLiveGameUseCase: com.futebadosparcas.domain.usecase.livegame.FinishLiveGameUseCase =
        com.futebadosparcas.domain.usecase.livegame.FinishLiveGameUseCase(gameRepository)
) : ViewModel() {

    private val _uiState = MutableStateFlow<GameDetailUiState>(GameDetailUiState.Loading)
    val uiState: StateFlow<GameDetailUiState> = _uiState

    companion object {
        private const val TAG = "GameDetailViewModel"
        private const val COMBINED_FLOW_DEBOUNCE_MS = 50L
        private val TIME_FORMATTER: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    }

    private var gameId: String? = null
    private var gameDetailsJob: Job? = null
    private var actionJob: Job? = null
    private var scheduleNextGameJob: Job? = null
    private val _hapticEvents = MutableSharedFlow<PeladaHapticEvent>(extraBufferCapacity = 8)
    val hapticEvents: SharedFlow<PeladaHapticEvent> = _hapticEvents.asSharedFlow()

    private val mutationCoordinator = GameDetailMutationCoordinator(
        scope = viewModelScope,
        gameRepository = gameRepository,
        uiState = _uiState,
        onPresenceChanged = { refreshAfterPresenceChange() },
        onHapticEvent = { event -> _hapticEvents.tryEmit(event) }
    )

    private inline fun updateSuccessState(transform: (GameDetailUiState.Success) -> GameDetailUiState.Success) {
        (_uiState.value as? GameDetailUiState.Success)?.let { latest ->
            _uiState.value = transform(latest)
        }
    }

    fun loadGameDetails(id: String) {
        if (id.isEmpty()) {
            _uiState.value = GameDetailUiState.Error("ID do jogo inválido")
            return
        }
        if (gameId == id && gameDetailsJob?.isActive == true) return
        gameId = id
        observeGameDetails(id, showLoading = true)
    }

    /**
     * Reabre os listeners do jogo depois que a presença do usuário mudou.
     *
     * Em pelada pública, quem não é do grupo não tem permissão de ler a lista de
     * confirmações antes de confirmar: o listener recebe PERMISSION_DENIED e o SDK o
     * encerra. Depois de confirmar, a regra passa a liberar a leitura, mas o listener
     * já morreu, e a contagem e o botão ficavam com o estado antigo até reabrir a tela.
     * O mesmo vale ao cancelar (a leitura volta a ser negada). Reabrir sem estado de
     * carregamento mantém a tela como está até chegarem os dados novos.
     */
    private fun refreshAfterPresenceChange() {
        val id = gameId ?: return
        observeGameDetails(id, showLoading = false)
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeGameDetails(id: String, showLoading: Boolean) {
        // Cancelar job anterior para evitar coleções concorrentes
        gameDetailsJob?.cancel()
        gameDetailsJob = viewModelScope.launch {
            if (showLoading || _uiState.value !is GameDetailUiState.Success) {
                _uiState.value = GameDetailUiState.Loading
            }

            try {
                val currentUserResult = authRepository.getCurrentUser()
                val currentUserObj = currentUserResult.getOrNull()
                val currentUserId = currentUserObj?.id ?: authRepository.getCurrentUserId()
                val isAdmin = permissionManager.isAdmin()
                var cachedVoteStatus: Boolean? = null

                combine(
                    gameRepository.getGameDetailsFlow(id),
                    gameRepository.getGameConfirmationsFlow(id),
                    gameRepository.getGameEventsFlow(id).map { result ->
                        result.map { events -> events.map { it.toDomainEvent() } }
                    },
                    gameRepository.getGameTeamsFlow(id),
                    combine(
                        gameRepository.getLiveScoreFlow(id).map { it?.toDomainLiveScore() },
                        waitlistRepository.getWaitlistFlow(id)
                    ) { liveScore, waitlistResult ->
                        liveScore to waitlistResult
                    }
                ) { gameResult, confirmationsResult, eventsResult, teamsResult, (liveScore, waitlistResult) ->
                    CombinedData(gameResult, confirmationsResult, eventsResult, teamsResult, liveScore, waitlistResult)
                }
                .debounce(COMBINED_FLOW_DEBOUNCE_MS)
                .catch { e ->
                    AppLogger.e(TAG, "Erro no combine de Flows", e)
                    _uiState.value = GameDetailUiState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar jogo"),
                        R.string.game_detail_error_load
                    )
                }
                .collectLatest { data ->
                    val gameResult = data.gameResult
                    val confirmationsResult = data.confirmationsResult
                    val eventsResult = data.eventsResult
                    val teamsResult = data.teamsResult
                    val liveScore = data.liveScore
                    val waitlistResult = data.waitlistResult

                    val game = gameResult.getOrElse {
                        _uiState.value = GameDetailUiState.Error(
                            FirestoreErrorMapper.toUserMessage(it.message, "Erro ao carregar jogo"),
                            R.string.game_detail_error_load
                        )
                        return@collectLatest
                    }

                    // Atualizar placar do jogo com o liveScore se disponível
                    val gameWithLiveScore = liveScore?.let {
                        game.copy(
                            team1Score = it.team1Score,
                            team2Score = it.team2Score
                        )
                    } ?: game

                    val confirmations = confirmationsResult.getOrNull() ?: emptyList()
                    val events = eventsResult.getOrNull() ?: emptyList()
                    val teams = teamsResult.getOrNull()?.sortedBy { it.name } ?: emptyList()
                    val waitlistEntries = waitlistResult.getOrNull() ?: emptyList()
                    val waitlistState = waitlistEntries.toWaitlistState()

                    // Permissões centralizadas via PermissionManager
                    val canManageGame = permissionManager.canEditGame(game.ownerId, game.coOrganizers)

                    val isConfirmed = confirmations.find { it.userId == currentUserId }
                    val isUserConfirmed = isConfirmed?.status == "CONFIRMED"
                    val isUserPending = isConfirmed?.status == "PENDING"
                    val isUserInWaitlist = isConfirmed?.status == ConfirmationStatus.WAITLIST.name
                    val isOwner = game.ownerId == currentUserId
                    val canLogEvents = canManageGame || isUserConfirmed

                    val previousState = _uiState.value as? GameDetailUiState.Success

                    val eventsByPlayerId = events.groupBy { it.playerId }
                    val assistsByPlayerId = events.groupingBy { it.assistedById }.eachCount()

                    val confirmedWithStats = confirmations.map { conf ->
                        val playerEvents = eventsByPlayerId[conf.userId].orEmpty()
                        conf.copy(
                            goals = playerEvents.count { it.eventType == GameEventType.GOAL.name },
                            yellowCards = playerEvents.count { it.eventType == GameEventType.YELLOW_CARD.name },
                            redCards = playerEvents.count { it.eventType == GameEventType.RED_CARD.name },
                            assists = assistsByPlayerId[conf.userId] ?: 0
                        )
                    }

                    // Check vote status if game is finished
                    var hasVoted: Boolean? = cachedVoteStatus ?: (_uiState.value as? GameDetailUiState.Success)?.hasVoted
                    if (gameWithLiveScore.status == GameStatus.FINISHED.name && currentUserId != null) {
                        if (hasVoted == null) {
                            val voteResult = gameExperienceRepository.hasUserVoted(gameWithLiveScore.id, currentUserId)
                            hasVoted = voteResult.getOrNull() ?: false
                            cachedVoteStatus = hasVoted
                        }
                    } else {
                        cachedVoteStatus = null
                        hasVoted = null
                    }

                    // Ordenar por ordem de confirmacao (Issue #40) - usar confirmedAt
                    val sortedConfirmations = confirmedWithStats.sortedBy { it.confirmedAt ?: Long.MAX_VALUE }

                    _uiState.value = GameDetailUiState.Success(
                        game = gameWithLiveScore,
                        confirmations = sortedConfirmations,
                        teams = teams,
                        events = events,
                        isUserConfirmed = isUserConfirmed,
                        isUserPending = isUserPending,
                        isUserInWaitlist = isUserInWaitlist,
                        isOwner = isOwner,
                        isAdmin = isAdmin,
                        canManageGame = canManageGame,
                        canLogEvents = canLogEvents,
                        userMessage = previousState?.userMessage,
                        currentUserId = currentUserId,
                        hasVoted = hasVoted,
                        isSoftDeleted = gameWithLiveScore.isSoftDeleted,
                        waitlistState = waitlistState,
                        isPresenceSubmitting = previousState?.isPresenceSubmitting ?: false,
                        removingPlayerIds = previousState?.removingPlayerIds.orEmpty(),
                        canRetryLastMutation = previousState?.canRetryLastMutation ?: false,
                        userMessageResId = previousState?.userMessageResId,
                        liveScore = liveScore
                    )
                }
            } catch (e: CancellationException) {
                // Cancelamento ao reabrir os listeners não é erro: sem isto a tela
                // passava por Error e Loading antes dos dados novos.
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao observar detalhes do jogo", e)
                _uiState.value = GameDetailUiState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar jogo"),
                    R.string.game_detail_error_load
                )
            }
        }
    }

    fun toggleConfirmation(gameId: String) {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return

        if (currentState.game.getStatusEnum() == GameStatus.CONFIRMED && !currentState.canManageGame) {
            _uiState.value = currentState.copy(userMessage = "A lista está fechada! Apenas o organizador pode alterar.")
            return
        }

        val mutation = if (currentState.isUserConfirmed || currentState.isUserPending) {
            GameDetailMutation.CancelPresence(gameId)
        } else {
            GameDetailMutation.ConfirmPresence(gameId, PlayerPosition.LINE)
        }
        mutationCoordinator.executePresence(mutation)
    }

    fun confirmPresenceWithPosition(gameId: String, position: PlayerPosition) {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return

        if (currentState.game.getStatusEnum() == GameStatus.CONFIRMED && !currentState.canManageGame) {
            _uiState.value = currentState.copy(userMessage = "A lista está fechada! Apenas o organizador pode alterar.")
            return
        }

        val mutation = if (currentState.isUserPending) {
            GameDetailMutation.AcceptInvitation(gameId, position)
        } else {
            GameDetailMutation.ConfirmPresence(gameId, position)
        }
        mutationCoordinator.executePresence(mutation)
    }

    fun declineInvitation(gameId: String) {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return
        if (!currentState.isUserPending) return
        mutationCoordinator.executePresence(GameDetailMutation.CancelPresence(gameId))
    }

    fun toggleGameStatus(gameId: String, isChecked: Boolean) {
        viewModelScope.launch {
            val result = gameRepository.updateGameConfirmationStatus(gameId, isChecked)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar status da lista"
                        )
                    )
                }
            }
        }
    }

    fun startGame(gameId: String, currentLat: Double?, currentLng: Double?) {
        if (actionJob?.isActive == true) return
        val state = _uiState.value
        if (state is GameDetailUiState.Success) {
            val game = state.game

            if (state.teams.isEmpty() || state.teams.all { it.playerIds.isEmpty() }) {
                _uiState.value = state.copy(userMessage = "Defina os times antes de iniciar o jogo")
                return
            }

            // 1. Validação de Horário (10 minutos antes)
            try {
                if (game.date.isNotEmpty() && game.time.isNotEmpty()) {
                    val date = java.time.LocalDate.parse(game.date)
                    val time = java.time.LocalTime.parse(game.time)
                    val gameDateTime = java.time.LocalDateTime.of(date, time)
                    val now = java.time.LocalDateTime.now()

                    if (now.isBefore(gameDateTime.minusMinutes(10))) {
                        _uiState.value = state.copy(userMessage = "O jogo só pode ser iniciado 10 minutos antes do horário marcado.")
                        return
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao validar horário de início", e)
            }

            // 2. Validação de Localização (Geofencing)
            val gameLat = game.locationLat
            val gameLng = game.locationLng
            if (gameLat != null && gameLng != null && gameLat != 0.0) {
                if (currentLat == null || currentLng == null) {
                    _uiState.value = state.copy(userMessage = "Ative o GPS para confirmar que está no local do jogo.")
                    return
                }

                val distance = GeoUtils.distanceMeters(currentLat, currentLng, gameLat, gameLng)
                val maxDistanceMeters = 500.0 // Tolerância de 500m

                if (distance > maxDistanceMeters) {
                    _uiState.value = state.copy(userMessage = "Você está muito longe da quadra (${distance.toInt()}m). Aproxime-se para iniciar.")
                    return
                }
            }
        }
        actionJob = viewModelScope.launch {
            val result = gameRepository.updateGameStatus(gameId, GameStatus.LIVE.name)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao iniciar jogo"
                        )
                    )
                }
            }
        }
    }

    fun finishGame(gameId: String) {
        if (gameId.isBlank() || actionJob?.isActive == true) return
        val currentState = _uiState.value as? GameDetailUiState.Success
        actionJob = viewModelScope.launch {
            // Delega 100% para finishLiveGameUseCase (callable finishGameLifecycle).
            // Nunca faz write direto em teams ou games.mvp_id enquanto status == "LIVE",
            // evitando PERMISSION_DENIED das firestore.rules.
            val statusResult = finishLiveGameUseCase(gameId)
            if (statusResult.isSuccess) {
                val latestGame = (_uiState.value as? GameDetailUiState.Success)?.game ?: currentState?.game
                if (latestGame != null) {
                    scheduleNextGame(latestGame)
                }
            } else {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            statusResult.exceptionOrNull()?.message,
                            "Erro ao finalizar jogo"
                        )
                    )
                }
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun finishGame(gameId: String, scoreA: Int, scoreB: Int, mvpId: String?) {
        finishGame(gameId)
    }

    fun setManualPlayerPresence(gameId: String, userId: String, wasPresent: Boolean) {
        if (gameId.isBlank() || userId.isBlank()) return
        viewModelScope.launch {
            val result = gameRepository.setManualPlayerPresence(gameId, userId, wasPresent)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar presença manual"
                        )
                    )
                }
            }
        }
    }

    /**
     * Agenda o próximo jogo recorrente automaticamente após finalização.
     * Delega para métodos auxiliares para manter complexidade baixa.
     */
    private fun scheduleNextGame(sourceGame: Game) {
        if (sourceGame.status == GameStatus.FINISHED.name) return

        val recurrenceRaw = sourceGame.recurrence.lowercase()
        if (recurrenceRaw == "none" || recurrenceRaw == "não se repete" || recurrenceRaw.isEmpty()) {
            return
        }

        scheduleNextGameJob?.cancel()
        scheduleNextGameJob = viewModelScope.launch {
            try {
                // 0. Resolver ou criar template de recorrência
                val templateResult = resolveScheduleTemplate(sourceGame, recurrenceRaw)
                    ?: return@launch
                val (currentScheduleId, scheduleTemplate) = templateResult

                // 1. Calcular próxima data
                val dateFormatter = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE
                val currentDate = parseGameDate(sourceGame.date, dateFormatter) ?: return@launch
                val nextDate = calculateNextDate(currentDate, recurrenceRaw) ?: return@launch
                val nextDateStr = nextDate.format(dateFormatter)

                // 2. Calcular dateTime para ordenação no Firestore
                val nextDateTime = calculateNextDateTime(nextDate, sourceGame.time)

                // 3. Verificar conflitos de horário
                if (hasTimeConflict(sourceGame, nextDateStr)) return@launch

                // 4. Construir e salvar próximo jogo
                val nextGame = buildNextGame(sourceGame, currentScheduleId, nextDateStr, nextDateTime, scheduleTemplate)
                saveAndNotifyNextGame(nextGame, nextDateStr, sourceGame.time)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro na engine de agendamento", e)
                updateSuccessState {
                    it.copy(
                        schedulingEvent = SchedulingEvent.Error(
                            FirestoreErrorMapper.toUserMessage(e.message, "Erro ao agendar próximo jogo")
                        )
                    )
                }
            }
        }
    }

    /**
     * Resolve template de recorrência existente ou cria um novo.
     * @return Pair(scheduleId, template) ou null se cancelado.
     */
    private suspend fun resolveScheduleTemplate(
        sourceGame: Game,
        recurrenceRaw: String
    ): Pair<String, com.futebadosparcas.domain.model.Schedule?>? {
        var currentScheduleId = sourceGame.scheduleId
        var scheduleTemplate: com.futebadosparcas.domain.model.Schedule? = null

        if (currentScheduleId.isNotEmpty()) {
            val existingScheduleResult = scheduleRepository.getScheduleById(currentScheduleId)
            if (existingScheduleResult.isFailure) {
                AppLogger.i(TAG) { "Agendamento automatico cancelado: O template de recorrencia foi excluido pelo usuario." }
                return null
            }
            scheduleTemplate = existingScheduleResult.getOrNull()
        } else {
            val newSchedule = buildScheduleFromGame(sourceGame, recurrenceRaw)
            val result = scheduleRepository.createSchedule(newSchedule)
            result.onSuccess { id ->
                currentScheduleId = id
                scheduleTemplate = newSchedule.copy(id = id)
                gameRepository.updateGame(sourceGame.copy(scheduleId = id))
            }
        }

        return Pair(currentScheduleId, scheduleTemplate)
    }

    /**
     * Constrói um Schedule a partir dos dados de um Game existente.
     */
    private fun buildScheduleFromGame(sourceGame: Game, recurrenceRaw: String): com.futebadosparcas.domain.model.Schedule {
        return com.futebadosparcas.domain.model.Schedule(
            ownerId = sourceGame.ownerId,
            ownerName = sourceGame.ownerName,
            name = "Jogo de ${sourceGame.ownerName} - ${sourceGame.locationName}",
            locationId = sourceGame.locationId,
            locationName = sourceGame.locationName,
            locationAddress = sourceGame.locationAddress,
            locationLat = sourceGame.locationLat,
            locationLng = sourceGame.locationLng,
            fieldId = sourceGame.fieldId,
            fieldName = sourceGame.fieldName,
            fieldType = sourceGame.gameType,
            time = sourceGame.time,
            duration = 60,
            recurrenceType = parseRecurrenceType(recurrenceRaw),
            dayOfWeek = try {
                val dateFormatter = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE
                val date = java.time.LocalDate.parse(sourceGame.date, dateFormatter)
                val isoDay = date.dayOfWeek.value
                if (isoDay == 7) 0 else isoDay
            } catch (e: Exception) { 0 }
        )
    }

    /**
     * Converte string de recorrência para enum RecurrenceType.
     */
    private fun parseRecurrenceType(recurrenceRaw: String): RecurrenceType {
        return when {
            recurrenceRaw.contains("semanal") || recurrenceRaw == "weekly" -> RecurrenceType.WEEKLY
            recurrenceRaw.contains("quinzenal") || recurrenceRaw == "biweekly" -> RecurrenceType.BIWEEKLY
            recurrenceRaw.contains("mensal") || recurrenceRaw == "monthly" -> RecurrenceType.MONTHLY
            else -> RecurrenceType.WEEKLY
        }
    }

    /**
     * Faz parse seguro da data do jogo.
     */
    private fun parseGameDate(
        dateStr: String,
        formatter: java.time.format.DateTimeFormatter
    ): java.time.LocalDate? {
        return try {
            java.time.LocalDate.parse(dateStr, formatter)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Data do jogo inválida: $dateStr")
            null
        }
    }

    /**
     * Calcula a próxima data baseado na recorrência.
     */
    private fun calculateNextDate(
        currentDate: java.time.LocalDate,
        recurrenceRaw: String
    ): java.time.LocalDate? {
        return when {
            recurrenceRaw.contains("semanal") || recurrenceRaw == "weekly" -> currentDate.plusWeeks(1)
            recurrenceRaw.contains("quinzenal") || recurrenceRaw == "biweekly" -> currentDate.plusWeeks(2)
            recurrenceRaw.contains("mensal") || recurrenceRaw == "monthly" -> {
                val dayOfWeek = currentDate.dayOfWeek
                val alignedWeek = (currentDate.dayOfMonth - 1) / 7 + 1
                val targetMonth = currentDate.plusMonths(1)
                var candidate = targetMonth.with(TemporalAdjusters.dayOfWeekInMonth(alignedWeek, dayOfWeek))
                if (candidate.month != targetMonth.month) {
                    candidate = targetMonth.with(TemporalAdjusters.lastInMonth(dayOfWeek))
                }
                candidate
            }
            else -> {
                AppLogger.w(TAG) { "Recurrência desconhecida ignorada: $recurrenceRaw" }
                null
            }
        }
    }

    /**
     * Calcula o java.util.Date para o próximo jogo (usado para ordenação no Firestore).
     */
    private fun calculateNextDateTime(nextDate: java.time.LocalDate, time: String): java.util.Date? {
        return try {
            val localTime = java.time.LocalTime.parse(time, TIME_FORMATTER)
            val localDateTime = nextDate.atTime(localTime)
            val instant = localDateTime.atZone(java.time.ZoneId.systemDefault()).toInstant()
            java.util.Date.from(instant)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Falha ao calcular dateTime para o próximo jogo, usando fallback nulo", e)
            null
        }
    }

    /**
     * Verifica se há conflito de horário na quadra para a data.
     */
    private suspend fun hasTimeConflict(sourceGame: Game, nextDateStr: String): Boolean {
        val conflictsResult = gameRepository.checkTimeConflict(
            fieldId = sourceGame.fieldId,
            date = nextDateStr,
            startTime = sourceGame.time,
            endTime = sourceGame.endTime
        )
        val conflicts = conflictsResult.getOrNull() ?: emptyList()
        if (conflicts.isNotEmpty()) {
            AppLogger.w(TAG) { "Cancelando agendamento automático: Conflito com ${conflicts.size} jogo(s) na quadra em $nextDateStr." }
            return true
        }
        return false
    }

    /**
     * Constrói o objeto Game para o próximo jogo recorrente.
     */
    private fun buildNextGame(
        sourceGame: Game,
        scheduleId: String,
        nextDateStr: String,
        nextDateTime: java.util.Date?,
        template: com.futebadosparcas.domain.model.Schedule?
    ): Game {
        val nextGame = sourceGame.copy(
            id = "",
            scheduleId = scheduleId,
            date = nextDateStr,
            time = template?.time ?: sourceGame.time,
            endTime = if (template != null && template.time != sourceGame.time) {
                try {
                    val t = java.time.LocalTime.parse(template.time)
                    t.plusMinutes(template.duration.toLong()).toString()
                } catch (e: Exception) { sourceGame.endTime }
            } else sourceGame.endTime,
            locationId = template?.locationId ?: sourceGame.locationId,
            locationName = template?.locationName ?: sourceGame.locationName,
            locationAddress = template?.locationAddress ?: sourceGame.locationAddress,
            locationLat = template?.locationLat ?: sourceGame.locationLat,
            locationLng = template?.locationLng ?: sourceGame.locationLng,
            fieldId = template?.fieldId ?: sourceGame.fieldId,
            fieldName = template?.fieldName ?: sourceGame.fieldName,
            gameType = template?.fieldType ?: sourceGame.gameType,
            status = GameStatus.SCHEDULED.name,
            playersCount = 0,
            goalkeepersCount = 0,
            team1Score = 0,
            team2Score = 0,
            mvpId = null,
            bestGkId = null,
            worstPlayerId = null,
            mvpVotes = 0,
            mvpTotalVotes = 0,
            bestGkVotes = 0,
            bestGkTotalVotes = 0,
            worstPlayerVotes = 0,
            worstPlayerTotalVotes = 0,
            votingStatus = null,
            votingConcluded = false,
            votingConcludedAt = null,
            votingSubmittedCount = 0,
            winnerTeam = null,
            createdAt = null,
            xpProcessed = false,
            xpProcessing = false,
            xpProcessedAt = null,
            xpRewardStatus = null,
            xpRewardHeldAt = null,
            xpRewardHoldReasons = emptyList(),
            xpRewardReviewDecision = null,
            xpRewardReviewedAt = null,
            xpRewardReviewedBy = null,
            xpRewardReviewReason = null,
            xpRewardReviewPreviousStatus = null,
            xpRewardReviewNewStatus = null,
            validationStatus = null,
            validationScore = null,
            validationVersion = null,
            validationUpdatedAt = null,
            validationMode = null,
            validationReasons = emptyList(),
            groupId = template?.groupId ?: sourceGame.groupId,
            groupName = template?.groupName ?: sourceGame.groupName
        )
        return nextGame
    }

    /**
     * Salva o próximo jogo, convoca membros do grupo e notifica via UI.
     */
    private suspend fun saveAndNotifyNextGame(nextGame: Game, nextDateStr: String, time: String) {
        val result = gameRepository.createGame(nextGame)
        if (result.isSuccess) {
            val savedGame = result.getOrNull() ?: return
            if (savedGame.groupId != null) {
                summonGroupMembers(savedGame)
            }

            AppLogger.d(TAG) { "Próximo jogo recorrente agendado: $nextDateStr às $time" }
            (_uiState.value as? GameDetailUiState.Success)?.let { currentState ->
                _uiState.value = currentState.copy(schedulingEvent = SchedulingEvent.Success(nextDateStr))
            }
        } else {
            val rawError = result.exceptionOrNull()?.message
            val errorMsg = FirestoreErrorMapper.toUserMessage(rawError, "Erro ao criar agendamento recorrente")
            AppLogger.e(TAG, "Falha ao criar agendamento recorrente: $rawError")
            updateSuccessState {
                it.copy(schedulingEvent = SchedulingEvent.Error(errorMsg))
            }
        }
    }

    private suspend fun summonGroupMembers(game: Game) {
        val groupId = game.groupId ?: return
        val currentUserId = authRepository.getCurrentUserId() ?: ""
        val currentUserName = authRepository.getCurrentFirebaseUser()?.displayName ?: "Organizador"

        groupRepository.getGroupMembers(groupId).onSuccess { members ->
            val summoms = members.map { member ->
                GameConfirmation(
                    gameId = game.id,
                    userId = member.userId,
                    userName = member.userName,
                    userPhoto = member.userPhoto,
                    status = "PENDING"
                )
            }
            if (summoms.isNotEmpty()) {
                gameRepository.summonPlayers(game.id, summoms)
                
                // Enviar notificações
                val notifications = members.filter { it.userId != currentUserId }.map { member ->
                    com.futebadosparcas.data.model.AppNotification.createGameSummonNotification(
                        userId = member.userId,
                        gameId = game.id,
                        gameName = "Jogo de ${game.ownerName}",
                        gameDate = "${game.date} às ${game.time}",
                        groupName = game.groupName ?: "Individual",
                        summonedById = currentUserId,
                        summonedByName = currentUserName
                    )
                }
                if (notifications.isNotEmpty()) {
                    notificationRepository.batchCreateNotifications(notifications.toKmpAppNotifications())
                }
            }
        }
    }

    fun clearSchedulingEvent() {
        val state = _uiState.value
        if (state is GameDetailUiState.Success) {
            _uiState.value = state.copy(schedulingEvent = null)
        }
    }

    /**
     * Soft delete: marca o jogo como deletado sem excluir dados (P2 #40).
     * Permite restauracao posterior por admins.
     */
    fun deleteGame(gameId: String) {
        if (actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            val result = gameRepository.softDeleteGame(gameId)
            if (result.isSuccess) {
                _uiState.value = GameDetailUiState.GameDeleted
            } else {
                updateSuccessState { it.copy(userMessage = "Erro ao cancelar jogo") }
            }
        }
    }

    /**
     * Restaura um jogo soft-deletado (P2 #40).
     * Disponivel apenas para admins/owners.
     */
    fun restoreGame(gameId: String) {
        if (actionJob?.isActive == true) return
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return

        if (!currentState.canManageGame && !currentState.isAdmin) {
            _uiState.value = currentState.copy(userMessageResId = R.string.game_detail_error_restore_permission)
            return
        }

        actionJob = viewModelScope.launch {
            val result = gameRepository.restoreGame(gameId)
            if (result.isSuccess) {
                updateSuccessState { it.copy(userMessage = "Jogo restaurado com sucesso") }
                // Recarregar detalhes do jogo
                loadGameDetails(gameId)
            } else {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao restaurar jogo"
                        )
                    )
                }
            }
        }
    }

    fun generateTeams(gameId: String, numberOfTeams: Int, balanced: Boolean) {
        if (actionJob?.isActive == true) return
        val state = _uiState.value
        if (state is GameDetailUiState.Success) {
            val confirmedCount = state.confirmations.count { it.status == ConfirmationStatus.CONFIRMED.name }
            if (confirmedCount < 2) {
                _uiState.value = state.copy(userMessage = "Mínimo de 2 jogadores confirmados para sortear times")
                return
            }
        }
        actionJob = viewModelScope.launch {
            val result = gameRepository.generateTeams(gameId, numberOfTeams, balanced)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao sortear times"
                        )
                    )
                }
            }
        }
    }

    fun clearTeams(gameId: String) {
        if (actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            val result = gameRepository.clearGameTeams(gameId)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao limpar times"
                        )
                    )
                }
            }
        }
    }

    fun movePlayer(playerId: String, sourceTeamId: String, targetTeamId: String) {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return
        val currentTeams = currentState.teams

        val sourceTeamIndex = currentTeams.indexOfFirst { it.id == sourceTeamId }
        val targetTeamIndex = currentTeams.indexOfFirst { it.id == targetTeamId }

        if (sourceTeamIndex != -1 && targetTeamIndex != -1) {
            val sourceTeam = currentTeams[sourceTeamIndex]
            val targetTeam = currentTeams[targetTeamIndex]

            // Create mutable lists to modify
            val sourcePlayers = sourceTeam.playerIds.toMutableList()
            val targetPlayers = targetTeam.playerIds.toMutableList()

            // Modify lists
            if (sourcePlayers.remove(playerId)) {
                targetPlayers.add(playerId)

                // Create updated Team objects with new lists
                val newSourceTeam = sourceTeam.copy(playerIds = sourcePlayers)
                val newTargetTeam = targetTeam.copy(playerIds = targetPlayers)

                // Construct new teams list
                val newTeamsList = currentTeams.toMutableList()
                newTeamsList[sourceTeamIndex] = newSourceTeam
                newTeamsList[targetTeamIndex] = newTargetTeam

                viewModelScope.launch {
                    val result = gameRepository.updateTeams(newTeamsList)
                    if (result.isFailure) {
                        updateSuccessState {
                            it.copy(
                                userMessage = FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "Erro ao mover jogador"
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun removePlayer(gameId: String, userId: String) {
        mutationCoordinator.removePlayer(gameId, userId)
    }

    fun retryLastMutation() {
        mutationCoordinator.retryLastMutation()
    }

    /**
     * Permite ao dono/organizador confirmar um jogador pendente.
     */
    fun confirmPlayerAsOwner(gameId: String, userId: String) {
        viewModelScope.launch {
            val result = gameRepository.confirmPlayerAsOwner(gameId, userId)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao confirmar jogador"
                        )
                    )
                }
            }
        }
    }

    fun togglePaymentStatus(gameId: String, userId: String, currentStatus: String) {
        viewModelScope.launch {
            val isPaid = currentStatus != PaymentStatus.PAID.name
            val result = gameRepository.updatePaymentStatus(gameId, userId, isPaid)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar pagamento"
                        )
                    )
                }
            }
        }
    }

    fun sendGameEvent(
        eventType: GameEventType,
        teamId: String,
        playerId: String?,
        playerName: String?,
        assistedById: String? = null,
        assistedByName: String? = null
    ) {
        val gId = gameId ?: return
        viewModelScope.launch {
            val event = com.futebadosparcas.data.model.GameEvent(
                gameId = gId,
                eventType = eventType.name,
                teamId = teamId,
                playerId = playerId ?: "",
                playerName = playerName ?: "",
                createdBy = authRepository.getCurrentUserId() ?: "",
                assistedById = assistedById,
                assistedByName = assistedByName
            )
            val result = gameRepository.sendGameEvent(gId, event)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao registrar evento"
                        )
                    )
                }
            }
        }
    }

    fun deleteGameEvent(eventId: String) {
        val gId = gameId ?: return
        viewModelScope.launch {
            val result = gameRepository.deleteGameEvent(gId, eventId)
            val current = _uiState.value as? GameDetailUiState.Success
                ?: return@launch
            _uiState.value = current.copy(
                userMessage = null,
                userMessageResId = if (result.isSuccess) {
                    R.string.live_game_event_removed
                } else {
                    R.string.live_game_event_remove_error
                }
            )
        }
    }

    fun clearUserMessage() {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return
        _uiState.value = currentState.copy(
            userMessage = null,
            userMessageResId = null,
            canRetryLastMutation = false
        )
    }

    // === PRESENCE & CONFIRMATION FEATURES (Issues #31-40) ===

    /**
     * Issue #32: Adiciona jogador a lista de espera.
     */
    fun addToWaitlist(gameId: String, position: String) {
        viewModelScope.launch {
            if (_uiState.value !is GameDetailUiState.Success) return@launch
            val result = confirmationUseCase.confirmPresence(gameId, position, false)
            result.fold(
                onSuccess = { confirmResult ->
                    if (confirmResult.addedToWaitlist) {
                        updateSuccessState {
                            it.copy(userMessage = "Adicionado a lista de espera (posicao ${confirmResult.waitlistPosition})")
                        }
                    }
                },
                onFailure = { e ->
                    updateSuccessState {
                        it.copy(
                            userMessage = FirestoreErrorMapper.toUserMessage(
                                e.message,
                                "Erro ao entrar na lista de espera"
                            )
                        )
                    }
                }
            )
        }
    }

    /**
     * Issue #32: Remove jogador da lista de espera.
     */
    fun removeFromWaitlist(gameId: String) {
        viewModelScope.launch {
            val initialState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            val uid = initialState.currentUserId?.takeIf { it.isNotBlank() }
                ?: authRepository.getCurrentUserId()?.takeIf { it.isNotBlank() }
            if (uid == null) {
                updateSuccessState { it.copy(userMessage = "Usuário não autenticado") }
                return@launch
            }
            val result = waitlistRepository.removeFromWaitlist(gameId, uid)
            result.fold(
                onSuccess = {
                    updateSuccessState { it.copy(userMessage = "Removido da lista de espera") }
                },
                onFailure = { e ->
                    updateSuccessState {
                        it.copy(
                            userMessage = FirestoreErrorMapper.toUserMessage(
                                e.message,
                                "Erro ao sair da lista de espera"
                            )
                        )
                    }
                }
            )
        }
    }

    /**
     * Issue #35: Marca jogador como "A caminho".
     */
    fun markOnTheWay(gameId: String, etaMinutes: Int? = null) {
        viewModelScope.launch {
            if (_uiState.value !is GameDetailUiState.Success) return@launch
            val result = confirmationUseCase.markOnTheWay(gameId, etaMinutes)
            result.fold(
                onSuccess = {
                    updateSuccessState {
                        it.copy(
                            userMessage = "Marcado como 'A caminho'${etaMinutes?.let { eta -> " (ETA: $eta min)" }.orEmpty()}"
                        )
                    }
                },
                onFailure = { e ->
                    updateSuccessState {
                        it.copy(
                            userMessage = FirestoreErrorMapper.toUserMessage(
                                e.message,
                                "Erro ao marcar como a caminho"
                            )
                        )
                    }
                }
            )
        }
    }

    /**
     * Issue #36: Realiza check-in por GPS.
     */
    fun checkIn(gameId: String, latitude: Double, longitude: Double, accuracy: Float = 0f) {
        viewModelScope.launch {
            if (_uiState.value !is GameDetailUiState.Success) return@launch

            val location = android.location.Location("").apply {
                this.latitude = latitude
                this.longitude = longitude
                this.accuracy = accuracy
            }

            val result = confirmationUseCase.checkIn(gameId, location)
            result.fold(
                onSuccess = { checkInResult ->
                    updateSuccessState {
                        it.copy(
                            userMessage = if (checkInResult.success) {
                                "Check-in realizado com sucesso!"
                            } else {
                                checkInResult.errorMessage ?: "Erro no check-in"
                            }
                        )
                    }
                },
                onFailure = { e ->
                    updateSuccessState {
                        it.copy(
                            userMessage = FirestoreErrorMapper.toUserMessage(
                                e.message,
                                "Erro ao fazer check-in"
                            )
                        )
                    }
                }
            )
        }
    }

    /**
     * Issue #39: Cancela confirmacao com motivo.
     */
    fun cancelWithReason(gameId: String, reason: CancellationReason, reasonText: String? = null) {
        viewModelScope.launch {
            if (_uiState.value !is GameDetailUiState.Success) return@launch
            val result = confirmationUseCase.cancelWithReason(gameId, reason, reasonText)
            result.fold(
                onSuccess = {
                    updateSuccessState {
                        it.copy(
                            userMessage = "Presenca cancelada",
                            isUserConfirmed = false
                        )
                    }
                },
                onFailure = { e ->
                    updateSuccessState {
                        it.copy(
                            userMessage = FirestoreErrorMapper.toUserMessage(
                                e.message,
                                "Erro ao cancelar presença"
                            )
                        )
                    }
                }
            )
        }
    }

    /**
     * Issue #37: Busca historico de presenca do jogador.
     */
    suspend fun getPlayerAttendance(userId: String): PlayerAttendance? {
        return confirmationUseCase.getAttendanceHistory(userId).getOrNull()
    }

    /**
     * Issue #38: Gera link de convite para o jogo.
     */
    fun generateInviteLink(gameId: String): GameInviteLink? {
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return null
        val currentUserId = authRepository.getCurrentUserId() ?: return null
        val currentUserName = authRepository.getCurrentFirebaseUser()?.displayName ?: "Organizador"

        return GameInviteLink.generate(
            gameId = gameId,
            game = currentState.game,
            createdById = currentUserId,
            createdByName = currentUserName
        )
    }

    /**
     * Issue #34: Atualiza configuracoes de Pix.
     */
    fun updatePixSettings(
        gameId: String,
        pixKey: String,
        pixKeyType: PixKeyType,
        beneficiaryName: String,
        enabled: Boolean
    ) {
        viewModelScope.launch {
            val currentState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            val updatedGame = currentState.game.copy(
                pixKey = pixKey
                // STUB(#2294): pixKeyType, pixBeneficiaryName, pixPaymentEnabled foram removidos do modelo Game.
                // Esses campos devem ser migrados para Group settings (configuração por grupo).
            )
            val result = gameRepository.updateGame(updatedGame)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar Pix"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #36: Atualiza configuracoes de check-in.
     */
    fun updateCheckinSettings(gameId: String, required: Boolean, radiusMeters: Int) {
        if (required && radiusMeters !in 10..5000) {
            updateSuccessState { it.copy(userMessage = "Informe um raio de check-in entre 10 e 5000 metros") }
            return
        }
        viewModelScope.launch {
            val currentState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            // FIX #1410: campos JÁ existem no modelo Game (Game.kt L140-141).
            val updatedGame = currentState.game.copy(
                requireCheckin = required,
                checkinRadiusMeters = radiusMeters.coerceIn(10, 5000).toDouble()
            )
            val result = gameRepository.updateGame(updatedGame)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar check-in"
                        )
                    )
                }
            }
        }
    }

    // === GAME OWNER FEATURES (Issues #61-70) ===

    /**
     * Issue #69: Atualiza pagamento parcial de um jogador.
     */
    fun updatePartialPayment(gameId: String, userId: String, amount: Double) {
        if (!amount.isFinite() || amount < 0.0) {
            updateSuccessState { it.copy(userMessage = "Informe um valor de pagamento válido") }
            return
        }
        viewModelScope.launch {
            val result = gameRepository.updatePartialPayment(gameId, userId, amount)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar pagamento"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #63: Atualiza lista de co-organizadores.
     */
    fun updateCoOrganizers(gameId: String, coOrganizers: List<String>) {
        viewModelScope.launch {
            val currentState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            val updatedGame = currentState.game.copy(coOrganizers = coOrganizers)
            val result = gameRepository.updateGame(updatedGame)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar co-organizadores"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #65: Configura fechamento automatico de confirmacoes.
     */
    fun updateAutoCloseHours(gameId: String, hours: Int?) {
        if (hours != null && hours !in 1..168) {
            updateSuccessState { it.copy(userMessage = "O auto-fechamento deve ser entre 1 e 168 horas") }
            return
        }
        viewModelScope.launch {
            val currentState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            // FIX #1410: campo existe no modelo Game (Game.kt L139) e no Group.
            val updatedGame = currentState.game.copy(autoCloseHours = hours)
            val result = gameRepository.updateGame(updatedGame)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar auto-fechamento"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #68: Atualiza regras do jogo.
     */
    fun updateGameRules(gameId: String, rules: String) {
        viewModelScope.launch {
            val currentState = _uiState.value as? GameDetailUiState.Success ?: return@launch
            // FIX #1410: campo existe no modelo Game (Game.kt L142).
            val updatedGame = currentState.game.copy(rules = rules)
            val result = gameRepository.updateGame(updatedGame)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao atualizar regras"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #70: Transfere propriedade do jogo para outro jogador.
     */
    fun transferOwnership(gameId: String, newOwnerId: String) {
        if (newOwnerId.isBlank() || actionJob?.isActive == true) return
        val currentState = _uiState.value as? GameDetailUiState.Success ?: return
        actionJob = viewModelScope.launch {
            val newOwner = currentState.confirmations.find { it.userId == newOwnerId }

            val updatedGame = currentState.game.copy(
                ownerId = newOwnerId,
                ownerName = newOwner?.userName ?: currentState.game.ownerName
            )

            val result = gameRepository.updateGame(updatedGame)
            if (result.isSuccess) {
                updateSuccessState {
                    it.copy(
                        userMessage = "Propriedade transferida com sucesso!",
                        isOwner = false,
                        canManageGame = false
                    )
                }
            } else {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao transferir propriedade"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #64: Bloqueia um jogador do grupo/recorrencia.
     */
    fun blockPlayer(groupId: String?, userId: String, userName: String, reason: String) {
        if (groupId == null) return
        viewModelScope.launch {
            val result = groupRepository.blockPlayer(groupId, userId, userName, reason, authRepository.getCurrentUserId() ?: "")
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao bloquear jogador"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #64: Desbloqueia um jogador do grupo/recorrencia.
     */
    fun unblockPlayer(groupId: String?, userId: String) {
        if (groupId == null) return
        viewModelScope.launch {
            val result = groupRepository.unblockPlayer(groupId, userId)
            if (result.isFailure) {
                updateSuccessState {
                    it.copy(
                        userMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "Erro ao desbloquear jogador"
                        )
                    )
                }
            }
        }
    }

    /**
     * Issue #66: Gera relatorio pos-jogo.
     */
    fun generatePostGameReport(): com.futebadosparcas.ui.games.owner.PostGameReport? {
        val state = _uiState.value as? GameDetailUiState.Success ?: return null

        val mvpPlayer = state.confirmations.find { it.userId == state.game.mvpId }

        // Calcular top scorers
        val topScorers = state.confirmations
            .filter { it.goals > 0 }
            .sortedByDescending { it.goals }
            .take(5)
            .map { it to it.goals }

        // Calcular top assists
        val topAssists = state.confirmations
            .filter { it.assists > 0 }
            .sortedByDescending { it.assists }
            .take(5)
            .map { it to it.assists }

        // Contar cartoes
        val totalGoals = state.events.count { it.eventType == com.futebadosparcas.data.model.GameEventType.GOAL.name }
        val yellowCards = state.events.count { it.eventType == com.futebadosparcas.data.model.GameEventType.YELLOW_CARD.name }
        val redCards = state.events.count { it.eventType == com.futebadosparcas.data.model.GameEventType.RED_CARD.name }

        return com.futebadosparcas.ui.games.owner.PostGameReport(
            game = state.game,
            confirmations = state.confirmations,
            teams = state.teams,
            mvpPlayer = mvpPlayer,
            totalGoals = totalGoals,
            topScorers = topScorers,
            topAssists = topAssists,
            yellowCards = yellowCards,
            redCards = redCards
        )
    }

    override fun onCleared() {
        super.onCleared()
        gameDetailsJob?.cancel()
        actionJob?.cancel()
        scheduleNextGameJob?.cancel()
        mutationCoordinator.cancel()
    }
}

/**
 * Estado da lista de espera (Issue #32).
 */
sealed class WaitlistState {
    object Empty : WaitlistState()
    data class Loaded(val entries: List<GameWaitlist>) : WaitlistState()
    data class Error(val message: String) : WaitlistState()
}

private fun List<GameWaitlist>.toWaitlistState(): WaitlistState =
    if (isEmpty()) WaitlistState.Empty else WaitlistState.Loaded(this)

sealed class GameDetailUiState {
    object Loading : GameDetailUiState()
    object GameDeleted : GameDetailUiState()
    data class Success(
        val game: Game,
        val confirmations: List<GameConfirmation>,
        val teams: List<Team> = emptyList(),
        val events: List<GameEvent> = emptyList(),
        val isUserConfirmed: Boolean,
        val isUserPending: Boolean = false,
        val isUserInWaitlist: Boolean = false,
        val isOwner: Boolean,
        val isAdmin: Boolean = false,
        val canManageGame: Boolean = false,
        val canLogEvents: Boolean = false,
        val userMessage: String? = null,
        val currentUserId: String? = null,
        val hasVoted: Boolean? = null,
        val schedulingEvent: SchedulingEvent? = null,
        val isSoftDeleted: Boolean = false,
        val waitlistState: WaitlistState = WaitlistState.Empty,
        val isPresenceSubmitting: Boolean = false,
        val removingPlayerIds: Set<String> = emptySet(),
        val canRetryLastMutation: Boolean = false,
        // resId opcional para mensagens internacionalizáveis (resolvido na tela)
        @StringRes val userMessageResId: Int? = null,
        val liveScore: LiveScore? = null
    ) : GameDetailUiState()
    data class Error(val message: String, @StringRes val errorResId: Int? = null) : GameDetailUiState()
}

private sealed class GameDetailMutation {
    data class ConfirmPresence(val gameId: String, val position: PlayerPosition) : GameDetailMutation()
    data class AcceptInvitation(val gameId: String, val position: PlayerPosition) : GameDetailMutation()
    data class CancelPresence(val gameId: String) : GameDetailMutation()
    data class RemovePlayer(val gameId: String, val userId: String) : GameDetailMutation()
}

private class GameDetailMutationCoordinator(
    private val scope: CoroutineScope,
    private val gameRepository: GameRepository,
    private val uiState: MutableStateFlow<GameDetailUiState>,
    private val onPresenceChanged: () -> Unit,
    private val onHapticEvent: (PeladaHapticEvent) -> Unit = {}
) {
    private var presenceJob: Job? = null
    private val removalJobs = mutableMapOf<String, Job>()
    private var lastFailedMutation: GameDetailMutation? = null

    fun executePresence(mutation: GameDetailMutation) {
        if (presenceJob?.isActive == true) return
        presenceJob = scope.launch {
            updateSuccessState {
                it.copy(
                    isPresenceSubmitting = true,
                    userMessage = null,
                    userMessageResId = null,
                    canRetryLastMutation = false
                )
            }

            val result = when (mutation) {
                is GameDetailMutation.ConfirmPresence -> gameRepository.confirmPresence(
                    mutation.gameId,
                    mutation.position.name,
                    false
                )
                is GameDetailMutation.AcceptInvitation -> gameRepository.acceptInvitation(
                    mutation.gameId,
                    mutation.position.name
                )
                is GameDetailMutation.CancelPresence -> gameRepository.cancelConfirmation(mutation.gameId)
                is GameDetailMutation.RemovePlayer -> error("Remoção usa job dedicado")
            }

            if (result.isSuccess) {
                lastFailedMutation = null
                // Primeira vitória (libera anúncio/consentimento): presença confirmada.
                if (mutation is GameDetailMutation.ConfirmPresence || mutation is GameDetailMutation.AcceptInvitation) {
                    com.futebadosparcas.monetization.MonetizationEvents.firstWin()
                    onHapticEvent(PeladaHapticEvent.CONFIRM_PRESENCE)
                } else if (mutation is GameDetailMutation.CancelPresence) {
                    onHapticEvent(PeladaHapticEvent.CANCEL)
                }
                updateSuccessState {
                    it.copy(isPresenceSubmitting = false, canRetryLastMutation = false)
                }
                onPresenceChanged()
            } else {
                AppLogger.e(TAG, "Falha na mutação de presença", result.exceptionOrNull())
                lastFailedMutation = mutation
                updateSuccessState {
                    it.copy(
                        isPresenceSubmitting = false,
                        userMessage = null,
                        userMessageResId = R.string.game_detail_error_update_presence_generic,
                        canRetryLastMutation = true
                    )
                }
            }
        }
    }

    fun removePlayer(gameId: String, userId: String) {
        if (removalJobs[userId]?.isActive == true) return
        val mutation = GameDetailMutation.RemovePlayer(gameId, userId)
        removalJobs[userId] = scope.launch {
            updateSuccessState {
                it.copy(
                    removingPlayerIds = it.removingPlayerIds + userId,
                    userMessage = null,
                    userMessageResId = null,
                    canRetryLastMutation = false
                )
            }

            val result = gameRepository.removePlayerFromGame(gameId, userId)
            if (result.isSuccess) {
                lastFailedMutation = null
                updateSuccessState {
                    it.copy(
                        confirmations = it.confirmations.filterNot { confirmation ->
                            confirmation.userId == userId
                        },
                        removingPlayerIds = it.removingPlayerIds - userId,
                        canRetryLastMutation = false
                    )
                }
            } else {
                AppLogger.e(TAG, "Falha ao remover jogador", result.exceptionOrNull())
                lastFailedMutation = mutation
                updateSuccessState {
                    it.copy(
                        removingPlayerIds = it.removingPlayerIds - userId,
                        userMessage = null,
                        userMessageResId = R.string.game_detail_error_remove_player,
                        canRetryLastMutation = true
                    )
                }
            }
        }
    }

    fun retryLastMutation() {
        when (val mutation = lastFailedMutation ?: return) {
            is GameDetailMutation.RemovePlayer -> removePlayer(mutation.gameId, mutation.userId)
            else -> executePresence(mutation)
        }
    }

    fun cancel() {
        presenceJob?.cancel()
        removalJobs.values.forEach { it.cancel() }
        removalJobs.clear()
    }

    private inline fun updateSuccessState(
        transform: (GameDetailUiState.Success) -> GameDetailUiState.Success
    ) {
        val currentState = uiState.value as? GameDetailUiState.Success ?: return
        uiState.value = transform(currentState)
    }

    companion object {
        private const val TAG = "GameDetailMutationCoordinator"
    }
}

sealed class SchedulingEvent {
    data class Success(val nextDate: String) : SchedulingEvent()
    data class Conflict(val date: String) : SchedulingEvent()
    data class Error(val message: String) : SchedulingEvent()
}

data class CombinedData(
    val gameResult: Result<Game>,
    val confirmationsResult: Result<List<com.futebadosparcas.domain.model.GameConfirmation>>,
    val eventsResult: Result<List<com.futebadosparcas.domain.model.GameEvent>>,
    val teamsResult: Result<List<com.futebadosparcas.domain.model.Team>>,
    val liveScore: com.futebadosparcas.domain.model.LiveScore?,
    val waitlistResult: Result<List<GameWaitlist>>
)


// O app usa data.repository.GameRepository (modelos do Firestore); a tela usa os modelos do dominio.
internal fun com.futebadosparcas.data.model.GameEvent.toDomainEvent(): GameEvent = GameEvent(
    id = id,
    gameId = gameId,
    eventType = eventType,
    playerId = playerId,
    playerName = playerName,
    teamId = teamId,
    assistedById = assistedById,
    assistedByName = assistedByName,
    minute = minute,
    createdBy = createdBy,
    createdAt = createdAt?.time,
    beneficiaryTeamId = beneficiaryTeamId,
    reactions = reactions
)

internal fun com.futebadosparcas.data.model.LiveGameScore.toDomainLiveScore(): LiveScore = LiveScore(
    id = id,
    gameId = gameId,
    scores = scores,
    team1Id = team1Id,
    team1Score = team1Score,
    team2Id = team2Id,
    team2Score = team2Score,
    startedAt = startedAt?.time,
    finishedAt = finishedAt?.time,
    clockStatus = clockStatus,
    period = period,
    accumulatedSeconds = accumulatedSeconds,
    periodStartedAt = periodStartedAt?.time,
    stoppageMinutes = stoppageMinutes,
    roundNumber = roundNumber
)
