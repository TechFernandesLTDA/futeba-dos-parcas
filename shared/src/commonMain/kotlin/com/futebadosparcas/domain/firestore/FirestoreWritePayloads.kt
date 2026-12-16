package com.futebadosparcas.domain.firestore

import com.futebadosparcas.domain.model.AppNotification
import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.Group
import com.futebadosparcas.domain.model.GroupMemberRole
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.LocationReview
import com.futebadosparcas.domain.model.NotificationType
import com.futebadosparcas.domain.model.SummonStatus

/**
 * Construtores canônicos `snake_case` compatíveis com as `firestore.rules` para
 * Location, Field, Review, Group, GameSummon e Notification.
 */
object FirestoreWritePayloads {

    val LOCATION_ENRICHMENT_KEYS: Set<String> = setOf(
        "profile_completeness_score",
        "profile_completeness_missing",
        "is_partner_verified",
        "active_field_surfaces",
        "has_covered_field",
        "min_pricing_rule_cents",
        "rating_pitch",
        "rating_lighting",
        "rating_facilities",
        "rating_service",
        "gps_checkin_reliability",
        "recommended_checkin_method",
        "community_verified_count",
        "last_community_verified_at",
        "freshness_status",
        "pending_corrections_count"
    )

    val LOCATION_COMMERCIAL_KEYS: Set<String> = setOf(
        "publication_status", "commercial_status", "subscription_status",
        "billing_plan_code", "billing_plan_label", "billing_cycle",
        "billing_base_fee_cents", "monthly_fee_cents", "billing_due_day",
        "billing_starts_at", "billing_expires_at", "billing_exception_note",
        "venue_account_id", "venue_account_status", "venue_account_charge_scope",
        "venue_account_plan_code", "venue_account_plan_label",
        "venue_account_monthly_total_cents", "venue_account_linked_locations_count",
        "venue_account_active_fields_count", "published_at", "published_by",
        "unpublished_reason", "admin_notes"
    )

    val LOCATION_PROTECTED_UPDATE_KEYS: Set<String> = setOf(
        "id", "owner_id", "created_at", "is_verified", "is_active", "managers"
    ) + LOCATION_COMMERCIAL_KEYS + LOCATION_ENRICHMENT_KEYS

    val GROUP_PROTECTED_UPDATE_KEYS: Set<String> = setOf(
        "id", "created_at", "member_count", "total_games_played"
    )

    private val NOTIFICATION_ALLOWED_KEYS: Set<String> = setOf(
        "id", "user_id", "created_by", "sender_id", "sender_name",
        "type", "title", "body", "message", "read", "read_at",
        "game_id", "group_id", "reference_id", "reference_type",
        "action_type", "created_at"
    )

    private val GAME_SUMMON_ALLOWED_KEYS: Set<String> = setOf(
        "user_id", "user_name", "game_id", "group_id", "summoned_by",
        "summoned_by_name", "position", "confirmation_position", "status",
        "game_location", "game_date", "game_time", "created_at"
    )

    private val VALID_SUMMON_POSITIONS: Set<String> = setOf(
        "GOALKEEPER", "DEFENDER", "MIDFIELDER", "STRIKER", "ANY_FIELD"
    )

    fun buildLocationCreatePayload(
        location: Location,
        locationId: String,
        ownerId: String,
        createdAtValue: Any?,
        updatedAtValue: Any?
    ): MutableMap<String, Any?> {
        val map = mutableMapOf<String, Any?>(
            "id" to locationId,
            "name" to location.name.trim(),
            "address" to location.address,
            "cep" to location.cep,
            "street" to location.street,
            "number" to location.number,
            "complement" to location.complement,
            "district" to location.district,
            "city" to location.city,
            "state" to location.state,
            "country" to location.country,
            "neighborhood" to location.neighborhood,
            "region" to location.region,
            "owner_id" to ownerId,
            "managers" to location.managers,
            "is_verified" to false,
            "is_active" to true,
            "publication_status" to "PENDING_REVIEW",
            "subscription_status" to "TRIAL",
            "commercial_status" to "TRIAL",
            "description" to location.description,
            "amenities" to location.amenities,
            "opening_time" to location.openingTime,
            "closing_time" to location.closingTime,
            "operating_days" to location.operatingDays,
            "min_game_duration_minutes" to location.minGameDurationMinutes,
            "time_zone" to location.effectiveTimeZone()
        )
        location.latitude?.let { map["latitude"] = it }
        location.longitude?.let { map["longitude"] = it }
        location.placeId?.takeIf { it.isNotBlank() }?.let { map["place_id"] = it }
        location.photoUrl?.takeIf { it.isNotBlank() }?.let { map["photo_url"] = it }
        location.phone?.takeIf { it.isNotBlank() }?.let { map["phone"] = it }
        location.whatsapp?.takeIf { it.isNotBlank() }?.let { map["whatsapp"] = it }
        location.website?.takeIf { it.isNotBlank() }?.let { map["website"] = it }
        location.instagram?.takeIf { it.isNotBlank() }?.let { map["instagram"] = it }
        location.ownerNotes?.takeIf { it.isNotBlank() }?.let { map["owner_notes"] = it }
        location.rainPolicy?.takeIf { it.isNotBlank() }?.let { map["rain_policy"] = it }
        if (location.allowedFootwear.isNotEmpty()) map["allowed_footwear"] = location.allowedFootwear
        location.ballProvided?.let { map["ball_provided"] = it }
        location.bibsProvided?.let { map["bibs_provided"] = it }
        createdAtValue?.let { map["created_at"] = it }
        updatedAtValue?.let { map["updated_at"] = it }

        LOCATION_ENRICHMENT_KEYS.forEach { key ->
            require(!map.containsKey(key)) { "BUG: enrichment field '$key' leaked into client location payload" }
        }
        return map
    }

    /**
     * Monta o mapa `snake_case` seguro para update parcial de `locations/{id}`,
     * omitindo chaves protegidas/server-managed (`owner_id`, `created_at`, `is_verified`,
     * `is_active`, `managers`, comerciais e enrichment).
     */
    fun buildLocationUpdatePayload(
        location: Location,
        updatedAtValue: Any?
    ): MutableMap<String, Any> {
        val map = mutableMapOf<String, Any>(
            "name" to location.name,
            "address" to location.address,
            "cep" to location.cep,
            "street" to location.street,
            "number" to location.number,
            "complement" to location.complement,
            "district" to location.district,
            "city" to location.city,
            "state" to location.state,
            "country" to location.country,
            "neighborhood" to location.neighborhood,
            "region" to location.region,
            "description" to location.description,
            "amenities" to location.amenities,
            "opening_time" to location.openingTime,
            "closing_time" to location.closingTime,
            "operating_days" to location.operatingDays,
            "min_game_duration_minutes" to location.minGameDurationMinutes,
            "time_zone" to location.effectiveTimeZone()
        )
        location.latitude?.let { map["latitude"] = it }
        location.longitude?.let { map["longitude"] = it }
        location.placeId?.let { map["place_id"] = it }
        location.photoUrl?.let { map["photo_url"] = it }
        location.phone?.let { map["phone"] = it }
        location.website?.let { map["website"] = it }
        location.instagram?.let { map["instagram"] = it }
        updatedAtValue?.let { map["updated_at"] = it }

        LOCATION_PROTECTED_UPDATE_KEYS.forEach { key ->
            require(!map.containsKey(key)) { "BUG: protected field '$key' leaked into client location update" }
        }
        return map
    }

    /** Remove chaves protegidas/server-managed antes de atualizar `groups/{id}`. */
    fun sanitizeGroupUpdateMap(updates: Map<String, Any>): Map<String, Any> =
        updates.filterKeys { it !in GROUP_PROTECTED_UPDATE_KEYS }

    fun buildFieldWritePayload(
        field: Field,
        fieldId: String,
        locationId: String,
        includeCreateOnlyFields: Boolean,
        createdAtValue: Any? = null,
        updatedAtValue: Any? = null
    ): MutableMap<String, Any?> {
        val map = mutableMapOf<String, Any?>(
            "id" to fieldId,
            "name" to field.name.trim(),
            "type" to field.type,
            "is_active" to field.isActive,
            "hourly_price" to field.hourlyPrice,
            "price_per_hour" to field.hourlyPrice,
            "photos" to field.photos,
            "managers" to field.managers,
            "is_covered" to field.isCovered
        )
        if (includeCreateOnlyFields) {
            map["location_id"] = locationId
            createdAtValue?.let { map["created_at"] = it }
        }
        field.description?.let { map["description"] = it }
        field.photoUrl?.let { map["photo_url"] = it }
        field.surface?.let { map["surface"] = it }
        field.dimensions?.let { map["dimensions"] = it }
        updatedAtValue?.let { map["updated_at"] = it }
        return map
    }

    fun buildLocationReviewCreatePayload(
        review: LocationReview,
        userId: String,
        createdAtValue: Any?
    ): MutableMap<String, Any?> {
        val map = mutableMapOf<String, Any?>(
            "id" to userId,
            "location_id" to review.locationId,
            "user_id" to userId,
            "user_name" to review.userName,
            "rating" to review.rating.toDouble().coerceIn(1.0, 5.0),
            "comment" to review.comment.trim().take(500)
        )
        review.userPhotoUrl?.let { map["user_photo_url"] = it }
        createdAtValue?.let { map["created_at"] = it }
        return map
    }

    data class GroupCreatePayloads(
        val group: MutableMap<String, Any?>,
        val ownerMember: MutableMap<String, Any?>,
        val ownerMirror: MutableMap<String, Any?>
    )

    fun buildGroupCreatePayloads(
        group: Group,
        groupId: String,
        ownerId: String,
        ownerName: String,
        ownerPhoto: String?,
        timestampValue: Any?
    ): GroupCreatePayloads {
        val isPublic = group.isPublic
        val resolvedName = group.name.trim()
        val resolvedOwnerName = ownerName.trim().ifBlank { group.ownerName.ifBlank { "Organizador" } }

        val groupMap = mutableMapOf<String, Any?>(
            "id" to groupId,
            "name" to resolvedName,
            "description" to group.description.trim().take(500),
            "photo_url" to group.photoUrl,
            "type" to if (isPublic) "PUBLIC" else "PRIVATE",
            "is_public" to isPublic,
            "owner_id" to ownerId,
            "owner_name" to resolvedOwnerName,
            "member_count" to 0,
            "members" to listOf(ownerId),
            "total_games_played" to 0,
            "status" to "ACTIVE"
        )
        group.defaultGender?.takeIf { it in setOf("MALE", "FEMALE", "MIXED") }?.let {
            groupMap["default_gender"] = it
        }
        timestampValue?.let {
            groupMap["created_at"] = it
            groupMap["updated_at"] = it
        }

        val ownerMemberMap = mutableMapOf<String, Any?>(
            "user_id" to ownerId,
            "user_name" to resolvedOwnerName,
            "user_photo" to ownerPhoto,
            "role" to GroupMemberRole.OWNER.name,
            "status" to "ACTIVE"
        )
        timestampValue?.let { ownerMemberMap["joined_at"] = it }

        val ownerMirrorMap = mutableMapOf<String, Any?>(
            "group_id" to groupId,
            "group_name" to resolvedName.take(100),
            "group_photo" to group.photoUrl,
            "role" to GroupMemberRole.OWNER.name,
            "member_count" to 1,
            "group_status" to "ACTIVE"
        )
        timestampValue?.let { ownerMirrorMap["joined_at"] = it }

        return GroupCreatePayloads(
            group = groupMap,
            ownerMember = ownerMemberMap,
            ownerMirror = ownerMirrorMap
        )
    }

    fun buildNotificationCreatePayload(
        notification: AppNotification,
        notificationId: String,
        createdByUid: String,
        createdAtValue: Any?,
        groupId: String? = null
    ): MutableMap<String, Any?> {
        val map = mutableMapOf<String, Any?>(
            "id" to notificationId,
            "user_id" to notification.userId,
            "created_by" to createdByUid,
            "sender_id" to (notification.senderId?.takeIf { it.isNotBlank() } ?: createdByUid),
            "type" to notification.type.name,
            "title" to notification.title.trim().take(100).ifBlank { "Notificação" },
            "message" to notification.message.trim().take(500),
            "body" to notification.message.trim().take(500),
            "action_type" to notification.actionType.name,
            "read" to false,
            "read_at" to null
        )
        notification.senderName?.takeIf { it.isNotBlank() }?.let { map["sender_name"] = it }
        groupId?.takeIf { it.isNotBlank() }?.let { map["group_id"] = it }
        notification.referenceId?.takeIf { it.isNotBlank() }?.let { refId ->
            map["reference_id"] = refId
            when (notification.referenceType?.lowercase()) {
                "game" -> map["game_id"] = refId
                "group" -> map["group_id"] = refId
                else -> when (notification.type) {
                    NotificationType.GAME_INVITE,
                    NotificationType.GAME_SUMMON -> map["game_id"] = refId
                    NotificationType.GROUP_INVITE -> map["group_id"] = refId
                    else -> Unit
                }
            }
        }
        notification.referenceType?.takeIf { it.isNotBlank() }?.let { map["reference_type"] = it }
        createdAtValue?.let { map["created_at"] = it }

        map.keys.forEach { key ->
            require(key in NOTIFICATION_ALLOWED_KEYS) {
                "BUG: key '$key' is not in firestore.rules notifications allowlist"
            }
        }
        return map
    }

    fun buildGameSummonCreatePayload(
        gameId: String,
        groupId: String?,
        targetUserId: String,
        targetUserName: String,
        summonedByUid: String,
        summonedByName: String,
        position: String?,
        gameLocation: String?,
        gameDate: String?,
        gameTime: String?,
        createdAtValue: Any?
    ): MutableMap<String, Any?> {
        val normalizedPos = position?.trim()?.uppercase()?.takeIf { it in VALID_SUMMON_POSITIONS }
            ?: "ANY_FIELD"
        val confirmationPos = if (normalizedPos == "GOALKEEPER") "GOALKEEPER" else "FIELD"
        val map = mutableMapOf<String, Any?>(
            "user_id" to targetUserId,
            "user_name" to targetUserName,
            "game_id" to gameId,
            "summoned_by" to summonedByUid,
            "summoned_by_name" to summonedByName,
            "position" to normalizedPos,
            "confirmation_position" to confirmationPos,
            "status" to SummonStatus.PENDING.name
        )
        groupId?.takeIf { it.isNotBlank() }?.let { map["group_id"] = it }
        gameLocation?.takeIf { it.isNotBlank() }?.let { map["game_location"] = it }
        gameDate?.takeIf { it.isNotBlank() }?.let { map["game_date"] = it }
        gameTime?.takeIf { it.isNotBlank() }?.let { map["game_time"] = it }
        createdAtValue?.let { map["created_at"] = it }

        map.keys.forEach { key ->
            require(key in GAME_SUMMON_ALLOWED_KEYS) {
                "BUG: key '$key' is not in firestore.rules game_summons allowlist"
            }
        }
        return map
    }
}
