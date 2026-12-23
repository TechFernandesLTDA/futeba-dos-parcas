package com.futebadosparcas.ui.locations

import android.net.Uri
import androidx.annotation.StringRes
import com.futebadosparcas.R
import com.futebadosparcas.util.AppLogger
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.data.datasource.FieldPhotoDataSource
import com.futebadosparcas.domain.model.FieldType
import com.futebadosparcas.data.model.Location as AndroidLocation
import com.futebadosparcas.data.model.LocationReview as AndroidLocationReview
// KmpUser removed - using domain.model.User directly
import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.LocationReview
import com.futebadosparcas.domain.model.User as KmpUser
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.domain.repository.AddressRepository as KmpAddressRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.LocationAnalytics
import com.futebadosparcas.util.LocationEditTracker
import com.google.firebase.firestore.FirebaseFirestoreException
import com.futebadosparcas.util.LocationError
import com.futebadosparcas.util.LocationErrorHandler
import com.futebadosparcas.util.LocationSources
import com.futebadosparcas.util.RecoveryAction
import com.futebadosparcas.util.toAndroidLocation
import com.futebadosparcas.util.toAndroidField
import com.futebadosparcas.util.toAndroidLocationReview
import com.futebadosparcas.util.toAndroidLocationReviews
import com.futebadosparcas.util.toAndroidCashboxEntry
import com.futebadosparcas.util.toAndroidCashboxEntries
import com.futebadosparcas.util.toAndroidGroupInvites
import com.futebadosparcas.util.toKmpSchedule
import com.futebadosparcas.util.toKmpLocation
import com.futebadosparcas.util.toKmpLocationReview
import com.futebadosparcas.util.toKmpGameTemplate
import com.futebadosparcas.util.toKmpCashboxFilter
import com.futebadosparcas.util.toKmpCashboxEntry
import com.futebadosparcas.util.toKmpNotificationType
import com.futebadosparcas.data.service.CommunityVenueIntelligenceService
import com.futebadosparcas.data.service.LiveVenueIntelligence
import com.futebadosparcas.data.service.VenueSelfServiceSnapshot
import com.futebadosparcas.domain.model.CrossValidationAttribute
import com.futebadosparcas.domain.model.OwnershipClaimRole
import com.futebadosparcas.domain.model.PriceTimeSlot
import com.futebadosparcas.domain.model.VenueModality
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

class LocationDetailViewModel(
    application: android.app.Application,
    private val locationRepository: LocationRepository,
    private val userRepository: UserRepository,
    private val addressRepository: KmpAddressRepository,
    private val locationAnalytics: LocationAnalytics,
    private val fieldPhotoDataSource: FieldPhotoDataSource
) : androidx.lifecycle.AndroidViewModel(application) {

    companion object {
        private const val TAG = "LocationDetailViewModel"
    }

    private val _uiState = MutableStateFlow<LocationDetailUiState>(LocationDetailUiState.Success(AndroidLocation(), emptyList()))
    val uiState: StateFlow<LocationDetailUiState> = _uiState

    private val _cepError = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val cepError: SharedFlow<String> = _cepError.asSharedFlow()

    private val _fieldOwners = MutableStateFlow<List<KmpUser>>(emptyList())
    val fieldOwners: StateFlow<List<KmpUser>> = _fieldOwners

    private val _liveIntelligence = MutableStateFlow<LiveVenueIntelligence?>(null)
    val liveIntelligence: StateFlow<LiveVenueIntelligence?> = _liveIntelligence

    private val _selfServiceSnapshot = MutableStateFlow(VenueSelfServiceSnapshot())
    val selfServiceSnapshot: StateFlow<VenueSelfServiceSnapshot> = _selfServiceSnapshot

    private val _communityActionLoading = MutableStateFlow(false)
    val communityActionLoading: StateFlow<Boolean> = _communityActionLoading

    private val _communityActionMessage = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val communityActionMessage: SharedFlow<String> = _communityActionMessage

    private var currentLocation: AndroidLocation? = null

    // Job tracking para evitar race conditions
    private var loadLocationJob: Job? = null
    private var loadDataJob: Job? = null
    private var searchCepJob: Job? = null

    // Armazena a fonte de navegação para rastreamento
    private var navigationSource: String = LocationSources.LIST

    init {
        loadFieldOwners()
    }

    /**
     * Define a fonte de navegação para rastreamento de analytics.
     * Deve ser chamado antes de loadLocation quando aplicável.
     */
    fun setNavigationSource(source: String) {
        navigationSource = source
    }

    private fun loadFieldOwners() {
        viewModelScope.launch {
            userRepository.getFieldOwners().onSuccess { owners ->
                _fieldOwners.value = owners
            }
        }
    }

    fun createLocation(
        name: String,
        address: String,
        phone: String?,
        openingTime: String,
        closingTime: String,
        minDuration: Int,
        region: String,
        neighborhood: String,
        description: String,
        amenities: List<String>,
        isActive: Boolean,
        instagram: String,
        cep: String,
        street: String,
        number: String,
        complement: String,
        city: String,
        state: String,
        country: String,
        selectedOwnerId: String? = null
    ) {
         viewModelScope.launch {
            _uiState.value = LocationDetailUiState.Loading

            val currentUserId = userRepository.getCurrentUserId()
            if (currentUserId == null) {
                _uiState.value = LocationDetailUiState.Error.auth("Usuário não autenticado")
                return@launch
            }

            val finalOwnerId = selectedOwnerId ?: currentUserId

            val newLocation = AndroidLocation(
                ownerId = finalOwnerId,
                name = name,
                address = address,
                phone = phone,
                openingTime = openingTime,
                closingTime = closingTime,
                minGameDurationMinutes = minDuration,
                region = region,
                neighborhood = neighborhood,
                description = description,
                amenities = amenities,
                isActive = isActive,
                instagram = instagram,
                cep = cep,
                street = street,
                number = number,
                complement = complement,
                city = city,
                state = state,
                country = country,
                createdAt = java.util.Date()
            )

            // Validar antes de salvar
            val validationErrors = newLocation.validate()
            if (validationErrors.isNotEmpty()) {
                // #4596: mensagens localizadas via chave (fallback para PT do modelo).
                _uiState.value = LocationDetailUiState.Error(
                    validationErrors.joinToString(", ") {
                        com.futebadosparcas.ui.validation.ValidationMessages.resolve(getApplication(), it)
                    }
                )
                return@launch
            }

            locationRepository.createLocation(newLocation.toKmpLocation()).fold(
                onSuccess = { kmpLocation ->
                    currentLocation = kmpLocation.toAndroidLocation()
                    // Rastreia criação de local
                    locationAnalytics.trackLocationCreated(kmpLocation.id)
                    _uiState.value = LocationDetailUiState.Success(kmpLocation.toAndroidLocation(), emptyList())
                },
                onFailure = { error ->
                    // #2430: Mensagem clara para permission-denied
                    if (error is FirebaseFirestoreException &&
                        error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        _uiState.value = LocationDetailUiState.Error.auth(
                            "Sua conta não tem permissão para cadastrar quadras. Contate o suporte.",
                            "permission_denied"
                        )
                    } else {
                        _uiState.value = LocationDetailUiState.Error.fromThrowable(error)
                    }
                }
            )
        }
    }

    fun loadLocation(locationId: String) {
        // Cancelar job anterior para evitar race conditions
        loadLocationJob?.cancel()
        loadLocationJob = viewModelScope.launch {
            _uiState.value = LocationDetailUiState.Loading

            val locResult = locationRepository.getLocationById(locationId)

            locResult.fold(
                onSuccess = { kmpLocation ->
                    currentLocation = kmpLocation.toAndroidLocation()
                    // Rastreia abertura de detalhes do local
                    locationAnalytics.trackLocationDetailOpened(
                        locationId = kmpLocation.id,
                        source = navigationSource
                    )
                    loadData(kmpLocation.id, kmpLocation.toAndroidLocation())
                    refreshLiveVenueIntelligence(kmpLocation.id)
                },
                onFailure = { error ->
                    _uiState.value = LocationDetailUiState.Error.fromThrowable(error)
                }
            )
        }
    }

    private fun loadData(locationId: String, location: AndroidLocation) {
        // Cancelar job anterior para evitar race conditions
        loadDataJob?.cancel()
        loadDataJob = viewModelScope.launch {
            val fieldsDeferred = async { locationRepository.getFieldsByLocation(locationId) }
            val reviewsDeferred = async { locationRepository.getLocationReviews(locationId) }

            val fieldsResult = fieldsDeferred.await()
            val reviewsResult = reviewsDeferred.await()

            if (fieldsResult.isSuccess) {
                 _uiState.value = LocationDetailUiState.Success(
                     location,
                     fieldsResult.getOrNull() ?: emptyList(), // Repository retorna domain.model.Field
                     reviewsResult.getOrNull()?.map { it.toAndroidLocationReview() } ?: emptyList() // Converter para data.model
                 )
            } else {
                 val exception = fieldsResult.exceptionOrNull()
                 _uiState.value = if (exception != null) {
                     LocationDetailUiState.Error.fromThrowable(exception)
                 } else {
                     LocationDetailUiState.Error("Erro ao carregar dados")
                 }
            }
        }
    }

    fun updateLocation(
        name: String,
        address: String,
        phone: String?,
        openingTime: String,
        closingTime: String,
        minDuration: Int,
        region: String,
        neighborhood: String,
        description: String,
        amenities: List<String>,
        isActive: Boolean,
        instagram: String,
        cep: String,
        street: String,
        number: String,
        complement: String,
        city: String,
        state: String,
        country: String,
        selectedOwnerId: String? = null
    ) {
        val location = currentLocation ?: return

        val fullAddress = "${street}, ${number} - ${city}"
        val finalOwnerId = selectedOwnerId ?: location.ownerId

        val updatedLocation = location.copy(
            ownerId = finalOwnerId,
            name = name,
            address = fullAddress,
            phone = phone,
            openingTime = openingTime,
            closingTime = closingTime,
            minGameDurationMinutes = minDuration,
            region = region,
            neighborhood = neighborhood,
            description = description,
            amenities = amenities,
            isActive = isActive,
            instagram = instagram,
            cep = cep,
            street = street,
            number = number,
            complement = complement,
            city = city,
            state = state,
            country = country,
            updatedAt = java.util.Date()
        )

        // Validar antes de salvar
        val validationErrors = updatedLocation.validate()
        if (validationErrors.isNotEmpty()) {
            _uiState.value = LocationDetailUiState.Error(
                validationErrors.joinToString(", ") {
                    com.futebadosparcas.ui.validation.ValidationMessages.resolve(getApplication(), it)
                }
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = LocationDetailUiState.Loading
            locationRepository.updateLocation(updatedLocation.toKmpLocation()).fold(
                onSuccess = { kmpLocation ->
                    currentLocation = updatedLocation
                    loadData(updatedLocation.id, updatedLocation)
                },
                onFailure = { error ->
                    _uiState.value = LocationDetailUiState.Error.fromThrowable(error)
                }
            )
        }
    }

    fun searchCep(cep: String) {
        searchCepJob?.cancel()
        searchCepJob = viewModelScope.launch {
            val currentSuccess = uiState.value as? LocationDetailUiState.Success

            addressRepository.getAddressByCep(cep).fold(
                onSuccess = { address ->
                    val currentState = currentLocation ?: AndroidLocation()
                    val updated = currentState.copy(
                        cep = address.cep,
                        street = address.street,
                        neighborhood = address.neighborhood,
                        city = address.city,
                        state = address.state,
                        country = address.country,
                        address = "${address.street}, ${address.neighborhood}, ${address.city} - ${address.state}"
                    )
                    currentLocation = updated

                    _uiState.value = LocationDetailUiState.Success(
                        location = updated,
                        fields = currentSuccess?.fields ?: emptyList(),
                        reviews = currentSuccess?.reviews ?: emptyList()
                    )
                },
                onFailure = { error ->
                    val detail = FirestoreErrorMapper.toUserMessage(error.message, "")
                        .takeIf { it.isNotBlank() && it != "Não foi possível concluir a operação. Tente novamente." }
                    val message = if (detail != null) {
                        "CEP não encontrado: $detail"
                    } else {
                        getApplication<android.app.Application>().getString(R.string.create_game_cep_not_found)
                    }
                    _cepError.emit(message)
                }
            )
        }
    }

    fun updateCoordinates(fullAddress: String) {
        viewModelScope.launch {
             addressRepository.getGeocode(fullAddress).onSuccess { latLng ->
                 val current = currentLocation ?: return@onSuccess
                 val updated = current.copy(
                     latitude = latLng.latitude,
                     longitude = latLng.longitude
                 )
                 currentLocation = updated
                 val currentSuccess = uiState.value as? LocationDetailUiState.Success
                 if (currentSuccess != null) {
                     _uiState.value = LocationDetailUiState.Success(
                            location = updated,
                            fields = currentSuccess.fields,
                            reviews = currentSuccess.reviews
                     )
                 }
             }
        }
    }

    fun addField(
        name: String,
        type: FieldType,
        price: Double,
        isActive: Boolean,
        photoUri: Uri?,
        surface: String?,
        isCovered: Boolean,
        dimensions: String?
    ) {
        val location = currentLocation ?: return
        viewModelScope.launch {
            _uiState.value = LocationDetailUiState.Loading

            // Gerar ID temporário para o field (será substituído pelo ID real após criação)
            val tempFieldId = System.currentTimeMillis().toString()

            // Upload da foto usando FieldPhotoDataSource (com validação e compressão)
            var photosList = emptyList<String>()
            if (photoUri != null) {
                AppLogger.d(TAG) { "Uploading field photo for new field in location: ${location.id}" }

                when (val result = fieldPhotoDataSource.uploadFieldPhoto(location.id, tempFieldId, photoUri)) {
                    is FieldPhotoDataSource.UploadResult.Success -> {
                        AppLogger.d(TAG) { "Field photo uploaded successfully: ${result.url}" }
                        photosList = listOf(result.url)
                    }
                    is FieldPhotoDataSource.UploadResult.FileTooLarge -> {
                        AppLogger.w(TAG) { "Field photo too large" }
                        _uiState.value = LocationDetailUiState.Error("Imagem muito grande. O tamanho máximo é 3MB.")
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.InvalidImage -> {
                        AppLogger.w(TAG) { "Invalid field photo" }
                        _uiState.value = LocationDetailUiState.Error("Arquivo inválido. Selecione uma imagem JPEG, PNG ou WebP.")
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.Error -> {
                        AppLogger.e(TAG, "Error uploading field photo: ${result.message}")
                        _uiState.value = LocationDetailUiState.Error(
                            FirestoreErrorMapper.toUserMessage(result.message, "Erro ao fazer upload da imagem")
                        )
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.Progress -> {
                        // Progresso não deveria ser retornado na versão simplificada
                    }
                }
            }

            val newField = Field(
                locationId = location.id,
                name = name,
                type = type.name,
                hourlyPrice = price,
                isActive = isActive,
                photos = photosList,
                surface = surface,
                isCovered = isCovered,
                dimensions = dimensions
            )
            locationRepository.createField(newField).fold(
                onSuccess = { loadData(location.id, location) },
                onFailure = { error -> _uiState.value = LocationDetailUiState.Error.fromThrowable(error) }
            )
        }
    }

    fun updateField(
        fieldId: String,
        name: String,
        type: FieldType,
        price: Double,
        isActive: Boolean,
        photoUri: Uri?,
        surface: String?,
        isCovered: Boolean,
        dimensions: String?
    ) {
        val location = currentLocation ?: return

        viewModelScope.launch {
            _uiState.value = LocationDetailUiState.Loading

            val currentUser = userRepository.getCurrentUser().getOrNull()
            if (currentUser == null) {
                _uiState.value = LocationDetailUiState.Error.auth("Usuário não autenticado")
                return@launch
            }

            val isOwner = location.ownerId == currentUser.id
            val isLocationManager = location.managers.contains(currentUser.id)
            val isAdmin = currentUser.role == "ADMIN"

            var currentField: Field? = null
             locationRepository.getFieldById(fieldId).onSuccess {
                currentField = it // Repository já retorna domain.model.Field
            }.onFailure {
                _uiState.value = LocationDetailUiState.Error("Quadra não encontrada")
                return@launch
            }

            val field = currentField ?: run {
                _uiState.value = LocationDetailUiState.Error("Quadra não encontrada")
                return@launch
            }
            val isFieldManager = field.managers.contains(currentUser.id)

            // Verifica permissao: deve ser owner do local, gerente do local, gerente do campo, ou admin
            if (!isOwner && !isLocationManager && !isFieldManager && !isAdmin) {
                 _uiState.value = LocationDetailUiState.Error.auth(
                     "Sem permissão para editar esta quadra",
                     "permission_denied",
                     R.string.location_detail_error_edit_permission
                 )
                 return@launch
            }

            // Gerentes de campo nao podem alterar status Ativo/Inativo
            if (isFieldManager && !isOwner && !isLocationManager && !isAdmin) {
                if (isActive != field.isActive) {
                     _uiState.value = LocationDetailUiState.Error.auth("Gerentes de campo não podem alterar status Ativo/Inativo", "permission_denied")
                     return@launch
                }
            }

            // Owners e gerentes do local nao podem alterar status Ativo/Inativo (apenas admin)
            if ((isOwner || isLocationManager) && !isAdmin) {
                if (isActive != field.isActive) {
                     _uiState.value = LocationDetailUiState.Error.auth("Apenas Administradores podem alterar o status Ativo/Inativo", "permission_denied")
                     return@launch
                }
            }

            var currentPhotos = field.photos
            if (photoUri != null) {
                AppLogger.d(TAG) { "Uploading field photo for field: $fieldId in location: ${location.id}" }

                when (val result = fieldPhotoDataSource.uploadFieldPhoto(location.id, fieldId, photoUri)) {
                    is FieldPhotoDataSource.UploadResult.Success -> {
                        AppLogger.d(TAG) { "Field photo uploaded successfully: ${result.url}" }
                        currentPhotos = listOf(result.url)
                    }
                    is FieldPhotoDataSource.UploadResult.FileTooLarge -> {
                        AppLogger.w(TAG) { "Field photo too large" }
                        _uiState.value = LocationDetailUiState.Error("Imagem muito grande. O tamanho máximo é 3MB.")
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.InvalidImage -> {
                        AppLogger.w(TAG) { "Invalid field photo" }
                        _uiState.value = LocationDetailUiState.Error("Arquivo inválido. Selecione uma imagem JPEG, PNG ou WebP.")
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.Error -> {
                        AppLogger.e(TAG, "Error uploading field photo: ${result.message}")
                        _uiState.value = LocationDetailUiState.Error(
                            FirestoreErrorMapper.toUserMessage(result.message, "Erro ao fazer upload da imagem")
                        )
                        return@launch
                    }
                    is FieldPhotoDataSource.UploadResult.Progress -> {
                        // Progresso não deveria ser retornado na versão simplificada
                    }
                }
            }

            val updatedField = field.copy(
                name = name,
                type = type.name,
                hourlyPrice = price,
                isActive = isActive,
                photos = currentPhotos,
                surface = surface,
                isCovered = isCovered,
                dimensions = dimensions
            )

            locationRepository.updateField(updatedField).fold(
                onSuccess = {
                    loadData(location.id, location)
                },
                onFailure = { error ->
                    _uiState.value = LocationDetailUiState.Error.fromThrowable(error)
                }
            )
        }
    }

    fun addReview(rating: Float, comment: String) {
        val location = currentLocation ?: return
        viewModelScope.launch {
             _uiState.value = LocationDetailUiState.Loading
             val currentUserResult = userRepository.getCurrentUser()
             val currentUser = currentUserResult.getOrNull()
             if (currentUser == null) {
                 _uiState.value = LocationDetailUiState.Error.auth("Usuário não logado")
                 return@launch
             }
             val review = AndroidLocationReview(
                 locationId = location.id,
                 userId = currentUser.id,
                 userName = currentUser.name,
                 userPhotoUrl = currentUser.photoUrl,
                 rating = rating,
                 comment = comment
             )
             locationRepository.addLocationReview(review.toKmpLocationReview()).fold(
                 onSuccess = { loadData(location.id, location) },
                 onFailure = { error -> _uiState.value = LocationDetailUiState.Error.fromThrowable(error) }
             )
        }
    }

    fun refreshLiveVenueIntelligence(locationId: String) {
        if (locationId.isBlank()) return
        viewModelScope.launch {
            CommunityVenueIntelligenceService.fetchLiveVenueIntelligence(locationId)
                .onSuccess { _liveIntelligence.value = it }
                .onFailure { AppLogger.w(TAG) { "Falha ao carregar inteligência comunitária de $locationId: ${it.message}" } }
        }
        viewModelScope.launch {
            CommunityVenueIntelligenceService.fetchVenueSelfService(locationId)
                .onSuccess { _selfServiceSnapshot.value = it }
                .onFailure { AppLogger.w(TAG) { "Falha ao carregar fotos/resenha de $locationId: ${it.message}" } }
        }
    }

    fun submitCommunityPriceReport(
        locationId: String,
        modality: VenueModality,
        timeSlot: PriceTimeSlot,
        hourlyPrice: Double?,
        perPlayerPrice: Double?,
        notes: String?,
        onSuccess: () -> Unit = {}
    ) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.submitPriceReport(
                locationId = locationId,
                modality = modality,
                timeSlot = timeSlot,
                hourlyPrice = hourlyPrice,
                perPlayerPrice = perPlayerPrice,
                notes = notes
            ).fold(
                onSuccess = { points ->
                    _communityActionMessage.tryEmit(
                        if (points > 0) "Preço registrado! +$points pts na sua reputação." else "Preço registrado com sucesso!"
                    )
                    refreshLiveVenueIntelligence(locationId)
                    onSuccess()
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "enviar preço comunitário")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun submitCommunityCrossValidation(
        locationId: String,
        attribute: CrossValidationAttribute,
        vote: String,
        notes: String? = null
    ) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.submitCrossValidation(
                locationId = locationId,
                attribute = attribute,
                vote = vote,
                notes = notes
            ).fold(
                onSuccess = { points ->
                    val label = if (vote == "CONFIRM") "Confirmação" else "Contestação"
                    _communityActionMessage.tryEmit(
                        if (points > 0) "$label registrada! +$points pts." else "$label registrada!"
                    )
                    refreshLiveVenueIntelligence(locationId)
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "registrar validação cruzada")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun submitCommunityOwnershipClaim(
        locationId: String,
        ownerName: String,
        role: OwnershipClaimRole,
        phone: String,
        email: String,
        cnpj: String?,
        proofNote: String?,
        onSuccess: () -> Unit = {}
    ) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.submitOwnershipClaim(
                locationId = locationId,
                ownerName = ownerName,
                role = role,
                phone = phone,
                email = email,
                cnpj = cnpj,
                proofNote = proofNote
            ).fold(
                onSuccess = {
                    _communityActionMessage.tryEmit(
                        "Solicitação enviada! Nossa equipe retornará em ${it.supportEmail}."
                    )
                    refreshLiveVenueIntelligence(locationId)
                    onSuccess()
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "enviar reivindicação")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun uploadCommunityPhoto(locationId: String, uri: Uri, category: String = "PITCH", caption: String? = null) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.uploadAndSubmitCommunityPhoto(
                context = getApplication(),
                locationId = locationId,
                uri = uri,
                category = category,
                caption = caption
            ).fold(
                onSuccess = { (status, points) ->
                    val msg = if (status == "APPROVED") {
                        "Foto publicada na galeria! +$points pts."
                    } else {
                        "Foto enviada para validação comunitária! +$points pts."
                    }
                    _communityActionMessage.tryEmit(msg)
                    refreshLiveVenueIntelligence(locationId)
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "enviar foto da quadra")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun voteCommunityPhoto(locationId: String, photoId: String, vote: String) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.voteCommunityVenuePhoto(locationId, photoId, vote).fold(
                onSuccess = { status ->
                    val msg = when (status) {
                        "APPROVED" -> "Foto confirmada e promovida à galeria!"
                        "REJECTED" -> "Foto removida pelo consenso."
                        else -> "Voto registrado (+5 pts)."
                    }
                    _communityActionMessage.tryEmit(msg)
                    refreshLiveVenueIntelligence(locationId)
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "votar na foto")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun postVenueCommunityMessage(locationId: String, type: String, message: String) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.postVenueCommunityMessage(locationId, type, message).fold(
                onSuccess = { points ->
                    _communityActionMessage.tryEmit("Publicado na resenha! +$points pts.")
                    refreshLiveVenueIntelligence(locationId)
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "publicar recado")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    fun reactVenueCommunityMessage(locationId: String, postId: String, action: String) {
        if (locationId.isBlank() || _communityActionLoading.value) return
        viewModelScope.launch {
            _communityActionLoading.value = true
            CommunityVenueIntelligenceService.reactVenueCommunityMessage(locationId, postId, action).fold(
                onSuccess = { status ->
                    if (action == "FLAG") {
                        _communityActionMessage.tryEmit(
                            if (status == "HIDDEN_BY_COMMUNITY") "Mensagem ocultada pela comunidade." else "Sinalização registrada."
                        )
                    }
                    refreshLiveVenueIntelligence(locationId)
                },
                onFailure = { error ->
                    _communityActionMessage.tryEmit(
                        FirestoreErrorMapper.toUserMessage(error.message, "reagir à mensagem")
                    )
                }
            )
            _communityActionLoading.value = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        loadLocationJob?.cancel()
        loadDataJob?.cancel()
        searchCepJob?.cancel()
    }
}

sealed class LocationDetailUiState {
    data object Loading : LocationDetailUiState()
    data class Success(
        val location: AndroidLocation,
        val fields: List<Field>,
        val reviews: List<AndroidLocationReview> = emptyList()
    ) : LocationDetailUiState()

    /**
     * Estado de erro com informações contextuais para recuperação.
     *
     * @param message Mensagem de erro para exibição
     * @param errorType Tipo categorizado do erro para tratamento específico
     * @param recoveryAction Ação sugerida para recuperação do erro
     * @param originalThrowable Exceção original para logging/debug (opcional)
     */
    data class Error(
        val message: String,
        val errorType: LocationError = LocationErrorHandler.fromMessage(message),
        val recoveryAction: RecoveryAction = LocationErrorHandler.getRecoveryAction(
            LocationErrorHandler.fromMessage(message)
        ),
        val originalThrowable: Throwable? = null,
        @StringRes val errorResId: Int? = null
    ) : LocationDetailUiState() {

        companion object {
            /**
             * Cria um estado de erro a partir de um Throwable.
             * Categoriza automaticamente o erro e determina a ação de recuperação.
             */
            fun fromThrowable(throwable: Throwable): Error {
                val errorType = LocationErrorHandler.categorizeError(throwable)
                return Error(
                    message = FirestoreErrorMapper.toUserMessage(throwable.message, "Erro ao carregar local"),
                    errorType = errorType,
                    recoveryAction = LocationErrorHandler.getRecoveryAction(errorType),
                    originalThrowable = throwable
                )
            }

            /**
             * Cria um estado de erro de validação com campos específicos.
             */
            fun validation(fields: List<String>, message: String): Error {
                val errorType = LocationError.Validation(fields)
                return Error(
                    message = message,
                    errorType = errorType,
                    recoveryAction = RecoveryAction.FixFields(fields)
                )
            }

            /**
             * Cria um estado de erro de autenticação.
             */
            fun auth(
                message: String,
                reason: String = "not_authenticated",
                @StringRes errorResId: Int? = null,
            ): Error {
                val errorType = LocationError.Auth(reason)
                return Error(
                    message = message,
                    errorType = errorType,
                    recoveryAction = LocationErrorHandler.getRecoveryAction(errorType),
                    errorResId = errorResId
                )
            }
        }
    }
}
