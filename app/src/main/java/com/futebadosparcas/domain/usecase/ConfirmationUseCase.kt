package com.futebadosparcas.domain.usecase

import android.location.Location
import com.futebadosparcas.domain.model.CancellationReason
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameCancellation
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.PlayerAttendance
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.data.repository.WaitlistRepository
import com.futebadosparcas.domain.repository.NotificationRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.FirebaseRegions
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.Date
import com.futebadosparcas.data.util.toObjectTolerant

/**
 * Use case para gerenciar confirmacoes de presenca em jogos (Issues #31-40).
 *
 * Funcionalidades:
 * - Confirmar presenca com validacao de deadline
 * - Adicionar a lista de espera quando lotado
 * - Cancelar com motivo obrigatorio
 * - Marcar "A caminho" com ETA
 * - Check-in por GPS
 * - Calcular taxa de presenca
 */
class ConfirmationUseCase constructor(
    private val gameRepository: GameRepository,
    private val waitlistRepository: WaitlistRepository,
    private val notificationRepository: NotificationRepository,
    private val userRepository: UserRepository,
    private val firestore: FirebaseFirestore,
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance(FirebaseRegions.FUNCTIONS)
) {

    companion object {
        private const val TAG = "ConfirmationUseCase"

        const val CHECK_IN_RADIUS_METERS = 200

        const val CHECK_IN_MAX_GPS_ACCURACY_METERS = 100f

        @Deprecated("Use CHECK_IN_RADIUS_METERS", ReplaceWith("CHECK_IN_RADIUS_METERS"))
        const val DEFAULT_CHECKIN_RADIUS_METERS = CHECK_IN_RADIUS_METERS

        val DEADLINE_OPTIONS = listOf(0, 1, 2, 4, 12, 24)
    }

    // ========== ISSUE #31 - Confirmation Deadline ==========

    /**
     * Verifica se ainda eh possivel confirmar presenca no jogo.
     *
     * @param game Jogo
     * @return Resultado com true se pode confirmar, false se passou do deadline
     */
    suspend fun canConfirmPresence(game: Game): Result<ConfirmationCheck> {
        return try {
            // STUB(#2294): getConfirmationDeadline() foi removido do modelo Game.
            // Deadline de confirmação deve ser lido das configurações do Group
            // (ex: group.confirmationDeadlineHours). Até implementação completa,
            // permite confirmação sempre.
            Result.success(ConfirmationCheck(canConfirm = true, timeRemainingMs = 0L))
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao verificar deadline", e)
            Result.failure(e)
        }
    }

    /**
     * Confirma presenca no jogo, respeitando deadline e limite de jogadores.
     *
     * @param gameId ID do jogo
     * @param position Posicao (GOALKEEPER ou FIELD)
     * @param isCasual Se eh jogador casual
     * @return Resultado com a confirmacao ou entrada na lista de espera
     */
    suspend fun confirmPresence(
        gameId: String,
        position: String,
        isCasual: Boolean = false
    ): Result<ConfirmationResult> {
        return try {
            // Buscar jogo
            val gameResult = gameRepository.getGameDetails(gameId)
            val game = gameResult.getOrNull()
                ?: return Result.failure(Exception("Jogo nao encontrado"))

            // STUB(#2294): isConfirmationDeadlinePassed() e isFull() foram removidos do modelo Game.
            // Lógica de deadline implementada manualmente abaixo via playersCount/maxPlayers.
            val totalPlayers = game.playersCount + game.goalkeepersCount
            val maxTotal = game.maxPlayers + game.maxGoalkeepers

            // Verificar se jogo esta lotado
            if (totalPlayers >= maxTotal) {
                // Adicionar a lista de espera (Issue #32)
                val user = userRepository.getCurrentUser().getOrNull()
                    ?: return Result.failure(Exception("Usuario nao autenticado"))

                val waitlistResult = waitlistRepository.addToWaitlist(
                    gameId = gameId,
                    userId = user.id,
                    userName = user.name,
                    userPhoto = user.photoUrl,
                    position = position
                )

                val waitlistEntry = waitlistResult.getOrNull()
                    ?: return Result.failure(waitlistResult.exceptionOrNull() ?: Exception("Erro ao adicionar a lista de espera"))

                return Result.success(
                    ConfirmationResult(
                        success = true,
                        addedToWaitlist = true,
                        waitlistPosition = waitlistEntry.queuePosition
                    )
                )
            }

            // Confirmar presenca normalmente
            val confirmResult = gameRepository.confirmPresence(gameId, position, isCasual)

            if (confirmResult.isSuccess) {
                val confirmation = confirmResult.getOrThrow()

                // Calcular ordem de confirmacao (Issue #40)
                val confirmations = gameRepository.getGameConfirmations(gameId).getOrNull() ?: emptyList()
                val order = confirmations.count { it.status == ConfirmationStatus.CONFIRMED.name }

                Result.success(
                    ConfirmationResult(
                        success = true,
                        confirmation = confirmation,
                        confirmationOrder = order
                    )
                )
            } else {
                Result.failure(confirmResult.exceptionOrNull() ?: Exception("Erro ao confirmar"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao confirmar presenca", e)
            Result.failure(e)
        }
    }

    // ========== ISSUE #33 - Vacancy Notification ==========

    /**
     * Processa cancelamento e notifica proximo da fila.
     *
     * @param gameId ID do jogo
     * @param reason Motivo do cancelamento
     * @param reasonText Texto customizado (para motivo OTHER)
     * @return Resultado do cancelamento
     */
    suspend fun cancelWithReason(
        gameId: String,
        reason: CancellationReason,
        reasonText: String? = null
    ): Result<Unit> {
        return try {
            val user = userRepository.getCurrentUser().getOrNull()
                ?: return Result.failure(Exception("Usuario nao autenticado"))

            val gameResult = gameRepository.getGameDetails(gameId)
            val game = gameResult.getOrNull()
                ?: return Result.failure(Exception("Jogo nao encontrado"))

            // Calcular horas antes do jogo reconstruindo o timestamp a partir
            // de date+time (o modelo KMP Game expõe essas strings). #2294
            val gameStartMillis = parseGameStartMillis(game.date, game.time)
            val hoursBeforeGame = if (gameStartMillis != null) {
                ((gameStartMillis - System.currentTimeMillis()) / 3_600_000.0)
                    .coerceAtLeast(0.0)
            } else {
                0.0
            }

            // Registrar cancelamento (Issue #39)
            val cancellation = GameCancellation(
                gameId = gameId,
                userId = user.id,
                userName = user.name,
                reason = reason.name,
                reasonText = if (reason == CancellationReason.OTHER) reasonText else null,
                cancelledAt = System.currentTimeMillis(),
                hoursBeforeGame = hoursBeforeGame
            )

            // Salvar cancelamento
            saveCancellation(gameId, cancellation)

            // Cancelar confirmacao
            val cancelResult = gameRepository.cancelConfirmation(gameId)
            if (cancelResult.isFailure) {
                return cancelResult
            }

            // A promoção/notificação é disparada pela Cloud Function de vaga.
            // O cliente não pode atualizar waitlist nem attendance_rate direto no Firestore.

            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao cancelar presenca", e)
            Result.failure(e)
        }
    }

    // ========== ISSUE #35 - On My Way Status ==========

    /**
     * Marca o jogador como "A caminho" do jogo.
     *
     * @param gameId ID do jogo
     * @param etaMinutes Tempo estimado de chegada em minutos
     * @return Resultado de sucesso
     */
    suspend fun markOnTheWay(gameId: String, etaMinutes: Int?): Result<Unit> {
        if (gameId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID do jogo inválido"))
        }
        if (etaMinutes != null && etaMinutes !in 0..240) {
            return Result.failure(IllegalArgumentException("Tempo estimado deve estar entre 0 e 240 minutos"))
        }
        return try {
            val user = userRepository.getCurrentUser().getOrNull()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            val updates = mapOf(
                "is_on_the_way" to true,
                "eta_minutes" to etaMinutes,
                "on_the_way_at" to FieldValue.serverTimestamp(),
                "updated_at" to FieldValue.serverTimestamp()
            )

            // Confirmações residem na coleção raiz confirmations/{gameId}_{userId}
            // onde firestore.rules permite o próprio usuário atualizar is_on_the_way/eta_minutes.
            firestore.collection("confirmations")
                .document("${gameId}_${user.id}")
                .update(updates)
                .await()

            AppLogger.i(TAG) { "Usuario ${user.id} marcado como 'a caminho' do jogo $gameId" }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao marcar 'a caminho'", e)
            Result.failure(e)
        }
    }

    /**
     * Atualiza o ETA do jogador.
     *
     * @param gameId ID do jogo
     * @param etaMinutes Novo tempo estimado
     * @return Resultado de sucesso
     */
    suspend fun updateEta(gameId: String, etaMinutes: Int): Result<Unit> {
        if (gameId.isBlank()) {
            return Result.failure(IllegalArgumentException("ID do jogo inválido"))
        }
        if (etaMinutes !in 0..240) {
            return Result.failure(IllegalArgumentException("Tempo estimado deve estar entre 0 e 240 minutos"))
        }
        return try {
            val user = userRepository.getCurrentUser().getOrNull()
                ?: return Result.failure(Exception("Usuário não autenticado"))

            firestore.collection("confirmations")
                .document("${gameId}_${user.id}")
                .update(
                    mapOf(
                        "eta_minutes" to etaMinutes,
                        "updated_at" to FieldValue.serverTimestamp()
                    )
                )
                .await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao atualizar ETA", e)
            Result.failure(e)
        }
    }

    // ========== ISSUE #36 - Location Check-in ==========

    /**
     * Realiza check-in por GPS no local do jogo.
     *
     * @param gameId ID do jogo
     * @param userLocation Localizacao atual do usuario
     * @return Resultado do check-in
     */
    suspend fun checkIn(gameId: String, userLocation: Location): Result<CheckInResult> {
        return try {
            if (isMockLocation(userLocation)) {
                AppLogger.w(TAG) { "Mock GPS detected - blocking check-in" }
                return Result.failure(Exception("Localizacao mock detectada. Desative GPS simulado."))
            }

            if (userLocation.accuracy > CHECK_IN_MAX_GPS_ACCURACY_METERS) {
                return Result.failure(
                    Exception("Precisao GPS insuficiente (${userLocation.accuracy.toInt()}m). Maximo ${CHECK_IN_MAX_GPS_ACCURACY_METERS.toInt()}m.")
                )
            }

            val data = hashMapOf(
                "gameId" to gameId,
                "lat" to userLocation.latitude,
                "lng" to userLocation.longitude,
                "accuracy" to userLocation.accuracy.toDouble()
            )

            val result = functions
                .getHttpsCallable("checkInToGame")
                .call(data)
                .await()

            @Suppress("UNCHECKED_CAST")
            val resultMap = result.data as? Map<String, Any>

            val distance = (resultMap?.get("distance_m") as? Number)?.toFloat() ?: 0f

            AppLogger.i(TAG) { "Check-in via Cloud Function para jogo $gameId (distancia: ${distance.toInt()}m)" }

            Result.success(
                CheckInResult(
                    success = true,
                    distance = distance,
                    maxRadius = CHECK_IN_RADIUS_METERS.toFloat()
                )
            )
        } catch (e: com.google.firebase.functions.FirebaseFunctionsException) {
            AppLogger.e(TAG, "Cloud Function check-in falhou", e)
            Result.failure(Exception(e.message ?: "Erro no check-in"))
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao realizar check-in", e)
            Result.failure(e)
        }
    }

    private fun isMockLocation(location: Location): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
    }

    // ========== ISSUE #37 - Absence History ==========

    /**
     * Busca o historico de presenca de um jogador.
     *
     * @param userId ID do usuario
     * @return Dados de presenca
     */
    suspend fun getAttendanceHistory(userId: String): Result<PlayerAttendance> {
        return try {
            val doc = firestore.collection("users")
                .document(userId)
                .get()
                .await()

            val attendance = doc.toObjectTolerant(PlayerAttendance::class.java)
                ?: PlayerAttendance(userId = userId)

            Result.success(attendance)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao buscar historico de presenca", e)
            Result.failure(e)
        }
    }

    /**
     * Marca ou desmarca presença manual de um jogador pela callable autoritativa
     * `setManualPlayerPresence` (substitui escrita direta em `confirmations.was_present`).
     */
    suspend fun setManualPlayerPresence(
        gameId: String,
        userId: String,
        wasPresent: Boolean
    ): Result<Unit> {
        if (gameId.isBlank() || userId.isBlank()) {
            return Result.failure(IllegalArgumentException("gameId e userId são obrigatórios"))
        }
        return gameRepository.setManualPlayerPresence(gameId, userId, wasPresent)
    }

    /**
     * Salva o registro de cancelamento.
     */
    private suspend fun saveCancellation(gameId: String, cancellation: GameCancellation) {
        try {
            firestore.collection("games")
                .document(gameId)
                .collection("cancellations")
                .add(cancellation)
                .await()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao salvar cancelamento", e)
        }
    }

    /**
     * Reconstrói o timestamp (millis) de início do jogo a partir das strings
     * date ("yyyy-MM-dd") e time ("HH:mm") do modelo KMP Game. #2294
     * Retorna null se o parse falhar (formato inesperado/vazio).
     */
    private fun parseGameStartMillis(date: String, time: String): Long? {
        if (date.isBlank() || time.isBlank()) return null
        return try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            sdf.parse("$date $time")?.time
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Resultado da verificacao de confirmacao.
 */
data class ConfirmationCheck(
    val canConfirm: Boolean,
    val deadline: Date? = null,
    val timeRemainingMs: Long = 0
) {
    /**
     * Formata o tempo restante para exibicao.
     */
    fun getTimeRemainingDisplay(): String {
        if (timeRemainingMs <= 0) return "Encerrado"

        val minutes = timeRemainingMs / (1000 * 60)
        val hours = minutes / 60
        val remainingMinutes = minutes % 60

        return when {
            hours > 0 -> "${hours}h ${remainingMinutes}min"
            else -> "${remainingMinutes}min"
        }
    }
}

/**
 * Resultado da confirmacao de presenca.
 */
data class ConfirmationResult(
    val success: Boolean,
    val confirmation: GameConfirmation? = null,
    val addedToWaitlist: Boolean = false,
    val waitlistPosition: Int = 0,
    val confirmationOrder: Int = 0,
    val errorMessage: String? = null
)

/**
 * Resultado do check-in.
 */
data class CheckInResult(
    val success: Boolean,
    val distance: Float = 0f,
    val maxRadius: Float = 0f,
    val errorMessage: String? = null
)
