package com.futebadosparcas.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("GeoUtils & LocationTimeFormatter Tests")
class GeoUtilsTest {

    @Test
    fun `distanceKm returns zero for identical coordinates`() {
        val distance = GeoUtils.distanceKm(-23.5505, -46.6333, -23.5505, -46.6333)
        assertEquals(0.0, distance, 1e-6)
    }

    @Test
    fun `distanceKm computes approximate Sao Paulo to Rio distance`() {
        val distance = GeoUtils.distanceKm(-23.5505, -46.6333, -22.9068, -43.1729)
        assertTrue(distance in 350.0..370.0, "Expected ~360 km, got $distance")
    }

    @Test
    fun `distanceMeters equals distanceKm times 1000`() {
        val km = GeoUtils.distanceKm(-23.5505, -46.6333, -23.5614, -46.6565)
        val meters = GeoUtils.distanceMeters(-23.5505, -46.6333, -23.5614, -46.6565)
        assertEquals(km * 1000.0, meters, 1e-4)
    }

    @Test
    fun `timeToMinutes parses valid times and falls back to zero on invalid`() {
        assertEquals(0, LocationTimeFormatter.timeToMinutes("00:00"))
        assertEquals(510, LocationTimeFormatter.timeToMinutes("08:30"))
        assertEquals(1140, LocationTimeFormatter.timeToMinutes("19:00"))
        assertEquals(0, LocationTimeFormatter.timeToMinutes(""))
        assertEquals(0, LocationTimeFormatter.timeToMinutes("invalid"))
    }
}
