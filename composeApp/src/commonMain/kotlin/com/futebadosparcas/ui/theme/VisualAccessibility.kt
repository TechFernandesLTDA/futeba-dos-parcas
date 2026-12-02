package com.futebadosparcas.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf

/**
 * Ponte multiplataforma para preferências de acessibilidade visual do sistema
 * (Reduzir Transparência e Aumentar Contraste).
 *
 * Provida pelo [FutebaTheme] e consumida pelo chrome adaptativo via
 * [rememberReduceTransparency] e [rememberIncreaseContrast].
 */
val LocalReduceTransparency = compositionLocalOf { false }

val LocalIncreaseContrast = compositionLocalOf { false }

@Composable
@ReadOnlyComposable
fun rememberReduceTransparency(): Boolean = LocalReduceTransparency.current

@Composable
@ReadOnlyComposable
fun rememberIncreaseContrast(): Boolean = LocalIncreaseContrast.current

@Composable
internal expect fun readSystemReduceTransparency(): Boolean

@Composable
internal expect fun readSystemIncreaseContrast(): Boolean
