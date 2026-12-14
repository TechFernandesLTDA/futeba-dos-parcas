package com.futebadosparcas.domain.policy

/**
 * Política canônica e híbrida (Android + iOS/KMP) de elegibilidade de quadras/locais
 * para agendamento de jogos. Espelha `firestore.rules` (`isLocationAvailableForGame`)
 * e `web/src/utils/venueBookingPolicy.ts`.
 */
object VenueBookingPolicy {
    private val BLOCKED_PUBLICATION_STATUSES = setOf("SUSPENDED", "BLOCKED", "REJECTED")

    fun isVenueSelectableForGame(
        isActive: Boolean,
        publicationStatus: String?,
        hasDeletedAt: Boolean = false
    ): Boolean {
        if (!isActive || hasDeletedAt) return false
        val normalized = publicationStatus?.trim()?.uppercase()
        return normalized == null || normalized !in BLOCKED_PUBLICATION_STATUSES
    }
}
