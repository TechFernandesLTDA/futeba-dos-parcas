package com.futebadosparcas.data.model

import com.futebadosparcas.domain.validation.ValidationErrorCode
import com.futebadosparcas.domain.validation.ValidationHelper
import com.futebadosparcas.domain.validation.ValidationResult
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.Exclude
import java.util.Date

/**
 * Representa um local/estabelecimento onde jogos podem ser realizados.
 * Ex: "Ginásio de Esportes Apollo"
 */
@IgnoreExtraProperties
data class Location(
    @DocumentId
    val id: String = "",
    val name: String = "",
    val address: String = "", // Mantido como texto completo/legado ou calculado
    
    // Endereço Estruturado
    val cep: String = "",
    val street: String = "", // Logradouro
    val number: String = "",
    val complement: String = "",
    val district: String = "", // Bairro (substitui ou complementa neighborhood?) -> User asked for 'bairro' and model has 'neighborhood'. I'll use neighborhood, but maybe rename or keep consistent.
    val city: String = "",
    val state: String = "", // UF
    val country: String = "Brasil",
    
    // Localização detalhada
    val neighborhood: String = "", // Bairro (ex: "Portão", "Boa Vista")
    val region: String = "", // Região da cidade (ex: "Sul", "Centro")
    val latitude: Double? = null,
    val longitude: Double? = null,
    @get:PropertyName("place_id")
    @set:PropertyName("place_id")
    var placeId: String? = null,
    
    // Proprietário e Gerentes
    @get:PropertyName("owner_id")
    @set:PropertyName("owner_id")
    var ownerId: String = "",
    @get:PropertyName("managers")
    @set:PropertyName("managers")
    var managers: List<String> = emptyList(), // Lista de IDs de usuarios gerentes do local
    @get:PropertyName("is_verified")
    @set:PropertyName("is_verified")
    var isVerified: Boolean = false,
    @get:PropertyName("is_active")
    @set:PropertyName("is_active")
    var isActive: Boolean = true,

    @get:PropertyName("publication_status")
    @set:PropertyName("publication_status")
    var publicationStatus: String = "DRAFT",
    @get:PropertyName("commercial_status")
    @set:PropertyName("commercial_status")
    var commercialStatus: String = "TRIAL",
    @get:PropertyName("subscription_status")
    @set:PropertyName("subscription_status")
    var subscriptionStatus: String = "TRIAL",
    @get:PropertyName("billing_plan_code")
    @set:PropertyName("billing_plan_code")
    var billingPlanCode: String? = null,
    @get:PropertyName("billing_plan_label")
    @set:PropertyName("billing_plan_label")
    var billingPlanLabel: String? = null,
    @get:PropertyName("billing_cycle")
    @set:PropertyName("billing_cycle")
    var billingCycle: String? = null,
    @get:PropertyName("billing_base_fee_cents")
    @set:PropertyName("billing_base_fee_cents")
    var billingBaseFeeCents: Long? = null,
    @get:PropertyName("monthly_fee_cents")
    @set:PropertyName("monthly_fee_cents")
    var monthlyFeeCents: Long? = null,
    @get:PropertyName("billing_due_day")
    @set:PropertyName("billing_due_day")
    var billingDueDay: Int? = null,
    @get:PropertyName("billing_starts_at")
    @set:PropertyName("billing_starts_at")
    var billingStartsAt: Date? = null,
    @get:PropertyName("billing_expires_at")
    @set:PropertyName("billing_expires_at")
    var billingExpiresAt: Date? = null,
    @get:PropertyName("billing_exception_note")
    @set:PropertyName("billing_exception_note")
    var billingExceptionNote: String? = null,
    @get:PropertyName("venue_account_id")
    @set:PropertyName("venue_account_id")
    var venueAccountId: String? = null,
    @get:PropertyName("venue_account_status")
    @set:PropertyName("venue_account_status")
    var venueAccountStatus: String? = null,
    @get:PropertyName("venue_account_charge_scope")
    @set:PropertyName("venue_account_charge_scope")
    var venueAccountChargeScope: String? = null,
    @get:PropertyName("venue_account_plan_code")
    @set:PropertyName("venue_account_plan_code")
    var venueAccountPlanCode: String? = null,
    @get:PropertyName("venue_account_plan_label")
    @set:PropertyName("venue_account_plan_label")
    var venueAccountPlanLabel: String? = null,
    @get:PropertyName("venue_account_monthly_total_cents")
    @set:PropertyName("venue_account_monthly_total_cents")
    var venueAccountMonthlyTotalCents: Long? = null,
    @get:PropertyName("venue_account_linked_locations_count")
    @set:PropertyName("venue_account_linked_locations_count")
    var venueAccountLinkedLocationsCount: Int = 0,
    @get:PropertyName("venue_account_active_fields_count")
    @set:PropertyName("venue_account_active_fields_count")
    var venueAccountActiveFieldsCount: Int = 0,
    @get:PropertyName("published_at")
    @set:PropertyName("published_at")
    var publishedAt: Date? = null,
    @get:PropertyName("published_by")
    @set:PropertyName("published_by")
    var publishedBy: String? = null,
    @get:PropertyName("unpublished_reason")
    @set:PropertyName("unpublished_reason")
    var unpublishedReason: String? = null,
    @get:PropertyName("owner_notes")
    @set:PropertyName("owner_notes")
    var ownerNotes: String? = null,
    @get:PropertyName("admin_notes")
    @set:PropertyName("admin_notes")
    var adminNotes: String? = null,
    
    // Avaliação
    val rating: Double = 0.0,
    @get:PropertyName("rating_count")
    @set:PropertyName("rating_count")
    var ratingCount: Int = 0,
    
    // Descrição e mídia
    val description: String = "",
    @get:PropertyName("photo_url")
    @set:PropertyName("photo_url")
    var photoUrl: String? = null,
    
    // Infraestrutura (amenidades)
    val amenities: List<String> = emptyList(), // ["estacionamento", "vestiario", "churrasqueira", "bar", "restaurante"]
    
    // Contato
    val phone: String? = null,
    val website: String? = null,
    val instagram: String? = null,

    // Horário de funcionamento
    @get:PropertyName("opening_time")
    @set:PropertyName("opening_time")
    var openingTime: String = "08:00",
    @get:PropertyName("closing_time")
    @set:PropertyName("closing_time")
    var closingTime: String = "23:00",
    @get:PropertyName("operating_days")
    @set:PropertyName("operating_days")
    var operatingDays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    @get:PropertyName("min_game_duration_minutes")
    @set:PropertyName("min_game_duration_minutes")
    var minGameDurationMinutes: Int = 60,

    @get:PropertyName("time_zone")
    @set:PropertyName("time_zone")
    var timeZone: String? = null,

    // Dados Denormalizados de Fields (para reduzir queries)
    @get:PropertyName("field_count")
    @set:PropertyName("field_count")
    var fieldCount: Int = 0,
    @get:PropertyName("active_field_count")
    @set:PropertyName("active_field_count")
    var activeFieldCount: Int = 0,
    @get:PropertyName("active_field_types")
    @set:PropertyName("active_field_types")
    var activeFieldTypes: List<String> = emptyList(),
    @get:PropertyName("active_field_amenities")
    @set:PropertyName("active_field_amenities")
    var activeFieldAmenities: List<String> = emptyList(),
    @get:PropertyName("primary_field_type")
    @set:PropertyName("primary_field_type")
    var primaryFieldType: String? = null, // Tipo de campo mais comum
    @get:PropertyName("has_active_fields")
    @set:PropertyName("has_active_fields")
    var hasActiveFields: Boolean = false,
    @get:PropertyName("min_hourly_price_cents")
    @set:PropertyName("min_hourly_price_cents")
    var minHourlyPriceCents: Long? = null,
    @get:PropertyName("average_hourly_price_cents")
    @set:PropertyName("average_hourly_price_cents")
    var averageHourlyPriceCents: Long? = null,
    @get:PropertyName("games_count")
    @set:PropertyName("games_count")
    var gamesCount: Int = 0,
    @get:PropertyName("finished_games_count")
    @set:PropertyName("finished_games_count")
    var finishedGamesCount: Int = 0,
    @get:PropertyName("upcoming_games_count")
    @set:PropertyName("upcoming_games_count")
    var upcomingGamesCount: Int = 0,
    @get:PropertyName("games_this_week_count")
    @set:PropertyName("games_this_week_count")
    var gamesThisWeekCount: Int = 0,
    @get:PropertyName("games_last_30_days_count")
    @set:PropertyName("games_last_30_days_count")
    var gamesLast30DaysCount: Int = 0,
    @get:PropertyName("last_game_at")
    @set:PropertyName("last_game_at")
    var lastGameAt: Date? = null,
    @get:PropertyName("last_activity_at")
    @set:PropertyName("last_activity_at")
    var lastActivityAt: Date? = null,
    @get:PropertyName("location_stats_updated_at")
    @set:PropertyName("location_stats_updated_at")
    var locationStatsUpdatedAt: Date? = null,

    // Auditoria
    @get:ServerTimestamp
    @get:PropertyName("created_at")
    @set:PropertyName("created_at")
    var createdAt: Date? = null,
    @get:ServerTimestamp
    @get:PropertyName("updated_at")
    @set:PropertyName("updated_at")
    var updatedAt: Date? = null,

    // Quem fez a última atualização (#6 - Validação Firebase)
    @get:PropertyName("updated_by")
    @set:PropertyName("updated_by")
    var updatedBy: String? = null,

    // Novos atributos operacionais e de qualidade (20 melhorias)
    val whatsapp: String? = null,
    @get:PropertyName("rain_policy")
    @set:PropertyName("rain_policy")
    var rainPolicy: String? = null,
    @get:PropertyName("allowed_footwear")
    @set:PropertyName("allowed_footwear")
    var allowedFootwear: List<String> = emptyList(),
    @get:PropertyName("ball_provided")
    @set:PropertyName("ball_provided")
    var ballProvided: Boolean? = null,
    @get:PropertyName("bibs_provided")
    @set:PropertyName("bibs_provided")
    var bibsProvided: Boolean? = null,
    @get:PropertyName("active_field_surfaces")
    @set:PropertyName("active_field_surfaces")
    var activeFieldSurfaces: List<String> = emptyList(),
    @get:PropertyName("has_covered_field")
    @set:PropertyName("has_covered_field")
    var hasCoveredField: Boolean = false,
    @get:PropertyName("profile_completeness_score")
    @set:PropertyName("profile_completeness_score")
    var profileCompletenessScore: Int? = null,
    @get:PropertyName("profile_completeness_missing")
    @set:PropertyName("profile_completeness_missing")
    var profileCompletenessMissing: List<String> = emptyList(),
    @get:PropertyName("is_partner_verified")
    @set:PropertyName("is_partner_verified")
    var isPartnerVerified: Boolean = false,
    @get:PropertyName("rating_pitch")
    @set:PropertyName("rating_pitch")
    var ratingPitch: Double? = null,
    @get:PropertyName("rating_lighting")
    @set:PropertyName("rating_lighting")
    var ratingLighting: Double? = null,
    @get:PropertyName("rating_facilities")
    @set:PropertyName("rating_facilities")
    var ratingFacilities: Double? = null,
    @get:PropertyName("rating_service")
    @set:PropertyName("rating_service")
    var ratingService: Double? = null,
    @get:PropertyName("gps_checkin_reliability")
    @set:PropertyName("gps_checkin_reliability")
    var gpsCheckinReliability: Double? = null,
    @get:PropertyName("recommended_checkin_method")
    @set:PropertyName("recommended_checkin_method")
    var recommendedCheckinMethod: String? = null,

    // Validação comunitária ("Wiki de Quadras")
    @get:PropertyName("community_verified_count")
    @set:PropertyName("community_verified_count")
    var communityVerifiedCount: Int = 0,
    @get:PropertyName("last_community_verified_at")
    @set:PropertyName("last_community_verified_at")
    var lastCommunityVerifiedAt: Date? = null,
    @get:PropertyName("freshness_status")
    @set:PropertyName("freshness_status")
    var freshnessStatus: String? = null,
    @get:PropertyName("pending_corrections_count")
    @set:PropertyName("pending_corrections_count")
    var pendingCorrectionsCount: Int = 0
) {
    // Bloco de inicializacao para normalizar valores
    init {
        // Normaliza rating para o range válido (0.0 - 5.0)
        rating.coerceIn(ValidationHelper.RATING_MIN, ValidationHelper.RATING_MAX)

        // Normaliza ratingCount para valor não-negativo
        ratingCount = ratingCount.coerceAtLeast(0)

        // Normaliza duração mínima para pelo menos 30 minutos
        minGameDurationMinutes = minGameDurationMinutes.coerceAtLeast(30)
    }

    constructor() : this(id = "")

    // ==================== VALIDAÇÃO ====================

    /**
     * Valida todos os campos do local antes de salvar.
     *
     * @return Lista de erros de validação (vazia se tudo válido)
     */
    @Exclude
    fun validate(): List<ValidationResult.Invalid> {
        val errors = mutableListOf<ValidationResult.Invalid>()

        // Validação de nome (obrigatório, 2-100 chars)
        val nameResult = ValidationHelper.validateName(name, "name")
        if (nameResult is ValidationResult.Invalid) {
            errors.add(nameResult)
        }

        // Validação de CEP (opcional, mas se preenchido deve ser válido)
        val cepResult = ValidationHelper.validateCep(cep, "cep", required = false)
        if (cepResult is ValidationResult.Invalid) {
            errors.add(cepResult)
        }

        // Validação de rating (0.0-5.0) — mesmo template do helper
        val ratingResult = ValidationHelper.validateRating(rating, "rating")
        if (ratingResult is ValidationResult.Invalid) errors.add(ratingResult)

        // Validação de ownerId obrigatório (#4596: chave localizada)
        if (ownerId.isBlank()) {
            errors.add(
                ValidationResult.Invalid(
                    "owner_id",
                    "Local deve ter um proprietário",
                    ValidationErrorCode.REQUIRED_FIELD,
                    "validation_model.owner_required"
                )
            )
        }

        // Validação de timestamps
        val timestampResult = ValidationHelper.validateTimestampOrder(createdAt, updatedAt)
        if (timestampResult is ValidationResult.Invalid) {
            errors.add(timestampResult)
        }

        // Validação de coordenadas (#29 - Validação de coordenadas) — nulas são permitidas
        latitude?.let { lat ->
            if (lat < -90.0 || lat > 90.0) {
                errors.add(
                    ValidationResult.Invalid(
                        "latitude",
                        "Latitude deve estar entre -90 e 90",
                        ValidationErrorCode.OUT_OF_RANGE,
                        "validation_model.latitude_range"
                    )
                )
            }
        }
        longitude?.let { lng ->
            if (lng < -180.0 || lng > 180.0) {
                errors.add(
                    ValidationResult.Invalid(
                        "longitude",
                        "Longitude deve estar entre -180 e 180",
                        ValidationErrorCode.OUT_OF_RANGE,
                        "validation_model.longitude_range"
                    )
                )
            }
        }

        // Validação de endereço (se preenchido, tamanho máximo)
        val addressResult = ValidationHelper.validateLength(address, "address", 0, ValidationHelper.DESCRIPTION_MAX_LENGTH)
        if (addressResult is ValidationResult.Invalid) errors.add(addressResult)

        // Validação de cidade (se preenchido, tamanho máximo)
        val cityResult = ValidationHelper.validateLength(city, "city", 0, ValidationHelper.NAME_MAX_LENGTH)
        if (cityResult is ValidationResult.Invalid) errors.add(cityResult)

        // Validação de dias de funcionamento (1-7 representando seg-dom)
        if (operatingDays.any { it < 1 || it > 7 }) {
            errors.add(
                ValidationResult.Invalid(
                    "operating_days",
                    "Dias de funcionamento devem estar entre 1 (seg) e 7 (dom)",
                    ValidationErrorCode.OUT_OF_RANGE,
                    "validation_model.operating_days_range"
                )
            )
        }

        // Validação de fieldCount não-negativo
        if (fieldCount < 0) {
            errors.add(
                ValidationResult.Invalid(
                    "field_count",
                    "Contagem de quadras não pode ser negativa",
                    ValidationErrorCode.NEGATIVE_VALUE,
                    "validation_model.field_count_negative"
                )
            )
        }

        return errors
    }

    /**
     * Verifica se o local é válido para salvar.
     */
    @Exclude
    fun isValid(): Boolean = validate().isEmpty()

    /**
     * Retorna endereco formatado completo
     */
    @Exclude
    fun getFullAddress(): String {
        return if (city.isNotEmpty() && state.isNotEmpty()) {
            "$address - $city, $state"
        } else {
            address
        }
    }

    /**
     * Verifica se um usuario eh o dono do local
     */
    @Exclude
    fun isOwner(userId: String): Boolean = ownerId == userId

    /**
     * Verifica se um usuario eh gerente do local
     */
    @Exclude
    fun isManager(userId: String): Boolean = managers.contains(userId)

    /**
     * Verifica se um usuario tem permissao para gerenciar o local (dono ou gerente)
     */
    @Exclude
    fun canManage(userId: String): Boolean = isOwner(userId) || isManager(userId)

    @Exclude
    fun isCommerciallyAvailable(): Boolean =
        isActive &&
            isVerified &&
            publicationStatus == "PUBLISHED" &&
            subscriptionStatus in setOf("TRIAL", "ACTIVE") &&
            hasActiveFields
}

/**
 * Representa uma quadra/campo dentro de um local.
 * Ex: "Quadra 1 - Futsal" ou "Campo 2 - Society"
 */
data class Field(
    @DocumentId
    val id: String = "",
    @get:PropertyName("location_id")
    @set:PropertyName("location_id")
    var locationId: String = "",
    val name: String = "", // Ex: "Quadra 1", "Campo 2"
    val type: String = "SOCIETY", // SOCIETY, FUTSAL, CAMPO
    val description: String? = null,
    @get:PropertyName("photo_url")
    @set:PropertyName("photo_url")
    var photoUrl: String? = null,
    @get:PropertyName("is_active")
    @set:PropertyName("is_active")
    var isActive: Boolean = true,
    @get:PropertyName("hourly_price")
    @set:PropertyName("hourly_price")
    var hourlyPrice: Double = 0.0,
    @get:PropertyName("photos")
    @set:PropertyName("photos")
    var photos: List<String> = emptyList(),

    // Permissões
    @get:PropertyName("managers")
    @set:PropertyName("managers")
    var managers: List<String> = emptyList(), // Lista de IDs de usuários gerentes
    
    // Detalhes da quadra
    val surface: String? = null, // Grama Sintética, Natural, Taco...
    @get:PropertyName("is_covered")
    @set:PropertyName("is_covered")
    var isCovered: Boolean = false,
    val dimensions: String? = null // "30x15m"
) {
    constructor() : this(id = "")

    @Exclude
    fun getTypeEnum(): FieldType = try {
        FieldType.valueOf(type) // Try exact match first
    } catch (e: Exception) {
        // Try simple name matching if uppercase fails
        try {
             FieldType.entries.firstOrNull { it.name.equals(type, ignoreCase = true) } ?: FieldType.SOCIETY
        } catch (e2: Exception) {
             FieldType.SOCIETY
        }
    }

    @Exclude
    fun getDisplayName(): String {
        return "$name (${getTypeEnum().displayName})"
    }
}

/**
 * Tipos de quadra/campo disponíveis
 */
enum class FieldType(val displayName: String) {
    SOCIETY("Society"),
    FUTSAL("Futsal"),
    CAMPO("Campo"),
    AREIA("Areia"),
    OUTROS("Outros");

    // Helper para dropdown
    override fun toString(): String {
        return displayName
    }
}

/**
 * Classe auxiliar para agrupar um local com suas quadras
 */
data class LocationWithFields(
    val location: Location,
    val fields: List<Field>
) {
    /**
     * Agrupa os campos por tipo
     */
    @Exclude
    fun getFieldsByType(): Map<FieldType, List<Field>> {
        return fields.groupBy { it.getTypeEnum() }
    }
}
