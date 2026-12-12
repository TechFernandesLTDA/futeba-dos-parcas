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

    /**
     * Normaliza telefone/WhatsApp brasileiro para uso em `https://wa.me/<digits>`,
     * removendo zero de operadora/DDD (`041...`) e garantindo prefixo `55`.
     */
    fun formatBrazilianWhatsAppDigits(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var digits = raw.filter { it.isDigit() }
        if (digits.startsWith("0") && (digits.length == 11 || digits.length == 12)) {
            digits = digits.drop(1)
        }
        if (digits.length < 10) return null
        if (!digits.startsWith("55") && digits.length <= 11) {
            digits = "55$digits"
        }
        return digits
    }

    fun friendlyRainPolicyLabel(code: String?): String? = when (code?.trim()?.uppercase()) {
        "COVERED" -> "Quadra coberta (não cancela por chuva)"
        "FREE_RESCHEDULE" -> "Reagendamento gratuito em caso de chuva"
        "CREDIT" -> "Crédito integral para nova data em caso de chuva"
        "NO_REFUND" -> "Sem reembolso automático (consulte o local)"
        null, "" -> null
        else -> code.trim()
    }

    fun friendlySurfaceLabel(key: String): String = when (key.trim().lowercase()) {
        "synthetic_grass" -> "Grama Sintética"
        "natural_grass" -> "Grama Natural"
        "wood" -> "Piso Madeira"
        "sand" -> "Areia"
        "concrete" -> "Cimento"
        "multisport" -> "Poliesportivo"
        else -> key.replace('_', ' ')
    }
}
