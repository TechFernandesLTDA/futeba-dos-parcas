package com.futebadosparcas.util

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * Eventos semânticos de feedback tátil da pelada.
 */
enum class PeladaHapticEvent {
    TICK,
    LIGHT_TICK,
    DRAG_START,
    DROP,
    COUNTDOWN,
    XP_GAIN,
    LEVEL_UP,
    ERROR,
    GOAL,
    OWN_GOAL,
    SCORE_ADJUST,
    ASSIST,
    SAVE,
    YELLOW_CARD,
    RED_CARD,
    BADGE,
    MVP,
    CONFIRM_PRESENCE,
    CANCEL,
    NOTIFICATION,
    BALANCED_DRAW,
    GAME_START,
    GAME_END,
    WHISTLE_TIME_UP,
}

/**
 * Abstração do hardware e políticas de vibração do sistema para permitir testes
 * unitários em JVM pura sem depender de Robolectric ou dispositivo físico.
 */
internal interface HapticHardwareBackend {
    val sdkInt: Int
    fun hasVibrator(): Boolean
    fun hasAmplitudeControl(): Boolean
    fun isSystemHapticEnabled(): Boolean
    fun vibrateOneShot(durationMs: Long, amplitude: Int)
    fun vibrateWaveform(timings: LongArray, amplitudes: IntArray)
    fun vibratePredefined(effectId: Int)
    fun vibrateLegacy(durationMs: Long)
    fun vibrateLegacyPattern(pattern: LongArray)
}

/**
 * Implementação Android real compatível com API 24–36 (foco em API 26–36):
 * - API 31+ (S): usa [VibratorManager.defaultVibrator].
 * - API 33–36 (Tiramisu+): envia [VibrationAttributes.USAGE_TOUCH] para respeitar
 *   automaticamente os ajustes hápticos do sistema.
 * - API 29+ (Q): usa [VibrationEffect.createPredefined] para toques curtos e nítidos.
 * - API 26+ (O): usa [VibrationEffect.createOneShot] / [VibrationEffect.createWaveform]
 *   com fallback sem amplitude em aparelhos sem controle de amplitude.
 * - API 24–25: fallback legado protegido.
 */
internal class AndroidHapticHardwareBackend(
    context: Context
) : HapticHardwareBackend {

    private val appContext: Context = context.applicationContext ?: context

    private val vibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (e: RuntimeException) {
            AppLogger.d(TAG) { "Vibrator indisponível: ${e.message}" }
            null
        }
    }

    override val sdkInt: Int
        get() = Build.VERSION.SDK_INT

    override fun hasVibrator(): Boolean {
        return try {
            vibrator?.hasVibrator() == true
        } catch (e: RuntimeException) {
            AppLogger.d(TAG) { "Falha ao consultar hasVibrator: ${e.message}" }
            false
        }
    }

    override fun hasAmplitudeControl(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.hasAmplitudeControl() == true
            } else {
                false
            }
        } catch (e: RuntimeException) {
            false
        }
    }

    override fun isSystemHapticEnabled(): Boolean {
        return try {
            Settings.System.getInt(
                appContext.contentResolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED,
                1
            ) != 0
        } catch (e: RuntimeException) {
            // Se o dispositivo/ROM bloquear leitura da setting, não derruba o app.
            true
        }
    }

    override fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            vibrateLegacy(durationMs)
            return
        }
        val target = vibrator ?: return
        val resolvedAmplitude = if (hasAmplitudeControl()) {
            amplitude
        } else {
            VibrationEffect.DEFAULT_AMPLITUDE
        }
        val effect = VibrationEffect.createOneShot(durationMs, resolvedAmplitude)
        dispatchEffect(target, effect)
    }

    override fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            vibrateLegacyPattern(timings)
            return
        }
        val target = vibrator ?: return
        val effect = if (hasAmplitudeControl() && amplitudes.size == timings.size) {
            VibrationEffect.createWaveform(timings, amplitudes, -1)
        } else {
            VibrationEffect.createWaveform(timings, -1)
        }
        dispatchEffect(target, effect)
    }

    override fun vibratePredefined(effectId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val target = vibrator ?: return
        val effect = VibrationEffect.createPredefined(effectId)
        dispatchEffect(target, effect)
    }

    @Suppress("DEPRECATION")
    override fun vibrateLegacy(durationMs: Long) {
        vibrator?.vibrate(durationMs)
    }

    @Suppress("DEPRECATION")
    override fun vibrateLegacyPattern(pattern: LongArray) {
        vibrator?.vibrate(pattern, -1)
    }

    private fun dispatchEffect(target: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attributes = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
            target.vibrate(effect, attributes)
        } else {
            target.vibrate(effect)
        }
    }

    companion object {
        private const val TAG = "HapticManager"
    }
}

/**
 * Gerenciador centralizado de feedback háptico do Futeba dos Parças.
 *
 * Respeita ausência de motor de vibração, configuração de toque do sistema
 * (`HAPTIC_FEEDBACK_ENABLED` e `VibrationAttributes.USAGE_TOUCH` em API 33–36)
 * e falhas de OEM sem nunca interromper a experiência da pelada.
 */
class HapticManager internal constructor(
    private val backend: HapticHardwareBackend
) {
    constructor(context: Context) : this(AndroidHapticHardwareBackend(context))

    /**
     * Indica se o aparelho tem suporte físico e se o usuário mantém o feedback
     * tátil do sistema ativado.
     */
    fun canVibrate(): Boolean = backend.hasVibrator() && backend.isSystemHapticEnabled()

    /**
     * Dispara o padrão tátil associado ao evento semântico [event].
     */
    fun perform(event: PeladaHapticEvent) {
        when (event) {
            PeladaHapticEvent.TICK -> tick()
            PeladaHapticEvent.LIGHT_TICK -> lightTick()
            PeladaHapticEvent.DRAG_START -> dragStart()
            PeladaHapticEvent.DROP -> drop()
            PeladaHapticEvent.COUNTDOWN -> countdown()
            PeladaHapticEvent.XP_GAIN -> xpGain()
            PeladaHapticEvent.LEVEL_UP -> levelUp()
            PeladaHapticEvent.ERROR -> error()
            PeladaHapticEvent.GOAL -> goal()
            PeladaHapticEvent.OWN_GOAL -> scoreAdjust()
            PeladaHapticEvent.SCORE_ADJUST -> scoreAdjust()
            PeladaHapticEvent.ASSIST -> assist()
            PeladaHapticEvent.SAVE -> save()
            PeladaHapticEvent.YELLOW_CARD -> yellowCard()
            PeladaHapticEvent.RED_CARD -> redCard()
            PeladaHapticEvent.BADGE -> badge()
            PeladaHapticEvent.MVP -> mvp()
            PeladaHapticEvent.CONFIRM_PRESENCE -> confirm()
            PeladaHapticEvent.CANCEL -> cancel()
            PeladaHapticEvent.NOTIFICATION -> notification()
            PeladaHapticEvent.BALANCED_DRAW -> balancedDraw()
            PeladaHapticEvent.GAME_START -> gameStart()
            PeladaHapticEvent.GAME_END -> gameEnd()
            PeladaHapticEvent.WHISTLE_TIME_UP -> whistleTimeUp()
        }
    }

    /**
     * Feedback tátil suave para cliques simples ou seleções.
     */
    fun tick() {
        safely {
            if (backend.sdkInt >= Build.VERSION_CODES.Q) {
                backend.vibratePredefined(VibrationEffect.EFFECT_TICK)
            } else {
                oneShotOrLegacy(durationMs = 10L, amplitude = VibrationEffect.DEFAULT_AMPLITUDE, legacyMs = 10L)
            }
        }
    }

    /**
     * Feedback para ganho de XP (estilo pulsação rítmica).
     */
    fun xpGain() {
        waveformOrLegacy(
            timings = longArrayOf(0, 10, 50, 10),
            amplitudes = intArrayOf(0, 100, 0, 150),
            legacyDurationMs = 50L
        )
    }

    /**
     * Feedback intenso para momentos de celebração como subir de nível.
     */
    fun levelUp() {
        waveformOrLegacy(
            timings = longArrayOf(0, 100, 100, 100, 100, 200),
            amplitudes = intArrayOf(0, 255, 0, 255, 0, 255),
            legacyPattern = longArrayOf(0, 100, 100, 100)
        )
    }

    /**
     * Feedback de erro ou ação falha.
     */
    fun error() {
        waveformOrLegacy(
            timings = longArrayOf(0, 50, 50, 50),
            amplitudes = intArrayOf(0, 200, 0, 200),
            legacyPattern = longArrayOf(0, 50, 50, 50)
        )
    }

    /**
     * Feedback para gol marcado — celebração intensa crescente.
     */
    fun goal() {
        waveformOrLegacy(
            timings = longArrayOf(0, 50, 30, 80, 30, 150),
            amplitudes = intArrayOf(0, 100, 0, 180, 0, 255),
            legacyPattern = longArrayOf(0, 50, 30, 80, 30, 150)
        )
    }

    /**
     * Feedback para ajuste de placar ao vivo (gol contra ou evento desfeito).
     */
    fun scoreAdjust() {
        safely {
            if (backend.sdkInt >= Build.VERSION_CODES.Q) {
                backend.vibratePredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            } else {
                waveformOrLegacyUnchecked(
                    timings = longArrayOf(0, 35, 45, 55),
                    amplitudes = intArrayOf(0, 170, 0, 210),
                    legacyPattern = longArrayOf(0, 35, 45, 55)
                )
            }
        }
    }

    /**
     * Feedback para assistência — mais suave que gol.
     */
    fun assist() {
        waveformOrLegacy(
            timings = longArrayOf(0, 30, 40, 60),
            amplitudes = intArrayOf(0, 120, 0, 180),
            legacyPattern = longArrayOf(0, 30, 40, 60)
        )
    }

    /**
     * Feedback para defesa do goleiro.
     */
    fun save() {
        waveformOrLegacy(
            timings = longArrayOf(0, 80, 50, 30),
            amplitudes = intArrayOf(0, 255, 0, 100),
            legacyPattern = longArrayOf(0, 80, 50, 30)
        )
    }

    /**
     * Feedback para cartão amarelo — alerta.
     */
    fun yellowCard() {
        waveformOrLegacy(
            timings = longArrayOf(0, 100, 80, 100),
            amplitudes = intArrayOf(0, 180, 0, 180),
            legacyPattern = longArrayOf(0, 100, 80, 100)
        )
    }

    /**
     * Feedback para cartão vermelho — intenso.
     */
    fun redCard() {
        waveformOrLegacy(
            timings = longArrayOf(0, 150, 50, 150, 50, 200),
            amplitudes = intArrayOf(0, 255, 0, 255, 0, 255),
            legacyPattern = longArrayOf(0, 150, 50, 150, 50, 200)
        )
    }

    /**
     * Feedback para conquista de badge.
     */
    fun badge() {
        waveformOrLegacy(
            timings = longArrayOf(0, 30, 30, 50, 30, 80, 30, 120),
            amplitudes = intArrayOf(0, 80, 0, 120, 0, 180, 0, 255),
            legacyPattern = longArrayOf(0, 30, 30, 50, 30, 80, 30, 120)
        )
    }

    /**
     * Feedback para MVP recebido — especial.
     */
    fun mvp() {
        waveformOrLegacy(
            timings = longArrayOf(0, 100, 80, 100, 80, 100, 80, 200),
            amplitudes = intArrayOf(0, 200, 0, 220, 0, 240, 0, 255),
            legacyPattern = longArrayOf(0, 100, 80, 100, 80, 100, 80, 200)
        )
    }

    /**
     * Feedback para confirmação rápida de presença na lista ou confirmação de times.
     */
    fun confirm() {
        safely {
            if (backend.sdkInt >= Build.VERSION_CODES.Q) {
                backend.vibratePredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            } else {
                waveformOrLegacyUnchecked(
                    timings = longArrayOf(0, 20, 60, 40),
                    amplitudes = intArrayOf(0, 150, 0, 200),
                    legacyPattern = longArrayOf(0, 20, 60, 40)
                )
            }
        }
    }

    /**
     * Feedback para cancelamento ou exclusão.
     */
    fun cancel() {
        safely {
            oneShotOrLegacy(durationMs = 80L, amplitude = 150, legacyMs = 80L)
        }
    }

    /**
     * Feedback para notificação importante.
     */
    fun notification() {
        waveformOrLegacy(
            timings = longArrayOf(0, 50, 100, 50),
            amplitudes = intArrayOf(0, 180, 0, 180),
            legacyPattern = longArrayOf(0, 50, 100, 50)
        )
    }

    /**
     * Feedback para drag start (arrastar jogador).
     */
    fun dragStart() {
        safely {
            if (backend.sdkInt >= Build.VERSION_CODES.Q) {
                backend.vibratePredefined(VibrationEffect.EFFECT_CLICK)
            } else {
                oneShotOrLegacy(durationMs = 15L, amplitude = 120, legacyMs = 10L)
            }
        }
    }

    /**
     * Feedback para drop (soltar jogador no time).
     */
    fun drop() {
        safely {
            oneShotOrLegacy(durationMs = 30L, amplitude = 180, legacyMs = 30L)
        }
    }

    /**
     * Feedback para sorteio equilibrado / embaralhamento de times.
     */
    fun shuffle() = balancedDraw()

    /**
     * Sequência rítmica simulando sorteio equilibrado com pulso final firme.
     */
    fun balancedDraw() {
        waveformOrLegacy(
            timings = longArrayOf(0, 15, 30, 15, 30, 15, 30, 15, 50, 80),
            amplitudes = intArrayOf(0, 80, 0, 100, 0, 120, 0, 140, 0, 200),
            legacyPattern = longArrayOf(0, 15, 30, 15, 30, 15, 30, 15, 50, 80)
        )
    }

    /**
     * Feedback para countdown/timer.
     */
    fun countdown() {
        safely {
            oneShotOrLegacy(durationMs = 25L, amplitude = 100, legacyMs = 10L)
        }
    }

    /**
     * Feedback para início de jogo (apito único).
     */
    fun gameStart() {
        waveformOrLegacy(
            timings = longArrayOf(0, 300),
            amplitudes = intArrayOf(0, 200),
            legacyPattern = longArrayOf(0, 300)
        )
    }

    /**
     * Feedback para fim de jogo (triplo apito final).
     */
    fun gameEnd() = whistleTimeUp()

    /**
     * Padrão de triplo apito para fim de tempo do cronômetro ou encerramento da partida.
     */
    fun whistleTimeUp() {
        waveformOrLegacy(
            timings = longArrayOf(0, 140, 80, 140, 80, 280),
            amplitudes = intArrayOf(0, 220, 0, 220, 0, 255),
            legacyPattern = longArrayOf(0, 140, 80, 140, 80, 280)
        )
    }

    /**
     * Feedback leve para swipe/scroll.
     */
    fun lightTick() {
        safely {
            if (backend.sdkInt >= Build.VERSION_CODES.O) {
                backend.vibrateOneShot(5L, 50)
            }
        }
    }

    private fun oneShotOrLegacy(durationMs: Long, amplitude: Int, legacyMs: Long) {
        if (backend.sdkInt >= Build.VERSION_CODES.O) {
            backend.vibrateOneShot(durationMs, amplitude)
        } else {
            backend.vibrateLegacy(legacyMs)
        }
    }

    private fun waveformOrLegacy(
        timings: LongArray,
        amplitudes: IntArray,
        legacyPattern: LongArray? = null,
        legacyDurationMs: Long? = null
    ) {
        safely {
            waveformOrLegacyUnchecked(timings, amplitudes, legacyPattern, legacyDurationMs)
        }
    }

    private fun waveformOrLegacyUnchecked(
        timings: LongArray,
        amplitudes: IntArray,
        legacyPattern: LongArray? = null,
        legacyDurationMs: Long? = null
    ) {
        if (backend.sdkInt >= Build.VERSION_CODES.O) {
            backend.vibrateWaveform(timings, amplitudes)
        } else if (legacyPattern != null) {
            backend.vibrateLegacyPattern(legacyPattern)
        } else if (legacyDurationMs != null) {
            backend.vibrateLegacy(legacyDurationMs)
        }
    }

    private inline fun safely(block: () -> Unit) {
        if (!canVibrate()) return
        try {
            block()
        } catch (e: RuntimeException) {
            AppLogger.d(TAG) { "Falha ao executar vibração: ${e.message}" }
        }
    }

    companion object {
        private const val TAG = "HapticManager"
    }
}
