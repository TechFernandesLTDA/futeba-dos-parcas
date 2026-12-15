package com.futebadosparcas.data

import com.futebadosparcas.domain.firestore.FirestoreWritePayloads
import com.futebadosparcas.domain.model.AppNotification
import com.futebadosparcas.domain.model.GameSummon
import com.futebadosparcas.domain.model.NotificationAction
import com.futebadosparcas.domain.model.NotificationType
import com.futebadosparcas.domain.model.PlayerPosition
import com.futebadosparcas.domain.model.SummonStatus
import com.futebadosparcas.domain.model.UpcomingGame
import com.futebadosparcas.domain.model.gameSummonId
import com.futebadosparcas.domain.repository.GameSummonRepository
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.platform.firebase.safeInt
import com.futebadosparcas.platform.firebase.safeLong
import com.futebadosparcas.platform.firebase.tryGet
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.firestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.Clock

/**
 * Implementação compartilhada (Android+iOS) do GameSummonRepository.
 *
 * Sistema de convocação para jogos: dono convoca membros, membros aceitam/recusam.
 * Usa GitLive Firebase Kotlin SDK (cross-platform).
 */
class GameSummonRepositoryImpl(
    private val firebaseDataSource: FirebaseDataSource
) : GameSummonRepository {

    private val firestore = Firebase.firestore
    private val summonsCollection = firestore.collection("game_summons")
    private val gamesCollection = firestore.collection("games")
    private val groupsCollection = firestore.collection("groups")
    private val usersCollection = firestore.collection("users")
    private val notificationsCollection = firestore.collection("notifications")

    override suspend fun createSummonsForGame(
        gameId: String,
        groupId: String,
        gameDate: String,
        locationName: String
    ): Result<Int> {
        return try {
            val currentUserId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val currentUserDoc = usersCollection.document(currentUserId).get()
            val currentUserName = currentUserDoc.tryGet<String>("name") ?: ""

            val groupDoc = groupsCollection.document(groupId).get()
            val groupName = groupDoc.tryGet<String>("name") ?: ""

            val membersSnapshot = groupsCollection.document(groupId)
                .collection("members")
                .where { "status" equalTo "ACTIVE" }
                .get()

            val members = membersSnapshot.documents.mapNotNull { doc ->
                val uid = doc.tryGet<String>("user_id") ?: doc.tryGet<String>("userId") ?: doc.id
                val uname = doc.tryGet<String>("user_name") ?: doc.tryGet<String>("userName")
                val uphoto = doc.tryGet<String>("user_photo") ?: doc.tryGet<String>("user_photo_url")
                if (uid.isNotBlank() && uid != currentUserId) {
                    MemberData(uid, uname ?: "", uphoto)
                } else null
            }

            if (members.isEmpty()) return Result.success(0)

            var count = 0
            // 2 operações por membro (game_summons + notifications): máx 225 membros por batch (<= 450 ops).
            members.chunked(225).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { member ->
                    val summonId = gameSummonId(gameId, member.userId)
                    val summonRef = summonsCollection.document(summonId)
                    batch.set(
                        documentRef = summonRef,
                        data = FirestoreWritePayloads.buildGameSummonCreatePayload(
                            gameId = gameId,
                            groupId = groupId,
                            targetUserId = member.userId,
                            targetUserName = member.userName,
                            summonedByUid = currentUserId,
                            summonedByName = currentUserName,
                            position = "ANY_FIELD",
                            gameLocation = locationName,
                            gameDate = gameDate,
                            gameTime = null,
                            createdAtValue = FieldValue.serverTimestamp
                        )
                    )

                    val notificationRef = notificationsCollection.document
                    val notif = AppNotification(
                        id = notificationRef.id,
                        userId = member.userId,
                        type = NotificationType.GAME_SUMMON,
                        title = "Convocação para jogo",
                        message = "$currentUserName convocou você para um jogo em $gameDate - Grupo $groupName",
                        senderId = currentUserId,
                        senderName = currentUserName,
                        referenceId = gameId,
                        referenceType = "game",
                        actionType = NotificationAction.CONFIRM_POSITION
                    )
                    batch.set(
                        documentRef = notificationRef,
                        data = FirestoreWritePayloads.buildNotificationCreatePayload(
                            notification = notif,
                            notificationId = notificationRef.id,
                            createdByUid = currentUserId,
                            createdAtValue = FieldValue.serverTimestamp,
                            groupId = groupId
                        )
                    )
                    count++
                }
                batch.commit()
            }

            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getMyPendingSummons(): Result<List<GameSummon>> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val snapshot = summonsCollection
                .where { "user_id" equalTo userId }
                .where { "status" equalTo SummonStatus.PENDING.name }
                .get()
            Result.success(snapshot.documents.mapNotNull { docToGameSummon(it.id, it) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun getMyPendingSummonsFlow(): Flow<List<GameSummon>> {
        val userId = firebaseDataSource.getCurrentAuthUserId() ?: return flowOf(emptyList())
        return flow {
            summonsCollection
                .where { "user_id" equalTo userId }
                .where { "status" equalTo SummonStatus.PENDING.name }
                .snapshots
                .catch { emit(emptyList()) }
                .collect { snap ->
                    emit(snap.documents.mapNotNull { docToGameSummon(it.id, it) })
                }
        }
    }

    override suspend fun getGameSummons(gameId: String): Result<List<GameSummon>> {
        return try {
            val snapshot = summonsCollection
                .where { "game_id" equalTo gameId }
                .orderBy("summoned_at", Direction.ASCENDING)
                .limit(100)
                .get()
            Result.success(snapshot.documents.mapNotNull { docToGameSummon(it.id, it) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun getGameSummonsFlow(gameId: String): Flow<List<GameSummon>> = flow {
        summonsCollection
            .where { "game_id" equalTo gameId }
            .limit(100)
            .snapshots
            .catch { emit(emptyList()) }
            .collect { snap ->
                emit(snap.documents.mapNotNull { docToGameSummon(it.id, it) })
            }
    }

    override suspend fun acceptSummon(gameId: String, position: PlayerPosition): Result<Unit> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val summonId = gameSummonId(gameId, userId)
            val summonDoc = summonsCollection.document(summonId).get()

            if (!summonDoc.exists) {
                return Result.failure(Exception("Convocação não encontrada"))
            }

            val summon = docToGameSummon(summonId, summonDoc)
            if (summon?.canRespond() != true) {
                return Result.failure(Exception("Convocação já respondida"))
            }

            val gameDoc = gamesCollection.document(gameId).get()
            if (!gameDoc.exists) {
                return Result.failure(Exception("Jogo não encontrado"))
            }

            val userDoc = usersCollection.document(userId).get()
            val userName = userDoc.tryGet<String>("name") ?: ""
            val userPhoto = userDoc.tryGet<String>("photo_url") ?: userDoc.tryGet<String>("photoUrl")

            firebaseDataSource.confirmPresence(
                gameId = gameId,
                userId = userId,
                userName = userName,
                userPhoto = userPhoto,
                position = position.name,
                isCasualPlayer = false
            ).getOrElse { return Result.failure(it) }
            val confirmedGameDoc = gamesCollection.document(gameId).get()

            firestore.runTransaction<Unit> {
                val summonRef = summonsCollection.document(summonId)
                update(
                    summonRef,
                    mapOf(
                        "status" to "ACCEPTED",
                        "updated_at" to FieldValue.serverTimestamp,
                    )
                )

                val upcomingGameRef = usersCollection.document(userId)
                    .collection("upcoming_games")
                    .document(gameId)

                val gameDateTime = confirmedGameDoc.tryGet<Timestamp>("dateTime")
                    ?: confirmedGameDoc.tryGet<Timestamp>("date_time")
                set(
                    upcomingGameRef,
                    buildMap<String, Any?> {
                        put("id", gameId)
                        put("game_id", gameId)
                        put("group_id", confirmedGameDoc.tryGet<String>("group_id") ?: "")
                        put("group_name", confirmedGameDoc.tryGet<String>("group_name") ?: "")
                        gameDateTime?.let { put("date_time", it) }
                        put("location_name", confirmedGameDoc.tryGet<String>("location_name") ?: "")
                        put("location_address", confirmedGameDoc.tryGet<String>("location_address") ?: "")
                        put("field_name", confirmedGameDoc.tryGet<String>("field_name") ?: "")
                        put("status", confirmedGameDoc.tryGet<String>("status") ?: "SCHEDULED")
                        put("my_position", position.name)
                        put("confirmed_count", confirmedGameDoc.safeInt("players_count") ?: 0)
                        put("max_players", confirmedGameDoc.safeInt("max_players") ?: 14)
                    }
                )
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun declineSummon(gameId: String): Result<Unit> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val summonId = gameSummonId(gameId, userId)
            val summonDoc = summonsCollection.document(summonId).get()

            if (!summonDoc.exists) {
                return Result.failure(Exception("Convocação não encontrada"))
            }

            val summon = docToGameSummon(summonId, summonDoc)
            if (summon?.canRespond() != true) {
                return Result.failure(Exception("Convocação já respondida"))
            }

            summonsCollection.document(summonId).update(
                mapOf(
                    "status" to SummonStatus.DECLINED.name,
                    "updated_at" to FieldValue.serverTimestamp,
                )
            )

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getMyUpcomingGames(limit: Int): Result<List<UpcomingGame>> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val nowMs = Clock.System.now().toEpochMilliseconds()
            val twoWeeksMs = nowMs + 14L * 24 * 60 * 60 * 1000

            val snapshot = usersCollection.document(userId)
                .collection("upcoming_games")
                .where { "date_time" greaterThanOrEqualTo Timestamp(nowMs / 1000, ((nowMs % 1000) * 1_000_000).toInt()) }
                .where { "date_time" lessThanOrEqualTo Timestamp(twoWeeksMs / 1000, ((twoWeeksMs % 1000) * 1_000_000).toInt()) }
                .orderBy("date_time", Direction.ASCENDING)
                .limit(limit.toLong())
                .get()

            Result.success(snapshot.documents.mapNotNull { docToUpcomingGame(it.id, it) })
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun getMyUpcomingGamesFlow(limit: Int): Flow<List<UpcomingGame>> {
        val userId = firebaseDataSource.getCurrentAuthUserId() ?: return flowOf(emptyList())
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val twoWeeksMs = nowMs + 14L * 24 * 60 * 60 * 1000

        return flow {
            usersCollection.document(userId)
                .collection("upcoming_games")
                .where { "date_time" greaterThanOrEqualTo Timestamp(nowMs / 1000, ((nowMs % 1000) * 1_000_000).toInt()) }
                .where { "date_time" lessThanOrEqualTo Timestamp(twoWeeksMs / 1000, ((twoWeeksMs % 1000) * 1_000_000).toInt()) }
                .orderBy("date_time", Direction.ASCENDING)
                .limit(limit.toLong())
                .snapshots
                .catch { emit(emptyList()) }
                .collect { snap ->
                    emit(snap.documents.mapNotNull { docToUpcomingGame(it.id, it) })
                }
        }
    }

    override suspend fun cancelPresence(gameId: String): Result<Unit> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            firebaseDataSource.cancelConfirmation(gameId, userId)
                .getOrElse { return Result.failure(it) }

            usersCollection.document(userId)
                .collection("upcoming_games")
                .document(gameId)
                .delete()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun isSummonedForGame(gameId: String): Result<Boolean> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))
            val summonId = gameSummonId(gameId, userId)
            val doc = summonsCollection.document(summonId).get()
            Result.success(doc.exists)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getMySummonForGame(gameId: String): Result<GameSummon?> {
        return try {
            val userId = firebaseDataSource.getCurrentAuthUserId()
                ?: return Result.failure(Exception("Usuário não autenticado"))
            val summonId = gameSummonId(gameId, userId)
            val doc = summonsCollection.document(summonId).get()
            if (doc.exists) {
                Result.success(docToGameSummon(summonId, doc))
            } else {
                Result.success(null)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun docToGameSummon(id: String, doc: DocumentSnapshot): GameSummon? {
        return try {
            GameSummon(
                id = id,
                gameId = doc.tryGet<String>("game_id") ?: doc.tryGet<String>("gameId") ?: "",
                groupId = doc.tryGet<String>("group_id") ?: doc.tryGet<String>("groupId") ?: "",
                userId = doc.tryGet<String>("user_id") ?: doc.tryGet<String>("userId") ?: "",
                userName = doc.tryGet<String>("user_name") ?: doc.tryGet<String>("userName") ?: "",
                userPhoto = doc.tryGet<String>("user_photo") ?: doc.tryGet<String>("userPhoto"),
                status = doc.tryGet<String>("status") ?: SummonStatus.PENDING.name,
                position = doc.tryGet<String>("position"),
                summonedBy = doc.tryGet<String>("summoned_by") ?: doc.tryGet<String>("summonedBy") ?: "",
                summonedByName = doc.tryGet<String>("summoned_by_name") ?: doc.tryGet<String>("summonedByName") ?: "",
                summonedAt = doc.safeLong("summoned_at") ?: doc.safeLong("created_at"),
                respondedAt = doc.safeLong("responded_at") ?: doc.safeLong("updated_at"),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun docToUpcomingGame(id: String, doc: DocumentSnapshot): UpcomingGame? {
        return try {
            val dateTimeMs = doc.safeLong("date_time") ?: doc.safeLong("dateTime") ?: 0L
            UpcomingGame(
                id = id,
                gameId = doc.tryGet<String>("game_id") ?: doc.tryGet<String>("gameId") ?: "",
                groupId = doc.tryGet<String>("group_id") ?: doc.tryGet<String>("groupId"),
                groupName = doc.tryGet<String>("group_name") ?: doc.tryGet<String>("groupName"),
                dateTime = dateTimeMs,
                locationName = doc.tryGet<String>("location_name") ?: doc.tryGet<String>("locationName") ?: "",
                locationAddress = doc.tryGet<String>("location_address") ?: doc.tryGet<String>("locationAddress") ?: "",
                fieldName = doc.tryGet<String>("field_name") ?: doc.tryGet<String>("fieldName") ?: "",
                status = doc.tryGet<String>("status") ?: "SCHEDULED",
                myPosition = doc.tryGet<String>("my_position") ?: doc.tryGet<String>("myPosition"),
                confirmedCount = doc.safeInt("confirmed_count") ?: doc.safeInt("confirmedCount") ?: 0,
                maxPlayers = doc.safeInt("max_players") ?: doc.safeInt("maxPlayers") ?: 0,
            )
        } catch (_: Exception) {
            null
        }
    }

    private data class MemberData(
        val userId: String,
        val userName: String,
        val userPhoto: String?
    )
}
