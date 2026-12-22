package com.futebadosparcas.domain.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommunityVenueIntelligenceTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `enums comunitarios fazem parse tolerante e serializam no contrato canonico`() {
        assertEquals(ContributorTier.BOLEIRO_VERIFICADO, ContributorTier.fromString(" boleiro_verificado "))
        assertEquals(ContributorTier.OLHEIRO, ContributorTier.fromString("INEXISTENTE"))
        assertEquals(ContributorTier.OLHEIRO, ContributorTier.fromPoints(0))
        assertEquals(ContributorTier.BOLEIRO_VERIFICADO, ContributorTier.fromPoints(50))
        assertEquals(ContributorTier.CURADOR, ContributorTier.fromPoints(200))
        assertEquals(ContributorTier.EMBAIXADOR, ContributorTier.fromPoints(500))

        // Spec §5.5 exact tier thresholds (points + trustScore + validationsCount)
        assertEquals(ContributorTier.OLHEIRO, ContributorTier.fromStats(points = 60, trustScore = 50, validationsCount = 0))
        assertEquals(ContributorTier.BOLEIRO_VERIFICADO, ContributorTier.fromStats(points = 50, trustScore = 52, validationsCount = 0))
        assertEquals(ContributorTier.BOLEIRO_VERIFICADO, ContributorTier.fromStats(points = 250, trustScore = 70, validationsCount = 9))
        assertEquals(ContributorTier.CURADOR, ContributorTier.fromStats(points = 200, trustScore = 68, validationsCount = 10))
        assertEquals(ContributorTier.CURADOR, ContributorTier.fromStats(points = 520, trustScore = 82, validationsCount = 24))
        assertEquals(ContributorTier.EMBAIXADOR, ContributorTier.fromStats(points = 500, trustScore = 80, validationsCount = 25))

        // Spec §5.2 exact trust weights
        assertEquals(1.0, ContributorTier.OLHEIRO.trustWeight)
        assertEquals(1.25, ContributorTier.BOLEIRO_VERIFICADO.trustWeight)
        assertEquals(1.5, ContributorTier.CURADOR.trustWeight)
        assertEquals(1.8, ContributorTier.EMBAIXADOR.trustWeight)

        assertEquals(PriceTimeSlot.WEEKDAY_DAY, PriceTimeSlot.fromString("WEEKDAY_DAY"))
        assertEquals(PriceTimeSlot.WEEKDAY_NIGHT, PriceTimeSlot.fromString("weekday_night"))
        assertEquals(PriceTimeSlot.WEEKEND, PriceTimeSlot.fromString("WEEKEND"))
        assertEquals(PriceTimeSlot.WEEKDAY_NIGHT, PriceTimeSlot.fromString(null))

        assertEquals(VenueModality.AREIA, VenueModality.fromString("areia"))
        assertEquals(VenueModality.FUTSAL, VenueModality.fromFieldType(FieldType.FUTSAL))
        assertEquals(VenueModality.OUTROS, VenueModality.fromString("BASQUETE"))

        assertEquals(CommunityVenueStatus.COMMUNITY_VERIFIED, CommunityVenueStatus.fromString("COMMUNITY_VERIFIED"))
        assertEquals(CommunityVenueStatus.COMMUNITY_DRAFT, CommunityVenueStatus.fromString(null))

        assertEquals(CrossValidationAttribute.OPERATIONAL_STATUS, CrossValidationAttribute.fromString("operational_status"))
        assertEquals(CrossValidationAttribute.WHATSAPP, CrossValidationAttribute.fromString("WHATSAPP"))
        assertEquals(null, CrossValidationAttribute.fromString("invalido"))

        assertEquals(OwnershipClaimRole.AUTHORIZED_REPRESENTATIVE, OwnershipClaimRole.fromString("authorized_representative"))
        assertEquals(OwnershipClaimStatus.PENDING_REVIEW, OwnershipClaimStatus.fromString("PENDING_REVIEW"))
    }

    @Test
    fun `CommunityPricingSummary serializa em snake_case e resolve confianca`() {
        val summary = CommunityPricingSummary(
            medianHourly = 180.0,
            minHourly = 150.0,
            maxHourly = 220.0,
            medianPerPlayer = 18.0,
            confidenceScore = 84.0,
            confidenceLevel = "HIGH",
            sampleCount = 6,
            outlierCount = 1,
            byModality = mapOf(
                "SOCIETY" to ModalityPricingBreakdown(
                    medianHourly = 180.0,
                    minHourly = 150.0,
                    maxHourly = 220.0,
                    sampleCount = 4
                )
            ),
            updatedAt = 1766370000L
        )

        val encoded = json.encodeToString(CommunityPricingSummary.serializer(), summary)
        assertTrue(encoded.contains("\"median_hourly\""))
        assertTrue(encoded.contains("\"min_hourly\""))
        assertTrue(encoded.contains("\"max_hourly\""))
        assertTrue(encoded.contains("\"confidence_score\""))
        assertTrue(encoded.contains("\"confidence_level\""))
        assertTrue(encoded.contains("\"sample_count\""))
        assertTrue(encoded.contains("\"outlier_count\""))
        assertTrue(encoded.contains("\"by_modality\""))
        assertFalse(encoded.contains("\"medianHourly\""))

        assertTrue(summary.hasData())
        assertEquals(PricingConfidenceLevel.HIGH, summary.resolvedConfidenceLevel())
        assertEquals(84, summary.normalizedConfidencePercent())

        val decoded = json.decodeFromString(CommunityPricingSummary.serializer(), encoded)
        assertEquals(summary, decoded)
    }

    @Test
    fun `CommunityPricingSummary vazio e fallback de score 0 a 1`() {
        val empty = CommunityPricingSummary()
        assertFalse(empty.hasData())
        assertEquals(PricingConfidenceLevel.NONE, empty.resolvedConfidenceLevel())
        assertEquals(0, empty.normalizedConfidencePercent())

        val ratioScore = CommunityPricingSummary(
            medianHourly = 140.0,
            confidenceScore = 0.82,
            sampleCount = 4
        )
        assertEquals(82, ratioScore.normalizedConfidencePercent())
        assertEquals(PricingConfidenceLevel.HIGH, ratioScore.resolvedConfidenceLevel())
    }

    @Test
    fun `formatBrlRange e formatConfidenceLabel formatam corretamente em pt-BR`() {
        assertEquals(
            "R$ 150,00 – R$ 220,00/h",
            CommunityVenueIntelligenceFormatter.formatBrlRange(150.0, 220.0, 180.0)
        )
        assertEquals(
            "R$ 180,00/h",
            CommunityVenueIntelligenceFormatter.formatBrlRange(180.0, 180.0, 180.0)
        )
        assertEquals(
            "R$ 160,00/h",
            CommunityVenueIntelligenceFormatter.formatBrlRange(null, null, 160.0)
        )
        assertEquals(
            "Preço ainda não informado",
            CommunityVenueIntelligenceFormatter.formatBrlRange(null, null, null)
        )
        assertEquals(
            "Confiança alta",
            CommunityVenueIntelligenceFormatter.formatConfidenceLabel("HIGH", 90.0, 5)
        )
        assertEquals(
            "Confiança média",
            CommunityVenueIntelligenceFormatter.formatConfidenceLabel(null, 40.0, 1)
        )
        assertEquals(
            "Confiança baixa",
            CommunityVenueIntelligenceFormatter.formatConfidenceLabel(null, 39.0, 2)
        )
        assertEquals(
            "Sem amostras",
            CommunityVenueIntelligenceFormatter.formatConfidenceLabel(null, 0.0, 0)
        )
        assertEquals("1 relato da comunidade", CommunityVenueIntelligenceFormatter.formatSampleCountLabel(1))
        assertEquals("5 relatos da comunidade", CommunityVenueIntelligenceFormatter.formatSampleCountLabel(5))
    }

    @Test
    fun `VenueIntelligenceScore aplica limites e rotulos`() {
        val score = VenueIntelligenceScore(
            locationId = "loc-1",
            communityStatus = CommunityVenueStatus.COMMUNITY_VERIFIED,
            communityIntelligenceScore = 112,
            freshnessScore = -5,
            communityContributorsCount = 4,
            communityValidationsCount = 9,
            gamesCount = 15,
            reviewsCount = 7
        )
        assertEquals(100, score.clampedIntelligenceScore())
        assertEquals(0, score.clampedFreshnessScore())
        assertTrue(score.isVerifiedOrOfficial())
        assertEquals("Excelente", score.intelligenceLabel())
        assertEquals("Desatualizada", score.freshnessLabel())
    }

    @Test
    fun `OwnerClaimDraft valida campos obrigatorios`() {
        val invalid = OwnerClaimDraft(locationId = "", ownerName = "A", phone = "123", email = "invalido")
        assertFalse(invalid.isValidForSubmission())
        assertEquals(4, invalid.validationErrors().size)

        val valid = OwnerClaimDraft(
            locationId = "loc-42",
            locationName = "Arena Batel",
            ownerName = "Carlos Silva",
            phone = "(41) 99999-1234",
            email = "carlos@arenabatel.com.br"
        )
        assertTrue(valid.isValidForSubmission())
        assertTrue(valid.validationErrors().isEmpty())
    }

    @Test
    fun `mailto e whatsapp urls incluem contato oficial e estatisticas da quadra`() {
        val draft = OwnerClaimDraft(
            locationId = "loc-42",
            locationName = "Arena Batel",
            city = "Curitiba",
            state = "PR",
            ownerName = "Carlos Silva",
            role = OwnershipClaimRole.OWNER,
            phone = "(41) 99999-1234",
            email = "carlos@arenabatel.com.br",
            gamesCount = 28,
            reviewsCount = 11,
            contributorsCount = 6,
            intelligenceScore = 82
        )

        val mailtoUrl = CommunityVenueIntelligenceFormatter.buildOwnerClaimMailtoUrl(draft)
        assertTrue(mailtoUrl.startsWith("mailto:contato@techfernandes.com.br?subject="))
        assertTrue(mailtoUrl.contains("Arena%20Batel"))
        assertTrue(mailtoUrl.contains("loc-42"))
        assertTrue(mailtoUrl.contains("82%2F100"))

        val waGeneric = CommunityVenueIntelligenceFormatter.buildOwnerClaimWhatsAppUrl(draft)
        assertTrue(waGeneric.startsWith("https://wa.me/?text="))
        assertTrue(waGeneric.contains("Arena%20Batel"))

        val waWithPhone = CommunityVenueIntelligenceFormatter.buildOwnerClaimWhatsAppUrl(draft, "(41) 98888-7777")
        assertTrue(waWithPhone.startsWith("https://wa.me/5541988887777?text="))
    }
}
