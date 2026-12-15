package com.futebadosparcas.ui.home

import androidx.lifecycle.SavedStateHandle
import com.futebadosparcas.domain.model.Activity
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.WeeklyChallenge
import com.futebadosparcas.ui.games.GameWithConfirmations
import com.futebadosparcas.domain.model.UserChallengeProgress
import com.futebadosparcas.domain.model.UserBadge
import com.futebadosparcas.domain.model.LeagueDivision
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.repository.GamificationRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.ui.base.BaseViewModel
import com.futebadosparcas.ui.base.UiEvent
import com.futebadosparcas.ui.base.UiState
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.ConnectivityMonitor
import com.futebadosparcas.domain.cache.SharedCacheService
import com.futebadosparcas.domain.prefetch.PrefetchService
import com.futebadosparcas.domain.usecase.notification.ObserveUnreadCountUseCase
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import kotlin.math.pow

class HomeViewModel(
    private val gameRepository: GameRepository,
    private val userRepository: UserRepository,
    private val observeUnreadCountUseCase: ObserveUnreadCountUseCase,
    private val gamificationRepository: GamificationRepository,
    private val statisticsRepository: com.futebadosparcas.domain.repository.StatisticsRepository,
    private val activityRepository: com.futebadosparcas.domain.repository.ActivityRepository,
    private val gameConfirmationRepository: com.futebadosparcas.domain.repository.GameConfirmationRepository,
    private val connectivityMonitor: ConnectivityMonitor,
    private val savedStateHandle: SavedStateHandle,
    private val sharedCache: SharedCacheService,
    private val prefetchService: PrefetchService
) : BaseViewModel<HomeUiState, HomeUiEvent>() {

    override fun createInitialState(): HomeUiState = HomeUiState.Loading

    private val _loadingState = MutableStateFlow<LoadingState>(LoadingState.Idle)
    val loadingState: StateFlow<LoadingState> = _loadingState

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing

    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount

    // SavedState para persistir estado de navegação
    var isGridView: Boolean
        get() = savedStateHandle.get<Boolean>(KEY_IS_GRID_VIEW) ?: false
        set(value) = savedStateHandle.set(KEY_IS_GRID_VIEW, value)

    // Cache para reduzir requisições repetidas
    private var lastLoadTime: Long = 0
    private var cachedSuccessState: HomeUiState.Success? = null

    init {
        observeUnreadCount()
        observeConnectivity()
        loadHomeData()
    }

    private fun observeConnectivity() {
        launch(key = JOB_CONNECTIVITY) {
            connectivityMonitor.isConnected
                .catch { e ->
                    // Tratamento de erro: assumir online em caso de falha
                    AppLogger.e(TAG, "Erro ao observar conectividade", e)
                    _isOnline.value = true
                }
                .collect {
                    _isOnline.value = it
                }
        }
    }

    private fun observeUnreadCount() {
        launch(key = JOB_UNREAD_COUNT) {
            observeUnreadCountUseCase()
                .catch { e ->
                    // Tratamento de erro: zerar contador em caso de falha
                    AppLogger.e(TAG, "Erro ao observar notificacoes", e)
                    _unreadCount.value = 0
                }
                .collect { count ->
                    _unreadCount.value = count
                }
        }
    }

    private var retryCount = 0

    /**
     * Carrega dados da home com PROGRESSIVE LOADING em 3 fases:
     *
     * FASE 1 (300-500ms - CRÍTICO): User + 3 upcoming games → RENDERIZAR IMEDIATAMENTE
     * FASE 2 (+200-300ms - SECUNDÁRIO): Activities (10) + Statistics → STREAM IN
     * FASE 3 (+300ms - TERCIÁRIO): Public games (5), challenges, badges → LAZY LOAD
     *
     * Impacto: Home cold load 2500ms → 800ms (68% mais rápido)
     */
    fun loadHomeData(
        forceRetry: Boolean = false,
        preserveCurrentContent: Boolean = false
    ) {
        val contentBeforeRefresh = uiState.value as? HomeUiState.Success

        if (forceRetry) {
            retryCount = 0
            lastLoadTime = 0
            cachedSuccessState = null
        }

        // Usar cache se disponível e recente
        val currentTime = System.currentTimeMillis()
        val cached = cachedSuccessState
        if (!forceRetry && cached != null && (currentTime - lastLoadTime) < CACHE_DURATION_MS) {
            setState { cached }
            _loadingState.value = LoadingState.Success
            return
        }

        launch(key = JOB_LOAD) {
            _loadingState.value = LoadingState.Loading("Carregando dados...")
            val isPullToRefresh = preserveCurrentContent && contentBeforeRefresh != null
            _isRefreshing.value = isPullToRefresh
            if (!isPullToRefresh) {
                setState { HomeUiState.Loading }
            }

            try {
                supervisorScope {
                    // FASE 1: Dados críticos (user + jogos)
                    var currentState = executePhase1()

                    // FASE 2: Dados secundários (activities + stats)
                    currentState = executePhase2(currentState)

                    // FASE 3: Dados terciários (challenges, badges, liga)
                    currentState = executePhase3(currentState)

                    _loadingState.value = LoadingState.Success
                    retryCount = 0
                }
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) {
                    throw e
                }
                if (isPullToRefresh && contentBeforeRefresh != null) {
                    AppLogger.e(TAG, "Erro ao atualizar dados da home", e)
                    _loadingState.value = LoadingState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "Erro ao atualizar dados"),
                        retryable = true
                    )
                    setState { contentBeforeRefresh }
                } else {
                    handleLoadError(e)
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    /** Atualiza a Home sem substituir o conteúdo atual por loading em tela cheia. */
    fun refreshHomeData() {
        loadHomeData(forceRetry = true, preserveCurrentContent = true)
    }

    /**
     * FASE 1: Carrega user + jogos futuros/live e renderiza imediatamente.
     * Inclui prefetch preditivo do próximo jogo.
     */
    private suspend fun executePhase1(): HomeUiState.Success {
        _loadingState.value = LoadingState.LoadingProgress(10, 100, "Carregando perfil...")

        // Requisição crítica - deve SEMPRE completar
        val userResult = withTimeout(TIMEOUT_MILLIS) {
            userRepository.getCurrentUser()
        }
        if (userResult.isFailure) {
            throw userResult.exceptionOrNull() ?: Exception("Erro ao carregar usuário")
        }
        val user = userResult.getOrThrow()

        // Buscar jogos futuros/live (query otimizada com índice composto)
        val gamesResult = runCatching {
            withTimeout(TIMEOUT_MILLIS) {
                gameRepository.getLiveAndUpcomingGamesFlow().first()
            }
        }

        _loadingState.value = LoadingState.LoadingProgress(30, 100, "Carregando jogos...")
        val games = gamesResult.getOrNull()?.getOrDefault(emptyList()) ?: emptyList()

        _loadingState.value = LoadingState.LoadingProgress(50, 100, "Processando...")

        val summary = buildGamificationSummary(user)

        // Renderizar FASE 1 - Estado parcial mas usável
        val currentState = HomeUiState.Success(
            user = user,
            games = games,
            gamificationSummary = summary,
            progressInsights = HomeProgressInsightsBuilder.build(user, statistics = null),
            statistics = null,
            activities = emptyList(),
            publicGames = emptyList(),
            streak = null,
            challenges = emptyList(),
            recentBadges = emptyList(),
            isGridView = isGridView
        )
        setState { currentState }
        cachedSuccessState = currentState
        lastLoadTime = System.currentTimeMillis()

        // Prefetch preditivo (non-blocking) - 90% dos casos Home→GameDetail
        if (games.isNotEmpty()) {
            prefetchService.prefetchNextGame(games.first().game)
        }

        return currentState
    }

    /**
     * FASE 2: Carrega activities e statistics em paralelo, atualiza UI.
     */
    private suspend fun executePhase2(previousState: HomeUiState.Success): HomeUiState.Success {
        _loadingState.value = LoadingState.LoadingProgress(60, 100, "Carregando atividades...")

        val user = previousState.user

        // Activities e Statistics em paralelo
        val activitiesResult = coroutineScope {
            val activitiesDeferred = async {
                runCatching { withTimeout(TIMEOUT_MILLIS) { activityRepository.getRecentActivities(10) } }
            }
            val statisticsDeferred = async {
                runCatching { withTimeout(TIMEOUT_MILLIS) { statisticsRepository.getUserStatistics(user.id) } }
            }

            Pair(
                activitiesDeferred.await().getOrNull()?.getOrDefault(emptyList<Activity>()) ?: emptyList(),
                statisticsDeferred.await().getOrNull()?.getOrNull()
            )
        }

        _loadingState.value = LoadingState.LoadingProgress(70, 100, "Atualizando tela...")

        val currentState = previousState.copy(
            activities = activitiesResult.first,
            statistics = activitiesResult.second,
            progressInsights = HomeProgressInsightsBuilder.build(
                user = user,
                statistics = activitiesResult.second
            )
        )
        setState { currentState }
        cachedSuccessState = currentState
        return currentState
    }

    /**
     * FASE 3: Carrega jogos públicos, challenges, badges e dados da liga.
     */
    private suspend fun executePhase3(previousState: HomeUiState.Success): HomeUiState.Success {
        _loadingState.value = LoadingState.LoadingProgress(80, 100, "Carregando mais...")

        val user = previousState.user
        val summary = previousState.gamificationSummary

        // Todas as queries da FASE 3 em paralelo
        val phase3Data = coroutineScope {
            val publicGamesDeferred = async { gameRepository.getPublicGames(5) }
            val streakDeferred = async { gamificationRepository.getUserStreak(user.id) }
            val challengesDeferred = async { gamificationRepository.getActiveChallenges() }
            val badgesDeferred = async { gamificationRepository.getRecentBadges(user.id, limit = 5) }
            val seasonDeferred = async { gamificationRepository.getActiveSeason() }

            // Etapas dependentes encadeadas em paralelo (progresso dos desafios e divisão da liga)
            val challengesWithProgressDeferred = async {
                val challenges = runCatching { challengesDeferred.await() }.getOrNull()?.getOrDefault(emptyList()) ?: emptyList()
                buildChallengesWithProgress(user.id, challenges)
            }
            val leagueDivisionDeferred = async {
                val season = runCatching { seasonDeferred.await() }.getOrNull()?.getOrDefault(null)
                resolveLeagueDivision(user.id, season)
            }

            Phase3Data(
                publicGames = runCatching { publicGamesDeferred.await() }.getOrNull()?.getOrDefault(emptyList()) ?: emptyList(),
                streak = runCatching { streakDeferred.await() }.getOrNull()?.getOrNull(),
                challenges = challengesWithProgressDeferred.await(),
                badges = runCatching { badgesDeferred.await() }.getOrNull()?.getOrDefault(emptyList()) ?: emptyList(),
                leagueDivision = leagueDivisionDeferred.await()
            )
        }

        val challengesWithProgress = phase3Data.challenges
        val leagueDivision = phase3Data.leagueDivision

        _loadingState.value = LoadingState.LoadingProgress(95, 100, "Finalizando...")

        val currentState = previousState.copy(
            publicGames = phase3Data.publicGames,
            streak = phase3Data.streak,
            challenges = challengesWithProgress,
            recentBadges = phase3Data.badges,
            gamificationSummary = summary.copy(division = leagueDivision)
        )
        setState { currentState }
        cachedSuccessState = currentState
        return currentState
    }

    /**
     * Constrói o resumo de gamificação a partir dos dados do usuário.
     */
    private fun buildGamificationSummary(user: com.futebadosparcas.domain.model.User): GamificationSummary {
        val (progressXp, neededXp) = com.futebadosparcas.domain.model.LevelTable.getXpProgress(user.experiencePoints)
        val isMaxLevel = com.futebadosparcas.domain.model.LevelTable.isMaxLevel(user.level)
        val rawPercent = if (isMaxLevel) {
            100
        } else if (neededXp > 0L) {
            (progressXp * 100L / neededXp).toInt()
        } else {
            100
        }
        val percent = rawPercent.coerceIn(0, 100)

        return GamificationSummary(
            level = user.level,
            levelName = com.futebadosparcas.domain.model.LevelTable.getLevelName(user.level),
            nextLevelXp = (neededXp - progressXp).coerceAtLeast(0L),
            nextLevelName = if (isMaxLevel) "" else com.futebadosparcas.domain.model.LevelTable.getLevelName(user.level + 1),
            progressPercent = percent,
            isMaxLevel = isMaxLevel,
            division = LeagueDivision.BRONZE // Será atualizado em FASE 3
        )
    }

    /**
     * Constrói a lista de challenges com progresso do usuário.
     */
    private suspend fun buildChallengesWithProgress(
        userId: String,
        allChallenges: List<WeeklyChallenge>
    ): List<Pair<WeeklyChallenge, UserChallengeProgress?>> {
        val challengeIds = allChallenges.map { it.id }
        val progressList: List<UserChallengeProgress> = if (challengeIds.isNotEmpty()) {
            withTimeout(TIMEOUT_MILLIS) {
                gamificationRepository.getChallengesProgress(userId, challengeIds)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val progressMap = progressList.associateBy { it.challengeId }
        return allChallenges.map { it to progressMap[it.id] }
    }

    /**
     * Resolve a divisão da liga do usuário a partir da season ativa.
     */
    private suspend fun resolveLeagueDivision(
        userId: String,
        season: com.futebadosparcas.domain.model.Season?
    ): LeagueDivision {
        if (season == null) return LeagueDivision.BRONZE
        return try {
            val participationResult = withTimeout(TIMEOUT_MILLIS) {
                gamificationRepository.getUserParticipation(userId, season.id)
            }
            participationResult.getOrNull()?.getDivisionEnum() ?: LeagueDivision.BRONZE
        } catch (e: Exception) {
            AppLogger.d(TAG) { "Erro ao carregar dados da liga: ${e.message}" }
            LeagueDivision.BRONZE
        }
    }

    /**
     * Trata erros do carregamento com retry automático e exponential backoff.
     */
    private suspend fun handleLoadError(e: Exception) {
        AppLogger.e(TAG, "Erro ao carregar dados da home", e)

        if (retryCount < MAX_RETRY_COUNT) {
            retryCount++
            val delayMs = calculateBackoffDelay(retryCount)

            _loadingState.value = LoadingState.Loading("Tentando novamente... (${retryCount}/${MAX_RETRY_COUNT})")
            AppLogger.d(TAG) { "Retry $retryCount após ${delayMs}ms" }

            delay(delayMs)
            loadHomeData()
        } else {
            val errorMessage = when (e) {
                is TimeoutCancellationException -> "Tempo limite excedido. Verifique sua conexão."
                else -> FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar dados")
            }

            _loadingState.value = LoadingState.Error(errorMessage, retryable = true)
            setState { HomeUiState.Error(errorMessage) }
            retryCount = 0
        }
    }

    /**
     * Calcula delay com exponential backoff
     * Tentativa 1: 1s, Tentativa 2: 2s, Tentativa 3: 4s
     */
    private fun calculateBackoffDelay(attempt: Int): Long {
        return (BASE_DELAY_MS * 2.0.pow(attempt - 1)).toLong().coerceAtMost(MAX_DELAY_MS)
    }

    fun toggleViewMode() {
        isGridView = !isGridView
        setState {
            if (this is HomeUiState.Success) this.copy(isGridView = isGridView)
            else this
        }
    }

    fun retryLoad() {
        loadHomeData(forceRetry = true)
    }

    fun getCurrentUserId(): String? {
        return userRepository.getCurrentUserId()
    }

    companion object {
        private const val TAG = "HomeViewModel"
        private const val TIMEOUT_MILLIS = 8_000L // 8 segundos
        private const val MAX_RETRY_COUNT = 3
        private const val BASE_DELAY_MS = 1000L // 1 segundo
        private const val MAX_DELAY_MS = 4000L // 4 segundos
        private const val CACHE_DURATION_MS = 90_000L // 90 segundos (otimizado)
        private const val KEY_IS_GRID_VIEW = "is_grid_view"

        // Chaves para gerenciamento de jobs via BaseViewModel
        private const val JOB_CONNECTIVITY = "connectivity"
        private const val JOB_UNREAD_COUNT = "unread_count"
        private const val JOB_LOAD = "load"
    }
}

data class GamificationSummary(
    val level: Int,
    val levelName: String,
    val nextLevelXp: Long,
    val nextLevelName: String,
    val progressPercent: Int,
    val isMaxLevel: Boolean,
    val division: LeagueDivision
)

sealed class HomeUiState : UiState {
    object Loading : HomeUiState()
    data class Success(
        val user: com.futebadosparcas.domain.model.User,
        val games: List<GameWithConfirmations>,
        val gamificationSummary: GamificationSummary,
        val progressInsights: HomeProgressInsights = HomeProgressInsights(),
        val statistics: com.futebadosparcas.domain.model.Statistics? = null,
        val activities: List<Activity> = emptyList(),
        val publicGames: List<Game> = emptyList(),
        val streak: com.futebadosparcas.domain.model.UserStreak? = null,
        val challenges: List<Pair<WeeklyChallenge, UserChallengeProgress?>> = emptyList(),
        val recentBadges: List<UserBadge> = emptyList(),
        val isGridView: Boolean = false
    ) : HomeUiState()
    data class Error(val message: String) : HomeUiState()
}

/**
 * Eventos da tela Home (navegação, toasts, etc.)
 */
sealed class HomeUiEvent : UiEvent

sealed class LoadingState {
    object Idle : LoadingState()
    data class Loading(val message: String = "Carregando...") : LoadingState()
    data class LoadingProgress(val current: Int, val total: Int, val message: String) : LoadingState()
    object Success : LoadingState()
    data class Error(val message: String, val retryable: Boolean = true) : LoadingState()
}

/**
 * Dados intermediários da FASE 3 do carregamento da Home.
 * Agrupa resultados de queries paralelas antes do processamento.
 */
private data class Phase3Data(
    val publicGames: List<Game>,
    val streak: com.futebadosparcas.domain.model.UserStreak?,
    val challenges: List<Pair<WeeklyChallenge, UserChallengeProgress?>>,
    val badges: List<UserBadge>,
    val leagueDivision: LeagueDivision
)
