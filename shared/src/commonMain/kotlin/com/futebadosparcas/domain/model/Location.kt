package com.futebadosparcas.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Representa um local/estabelecimento onde jogos podem ser realizados.
 * Ex: "Ginásio de Esportes Apollo"
 */
@Serializable
data class Location(
    val id: String = "",
    val name: String = "",
    val address: String = "", // Mantido como texto completo/legado ou calculado

    // Endereço Estruturado
    val cep: String = "",
    val street: String = "", // Logradouro
    val number: String = "",
    val complement: String = "",
    val district: String = "", // Bairro
    val city: String = "",
    val state: String = "", // UF
    val country: String = "Brasil",

    // Localização detalhada
    val neighborhood: String = "", // Bairro (ex: "Portão", "Boa Vista")
    val region: String = "", // Região da cidade (ex: "Sul", "Centro")
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("place_id") val placeId: String? = null,

    // Proprietário e Gerentes
    @SerialName("owner_id") val ownerId: String = "",
    val managers: List<String> = emptyList(), // Lista de IDs de usuários gerentes do local
    @SerialName("is_verified") val isVerified: Boolean = false,
    @SerialName("is_active") val isActive: Boolean = true,

    // Status comercial/publicacao (controlado por admin/backend)
    @SerialName("publication_status") val publicationStatus: String = "DRAFT",
    @SerialName("commercial_status") val commercialStatus: String = "TRIAL",
    @SerialName("subscription_status") val subscriptionStatus: String = "TRIAL",
    @SerialName("billing_plan_code") val billingPlanCode: String? = null,
    @SerialName("billing_plan_label") val billingPlanLabel: String? = null,
    @SerialName("billing_cycle") val billingCycle: String? = null,
    @SerialName("billing_base_fee_cents") val billingBaseFeeCents: Long? = null,
    @SerialName("monthly_fee_cents") val monthlyFeeCents: Long? = null,
    @SerialName("billing_due_day") val billingDueDay: Int? = null,
    @SerialName("billing_starts_at") val billingStartsAt: Long? = null,
    @SerialName("billing_expires_at") val billingExpiresAt: Long? = null,
    @SerialName("billing_exception_note") val billingExceptionNote: String? = null,
    @SerialName("venue_account_id") val venueAccountId: String? = null,
    @SerialName("venue_account_status") val venueAccountStatus: String? = null,
    @SerialName("venue_account_charge_scope") val venueAccountChargeScope: String? = null,
    @SerialName("venue_account_plan_code") val venueAccountPlanCode: String? = null,
    @SerialName("venue_account_plan_label") val venueAccountPlanLabel: String? = null,
    @SerialName("venue_account_monthly_total_cents") val venueAccountMonthlyTotalCents: Long? = null,
    @SerialName("venue_account_linked_locations_count") val venueAccountLinkedLocationsCount: Int = 0,
    @SerialName("venue_account_active_fields_count") val venueAccountActiveFieldsCount: Int = 0,
    @SerialName("published_at") val publishedAt: Long? = null,
    @SerialName("published_by") val publishedBy: String? = null,
    @SerialName("unpublished_reason") val unpublishedReason: String? = null,
    @SerialName("owner_notes") val ownerNotes: String? = null,
    @SerialName("admin_notes") val adminNotes: String? = null,

    // Avaliação
    val rating: Double = 0.0,
    @SerialName("rating_count") val ratingCount: Int = 0,

    // Descrição e mídia
    val description: String = "",
    @SerialName("photo_url") val photoUrl: String? = null,

    // Infraestrutura (amenidades)
    val amenities: List<String> = emptyList(), // ["estacionamento", "vestiario", "churrasqueira", "bar", "restaurante"]
    @SerialName("amenities_normalized") val amenitiesNormalized: List<String> = emptyList(),

    // Contato
    val phone: String? = null,
    val website: String? = null,
    val instagram: String? = null,

    // Horário de funcionamento
    @SerialName("opening_time") val openingTime: String = "08:00",
    @SerialName("closing_time") val closingTime: String = "23:00",
    @SerialName("operating_days") val operatingDays: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7),
    @SerialName("min_game_duration_minutes") val minGameDurationMinutes: Int = 60,

    // Fuso IANA do local (ex.: "America/Sao_Paulo"). Documentos legados sem o
    // campo ficam nulos e recebem DEFAULT_LOCATION_TIME_ZONE no ponto de consumo.
    @SerialName("time_zone") val timeZone: String? = null,

    // Dados Denormalizados de Fields (para reduzir queries)
    @SerialName("field_count") val fieldCount: Int = 0,
    @SerialName("active_field_count") val activeFieldCount: Int = 0,
    @SerialName("active_field_types") val activeFieldTypes: List<String> = emptyList(),
    @SerialName("active_field_amenities") val activeFieldAmenities: List<String> = emptyList(),
    @SerialName("primary_field_type") val primaryFieldType: String? = null, // Tipo de campo mais comum
    @SerialName("has_active_fields") val hasActiveFields: Boolean = false,
    @SerialName("min_hourly_price_cents") val minHourlyPriceCents: Long? = null,
    @SerialName("average_hourly_price_cents") val averageHourlyPriceCents: Long? = null,
    @SerialName("games_count") val gamesCount: Int = 0,
    @SerialName("finished_games_count") val finishedGamesCount: Int = 0,
    @SerialName("upcoming_games_count") val upcomingGamesCount: Int = 0,
    @SerialName("games_this_week_count") val gamesThisWeekCount: Int = 0,
    @SerialName("games_last_30_days_count") val gamesLast30DaysCount: Int = 0,
    @SerialName("last_game_at") val lastGameAt: Long? = null,
    @SerialName("last_activity_at") val lastActivityAt: Long? = null,
    @SerialName("location_stats_updated_at") val locationStatsUpdatedAt: Long? = null,

    // Novos atributos operacionais e de qualidade (20 melhorias)
    @SerialName("whatsapp") val whatsapp: String? = null,
    @SerialName("opening_hours_by_day") val openingHoursByDay: Map<String, DaySchedule> = emptyMap(),
    @SerialName("rain_policy") val rainPolicy: String? = null,
    @SerialName("allowed_footwear") val allowedFootwear: List<String> = emptyList(),
    @SerialName("ball_provided") val ballProvided: Boolean? = null,
    @SerialName("bibs_provided") val bibsProvided: Boolean? = null,
    @SerialName("active_field_surfaces") val activeFieldSurfaces: List<String> = emptyList(),
    @SerialName("has_covered_field") val hasCoveredField: Boolean = false,
    @SerialName("min_pricing_rule_cents") val minPricingRuleCents: Long? = null,
    @SerialName("profile_completeness_score") val profileCompletenessScore: Int? = null,
    @SerialName("profile_completeness_missing") val profileCompletenessMissing: List<String> = emptyList(),
    @SerialName("is_partner_verified") val isPartnerVerified: Boolean = false,
    @SerialName("rating_pitch") val ratingPitch: Double? = null,
    @SerialName("rating_lighting") val ratingLighting: Double? = null,
    @SerialName("rating_facilities") val ratingFacilities: Double? = null,
    @SerialName("rating_service") val ratingService: Double? = null,
    @SerialName("gps_checkin_reliability") val gpsCheckinReliability: Double? = null,
    @SerialName("recommended_checkin_method") val recommendedCheckinMethod: String? = null,
    @SerialName("photo_categories") val photoCategories: Map<String, List<String>> = emptyMap(),

    // Validação comunitária ("Wiki de Quadras")
    @SerialName("community_verified_count") val communityVerifiedCount: Int = 0,
    @SerialName("last_community_verified_at") val lastCommunityVerifiedAt: Long? = null,
    @SerialName("freshness_status") val freshnessStatus: String? = null,
    @SerialName("pending_corrections_count") val pendingCorrectionsCount: Int = 0,

    // Auditoria
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null
) {
    /**
     * Retorna endereco formatado completo
     */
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
    fun isOwner(userId: String): Boolean = ownerId == userId

    /**
     * Verifica se um usuario eh gerente do local
     */
    fun isManager(userId: String): Boolean = managers.contains(userId)

    /**
     * Verifica se um usuario tem permissao para gerenciar o local (dono ou gerente)
     */
    fun canManage(userId: String): Boolean = isOwner(userId) || isManager(userId)

    fun isCommerciallyAvailable(): Boolean =
        isActive &&
            isVerified &&
            publicationStatus == "PUBLISHED" &&
            subscriptionStatus in setOf("TRIAL", "ACTIVE") &&
            hasActiveFields

    /**
     * Retorna o fuso IANA efetivo do local, aplicando o fallback legado
     * (DEFAULT_LOCATION_TIME_ZONE) quando ausente ou em branco. Espelha a Web.
     */
    fun effectiveTimeZone(): String =
        timeZone?.takeIf { it.isNotBlank() } ?: DEFAULT_LOCATION_TIME_ZONE

    companion object {
        const val DEFAULT_LOCATION_TIME_ZONE = "America/Sao_Paulo"
    }
}

/**
 * Representa uma quadra/campo dentro de um local.
 * Ex: "Quadra 1 - Futsal" ou "Campo 2 - Society"
 */
@Serializable
data class Field(
    val id: String = "",
    @SerialName("location_id") val locationId: String = "",
    val name: String = "", // Ex: "Quadra 1", "Campo 2"
    val type: String = "SOCIETY", // SOCIETY, FUTSAL, CAMPO
    val description: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("hourly_price") val hourlyPrice: Double = 0.0,
    val photos: List<String> = emptyList(),

    // Permissões
    val managers: List<String> = emptyList(), // Lista de IDs de usuários gerentes

    // Detalhes da quadra
    val surface: String? = null, // Grama Sintética, Natural, Taco...
    @SerialName("is_covered") val isCovered: Boolean = false,
    val dimensions: String? = null, // "30x15m"
    @SerialName("pricing_rules") val pricingRules: List<FieldPricingRule> = emptyList()
) {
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

    fun getDisplayName(): String {
        return "$name (${getTypeEnum().displayName})"
    }
}

/**
 * Classe auxiliar para agrupar um local com suas quadras
 */
@Serializable
data class LocationWithFields(
    val location: Location,
    val fields: List<Field>
) {
    /**
     * Agrupa os campos por tipo
     */
    fun getFieldsByType(): Map<FieldType, List<Field>> {
        return fields.groupBy { it.getTypeEnum() }
    }
}

/**
 * Avaliação de um local
 */
@Serializable
data class LocationReview(
    val id: String = "",
    @SerialName("location_id") val locationId: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("user_name") val userName: String = "",
    @SerialName("user_photo_url") val userPhotoUrl: String? = null,
    val rating: Float = 0f,
    val comment: String = "",
    @SerialName("created_at") val createdAt: Long? = null
) {
    init {
        require(rating in 0f..5f) { "rating deve estar entre 0 e 5: $rating" }
    }
}

/**
 * Dados para migração/criação de locais
 */
@Serializable
data class LocationMigrationData(
    val nameKey: String,
    val cep: String,
    val street: String,
    val number: String,
    val complement: String = "",
    val neighborhood: String,
    val city: String,
    val state: String,
    val region: String = "",
    val country: String = "Brasil",

    // Additional Info
    val phone: String? = null,
    val whatsapp: String? = null, // To prioritize
    val instagram: String? = null,
    val description: String? = null,
    val amenities: List<String> = emptyList(),
    val openingTime: String? = null, // "HH:mm"
    val closingTime: String? = null, // "HH:mm"
    val modalities: List<String> = emptyList(), // For default fields creation
    val numFieldsEstimation: Int = 1
)

/**
 * Horario de funcionamento por dia da semana (`mon`..`sun`).
 */
@Serializable
data class DaySchedule(
    val open: String = "08:00",
    val close: String = "23:00",
    val closed: Boolean = false
)

/**
 * Regra de preco dinamica por quadra (avulso, mensalista, prime, fim de semana, combo).
 */
@Serializable
data class FieldPricingRule(
    val label: String = "",
    @SerialName("hourly_price_cents") val hourlyPriceCents: Long = 0L,
    @SerialName("applies_to") val appliesTo: String = "AVULSO",
    val days: List<Int> = emptyList(),
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null
)
