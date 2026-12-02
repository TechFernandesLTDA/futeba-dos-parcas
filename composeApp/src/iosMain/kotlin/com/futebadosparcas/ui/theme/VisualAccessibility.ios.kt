package com.futebadosparcas.ui.theme

import androidx.compose.runtime.Composable
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled

/**
 * Implementação iOS das preferências de acessibilidade visual:
 * - Reduzir Transparência (`UIAccessibilityIsReduceTransparencyEnabled`)
 * - Aumentar Contraste (`UIAccessibilityDarkerSystemColorsEnabled`)
 */
@Composable
internal actual fun readSystemReduceTransparency(): Boolean {
    return UIAccessibilityIsReduceTransparencyEnabled()
}

@Composable
internal actual fun readSystemIncreaseContrast(): Boolean {
    return UIAccessibilityDarkerSystemColorsEnabled()
}
