package com.futebadosparcas.domain.firestore

import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.domain.model.GameVisibility

/**
 * Construtor único e híbrido (Android + iOS/KMP) do payload client-writable para `games/{id}`.
 * Garante conformidade com `firestore.rules` (snake_case, sem campos server-only e sem chaves imutáveis em updates).
 */
object GameWritePayloadBuilder {
    val SERVER_MANAGED_KEYS: Set<String> = setOf(
        "xp_processed", "xp_processing", "xp_processed_at",
        "xp_reward_status", "xp_reward_held_at", "xp_reward_hold_reasons",
        "xp_reward_review_decision", "xp_reward_reviewed_at", "xp_reward_reviewed_by",
        "xp_reward_review_reason", "xp_reward_review_previous_status", "xp_reward_review_new_status",
        "validation_status", "validation_score", "validation_version",
        "validation_updated_at", "validation_mode", "validation_reasons",
        "started_at", "started_by", "start_validation_score",
        "finished_at", "finished_by", "finish_validation_score",
        "reviewed_at", "reviewed_by", "review_reason"
    )

    val IMMUTABLE_UPDATE_KEYS: Set<String> = setOf(
        "owner_id", "created_at", "date_time", "dateTime",
        "date", "duration_minutes", "group_id", "mvp_id"
    )

    /**
     * Monta o mapa `snake_case` seguro para `create` (`includeCreateOnlyFields = true`)
     * ou `update` (`includeCreateOnlyFields = false`).
     */
    fun buildClientWriteMap(
        game: Game,
        includeCreateOnlyFields: Boolean,
        dateTimeValue: Any? = null,
        createdAtValue: Any? = null,
        updatedAtValue: Any? = null
    ): MutableMap<String, Any?> {
        val map = mutableMapOf<String, Any?>()

        map["schedule_id"] = game.scheduleId
        map["time"] = game.time
        map["end_time"] = game.endTime
        map["status"] = if (includeCreateOnlyFields) GameStatus.SCHEDULED.name else game.status
        map["max_players"] = game.maxPlayers
        map["max_goalkeepers"] = game.maxGoalkeepers
        map["players_count"] = if (includeCreateOnlyFields) 0 else game.playersCount
        map["goalkeepers_count"] = if (includeCreateOnlyFields) 0 else game.goalkeepersCount
        map["daily_price"] = game.dailyPrice
        map["total_cost"] = game.totalCost
        map["pix_key"] = game.pixKey
        map["number_of_teams"] = game.numberOfTeams
        map["owner_name"] = game.ownerName
        // Firestore rules exigem null ou string não vazia quando location_id/field_id são enviados.
        map["location_id"] = game.locationId.takeIf { it.isNotBlank() }
        map["field_id"] = game.fieldId.takeIf { it.isNotBlank() }
        map["location_name"] = game.locationName
        map["location_address"] = game.locationAddress
        game.locationLat?.let { map["location_lat"] = it }
        game.locationLng?.let { map["location_lng"] = it }
        map["field_name"] = game.fieldName
        map["game_type"] = game.gameType
        map["gender"] = game.gender
        map["recurrence"] = game.recurrence
        game.recurrenceIndex?.let { map["recurrence_index"] = it }
        game.recurrenceCount?.let { map["recurrence_count"] = it }
        game.recurrenceEndDate?.let { map["recurrence_end_date"] = it }
        map["visibility"] = game.visibility
        map["team1_score"] = if (includeCreateOnlyFields) 0 else game.team1Score
        map["team2_score"] = if (includeCreateOnlyFields) 0 else game.team2Score
        map["team1_name"] = game.team1Name
        map["team2_name"] = game.team2Name
        game.groupName?.takeIf { it.isNotBlank() }?.let { map["group_name"] = it }
        map["co_organizers"] = game.coOrganizers
        map["auto_close_hours"] = game.autoCloseHours
        map["require_checkin"] = game.requireCheckin
        map["checkin_radius_meters"] = game.checkinRadiusMeters
        map["rules"] = game.rules
        map["is_soft_deleted"] = if (includeCreateOnlyFields) false else game.isSoftDeleted
        map["is_public"] = game.visibility != GameVisibility.GROUP_ONLY.name
        map["voting_concluded"] = if (includeCreateOnlyFields) false else game.votingConcluded
        map["post_game_report_generated"] = false
        map["auto_closed"] = false

        if (includeCreateOnlyFields) {
            map["date"] = game.date
            dateTimeValue?.let { map["dateTime"] = it }
            map["owner_id"] = game.ownerId
            game.groupId?.takeIf { it.isNotBlank() }?.let { map["group_id"] = it }
            createdAtValue?.let { map["created_at"] = it }
        }
        updatedAtValue?.let { map["updated_at"] = it }

        SERVER_MANAGED_KEYS.forEach { key ->
            require(!map.containsKey(key)) { "BUG: server-managed field '$key' leaked into client write map" }
        }
        if (!includeCreateOnlyFields) {
            IMMUTABLE_UPDATE_KEYS.forEach { key ->
                require(!map.containsKey(key)) { "BUG: immutable field '$key' leaked into client update map" }
            }
        }

        return map
    }
}
