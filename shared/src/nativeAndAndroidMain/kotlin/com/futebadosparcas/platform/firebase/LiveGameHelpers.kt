package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.model.LivePlayerStats
import com.futebadosparcas.domain.model.PlayerPosition
import dev.gitlive.firebase.firestore.DocumentSnapshot

/**
 * Funções auxiliares para leitura de campos de LivePlayerStats.
 * Usado porque não podemos usar toObject() com modelos Android data.model no KMP.
 */

/**
 * Lê o número de gols de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getGoals(): Int = safeInt("goals") ?: 0

/**
 * Lê o número de gols contra (`own_goals`) de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getOwnGoals(): Int =
    safeInt("own_goals") ?: safeInt("ownGoals") ?: 0

/**
 * Lê o número de assistências de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getAssists(): Int = safeInt("assists") ?: 0

/**
 * Lê o número de defesas de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getSaves(): Int = safeInt("saves") ?: 0

/**
 * Lê o número de cartões amarelos de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getYellowCards(): Int =
    safeInt("yellow_cards") ?: safeInt("yellowCards") ?: 0

/**
 * Lê o número de cartões vermelhos de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getRedCards(): Int =
    safeInt("red_cards") ?: safeInt("redCards") ?: 0

/**
 * Lê a posição do jogador de um snapshot de forma segura.
 */
internal fun DocumentSnapshot.getPlayerPosition(): String =
    (tryGet<String>("position") ?: PlayerPosition.LINE.name)
        .trim()
        .ifEmpty { PlayerPosition.LINE.name }

/**
 * Verifica se um snapshot de live_player_stats existe.
 */
internal fun DocumentSnapshot.hasPlayerStats(): Boolean = exists

/**
 * Converte um snapshot de `live_player_stats` em [LivePlayerStats].
 */
internal fun DocumentSnapshot.toLivePlayerStatsOrNull(): LivePlayerStats? {
    if (!exists) return null
    return LivePlayerStats(
        id = id,
        gameId = tryGet<String>("game_id") ?: tryGet<String>("gameId") ?: "",
        playerId = tryGet<String>("player_id") ?: tryGet<String>("playerId") ?: "",
        playerName = tryGet<String>("player_name") ?: tryGet<String>("playerName") ?: "",
        teamId = tryGet<String>("team_id") ?: tryGet<String>("teamId") ?: "",
        position = getPlayerPosition(),
        goals = getGoals(),
        assists = getAssists(),
        saves = getSaves(),
        yellowCards = getYellowCards(),
        redCards = getRedCards(),
        isPlaying = tryGet<Boolean>("is_playing") ?: tryGet<Boolean>("isPlaying") ?: true,
        ownGoals = getOwnGoals()
    )
}
