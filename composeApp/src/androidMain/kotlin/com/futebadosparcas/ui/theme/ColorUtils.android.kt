package com.futebadosparcas.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal actual fun blendColors(base: Color, target: Color, ratio: Float): Color {
    val clamped = ratio.coerceIn(0f, 1f)
    val inverse = 1f - clamped
    return Color(
        red = base.red * inverse + target.red * clamped,
        green = base.green * inverse + target.green * clamped,
        blue = base.blue * inverse + target.blue * clamped,
        alpha = base.alpha * inverse + target.alpha * clamped
    )
}

internal actual fun calculateLuminance(color: Color): Float = color.luminance()

/**
 * #2677: No Android, o contraste aumentado do sistema é sinalizado pela acessibilidade.
 * Nota: a detecção exata de "high text contrast" (isHighTextContrastEnabled) requer
 * Context, que não está disponível aqui sem injeção. Retornamos false como fallback seguro;
 * o Android usa o campo contrastLevel do ThemeConfig (persistido via DataStore/toggle) como
 * fonte de verdade primária.
 */
internal actual fun isSystemIncreasedContrast(): Boolean = false
