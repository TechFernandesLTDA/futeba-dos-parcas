package com.futebadosparcas.compose

import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import com.futebadosparcas.compose.di.koinInjectOrNull
import com.futebadosparcas.compose.di.koinViewModelOrNull
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Group as OutlinedGroup
import androidx.compose.material.icons.outlined.Home as OutlinedHome
import androidx.compose.material.icons.outlined.Person as OutlinedPerson
import androidx.compose.material.icons.outlined.SportsSoccer as OutlinedSportsSoccer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.savedstate.read
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.di.composeAppKoinModules
import com.futebadosparcas.compose.navigation.AppRoutes
import com.futebadosparcas.compose.resources.cancel
import com.futebadosparcas.compose.resources.cd_back
import com.futebadosparcas.compose.resources.create_game_no_groups_warning
import com.futebadosparcas.compose.resources.game_detail_rewards_held_title
import com.futebadosparcas.compose.resources.game_detail_rewards_held_body
import com.futebadosparcas.compose.resources.game_detail_rewards_rejected_title
import com.futebadosparcas.compose.resources.game_detail_rewards_rejected_body
import com.futebadosparcas.compose.resources.game_detail_rewards_min_players_title
import com.futebadosparcas.compose.resources.game_detail_rewards_min_players_body
import com.futebadosparcas.compose.resources.profile_hub_action_remove_ads
import com.futebadosparcas.compose.resources.profile_hub_action_remove_ads_active
import com.futebadosparcas.compose.resources.profile_hub_action_remove_ads_body
import com.futebadosparcas.compose.auth.SocialAuthHolder
import com.futebadosparcas.compose.monetization.MonetizationController
import com.futebadosparcas.compose.monetization.MonetizationHolder
import com.futebadosparcas.compose.monetization.MonetizationUiState
import com.futebadosparcas.compose.monetization.PlatformAdBanner
import com.futebadosparcas.compose.monetization.RemoveAdsScreen
import com.futebadosparcas.compose.monetization.SubscriptionInviteCard
import com.futebadosparcas.compose.review.createReviewPromptCoordinator
import com.futebadosparcas.domain.monetization.AdsGate
import com.futebadosparcas.domain.monetization.AdsState
import com.futebadosparcas.domain.monetization.PreferencesAdsStateStore
import androidx.navigation.compose.currentBackStackEntryAsState
import com.futebadosparcas.compose.resources.delete_account_title
import com.futebadosparcas.compose.resources.delete_account_unavailable_env
import com.futebadosparcas.compose.resources.admin_review_queue_title
import com.futebadosparcas.compose.resources.admin_review_queue_unavailable_env
import com.futebadosparcas.compose.resources.admin_review_queue_hub_action
import com.futebadosparcas.compose.resources.admin_review_queue_hub_action_body
import com.futebadosparcas.compose.resources.game_detail_action_team_formation
import com.futebadosparcas.compose.resources.game_detail_fallback_title
import com.futebadosparcas.compose.resources.route_post_game_share_text
import com.futebadosparcas.compose.resources.game_detail_action_voting
import com.futebadosparcas.compose.resources.group_detail_action_cashbox
import com.futebadosparcas.compose.resources.group_detail_action_cashbox_body
import com.futebadosparcas.compose.resources.group_detail_body
import com.futebadosparcas.compose.resources.group_detail_title
import com.futebadosparcas.compose.resources.logout_confirm_action
import com.futebadosparcas.compose.resources.logout_confirm_body
import com.futebadosparcas.compose.resources.logout_confirm_title
import com.futebadosparcas.compose.resources.ok
import com.futebadosparcas.compose.resources.export_my_data_error_generic
import com.futebadosparcas.compose.resources.export_my_data_error_rate_limited
import com.futebadosparcas.compose.resources.export_my_data_error_title
import com.futebadosparcas.compose.resources.export_my_data_error_too_large
import com.futebadosparcas.compose.resources.export_my_data_loading
import com.futebadosparcas.compose.resources.export_my_data_partial_body
import com.futebadosparcas.compose.resources.export_my_data_partial_title
import com.futebadosparcas.compose.resources.export_my_data_success_body
import com.futebadosparcas.compose.resources.export_my_data_success_title
import com.futebadosparcas.compose.resources.export_my_data_unavailable_env
import com.futebadosparcas.compose.resources.profile_hub_action_delete_account
import com.futebadosparcas.compose.resources.profile_hub_action_delete_account_body
import com.futebadosparcas.compose.resources.profile_hub_action_export_data
import com.futebadosparcas.compose.resources.profile_hub_action_export_data_body
import com.futebadosparcas.compose.resources.profile_hub_action_logout
import com.futebadosparcas.compose.resources.profile_hub_action_logout_body
import com.futebadosparcas.compose.resources.route_confirmations_load_error
import com.futebadosparcas.compose.resources.route_game_detail_title
import com.futebadosparcas.compose.resources.route_game_load_error
import com.futebadosparcas.compose.resources.route_game_unavailable_env
import com.futebadosparcas.compose.resources.route_invite_players_missing_group
import com.futebadosparcas.compose.resources.route_invite_players_title
import com.futebadosparcas.compose.resources.route_invite_players_unavailable
import com.futebadosparcas.compose.resources.route_missing_game_id
import com.futebadosparcas.compose.resources.route_mvp_voting_title
import com.futebadosparcas.compose.resources.route_mvp_voting_unavailable
import com.futebadosparcas.compose.resources.route_owner_stats_missing
import com.futebadosparcas.compose.resources.route_owner_stats_title
import com.futebadosparcas.compose.resources.route_owner_stats_unavailable
import com.futebadosparcas.compose.resources.route_post_game_report_title
import com.futebadosparcas.compose.resources.auth_create_account
import com.futebadosparcas.compose.resources.route_register_unavailable_env
import com.futebadosparcas.compose.resources.route_post_game_share_title
import com.futebadosparcas.compose.resources.route_team_formation_title
import com.futebadosparcas.compose.resources.route_teams_load_error
import com.futebadosparcas.compose.resources.route_unavailable_back
import com.futebadosparcas.compose.resources.route_unavailable_retry
import com.futebadosparcas.compose.resources.feature_hub_actions
import com.futebadosparcas.compose.resources.feature_hub_action_content_description
import com.futebadosparcas.compose.resources.game_detail_blocked_players
import com.futebadosparcas.compose.resources.game_detail_hub_title
import com.futebadosparcas.compose.resources.game_detail_invite_players
import com.futebadosparcas.compose.resources.game_detail_organizer_tools
import com.futebadosparcas.compose.resources.game_detail_owner_stats
import com.futebadosparcas.compose.resources.game_detail_post_game_report
import com.futebadosparcas.compose.resources.groups_hub_action_blocked
import com.futebadosparcas.compose.resources.groups_hub_action_blocked_body
import com.futebadosparcas.compose.resources.groups_hub_action_games
import com.futebadosparcas.compose.resources.groups_hub_action_games_body
import com.futebadosparcas.compose.resources.groups_hub_action_whats_new
import com.futebadosparcas.compose.resources.groups_hub_action_whats_new_body
import com.futebadosparcas.compose.resources.groups_hub_body
import com.futebadosparcas.compose.resources.groups_hub_title
import com.futebadosparcas.compose.resources.home_nav_games
import com.futebadosparcas.compose.resources.home_nav_groups
import com.futebadosparcas.compose.resources.home_nav_home
import com.futebadosparcas.compose.resources.home_nav_profile
import com.futebadosparcas.compose.resources.profile_hub_action_blocked
import com.futebadosparcas.compose.resources.profile_hub_action_blocked_body
import com.futebadosparcas.compose.resources.profile_hub_action_setup
import com.futebadosparcas.compose.resources.profile_hub_action_setup_body
import com.futebadosparcas.compose.resources.profile_hub_action_stats
import com.futebadosparcas.compose.resources.profile_hub_action_stats_body
import com.futebadosparcas.compose.resources.profile_hub_action_theme
import com.futebadosparcas.compose.resources.profile_hub_action_theme_body
import com.futebadosparcas.compose.resources.profile_hub_body
import com.futebadosparcas.compose.resources.profile_hub_title
import com.futebadosparcas.compose.resources.theme_settings
import com.futebadosparcas.compose.resources.theme_settings_unavailable_body
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.GameGender
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.domain.model.GameVisibility
import com.futebadosparcas.domain.model.GameWaitlist
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.MVPVote
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.model.UserGroup
import com.futebadosparcas.domain.model.VoteCategory
import com.futebadosparcas.domain.model.WaitlistStatus
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.repository.ThemeRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.domain.util.GroupWhatsAppBuilder
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.platform.PlatformShareFactory
import com.futebadosparcas.platform.storage.PreferencesService
import com.futebadosparcas.ui.HomeScreen
import com.futebadosparcas.ui.account.DeleteAccountScreen
import com.futebadosparcas.ui.admin.AdminGameReviewQueueScreen
import com.futebadosparcas.ui.admin.AdminGameReviewQueueViewModel
import com.futebadosparcas.ui.account.DeleteAccountViewModel
import com.futebadosparcas.ui.account.ExportMyDataError
import com.futebadosparcas.ui.account.ExportMyDataUiState
import com.futebadosparcas.ui.account.ExportMyDataViewModel
import com.futebadosparcas.ui.adaptive.AdaptiveContentContainer
import com.futebadosparcas.ui.adaptive.AdaptiveNavItem
import com.futebadosparcas.ui.adaptive.AdaptivePrimaryContainer
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.auth.RegisterScreen
import com.futebadosparcas.ui.auth.RegisterViewModel
import com.futebadosparcas.ui.core.BlockedPlayerData
import com.futebadosparcas.ui.core.BlockedPlayersScreen
import com.futebadosparcas.ui.core.GamesScreen
import com.futebadosparcas.ui.core.GroupDetailRouteScreen
import com.futebadosparcas.ui.core.GroupsHubScreen
import com.futebadosparcas.ui.core.InvitePlayersScreen
import com.futebadosparcas.ui.core.InviteViewModel
import com.futebadosparcas.ui.core.BadgesRouteScreen
import com.futebadosparcas.ui.core.CashboxRouteScreen
import com.futebadosparcas.ui.core.OwnerStats
import com.futebadosparcas.ui.core.OwnerStatsScreen
import com.futebadosparcas.ui.core.ProfileSetupData
import com.futebadosparcas.ui.core.LoginScreen
import com.futebadosparcas.ui.core.LoginState
import com.futebadosparcas.ui.core.LoginViewModel
import com.futebadosparcas.ui.core.LocationsRouteScreen
import com.futebadosparcas.ui.core.PermissionOnboardingScreen
import com.futebadosparcas.ui.core.ReportDialog
import com.futebadosparcas.ui.core.ReportLog
import com.futebadosparcas.ui.core.ReportTargetType
import com.futebadosparcas.ui.appVersionName
import com.futebadosparcas.ui.getPlatformName
import com.futebadosparcas.compose.resources.report_group_action_label
import com.futebadosparcas.compose.resources.report_group_action_body
import com.futebadosparcas.ui.core.PostGameReport
import com.futebadosparcas.ui.core.PostGameReportScreen
import com.futebadosparcas.ui.core.ProfileSetupScreen
import com.futebadosparcas.ui.core.RankingRouteScreen
import com.futebadosparcas.ui.core.WelcomeScreen
import com.futebadosparcas.ui.settings.SharedUiThemeDefaults
import com.futebadosparcas.ui.settings.ThemeSettingsScreen
import com.futebadosparcas.ui.settings.ThemeSettingsViewModel
import com.futebadosparcas.ui.settings.applyPlatformThemeMode
import com.futebadosparcas.ui.theme.FutebaTheme
import com.futebadosparcas.ui.theme.MotionSpring
import com.futebadosparcas.ui.theme.TeamVestPalette
import com.futebadosparcas.ui.theme.rememberReduceMotion
import com.futebadosparcas.ui.whatsnew.WhatsNewPopupHost
import com.futebadosparcas.ui.whatsnew.WhatsNewScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun GameDetailRoute(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onNavigateBack: () -> Unit,
    onOpenLiveGame: (Game) -> Unit = {},
    onOpenVerification: (() -> Unit)? = null,
    onOpenPostGameReport: (Game) -> Unit,
    onOpenOwnerStats: (Game) -> Unit,
    onOpenTeamFormation: (Game) -> Unit,
    onOpenVoting: (Game) -> Unit,
    onOpenInvitePlayers: (Game) -> Unit,
    onOpenBlockedPlayers: () -> Unit,
    onShareGameWhatsApp: (String) -> Unit = {}
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var state by remember(gameId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<Game>>(RealtimeRouteState.Loading)
    }
    var confirmations by remember(gameId, dataSource, retryKey) {
        mutableStateOf<List<GameConfirmation>>(emptyList())
    }
    var waitlistEntries by remember(gameId, dataSource, retryKey) {
        mutableStateOf<List<GameWaitlist>>(emptyList())
    }
    var isCurrentUserAdmin by remember(currentUserId, dataSource) { mutableStateOf(false) }
    var actionInProgress by remember(gameId, retryKey) { mutableStateOf(false) }
    var actionFeedback by remember(gameId, retryKey) { mutableStateOf<String?>(null) }
    var actionFeedbackIsError by remember(gameId, retryKey) { mutableStateOf(false) }
    val actionScope = rememberCoroutineScope()

    LaunchedEffect(currentUserId, dataSource) {
        isCurrentUserAdmin = if (dataSource != null && !currentUserId.isNullOrBlank()) {
            dataSource.getCurrentUser().getOrNull()?.isAdmin() == true
        } else {
            false
        }
    }
    // Muda a cada presença confirmada ou cancelada. Em pelada pública, quem não é do
    // grupo não lê a lista antes de confirmar: o listener recebe PERMISSION_DENIED e
    // termina. Reabrir os listeners da lista depois da mudança faz a contagem e o botão
    // refletirem a presença na hora, sem recarregar a tela inteira.
    var presenceKey by remember(gameId, dataSource, retryKey) { mutableIntStateOf(0) }

    LaunchedEffect(gameId, dataSource, retryKey, presenceKey) {
        if (gameId.isNullOrBlank() || dataSource == null) return@LaunchedEffect
        launch {
            dataSource.getGameConfirmationsFlow(gameId).collect { result ->
                // Erro de listener aqui é falta de permissão para ler a lista: mostrar
                // a lista antiga deixaria o usuário como confirmado depois de cancelar.
                confirmations = result.getOrDefault(emptyList())
            }
        }
        launch {
            dataSource.getGameWaitlistFlow(gameId).collect { result ->
                if (result.isSuccess) {
                    waitlistEntries = result.getOrDefault(emptyList())
                }
            }
        }
    }

    LaunchedEffect(gameId, dataSource, retryKey) {
        if (gameId.isNullOrBlank()) {
            state = RealtimeRouteState.Error(getString(Res.string.route_missing_game_id))
            return@LaunchedEffect
        }
        if (dataSource == null) {
            state = RealtimeRouteState.Error(getString(Res.string.route_game_unavailable_env))
            return@LaunchedEffect
        }
        dataSource.getGameByIdFlow(gameId).collect { result ->
            state = if (result.isSuccess) {
                RealtimeRouteState.Success(result.getOrThrow())
            } else {
                // Mensagem amigável: o texto técnico da exceção não vai para a tela.
                RealtimeRouteState.Error(getString(Res.string.route_game_load_error))
            }
        }
    }

    // Pedido de avaliação nativo no iOS: jogador confirmado vê jogo encerrado válido
    // (uma vez só, 3º jogo distinto; deduplicado por gameId com PostGameReportRoute).
    val isUserConfirmedInGame = remember(confirmations, currentUserId) {
        currentUserId != null && confirmations.any {
            it.userId == currentUserId && it.status == ConfirmationStatus.CONFIRMED.name
        }
    }
    val gameReviewPreferences: PreferencesService? = koinInjectOrNull<PreferencesService>()
    val gameReviewCoordinator = remember(gameReviewPreferences) {
        gameReviewPreferences?.let { createReviewPromptCoordinator(it) }
    }
    LaunchedEffect(state, isUserConfirmedInGame) {
        val game = (state as? RealtimeRouteState.Success)?.data ?: return@LaunchedEffect
        val validRewards = game.xpRewardStatus != "HELD_FOR_REVIEW" && game.xpRewardStatus != "REJECTED_BY_ADMIN"
        if (game.status == GameStatus.FINISHED.name && isUserConfirmedInGame && validRewards) {
            gameReviewCoordinator?.onSuccessMoment(eventId = game.id, positiveMoment = true)
        }
    }

    when (val current = state) {
        RealtimeRouteState.Loading -> RouteLoadingScreen(
            title = stringResource(Res.string.route_game_detail_title),
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = stringResource(Res.string.route_game_detail_title),
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> GameDetailHub(
            game = current.data,
            confirmations = confirmations,
            waitlistEntries = waitlistEntries,
            currentUserId = currentUserId,
            isCurrentUserAdmin = isCurrentUserAdmin,
            actionInProgress = actionInProgress,
            actionFeedback = actionFeedback,
            actionFeedbackIsError = actionFeedbackIsError,
            onStartLiveGame = onStart@{
                if (actionInProgress) return@onStart
                if (dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Serviço indisponível neste ambiente."
                    return@onStart
                }
                actionInProgress = true
                actionFeedback = null
                actionFeedbackIsError = false
                actionScope.launch {
                    try {
                        val result = dataSource.startGameLifecycleViaCallable(current.data.id)
                        result.fold(
                            onSuccess = {
                                onOpenLiveGame(current.data)
                            },
                            onFailure = { err ->
                                actionFeedbackIsError = true
                                actionFeedback = FirestoreErrorMapper.toUserMessage(
                                    err.message,
                                    "iniciar a partida ao vivo"
                                )
                            }
                        )
                    } finally {
                        actionInProgress = false
                    }
                }
            },
            onOpenLiveGame = { onOpenLiveGame(current.data) },
            onOpenVerification = onOpenVerification,
            onConfirmPresence = onConfirm@{ position ->
                if (actionInProgress) return@onConfirm
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Faça login para confirmar presença."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        try {
                            val user = dataSource.getCurrentUser().getOrNull()
                            val result = dataSource.confirmPresence(
                                gameId = current.data.id,
                                userId = uid,
                                userName = user?.name?.ifBlank { "Jogador" } ?: "Jogador",
                                userPhoto = user?.photoUrl,
                                position = position,
                                isCasualPlayer = false
                            )
                            if (result.isSuccess) {
                                MonetizationHolder.onFirstWin()
                                presenceKey += 1
                            }
                            actionFeedbackIsError = result.isFailure
                            actionFeedback = if (result.isSuccess) {
                                "Presença confirmada com sucesso!"
                            } else {
                                FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "confirmar presença"
                                )
                            }
                        } finally {
                            actionInProgress = false
                        }
                    }
                }
            },
            onCancelPresence = onCancel@{
                if (actionInProgress) return@onCancel
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Faça login para cancelar presença."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        try {
                            val result = dataSource.cancelConfirmation(current.data.id, uid)
                            if (result.isSuccess) presenceKey += 1
                            actionFeedbackIsError = result.isFailure
                            actionFeedback = if (result.isSuccess) {
                                "Presença cancelada."
                            } else {
                                FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "cancelar presença"
                                )
                            }
                        } finally {
                            actionInProgress = false
                        }
                    }
                }
            },
            onJoinWaitlist = onJoin@{ position ->
                if (actionInProgress) return@onJoin
                if (dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Serviço indisponível."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        try {
                            val result = dataSource.joinWaitlist(current.data.id, position)
                            actionFeedbackIsError = result.isFailure
                            actionFeedback = if (result.isSuccess) {
                                val pos = result.getOrNull()?.queuePosition ?: 1
                                "Você entrou na lista de espera (posição #$pos)."
                            } else {
                                FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "entrar na lista de espera"
                                )
                            }
                        } finally {
                            actionInProgress = false
                        }
                    }
                }
            },
            onLeaveWaitlist = onLeave@{
                if (actionInProgress) return@onLeave
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Serviço indisponível."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        try {
                            val result = dataSource.leaveWaitlist(current.data.id, uid)
                            actionFeedbackIsError = result.isFailure
                            actionFeedback = if (result.isSuccess) {
                                "Você saiu da lista de espera."
                            } else {
                                FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "sair da lista de espera"
                                )
                            }
                        } finally {
                            actionInProgress = false
                        }
                    }
                }
            },
            onToggleListStatus = onToggle@{
                if (actionInProgress) return@onToggle
                if (dataSource != null) {
                    val nextStatus = if (current.data.status == GameStatus.SCHEDULED.name) {
                        GameStatus.CONFIRMED.name
                    } else {
                        GameStatus.SCHEDULED.name
                    }
                    actionInProgress = true
                    actionFeedback = null
                    actionScope.launch {
                        try {
                            val result = dataSource.updateGame(current.data.id, mapOf("status" to nextStatus))
                            actionFeedbackIsError = result.isFailure
                            actionFeedback = if (result.isSuccess) {
                                if (nextStatus == GameStatus.CONFIRMED.name) "Lista fechada para novas confirmações."
                                else "Lista reaberta para confirmações."
                            } else {
                                FirestoreErrorMapper.toUserMessage(
                                    result.exceptionOrNull()?.message,
                                    "atualizar status da lista"
                                )
                            }
                        } finally {
                            actionInProgress = false
                        }
                    }
                }
            },
            onShareWhatsApp = {
                val game = current.data
                val confirmedOnly = confirmations.count { it.status == ConfirmationStatus.CONFIRMED.name }
                val msg = buildString {
                    append("⚽ *${game.locationName.ifBlank { "Pelada" }}*\n")
                    append("📅 ${game.date} às ${game.time.ifBlank { "horário a definir" }}\n")
                    if (game.locationAddress.isNotBlank()) append("📍 ${game.locationAddress}\n")
                    append("👥 Confirmados: ${maxOf(game.playersCount, confirmedOnly)}/${game.maxPlayers}\n")
                    append("🔗 https://futebadosparcas.com.br/game/${game.id}")
                }
                onShareGameWhatsApp(msg)
            },
            onNavigateBack = onNavigateBack,
            onOpenPostGameReport = { onOpenPostGameReport(current.data) },
            onOpenOwnerStats = if (current.data.ownerId.isBlank()) null else {
                { onOpenOwnerStats(current.data) }
            },
            onOpenTeamFormation = { onOpenTeamFormation(current.data) },
            onOpenVoting = { onOpenVoting(current.data) },
            onOpenInvitePlayers = if (current.data.groupId.isNullOrBlank()) null else {
                { onOpenInvitePlayers(current.data) }
            },
            onOpenBlockedPlayers = onOpenBlockedPlayers
        )
    }
}


/**
 * Hub de detalhe do jogo / ferramentas do organizador (#2671).
 *
 * Ponto de entrada navegável que dá acesso às telas reais já existentes em
 * `ui/core/` (relatório pós-jogo, estatísticas do organizador, convite de
 * jogadores e jogadores bloqueados), tornando-as alcançáveis no simulador
 * enquanto a `GameDetailScreen` completa não é portada (épico #2670).
 *
 * Lista de ações como `OutlinedButton`s; cada uma navega para a respectiva tela.
 */
enum class XpBannerKind { WARNING, ERROR, INFO }

@Composable
private fun XpRewardBanner(title: String, body: String, kind: XpBannerKind) {
    val container = when (kind) {
        XpBannerKind.WARNING -> MaterialTheme.colorScheme.tertiaryContainer
        XpBannerKind.ERROR -> MaterialTheme.colorScheme.errorContainer
        XpBannerKind.INFO -> MaterialTheme.colorScheme.primaryContainer
    }
    val onContainer = when (kind) {
        XpBannerKind.WARNING -> MaterialTheme.colorScheme.onTertiaryContainer
        XpBannerKind.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        XpBannerKind.INFO -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = onContainer
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = onContainer
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailHub(
    game: Game,
    confirmations: List<GameConfirmation>,
    waitlistEntries: List<GameWaitlist>,
    currentUserId: String?,
    isCurrentUserAdmin: Boolean = false,
    actionInProgress: Boolean,
    actionFeedback: String?,
    actionFeedbackIsError: Boolean = false,
    onStartLiveGame: () -> Unit = {},
    onOpenLiveGame: () -> Unit = {},
    onOpenVerification: (() -> Unit)? = null,
    onConfirmPresence: (String) -> Unit,
    onCancelPresence: () -> Unit,
    onJoinWaitlist: (String) -> Unit,
    onLeaveWaitlist: () -> Unit,
    onToggleListStatus: () -> Unit = {},
    onShareWhatsApp: () -> Unit = {},
    onNavigateBack: () -> Unit,
    onOpenPostGameReport: () -> Unit,
    onOpenOwnerStats: (() -> Unit)?,
    onOpenTeamFormation: () -> Unit,
    onOpenVoting: () -> Unit,
    onOpenInvitePlayers: (() -> Unit)?,
    onOpenBlockedPlayers: () -> Unit
) {
    var selectedPosition by remember(game.id) { mutableStateOf("FIELD") }
    var showCancelConfirmDialog by remember(game.id) { mutableStateOf(false) }
    val confirmedPlayers = remember(confirmations) {
        confirmations.filter { it.status == ConfirmationStatus.CONFIRMED.name }
    }
    val confirmedCount = maxOf(game.playersCount, confirmedPlayers.size)
    val isGameFull = game.maxPlayers > 0 && confirmedCount >= game.maxPlayers
    val isUserConfirmed = !currentUserId.isNullOrBlank() &&
        confirmedPlayers.any { it.userId == currentUserId }
    val isOwner = !currentUserId.isNullOrBlank() &&
        (game.ownerId == currentUserId || currentUserId in game.coOrganizers)
    val isGameManager = isOwner || (!currentUserId.isNullOrBlank() && isCurrentUserAdmin)
    val normalizedStatus = game.status.trim().uppercase()
    val isLiveStatus = normalizedStatus == GameStatus.LIVE.name
    val isFinishedStatus = normalizedStatus == GameStatus.FINISHED.name
    val isConfirmedStatus = normalizedStatus == GameStatus.CONFIRMED.name
    val userWaitlistEntry = remember(waitlistEntries, currentUserId) {
        if (currentUserId.isNullOrBlank()) null
        else waitlistEntries.firstOrNull {
            it.userId == currentUserId &&
                (it.status == WaitlistStatus.WAITING.name || it.status == WaitlistStatus.NOTIFIED.name)
        }
    }
    val statusLabel = when (game.status.uppercase()) {
        "SCHEDULED", "OPEN" -> "Lista Aberta"
        "CONFIRMED" -> "Lista Fechada"
        "LIVE" -> "Ao Vivo"
        "FINISHED" -> "Encerrado"
        "CANCELLED" -> "Cancelado"
        else -> game.status
    }

    if (showCancelConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            title = { Text("Cancelar presença?") },
            text = { Text("Sua vaga será liberada para outro jogador da lista.") },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmDialog = false
                        onCancelPresence()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Cancelar Presença")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirmDialog = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = stringResource(Res.string.game_detail_hub_title),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onShareWhatsApp) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = "Compartilhar no WhatsApp"
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            val expandedLayout = maxWidth >= 840.dp
            val organizerActions = listOf(
                Triple(stringResource(Res.string.game_detail_post_game_report), onOpenPostGameReport, true),
                Triple(
                    stringResource(Res.string.game_detail_owner_stats),
                    onOpenOwnerStats ?: {},
                    onOpenOwnerStats != null
                ),
                Triple(stringResource(Res.string.game_detail_action_team_formation), onOpenTeamFormation, true),
                Triple(stringResource(Res.string.game_detail_action_voting), onOpenVoting, true),
                Triple(
                    stringResource(Res.string.game_detail_invite_players),
                    onOpenInvitePlayers ?: {},
                    onOpenInvitePlayers != null
                ),
                Triple(stringResource(Res.string.game_detail_blocked_players), onOpenBlockedPlayers, true)
            )

            Column(
                modifier = Modifier.widthIn(max = 960.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = game.locationName.ifBlank { stringResource(Res.string.game_detail_fallback_title) },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = listOf(game.date, game.time, statusLabel)
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (game.locationAddress.isNotBlank() || game.dailyPrice > 0.0 || !game.groupName.isNullOrBlank()) {
                    val infoLine = buildList {
                        if (game.gameType.isNotBlank()) add(game.gameType)
                        if (game.dailyPrice > 0.0) {
                            add(GroupWhatsAppBuilder.formatBrl(game.dailyPrice))
                        }
                        game.groupName?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" • ")
                    if (infoLine.isNotBlank()) {
                        Text(
                            text = infoLine,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (game.locationAddress.isNotBlank()) {
                        Text(
                            text = game.locationAddress,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Banner de status de recompensas (paridade web/Android, #4629):
                // HELD_FOR_REVIEW/iníneligível/rejeitado ganham um card informativo.
                when (game.xpRewardStatus) {
                    "HELD_FOR_REVIEW" -> XpRewardBanner(
                        title = stringResource(Res.string.game_detail_rewards_held_title),
                        body = stringResource(Res.string.game_detail_rewards_held_body),
                        kind = XpBannerKind.WARNING
                    )
                    "REJECTED_BY_ADMIN" -> XpRewardBanner(
                        title = stringResource(Res.string.game_detail_rewards_rejected_title),
                        body = stringResource(Res.string.game_detail_rewards_rejected_body),
                        kind = XpBannerKind.ERROR
                    )
                    "INELIGIBLE_MIN_PLAYERS" -> XpRewardBanner(
                        title = stringResource(Res.string.game_detail_rewards_min_players_title),
                        body = stringResource(Res.string.game_detail_rewards_min_players_body),
                        kind = XpBannerKind.INFO
                    )
                }

                // Card de destaque para Partida Ao Vivo (LIVE) ou Iniciar Partida Ao Vivo (CONFIRMED para gestor)
                if (isLiveStatus) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SportsSoccer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Partida Ao Vivo",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = "Acompanhe o placar, cronômetro em tempo real, reações e registre gols e lances da partida.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Button(
                                onClick = onOpenLiveGame,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.SportsSoccer, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Acompanhar / Marcar Ao Vivo")
                            }
                        }
                    }
                } else if (isConfirmedStatus && isGameManager) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Lista fechada e pronta para começar",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Inicie a partida ao vivo para liberar o cronômetro oficial, placar de 2 a 4 times e estatísticas em tempo real.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Button(
                                onClick = onStartLiveGame,
                                enabled = !actionInProgress,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                if (actionInProgress) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Filled.SportsSoccer, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Iniciar Partida Ao Vivo")
                            }
                        }
                    }
                }

                // Card de Confirmação de Presença e Lista de Espera (#4434 / #4435 — G2 & G3)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Presença ($confirmedCount / ${game.maxPlayers})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (waitlistEntries.isNotEmpty()) {
                                Text(
                                    text = "Fila de espera: ${waitlistEntries.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        if (!isUserConfirmed && userWaitlistEntry == null && !isFinishedStatus && !isLiveStatus && !game.isCancelled()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Posição:",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                FilterChip(
                                    selected = selectedPosition == "FIELD",
                                    onClick = { selectedPosition = "FIELD" },
                                    label = { Text("Linha") }
                                )
                                FilterChip(
                                    selected = selectedPosition == "GOALKEEPER",
                                    onClick = { selectedPosition = "GOALKEEPER" },
                                    label = { Text("Goleiro") }
                                )
                            }
                        }

                        when {
                            isFinishedStatus -> {
                                Text(
                                    text = "Partida encerrada. Vote no Craque da Partida (MVP) e Bola Murcha!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Button(
                                    onClick = onOpenVoting,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text("Votar MVP e Bola Murcha")
                                }
                            }
                            isLiveStatus -> {
                                Text(
                                    text = if (isUserConfirmed) {
                                        "Sua presença está confirmada e a partida está acontecendo agora."
                                    } else {
                                        "A partida já começou e a lista de presenças foi encerrada."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            isUserConfirmed -> {
                                Text(
                                    text = "Sua presença está confirmada neste jogo.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                OutlinedButton(
                                    onClick = { showCancelConfirmDialog = true },
                                    enabled = !actionInProgress,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    if (actionInProgress) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.width(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text("Cancelar Presença")
                                }
                            }
                            userWaitlistEntry != null -> {
                                val queuePos = userWaitlistEntry.queuePosition.coerceAtLeast(1)
                                Text(
                                    text = "Você está na lista de espera (posição #$queuePos).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                OutlinedButton(
                                    onClick = onLeaveWaitlist,
                                    enabled = !actionInProgress,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Sair da lista de espera")
                                }
                            }
                            isGameFull -> {
                                Text(
                                    text = "Jogo lotado ($confirmedCount/${game.maxPlayers}). Entre na lista de espera para ser avisado se abrir vaga.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { onJoinWaitlist(selectedPosition) },
                                    enabled = !actionInProgress,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (actionInProgress) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.width(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text("Entrar na lista de espera")
                                }
                            }
                            else -> {
                                Button(
                                    onClick = { onConfirmPresence(selectedPosition) },
                                    enabled = !actionInProgress,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (actionInProgress) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.width(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text("Confirmar Presença")
                                }
                            }
                        }

                        if (!actionFeedback.isNullOrBlank()) {
                            Text(
                                text = actionFeedback,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (actionFeedbackIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                            if (actionFeedbackIsError &&
                                onOpenVerification != null &&
                                (actionFeedback.contains("CPF", ignoreCase = true) ||
                                    actionFeedback.contains("perfil", ignoreCase = true))
                            ) {
                                FilledTonalButton(
                                    onClick = onOpenVerification,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text("Completar Verificação de CPF")
                                }
                            }
                        }
                    }
                }

                // Lista real de jogadores confirmados (paridade 2027 com Web/Android)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Confirmados (${confirmedPlayers.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (confirmedPlayers.isEmpty()) {
                            Text(
                                text = "Nenhum jogador confirmado visível ainda.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            confirmedPlayers.forEachIndexed { idx, conf ->
                                val posLabel = when (conf.position.uppercase()) {
                                    "GOALKEEPER", "GK" -> "Goleiro"
                                    else -> "Linha"
                                }
                                val isPaid = conf.paymentStatus.uppercase() == "PAID"
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${idx + 1}. ${conf.getDisplayName().ifBlank { "Jogador" }}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = posLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isPaid) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHighest
                                    ) {
                                        Text(
                                            text = if (isPaid) "Pago" else "Pendente",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isPaid) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (waitlistEntries.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Lista de espera (${waitlistEntries.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            waitlistEntries.forEach { w ->
                                Text(
                                    text = "#${w.queuePosition.coerceAtLeast(1)} • ${w.userName.ifBlank { "Jogador" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (isOwner && game.status in setOf(GameStatus.SCHEDULED.name, GameStatus.CONFIRMED.name)) {
                    OutlinedButton(
                        onClick = onToggleListStatus,
                        enabled = !actionInProgress,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(
                            if (game.status == GameStatus.SCHEDULED.name) "Fechar lista de presenças"
                            else "Reabrir lista de presenças"
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(Res.string.game_detail_organizer_tools),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() }
                )

                if (expandedLayout) {
                    organizerActions.chunked(2).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowActions.forEach { (label, onClick, enabled) ->
                                OutlinedButton(
                                    onClick = onClick,
                                    enabled = enabled,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(label)
                                }
                            }
                            if (rowActions.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    organizerActions.forEach { (label, onClick, enabled) ->
                        OutlinedButton(
                            onClick = onClick,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }
    }
}

