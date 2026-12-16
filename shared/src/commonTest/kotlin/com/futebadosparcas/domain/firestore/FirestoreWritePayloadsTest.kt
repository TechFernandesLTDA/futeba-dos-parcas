package com.futebadosparcas.domain.firestore

import com.futebadosparcas.domain.model.AppNotification
import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.Group
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.LocationReview
import com.futebadosparcas.domain.model.NotificationAction
import com.futebadosparcas.domain.model.NotificationType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirestoreWritePayloadsTest {

    @Test
    fun `buildLocationCreatePayload usa snake_case e omite campos de enriquecimento`() {
        val location = Location(
            id = "ignored",
            name = "  Arena Central  ",
            address = "Rua A, 100",
            city = "Curitiba",
            state = "PR",
            ownerId = "other",
            isVerified = true,
            isActive = false,
            publicationStatus = "PUBLISHED",
            placeId = "place-123",
            photoUrl = "https://img/loc.jpg",
            profileCompletenessScore = 99,
            isPartnerVerified = true
        )

        val map = FirestoreWritePayloads.buildLocationCreatePayload(
            location = location,
            locationId = "loc-1",
            ownerId = "uid-owner",
            createdAtValue = "TS_CREATED",
            updatedAtValue = "TS_UPDATED"
        )

        assertEquals("loc-1", map["id"])
        assertEquals("Arena Central", map["name"])
        assertEquals("uid-owner", map["owner_id"])
        assertEquals(false, map["is_verified"])
        assertEquals(true, map["is_active"])
        assertEquals("PENDING_REVIEW", map["publication_status"])
        assertEquals("TRIAL", map["subscription_status"])
        assertEquals("TRIAL", map["commercial_status"])
        assertEquals("place-123", map["place_id"])
        assertEquals("https://img/loc.jpg", map["photo_url"])
        assertEquals(Location.DEFAULT_LOCATION_TIME_ZONE, map["time_zone"])
        assertFalse(map.containsKey("ownerId"))
        assertFalse(map.containsKey("isVerified"))

        FirestoreWritePayloads.LOCATION_ENRICHMENT_KEYS.forEach { key ->
            assertFalse(map.containsKey(key), "Campo de enriquecimento '$key' nao deve vazar no create")
        }
    }

    @Test
    fun `buildFieldWritePayload controla location_id e created_at entre create e update`() {
        val field = Field(
            id = "f-1",
            locationId = "loc-old",
            name = "Quadra 1",
            type = "SOCIETY",
            isActive = true,
            hourlyPrice = 180.0,
            isCovered = true
        )

        val createMap = FirestoreWritePayloads.buildFieldWritePayload(
            field = field,
            fieldId = "f-1",
            locationId = "loc-1",
            includeCreateOnlyFields = true,
            createdAtValue = "TS_C",
            updatedAtValue = "TS_U"
        )
        assertEquals("loc-1", createMap["location_id"])
        assertEquals("TS_C", createMap["created_at"])
        assertEquals(180.0, createMap["hourly_price"])
        assertEquals(180.0, createMap["price_per_hour"])
        assertEquals(true, createMap["is_covered"])

        val updateMap = FirestoreWritePayloads.buildFieldWritePayload(
            field = field,
            fieldId = "f-1",
            locationId = "loc-1",
            includeCreateOnlyFields = false,
            createdAtValue = "SHOULD_NOT_APPEAR",
            updatedAtValue = "TS_U"
        )
        assertFalse(updateMap.containsKey("location_id"))
        assertFalse(updateMap.containsKey("created_at"))
        assertEquals("TS_U", updateMap["updated_at"])
    }

    @Test
    fun `buildLocationReviewCreatePayload fixa id do usuario e limita rating e comentario`() {
        val review = LocationReview(
            locationId = "loc-1",
            userId = "forged-uid",
            userName = "Renan",
            rating = 0.0f,
            comment = "x".repeat(600)
        )

        val map = FirestoreWritePayloads.buildLocationReviewCreatePayload(
            review = review,
            userId = "real-uid",
            createdAtValue = "TS"
        )

        assertEquals("real-uid", map["id"])
        assertEquals("real-uid", map["user_id"])
        assertEquals(1.0, map["rating"])
        assertEquals(500, (map["comment"] as String).length)
    }

    @Test
    fun `buildGroupCreatePayloads gera grupo, membro OWNER e espelho alinhados as rules`() {
        val payloads = FirestoreWritePayloads.buildGroupCreatePayloads(
            group = Group(
                name = "Pelada das Quintas",
                description = "Futebol semanal",
                isPublic = true,
                defaultGender = "MIXED"
            ),
            groupId = "grp-1",
            ownerId = "owner-1",
            ownerName = "Renan",
            ownerPhoto = "https://img/u.jpg",
            timestampValue = "TS"
        )

        assertEquals("ACTIVE", payloads.group["status"])
        assertEquals("PUBLIC", payloads.group["type"])
        assertEquals(true, payloads.group["is_public"])
        assertEquals("owner-1", payloads.group["owner_id"])
        assertEquals(0, payloads.group["member_count"])
        assertEquals("MIXED", payloads.group["default_gender"])

        assertEquals("owner-1", payloads.ownerMember["user_id"])
        assertEquals("OWNER", payloads.ownerMember["role"])
        assertEquals("ACTIVE", payloads.ownerMember["status"])

        assertEquals("grp-1", payloads.ownerMirror["group_id"])
        assertEquals("OWNER", payloads.ownerMirror["role"])
        assertEquals(1, payloads.ownerMirror["member_count"])
        assertEquals("ACTIVE", payloads.ownerMirror["group_status"])
    }

    @Test
    fun `buildNotificationCreatePayload respeita whitelist e campos obrigatorios das rules`() {
        val notif = AppNotification(
            userId = "target-1",
            type = NotificationType.GAME_SUMMON,
            title = "A".repeat(150),
            message = "Convocado!",
            senderPhoto = "https://should-be-omitted.jpg",
            referenceId = "game-9",
            referenceType = "game",
            actionType = NotificationAction.CONFIRM_POSITION,
            read = true,
            expiresAt = 999999L
        )

        val map = FirestoreWritePayloads.buildNotificationCreatePayload(
            notification = notif,
            notificationId = "n-1",
            createdByUid = "owner-1",
            createdAtValue = "TS",
            groupId = "grp-9"
        )

        assertEquals("owner-1", map["created_by"])
        assertEquals("target-1", map["user_id"])
        assertEquals(false, map["read"])
        assertEquals(null, map["read_at"])
        assertEquals(100, (map["title"] as String).length)
        assertEquals("Convocado!", map["body"])
        assertEquals("Convocado!", map["message"])
        assertEquals("game-9", map["game_id"])
        assertEquals("grp-9", map["group_id"])
        assertFalse(map.containsKey("sender_photo"))
        assertFalse(map.containsKey("expires_at"))
    }

    @Test
    fun `buildGameSummonCreatePayload exige position e confirmation_position validos`() {
        val gkMap = FirestoreWritePayloads.buildGameSummonCreatePayload(
            gameId = "g-1",
            groupId = "grp-1",
            targetUserId = "u-2",
            targetUserName = "João",
            summonedByUid = "u-1",
            summonedByName = "Renan",
            position = "GOALKEEPER",
            gameLocation = "Arena",
            gameDate = "2026-12-20",
            gameTime = "20:00",
            createdAtValue = "TS"
        )
        assertEquals("GOALKEEPER", gkMap["position"])
        assertEquals("GOALKEEPER", gkMap["confirmation_position"])
        assertEquals("PENDING", gkMap["status"])
        assertTrue(gkMap.containsKey("created_at"))
        assertFalse(gkMap.containsKey("id"))
        assertFalse(gkMap.containsKey("summoned_at"))

        val fallbackMap = FirestoreWritePayloads.buildGameSummonCreatePayload(
            gameId = "g-1",
            groupId = null,
            targetUserId = "u-2",
            targetUserName = "João",
            summonedByUid = "u-1",
            summonedByName = "Renan",
            position = null,
            gameLocation = null,
            gameDate = null,
            gameTime = null,
            createdAtValue = "TS"
        )
        assertEquals("ANY_FIELD", fallbackMap["position"])
        assertEquals("FIELD", fallbackMap["confirmation_position"])
    }

    @Test
    fun `buildLocationUpdatePayload omite campos protegidos e server-managed`() {
        val location = Location(
            id = "loc-1",
            name = "Arena Nova",
            address = "Rua B, 200",
            city = "Curitiba",
            state = "PR",
            ownerId = "owner-original",
            managers = listOf("mgr-1"),
            isVerified = true,
            isActive = false,
            publicationStatus = "PUBLISHED",
            profileCompletenessScore = 88
        )

        val updateMap = FirestoreWritePayloads.buildLocationUpdatePayload(
            location = location,
            updatedAtValue = "TS_UPD"
        )

        assertEquals("Arena Nova", updateMap["name"])
        assertEquals("Rua B, 200", updateMap["address"])
        assertEquals("TS_UPD", updateMap["updated_at"])
        FirestoreWritePayloads.LOCATION_PROTECTED_UPDATE_KEYS.forEach { key ->
            assertFalse(updateMap.containsKey(key), "Campo protegido '$key' nao deve ser enviado em update")
        }
    }

    @Test
    fun `sanitizeGroupUpdateMap remove member_count e chaves protegidas`() {
        val raw = mapOf<String, Any>(
            "name" to "Pelada Terça",
            "description" to "Descrição atualizada",
            "member_count" to 999,
            "created_at" to 1000L,
            "total_games_played" to 50,
            "id" to "forged-id"
        )

        val sanitized = FirestoreWritePayloads.sanitizeGroupUpdateMap(raw)

        assertEquals("Pelada Terça", sanitized["name"])
        assertEquals("Descrição atualizada", sanitized["description"])
        FirestoreWritePayloads.GROUP_PROTECTED_UPDATE_KEYS.forEach { key ->
            assertFalse(sanitized.containsKey(key), "Campo protegido '$key' nao deve estar no update de grupo")
        }
    }
}
