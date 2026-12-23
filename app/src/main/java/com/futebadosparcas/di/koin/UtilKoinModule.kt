package com.futebadosparcas.di.koin

import com.futebadosparcas.util.ConnectivityMonitor
import com.futebadosparcas.util.LocationAnalytics
import com.futebadosparcas.util.LocationSeeder
import com.futebadosparcas.util.PerformanceTracker
import com.futebadosparcas.util.PreferencesManager
import com.futebadosparcas.util.ResourceManager
import com.futebadosparcas.util.RealtimeTelemetry
import com.futebadosparcas.data.auth.PasskeyManager
import com.futebadosparcas.data.cache.MemoryCache
import com.futebadosparcas.ui.games.teamformation.SavedFormationRepository
import com.futebadosparcas.data.datasource.FieldPhotoDataSource
import com.futebadosparcas.data.datasource.GroupPhotoDataSource
import com.futebadosparcas.domain.service.FieldAvailabilityService
import com.futebadosparcas.domain.service.TimeSuggestionService
import com.futebadosparcas.data.repository.CreateGameDraftRepository
import com.futebadosparcas.domain.permission.PermissionManager
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val utilKoinModule = module {

    // Monetização: AdMob (banner + consentimento UMP) e assinatura "Sem anúncios" (Play Billing).
    single { com.futebadosparcas.domain.monetization.AdsState(
        com.futebadosparcas.domain.monetization.PreferencesAdsStateStore(get())
    ) }
    single { com.futebadosparcas.monetization.PlayBillingManager(androidContext()) }
    single { com.futebadosparcas.monetization.AdsController(androidContext(), get(), get()) }
    factory { com.futebadosparcas.monetization.RemoveAdsViewModel(get(), get(), get()) }

    // ResourceManager para acesso a recursos Android em ViewModels
    single<ResourceManager> {
        ResourceManager(androidContext())
    }

    single<PerformanceTracker> {
        PerformanceTracker()
    }

    single<PreferencesManager> {
        PreferencesManager(androidContext())
    }

    single<PasskeyManager> {
        PasskeyManager(authRepository = get())
    }

    single<ConnectivityMonitor> {
        ConnectivityMonitor(androidContext())
    }

    single<LocationAnalytics> {
        LocationAnalytics()
    }

    single<RealtimeTelemetry> {
        RealtimeTelemetry.production(get())
    }

    single<LocationSeeder> {
        LocationSeeder(get())
    }

    single<MemoryCache> {
        MemoryCache()
    }

    single<SavedFormationRepository> {
        SavedFormationRepository(get())
    }

    single<GroupPhotoDataSource> {
        GroupPhotoDataSource(get(), androidContext())
    }

    single<FieldPhotoDataSource> {
        FieldPhotoDataSource(get(), androidContext())
    }

    single<TimeSuggestionService> {
        TimeSuggestionService(get())
    }

    single<FieldAvailabilityService> {
        FieldAvailabilityService(get())
    }

    single<CreateGameDraftRepository> {
        CreateGameDraftRepository(get())
    }

    // Gerenciador de permissões (verificação de roles e acessos)
    single<PermissionManager> {
        PermissionManager(get(), get())
    }
}
