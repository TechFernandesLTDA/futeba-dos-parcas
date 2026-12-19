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
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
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
import com.futebadosparcas.domain.repository.LiveGameRepository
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
            val loginScope = rememberCoroutineScope()
            LoginScreen(
                uiState = uiState,
                versionName = appVersionName(),
                showGoogleSignIn = if (isIos) (socialBridge?.googleSignInAvailable == true) else true,
                showAppleSignIn = socialBridge?.appleSignInAvailable == true,
                showPasskeySignIn = socialBridge?.passkeysAvailable == true,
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
                onPasskeySignInClick = {
                    val bridge = socialBridge
                    val repo = authRepository
                    if (bridge == null || !bridge.passkeysAvailable || repo == null) {
                        vm?.onSocialAuthOutcome(
                            com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                            "Passkeys nativos indisponíveis neste ambiente."
                        )
                        return@LoginScreen
                    }
                    vm?.onSocialAuthStarted()
                    loginScope.launch {
                        val challenge = repo.generatePasskeyAuthOptions(email = null).getOrElse { err ->
                            vm?.onSocialAuthOutcome(
                                com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                                FirestoreErrorMapper.toUserMessage(err.message, "iniciar login com passkey")
                            )
                            return@launch
                        }
                        bridge.authenticateWithPasskey(challenge.optionsJson) { outcome, responseOrError ->
                            if (outcome != com.futebadosparcas.compose.auth.SocialAuthOutcome.SUCCESS) {
                                vm?.onSocialAuthOutcome(outcome, responseOrError)
                                return@authenticateWithPasskey
                            }
                            val responseJson = responseOrError.orEmpty()
                            if (responseJson.isBlank()) {
                                vm?.onSocialAuthOutcome(
                                    com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                                    "Resposta vazia da passkey."
                                )
                                return@authenticateWithPasskey
                            }
                            loginScope.launch {
                                val verified = repo.verifyPasskeyAuthentication(
                                    challengeId = challenge.challengeId,
                                    responseJson = responseJson,
                                    platform = if (isIos) "ios" else "android"
                                ).getOrElse { err ->
                                    vm?.onSocialAuthOutcome(
                                        com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                                        FirestoreErrorMapper.toUserMessage(err.message, "autenticar com passkey")
                                    )
                                    return@launch
                                }
                                if (verified.customToken.isBlank()) {
                                    vm?.onSocialAuthOutcome(
                                        com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                                        "Token de sessão ausente após validar passkey."
                                    )
                                    return@launch
                                }
                                bridge.signInWithCustomToken(verified.customToken) { tokenOutcome, tokenErr ->
                                    if (tokenOutcome == com.futebadosparcas.compose.auth.SocialAuthOutcome.SUCCESS) {
                                        vm?.onSocialAuthOutcome(tokenOutcome, null)
                                    } else {
                                        loginScope.launch {
                                            repo.signInWithCustomToken(verified.customToken).fold(
                                                onSuccess = {
                                                    vm?.onSocialAuthOutcome(
                                                        com.futebadosparcas.compose.auth.SocialAuthOutcome.SUCCESS,
                                                        null
                                                    )
                                                },
                                                onFailure = { err ->
                                                    vm?.onSocialAuthOutcome(
                                                        com.futebadosparcas.compose.auth.SocialAuthOutcome.FAILED,
                                                        tokenErr ?: err.message
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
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
                },
                onOpenVerification = { navController.navigate(AppRoutes.VERIFICATION) }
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
                onOpenLiveGame = { game ->
                    navController.navigate(AppRoutes.liveGame(game.id))
                },
                onOpenVerification = {
                    navController.navigate(AppRoutes.VERIFICATION)
                },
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

        composable(AppRoutes.LIVE_GAME) { entry ->
            val gameId = entry.arguments?.read { getStringOrNull("gameId") }
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            val liveGameRepository = koinInjectOrNull<LiveGameRepository>()
            val currentUserId = authRepository?.getCurrentUserId() ?: dataSource?.getCurrentUserId()
            LaunchedEffect(gameId) { selectedGameId = gameId }
            LiveGameRouteScreen(
                gameId = gameId,
                dataSource = dataSource,
                liveGameRepository = liveGameRepository,
                currentUserId = currentUserId,
                onNavigateBack = { navController.popBackStack() },
                onOpenTeamFormation = { targetGameId ->
                    navController.navigate(AppRoutes.teamFormation(targetGameId))
                },
                onOpenMvpVoting = { targetGameId ->
                    navController.navigate(AppRoutes.mvpVoting(targetGameId)) {
                        popUpTo(AppRoutes.LIVE_GAME) { inclusive = true }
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
                            "Bloqueio salvo localmente (${FirestoreErrorMapper.toUserMessage(serverResult?.exceptionOrNull()?.message, "sincronizar o bloqueio")})."
                        }
                    }
                },
                onUnblockPlayer = { userId ->
                    val previous = blockedPlayers
                    val updated = blockedPlayers.filterNot { it.userId == userId }
                    blockedPlayers = updated
                    persistBlockedPlayers(preferencesService, updated)
                    shareScope.launch {
                        val currentUid = authRepository?.getCurrentUserId()
                            ?: dataSource?.getCurrentUserId().orEmpty()
                        val unblockResult = dataSource?.unblockUserOnServer(
                            userId = currentUid,
                            targetUserId = userId
                        )
                        if (unblockResult == null || unblockResult.isSuccess) {
                            moderationFeedback = "Bloqueio removido."
                        } else {
                            blockedPlayers = previous
                            persistBlockedPlayers(preferencesService, previous)
                            moderationFeedback = FirestoreErrorMapper.toUserMessage(
                                unblockResult.exceptionOrNull()?.message,
                                "remover o bloqueio"
                            )
                        }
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
                            "Denúncia salva localmente (${FirestoreErrorMapper.toUserMessage(reportResult?.exceptionOrNull()?.message, "enviar a denúncia")})."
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
                        onRefresh = { retryKey += 1 },
                        onOpenVerification = { navController.navigate(AppRoutes.VERIFICATION) }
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
                        label = "Contas conectadas",
                        description = "Gerencie Google, Apple, senha e unificação de perfis",
                        icon = Icons.Filled.Link,
                        onClick = { navController.navigate(AppRoutes.CONNECTED_ACCOUNTS) }
                    ),
                    FeatureHubAction(
                        label = "Central de Segurança",
                        description = "Passkeys, 2FA TOTP, sessões, biometria e proteção pós-quântica",
                        icon = Icons.Filled.Shield,
                        onClick = { navController.navigate(AppRoutes.SECURITY_CENTER) }
                    ),
                    FeatureHubAction(
                        label = "Verificação de CPF",
                        description = "Valide seu CPF para criar grupos, jogos e unificar contas",
                        icon = Icons.Filled.Verified,
                        onClick = { navController.navigate(AppRoutes.VERIFICATION) }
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

        composable(AppRoutes.CONNECTED_ACCOUNTS) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            ConnectedAccountsRouteScreen(
                dataSource = dataSource,
                onNavigateBack = { navController.popBackStack() },
                onOpenVerification = { navController.navigate(AppRoutes.VERIFICATION) },
                onOpenSecurityCenter = { navController.navigate(AppRoutes.SECURITY_CENTER) }
            )
        }

        composable(AppRoutes.SECURITY_CENTER) {
            SecurityCenterRouteScreen(
                authRepository = authRepository,
                onNavigateBack = { navController.popBackStack() },
                onOpenConnectedAccounts = { navController.navigate(AppRoutes.CONNECTED_ACCOUNTS) }
            )
        }

        composable(AppRoutes.VERIFICATION) {
            val dataSource = koinInjectOrNull<FirebaseDataSource>()
            VerificationRouteScreen(
                dataSource = dataSource,
                onNavigateBack = { navController.popBackStack() },
                onOpenConnectedAccounts = { navController.navigate(AppRoutes.CONNECTED_ACCOUNTS) }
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

internal sealed interface RealtimeRouteState<out T> {
    data object Loading : RealtimeRouteState<Nothing>
    data class Success<T>(val data: T) : RealtimeRouteState<T>
    data class Error(val message: String) : RealtimeRouteState<Nothing>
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
    var initialData by remember(currentUserId) { mutableStateOf<ProfileSetupData?>(null) }
    var isSaving by remember(currentUserId) { mutableStateOf(false) }
    var errorMessage by remember(currentUserId) { mutableStateOf<String?>(null) }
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
                try {
                    val result = dataSource.updateUser(uid, updates)
                    if (result.isSuccess) {
                        onComplete()
                    } else {
                        errorMessage = FirestoreErrorMapper.toUserMessage(
                            result.exceptionOrNull()?.message,
                            "salvar seu perfil"
                        )
                    }
                } finally {
                    isSaving = false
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
                    FirestoreErrorMapper.toUserMessage(
                        err.message,
                        "entrar no grupo com este convite"
                    )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RouteLoadingScreen(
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
internal fun UnavailableRouteScreen(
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


