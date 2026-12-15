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
internal fun TeamFormationRoute(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    onNavigateBack: () -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var state by remember(gameId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<List<Team>>>(RealtimeRouteState.Loading)
    }
    var playerNames by remember(gameId, dataSource, retryKey) {
        mutableStateOf<Map<String, String>>(emptyMap())
    }
    var confirmedList by remember(gameId, dataSource, retryKey) {
        mutableStateOf<List<GameConfirmation>>(emptyList())
    }
    var isSavingTeams by remember(gameId, retryKey) { mutableStateOf(false) }
    var teamFeedback by remember(gameId, retryKey) { mutableStateOf<String?>(null) }
    var teamFeedbackIsError by remember(gameId, retryKey) { mutableStateOf(false) }
    val teamScope = rememberCoroutineScope()

    LaunchedEffect(gameId, dataSource, retryKey) {
        if (gameId.isNullOrBlank()) {
            state = RealtimeRouteState.Error(getString(Res.string.route_missing_game_id))
            return@LaunchedEffect
        }
        if (dataSource == null) {
            state = RealtimeRouteState.Error(getString(Res.string.route_game_unavailable_env))
            return@LaunchedEffect
        }
        launch {
            dataSource.getGameConfirmationsFlow(gameId).collect { confResult ->
                val confirmations = confResult.getOrNull().orEmpty()
                confirmedList = confirmations.filter { it.status == ConfirmationStatus.CONFIRMED.name }
                if (confirmations.isNotEmpty()) {
                    playerNames = playerNames + confirmations.associate {
                        it.userId to it.getDisplayName()
                    }
                }
            }
        }
        dataSource.getGameTeamsFlow(gameId).collect { result ->
            state = if (result.isSuccess) {
                val teams = result.getOrThrow()
                val missingIds = teams
                    .flatMap { it.playerIds }
                    .distinct()
                    .filter { it.isNotBlank() && it !in playerNames }
                if (missingIds.isNotEmpty()) {
                    val users = dataSource.getUsersByIds(missingIds).getOrNull().orEmpty()
                    if (users.isNotEmpty()) {
                        playerNames = playerNames + users.associate {
                            it.id to it.getDisplayName().ifBlank { it.name }
                        }
                    }
                }
                RealtimeRouteState.Success(teams)
            } else {
                RealtimeRouteState.Error(getString(Res.string.route_teams_load_error))
            }
        }
    }

    when (val current = state) {
        RealtimeRouteState.Loading -> RouteLoadingScreen(
            title = stringResource(Res.string.route_team_formation_title),
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = stringResource(Res.string.route_team_formation_title),
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> TeamFormationScreen(
            teams = current.data,
            playerNames = playerNames,
            confirmedCount = confirmedList.size,
            isSaving = isSavingTeams,
            feedbackMessage = teamFeedback,
            feedbackIsError = teamFeedbackIsError,
            onGenerateBalancedTeams = { numTeams ->
                if (isSavingTeams || dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                if (confirmedList.size < numTeams) {
                    teamFeedbackIsError = true
                    teamFeedback = "É preciso ter pelo menos $numTeams jogadores confirmados para sortear."
                    return@TeamFormationScreen
                }
                isSavingTeams = true
                teamFeedback = null
                teamFeedbackIsError = false
                teamScope.launch {
                    try {
                        val palette = listOf("Azul", "Vermelho", "Verde", "Amarelo")
                        val goalkeepers = confirmedList.filter { it.position.uppercase() in setOf("GOALKEEPER", "GK") }
                        val fieldPlayers = confirmedList.filterNot { it.position.uppercase() in setOf("GOALKEEPER", "GK") }
                        val ordered = goalkeepers + fieldPlayers
                        val buckets = List(numTeams) { mutableListOf<String>() }
                        ordered.forEachIndexed { idx, player ->
                            val round = idx / numTeams
                            val slot = if (round % 2 == 0) idx % numTeams else (numTeams - 1) - (idx % numTeams)
                            buckets[slot].add(player.userId)
                        }
                        // ID vazio gera documentos únicos no Firestore e substitui os times anteriores do jogo.
                        val generated = buckets.mapIndexed { idx, ids ->
                            Team(
                                id = "",
                                gameId = gameId,
                                name = "Time ${'A' + idx}",
                                color = palette.getOrElse(idx) { "Azul" },
                                playerIds = ids
                            )
                        }
                        val res = dataSource.saveTeams(gameId, generated)
                        teamFeedbackIsError = res.isFailure
                        teamFeedback = if (res.isSuccess) "Times equilibrados gerados!"
                        else FirestoreErrorMapper.toUserMessage(res.exceptionOrNull()?.message, "salvar os times")
                    } finally {
                        isSavingTeams = false
                    }
                }
            },
            onClearTeams = {
                if (isSavingTeams || dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                isSavingTeams = true
                teamFeedback = null
                teamFeedbackIsError = false
                teamScope.launch {
                    try {
                        val res = dataSource.clearGameTeams(gameId)
                        teamFeedbackIsError = res.isFailure
                        teamFeedback = if (res.isSuccess) "Times limpos."
                        else FirestoreErrorMapper.toUserMessage(res.exceptionOrNull()?.message, "limpar os times")
                    } finally {
                        isSavingTeams = false
                    }
                }
            },
            onMovePlayer = { playerId, fromTeamId, toTeamId ->
                if (isSavingTeams || dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                isSavingTeams = true
                teamFeedback = null
                teamFeedbackIsError = false
                teamScope.launch {
                    try {
                        val updated = current.data.map { t ->
                            when (t.id) {
                                fromTeamId -> t.copy(playerIds = t.playerIds.filterNot { it == playerId })
                                toTeamId -> t.copy(playerIds = (t.playerIds + playerId).distinct())
                                else -> t
                            }
                        }
                        val res = dataSource.saveTeams(gameId, updated)
                        teamFeedbackIsError = res.isFailure
                        teamFeedback = if (res.isSuccess) "Jogador movido!"
                        else FirestoreErrorMapper.toUserMessage(res.exceptionOrNull()?.message, "mover o jogador")
                    } finally {
                        isSavingTeams = false
                    }
                }
            },
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TeamFormationScreen(
    teams: List<Team>,
    playerNames: Map<String, String>,
    confirmedCount: Int = 0,
    isSaving: Boolean = false,
    feedbackMessage: String? = null,
    feedbackIsError: Boolean = false,
    onGenerateBalancedTeams: (Int) -> Unit = {},
    onClearTeams: () -> Unit = {},
    onMovePlayer: (playerId: String, fromTeamId: String, toTeamId: String) -> Unit = { _, _, _ -> },
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit
) {
    var teamCount by rememberSaveable { mutableIntStateOf(2) }
    var playerToMove by remember(teams) { mutableStateOf<Pair<String, String>?>(null) }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = stringResource(Res.string.route_team_formation_title),
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .adaptiveContentWidth(maxWidth = 920.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Painel de sorteio equilibrado (WCAG 2.5.7 + 2027)
            item(key = "team_balancer_controls") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Sorteio equilibrado ($confirmedCount confirmados)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() }
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(2, 3, 4).forEach { count ->
                                FilterChip(
                                    selected = teamCount == count,
                                    onClick = { teamCount = count },
                                    label = { Text("$count times") }
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onGenerateBalancedTeams(teamCount) },
                                enabled = !isSaving && confirmedCount >= 2,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (isSaving) "Salvando..." else "Sortear times")
                            }
                            if (teams.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onClearTeams,
                                    enabled = !isSaving,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Limpar times")
                                }
                            }
                        }
                        if (!feedbackMessage.isNullOrBlank()) {
                            Text(
                                text = feedbackMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (feedbackIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            )
                        }
                    }
                }
            }

            if (teams.isEmpty()) {
                item(key = "teams_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Group,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Nenhum time foi formado para este jogo ainda.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(onClick = onRetry) {
                                Text(stringResource(Res.string.route_unavailable_retry))
                            }
                        }
                    }
                }
            } else {
                items(teams, key = { it.id.ifBlank { it.name } }) { team ->
                    val teamColor = parseTeamColorOrNull(team.color) ?: MaterialTheme.colorScheme.primary
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(teamColor)
                                    )
                                    Column {
                                        Text(
                                            text = team.name.ifBlank { "Time" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (team.color.isNotBlank()) {
                                            Text(
                                                text = "Cor: ${team.color}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${team.playerIds.size} jogador(es)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            HorizontalDivider()

                            if (team.playerIds.isEmpty()) {
                                Text(
                                    text = "Nenhum jogador escalado neste time.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                team.playerIds.forEachIndexed { index, playerId ->
                                    val displayName = playerNames[playerId]
                                        ?.takeIf { it.isNotBlank() }
                                        ?: playerId
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable(enabled = teams.size > 1 && !isSaving) {
                                                playerToMove = playerId to team.id
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${index + 1}. $displayName",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (teams.size > 1) {
                                            Text(
                                                text = "Mover",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    playerToMove?.let { (playerId, fromTeamId) ->
        val destinations = teams.filter { it.id != fromTeamId }
        val playerLabel = playerNames[playerId]?.takeIf { it.isNotBlank() } ?: "Jogador"
        AlertDialog(
            onDismissRequest = { playerToMove = null },
            title = { Text("Mover $playerLabel para:") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    destinations.forEach { target ->
                        FilledTonalButton(
                            onClick = {
                                playerToMove = null
                                onMovePlayer(playerId, fromTeamId, target.id)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text(target.name.ifBlank { "Time" })
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { playerToMove = null }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
    }
}

private fun parseTeamColorOrNull(rawColor: String): Color? =
    TeamVestPalette.parseOrNull(rawColor)

