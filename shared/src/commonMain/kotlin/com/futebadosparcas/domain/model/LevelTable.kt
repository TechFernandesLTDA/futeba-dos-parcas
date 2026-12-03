package com.futebadosparcas.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.concurrent.Volatile

/**
 * Definição de um nível.
 *
 * Inclui uma frase inspiradora para cada nível.
 */
@Serializable
data class LevelDefinition(
    val level: Int,
    @SerialName("xp_required") val xpRequired: Long,
    val name: String,
    val phrase: String = ""
)

/**
 * Frases inspiradoras para cada nível (0-20).
 */
private val levelPhrases = mapOf(
    0 to "Toda jornada começa com o primeiro passo. Vamos lá!",
    1 to "O começo da sua lendária caminhada no futebol.",
    2 to "A prática leva à perfeição. Continue assim!",
    3 to "Cada jogo é uma nova oportunidade de brilhar.",
    4 to "Sua evolução está impressionante. Continue firme!",
    5 to "Você está se tornando um jogador temido.",
    6 to "A profissionalização do seu jogo está completa.",
    7 to "Seu talento já não pode mais ser ignorado.",
    8 to "Mestre das peladas, respeitado por todos.",
    9 to "Seu nome já está escrito na história do grupo.",
    10 to "A imortalidade no futebol começa aqui.",
    11 to "Nenhuma barreira pode deter sua evolução.",
    12 to "Técnica apurada, visão de jogo incomparável.",
    13 to "O campo é o seu palco, e você brilha.",
    14 to "Genialidade pura em cada toque na bola.",
    15 to "Um mago com a bola nos pés.",
    16 to "Lenda viva do futebol amador.",
    17 to "Rei do drible, mestre da finalização.",
    18 to "O melhor do mundo em sua época.",
    19 to "Incomparável, extraordinário, o puro gênio.",
    20 to "O Rei do Futebol. O Deus dos Deuses."
)

/**
 * Tabela de níveis e XP necessário.
 *
 * Source of truth: shared/xp-constants.json — keep in sync
 *
 * Progresso:
 * - Níveis 0-10: ~1,5 anos para jogador que joga 1x/sem (~78 jogos)
 * - Níveis 11-20: ~1,5 anos adicionais (mais ~78 jogos)
 * - Nível 20: Pelé, a maior honra do futebol
 *
 * Suporta configuração dinâmica via Firebase Remote Config ou Firestore.
 * Se nenhuma configuração for fornecida, usa valores padrão.
 */
object LevelTable {
    /**
     * Níveis padrão (fallback se não houver configuração).
     * Total de 20 níveis, sendo o nível 20 dedicado a Pelé.
     */
    private val defaultLevels = listOf(
        // FASE 1: Iniciante (0-10) - ~1,5 anos jogando 1x/sem
        LevelDefinition(0, 0L, "Novato", levelPhrases.getValue(0)),
        LevelDefinition(1, 100L, "Iniciante", levelPhrases.getValue(1)),
        LevelDefinition(2, 350L, "Amador", levelPhrases.getValue(2)),
        LevelDefinition(3, 850L, "Regular", levelPhrases.getValue(3)),
        LevelDefinition(4, 1850L, "Experiente", levelPhrases.getValue(4)),
        LevelDefinition(5, 3850L, "Habilidoso", levelPhrases.getValue(5)),
        LevelDefinition(6, 7350L, "Profissional", levelPhrases.getValue(6)),
        LevelDefinition(7, 12850L, "Expert", levelPhrases.getValue(7)),
        LevelDefinition(8, 20850L, "Mestre", levelPhrases.getValue(8)),
        LevelDefinition(9, 32850L, "Lenda", levelPhrases.getValue(9)),
        LevelDefinition(10, 52850L, "Imortal", levelPhrases.getValue(10)),

        // FASE 2: Lendas do Futebol (11-20) - ~1,5 anos adicionais
        // Níveis 11-20 usam o mesmo badge do Imortal (nível 10)
        // Nomes em ordem crescente de fama, culminando com Pelé
        LevelDefinition(11, 75000L, "Garrincha", levelPhrases.getValue(11)),
        LevelDefinition(12, 100000L, "Zico", levelPhrases.getValue(12)),
        LevelDefinition(13, 128000L, "Cruyff", levelPhrases.getValue(13)),
        LevelDefinition(14, 160000L, "Beckham", levelPhrases.getValue(14)),
        LevelDefinition(15, 198000L, "Ronaldinho", levelPhrases.getValue(15)),
        LevelDefinition(16, 242000L, "Ronaldo Fenômeno", levelPhrases.getValue(16)),
        LevelDefinition(17, 295000L, "Messi", levelPhrases.getValue(17)),
        LevelDefinition(18, 360000L, "Cristiano Ronaldo", levelPhrases.getValue(18)),
        LevelDefinition(19, 440000L, "Diego Maradona", levelPhrases.getValue(19)),
        LevelDefinition(20, 528500L, "Pelé", levelPhrases.getValue(20))
    )

    /**
     * Snapshot imutável e indexado dos níveis em uso.
     *
     * Mantém o array de XP para busca binária e um mapa level -> definição
     * para lookup O(1). Substituído atomicamente em configure()/reset().
     */
    private class Snapshot(val levels: List<LevelDefinition>) {
        val xpThresholds: LongArray = LongArray(levels.size) { levels[it].xpRequired }
        val byLevel: Map<Int, LevelDefinition> = levels.associateBy { it.level }
        val maxLevel: Int = levels.maxOfOrNull { it.level } ?: 0
        val lastXp: Long = levels.lastOrNull()?.xpRequired ?: 0L
    }

    private val defaultSnapshot = Snapshot(defaultLevels)

    /**
     * Snapshot atual (configurado ou padrão).
     */
    @Volatile
    private var snapshot: Snapshot = defaultSnapshot

    /**
     * Retorna a lista de níveis atualmente em uso.
     */
    val levels: List<LevelDefinition>
        get() = snapshot.levels

    /**
     * Configura os níveis a partir de uma fonte externa.
     *
     * @param newLevels Lista de definições de nível. Deve estar ordenada por level.
     * @return true se a configuração foi aplicada com sucesso
     */
    fun configure(newLevels: List<LevelDefinition>): Boolean {
        if (newLevels.isEmpty()) return false

        // Validar que os níveis estão ordenados corretamente
        val sorted = newLevels.sortedBy { it.level }
        if (sorted.first().level != 0) return false

        // Validar que XP é crescente
        for (i in 1 until sorted.size) {
            if (sorted[i].xpRequired <= sorted[i - 1].xpRequired) {
                return false
            }
        }

        snapshot = Snapshot(sorted)
        return true
    }

    /**
     * Configura os níveis a partir de uma lista de pares chave-valor.
     *
     * Formato esperado:
     * ```
     * [
     *   {"level": 0, "xp_required": 0, "name": "Novato"},
     *   {"level": 1, "xp_required": 100, "name": "Iniciante"},
     *   ...
     * ]
     * ```
     */
    fun configureFromList(data: List<Map<String, Any>>): Boolean {
        val parsed = data.mapNotNull { levelMap ->
            val level = (levelMap["level"] as? Number)?.toInt() ?: return@mapNotNull null
            val xpRequired = (levelMap["xp_required"] as? Number)?.toLong() ?: return@mapNotNull null
            val name = levelMap["name"] as? String ?: return@mapNotNull null
            LevelDefinition(level, xpRequired, name)
        }

        return configure(parsed)
    }

    /**
     * Reseta para os valores padrão.
     */
    fun reset() {
        snapshot = defaultSnapshot
    }

    /**
     * Retorna o nível para uma quantidade de XP (busca binária, O(log n)).
     */
    fun getLevelForXp(xp: Long): Int {
        val snap = snapshot
        val thresholds = snap.xpThresholds
        var low = 0
        var high = thresholds.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (xp >= thresholds[mid]) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (found >= 0) snap.levels[found].level else 0
    }

    /**
     * Retorna o XP necessário para um nível.
     */
    fun getXpForLevel(level: Int): Long {
        return snapshot.byLevel[level]?.xpRequired ?: 0L
    }

    /**
     * Retorna o XP necessário para o próximo nível.
     * No nível máximo retorna o XP do último nível.
     */
    fun getXpForNextLevel(currentLevel: Int): Long {
        val snap = snapshot
        return snap.byLevel[currentLevel + 1]?.xpRequired ?: snap.lastXp
    }

    /**
     * Retorna o progresso de XP dentro do nível atual.
     *
     * No nível máximo (xp >= XP do último nível) retorna Pair(1, 1), ou seja,
     * progresso de 100%, sem valores acima do total.
     *
     * @return Pair(XP progresso atual, XP total necessário para o próximo nível)
     */
    fun getXpProgress(xp: Long): Pair<Long, Long> {
        val snap = snapshot
        val currentLevel = getLevelForXp(xp)
        val currentLevelXp = snap.byLevel[currentLevel]?.xpRequired ?: 0L
        val nextLevelXp = snap.byLevel[currentLevel + 1]?.xpRequired
        if (nextLevelXp == null || nextLevelXp <= currentLevelXp) {
            // Nível máximo: progresso completo
            return Pair(1L, 1L)
        }
        val needed = nextLevelXp - currentLevelXp
        val progress = (xp - currentLevelXp).coerceIn(0L, needed)
        return Pair(progress, needed)
    }

    /**
     * Retorna a porcentagem de progresso para o próximo nível (0-100).
     */
    fun getProgressPercent(xp: Long): Int {
        val (progress, needed) = getXpProgress(xp)
        if (needed <= 0L) return 100
        // Divisão em Long evita NaN/overflow de ponto flutuante
        val percent = if (progress >= needed) 100L else (progress * 100L) / needed
        return percent.coerceIn(0L, 100L).toInt()
    }

    /**
     * Retorna o nome do nível.
     */
    fun getLevelName(level: Int): String {
        return snapshot.byLevel[level]?.name ?: "Desconhecido"
    }

    /**
     * Retorna a frase inspiradora do nível.
     */
    fun getLevelPhrase(level: Int): String {
        return snapshot.byLevel[level]?.phrase ?: ""
    }

    /**
     * Retorna a definição completa do nível.
     */
    fun getLevelDefinition(level: Int): LevelDefinition? {
        return snapshot.byLevel[level]
    }

    /**
     * Retorna o nível máximo disponível (em cache, atualizado em configure()/reset()).
     */
    val maxLevel: Int
        get() = snapshot.maxLevel

    /**
     * Verifica se o jogador atingiu o nível máximo.
     */
    fun isMaxLevel(level: Int): Boolean {
        return level >= maxLevel
    }

    /**
     * Retorna quantos níveis o jogador subiu entre dois valores de XP.
     */
    fun getLevelsGained(xpBefore: Long, xpAfter: Long): Int {
        val levelBefore = getLevelForXp(xpBefore)
        val levelAfter = getLevelForXp(xpAfter)
        return (levelAfter - levelBefore).coerceAtLeast(0)
    }
}
