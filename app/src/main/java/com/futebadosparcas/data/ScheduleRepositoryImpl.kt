package com.futebadosparcas.data

import com.futebadosparcas.domain.model.Schedule
import com.futebadosparcas.domain.repository.ScheduleRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.data.model.Schedule as FirebaseSchedule
import com.futebadosparcas.util.toAndroidSchedule
import com.futebadosparcas.util.toKmpSchedule
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import com.futebadosparcas.data.util.toObjectOrNullSafely
import com.futebadosparcas.data.util.toObjectTolerant

/**
 * Implementacao Android do ScheduleRepository.
 * Usa Firebase Firestore para gerenciar horarios recorrentes.
 */
class ScheduleRepositoryImpl constructor(
    private val firestore: FirebaseFirestore
) : ScheduleRepository {

    private val schedulesCollection = firestore.collection("schedules")

    override fun getSchedules(ownerId: String): Flow<Result<List<Schedule>>> = callbackFlow {
        // P1 #12: Limit 50 - maximo realista de horarios por dono
        val subscription = schedulesCollection
            .whereEqualTo("owner_id", ownerId)
            .orderBy("created_at", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    AppLogger.e("ScheduleRepo", "Error loading schedules for owner: $ownerId", error)
                    val errorMessage = if (error.message?.contains("index", ignoreCase = true) == true) {
                        "Índice Firestore não configurado. Contate o suporte."
                    } else {
                        FirestoreErrorMapper.toUserMessage(error.message, "Erro ao carregar horários")
                    }
                    trySend(Result.failure(Exception(errorMessage, error)))
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    val kmpSchedules = snapshot.documents.mapNotNull { document ->
                        document.toObjectOrNullSafely(FirebaseSchedule::class.java)
                            ?.copy(id = document.id)
                            ?.toKmpSchedule()
                    }
                    val fromCache = snapshot.metadata.isFromCache
                    AppLogger.d("ScheduleRepo") { "Loaded ${kmpSchedules.size} schedules for owner: $ownerId (fromCache: $fromCache)" }
                    trySend(Result.success(kmpSchedules))
                }
            }
        awaitClose { subscription.remove() }
    }

    override suspend fun createSchedule(schedule: Schedule): Result<String> {
        return try {
            // O modelo Android possui @PropertyName para o contrato snake_case
            // exigido pelas rules e pelas queries (owner_id, group_id, etc.).
            val docRef = schedulesCollection.add(schedule.toAndroidSchedule()).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ScheduleRepo", "Error creating schedule", e)
            Result.failure(e)
        }
    }

    override suspend fun updateSchedule(schedule: Schedule): Result<Unit> {
        if (schedule.id.isBlank()) {
            return Result.failure(IllegalArgumentException("ID do agendamento inválido"))
        }
        return try {
            // firestore.rules exige owner_id, group_id e created_at imutaveis no update.
            // Atualiza apenas campos mutaveis em snake_case para nao violar as rules nem sobrescrever campos extras.
            val androidSchedule = schedule.toAndroidSchedule()
            val updates = mutableMapOf<String, Any?>(
                "owner_name" to androidSchedule.ownerName,
                "name" to androidSchedule.name,
                "location_id" to androidSchedule.locationId,
                "location_name" to androidSchedule.locationName,
                "location_address" to androidSchedule.locationAddress,
                "location_lat" to androidSchedule.locationLat,
                "location_lng" to androidSchedule.locationLng,
                "field_id" to androidSchedule.fieldId,
                "field_name" to androidSchedule.fieldName,
                "field_type" to androidSchedule.fieldType,
                "recurrence_type" to androidSchedule.recurrenceType.name,
                "day_of_week" to androidSchedule.dayOfWeek,
                "time" to androidSchedule.time,
                "duration" to androidSchedule.duration,
                "is_public" to androidSchedule.isPublic,
                "max_players" to androidSchedule.maxPlayers,
                "daily_price" to androidSchedule.dailyPrice,
                "monthly_price" to androidSchedule.monthlyPrice,
                "group_name" to androidSchedule.groupName,
                "member_ids" to androidSchedule.memberIds,
                "updated_at" to FieldValue.serverTimestamp()
            )
            schedulesCollection.document(schedule.id)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ScheduleRepo", "Error updating schedule", e)
            Result.failure(e)
        }
    }

    override suspend fun deleteSchedule(scheduleId: String): Result<Unit> {
        if (scheduleId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID do agendamento inválido"))
        }
        return try {
            schedulesCollection.document(scheduleId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ScheduleRepo", "Error deleting schedule", e)
            Result.failure(e)
        }
    }

    override suspend fun getScheduleById(scheduleId: String): Result<Schedule> {
        if (scheduleId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID do agendamento inválido"))
        }
        return try {
            val snapshot = schedulesCollection.document(scheduleId).get().await()
            val schedule = snapshot.toObjectTolerant(FirebaseSchedule::class.java)
                ?.copy(id = snapshot.id)
                ?.toKmpSchedule()
            if (schedule != null) {
                Result.success(schedule)
            } else {
                Result.failure(Exception("Agendamento não encontrado"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("ScheduleRepo", "Error getting schedule by id", e)
            Result.failure(e)
        }
    }
}
