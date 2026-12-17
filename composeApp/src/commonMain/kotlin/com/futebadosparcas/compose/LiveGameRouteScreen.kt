package com.futebadosparcas.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.compose.auth.SocialAuthBridge
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.cancel
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.compose.resources.route_game_load_error
import com.futebadosparcas.compose.resources.route_game_unavailable_env
import com.futebadosparcas.compose.resources.route_missing_game_id
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.GameEvent
import com.futebadosparcas.domain.model.GameEventType
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.domain.model.LIVE_REACTION_EMOJIS
import com.futebadosparcas.domain.model.LiveClockCalculator
import com.futebadosparcas.domain.model.LiveClockStatus
import com.futebadosparcas.domain.model.LiveGamePeriod
import com.futebadosparcas.domain.model.LivePlayerStats
import com.futebadosparcas.domain.model.LiveScore
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.repository.LiveGameRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.ui.adaptive.AdaptiveModalBottomSheet
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.theme.TeamVestPalette
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Tela completa de Jogo Ao Vivo Padrão 2027 no `:composeApp` (iOS & CMP):
 * - Placar em tempo real para 2 a 4 times com botão rápido `+ Gol` por time
 * - Cronômetro sem drift (`TimeSource.Monotonic` + `LiveClockCalculator`) e controles do gestor
 * - Marcação Quick-Tap em 2 toques (Gol, Gol Contra `OWN_GOAL`, Defesa, Cartões) + Undo 1-toque
 * - Timeline com reações ao vivo (`LIVE_REACTION_EMOJIS`) e badges automáticos (Dobradinha, Hat-trick, Paredão)
 * - Estatísticas em tempo real e encerramento oficial com encaminhamento à votação MVP
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LiveGameRouteScreen(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    liveGameRepository: LiveGameRepository?,
    currentUserId: String?,
    socialAuthBridge: SocialAuthBridge? = SocialAuthHolder.bridge,
    onNavigateBack: () -> Unit,
    onOpenTeamFormation: (String) -> Unit,
    onOpenMvpVoting: (String) -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var routeState by remember(gameId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<Game>>(RealtimeRouteState.Loading)
    }
    var teams by remember(gameId, dataSource, retryKey) {
        mutableStateOf<List<Team>>(emptyList())
    }
    var confirmations by remember(gameId, dataSource, retryKey) {
        mutableStateOf<List<GameConfirmation>>(emptyList())
    }
    var playerNames by remember(gameId, dataSource, retryKey) {
        mutableStateOf<Map<String, String>>(emptyMap())
    }
    var liveScore by remember(gameId, liveGameRepository, retryKey) {
        mutableStateOf<LiveScore?>(null)
    }
    var events by remember(gameId, liveGameRepository, retryKey) {
        mutableStateOf<List<GameEvent>>(emptyList())
    }
    var livePlayerStats by remember(gameId, liveGameRepository, retryKey) {
        mutableStateOf<List<LivePlayerStats>>(emptyList())
    }
    var isCurrentUserAdmin by remember(currentUserId, dataSource) { mutableStateOf(false) }
    var syncConnected by remember(gameId, retryKey) { mutableStateOf(true) }

    // Relógio monotônico sem drift
    val monotonicAnchor = remember { TimeSource.Monotonic.markNow() }
    val wallAnchorEpochMs = remember { Clock.System.now().toEpochMilliseconds() }
    var nowEpochMs by remember { mutableLongStateOf(wallAnchorEpochMs) }
    var serverOffsetMs by remember { mutableLongStateOf(0L) }

    fun currentMonotonicEpochMs(): Long =
        wallAnchorEpochMs + monotonicAnchor.elapsedNow().inWholeMilliseconds

    // Manter tela acesa no iOS durante acompanhamento ao vivo
    var keepScreenAwake by rememberSaveable { mutableStateOf(true) }
    DisposableEffect(keepScreenAwake, socialAuthBridge) {
        socialAuthBridge?.setIdleTimerDisabled(keepScreenAwake)
        onDispose {
            socialAuthBridge?.setIdleTimerDisabled(false)
        }
    }

    LaunchedEffect(currentUserId, dataSource) {
        isCurrentUserAdmin = if (dataSource != null && !currentUserId.isNullOrBlank()) {
            dataSource.getCurrentUser().getOrNull()?.isAdmin() == true
        } else {
            false
        }
    }

    LaunchedEffect(gameId, dataSource, liveGameRepository, retryKey) {
        if (gameId.isNullOrBlank()) {
            routeState = RealtimeRouteState.Error(getString(Res.string.route_missing_game_id))
            return@LaunchedEffect
        }
        if (dataSource == null || liveGameRepository == null) {
            routeState = RealtimeRouteState.Error(getString(Res.string.route_game_unavailable_env))
            return@LaunchedEffect
        }

        launch {
            dataSource.getGameByIdFlow(gameId).collect { res ->
                routeState = if (res.isSuccess) {
                    syncConnected = true
                    RealtimeRouteState.Success(res.getOrThrow())
                } else {
                    RealtimeRouteState.Error(getString(Res.string.route_game_load_error))
                }
            }
        }

        launch {
            dataSource.getGameConfirmationsFlow(gameId).collect { res ->
                val list = res.getOrDefault(emptyList())
                confirmations = list
                if (list.isNotEmpty()) {
                    playerNames = playerNames + list.associate { conf ->
                        conf.userId to conf.getDisplayName().ifBlank { "Jogador" }
                    }
                }
            }
        }

        launch {
            dataSource.getGameTeamsFlow(gameId).collect { res ->
                val loadedTeams = res.getOrDefault(emptyList())
                teams = loadedTeams
                val missingIds = loadedTeams.flatMap { it.playerIds }
                    .distinct()
                    .filter { it.isNotBlank() && it !in playerNames }
                if (missingIds.isNotEmpty()) {
                    val users = dataSource.getUsersByIds(missingIds).getOrDefault(emptyList())
                    if (users.isNotEmpty()) {
                        playerNames = playerNames + users.associate { u ->
                            u.id to u.getDisplayName().ifBlank { u.name.ifBlank { "Jogador" } }
                        }
                    }
                }
            }
        }

        launch {
            liveGameRepository.observeLiveScore(gameId)
                .catch { syncConnected = false }
                .collect { score ->
                    syncConnected = true
                    liveScore = score
                    nowEpochMs = currentMonotonicEpochMs()
                }
        }

        launch {
            liveGameRepository.observeGameEvents(gameId)
                .catch { syncConnected = false }
                .collect { list ->
                    syncConnected = true
                    events = list
                }
        }

        launch {
            liveGameRepository.observeLivePlayerStats(gameId)
                .catch { /* Estatísticas caem no fallback calculado pelos eventos */ }
                .collect { list ->
                    livePlayerStats = list
                }
        }
    }

    // Tick suave (250 ms) do cronômetro sem drift enquanto a partida estiver ativa
    LaunchedEffect(liveScore?.clockStatus, liveScore?.periodStartedAt, liveScore?.startedAt) {
        nowEpochMs = currentMonotonicEpochMs()
        while (true) {
            delay(250L)
            nowEpochMs = currentMonotonicEpochMs()
            if (liveScore?.clockStatus?.equals(LiveClockStatus.PAUSED, ignoreCase = true) == true) {
                break
            }
        }
    }

    when (val current = routeState) {
        RealtimeRouteState.Loading -> RouteLoadingScreen(
            title = "Jogo Ao Vivo",
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = "Jogo Ao Vivo",
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> {
            val game = current.data
            LiveGameContent(
                game = game,
                teams = teams,
                confirmations = confirmations,
                playerNames = playerNames,
                liveScore = liveScore,
                events = events,
                livePlayerStats = livePlayerStats,
                currentUserId = currentUserId,
                isCurrentUserAdmin = isCurrentUserAdmin,
                nowEpochMs = nowEpochMs,
                serverOffsetMs = serverOffsetMs,
                syncConnected = syncConnected,
                keepScreenAwake = keepScreenAwake,
                showKeepAwakeToggle = socialAuthBridge != null,
                onToggleKeepScreenAwake = { keepScreenAwake = it },
                onCalibrateServerClock = { serverNow ->
                    if (serverNow > 0L) {
                        val currentMono = currentMonotonicEpochMs()
                        serverOffsetMs = serverNow - currentMono
                        nowEpochMs = currentMono
                    }
                },
                dataSource = dataSource,
                liveGameRepository = liveGameRepository,
                onNavigateBack = onNavigateBack,
                onOpenTeamFormation = { onOpenTeamFormation(game.id) },
                onOpenMvpVoting = { onOpenMvpVoting(game.id) }
            )
        }
    }
}

private data class QuickEventDraft(
    val initialTeamId: String,
    val initialType: GameEventType = GameEventType.GOAL
)

private data class UndoableLiveEvent(
    val eventId: String,
    val summary: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LiveGameContent(
    game: Game,
    teams: List<Team>,
    confirmations: List<GameConfirmation>,
    playerNames: Map<String, String>,
    liveScore: LiveScore?,
    events: List<GameEvent>,
    livePlayerStats: List<LivePlayerStats>,
    currentUserId: String?,
    isCurrentUserAdmin: Boolean,
    nowEpochMs: Long,
    serverOffsetMs: Long,
    syncConnected: Boolean,
    keepScreenAwake: Boolean,
    showKeepAwakeToggle: Boolean,
    onToggleKeepScreenAwake: (Boolean) -> Unit,
    onCalibrateServerClock: (Long) -> Unit,
    dataSource: FirebaseDataSource?,
    liveGameRepository: LiveGameRepository?,
    onNavigateBack: () -> Unit,
    onOpenTeamFormation: () -> Unit,
    onOpenMvpVoting: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Timeline, 1 = Estatísticas

    val isGameManager = !currentUserId.isNullOrBlank() &&
        (game.ownerId == currentUserId || currentUserId in game.coOrganizers || isCurrentUserAdmin)
    val isConfirmedPlayer = remember(confirmations, teams, currentUserId) {
        !currentUserId.isNullOrBlank() && (
            confirmations.any {
                it.userId == currentUserId && it.status == ConfirmationStatus.CONFIRMED.name
            } || teams.any { currentUserId in it.playerIds }
        )
    }
    val isGameLive = game.status.equals(GameStatus.LIVE.name, ignoreCase = true)
    val isGameFinished = game.status.equals(GameStatus.FINISHED.name, ignoreCase = true)
    val canRegisterEvents = isGameLive && (isGameManager || isConfirmedPlayer)

    // Monta lista efetiva de times (2 a 4+ times reais ou fallback de LiveScore/Game)
    val displayTeams = remember(teams, liveScore, game) {
        if (teams.isNotEmpty()) {
            teams
        } else {
            val scoreKeys = liveScore?.scores?.keys?.filter { it.isNotBlank() }.orEmpty()
            if (scoreKeys.size >= 2) {
                scoreKeys.mapIndexed { idx, teamId ->
                    Team(
                        id = teamId,
                        gameId = game.id,
                        name = "Time ${idx + 1}",
                        score = liveScore?.scores?.get(teamId) ?: 0
                    )
                }
            } else {
                val t1Id = liveScore?.team1Id?.ifBlank { "team_1" } ?: "team_1"
                val t2Id = liveScore?.team2Id?.ifBlank { "team_2" } ?: "team_2"
                listOf(
                    Team(
                        id = t1Id,
                        gameId = game.id,
                        name = game.team1Name.ifBlank { "Time 1" },
                        score = liveScore?.team1Score ?: game.team1Score
                    ),
                    Team(
                        id = t2Id,
                        gameId = game.id,
                        name = game.team2Name.ifBlank { "Time 2" },
                        score = liveScore?.team2Score ?: game.team2Score
                    )
                )
            }
        }
    }

    val elapsedSeconds = remember(liveScore, nowEpochMs, serverOffsetMs) {
        LiveClockCalculator.elapsedSeconds(liveScore, nowEpochMs, serverOffsetMs)
    }
    val currentMinute = remember(elapsedSeconds) {
        LiveClockCalculator.currentMinute(elapsedSeconds)
    }

    var clockActionBusy by remember { mutableStateOf(false) }
    var eventSubmitBusy by remember { mutableStateOf(false) }
    var deletingEventId by remember { mutableStateOf<String?>(null) }
    var finishBusy by remember { mutableStateOf(false) }

    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var undoBanner by remember { mutableStateOf<UndoableLiveEvent?>(null) }

    var activeEventDraft by remember { mutableStateOf<QuickEventDraft?>(null) }
    var showResetRoundDialog by remember { mutableStateOf(false) }
    var showFinishGameDialog by remember { mutableStateOf(false) }
    var pendingDeleteEvent by remember { mutableStateOf<GameEvent?>(null) }

    // Otimismo local nas reações para resposta visual < 100 ms
    var optimisticReactions by remember(events) {
        mutableStateOf<Map<String, Map<String, List<String>>>>(emptyMap())
    }

    // Auto-dispensa suave da barra de Undo após 12s (tempo amplo para acessibilidade)
    LaunchedEffect(undoBanner?.eventId) {
        val currentUndo = undoBanner ?: return@LaunchedEffect
        delay(12_000L)
        if (undoBanner?.eventId == currentUndo.eventId) {
            undoBanner = null
        }
    }

    // Badges cumulativos por evento na partida (Dobradinha, Hat-trick, Paredão)
    val eventMilestoneBadges = remember(events) {
        computeEventMilestones(events)
    }

    // Estatísticas efetivas (livePlayerStats do Firestore ou agregadas dos eventos)
    val effectiveStats = remember(livePlayerStats, events, teams, playerNames) {
        if (livePlayerStats.isNotEmpty()) {
            livePlayerStats
        } else {
            aggregateStatsFromEvents(events, teams, playerNames)
        }
    }

    fun resolveTeamScore(team: Team, index: Int): Int {
        val scoresMap = liveScore?.scores.orEmpty()
        scoresMap[team.id]?.let { return it }
        if (liveScore != null) {
            if (team.id == liveScore.team1Id || (liveScore.team1Id.isBlank() && index == 0)) {
                return liveScore.team1Score
            }
            if (team.id == liveScore.team2Id || (liveScore.team2Id.isBlank() && index == 1)) {
                return liveScore.team2Score
            }
        }
        return team.score
    }

    fun executeClockAction(
        action: String,
        period: String? = null,
        stoppageMinutes: Int? = null
    ) {
        val repo = liveGameRepository ?: return
        if (clockActionBusy) return
        clockActionBusy = true
        feedbackMessage = null
        scope.launch {
            try {
                repo.controlLiveGameClock(
                    gameId = game.id,
                    action = action,
                    period = period,
                    stoppageMinutes = stoppageMinutes
                ).fold(
                    onSuccess = { res ->
                        onCalibrateServerClock(res.serverNowMs)
                    },
                    onFailure = { err ->
                        feedbackIsError = true
                        feedbackMessage = FirestoreErrorMapper.toUserMessage(
                            err.message,
                            "atualizar o cronômetro"
                        )
                    }
                )
            } finally {
                clockActionBusy = false
            }
        }
    }

    fun executeDeleteEvent(eventId: String) {
        val repo = liveGameRepository ?: return
        if (deletingEventId != null) return
        deletingEventId = eventId
        scope.launch {
            try {
                repo.deleteGameEvent(game.id, eventId).fold(
                    onSuccess = {
                        if (undoBanner?.eventId == eventId) {
                            undoBanner = null
                        }
                        feedbackIsError = false
                        feedbackMessage = "Evento desfeito com sucesso."
                    },
                    onFailure = { err ->
                        feedbackIsError = true
                        feedbackMessage = FirestoreErrorMapper.toUserMessage(
                            err.message,
                            "remover o evento"
                        )
                    }
                )
            } finally {
                deletingEventId = null
            }
        }
    }

    if (showResetRoundDialog) {
        AlertDialog(
            onDismissRequest = { showResetRoundDialog = false },
            title = { Text("Iniciar nova rodada?") },
            text = {
                Text(
                    "O cronômetro será reiniciado em 00:00 para a Rodada #${(liveScore?.roundNumber ?: 1) + 1}, " +
                        "preservando todos os gols e estatísticas já registrados."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetRoundDialog = false
                        executeClockAction(action = "RESET_ROUND")
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Iniciar Rodada #${(liveScore?.roundNumber ?: 1) + 1}")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetRoundDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    if (showFinishGameDialog) {
        val isShortDuration = elapsedSeconds < 600L
        AlertDialog(
            onDismissRequest = { if (!finishBusy) showFinishGameDialog = false },
            icon = {
                Icon(
                    imageVector = if (isShortDuration) Icons.Filled.WarningAmber else Icons.Filled.Flag,
                    contentDescription = null,
                    tint = if (isShortDuration) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Encerrar partida?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isShortDuration) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Text(
                                text = "Atenção: apenas ${LiveClockCalculator.formatMmSs(elapsedSeconds)} decorridos (< 10 minutos). " +
                                    "Partidas muito curtas podem ter recompensas de XP retidas para revisão antifraude.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    Text(
                        text = "O placar final e as estatísticas serão consolidados e a votação de Craque da Partida (MVP) será aberta para os jogadores.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (finishBusy || dataSource == null) return@Button
                        finishBusy = true
                        feedbackMessage = null
                        scope.launch {
                            try {
                                dataSource.finishGameLifecycleViaCallable(game.id).fold(
                                    onSuccess = {
                                        showFinishGameDialog = false
                                        onOpenMvpVoting()
                                    },
                                    onFailure = { err ->
                                        showFinishGameDialog = false
                                        feedbackIsError = true
                                        feedbackMessage = FirestoreErrorMapper.toUserMessage(
                                            err.message,
                                            "encerrar a partida"
                                        )
                                    }
                                )
                            } finally {
                                finishBusy = false
                            }
                        }
                    },
                    enabled = !finishBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    if (finishBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Encerrar Partida")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showFinishGameDialog = false },
                    enabled = !finishBusy,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    pendingDeleteEvent?.let { ev ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEvent = null },
            title = { Text("Remover evento?") },
            text = {
                Text(
                    "Deseja excluir ${eventTypeLabel(ev.getEventTypeEnum())} de ${ev.playerName.ifBlank { "Jogador" }} (${ev.minute}') e reverter o placar/estatísticas?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val idToDelete = ev.id
                        pendingDeleteEvent = null
                        executeDeleteEvent(idToDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Excluir Evento")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteEvent = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    // Bottom Sheet Quick-Tap (2 Toques)
    activeEventDraft?.let { draft ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        QuickTapLiveEventSheet(
            draft = draft,
            teams = teams,
            playerNames = playerNames,
            initialMinute = currentMinute,
            currentUserId = currentUserId,
            isGameManager = isGameManager,
            isSubmitting = eventSubmitBusy,
            sheetState = sheetState,
            onDismiss = {
                if (!eventSubmitBusy) activeEventDraft = null
            },
            onOpenTeamFormation = {
                activeEventDraft = null
                onOpenTeamFormation()
            },
            onSubmitEvent = { eventType, playerId, playerName, playerTeamId, assistId, assistName, minute, beneficiaryTeamId ->
                val repo = liveGameRepository ?: return@QuickTapLiveEventSheet
                if (eventSubmitBusy) return@QuickTapLiveEventSheet
                eventSubmitBusy = true
                feedbackMessage = null
                scope.launch {
                    try {
                        repo.addGameEvent(
                            gameId = game.id,
                            eventType = eventType,
                            playerId = playerId,
                            playerName = playerName,
                            teamId = playerTeamId,
                            assistedById = assistId,
                            assistedByName = assistName,
                            minute = minute,
                            beneficiaryTeamId = beneficiaryTeamId
                        ).fold(
                            onSuccess = { created ->
                                activeEventDraft = null
                                feedbackIsError = false
                                feedbackMessage = null
                                undoBanner = UndoableLiveEvent(
                                    eventId = created.id,
                                    summary = "${eventTypeLabel(eventType)} • $playerName (${minute}')"
                                )
                            },
                            onFailure = { err ->
                                feedbackIsError = true
                                feedbackMessage = FirestoreErrorMapper.toUserMessage(
                                    err.message,
                                    "registrar evento ao vivo"
                                )
                            }
                        )
                    } finally {
                        eventSubmitBusy = false
                    }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = game.locationName.ifBlank { "Partida Ao Vivo" },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
                        )
                    }
                },
                actions = {
                    if (isGameManager && isGameLive) {
                        TextButton(
                            onClick = { showFinishGameDialog = true },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Flag, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Encerrar", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .adaptiveContentWidth(maxWidth = 920.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Indicador de status em tempo real + Manter tela acesa
            item(key = "live_status_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = when {
                            isGameFinished -> MaterialTheme.colorScheme.secondaryContainer
                            syncConnected -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.tertiaryContainer
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isGameFinished -> MaterialTheme.colorScheme.onSecondaryContainer
                                            syncConnected -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.tertiary
                                        }
                                    )
                            )
                            Text(
                                text = when {
                                    isGameFinished -> "Partida encerrada"
                                    syncConnected -> "Ao vivo • Sincronizado"
                                    else -> "Reconectando tempo real..."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    isGameFinished -> MaterialTheme.colorScheme.onSecondaryContainer
                                    syncConnected -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onTertiaryContainer
                                }
                            )
                        }
                    }

                    if (showKeepAwakeToggle && isGameLive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Devices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Tela acesa",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Switch(
                                checked = keepScreenAwake,
                                onCheckedChange = onToggleKeepScreenAwake
                            )
                        }
                    }
                }
            }

            // 2. Cronômetro Sem Drift + Período + Controles do Gestor
            item(key = "live_clock_card") {
                val isPaused = liveScore?.clockStatus?.equals(LiveClockStatus.PAUSED, ignoreCase = true) == true
                val periodLabel = LiveClockCalculator.formatPeriod(liveScore?.period)
                val stoppageSuffix = LiveClockCalculator.formatStoppage(liveScore?.stoppageMinutes ?: 0)
                val roundNumber = liveScore?.roundNumber ?: 1

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = periodLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest
                            ) {
                                Text(
                                    text = "Rodada #$roundNumber",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (isPaused && isGameLive) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Text(
                                        text = "Pausado",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(28.dp)
                                    .align(Alignment.CenterVertically)
                            )
                            Text(
                                text = LiveClockCalculator.formatMmSs(elapsedSeconds),
                                style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (stoppageSuffix != null) {
                                Text(
                                    text = stoppageSuffix,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                        }

                        if (isGameManager && isGameLive) {
                            HorizontalDivider()
                            // Controles rápidos do gestor: Pausar/Retomar + Nova Rodada
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        executeClockAction(
                                            action = if (isPaused) "RESUME" else "PAUSE"
                                        )
                                    },
                                    enabled = !clockActionBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isPaused) "Retomar" else "Pausar")
                                }

                                OutlinedButton(
                                    onClick = { showResetRoundDialog = true },
                                    enabled = !clockActionBusy,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Nova Rodada")
                                }
                            }

                            // Período (1º Tempo, Intervalo, 2º Tempo, Prorrogação)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    LiveGamePeriod.FIRST_HALF to "1º Tempo",
                                    LiveGamePeriod.HALFTIME to "Intervalo",
                                    LiveGamePeriod.SECOND_HALF to "2º Tempo",
                                    LiveGamePeriod.EXTRA to "Prorrogação"
                                ).forEach { (periodCode, label) ->
                                    FilterChip(
                                        selected = liveScore?.period?.equals(periodCode, ignoreCase = true) == true,
                                        onClick = {
                                            executeClockAction(
                                                action = "SET_PERIOD",
                                                period = periodCode
                                            )
                                        },
                                        enabled = !clockActionBusy,
                                        label = { Text(label) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }

                            // Acréscimos rápidos (+1', +2', +3', Zerar)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Acréscimos:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val baseStoppage = liveScore?.stoppageMinutes ?: 0
                                listOf(1, 2, 3).forEach { addMin ->
                                    OutlinedButton(
                                        onClick = {
                                            executeClockAction(
                                                action = "ADD_STOPPAGE",
                                                stoppageMinutes = (baseStoppage + addMin).coerceAtMost(30)
                                            )
                                        },
                                        enabled = !clockActionBusy,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("+${addMin}'")
                                    }
                                }
                                if (baseStoppage > 0) {
                                    TextButton(
                                        onClick = {
                                            executeClockAction(
                                                action = "ADD_STOPPAGE",
                                                stoppageMinutes = 0
                                            )
                                        },
                                        enabled = !clockActionBusy,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Limpar")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Placar 2–4 Times com botão rápido `+ Gol` por time
            item(key = "live_scoreboard_grid") {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columns = if (displayTeams.size == 3 && maxWidth >= 560.dp) 3 else 2
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        displayTeams.chunked(columns).forEachIndexed { rowIdx, rowTeams ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowTeams.forEachIndexed { colIdx, team ->
                                    val globalIdx = rowIdx * columns + colIdx
                                    val scoreValue = resolveTeamScore(team, globalIdx)
                                    val vestColor = TeamVestPalette.parseOrNull(team.color)
                                        ?: defaultTeamAccent(globalIdx)
                                    LiveTeamScoreCard(
                                        team = team,
                                        score = scoreValue,
                                        accentColor = vestColor,
                                        canAddGoal = canRegisterEvents && teams.isNotEmpty(),
                                        onQuickAddGoal = {
                                            activeEventDraft = QuickEventDraft(
                                                initialTeamId = team.id,
                                                initialType = GameEventType.GOAL
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (rowTeams.size < columns) {
                                    repeat(columns - rowTeams.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Aviso amigável caso nenhum time tenha sido sorteado/montado ainda
            if (teams.isEmpty() && isGameLive) {
                item(key = "no_teams_warning") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Times ainda não montados para esta partida",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = "Monte ou sorteie os times para habilitar a marcação rápida de gols, defesas e cartões por jogador.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            if (isGameManager) {
                                Button(
                                    onClick = onOpenTeamFormation,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Filled.Group, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Montar / Sortear Times")
                                }
                            }
                        }
                    }
                }
            }

            // Atalhos rápidos para outros lances (Defesa, Gol Contra, Cartões) na zona fácil
            if (canRegisterEvents && teams.isNotEmpty()) {
                item(key = "quick_event_actions") {
                    val defaultTeamId = teams.firstOrNull { currentUserId in it.playerIds }?.id
                        ?: teams.first().id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                activeEventDraft = QuickEventDraft(
                                    initialTeamId = defaultTeamId,
                                    initialType = GameEventType.SAVE
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("🧤 Defesa")
                        }
                        FilledTonalButton(
                            onClick = {
                                val targetBeneficiary = teams.firstOrNull { it.id != defaultTeamId }?.id
                                    ?: defaultTeamId
                                activeEventDraft = QuickEventDraft(
                                    initialTeamId = targetBeneficiary,
                                    initialType = GameEventType.OWN_GOAL
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("🥅 Gol Contra")
                        }
                        OutlinedButton(
                            onClick = {
                                activeEventDraft = QuickEventDraft(
                                    initialTeamId = defaultTeamId,
                                    initialType = GameEventType.YELLOW_CARD
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("🟨 Amarelo")
                        }
                        OutlinedButton(
                            onClick = {
                                activeEventDraft = QuickEventDraft(
                                    initialTeamId = defaultTeamId,
                                    initialType = GameEventType.RED_CARD
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("🟥 Vermelho")
                        }
                    }
                }
            }

            // Barra de Undo 1-Toque ("Evento registrado • DESFAZER")
            undoBanner?.let { undo ->
                item(key = "undo_event_banner") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.inverseSurface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Evento registrado",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.inverseOnSurface
                                )
                                Text(
                                    text = undo.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.inverseOnSurface
                                )
                            }
                            TextButton(
                                onClick = { executeDeleteEvent(undo.eventId) },
                                enabled = deletingEventId == null,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.inversePrimary
                                ),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                if (deletingEventId == undo.eventId) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.inversePrimary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("DESFAZER", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }

            // Feedback de erro ou sucesso
            if (!feedbackMessage.isNullOrBlank()) {
                item(key = "live_feedback_banner") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        colors = CardDefaults.cardColors(
                            containerColor = if (feedbackIsError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                        )
                    ) {
                        Text(
                            text = feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (feedbackIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Se a partida já estiver encerrada, destaca CTA para Votação MVP
            if (isGameFinished) {
                item(key = "finished_mvp_cta") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Partida encerrada! Hora de eleger o Craque da Partida",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Button(
                                onClick = onOpenMvpVoting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.EmojiEvents, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Votar MVP e Bola Murcha")
                            }
                        }
                    }
                }
            }

            // 4. Abas: Timeline & Estatísticas
            item(key = "live_tabs") {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.heightIn(min = 48.dp),
                        text = { Text("Timeline (${events.size})") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.heightIn(min = 48.dp),
                        text = { Text("Estatísticas") }
                    )
                }
            }

            if (selectedTab == 0) {
                if (events.isEmpty()) {
                    item(key = "timeline_empty") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SportsSoccer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Nenhum lance registrado ainda",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = if (canRegisterEvents) {
                                        "Toque em + Gol no card do time para registrar o primeiro lance em 2 toques."
                                    } else {
                                        "Os lances, gols e reações aparecerão aqui em tempo real."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(events, key = { it.id.ifBlank { "${it.eventType}_${it.playerId}_${it.minute}" } }) { event ->
                        val teamName = displayTeams.firstOrNull { it.id == event.teamId }?.name
                        val beneficiaryName = event.beneficiaryTeamId?.let { bId ->
                            displayTeams.firstOrNull { it.id == bId }?.name
                        }
                        val canDelete = isGameLive && (
                            isGameManager ||
                                (!currentUserId.isNullOrBlank() && event.createdBy == currentUserId)
                            )
                        val effectiveReactions = optimisticReactions[event.id] ?: event.reactions
                        val badge = eventMilestoneBadges[event.id]

                        LiveTimelineEventCard(
                            event = event,
                            teamName = teamName,
                            beneficiaryTeamName = beneficiaryName,
                            milestoneBadge = badge,
                            reactions = effectiveReactions,
                            currentUserId = currentUserId,
                            canDelete = canDelete,
                            isDeleting = deletingEventId == event.id,
                            onDeleteClick = { pendingDeleteEvent = event },
                            onToggleReaction = { emoji ->
                                val uid = currentUserId?.trim().orEmpty()
                                val repo = liveGameRepository
                                if (uid.isNotEmpty() && repo != null && event.id.isNotBlank()) {
                                    val updatedMap = LiveClockCalculator.toggleUserReaction(
                                        current = effectiveReactions,
                                        userId = uid,
                                        emoji = emoji
                                    )
                                    optimisticReactions = optimisticReactions + (event.id to updatedMap)
                                    scope.launch {
                                        val res = repo.toggleLiveEventReaction(event.id, uid, emoji)
                                        if (res.isFailure) {
                                            // Reverte reação otimista se falhar no servidor
                                            optimisticReactions = optimisticReactions - event.id
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            } else {
                item(key = "live_stats_tab") {
                    LiveStatisticsSection(
                        stats = effectiveStats,
                        teams = displayTeams
                    )
                }
            }

            // Botão proeminente de Encerrar Partida no rodapé para o gestor
            if (isGameManager && isGameLive) {
                item(key = "manager_finish_footer") {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showFinishGameDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Filled.Flag, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Encerrar Partida e Abrir Votação MVP", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTeamScoreCard(
    team: Team,
    score: Int,
    accentColor: Color,
    canAddGoal: Boolean,
    onQuickAddGoal: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = team.name.ifBlank { "Time" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = score.toString(),
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )

            if (canAddGoal) {
                Button(
                    onClick = onQuickAddGoal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Gol", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickTapLiveEventSheet(
    draft: QuickEventDraft,
    teams: List<Team>,
    playerNames: Map<String, String>,
    initialMinute: Int,
    currentUserId: String?,
    isGameManager: Boolean,
    isSubmitting: Boolean,
    sheetState: androidx.compose.material3.SheetState,
    onDismiss: () -> Unit,
    onOpenTeamFormation: () -> Unit,
    onSubmitEvent: (
        eventType: GameEventType,
        playerId: String,
        playerName: String,
        playerTeamId: String,
        assistedById: String?,
        assistedByName: String?,
        minute: Int,
        beneficiaryTeamId: String?
    ) -> Unit
) {
    var selectedType by remember(draft) { mutableStateOf(draft.initialType) }
    var minute by remember(draft, initialMinute) {
        mutableIntStateOf(initialMinute.coerceIn(0, LiveClockCalculator.MAX_LIVE_MINUTE))
    }

    // Para GOAL / SAVE / CARDS: `targetTeamId` é o time do jogador.
    // Para OWN_GOAL: `beneficiaryTeamId` é o time que ganha o gol, e o jogador vem de um time adversário!
    var selectedTeamId by remember(draft) {
        mutableStateOf(
            if (draft.initialType == GameEventType.OWN_GOAL) {
                teams.firstOrNull { it.id != draft.initialTeamId }?.id ?: draft.initialTeamId
            } else {
                draft.initialTeamId
            }
        )
    }
    var beneficiaryTeamId by remember(draft) {
        mutableStateOf(
            if (draft.initialType == GameEventType.OWN_GOAL) {
                draft.initialTeamId
            } else {
                teams.firstOrNull { it.id != draft.initialTeamId }?.id ?: draft.initialTeamId
            }
        )
    }
    var selectedPlayerId by remember(selectedType, selectedTeamId) { mutableStateOf<String?>(null) }

    val antiSelfFarmActive = !isGameManager &&
        (selectedType == GameEventType.GOAL || selectedType == GameEventType.SAVE)

    val activeTeam = teams.firstOrNull { it.id == selectedTeamId } ?: teams.firstOrNull()
    val eligiblePlayers = remember(activeTeam, antiSelfFarmActive, currentUserId) {
        activeTeam?.playerIds
            .orEmpty()
            .distinct()
            .filter { pid ->
                pid.isNotBlank() && (!antiSelfFarmActive || pid != currentUserId)
            }
    }

    AdaptiveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Registrar Lance Ao Vivo",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                IconButton(
                    onClick = onDismiss,
                    enabled = !isSubmitting,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Fechar")
                }
            }

            // Seleção de Tipo de Evento
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    GameEventType.GOAL to "⚽ Gol",
                    GameEventType.OWN_GOAL to "🥅 Gol Contra",
                    GameEventType.SAVE to "🧤 Defesa",
                    GameEventType.YELLOW_CARD to "🟨 Amarelo",
                    GameEventType.RED_CARD to "🟥 Vermelho"
                ).forEach { (type, label) ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = {
                            val previousType = selectedType
                            selectedType = type
                            selectedPlayerId = null
                            if (type == GameEventType.OWN_GOAL && previousType != GameEventType.OWN_GOAL) {
                                // Mantém o time clicado originalmente como beneficiário do gol contra
                                beneficiaryTeamId = selectedTeamId
                                selectedTeamId = teams.firstOrNull { it.id != beneficiaryTeamId }?.id
                                    ?: selectedTeamId
                            } else if (type != GameEventType.OWN_GOAL && previousType == GameEventType.OWN_GOAL) {
                                selectedTeamId = beneficiaryTeamId
                            }
                        },
                        enabled = !isSubmitting,
                        label = { Text(label) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            // Minuto pré-preenchido automaticamente pelo cronômetro sem drift
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Minuto da partida",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { minute = (minute - 1).coerceAtLeast(0) },
                        enabled = !isSubmitting && minute > 0,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = "Diminuir minuto")
                    }
                    Text(
                        text = "${minute}'",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.widthIn(min = 44.dp),
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = {
                            minute = (minute + 1).coerceAtMost(LiveClockCalculator.MAX_LIVE_MINUTE)
                        },
                        enabled = !isSubmitting && minute < LiveClockCalculator.MAX_LIVE_MINUTE,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Aumentar minuto")
                    }
                }
            }

            // Se for Gol Contra, escolhe Time Beneficiado + Time do Autor
            if (selectedType == GameEventType.OWN_GOAL && teams.size >= 2) {
                Text(
                    text = "Gol conta a favor de:",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    teams.forEach { team ->
                        FilterChip(
                            selected = beneficiaryTeamId == team.id,
                            onClick = {
                                beneficiaryTeamId = team.id
                                if (selectedTeamId == team.id) {
                                    selectedTeamId = teams.firstOrNull { it.id != team.id }?.id ?: team.id
                                }
                            },
                            enabled = !isSubmitting,
                            label = { Text(team.name.ifBlank { "Time" }) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Seletor do time do jogador
            Text(
                text = if (selectedType == GameEventType.OWN_GOAL) {
                    "Time do jogador que marcou contra:"
                } else {
                    "Time do jogador:"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val candidateTeams = if (selectedType == GameEventType.OWN_GOAL && teams.size >= 2) {
                    teams.filter { it.id != beneficiaryTeamId }
                } else {
                    teams
                }
                candidateTeams.forEach { team ->
                    FilterChip(
                        selected = selectedTeamId == team.id,
                        onClick = {
                            selectedTeamId = team.id
                            selectedPlayerId = null
                        },
                        enabled = !isSubmitting,
                        label = { Text(team.name.ifBlank { "Time" }) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            if (antiSelfFarmActive) {
                Text(
                    text = "Proteção antifraude: outro parça confirmado ou o organizador registra seus próprios gols, assistências e defesas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Lista de jogadores do time selecionado (chips >= 48dp)
            Text(
                text = when (selectedType) {
                    GameEventType.GOAL -> "Quem fez o gol?"
                    GameEventType.OWN_GOAL -> "Quem marcou contra?"
                    GameEventType.SAVE -> "Qual goleiro/jogador fez a defesa?"
                    GameEventType.YELLOW_CARD -> "Quem recebeu cartão amarelo?"
                    GameEventType.RED_CARD -> "Quem recebeu cartão vermelho?"
                    else -> "Selecione o jogador:"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (eligiblePlayers.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Nenhum jogador elegível neste time.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (isGameManager) {
                            OutlinedButton(
                                onClick = onOpenTeamFormation,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Editar Formação de Times")
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    eligiblePlayers.forEach { pid ->
                        val pName = playerNames[pid]?.takeIf { it.isNotBlank() } ?: "Jogador"
                        val isSelected = selectedPlayerId == pid
                        if (selectedType != GameEventType.GOAL) {
                            // 2-Tap instantâneo para Defesa, Gol Contra e Cartões!
                            FilledTonalButton(
                                onClick = {
                                    val resolvedBeneficiary = if (selectedType == GameEventType.OWN_GOAL) {
                                        beneficiaryTeamId.takeIf { it.isNotBlank() && it != selectedTeamId }
                                    } else {
                                        null
                                    }
                                    onSubmitEvent(
                                        selectedType,
                                        pid,
                                        pName,
                                        selectedTeamId,
                                        null,
                                        null,
                                        minute,
                                        resolvedBeneficiary
                                    )
                                },
                                enabled = !isSubmitting,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(pName, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedPlayerId = pid },
                                enabled = !isSubmitting,
                                label = {
                                    Text(
                                        text = pName,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // 2º Toque para GOL: "Sem assistência" ou 1-toque no companheiro que deu a assistência
            if (selectedType == GameEventType.GOAL && selectedPlayerId != null) {
                val scorerId = selectedPlayerId.orEmpty()
                val scorerName = playerNames[scorerId]?.takeIf { it.isNotBlank() } ?: "Jogador"
                val assistCandidates = remember(eligiblePlayers, scorerId) {
                    eligiblePlayers.filter { it != scorerId }
                }

                HorizontalDivider()

                Text(
                    text = "Assistência para $scorerName (toque para concluir):",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                Button(
                    onClick = {
                        onSubmitEvent(
                            GameEventType.GOAL,
                            scorerId,
                            scorerName,
                            selectedTeamId,
                            null,
                            null,
                            minute,
                            null
                        )
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Sem assistência — Confirmar Gol", fontWeight = FontWeight.Bold)
                }

                if (assistCandidates.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        assistCandidates.forEach { assistId ->
                            val assistName = playerNames[assistId]?.takeIf { it.isNotBlank() } ?: "Jogador"
                            FilledTonalButton(
                                onClick = {
                                    onSubmitEvent(
                                        GameEventType.GOAL,
                                        scorerId,
                                        scorerName,
                                        selectedTeamId,
                                        assistId,
                                        assistName,
                                        minute,
                                        null
                                    )
                                },
                                enabled = !isSubmitting,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("👟 $assistName")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveTimelineEventCard(
    event: GameEvent,
    teamName: String?,
    beneficiaryTeamName: String?,
    milestoneBadge: String?,
    reactions: Map<String, List<String>>,
    currentUserId: String?,
    canDelete: Boolean,
    isDeleting: Boolean,
    onDeleteClick: () -> Unit,
    onToggleReaction: (String) -> Unit
) {
    var showReactionPicker by remember { mutableStateOf(false) }
    val typeEnum = event.getEventTypeEnum()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${event.minute}'",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${eventTypeEmoji(typeEnum)} ${eventTypeLabel(typeEnum)} • ${event.playerName.ifBlank { "Jogador" }}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val details = buildList {
                            teamName?.takeIf { it.isNotBlank() }?.let { add(it) }
                            if (typeEnum == GameEventType.OWN_GOAL && !beneficiaryTeamName.isNullOrBlank()) {
                                add("Ponto para $beneficiaryTeamName")
                            }
                            event.assistedByName?.takeIf { it.isNotBlank() }?.let {
                                add("Assist.: $it")
                            }
                        }.joinToString(" • ")

                        if (details.isNotBlank()) {
                            Text(
                                text = details,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (canDelete) {
                    IconButton(
                        onClick = onDeleteClick,
                        enabled = !isDeleting,
                        modifier = Modifier.size(48.dp)
                    ) {
                        if (isDeleting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Excluir evento",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (!milestoneBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = milestoneBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Reações Ao Vivo
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LIVE_REACTION_EMOJIS.forEach { emoji ->
                    val users = reactions[emoji].orEmpty()
                    if (users.isNotEmpty()) {
                        val selectedByMe = !currentUserId.isNullOrBlank() && currentUserId in users
                        FilterChip(
                            selected = selectedByMe,
                            onClick = { onToggleReaction(emoji) },
                            enabled = !currentUserId.isNullOrBlank(),
                            label = { Text("$emoji ${users.size}") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                if (!currentUserId.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { showReactionPicker = !showReactionPicker },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Celebration,
                            contentDescription = "Reagir ao lance",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (showReactionPicker) "Fechar" else "Reagir")
                    }
                }
            }

            if (showReactionPicker && !currentUserId.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LIVE_REACTION_EMOJIS.forEach { emoji ->
                        val selectedByMe = currentUserId in reactions[emoji].orEmpty()
                        FilterChip(
                            selected = selectedByMe,
                            onClick = {
                                onToggleReaction(emoji)
                                showReactionPicker = false
                            },
                            label = { Text(emoji) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveStatisticsSection(
    stats: List<LivePlayerStats>,
    teams: List<Team>
) {
    val teamNameMap = remember(teams) { teams.associate { it.id to it.name } }
    val scorers = remember(stats) { stats.filter { it.goals > 0 }.sortedByDescending { it.goals } }
    val assisters = remember(stats) { stats.filter { it.assists > 0 }.sortedByDescending { it.assists } }
    val savers = remember(stats) { stats.filter { it.saves > 0 }.sortedByDescending { it.saves } }
    val ownGoalers = remember(stats) { stats.filter { it.ownGoals > 0 }.sortedByDescending { it.ownGoals } }
    val carded = remember(stats) {
        stats.filter { it.yellowCards > 0 || it.redCards > 0 }
            .sortedWith(compareByDescending<LivePlayerStats> { it.redCards }.thenByDescending { it.yellowCards })
    }

    if (scorers.isEmpty() && assisters.isEmpty() && savers.isEmpty() && ownGoalers.isEmpty() && carded.isEmpty()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "Sem estatísticas individuais ainda",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Artilharia, assistências, defesas, gols contra e cartões são atualizados em tempo real a cada lance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (scorers.isNotEmpty()) {
            LiveStatCategoryCard(
                title = "⚽ Artilharia",
                rows = scorers.map { st ->
                    val badge = when {
                        st.goals >= 3 -> " • 🔥 Hat-trick"
                        st.goals == 2 -> " • ⚡ Dobradinha"
                        else -> ""
                    }
                    Triple(
                        st.playerName.ifBlank { "Jogador" },
                        "${teamNameMap[st.teamId].orEmpty()}$badge".trim(' ', '•'),
                        "${st.goals} ${if (st.goals == 1) "gol" else "gols"}"
                    )
                }
            )
        }

        if (assisters.isNotEmpty()) {
            LiveStatCategoryCard(
                title = "👟 Assistências",
                rows = assisters.map { st ->
                    Triple(
                        st.playerName.ifBlank { "Jogador" },
                        teamNameMap[st.teamId].orEmpty(),
                        "${st.assists} ${if (st.assists == 1) "assist." else "assists."}"
                    )
                }
            )
        }

        if (savers.isNotEmpty()) {
            LiveStatCategoryCard(
                title = "🧤 Defesas",
                rows = savers.map { st ->
                    val badge = if (st.saves >= 3) " • 🛡️ Paredão" else ""
                    Triple(
                        st.playerName.ifBlank { "Jogador" },
                        "${teamNameMap[st.teamId].orEmpty()}$badge".trim(' ', '•'),
                        "${st.saves} ${if (st.saves == 1) "defesa" else "defesas"}"
                    )
                }
            )
        }

        if (ownGoalers.isNotEmpty()) {
            LiveStatCategoryCard(
                title = "🥅 Gols Contra",
                rows = ownGoalers.map { st ->
                    Triple(
                        st.playerName.ifBlank { "Jogador" },
                        teamNameMap[st.teamId].orEmpty(),
                        "${st.ownGoals}"
                    )
                }
            )
        }

        if (carded.isNotEmpty()) {
            LiveStatCategoryCard(
                title = "🟨🟥 Cartões",
                rows = carded.map { st ->
                    val cardsSummary = buildList {
                        if (st.yellowCards > 0) add("🟨 ${st.yellowCards}")
                        if (st.redCards > 0) add("🟥 ${st.redCards}")
                    }.joinToString("  ")
                    Triple(
                        st.playerName.ifBlank { "Jogador" },
                        teamNameMap[st.teamId].orEmpty(),
                        cardsSummary
                    )
                }
            )
        }
    }
}

@Composable
private fun LiveStatCategoryCard(
    title: String,
    rows: List<Triple<String, String, String>>
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            rows.forEachIndexed { idx, (name, subtitle, valueText) ->
                if (idx > 0) {
                    HorizontalDivider()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

private fun computeEventMilestones(events: List<GameEvent>): Map<String, String> {
    if (events.isEmpty()) return emptyMap()
    val chronological = events.sortedWith(
        compareBy<GameEvent> { it.createdAt ?: Long.MAX_VALUE }.thenBy { it.minute }
    )
    val goalCounts = mutableMapOf<String, Int>()
    val saveCounts = mutableMapOf<String, Int>()
    val badges = mutableMapOf<String, String>()

    for (ev in chronological) {
        if (ev.id.isBlank() || ev.playerId.isBlank()) continue
        when (ev.getEventTypeEnum()) {
            GameEventType.GOAL -> {
                val next = (goalCounts[ev.playerId] ?: 0) + 1
                goalCounts[ev.playerId] = next
                when {
                    next == 2 -> badges[ev.id] = "⚡ Dobradinha (2º gol)"
                    next == 3 -> badges[ev.id] = "🔥 Hat-trick! (3º gol)"
                    next > 3 -> badges[ev.id] = "👑 Poker / ${next}º gol!"
                }
            }
            GameEventType.SAVE -> {
                val next = (saveCounts[ev.playerId] ?: 0) + 1
                saveCounts[ev.playerId] = next
                if (next >= 3) {
                    badges[ev.id] = "🛡️ Paredão (${next}ª defesa)"
                }
            }
            else -> Unit
        }
    }
    return badges
}

private fun aggregateStatsFromEvents(
    events: List<GameEvent>,
    teams: List<Team>,
    playerNames: Map<String, String>
): List<LivePlayerStats> {
    if (events.isEmpty()) return emptyList()
    data class MutableStats(
        val playerId: String,
        var playerName: String,
        var teamId: String,
        var goals: Int = 0,
        var assists: Int = 0,
        var saves: Int = 0,
        var ownGoals: Int = 0,
        var yellowCards: Int = 0,
        var redCards: Int = 0
    )

    val byPlayer = mutableMapOf<String, MutableStats>()
    fun getOrCreate(pid: String, fallbackName: String, fallbackTeamId: String): MutableStats {
        return byPlayer.getOrPut(pid) {
            val resolvedTeam = fallbackTeamId.ifBlank {
                teams.firstOrNull { pid in it.playerIds }?.id.orEmpty()
            }
            val resolvedName = fallbackName.ifBlank { playerNames[pid] ?: "Jogador" }
            MutableStats(playerId = pid, playerName = resolvedName, teamId = resolvedTeam)
        }
    }

    events.forEach { ev ->
        if (ev.playerId.isNotBlank()) {
            val st = getOrCreate(ev.playerId, ev.playerName, ev.teamId)
            when (ev.getEventTypeEnum()) {
                GameEventType.GOAL -> st.goals += 1
                GameEventType.OWN_GOAL -> st.ownGoals += 1
                GameEventType.SAVE -> st.saves += 1
                GameEventType.YELLOW_CARD -> st.yellowCards += 1
                GameEventType.RED_CARD -> st.redCards += 1
                else -> Unit
            }
        }
        val assistId = ev.assistedById?.takeIf { it.isNotBlank() }
        if (assistId != null && ev.getEventTypeEnum() == GameEventType.GOAL) {
            val ast = getOrCreate(assistId, ev.assistedByName.orEmpty(), ev.teamId)
            ast.assists += 1
        }
    }

    return byPlayer.values.map { st ->
        LivePlayerStats(
            id = st.playerId,
            playerId = st.playerId,
            playerName = st.playerName,
            teamId = st.teamId,
            goals = st.goals,
            assists = st.assists,
            saves = st.saves,
            ownGoals = st.ownGoals,
            yellowCards = st.yellowCards,
            redCards = st.redCards
        )
    }
}

private fun eventTypeLabel(type: GameEventType): String = when (type) {
    GameEventType.GOAL -> "Gol"
    GameEventType.OWN_GOAL -> "Gol Contra"
    GameEventType.ASSIST -> "Assistência"
    GameEventType.SAVE -> "Defesa"
    GameEventType.YELLOW_CARD -> "Cartão Amarelo"
    GameEventType.RED_CARD -> "Cartão Vermelho"
    GameEventType.SUBSTITUTION -> "Substituição"
    GameEventType.PERIOD_START -> "Início de Período"
    GameEventType.PERIOD_END -> "Fim de Período"
    GameEventType.GAME_END -> "Fim de Jogo"
}

private fun eventTypeEmoji(type: GameEventType): String = when (type) {
    GameEventType.GOAL -> "⚽"
    GameEventType.OWN_GOAL -> "🥅"
    GameEventType.ASSIST -> "👟"
    GameEventType.SAVE -> "🧤"
    GameEventType.YELLOW_CARD -> "🟨"
    GameEventType.RED_CARD -> "🟥"
    else -> "⏱️"
}

private fun defaultTeamAccent(index: Int): Color = when (index % 4) {
    0 -> TeamVestPalette.Blue
    1 -> TeamVestPalette.Red
    2 -> TeamVestPalette.Green
    else -> TeamVestPalette.Yellow
}
