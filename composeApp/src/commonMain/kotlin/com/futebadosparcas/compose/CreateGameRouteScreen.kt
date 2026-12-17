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
import com.futebadosparcas.domain.model.Field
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
import com.futebadosparcas.domain.policy.VenueBookingPolicy
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.repository.ThemeRepository
import com.futebadosparcas.domain.firestore.GameDateTimeParser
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Rota para criação de jogo (#4437 — G4) no `composeApp`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CreateGameRoute(
    dataSource: FirebaseDataSource?,
    currentUserId: String?,
    selectedGroupId: String?,
    onNavigateBack: () -> Unit,
    onGameCreated: (Game) -> Unit,
    onOpenVerification: (() -> Unit)? = null
) {
    val locationRepository: LocationRepository? = koinInjectOrNull<LocationRepository>()
    var locationId by rememberSaveable { mutableStateOf("") }
    var locationName by rememberSaveable { mutableStateOf("") }
    var locationAddress by rememberSaveable { mutableStateOf("") }
    var fieldId by rememberSaveable { mutableStateOf("") }
    var fieldName by rememberSaveable { mutableStateOf("") }
    var availableFields by remember { mutableStateOf<List<Field>>(emptyList()) }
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
            coroutineScope {
                val groupsDeferred = if (dataSource != null && !uid.isNullOrBlank()) {
                    async {
                        dataSource.getUserGroups(uid)
                            .getOrDefault(emptyList())
                            .filter { it.isValidForGame() }
                    }
                } else {
                    null
                }
                val locationsDeferred = if (locationRepository != null) {
                    async {
                        locationRepository.getLocationsWithPagination(limit = 20)
                            .getOrDefault(emptyList())
                            .filter { VenueBookingPolicy.isVenueSelectableForGame(it.isActive, it.publicationStatus) }
                    }
                } else {
                    null
                }
                groupsDeferred?.await()?.let { eligibleGroups ->
                    availableGroups = eligibleGroups
                    if (eligibleGroups.none { it.groupId == chosenGroupId }) {
                        chosenGroupId = eligibleGroups.firstOrNull()?.groupId.orEmpty()
                    }
                }
                locationsDeferred?.await()?.let { locations ->
                    availableLocations = locations
                }
            }
        } finally {
            isGroupsLoading = false
        }
    }

    LaunchedEffect(locationId, locationRepository) {
        if (locationId.isBlank() || locationRepository == null) {
            availableFields = emptyList()
            fieldId = ""
            fieldName = ""
            return@LaunchedEffect
        }
        val activeFields = locationRepository.getFieldsByLocation(locationId)
            .getOrDefault(emptyList())
            .filter { it.isActive }
        availableFields = activeFields
        val currentOrFirst = activeFields.firstOrNull { it.id == fieldId } ?: activeFields.firstOrNull()
        fieldId = currentOrFirst?.id.orEmpty()
        fieldName = currentOrFirst?.name.orEmpty()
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
                                fieldId = ""
                                fieldName = ""
                                errorMessage = null
                            },
                            label = { Text(loc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            if (availableFields.isNotEmpty()) {
                Text(
                    text = "Quadra específica",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableFields.forEach { field ->
                        FilterChip(
                            selected = fieldId == field.id,
                            onClick = {
                                fieldId = field.id
                                fieldName = field.name
                                errorMessage = null
                            },
                            label = { Text(field.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = locationName,
                onValueChange = {
                    locationName = it
                    locationId = ""
                    fieldId = ""
                    fieldName = ""
                    availableFields = emptyList()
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
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                        if (onOpenVerification != null &&
                            (errorMessage.orEmpty().contains("CPF", ignoreCase = true) ||
                                errorMessage.orEmpty().contains("perfil", ignoreCase = true))
                        ) {
                            FilledTonalButton(
                                onClick = onOpenVerification,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("Verificar CPF Agora")
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (isSaving) return@Button
                    val trimmedLocation = locationName.trim()
                    val normalizedDate = GameDateTimeParser.normalizeDate(date)
                    val normalizedTime = GameDateTimeParser.normalizeTime(time)
                    val maxPlayers = maxPlayersText.trim().toIntOrNull() ?: 0
                    val dailyPrice = dailyPriceText.trim().replace(',', '.').toDoubleOrNull() ?: -1.0

                    when {
                        chosenGroupId.isBlank() || availableGroups.isEmpty() -> {
                            errorMessage = "Selecione um grupo ativo onde você seja Dono ou Administrador."
                        }
                        trimmedLocation.isEmpty() -> {
                            errorMessage = "Informe o nome do local."
                        }
                        date.isBlank() || time.isBlank() -> {
                            errorMessage = "Informe a data e o horário do jogo."
                        }
                        normalizedDate == null -> {
                            errorMessage = "Informe a data no formato AAAA-MM-DD (ex.: 2026-12-20)."
                        }
                        normalizedTime == null -> {
                            errorMessage = "Informe o horário no formato HH:MM (ex.: 20:00)."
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
                                try {
                                    val user = dataSource.getCurrentUser().getOrNull()
                                    val ownerId = currentUserId ?: user?.id.orEmpty()
                                    val resolvedGroup = availableGroups.firstOrNull { it.groupId == chosenGroupId }
                                    val hasResolvedVenue = locationId.isNotBlank() && fieldId.isNotBlank()
                                    val newGame = Game(
                                        date = normalizedDate,
                                        time = normalizedTime,
                                        endTime = GameDateTimeParser.normalizeTime(endTime) ?: endTime.trim(),
                                        status = GameStatus.SCHEDULED.name,
                                        maxPlayers = maxPlayers,
                                        dailyPrice = dailyPrice,
                                        locationId = if (hasResolvedVenue) locationId else "",
                                        fieldId = if (hasResolvedVenue) fieldId else "",
                                        fieldName = if (hasResolvedVenue) fieldName else "",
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
                                    result.fold(
                                        onSuccess = { created ->
                                            MonetizationHolder.onFirstWin()
                                            onGameCreated(created)
                                        },
                                        onFailure = { err ->
                                            errorMessage = FirestoreErrorMapper.toUserMessage(err.message, "criar o jogo")
                                        }
                                    )
                                } finally {
                                    isSaving = false
                                }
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


/** Data padrão do "Criar jogo": amanhã (no fuso do aparelho), no formato AAAA-MM-DD. */
private fun tomorrowIsoDate(): String =
    Clock.System.todayIn(TimeZone.currentSystemDefault())
        .plus(1, DateTimeUnit.DAY)
        .toString()
