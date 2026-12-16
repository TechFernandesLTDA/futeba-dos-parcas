package com.futebadosparcas.domain.firestore

import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.domain.model.GameVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameWritePayloadBuilderTest {

    private fun sampleGame(
        visibility: String = GameVisibility.PUBLIC_OPEN.name,
        locationId: String = "loc-1",
        fieldId: String = "field-1",
        groupId: String? = "group-1",
        groupName: String? = "Clube das Quintas"
    ) = Game(
        id = "game-1",
        scheduleId = "sched-1",
        date = "2026-12-20",
        time = "19:30",
        endTime = "21:00",
        status = GameStatus.LIVE.name,
        maxPlayers = 14,
        maxGoalkeepers = 2,
        playersCount = 10,
        goalkeepersCount = 2,
        dailyPrice = 25.0,
        totalCost = 350.0,
        ownerId = "owner-1",
        ownerName = "Renan",
        locationId = locationId,
        fieldId = fieldId,
        locationName = "Arena",
        locationAddress = "Rua Teste, 10",
        locationLat = -25.43,
        locationLng = -49.27,
        fieldName = "Quadra 1",
        visibility = visibility,
        team1Score = 3,
        team2Score = 2,
        groupId = groupId,
        groupName = groupName,
        votingConcluded = true,
        isSoftDeleted = true
    )

    @Test
    fun `buildClientWriteMap para create força estado inicial seguro e inclui campos create-only`() {
        val map = GameWritePayloadBuilder.buildClientWriteMap(
            game = sampleGame(),
            includeCreateOnlyFields = true,
            dateTimeValue = "TS_DATETIME",
            createdAtValue = "TS_CREATED",
            updatedAtValue = "TS_UPDATED"
        )

        assertEquals(GameStatus.SCHEDULED.name, map["status"])
        assertEquals(0, map["players_count"])
        assertEquals(0, map["goalkeepers_count"])
        assertEquals(0, map["team1_score"])
        assertEquals(0, map["team2_score"])
        assertEquals(false, map["is_soft_deleted"])
        assertEquals(false, map["voting_concluded"])
        assertEquals(true, map["is_public"])

        assertEquals("2026-12-20", map["date"])
        assertEquals("TS_DATETIME", map["dateTime"])
        assertEquals("owner-1", map["owner_id"])
        assertEquals("group-1", map["group_id"])
        assertEquals("Clube das Quintas", map["group_name"])
        assertEquals("TS_CREATED", map["created_at"])
        assertEquals("TS_UPDATED", map["updated_at"])

        GameWritePayloadBuilder.SERVER_MANAGED_KEYS.forEach { key ->
            assertFalse(map.containsKey(key), "Server-managed key '$key' nao deve existir")
        }
    }

    @Test
    fun `buildClientWriteMap para update omite chaves imutaveis e preserva contadores do jogo`() {
        val map = GameWritePayloadBuilder.buildClientWriteMap(
            game = sampleGame(
                visibility = GameVisibility.GROUP_ONLY.name,
                locationId = "   ",
                fieldId = "",
                groupId = "",
                groupName = " "
            ),
            includeCreateOnlyFields = false,
            dateTimeValue = "SHOULD_NOT_APPEAR",
            createdAtValue = "SHOULD_NOT_APPEAR",
            updatedAtValue = "TS_UPDATED"
        )

        assertEquals(GameStatus.LIVE.name, map["status"])
        assertEquals(10, map["players_count"])
        assertFalse(map.containsKey("team1_score"))
        assertFalse(map.containsKey("team2_score"))
        assertFalse(map.containsKey("voting_concluded"))
        assertFalse(map.containsKey("auto_closed"))
        assertFalse(map.containsKey("post_game_report_generated"))
        assertEquals(false, map["is_public"])
        assertNull(map["location_id"])
        assertNull(map["field_id"])
        assertFalse(map.containsKey("group_name"))
        assertEquals("TS_UPDATED", map["updated_at"])

        GameWritePayloadBuilder.IMMUTABLE_UPDATE_KEYS.forEach { key ->
            assertFalse(map.containsKey(key), "Immutable key '$key' nao deve existir em update")
        }
        GameWritePayloadBuilder.SERVER_MANAGED_KEYS.forEach { key ->
            assertFalse(map.containsKey(key), "Server-managed key '$key' nao deve existir em update")
        }
        assertTrue(map.containsKey("location_id"))
        assertTrue(map.containsKey("field_id"))
    }

    @Test
    fun `sanitizeClientUpdateMap remove chaves server-managed e imutaveis preservando editaveis`() {
        val rawUpdates = mapOf<String, Any>(
            "status" to GameStatus.CONFIRMED.name,
            "team1_name" to "Azul",
            "max_players" to 16,
            "xp_processed" to true,
            "validation_score" to 100,
            "mvp_votes" to 9,
            "owner_id" to "attacker",
            "team1_score" to 99,
            "voting_concluded" to true,
            "created_at" to 123456L
        )

        val sanitized = GameWritePayloadBuilder.sanitizeClientUpdateMap(rawUpdates)

        assertEquals(GameStatus.CONFIRMED.name, sanitized["status"])
        assertEquals("Azul", sanitized["team1_name"])
        assertEquals(16, sanitized["max_players"])
        assertFalse(sanitized.containsKey("xp_processed"))
        assertFalse(sanitized.containsKey("validation_score"))
        assertFalse(sanitized.containsKey("mvp_votes"))
        assertFalse(sanitized.containsKey("owner_id"))
        assertFalse(sanitized.containsKey("team1_score"))
        assertFalse(sanitized.containsKey("voting_concluded"))
        assertFalse(sanitized.containsKey("created_at"))
    }
}
