package com.futebadosparcas.data.repository

import com.futebadosparcas.data.local.dao.GameDao
import com.futebadosparcas.domain.firestore.GameWritePayloadBuilder
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.data.model.GameConfirmation as AndroidGameConfirmation
import com.futebadosparcas.data.model.GameEvent
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.data.model.LiveGameScore
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.model.Game as KmpGame
import com.futebadosparcas.domain.model.GameConfirmation as KmpGameConfirmation
import com.futebadosparcas.domain.model.GameFilterType as KmpGameFilterType
import com.futebadosparcas.domain.model.GameWithConfirmations as KmpGameWithConfirmations
import com.futebadosparcas.domain.model.TimeConflict as KmpTimeConflict
import com.futebadosparcas.ui.games.GameWithConfirmations
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.toAndroidGame
import com.futebadosparcas.util.toAndroidGames
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.functions
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * GameRepository implementado como Facade que delega para repositórios especializados:
 * - GameQueryRepository: queries e busca de jogos
 * - GameConfirmationRepository: confirmações de presença
 * - GameEventsRepository: eventos de partida
 * - GameTeamRepository: gerenciamento de times
 */
class GameRepositoryImpl constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val gameDao: GameDao,
    private val queryRepository: com.futebadosparcas.domain.repository.GameQueryRepository,
    private val confirmationRepository: com.futebadosparcas.domain.repository.GameConfirmationRepository,
    private val eventsRepository: com.futebadosparcas.domain.repository.GameEventsRepository,
    private val teamRepository: com.futebadosparcas.domain.repository.GameTeamRepository
) : GameRepository {
    private val gamesCollection = firestore.collection("games")

    companion object {
        private const val TAG = "GameRepository"
        private const val FUNCTIONS_REGION = "southamerica-east1"
    }

    private fun buildGameDateTimeTimestamp(date: String, time: String): Timestamp? {
        if (date.isBlank() || time.isBlank()) return null
        return runCatching {
            val normalizedTime = if (time.length == 5) time else time.take(5)
            val localDateTime = LocalDateTime.parse(
                "$date $normalizedTime",
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            )
            Timestamp(Date.from(localDateTime.atZone(ZoneId.systemDefault()).toInstant()))
        }.getOrNull()
    }

    internal fun gameToClientWriteMap(game: Game, includeTimestamps: Boolean = true): MutableMap<String, Any?> {
        val dateTimeTs = if (includeTimestamps) buildGameDateTimeTimestamp(game.date, game.time) else null
        return GameWritePayloadBuilder.buildClientWriteMap(
            game = game,
            includeCreateOnlyFields = includeTimestamps,
            dateTimeValue = dateTimeTs,
            createdAtValue = if (includeTimestamps) com.google.firebase.firestore.FieldValue.serverTimestamp() else null,
            updatedAtValue = com.google.firebase.firestore.FieldValue.serverTimestamp()
        )
    }

    // ========== Helper Methods para Conversao KMP -> Android ==========

    private fun KmpGameWithConfirmations.toAndroidGameWithConfirmations(): GameWithConfirmations = GameWithConfirmations(
        game = game, // Já é domain.model.Game (KmpGame)
        confirmedCount = confirmedCount,
        isUserConfirmed = isUserConfirmed
    )

    private fun List<KmpGameWithConfirmations>.toAndroidGameWithConfirmations(): List<GameWithConfirmations> = map { it.toAndroidGameWithConfirmations() }

    private fun toAndroidPaginatedGames(
        kmpGames: List<KmpGameWithConfirmations>,
        lastGameId: String?,
        hasMore: Boolean
    ): PaginatedGames = PaginatedGames(
        games = kmpGames.map { it.toAndroidGameWithConfirmations() },
        lastGameId = lastGameId,
        hasMore = hasMore
    )

    private fun KmpTimeConflict.toAndroidTimeConflict(): TimeConflict = TimeConflict(
        // FIX #4127: TimeConflict não carrega mais Game inteiro.
        conflictingTime = conflictingTime,
        conflictingEndTime = conflictingEndTime,
        overlapMinutes = overlapMinutes
    )

    private fun List<KmpTimeConflict>.toAndroidTimeConflicts(): List<TimeConflict> = map { it.toAndroidTimeConflict() }

    // Conversores para GameEvent (domain -> data)
    private fun com.futebadosparcas.domain.model.GameEvent.toAndroidGameEvent(): com.futebadosparcas.data.model.GameEvent {
        return com.futebadosparcas.data.model.GameEvent(
            id = id,
            gameId = gameId,
            eventType = eventType,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            assistedById = assistedById,
            assistedByName = assistedByName,
            minute = minute,
            createdBy = createdBy,
            createdAt = createdAt?.let { java.util.Date(it) },
            beneficiaryTeamId = beneficiaryTeamId,
            reactions = reactions
        )
    }

    private fun List<com.futebadosparcas.domain.model.GameEvent>.toAndroidGameEvents(): List<com.futebadosparcas.data.model.GameEvent> = map { it.toAndroidGameEvent() }

    // Conversor para LiveScore (domain -> data)
    private fun com.futebadosparcas.domain.model.LiveScore.toAndroidLiveGameScore(): com.futebadosparcas.data.model.LiveGameScore {
        return com.futebadosparcas.data.model.LiveGameScore(
            id = id,
            gameId = gameId,
            scores = scores,
            team1Id = team1Id,
            team1Score = team1Score,
            team2Id = team2Id,
            team2Score = team2Score,
            startedAt = startedAt?.let { java.util.Date(it) },
            finishedAt = finishedAt?.let { java.util.Date(it) },
            clockStatus = clockStatus,
            period = period,
            accumulatedSeconds = accumulatedSeconds,
            periodStartedAt = periodStartedAt?.let { java.util.Date(it) },
            stoppageMinutes = stoppageMinutes,
            roundNumber = roundNumber
        )
    }

    // Conversor para GameEvent (data -> domain)
    private fun com.futebadosparcas.data.model.GameEvent.toKmpGameEvent(): com.futebadosparcas.domain.model.GameEvent {
        return com.futebadosparcas.domain.model.GameEvent(
            id = id,
            gameId = gameId,
            eventType = eventType,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            assistedById = assistedById,
            assistedByName = assistedByName,
            minute = minute,
            createdBy = createdBy,
            createdAt = createdAt?.time,
            beneficiaryTeamId = beneficiaryTeamId,
            reactions = reactions
        )
    }

    private fun KmpGameFilterType.toAndroidFilterType(): GameFilterType = when (this) {
        KmpGameFilterType.ALL -> GameFilterType.ALL
        KmpGameFilterType.OPEN -> GameFilterType.OPEN
        KmpGameFilterType.MY_GAMES -> GameFilterType.MY_GAMES
        KmpGameFilterType.LIVE -> GameFilterType.LIVE
    }

    private fun GameFilterType.toKmpFilterType(): KmpGameFilterType = when (this) {
        GameFilterType.ALL -> KmpGameFilterType.ALL
        GameFilterType.OPEN -> KmpGameFilterType.OPEN
        GameFilterType.MY_GAMES -> KmpGameFilterType.MY_GAMES
        GameFilterType.LIVE -> KmpGameFilterType.LIVE
    }

    // ========== Query Methods - Delegação para GameQueryRepository ==========
    override suspend fun getUpcomingGames(): Result<List<Game>> =
        queryRepository.getUpcomingGames()

    override suspend fun getAllGames(): Result<List<Game>> =
        queryRepository.getAllGames()

    override suspend fun getAllGamesWithConfirmationCount(): Result<List<GameWithConfirmations>> =
        queryRepository.getAllGamesWithConfirmationCount().map { it.toAndroidGameWithConfirmations() }

    override fun getAllGamesWithConfirmationCountFlow(): Flow<Result<List<GameWithConfirmations>>> =
        queryRepository.getAllGamesWithConfirmationCountFlow().map { result ->
            result.map { it.toAndroidGameWithConfirmations() }
        }

    // ========== OPTIMIZED UI QUERIES (Fase 1) ==========

    override fun getLiveAndUpcomingGamesFlow(): Flow<Result<List<GameWithConfirmations>>> =
        queryRepository.getLiveAndUpcomingGamesFlow().map { result ->
            result.map { it.toAndroidGameWithConfirmations() }
        }

    override fun getHistoryGamesFlow(limit: Int): Flow<Result<List<GameWithConfirmations>>> =
        queryRepository.getHistoryGamesFlow(limit).map { result ->
            result.map { it.toAndroidGameWithConfirmations() }
        }

    override suspend fun getGamesByFilter(filterType: GameFilterType): Result<List<GameWithConfirmations>> =
        queryRepository.getGamesByFilter(filterType.toKmpFilterType()).map { it.toAndroidGameWithConfirmations() }

    override suspend fun getHistoryGamesPaginated(pageSize: Int, lastGameId: String?): Result<PaginatedGames> =
        queryRepository.getHistoryGamesPaginated(pageSize, lastGameId).map {
            toAndroidPaginatedGames(it.games, it.lastGameId, it.hasMore)
        }

    override suspend fun getGameDetails(gameId: String): Result<Game> =
        queryRepository.getGameDetails(gameId) // Já retorna domain.model.Game

    override fun getGameDetailsFlow(gameId: String): Flow<Result<Game>> =
        queryRepository.getGameDetailsFlow(gameId)

    override suspend fun getPublicGames(limit: Int): Result<List<Game>> =
        queryRepository.getPublicGames(limit)

    override fun getPublicGamesFlow(limit: Int): Flow<List<Game>> =
        queryRepository.getPublicGamesFlow(limit)

    override suspend fun getNearbyPublicGames(
        userLat: Double,
        userLng: Double,
        radiusKm: Double,
        limit: Int
    ): Result<List<Game>> =
        queryRepository.getNearbyPublicGames(userLat, userLng, radiusKm, limit)

    override suspend fun getOpenPublicGames(limit: Int): Result<List<Game>> =
        queryRepository.getOpenPublicGames(limit)

    override suspend fun checkTimeConflict(
        fieldId: String,
        date: String,
        startTime: String,
        endTime: String,
        excludeGameId: String?
    ): Result<List<TimeConflict>> =
        queryRepository.checkTimeConflict(fieldId, date, startTime, endTime, excludeGameId).map { it.toAndroidTimeConflicts() }

    override suspend fun getFieldBusySlots(
        fieldId: String,
        startDate: String,
        endDate: String,
        excludeGameId: String?
    ): Result<List<com.futebadosparcas.domain.model.FieldBusySlot>> =
        queryRepository.getFieldBusySlots(fieldId, startDate, endDate, excludeGameId)

    // ========== Confirmation Methods - Delegação para GameConfirmationRepository ==========
    override suspend fun getGameConfirmations(gameId: String): Result<List<com.futebadosparcas.domain.model.GameConfirmation>> =
        confirmationRepository.getGameConfirmations(gameId)

    override fun getGameConfirmationsFlow(gameId: String): Flow<Result<List<com.futebadosparcas.domain.model.GameConfirmation>>> =
        confirmationRepository.getGameConfirmationsFlow(gameId)

    override suspend fun confirmPresence(
        gameId: String,
        position: String,
        isCasual: Boolean
    ): Result<com.futebadosparcas.domain.model.GameConfirmation> =
        confirmationRepository.confirmPresence(gameId, position, isCasual)

    override suspend fun getGoalkeeperCount(gameId: String): Result<Int> =
        confirmationRepository.getGoalkeeperCount(gameId)

    override suspend fun cancelConfirmation(gameId: String): Result<Unit> =
        confirmationRepository.cancelConfirmation(gameId)

    override suspend fun removePlayerFromGame(gameId: String, userId: String): Result<Unit> =
        confirmationRepository.removePlayerFromGame(gameId, userId)

    override suspend fun confirmPlayerAsOwner(gameId: String, userId: String): Result<Unit> {
        return runCatching {
            Firebase.functions(FUNCTIONS_REGION)
                .getHttpsCallable("confirmPlayerAsManager")
                .call(
                    mapOf(
                        "gameId" to gameId,
                        "userId" to userId
                    )
                )
                .await()
            AppLogger.i(TAG) { "Jogador $userId confirmado pelo gestor no jogo $gameId" }
        }
    }

    override suspend fun updatePaymentStatus(gameId: String, userId: String, isPaid: Boolean): Result<Unit> =
        confirmationRepository.updatePaymentStatus(gameId, userId, isPaid)

    override suspend fun setManualPlayerPresence(
        gameId: String,
        userId: String,
        wasPresent: Boolean
    ): Result<Unit> = confirmationRepository.updatePlayerPresence(gameId, userId, wasPresent)

    override suspend fun summonPlayers(gameId: String, confirmations: List<com.futebadosparcas.domain.model.GameConfirmation>): Result<Unit> =
        confirmationRepository.summonPlayers(gameId, confirmations)

    override suspend fun acceptInvitation(gameId: String, position: String): Result<com.futebadosparcas.domain.model.GameConfirmation> =
        confirmationRepository.acceptInvitation(gameId, position)

    // ========== Events Methods - Delegação para GameEventsRepository ==========
    override fun getGameEventsFlow(gameId: String): Flow<Result<List<com.futebadosparcas.data.model.GameEvent>>> =
        eventsRepository.getGameEventsFlow(gameId).map { result ->
            result.map { it.toAndroidGameEvents() }
        }

    override fun getLiveScoreFlow(gameId: String): Flow<com.futebadosparcas.data.model.LiveGameScore?> =
        eventsRepository.getLiveScoreFlow(gameId).map { liveScore ->
            liveScore?.toAndroidLiveGameScore()
        }

    override suspend fun sendGameEvent(gameId: String, event: com.futebadosparcas.data.model.GameEvent): Result<Unit> =
        eventsRepository.sendGameEvent(gameId, event.toKmpGameEvent())

    override suspend fun deleteGameEvent(gameId: String, eventId: String): Result<Unit> =
        eventsRepository.deleteGameEvent(gameId, eventId)

    // ========== Team Methods - Delegação para GameTeamRepository ==========
    override suspend fun generateTeams(
        gameId: String,
        numberOfTeams: Int,
        balanceTeams: Boolean
    ): Result<List<Team>> = teamRepository.generateTeams(gameId, numberOfTeams, balanceTeams)

    override suspend fun getGameTeams(gameId: String): Result<List<Team>> =
        teamRepository.getGameTeams(gameId)

    override fun getGameTeamsFlow(gameId: String): Flow<Result<List<Team>>> =
        teamRepository.getGameTeamsFlow(gameId)

    override suspend fun clearGameTeams(gameId: String): Result<Unit> =
        teamRepository.clearGameTeams(gameId)

    override suspend fun updateTeams(teams: List<Team>): Result<Unit> =
        teamRepository.updateTeams(teams)

    // ========== Game Management Methods - Mantidos aqui (CRUD e Status) ==========
    override suspend fun createGame(game: Game): Result<Game> {
        return try {
            val uid = auth.currentUser?.uid
                ?: return Result.failure(Exception("Usuario nao autenticado"))

            val docRef = gamesCollection.document()

            val finalGame = game.copy(id = docRef.id, ownerId = uid)
            val writeData = gameToClientWriteMap(finalGame)

            try {
                docRef.set(writeData).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    // Força refresh único do ID token para sincronizar claims recém-atualizadas (profileComplete/verified).
                    runCatching { auth.currentUser?.getIdToken(true)?.await() }
                    docRef.set(writeData).await()
                } else {
                    throw e
                }
            }
            Result.success(finalGame)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateGameStatus(gameId: String, status: String): Result<Unit> {
        return try {
            if (status == GameStatus.LIVE.name) {
                Firebase.functions(FUNCTIONS_REGION)
                    .getHttpsCallable("startGameLifecycle")
                    .call(mapOf("gameId" to gameId))
                    .await()
                AppLogger.d(TAG) { "Jogo $gameId iniciado via Cloud Function." }
                return Result.success(Unit)
            }

            if (status == GameStatus.FINISHED.name) {
                Firebase.functions(FUNCTIONS_REGION)
                    .getHttpsCallable("finishGameLifecycle")
                    .call(mapOf("gameId" to gameId))
                    .await()
                AppLogger.i(TAG) { "Jogo $gameId finalizado via Cloud Function." }
                return Result.success(Unit)
            }

            gamesCollection.document(gameId).update("status", status).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateGameConfirmationStatus(gameId: String, isOpen: Boolean): Result<Unit> {
        return try {
            val status = if (isOpen) "SCHEDULED" else "CONFIRMED"
            gamesCollection.document(gameId).update("status", status).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateGame(game: Game): Result<Unit> {
        return try {
            val writeData = gameToClientWriteMap(game, includeTimestamps = false)
            writeData["updated_at"] = com.google.firebase.firestore.FieldValue.serverTimestamp()

            gamesCollection.document(game.id).set(writeData, com.google.firebase.firestore.SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun rescheduleGame(
        gameId: String,
        date: String,
        time: String,
        endTime: String?,
        durationMinutes: Int?
    ): Result<Unit> {
        return runCatching {
            val payload = buildMap<String, Any?> {
                put("gameId", gameId.trim())
                put("date", date.trim())
                put("time", time.trim())
                put("endTime", endTime?.trim()?.takeIf { it.isNotEmpty() })
                durationMinutes?.let { put("durationMinutes", it) }
            }
            Firebase.functions(FUNCTIONS_REGION)
                .getHttpsCallable("rescheduleGame")
                .call(payload)
                .await()
            AppLogger.i(TAG) { "Jogo $gameId reagendado via Cloud Function para $date $time." }
        }
    }

    override suspend fun deleteGame(gameId: String): Result<Unit> {
        return try {
            // BUG #5 FIX: Deleção em cascata de todos os dados relacionados
            val confirmationsCollection = firestore.collection("confirmations")
            val teamsCollection = firestore.collection("teams")
            val mvpVotesCollection = firestore.collection("mvp_votes")
            val liveScoresCollection = firestore.collection("live_scores")

            // 1. Buscar todos os documentos relacionados em paralelo
            val (confirmations, teams, mvpVotes, gameEvents) = coroutineScope {
                val confirmationsDeferred = async {
                    confirmationsCollection
                        .whereEqualTo("game_id", gameId)
                        .get().await()
                }
                val teamsDeferred = async {
                    teamsCollection
                        .whereEqualTo("game_id", gameId)
                        .get().await()
                }
                val mvpVotesDeferred = async {
                    mvpVotesCollection
                        .whereEqualTo("game_id", gameId)
                        .get().await()
                }
                val gameEventsDeferred = async {
                    gamesCollection.document(gameId)
                        .collection("game_events")
                        .get().await()
                }
                listOf(
                    confirmationsDeferred.await(),
                    teamsDeferred.await(),
                    mvpVotesDeferred.await(),
                    gameEventsDeferred.await()
                )
            }

            // 2. Deletar em batch (limite de 500 operações por batch)
            val batch = firestore.batch()
            var operationCount = 0
            val maxBatchSize = 450 // Margem de segurança

            // Deletar confirmações
            confirmations.documents.forEach { doc ->
                batch.delete(doc.reference)
                operationCount++
            }

            // Deletar times
            teams.documents.forEach { doc ->
                batch.delete(doc.reference)
                operationCount++
            }

            // Deletar votos MVP
            mvpVotes.documents.forEach { doc ->
                batch.delete(doc.reference)
                operationCount++
            }

            // Deletar eventos do jogo (subcollection)
            gameEvents.documents.forEach { doc ->
                batch.delete(doc.reference)
                operationCount++
            }

            // Deletar live_score se existir
            val liveScoreDoc = liveScoresCollection.document(gameId)
            batch.delete(liveScoreDoc)
            operationCount++

            // Deletar o jogo principal
            batch.delete(gamesCollection.document(gameId))

            // Commit do batch
            batch.commit().await()

            // Sync with local DB
            gameDao.deleteGame(gameId)

            AppLogger.i(TAG) { "Jogo $gameId deletado com sucesso. Removidos: $operationCount documentos relacionados." }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao deletar jogo $gameId em cascata", e)
            Result.failure(e)
        }
    }

    override suspend fun clearAll(): Result<Unit> {
        return try {
            // Limpa o banco de dados local
            gameDao.clearAll()

            // Limpa as coleções do Firestore em paralelo
            val confirmationsCollection = firestore.collection("confirmations")
            val teamsCollection = firestore.collection("teams")
            val (gamesSnapshot, confirmationsSnapshot, teamsSnapshot) = coroutineScope {
                val gamesDeferred = async { gamesCollection.limit(500).get().await() }
                val confirmationsDeferred = async { confirmationsCollection.limit(500).get().await() }
                val teamsDeferred = async { teamsCollection.limit(500).get().await() }
                Triple(
                    gamesDeferred.await(),
                    confirmationsDeferred.await(),
                    teamsDeferred.await()
                )
            }

            firestore.runBatch {
                gamesSnapshot.documents.forEach { doc -> it.delete(doc.reference) }
                confirmationsSnapshot.documents.forEach { doc -> it.delete(doc.reference) }
                teamsSnapshot.documents.forEach { doc -> it.delete(doc.reference) }
            }.await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // === SOFT DELETE (P2 #40) ===

    override suspend fun softDeleteGame(gameId: String): Result<Unit> {
        return try {
            val uid = auth.currentUser?.uid
                ?: return Result.failure(Exception("Usuario nao autenticado"))

            val updates = mapOf(
                "deleted_at" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                "deleted_by" to uid,
                "updated_at" to com.google.firebase.firestore.FieldValue.serverTimestamp()
            )

            gamesCollection.document(gameId).update(updates).await()

            AppLogger.i(TAG) { "Jogo $gameId soft-deletado por $uid" }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao soft-deletar jogo $gameId", e)
            Result.failure(e)
        }
    }

    override suspend fun restoreGame(gameId: String): Result<Unit> {
        return try {
            val updates = mapOf(
                "deleted_at" to com.google.firebase.firestore.FieldValue.delete(),
                "deleted_by" to com.google.firebase.firestore.FieldValue.delete(),
                "updated_at" to com.google.firebase.firestore.FieldValue.serverTimestamp()
            )

            gamesCollection.document(gameId).update(updates).await()

            AppLogger.i(TAG) { "Jogo $gameId restaurado com sucesso" }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao restaurar jogo $gameId", e)
            Result.failure(e)
        }
    }

    override suspend fun updatePartialPayment(
        gameId: String,
        userId: String,
        amount: Double
    ): Result<Unit> {
        return try {
            val confirmationsCollection = firestore.collection("confirmations")
            val query = confirmationsCollection
                .whereEqualTo("game_id", gameId)
                .whereEqualTo("user_id", userId)
                .limit(1)
                .get()
                .await()

            if (query.documents.isNotEmpty()) {
                val doc = query.documents.first()
                val updates = mapOf(
                    "partial_payment" to amount,
                    "payment_status" to if (amount > 0) "PARTIAL" else "PENDING"
                )
                doc.reference.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao atualizar pagamento parcial", e)
            Result.failure(e)
        }
    }
}

/**
 * Converte modelo KMP para Android.
 */
private fun KmpGameConfirmation.toAndroidModel(): AndroidGameConfirmation {
    return AndroidGameConfirmation(
        id = id,
        gameId = gameId,
        userId = userId,
        userName = userName,
        userPhoto = userPhoto,
        position = position,
        status = status,
        paymentStatus = paymentStatus,
        isCasualPlayer = isCasualPlayer,
        goals = goals,
        yellowCards = yellowCards,
        redCards = redCards,
        assists = assists,
        saves = saves,
        confirmedAt = confirmedAt?.let { java.util.Date(it) },
        nickname = nickname,
        xpEarned = xpEarned,
        isMvp = isMvp,
        isBestGk = isBestGk,
        isWorstPlayer = isWorstPlayer
    )
}

/**
 * Converte modelo Android para KMP.
 */
private fun AndroidGameConfirmation.toKmpModel(): KmpGameConfirmation {
    return KmpGameConfirmation(
        id = id,
        gameId = gameId,
        userId = userId,
        userName = userName,
        userPhoto = userPhoto,
        position = position,
        status = status,
        paymentStatus = paymentStatus,
        isCasualPlayer = isCasualPlayer,
        goals = goals,
        yellowCards = yellowCards,
        redCards = redCards,
        assists = assists,
        saves = saves,
        confirmedAt = confirmedAt?.time,
        nickname = nickname,
        xpEarned = xpEarned,
        isMvp = isMvp,
        isBestGk = isBestGk,
        isWorstPlayer = isWorstPlayer
    )
}
