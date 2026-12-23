package com.futebadosparcas.di.koin

import android.content.Context
import com.futebadosparcas.data.auth.PendingAccountMergeStore
import com.futebadosparcas.data.repository.AuthRepository as AndroidAuthRepository
import com.futebadosparcas.data.repository.GroupRepository as AndroidGroupRepository
import com.futebadosparcas.ui.admin.AdminGameReviewQueueViewModel
import com.futebadosparcas.ui.admin.UserManagementViewModel
import com.futebadosparcas.ui.auth.LoginViewModel
import com.futebadosparcas.ui.auth.RegisterViewModel
import com.futebadosparcas.ui.onboarding.CpfVerificationViewModel
import com.futebadosparcas.ui.onboarding.PhoneVerificationViewModel
import com.futebadosparcas.ui.badges.BadgesViewModel
import com.futebadosparcas.ui.developer.DeveloperViewModel
import com.futebadosparcas.ui.game_experience.MVPVoteViewModel
import com.futebadosparcas.ui.game_experience.VoteResultViewModel
import com.futebadosparcas.ui.games.CreateGameViewModel
import com.futebadosparcas.ui.games.FieldSelectionViewModel
import com.futebadosparcas.ui.games.GameDetailViewModel
import com.futebadosparcas.ui.games.owner.BlockedPlayersViewModel
import com.futebadosparcas.ui.games.GamesViewModel
import com.futebadosparcas.ui.games.LocationSelectionViewModel
import com.futebadosparcas.ui.games.venue.FirestoreProfileCitySource
import com.futebadosparcas.ui.games.venue.LastVenueCityStore
import com.futebadosparcas.ui.games.venue.PreferencesLastVenueCityStore
import com.futebadosparcas.ui.games.venue.ProfileCitySource
import com.futebadosparcas.ui.games.venue.VenueCatalog
import com.futebadosparcas.ui.games.LocationSelectorViewModel
import com.futebadosparcas.ui.games.teamformation.TeamFormationViewModel
import com.futebadosparcas.ui.groups.CashboxViewModel
import com.futebadosparcas.ui.groups.DiscoverGroupsViewModel
import com.futebadosparcas.ui.groups.GameSummonViewModel
import com.futebadosparcas.ui.groups.JoinRequestViewModel
import com.futebadosparcas.ui.groups.GroupDetailViewModel
import com.futebadosparcas.ui.groups.GroupWallViewModel
import com.futebadosparcas.ui.groups.GroupsViewModel
import com.futebadosparcas.ui.groups.InviteViewModel
import com.futebadosparcas.ui.home.HomeViewModel
import com.futebadosparcas.ui.league.LeagueViewModel
import com.futebadosparcas.ui.livegame.LiveEventsViewModel
import com.futebadosparcas.ui.livegame.LiveGameViewModel
import com.futebadosparcas.ui.livegame.LiveStatsViewModel
import com.futebadosparcas.ui.locations.FieldOwnerDashboardViewModel
import com.futebadosparcas.ui.locations.LocationDetailViewModel
import com.futebadosparcas.ui.locations.LocationsMapViewModel
import com.futebadosparcas.ui.locations.ManageLocationsViewModel
import com.futebadosparcas.ui.map.PublicGamesMapViewModel
import com.futebadosparcas.ui.messages.ConversationViewModel
import com.futebadosparcas.ui.messages.DirectMessagesViewModel
import com.futebadosparcas.ui.notifications.NotificationsViewModel
import com.futebadosparcas.ui.payments.PaymentViewModel
import com.futebadosparcas.ui.player.PlayerCardViewModel
import com.futebadosparcas.ui.players.PlayersViewModel
import com.futebadosparcas.ui.preferences.PreferencesViewModel
import com.futebadosparcas.ui.profile.ProfileViewModel
import com.futebadosparcas.ui.schedules.SchedulesViewModel
import com.futebadosparcas.ui.search.GlobalSearchViewModel
import com.futebadosparcas.ui.settings.SettingsViewModel
import com.futebadosparcas.ui.statistics.RankingViewModel
import com.futebadosparcas.ui.statistics.StatisticsViewModel
import com.futebadosparcas.ui.theme.ThemeViewModel
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val viewModelKoinModule = module {

    viewModel {
        HomeViewModel(
            gameRepository = get(),
            userRepository = get(),
            observeUnreadCountUseCase = get(),
            gamificationRepository = get(),
            statisticsRepository = get(),
            activityRepository = get(),
            gameConfirmationRepository = get(),
            connectivityMonitor = get(),
            savedStateHandle = get(),
            sharedCache = get(),
            prefetchService = get()
        )
    }

    viewModel {
        GamesViewModel(
            gameRepository = get(),
            observeUnreadCountUseCase = get(),
            confirmationUseCase = get(),
            savedStateHandle = get()
        )
    }

    viewModel {
        PlayersViewModel(
            userRepository = get(),
            statisticsRepository = get(),
            groupRepository = get(),
            inviteRepository = get(),
            observeUnreadCountUseCase = get(),
            savedStateHandle = get()
        )
    }

    viewModel {
        LeagueViewModel(
            gamificationRepository = get(),
            authRepository = get(),
            firestore = get(),
            observeUnreadCountUseCase = get()
        )
    }

    viewModel {
        ProfileViewModel(
            userRepository = get(),
            authRepository = get<AndroidAuthRepository>(),
            gameRepository = get(),
            liveGameRepository = get(),
            gamificationRepository = get(),
            statisticsRepository = get(),
            locationRepository = get(),
            observeUnreadCountUseCase = get(),
            preferencesManager = get(),
            profilePhotoDataSource = get(),
            firestore = get(),
            auth = get()
        )
    }

    viewModel {
        StatisticsViewModel(
            statisticsRepository = get(),
            userRepository = get(),
            context = androidContext()
        )
    }

    viewModel {
        RankingViewModel(
            rankingRepository = get(),
            statisticsRepository = get(),
            userRepository = get(),
            leagueService = get(),
            gamificationRepository = get(),
            auth = get(),
            memoryCache = get(),
            context = androidContext()
        )
    }

    viewModel {
        BadgesViewModel(
            gamificationRepository = get(),
            authRepository = get()
        )
    }

    viewModel {
        DirectMessagesViewModel(
            repository = get()
        )
    }

    viewModel {
        ConversationViewModel(
            repository = get()
        )
    }

    viewModel {
        GameDetailViewModel(
            gameRepository = get(),
            authRepository = get<AndroidAuthRepository>(),
            gameExperienceRepository = get(),
            scheduleRepository = get(),
            groupRepository = get(),
            notificationRepository = get(),
            waitlistRepository = get(),
            confirmationUseCase = get(),
            permissionManager = get()
        )
    }

    viewModel {
        BlockedPlayersViewModel(
            gameRepository = get(),
            groupRepository = get<AndroidGroupRepository>(),
            authRepository = get<AndroidAuthRepository>()
        )
    }

    viewModel {
        CreateGameViewModel(
            gameRepository = get(),
            authRepository = get<AndroidAuthRepository>(),
            gameTemplateRepository = get(),
            scheduleRepository = get(),
            groupRepository = get<AndroidGroupRepository>(),
            notificationRepository = get(),
            draftRepository = get(),
            timeSuggestionService = get(),
            fieldAvailabilityService = get(),
            addressRepository = get()
        )
    }

    viewModel {
        LiveGameViewModel(
            liveGameRepository = get(),
            gameRepository = get(),
            authRepository = get(),
            addGameEventUseCase = get(),
            finishLiveGameUseCase = get(),
            permissionManager = get()
        )
    }

    viewModel {
        LiveStatsViewModel(
            liveGameRepository = get()
        )
    }

    viewModel {
        LiveEventsViewModel(
            liveGameRepository = get()
        )
    }

    viewModel {
        MVPVoteViewModel(
            gameRepository = get(),
            gameExperienceRepository = get(),
            userRepository = get(),
            matchFinalizationService = get()
        )
    }

    viewModel {
        GroupsViewModel(
            groupRepository = get<AndroidGroupRepository>(),
            createGroupUseCase = get(),
            updateGroupUseCase = get(),
            archiveGroupUseCase = get(),
            deleteGroupUseCase = get(),
            leaveGroupUseCase = get(),
            manageMembersUseCase = get(),
            transferOwnershipUseCase = get(),
            getGroupsUseCase = get()
        )
    }

    viewModel {
        DiscoverGroupsViewModel(
            groupRepository = get<AndroidGroupRepository>()
        )
    }

    viewModel {
        JoinRequestViewModel(
            groupRepository = get(),
        )
    }

    viewModel {
        GroupDetailViewModel(
            groupRepository = get<AndroidGroupRepository>(),
            userRepository = get(),
            auth = get(),
            updateGroupUseCase = get(),
            archiveGroupUseCase = get(),
            deleteGroupUseCase = get(),
            leaveGroupUseCase = get(),
            manageMembersUseCase = get(),
            transferOwnershipUseCase = get()
        )
    }

    viewModel {
        GroupWallViewModel(
            repository = get(),
            auth = get()
        )
    }

    viewModel {
        com.futebadosparcas.ui.feed.SocialFeedViewModel(
            repository = get(),
            realtimeTelemetry = get()
        )
    }

    viewModel {
        com.futebadosparcas.ui.players.NearbyPlayersViewModel(
            repository = get()
        )
    }

    viewModel {
        InviteViewModel(
            inviteRepository = get(),
            userRepository = get(),
            groupRepository = get<AndroidGroupRepository>()
        )
    }

    viewModel {
        CashboxViewModel(
            cashboxRepository = get(),
            groupRepository = get<AndroidGroupRepository>()
        )
    }

    viewModel {
        LocationsMapViewModel(
            locationRepository = get(),
            locationAnalytics = get(),
            realtimeTelemetry = get()
        )
    }

    viewModel {
        LocationDetailViewModel(
            application = androidApplication(),
            locationRepository = get(),
            userRepository = get(),
            addressRepository = get(),
            locationAnalytics = get(),
            fieldPhotoDataSource = get()
        )
    }

    viewModel {
        ManageLocationsViewModel(
            locationRepository = get()
        )
    }

    viewModel {
        FieldOwnerDashboardViewModel(
            locationRepository = get(),
            userRepository = get()
        )
    }

    viewModel {
        PreferencesViewModel(
            userRepository = get()
        )
    }

    viewModel {
        ThemeViewModel(
            themeRepository = get(),
            preferencesManager = get()
        )
    }

    viewModel {
        DeveloperViewModel(
            locationSeeder = get()
        )
    }

    viewModel {
        SettingsViewModel(
            repository = get()
        )
    }

    // #3190: Contas conectadas — vincular/desvincular Google
    viewModel {
        com.futebadosparcas.ui.settings.ConnectedAccountsViewModel(
            authRepository = get<AndroidAuthRepository>()
        )
    }

    // Etapa 3.2: Central de Segurança — Passkeys, 2FA TOTP, sessões, biometria e selo PQC
    viewModel {
        com.futebadosparcas.ui.settings.SecurityCenterViewModel(
            authRepository = get(),
            passkeyManager = get(),
            preferencesManager = get()
        )
    }

    // #4391: exclusão de conta (reauth + grupos sem dono)
    viewModel {
        com.futebadosparcas.ui.about.DeleteAccountViewModel(
            authRepository = get<AndroidAuthRepository>()
        )
    }

    // #4483: baixar meus dados (LGPD art. 18, V)
    viewModel {
        com.futebadosparcas.ui.about.ExportMyDataViewModel(
            repository = get()
        )
    }

    viewModel {
        SchedulesViewModel(
            scheduleRepository = get(),
            authRepository = get()
        )
    }

    viewModel {
        NotificationsViewModel(
            notificationRepository = get(),
            observeUnreadCountUseCase = get(),
            inviteRepository = get(),
            gameSummonRepository = get()
        )
    }

    viewModel {
        UserManagementViewModel(
            userRepository = get(),
            firebaseFunctions = get()
        )
    }

    // Fila de revisão de recompensas XP (admin) — spec FEAT_2026-11-26_admin-revisao-xp-apps.md
    viewModel {
        AdminGameReviewQueueViewModel(
            firestore = get(),
            functions = get(),
            permissionManager = get()
        )
    }

    viewModel {
        LoginViewModel(
            authRepository = get(),
            androidAuthRepository = get(),
            preferencesManager = get()
        )
    }

    viewModel {
        RegisterViewModel(
            androidAuthRepository = get()
        )
    }

    // Gate anti-bot pos-login (spec SPEC_BUGFIX_2026-05-17_C1_ANDROID_ANTIBOT_ENFORCEMENT.md, #1302)
    viewModel {
        com.futebadosparcas.ui.onboarding.VerificationGateViewModel(
            auth = get(),
        )
    }

    // Store compartilhado para fluxo de unificação de contas (Phone -> CPF, TTL 15 min)
    single {
        PendingAccountMergeStore(
            sharedPreferences = androidContext().getSharedPreferences(
                PendingAccountMergeStore.PREFS_NAME,
                Context.MODE_PRIVATE
            )
        )
    }

    // Phone+CPF onboarding (Anti-Bot, spec SPEC_FEATURE_PHONE_CPF_VERIFICATION.md)
    viewModel {
        PhoneVerificationViewModel(
            auth = get(),
            functions = get(),
            resourceManager = get(),
            pendingMergeStore = get(),
        )
    }

    viewModel {
        CpfVerificationViewModel(
            functions = get(),
            auth = get(),
            pendingMergeStore = get(),
            androidAuthRepository = get<AndroidAuthRepository>(),
        )
    }

    viewModel {
        VoteResultViewModel(
            gameRepository = get(),
            firestore = get(),
            auth = get()
        )
    }

    viewModel {
        TeamFormationViewModel(
            gameRepository = get(),
            authRepository = get<AndroidAuthRepository>(),
            savedFormationRepository = get(),
            firestore = get()
        )
    }

    // Seletor de quadras por cidade (#4371): catalogo novo a cada ViewModel (cache de UF por sessao de tela)
    factory<ProfileCitySource> { FirestoreProfileCitySource(firestore = get(), auth = get()) }
    factory<LastVenueCityStore> { PreferencesLastVenueCityStore(get()) }
    factory {
        VenueCatalog(
            locationRepository = get(),
            gameRepository = get(),
            profileCitySource = get(),
            lastCityStore = get()
        )
    }

    viewModel {
        LocationSelectorViewModel(
            locationRepository = get(),
            gameRepository = get(),
            authRepository = get<AndroidAuthRepository>(),
            preferencesManager = get(),
            catalog = get()
        )
    }

    viewModel { LocationSelectionViewModel(catalog = get()) }

    viewModel { FieldSelectionViewModel(get()) }

    viewModel {
        GameSummonViewModel(
            gameSummonRepository = get()
        )
    }

    viewModel {
        GlobalSearchViewModel(
            gameRepository = get(),
            groupRepository = get(),
            userRepository = get(),
            locationRepository = get(),
            dataStore = get() // FIX #1406: persiste histórico de buscas
        )
    }

    viewModel {
        PlayerCardViewModel(
            userRepository = get(),
            statisticsRepository = get(),
            followRepository = get()
        )
    }

    viewModel {
        PaymentViewModel(
            paymentRepository = get(),
            userRepository = get()
        )
    }

    viewModel {
        PublicGamesMapViewModel(
            firestore = get(),
            realtimeTelemetry = get()
        )
    }

    // Onboarding ViewModel (Fase 1 — spec feat-2026-05-16)
    viewModel {
        com.futebadosparcas.ui.onboarding.OnboardingViewModel(
            onboardingRepository = get(),
            analyticsHelper = get()
        )
    }

    // Novidades / What's New ViewModel (spec feat-2026-05-22 — Fase E)
    viewModel {
        com.futebadosparcas.ui.whatsnew.WhatsNewViewModel(
            getUnseenReleaseNotes = get(),
            releaseNotesRepository = get(),
            analytics = get()
        )
    }

    // Growth Features (spec feat-2026-05-24-engajamento-growth-v1)
    viewModel {
        com.futebadosparcas.ui.weekly.WeeklyRankingViewModel(
            firestore = get()
        )
    }

    viewModel {
        com.futebadosparcas.ui.publicgames.PublicGamesViewModel(
            firestore = get(),
            auth = get(),
            functions = get()
        )
    }

    // Issue #3230: Chat em tempo real por jogo (épico #3240)
    viewModel {
        com.futebadosparcas.ui.games.GameChatViewModel(
            gameChatRepository = get(),
            auth = get()
        )
    }

    // Issue #3234: Comentários livres por jogo (épico #3240)
    viewModel {
        com.futebadosparcas.ui.games.GameCommentsViewModel(
            gameCommentsRepository = get(),
            auth = get()
        )
    }

    // Issue #3238: vídeos curtos anexados ao jogo (épico #3240)
    viewModel {
        com.futebadosparcas.ui.games.GameVideosViewModel(
            repository = get()
        )
    }
}
