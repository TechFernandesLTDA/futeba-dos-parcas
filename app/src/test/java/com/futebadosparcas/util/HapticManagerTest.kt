package com.futebadosparcas.util

import android.os.Build
import android.os.VibrationEffect
import com.futebadosparcas.ui.util.resolveMatchDurationSeconds
import com.futebadosparcas.ui.util.shouldTriggerTimeUpWhistle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HapticManagerTest {

    private class FakeHapticBackend(
        override val sdkInt: Int = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        var vibratorAvailable: Boolean = true,
        var amplitudeControl: Boolean = true,
        var systemEnabled: Boolean = true,
        var throwOnVibrate: Boolean = false
    ) : HapticHardwareBackend {
        val oneShots = mutableListOf<Pair<Long, Int>>()
        val waveforms = mutableListOf<Pair<List<Long>, List<Int>>>()
        val predefined = mutableListOf<Int>()
        val legacyDurations = mutableListOf<Long>()
        val legacyPatterns = mutableListOf<List<Long>>()

        override fun hasVibrator(): Boolean = vibratorAvailable
        override fun hasAmplitudeControl(): Boolean = amplitudeControl
        override fun isSystemHapticEnabled(): Boolean = systemEnabled

        override fun vibrateOneShot(durationMs: Long, amplitude: Int) {
            if (throwOnVibrate) throw SecurityException("bloqueado")
            oneShots += durationMs to amplitude
        }

        override fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
            if (throwOnVibrate) throw SecurityException("bloqueado")
            waveforms += timings.toList() to amplitudes.toList()
        }

        override fun vibratePredefined(effectId: Int) {
            if (throwOnVibrate) throw SecurityException("bloqueado")
            predefined += effectId
        }

        override fun vibrateLegacy(durationMs: Long) {
            if (throwOnVibrate) throw SecurityException("bloqueado")
            legacyDurations += durationMs
        }

        override fun vibrateLegacyPattern(pattern: LongArray) {
            if (throwOnVibrate) throw SecurityException("bloqueado")
            legacyPatterns += pattern.toList()
        }

        fun totalCalls(): Int =
            oneShots.size + waveforms.size + predefined.size + legacyDurations.size + legacyPatterns.size
    }

    @Test
    fun `respeita configuracao do sistema e ausencia de vibrador`() {
        val disabledBackend = FakeHapticBackend(systemEnabled = false)
        val disabledManager = HapticManager(disabledBackend)
        disabledManager.goal()
        disabledManager.whistleTimeUp()
        disabledManager.balancedDraw()
        disabledManager.confirm()
        assertFalse(disabledManager.canVibrate())
        assertEquals(0, disabledBackend.totalCalls())

        val noHardwareBackend = FakeHapticBackend(vibratorAvailable = false)
        val noHardwareManager = HapticManager(noHardwareBackend)
        noHardwareManager.perform(PeladaHapticEvent.GOAL)
        noHardwareManager.perform(PeladaHapticEvent.SCORE_ADJUST)
        assertFalse(noHardwareManager.canVibrate())
        assertEquals(0, noHardwareBackend.totalCalls())
    }

    @Test
    fun `dispara padroes de alta emocao na API 34 usando efeitos predefinidos quando aplicavel`() {
        val backend = FakeHapticBackend(sdkInt = 34)
        val manager = HapticManager(backend)

        manager.perform(PeladaHapticEvent.GOAL)
        manager.perform(PeladaHapticEvent.WHISTLE_TIME_UP)
        manager.perform(PeladaHapticEvent.BALANCED_DRAW)
        manager.perform(PeladaHapticEvent.CONFIRM_PRESENCE)
        manager.perform(PeladaHapticEvent.SCORE_ADJUST)
        manager.perform(PeladaHapticEvent.TICK)

        assertEquals(3, backend.waveforms.size)
        assertEquals(
            listOf(
                VibrationEffect.EFFECT_DOUBLE_CLICK,
                VibrationEffect.EFFECT_HEAVY_CLICK,
                VibrationEffect.EFFECT_TICK
            ),
            backend.predefined
        )
    }

    @Test
    fun `usa fallback de waveform e oneShot na API 26 a 28`() {
        val backend = FakeHapticBackend(sdkInt = Build.VERSION_CODES.O)
        val manager = HapticManager(backend)

        manager.tick()
        manager.confirm()
        manager.scoreAdjust()
        manager.ownGoalFallbackCheck()

        assertEquals(1, backend.oneShots.size)
        assertEquals(3, backend.waveforms.size)
        assertEquals(0, backend.predefined.size)
    }

    private fun HapticManager.ownGoalFallbackCheck() {
        perform(PeladaHapticEvent.OWN_GOAL)
    }

    @Test
    fun `usa fallback legado abaixo da API 26 e captura excecoes de hardware`() {
        val legacyBackend = FakeHapticBackend(sdkInt = Build.VERSION_CODES.N)
        val legacyManager = HapticManager(legacyBackend)
        legacyManager.tick()
        legacyManager.whistleTimeUp()

        assertEquals(listOf(10L), legacyBackend.legacyDurations)
        assertEquals(1, legacyBackend.legacyPatterns.size)

        val failingBackend = FakeHapticBackend(throwOnVibrate = true)
        val failingManager = HapticManager(failingBackend)
        // Não deve lançar exceção mesmo com SecurityException do fabricante.
        failingManager.goal()
        failingManager.balancedDraw()
    }

    @Test
    fun `resolve duracao planejada da partida incluindo virada de meia-noite`() {
        assertEquals(5400L, resolveMatchDurationSeconds("19:00", "20:30"))
        assertEquals(5400L, resolveMatchDurationSeconds("23:00", "00:30"))
        assertNull(resolveMatchDurationSeconds("", "20:00"))
        assertNull(resolveMatchDurationSeconds("20:00", "20:00"))
        assertNull(resolveMatchDurationSeconds("20:00", "20:02"))
    }

    @Test
    fun `dispara apito de fim de tempo apenas ao cruzar limite em jogo ao vivo e rodando`() {
        assertTrue(
            shouldTriggerTimeUpWhistle(
                previousSeconds = 3599L,
                currentSeconds = 3600L,
                targetDurationSeconds = 3600L,
                isLive = true,
                isPaused = false
            )
        )
        assertFalse(
            shouldTriggerTimeUpWhistle(
                previousSeconds = 3600L,
                currentSeconds = 3601L,
                targetDurationSeconds = 3600L,
                isLive = true,
                isPaused = false
            )
        )
        assertFalse(
            shouldTriggerTimeUpWhistle(
                previousSeconds = null,
                currentSeconds = 3605L,
                targetDurationSeconds = 3600L,
                isLive = true,
                isPaused = false
            )
        )
        assertFalse(
            shouldTriggerTimeUpWhistle(
                previousSeconds = 3599L,
                currentSeconds = 3600L,
                targetDurationSeconds = 3600L,
                isLive = true,
                isPaused = true
            )
        )
        assertFalse(
            shouldTriggerTimeUpWhistle(
                previousSeconds = 3599L,
                currentSeconds = 3600L,
                targetDurationSeconds = 3600L,
                isLive = false,
                isPaused = false
            )
        )
    }
}
