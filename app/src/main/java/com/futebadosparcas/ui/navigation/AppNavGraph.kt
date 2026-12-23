package com.futebadosparcas.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import com.futebadosparcas.ui.theme.MotionDuration
import com.futebadosparcas.ui.theme.MotionSpring
import com.futebadosparcas.ui.theme.rememberReduceMotion
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import com.futebadosparcas.ui.about.AboutScreen
import com.futebadosparcas.ui.whatsnew.WhatsNewScreen
import com.futebadosparcas.ui.badges.BadgesScreen
import com.futebadosparcas.ui.statistics.EvolutionScreen
import com.futebadosparcas.ui.groups.CashboxScreen
import com.futebadosparcas.ui.games.CreateGameScreen
import com.futebadosparcas.ui.groups.CreateGroupScreen
import com.futebadosparcas.ui.groups.DiscoverGroupsScreen
import com.futebadosparcas.ui.developer.DeveloperScreen
import com.futebadosparcas.ui.profile.EditProfileScreen
import com.futebadosparcas.ui.locations.FieldOwnerDashboardScreen
import com.futebadosparcas.ui.games.GameDetailScreen
import com.futebadosparcas.ui.games.owner.BlockedPlayersRoute
import com.futebadosparcas.ui.games.GamesScreen
import com.futebadosparcas.ui.groups.GroupDetailScreen
import com.futebadosparcas.ui.groups.GroupWallScreen
import com.futebadosparcas.ui.groups.GroupsScreen
import com.futebadosparcas.ui.feed.SocialFeedScreen
import com.futebadosparcas.ui.home.HomeScreen
import com.futebadosparcas.ui.groups.InvitePlayersScreen
import com.futebadosparcas.ui.livegame.LiveGameScreen
import com.futebadosparcas.ui.locations.LocationDetailScreen
import com.futebadosparcas.ui.locations.LocationsMapScreen
import com.futebadosparcas.ui.locations.ManageLocationsScreen
import com.futebadosparcas.ui.game_experience.MVPVoteScreen
import com.futebadosparcas.ui.messages.ConversationScreen
import com.futebadosparcas.ui.messages.DirectMessagesScreen
import com.futebadosparcas.ui.notifications.NotificationsScreen
import com.futebadosparcas.ui.players.NearbyPlayersScreen
import com.futebadosparcas.ui.players.PlayersScreen
import com.futebadosparcas.ui.preferences.PreferencesScreen
import com.futebadosparcas.ui.profile.ProfileScreen
import com.futebadosparcas.ui.settings.GamificationSettingsScreen
import com.futebadosparcas.ui.statistics.RankingScreen
import com.futebadosparcas.ui.schedules.SchedulesScreen
import com.futebadosparcas.ui.statistics.StatisticsScreen
import com.futebadosparcas.ui.tactical.TacticalBoardScreen
import com.futebadosparcas.ui.theme.ThemeSettingsScreen
import com.futebadosparcas.ui.admin.AdminGameReviewQueueScreen
import com.futebadosparcas.ui.admin.UserManagementScreen
import com.futebadosparcas.ui.league.LeagueScreen
import com.futebadosparcas.ui.profile.LevelJourneyScreen
import com.futebadosparcas.ui.weekly.WeeklyRankingScreen
import com.futebadosparcas.ui.publicgames.PublicGamesScreen
import com.futebadosparcas.util.HapticManager
import com.futebadosparcas.util.PreferencesManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource

/**
 * Define todas as rotas da navegação do app.
 *
 * Root destinations aparecem no Bottom Navigation.
 * Demais destinos sao telas secundarias com TopBar e botao de voltar.
 */
sealed class Screen(
    val route: String,
    val isRoot: Boolean = false, // Root destinations aparecem no bottom nav
    val titleResId: Int? = null  // String resource para titulo da TopBar
) {
    // ==================== ROOT DESTINATIONS (Bottom Navigation) ====================
    data object Home : Screen("home", isRoot = true)
    data object Games : Screen("games", isRoot = true)
    // Players e League NÃO são abas da bottom nav (Home/Games/Groups/Ranking/Profile).
    // Ver rememberBottomNavItems() em MainActivityCompose.kt.
    data object Players : Screen("players")
    data object League : Screen("league")
    data object Profile : Screen("profile", isRoot = true)

    // ==================== SECONDARY DESTINATIONS ====================

    // Statistics & Rankings (Statistics agora é secundário, acessível via League)
    data object Statistics : Screen("statistics", titleResId = R.string.nav_statistics)
    // Ranking É uma aba da bottom nav: sem botão de voltar na TopBar.
    data object Ranking : Screen("ranking", isRoot = true, titleResId = R.string.fragment_statistics_text_1)
    data object Evolution : Screen("evolution", titleResId = R.string.fragment_statistics_text_2)
    data object Badges : Screen("badges", titleResId = R.string.badges_title)
    data object WeeklyRanking : Screen("weekly_ranking", titleResId = R.string.weekly_ranking)

    // Growth features
    data object SocialFeed : Screen("social_feed", titleResId = R.string.social_feed_title)
    data object NearbyPlayers : Screen("nearby_players", titleResId = R.string.nearby_players_title)
    data object DirectMessages : Screen("direct_messages", titleResId = R.string.direct_messages_title)
    data object DirectConversation : Screen("direct_conversation/{chatId}", titleResId = R.string.direct_messages_title) {
        fun createRoute(chatId: String) = "direct_conversation/${Uri.encode(chatId)}"
    }
    data object PublicGames : Screen("public_games", titleResId = R.string.public_games)

    // Game management
    data object GameDetail : Screen("game_detail/{gameId}", titleResId = R.string.game_detail) {
        fun createRoute(gameId: String) = "game_detail/$gameId"
    }
    data object CreateGame : Screen(
        "create_game?gameId={gameId}&groupId={groupId}",
        titleResId = R.string.create_game
    ) {
        fun createRoute(gameId: String? = null, groupId: String? = null): String {
            val params = buildList {
                gameId?.takeIf { it.isNotBlank() }?.let {
                    add("gameId=${Uri.encode(it)}")
                }
                groupId?.takeIf { it.isNotBlank() }?.let {
                    add("groupId=${Uri.encode(it)}")
                }
            }
            return if (params.isEmpty()) "create_game" else "create_game?${params.joinToString("&")}"
        }
    }
    data object LiveGame : Screen("live_game/{gameId}", titleResId = R.string.live_game) {
        fun createRoute(gameId: String) = "live_game/$gameId"
    }
    data object MVPVote : Screen("mvp_vote/{gameId}", titleResId = R.string.mvp_vote) {
        fun createRoute(gameId: String) = "mvp_vote/$gameId"
    }
    data object TacticalBoard : Screen("tactical_board", titleResId = R.string.tactical_board)
    data object BlockedPlayers : Screen("game/{gameId}/blocked_players", titleResId = R.string.owner_blocked_players) {
        fun createRoute(gameId: String) = "game/$gameId/blocked_players"
    }

    // Group management
    // Groups É uma aba da bottom nav: sem botão de voltar na TopBar.
    data object Groups : Screen("groups", isRoot = true, titleResId = R.string.groups)
    data object DiscoverGroups : Screen("groups/discover", titleResId = R.string.discover_groups_title)
    data object GroupDetail : Screen("group_detail/{groupId}", titleResId = R.string.group_detail) {
        fun createRoute(groupId: String) = "group_detail/$groupId"
    }
    data object CreateGroup : Screen("create_group", titleResId = R.string.create_group)
    data object InvitePlayers : Screen("invite_players/{groupId}", titleResId = R.string.invite_players) {
        fun createRoute(groupId: String) = "invite_players/$groupId"
    }
    data object Cashbox : Screen("cashbox/{groupId}", titleResId = R.string.cashbox) {
        fun createRoute(groupId: String) = "cashbox/$groupId"
    }
    data object GroupWall : Screen("group_wall/{groupId}", titleResId = R.string.group_wall_title) {
        fun createRoute(groupId: String) = "group_wall/$groupId"
    }

    // Locations
    data object LocationsMap : Screen("locations_map", titleResId = R.string.location_map_title)
    data object LocationDetail : Screen("location_detail?locationId={locationId}", titleResId = R.string.location_detail) {
        fun createRoute(locationId: String? = null) =
            if (locationId != null) "location_detail?locationId=$locationId"
            else "location_detail"
    }
    data object ManageLocations : Screen("manage_locations", titleResId = R.string.manage_locations)
    data object FieldOwnerDashboard : Screen("field_owner_dashboard", titleResId = R.string.field_owner_dashboard)

    // Profile & Settings
    data object EditProfile : Screen("edit_profile", titleResId = R.string.edit_profile)
    data object Preferences : Screen("preferences", titleResId = R.string.preferences)
    data object RemoveAds : Screen("remove_ads", titleResId = R.string.remove_ads_title)
    data object ThemeSettings : Screen("theme_settings", titleResId = R.string.theme_settings)
    data object GamificationSettings : Screen("gamification_settings", titleResId = R.string.gamification_settings)
    data object ConnectedAccounts : Screen("connected_accounts", titleResId = R.string.connected_accounts_title)
    data object SecurityCenter : Screen("security_center", titleResId = R.string.security_center_title)
    data object Developer : Screen("developer", titleResId = R.string.developer)
    data object LevelJourney : Screen("level_journey", titleResId = R.string.level_journey)
    data object About : Screen("about", titleResId = R.string.about)
    data object WhatsNew : Screen("whats_new", titleResId = R.string.whats_new_title)
    data object Schedules : Screen("schedules", titleResId = R.string.schedules)

    // Notifications
    data object Notifications : Screen("notifications", titleResId = R.string.notifications)

    // Admin
    data object UserManagement : Screen("user_management", titleResId = R.string.admin_manage_users)
    data object AdminGameReviewQueue : Screen("admin_game_review_queue", titleResId = R.string.admin_review_queue_title)
}

/**
 * Factory functions para rotas com parametros (usado em navegação)
 */
object Routes {
    fun gameDetail(gameId: String) = Screen.GameDetail.createRoute(gameId)
    fun blockedPlayers(gameId: String) = Screen.BlockedPlayers.createRoute(gameId)
    fun liveGame(gameId: String) = Screen.LiveGame.createRoute(gameId)
    fun mvpVote(gameId: String) = Screen.MVPVote.createRoute(gameId)
    fun groupDetail(groupId: String) = Screen.GroupDetail.createRoute(groupId)
    fun invitePlayers(groupId: String) = Screen.InvitePlayers.createRoute(groupId)
    fun cashbox(groupId: String) = Screen.Cashbox.createRoute(groupId)
    fun groupWall(groupId: String) = Screen.GroupWall.createRoute(groupId)
    fun socialFeed() = Screen.SocialFeed.route
    fun directConversation(chatId: String) = Screen.DirectConversation.createRoute(chatId)
}

/**
 * NavHost principal do app com todas as Screens conectadas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: String = Screen.Home.route
) {
    val context = LocalContext.current
    val hapticManager = remember { HapticManager(context) }
    val preferencesManager = remember { PreferencesManager(context) }

    // Lê preferência de reduced-motion do sistema via CompositionLocal provido pelo FutebaTheme.
    // Quando ativo, substitui slides com spring por fades simples (#2735).
    val reducedMotion = rememberReduceMotion()
    val fadeDuration = MotionDuration.getMedium(reducedMotion)

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
        enterTransition = {
            if (reducedMotion) {
                // Reduced-motion: fade simples sem slide
                if (fadeDuration == 0) EnterTransition.None
                else fadeIn(animationSpec = tween(fadeDuration))
            } else {
                fadeIn(animationSpec = MotionSpring.spatial(reducedMotion)) +
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = MotionSpring.spatial(reducedMotion)
                )
            }
        },
        exitTransition = {
            if (reducedMotion) {
                if (fadeDuration == 0) ExitTransition.None
                else fadeOut(animationSpec = tween(fadeDuration))
            } else {
                fadeOut(animationSpec = MotionSpring.spatial(reducedMotion)) +
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = MotionSpring.spatial(reducedMotion)
                )
            }
        },
        popEnterTransition = {
            if (reducedMotion) {
                if (fadeDuration == 0) EnterTransition.None
                else fadeIn(animationSpec = tween(fadeDuration))
            } else {
                fadeIn(animationSpec = MotionSpring.spatial(reducedMotion)) +
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = MotionSpring.spatial(reducedMotion)
                )
            }
        },
        popExitTransition = {
            if (reducedMotion) {
                if (fadeDuration == 0) ExitTransition.None
                else fadeOut(animationSpec = tween(fadeDuration))
            } else {
                fadeOut(animationSpec = MotionSpring.spatial(reducedMotion)) +
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = MotionSpring.spatial(reducedMotion)
                )
            }
        }
    ) {
        // ==================== ROOT DESTINATIONS (Bottom Nav) ====================

        composable(Screen.Home.route) {
            val viewModel: com.futebadosparcas.ui.home.HomeViewModel = koinViewModel()
            val onboardingViewModel: com.futebadosparcas.ui.onboarding.OnboardingViewModel = koinViewModel()
            val homeAdsController: com.futebadosparcas.monetization.AdsController = koinInject()
            val homeAdsUi by homeAdsController.uiState.collectAsStateWithLifecycle()
            // Convite único "Sem anúncios": decidido uma vez por entrada na Home (a marca de "já
            // mostrado" é gravada aqui). Quem assina com o cartão na tela deixa de vê-lo.
            var showSubscriptionInvite by androidx.compose.runtime.saveable.rememberSaveable {
                androidx.compose.runtime.mutableStateOf(homeAdsController.takeSubscriptionInvite())
            }
            HomeScreen(
                viewModel = viewModel,
                onboardingViewModel = onboardingViewModel,
                subscriptionInvite = if (showSubscriptionInvite && !homeAdsUi.adsFree) {
                    {
                        com.futebadosparcas.monetization.SubscriptionInviteCard(
                            onOpen = {
                                showSubscriptionInvite = false
                                navController.navigate(Screen.RemoveAds.route)
                            },
                            onDismiss = { showSubscriptionInvite = false },
                        )
                    }
                } else {
                    null
                },
                onGameClick = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                },
                onConfirmGame = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                },
                onProfileClick = {
                    navController.navigate(Screen.Profile.route)
                },
                onSettingsClick = {
                    navController.navigate(Screen.Preferences.route)
                },
                onNotificationsClick = {
                    navController.navigate(Screen.Notifications.route)
                },
                onGroupsClick = {
                    navController.navigate(Screen.Groups.route)
                },
                onMapClick = {
                    navController.navigate(Screen.LocationsMap.route)
                },
                onLevelJourneyClick = {
                    navController.navigate(Screen.LevelJourney.route)
                },
                onCreateGameClick = {
                    navController.navigate(Screen.CreateGame.createRoute())
                },
                onJoinGroupClick = {
                    navController.navigate(Screen.Groups.route)
                },
                onSeeAllGamesClick = {
                    navController.navigate(Screen.Games.route)
                },
                onSeeAllPublicGamesClick = {
                    navController.navigate(Screen.PublicGames.route)
                },
                onSocialFeedClick = {
                    navController.navigate(Screen.SocialFeed.route)
                },
                onNearbyPlayersClick = {
                    navController.navigate(Screen.NearbyPlayers.route)
                },
                onDirectMessagesClick = {
                    navController.navigate(Screen.DirectMessages.route)
                }
            )
        }

        composable(Screen.Games.route) {
            val viewModel: com.futebadosparcas.ui.games.GamesViewModel = koinViewModel()
            GamesScreen(
                viewModel = viewModel,
                onGameClick = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                },
                onCreateGameClick = {
                    navController.navigate(Screen.CreateGame.createRoute())
                },
                onEditGameClick = { gameId ->
                    navController.navigate(Screen.CreateGame.createRoute(gameId = gameId))
                },
                onMvpVoteClick = { gameId ->
                    navController.navigate(Screen.MVPVote.createRoute(gameId))
                },
                onTacticalBoardClick = {
                    navController.navigate(Screen.TacticalBoard.route)
                },
                onLiveGameClick = { gameId ->
                    navController.navigate(Screen.LiveGame.createRoute(gameId))
                },
                onLocationClick = { locationId ->
                    if (locationId.isNotBlank()) {
                        navController.navigate(Screen.LocationDetail.createRoute(locationId))
                    }
                },
                onBlockedPlayersClick = {
                    navController.navigate(Screen.BlockedPlayers.route)
                },
                onNotificationsClick = {
                    navController.navigate(Screen.Notifications.route)
                },
                onGroupsClick = {
                    navController.navigate(Screen.Groups.route)
                },
                onMapClick = {
                    navController.navigate(Screen.LocationsMap.route)
                }
            )
        }

        composable(Screen.SocialFeed.route) {
            SocialFeedScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenGroup = { groupId ->
                    navController.navigate(Screen.GroupDetail.createRoute(groupId))
                },
                onDiscoverGroups = {
                    navController.navigate(Screen.DiscoverGroups.route)
                }
            )
        }

        composable(Screen.NearbyPlayers.route) {
            NearbyPlayersScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenChat = { chatId ->
                    navController.navigate(Screen.DirectConversation.createRoute(chatId))
                }
            )
        }

        composable(Screen.DirectMessages.route) {
            DirectMessagesScreen(
                onNavigateBack = { navController.popBackStack() },
                onOpenChat = { chatId ->
                    navController.navigate(Screen.DirectConversation.createRoute(chatId))
                },
                onFindPlayers = {
                    navController.navigate(Screen.NearbyPlayers.route)
                }
            )
        }

        composable(
            route = Screen.DirectConversation.route,
            arguments = listOf(navArgument("chatId") { type = NavType.StringType })
        ) { backStackEntry ->
            ConversationScreen(
                chatId = backStackEntry.arguments?.getString("chatId").orEmpty(),
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Screen.Players.route) {
            val viewModel: com.futebadosparcas.ui.players.PlayersViewModel = koinViewModel()
            // O clique em jogador é tratado internamente pela PlayersScreen
            // via ModalBottomSheet (PlayerCardContent), sem callback externo.
            PlayersScreen(
                viewModel = viewModel,
                onNavigateNotifications = {
                    navController.navigate(Screen.Notifications.route)
                },
                onNavigateGroups = {
                    navController.navigate(Screen.Groups.route)
                },
                onNavigateMap = {
                    navController.navigate(Screen.LocationsMap.route)
                }
            )
        }

        composable(Screen.League.route) {
            val viewModel: com.futebadosparcas.ui.league.LeagueViewModel = koinViewModel()
            val playerCardViewModel: com.futebadosparcas.ui.player.PlayerCardViewModel = koinViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
            val availableSeasons by viewModel.availableSeasons.collectAsStateWithLifecycle()
            val selectedSeason by viewModel.selectedSeason.collectAsStateWithLifecycle()
            val selectedGender by viewModel.selectedGender.collectAsStateWithLifecycle()
            val playerCardUiState by playerCardViewModel.uiState.collectAsStateWithLifecycle()

            // Estado para ModalBottomSheet do jogador (fix #2260: migrado de Fragment)
            var selectedPlayerId by remember { mutableStateOf<String?>(null) }
            val playerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val sheetScope = rememberCoroutineScope()

            LeagueScreen(
                uiState = uiState,
                unreadCount = unreadCount,
                availableSeasons = availableSeasons,
                selectedSeason = selectedSeason,
                selectedGender = selectedGender,
                onBack = { navController.popBackStack() },
                onDivisionSelected = { viewModel.filterByDivision(it) },
                onSeasonSelected = { viewModel.selectSeason(it) },
                onGenderSelected = { viewModel.selectGender(it) },
                onRefresh = viewModel::refresh,
                onNavigateNotifications = { navController.navigate(Screen.Notifications.route) },
                onNavigateGroups = { navController.navigate(Screen.Groups.route) },
                onNavigateMap = { navController.navigate(Screen.LocationsMap.route) },
                onPlayerClick = { userId ->
                    selectedPlayerId = userId
                    playerCardViewModel.loadPlayerData(userId)
                    sheetScope.launch { playerSheetState.show() }
                }
            )

            // ModalBottomSheet Compose — substitui PlayerCardBottomSheet Fragment (#2260)
            if (selectedPlayerId != null) {
                ModalBottomSheet(
                    onDismissRequest = { selectedPlayerId = null },
                    sheetState = playerSheetState,
                    dragHandle = { BottomSheetDefaults.DragHandle() },
                ) {
                    when (val state = playerCardUiState) {
                        is com.futebadosparcas.ui.player.PlayerCardUiState.Success -> {
                            com.futebadosparcas.ui.players.PlayerCardContent(
                                user = state.user,
                                stats = state.statistics,
                                onClose = {
                                    sheetScope.launch { playerSheetState.hide() }
                                        .invokeOnCompletion { selectedPlayerId = null }
                                },
                                onShare = {},
                                canFollow = state.followState.canFollow,
                                isFollowing = state.followState.isFollowing,
                                isFollowUpdating = state.followState.isUpdating,
                                followErrorMessage = state.followState.errorMessage,
                                onToggleFollow = playerCardViewModel::toggleFollow
                            )
                        }
                        is com.futebadosparcas.ui.player.PlayerCardUiState.Loading -> {
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier
                                    .fillMaxWidth()
                                    .height(200.dp),
                                contentAlignment = androidx.compose.ui.Alignment.Center
                            ) {
                                androidx.compose.material3.CircularProgressIndicator()
                            }
                        }
                        is com.futebadosparcas.ui.player.PlayerCardUiState.Error -> {
                            selectedPlayerId = null
                        }
                    }
                }
            }
        }

        composable(Screen.Statistics.route) {
            val viewModel: com.futebadosparcas.ui.statistics.StatisticsViewModel = koinViewModel()
            StatisticsScreen(
                viewModel = viewModel,
                onNavigateToRanking = {
                    navController.navigate(Screen.Ranking.route)
                },
                onNavigateToEvolution = {
                    navController.navigate(Screen.Evolution.route)
                },
                onNavigateToLeague = {
                    navController.navigate(Screen.League.route)
                }
            )
        }

        composable(Screen.Profile.route) {
            val viewModel: com.futebadosparcas.ui.profile.ProfileViewModel = koinViewModel()
            ProfileScreen(
                viewModel = viewModel,
                onEditProfileClick = {
                    navController.navigate(Screen.EditProfile.route)
                },
                onSettingsClick = {
                    navController.navigate(Screen.Preferences.route)
                },
                onNotificationsClick = {
                    navController.navigate(Screen.Notifications.route)
                },
                onAboutClick = {
                    navController.navigate(Screen.About.route)
                },
                onSchedulesClick = {
                    navController.navigate(Screen.Schedules.route)
                },
                onLevelJourneyClick = {
                    navController.navigate(Screen.LevelJourney.route)
                },
                onUserManagementClick = {
                    navController.navigate(Screen.UserManagement.route)
                },
                onGameReviewQueueClick = {
                    navController.navigate(Screen.AdminGameReviewQueue.route)
                },
                onMyLocationsClick = {
                    navController.navigate(Screen.LocationsMap.route)
                },
                onManageLocationsClick = {
                    navController.navigate(Screen.ManageLocations.route)
                },
                onFieldOwnerDashboardClick = {
                    navController.navigate(Screen.FieldOwnerDashboard.route)
                },
                onGamificationSettingsClick = {
                    navController.navigate(Screen.GamificationSettings.route)
                },
                onConnectedAccountsClick = {
                    navController.navigate(Screen.ConnectedAccounts.route)
                },
                onDeveloperMenuClick = {
                    navController.navigate(Screen.Developer.route)
                },
                onLogoutClick = {
                    viewModel.logout()
                    // O fluxo de navegação vai detectar o logout e redirecionar para login
                    // via MainActivity que observa o estado de autenticação
                }
            )
        }

        // ==================== SECONDARY DESTINATIONS ====================

        composable(Screen.Ranking.route) {
            val viewModel: com.futebadosparcas.ui.statistics.RankingViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.Ranking.titleResId,
                // Ranking é aba da bottom nav — voltar aqui sairia do contexto da aba.
                showBackButton = false,
                onNavigateBack = { navController.popBackStack() }
            ) {
                RankingScreen(
                    viewModel = viewModel
                )
            }
        }

        composable(Screen.Evolution.route) {
            val viewModel: com.futebadosparcas.ui.statistics.RankingViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.Evolution.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                EvolutionScreen(
                    viewModel = viewModel
                )
            }
        }

        composable(Screen.Badges.route) {
            val viewModel: com.futebadosparcas.ui.badges.BadgesViewModel = koinViewModel()
            // BadgesScreen tem sua própria TopBar no Scaffold
            BadgesScreen(
                viewModel = viewModel
            )
        }

        // ==================== GAME MANAGEMENT ====================

        composable(
            route = Screen.GameDetail.route,
            arguments = listOf(navArgument("gameId") { type = NavType.StringType })
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId") ?: ""
            val viewModel: com.futebadosparcas.ui.games.GameDetailViewModel = koinViewModel()
            // GameDetailScreen tem TopBar customizada com ações - não usa SecondaryScreenWrapper
            GameDetailScreen(
                viewModel = viewModel,
                gameId = gameId,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToCreateGame = { editGameId ->
                    navController.navigate(Screen.CreateGame.createRoute(gameId = editGameId))
                },
                onNavigateToMvpVote = {
                    navController.navigate(Screen.MVPVote.createRoute(gameId))
                },
                onNavigateToLiveGame = {
                    navController.navigate(Screen.LiveGame.createRoute(gameId))
                },
                onNavigateToLocation = { locationId ->
                    navController.navigate(Screen.LocationDetail.createRoute(locationId))
                },
                onNavigateToTacticalBoard = {
                    navController.navigate(Screen.TacticalBoard.route)
                },
                onNavigateToBlockedPlayers = {
                    navController.navigate(Screen.BlockedPlayers.createRoute(gameId))
                }
            )
        }

        composable(
            route = Screen.BlockedPlayers.route,
            arguments = listOf(navArgument("gameId") { type = NavType.StringType })
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId") ?: ""
            BlockedPlayersRoute(
                gameId = gameId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CreateGame.route,
            arguments = listOf(
                navArgument("gameId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("groupId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId")
            val groupId = backStackEntry.arguments?.getString("groupId")
            val viewModel: com.futebadosparcas.ui.games.CreateGameViewModel = koinViewModel()
            // CreateGameScreen gerencia sua própria TopBar para que o botão Voltar respeite o dirty guard
            CreateGameScreen(
                gameId = gameId,
                initialGroupId = groupId,
                viewModel = viewModel,
                hapticManager = hapticManager,
                onNavigateBack = { navController.popBackStack() },
                onGameCreated = { newGameId ->
                    navController.navigate(Screen.GameDetail.createRoute(newGameId)) {
                        popUpTo(Screen.Games.route)
                    }
                }
            )
        }

        composable(
            route = Screen.LiveGame.route,
            arguments = listOf(navArgument("gameId") { type = NavType.StringType })
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId") ?: ""
            val viewModel: com.futebadosparcas.ui.livegame.LiveGameViewModel = koinViewModel()
            val statsViewModel: com.futebadosparcas.ui.livegame.LiveStatsViewModel = koinViewModel()
            val eventsViewModel: com.futebadosparcas.ui.livegame.LiveEventsViewModel = koinViewModel()
            // LiveGameScreen tem TopBar customizada com ações - não usa SecondaryScreenWrapper
            LiveGameScreen(
                viewModel = viewModel,
                statsViewModel = statsViewModel,
                eventsViewModel = eventsViewModel,
                gameId = gameId,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToVote = {
                    navController.navigate(Screen.MVPVote.createRoute(gameId))
                }
            )
        }

        composable(
            route = Screen.MVPVote.route,
            arguments = listOf(navArgument("gameId") { type = NavType.StringType })
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId") ?: ""
            val viewModel: com.futebadosparcas.ui.game_experience.MVPVoteViewModel = koinViewModel()
            // MVPVoteScreen tem sua própria TopBar no Scaffold
            MVPVoteScreen(
                viewModel = viewModel,
                gameId = gameId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Screen.TacticalBoard.route) {
            // TacticalBoardScreen tem sua própria TopBar no Scaffold
            TacticalBoardScreen(
                onBackClick = { navController.popBackStack() }
            )
        }

        // ==================== GROUP MANAGEMENT ====================

        composable(Screen.Groups.route) {
            val viewModel: com.futebadosparcas.ui.groups.GroupsViewModel = koinViewModel()
            // GroupsScreen tem sua própria TopBar no Scaffold
            GroupsScreen(
                viewModel = viewModel,
                onGroupClick = { groupId ->
                    navController.navigate(Screen.GroupDetail.createRoute(groupId))
                },
                onCreateGroupClick = {
                    navController.navigate(Screen.CreateGroup.route)
                },
                onDiscoverGroupsClick = {
                    navController.navigate(Screen.DiscoverGroups.route)
                },
                onInvitePlayersClick = { groupId ->
                    navController.navigate(Screen.InvitePlayers.createRoute(groupId))
                },
                onCashboxClick = { groupId ->
                    navController.navigate(Screen.Cashbox.createRoute(groupId))
                },
                onCreateGameInGroupClick = {
                    navController.navigate(Screen.CreateGame.createRoute(groupId = it))
                },
                onWallClick = { groupId ->
                    navController.navigate(Screen.GroupWall.createRoute(groupId))
                }
            )
        }

        composable(Screen.DiscoverGroups.route) {
            val viewModel: com.futebadosparcas.ui.groups.DiscoverGroupsViewModel = koinViewModel()
            DiscoverGroupsScreen(
                viewModel = viewModel,
                onGroupClick = { groupId ->
                    navController.navigate(Screen.GroupDetail.createRoute(groupId))
                },
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.GroupDetail.route,
            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
        ) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getString("groupId") ?: ""
            val viewModel: com.futebadosparcas.ui.groups.GroupDetailViewModel = koinViewModel()
            // GroupDetailScreen tem TopBar customizada com ações - não usa SecondaryScreenWrapper
            GroupDetailScreen(
                viewModel = viewModel,
                groupId = groupId,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToInvite = {
                    navController.navigate(Screen.InvitePlayers.createRoute(groupId))
                },
                onNavigateToCashbox = {
                    navController.navigate(Screen.Cashbox.createRoute(groupId))
                },
                onNavigateToWall = {
                    navController.navigate(Screen.GroupWall.createRoute(groupId))
                },
                onNavigateToCreateGame = {
                    navController.navigate(Screen.CreateGame.createRoute(groupId = groupId))
                }
            )
        }

        composable(Screen.CreateGroup.route) {
            val viewModel: com.futebadosparcas.ui.groups.GroupsViewModel = koinViewModel()
            // CreateGroupScreen tem TopBar customizada com ícone Close - não usa SecondaryScreenWrapper
            CreateGroupScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onGroupCreated = { newGroupId ->
                    navController.navigate(Screen.GroupDetail.createRoute(newGroupId)) {
                        popUpTo(Screen.Groups.route)
                    }
                }
            )
        }

        composable(
            route = Screen.InvitePlayers.route,
            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
        ) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getString("groupId") ?: ""
            val viewModel: com.futebadosparcas.ui.groups.InviteViewModel = koinViewModel()
            // InvitePlayersScreen tem sua própria TopBar no Scaffold
            InvitePlayersScreen(
                viewModel = viewModel,
                groupId = groupId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.Cashbox.route,
            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
        ) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getString("groupId") ?: ""
            val viewModel: com.futebadosparcas.ui.groups.CashboxViewModel = koinViewModel()
            // CashboxScreen tem TopBar customizada com filtros/relatórios - não usa SecondaryScreenWrapper
            CashboxScreen(
                viewModel = viewModel,
                groupId = groupId,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.GroupWall.route,
            arguments = listOf(navArgument("groupId") { type = NavType.StringType })
        ) { backStackEntry ->
            val groupId = backStackEntry.arguments?.getString("groupId") ?: ""
            val groupDetailViewModel: com.futebadosparcas.ui.groups.GroupDetailViewModel = koinViewModel()
            val uiState by groupDetailViewModel.uiState.collectAsStateWithLifecycle()
            val myRole = (uiState as? com.futebadosparcas.ui.groups.GroupDetailUiState.Success)?.myRole
            val isMember = myRole != null
            val isAdmin = myRole == com.futebadosparcas.data.model.GroupMemberRole.OWNER ||
                myRole == com.futebadosparcas.data.model.GroupMemberRole.ADMIN

            LaunchedEffect(groupId) {
                groupDetailViewModel.loadGroup(groupId)
            }

            GroupWallScreen(
                groupId = groupId,
                canPost = isMember,
                canManage = isAdmin,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // ==================== LOCATIONS ====================

        composable(Screen.LocationsMap.route) {
            val viewModel: com.futebadosparcas.ui.locations.LocationsMapViewModel = koinViewModel()
            LocationsMapScreen(
                viewModel = viewModel,
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.LocationDetail.route,
            arguments = listOf(navArgument("locationId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            })
        ) { backStackEntry ->
            val locationId = backStackEntry.arguments?.getString("locationId")
            val viewModel: com.futebadosparcas.ui.locations.LocationDetailViewModel = koinViewModel()
            // Carrega o local existente se locationId foi fornecido
            LaunchedEffect(locationId) {
                if (locationId != null) {
                    viewModel.loadLocation(locationId)
                }
            }
            // LocationDetailScreen tem sua própria TopBar no Scaffold
            LocationDetailScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onCreateGroupClick = { navController.navigate(Screen.CreateGroup.route) }
            )
        }

        composable(Screen.ManageLocations.route) {
            val viewModel: com.futebadosparcas.ui.locations.ManageLocationsViewModel = koinViewModel()
            // ManageLocationsScreen tem sua própria TopBar no Scaffold
            ManageLocationsScreen(
                viewModel = viewModel,
                onLocationClick = { locationId ->
                    navController.navigate(Screen.LocationDetail.createRoute(locationId))
                },
                onCreateLocationClick = {
                    navController.navigate(Screen.LocationDetail.createRoute())
                },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Screen.FieldOwnerDashboard.route) {
            val viewModel: com.futebadosparcas.ui.locations.FieldOwnerDashboardViewModel = koinViewModel()
            // FieldOwnerDashboardScreen tem sua própria TopBar no Scaffold
            FieldOwnerDashboardScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToLocation = { locationId ->
                    navController.navigate(Screen.LocationDetail.createRoute(locationId))
                },
                onNavigateToAddLocation = {
                    navController.navigate(Screen.LocationDetail.createRoute())
                }
            )
        }

        // ==================== PROFILE & SETTINGS ====================

        composable(Screen.EditProfile.route) {
            // FIX: Verificar se Profile está no back stack antes de tentar compartilhar ViewModel
            val parentEntry = remember(navController.currentBackStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Profile.route) }.getOrNull()
            }
            val viewModel: com.futebadosparcas.ui.profile.ProfileViewModel = if (parentEntry != null) {
                koinViewModel(viewModelStoreOwner = remember { parentEntry })
            } else {
                koinViewModel()
            }
            // EditProfileScreen tem sua própria TopBar no Scaffold
            EditProfileScreen(
                viewModel = viewModel,
                preferencesManager = preferencesManager,
                onBackClick = { navController.popBackStack() },
                onProfileUpdated = {
                    // Navegar de volta para a tela de perfil após salvar
                    navController.popBackStack()
                }
            )
        }

        composable(Screen.Preferences.route) {
            val preferencesViewModel: com.futebadosparcas.ui.preferences.PreferencesViewModel = koinViewModel()
            val themeViewModel: com.futebadosparcas.ui.theme.ThemeViewModel = koinViewModel()
            val exportViewModel: com.futebadosparcas.ui.about.ExportMyDataViewModel = koinViewModel()
            val exportState by exportViewModel.uiState.collectAsStateWithLifecycle()
            val adsController: com.futebadosparcas.monetization.AdsController = koinInject()
            val adsUi by adsController.uiState.collectAsStateWithLifecycle()
            SecondaryScreenWrapper(
                titleResId = Screen.Preferences.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                PreferencesScreen(
                    preferencesViewModel = preferencesViewModel,
                    themeViewModel = themeViewModel,
                    preferencesManager = preferencesManager,
                    onNavigateToThemeSettings = {
                        navController.navigate(Screen.ThemeSettings.route)
                    },
                    onNavigateToDeveloper = {
                        navController.navigate(Screen.Developer.route)
                    },
                    onNavigateToRemoveAds = {
                        navController.navigate(Screen.RemoveAds.route)
                    },
                    onNavigateToSecurityCenter = {
                        navController.navigate(Screen.SecurityCenter.route)
                    },
                    showRemoveAds = com.futebadosparcas.domain.monetization.AdsGate.shouldOfferRemoveAds(
                        adsFree = adsUi.adsFree,
                        unitConfigured = com.futebadosparcas.monetization.AdsConfig.unitConfigured
                    ),
                    adsFree = adsUi.adsFree,
                    exportState = exportState,
                    exportSuggestedFileName = exportViewModel::suggestedFileName,
                    onExportFileChosen = exportViewModel::onFileChosen,
                    onExportPickerUnavailable = exportViewModel::onPickerUnavailable,
                    onDismissExportResult = exportViewModel::dismissResult
                )
            }
        }

        composable(Screen.RemoveAds.route) {
            val removeAdsViewModel: com.futebadosparcas.monetization.RemoveAdsViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.RemoveAds.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                com.futebadosparcas.monetization.RemoveAdsScreen(viewModel = removeAdsViewModel)
            }
        }

        composable(Screen.Developer.route) {
            val viewModel: com.futebadosparcas.ui.developer.DeveloperViewModel = koinViewModel()
            // DeveloperScreen NÃO tem TopBar própria - precisa do wrapper
            SecondaryScreenWrapper(
                titleResId = Screen.Developer.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                DeveloperScreen(viewModel = viewModel)
            }
        }

        composable(Screen.ThemeSettings.route) {
            val viewModel: com.futebadosparcas.ui.theme.ThemeViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.ThemeSettings.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                ThemeSettingsScreen(
                    viewModel = viewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.GamificationSettings.route) {
            val viewModel: com.futebadosparcas.ui.settings.SettingsViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.GamificationSettings.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                GamificationSettingsScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.ConnectedAccounts.route) {
            val viewModel: com.futebadosparcas.ui.settings.ConnectedAccountsViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.ConnectedAccounts.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                com.futebadosparcas.ui.settings.ConnectedAccountsScreen(
                    viewModel = viewModel,
                    onOpenSecurityCenter = {
                        navController.navigate(Screen.SecurityCenter.route)
                    }
                )
            }
        }

        composable(Screen.SecurityCenter.route) {
            val viewModel: com.futebadosparcas.ui.settings.SecurityCenterViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.SecurityCenter.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                com.futebadosparcas.ui.settings.SecurityCenterScreen(
                    viewModel = viewModel
                )
            }
        }

        composable(Screen.LevelJourney.route) {
            // FIX: Verificar se Profile está no back stack antes de tentar compartilhar ViewModel
            // O remember com NavBackStackEntry garante reavaliação durante recomposição
            val parentEntry = remember(navController.currentBackStackEntry) {
                runCatching { navController.getBackStackEntry(Screen.Profile.route) }.getOrNull()
            }
            val viewModel: com.futebadosparcas.ui.profile.ProfileViewModel = if (parentEntry != null) {
                koinViewModel(viewModelStoreOwner = remember { parentEntry })
            } else {
                // Profile não está no back stack - criar instância própria
                koinViewModel()
            }
            // LevelJourneyScreen tem sua própria TopBar no Scaffold
            LevelJourneyScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Screen.About.route) {
            val context = LocalContext.current
            val androidAuthRepo: com.futebadosparcas.data.repository.AuthRepository = koinInject()
            val deleteViewModel: com.futebadosparcas.ui.about.DeleteAccountViewModel = koinViewModel()
            val deleteState by deleteViewModel.uiState.collectAsStateWithLifecycle()
            // #4483: baixar meus dados (LGPD art. 18, V)
            val exportViewModel: com.futebadosparcas.ui.about.ExportMyDataViewModel = koinViewModel()
            val exportState by exportViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(deleteState.deleted) {
                if (deleteState.deleted) {
                    val intent = android.content.Intent(context, com.futebadosparcas.ui.auth.LoginActivityCompose::class.java)
                    intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                    context.startActivity(intent)
                }
            }

            SecondaryScreenWrapper(
                titleResId = Screen.About.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                AboutScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onDeleteAccount = { deleteViewModel.deleteAccount() },
                    deleteState = deleteState,
                    onReauthWithPassword = deleteViewModel::reauthenticateWithPassword,
                    onReauthWithGoogleToken = deleteViewModel::reauthenticateWithGoogle,
                    onReauthGoogleFailed = deleteViewModel::onGoogleCredentialFailed,
                    onReauthWithApple = deleteViewModel::reauthenticateWithApple,
                    onDismissReauth = deleteViewModel::dismissReauth,
                    onDismissBlockingGroups = deleteViewModel::dismissBlockingGroups,
                    onDismissDeleteError = deleteViewModel::dismissError,
                    exportState = exportState,
                    exportSuggestedFileName = exportViewModel::suggestedFileName,
                    onExportFileChosen = exportViewModel::onFileChosen,
                    onExportPickerUnavailable = exportViewModel::onPickerUnavailable,
                    onDismissExportResult = exportViewModel::dismissResult,
                    onNavigateToWhatsNew = { navController.navigate(Screen.WhatsNew.route) },
                    onLogout = {
                        androidAuthRepo.logout()
                        val intent = android.content.Intent(context, com.futebadosparcas.ui.auth.LoginActivityCompose::class.java)
                        intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                        context.startActivity(intent)
                    }
                )
            }
        }

        // Tela "Novidades" (spec feat-2026-05-22 — Fase E)
        composable(Screen.WhatsNew.route) {
            val viewModel: com.futebadosparcas.ui.whatsnew.WhatsNewViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.WhatsNew.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                WhatsNewScreen(viewModel = viewModel)
            }
        }

        composable(Screen.Schedules.route) {
            val viewModel: com.futebadosparcas.ui.schedules.SchedulesViewModel = koinViewModel()
            SecondaryScreenWrapper(
                titleResId = Screen.Schedules.titleResId,
                onNavigateBack = { navController.popBackStack() }
            ) {
                SchedulesScreen(viewModel = viewModel)
            }
        }

        // ==================== NOTIFICATIONS ====================

        composable(Screen.Notifications.route) {
            val viewModel: com.futebadosparcas.ui.notifications.NotificationsViewModel = koinViewModel()
            // NotificationsScreen tem TopBar customizada com badge e menu - não usa SecondaryScreenWrapper
            NotificationsScreen(
                viewModel = viewModel,
                onNavigateToGame = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                },
                onNavigateToGroup = { groupId ->
                    navController.navigate(Screen.GroupDetail.createRoute(groupId))
                },
                onBackClick = { navController.popBackStack() }
            )
        }

        // ==================== ADMIN ====================

        composable(Screen.UserManagement.route) {
            val viewModel: com.futebadosparcas.ui.admin.UserManagementViewModel = koinViewModel()
            // UserManagementScreen tem TopBar customizada - não usa SecondaryScreenWrapper
            UserManagementScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Fila de revisão de recompensas XP (admin) — spec FEAT_2026-11-26_admin-revisao-xp-apps.md
        composable(Screen.AdminGameReviewQueue.route) {
            val viewModel: com.futebadosparcas.ui.admin.AdminGameReviewQueueViewModel = koinViewModel()
            // TopBar customizada com filtros — não usa SecondaryScreenWrapper
            AdminGameReviewQueueScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenGameDetail = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                }
            )
        }

        // ==================== GROWTH FEATURES ====================

        composable(Screen.WeeklyRanking.route) {
            WeeklyRankingScreen(
                onPlayerClick = { /* profile detail not yet available on Android */ },
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(Screen.PublicGames.route) {
            PublicGamesScreen(
                onBackClick = { navController.popBackStack() },
                onGameClick = { gameId ->
                    navController.navigate(Screen.GameDetail.createRoute(gameId))
                }
            )
        }
    }
}

/**
 * Wrapper para telas secundárias com TopBar e botão de voltar.
 * Usado para telas que não são root destinations do Bottom Nav.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecondaryScreenWrapper(
    titleResId: Int?,
    onNavigateBack: () -> Unit,
    showBackButton: Boolean = true,
    content: @Composable () -> Unit
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    titleResId?.let { resId ->
                        Text(
                            text = stringResource(resId),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    }
                },
                // Usa surface/onSurface (não primary/onPrimary) para garantir
                // contraste WCAG AA do ícone de voltar com qualquer cor seed
                // customizada pelo usuário (#2187).
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            content()
        }
    }
}

/**
 * Placeholder screen para telas que ainda não foram extraídas dos Fragments.
 */
@Composable
private fun PlaceholderScreen(name: String) {
    androidx.compose.material3.Text(
        text = stringResource(R.string.screen_under_development, name),
        style = androidx.compose.material3.MaterialTheme.typography.bodyLarge
    )
}
