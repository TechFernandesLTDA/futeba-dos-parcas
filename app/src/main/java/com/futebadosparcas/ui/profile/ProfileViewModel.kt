package com.futebadosparcas.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.data.datasource.ProfilePhotoDataSource
import com.futebadosparcas.data.model.AutoRatings
import com.futebadosparcas.data.model.PerformanceRatingCalculator
import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.GamificationRepository
import com.futebadosparcas.domain.repository.LiveGameRepository
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.repository.StatisticsRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.domain.usecase.notification.ObserveUnreadCountUseCase
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.toDataBadges
import com.futebadosparcas.util.toDataLocations
import com.futebadosparcas.util.toDataModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Date
import kotlin.math.abs
import com.futebadosparcas.data.util.toObjectOrNullSafely

class ProfileViewModel(
    private val userRepository: UserRepository,
    private val authRepository: AuthRepository,
    private val gameRepository: GameRepository,
    private val liveGameRepository: LiveGameRepository,
    private val gamificationRepository: GamificationRepository,
    private val statisticsRepository: StatisticsRepository,
    private val locationRepository: LocationRepository,
    private val observeUnreadCountUseCase: ObserveUnreadCountUseCase,
    private val preferencesManager: com.futebadosparcas.util.PreferencesManager,
    private val profilePhotoDataSource: ProfilePhotoDataSource,
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) : ViewModel() {

    companion object {
        private const val TAG = "ProfileViewModel"

        /** Diferença mínima de rating para acionar atualização automática */
        private const val AUTO_RATING_DELTA_THRESHOLD = 0.3

        /** Mínimo de amostras adicionais antes de reavaliação */
        private const val AUTO_RATING_MIN_SAMPLE_INCREMENT = 1
    }

    private val _uiEvents = kotlinx.coroutines.channels.Channel<ProfileUiEvent>()
    val uiEvents = _uiEvents.receiveAsFlow()

    private val _uiState = MutableStateFlow<ProfileUiState>(ProfileUiState.Loading)
    val uiState: StateFlow<ProfileUiState> = _uiState

    private val _myLocations = MutableStateFlow<List<Location>>(emptyList())
    val myLocations: StateFlow<List<Location>> = _myLocations

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount

    private var statisticsListenerJob: Job? = null
    private var unreadCountJob: Job? = null
    private var loadProfileJob: Job? = null
    private var myLocationsJob: Job? = null
    private var updateProfileJob: Job? = null
    private var observedStatsUserId: String? = null

    init {
        observeUnreadCount()
    }

    private fun observeUnreadCount() {
        unreadCountJob?.cancel()
        unreadCountJob = viewModelScope.launch {
            observeUnreadCountUseCase()
                .catch { e ->
                    AppLogger.e(TAG, "Erro ao observar notificações: ${e.message}", e)
                    _unreadCount.value = 0
                }
                .collect { count ->
                    _unreadCount.value = count
                }
        }
    }

    fun loadProfile() {
        // Cancelar job anterior para evitar coleções concorrentes
        loadProfileJob?.cancel()

        // Cancelar listener de estatísticas anterior — garante cleanup mesmo se loadProfile lança antes do setup
        statisticsListenerJob?.cancel()
        statisticsListenerJob = null
        observedStatsUserId = null

        loadProfileJob = viewModelScope.launch {
            if (_uiState.value !is ProfileUiState.Success) {
                _uiState.value = ProfileUiState.Loading
            }

            userRepository.observeCurrentUser()
                .catch { e ->
                    AppLogger.e(TAG, "Erro ao observar usuário: ${e.message}", e)
                    _uiState.value = ProfileUiState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar perfil")
                    )
                }
                .collectLatest { user ->
                if (user != null) {
                    // Buscar badges e estatísticas em paralelo para reduzir latência de carregamento
                    val (badges, stats) = coroutineScope {
                        val badgesDeferred = async { gamificationRepository.getUserBadges(user.id) }
                        val statsDeferred = async { statisticsRepository.getUserStatistics(user.id) }
                        Pair(
                            badgesDeferred.await().getOrNull()?.toDataBadges() ?: emptyList(),
                            statsDeferred.await().getOrNull()
                        )
                    }

                    _uiState.value = ProfileUiState.Success(user, badges, stats, isDevModeEnabled())

                    if (_uiEvents.trySend(ProfileUiEvent.LoadComplete).isSuccess) {
                         // Event sent
                    }

                    // Iniciar listener de tempo real apenas se ainda não estiver ativo para este usuário
                    if (observedStatsUserId != user.id || statisticsListenerJob?.isActive != true) {
                        observedStatsUserId = user.id
                        setupStatisticsRealTimeListener(user.id)
                        if (user.isFieldOwner()) {
                            loadMyLocations(user.id)
                        }
                    }
                    maybeUpdateAutoRatings(user, stats)
                } else {
                    // Se user for null (não logado ou erro), tratar conforme necessário.
                    // Se o estado anterior era Success/Loading, podemos cair aqui num logout.
                    // Por enquanto, não vamos forçar erro se apenas estiver recarregando, mas se for nulo persistentemente, é um problema.
                }
            }
        }
    }

    private fun loadMyLocations(userId: String) {
        myLocationsJob?.cancel()
        myLocationsJob = viewModelScope.launch {
            try {
                locationRepository.getLocationsByOwner(userId).onSuccess { locations ->
                    _myLocations.value = locations
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao carregar locais do usuário: ${e.message}", e)
            }
        }
    }

    /**
     * Cria um Flow via callbackFlow para o listener de estatísticas em tempo real.
     * O awaitClose garante que o listener é removido mesmo em caso de cancelamento ou exceção.
     */
    private fun observeStatisticsFlow(userId: String) = callbackFlow {
        val listenerRegistration = firestore.collection("statistics")
            .document(userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    AppLogger.e(TAG, "Erro no listener de estatísticas: ${error.message}", error)
                    close(error)
                    return@addSnapshotListener
                }

                if (snapshot != null && snapshot.exists()) {
                    try {
                        val updatedStats = snapshot.toObjectOrNullSafely(com.futebadosparcas.domain.model.Statistics::class.java)
                        if (updatedStats != null) trySend(updatedStats)
                    } catch (e: Exception) {
                        AppLogger.w(TAG) { "Erro ao parsear estatísticas: ${e.message}" }
                    }
                }
            }

        awaitClose { listenerRegistration.remove() }
    }

    private fun setupStatisticsRealTimeListener(userId: String) {
        // Cancelar listener anterior — idempotente e seguro antes de criar novo
        statisticsListenerJob?.cancel()
        statisticsListenerJob = viewModelScope.launch {
            observeStatisticsFlow(userId)
                .catch { e ->
                    AppLogger.e(TAG, "Flow de estatísticas encerrado com erro: ${e.message}", e)
                }
                .collect { updatedStats ->
                    val currentState = _uiState.value
                    if (currentState is ProfileUiState.Success) {
                        _uiState.value = currentState.copy(statistics = updatedStats)
                        maybeUpdateAutoRatings(currentState.user, updatedStats)
                    }
                }
        }
    }

    fun updateProfile(
        formData: ProfileFormData,
        photoUri: Uri?
    ) {
        if (updateProfileJob?.isActive == true) return
        val currentState = _uiState.value
        if (currentState !is ProfileUiState.Success) return

        updateProfileJob = viewModelScope.launch {
            _uiState.value = ProfileUiState.Loading

            try {
                // Obter usuário atual
                val currentUserResult = userRepository.getCurrentUser()
                val currentUser = currentUserResult.getOrNull()

                if (currentUser == null) {
                    restoreProfileAfterUploadFailure(currentState, "Usuário não encontrado")
                    return@launch
                }

                // Upload de foto se fornecida (usando ProfilePhotoDataSource com compressão)
                var photoUrl: String? = currentUser.photoUrl
                if (photoUri != null) {
                    val uploadResult = profilePhotoDataSource.uploadProfilePhoto(
                        userId = currentUser.id,
                        imageUri = photoUri
                    )
                    photoUrl = when (uploadResult) {
                        is ProfilePhotoDataSource.UploadResult.Success -> uploadResult.url
                        is ProfilePhotoDataSource.UploadResult.FileTooLarge -> {
                            AppLogger.w(TAG) { "Foto muito grande para upload" }
                            restoreProfileAfterUploadFailure(
                                currentState,
                                "A foto é muito grande. Escolha uma imagem de até 10 MB."
                            )
                            return@launch
                        }
                        is ProfilePhotoDataSource.UploadResult.InvalidImage -> {
                            AppLogger.w(TAG) { "Arquivo de imagem inválido" }
                            restoreProfileAfterUploadFailure(
                                currentState,
                                "Não foi possível ler essa foto. Escolha uma imagem JPG, PNG ou WebP."
                            )
                            return@launch
                        }
                        is ProfilePhotoDataSource.UploadResult.Error -> {
                            AppLogger.e(TAG, "Erro no upload: ${uploadResult.message}")
                            restoreProfileAfterUploadFailure(
                                currentState,
                                "Não foi possível enviar sua foto. Verifique sua conexão e tente novamente."
                            )
                            return@launch
                        }
                        is ProfilePhotoDataSource.UploadResult.Progress -> {
                            restoreProfileAfterUploadFailure(
                                currentState,
                                "Não foi possível concluir o envio da foto. Tente novamente."
                            )
                            return@launch
                        }
                    }
                }

                // Criar usuário atualizado
                val updatedUser = currentUser.copy(
                    name = formData.name,
                    nickname = formData.nickname,
                    photoUrl = photoUrl,
                    strikerRating = formData.strikerRating,
                    midRating = formData.midRating,
                    defenderRating = formData.defenderRating,
                    gkRating = formData.gkRating,
                    preferredPosition = formData.primaryPosition,
                    primaryPosition = formData.primaryPosition,
                    secondaryPosition = formData.secondaryPosition,
                    playStyle = formData.playStyle,
                    experienceYears = formData.experienceYears,
                    birthDate = formData.birthDate?.time,
                    gender = formData.gender,
                    heightCm = formData.heightCm,
                    weightKg = formData.weightKg,
                    dominantFoot = formData.dominantFoot,
                    preferredFieldTypes = formData.preferredFieldTypes,
                    favoriteTeam = formData.favoriteTeam
                )

                // Atualizar no repositório
                val updateResult = userRepository.updateUser(updatedUser)

                updateResult.fold(
                    onSuccess = { updatedUserFromRepo ->
                        AppLogger.d(TAG) { "Perfil atualizado com sucesso." }
                        // Buscar dados atualizados do repositório
                        val refreshedUserResult = userRepository.getCurrentUser()
                        refreshedUserResult.fold(
                            onSuccess = { refreshedUser ->
                                // Buscar badges e estatísticas atualizadas
                                val badgesResult = gamificationRepository.getUserBadges(refreshedUser.id)
                                val badges = badgesResult.getOrNull()?.toDataBadges() ?: emptyList()

                                val statsResult = statisticsRepository.getUserStatistics(refreshedUser.id)
                                val stats = statsResult.getOrNull()

                                _uiState.value = ProfileUiState.ProfileUpdateSuccess(
                                    user = refreshedUser,
                                    badges = badges,
                                    statistics = stats,
                                    isDevMode = isDevModeEnabled()
                                )
                            },
                            onFailure = { error ->
                                AppLogger.e(TAG, "Erro ao recarregar usuário: ${error.message}", error)
                                // Mesmo com erro ao recarregar, mostrar sucesso com o usuário atualizado
                                _uiState.value = ProfileUiState.ProfileUpdateSuccess(
                                    user = updatedUser,
                                    badges = emptyList(),
                                    statistics = null,
                                    isDevMode = isDevModeEnabled()
                                )
                            }
                        )
                    },
                    onFailure = { error ->
                        AppLogger.e(TAG, "Erro ao atualizar perfil: ${error.message}", error)
                        restoreProfileAfterUploadFailure(
                            currentState,
                            FirestoreErrorMapper.toUserMessage(error.message, "Erro ao atualizar perfil")
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Exceção ao atualizar perfil: ${e.message}", e)
                restoreProfileAfterUploadFailure(
                    currentState,
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao atualizar perfil")
                )
            }
        }
    }

    private suspend fun restoreProfileAfterUploadFailure(
        previousState: ProfileUiState.Success,
        message: String
    ) {
        _uiState.value = previousState
        _uiEvents.send(ProfileUiEvent.ProfileUpdateFailed(message))
    }

    fun logout() {
        loadProfileJob?.cancel()
        statisticsListenerJob?.cancel()
        myLocationsJob?.cancel()
        unreadCountJob?.cancel()
        updateProfileJob?.cancel()
        observedStatsUserId = null
        authRepository.logout()
        _uiState.value = ProfileUiState.LoggedOut
    }

    fun resetAllData() {
        viewModelScope.launch {
            gameRepository.clearAll()
            liveGameRepository.clearAll()
            _uiState.value = ProfileUiState.DataReset
        }
    }

    fun enableDevMode() {
        preferencesManager.setDevModeEnabled(true)
        val currentState = _uiState.value
        if (currentState is ProfileUiState.Success) {
            _uiState.value = currentState.copy(isDevMode = true)
        }
    }

    fun isDevModeEnabled(): Boolean {
        return preferencesManager.isDevModeEnabled()
    }

    private fun maybeUpdateAutoRatings(user: User, stats: com.futebadosparcas.domain.model.Statistics?) {
        if (stats == null || stats.totalGames < 1) return

        val autoRatings = PerformanceRatingCalculator.fromStats(stats)
        if (!shouldUpdateAutoRatings(user, autoRatings)) return

        viewModelScope.launch {
            val result = userRepository.updateAutoRatings(
                userId = user.id,
                autoStrikerRating = autoRatings.striker,
                autoMidRating = autoRatings.mid,
                autoDefenderRating = autoRatings.defender,
                autoGkRating = autoRatings.gk,
                autoRatingSamples = autoRatings.sampleSize
            )

            if (result.isSuccess) {
                updateUserStateWithAutoRatings(autoRatings)
            }
        }
    }

    private fun shouldUpdateAutoRatings(user: User, auto: AutoRatings): Boolean {
        if (auto.sampleSize <= 0) return false
        if (auto.sampleSize >= user.autoRatingSamples + AUTO_RATING_MIN_SAMPLE_INCREMENT) return true

        val delta = maxOf(
            abs(user.autoStrikerRating - auto.striker),
            abs(user.autoMidRating - auto.mid),
            abs(user.autoDefenderRating - auto.defender),
            abs(user.autoGkRating - auto.gk)
        )
        return delta >= AUTO_RATING_DELTA_THRESHOLD
    }

    private fun updateUserStateWithAutoRatings(auto: AutoRatings) {
        val currentState = _uiState.value
        if (currentState is ProfileUiState.Success) {
            val updatedUser = currentState.user.copy(
                autoStrikerRating = auto.striker,
                autoMidRating = auto.mid,
                autoDefenderRating = auto.defender,
                autoGkRating = auto.gk,
                autoRatingSamples = auto.sampleSize
            )
            _uiState.value = currentState.copy(user = updatedUser)
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Cancelar jobs para evitar memory leaks
        loadProfileJob?.cancel()
        unreadCountJob?.cancel()
        myLocationsJob?.cancel()
        updateProfileJob?.cancel()
        // Cancelar job do listener de tempo real — awaitClose remove o Firestore listener
        statisticsListenerJob?.cancel()
        // Fechar Channel para evitar memory leak
        _uiEvents.close()
    }
}

sealed class ProfileUiState {
    object Loading : ProfileUiState()
    data class Success(
        val user: User,
        val badges: List<com.futebadosparcas.data.model.UserBadge>,
        val statistics: com.futebadosparcas.domain.model.Statistics?,
        val isDevMode: Boolean
    ) : ProfileUiState()
    data class ProfileUpdateSuccess(
        val user: User,
        val badges: List<com.futebadosparcas.data.model.UserBadge> = emptyList(),
        val statistics: com.futebadosparcas.domain.model.Statistics? = null,
        val isDevMode: Boolean = false
    ) : ProfileUiState()
    data class Error(val message: String) : ProfileUiState()
    object LoggedOut : ProfileUiState()
    object DataReset : ProfileUiState()
}

sealed class ProfileUiEvent {
    object LoadComplete : ProfileUiEvent()
    object ProfileUpdated : ProfileUiEvent()
    data class ProfileUpdateFailed(val message: String) : ProfileUiEvent()
}
