package com.futebadosparcas.ui.livegame

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.domain.model.*
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.ShimmerBox
import com.futebadosparcas.ui.components.design.AppTopBar
import com.futebadosparcas.ui.util.rememberAppHapticFeedback
import com.futebadosparcas.ui.util.resolveMatchDurationSeconds
import com.futebadosparcas.ui.util.shouldTriggerTimeUpWhistle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * LiveGameScreen - Tela principal de jogo ao vivo padrão 2027 em Jetpack Compose.
 *
 * Recursos:
 * - Cronômetro sem drift ancorado em [SystemClock.elapsedRealtime] + [LiveClockCalculator]
 * - Controles rápidos de relógio para gestores (Pausar/Retomar, Período, Acréscimos, Nova Rodada)
 * - Marcação Quick-Tap (2 toques) com chips clicáveis (>= 48dp), auto-minuto, Gol Contra,
 *   filtro anti-auto-farm e Undo 1-toque via Snackbar
 * - Modo Mesário (`Keep Screen On`) com restauração em `onDispose` e badge de sincronização ao vivo
 * - Confirmação de encerramento com alerta especial se a partida tiver `< 10 min`
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LiveGameScreen(
    viewModel: LiveGameViewModel,
    statsViewModel: LiveStatsViewModel,
    eventsViewModel: LiveEventsViewModel,
    gameId: String,
    onNavigateBack: () -> Unit,
    onNavigateToVote: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val serverOffsetMs by viewModel.serverOffsetMs.collectAsStateWithLifecycle()
    val isClockBusy by viewModel.isClockBusy.collectAsStateWithLifecycle()
    val isSubmittingEvent by viewModel.isSubmittingEvent.collectAsStateWithLifecycle()

    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val appHaptics = rememberAppHapticFeedback()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAddEventSheet by remember { mutableStateOf(false) }
    var showFinishConfirmDialog by remember { mutableStateOf(false) }
    var keepScreenOn by rememberSaveable { mutableStateOf(false) }

    // Modo Mesário: mantém a tela acesa apenas enquanto habilitado e restaura false no onDispose
    val currentView = LocalView.current
    DisposableEffect(currentView, keepScreenOn) {
        currentView.keepScreenOn = keepScreenOn
        onDispose {
            currentView.keepScreenOn = false
        }
    }

    val undoLabel = stringResource(R.string.live_game_undo_action)

    // Coleta eventos de snackbar com suporte a ação "DESFAZER" em 1 toque
    LaunchedEffect(viewModel, snackbarHostState, undoLabel) {
        collectLiveGameSnackbarEvents(
            events = viewModel.snackbarEvents,
            snackbarHostState = snackbarHostState,
            undoLabel = undoLabel,
            onUndo = { eventId -> viewModel.undoGameEvent(eventId) }
        )
    }

    LaunchedEffect(Unit) {
        viewModel.navigationEvent.collect { event ->
            when (event) {
                is LiveGameNavigationEvent.NavigateToVote -> onNavigateToVote()
            }
        }
    }

    LaunchedEffect(viewModel, appHaptics) {
        viewModel.hapticEvents.collect { hapticEvent ->
            appHaptics.perform(hapticEvent)
        }
    }

    LaunchedEffect(gameId) {
        viewModel.loadGame(gameId)
        statsViewModel.observeStats(gameId)
        eventsViewModel.observeEvents(gameId)
    }

    val isSyncing = isClockBusy || isSubmittingEvent

    Scaffold(
        topBar = {
            LiveGameTopBar(
                uiState = uiState,
                keepScreenOn = keepScreenOn,
                isSyncing = isSyncing,
                onToggleKeepScreenOn = { keepScreenOn = !keepScreenOn },
                onNavigateBack = onNavigateBack
            )
        },
        floatingActionButton = {
            // Oculta o FAB para espectadores que não são gestores nem jogadores confirmados
            AnimatedVisibility(
                visible = (uiState as? LiveGameUiState.Success)?.let { state ->
                    state.canAddEvents && state.game.getStatusEnum() == GameStatus.LIVE
                } == true,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                LiveGameFAB(
                    pagerState = pagerState,
                    isSubmitting = isSubmittingEvent,
                    onClick = { showAddEventSheet = true }
                )
            }
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    actionColor = MaterialTheme.colorScheme.inversePrimary
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
        ) {
            when (val state = uiState) {
                is LiveGameUiState.Loading -> {
                    LoadingContent()
                }
                is LiveGameUiState.Success -> {
                    Column(
                        modifier = Modifier.fillMaxSize().adaptiveContentWidth()
                    ) {
                        LiveGameHeader(
                            state = state,
                            serverOffsetMs = serverOffsetMs,
                            isClockBusy = isClockBusy,
                            onTimeUpWhistle = { appHaptics.whistleTimeUp() },
                            onTogglePause = { viewModel.togglePauseClock() },
                            onSelectPeriod = {
                                appHaptics.tick()
                                viewModel.setPeriod(it)
                            },
                            onAddStoppage = {
                                appHaptics.tick()
                                viewModel.addStoppageMinutes(it)
                            },
                            onResetRound = { viewModel.resetRound() },
                            onRequestFinishGame = { showFinishConfirmDialog = true }
                        )

                        LiveGameTabs(
                            pagerState = pagerState,
                            statsViewModel = statsViewModel,
                            eventsViewModel = eventsViewModel,
                            gameId = gameId,
                            state = state,
                            onEventFeedback = { msg ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            onTabSelected = { tabIndex ->
                                scope.launch {
                                    pagerState.animateScrollToPage(tabIndex)
                                }
                            }
                        )
                    }

                    if (showAddEventSheet) {
                        val initialAutoMinute = remember(state.score, serverOffsetMs) {
                            LiveClockCalculator.currentMinute(
                                score = state.score,
                                nowEpochMs = System.currentTimeMillis(),
                                serverOffsetMs = serverOffsetMs
                            )
                        }
                        AddEventBottomSheet(
                            sheetState = sheetState,
                            teamScores = state.teamScores,
                            initialMinute = initialAutoMinute,
                            isManager = state.isManager,
                            currentUserId = state.currentUserId,
                            isSubmitting = isSubmittingEvent,
                            onDismiss = { showAddEventSheet = false },
                            onEventAdded = { eventType, playerId, playerName, teamId, assistId, assistName, beneficiaryTeamId, minute ->
                                when (eventType) {
                                    GameEventType.GOAL -> viewModel.addGoal(
                                        playerId = playerId,
                                        playerName = playerName,
                                        teamId = teamId,
                                        assistedById = assistId,
                                        assistedByName = assistName,
                                        minute = minute
                                    )
                                    GameEventType.OWN_GOAL -> viewModel.addOwnGoal(
                                        playerId = playerId,
                                        playerName = playerName,
                                        teamId = teamId,
                                        beneficiaryTeamId = beneficiaryTeamId,
                                        minute = minute
                                    )
                                    GameEventType.SAVE -> viewModel.addSave(
                                        playerId = playerId,
                                        playerName = playerName,
                                        teamId = teamId,
                                        minute = minute
                                    )
                                    GameEventType.YELLOW_CARD -> viewModel.addYellowCard(
                                        playerId = playerId,
                                        playerName = playerName,
                                        teamId = teamId,
                                        minute = minute
                                    )
                                    GameEventType.RED_CARD -> viewModel.addRedCard(
                                        playerId = playerId,
                                        playerName = playerName,
                                        teamId = teamId,
                                        minute = minute
                                    )
                                    else -> Unit
                                }
                                showAddEventSheet = false
                            }
                        )
                    }

                    if (showFinishConfirmDialog) {
                        LiveFinishConfirmDialog(
                            state = state,
                            serverOffsetMs = serverOffsetMs,
                            onDismiss = { showFinishConfirmDialog = false },
                            onConfirm = {
                                showFinishConfirmDialog = false
                                viewModel.finishGame()
                            }
                        )
                    }
                }
                is LiveGameUiState.Error -> {
                    ErrorContent(
                        message = state.message,
                        onRetry = { viewModel.loadGame(gameId) }
                    )
                }
            }
        }
    }
}

internal suspend fun collectLiveGameUserMessages(
    userMessages: Flow<String>,
    snackbarHostState: SnackbarHostState
) {
    userMessages.collect { message ->
        if (message.isNotBlank()) {
            snackbarHostState.showSnackbar(message)
        }
    }
}

internal suspend fun collectLiveGameSnackbarEvents(
    events: Flow<LiveGameSnackbarEvent>,
    snackbarHostState: SnackbarHostState,
    undoLabel: String,
    onUndo: (String) -> Unit
) {
    events.collect { evt ->
        if (evt.message.isNotBlank()) {
            val undoId = evt.undoEventId
            if (!undoId.isNullOrBlank()) {
                val res = snackbarHostState.showSnackbar(
                    message = evt.message,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short
                )
                if (res == SnackbarResult.ActionPerformed) {
                    onUndo(undoId)
                }
            } else {
                snackbarHostState.showSnackbar(evt.message)
            }
        }
    }
}

/**
 * TopBar com status de sincronização ao vivo e toggle de Modo Mesário (manter tela acesa).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveGameTopBar(
    uiState: LiveGameUiState,
    keepScreenOn: Boolean,
    isSyncing: Boolean,
    onToggleKeepScreenOn: () -> Unit,
    onNavigateBack: () -> Unit
) {
    TopAppBar(
        title = {
            if (uiState is LiveGameUiState.Success) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.live_game_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                        LiveSyncStatusBadge(
                            isLive = uiState.game.getStatusEnum() == GameStatus.LIVE,
                            isSyncing = isSyncing
                        )
                    }
                    Text(
                        text = "${uiState.game.locationName} - ${uiState.game.fieldName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.live_game_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
            }
        },
        navigationIcon = {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }
        },
        actions = {
            FilterChip(
                selected = keepScreenOn,
                onClick = onToggleKeepScreenOn,
                label = {
                    Text(
                        text = stringResource(R.string.live_game_scorer_mode_short),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (keepScreenOn) Icons.Default.LightMode else Icons.Default.BrightnessLow,
                        contentDescription = stringResource(R.string.live_game_scorer_mode_cd),
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier
                    .padding(end = 8.dp)
                    .heightIn(min = 48.dp)
            )
        },
        colors = AppTopBar.surfaceColors()
    )
}

@Composable
private fun LiveSyncStatusBadge(
    isLive: Boolean,
    isSyncing: Boolean
) {
    val containerColor = when {
        isSyncing -> MaterialTheme.colorScheme.tertiaryContainer
        isLive -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        isSyncing -> MaterialTheme.colorScheme.onTertiaryContainer
        isLive -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val text = when {
        isSyncing -> stringResource(R.string.live_game_syncing_badge)
        isLive -> stringResource(R.string.live_game_synced_badge)
        else -> stringResource(R.string.live_game_end_label)
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(contentColor, CircleShape)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

/**
 * Cronômetro isolado e sem drift — usa [LiveClockCalculator] ancorado em [SystemClock.elapsedRealtime],
 * impossibilitando tempos negativos (`00:-5`) ou saltos caso o relógio de parede mude.
 */
@Composable
private fun IsolatedGameTimer(
    score: LiveScore,
    serverOffsetMs: Long,
    isFinished: Boolean,
    targetDurationSeconds: Long? = null,
    onTimeUpWhistle: () -> Unit = {}
) {
    val anchorWallMs = remember(score, serverOffsetMs) { System.currentTimeMillis() }
    val anchorMonotonicMs = remember(score, serverOffsetMs) { SystemClock.elapsedRealtime() }

    var elapsedSeconds by remember(score, serverOffsetMs) {
        mutableLongStateOf(
            LiveClockCalculator.elapsedSeconds(
                score = score,
                nowEpochMs = anchorWallMs,
                serverOffsetMs = serverOffsetMs
            )
        )
    }

    val isPaused = score.clockStatus.trim().equals(LiveClockStatus.PAUSED, ignoreCase = true)
    var lastElapsedSeconds by rememberSaveable(score.period, score.roundNumber) {
        mutableStateOf<Long?>(null)
    }
    var whistleFired by rememberSaveable(score.period, score.roundNumber, targetDurationSeconds) {
        mutableStateOf(false)
    }

    LaunchedEffect(elapsedSeconds, targetDurationSeconds, isFinished, isPaused) {
        val current = elapsedSeconds
        if (!whistleFired && shouldTriggerTimeUpWhistle(
                previousSeconds = lastElapsedSeconds,
                currentSeconds = current,
                targetDurationSeconds = targetDurationSeconds,
                isLive = !isFinished,
                isPaused = isPaused
            )
        ) {
            whistleFired = true
            onTimeUpWhistle()
        }
        lastElapsedSeconds = current
    }

    LaunchedEffect(score, serverOffsetMs, isFinished, isPaused) {
        if (!isFinished && !isPaused) {
            while (true) {
                val monotonicDelta = (SystemClock.elapsedRealtime() - anchorMonotonicMs).coerceAtLeast(0L)
                val monotonicNowEpochMs = anchorWallMs + monotonicDelta
                elapsedSeconds = LiveClockCalculator.elapsedSeconds(
                    score = score,
                    nowEpochMs = monotonicNowEpochMs,
                    serverOffsetMs = serverOffsetMs
                )
                delay(500L)
            }
        } else {
            val monotonicDelta = (SystemClock.elapsedRealtime() - anchorMonotonicMs).coerceAtLeast(0L)
            elapsedSeconds = LiveClockCalculator.elapsedSeconds(
                score = score,
                nowEpochMs = anchorWallMs + monotonicDelta,
                serverOffsetMs = serverOffsetMs
            )
        }
    }

    val clockLabel = if (isFinished) {
        stringResource(R.string.live_game_end_label)
    } else {
        LiveClockCalculator.formatClock(elapsedSeconds, score.stoppageMinutes)
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
            ) {
                Text(
                    text = LiveClockCalculator.formatPeriod(score.period),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (score.roundNumber > 1) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.live_game_round_badge, score.roundNumber),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (isPaused && !isFinished) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.live_game_clock_paused_badge),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = clockLabel,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/**
 * Header com placar, cronômetro sem drift, controles rápidos para gestores e botão de finalizar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveGameHeader(
    state: LiveGameUiState.Success,
    serverOffsetMs: Long,
    isClockBusy: Boolean,
    onTimeUpWhistle: () -> Unit,
    onTogglePause: () -> Unit,
    onSelectPeriod: (String) -> Unit,
    onAddStoppage: (Int) -> Unit,
    onResetRound: () -> Unit,
    onRequestFinishGame: () -> Unit
) {
    val isFinished = state.game.getStatusEnum() == GameStatus.FINISHED
    val isPaused = state.score.clockStatus.trim().equals(LiveClockStatus.PAUSED, ignoreCase = true)
    var showClockControls by rememberSaveable { mutableStateOf(false) }
    val targetDurationSeconds = remember(state.game.time, state.game.endTime, state.score.stoppageMinutes) {
        resolveMatchDurationSeconds(state.game.time, state.game.endTime)
            ?.plus(state.score.stoppageMinutes.coerceAtLeast(0) * 60L)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            IsolatedGameTimer(
                score = state.score,
                serverOffsetMs = serverOffsetMs,
                isFinished = isFinished,
                targetDurationSeconds = targetDurationSeconds,
                onTimeUpWhistle = onTimeUpWhistle
            )

            Spacer(modifier = Modifier.height(10.dp))

            TeamScoreBoard(teamScores = state.teamScores)

            if (state.isManager && !isFinished) {
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onTogglePause,
                        enabled = !isClockBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isPaused) R.string.live_game_resume else R.string.live_game_pause
                            )
                        )
                    }

                    OutlinedButton(
                        onClick = { showClockControls = !showClockControls },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.live_game_clock_controls_toggle))
                    }
                }

                AnimatedVisibility(visible = showClockControls) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Seleção de Período: 1ºT / Int / 2ºT / Prorr.
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val periods = listOf(
                                LiveGamePeriod.FIRST_HALF to stringResource(R.string.live_game_first_half_abbr),
                                LiveGamePeriod.HALFTIME to stringResource(R.string.live_game_period_halftime_abbr),
                                LiveGamePeriod.SECOND_HALF to stringResource(R.string.live_game_second_half_abbr),
                                LiveGamePeriod.EXTRA to stringResource(R.string.live_game_period_extra_abbr)
                            )
                            periods.forEach { (periodKey, label) ->
                                FilterChip(
                                    selected = state.score.period.equals(periodKey, ignoreCase = true),
                                    onClick = { onSelectPeriod(periodKey) },
                                    enabled = !isClockBusy,
                                    label = { Text(label) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }

                        // Acréscimos (+1' / +2' / +3' / Zerar) e Nova Rodada (3-4 times)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(1, 2, 3).forEach { addMin ->
                                AssistChip(
                                    onClick = { onAddStoppage(addMin) },
                                    enabled = !isClockBusy,
                                    label = { Text("+${addMin}'") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                            if (state.score.stoppageMinutes > 0) {
                                AssistChip(
                                    onClick = { onAddStoppage(0) },
                                    enabled = !isClockBusy,
                                    label = { Text("0'") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                            if (state.teamScores.size >= 3) {
                                AssistChip(
                                    onClick = onResetRound,
                                    enabled = !isClockBusy,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.live_game_new_round)) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onRequestFinishGame,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.live_game_finish),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.live_game_finish))
                }
            }
        }
    }
}

/**
 * Diálogo de confirmação ao encerrar jogo ao vivo, com alerta especial se `< 10 min`.
 */
@Composable
private fun LiveFinishConfirmDialog(
    state: LiveGameUiState.Success,
    serverOffsetMs: Long,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val elapsedSeconds = remember(state.score, serverOffsetMs) {
        LiveClockCalculator.elapsedSeconds(
            score = state.score,
            nowEpochMs = System.currentTimeMillis(),
            serverOffsetMs = serverOffsetMs
        )
    }
    val isShortMatch = elapsedSeconds < 600L

    val scoreSummary = remember(state.teamScores) {
        state.teamScores.mapIndexed { idx, ts ->
            val name = ts.team.name.ifBlank { "Time ${idx + 1}" }
            "$name ${ts.score}"
        }.joinToString(" × ")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (isShortMatch) Icons.Default.Warning else Icons.Default.SportsScore,
                contentDescription = null,
                tint = if (isShortMatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(stringResource(R.string.live_game_finish)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.live_game_official_score_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = scoreSummary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.live_game_finish_official_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isShortMatch) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(
                                    R.string.live_game_short_match_warning,
                                    LiveClockCalculator.formatMmSs(elapsedSeconds)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeamScoreBoard(
    teamScores: List<TeamScore>,
    modifier: Modifier = Modifier
) {
    val teamCount = teamScores.size
    if (teamCount <= 2) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            teamScores.getOrNull(0)?.let { TeamScoreCard(it, index = 0, modifier = Modifier.weight(1f)) }

            Text(
                text = stringResource(R.string.live_game_vs),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            teamScores.getOrNull(1)?.let { TeamScoreCard(it, index = 1, modifier = Modifier.weight(1f)) }
        }
    } else {
        FlowRow(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            teamScores.forEachIndexed { index, teamScore ->
                TeamScoreCard(
                    teamScore = teamScore,
                    index = index,
                    modifier = Modifier.widthIn(min = 84.dp, max = 120.dp)
                )
            }
        }
    }
}

@Composable
private fun teamAccentColor(index: Int): Color = when (index % 4) {
    0 -> MaterialTheme.colorScheme.primary
    1 -> MaterialTheme.colorScheme.secondary
    2 -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.error
}

@Composable
private fun TeamScoreCard(
    teamScore: TeamScore,
    index: Int,
    modifier: Modifier = Modifier
) {
    val accent = teamAccentColor(index)
    val displayName = teamScore.team.name.ifEmpty {
        stringResource(R.string.live_game_team_default_n, index + 1)
    }
    val goalsLabel = pluralStringResource(
        R.plurals.live_game_goals_count, teamScore.score, teamScore.score
    )
    Column(
        modifier = modifier
            .padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "$displayName, $goalsLabel"
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = displayName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(4.dp))

        Surface(
            shape = CircleShape,
            color = accent.copy(alpha = 0.2f),
            modifier = Modifier.size(64.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = teamScore.score.toString(),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun LiveGameTabs(
    pagerState: androidx.compose.foundation.pager.PagerState,
    statsViewModel: LiveStatsViewModel,
    eventsViewModel: LiveEventsViewModel,
    gameId: String,
    state: LiveGameUiState.Success,
    onEventFeedback: (String) -> Unit,
    onTabSelected: (Int) -> Unit
) {
    val tabTitles = listOf(stringResource(R.string.live_game_statistics), stringResource(R.string.live_game_events))
    val tabIcons = listOf(Icons.Default.BarChart, Icons.AutoMirrored.Filled.EventNote)
    val teamNamesById = remember(state.teamScores) {
        state.teamScores.mapIndexed { idx, ts ->
            ts.team.id to ts.team.name.ifBlank { "Time ${idx + 1}" }
        }.toMap()
    }
    val isLive = state.game.getStatusEnum() == GameStatus.LIVE

    Column(modifier = Modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = pagerState.currentPage,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            indicator = {
                TabRowDefaults.PrimaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(pagerState.currentPage, matchContentSize = true),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        ) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = { onTabSelected(index) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    text = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = tabIcons[index],
                                contentDescription = title,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (pagerState.currentPage == index)
                                    FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> LiveStatsScreen(
                    viewModel = statsViewModel,
                    gameId = gameId
                )
                1 -> LiveEventsScreen(
                    viewModel = eventsViewModel,
                    gameId = gameId,
                    currentUserId = state.currentUserId,
                    isManager = state.isManager,
                    isLive = isLive,
                    teamNamesById = teamNamesById,
                    onActionMessage = onEventFeedback
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveGameFAB(
    pagerState: androidx.compose.foundation.pager.PagerState,
    isSubmitting: Boolean,
    onClick: () -> Unit
) {
    val expanded by remember {
        derivedStateOf { pagerState.currentPage == 1 }
    }
    val appHaptics = rememberAppHapticFeedback()

    ExtendedFloatingActionButton(
        onClick = {
            if (!isSubmitting) {
                appHaptics.dragStart()
                onClick()
            }
        },
        expanded = expanded,
        icon = {
            if (isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.live_game_add_event)
                )
            }
        },
        text = {
            Text(text = stringResource(R.string.live_game_add_event))
        },
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
}

/**
 * Bottom Sheet Quick-Tap (2 toques) com chips clicáveis (>= 48dp), auto-minuto,
 * Gol Contra (2 a 4 times) e filtro anti-auto-farm para atletas não-gestores.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddEventBottomSheet(
    sheetState: SheetState,
    teamScores: List<TeamScore>,
    initialMinute: Int,
    isManager: Boolean,
    currentUserId: String?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onEventAdded: (
        eventType: GameEventType,
        playerId: String,
        playerName: String,
        teamId: String,
        assistId: String?,
        assistName: String?,
        beneficiaryTeamId: String?,
        minute: Int
    ) -> Unit
) {
    val appHaptics = rememberAppHapticFeedback()
    var selectedEventType by remember { mutableStateOf(GameEventType.GOAL) }
    var selectedTeamScore by remember { mutableStateOf(teamScores.firstOrNull()) }
    var selectedPlayer by remember { mutableStateOf<GameConfirmation?>(null) }
    var selectedAssist by remember { mutableStateOf<GameConfirmation?>(null) }
    var selectedBeneficiaryTeamId by remember {
        mutableStateOf(
            teamScores.getOrNull(1)?.team?.id
        )
    }
    var minute by remember(initialMinute) { mutableStateOf(initialMinute.toString()) }

    val restrictSelfReport = !isManager &&
        !currentUserId.isNullOrBlank() &&
        selectedEventType in setOf(GameEventType.GOAL, GameEventType.SAVE)

    val currentPlayers = remember(selectedTeamScore, restrictSelfReport, currentUserId) {
        val raw = selectedTeamScore?.players.orEmpty()
        if (restrictSelfReport) {
            raw.filter { it.userId != currentUserId }
        } else {
            raw
        }
    }

    val wasSelfFilteredOut = remember(selectedTeamScore, restrictSelfReport, currentUserId) {
        restrictSelfReport && selectedTeamScore?.players.orEmpty().any { it.userId == currentUserId }
    }

    // Reseta seleções dependentes quando time ou tipo mudam e deixam de ser válidos
    LaunchedEffect(selectedTeamScore, selectedEventType) {
        if (selectedPlayer != null && currentPlayers.none { it.userId == selectedPlayer?.userId }) {
            selectedPlayer = null
        }
        if (selectedEventType != GameEventType.GOAL) {
            selectedAssist = null
        } else if (selectedAssist != null &&
            (selectedAssist?.userId == selectedPlayer?.userId ||
                (!isManager && selectedAssist?.userId == currentUserId) ||
                selectedTeamScore?.players.orEmpty().none { it.userId == selectedAssist?.userId })
        ) {
            selectedAssist = null
        }

        if (selectedEventType == GameEventType.OWN_GOAL) {
            val opposingTeams = teamScores.filter { it.team.id != selectedTeamScore?.team?.id }
            if (selectedBeneficiaryTeamId == null ||
                selectedBeneficiaryTeamId == selectedTeamScore?.team?.id ||
                opposingTeams.none { it.team.id == selectedBeneficiaryTeamId }
            ) {
                selectedBeneficiaryTeamId = opposingTeams.firstOrNull()?.team?.id
            }
        }
    }

    val isBeneficiaryValid = selectedEventType != GameEventType.OWN_GOAL ||
        (!selectedBeneficiaryTeamId.isNullOrBlank() && selectedBeneficiaryTeamId != selectedTeamScore?.team?.id)

    val canConfirm = !isSubmitting &&
        selectedTeamScore != null &&
        selectedPlayer != null &&
        isBeneficiaryValid

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.live_game_add_event_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // Campo compacto de minuto auto-preenchido pelo relógio ao vivo
                OutlinedTextField(
                    value = minute,
                    onValueChange = { minute = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text(stringResource(R.string.live_game_minute)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(96.dp)
                )
            }

            HorizontalDivider()

            // Tipo de Evento (chips grandes >= 48dp)
            Text(
                text = stringResource(R.string.live_game_event_type),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EventTypeChip(
                    label = stringResource(R.string.live_game_goal),
                    icon = "⚽",
                    selected = selectedEventType == GameEventType.GOAL,
                    onClick = {
                        appHaptics.tick()
                        selectedEventType = GameEventType.GOAL
                    },
                    modifier = Modifier.weight(1f)
                )
                EventTypeChip(
                    label = stringResource(R.string.live_game_save),
                    icon = "🧤",
                    selected = selectedEventType == GameEventType.SAVE,
                    onClick = {
                        appHaptics.tick()
                        selectedEventType = GameEventType.SAVE
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EventTypeChip(
                    label = stringResource(R.string.live_game_own_goal),
                    icon = "🥅",
                    selected = selectedEventType == GameEventType.OWN_GOAL,
                    onClick = {
                        appHaptics.tick()
                        selectedEventType = GameEventType.OWN_GOAL
                    },
                    modifier = Modifier.weight(1f)
                )
                EventTypeChip(
                    label = stringResource(R.string.live_game_yellow_card),
                    icon = "🟨",
                    selected = selectedEventType == GameEventType.YELLOW_CARD,
                    onClick = {
                        appHaptics.tick()
                        selectedEventType = GameEventType.YELLOW_CARD
                    },
                    modifier = Modifier.weight(1f)
                )
                EventTypeChip(
                    label = stringResource(R.string.live_game_red_card),
                    icon = "🟥",
                    selected = selectedEventType == GameEventType.RED_CARD,
                    onClick = {
                        appHaptics.tick()
                        selectedEventType = GameEventType.RED_CARD
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider()

            // Passo 1 Quick-Tap: Seleção de Time (chips >= 48dp)
            Text(
                text = stringResource(R.string.live_game_select_team),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                teamScores.forEachIndexed { index, teamScore ->
                    val team = teamScore.team
                    val label = team.name.ifEmpty {
                        stringResource(R.string.live_game_team_default_n, index + 1)
                    }
                    FilterChip(
                        selected = selectedTeamScore?.team?.id == team.id,
                        onClick = { selectedTeamScore = teamScore },
                        label = { Text(label) },
                        modifier = Modifier
                            .widthIn(min = 96.dp)
                            .heightIn(min = 48.dp)
                    )
                }
            }

            // Seleção do time beneficiado em Gol Contra (automático em 2 times, chips em 3-4 times)
            if (selectedEventType == GameEventType.OWN_GOAL) {
                val opposingTeams = remember(teamScores, selectedTeamScore) {
                    teamScores.filter { it.team.id != selectedTeamScore?.team?.id }
                }
                if (teamScores.size >= 3) {
                    Text(
                        text = stringResource(R.string.live_game_select_beneficiary_team),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        opposingTeams.forEach { opp ->
                            val oppIndex = teamScores.indexOfFirst { it.team.id == opp.team.id }
                            val label = opp.team.name.ifEmpty {
                                stringResource(R.string.live_game_team_default_n, oppIndex + 1)
                            }
                            FilterChip(
                                selected = selectedBeneficiaryTeamId == opp.team.id,
                                onClick = { selectedBeneficiaryTeamId = opp.team.id },
                                label = { Text(label) },
                                modifier = Modifier
                                    .widthIn(min = 96.dp)
                                    .heightIn(min = 48.dp)
                            )
                        }
                    }
                } else {
                    val autoOpp = opposingTeams.firstOrNull()
                    if (autoOpp != null) {
                        val oppIndex = teamScores.indexOfFirst { it.team.id == autoOpp.team.id }
                        val oppName = autoOpp.team.name.ifEmpty {
                            stringResource(R.string.live_game_team_default_n, oppIndex + 1)
                        }
                        Text(
                            text = stringResource(R.string.live_game_own_goal_for_team, oppName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            HorizontalDivider()

            // Passo 2 Quick-Tap: Seleção de Jogador em chips/cards clicáveis >= 48dp
            Text(
                text = stringResource(R.string.live_game_player_label),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (wasSelfFilteredOut) {
                Text(
                    text = stringResource(R.string.live_game_self_report_filtered_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (currentPlayers.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.live_game_no_player),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    currentPlayers.forEach { player ->
                        val isSelected = selectedPlayer?.userId == player.userId
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedPlayer = player
                                if (selectedAssist?.userId == player.userId) {
                                    selectedAssist = null
                                }
                            },
                            label = {
                                Text(
                                    text = player.getDisplayName(),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else null,
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Assistência opcional em chips clicáveis >= 48dp (apenas para GOAL)
            if (selectedEventType == GameEventType.GOAL && selectedPlayer != null) {
                val assistCandidates = remember(selectedTeamScore, selectedPlayer, isManager, currentUserId) {
                    selectedTeamScore?.players.orEmpty().filter { candidate ->
                        candidate.userId != selectedPlayer?.userId &&
                            (isManager || candidate.userId != currentUserId)
                    }
                }
                if (assistCandidates.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.live_game_assist_optional),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedAssist == null,
                            onClick = { selectedAssist = null },
                            label = { Text(stringResource(R.string.live_game_no_assist_label)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        assistCandidates.forEach { candidate ->
                            FilterChip(
                                selected = selectedAssist?.userId == candidate.userId,
                                onClick = { selectedAssist = candidate },
                                label = { Text(candidate.getDisplayName()) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Botões de confirmação (>= 48dp) — exige selectedPlayer != null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val teamId = selectedTeamScore?.team?.id
                        val player = selectedPlayer
                        if (teamId != null && player != null) {
                            onEventAdded(
                                selectedEventType,
                                player.userId,
                                player.getDisplayName(),
                                teamId,
                                if (selectedEventType == GameEventType.GOAL) selectedAssist?.userId else null,
                                if (selectedEventType == GameEventType.GOAL) selectedAssist?.getDisplayName() else null,
                                if (selectedEventType == GameEventType.OWN_GOAL) selectedBeneficiaryTeamId else null,
                                (minute.toIntOrNull() ?: initialMinute).coerceIn(0, LiveClockCalculator.MAX_LIVE_MINUTE)
                            )
                        }
                    },
                    enabled = canConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text(stringResource(R.string.action_confirm))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EventTypeChip(
    label: String,
    icon: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = icon, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        modifier = modifier.heightIn(min = 48.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            cornerRadius = 16.dp
        )

        Spacer(modifier = Modifier.height(16.dp))

        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp),
            cornerRadius = 16.dp
        )
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit
) {
    EmptyState(
        type = EmptyStateType.Error(
            title = stringResource(R.string.live_game_load_error),
            description = message,
            actionLabel = stringResource(R.string.action_retry),
            onRetry = onRetry
        )
    )
}
