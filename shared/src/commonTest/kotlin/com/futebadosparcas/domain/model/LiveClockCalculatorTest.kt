package com.futebadosparcas.domain.model

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveClockCalculatorTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `elapsedSeconds calcula tempo monotonico sem drift no 1o tempo`() {
        val score = LiveScore(
            id = "g1",
            gameId = "g1",
            clockStatus = LiveClockStatus.RUNNING,
            period = LiveGamePeriod.FIRST_HALF,
            accumulatedSeconds = 0L,
            periodStartedAt = 1_000_000L
        )

        assertEquals(0L, LiveClockCalculator.elapsedSeconds(score, nowEpochMs = 1_000_000L))
        assertEquals(0L, LiveClockCalculator.elapsedSeconds(score, nowEpochMs = 1_000_999L))
        assertEquals(1L, LiveClockCalculator.elapsedSeconds(score, nowEpochMs = 1_001_000L))
        assertEquals(125L, LiveClockCalculator.elapsedSeconds(score, nowEpochMs = 1_125_400L))
        assertEquals(2, LiveClockCalculator.currentMinute(score, nowEpochMs = 1_125_400L))
        assertEquals("02:05", LiveClockCalculator.formatClock(score, nowEpochMs = 1_125_400L))
    }

    @Test
    fun `relogio adiantado ou atrasado nunca gera valor negativo como 00 menos 5`() {
        val score = LiveScore(
            id = "g1",
            gameId = "g1",
            clockStatus = LiveClockStatus.RUNNING,
            period = LiveGamePeriod.FIRST_HALF,
            accumulatedSeconds = 0L,
            periodStartedAt = 2_000_000L
        )

        // Relógio local atrasado 5 segundos em relação ao servidor (sem offset aplicado)
        val elapsedBehind = LiveClockCalculator.elapsedSeconds(score, nowEpochMs = 1_995_000L)
        assertEquals(0L, elapsedBehind)
        assertEquals(0, LiveClockCalculator.currentMinute(elapsedBehind))
        assertEquals("00:00", LiveClockCalculator.formatClock(elapsedBehind))
        assertFalse(LiveClockCalculator.formatClock(-5L).contains("-"))
        assertEquals("00:00", LiveClockCalculator.formatClock(-5L))

        // Com serverOffsetMs corrigindo relógio atrasado (+8_000ms => 3s reais decorridos)
        val elapsedCorrected = LiveClockCalculator.elapsedSeconds(
            score = score,
            nowEpochMs = 1_995_000L,
            serverOffsetMs = 8_000L
        )
        assertEquals(3L, elapsedCorrected)
        assertEquals("00:03", LiveClockCalculator.formatClock(elapsedCorrected))

        // Com relógio local adiantado (+10s) e serverOffsetMs negativo (-15s => antes do início)
        val elapsedAheadClamped = LiveClockCalculator.elapsedSeconds(
            score = score,
            nowEpochMs = 2_010_000L,
            serverOffsetMs = -15_000L
        )
        assertEquals(0L, elapsedAheadClamped)
        assertEquals("00:00", LiveClockCalculator.formatClock(elapsedAheadClamped))
    }

    @Test
    fun `pausa e retomada preservam segundos acumulados sem salto`() {
        val paused = LiveScore(
            id = "g1",
            gameId = "g1",
            clockStatus = LiveClockStatus.PAUSED,
            period = LiveGamePeriod.FIRST_HALF,
            accumulatedSeconds = 735L, // 12:15
            periodStartedAt = 1_000_000L
        )

        // Enquanto pausado, o tempo permanece congelado independentemente de nowEpochMs
        assertEquals(735L, LiveClockCalculator.elapsedSeconds(paused, nowEpochMs = 1_900_000L))
        assertEquals(735L, LiveClockCalculator.elapsedSeconds(paused, nowEpochMs = 9_999_999L))
        assertEquals("12:15", LiveClockCalculator.formatClock(paused, nowEpochMs = 9_999_999L))

        // Ao retomar em t = 2_000_000L, continua exatamente de 735s
        val resumed = paused.copy(
            clockStatus = LiveClockStatus.RUNNING,
            periodStartedAt = 2_000_000L
        )
        assertEquals(735L, LiveClockCalculator.elapsedSeconds(resumed, nowEpochMs = 2_000_000L))
        assertEquals(765L, LiveClockCalculator.elapsedSeconds(resumed, nowEpochMs = 2_030_000L))
        assertEquals("12:45", LiveClockCalculator.formatClock(resumed, nowEpochMs = 2_030_000L))
    }

    @Test
    fun `intervalo segundo tempo prorrogacao e acrescimos formatam corretamente`() {
        assertEquals("1º Tempo", LiveClockCalculator.formatPeriod("1ST_HALF"))
        assertEquals("Intervalo", LiveClockCalculator.formatPeriod("HALFTIME"))
        assertEquals("2º Tempo", LiveClockCalculator.formatPeriod("2ND_HALF"))
        assertEquals("Prorrogação", LiveClockCalculator.formatPeriod("EXTRA"))
        assertEquals("1º Tempo", LiveClockCalculator.formatPeriod(null))
        assertEquals("1º Tempo", LiveClockCalculator.formatPeriod("UNKNOWN"))

        val halftime = LiveScore(
            clockStatus = LiveClockStatus.PAUSED,
            period = LiveGamePeriod.HALFTIME,
            accumulatedSeconds = 1_500L // 25:00
        )
        assertEquals("25:00", LiveClockCalculator.formatClock(halftime, nowEpochMs = 5_000_000L))
        assertNull(LiveClockCalculator.formatStoppage(0))

        val secondHalfWithStoppage = LiveScore(
            clockStatus = LiveClockStatus.RUNNING,
            period = LiveGamePeriod.SECOND_HALF,
            accumulatedSeconds = 1_500L, // 25:00 do 1º tempo
            periodStartedAt = 3_000_000L,
            stoppageMinutes = 3
        )
        // +20 minutos no 2º tempo => 45:00 +3'
        val nowAt45 = 3_000_000L + 20 * 60 * 1_000L
        assertEquals(2_700L, LiveClockCalculator.elapsedSeconds(secondHalfWithStoppage, nowAt45))
        assertEquals(45, LiveClockCalculator.currentMinute(secondHalfWithStoppage, nowAt45))
        assertEquals("+3'", LiveClockCalculator.formatStoppage(3))
        assertEquals("45:00 +3'", LiveClockCalculator.formatClock(secondHalfWithStoppage, nowAt45))
    }

    @Test
    fun `fallback usa startedAt legado quando periodStartedAt ausente e limita minuto a 300`() {
        val legacyScore = LiveScore(
            startedAt = 1_000_000L
        )
        assertEquals(180L, LiveClockCalculator.elapsedSeconds(legacyScore, nowEpochMs = 1_180_000L))
        assertEquals(3, LiveClockCalculator.currentMinute(legacyScore, nowEpochMs = 1_180_000L))

        // Acima de 300 minutos é truncado em 300 para respeitar o limite da callable
        val veryLongElapsed = 400L * 60L
        assertEquals(300, LiveClockCalculator.currentMinute(veryLongElapsed))
    }

    @Test
    fun `OWN_GOAL enum parsing e serializacao de GameEvent preservam beneficiaryTeamId e reactions`() {
        assertEquals(GameEventType.OWN_GOAL, GameEventType.fromString("OWN_GOAL"))
        assertEquals(GameEventType.OWN_GOAL, GameEventType.fromString(" own_goal "))
        assertEquals(GameEventType.GOAL, GameEventType.fromString("INVALID_TYPE"))
        assertEquals(GameEventType.GOAL, GameEventType.fromString(null))

        val ownGoalEvent = GameEvent(
            id = "g1_req1",
            gameId = "g1",
            eventType = "OWN_GOAL",
            playerId = "p1",
            playerName = "Zagueiro",
            teamId = "team-a",
            minute = 17,
            beneficiaryTeamId = "team-b",
            reactions = mapOf("🔥" to listOf("u1", "u2"))
        )
        assertEquals(GameEventType.OWN_GOAL, ownGoalEvent.getEventTypeEnum())

        val encoded = json.encodeToString(GameEvent.serializer(), ownGoalEvent)
        val decoded = json.decodeFromString(GameEvent.serializer(), encoded)
        assertEquals(GameEventType.OWN_GOAL, decoded.getEventTypeEnum())
        assertEquals("team-b", decoded.beneficiaryTeamId)
        assertEquals(listOf("u1", "u2"), decoded.reactions["🔥"])
    }

    @Test
    fun `toggleUserReaction mantem no maximo uma reacao por usuario e apenas chaves nao vazias`() {
        val initial = emptyMap<String, List<String>>()

        // Adiciona reação inicial
        val step1 = LiveClockCalculator.toggleUserReaction(initial, "user-1", "🔥")
        assertEquals(mapOf("🔥" to listOf("user-1")), step1)

        // Troca reação do mesmo usuário para outro emoji (remove do anterior)
        val step2 = LiveClockCalculator.toggleUserReaction(step1, "user-1", "⚽")
        assertEquals(mapOf("⚽" to listOf("user-1")), step2)
        assertFalse(step2.containsKey("🔥"))

        // Outro usuário reage no mesmo emoji
        val step3 = LiveClockCalculator.toggleUserReaction(step2, "user-2", "⚽")
        assertEquals(mapOf("⚽" to listOf("user-1", "user-2")), step3)

        // user-1 remove a própria reação preservando user-2
        val step4 = LiveClockCalculator.toggleUserReaction(step3, "user-1", "⚽")
        assertEquals(mapOf("⚽" to listOf("user-2")), step4)

        // user-2 remove a última reação -> mapa vazio {}
        val step5 = LiveClockCalculator.toggleUserReaction(step4, "user-2", "⚽")
        assertTrue(step5.isEmpty())

        // Emoji não permitido pelas rules lança IllegalArgumentException
        assertFailsWith<IllegalArgumentException> {
            LiveClockCalculator.toggleUserReaction(initial, "user-1", "👍")
        }
    }
}
