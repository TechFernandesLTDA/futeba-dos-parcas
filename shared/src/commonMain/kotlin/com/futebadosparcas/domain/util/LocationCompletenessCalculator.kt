package com.futebadosparcas.domain.util

import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.Location

data class LocationCompletenessResult(
    val score: Int,
    val missingKeys: List<String>
)

/**
 * Calcula a completude cadastral (0..100) da ficha de quadra de forma espelhada
 * ao calculo oficial do backend (`computeLocationCompletenessScore`).
 */
object LocationCompletenessCalculator {

    private data class Check(val key: String, val weight: Int, val passed: Boolean)

    fun evaluate(location: Location, fields: List<Field> = emptyList()): LocationCompletenessResult {
        val cleanCep = location.cep.filter { it.isDigit() }
        val hasContact = listOf(
            location.phone,
            location.whatsapp,
            location.website,
            location.instagram
        ).any { !it.isNullOrBlank() }

        val hasCustomHours = location.openingHoursByDay.isNotEmpty() || (
            location.openingTime.isNotBlank() &&
                location.closingTime.isNotBlank() &&
                !(location.openingTime == "08:00" && location.closingTime == "23:59")
            )

        val hasPhotos = !location.photoUrl.isNullOrBlank() ||
            location.photoCategories.values.any { it.isNotEmpty() }

        val hasAmenities = location.amenities.isNotEmpty() ||
            location.amenitiesNormalized.isNotEmpty()

        val hasActiveField = location.hasActiveFields || fields.any { it.isActive }
        val hasPricing = (location.minHourlyPriceCents ?: 0L) > 0L ||
            (location.minPricingRuleCents ?: 0L) > 0L ||
            fields.any { it.isActive && (it.hourlyPrice > 0.0 || it.pricingRules.any { r -> r.hourlyPriceCents > 0L }) }

        val checks = listOf(
            Check("name", 8, location.name.trim().length >= 3),
            Check("description", 8, location.description.trim().length >= 15),
            Check(
                "address",
                10,
                location.address.isNotBlank() && location.city.isNotBlank() && location.state.isNotBlank()
            ),
            Check("cep", 6, cleanCep.length == 8),
            Check(
                "geolocation",
                12,
                location.latitude?.isFinite() == true && location.longitude?.isFinite() == true
            ),
            Check("contact", 10, hasContact),
            Check("hours", 10, hasCustomHours),
            Check("photos", 10, hasPhotos),
            Check("amenities", 8, hasAmenities),
            Check("fields", 12, hasActiveField),
            Check("pricing", 6, hasPricing)
        )

        var score = 0
        val missing = mutableListOf<String>()
        for (check in checks) {
            if (check.passed) {
                score += check.weight
            } else {
                missing += check.key
            }
        }
        return LocationCompletenessResult(
            score = score.coerceIn(0, 100),
            missingKeys = missing
        )
    }
}
