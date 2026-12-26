package com.futebadosparcas.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import com.futebadosparcas.util.HapticManager
import com.futebadosparcas.util.LocationTimeFormatter
import com.futebadosparcas.util.PeladaHapticEvent

/**
 * Permite fornecer uma instância compartilhada de [HapticManager] via Compose
 * (por exemplo no nível raiz da navegação ou em testes de UI).
 */
val LocalHapticManager = staticCompositionLocalOf<HapticManager?> { null }

/**
 * Helper centralizado para feedback tátil em Jetpack Compose.
 *
 * Une o feedback nativo de plataforma ([HapticFeedback] / [HapticFeedbackType])
 * aos padrões semânticos ricos de [HapticManager] (`VibrationEffect` API 26–36),
 * respeitando sempre as configurações do sistema.
 */
@Stable
class AppHapticFeedback(
    private val composeHaptics: HapticFeedback,
    private val hapticManager: HapticManager
) {
    fun perform(event: PeladaHapticEvent) {
        hapticManager.perform(event)
    }

    fun composeLongPress() {
        if (!hapticManager.canVibrate()) return
        composeHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun composeSelection() {
        if (!hapticManager.canVibrate()) return
        composeHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun tick() = hapticManager.tick()
    fun goal() = hapticManager.goal()
    fun scoreAdjust() = hapticManager.scoreAdjust()
    fun save() = hapticManager.save()
    fun yellowCard() = hapticManager.yellowCard()
    fun redCard() = hapticManager.redCard()
    fun whistleTimeUp() = hapticManager.whistleTimeUp()
    fun balancedDraw() = hapticManager.balancedDraw()
    fun confirm() = hapticManager.confirm()
    fun cancel() = hapticManager.cancel()
    fun dragStart() = hapticManager.dragStart()
    fun drop() = hapticManager.drop()
}

@Composable
fun rememberAppHapticFeedback(
    hapticManagerOverride: HapticManager? = null
): AppHapticFeedback {
    val composeHaptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val provided = LocalHapticManager.current
    val resolvedManager = hapticManagerOverride ?: provided ?: remember(context) {
        HapticManager(context.applicationContext ?: context)
    }
    return remember(composeHaptics, resolvedManager) {
        AppHapticFeedback(
            composeHaptics = composeHaptics,
            hapticManager = resolvedManager
        )
    }
}

/**
 * Calcula a duração planejada da partida em segundos a partir de [startTime] e
 * [endTime] no formato `HH:mm`. Retorna `null` quando os horários estiverem
 * ausentes, inválidos ou sem duração positiva.
 */
fun resolveMatchDurationSeconds(startTime: String, endTime: String): Long? {
    if (startTime.isBlank() || endTime.isBlank()) return null
    val startMinutes = LocationTimeFormatter.timeToMinutes(startTime)
    val endMinutes = LocationTimeFormatter.timeToMinutes(endTime)
    if (startMinutes < 0 || endMinutes < 0 || startMinutes == endMinutes) return null
    val diffMinutes = if (endMinutes > startMinutes) {
        endMinutes - startMinutes
    } else {
        // Suporta pelada noturna que cruza a meia-noite (ex.: 23:00 -> 00:30).
        (24 * 60 - startMinutes) + endMinutes
    }
    if (diffMinutes !in 5..300) return null
    return diffMinutes * 60L
}

/**
 * Indica se o cronômetro acabou de cruzar o fim do tempo regulamentar e deve
 * disparar o apito tátil único.
 */
fun shouldTriggerTimeUpWhistle(
    previousSeconds: Long?,
    currentSeconds: Long,
    targetDurationSeconds: Long?,
    isLive: Boolean,
    isPaused: Boolean
): Boolean {
    if (!isLive || isPaused || targetDurationSeconds == null || targetDurationSeconds <= 0L) {
        return false
    }
    val previous = previousSeconds ?: return false
    return previous < targetDurationSeconds && currentSeconds >= targetDurationSeconds
}
