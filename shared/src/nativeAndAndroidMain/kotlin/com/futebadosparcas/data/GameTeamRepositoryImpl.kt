package com.futebadosparcas.data

import com.futebadosparcas.domain.ai.BalancedDrawAlgorithm
import com.futebadosparcas.domain.ai.DrawStrategy
import com.futebadosparcas.domain.ai.PlayerForBalancing
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.LevelTable
import com.futebadosparcas.domain.model.PlayerPosition
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.repository.GameConfirmationRepository
import com.futebadosparcas.domain.repository.GameTeamRepository
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.platform.firebase.getStringList
import com.futebadosparcas.platform.firebase.safeInt
import com.futebadosparcas.platform.firebase.tryGet
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.firestore.FieldPath
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.firestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Implementação compartilhada (Android+iOS) do GameTeamRepository.
 *
 * Usa GitLive Firebase Kotlin SDK (cross-platform).
 */
class GameTeamRepositoryImpl(
    private val firebaseDataSource: FirebaseDataSource,
    private val confirmationRepository: GameConfirmationRepository
) : GameTeamRepository {

    private val firestore = Firebase.firestore
    private val teamsCollection = firestore.collection("teams")
    private val gamesCollection = firestore.collection("games")

    /**
     * Gera e persiste `numberOfTeams` times para um jogo no Firestore.
     *
     * ### Algoritmo: Sorteio Aleatório Estratificado por Posição (Round-Robin)
     * 1. Goleiros (`position == "GOALKEEPER"`) são distribuídos em round-robin
     *    (`index % numberOfTeams`) para garantir no máximo 1 goleiro de diferença entre times.
     * 2. Jogadores de linha (`position != "GOALKEEPER"`) são embaralhados aleatoriamente
     *    (`shuffled()`) e distribuídos em round-robin (`index % numberOfTeams`).
     */
    override suspend fun generateTeams(
        gameId: String,
        numberOfTeams: Int,
        balanceTeams: Boolean
    ): Result<List<Team>> {
        return try {
            // P1 #12: Limit 10 — maximo realista de times por jogo
            val existingTeamsSnapshot = teamsCollection
                .where { "game_id" equalTo gameId }
                .limit(10)
                .get()

            val confirmationsResult = confirmationRepository.getGameConfirmations(gameId)
            if (confirmationsResult.isFailure) {
                return Result.failure(
                    confirmationsResult.exceptionOrNull() ?: Exception("Erro ao buscar confirmações")
                )
            }
            val allPlayers = confirmationsResult.getOrNull() ?: emptyList()
            // Fix Bug B1: filtrar apenas confirmados
            val confirmedPlayers = allPlayers.filter {
                it.getStatusEnum() == ConfirmationStatus.CONFIRMED
            }

            val teamPlayerLists: List<MutableList<String>> = if (balanceTeams) {
                val balancingPlayers = confirmedPlayers.map { conf ->
                    val pos = if (conf.position.equals("GOALKEEPER", ignoreCase = true)) {
                        PlayerPosition.GOALKEEPER
                    } else {
                        PlayerPosition.LINE
                    }
                    val level = LevelTable.getLevelForXp(conf.xpEarned.toLong()).toFloat()
                    PlayerForBalancing(
                        id = conf.userId,
                        name = conf.getDisplayName(),
                        position = pos,
                        attackSkill = level,
                        midfieldSkill = level,
                        defenseSkill = level,
                        goalkeeperSkill = level,
                        overallRating = level
                    )
                }
                val drawResult = BalancedDrawAlgorithm.balance(
                    players = balancingPlayers,
                    numberOfTeams = numberOfTeams,
                    strategy = DrawStrategy.SNAKE_DRAFT
                )
                drawResult.teams.map { it.players.map { p -> p.id }.toMutableList() }
            } else {
                val lists = List(numberOfTeams) { mutableListOf<String>() }
                val goalkeepers = confirmedPlayers.filter { it.position == "GOALKEEPER" }
                goalkeepers.forEachIndexed { index, gk ->
                    lists[index % numberOfTeams].add(gk.userId)
                }
                val fieldPlayers = confirmedPlayers.filter { it.position != "GOALKEEPER" }.shuffled()
                fieldPlayers.forEachIndexed { index, player ->
                    lists[index % numberOfTeams].add(player.userId)
                }
                lists
            }

            val teamColors = listOf("#58CC02", "#FF9600", "#1CB0F6", "#FF4B4B", "#FFD600", "#CE82FF")
            val teams = mutableListOf<Team>()

            firestore.batch().apply {
                // Deletes
                existingTeamsSnapshot.documents.forEach { doc ->
                    delete(doc.reference)
                }
                // Creates
                teamPlayerLists.forEachIndexed { index, playerIds ->
                    val newDocRef = teamsCollection.document
                    val teamName = "Time ${index + 1}"
                    val color = teamColors.getOrElse(index) { "#58CC02" }
                    val newTeam = Team(
                        id = newDocRef.id,
                        gameId = gameId,
                        name = teamName,
                        color = color,
                        playerIds = playerIds
                    )
                    set(
                        documentRef = newDocRef,
                        data = mapOf(
                            "id" to newTeam.id,
                            "game_id" to newTeam.gameId,
                            "name" to newTeam.name,
                            "color" to newTeam.color,
                            "player_ids" to newTeam.playerIds,
                            "score" to 0,
                            "created_at" to FieldValue.serverTimestamp,
                            "updated_at" to FieldValue.serverTimestamp
                        )
                    )
                    teams.add(newTeam)
                }
            }.commit()

            // Sync denormalized team names to Game
            if (teams.size >= 2) {
                val sortedTeams = teams.sortedBy { it.name }
                gamesCollection.document(gameId).update(
                    mapOf(
                        "team1_name" to sortedTeams[0].name,
                        "team2_name" to sortedTeams[1].name
                    )
                )
            }

            Result.success(teams)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // #4629: ordem pelo id do documento, a mesma que o servidor usa para time 1 e time 2
    // (startGameLifecycle e finalTeamScores); sem isso a ordem dependia do padrão do Firestore.
    override suspend fun getGameTeams(gameId: String): Result<List<Team>> {
        return try {
            val snapshot = teamsCollection
                .where { "game_id" equalTo gameId }
                .orderBy(FieldPath.documentId)
                .limit(10)
                .get()

            val teams = snapshot.documents.mapNotNull { doc -> docToTeam(doc.id, doc) }
            Result.success(teams)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun getGameTeamsFlow(gameId: String): Flow<Result<List<Team>>> = flow {
        teamsCollection
            .where { "game_id" equalTo gameId }
            .orderBy(FieldPath.documentId)
            .limit(10)
            .snapshots
            .catch { e -> emit(Result.failure(e)) }
            .collect { snap ->
                val teams = snap.documents.mapNotNull { doc -> docToTeam(doc.id, doc) }
                emit(Result.success(teams))
            }
    }

    override suspend fun clearGameTeams(gameId: String): Result<Unit> {
        return try {
            val snapshot = teamsCollection
                .where { "game_id" equalTo gameId }
                .limit(10)
                .get()

            firestore.batch().apply {
                snapshot.documents.forEach { doc -> delete(doc.reference) }
            }.commit()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateTeams(teams: List<Team>): Result<Unit> {
        return try {
            val gameIds = teams.map { it.gameId }.filter { it.isNotBlank() }.distinct()
            val existingIds = if (gameIds.size == 1) {
                teamsCollection
                    .where { "game_id" equalTo gameIds.first() }
                    .limit(20)
                    .get()
                    .documents
                    .map { it.id }
                    .toSet()
            } else {
                emptySet()
            }

            firestore.batch().apply {
                teams.forEach { team ->
                    val teamRef = if (team.id.isNotBlank()) teamsCollection.document(team.id) else teamsCollection.document
                    if (team.id.isNotBlank() && team.id in existingIds) {
                        update(
                            documentRef = teamRef,
                            data = mapOf(
                                "name" to team.name,
                                "color" to team.color,
                                "player_ids" to team.playerIds,
                                "score" to team.score,
                                "updated_at" to FieldValue.serverTimestamp
                            )
                        )
                    } else {
                        set(
                            documentRef = teamRef,
                            data = mapOf(
                                "id" to teamRef.id,
                                "game_id" to team.gameId,
                                "name" to team.name,
                                "color" to team.color,
                                "player_ids" to team.playerIds,
                                "score" to 0,
                                "created_at" to FieldValue.serverTimestamp,
                                "updated_at" to FieldValue.serverTimestamp
                            )
                        )
                    }
                }
            }.commit()

            // Sync denormalized team names ao Game (quando todos do mesmo jogo)
            if (gameIds.size == 1 && teams.size >= 2) {
                val gameId = gameIds.first()
                val sortedTeams = teams.sortedBy { it.name }
                gamesCollection.document(gameId).update(
                    mapOf(
                        "team1_name" to sortedTeams[0].name,
                        "team2_name" to sortedTeams[1].name
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun docToTeam(
        id: String,
        doc: dev.gitlive.firebase.firestore.DocumentSnapshot,
    ): Team? {
        return try {
            Team(
                id = id,
                gameId = doc.tryGet<String>("game_id") ?: doc.tryGet<String>("gameId") ?: "",
                name = doc.tryGet<String>("name") ?: "",
                color = doc.tryGet<String>("color") ?: "",
                playerIds = doc.getStringList("player_ids") ?: doc.getStringList("playerIds") ?: emptyList(),
                score = doc.safeInt("score") ?: 0
            )
        } catch (_: Exception) {
            null
        }
    }
}
