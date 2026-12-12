package com.futebadosparcas.domain.util

import com.futebadosparcas.domain.model.DaySchedule
import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.FieldPricingRule
import com.futebadosparcas.domain.model.Location
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocationCompletenessCalculatorTest {

    @Test
    fun evaluate_minimalLocation_returnsLowScoreAndMissingKeys() {
        val location = Location(
            id = "loc-1",
            name = "Quadra X",
            openingTime = "08:00",
            closingTime = "23:59"
        )
        val result = LocationCompletenessCalculator.evaluate(location)
        assertEquals(8, result.score)
        assertTrue(result.missingKeys.contains("geolocation"))
        assertTrue(result.missingKeys.contains("fields"))
    }

    @Test
    fun evaluate_completeLocationWithFields_returns100() {
        val location = Location(
            id = "loc-2",
            name = "Arena Completa PR",
            description = "Complexo esportivo com vestiario e estacionamento amplo.",
            address = "Rua das Araucarias, 500",
            city = "Curitiba",
            state = "PR",
            cep = "80000-000",
            latitude = -25.4284,
            longitude = -49.2733,
            whatsapp = "41999998888",
            openingHoursByDay = mapOf("mon" to DaySchedule("07:00", "23:00")),
            photoUrl = "https://example.com/photo.jpg",
            amenities = listOf("parking", "shower")
        )
        val fields = listOf(
            Field(
                id = "field-1",
                locationId = "loc-2",
                name = "Quadra 1",
                isActive = true,
                hourlyPrice = 180.0,
                pricingRules = listOf(FieldPricingRule("Horario nobre", 22000L, "PRIME"))
            )
        )
        val result = LocationCompletenessCalculator.evaluate(location, fields)
        assertEquals(100, result.score)
        assertTrue(result.missingKeys.isEmpty())
    }

    @Test
    fun formatBrazilianWhatsAppDigits_normalizesTrunkZeroAndCountryCode() {
        assertEquals("5541999991234", LocationCompletenessCalculator.formatBrazilianWhatsAppDigits("(41) 99999-1234"))
        assertEquals("5541999991234", LocationCompletenessCalculator.formatBrazilianWhatsAppDigits("041 99999-1234"))
        assertEquals("5541999991234", LocationCompletenessCalculator.formatBrazilianWhatsAppDigits("+55 41 99999-1234"))
        assertEquals(null, LocationCompletenessCalculator.formatBrazilianWhatsAppDigits("12345"))
    }

    @Test
    fun friendlyLabels_formatRainPolicyAndSurfaceCleanly() {
        assertEquals(
            "Quadra coberta (não cancela por chuva)",
            LocationCompletenessCalculator.friendlyRainPolicyLabel("COVERED")
        )
        assertEquals("Grama Sintética", LocationCompletenessCalculator.friendlySurfaceLabel("synthetic_grass"))
    }
}
