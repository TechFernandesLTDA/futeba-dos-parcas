package com.futebadosparcas.ui.games

import android.location.Location as AndroidGeoLocation
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.data.model.Field
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.LocationReview
import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.ui.games.venue.CityPickerState
import com.futebadosparcas.ui.games.venue.VenueCatalog
import com.futebadosparcas.ui.games.venue.VenueCity
import com.futebadosparcas.ui.games.venue.VenueGeoPoint
import com.futebadosparcas.ui.games.venue.VenueSearch
import com.futebadosparcas.ui.games.venue.VenueSelectionController
import com.futebadosparcas.ui.games.venue.VenueSelectionState
import com.futebadosparcas.util.AppLogger
import kotlinx.coroutines.CancellationException
import com.futebadosparcas.util.toAndroidLocation
import com.futebadosparcas.util.toAndroidField
import com.futebadosparcas.util.toAndroidFields
import com.futebadosparcas.util.toAndroidLocations
import com.futebadosparcas.util.toAndroidLocationReviews
import com.futebadosparcas.util.toKmpSchedule
import com.futebadosparcas.util.toKmpLocation
import com.futebadosparcas.util.toKmpLocationReview
import com.futebadosparcas.util.toKmpGameTemplate
import com.futebadosparcas.util.toKmpCashboxFilter
import com.futebadosparcas.util.toKmpCashboxEntry
import com.futebadosparcas.util.toKmpNotificationType
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

/**
 * ViewModel para seleção de local aprimorada.
 * Suporta:
 * - Mapa interativo com pins
 * - Filtro por distância
 * - Locais favoritos
 * - Histórico de locais recentes
 * - Disponibilidade em tempo real
 * - Galeria de fotos
 * - Avaliações e reviews
 * - Preços de aluguel
 * - Filtro por amenidades
 * - Criação inline de local
 * - Quadras da cidade atual (aparelho -> perfil -> última cidade), "Trocar cidade",
 *   ordem por último uso e busca inteligente (#4371) via [VenueSelectionController]
 */
class LocationSelectorViewModel(
    private val locationRepository: LocationRepository,
    private val gameRepository: GameRepository,
    private val authRepository: AuthRepository,
    private val preferencesManager: com.futebadosparcas.util.PreferencesManager,
    catalog: VenueCatalog
) : ViewModel() {

    companion object {
        private const val TAG = "LocationSelectorVM"
        private const val MAX_RECENT_LOCATIONS = 5
    }

    // Estados principais
    private val _uiState = MutableStateFlow<LocationSelectorUiState>(LocationSelectorUiState.Loading)
    val uiState: StateFlow<LocationSelectorUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _locations = MutableStateFlow<List<LocationWithDistance>>(emptyList())
    val locations: StateFlow<List<LocationWithDistance>> = _locations.asStateFlow()

    // Seção "Resultados em outras cidades" (só quando a busca não acha nada na cidade)
    private val _otherCityLocations = MutableStateFlow<List<LocationWithDistance>>(emptyList())
    val otherCityLocations: StateFlow<List<LocationWithDistance>> = _otherCityLocations.asStateFlow()

    private val controller = VenueSelectionController(catalog, viewModelScope)
    val venueState: StateFlow<VenueSelectionState> = controller.state
    val cityPicker: StateFlow<CityPickerState> = controller.picker

    private val _favoriteLocations = MutableStateFlow<Set<String>>(emptySet())
    val favoriteLocations: StateFlow<Set<String>> = _favoriteLocations.asStateFlow()

    private val _recentLocations = MutableStateFlow<List<Location>>(emptyList())
    val recentLocations: StateFlow<List<Location>> = _recentLocations.asStateFlow()

    private val _userLocation = MutableStateFlow<UserGeoLocation?>(null)
    val userLocation: StateFlow<UserGeoLocation?> = _userLocation.asStateFlow()

    private val _sortMode = MutableStateFlow(LocationSortMode.RECENT_USE)
    val sortMode: StateFlow<LocationSortMode> = _sortMode.asStateFlow()

    private val _selectedAmenities = MutableStateFlow<Set<String>>(emptySet())
    val selectedAmenities: StateFlow<Set<String>> = _selectedAmenities.asStateFlow()

    private val _viewMode = MutableStateFlow(LocationViewMode.LIST)
    val viewMode: StateFlow<LocationViewMode> = _viewMode.asStateFlow()

    // Para verificação de disponibilidade
    private val _selectedDate = MutableStateFlow<LocalDate?>(null)
    val selectedDate: StateFlow<LocalDate?> = _selectedDate.asStateFlow()

    private val _selectedTime = MutableStateFlow<LocalTime?>(null)
    val selectedTime: StateFlow<LocalTime?> = _selectedTime.asStateFlow()

    private val _selectedEndTime = MutableStateFlow<LocalTime?>(null)
    val selectedEndTime: StateFlow<LocalTime?> = _selectedEndTime.asStateFlow()

    private val _fieldAvailability = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val fieldAvailability: StateFlow<Map<String, Boolean>> = _fieldAvailability.asStateFlow()

    // Para detalhes do local selecionado
    private val _selectedLocation = MutableStateFlow<Location?>(null)
    val selectedLocation: StateFlow<Location?> = _selectedLocation.asStateFlow()

    private val _selectedLocationFields = MutableStateFlow<List<Field>>(emptyList())
    val selectedLocationFields: StateFlow<List<Field>> = _selectedLocationFields.asStateFlow()

    private val _selectedLocationReviews = MutableStateFlow<List<LocationReview>>(emptyList())
    val selectedLocationReviews: StateFlow<List<LocationReview>> = _selectedLocationReviews.asStateFlow()

    // Criação inline de local
    private val _showCreateLocationDialog = MutableStateFlow(false)
    val showCreateLocationDialog: StateFlow<Boolean> = _showCreateLocationDialog.asStateFlow()

    private val _createLocationState = MutableStateFlow<CreateLocationState>(CreateLocationState.Idle)
    val createLocationState: StateFlow<CreateLocationState> = _createLocationState.asStateFlow()

    // Cache interno
    private var allLocations: List<Location> = emptyList()
    private var otherCityPool: List<Location> = emptyList()
    private var venueJob: Job? = null

    init {
        observeVenueSelection()
        loadFavorites()
        loadRecentLocations()
    }

    // ==================== CARREGAR LOCAIS ====================

    /** Sincroniza lista/estado de tela com o controlador (cidade, busca e ordem do produto). */
    private fun observeVenueSelection() {
        venueJob?.cancel()
        venueJob = viewModelScope.launch {
            controller.state
                .catch { error ->
                    AppLogger.e(TAG, "Erro ao observar seleção de local", error)
                    _uiState.value = LocationSelectorUiState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "Erro ao carregar locais")
                    )
                }
                .collect { venue ->
                    allLocations = venue.result.cityVenues
                    otherCityPool = venue.result.otherCityVenues
                    _uiState.value = when {
                        !venue.started || venue.isLoading -> LocationSelectorUiState.Loading
                        venue.loadFailed -> LocationSelectorUiState.Error("Erro ao carregar locais")
                        else -> LocationSelectorUiState.Success
                    }
                    applyFiltersAndSort()
                }
        }
    }

    /** Chamado pela tela quando a posição do aparelho (ou a ausência dela) é conhecida. */
    fun startSelection(device: VenueGeoPoint?) {
        if (device != null) _userLocation.value = UserGeoLocation(device.latitude, device.longitude)
        controller.start(device)
    }

    /** Recarrega a cidade atual (ou tenta descobri-la de novo). */
    fun loadLocations() {
        controller.retry()
    }

    fun selectCity(city: VenueCity) = controller.selectCity(city)

    fun openStatePicker(uf: String) = controller.openStatePicker(uf)

    fun closeCityPicker() = controller.closePicker()

    // ==================== BUSCA ====================

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        controller.onQueryChanged(query)
    }

    /** Busca já aplicada pelo controlador; aqui só amenidades, distância e ordenação escolhida. */
    private fun applyFiltersAndSort() {
        val amenityFilter = _selectedAmenities.value
        val userLoc = _userLocation.value
        val sortBy = _sortMode.value

        val inCity = withDistance(filterByAmenities(allLocations, amenityFilter), userLoc)
        _locations.value = sorted(inCity, sortBy)
        _otherCityLocations.value = sorted(withDistance(filterByAmenities(otherCityPool, amenityFilter), userLoc), sortBy)
    }

    private fun filterByAmenities(locations: List<Location>, amenityFilter: Set<String>): List<Location> {
        if (amenityFilter.isEmpty()) return locations
        return locations.filter { location ->
            amenityFilter.all { amenity -> location.amenities.any { it.equals(amenity, ignoreCase = true) } }
        }
    }

    private fun withDistance(locations: List<Location>, userLoc: UserGeoLocation?): List<LocationWithDistance> =
        locations.map { location ->
            val lat = location.latitude
            val lng = location.longitude
            val distance = if (userLoc != null && lat != null && lng != null) {
                calculateDistance(userLoc.latitude, userLoc.longitude, lat, lng)
            } else {
                null
            }
            LocationWithDistance(location, distance)
        }

    private fun sorted(items: List<LocationWithDistance>, sortBy: LocationSortMode): List<LocationWithDistance> =
        when (sortBy) {
            // Já vem na ordem do produto: últimos usados primeiro, depois A-Z pt-BR sem acento.
            LocationSortMode.RECENT_USE -> items
            LocationSortMode.NAME -> items.sortedBy { VenueSearch.normalize(it.location.name) }
            LocationSortMode.DISTANCE -> items.sortedBy { it.distanceKm ?: Double.MAX_VALUE }
            LocationSortMode.RATING -> items.sortedByDescending { it.location.rating }
            LocationSortMode.FAVORITES_FIRST -> {
                val favs = _favoriteLocations.value
                items.sortedByDescending { favs.contains(it.location.id) }
            }
        }

    // ==================== ORDENAÇÃO ====================

    fun setSortMode(mode: LocationSortMode) {
        _sortMode.value = mode
        applyFiltersAndSort()
    }

    // ==================== MODO DE VISUALIZAÇÃO ====================

    fun setViewMode(mode: LocationViewMode) {
        _viewMode.value = mode
    }

    // ==================== LOCALIZAÇÃO DO USUÁRIO ====================

    fun setUserLocation(latitude: Double, longitude: Double) {
        _userLocation.value = UserGeoLocation(latitude, longitude)
        applyFiltersAndSort()
    }

    private fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0 // Raio da Terra em km
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).pow(2)
        val c = 2 * asin(sqrt(a))
        return r * c
    }

    // ==================== FAVORITOS ====================

    private fun loadFavorites() {
        viewModelScope.launch {
            _favoriteLocations.value = preferencesManager.getFavoriteLocations()
        }
    }

    fun toggleFavorite(locationId: String) {
        val current = _favoriteLocations.value.toMutableSet()
        if (current.contains(locationId)) {
            current.remove(locationId)
        } else {
            current.add(locationId)
        }
        _favoriteLocations.value = current
        // Persistir em SharedPreferences ou Firestore
        saveFavorites(current)
        applyFiltersAndSort()
    }

    private fun saveFavorites(favorites: Set<String>) {
        viewModelScope.launch {
            preferencesManager.setFavoriteLocations(favorites)
            AppLogger.d(TAG) { "Favoritos salvos: ${favorites.size}" }
        }
    }

    // ==================== HISTÓRICO RECENTE ====================

    private fun loadRecentLocations() {
        viewModelScope.launch {
            val recentIds = preferencesManager.getRecentLocationIds()
            if (recentIds.isNotEmpty()) {
                // Buscar os locais pelos IDs
                val locations = recentIds.mapNotNull { id ->
                    try {
                        locationRepository.getLocationById(id).getOrNull() // Repository já retorna domain.model.Location
                    } catch (e: Exception) {
                        null
                    }
                }
                _recentLocations.value = locations
            }
        }
    }

    fun addToRecentLocations(location: Location) {
        val current = _recentLocations.value.toMutableList()
        // Remover se já existe
        current.removeAll { it.id == location.id }
        // Adicionar no início
        current.add(0, location)
        // Limitar a MAX_RECENT_LOCATIONS
        if (current.size > MAX_RECENT_LOCATIONS) {
            current.removeAt(current.lastIndex)
        }
        _recentLocations.value = current
        saveRecentLocations(current)
    }

    private fun saveRecentLocations(recent: List<Location>) {
        viewModelScope.launch {
            val ids = recent.map { it.id }
            preferencesManager.setRecentLocationIds(ids)
            AppLogger.d(TAG) { "Locais recentes salvos: ${recent.size}" }
        }
    }

    // ==================== AMENIDADES ====================

    fun toggleAmenity(amenity: String) {
        val current = _selectedAmenities.value.toMutableSet()
        if (current.contains(amenity)) {
            current.remove(amenity)
        } else {
            current.add(amenity)
        }
        _selectedAmenities.value = current
        applyFiltersAndSort()
    }

    fun clearAmenityFilters() {
        _selectedAmenities.value = emptySet()
        applyFiltersAndSort()
    }

    // ==================== DISPONIBILIDADE EM TEMPO REAL ====================

    fun setGameDateTime(date: LocalDate?, startTime: LocalTime?, endTime: LocalTime?) {
        _selectedDate.value = date
        _selectedTime.value = startTime
        _selectedEndTime.value = endTime
        checkAllFieldsAvailability()
    }

    private fun checkAllFieldsAvailability() {
        val date = _selectedDate.value ?: return
        val startTime = _selectedTime.value ?: return
        val endTime = _selectedEndTime.value ?: return

        viewModelScope.launch {
            val availabilityMap = mutableMapOf<String, Boolean>()

            // Para cada local, verificar disponibilidade de suas quadras
            allLocations.forEach { location ->
                val fieldsResult = locationRepository.getFieldsByLocation(location.id)
                fieldsResult.getOrNull()?.forEach { kmpField ->
                    val field = kmpField.toAndroidField()
                    val isAvailable = checkFieldAvailability(
                        field.id,
                        date,
                        startTime,
                        endTime
                    )
                    availabilityMap[field.id] = isAvailable
                }
            }

            _fieldAvailability.value = availabilityMap
        }
    }

    private suspend fun checkFieldAvailability(
        fieldId: String,
        date: LocalDate,
        startTime: LocalTime,
        endTime: LocalTime
    ): Boolean {
        return try {
            val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
            val startTimeStr = startTime.format(DateTimeFormatter.ofPattern("HH:mm"))
            val endTimeStr = endTime.format(DateTimeFormatter.ofPattern("HH:mm"))

            val result = gameRepository.checkTimeConflict(
                fieldId = fieldId,
                date = dateStr,
                startTime = startTimeStr,
                endTime = endTimeStr,
                excludeGameId = null
            )

            result.fold(
                onSuccess = { conflicts -> conflicts.isEmpty() },
                onFailure = { true } // Assumir disponível se erro
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao verificar disponibilidade", e)
            true
        }
    }

    // ==================== DETALHES DO LOCAL ====================

    fun selectLocation(location: Location) {
        _selectedLocation.value = location
        loadLocationDetails(location.id)
        addToRecentLocations(location)
    }

    fun clearSelectedLocation() {
        _selectedLocation.value = null
        _selectedLocationFields.value = emptyList()
        _selectedLocationReviews.value = emptyList()
    }

    private fun loadLocationDetails(locationId: String) {
        viewModelScope.launch {
            // Carregar quadras e reviews em paralelo
            val fieldsDeferred = async {
                locationRepository.getFieldsByLocation(locationId)
            }
            val reviewsDeferred = async {
                locationRepository.getLocationReviews(locationId)
            }

            val fieldsResult = fieldsDeferred.await()
            val reviewsResult = reviewsDeferred.await()

            fieldsResult.onSuccess { kmpFields ->
                _selectedLocationFields.value = kmpFields.toAndroidFields()
            }

            reviewsResult.onSuccess { reviews ->
                _selectedLocationReviews.value = reviews // Repository já retorna domain.model.LocationReview
            }
        }
    }

    // ==================== CRIAÇÃO INLINE DE LOCAL ====================

    fun showCreateLocationDialog() {
        _showCreateLocationDialog.value = true
        _createLocationState.value = CreateLocationState.Idle
    }

    fun hideCreateLocationDialog() {
        _showCreateLocationDialog.value = false
        _createLocationState.value = CreateLocationState.Idle
    }

    fun createLocation(
        name: String,
        address: String,
        city: String,
        state: String,
        neighborhood: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        amenities: List<String> = emptyList()
    ) {
        viewModelScope.launch {
            _createLocationState.value = CreateLocationState.Loading

            try {
                val userId = authRepository.getCurrentUserId() ?: ""
                val newLocation = Location(
                    name = name,
                    address = address,
                    city = city,
                    state = state,
                    neighborhood = neighborhood,
                    latitude = latitude,
                    longitude = longitude,
                    ownerId = userId,
                    amenities = amenities,
                    isActive = true
                )

                val result = locationRepository.createLocation(newLocation) // newLocation já é domain.model.Location
                result.fold(
                    onSuccess = { savedLocation ->
                        // Repository já retorna domain.model.Location
                        _createLocationState.value = CreateLocationState.Success(savedLocation)
                        // Recarregar a lista na cidade da nova quadra
                        if (savedLocation.city.isNotBlank()) {
                            controller.selectCity(VenueCity(savedLocation.city, savedLocation.state))
                        } else {
                            loadLocations()
                        }
                        // Fechar dialog
                        hideCreateLocationDialog()
                    },
                    onFailure = { error ->
                        // #2430: Mensagem clara para permission-denied
                        if (error is FirebaseFirestoreException &&
                            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            _createLocationState.value = CreateLocationState.Error(
                                "Sua conta não tem permissão para cadastrar quadras. Contate o suporte."
                            )
                        } else {
                            _createLocationState.value = CreateLocationState.Error(
                                FirestoreErrorMapper.toUserMessage(error.message, "Erro ao criar local")
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Erro ao criar local", e)
                _createLocationState.value = CreateLocationState.Error("Erro inesperado")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        venueJob?.cancel()
    }
}

// ==================== DATA CLASSES ====================

data class LocationWithDistance(
    val location: Location,
    val distanceKm: Double?
) {
    fun getFormattedDistance(): String {
        return distanceKm?.let {
            if (it < 1.0) {
                "${(it * 1000).toInt()} m"
            } else {
                String.format(Locale.getDefault(), "%.1f km", it)
            }
        } ?: ""
    }
}

data class UserGeoLocation(
    val latitude: Double,
    val longitude: Double
)

// ==================== ENUMS ====================

enum class LocationSortMode {
    /** Últimas utilizações do usuário primeiro, depois A-Z (padrão do produto). */
    RECENT_USE,
    NAME,
    DISTANCE,
    RATING,
    FAVORITES_FIRST
}

enum class LocationViewMode {
    LIST,
    MAP
}

// ==================== UI STATES ====================

sealed class LocationSelectorUiState {
    object Loading : LocationSelectorUiState()
    object Success : LocationSelectorUiState()
    data class Error(val message: String) : LocationSelectorUiState()
}

sealed class CreateLocationState {
    object Idle : CreateLocationState()
    object Loading : CreateLocationState()
    data class Success(val location: Location) : CreateLocationState()
    data class Error(val message: String) : CreateLocationState()
}
