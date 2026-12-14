package com.futebadosparcas.domain.policy

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VenueBookingPolicyTest {

    @Test
    fun `permite locais ativos e de rascunho ou pendentes quando nao deletados`() {
        assertTrue(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "PUBLISHED"))
        assertTrue(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "DRAFT"))
        assertTrue(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "PENDING_REVIEW"))
        assertTrue(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = null))
        assertTrue(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "  "))
    }

    @Test
    fun `bloqueia locais inativos, deletados, suspensos, bloqueados ou rejeitados`() {
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = false, publicationStatus = "PUBLISHED"))
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "SUSPENDED"))
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = " suspended "))
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "BLOCKED"))
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "REJECTED"))
        assertFalse(VenueBookingPolicy.isVenueSelectableForGame(isActive = true, publicationStatus = "PUBLISHED", hasDeletedAt = true))
    }
}
