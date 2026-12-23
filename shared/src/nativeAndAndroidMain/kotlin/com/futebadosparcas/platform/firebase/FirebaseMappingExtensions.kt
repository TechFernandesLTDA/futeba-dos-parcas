package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.model.*
import com.futebadosparcas.platform.logging.PlatformLogger
import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldPath
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.Query
import dev.gitlive.firebase.firestore.Timestamp
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

// ========== PRIVATE HELPERS ==========

internal fun instantFromTimestamp(timestamp: Timestamp): Instant {
    return Instant.fromEpochSeconds(timestamp.seconds, timestamp.nanoseconds.toLong())
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.safeLong(field: String): Long? {
    tryGet<Long>(field)?.let { return it }
    tryGet<Timestamp>(field)?.let { return it.seconds * 1000L + it.nanoseconds / 1_000_000 }
    tryGet<Double>(field)?.let { return it.toLong() }
    return tryGet<String>(field)?.toLongOrNull()
}

/**
 * Converte campo de data do Firestore para epoch ms, aceitando também ISO-8601 em String legado.
 */
internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.safeEpochMillis(field: String): Long? {
    safeLong(field)?.let { return it }
    val raw = tryGet<String>(field)?.takeIf { it.isNotBlank() } ?: return null
    return runCatching { Instant.parse(raw).toEpochMilliseconds() }.getOrNull()
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.safeInt(field: String): Int? = safeLong(field)?.toInt()

/**
 * Leitura tolerante de numeros (Double/Long/Int/String). Retorna null para ausente,
 * NaN/Infinity ou valor nao numerico.
 */
internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.safeDouble(field: String): Double? {
    val parsed = tryGet<Double>(field)
        ?: tryGet<Long>(field)?.toDouble()
        ?: tryGet<String>(field)?.toDoubleOrNull()
    return parsed?.takeIf { !it.isNaN() && !it.isInfinite() }
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toUserOrNull(): User? {
    if (!exists) return null
    return User(
        id = id, email = tryGet<String>("email") ?: "", name = tryGet<String>("name") ?: "",
        phone = tryGet<String>("phone"), nickname = tryGet<String>("nickname"),
        photoUrl = tryGet<String>("photo_url") ?: tryGet<String>("photoUrl"),
        fcmToken = tryGet<String>("fcm_token") ?: tryGet<String>("fcmToken"),
        isSearchable = tryGet<Boolean>("is_searchable") ?: tryGet<Boolean>("isSearchable") ?: true,
        isProfilePublic = tryGet<Boolean>("is_profile_public") ?: tryGet<Boolean>("isProfilePublic") ?: true,
        role = tryGet<String>("role") ?: UserRole.PLAYER.name,
        createdAt = safeLong("created_at") ?: safeLong("createdAt"),
        updatedAt = safeLong("updated_at") ?: safeLong("updatedAt"),
        strikerRating = safeDouble("striker_rating") ?: safeDouble("strikerRating") ?: 0.0,
        midRating = safeDouble("mid_rating") ?: safeDouble("midRating") ?: 0.0,
        defenderRating = safeDouble("defender_rating") ?: safeDouble("defenderRating") ?: 0.0,
        gkRating = safeDouble("gk_rating") ?: safeDouble("gkRating") ?: 0.0,
        strikerRatingSet = tryGet<Boolean>("striker_rating_set") ?: tryGet<Boolean>("strikerRatingSet") ?: false,
        midRatingSet = tryGet<Boolean>("mid_rating_set") ?: tryGet<Boolean>("midRatingSet") ?: false,
        defenderRatingSet = tryGet<Boolean>("defender_rating_set") ?: tryGet<Boolean>("defenderRatingSet") ?: false,
        gkRatingSet = tryGet<Boolean>("gk_rating_set") ?: tryGet<Boolean>("gkRatingSet") ?: false,
        preferredPosition = tryGet<String>("preferred_position") ?: tryGet<String>("preferredPosition"),
        preferredFieldTypes = (getStringList("preferred_field_types") ?: getStringList("preferredFieldTypes"))?.mapNotNull { name ->
            FieldType.entries.find { it.name == name }
        } ?: emptyList(),
        favoriteTeam = tryGet<String>("favorite_team") ?: tryGet<String>("favoriteTeam"),
        birthDate = safeLong("birth_date") ?: safeLong("birthDate"),
        gender = tryGet<String>("gender"), heightCm = safeInt("height_cm") ?: safeInt("heightCm"),
        weightKg = safeInt("weight_kg") ?: safeInt("weightKg"),
        dominantFoot = tryGet<String>("dominant_foot") ?: tryGet<String>("dominantFoot"),
        primaryPosition = tryGet<String>("primary_position") ?: tryGet<String>("primaryPosition"),
        secondaryPosition = tryGet<String>("secondary_position") ?: tryGet<String>("secondaryPosition"),
        playStyle = tryGet<String>("play_style") ?: tryGet<String>("playStyle"),
        experienceYears = safeInt("experience_years") ?: safeInt("experienceYears"),
        level = safeInt("level") ?: 1,
        experiencePoints = safeLong("experience_points") ?: safeLong("experiencePoints") ?: 0L,
        contributorXp = safeLong("contributor_xp") ?: safeLong("contributorXp") ?: 0L,
        contributorTier = tryGet<String>("contributor_tier") ?: tryGet<String>("contributorTier") ?: "OLHEIRO",
        contributorWeeklyStreak = safeInt("contributor_weekly_streak") ?: safeInt("contributorWeeklyStreak") ?: 0,
        milestonesAchieved = getStringList("milestones_achieved") ?: getStringList("milestonesAchieved") ?: emptyList(),
        autoStrikerRating = safeDouble("auto_striker_rating") ?: 0.0,
        autoMidRating = safeDouble("auto_mid_rating") ?: 0.0,
        autoDefenderRating = safeDouble("auto_defender_rating") ?: 0.0,
        autoGkRating = safeDouble("auto_gk_rating") ?: 0.0,
        autoRatingSamples = safeInt("auto_rating_samples") ?: 0
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGameOrNull(): Game? {
    if (!exists) return null
    return try {
        val rawVisibility = tryGet<String>("visibility")
        val visibility = rawVisibility ?: GameVisibility.GROUP_ONLY.name
        val reactions = tryGet<Map<String, List<String>>>("vote_result_reactions")
            ?: tryGet<Map<String, List<String>>>("voteResultReactions")
            ?: emptyMap()
        Game(
            id = id, scheduleId = tryGet<String>("schedule_id") ?: tryGet<String>("scheduleId") ?: "",
            date = tryGet<String>("date") ?: "", time = tryGet<String>("time") ?: "",
            endTime = tryGet<String>("end_time") ?: tryGet<String>("endTime") ?: "",
            status = tryGet<String>("status") ?: GameStatus.SCHEDULED.name,
            maxPlayers = safeInt("max_players") ?: safeInt("maxPlayers") ?: 14,
            maxGoalkeepers = safeInt("max_goalkeepers") ?: safeInt("maxGoalkeepers") ?: 3,
            playersCount = safeInt("players_count") ?: safeInt("playersCount") ?: 0,
            goalkeepersCount = safeInt("goalkeepers_count") ?: safeInt("goalkeepersCount") ?: 0,
            dailyPrice = safeDouble("daily_price") ?: safeDouble("dailyPrice") ?: 0.0,
            totalCost = safeDouble("total_cost") ?: safeDouble("totalCost") ?: 0.0,
            priceManualOverride = tryGet<Boolean>("price_manual_override") ?: tryGet<Boolean>("priceManualOverride") ?: false,
            pixKey = tryGet<String>("pix_key") ?: tryGet<String>("pixKey") ?: "",
            numberOfTeams = safeInt("number_of_teams") ?: safeInt("numberOfTeams") ?: 2,
            ownerId = tryGet<String>("owner_id") ?: tryGet<String>("ownerId") ?: "",
            ownerName = tryGet<String>("owner_name") ?: tryGet<String>("ownerName") ?: "",
            locationId = tryGet<String>("location_id") ?: tryGet<String>("locationId") ?: "",
            fieldId = tryGet<String>("field_id") ?: tryGet<String>("fieldId") ?: "",
            locationName = tryGet<String>("location_name") ?: tryGet<String>("locationName") ?: "",
            locationAddress = tryGet<String>("location_address") ?: tryGet<String>("locationAddress") ?: "",
            locationLat = safeDouble("location_lat") ?: safeDouble("locationLat"),
            locationLng = safeDouble("location_lng") ?: safeDouble("locationLng"),
            fieldName = tryGet<String>("field_name") ?: tryGet<String>("fieldName") ?: "",
            gameType = tryGet<String>("game_type") ?: tryGet<String>("gameType") ?: "Society",
            // Genero/categoria do jogo (Fase 4b) — sem este campo o read KMP/iOS
            // perdia o gender (caia em MIXED). Literal "MIXED" = GameGender.MIXED.name.
            gender = tryGet<String>("gender") ?: "MIXED",
            recurrence = tryGet<String>("recurrence") ?: "none",
            recurrenceIndex = safeInt("recurrence_index") ?: safeInt("recurrenceIndex"),
            recurrenceCount = safeInt("recurrence_count") ?: safeInt("recurrenceCount"),
            recurrenceEndDate = tryGet<String>("recurrence_end_date") ?: tryGet<String>("recurrenceEndDate"),
            visibility = visibility,
            createdAt = safeLong("created_at") ?: safeLong("createdAt"),
            updatedAt = safeLong("updated_at") ?: safeLong("updatedAt"),
            xpProcessed = tryGet<Boolean>("xp_processed") ?: tryGet<Boolean>("xpProcessed") ?: false,
            xpProcessing = tryGet<Boolean>("xp_processing") ?: tryGet<Boolean>("xpProcessing") ?: false,
            xpProcessedAt = safeLong("xp_processed_at") ?: safeLong("xpProcessedAt"),
            xpRewardStatus = tryGet<String>("xp_reward_status") ?: tryGet<String>("xpRewardStatus"),
            xpRewardHeldAt = safeLong("xp_reward_held_at") ?: safeLong("xpRewardHeldAt"),
            xpRewardHoldReasons = getStringList("xp_reward_hold_reasons")
                ?: getStringList("xpRewardHoldReasons")
                ?: emptyList(),
            xpRewardReviewDecision = tryGet<String>("xp_reward_review_decision") ?: tryGet<String>("xpRewardReviewDecision"),
            xpRewardReviewedAt = safeLong("xp_reward_reviewed_at") ?: safeLong("xpRewardReviewedAt"),
            xpRewardReviewedBy = tryGet<String>("xp_reward_reviewed_by") ?: tryGet<String>("xpRewardReviewedBy"),
            xpRewardReviewReason = tryGet<String>("xp_reward_review_reason") ?: tryGet<String>("xpRewardReviewReason"),
            xpRewardReviewPreviousStatus = tryGet<String>("xp_reward_review_previous_status") ?: tryGet<String>("xpRewardReviewPreviousStatus"),
            xpRewardReviewNewStatus = tryGet<String>("xp_reward_review_new_status") ?: tryGet<String>("xpRewardReviewNewStatus"),
            validationStatus = tryGet<String>("validation_status") ?: tryGet<String>("validationStatus"),
            validationScore = safeInt("validation_score") ?: safeInt("validationScore"),
            validationVersion = safeInt("validation_version") ?: safeInt("validationVersion"),
            validationUpdatedAt = safeLong("validation_updated_at") ?: safeLong("validationUpdatedAt"),
            validationMode = tryGet<String>("validation_mode") ?: tryGet<String>("validationMode"),
            validationReasons = getStringList("validation_reasons")
                ?: getStringList("validationReasons")
                ?: emptyList(),
            mvpId = tryGet<String>("mvp_id") ?: tryGet<String>("mvpId"),
            bestGkId = tryGet<String>("best_gk_id") ?: tryGet<String>("bestGkId"),
            worstPlayerId = tryGet<String>("worst_player_id") ?: tryGet<String>("worstPlayerId"),
            mvpVotes = safeInt("mvp_votes") ?: safeInt("mvpVotes") ?: 0,
            mvpTotalVotes = safeInt("mvp_total_votes") ?: safeInt("mvpTotalVotes") ?: 0,
            bestGkVotes = safeInt("best_gk_votes") ?: safeInt("bestGkVotes") ?: 0,
            bestGkTotalVotes = safeInt("best_gk_total_votes") ?: safeInt("bestGkTotalVotes") ?: 0,
            worstPlayerVotes = safeInt("worst_player_votes") ?: safeInt("worstPlayerVotes") ?: 0,
            worstPlayerTotalVotes = safeInt("worst_player_total_votes") ?: safeInt("worstPlayerTotalVotes") ?: 0,
            votingStatus = tryGet<String>("voting_status") ?: tryGet<String>("votingStatus"),
            votingConcluded = tryGet<Boolean>("voting_concluded") ?: tryGet<Boolean>("votingConcluded") ?: false,
            votingConcludedAt = safeLong("voting_concluded_at") ?: safeLong("votingConcludedAt"),
            votingSubmittedCount = safeInt("voting_submitted_count") ?: safeInt("votingSubmittedCount") ?: 0,
            voteResultReactions = reactions,
            winnerTeam = tryGet<String>("winner_team") ?: tryGet<String>("winnerTeam"),
            team1Score = safeInt("team1_score") ?: safeInt("team1Score") ?: 0,
            team2Score = safeInt("team2_score") ?: safeInt("team2Score") ?: 0,
            team1Name = tryGet<String>("team1_name") ?: tryGet<String>("team1Name") ?: "Time 1",
            team2Name = tryGet<String>("team2_name") ?: tryGet<String>("team2Name") ?: "Time 2",
            groupId = tryGet<String>("group_id") ?: tryGet<String>("groupId"),
            groupName = tryGet<String>("group_name") ?: tryGet<String>("groupName"),
            coOrganizers = getStringList("co_organizers") ?: getStringList("coOrganizers") ?: emptyList(),
            autoCloseHours = safeInt("auto_close_hours") ?: safeInt("autoCloseHours"),
            requireCheckin = tryGet<Boolean>("require_checkin") ?: tryGet<Boolean>("requireCheckin") ?: false,
            checkinRadiusMeters = safeDouble("checkin_radius_meters") ?: safeDouble("checkinRadiusMeters") ?: 100.0,
            rules = tryGet<String>("rules") ?: "",
            isSoftDeleted = (tryGet<Boolean>("is_soft_deleted") ?: tryGet<Boolean>("isSoftDeleted") ?: false) ||
                getScalar("deleted_at") != null || getScalar("deletedAt") != null,
            isPublic = tryGet<Boolean>("is_public") ?: tryGet<Boolean>("isPublic")
                ?: (rawVisibility?.let { it != GameVisibility.GROUP_ONLY.name } ?: false)
        )
    } catch (e: Exception) {
        PlatformLogger.e("FirebaseMapping", "Erro ao converter Game [id=$id]: ${e.message}", e)
        null
    }
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGameConfirmationOrNull(): GameConfirmation? {
    if (!exists) return null
    return try {
        GameConfirmation(
            id = id, gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
            userId = tryGet<String>("user_id") ?: tryGet<String>("userId") ?: "",
            userName = tryGet<String>("user_name") ?: tryGet<String>("userName") ?: "",
            userPhoto = tryGet<String>("user_photo") ?: tryGet<String>("userPhoto"),
            position = tryGet<String>("position") ?: "FIELD",
            teamId = tryGet<String>("team_id") ?: tryGet<String>("teamId"),
            status = tryGet<String>("status") ?: ConfirmationStatus.CONFIRMED.name,
            paymentStatus = tryGet<String>("payment_status") ?: tryGet<String>("paymentStatus") ?: PaymentStatus.PENDING.name,
            isCasualPlayer = tryGet<Boolean>("is_casual_player") ?: tryGet<Boolean>("isCasualPlayer") ?: false,
            goals = safeInt("goals") ?: 0, assists = safeInt("assists") ?: 0, saves = safeInt("saves") ?: 0,
            yellowCards = safeInt("yellow_cards") ?: safeInt("yellowCards") ?: 0,
            redCards = safeInt("red_cards") ?: safeInt("redCards") ?: 0,
            nickname = tryGet<String>("nickname"), xpEarned = safeInt("xp_earned") ?: safeInt("xpEarned") ?: 0,
            isMvp = tryGet<Boolean>("is_mvp") ?: tryGet<Boolean>("isMvp") ?: false,
            isBestGk = tryGet<Boolean>("is_best_gk") ?: tryGet<Boolean>("isBestGk") ?: false,
            isWorstPlayer = tryGet<Boolean>("is_worst_player") ?: tryGet<Boolean>("isWorstPlayer") ?: false,
            confirmedAt = safeLong("confirmed_at") ?: safeLong("confirmedAt"),
            partialPayment = safeDouble("partial_payment") ?: safeDouble("partialPayment") ?: 0.0,
            expectedPayment = safeDouble("expected_payment") ?: safeDouble("expectedPayment") ?: 0.0,
            expectedPaymentCents = safeLong("expected_payment_cents") ?: safeLong("expectedPaymentCents") ?: 0,
            wasPresent = tryGet<Boolean>("was_present") ?: tryGet<Boolean>("wasPresent") ?: false
        )
    } catch (e: Exception) {
        PlatformLogger.e("FirebaseMapping", "Erro ao converter GameConfirmation [id=$id]: ${e.message}", e)
        null
    }
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toStatisticsOrNull(): Statistics? {
    if (!exists) return null
    // Suporta tanto os nomes snake_case (escritor Android legado) quanto os nomes
    // camelCase gravados pelas Cloud Functions (`functions/src/index.ts`, `mvp-voting.ts`).
    return Statistics(
        id = id, userId = tryGet<String>("user_id") ?: tryGet<String>("userId") ?: id,
        totalGames = safeInt("total_games") ?: safeInt("totalGames") ?: 0,
        totalGoals = safeInt("total_goals") ?: safeInt("totalGoals") ?: 0,
        totalAssists = safeInt("total_assists") ?: safeInt("totalAssists") ?: 0,
        totalSaves = safeInt("total_saves") ?: safeInt("totalSaves") ?: 0,
        totalWins = safeInt("total_wins") ?: safeInt("totalWins") ?: safeInt("gamesWon") ?: 0,
        totalDraws = safeInt("total_draws") ?: safeInt("totalDraws") ?: safeInt("gamesDraw") ?: 0,
        totalLosses = safeInt("total_losses") ?: safeInt("totalLosses") ?: safeInt("gamesLost") ?: 0,
        mvpCount = safeInt("mvp_count") ?: safeInt("mvpCount") ?: safeInt("bestPlayerCount") ?: 0,
        bestGkCount = safeInt("best_gk_count") ?: safeInt("bestGkCount") ?: 0,
        worstPlayerCount = safeInt("worst_player_count") ?: safeInt("worstPlayerCount") ?: 0,
        currentStreak = safeInt("current_streak") ?: safeInt("currentStreak") ?: safeInt("currentMvpStreak") ?: 0,
        bestStreak = safeInt("best_streak") ?: safeInt("bestStreak") ?: safeInt("bestMvpStreak") ?: 0,
        yellowCards = safeInt("yellow_cards") ?: safeInt("yellowCards") ?: safeInt("totalYellowCards") ?: 0,
        redCards = safeInt("red_cards") ?: safeInt("redCards") ?: safeInt("totalRedCards") ?: 0,
        lastGameDate = safeLong("last_game_date") ?: safeLong("lastGameDate"),
        updatedAt = safeLong("updated_at") ?: safeLong("updatedAt")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toUserGroupOrNull(): UserGroup? {
    if (!exists) return null
    val resolvedGroupId = (tryGet<String>("group_id") ?: tryGet<String>("groupId"))
        ?.takeIf { it.isNotBlank() } ?: id
    return UserGroup(
        id = id,
        userId = tryGet<String>("user_id") ?: tryGet<String>("userId") ?: "",
        groupId = resolvedGroupId,
        groupName = tryGet<String>("group_name") ?: tryGet<String>("groupName") ?: tryGet<String>("name") ?: "",
        groupPhoto = tryGet<String>("group_photo") ?: tryGet<String>("groupPhoto") ?: tryGet<String>("photo_url"),
        role = tryGet<String>("role") ?: GroupMemberRole.MEMBER.name,
        joinedAt = safeLong("joined_at") ?: safeLong("joinedAt"),
        memberCount = safeInt("member_count") ?: safeInt("members_count") ?: safeInt("memberCount") ?: 0,
        groupStatus = (tryGet<String>("group_status") ?: tryGet<String>("groupStatus") ?: tryGet<String>("status") ?: "ACTIVE").uppercase()
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toTeamOrNull(): Team? {
    if (!exists) return null
    return Team(
        id = id, gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
        name = tryGet<String>("name") ?: "", color = tryGet<String>("color") ?: "",
        playerIds = getStringList("player_ids") ?: getStringList("playerIds") ?: emptyList(),
        score = safeInt("score") ?: 0
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toXpLogOrNull(): XpLog? {
    if (!exists) return null
    return XpLog(
        id = id, userId = tryGet<String>("user_id") ?: tryGet<String>("userId") ?: "",
        gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
        xpEarned = safeLong("xp_earned") ?: safeLong("xpEarned") ?: 0L,
        xpBefore = safeLong("xp_before") ?: safeLong("xpBefore") ?: 0L,
        xpAfter = safeLong("xp_after") ?: safeLong("xpAfter") ?: 0L,
        levelBefore = safeInt("level_before") ?: safeInt("levelBefore") ?: 0,
        levelAfter = safeInt("level_after") ?: safeInt("levelAfter") ?: 0,
        xpParticipation = safeInt("xp_participation") ?: 0, xpGoals = safeInt("xp_goals") ?: 0,
        xpAssists = safeInt("xp_assists") ?: 0, xpSaves = safeInt("xp_saves") ?: 0,
        xpResult = safeInt("xp_result") ?: 0, xpMvp = safeInt("xp_mvp") ?: 0,
        xpMilestones = safeInt("xp_milestones") ?: 0, xpStreak = safeInt("xp_streak") ?: 0,
        xpTopScorer = safeInt("xp_top_scorer") ?: 0,
        xpHatTrick = safeInt("xp_hat_trick") ?: 0,
        xpFirstGoal = safeInt("xp_first_goal") ?: 0,
        xpGoalkeeperGoal = safeInt("xp_goalkeeper_goal") ?: 0,
        xpFairPlay = safeInt("xp_fair_play") ?: 0,
        xpComeback = safeInt("xp_comeback") ?: 0,
        xpFirstGameMonth =
            safeInt("xp_first_game_month")
                ?: safeInt("xp_first_game_of_month")
                ?: 0,
        xpMonthlyStreak = safeInt("xp_monthly_streak") ?: 0,
        xpRecorder =
            safeInt("xp_recorder")
                ?: safeInt("xp_event_recorder")
                ?: 0,
        xpEarlyConfirmation = safeInt("xp_early_confirmation") ?: 0,
        xpOnTimeCheckin = safeInt("xp_on_time_checkin") ?: 0,
        xpLastMinuteSaver = safeInt("xp_last_minute_saver") ?: 0,
        xpWaitlistPromoted = safeInt("xp_waitlist_promoted") ?: 0,
        xpCleanSheet = safeInt("xp_clean_sheet") ?: safeInt("xpCleanSheet") ?: 0,
        xpPenalty = safeInt("xp_penalty") ?: safeInt("xpPenalty") ?: 0,
        goals = safeInt("goals") ?: 0, assists = safeInt("assists") ?: 0, saves = safeInt("saves") ?: 0,
        wasMvp = tryGet<Boolean>("was_mvp") ?: tryGet<Boolean>("wasMvp") ?: false,
        gameResult = tryGet<String>("game_result") ?: tryGet<String>("gameResult") ?: "",
        milestonesUnlocked = getStringList("milestones_unlocked") ?: getStringList("milestonesUnlocked") ?: emptyList(),
        createdAt = safeLong("created_at") ?: safeLong("createdAt")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.readReactionsMap(
    field: String = "reactions"
): Map<String, List<String>> {
    tryGet<Map<String, List<String>>>(field)?.let { typed ->
        return buildMap {
            typed.forEach { (emoji, users) ->
                if (emoji.isNotBlank()) {
                    val cleanUsers = users.filter { it.isNotBlank() }
                    if (cleanUsers.isNotEmpty()) put(emoji, cleanUsers)
                }
            }
        }
    }
    val loose = getLooseMap(field) ?: return emptyMap()
    return buildMap {
        loose.forEach { (k, v) ->
            val emoji = (k as? String)?.takeIf { it.isNotBlank() } ?: return@forEach
            val users = (v as? List<*>)
                ?.mapNotNull { (it as? String)?.takeIf(String::isNotBlank) }
                .orEmpty()
            if (users.isNotEmpty()) put(emoji, users)
        }
    }
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGameEventOrNull(): GameEvent? {
    if (!exists) return null
    val rawEventType = tryGet<String>("event_type") ?: tryGet<String>("eventType")
    val resolvedEventType = rawEventType?.trim()?.takeIf { it.isNotEmpty() } ?: GameEventType.GOAL.name
    return GameEvent(
        id = id,
        gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
        eventType = resolvedEventType,
        playerId = tryGet<String>("player_id") ?: tryGet<String>("playerId") ?: "",
        playerName = tryGet<String>("player_name") ?: tryGet<String>("playerName") ?: "",
        teamId = tryGet<String>("team_id") ?: tryGet<String>("teamId") ?: "",
        assistedById = tryGet<String>("assisted_by_id") ?: tryGet<String>("assistedById"),
        assistedByName = tryGet<String>("assisted_by_name") ?: tryGet<String>("assistedByName"),
        minute = (safeInt("minute") ?: 0).coerceAtLeast(0),
        createdBy = tryGet<String>("created_by") ?: tryGet<String>("createdBy") ?: "",
        createdAt = safeEpochMillis("created_at") ?: safeEpochMillis("createdAt"),
        beneficiaryTeamId = (tryGet<String>("beneficiary_team_id") ?: tryGet<String>("beneficiaryTeamId"))
            ?.trim()
            ?.takeIf { it.isNotEmpty() },
        reactions = readReactionsMap("reactions")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toLiveScoreOrNull(): LiveScore? {
    if (!exists) return null
    val team1Id = tryGet<String>("team1_id") ?: tryGet<String>("team1Id") ?: ""
    val team1Score = safeInt("team1_score") ?: safeInt("team1Score") ?: 0
    val team2Id = tryGet<String>("team2_id") ?: tryGet<String>("team2Id") ?: ""
    val team2Score = safeInt("team2_score") ?: safeInt("team2Score") ?: 0
    val clockStatus = (tryGet<String>("clock_status") ?: tryGet<String>("clockStatus"))
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: LiveClockStatus.RUNNING
    val period = tryGet<String>("period")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: LiveGamePeriod.FIRST_HALF
    val accumulatedSeconds = (safeLong("accumulated_seconds") ?: safeLong("accumulatedSeconds") ?: 0L)
        .coerceAtLeast(0L)
    val periodStartedAt = safeEpochMillis("period_started_at") ?: safeEpochMillis("periodStartedAt")
    val stoppageMinutes = (safeInt("stoppage_minutes") ?: safeInt("stoppageMinutes") ?: 0)
        .coerceAtLeast(0)
    val roundNumber = (safeInt("round_number") ?: safeInt("roundNumber") ?: 1)
        .coerceAtLeast(1)
    return LiveScore(
        id = id,
        gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
        // #3942: mapa canônico scores (2-4 times) com fallback legado team1/team2.
        scores = readScoresMap(team1Id, team1Score, team2Id, team2Score),
        team1Id = team1Id,
        team1Score = team1Score,
        team2Id = team2Id,
        team2Score = team2Score,
        startedAt = safeEpochMillis("started_at") ?: safeEpochMillis("startedAt"),
        finishedAt = safeEpochMillis("finished_at") ?: safeEpochMillis("finishedAt"),
        clockStatus = clockStatus,
        period = period,
        accumulatedSeconds = accumulatedSeconds,
        periodStartedAt = periodStartedAt,
        stoppageMinutes = stoppageMinutes,
        roundNumber = roundNumber
    )
}

/**
 * Lê o mapa canônico de placares `scores: {<teamId>: n}` de um doc de
 * live_scores. Espelha `readScoresMap` do backend (functions): quando o
 * campo `scores` está ausente ou vazio (docs legados gravados antes de
 * #3942), reconstrói o mapa a partir de team1/team2 — garantindo
 * migração sem perda de dados e suporte a jogos LIVE já em andamento no
 * momento do deploy. Valores inválidos/negativos são normalizados para 0.
 */
internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.readScoresMap(
    team1Id: String,
    team1Score: Int,
    team2Id: String,
    team2Score: Int,
): Map<String, Int> {
    val rawScores = getLooseMap("scores")
    if (rawScores != null && rawScores.isNotEmpty()) {
        val canonical = buildMap {
            rawScores.forEach { (key, value) ->
                val teamId = key as? String
                if (!teamId.isNullOrEmpty()) {
                    val numeric = when (value) {
                        is Number -> value.toInt()
                        is String -> value.toIntOrNull()
                        else -> null
                    }
                    if (numeric != null) put(teamId, maxOf(0, numeric))
                }
            }
        }
        if (canonical.isNotEmpty()) return canonical
    }
    // Fallback legado: reconstitui o mapa a partir de team1/team2.
    val legacy = buildMap {
        if (team1Id.isNotEmpty()) put(team1Id, team1Score)
        if (team2Id.isNotEmpty()) put(team2Id, team2Score)
    }
    return legacy
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGroupOrNull(): Group? {
    if (!exists) return null
    return Group(
        id = id, name = tryGet<String>("name") ?: "", description = tryGet<String>("description") ?: "",
        photoUrl = tryGet<String>("photo_url") ?: tryGet<String>("photoUrl"),
        ownerId = tryGet<String>("owner_id") ?: tryGet<String>("ownerId") ?: "",
        ownerName = tryGet<String>("owner_name") ?: tryGet<String>("ownerName") ?: "",
        membersCount = safeInt("member_count") ?: safeInt("members_count") ?: safeInt("membersCount") ?: 0,
        gamesCount = safeInt("games_count") ?: safeInt("gamesCount") ?: 0,
        isPublic = tryGet<Boolean>("is_public") ?: tryGet<Boolean>("isPublic") ?: false,
        inviteCode = tryGet<String>("invite_code") ?: tryGet<String>("inviteCode"),
        pixKey = tryGet<String>("pix_key") ?: tryGet<String>("pixKey"),
        defaultLocationId = tryGet<String>("default_location_id") ?: tryGet<String>("defaultLocationId"),
        defaultLocationName = tryGet<String>("default_location_name") ?: tryGet<String>("defaultLocationName"),
        defaultDayOfWeek = safeInt("default_day_of_week") ?: safeInt("defaultDayOfWeek"),
        defaultTime = tryGet<String>("default_time") ?: tryGet<String>("defaultTime"),
        defaultMaxPlayers = safeInt("default_max_players") ?: safeInt("defaultMaxPlayers") ?: 14,
        defaultPrice = safeDouble("default_price") ?: safeDouble("defaultPrice") ?: 0.0,
        // Genero padrao do grupo (Fase 4b) — sem este campo a pre-selecao do
        // gender na criacao de jogo caia sempre em MIXED.
        defaultGender = tryGet<String>("default_gender") ?: tryGet<String>("defaultGender"),
        createdAt = safeLong("created_at") ?: safeLong("createdAt"),
        updatedAt = safeLong("updated_at") ?: safeLong("updatedAt")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGroupMemberOrNull(): GroupMember? {
    if (!exists) return null
    val userId = tryGet<String>("user_id") ?: tryGet<String>("userId") ?: id
    val groupIdFromPath = reference.parent.parent?.id ?: ""
    return GroupMember(
        id = id, groupId = tryGet<String>("group_id") ?: tryGet<String>("groupId") ?: groupIdFromPath,
        userId = userId, userName = tryGet<String>("user_name") ?: tryGet<String>("userName") ?: "",
        userPhoto = tryGet<String>("user_photo") ?: tryGet<String>("userPhoto"),
        role = tryGet<String>("role") ?: GroupMemberRole.MEMBER.name,
        nickname = tryGet<String>("nickname"),
        joinedAt = safeLong("joined_at") ?: safeLong("joinedAt"),
        gamesPlayed = safeInt("games_played") ?: safeInt("gamesPlayed") ?: 0,
        goals = safeInt("goals") ?: 0, assists = safeInt("assists") ?: 0
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toPaymentOrNull(): Payment? {
    if (!exists) return null
    val typeStr = tryGet<String>("type") ?: PaymentType.DAILY.name
    val statusStr = tryGet<String>("status") ?: PaymentStatus.PENDING.name
    val methodStr = tryGet<String>("payment_method")
    return Payment(
        id = id, userId = tryGet<String>("user_id") ?: "", gameId = tryGet<String>("game_id"),
        scheduleId = tryGet<String>("schedule_id"),
        type = PaymentType.entries.find { it.name == typeStr } ?: PaymentType.DAILY,
        amount = safeDouble("amount") ?: 0.0,
        status = PaymentStatus.entries.find { it.name == statusStr } ?: PaymentStatus.PENDING,
        paymentMethod = methodStr?.let { raw -> PaymentMethod.entries.find { it.name == raw } },
        dueDate = tryGet<String>("due_date") ?: "", paidAt = safeLong("paid_at"),
        pixKey = tryGet<String>("pix_key"), pixQrcode = tryGet<String>("pix_qrcode"),
        pixTxid = tryGet<String>("pix_txid"), receiptUrl = tryGet<String>("receipt_url"),
        notes = tryGet<String>("notes"), createdAt = safeLong("created_at")
    )
}

/**
 * Estatisticas para rankings. Reaproveita [toStatisticsOrNull], que ja aceita camelCase
 * (Cloud Functions) e snake_case (legado) com leitura tolerante; userId cai para o id do doc.
 */
internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toRankingStatisticsOrNull(): Statistics? =
    toStatisticsOrNull()

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toUserStreakOrNull(): UserStreak? {
    if (!exists) return null
    return UserStreak(
        id = id, userId = tryGet<String>("user_id") ?: "", scheduleId = tryGet<String>("schedule_id"),
        currentStreak = safeInt("current_streak") ?: 0,
        longestStreak = safeInt("longest_streak") ?: 0,
        lastGameDate = tryGet<String>("last_game_date"), streakStartedAt = tryGet<String>("streak_started_at")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toBadgeDefinitionOrNull(): BadgeDefinition? {
    if (!exists) return null
    val categoryStr = tryGet<String>("category") ?: "PERFORMANCE"
    val rarityStr = tryGet<String>("rarity") ?: "COMMON"
    return BadgeDefinition(
        id = id, name = tryGet<String>("name") ?: "", description = tryGet<String>("description") ?: "",
        emoji = tryGet<String>("emoji") ?: "",
        category = BadgeCategory.entries.find { it.name.equals(categoryStr, ignoreCase = true) } ?: BadgeCategory.PERFORMANCE,
        rarity = BadgeRarity.entries.find { it.name.equals(rarityStr, ignoreCase = true) } ?: BadgeRarity.COMMON,
        requiredValue = safeInt("required_value") ?: 1,
        isHidden = tryGet<Boolean>("is_hidden") ?: false
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toUserBadgeOrNull(): UserBadge? {
    if (!exists) return null
    return UserBadge(
        id = id, userId = tryGet<String>("user_id") ?: "", badgeId = tryGet<String>("badge_id") ?: "",
        unlockedAt = safeLong("unlocked_at") ?: 0,
        unlockCount = safeInt("unlock_count") ?: safeInt("count") ?: 1
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toSeasonOrNull(): Season? {
    if (!exists) return null
    return Season(
        id = id, name = tryGet<String>("name") ?: "", description = tryGet<String>("description") ?: "",
        startDate = safeLong("start_date") ?: 0, endDate = safeLong("end_date") ?: 0,
        isActive = tryGet<Boolean>("is_active") ?: tryGet<Boolean>("isActive") ?: false,
        createdAt = safeLong("created_at"), closedAt = safeLong("closed_at"),
        totalParticipants = safeInt("total_participants") ?: 0,
        totalGames = safeInt("total_games") ?: 0
    )
}

/**
 * Normaliza o filtro de gênero para a chave do sub-mapa `by_gender` (Fase 4b).
 * null/ausente/inválido = null (combinado, campos planos). MALE/FEMALE/MIXED
 * = segmentado. Tolerante a case (mesma semântica de GameGender.fromString,
 * mas SEM colapsar inválido em MIXED — aqui inválido vira combinado).
 */
internal fun normalizeSeasonGenderKey(raw: String?): String? {
    val up = raw?.trim()?.uppercase() ?: return null
    return if (up == "MALE" || up == "FEMALE" || up == "MIXED") up else null
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toSeasonParticipationOrNull(
    genderKey: String? = null
): SeasonParticipation? {
    if (!exists) return null

    // Fase 4b: quando segmentado, as stats vêm do sub-mapa by_gender.{G}.
    // Valores aninhados chegam como Any? (GitLive não garante Long) → ler como
    // Number. Campos fora do sub-mapa (division/rating/saves/streaks/xp)
    // permanecem GLOBAIS, espelhando web e functions.
    val seg: Map<*, *>? = if (genderKey != null) {
        (getLooseMap("by_gender"))?.get(genderKey) as? Map<*, *>
    } else null
    // Quando o sub-mapa existe, ele é AUTORITATIVO (chave ausente = 0), para
    // nunca vazar o valor combinado plano dentro da visão segmentada. Sem
    // sub-mapa (combinado, ou doc legado sem by_gender) usa o fallback plano.
    fun stat(key: String, flat: () -> Int): Int =
        if (seg != null) (seg[key] as? Number)?.toInt() ?: 0 else flat()

    return SeasonParticipation(
        id = id, seasonId = tryGet<String>("season_id") ?: "", userId = tryGet<String>("user_id") ?: "",
        division = tryGet<String>("division") ?: LeagueDivision.BRONZE.name,
        // league_rating pode vir como Double (functions) ou Long; escala 0-100, default 0.
        leagueRating = safeDouble("league_rating")?.let { kotlin.math.round(it).toInt() }?.coerceIn(0, 100) ?: 0,
        points = stat("points") { safeInt("points") ?: 0 },
        gamesPlayed = stat("games_played") { safeInt("games_played") ?: 0 },
        wins = stat("wins") { safeInt("wins") ?: 0 },
        draws = stat("draws") { safeInt("draws") ?: 0 },
        losses = stat("losses") { safeInt("losses") ?: 0 },
        goals = stat("goals_scored") { safeInt("goals") ?: safeInt("goals_scored") ?: 0 },
        assists = stat("assists") { safeInt("assists") ?: 0 },
        saves = safeInt("saves") ?: 0,
        mvpCount = stat("mvp_count") { safeInt("mvp_count") ?: 0 },
        bestGkCount = safeInt("best_gk_count") ?: 0,
        worstPlayerCount = safeInt("worst_player_count") ?: 0,
        currentStreak = safeInt("current_streak") ?: 0,
        bestStreak = safeInt("best_streak") ?: 0,
        xpEarned = safeLong("xp_earned") ?: 0L,
        createdAt = safeLong("created_at"), updatedAt = safeLong("updated_at")
    )
}

private fun DocumentSnapshot.safeDateString(field: String): String {
    tryGet<String>(field)?.takeIf { it.isNotBlank() }?.let { return it }
    val epochMs = safeLong(field) ?: return ""
    val date = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault()).date
    val m = date.monthNumber.toString().padStart(2, '0')
    val d = date.dayOfMonth.toString().padStart(2, '0')
    return "${date.year}-$m-$d"
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toWeeklyChallengeOrNull(): WeeklyChallenge? {
    if (!exists) return null
    val typeStr = tryGet<String>("type") ?: "score_goals"
    val resolvedType = ChallengeType.entries.find {
        it.name.equals(typeStr, ignoreCase = true)
    } ?: ChallengeType.SCORE_GOALS
    return WeeklyChallenge(
        id = id, name = tryGet<String>("name") ?: "", description = tryGet<String>("description") ?: "",
        type = resolvedType,
        targetValue = (safeInt("target_value") ?: 0).coerceAtLeast(0),
        xpReward = (safeLong("xp_reward") ?: 100L).coerceAtLeast(0L),
        startDate = safeDateString("start_date"),
        endDate = safeDateString("end_date"),
        isActive = tryGet<Boolean>("is_active") ?: true, scheduleId = tryGet<String>("schedule_id")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toUserChallengeProgressOrNull(): UserChallengeProgress? {
    if (!exists) return null
    return UserChallengeProgress(
        id = id, userId = tryGet<String>("user_id") ?: "", challengeId = tryGet<String>("challenge_id") ?: "",
        currentProgress = safeInt("current_progress") ?: 0,
        isCompleted = tryGet<Boolean>("is_completed") ?: false, completedAt = safeLong("completed_at")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toAppNotificationOrNull(): AppNotification? {
    if (!exists) return null
    val typeStr = tryGet<String>("type") ?: NotificationType.GENERAL.name
    val actionTypeStr = tryGet<String>("action_type")
    return AppNotification(
        id = id, userId = tryGet<String>("user_id") ?: "",
        type = NotificationType.fromString(typeStr), title = tryGet<String>("title") ?: "",
        message = tryGet<String>("message") ?: tryGet<String>("body") ?: "", senderId = tryGet<String>("sender_id"),
        senderName = tryGet<String>("sender_name"), senderPhoto = tryGet<String>("sender_photo"),
        referenceId = tryGet<String>("reference_id"), referenceType = tryGet<String>("reference_type"),
        actionType = NotificationAction.fromString(actionTypeStr),
        read = tryGet<Boolean>("read") ?: false, readAt = safeLong("read_at"),
        createdAt = safeLong("created_at"), expiresAt = safeLong("expires_at")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toActivityOrNull(): Activity? {
    if (!exists) return null
    return Activity(
        id = id, userId = tryGet<String>("user_id") ?: "", userName = tryGet<String>("user_name") ?: "",
        userPhoto = tryGet<String>("user_photo"), type = ActivityType.fromString(tryGet<String>("type")),
        title = tryGet<String>("title") ?: "", description = tryGet<String>("description") ?: "",
        referenceId = tryGet<String>("reference_id"), referenceType = tryGet<String>("reference_type"),
        metadata = tryGet<Map<String, String>>("metadata") ?: emptyMap(),
        createdAt = safeLong("created_at"), visibility = ActivityVisibility.fromString(tryGet<String>("visibility"))
    )
}

internal fun activityToMap(activity: Activity): Map<String, Any?> {
    return mapOf(
        "user_id" to activity.userId, "user_name" to activity.userName, "user_photo" to activity.userPhoto,
        "type" to activity.type.name, "title" to activity.title, "description" to activity.description,
        "reference_id" to activity.referenceId, "reference_type" to activity.referenceType,
        "metadata" to activity.metadata, "created_at" to FieldValue.serverTimestamp,
        "visibility" to activity.visibility.name
    )
}


internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toFavoriteTeamOrNull(): FavoriteTeam? {
    if (!exists) return null
    return FavoriteTeam(
        id = id,
        name = tryGet<String>("name") ?: "",
        badgeUrl = tryGet<String>("badge_url") ?: tryGet<String>("badgeUrl"),
        shortName = tryGet<String>("short_name") ?: tryGet<String>("shortName"),
        category = tryGet<String>("category"),
        state = tryGet<String>("state")
    )
}

internal fun dev.gitlive.firebase.firestore.DocumentSnapshot.toGroupInviteOrNull(): GroupInvite? {
    if (!exists) return null
    return GroupInvite(
        id = id,
        groupId = tryGet<String>("group_id") ?: tryGet<String>("groupId") ?: "",
        groupName = tryGet<String>("group_name") ?: tryGet<String>("groupName") ?: "",
        groupPhoto = tryGet<String>("group_photo") ?: tryGet<String>("groupPhoto"),
        invitedUserId = tryGet<String>("invited_user_id") ?: tryGet<String>("invitedUserId") ?: "",
        invitedUserName = tryGet<String>("invited_user_name") ?: tryGet<String>("invitedUserName") ?: "",
        invitedUserEmail = tryGet<String>("invited_user_email") ?: tryGet<String>("invitedUserEmail") ?: "",
        invitedById = tryGet<String>("invited_by_id") ?: tryGet<String>("invitedById") ?: "",
        invitedByName = tryGet<String>("invited_by_name") ?: tryGet<String>("invitedByName") ?: "",
        status = tryGet<String>("status") ?: InviteStatus.PENDING.name,
        createdAt = safeLong("created_at") ?: safeLong("createdAt"),
        expiresAt = safeLong("expires_at") ?: safeLong("expiresAt"),
        respondedAt = safeLong("responded_at") ?: safeLong("respondedAt")
    )
}
