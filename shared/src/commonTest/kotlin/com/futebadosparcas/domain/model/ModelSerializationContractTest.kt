package com.futebadosparcas.domain.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelSerializationContractTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `summonStatusFromString mapeia ACCEPTED para CONFIRMED e preserva tolerancia`() {
        assertEquals(SummonStatus.CONFIRMED, summonStatusFromString("ACCEPTED"))
        assertEquals(SummonStatus.CONFIRMED, summonStatusFromString(" accepted "))
        assertEquals(SummonStatus.CONFIRMED, summonStatusFromString("CONFIRMED"))
        assertEquals(SummonStatus.DECLINED, summonStatusFromString("DECLINED"))
        assertEquals(SummonStatus.PENDING, summonStatusFromString("UNKNOWN"))
        assertEquals(SummonStatus.PENDING, summonStatusFromString(null))
    }

    @Test
    fun `Location e Field serializam em snake_case canonico`() {
        val locEncoded = json.encodeToString(
            Location.serializer(),
            Location(
                id = "loc-1",
                name = "Arena",
                placeId = "place-1",
                ownerId = "owner-1",
                isVerified = false,
                isActive = true,
                ratingCount = 3,
                photoUrl = "https://img/a.jpg",
                openingTime = "08:00",
                closingTime = "22:00",
                operatingDays = listOf(1, 2),
                minGameDurationMinutes = 60,
                createdAt = 100L,
                updatedAt = 200L
            )
        )
        assertTrue(locEncoded.contains("\"place_id\""))
        assertTrue(locEncoded.contains("\"owner_id\""))
        assertTrue(locEncoded.contains("\"is_verified\""))
        assertTrue(locEncoded.contains("\"is_active\""))
        assertTrue(locEncoded.contains("\"rating_count\""))
        assertTrue(locEncoded.contains("\"photo_url\""))
        assertTrue(locEncoded.contains("\"opening_time\""))
        assertTrue(locEncoded.contains("\"closing_time\""))
        assertTrue(locEncoded.contains("\"operating_days\""))
        assertTrue(locEncoded.contains("\"min_game_duration_minutes\""))
        assertFalse(locEncoded.contains("\"ownerId\""))
        assertFalse(locEncoded.contains("\"isVerified\""))

        val fieldEncoded = json.encodeToString(
            Field.serializer(),
            Field(
                id = "f-1",
                locationId = "loc-1",
                name = "Quadra 1",
                photoUrl = "https://img/f.jpg",
                isActive = true,
                hourlyPrice = 150.0,
                isCovered = true
            )
        )
        assertTrue(fieldEncoded.contains("\"location_id\""))
        assertTrue(fieldEncoded.contains("\"photo_url\""))
        assertTrue(fieldEncoded.contains("\"is_active\""))
        assertTrue(fieldEncoded.contains("\"hourly_price\""))
        assertTrue(fieldEncoded.contains("\"is_covered\""))
        assertFalse(fieldEncoded.contains("\"locationId\""))
        assertFalse(fieldEncoded.contains("\"hourlyPrice\""))
    }

    @Test
    fun `AppNotification serializa em snake_case canonico`() {
        val encoded = json.encodeToString(
            AppNotification.serializer(),
            AppNotification(
                id = "n-1",
                userId = "u-2",
                senderId = "u-1",
                senderName = "Renan",
                referenceId = "g-1",
                referenceType = "game",
                actionType = NotificationAction.VIEW_DETAILS,
                read = false,
                createdAt = 1234L
            )
        )
        assertTrue(encoded.contains("\"user_id\""))
        assertTrue(encoded.contains("\"sender_id\""))
        assertTrue(encoded.contains("\"sender_name\""))
        assertTrue(encoded.contains("\"reference_id\""))
        assertTrue(encoded.contains("\"reference_type\""))
        assertTrue(encoded.contains("\"action_type\""))
        assertTrue(encoded.contains("\"created_at\""))
        assertFalse(encoded.contains("\"userId\""))
        assertFalse(encoded.contains("\"senderId\""))
    }
}
