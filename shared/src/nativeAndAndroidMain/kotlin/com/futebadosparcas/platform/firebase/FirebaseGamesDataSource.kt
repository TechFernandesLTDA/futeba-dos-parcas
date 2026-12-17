package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.firestore.GameDateTimeParser
import com.futebadosparcas.domain.firestore.GameWritePayloadBuilder
import com.futebadosparcas.domain.model.*
import com.futebadosparcas.domain.util.chunkDistinctIds
import com.futebadosparcas.domain.util.suspendRunCatching
import com.futebadosparcas.platform.UuidGenerator
import com.futebadosparcas.platform.logging.PlatformLogger
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.FieldPath
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.functions.FirebaseFunctionsException
import dev.gitlive.firebase.functions.functions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal class FirebaseGamesDataSource(
    private val firestore: FirebaseFirestore = Firebase.firestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    companion object {
        private const val TAG = "FirebaseGamesDS"
        /** Statuses rastreados na fila de recompensas (paridade web TRACKED_REWARD_STATUSES). */
        internal val REWARD_REVIEW_TRACKED_STATUSES =
            listOf("HELD_FOR_REVIEW", "ELIGIBLE", "REJECTED_BY_ADMIN")
        internal const val REWARD_REVIEW_QUERY_LIMIT = 100
        internal const val LIVE_GAME_EVENTS_QUERY_LIMIT = 500

        /**
         * Ordena eventos ao vivo pelos mais recentes primeiro (`created_at DESC`)
         * com desempate determinístico por `minute DESC`.
         */
        internal val LIVE_EVENT_COMPARATOR: Comparator<GameEvent> =
            compareByDescending<GameEvent> { it.createdAt ?: Long.MIN_VALUE }
                .thenByDescending { it.minute }
    }

    @Serializable
    private data class ControlLiveGameClockResponseDto(
        val clockStatus: String? = null,
        @SerialName("clock_status") val clockStatusSnake: String? = null,
        val period: String? = null,
        val accumulatedSeconds: Long? = null,
        @SerialName("accumulated_seconds") val accumulatedSecondsSnake: Long? = null,
        val stoppageMinutes: Int? = null,
        @SerialName("stoppage_minutes") val stoppageMinutesSnake: Int? = null,
        val roundNumber: Int? = null,
        @SerialName("round_number") val roundNumberSnake: Int? = null,
        val serverNowMs: Long? = null,
        @SerialName("server_now_ms") val serverNowMsSnake: Long? = null
    )

    // ========== GAMES ========== (#4596: sem getUpcomingGames/Flow — removidos)

    suspend fun getGameById(gameId: String): Result<Game> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .get()

        doc.toGameOrNull()
            ?: throw Exception("Jogo não encontrado")
    }

    fun getGameByIdFlow(gameId: String): Flow<Result<Game>> {
        return firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .snapshots()
            .map { snapshot ->
                val game = snapshot.toGameOrNull()
                if (game != null) Result.success(game)
                else Result.failure(Exception("Jogo não encontrado"))
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun getConfirmedGamesForUser(userId: String): Result<List<Game>> = suspendRunCatching {
        // 1. Buscar confirmações do usuário
        val confirmations = firestore.collection(COLLECTION_CONFIRMATIONS)
            .where { "user_id" equalTo userId }
            .where { "status" equalTo "CONFIRMED" }
            .get()
            .documents.mapNotNull { it.toGameConfirmationOrNull() }

        // 2. Extrair IDs únicos de jogos
        val gameIds = confirmations.map { it.gameId }.distinct()
        if (gameIds.isEmpty()) {
            return@suspendRunCatching emptyList()
        }

        // 3. Buscar jogos em chunks (whereIn limit = 10), com fallback individual por documento.
        val games = fetchConfirmedGamesByChunks(gameIds).getOrThrow()
            .filterNot { it.isSoftDeleted }

        // 4. Ordenar por data do jogo
        games.sortedBy { "${it.date} ${it.time}" }
    }

    private suspend fun fetchConfirmedGamesByChunks(gameIds: List<String>): Result<List<Game>> {
        val chunks = chunkDistinctIds(gameIds)
        if (chunks.isEmpty()) return Result.success(emptyList())

        val gamesById = LinkedHashMap<String, Game>()
        var lastError: Exception? = null
        var anyReadSucceeded = false

        val chunkResults = coroutineScope {
            chunks.map { chunk ->
                async {
                    chunk to suspendRunCatching {
                        firestore.collection(COLLECTION_GAMES)
                            .where { FieldPath.documentId inArray chunk }
                            .get()
                            .documents.mapNotNull { it.toGameOrNull() }
                    }
                }
            }.awaitAll()
        }

        val failedChunks = mutableListOf<List<String>>()
        for ((chunk, chunkResult) in chunkResults) {
            if (chunkResult.isSuccess) {
                chunkResult.getOrThrow().forEach { gamesById[it.id] = it }
                anyReadSucceeded = true
            } else {
                lastError = chunkResult.exceptionOrNull() as? Exception
                failedChunks.add(chunk)
            }
        }

        if (failedChunks.isNotEmpty()) {
            val fallbackResults = coroutineScope {
                failedChunks.flatten().distinct().map { id ->
                    async {
                        suspendRunCatching {
                            val doc = firestore.collection(COLLECTION_GAMES).document(id).get()
                            if (doc.exists) doc.toGameOrNull() else null
                        }
                    }
                }.awaitAll()
            }
            fallbackResults.forEach { docResult ->
                if (docResult.isSuccess) {
                    docResult.getOrNull()?.let { gamesById[it.id] = it }
                    anyReadSucceeded = true
                }
                // Falhas individuais (ex.: permission-denied em GROUP_ONLY) descartam apenas este jogo.
            }
        }

        return if (anyReadSucceeded) {
            Result.success(gamesById.values.toList())
        } else {
            Result.failure(lastError ?: IllegalStateException("Falha ao ler jogos confirmados"))
        }
    }

    suspend fun getGamesByGroup(groupId: String, limit: Int): Result<List<Game>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GAMES)
            .where { "group_id" equalTo groupId }
            .orderBy("dateTime", Direction.DESCENDING)
            .limit(limit)
            .get()

        snapshot.documents.mapNotNull { it.toGameOrNull() }.filterNot { it.isSoftDeleted }
    }

    suspend fun getPublicGames(limit: Int): Result<List<Game>> = suspendRunCatching {
        val nowMillis = Clock.System.now().toEpochMilliseconds()
        val nowTs = Timestamp(nowMillis / 1000, ((nowMillis % 1000) * 1_000_000).toInt())
        val snapshot = firestore.collection(COLLECTION_GAMES)
            .where { "visibility" inArray listOf("PUBLIC_OPEN", "PUBLIC_CLOSED") }
            .where { "dateTime" greaterThanOrEqualTo nowTs }
            .orderBy("dateTime", Direction.ASCENDING)
            .limit(limit)
            .get()

        snapshot.documents.mapNotNull { it.toGameOrNull() }.filterNot { it.isSoftDeleted }
    }

    suspend fun createGame(game: Game): Result<Game> = suspendRunCatching {
        val normalizedDate = GameDateTimeParser.normalizeDate(game.date)
            ?: throw IllegalArgumentException("Data do jogo inválida: ${game.date}")
        val normalizedTime = GameDateTimeParser.normalizeTime(game.time)
            ?: throw IllegalArgumentException("Horário do jogo inválido: ${game.time}")
        val epochSeconds = GameDateTimeParser.parseEpochSeconds(normalizedDate, normalizedTime)
            ?: throw IllegalArgumentException("Data/horário do jogo inválidos")

        val docRef = firestore.collection(COLLECTION_GAMES).document
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: game.ownerId
        val gameWithId = game.copy(
            id = docRef.id,
            ownerId = uid,
            date = normalizedDate,
            time = normalizedTime
        )

        // Grava em snake_case contendo somente campos permitidos ao cliente pelas firestore.rules
        // (sem xp_* / validation_*, com dateTime Timestamp ja no create).
        val dateTimeTs = Timestamp(epochSeconds, 0)

        val writeData = GameWritePayloadBuilder.buildClientWriteMap(
            game = gameWithId,
            includeCreateOnlyFields = true,
            dateTimeValue = dateTimeTs,
            createdAtValue = FieldValue.serverTimestamp,
            updatedAtValue = FieldValue.serverTimestamp
        )

        docRef.set(writeData)
        gameWithId
    }

    suspend fun updateGame(gameId: String, updates: Map<String, Any>): Result<Unit> = suspendRunCatching {
        val sanitizedUpdates = GameWritePayloadBuilder.sanitizeClientUpdateMap(updates)
        if (sanitizedUpdates.isEmpty()) return@suspendRunCatching
        firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .updateLoose(sanitizedUpdates)
    }

    suspend fun deleteGame(gameId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .delete()
    }

    /**
     * Reagenda data/horário de uma partida pela callable autoritativa `rescheduleGame`.
     */
    suspend fun rescheduleGame(
        gameId: String,
        date: String,
        time: String,
        endTime: String? = null,
        durationMinutes: Int? = null
    ): Result<Unit> {
        return try {
            require(gameId.isNotBlank()) { "gameId não pode ser vazio" }
            val normalizedDate = GameDateTimeParser.normalizeDate(date)
                ?: throw IllegalArgumentException("Data do jogo inválida: $date")
            val normalizedTime = GameDateTimeParser.normalizeTime(time)
                ?: throw IllegalArgumentException("Horário do jogo inválido: $time")
            val normalizedEndTime = endTime?.trim()?.takeIf { it.isNotEmpty() }?.let { rawEnd ->
                GameDateTimeParser.normalizeTime(rawEnd)
                    ?: throw IllegalArgumentException("Horário de término inválido: $rawEnd")
            }
            val payload = buildMap<String, Any> {
                put("gameId", gameId.trim())
                put("date", normalizedDate)
                put("time", normalizedTime)
                normalizedEndTime?.let { put("endTime", it) }
                durationMinutes?.let { put("durationMinutes", it) }
            }
            Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("rescheduleGame")
                .invoke(payload)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ========== ADMIN: FILA DE REVISÃO DE RECOMPENSAS XP (spec FEAT_2026-11-26) ==========

    /**
     * Fila de revisão de recompensas XP (paridade total com
     * `web/src/pages/admin/GameReviewQueueScreen.tsx`):
     *
     * 1. Query 1 — `xp_reward_status in [HELD_FOR_REVIEW, ELIGIBLE, REJECTED_BY_ADMIN]`
     *    (mesmo IN index usado pela web), limit 100.
     * 2. Query 2 — `auto_close_review_required == true`, limit 100.
     *
     * Merge por id (documento da query de auto-close prevalece, como na web),
     * apenas FINISHED/CANCELLED, ordenado por `xp_reward_held_at` →
     * `validation_updated_at` → `date`+`time` (desc).
     */
    suspend fun getGamesInRewardReview(): Result<List<Game>> = suspendRunCatching {
        val (rewardDocs, autoCloseDocs) = coroutineScope {
            val rewardDeferred = async {
                firestore.collection(COLLECTION_GAMES)
                    .where { "xp_reward_status" inArray REWARD_REVIEW_TRACKED_STATUSES }
                    .limit(REWARD_REVIEW_QUERY_LIMIT)
                    .get()
            }
            val autoCloseDeferred = async {
                firestore.collection(COLLECTION_GAMES)
                    .where { "auto_close_review_required" equalTo true }
                    .limit(REWARD_REVIEW_QUERY_LIMIT)
                    .get()
            }
            rewardDeferred.await() to autoCloseDeferred.await()
        }

        // LinkedHashMap preserva a ordem estável do merge antes da ordenação final.
        val merged = LinkedHashMap<String, Game>()
        // Auto-close por último: em id duplicado o doc da query 2 prevalece (web parity).
        (rewardDocs.documents + autoCloseDocs.documents).forEach { doc ->
            val game = doc.toGameOrNull() ?: return@forEach
            if (!game.isFinished() && !game.isCancelled()) return@forEach
            merged[game.id] = game
        }

        merged.values.sortedByDescending { it.rewardReviewSortKey() }
    }

    /**
     * IDs (FINISHED/CANCELLED) dos jogos com `auto_close_review_required == true`.
     * Complementa [getGamesInRewardReview] — o modelo `Game` não expõe a flag,
     * e o chamador precisa dela para o filtro e o contador de auto-close.
     */
    suspend fun getAutoCloseReviewGameIds(): Result<Set<String>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GAMES)
            .where { "auto_close_review_required" equalTo true }
            .limit(REWARD_REVIEW_QUERY_LIMIT)
            .get()
        snapshot.documents.mapNotNull { doc ->
            val game = doc.toGameOrNull() ?: return@mapNotNull null
            if (game.isFinished() || game.isCancelled()) game.id else null
        }.toSet()
    }

    /**
     * Callable `reviewHeldGameRewards` (region southamerica-east1).
     * Payload `{gameId, action, reason}`; APPROVE paga o XP imediatamente,
     * REJECT é terminal. Erros viram [CallableException] com o código do
     * protocolo (`permission-denied`, `resource-exhausted`, `invalid-argument`,
     * `not-found`, `failed-precondition`) e `details.reason` tolerante.
     */
    suspend fun reviewHeldGameRewards(gameId: String, action: String, reason: String): Result<Unit> {
        return try {
            Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("reviewHeldGameRewards")
                .invoke(
                    mapOf(
                        "gameId" to gameId,
                        "action" to action,
                        "reason" to reason
                    )
                )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            // "PERMISSION_DENIED" -> "permission-denied": mesmo formato do código
            // no protocolo das callables (padrão deleteAccount/exportMyData).
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Chave de ordenação da fila: held_at → validation_updated_at → data/hora do jogo. */
    private fun Game.rewardReviewSortKey(): Long {
        xpRewardHeldAt?.let { return it }
        validationUpdatedAt?.let { return it }
        // Fallback: data/hora combinadas ("2026-11-26T14:30"), como no createGame.
        val epochSeconds = runCatching {
            LocalDateTime.parse("${date}T$time")
                .toInstant(TimeZone.currentSystemDefault())
                .epochSeconds
        }.getOrNull()
        return (epochSeconds ?: createdAt ?: 0L)
    }

    // ========== CONFIRMATIONS ==========

    suspend fun getGameConfirmations(gameId: String): Result<List<GameConfirmation>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_CONFIRMATIONS)
            .where { "game_id" equalTo gameId }
            .get()

        snapshot.documents.mapNotNull { it.toGameConfirmationOrNull() }
    }

    fun getGameConfirmationsFlow(gameId: String): Flow<Result<List<GameConfirmation>>> {
        return firestore.collection(COLLECTION_CONFIRMATIONS)
            .where { "game_id" equalTo gameId }
            .snapshots()
            .map { snapshot -> Result.success(snapshot.documents.mapNotNull { it.toGameConfirmationOrNull() }) }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun confirmPresence(
        gameId: String,
        userId: String,
        userName: String,
        userPhoto: String?,
        position: String,
        isCasualPlayer: Boolean
    ): Result<GameConfirmation> = suspendRunCatching {
        val docId = "${gameId}_${userId}"
        val docRef = firestore.collection(COLLECTION_CONFIRMATIONS).document(docId)
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("confirmGamePresence")
            .invoke(
                mapOf(
                    "gameId" to gameId,
                    "position" to if (position == "GOALKEEPER") "GOALKEEPER" else "FIELD",
                    "isCasualPlayer" to isCasualPlayer
                )
            )

        docRef.get().toGameConfirmationOrNull()
            ?: throw Exception("Confirmação não encontrada após callable: $docId")
    }

    suspend fun cancelConfirmation(gameId: String, userId: String): Result<Unit> = suspendRunCatching {
        // FIX #4144: marcar CANCELLED em vez de deletar. O trigger
        // onGameVacancy depende de before=CONFIRMED -> after=CANCELLED
        // (UPDATE); delete deixava a vaga sem promover a waitlist.
        // Espelha app FirebaseDataSourceImpl.kt e web useGames.ts.
        val cancelUpdates = mapOf(
            "status" to "CANCELLED",
            "updated_at" to FieldValue.serverTimestamp,
        )
        val docRef =
            firestore.collection(COLLECTION_CONFIRMATIONS)
                .document("${gameId}_${userId}")
        val doc = docRef.get()
        if (doc.exists) {
            docRef.update(cancelUpdates)
        } else {
            // Fallback: buscar por query
            val query = firestore.collection(COLLECTION_CONFIRMATIONS)
                .where { "game_id" equalTo gameId }
                .where { "user_id" equalTo userId }
                .get()
            firestore.commitInBatches(query.documents) { d -> update(d.reference, cancelUpdates) }
        }
    }

    suspend fun updatePaymentStatus(gameId: String, userId: String, isPaid: Boolean): Result<Unit> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_CONFIRMATIONS)
            .where { "game_id" equalTo gameId }
            .where { "user_id" equalTo userId }
            .get()

        if (snapshot.documents.isEmpty()) {
            throw NoSuchElementException("Confirmação não encontrada")
        }

        val status = if (isPaid) "PAID" else "PENDING"
        val updates = mapOf(
            "payment_status" to status,
            "updated_at" to FieldValue.serverTimestamp
        )
        firestore.commitInBatches(snapshot.documents) { doc -> update(doc.reference, updates) }
    }

    /**
     * Marca/desmarca presença manual de um jogador pela callable autoritativa
     * `setManualPlayerPresence` (substitui escrita direta em `confirmations.was_present`,
     * bloqueada pelas `firestore.rules`).
     */
    suspend fun updatePlayerPresence(
        gameId: String,
        userId: String,
        present: Boolean
    ): Result<Unit> = setManualPlayerPresence(
        gameId = gameId,
        userId = userId,
        wasPresent = present
    )

    suspend fun setManualPlayerPresence(
        gameId: String,
        userId: String,
        wasPresent: Boolean
    ): Result<Unit> {
        return try {
            require(gameId.isNotBlank() && userId.isNotBlank()) {
                "gameId e userId são obrigatórios"
            }
            Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("setManualPlayerPresence")
                .invoke(
                    mapOf(
                        "gameId" to gameId.trim(),
                        "userId" to userId.trim(),
                        "wasPresent" to wasPresent
                    )
                )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun removePlayerFromGame(gameId: String, userId: String): Result<Unit> = suspendRunCatching {
        // FIX #4144: CANCELLED em vez de delete (mesmo motivo do
        // cancelConfirmation — trigger onGameVacancy depende de UPDATE).
        val cancelUpdates = mapOf(
            "status" to "CANCELLED",
            "updated_at" to FieldValue.serverTimestamp,
        )
        val docRef =
            firestore.collection(COLLECTION_CONFIRMATIONS)
                .document("${gameId}_${userId}")
        val doc = docRef.get()
        if (doc.exists) {
            docRef.update(cancelUpdates)
        } else {
            // Fallback: buscar por query
            val snapshot = firestore.collection(COLLECTION_CONFIRMATIONS)
                .where { "game_id" equalTo gameId }
                .where { "user_id" equalTo userId }
                .get()
            firestore.commitInBatches(snapshot.documents) { d -> update(d.reference, cancelUpdates) }
        }
    }

    suspend fun summonPlayers(
        gameId: String,
        confirmations: List<GameConfirmation>
    ): Result<Unit> = suspendRunCatching {
        firestore.commitInBatches(confirmations) { confirmation ->
            val docRef = firestore.collection(COLLECTION_CONFIRMATIONS)
                .document("${gameId}_${confirmation.userId}")
            // FIX #2296: removidas as chaves camelCase duplicadas. O
            // parsing usa @SerialName(snake_case), então as duplicatas
            // eram redundantes e inflavam o payload de escrita.
            val confirmationData = mapOf(
                "id" to docRef.id,
                "game_id" to gameId,
                "user_id" to confirmation.userId,
                "user_name" to confirmation.userName,
                "user_photo" to confirmation.userPhoto,
                "position" to confirmation.position,
                "status" to "PENDING",
                "is_casual_player" to confirmation.isCasualPlayer,
                "created_at" to FieldValue.serverTimestamp,
                "updated_at" to FieldValue.serverTimestamp
            )
            set(docRef, confirmationData)
        }
    }

    suspend fun acceptInvitation(
        gameId: String,
        userId: String,
        position: String
    ): Result<GameConfirmation> = suspendRunCatching {
        // O convite precisa existir, mas a promoção para CONFIRMED é
        // exclusivamente server-authoritative. A callable revalida vagas e
        // goleiros na mesma transação e é idempotente para retries.
        val docRef = firestore.collection(COLLECTION_CONFIRMATIONS).document("${gameId}_${userId}")
        val doc = docRef.get()
        val invitation = if (doc.exists) {
            doc
        } else {
            val snapshot = firestore.collection(COLLECTION_CONFIRMATIONS)
                .where { "game_id" equalTo gameId }
                .where { "user_id" equalTo userId }
                .get()
            if (snapshot.documents.isEmpty()) {
                throw Exception("Convite não encontrado")
            }
            snapshot.documents[0]
        }

        confirmPresence(
            gameId = gameId,
            userId = userId,
            userName = invitation.tryGet<String>("user_name")
                ?: invitation.tryGet<String>("userName") ?: "",
            userPhoto = invitation.tryGet<String>("user_photo")
                ?: invitation.tryGet<String>("userPhoto"),
            position = position,
            isCasualPlayer = invitation.tryGet<Boolean>("is_casual_player")
                ?: invitation.tryGet<Boolean>("isCasualPlayer") ?: false
        ).getOrThrow()
    }

    suspend fun updateConfirmationStatus(
        gameId: String,
        userId: String,
        status: String
    ): Result<Unit> = suspendRunCatching {
        // Tentar pelo ID determinístico primeiro
        val docRef = firestore.collection(COLLECTION_CONFIRMATIONS).document("${gameId}_${userId}")
        val doc = docRef.get()
        if (doc.exists) {
            docRef.update(mapOf("status" to status))
        } else {
            // Fallback: buscar por query
            val snapshot = firestore.collection(COLLECTION_CONFIRMATIONS)
                .where { "game_id" equalTo gameId }
                .where { "user_id" equalTo userId }
                .get()

            if (snapshot.documents.isEmpty()) {
                throw Exception("Confirmação não encontrada")
            }

            firestore.commitInBatches(snapshot.documents) { d -> update(d.reference, mapOf("status" to status)) }
        }
    }

    // ========== WAITLIST ==========

    fun getGameWaitlistFlow(gameId: String): Flow<Result<List<GameWaitlist>>> {
        return firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .collection("waitlist")
            .snapshots()
            .map { snapshot ->
                val entries = snapshot.documents.mapNotNull { doc ->
                    val status = doc.tryGet<String>("status") ?: WaitlistStatus.WAITING.name
                    if (status != WaitlistStatus.WAITING.name && status != WaitlistStatus.NOTIFIED.name) {
                        return@mapNotNull null
                    }
                    GameWaitlist(
                        id = doc.id,
                        gameId = doc.tryGet<String>("game_id") ?: gameId,
                        userId = doc.tryGet<String>("user_id") ?: doc.id,
                        userName = doc.tryGet<String>("user_name") ?: "",
                        userPhoto = doc.tryGet<String>("user_photo"),
                        position = doc.tryGet<String>("position") ?: "FIELD",
                        queuePosition = doc.safeInt("queue_position") ?: 0,
                        status = status,
                        addedAt = doc.safeLong("added_at"),
                        notifiedAt = doc.safeLong("notified_at"),
                        responseDeadline = doc.safeLong("response_deadline")
                    )
                }.sortedBy { it.queuePosition }
                Result.success(entries)
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun joinWaitlist(gameId: String, position: String): Result<GameWaitlist> = suspendRunCatching {
        val uid = auth.currentUser?.uid
            ?: throw Exception("Usuário não autenticado")
        val normalizedPos = if (position == "GOALKEEPER") "GOALKEEPER" else "FIELD"
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("joinGameWaitlist")
            .invoke(
                mapOf(
                    "gameId" to gameId,
                    "position" to normalizedPos
                )
            )
        val doc = firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .collection("waitlist")
            .document(uid)
            .get()
        if (doc.exists) {
            GameWaitlist(
                id = doc.id,
                gameId = doc.tryGet<String>("game_id") ?: gameId,
                userId = doc.tryGet<String>("user_id") ?: uid,
                userName = doc.tryGet<String>("user_name") ?: (auth.currentUser?.displayName ?: ""),
                userPhoto = doc.tryGet<String>("user_photo"),
                position = doc.tryGet<String>("position") ?: normalizedPos,
                queuePosition = doc.safeInt("queue_position") ?: 1,
                status = doc.tryGet<String>("status") ?: WaitlistStatus.WAITING.name
            )
        } else {
            GameWaitlist(
                id = uid,
                gameId = gameId,
                userId = uid,
                userName = auth.currentUser?.displayName ?: "",
                position = normalizedPos,
                queuePosition = 1,
                status = WaitlistStatus.WAITING.name
            )
        }
    }

    suspend fun leaveWaitlist(gameId: String, userId: String): Result<Unit> = suspendRunCatching {
        val waitlistCol = firestore.collection(COLLECTION_GAMES)
            .document(gameId)
            .collection("waitlist")
        val docRef = waitlistCol.document(userId)
        val doc = docRef.get()
        if (doc.exists) {
            docRef.delete()
        } else {
            val query = waitlistCol.where { "user_id" equalTo userId }.get()
            firestore.commitInBatches(query.documents) { doc -> delete(doc.reference) }
        }
    }


    // ========== TEAMS ==========

    suspend fun getGameTeams(gameId: String): Result<List<Team>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_TEAMS)
            .where { "game_id" equalTo gameId }
            .get()

        snapshot.documents.mapNotNull { it.toTeamOrNull() }
    }

    fun getGameTeamsFlow(gameId: String): Flow<Result<List<Team>>> {
        return firestore.collection(COLLECTION_TEAMS)
            .where { "game_id" equalTo gameId }
            .snapshots()
            .map { snapshot -> Result.success(snapshot.documents.mapNotNull { it.toTeamOrNull() }) }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun saveTeams(gameId: String, teams: List<Team>): Result<Unit> = suspendRunCatching {
        val teamsCollection = firestore.collection(COLLECTION_TEAMS)
        val existingDocs = teamsCollection
            .where { "game_id" equalTo gameId }
            .get()
            .documents
        val existingById = existingDocs.associateBy { it.id }

        val operations = mutableListOf<(dev.gitlive.firebase.firestore.WriteBatch) -> Unit>()
        val retainedIds = mutableSetOf<String>()

        teams.forEach { team ->
            val teamId = team.id.takeIf { it.isNotBlank() }
            if (teamId != null && existingById.containsKey(teamId)) {
                retainedIds.add(teamId)
                val docRef = existingById.getValue(teamId).reference
                val updateData = mapOf(
                    "name" to team.name,
                    "color" to team.color,
                    "player_ids" to team.playerIds,
                    "updated_at" to FieldValue.serverTimestamp
                )
                operations.add { batch -> batch.update(docRef, updateData) }
            } else {
                val docRef = if (teamId != null) teamsCollection.document(teamId) else teamsCollection.document
                retainedIds.add(docRef.id)
                // Regras de `teams` exigem score == 0 ou ausente na criação pelo cliente.
                val createData = mapOf(
                    "id" to docRef.id,
                    "game_id" to gameId,
                    "name" to team.name,
                    "color" to team.color,
                    "player_ids" to team.playerIds,
                    "score" to 0,
                    "created_at" to FieldValue.serverTimestamp,
                    "updated_at" to FieldValue.serverTimestamp
                )
                operations.add { batch -> batch.set(docRef, createData) }
            }
        }

        existingDocs.forEach { doc ->
            if (doc.id !in retainedIds) {
                operations.add { batch -> batch.delete(doc.reference) }
            }
        }

        firestore.commitInBatches(operations) { op -> op(this) }
    }

    suspend fun clearGameTeams(gameId: String): Result<Unit> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_TEAMS)
            .where { "game_id" equalTo gameId }
            .get()

        firestore.commitInBatches(snapshot.documents) { doc -> delete(doc.reference) }
    }


    // ========== LIVE GAME ==========

    suspend fun createLiveGame(gameId: String): Result<Unit> = suspendRunCatching {
        val liveScoreData = mapOf(
            "game_id" to gameId,
            "team1_score" to 0,
            "team2_score" to 0,
            "owner_id" to (auth.currentUser?.uid ?: ""),
            "started_at" to FieldValue.serverTimestamp
        )
        firestore.collection("live_scores")
            .document(gameId)
            .set(liveScoreData)
    }

    suspend fun updateLiveScore(gameId: String, team1Score: Int, team2Score: Int): Result<Unit> = suspendRunCatching {
        firestore.collection("live_scores")
            .document(gameId)
            .update(mapOf(
                "team1_score" to team1Score,
                "team2_score" to team2Score
            ))
    }

    suspend fun addGameEvent(gameId: String, event: GameEvent): Result<GameEvent> =
        addGameEvent(gameId = gameId, event = event, beneficiaryTeamId = event.beneficiaryTeamId)

    suspend fun addGameEvent(
        gameId: String,
        event: GameEvent,
        beneficiaryTeamId: String?
    ): Result<GameEvent> {
        return try {
            // A mesma chave acompanha todo retry interno do callable. O backend
            // usa esse valor no ID determinístico do evento e devolve o evento
            // existente quando a resposta anterior se perde na rede.
            val requestId = event.id.ifBlank { UuidGenerator.generate() }
            val resolvedBeneficiary = (beneficiaryTeamId ?: event.beneficiaryTeamId)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val payload = buildMap<String, Any?> {
                put("requestId", requestId)
                put("gameId", gameId)
                put("eventType", event.eventType)
                put("playerId", event.playerId)
                put("playerName", event.playerName)
                put("teamId", event.teamId)
                put("assistedById", event.assistedById)
                put("assistedByName", event.assistedByName)
                put("minute", event.minute)
                resolvedBeneficiary?.let { put("beneficiaryTeamId", it) }
            }
            val functions = Firebase.functions(FUNCTIONS_REGION)
            functions.httpsCallable("submitLiveGameEvent")
                .invoke(payload)
            Result.success(
                event.copy(
                    id = "${gameId}_${requestId}",
                    beneficiaryTeamId = resolvedBeneficiary
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun submitLiveGameEvent(
        gameId: String,
        eventType: GameEventType,
        playerId: String,
        playerName: String,
        teamId: String,
        assistedById: String? = null,
        assistedByName: String? = null,
        beneficiaryTeamId: String? = null,
        minute: Int = 0,
        requestId: String? = null
    ): Result<GameEvent> {
        val event = GameEvent(
            id = requestId?.trim().orEmpty(),
            gameId = gameId,
            eventType = eventType.name,
            playerId = playerId,
            playerName = playerName,
            teamId = teamId,
            assistedById = assistedById,
            assistedByName = assistedByName,
            minute = minute,
            createdBy = auth.currentUser?.uid.orEmpty(),
            beneficiaryTeamId = beneficiaryTeamId
        )
        return addGameEvent(gameId = gameId, event = event, beneficiaryTeamId = beneficiaryTeamId)
    }

    suspend fun controlLiveGameClock(
        gameId: String,
        action: String,
        period: String? = null,
        stoppageMinutes: Int? = null
    ): Result<LiveClockControlResult> {
        return try {
            require(gameId.isNotBlank() && action.isNotBlank()) {
                "gameId e action são obrigatórios"
            }
            val payload = buildMap<String, Any> {
                put("gameId", gameId.trim())
                put("action", action.trim())
                period?.trim()?.takeIf { it.isNotEmpty() }?.let { put("period", it) }
                stoppageMinutes?.let { put("stoppageMinutes", it) }
            }
            val dto = Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("controlLiveGameClock")
                .invoke(payload)
                .data(ControlLiveGameClockResponseDto.serializer())
            Result.success(
                LiveClockControlResult(
                    clockStatus = (dto.clockStatus ?: dto.clockStatusSnake)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: LiveClockStatus.RUNNING,
                    period = dto.period
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: period?.trim()?.takeIf { it.isNotEmpty() }
                        ?: LiveGamePeriod.FIRST_HALF,
                    accumulatedSeconds = (dto.accumulatedSeconds ?: dto.accumulatedSecondsSnake ?: 0L)
                        .coerceAtLeast(0L),
                    stoppageMinutes = (dto.stoppageMinutes ?: dto.stoppageMinutesSnake ?: stoppageMinutes ?: 0)
                        .coerceAtLeast(0),
                    roundNumber = (dto.roundNumber ?: dto.roundNumberSnake ?: 1)
                        .coerceAtLeast(1),
                    serverNowMs = dto.serverNowMs
                        ?: dto.serverNowMsSnake
                        ?: Clock.System.now().toEpochMilliseconds()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Alterna reação em um evento ao vivo (`game_events/{eventId}`) atualizando
     * exclusivamente o mapa `reactions` conforme `isOwnReactionOnlyChange` das rules.
     */
    suspend fun toggleLiveEventReaction(
        eventId: String,
        userId: String,
        emoji: String
    ): Result<Unit> = suspendRunCatching {
        val trimmedEventId = eventId.trim()
        require(trimmedEventId.isNotEmpty()) { "eventId não pode ser vazio" }
        val authUid = auth.currentUser?.uid?.trim()?.takeIf { it.isNotEmpty() }
        val trimmedUserId = userId.trim()
        val resolvedUid = authUid ?: trimmedUserId
        require(resolvedUid.isNotEmpty()) { "Usuário não autenticado" }
        require(trimmedUserId.isEmpty() || trimmedUserId == resolvedUid) {
            "Não é permitido alterar reação em nome de outro usuário"
        }
        require(emoji in LIVE_REACTION_EMOJIS) { "Reação inválida: $emoji" }

        val docRef = firestore.collection("game_events").document(trimmedEventId)
        firestore.runTransaction<Unit> {
            val snapshot = get(docRef)
            if (!snapshot.exists) {
                throw NoSuchElementException("Evento ao vivo não encontrado: $trimmedEventId")
            }
            val currentReactions = snapshot.readReactionsMap("reactions")
            val nextReactions = LiveClockCalculator.toggleUserReaction(
                current = currentReactions,
                userId = resolvedUid,
                emoji = emoji
            )
            update(docRef, mapOf("reactions" to nextReactions))
        }
    }

    suspend fun getGameEvents(gameId: String): Result<List<GameEvent>> = suspendRunCatching {
        val snapshot = firestore.collection("game_events")
            .where { "game_id" equalTo gameId }
            .orderBy("created_at", Direction.DESCENDING)
            .limit(LIVE_GAME_EVENTS_QUERY_LIMIT)
            .get()
        snapshot.documents
            .mapNotNull { it.toGameEventOrNull() }
            .sortedWith(LIVE_EVENT_COMPARATOR)
    }

    fun getGameEventsFlow(gameId: String): Flow<Result<List<GameEvent>>> {
        return firestore.collection("game_events")
            .where { "game_id" equalTo gameId }
            .orderBy("created_at", Direction.DESCENDING)
            .limit(LIVE_GAME_EVENTS_QUERY_LIMIT)
            .snapshots()
            .map { snapshot ->
                Result.success(
                    snapshot.documents
                        .mapNotNull { it.toGameEventOrNull() }
                        .sortedWith(LIVE_EVENT_COMPARATOR)
                )
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    fun getLiveScoreFlow(gameId: String): Flow<Result<LiveScore?>> =
        firestore.collection("live_scores")
            .document(gameId)
            .snapshots()
            .map { snapshot ->
                Result.success(if (snapshot.exists) snapshot.toLiveScoreOrNull() else null)
            }
            .catch { e -> emit(Result.failure(e)) }

    // ========== LIVE GAME (NOVOS MÉTODOS) ==========

    suspend fun startLiveGame(gameId: String, team1Id: String, team2Id: String): Result<LiveScore> = suspendRunCatching {
        val docRef = firestore.collection("live_scores").document(gameId)

        val scoreData = mapOf(
            "game_id" to gameId,
            "team1_id" to team1Id,
            "team1_score" to 0,
            "team2_id" to team2Id,
            "team2_score" to 0,
            "started_at" to FieldValue.serverTimestamp
        )

        docRef.set(scoreData)

        LiveScore(
            id = gameId,
            gameId = gameId,
            team1Id = team1Id,
            team1Score = 0,
            team2Id = team2Id,
            team2Score = 0
        )
    }

    suspend fun canManageGameEvents(gameId: String): Boolean {
        val currentUserId = auth.currentUser?.uid
        if (currentUserId == null) {
            PlatformLogger.w(TAG, "canManageGameEvents: usuário não autenticado")
            return false
        }

        return try {
            // Verificar se é owner do jogo
            val gameDoc = firestore.collection("games").document(gameId).get()
            val ownerId = gameDoc.tryGet<String>("owner_id")
            if (ownerId == currentUserId) {
                PlatformLogger.d(TAG, "canManageGameEvents: usuário é owner")
                return true
            }

            // Verificar se está confirmado no jogo
            val confirmationId = "${gameId}_$currentUserId"
            val confDoc = firestore.collection("confirmations").document(confirmationId).get()
            if (confDoc.exists) {
                val status = confDoc.tryGet<String>("status")
                if (status == "CONFIRMED") {
                    PlatformLogger.d(TAG, "canManageGameEvents: usuário confirmado")
                    return true
                }
            }

            PlatformLogger.w(TAG, "canManageGameEvents: permissão negada")
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlatformLogger.e(TAG, "canManageGameEvents: erro", e)
            false
        }
    }

    suspend fun updateScoreForGoal(gameId: String, teamId: String): Result<Unit> = suspendRunCatching {
        val scoreDocRef = firestore.collection("live_scores").document(gameId)
        val gameDocRef = firestore.collection("games").document(gameId)

        // Garantir que o documento de placar existe
        try {
            val snapshot = scoreDocRef.get()
            if (!snapshot.exists) {
                val teamsSnapshot = firestore.collection("teams")
                    .where { "game_id" equalTo gameId }
                    .get()

                val teams = teamsSnapshot.documents.mapNotNull { it.toTeamOrNull() }
                if (teams.size >= 2) {
                    startLiveGame(gameId, teams[0].id, teams[1].id)
                    PlatformLogger.d(TAG, "Placar inicializado sob demanda")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlatformLogger.e(TAG, "Erro ao inicializar placar", e)
        }

        firestore.runTransaction<Unit> {
            val snapshot = get(scoreDocRef)
            val score = snapshot.toLiveScoreOrNull() ?: return@runTransaction

            var newTeam1Score = score.team1Score
            var newTeam2Score = score.team2Score

            when {
                score.team1Id == teamId -> {
                    newTeam1Score += 1
                    update(scoreDocRef, mapOf("team1_score" to newTeam1Score))
                }
                score.team2Id == teamId -> {
                    newTeam2Score += 1
                    update(scoreDocRef, mapOf("team2_score" to newTeam2Score))
                }
                else -> {
                    PlatformLogger.w(TAG, "GOL para time desconhecido: $teamId")
                }
            }

            // Sincronizar com documento principal do jogo
            update(gameDocRef, mapOf(
                "team1_score" to newTeam1Score,
                "team2_score" to newTeam2Score
            ))
        }
    }

    suspend fun updatePlayerStats(
        gameId: String,
        playerId: String,
        teamId: String,
        eventType: GameEventType,
        assistedById: String?
    ): Result<Unit> = suspendRunCatching {
        val statsId = "${gameId}_$playerId"
        val statsDocRef = firestore.collection("live_player_stats").document(statsId)
        val confirmationId = "${gameId}_$playerId"
        val confDocRef = firestore.collection("confirmations").document(confirmationId)

        firestore.runTransaction<Unit> {
            // 1. Atualizar Live Player Stats
            val snapshot = get(statsDocRef)

            if (!snapshot.exists) {
                // Criar nova estatística
                val newStats = mapOf(
                    "id" to statsId,
                    "game_id" to gameId,
                    "player_id" to playerId,
                    "team_id" to teamId,
                    "goals" to if (eventType == GameEventType.GOAL) 1 else 0,
                    "own_goals" to if (eventType == GameEventType.OWN_GOAL) 1 else 0,
                    "assists" to 0,
                    "saves" to if (eventType == GameEventType.SAVE) 1 else 0,
                    "yellow_cards" to if (eventType == GameEventType.YELLOW_CARD) 1 else 0,
                    "red_cards" to if (eventType == GameEventType.RED_CARD) 1 else 0
                )
                set(statsDocRef, newStats)
            } else {
                // Atualizar estatística existente
                when (eventType) {
                    GameEventType.GOAL -> update(statsDocRef, mapOf("goals" to snapshot.getGoals() + 1))
                    GameEventType.OWN_GOAL -> update(statsDocRef, mapOf("own_goals" to snapshot.getOwnGoals() + 1))
                    GameEventType.SAVE -> update(statsDocRef, mapOf("saves" to snapshot.getSaves() + 1))
                    GameEventType.YELLOW_CARD -> update(statsDocRef, mapOf("yellow_cards" to snapshot.getYellowCards() + 1))
                    GameEventType.RED_CARD -> update(statsDocRef, mapOf("red_cards" to snapshot.getRedCards() + 1))
                    else -> {}
                }
            }

            // 2. Sync com GameConfirmation
            val confSnapshot = get(confDocRef)
            if (confSnapshot.exists) {
                val currentGoals = confSnapshot.safeLong("goals") ?: 0L
                val currentYellow = confSnapshot.safeLong("yellow_cards") ?: 0L
                val currentRed = confSnapshot.safeLong("red_cards") ?: 0L
                val currentSaves = confSnapshot.safeLong("saves") ?: 0L

                when (eventType) {
                    GameEventType.GOAL -> update(confDocRef, mapOf("goals" to currentGoals + 1))
                    GameEventType.YELLOW_CARD -> update(confDocRef, mapOf("yellow_cards" to currentYellow + 1))
                    GameEventType.RED_CARD -> update(confDocRef, mapOf("red_cards" to currentRed + 1))
                    GameEventType.SAVE -> update(confDocRef, mapOf("saves" to currentSaves + 1))
                    else -> {}
                }
            }

            // 3. Atualizar assistência se houver
            if (eventType == GameEventType.GOAL && assistedById != null) {
                val assistStatsId = "${gameId}_$assistedById"
                val assistStatsDocRef = firestore.collection("live_player_stats").document(assistStatsId)
                val assistConfDocRef = firestore.collection("confirmations").document(assistStatsId)

                // Update Live Stats
                val assistSnapshot = get(assistStatsDocRef)
                if (assistSnapshot.exists) {
                    update(assistStatsDocRef, mapOf("assists" to assistSnapshot.getAssists() + 1))
                } else {
                    val newAssistStats = mapOf(
                        "id" to assistStatsId,
                        "game_id" to gameId,
                        "player_id" to assistedById,
                        "team_id" to teamId,
                        "assists" to 1
                    )
                    set(assistStatsDocRef, newAssistStats)
                }

                // Update Confirmation
                val assistConfSnapshot = get(assistConfDocRef)
                if (assistConfSnapshot.exists) {
                    val currentAssistCount = assistConfSnapshot.safeLong("assists") ?: 0L
                    update(assistConfDocRef, mapOf("assists" to currentAssistCount + 1))
                }
            }
        }
    }

    suspend fun deleteGameEvent(gameId: String, eventId: String): Result<Unit> = suspendRunCatching {
        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("deleteLiveGameEvent")
            .invoke(
                mapOf(
                    "gameId" to gameId,
                    "eventId" to eventId,
                )
            )
    }

}
