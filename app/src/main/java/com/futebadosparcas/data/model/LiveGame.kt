package com.futebadosparcas.data.model

import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp
import java.util.Date

// Modelo para o placar do jogo ao vivo
//
// #3942: o backend grava o placar por time no mapa `scores` (2-4 times).
// `scores` é populado apenas via mapper (KMP -> Android); em leitura direta
// pelo Firestore SDK o campo é ignorado (@IgnoreExtraProperties + val sem
// setter), caindo nos campos legados team1/team2 — compatível e seguro.
@IgnoreExtraProperties
data class LiveGameScore(
    @DocumentId
    var id: String = "",
    @get:PropertyName("game_id")
    @set:PropertyName("game_id")
    var gameId: String = "",
    val scores: Map<String, Int> = emptyMap(),
    @get:PropertyName("team1_id")
    @set:PropertyName("team1_id")
    var team1Id: String = "",
    @get:PropertyName("team1_score")
    @set:PropertyName("team1_score")
    var team1Score: Int = 0,
    @get:PropertyName("team2_id")
    @set:PropertyName("team2_id")
    var team2Id: String = "",
    @get:PropertyName("team2_score")
    @set:PropertyName("team2_score")
    var team2Score: Int = 0,
    @get:PropertyName("owner_id")
    @set:PropertyName("owner_id")
    var ownerId: String = "",
    @get:PropertyName("started_at")
    @set:PropertyName("started_at")
    // Sem @ServerTimestamp: `started_at` é a hora do evento/derivacao, escrita com
    // FieldValue.serverTimestamp() no ponto de criacao; com a anotacao valendo,
    // qualquer set(modelo) posterior sobrescreveria a data (#4592).
    var startedAt: Date? = null,
    @get:PropertyName("finished_at")
    @set:PropertyName("finished_at")
    var finishedAt: Date? = null,
    @get:PropertyName("clock_status")
    @set:PropertyName("clock_status")
    var clockStatus: String = "RUNNING",
    @get:PropertyName("period")
    @set:PropertyName("period")
    var period: String = "1ST_HALF",
    @get:PropertyName("accumulated_seconds")
    @set:PropertyName("accumulated_seconds")
    var accumulatedSeconds: Long = 0L,
    @get:PropertyName("period_started_at")
    @set:PropertyName("period_started_at")
    var periodStartedAt: Date? = null,
    @get:PropertyName("stoppage_minutes")
    @set:PropertyName("stoppage_minutes")
    var stoppageMinutes: Int = 0,
    @get:PropertyName("round_number")
    @set:PropertyName("round_number")
    var roundNumber: Int = 1
) {
    constructor() : this(id = "")
}

// Eventos do jogo (gols, assistencias, cartoes)
@IgnoreExtraProperties
data class GameEvent(
    @DocumentId
    var id: String = "",
    @get:PropertyName("game_id")
    @set:PropertyName("game_id")
    var gameId: String = "",
    @get:PropertyName("type")
    @set:PropertyName("type")
    var eventType: String = GameEventType.GOAL.name,
    @get:PropertyName("player_id")
    @set:PropertyName("player_id")
    var playerId: String = "",
    @get:PropertyName("player_name")
    @set:PropertyName("player_name")
    var playerName: String = "",
    @get:PropertyName("team_id")
    @set:PropertyName("team_id")
    var teamId: String = "",
    @get:PropertyName("assisted_by_id")
    @set:PropertyName("assisted_by_id")
    var assistedById: String? = null,
    @get:PropertyName("assisted_by_name")
    @set:PropertyName("assisted_by_name")
    var assistedByName: String? = null,
    @get:PropertyName("minute")
    @set:PropertyName("minute")
    var minute: Int = 0,
    @get:PropertyName("created_by")
    @set:PropertyName("created_by")
    var createdBy: String = "",
    @get:ServerTimestamp
    @get:PropertyName("created_at")
    @set:PropertyName("created_at")
    var createdAt: Date? = null,
    @get:PropertyName("beneficiary_team_id")
    @set:PropertyName("beneficiary_team_id")
    var beneficiaryTeamId: String? = null,
    val reactions: Map<String, List<String>> = emptyMap()
) {
    constructor() : this(id = "")

    @Exclude
    fun getEventTypeEnum(): GameEventType = try {
        GameEventType.valueOf(eventType)
    } catch (e: Exception) {
        GameEventType.GOAL
    }
}

enum class GameEventType {
    GOAL,          // Gol
    OWN_GOAL,      // Gol contra
    ASSIST,        // Assistencia
    SAVE,          // Defesa de goleiro
    YELLOW_CARD,   // Cartao amarelo
    RED_CARD,      // Cartao vermelho
    SUBSTITUTION   // Substituicao
}

// Estatisticas ao vivo do jogador no jogo
@IgnoreExtraProperties
data class LivePlayerStats(
    @DocumentId
    var id: String = "",
    @get:PropertyName("game_id")
    @set:PropertyName("game_id")
    var gameId: String = "",
    @get:PropertyName("player_id")
    @set:PropertyName("player_id")
    var playerId: String = "",
    @get:PropertyName("player_name")
    @set:PropertyName("player_name")
    var playerName: String = "",
    @get:PropertyName("team_id")
    @set:PropertyName("team_id")
    var teamId: String = "",
    @get:PropertyName("position")
    @set:PropertyName("position")
    var position: String = PlayerPosition.FIELD.name,
    val goals: Int = 0,
    val assists: Int = 0,
    val saves: Int = 0,
    @get:PropertyName("yellow_cards")
    @set:PropertyName("yellow_cards")
    var yellowCards: Int = 0,
    @get:PropertyName("red_cards")
    @set:PropertyName("red_cards")
    var redCards: Int = 0,
    @get:PropertyName("is_playing")
    @set:PropertyName("is_playing")
    var isPlaying: Boolean = true,
    @get:PropertyName("own_goals")
    @set:PropertyName("own_goals")
    var ownGoals: Int = 0
) {
    constructor() : this(id = "")

    @Exclude
    fun getPositionEnum(): PlayerPosition = try {
        PlayerPosition.valueOf(position)
    } catch (e: Exception) {
        PlayerPosition.FIELD
    }
}
