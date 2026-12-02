package com.futebadosparcas.ui.theme

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Implementação Android das preferências de acessibilidade visual.
 *
 * O Material 3 já usa superfícies sólidas no chrome, portanto
 * `readSystemReduceTransparency()` retorna `false`.
 * `readSystemIncreaseContrast()` consulta `isHighTextContrastEnabled` no
 * [AccessibilityManager] com fallback seguro para `false` em APIs/ambientes
 * sem suporte (ex.: API 24 ou testes JVM).
 */
@Composable
internal actual fun readSystemReduceTransparency(): Boolean = false

@Composable
internal actual fun readSystemIncreaseContrast(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            manager?.javaClass?.getMethod("isHighTextContrastEnabled")?.invoke(manager) as? Boolean ?: false
        }.getOrDefault(false)
    }
}
