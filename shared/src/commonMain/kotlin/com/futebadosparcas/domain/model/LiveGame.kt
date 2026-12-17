package com.futebadosparcas.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Constantes canônicas de estado do cronômetro ao vivo.
 */
object LiveClockStatus {
    const val RUNNING = "RUNNING"
    const val PAUSED = "PAUSED"
}

/**
 * Constantes canônicas de período de uma partida ao vivo.
 */
object LiveGamePeriod {
    const val FIRST_HALF = "1ST_HALF"
    const val HALFTIME = "HALFTIME"
    const val SECOND_HALF = "2ND_HALF"
    const val EXTRA = "EXTRA"
}

/**
 * Emojis permitidos pelas `firestore.rules` (`isValidReactionMapShape` / `isOwnReactionOnlyChange`).
 */
val LIVE_REACTION_EMOJIS: List<String> = listOf(
    "🔥",
    "😂",
    "👏",
    "😡",
    "💀",
    "🤡",
    "👑",
    "⚽"
)

/**
 * Placar e estado do cronômetro ao vivo de um jogo.
 *
 * #3942: o backend grava o placar por time no mapa canônico `scores`
 * (chave = teamId, valor = gols), suportando jogos de 2 a 4 times. Os
 * campos legados `team1_*`/`team2_*` permanecem em dual-write durante a
 * transição para que leitores não atualizados continuem funcionando em
 * jogos de 2 times. Leitores novos devem preferir [scores] e usar os
 * campos legados apenas como fallback quando `scores` estiver vazio.
 */
@Serializable
data class LiveScore(
    val id: String = "",
    @SerialName("game_id") val gameId: String = "",
    @SerialName("scores") val scores: Map<String, Int> = emptyMap(),
    @SerialName("team1_id") val team1Id: String = "",
    @SerialName("team1_score") val team1Score: Int = 0,
    @SerialName("team2_id") val team2Id: String = "",
    @SerialName("team2_score") val team2Score: Int = 0,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("finished_at") val finishedAt: Long? = null,
    @SerialName("clock_status") val clockStatus: String = LiveClockStatus.RUNNING,
    val period: String = LiveGamePeriod.FIRST_HALF,
    @SerialName("accumulated_seconds") val accumulatedSeconds: Long = 0L,
    @SerialName("period_started_at") val periodStartedAt: Long? = null,
    @SerialName("stoppage_minutes") val stoppageMinutes: Int = 0,
    @SerialName("round_number") val roundNumber: Int = 1
)

/**
 * Resultado retornado pela callable `controlLiveGameClock`.
 */
@Serializable
data class LiveClockControlResult(
    @SerialName("clockStatus") val clockStatus: String = LiveClockStatus.RUNNING,
    val period: String = LiveGamePeriod.FIRST_HALF,
    @SerialName("accumulatedSeconds") val accumulatedSeconds: Long = 0L,
    @SerialName("stoppageMinutes") val stoppageMinutes: Int = 0,
    @SerialName("roundNumber") val roundNumber: Int = 1,
    @SerialName("serverNowMs") val serverNowMs: Long = 0L
)

/**
 * Evento de jogo (gol, gol contra, assistencia, cartao, etc).
 */
@Serializable
data class GameEvent(
    val id: String = "",
    @SerialName("game_id") val gameId: String = "",
    @SerialName("event_type") val eventType: String = GameEventType.GOAL.name,
    @SerialName("player_id") val playerId: String = "",
    @SerialName("player_name") val playerName: String = "",
    @SerialName("team_id") val teamId: String = "",
    @SerialName("assisted_by_id") val assistedById: String? = null,
    @SerialName("assisted_by_name") val assistedByName: String? = null,
    val minute: Int = 0,
    @SerialName("created_by") val createdBy: String = "",
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("beneficiary_team_id") val beneficiaryTeamId: String? = null,
    val reactions: Map<String, List<String>> = emptyMap()
) {
    fun getEventTypeEnum(): GameEventType = GameEventType.fromString(eventType)
}

/**
 * Tipos de eventos em um jogo.
 */
@Serializable
enum class GameEventType {
    GOAL,          // Gol
    OWN_GOAL,      // Gol contra
    ASSIST,        // Assistencia
    SAVE,          // Defesa de goleiro
    YELLOW_CARD,   // Cartao amarelo
    RED_CARD,      // Cartao vermelho
    SUBSTITUTION,  // Substituicao
    PERIOD_START,  // Inicio de periodo
    PERIOD_END,    // Fim de periodo
    GAME_END;      // Fim do jogo

    companion object {
        fun fromString(raw: String?): GameEventType {
            val normalized = raw?.trim()?.uppercase() ?: return GOAL
            return entries.find { it.name == normalized } ?: GOAL
        }
    }
}

/**
 * Estatisticas ao vivo do jogador no jogo.
 */
@Serializable
data class LivePlayerStats(
    val id: String = "",
    @SerialName("game_id") val gameId: String = "",
    @SerialName("player_id") val playerId: String = "",
    @SerialName("player_name") val playerName: String = "",
    @SerialName("team_id") val teamId: String = "",
    val position: String = PlayerPosition.LINE.name,
    val goals: Int = 0,
    val assists: Int = 0,
    val saves: Int = 0,
    @SerialName("yellow_cards") val yellowCards: Int = 0,
    @SerialName("red_cards") val redCards: Int = 0,
    @SerialName("is_playing") val isPlaying: Boolean = true,
    @SerialName("own_goals") val ownGoals: Int = 0
)

/**
 * Calculadora pura e sem drift para cronômetro de jogo ao vivo (Jogo Ao Vivo 2027).
 *
 * Nunca produz tempo negativo mesmo quando o relógio local do dispositivo está
 * adiantado ou atrasado em relação ao servidor (`coerceAtLeast(0L)`).
 */
object LiveClockCalculator {

    const val MAX_LIVE_MINUTE: Int = 300

    /**
     * Calcula o tempo total decorrido em segundos (`>= 0L`).
     *
     * - Se `clockStatus == "PAUSED"`, retorna `accumulatedSeconds.coerceAtLeast(0L)`.
     * - Se `clockStatus == "RUNNING"` (ou valor legado/desconhecido), soma
     *   `accumulatedSeconds + max(0, (nowEpochMs + serverOffsetMs - (periodStartedAt ?: startedAt)) / 1000)`.
     */
    fun elapsedSeconds(
        score: LiveScore?,
        nowEpochMs: Long,
        serverOffsetMs: Long = 0L
    ): Long {
        if (score == null) return 0L
        val baseAccumulated = score.accumulatedSeconds.coerceAtLeast(0L)
        if (score.clockStatus.trim().equals(LiveClockStatus.PAUSED, ignoreCase = true)) {
            return baseAccumulated
        }
        val anchorMs = score.periodStartedAt ?: score.startedAt ?: return baseAccumulated
        if (anchorMs <= 0L) return baseAccumulated

        val serverNowMs = nowEpochMs + serverOffsetMs
        val effectiveNowMs = score.finishedAt
            ?.takeIf { it > 0L }
            ?.let { minOf(serverNowMs, it) }
            ?: serverNowMs

        val deltaMs = (effectiveNowMs - anchorMs).coerceAtLeast(0L)
        return (baseAccumulated + (deltaMs / 1_000L)).coerceAtLeast(0L)
    }

    /**
     * Calcula o minuto atual da partida limitado ao intervalo válido `0..300`
     * aceito pela callable `submitLiveGameEvent`.
     */
    fun currentMinute(
        score: LiveScore?,
        nowEpochMs: Long,
        serverOffsetMs: Long = 0L
    ): Int = currentMinute(elapsedSeconds(score, nowEpochMs, serverOffsetMs))

    /**
     * Converte segundos decorridos para minuto inteiro no intervalo `0..300`.
     */
    fun currentMinute(elapsedSeconds: Long): Int =
        (elapsedSeconds.coerceAtLeast(0L) / 60L)
            .coerceIn(0L, MAX_LIVE_MINUTE.toLong())
            .toInt()

    /**
     * Formata apenas `MM:SS` (ex.: `"00:00"`, `"09:05"`, `"45:00"`, `"105:12"`),
     * garantindo que segundos negativos jamais ocorram (`00:-5` impossível).
     */
    fun formatMmSs(elapsedSeconds: Long): String {
        val safeSeconds = elapsedSeconds.coerceAtLeast(0L)
        val minutes = safeSeconds / 60L
        val seconds = safeSeconds % 60L
        val mm = minutes.toString().padStart(2, '0')
        val ss = seconds.toString().padStart(2, '0')
        return "$mm:$ss"
    }

    /**
     * Retorna o sufixo de acréscimos (`"+N'"`) quando `stoppageMinutes > 0`, ou `null`.
     */
    fun formatStoppage(stoppageMinutes: Int): String? =
        if (stoppageMinutes > 0) "+${stoppageMinutes}'" else null

    /**
     * Formata o relógio completo em `MM:SS` ou `MM:SS +N'` quando há acréscimos.
     */
    fun formatClock(elapsedSeconds: Long, stoppageMinutes: Int = 0): String {
        val base = formatMmSs(elapsedSeconds)
        val stoppage = formatStoppage(stoppageMinutes)
        return if (stoppage != null) "$base $stoppage" else base
    }

    /**
     * Formata o relógio completo a partir de um [LiveScore].
     */
    fun formatClock(
        score: LiveScore?,
        nowEpochMs: Long,
        serverOffsetMs: Long = 0L
    ): String {
        val elapsed = elapsedSeconds(score, nowEpochMs, serverOffsetMs)
        val stoppage = score?.stoppageMinutes ?: 0
        return formatClock(elapsed, stoppage)
    }

    /**
     * Retorna o rótulo amigável em PT-BR para o período atual da partida.
     */
    fun formatPeriod(period: String?): String = when (period?.trim()?.uppercase()) {
        LiveGamePeriod.FIRST_HALF -> "1º Tempo"
        LiveGamePeriod.HALFTIME -> "Intervalo"
        LiveGamePeriod.SECOND_HALF -> "2º Tempo"
        LiveGamePeriod.EXTRA -> "Prorrogação"
        else -> "1º Tempo"
    }

    /**
     * Calcula o próximo mapa de reações compatível com `isOwnReactionOnlyChange` das
     * `firestore.rules` (apenas emojis permitidos, no máximo 1 reação por usuário
     * em todo o mapa, sem listas vazias residuais).
     */
    fun toggleUserReaction(
        current: Map<String, List<String>>,
        userId: String,
        emoji: String
    ): Map<String, List<String>> {
        val trimmedUid = userId.trim()
        require(trimmedUid.isNotEmpty()) { "userId não pode ser vazio" }
        require(emoji in LIVE_REACTION_EMOJIS) { "Reação inválida: $emoji" }

        val alreadySelected = current[emoji]?.contains(trimmedUid) == true
        return buildMap {
            for (allowedEmoji in LIVE_REACTION_EMOJIS) {
                val filteredUsers = current[allowedEmoji]
                    .orEmpty()
                    .asSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != trimmedUid }
                    .distinct()
                    .toMutableList()
                if (allowedEmoji == emoji && !alreadySelected) {
                    filteredUsers.add(trimmedUid)
                }
                if (filteredUsers.isNotEmpty()) {
                    put(allowedEmoji, filteredUsers.toList())
                }
            }
        }
    }
}
