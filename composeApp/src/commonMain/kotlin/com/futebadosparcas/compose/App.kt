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

/**
 * Ponte multiplataforma para Universal Links / Deep Links (#4426).
 * O shell iOS (`FutebaApp.swift` -> `MainViewController.kt`) publica URLs recebidas em
 * `.onOpenURL`, e `AppNavigation` consome e navega para `/game/{id}` ou `/invite/{code}`.
 */
object ComposeDeepLinkBridge {
    private val _pendingUrl = MutableStateFlow<String?>(null)
    val pendingUrl = _pendingUrl

    fun onOpenUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty()) {
            _pendingUrl.value = trimmed
        }
    }

    fun consumePendingUrl(): String? {
        val current = _pendingUrl.value
        _pendingUrl.value = null
        return current
    }
}

@Composable
fun App() {
    KoinApplication(application = {
        modules(composeAppKoinModules)
    }) {
        AppContent()
    }
}

@Composable
private fun AppContent() {
    // #4086 — iOS nunca renderizava dark: `FutebaTheme` era chamado sem `themeConfig` e o
    // default de `AppThemeConfig.mode` é LIGHT, tornando o ramo SYSTEM inalcançável.
    //
    // #4097 — a config agora é coletada de `ThemeRepository.themeConfig` (iOS: NSUserDefaults
    // via `ThemeRepositoryImpl` em shared/iosMain), como faz `app/.../ui/theme/Theme.kt`.
    // SYSTEM continua sendo o DEFAULT (instalação nova / antes da primeira emissão /
    // repositório ausente), não mais o único valor: o usuário escolhe na rota
    // `AppRoutes.THEME_SETTINGS` (hub de Perfil).
    val themeRepository: ThemeRepository? = koinInjectOrNull<ThemeRepository>()
    val themeConfigFlow = remember(themeRepository) {
        themeRepository?.themeConfig ?: flowOf(SharedUiThemeDefaults.config)
    }
    val themeConfig by themeConfigFlow.collectAsStateWithLifecycle(
        initialValue = SharedUiThemeDefaults.config
    )

    // Sincroniza o chrome nativo (status bar no iOS) com o modo escolhido — sem isso,
    // forçar ESCURO com o sistema claro deixaria os glifos da status bar sem contraste.
    LaunchedEffect(themeConfig.mode) {
        applyPlatformThemeMode(themeConfig.mode)
    }

    FutebaTheme(themeConfig = themeConfig) {
        // #2673/#2691 — Surface de fundo desenha edge-to-edge (cor cobre toda a tela,
        // inclusive sob status bar / notch / home indicator), enquanto o conteúdo
        // interno respeita a safe-area via `WindowInsets.safeDrawing`.
        //
        // `safeDrawing` combina system bars + display cutout (notch/Dynamic Island), então
        // este único padding no scaffold raiz garante que nenhuma tela full-bleed coloque
        // conteúdo interativo/texto sob recortes da tela. As telas filhas herdam essa área
        // segura; backgrounds que devem sangrar até a borda usam a `Surface` externa.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            // Monetização (AdMob + assinatura "Sem anúncios"): as regras ficam no controller
            // (shared, testado). Sem as pontes do Swift (smoke-test, Android harness) ele fica inerte.
            val preferences: PreferencesService? = koinInjectOrNull<PreferencesService>()
            val monetization = remember(preferences) {
                preferences?.let {
                    MonetizationController(
                        state = AdsState(PreferencesAdsStateStore(it)),
                        ads = MonetizationHolder.ads,
                        store = MonetizationHolder.store,
                    ).also { controller -> MonetizationHolder.controller = controller }
                }
            }
            LaunchedEffect(monetization) { monetization?.start() }
            val monetizationUi by (monetization?.ui ?: remember { MutableStateFlow(MonetizationUiState()) })
                .collectAsStateWithLifecycle()
            val navController = rememberNavController()
            val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AppNavigation(
                        navController = navController,
                        monetization = monetization,
                        monetizationUi = monetizationUi,
                    )
                    WhatsNewPopupHost()
                }
                // Banner só nas telas da lista de permissão, depois da primeira vitória,
                // com consentimento e sem assinatura (AdsGate). Nunca em pagamento, login ou erro.
                if (AdsGate.shouldShowBanner(
                        adsFree = monetizationUi.adsFree,
                        firstWinReached = monetizationUi.firstWinReached,
                        unitConfigured = MonetizationHolder.ads?.unitConfigured == true,
                        canRequestAds = monetizationUi.canRequestAds,
                        route = currentRoute,
                    )
                ) {
                    PlatformAdBanner(
                        modifier = Modifier.fillMaxWidth(),
                        nonPersonalized = monetizationUi.nonPersonalized,
                    )
                }
            }
        }
    }
}

@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    monetization: MonetizationController? = null,
    monetizationUi: MonetizationUiState = MonetizationUiState(),
) {
    val authRepository: AuthRepository? = koinInjectOrNull<AuthRepository>()
    val preferencesService: PreferencesService? = koinInjectOrNull<PreferencesService>()
    val platformShare = remember { runCatching { PlatformShareFactory.create() }.getOrNull() }
    // #4671: no modo bateria o login automático (BateriaEmulador) é assíncrono.
    // Espera a sessão existir (com teto) antes de escolher a tela inicial; sem
    // isso o app abre no Welcome e o roteiro automatizado não chega nas telas
    // internas. Fora do modo bateria a decisão é imediata, como antes.
    var bateriaPronto by remember { mutableStateOf(!isBateriaMode()) }
    LaunchedEffect(bateriaPronto) {
        if (!isBateriaMode() || bateriaPronto) return@LaunchedEffect
        val limite = 100
        repeat(limite) {
            if (authRepository?.isLoggedIn() == true) {
                bateriaPronto = true
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(200)
        }
        bateriaPronto = true
    }

    if (!bateriaPronto) {
        // Tela neutra enquanto a sessão do modo bateria se estabelece (~ms).
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = androidx.compose.material3.MaterialTheme.colorScheme.background
        ) {}
        return
    }

    val startDestination = if (authRepository?.isLoggedIn() == true) AppRoutes.HOME else AppRoutes.WELCOME
    val reduceMotion = rememberReduceMotion()
    val shareScope = rememberCoroutineScope()
    var selectedGameId by remember { mutableStateOf<String?>(null) }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var blockedPlayers by remember { mutableStateOf(emptyList<BlockedPlayerData>()) }
    val pendingDeepLinkUrl by ComposeDeepLinkBridge.pendingUrl.collectAsStateWithLifecycle()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route ?: startDestination
    val showPrimaryNavigation = currentRoute in AppRoutes.TOP_LEVEL_ROUTES

    val navHome = stringResource(Res.string.home_nav_home)
    val navGames = stringResource(Res.string.home_nav_games)
    val navGroups = stringResource(Res.string.home_nav_groups)
    val navProfile = stringResource(Res.string.home_nav_profile)

    fun onTopLevelTabClick(targetRoute: String) {
        if (currentRoute != targetRoute) {
            navController.navigateToTopLevel(targetRoute)
        } else {
            navController.popBackStack(targetRoute, inclusive = false)
        }
    }

    val topLevelNavItems = listOf(
        AdaptiveNavItem(
            label = navHome,
            selectedIcon = Icons.Filled.Home,
            unselectedIcon = Icons.Outlined.OutlinedHome,
            contentDescription = navHome,
            selected = currentRoute == AppRoutes.HOME,
            onClick = { onTopLevelTabClick(AppRoutes.HOME) }
        ),
        AdaptiveNavItem(
            label = navGames,
            selectedIcon = Icons.Filled.SportsSoccer,
            unselectedIcon = Icons.Outlined.OutlinedSportsSoccer,
            contentDescription = navGames,
            selected = currentRoute == AppRoutes.GAMES,
            onClick = { onTopLevelTabClick(AppRoutes.GAMES) }
        ),
        AdaptiveNavItem(
            label = navGroups,
            selectedIcon = Icons.Filled.Group,
            unselectedIcon = Icons.Outlined.OutlinedGroup,
            contentDescription = navGroups,
            selected = currentRoute == AppRoutes.GROUPS,
            onClick = { onTopLevelTabClick(AppRoutes.GROUPS) }
        ),
        AdaptiveNavItem(
            label = navProfile,
            selectedIcon = Icons.Filled.Person,
            unselectedIcon = Icons.Outlined.OutlinedPerson,
            contentDescription = navProfile,
            selected = currentRoute == AppRoutes.PROFILE,
            onClick = { onTopLevelTabClick(AppRoutes.PROFILE) }
        )
    )

    LaunchedEffect(preferencesService) {
        blockedPlayers = loadBlockedPlayers(preferencesService)
    }

    LaunchedEffect(pendingDeepLinkUrl) {
        val url = pendingDeepLinkUrl ?: return@LaunchedEffect
        val targetRoute = AppRoutes.resolveDeepLink(url)
        ComposeDeepLinkBridge.consumePendingUrl()
        if (targetRoute != null) {
            navController.navigate(targetRoute) {
                launchSingleTop = true
            }
        }
    }

    AdaptivePrimaryContainer(
        items = topLevelNavItems,
        showNavigation = showPrimaryNavigation
    ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
        enterTransition = {
            if (reduceMotion) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = MotionSpring.spatial(reduceMotion)) +
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = MotionSpring.spatial(reduceMotion)
                )
            }
        },
        exitTransition = {
            if (reduceMotion) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = MotionSpring.spatial(reduceMotion)) +
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = MotionSpring.spatial(reduceMotion)
                )
            }
        },
        popEnterTransition = {
            if (reduceMotion) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = MotionSpring.spatial(reduceMotion)) +
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = MotionSpring.spatial(reduceMotion)
                )
            }
        },
        popExitTransition = {
            if (reduceMotion) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = MotionSpring.spatial(reduceMotion)) +
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = MotionSpring.spatial(reduceMotion)
                )
            }
        }
    ) {
        // Welcome / Onboarding
        // Após o welcome, encaminha para o onboarding de permissões (#2671) e só
        // depois para o login — torna PermissionOnboardingScreen alcançável.
        composable(AppRoutes.WELCOME) {
            WelcomeScreen(
                onContinue = { navController.navigate(AppRoutes.PERMISSION_ONBOARDING) }
            )
        }

        // Onboarding de permissões (notificações e localização)
        composable(AppRoutes.PERMISSION_ONBOARDING) {
            PermissionOnboardingScreen(
                onComplete = {
                    navController.navigate(AppRoutes.LOGIN) {
                        popUpTo(AppRoutes.PERMISSION_ONBOARDING) { inclusive = true }
                    }
                }
            )
        }

        // Login
        composable(AppRoutes.LOGIN) {
            val vm: LoginViewModel? = koinViewModelOrNull<LoginViewModel>()
            val uiState = vm?.loginState?.collectAsStateWithLifecycle()?.value ?: LoginState.Idle
            val passwordResetMessage = vm?.passwordResetMessage?.collectAsStateWithLifecycle()?.value

            LaunchedEffect(uiState) {
                if (uiState is LoginState.Success) {
                    navController.navigateToHomeClearingBackStack()
                }
            }

            val socialBridge = SocialAuthHolder.bridge
            val isIos = getPlatformName() == "iOS"
            LoginScreen(
                uiState = uiState,
                versionName = appVersionName(),
                showGoogleSignIn = if (isIos) (socialBridge?.googleSignInAvailable == true) else true,
                showAppleSignIn = socialBridge?.appleSignInAvailable == true,
                defaultShowEmailForm = isIos,
                onGoogleSignInClick = {
                    val bridge = socialBridge
                    if (bridge != null && bridge.googleSignInAvailable) {
                        vm?.onSocialAuthStarted()
                        bridge.signInWithGoogle { outcome, error ->
                            vm?.onSocialAuthOutcome(outcome, error)
                        }
                    } else {
                        vm?.onGoogleSignInUnavailable()
                    }
                },
                onAppleSignInClick = {
                    val bridge = socialBridge
                    if (bridge != null && bridge.appleSignInAvailable) {
                        vm?.onSocialAuthStarted()
                        bridge.signInWithApple { outcome, error ->
                            vm?.onSocialAuthOutcome(outcome, error)
                        }
                    }
                },
                onEmailPasswordSignIn = { email, password -> vm?.signInWithEmailAndPassword(email, password) },
                onForgotPassword = { email -> vm?.sendPasswordResetEmail(email) },
                // #4424: "Criar conta" abre o cadastro, não o setup de perfil.
                onNavigateToRegister = {
                    navController.navigate(AppRoutes.REGISTER) { launchSingleTop = true }
                },
                onNavigateToMain = { navController.navigateToHomeClearingBackStack() },
                passwordResetMessage = passwordResetMessage
            )
        }

        // Cadastro por e-mail e senha (#4424). A conta é criada no Firebase Auth e o
        // documento do usuário vem da Cloud Function onUserCreated; em seguida o usuário
        // completa o perfil (PROFILE_SETUP) sem poder voltar para o cadastro/login.
        composable(AppRoutes.REGISTER) {
            var retryKey by remember { mutableIntStateOf(0) }
            key(retryKey) {
                val registerVm = koinViewModelOrNull<RegisterViewModel>()
                if (registerVm != null) {
                    val registerState by registerVm.registerState.collectAsStateWithLifecycle()
                    RegisterScreen(
                        uiState = registerState,
                        onRegisterWithEmail = { email, password, name ->
                            registerVm.registerWithEmailAndPassword(email, password, name)
                        },
                        onNavigateToLogin = { navController.popBackStack() },
                        // Chamado pelo RegisterScreen quando o estado vira Success.
                        onNavigateToMain = {
                            navController.navigate(AppRoutes.PROFILE_SETUP) {
                                popUpTo(navController.graph.id) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    )
                } else {
                    UnavailableRouteScreen(
                        title = stringResource(Res.string.auth_create_account),
                        message = stringResource(Res.string.route_register_unavailable_env),
                        onRetry = { retryKey += 1 },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Perfil setup (pós-registro / primeiro acesso)
        composable(AppRoutes.PROFILE_SETUP) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            ProfileSetupRoute(
                dataSource = dataSource,
                currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId(),
                onComplete = { navController.leaveProfileSetup() },
                onSkip = { navController.leaveProfileSetup() }
            )
        }

        // Home
        // #4425: toda ida a uma aba (Início, Jogos, Grupos, Perfil) usa
        // `navigateToTopLevel`, inclusive pelos atalhos do conteúdo, para trocar de aba
        // em vez de empilhar telas.
        composable(AppRoutes.HOME) {
            var showSubscriptionInvite by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(monetization, monetizationUi.firstWinReached, monetizationUi.adsFree) {
                if (!monetizationUi.adsFree && monetization?.takeSubscriptionInvite() == true) {
                    showSubscriptionInvite = true
                }
            }
            HomeScreen(
                onOpenWhatsNew = { navController.navigate(AppRoutes.WHATS_NEW) },
                onNavigateToGames = { navController.navigateToTopLevel(AppRoutes.GAMES) },
                onNavigateToGroups = { navController.navigateToTopLevel(AppRoutes.GROUPS) },
                onNavigateToProfile = { navController.navigateToTopLevel(AppRoutes.PROFILE) },
                onOpenProfileSetup = { navController.navigate(AppRoutes.PROFILE_SETUP) },
                onNavigateToRanking = { navController.navigate(AppRoutes.RANKING) },
                onNavigateToBadges = { navController.navigate(AppRoutes.BADGES) },
                onNavigateToLocations = { navController.navigate(AppRoutes.LOCATIONS) },
                subscriptionInvite = if (showSubscriptionInvite && !monetizationUi.adsFree) {
                    {
                        SubscriptionInviteCard(
                            onOpen = {
                                showSubscriptionInvite = false
                                navController.navigate(AppRoutes.REMOVE_ADS)
                            },
                            onDismiss = { showSubscriptionInvite = false },
                        )
                    }
                } else {
                    null
                },
            )
        }

        // Games
        composable(AppRoutes.GAMES) {
            GamesScreen(
                onGameClick = { gameId ->
                    selectedGameId = gameId
                    navController.navigate(AppRoutes.gameDetail(gameId))
                },
                onCreateGameClick = { navController.navigate(AppRoutes.CREATE_GAME) }
            )
        }

        // Criar Jogo (#4437 — G4)
        composable(AppRoutes.CREATE_GAME) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            CreateGameRoute(
                dataSource = dataSource,
                currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId(),
                selectedGroupId = selectedGroupId,
                onNavigateBack = { navController.popBackStack() },
                onGameCreated = { createdGame ->
                    selectedGameId = createdGame.id
                    navController.navigate(AppRoutes.gameDetail(createdGame.id)) {
                        popUpTo(AppRoutes.CREATE_GAME) { inclusive = true }
                    }
                }
            )
        }

        composable(AppRoutes.GAME_DETAIL) { entry ->
            val gameId = entry.arguments?.read { getStringOrNull("gameId") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            LaunchedEffect(gameId) { selectedGameId = gameId }
            GameDetailRoute(
                gameId = gameId,
                dataSource = dataSource,
                currentUserId = currentUserId,
                onNavigateBack = { navController.popBackStack() },
                onOpenPostGameReport = { game ->
                    navController.navigate(AppRoutes.postGameReport(game.id))
                },
                onOpenOwnerStats = { game ->
                    if (game.ownerId.isNotBlank()) {
                        navController.navigate(AppRoutes.ownerStats(game.ownerId))
                    }
                },
                onOpenTeamFormation = { game ->
                    navController.navigate(AppRoutes.teamFormation(game.id))
                },
                onOpenVoting = { game ->
                    navController.navigate(AppRoutes.mvpVoting(game.id))
                },
                onOpenInvitePlayers = { game ->
                    val groupId = game.groupId
                    if (!groupId.isNullOrBlank()) {
                        navController.navigate(AppRoutes.invitePlayers(groupId))
                    }
                },
                onOpenBlockedPlayers = { navController.navigate(AppRoutes.BLOCKED_PLAYERS) },
                onShareGameWhatsApp = { message ->
                    shareScope.launch {
                        platformShare?.share(
                            text = message,
                            title = "Convite da pelada"
                        )
                    }
                }
            )
        }

        composable(AppRoutes.POST_GAME_REPORT) { entry ->
            val gameId = entry.arguments?.read { getStringOrNull("gameId") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val shareTitle = stringResource(Res.string.route_post_game_share_title)
            val shareText = stringResource(Res.string.route_post_game_share_text)
            PostGameReportRoute(
                gameId = gameId,
                dataSource = dataSource,
                onNavigateBack = { navController.popBackStack() },
                onShare = {
                    shareScope.launch {
                        platformShare?.share(
                            text = shareText,
                            title = shareTitle
                        )
                    }
                }
            )
        }

        composable(AppRoutes.OWNER_STATS) { entry ->
            val ownerId = entry.arguments?.read { getStringOrNull("ownerId") }
            val statsDataSource = koinInjectOrNull<FirebaseDataSource>()
            OwnerStatsRoute(
                ownerId = ownerId,
                dataSource = statsDataSource,
                onNavigateBack = { navController.popBackStack() },
                onGameClick = { gameId ->
                    selectedGameId = gameId
                    navController.navigate(AppRoutes.gameDetail(gameId))
                }
            )
        }

        composable(AppRoutes.TEAM_FORMATION) { entry ->
            val gameId = entry.arguments?.read { getStringOrNull("gameId") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            TeamFormationRoute(
                gameId = gameId,
                dataSource = dataSource,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(AppRoutes.MVP_VOTING) { entry ->
            val gameId = entry.arguments?.read { getStringOrNull("gameId") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            MvpVotingRoute(
                gameId = gameId,
                dataSource = dataSource,
                currentUserId = currentUserId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(AppRoutes.INVITE_PLAYERS) { entry ->
            val groupId = entry.arguments?.read { getStringOrNull("groupId") }
            var retryKey by remember { mutableIntStateOf(0) }
            key(retryKey) {
                val inviteVm = koinViewModelOrNull<InviteViewModel>()
                if (inviteVm != null && !groupId.isNullOrBlank()) {
                    InvitePlayersScreen(
                        viewModel = inviteVm,
                        groupId = groupId,
                        onNavigateBack = { navController.popBackStack() }
                    )
                } else {
                    UnavailableRouteScreen(
                        title = stringResource(Res.string.route_invite_players_title),
                        message = if (groupId.isNullOrBlank()) {
                            stringResource(Res.string.route_invite_players_missing_group)
                        } else {
                            stringResource(Res.string.route_invite_players_unavailable)
                        },
                        onRetry = { retryKey += 1 },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        composable(AppRoutes.JOIN_BY_INVITE) { entry ->
            val inviteCode = entry.arguments?.read { getStringOrNull("inviteCode") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            JoinByInviteRoute(
                inviteCode = inviteCode,
                dataSource = dataSource,
                currentUserId = currentUserId,
                onJoinedGroup = { groupId ->
                    selectedGroupId = groupId
                    navController.navigate(AppRoutes.groupDetail(groupId)) {
                        popUpTo(AppRoutes.JOIN_BY_INVITE) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigateToLogin = {
                    navController.navigate(AppRoutes.LOGIN) {
                        launchSingleTop = true
                    }
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Jogadores bloqueados e denúncia com efeito no servidor (#4423 — G1)
        composable(AppRoutes.BLOCKED_PLAYERS) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            var availablePlayers by remember { mutableStateOf(emptyList<GameConfirmation>()) }
            var moderationFeedback by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(selectedGameId, dataSource) {
                val gId = selectedGameId
                if (!gId.isNullOrBlank() && dataSource != null) {
                    availablePlayers = dataSource.getGameConfirmations(gId).getOrDefault(emptyList())
                }
            }

            BlockedPlayersScreen(
                blockedPlayers = blockedPlayers,
                availablePlayers = availablePlayers,
                feedbackMessage = moderationFeedback,
                onBlockPlayer = { userId, userName, reason ->
                    val updated = blockedPlayers.filterNot { it.userId == userId } + BlockedPlayerData(
                        userId = userId,
                        userName = userName,
                        reason = reason,
                        blockedAt = null
                    )
                    blockedPlayers = updated
                    persistBlockedPlayers(preferencesService, updated)
                    shareScope.launch {
                        val currentUid = authRepository?.getCurrentUserId()
                            ?: dataSource?.getCurrentUserId().orEmpty()
                        val serverResult = dataSource?.blockUserOnServer(
                            userId = currentUid,
                            targetUserId = userId,
                            userName = userName,
                            reason = reason
                        )
                        moderationFeedback = if (serverResult?.isSuccess == true) {
                            "Jogador bloqueado e sincronizado com o servidor."
                        } else {
                            "Jogador bloqueado localmente."
                        }
                    }
                },
                onUnblockPlayer = { userId ->
                    val updated = blockedPlayers.filterNot { it.userId == userId }
                    blockedPlayers = updated
                    persistBlockedPlayers(preferencesService, updated)
                    shareScope.launch {
                        val currentUid = authRepository?.getCurrentUserId()
                            ?: dataSource?.getCurrentUserId().orEmpty()
                        dataSource?.unblockUserOnServer(
                            userId = currentUid,
                            targetUserId = userId
                        )
                        moderationFeedback = "Bloqueio removido."
                    }
                },
                onReportPlayer = { targetUserId, targetUserName, reason ->
                    val updated = blockedPlayers.filterNot { it.userId == targetUserId } + BlockedPlayerData(
                        userId = targetUserId,
                        userName = targetUserName,
                        reason = "Denúncia: $reason",
                        blockedAt = null
                    )
                    blockedPlayers = updated
                    persistBlockedPlayers(preferencesService, updated)
                    shareScope.launch {
                        val currentUid = authRepository?.getCurrentUserId()
                            ?: dataSource?.getCurrentUserId().orEmpty()
                        val reportResult = dataSource?.submitPlayerReport(
                            reporterId = currentUid,
                            targetUserId = targetUserId,
                            targetUserName = targetUserName,
                            reason = reason,
                            gameId = selectedGameId,
                            groupId = selectedGroupId
                        )
                        moderationFeedback = if (reportResult?.isSuccess == true) {
                            "Denúncia registrada no servidor e jogador bloqueado."
                        } else {
                            "Denúncia registrada localmente e jogador bloqueado."
                        }
                    }
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Groups (B12 — lista de grupos e entrada para GROUP_DETAIL)
        composable(AppRoutes.GROUPS) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            var retryKey by remember { mutableIntStateOf(0) }
            var groupsState by remember(currentUserId, dataSource, retryKey) {
                mutableStateOf<RealtimeRouteState<List<UserGroup>>>(RealtimeRouteState.Loading)
            }

            LaunchedEffect(currentUserId, dataSource, retryKey) {
                if (dataSource == null || currentUserId.isNullOrBlank()) {
                    groupsState = RealtimeRouteState.Error("Entre na sua conta para visualizar seus grupos.")
                    return@LaunchedEffect
                }
                dataSource.getUserGroupsFlow(currentUserId).collect { result ->
                    result.fold(
                        onSuccess = { groups ->
                            groupsState = RealtimeRouteState.Success(groups)
                            if (selectedGroupId.isNullOrBlank()) {
                                selectedGroupId = groups.firstOrNull()?.groupId
                            }
                        },
                        onFailure = {
                            groupsState = RealtimeRouteState.Error("Não foi possível carregar seus grupos.")
                        }
                    )
                }
            }

            when (val current = groupsState) {
                RealtimeRouteState.Loading -> RouteLoadingScreen(
                    title = stringResource(Res.string.groups_hub_title),
                    onNavigateBack = null
                )
                is RealtimeRouteState.Error -> UnavailableRouteScreen(
                    title = stringResource(Res.string.groups_hub_title),
                    message = current.message,
                    onRetry = { retryKey += 1 },
                    onNavigateBack = null
                )
                is RealtimeRouteState.Success -> {
                    GroupsHubScreen(
                        dataSource = dataSource,
                        currentUserId = currentUserId,
                        userGroups = current.data,
                        onGroupClick = { targetGroupId ->
                            selectedGroupId = targetGroupId
                            navController.navigate(AppRoutes.groupDetail(targetGroupId))
                        },
                        onCreateGameClick = { navController.navigate(AppRoutes.CREATE_GAME) },
                        onRefresh = { retryKey += 1 }
                    )
                }
            }
        }

        // Group detail (2027 — dados reais do Firestore, membros, jogos, caixa e WhatsApp com nome real)
        composable(AppRoutes.GROUP_DETAIL) { entry ->
            val routeGroupId = entry.arguments?.read { getStringOrNull("groupId") }
            val effectiveGroupId = routeGroupId?.takeIf { it.isNotBlank() } ?: selectedGroupId
            LaunchedEffect(routeGroupId) {
                if (!routeGroupId.isNullOrBlank()) {
                    selectedGroupId = routeGroupId
                }
            }
            val groupDataSource = koinInjectOrNull<FirebaseDataSource>()
            val reportPreferences = koinInjectOrNull<PreferencesService>()
            val reporterId = authRepository?.getCurrentUserId() ?: groupDataSource?.getCurrentUserId()
            val groupShareScope = rememberCoroutineScope()
            var showGroupReport by remember { mutableStateOf(false) }
            var reportGroupName by remember { mutableStateOf("") }

            GroupDetailRouteScreen(
                groupId = effectiveGroupId,
                dataSource = groupDataSource,
                currentUserId = reporterId,
                onNavigateBack = { navController.popBackStack() },
                onCreateGameClick = { targetId ->
                    selectedGroupId = targetId
                    navController.navigate(AppRoutes.CREATE_GAME)
                },
                onOpenGameDetail = { gameId ->
                    selectedGameId = gameId
                    navController.navigate(AppRoutes.gameDetail(gameId))
                },
                onOpenCashbox = { targetId ->
                    selectedGroupId = targetId
                    navController.navigate(AppRoutes.CASHBOX)
                },
                onOpenInvitePlayers = { targetId ->
                    selectedGroupId = targetId
                    navController.navigate(AppRoutes.invitePlayers(targetId))
                },
                onShareWhatsApp = { message, title ->
                    groupShareScope.launch {
                        platformShare?.share(text = message, title = title)
                    }
                },
                onReportGroupClick = { groupName ->
                    reportGroupName = groupName
                    showGroupReport = true
                }
            )
            if (showGroupReport && groupDataSource != null && !reporterId.isNullOrBlank() &&
                !effectiveGroupId.isNullOrBlank()
            ) {
                ReportDialog(
                    targetType = ReportTargetType.GROUP,
                    targetName = reportGroupName,
                    onDismiss = { showGroupReport = false },
                    onSubmit = { reason, details ->
                        reportLog(reportPreferences).submitOnce(
                            reporterId, ReportTargetType.GROUP.code, effectiveGroupId
                        ) {
                            groupDataSource.submitContentReport(
                                targetType = ReportTargetType.GROUP.code,
                                targetId = effectiveGroupId,
                                targetName = reportGroupName,
                                reason = reason,
                                groupId = effectiveGroupId,
                                details = details
                            ).isSuccess
                        }
                    }
                )
            }
        }

        // Profile (B12 — inclui pontos de entrada para Ranking, Badges e Locais)
        composable(AppRoutes.PROFILE) {
            var showLogoutDialog by remember { mutableStateOf(false) }
            var showExportUnavailableDialog by remember { mutableStateOf(false) }
            var showStatsUnavailableDialog by remember { mutableStateOf(false) }
            val profileDataSource = koinInjectOrNull<FirebaseDataSource>()
            val logoutScope = rememberCoroutineScope()
            val exportVm = koinViewModelOrNull<ExportMyDataViewModel>()
            val exportState by (exportVm?.uiState ?: remember { MutableStateFlow<ExportMyDataUiState>(ExportMyDataUiState.Idle) })
                .collectAsStateWithLifecycle()

            if (showLogoutDialog) {
                LogoutConfirmationDialog(
                    onDismiss = { showLogoutDialog = false },
                    onConfirm = {
                        showLogoutDialog = false
                        logoutScope.launch {
                            runCatching { authRepository?.logout() }
                            navController.navigateToStartClearingBackStack()
                        }
                    }
                )
            }
            if (showExportUnavailableDialog) {
                AlertDialog(
                    onDismissRequest = { showExportUnavailableDialog = false },
                    title = { Text(stringResource(Res.string.export_my_data_error_title)) },
                    text = { Text(stringResource(Res.string.export_my_data_unavailable_env)) },
                    confirmButton = {
                        TextButton(onClick = { showExportUnavailableDialog = false }) {
                            Text(stringResource(Res.string.ok))
                        }
                    }
                )
            }
            if (showStatsUnavailableDialog) {
                AlertDialog(
                    onDismissRequest = { showStatsUnavailableDialog = false },
                    title = { Text(stringResource(Res.string.route_owner_stats_title)) },
                    text = { Text(stringResource(Res.string.route_owner_stats_missing)) },
                    confirmButton = {
                        TextButton(onClick = { showStatsUnavailableDialog = false }) {
                            Text(stringResource(Res.string.ok))
                        }
                    }
                )
            }
            ExportMyDataStatusDialog(
                state = exportState,
                onDismiss = { exportVm?.dismissResult() }
            )
            // Fila de revisão de recompensas XP (FEAT_2026-11-26): entrypoint visível só
            // para admin (role == "ADMIN" no doc do usuário — gating de UX; a callable
            // `reviewHeldGameRewards` revalida o claim no backend).
            var isAdminUser by remember { mutableStateOf(false) }
            LaunchedEffect(authRepository) {
                isAdminUser = authRepository?.getCurrentUser()?.getOrNull()?.isAdmin() == true
            }
            FeatureHubScreen(
                title = stringResource(Res.string.profile_hub_title),
                body = stringResource(Res.string.profile_hub_body),
                onNavigateBack = null,
                actions = buildList {
                    addAll(
                        listOf(
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_setup),
                        description = stringResource(Res.string.profile_hub_action_setup_body),
                        icon = Icons.Filled.Person,
                        onClick = { navController.navigate(AppRoutes.PROFILE_SETUP) }
                    ),
                    FeatureHubAction(
                        label = "Ranking",
                        description = "Classificação da temporada, artilharia e XP",
                        icon = Icons.Filled.EmojiEvents,
                        onClick = { navController.navigate(AppRoutes.RANKING) }
                    ),
                    FeatureHubAction(
                        label = "Conquistas",
                        description = "Medalhas e marcos desbloqueados",
                        icon = Icons.Filled.MilitaryTech,
                        onClick = { navController.navigate(AppRoutes.BADGES) }
                    ),
                    FeatureHubAction(
                        label = "Locais",
                        description = "Quadras e campos das peladas",
                        icon = Icons.Filled.LocationOn,
                        onClick = { navController.navigate(AppRoutes.LOCATIONS) }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_stats),
                        description = stringResource(Res.string.profile_hub_action_stats_body),
                        icon = Icons.Filled.QueryStats,
                        onClick = {
                            val ownerId = authRepository?.getCurrentUserId()
                                ?: profileDataSource?.getCurrentUserId()
                            if (!ownerId.isNullOrBlank()) {
                                navController.navigate(AppRoutes.ownerStats(ownerId))
                            } else {
                                showStatsUnavailableDialog = true
                            }
                        }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_blocked),
                        description = stringResource(Res.string.profile_hub_action_blocked_body),
                        icon = Icons.Filled.Block,
                        onClick = { navController.navigate(AppRoutes.BLOCKED_PLAYERS) }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_remove_ads),
                        description = stringResource(
                            if (monetizationUi.adsFree) Res.string.profile_hub_action_remove_ads_active
                            else Res.string.profile_hub_action_remove_ads_body
                        ),
                        icon = Icons.Filled.Star,
                        onClick = { navController.navigate(AppRoutes.REMOVE_ADS) }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_theme),
                        description = stringResource(Res.string.profile_hub_action_theme_body),
                        icon = Icons.Filled.Palette,
                        onClick = { navController.navigate(AppRoutes.THEME_SETTINGS) }
                    )
                        )
                    )
                    // Fila de revisão de recompensas XP (FEAT_2026-11-26) — antes das
                    // ações de conta, só para administradores.
                    if (isAdminUser) {
                        add(
                            FeatureHubAction(
                                label = stringResource(Res.string.admin_review_queue_hub_action),
                                description = stringResource(Res.string.admin_review_queue_hub_action_body),
                                icon = Icons.Filled.AdminPanelSettings,
                                onClick = { navController.navigate(AppRoutes.ADMIN_GAME_REVIEW) }
                            )
                        )
                    }
                    addAll(
                        listOf(
                    // Conta (#4401 / #4483): exportar dados (LGPD), sair e excluir ficam no fim do hub.
                    FeatureHubAction(
                        label = if (exportState is ExportMyDataUiState.Loading) {
                            stringResource(Res.string.export_my_data_loading)
                        } else {
                            stringResource(Res.string.profile_hub_action_export_data)
                        },
                        description = stringResource(Res.string.profile_hub_action_export_data_body),
                        icon = Icons.Filled.Download,
                        onClick = {
                            if (exportVm != null) {
                                exportVm.startExport()
                            } else {
                                showExportUnavailableDialog = true
                            }
                        }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_logout),
                        description = stringResource(Res.string.profile_hub_action_logout_body),
                        icon = Icons.AutoMirrored.Filled.Logout,
                        onClick = { showLogoutDialog = true }
                    ),
                    FeatureHubAction(
                        label = stringResource(Res.string.profile_hub_action_delete_account),
                        description = stringResource(Res.string.profile_hub_action_delete_account_body),
                        icon = Icons.Filled.DeleteForever,
                        destructive = true,
                        onClick = { navController.navigate(AppRoutes.DELETE_ACCOUNT) }
                    )
                        )
                    )
                }
            )
        }

        // Exclusão de conta (#4391/#4401): confirmação dupla e logout ao final.
        composable(AppRoutes.DELETE_ACCOUNT) {
            var retryKey by remember { mutableIntStateOf(0) }
            key(retryKey) {
                val deleteVm = koinViewModelOrNull<DeleteAccountViewModel>()
                if (deleteVm != null) {
                    DeleteAccountScreen(
                        viewModel = deleteVm,
                        onNavigateBack = { navController.popBackStack() },
                        onAccountDeleted = { navController.navigateToStartClearingBackStack() },
                        onSignedOutForReauthentication = {
                            navController.navigate(AppRoutes.LOGIN) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        }
                    )
                } else {
                    UnavailableRouteScreen(
                        title = stringResource(Res.string.delete_account_title),
                        message = stringResource(Res.string.delete_account_unavailable_env),
                        onRetry = { retryKey += 1 },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Admin: fila de revisão de recompensas XP (spec FEAT_2026-11-26).
        // Entrypoint só aparece no hub de Perfil para role == "ADMIN"; o backend revalida.
        composable(AppRoutes.ADMIN_GAME_REVIEW) {
            var retryKey by remember { mutableIntStateOf(0) }
            key(retryKey) {
                val adminReviewVm = koinViewModelOrNull<AdminGameReviewQueueViewModel>()
                if (adminReviewVm != null) {
                    AdminGameReviewQueueScreen(
                        viewModel = adminReviewVm,
                        onNavigateBack = { navController.popBackStack() }
                    )
                } else {
                    UnavailableRouteScreen(
                        title = stringResource(Res.string.admin_review_queue_title),
                        message = stringResource(Res.string.admin_review_queue_unavailable_env),
                        onRetry = { retryKey += 1 },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Ranking
        composable(AppRoutes.RANKING) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val reportPreferences = koinInjectOrNull<PreferencesService>()
            val reporterId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            RankingRouteScreen(
                onNavigateBack = { navController.popBackStack() },
                currentUserId = reporterId,
                onSubmitReport = if (dataSource == null || reporterId.isNullOrBlank()) null else { targetId, targetName, reason, details ->
                    reportLog(reportPreferences).submitOnce(
                        reporterId, ReportTargetType.PLAYER.code, targetId
                    ) {
                        dataSource.submitContentReport(
                            targetType = ReportTargetType.PLAYER.code,
                            targetId = targetId,
                            targetName = targetName,
                            reason = reason,
                            details = details
                        ).isSuccess
                    }
                },
                // Depois de denunciar, a tela oferece bloquear a pessoa (mesmo bloqueio de Jogadores bloqueados).
                onBlockReported = if (dataSource == null || reporterId.isNullOrBlank()) null else { targetId, targetName ->
                    val result = dataSource.blockUserOnServer(
                        userId = reporterId,
                        targetUserId = targetId,
                        userName = targetName,
                        reason = "Denúncia"
                    )
                    if (result.isSuccess) {
                        val updated = blockedPlayers.filterNot { it.userId == targetId } + BlockedPlayerData(
                            userId = targetId,
                            userName = targetName,
                            reason = "Denúncia",
                            blockedAt = null
                        )
                        blockedPlayers = updated
                        persistBlockedPlayers(preferencesService, updated)
                    }
                    result.isSuccess
                }
            )
        }

        // Badges
        composable(AppRoutes.BADGES) {
            val badgesDataSource = koinInjectOrNull<FirebaseDataSource>()
            BadgesRouteScreen(
                currentUserId = authRepository?.getCurrentUserId() ?: badgesDataSource?.getCurrentUserId(),
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Locations
        composable(AppRoutes.LOCATIONS) {
            LocationsRouteScreen(onNavigateBack = { navController.popBackStack() })
        }

        // Cashbox
        composable(AppRoutes.CASHBOX) {
            val cashboxShareScope = rememberCoroutineScope()
            val cashboxUserId = authRepository?.getCurrentUserId()
                ?: koinInjectOrNull<FirebaseDataSource>()?.getCurrentUserId()
            CashboxRouteScreen(
                groupId = selectedGroupId,
                currentUserId = cashboxUserId,
                onNavigateBack = { navController.popBackStack() },
                onShareStatement = { message ->
                    cashboxShareScope.launch {
                        platformShare?.share(
                            text = message,
                            title = "Prestação de contas"
                        )
                    }
                }
            )
        }

        // Novidades
        composable(AppRoutes.REMOVE_ADS) {
            RemoveAdsScreen(onNavigateBack = { navController.popBackStack() })
        }

        composable(AppRoutes.WHATS_NEW) {
            WhatsNewScreen(onBack = { navController.popBackStack() })
        }

        // Tema (#4097) — Claro / Escuro / Sistema + alto contraste; persiste em NSUserDefaults.
        composable(AppRoutes.THEME_SETTINGS) {
            var retryKey by remember { mutableIntStateOf(0) }
            key(retryKey) {
                val themeVm = koinViewModelOrNull<ThemeSettingsViewModel>()
                if (themeVm != null) {
                    ThemeSettingsScreen(
                        viewModel = themeVm,
                        onNavigateBack = { navController.popBackStack() }
                    )
                } else {
                    UnavailableRouteScreen(
                        title = stringResource(Res.string.theme_settings),
                        message = stringResource(Res.string.theme_settings_unavailable_body),
                        onRetry = { retryKey += 1 },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }
        }
    }
}

private sealed interface RealtimeRouteState<out T> {
    data object Loading : RealtimeRouteState<Nothing>
    data class Success<T>(val data: T) : RealtimeRouteState<T>
    data class Error(val message: String) : RealtimeRouteState<Nothing>
}

@Composable
private fun GameDetailRoute(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onNavigateBack: () -> Unit,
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
    var actionInProgress by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var actionFeedbackIsError by remember { mutableStateOf(false) }
    val actionScope = rememberCoroutineScope()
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
        val validRewards = game.xpRewardStatus !in setOf("HELD_FOR_REVIEW", "REJECTED_BY_ADMIN")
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
            actionInProgress = actionInProgress,
            actionFeedback = actionFeedback,
            actionFeedbackIsError = actionFeedbackIsError,
            onConfirmPresence = { position ->
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Faça login para confirmar presença."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        val user = dataSource.getCurrentUser().getOrNull()
                        val result = dataSource.confirmPresence(
                            gameId = current.data.id,
                            userId = uid,
                            userName = user?.name?.ifBlank { "Jogador" } ?: "Jogador",
                            userPhoto = user?.photoUrl,
                            position = position,
                            isCasualPlayer = false
                        )
                        actionInProgress = false
                        if (result.isSuccess) {
                            MonetizationHolder.onFirstWin()
                            presenceKey += 1
                        }
                        actionFeedbackIsError = result.isFailure
                        actionFeedback = if (result.isSuccess) {
                            "Presença confirmada com sucesso!"
                        } else {
                            result.exceptionOrNull()?.message ?: "Não foi possível confirmar presença."
                        }
                    }
                }
            },
            onCancelPresence = {
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Faça login para cancelar presença."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        val result = dataSource.cancelConfirmation(current.data.id, uid)
                        actionInProgress = false
                        if (result.isSuccess) presenceKey += 1
                        actionFeedbackIsError = result.isFailure
                        actionFeedback = if (result.isSuccess) {
                            "Presença cancelada."
                        } else {
                            result.exceptionOrNull()?.message ?: "Não foi possível cancelar presença."
                        }
                    }
                }
            },
            onJoinWaitlist = { position ->
                if (dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Serviço indisponível."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        val result = dataSource.joinWaitlist(current.data.id, position)
                        actionInProgress = false
                        actionFeedbackIsError = result.isFailure
                        actionFeedback = if (result.isSuccess) {
                            val pos = result.getOrNull()?.queuePosition ?: 1
                            "Você entrou na lista de espera (posição #$pos)."
                        } else {
                            result.exceptionOrNull()?.message ?: "Não foi possível entrar na lista de espera."
                        }
                    }
                }
            },
            onLeaveWaitlist = {
                val uid = currentUserId ?: dataSource?.getCurrentUserId()
                if (uid.isNullOrBlank() || dataSource == null) {
                    actionFeedbackIsError = true
                    actionFeedback = "Serviço indisponível."
                } else {
                    actionInProgress = true
                    actionFeedback = null
                    actionFeedbackIsError = false
                    actionScope.launch {
                        val result = dataSource.leaveWaitlist(current.data.id, uid)
                        actionInProgress = false
                        actionFeedbackIsError = result.isFailure
                        actionFeedback = if (result.isSuccess) {
                            "Você saiu da lista de espera."
                        } else {
                            result.exceptionOrNull()?.message ?: "Não foi possível sair da lista de espera."
                        }
                    }
                }
            },
            onToggleListStatus = {
                if (dataSource != null) {
                    val nextStatus = if (current.data.status == GameStatus.SCHEDULED.name) {
                        GameStatus.CONFIRMED.name
                    } else {
                        GameStatus.SCHEDULED.name
                    }
                    actionInProgress = true
                    actionFeedback = null
                    actionScope.launch {
                        val result = dataSource.updateGame(current.data.id, mapOf("status" to nextStatus))
                        actionInProgress = false
                        actionFeedbackIsError = result.isFailure
                        actionFeedback = if (result.isSuccess) {
                            if (nextStatus == GameStatus.CONFIRMED.name) "Lista fechada para novas confirmações."
                            else "Lista reaberta para confirmações."
                        } else {
                            result.exceptionOrNull()?.message ?: "Não foi possível atualizar status da lista."
                        }
                    }
                }
            },
            onShareWhatsApp = {
                val game = current.data
                val msg = buildString {
                    append("⚽ *${game.locationName.ifBlank { "Pelada" }}*\n")
                    append("📅 ${game.date} às ${game.time.ifBlank { "horário a definir" }}\n")
                    if (game.locationAddress.isNotBlank()) append("📍 ${game.locationAddress}\n")
                    append("👥 Confirmados: ${maxOf(game.playersCount, confirmations.size)}/${game.maxPlayers}\n")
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

@Composable
private fun PostGameReportRoute(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    onNavigateBack: () -> Unit,
    onShare: () -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var state by remember(gameId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<PostGameReport>>(RealtimeRouteState.Loading)
    }

    // Pedido de avaliação nativo: ver o resultado de um jogo encerrado é um momento de sucesso
    // (uma vez só, 3º jogo; a regra e a marca "já pediu" ficam em ReviewPromptCoordinator).
    val reviewPreferences: PreferencesService? = koinInjectOrNull<PreferencesService>()
    val reviewCoordinator = remember(reviewPreferences) {
        reviewPreferences?.let { createReviewPromptCoordinator(it) }
    }
    LaunchedEffect(state, gameId) {
        if (!gameId.isNullOrBlank() && state is RealtimeRouteState.Success) {
            reviewCoordinator?.onSuccessMoment(eventId = gameId)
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
        val game = dataSource.getGameById(gameId).getOrNull() ?: run {
            state = RealtimeRouteState.Error(getString(Res.string.route_game_load_error))
            return@LaunchedEffect
        }
        val confirmations = dataSource.getGameConfirmations(gameId).getOrNull() ?: run {
            state = RealtimeRouteState.Error(getString(Res.string.route_confirmations_load_error))
            return@LaunchedEffect
        }
        val teams = dataSource.getGameTeams(gameId).getOrNull() ?: run {
            state = RealtimeRouteState.Error(getString(Res.string.route_teams_load_error))
            return@LaunchedEffect
        }
        state = RealtimeRouteState.Success(
            buildPostGameReport(game, confirmations, teams)
        )
    }

    when (val current = state) {
        RealtimeRouteState.Loading -> RouteLoadingScreen(
            title = stringResource(Res.string.route_post_game_report_title),
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = stringResource(Res.string.route_post_game_report_title),
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> PostGameReportScreen(
            report = current.data,
            onNavigateBack = onNavigateBack,
            onShare = onShare,
            onShareWhatsApp = onShare
        )
    }
}

private fun buildPostGameReport(
    game: Game,
    confirmations: List<GameConfirmation>,
    teams: List<Team>
): PostGameReport {
    val topScorers = confirmations
        .filter { it.goals > 0 }
        .sortedByDescending { it.goals }
        .map { it to it.goals }
    val topAssists = confirmations
        .filter { it.assists > 0 }
        .sortedByDescending { it.assists }
        .map { it to it.assists }
    return PostGameReport(
        game = game,
        confirmations = confirmations,
        teams = teams,
        mvpPlayer = confirmations.firstOrNull { it.userId == game.mvpId },
        totalGoals = confirmations.sumOf { it.goals },
        topScorers = topScorers,
        topAssists = topAssists,
        yellowCards = confirmations.sumOf { it.yellowCards },
        redCards = confirmations.sumOf { it.redCards }
    )
}

@Composable
private fun ProfileSetupRoute(
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onComplete: () -> Unit,
    onSkip: () -> Unit
) {
    var initialData by remember { mutableStateOf<ProfileSetupData?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val saveScope = rememberCoroutineScope()

    LaunchedEffect(dataSource, currentUserId) {
        if (dataSource == null || currentUserId.isNullOrBlank()) return@LaunchedEffect
        val user = dataSource.getCurrentUser().getOrNull()
            ?: dataSource.getUserById(currentUserId).getOrNull()
        if (user != null) {
            initialData = ProfileSetupData(
                name = user.name,
                nickname = user.nickname,
                preferredPosition = user.preferredPosition,
                preferredFieldTypes = user.preferredFieldTypes.map { it.name }
            )
        }
    }

    ProfileSetupScreen(
        onContinue = { data ->
            if (isSaving) return@ProfileSetupScreen
            val uid = currentUserId ?: dataSource?.getCurrentUserId()
            if (dataSource == null || uid.isNullOrBlank()) {
                errorMessage = "Não foi possível salvar o perfil: usuário não autenticado."
                return@ProfileSetupScreen
            }
            val updates = buildMap<String, Any> {
                data.name.trim().takeIf { it.isNotEmpty() }?.let { put("name", it) }
                data.nickname?.trim()?.takeIf { it.isNotEmpty() }?.let { put("nickname", it) }
                data.preferredPosition?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put("preferred_position", it)
                }
                put("preferred_field_types", data.preferredFieldTypes)
            }
            isSaving = true
            errorMessage = null
            saveScope.launch {
                val result = dataSource.updateUser(uid, updates)
                isSaving = false
                if (result.isSuccess) {
                    onComplete()
                } else {
                    errorMessage = result.exceptionOrNull()?.message
                        ?: "Não foi possível salvar seu perfil. Tente novamente."
                }
            }
        },
        onSkip = onSkip,
        initialData = initialData,
        isSaving = isSaving,
        errorMessage = errorMessage
    )
}

@Composable
private fun OwnerStatsRoute(
    ownerId: String?,
    dataSource: FirebaseDataSource?,
    onNavigateBack: () -> Unit,
    onGameClick: (String) -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var state by remember(ownerId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<OwnerStats>>(RealtimeRouteState.Loading)
    }

    LaunchedEffect(ownerId, dataSource, retryKey) {
        if (ownerId.isNullOrBlank()) {
            state = RealtimeRouteState.Error(getString(Res.string.route_owner_stats_missing))
            return@LaunchedEffect
        }
        if (dataSource == null) {
            state = RealtimeRouteState.Error(getString(Res.string.route_owner_stats_unavailable))
            return@LaunchedEffect
        }
        val groupsResult = dataSource.getUserGroups(ownerId)
        val groupGames = groupsResult.getOrNull().orEmpty().flatMap { group ->
            dataSource.getGamesByGroup(group.groupId, 50).getOrNull().orEmpty()
        }
        val confirmedResult = dataSource.getConfirmedGamesForUser(ownerId)
        val publicResult = dataSource.getPublicGames(50)

        if (groupsResult.isFailure && confirmedResult.isFailure && publicResult.isFailure) {
            state = RealtimeRouteState.Error(getString(Res.string.route_owner_stats_unavailable))
            return@LaunchedEffect
        }

        val ownerGames = (groupGames + confirmedResult.getOrNull().orEmpty() + publicResult.getOrNull().orEmpty())
            .distinctBy { it.id }
            .filter { it.ownerId == ownerId }

        state = RealtimeRouteState.Success(buildOwnerStats(ownerGames))
    }

    when (val current = state) {
        RealtimeRouteState.Loading -> OwnerStatsScreen(
            stats = OwnerStats(),
            isLoading = true,
            onNavigateBack = onNavigateBack,
            onGameClick = {}
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = stringResource(Res.string.route_owner_stats_title),
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> {
            if (current.data.totalGamesOrganized == 0) {
                UnavailableRouteScreen(
                    title = stringResource(Res.string.route_owner_stats_title),
                    message = "Nenhum jogo organizado encontrado para este organizador.",
                    onRetry = { retryKey += 1 },
                    onNavigateBack = onNavigateBack
                )
            } else {
                OwnerStatsScreen(
                    stats = current.data,
                    isLoading = false,
                    onNavigateBack = onNavigateBack,
                    onGameClick = onGameClick
                )
            }
        }
    }
}

private fun buildOwnerStats(games: List<Game>): OwnerStats {
    if (games.isEmpty()) return OwnerStats()
    val activeGames = games.filter { !it.isCancelled() && !it.isSoftDeleted }
        .ifEmpty { games }
    val sortedDesc = activeGames.sortedByDescending { "${it.date} ${it.time}" }
    val sortedAsc = activeGames.sortedBy { "${it.date} ${it.time}" }
    val gamesWithCapacity = activeGames.filter { it.maxPlayers > 0 }
    val attendanceRates = gamesWithCapacity.map {
        (it.playersCount.toDouble() / it.maxPlayers.toDouble()).coerceIn(0.0, 1.0)
    }
    val bestGame = gamesWithCapacity.maxByOrNull { it.playersCount.toDouble() / it.maxPlayers }
        ?: activeGames.maxByOrNull { it.playersCount }
    val worstGame = if (activeGames.size > 1) {
        gamesWithCapacity.minByOrNull { it.playersCount.toDouble() / it.maxPlayers }
            ?: activeGames.minByOrNull { it.playersCount }
    } else {
        null
    }
    return OwnerStats(
        totalGamesOrganized = activeGames.size,
        totalPlayersHosted = activeGames.sumOf { it.playersCount },
        averageAttendance = if (attendanceRates.isNotEmpty()) attendanceRates.average() else 0.0,
        totalRevenue = activeGames.sumOf { it.resolveExpectedPayment() * it.playersCount },
        bestAttendedGame = bestGame,
        worstAttendedGame = worstGame,
        attendanceRateTrend = sortedAsc.takeLast(10).map { game ->
            if (game.maxPlayers > 0) {
                (game.playersCount.toFloat() / game.maxPlayers.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        },
        recentGames = sortedDesc
    )
}

private sealed interface JoinInviteState {
    data object Loading : JoinInviteState
    data object RequiresLogin : JoinInviteState
    data class Error(val message: String) : JoinInviteState
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun JoinByInviteRoute(
    inviteCode: String?,
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onJoinedGroup: (String) -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateBack: () -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var state by remember(inviteCode, dataSource, currentUserId, retryKey) {
        mutableStateOf<JoinInviteState>(JoinInviteState.Loading)
    }

    LaunchedEffect(inviteCode, dataSource, currentUserId, retryKey) {
        val code = inviteCode?.trim().orEmpty()
        if (code.isEmpty()) {
            state = JoinInviteState.Error("Código de convite inválido.")
            return@LaunchedEffect
        }
        if (dataSource == null) {
            state = JoinInviteState.Error(getString(Res.string.route_invite_players_unavailable))
            return@LaunchedEffect
        }
        if (currentUserId.isNullOrBlank()) {
            state = JoinInviteState.RequiresLogin
            return@LaunchedEffect
        }
        val user = dataSource.getCurrentUser().getOrNull()
        val userName = user?.name?.ifBlank { "Jogador" } ?: "Jogador"
        val result = dataSource.joinGroupByInviteCode(
            inviteCode = code,
            userId = currentUserId,
            userName = userName,
            userPhoto = user?.photoUrl
        )
        result.fold(
            onSuccess = { groupId -> onJoinedGroup(groupId) },
            onFailure = { err ->
                state = JoinInviteState.Error(
                    err.message?.takeIf { it.isNotBlank() }
                        ?: "Não foi possível entrar no grupo com este convite."
                )
            }
        )
    }

    when (val current = state) {
        JoinInviteState.Loading -> RouteLoadingScreen(
            title = "Convite de grupo",
            onNavigateBack = onNavigateBack
        )
        JoinInviteState.RequiresLogin -> Scaffold(
            topBar = {
                AdaptiveTopBar(
                    title = "Convite de grupo",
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Faça login para entrar no grupo pelo convite.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = onNavigateToLogin) {
                        Text("Entrar")
                    }
                    OutlinedButton(onClick = onNavigateBack) {
                        Text(stringResource(Res.string.route_unavailable_back))
                    }
                }
            }
        }
        is JoinInviteState.Error -> UnavailableRouteScreen(
            title = "Convite de grupo",
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
    }
}

@Composable
private fun TeamFormationRoute(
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
    var isSavingTeams by remember { mutableStateOf(false) }
    var teamFeedback by remember { mutableStateOf<String?>(null) }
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
            onGenerateBalancedTeams = { numTeams ->
                if (dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                if (confirmedList.size < numTeams) {
                    teamFeedback = "É preciso ter pelo menos $numTeams jogadores confirmados para sortear."
                    return@TeamFormationScreen
                }
                isSavingTeams = true
                teamFeedback = null
                teamScope.launch {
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
                    val generated = buckets.mapIndexed { idx, ids ->
                        Team(
                            id = "team_${idx + 1}",
                            gameId = gameId,
                            name = "Time ${'A' + idx}",
                            color = palette.getOrElse(idx) { "Azul" },
                            playerIds = ids
                        )
                    }
                    val res = dataSource.saveTeams(gameId, generated)
                    isSavingTeams = false
                    teamFeedback = if (res.isSuccess) "Times equilibrados gerados!"
                    else res.exceptionOrNull()?.message ?: "Não foi possível salvar os times."
                }
            },
            onClearTeams = {
                if (dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                isSavingTeams = true
                teamFeedback = null
                teamScope.launch {
                    val res = dataSource.clearGameTeams(gameId)
                    isSavingTeams = false
                    teamFeedback = if (res.isSuccess) "Times limpos."
                    else res.exceptionOrNull()?.message ?: "Não foi possível limpar os times."
                }
            },
            onMovePlayer = { playerId, fromTeamId, toTeamId ->
                if (dataSource == null || gameId.isNullOrBlank()) return@TeamFormationScreen
                isSavingTeams = true
                teamFeedback = null
                teamScope.launch {
                    val updated = current.data.map { t ->
                        when (t.id) {
                            fromTeamId -> t.copy(playerIds = t.playerIds.filterNot { it == playerId })
                            toTeamId -> t.copy(playerIds = (t.playerIds + playerId).distinct())
                            else -> t
                        }
                    }
                    val res = dataSource.saveTeams(gameId, updated)
                    isSavingTeams = false
                    teamFeedback = if (res.isSuccess) "Jogador movido!"
                    else res.exceptionOrNull()?.message ?: "Não foi possível mover o jogador."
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
    onGenerateBalancedTeams: (Int) -> Unit = {},
    onClearTeams: () -> Unit = {},
    onMovePlayer: (playerId: String, fromTeamId: String, toTeamId: String) -> Unit = { _, _, _ -> },
    onRetry: () -> Unit,
    onNavigateBack: () -> Unit
) {
    var teamCount by rememberSaveable { mutableIntStateOf(2) }
    var playerToMove by remember { mutableStateOf<Pair<String, String>?>(null) }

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
                                color = MaterialTheme.colorScheme.primary,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RouteLoadingScreen(
    title: String,
    onNavigateBack: (() -> Unit)? = null
) {
    Scaffold(
        topBar = {
            if (onNavigateBack != null) {
                AdaptiveTopBar(
                    title = title,
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.cd_back)
                            )
                        }
                    }
                )
            } else {
                AdaptiveTopBar(title = title)
            }
        }
    ) { paddingValues ->
        AdaptiveContentContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun UnavailableRouteScreen(
    title: String,
    message: String,
    onRetry: () -> Unit,
    onNavigateBack: (() -> Unit)? = null
) {
    Scaffold(
        topBar = {
            if (onNavigateBack != null) {
                AdaptiveTopBar(
                    title = title,
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.cd_back)
                            )
                        }
                    }
                )
            } else {
                AdaptiveTopBar(title = title)
            }
        }
    ) { paddingValues ->
        AdaptiveContentContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            maxWidth = 640.dp,
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            // O ID interno (jogo/grupo) não aparece mais na tela: é dado técnico, não ajuda
            // o usuário e expunha identificadores do Firestore (#4401).
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            Spacer(modifier = Modifier.padding(top = 16.dp))
            // FlowRow: com Dynamic Type grande os dois botões quebram linha em vez de cortar.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(Res.string.route_unavailable_retry))
                }
                if (onNavigateBack != null) {
                    OutlinedButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(Res.string.route_unavailable_back))
                    }
                }
            }
            }
        }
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
    actionInProgress: Boolean,
    actionFeedback: String?,
    actionFeedbackIsError: Boolean = false,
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
    var selectedPosition by remember { mutableStateOf("FIELD") }
    var showCancelConfirmDialog by remember { mutableStateOf(false) }
    val confirmedPlayers = remember(confirmations) {
        confirmations.filter { it.status == ConfirmationStatus.CONFIRMED.name }
    }
    val confirmedCount = maxOf(game.playersCount, confirmedPlayers.size)
    val isGameFull = game.maxPlayers > 0 && confirmedCount >= game.maxPlayers
    val isUserConfirmed = !currentUserId.isNullOrBlank() &&
        confirmedPlayers.any { it.userId == currentUserId }
    val isOwner = !currentUserId.isNullOrBlank() &&
        (game.ownerId == currentUserId || currentUserId in game.coOrganizers)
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
                            val cents = kotlin.math.round(game.dailyPrice * 100.0).toLong()
                            add("R$ ${cents / 100},${(cents % 100).toString().padStart(2, '0')}")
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

                        if (!isUserConfirmed && userWaitlistEntry == null && !game.isFinished() && !game.isCancelled()) {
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
                            game.isFinished() -> {
                                Text(
                                    text = "Partida encerrada. Vote no Craque da Partida (MVP) e Bola Murcha!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Button(
                                    onClick = onOpenVoting,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Votar MVP e Bola Murcha")
                                }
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

/**
 * Rota para criação de jogo (#4437 — G4) no `composeApp`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateGameRoute(
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    selectedGroupId: String?,
    onNavigateBack: () -> Unit,
    onGameCreated: (Game) -> Unit
) {
    val locationRepository: LocationRepository? = koinInjectOrNull<LocationRepository>()
    var locationId by rememberSaveable { mutableStateOf("") }
    var locationName by rememberSaveable { mutableStateOf("") }
    var locationAddress by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(tomorrowIsoDate()) }
    var time by rememberSaveable { mutableStateOf("20:00") }
    var endTime by rememberSaveable { mutableStateOf("21:30") }
    var maxPlayersText by rememberSaveable { mutableStateOf("14") }
    var dailyPriceText by rememberSaveable { mutableStateOf("20.00") }
    var gameType by rememberSaveable { mutableStateOf("Society") }
    var selectedGender by rememberSaveable { mutableStateOf(GameGender.MIXED.name) }
    var selectedVisibility by rememberSaveable {
        mutableStateOf(
            if (selectedGroupId.isNullOrBlank()) GameVisibility.PUBLIC_OPEN.name
            else GameVisibility.GROUP_ONLY.name
        )
    }
    var chosenGroupId by rememberSaveable(selectedGroupId) { mutableStateOf(selectedGroupId.orEmpty()) }
    var availableGroups by remember { mutableStateOf<List<UserGroup>>(emptyList()) }
    var isGroupsLoading by remember { mutableStateOf(true) }
    var availableLocations by remember { mutableStateOf<List<Location>>(emptyList()) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(dataSource, currentUserId, locationRepository) {
        isGroupsLoading = true
        try {
            val uid = currentUserId ?: dataSource?.getCurrentUserId()
            if (dataSource != null && !uid.isNullOrBlank()) {
                val eligibleGroups = dataSource.getUserGroups(uid)
                    .getOrDefault(emptyList())
                    .filter { it.isValidForGame() }
                availableGroups = eligibleGroups
                if (eligibleGroups.none { it.groupId == chosenGroupId }) {
                    chosenGroupId = eligibleGroups.firstOrNull()?.groupId.orEmpty()
                }
            }
            if (locationRepository != null) {
                availableLocations = locationRepository.getLocationsWithPagination(limit = 20).getOrDefault(emptyList())
            }
        } finally {
            isGroupsLoading = false
        }
    }

    val isDirty = locationName.isNotBlank() || locationAddress.isNotBlank()
    val handleBack = {
        if (isDirty && !isSaving) showDiscardDialog = true else onNavigateBack()
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Descartar jogo?") },
            text = { Text("Os dados preenchidos ainda não foram salvos.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onNavigateBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Descartar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Continuar editando")
                }
            }
        )
    }

    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    val datePresets = remember(today) {
        listOf(
            "Hoje" to today.toString(),
            "Amanhã" to today.plus(1, DateTimeUnit.DAY).toString(),
            "+2 dias" to today.plus(2, DateTimeUnit.DAY).toString(),
            "+7 dias" to today.plus(7, DateTimeUnit.DAY).toString()
        )
    }
    val timePresets = remember {
        listOf(
            "19:00" to "20:30",
            "20:00" to "21:30",
            "21:00" to "22:30"
        )
    }

    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = "Criar Jogo",
                navigationIcon = {
                    IconButton(onClick = handleBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .adaptiveContentWidth(maxWidth = 680.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Agendar Nova Pelada",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )

            if (availableGroups.isNotEmpty()) {
                Text(
                    text = "Grupo",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableGroups.forEach { group ->
                        FilterChip(
                            selected = chosenGroupId == group.groupId,
                            onClick = { chosenGroupId = group.groupId },
                            label = { Text(group.groupName.ifBlank { "Grupo" }) }
                        )
                    }
                }
            } else if (!isGroupsLoading) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Text(
                        text = stringResource(Res.string.create_game_no_groups_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (availableLocations.isNotEmpty()) {
                Text(
                    text = "Quadras cadastradas",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableLocations.take(10).forEach { loc ->
                        FilterChip(
                            selected = locationId == loc.id && loc.id.isNotBlank(),
                            onClick = {
                                locationId = loc.id
                                locationName = loc.name
                                locationAddress = loc.address
                                errorMessage = null
                            },
                            label = { Text(loc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = locationName,
                onValueChange = {
                    locationName = it
                    locationId = ""
                    errorMessage = null
                },
                label = { Text("Local / Nome da quadra *") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = locationAddress,
                onValueChange = { locationAddress = it },
                label = { Text("Endereço (opcional)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text(
                text = "Data e horário",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                datePresets.forEach { (label, iso) ->
                    FilterChip(
                        selected = date == iso,
                        onClick = { date = iso },
                        label = { Text(label) }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                timePresets.forEach { (start, end) ->
                    FilterChip(
                        selected = time == start,
                        onClick = {
                            time = start
                            endTime = end
                        },
                        label = { Text("$start – $end") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it; errorMessage = null },
                    label = { Text("Data (AAAA-MM-DD)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it; errorMessage = null },
                    label = { Text("Início (HH:MM)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = endTime,
                    onValueChange = { endTime = it },
                    label = { Text("Término (HH:MM)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = maxPlayersText,
                    onValueChange = { maxPlayersText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Máx. jogadores") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            OutlinedTextField(
                value = dailyPriceText,
                onValueChange = { dailyPriceText = it },
                label = { Text("Valor por jogador (R$)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text(
                text = "Tipo de quadra",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Society", "Futsal", "Campo", "Areia").forEach { type ->
                    FilterChip(
                        selected = gameType == type,
                        onClick = { gameType = type },
                        label = { Text(type) }
                    )
                }
            }

            Text(
                text = "Categoria",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    GameGender.MIXED.name to "Misto",
                    GameGender.MALE.name to "Masculino",
                    GameGender.FEMALE.name to "Feminino"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedGender == key,
                        onClick = { selectedGender = key },
                        label = { Text(label) }
                    )
                }
            }

            Text(
                text = "Visibilidade",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    GameVisibility.GROUP_ONLY.name to "Só do grupo",
                    GameVisibility.PUBLIC_OPEN.name to "Público aberto"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedVisibility == key,
                        onClick = { selectedVisibility = key },
                        label = { Text(label) }
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .padding(12.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            Button(
                onClick = {
                    val trimmedLocation = locationName.trim()
                    val trimmedDate = date.trim()
                    val trimmedTime = time.trim()
                    val maxPlayers = maxPlayersText.trim().toIntOrNull() ?: 0
                    val dailyPrice = dailyPriceText.trim().replace(',', '.').toDoubleOrNull() ?: -1.0

                    when {
                        chosenGroupId.isBlank() || availableGroups.isEmpty() -> {
                            errorMessage = "Selecione um grupo ativo onde você seja Dono ou Administrador."
                        }
                        trimmedLocation.isEmpty() -> {
                            errorMessage = "Informe o nome do local."
                        }
                        trimmedDate.isEmpty() || trimmedTime.isEmpty() -> {
                            errorMessage = "Informe a data e o horário do jogo."
                        }
                        maxPlayers < Game.MIN_PLAYERS || maxPlayers > Game.MAX_PLAYERS -> {
                            errorMessage = "O limite de jogadores deve estar entre ${Game.MIN_PLAYERS} e ${Game.MAX_PLAYERS}."
                        }
                        dailyPrice < 0.0 -> {
                            errorMessage = "Informe um valor válido por jogador."
                        }
                        dataSource == null -> {
                            errorMessage = "Serviço Firebase indisponível neste ambiente."
                        }
                        else -> {
                            isSaving = true
                            errorMessage = null
                            scope.launch {
                                val user = dataSource.getCurrentUser().getOrNull()
                                val ownerId = currentUserId ?: user?.id.orEmpty()
                                val resolvedGroup = availableGroups.firstOrNull { it.groupId == chosenGroupId }
                                val newGame = Game(
                                    date = trimmedDate,
                                    time = trimmedTime,
                                    endTime = endTime.trim(),
                                    status = GameStatus.SCHEDULED.name,
                                    maxPlayers = maxPlayers,
                                    dailyPrice = dailyPrice,
                                    locationId = locationId,
                                    locationName = trimmedLocation,
                                    locationAddress = locationAddress.trim(),
                                    gameType = gameType,
                                    gender = selectedGender,
                                    visibility = selectedVisibility,
                                    isPublic = selectedVisibility != GameVisibility.GROUP_ONLY.name,
                                    ownerId = ownerId,
                                    ownerName = user?.name.orEmpty(),
                                    groupId = chosenGroupId.ifBlank { null },
                                    groupName = resolvedGroup?.groupName
                                )
                                val result = dataSource.createGame(newGame)
                                isSaving = false
                                result.fold(
                                    onSuccess = { created ->
                                        MonetizationHolder.onFirstWin()
                                        onGameCreated(created)
                                    },
                                    onFailure = { err ->
                                        errorMessage = err.message ?: "Erro ao criar jogo."
                                    }
                                )
                            }
                        }
                    }
                },
                enabled = !isSaving && !isGroupsLoading && availableGroups.isNotEmpty() && chosenGroupId.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.width(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Salvar e Publicar Jogo")
            }
        }
    }
}

/**
 * Rota de votação pós-jogo (MVP e Bola Murcha — #4436 G5) no `composeApp`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MvpVotingRoute(
    gameId: String?,
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    onNavigateBack: () -> Unit
) {
    var retryKey by remember { mutableIntStateOf(0) }
    var gameState by remember(gameId, dataSource, retryKey) {
        mutableStateOf<RealtimeRouteState<Pair<Game, List<GameConfirmation>>>>(RealtimeRouteState.Loading)
    }
    var selectedMvpPlayerId by remember { mutableStateOf<String?>(null) }
    var selectedWorstPlayerId by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(gameId, dataSource, retryKey) {
        if (gameId.isNullOrBlank()) {
            gameState = RealtimeRouteState.Error(getString(Res.string.route_missing_game_id))
            return@LaunchedEffect
        }
        if (dataSource == null) {
            gameState = RealtimeRouteState.Error(getString(Res.string.route_game_unavailable_env))
            return@LaunchedEffect
        }
        val game = dataSource.getGameById(gameId).getOrNull() ?: run {
            gameState = RealtimeRouteState.Error(getString(Res.string.route_game_load_error))
            return@LaunchedEffect
        }
        val confirmations = dataSource.getGameConfirmations(gameId).getOrDefault(emptyList())
        gameState = RealtimeRouteState.Success(game to confirmations)
    }

    when (val current = gameState) {
        RealtimeRouteState.Loading -> RouteLoadingScreen(
            title = stringResource(Res.string.route_mvp_voting_title),
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Error -> UnavailableRouteScreen(
            title = stringResource(Res.string.route_mvp_voting_title),
            message = current.message,
            onRetry = { retryKey += 1 },
            onNavigateBack = onNavigateBack
        )
        is RealtimeRouteState.Success -> {
            val (game, confirmations) = current.data
            val confirmedPlayers = confirmations.filter {
                it.status == ConfirmationStatus.CONFIRMED.name
            }
            val isFinished = game.status == GameStatus.FINISHED.name

            Scaffold(
                topBar = {
                    AdaptiveTopBar(
                        title = stringResource(Res.string.route_mvp_voting_title),
                        navigationIcon = {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(Res.string.cd_back)
                                )
                            }
                        }
                    )
                }
            ) { paddingValues ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .adaptiveContentWidth(maxWidth = 720.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = game.locationName.ifBlank { stringResource(Res.string.game_detail_fallback_title) },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )

                    if (!isFinished) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        ) {
                            Text(
                                text = "A votação oficial de MVP e Bola Murcha fica disponível quando o jogo está finalizado (status FINISHED). Status atual: ${game.status}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    if (confirmedPlayers.isEmpty()) {
                        Text(
                            text = "Nenhum jogador confirmado encontrado para votação nesta partida.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "${VoteCategory.MVP.emoji} ${VoteCategory.MVP.displayName} (MVP)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Column(modifier = Modifier.selectableGroup()) {
                            confirmedPlayers.forEach { player ->
                                val isSelected = selectedMvpPlayerId == player.userId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .selectable(
                                            selected = isSelected,
                                            onClick = { selectedMvpPlayerId = player.userId },
                                            role = Role.RadioButton
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = player.getDisplayName(),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = "${VoteCategory.WORST.emoji} ${VoteCategory.WORST.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Column(modifier = Modifier.selectableGroup()) {
                            confirmedPlayers.forEach { player ->
                                val isSelected = selectedWorstPlayerId == player.userId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .selectable(
                                            selected = isSelected,
                                            onClick = { selectedWorstPlayerId = player.userId },
                                            role = Role.RadioButton
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = null
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = player.getDisplayName(),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        }

                        if (!feedbackMessage.isNullOrBlank()) {
                            Text(
                                text = feedbackMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Button(
                            onClick = {
                                val voterId = currentUserId ?: dataSource?.getCurrentUserId().orEmpty()
                                if (voterId.isBlank() || dataSource == null) {
                                    feedbackMessage = "Faça login para registrar seu voto."
                                    return@Button
                                }
                                isSubmitting = true
                                feedbackMessage = null
                                scope.launch {
                                    val results = mutableListOf<Result<Unit>>()
                                    selectedMvpPlayerId?.let { mvpId ->
                                        results += dataSource.submitMvpVoteViaCallable(
                                            MVPVote(
                                                id = MVPVote.generateId(game.id, voterId, VoteCategory.MVP),
                                                gameId = game.id,
                                                voterId = voterId,
                                                votedPlayerId = mvpId,
                                                category = VoteCategory.MVP
                                            )
                                        )
                                    }
                                    selectedWorstPlayerId?.let { worstId ->
                                        results += dataSource.submitMvpVoteViaCallable(
                                            MVPVote(
                                                id = MVPVote.generateId(game.id, voterId, VoteCategory.WORST),
                                                gameId = game.id,
                                                voterId = voterId,
                                                votedPlayerId = worstId,
                                                category = VoteCategory.WORST
                                            )
                                        )
                                    }
                                    isSubmitting = false
                                    feedbackMessage = if (results.isNotEmpty() && results.all { it.isSuccess }) {
                                        "Votos registrados com sucesso!"
                                    } else {
                                        results.firstOrNull { it.isFailure }?.exceptionOrNull()?.message
                                            ?: "Não foi possível registrar os votos."
                                    }
                                }
                            },
                            enabled = !isSubmitting && isFinished &&
                                (selectedMvpPlayerId != null || selectedWorstPlayerId != null),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.width(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Confirmar Votos")
                        }
                    }
                }
            }
        }
    }
}

private data class FeatureHubAction(
    val label: String,
    val description: String,
    val icon: ImageVector,
    /** Ação destrutiva (ex.: excluir conta): ícone e rótulo em `colorScheme.error`. */
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeatureHubScreen(
    title: String,
    body: String,
    onNavigateBack: (() -> Unit)? = null,
    actions: List<FeatureHubAction>
) {
    Scaffold(
        topBar = {
            if (onNavigateBack != null) {
                AdaptiveTopBar(
                    title = title,
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(Res.string.cd_back)
                            )
                        }
                    }
                )
            } else {
                AdaptiveTopBar(title = title)
            }
        }
    ) { paddingValues ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter
        ) {
            val expandedLayout = maxWidth >= 840.dp
            val horizontalPadding = if (expandedLayout) 24.dp else 16.dp
            Column(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = stringResource(Res.string.feature_hub_actions),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )

                if (expandedLayout) {
                    actions.chunked(2).forEach { rowActions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowActions.forEach { action ->
                                FeatureHubActionButton(
                                    action = action,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowActions.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    actions.forEach { action ->
                        FeatureHubActionButton(action = action)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureHubActionButton(
    action: FeatureHubAction,
    modifier: Modifier = Modifier
) {
    val actionContentDescription = stringResource(
        Res.string.feature_hub_action_content_description,
        action.label,
        action.description
    )
    OutlinedButton(
        onClick = action.onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = actionContentDescription
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = if (action.destructive) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = action.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (action.destructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = action.description,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Troca de aba (#4425): Início, Jogos, Grupos e Perfil se comportam como abas, não como
 * telas empilhadas. Desempilha até o HOME guardando o estado da aba atual, não duplica a
 * aba de destino e restaura o estado salvo dela. Assim o gesto de voltar sai da aba para
 * o Início, em vez de percorrer todas as abas tocadas.
 *
 * O `popUpTo` usa HOME, e não `graph.findStartDestination()`: o destino inicial muda
 * (WELCOME quando não há sessão), e desempilhar até ele levaria as abas para o welcome.
 */
private fun NavHostController.navigateToTopLevel(route: String) {
    navigate(route) {
        popUpTo(AppRoutes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Entra no Início limpando a pilha de autenticação (#4425): depois do login, voltar não
 * deve reabrir welcome/onboarding/login, que ficavam embaixo do HOME.
 */
private fun NavHostController.navigateToHomeClearingBackStack() {
    navigate(AppRoutes.HOME) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Sai do setup de perfil (#4425). Aberto a partir do Início ou do Perfil, volta para a
 * tela de origem; navegar para HOME ali empilhava um segundo Início. Logo após o
 * cadastro (#4424) não há tela anterior, então entra no Início limpando a pilha.
 */
private fun NavHostController.leaveProfileSetup() {
    if (previousBackStackEntry != null) {
        popBackStack()
    } else {
        navigateToHomeClearingBackStack()
    }
}

/**
 * Volta ao início do app (welcome) limpando toda a pilha: usado após o logout e após a
 * exclusão de conta, para o gesto de voltar não reabrir telas de uma sessão encerrada.
 */
private fun NavHostController.navigateToStartClearingBackStack() {
    navigate(AppRoutes.WELCOME) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

@Composable
private fun LogoutConfirmationDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.logout_confirm_title)) },
        text = { Text(stringResource(Res.string.logout_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(Res.string.logout_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        }
    )
}

@Composable
private fun ExportMyDataStatusDialog(
    state: ExportMyDataUiState,
    onDismiss: () -> Unit
) {
    val (title, body) = when (state) {
        ExportMyDataUiState.Idle, ExportMyDataUiState.Loading -> return
        is ExportMyDataUiState.Success -> if (state.partial) {
            stringResource(Res.string.export_my_data_partial_title) to
                stringResource(Res.string.export_my_data_partial_body)
        } else {
            stringResource(Res.string.export_my_data_success_title) to
                stringResource(Res.string.export_my_data_success_body)
        }
        is ExportMyDataUiState.Error -> stringResource(Res.string.export_my_data_error_title) to when (state.reason) {
            ExportMyDataError.RATE_LIMITED -> stringResource(Res.string.export_my_data_error_rate_limited)
            ExportMyDataError.TOO_LARGE -> stringResource(Res.string.export_my_data_error_too_large)
            ExportMyDataError.GENERIC -> stringResource(Res.string.export_my_data_error_generic)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ok))
            }
        }
    )
}

private const val BLOCKED_PLAYERS_PREF_KEY = "compose_blocked_players"
private const val BLOCKED_PLAYER_ENTRY_SEPARATOR = "\u001E"
private const val BLOCKED_PLAYER_FIELD_SEPARATOR = "\u001F"

internal fun decodeBlockedPlayers(raw: String): List<BlockedPlayerData> {
    if (raw.isBlank()) return emptyList()

    return raw.split(BLOCKED_PLAYER_ENTRY_SEPARATOR)
        .mapNotNull { entry ->
            val fields = entry.split(BLOCKED_PLAYER_FIELD_SEPARATOR)
            if (fields.size < 3) return@mapNotNull null
            BlockedPlayerData(
                userId = fields[0],
                userName = fields[1],
                reason = fields[2],
                blockedAt = fields.getOrNull(3)?.toLongOrNull()
            )
        }
}

internal fun encodeBlockedPlayers(blockedPlayers: List<BlockedPlayerData>): String {
    if (blockedPlayers.isEmpty()) return ""
    return blockedPlayers.joinToString(BLOCKED_PLAYER_ENTRY_SEPARATOR) { player ->
        listOf(
            player.userId,
            player.userName,
            player.reason,
            player.blockedAt?.toString().orEmpty()
        ).joinToString(BLOCKED_PLAYER_FIELD_SEPARATOR) { value ->
            value
                .replace(BLOCKED_PLAYER_ENTRY_SEPARATOR, " ")
                .replace(BLOCKED_PLAYER_FIELD_SEPARATOR, " ")
                .replace("\n", " ")
        }
    }
}

/** Memória local das denúncias já enviadas (sem preferências, nunca marca nada e só tenta enviar). */
private fun reportLog(preferences: PreferencesService?) = ReportLog(
    getFlag = { key -> preferences?.getBoolean(key, false) ?: false },
    putFlag = { key, value -> preferences?.putBoolean(key, value) }
)

internal fun loadBlockedPlayers(preferencesService: PreferencesService?): List<BlockedPlayerData> {
    val raw = preferencesService?.getString(BLOCKED_PLAYERS_PREF_KEY, null).orEmpty()
    return decodeBlockedPlayers(raw)
}

internal fun persistBlockedPlayers(
    preferencesService: PreferencesService?,
    blockedPlayers: List<BlockedPlayerData>
) {
    if (preferencesService == null) return
    if (blockedPlayers.isEmpty()) {
        preferencesService.remove(BLOCKED_PLAYERS_PREF_KEY)
        return
    }
    preferencesService.putString(BLOCKED_PLAYERS_PREF_KEY, encodeBlockedPlayers(blockedPlayers))
}


/** Data padrão do "Criar jogo": amanhã (no fuso do aparelho), no formato AAAA-MM-DD. */
private fun tomorrowIsoDate(): String =
    Clock.System.todayIn(TimeZone.currentSystemDefault())
        .plus(1, DateTimeUnit.DAY)
        .toString()
