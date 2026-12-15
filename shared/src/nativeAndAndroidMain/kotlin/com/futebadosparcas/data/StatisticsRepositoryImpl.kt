package com.futebadosparcas.data

import com.futebadosparcas.domain.firestore.GameDateTimeParser
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.Statistics
import com.futebadosparcas.domain.model.XpLog
import com.futebadosparcas.domain.repository.GameResult
import com.futebadosparcas.domain.repository.RankingOrderBy
import com.futebadosparcas.domain.repository.StatisticsRepository
import com.futebadosparcas.domain.util.FIRESTORE_WHERE_IN_LIMIT
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

/**
 * Implementacao Android do StatisticsRepository usando FirebaseDataSource.
 *
 * Esta implementacao fornece todas as operacoes de estatisticas necessarias
 * para o app, incluindo ranking, historico e atualizacao de estatisticas.
 */
class StatisticsRepositoryImpl(
    private val dataSource: FirebaseDataSource
) : StatisticsRepository {

    override suspend fun getMyStatistics(): Result<Statistics> {
        val userId = dataSource.getCurrentUserId()
            ?: return Result.failure(Exception("Usuario nao autenticado"))

        return getUserStatistics(userId)
    }

    override suspend fun getUserStatistics(userId: String): Result<Statistics> {
        return dataSource.getUserStatistics(userId)
    }

    override fun observeStatistics(userId: String): Flow<Statistics?> {
        return dataSource.getUserStatisticsFlow(userId)
            .map { result ->
                result.getOrNull()
            }
    }

    override suspend fun updateStatistics(
        userId: String,
        goals: Int,
        assists: Int,
        saves: Int,
        yellowCards: Int,
        redCards: Int,
        isBestPlayer: Boolean,
        isWorstPlayer: Boolean,
        hasBestGoal: Boolean,
        gameResult: GameResult
    ): Result<Statistics> {
        return try {
            // Buscar estatisticas atuais (propaga erro para nunca sobrescrever histórico com zeros)
            val currentStatsResult = dataSource.getUserStatistics(userId)
            if (currentStatsResult.isFailure) {
                return Result.failure(
                    currentStatsResult.exceptionOrNull() ?: Exception("Falha ao buscar estatisticas atuais")
                )
            }
            val currentStats = currentStatsResult.getOrNull() ?: Statistics(userId = userId)

            // Calcular novas estatisticas
            val updatedStats = currentStats.copy(
                totalGames = currentStats.totalGames + 1,
                totalGoals = currentStats.totalGoals + goals,
                totalAssists = currentStats.totalAssists + assists,
                totalSaves = currentStats.totalSaves + saves,
                yellowCards = currentStats.yellowCards + yellowCards,
                redCards = currentStats.redCards + redCards,
                totalWins = currentStats.totalWins + if (gameResult == GameResult.WIN) 1 else 0,
                totalLosses = currentStats.totalLosses + if (gameResult == GameResult.LOSS) 1 else 0,
                totalDraws = currentStats.totalDraws + if (gameResult == GameResult.DRAW) 1 else 0,
                mvpCount = currentStats.mvpCount + if (isBestPlayer) 1 else 0,
                worstPlayerCount = currentStats.worstPlayerCount + if (isWorstPlayer) 1 else 0,
                updatedAt = Clock.System.now().toEpochMilliseconds()
            )

            // Atualizar no Firestore
            val updates: Map<String, Any> = mapOf(
                "user_id" to userId,
                "total_games" to (updatedStats.totalGames ?: 0),
                "total_goals" to (updatedStats.totalGoals ?: 0),
                "total_assists" to (updatedStats.totalAssists ?: 0),
                "total_saves" to (updatedStats.totalSaves ?: 0),
                "yellow_cards" to (updatedStats.yellowCards ?: 0),
                "red_cards" to (updatedStats.redCards ?: 0),
                "total_wins" to (updatedStats.totalWins ?: 0),
                "total_losses" to (updatedStats.totalLosses ?: 0),
                "total_draws" to (updatedStats.totalDraws ?: 0),
                "mvp_count" to (updatedStats.mvpCount ?: 0),
                "best_gk_count" to (updatedStats.bestGkCount ?: 0),
                "worst_player_count" to (updatedStats.worstPlayerCount ?: 0),
                "updated_at" to (updatedStats.updatedAt ?: 0L)
            )

            val updateResult = dataSource.updateUserStatistics(userId, updates)
            if (updateResult.isSuccess) {
                Result.success(updatedStats)
            } else {
                Result.failure(updateResult.exceptionOrNull() ?: Exception("Falha ao atualizar estatisticas"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getTopScorers(limit: Int): Result<List<Statistics>> {
        return getGlobalRanking(RankingOrderBy.GOALS, limit)
    }

    override suspend fun getTopGoalkeepers(limit: Int): Result<List<Statistics>> {
        return try {
            dataSource.getStatisticsRanking("total_saves", limit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getBestPlayers(limit: Int): Result<List<Statistics>> {
        return getGlobalRanking(RankingOrderBy.MVP_COUNT, limit)
    }

    override suspend fun getGoalsHistory(userId: String): Result<Map<String, Int>> {
        return try {
            // Buscar jogos confirmados do usuario
            val confirmedGamesResult = dataSource.getConfirmedGamesForUser(userId)
            if (confirmedGamesResult.isFailure) {
                return Result.failure(
                    confirmedGamesResult.exceptionOrNull() ?: Exception("Falha ao buscar historico de gols")
                )
            }

            val games = confirmedGamesResult.getOrNull() ?: emptyList()

            val goalsHistory = buildLast6MonthsMap()
            val relevantGames = games.mapNotNull { game ->
                if (!game.isFinished() || game.isSoftDeleted) return@mapNotNull null
                val monthKey = resolveGameMonthKey(game) ?: return@mapNotNull null
                if (goalsHistory.containsKey(monthKey)) game.id to monthKey else null
            }

            if (relevantGames.isNotEmpty()) {
                coroutineScope {
                    relevantGames.chunked(FIRESTORE_WHERE_IN_LIMIT).forEach { batch ->
                        val batchGoals = batch.map { (gameId, monthKey) ->
                            async {
                                try {
                                    val confirmations = dataSource.getGameConfirmations(gameId).getOrNull() ?: emptyList()
                                    val userGoals = confirmations.find { it.userId == userId }?.goals ?: 0
                                    monthKey to userGoals
                                } catch (_: Exception) {
                                    monthKey to 0
                                }
                            }
                        }.awaitAll()

                        for ((monthKey, goals) in batchGoals) {
                            goalsHistory[monthKey] = (goalsHistory[monthKey] ?: 0) + goals
                        }
                    }
                }
            }

            Result.success(goalsHistory)
        } catch (e: Exception) {
            Result.success(buildLast6MonthsMap())
        }
    }

    /**
     * Constrói mapa "M/yyyy" -> 0 dos últimos 6 meses (cronológico).
     * Usa kotlinx.datetime para portabilidade Android+iOS.
     */
    private fun buildLast6MonthsMap(): LinkedHashMap<String, Int> {
        val zone = TimeZone.currentSystemDefault()
        val today: LocalDate = Clock.System.now().toLocalDateTime(zone).date
        val map = LinkedHashMap<String, Int>()
        for (offset in 5 downTo 0) {
            val d = today.minus(offset, DateTimeUnit.MONTH)
            map["${d.monthNumber}/${d.year}"] = 0
        }
        return map
    }

    private fun monthKeyFromEpochMs(epochMs: Long): String {
        val zone = TimeZone.currentSystemDefault()
        val ldt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(zone)
        return "${ldt.monthNumber}/${ldt.year}"
    }

    private fun resolveGameMonthKey(game: Game): String? {
        val normalizedDate = GameDateTimeParser.normalizeDate(game.date)
        if (normalizedDate != null) {
            val parts = normalizedDate.split("-")
            val year = parts[0].toIntOrNull()
            val month = parts[1].toIntOrNull()
            if (year != null && month != null) return "$month/$year"
        }
        return game.createdAt?.let { monthKeyFromEpochMs(it) }
    }

    override suspend fun getXpHistory(userId: String, limit: Int): Result<List<XpLog>> {
        return dataSource.getUserXpLogs(userId, limit)
    }

    override suspend fun saveXpLog(xpLog: XpLog): Result<Unit> {
        return try {
            dataSource.createXpLog(xpLog).map { Unit }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getGlobalRanking(
        orderBy: RankingOrderBy,
        limit: Int
    ): Result<List<Statistics>> {
        return try {
            // Mapear enum para campo do Firestore
            val orderByField = when (orderBy) {
                RankingOrderBy.GOALS -> "total_goals"
                RankingOrderBy.ASSISTS -> "total_assists"
                RankingOrderBy.GAMES -> "total_games"
                RankingOrderBy.WINS -> "total_wins"
                RankingOrderBy.MVP_COUNT -> "mvp_count"
                RankingOrderBy.WIN_RATE -> "total_wins" // Ordenar por wins, calcular rate no app
            }

            dataSource.getStatisticsRanking(orderByField, limit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
