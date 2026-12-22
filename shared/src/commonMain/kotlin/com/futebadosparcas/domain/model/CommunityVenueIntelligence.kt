package com.futebadosparcas.domain.model

import com.futebadosparcas.domain.util.GroupWhatsAppBuilder
import com.futebadosparcas.domain.util.LocationCompletenessCalculator
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * E-mail oficial de suporte e reivindicação de propriedade de quadras.
 */
const val COMMUNITY_SUPPORT_EMAIL: String = "contato@techfernandes.com.br"

/**
 * Status de origem/verificação comunitária de um local.
 * Espelha `CommunityVenueStatus` no backend (`functions/`) e `specs/feat-2026-12-22-community-venues-intelligence.md`.
 */
@Serializable
enum class CommunityVenueStatus(val displayName: String) {
    @SerialName("COMMUNITY_DRAFT")
    COMMUNITY_DRAFT("Rascunho comunitário"),

    @SerialName("COMMUNITY_VERIFIED")
    COMMUNITY_VERIFIED("Verificada pela comunidade"),

    @SerialName("OFFICIAL")
    OFFICIAL("Parceira oficial");

    companion object {
        fun fromString(value: String?): CommunityVenueStatus {
            val normalized = value?.trim()?.uppercase() ?: return COMMUNITY_DRAFT
            return entries.firstOrNull { it.name == normalized } ?: COMMUNITY_DRAFT
        }
    }
}

/**
 * Nível de reputação/confiança do contribuidor no ecossistema de quadras.
 */
@Serializable
enum class ContributorTier(
    val displayName: String,
    val description: String,
    val minPoints: Int,
    val minTrustScore: Int,
    val minValidations: Int,
    val trustWeight: Double
) {
    @SerialName("OLHEIRO")
    OLHEIRO(
        displayName = "Olheiro",
        description = "Começando a mapear quadras da região",
        minPoints = 0,
        minTrustScore = 0,
        minValidations = 0,
        trustWeight = 1.0
    ),

    @SerialName("BOLEIRO_VERIFICADO")
    BOLEIRO_VERIFICADO(
        displayName = "Boleiro Verificado",
        description = "Contribuições consistentes e confiáveis",
        minPoints = 50,
        minTrustScore = 52,
        minValidations = 0,
        trustWeight = 1.25
    ),

    @SerialName("CURADOR")
    CURADOR(
        displayName = "Curador",
        description = "Referência local em informações de quadras",
        minPoints = 200,
        minTrustScore = 68,
        minValidations = 10,
        trustWeight = 1.5
    ),

    @SerialName("EMBAIXADOR")
    EMBAIXADOR(
        displayName = "Embaixador",
        description = "Alta precisão e liderança na comunidade",
        minPoints = 500,
        minTrustScore = 80,
        minValidations = 25,
        trustWeight = 1.8
    );

    companion object {
        fun fromString(value: String?): ContributorTier {
            val normalized = value?.trim()?.uppercase() ?: return OLHEIRO
            return entries.firstOrNull { it.name == normalized } ?: OLHEIRO
        }

        /**
         * Deriva o nível de contribuidor conforme fórmula canônica (spec §5.5):
         * - EMBAIXADOR: points >= 500 && trustScore >= 80 && validationsCount >= 25
         * - CURADOR: points >= 200 && trustScore >= 68 && validationsCount >= 10
         * - BOLEIRO_VERIFICADO: points >= 50 && trustScore >= 52
         * - OLHEIRO: padrão
         */
        fun fromStats(points: Int, trustScore: Int, validationsCount: Int = 0): ContributorTier = when {
            points >= EMBAIXADOR.minPoints &&
                trustScore >= EMBAIXADOR.minTrustScore &&
                validationsCount >= EMBAIXADOR.minValidations -> EMBAIXADOR
            points >= CURADOR.minPoints &&
                trustScore >= CURADOR.minTrustScore &&
                validationsCount >= CURADOR.minValidations -> CURADOR
            points >= BOLEIRO_VERIFICADO.minPoints &&
                trustScore >= BOLEIRO_VERIFICADO.minTrustScore -> BOLEIRO_VERIFICADO
            else -> OLHEIRO
        }

        /**
         * Deriva o nível aproximado apenas a partir dos pontos acumulados.
         */
        fun fromPoints(points: Int): ContributorTier = when {
            points >= EMBAIXADOR.minPoints -> EMBAIXADOR
            points >= CURADOR.minPoints -> CURADOR
            points >= BOLEIRO_VERIFICADO.minPoints -> BOLEIRO_VERIFICADO
            else -> OLHEIRO
        }
    }
}

/**
 * Faixa de horário utilizada nos relatos de preço comunitário.
 */
@Serializable
enum class PriceTimeSlot(val displayName: String) {
    @SerialName("WEEKDAY_DAY")
    WEEKDAY_DAY("Dia útil (diurno)"),

    @SerialName("WEEKDAY_NIGHT")
    WEEKDAY_NIGHT("Dia útil (noturno)"),

    @SerialName("WEEKEND")
    WEEKEND("Fim de semana");

    companion object {
        fun fromString(value: String?): PriceTimeSlot {
            val normalized = value?.trim()?.uppercase() ?: return WEEKDAY_NIGHT
            return entries.firstOrNull { it.name == normalized } ?: WEEKDAY_NIGHT
        }
    }
}

/**
 * Modalidade esportiva para preços e cadastro comunitário de quadras.
 * Mantém paridade com `FieldType` e o contrato canônico do backend.
 */
@Serializable
enum class VenueModality(val displayName: String) {
    @SerialName("SOCIETY")
    SOCIETY("Society"),

    @SerialName("FUTSAL")
    FUTSAL("Futsal"),

    @SerialName("CAMPO")
    CAMPO("Campo"),

    @SerialName("AREIA")
    AREIA("Areia"),

    @SerialName("OUTROS")
    OUTROS("Outros");

    companion object {
        fun fromString(value: String?): VenueModality {
            val normalized = value?.trim()?.uppercase() ?: return SOCIETY
            return entries.firstOrNull { it.name == normalized } ?: OUTROS
        }

        fun fromFieldType(fieldType: FieldType): VenueModality = fromString(fieldType.name)
    }
}

/**
 * Atributos suportados pela validação cruzada multi-sinal.
 */
@Serializable
enum class CrossValidationAttribute(val wireName: String, val displayName: String) {
    @SerialName("price")
    PRICE("price", "Preço"),

    @SerialName("surface")
    SURFACE("surface", "Piso"),

    @SerialName("lighting")
    LIGHTING("lighting", "Iluminação"),

    @SerialName("cover")
    COVER("cover", "Cobertura"),

    @SerialName("parking")
    PARKING("parking", "Estacionamento"),

    @SerialName("showers")
    SHOWERS("showers", "Vestiário / Chuveiros"),

    @SerialName("hours")
    HOURS("hours", "Horário"),

    @SerialName("whatsapp")
    WHATSAPP("whatsapp", "WhatsApp"),

    @SerialName("operational_status")
    OPERATIONAL_STATUS("operational_status", "Status de funcionamento");

    companion object {
        fun fromString(value: String?): CrossValidationAttribute? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireName == normalized || it.name.lowercase() == normalized }
        }
    }
}

/**
 * Papel informado por quem solicita reivindicação de propriedade da quadra.
 */
@Serializable
enum class OwnershipClaimRole(val displayName: String) {
    @SerialName("OWNER")
    OWNER("Proprietário(a)"),

    @SerialName("MANAGER")
    MANAGER("Gerente"),

    @SerialName("PARTNER")
    PARTNER("Sócio(a)"),

    @SerialName("AUTHORIZED_REPRESENTATIVE")
    AUTHORIZED_REPRESENTATIVE("Representante autorizado(a)");

    companion object {
        fun fromString(value: String?): OwnershipClaimRole {
            val normalized = value?.trim()?.uppercase() ?: return OWNER
            return entries.firstOrNull { it.name == normalized } ?: OWNER
        }
    }
}

/**
 * Status do fluxo de análise de reivindicação de propriedade.
 */
@Serializable
enum class OwnershipClaimStatus(val displayName: String) {
    @SerialName("PENDING_REVIEW")
    PENDING_REVIEW("Em análise"),

    @SerialName("CONTACTED")
    CONTACTED("Contato realizado"),

    @SerialName("APPROVED")
    APPROVED("Aprovada"),

    @SerialName("REJECTED")
    REJECTED("Recusada");

    companion object {
        fun fromString(value: String?): OwnershipClaimStatus {
            val normalized = value?.trim()?.uppercase() ?: return PENDING_REVIEW
            return entries.firstOrNull { it.name == normalized } ?: PENDING_REVIEW
        }
    }
}

/**
 * Nível de confiança da estimativa comunitária de preços.
 */
@Serializable
enum class PricingConfidenceLevel(val displayName: String) {
    @SerialName("HIGH")
    HIGH("Confiança alta"),

    @SerialName("MEDIUM")
    MEDIUM("Confiança média"),

    @SerialName("LOW")
    LOW("Confiança baixa"),

    @SerialName("NONE")
    NONE("Sem dados suficientes");

    companion object {
        fun fromString(value: String?): PricingConfidenceLevel? {
            val normalized = value?.trim()?.uppercase() ?: return null
            return entries.firstOrNull { it.name == normalized }
        }
    }
}

/**
 * Resumo estatístico de preços para uma faixa de horário específica.
 */
@Serializable
data class TimeSlotPricingSummary(
    @SerialName("median_hourly") val medianHourly: Double? = null,
    @SerialName("min_hourly") val minHourly: Double? = null,
    @SerialName("max_hourly") val maxHourly: Double? = null,
    @SerialName("median_per_player") val medianPerPlayer: Double? = null,
    @SerialName("sample_count") val sampleCount: Int = 0
)

/**
 * Quebra de preços comunitários por modalidade.
 */
@Serializable
data class ModalityPricingBreakdown(
    @SerialName("median_hourly") val medianHourly: Double? = null,
    @SerialName("min_hourly") val minHourly: Double? = null,
    @SerialName("max_hourly") val maxHourly: Double? = null,
    @SerialName("median_per_player") val medianPerPlayer: Double? = null,
    @SerialName("sample_count") val sampleCount: Int = 0,
    @SerialName("by_time_slot") val byTimeSlot: Map<String, TimeSlotPricingSummary> = emptyMap()
)

/**
 * Agregado de preços comunitários armazenado em `locations/{id}.community_pricing`.
 */
@Serializable
data class CommunityPricingSummary(
    @SerialName("median_hourly") val medianHourly: Double? = null,
    @SerialName("min_hourly") val minHourly: Double? = null,
    @SerialName("max_hourly") val maxHourly: Double? = null,
    @SerialName("median_per_player") val medianPerPlayer: Double? = null,
    @SerialName("confidence_score") val confidenceScore: Double = 0.0,
    @SerialName("confidence_level") val confidenceLevel: String? = null,
    @SerialName("sample_count") val sampleCount: Int = 0,
    @SerialName("outlier_count") val outlierCount: Int = 0,
    @SerialName("by_modality") val byModality: Map<String, ModalityPricingBreakdown> = emptyMap(),
    @SerialName("updated_at") val updatedAt: Long? = null
) {
    /**
     * Indica se há ao menos uma amostra válida de preço/hora para exibição.
     */
    fun hasData(): Boolean =
        sampleCount > 0 && ((medianHourly != null && medianHourly > 0.0) ||
            (minHourly != null && minHourly > 0.0) ||
            (maxHourly != null && maxHourly > 0.0))

    /**
     * Retorna o nível de confiança resolvido a partir do rótulo do backend ou do score/amostras.
     */
    fun resolvedConfidenceLevel(): PricingConfidenceLevel =
        CommunityVenueIntelligenceFormatter.resolveConfidenceLevel(
            confidenceLevel = confidenceLevel,
            confidenceScore = confidenceScore,
            sampleCount = sampleCount
        )

    /**
     * Retorna o percentual de confiança normalizado (0..100).
     */
    fun normalizedConfidencePercent(): Int {
        if (sampleCount <= 0 && confidenceScore <= 0.0) return 0
        val raw = if (confidenceScore in 0.0..1.0 && confidenceScore > 0.0) {
            confidenceScore * 100.0
        } else {
            confidenceScore
        }
        return raw.toInt().coerceIn(0, 100)
    }
}

/**
 * Pontuação de inteligência e frescor de uma quadra na comunidade.
 */
@Serializable
data class VenueIntelligenceScore(
    @SerialName("location_id") val locationId: String = "",
    @SerialName("community_status") val communityStatus: CommunityVenueStatus = CommunityVenueStatus.COMMUNITY_DRAFT,
    @SerialName("community_intelligence_score") val communityIntelligenceScore: Int = 0,
    @SerialName("freshness_score") val freshnessScore: Int = 0,
    @SerialName("community_contributors_count") val communityContributorsCount: Int = 0,
    @SerialName("community_validations_count") val communityValidationsCount: Int = 0,
    @SerialName("games_count") val gamesCount: Int = 0,
    @SerialName("reviews_count") val reviewsCount: Int = 0,
    @SerialName("has_active_ownership_claim") val hasActiveOwnershipClaim: Boolean = false
) {
    fun clampedIntelligenceScore(): Int = communityIntelligenceScore.coerceIn(0, 100)

    fun clampedFreshnessScore(): Int = freshnessScore.coerceIn(0, 100)

    fun isVerifiedOrOfficial(): Boolean =
        communityStatus == CommunityVenueStatus.COMMUNITY_VERIFIED ||
            communityStatus == CommunityVenueStatus.OFFICIAL

    fun intelligenceLabel(): String = when (clampedIntelligenceScore()) {
        in 80..100 -> "Excelente"
        in 60..79 -> "Confiável"
        in 35..59 -> "Em evolução"
        else -> "Dados iniciais"
    }

    fun freshnessLabel(): String = when (clampedFreshnessScore()) {
        in 80..100 -> "Atualizada recentemente"
        in 50..79 -> "Relativamente atual"
        in 25..49 -> "Precisa de revisão"
        else -> "Desatualizada"
    }
}

/**
 * Rascunho de reivindicação de propriedade enviado pelo dono/gerente da quadra.
 */
@Serializable
data class OwnerClaimDraft(
    @SerialName("location_id") val locationId: String = "",
    @SerialName("location_name") val locationName: String = "",
    val city: String = "",
    val state: String = "",
    @SerialName("owner_name") val ownerName: String = "",
    val role: OwnershipClaimRole = OwnershipClaimRole.OWNER,
    val phone: String = "",
    val email: String = "",
    val cnpj: String? = null,
    @SerialName("proof_note") val proofNote: String? = null,
    @SerialName("games_count") val gamesCount: Int = 0,
    @SerialName("reviews_count") val reviewsCount: Int = 0,
    @SerialName("contributors_count") val contributorsCount: Int = 0,
    @SerialName("intelligence_score") val intelligenceScore: Int = 0
) {
    /**
     * Valida os campos mínimos obrigatórios para envio da reivindicação.
     */
    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        if (locationId.isBlank()) errors += "Quadra não identificada."
        if (ownerName.trim().length < 2) errors += "Informe o nome completo do responsável."
        val phoneDigits = phone.filter { it.isDigit() }
        if (phoneDigits.length < 10) errors += "Informe um telefone ou WhatsApp válido com DDD."
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !trimmedEmail.contains("@") || !trimmedEmail.contains(".")) {
            errors += "Informe um e-mail válido para retorno."
        }
        return errors
    }

    fun isValidForSubmission(): Boolean = validationErrors().isEmpty()
}

/**
 * Formatadores e construtores de links puros (Android + iOS) para
 * Inteligência Comunitária de Quadras e reivindicação de propriedade.
 */
object CommunityVenueIntelligenceFormatter {

    const val SUPPORT_EMAIL: String = COMMUNITY_SUPPORT_EMAIL

    fun formatBrl(amount: Double): String = GroupWhatsAppBuilder.formatBrl(amount)

    /**
     * Formata faixa de preço por hora em BRL (ex.: "R$ 150,00 – R$ 220,00/h" ou "R$ 180,00/h").
     */
    fun formatBrlRange(
        minHourly: Double?,
        maxHourly: Double?,
        medianHourly: Double? = null
    ): String {
        val validMin = minHourly?.takeIf { it.isFinite() && it > 0.0 }
        val validMax = maxHourly?.takeIf { it.isFinite() && it > 0.0 }
        val validMedian = medianHourly?.takeIf { it.isFinite() && it > 0.0 }

        return when {
            validMin != null && validMax != null && validMax > validMin ->
                "${formatBrl(validMin)} – ${formatBrl(validMax)}/h"
            validMedian != null -> "${formatBrl(validMedian)}/h"
            validMin != null -> "${formatBrl(validMin)}/h"
            validMax != null -> "${formatBrl(validMax)}/h"
            else -> "Preço ainda não informado"
        }
    }

    /**
     * Resolve o nível de confiança a partir do rótulo do servidor ou heurística de score/amostras.
     */
    fun resolveConfidenceLevel(
        confidenceLevel: String?,
        confidenceScore: Double = 0.0,
        sampleCount: Int = 0
    ): PricingConfidenceLevel {
        PricingConfidenceLevel.fromString(confidenceLevel)?.let { return it }
        if (sampleCount <= 0) return PricingConfidenceLevel.NONE
        val normalizedScore = if (confidenceScore in 0.0..1.0 && confidenceScore > 0.0) {
            confidenceScore * 100.0
        } else {
            confidenceScore
        }
        return when {
            normalizedScore >= 75.0 -> PricingConfidenceLevel.HIGH
            normalizedScore >= 40.0 -> PricingConfidenceLevel.MEDIUM
            else -> PricingConfidenceLevel.LOW
        }
    }

    /**
     * Formata o rótulo amigável de confiança em pt-BR.
     */
    fun formatConfidenceLabel(
        confidenceLevel: String?,
        confidenceScore: Double = 0.0,
        sampleCount: Int = 0
    ): String {
        val level = resolveConfidenceLevel(confidenceLevel, confidenceScore, sampleCount)
        return when (level) {
            PricingConfidenceLevel.HIGH -> "Confiança alta"
            PricingConfidenceLevel.MEDIUM -> "Confiança média"
            PricingConfidenceLevel.LOW -> "Confiança baixa"
            PricingConfidenceLevel.NONE -> "Sem amostras"
        }
    }

    /**
     * Formata a contagem de relatos comunitários em português natural.
     */
    fun formatSampleCountLabel(sampleCount: Int): String = when {
        sampleCount <= 0 -> "Nenhum relato ainda"
        sampleCount == 1 -> "1 relato da comunidade"
        else -> "$sampleCount relatos da comunidade"
    }

    /**
     * Constrói o assunto padrão para e-mail de reivindicação de propriedade.
     */
    fun buildOwnerClaimSubject(locationName: String): String {
        val safeName = locationName.trim().ifEmpty { "Minha quadra" }
        return "Reivindicação de propriedade - $safeName"
    }

    /**
     * Constrói o corpo de mensagem pré-formatado (usado tanto no e-mail quanto no WhatsApp).
     */
    fun buildOwnerClaimMessage(draft: OwnerClaimDraft): String {
        val venueName = draft.locationName.trim().ifEmpty { "Quadra no Futeba dos Parças" }
        val locationLabel = listOf(draft.city.trim(), draft.state.trim())
            .filter { it.isNotEmpty() }
            .joinToString("/")
        val lines = mutableListOf(
            "Olá, equipe Futeba dos Parças!",
            "",
            "Sou ${draft.role.displayName.lowercase()} da quadra \"$venueName\"${if (locationLabel.isNotEmpty()) " ($locationLabel)" else ""} e gostaria de reivindicar a administração oficial do perfil.",
            ""
        )
        if (draft.locationId.isNotBlank()) {
            lines += "ID da quadra: ${draft.locationId.trim()}"
        }
        if (draft.ownerName.isNotBlank()) {
            lines += "Responsável: ${draft.ownerName.trim()}"
        }
        if (draft.phone.isNotBlank()) {
            lines += "Telefone/WhatsApp: ${draft.phone.trim()}"
        }
        if (draft.email.isNotBlank()) {
            lines += "E-mail: ${draft.email.trim()}"
        }
        draft.cnpj?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "CNPJ: $it"
        }
        draft.proofNote?.trim()?.takeIf { it.isNotEmpty() }?.let {
            lines += "Observações: $it"
        }
        lines += ""
        lines += "Resumo atual da quadra no app:"
        lines += "- Jogos registrados: ${draft.gamesCount.coerceAtLeast(0)}"
        lines += "- Avaliações: ${draft.reviewsCount.coerceAtLeast(0)}"
        lines += "- Contribuidores: ${draft.contributorsCount.coerceAtLeast(0)}"
        lines += "- Score de inteligência: ${draft.intelligenceScore.coerceIn(0, 100)}/100"
        return lines.joinToString("\n")
    }

    /**
     * Monta URL `mailto:` pré-preenchida para `contato@techfernandes.com.br`.
     */
    fun buildOwnerClaimMailtoUrl(
        draft: OwnerClaimDraft,
        supportEmail: String = SUPPORT_EMAIL
    ): String {
        val target = supportEmail.trim().ifEmpty { SUPPORT_EMAIL }
        val subject = GroupWhatsAppBuilder.percentEncodeUtf8(buildOwnerClaimSubject(draft.locationName))
        val body = GroupWhatsAppBuilder.percentEncodeUtf8(buildOwnerClaimMessage(draft))
        return "mailto:$target?subject=$subject&body=$body"
    }

    /**
     * Monta URL de WhatsApp (`https://wa.me/...`) pré-preenchida para reivindicação de propriedade.
     * Quando [supportWhatsAppDigits] é nulo/vazio, abre o compartilhador padrão do WhatsApp
     * com o texto preenchido sem inventar um número fictício.
     */
    fun buildOwnerClaimWhatsAppUrl(
        draft: OwnerClaimDraft,
        supportWhatsAppDigits: String? = null
    ): String {
        val normalizedDigits = LocationCompletenessCalculator.formatBrazilianWhatsAppDigits(supportWhatsAppDigits)
        val encodedText = GroupWhatsAppBuilder.percentEncodeUtf8(buildOwnerClaimMessage(draft))
        return if (normalizedDigits != null) {
            "https://wa.me/$normalizedDigits?text=$encodedText"
        } else {
            "https://wa.me/?text=$encodedText"
        }
    }
}
