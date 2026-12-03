package com.futebadosparcas.ui.components.gamification

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.futebadosparcas.R
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.ui.theme.MotionDuration
import com.futebadosparcas.ui.theme.MotionEasing
import com.futebadosparcas.ui.theme.rememberReduceMotion
import kotlin.math.sin

/**
 * Componentes visuais para exibir sequências (streaks) de jogos.
 * Inclui animação de chama que intensifica baseada no número de jogos consecutivos.
 */
/**
 * Nível da chama baseado no streak.
 */
enum class FlameLevel(
    val minStreak: Int,
    @StringRes val displayNameRes: Int,
    val colors: List<Color>,
    val particleCount: Int,
    val intensity: Float
) {
    NONE(0, R.string.streak_level_none, listOf(GamificationColors.FlameNone), 0, 0f),
    WARMING(1, R.string.streak_level_warming, GamificationColors.Level1, 3, 0.5f),
    HOT(4, R.string.streak_level_hot, GamificationColors.Level2, 5, 0.7f),
    BURNING(7, R.string.streak_level_burning, GamificationColors.Level3, 8, 0.85f),
    INFERNO(10, R.string.streak_level_inferno, GamificationColors.Level4, 12, 1.0f),
    LEGENDARY(20, R.string.streak_level_legendary, GamificationColors.Level5, 15, 1.2f);

    /**
     * Cores seguras para gradientes: `Brush.*Gradient` exige >= 2 cores, e [NONE]
     * possui apenas uma. Duplica a cor quando necessário.
     */
    val gradientColors: List<Color> =
        if (colors.size >= 2) colors else List(2) { colors.first() }

    companion object {
        /** `entries` está em ordem crescente de [minStreak]; `lastOrNull` evita alocar lista invertida. */
        fun fromStreak(streak: Int): FlameLevel {
            return entries.lastOrNull { streak >= it.minStreak } ?: NONE
        }
    }
}

/**
 * Chama animada que representa a sequência de jogos.
 */
@Composable
fun StreakFlame(
    streak: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    showLabel: Boolean = true
) {
    val level = FlameLevel.fromStreak(streak)

    if (level == FlameLevel.NONE) {
        // Sem streak - mostrar ícone apagado
        InactiveFlame(modifier = modifier, size = size)
        return
    }

    // Reduced-motion: renderiza chama estática sem animação infinita (#2735).
    // rememberInfiniteTransition é sempre chamado (regra dos composables), mas as
    // targets ficam fixos quando reduced=true; a duração é tokenizada e mantida
    // em pelo menos 1ms para estabilidade do infiniteRepeatable.
    val reducedMotion = rememberReduceMotion()
    val flickerDuration = MotionDuration.getMedium(reducedMotion).coerceAtLeast(1)
    val coreDuration = MotionDuration.getLong(reducedMotion).coerceAtLeast(1)

    val infiniteTransition = rememberInfiniteTransition(label = "flame")

    // Animação de oscilação — valor permanece fixo quando reduzida.
    val flicker by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = if (reducedMotion) 0.5f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = flickerDuration,
                easing = MotionEasing.Standard
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flicker"
    )

    // Animação de escala do core — valor permanece fixo quando reduzida.
    val coreScale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = if (reducedMotion) 0.9f else 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = coreDuration,
                easing = MotionEasing.Standard
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "coreScale"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            // Paths e Brushes reutilizados entre frames (evita alocações a 60fps)
            val drawCache = remember(level) { FlameDrawCache(level) }
            Canvas(modifier = Modifier.size(size)) {
                drawFlame(
                    cache = drawCache,
                    flicker = flicker,
                    coreScale = coreScale
                )
            }

            // Número do streak no centro
            Text(
                text = "$streak",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = GamificationColors.FireCore
            )
        }

        if (showLabel) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(level.displayNameRes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Chama inativa (sem streak).
 * Usa MaterialTheme.colorScheme para respeitar o tema do usuário (light/dark).
 */
@Composable
private fun InactiveFlame(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val centerX = size.toPx() / 2
            val centerY = size.toPx() / 2

            // Chama apagada com cor do tema (subtle)
            val path = createFlamePath(centerX, centerY, size.toPx() * 0.4f, 0f)
            drawPath(
                path = path,
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
            )
        }

        Text(
            text = "0",
            style = MaterialTheme.typography.labelMedium,
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

/**
 * Desenha a chama no canvas.
 */
private fun DrawScope.drawFlame(
    cache: FlameDrawCache,
    flicker: Float,
    coreScale: Float
) {
    val centerX = size.width / 2
    val centerY = size.height / 2
    val baseRadius = size.minDimension * 0.35f

    // Camada externa (glow)
    val glowPath = createFlamePath(
        centerX = centerX,
        centerY = centerY,
        radius = baseRadius * (1.1f + flicker * 0.1f),
        flicker = flicker,
        path = cache.glowPath
    )
    drawPath(path = glowPath, brush = cache.glowBrush)

    // Camada principal
    val mainPath = createFlamePath(
        centerX = centerX,
        centerY = centerY,
        radius = baseRadius * (1f + flicker * 0.05f),
        flicker = flicker,
        path = cache.mainPath
    )
    drawPath(path = mainPath, brush = cache.mainBrush)

    // Core brilhante
    val coreRadius = baseRadius * 0.4f * coreScale
    val coreCenter = Offset(centerX, centerY + baseRadius * 0.2f)

    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                GamificationColors.FireCore.copy(alpha = 0.9f),
                GamificationColors.FireYellow.copy(alpha = 0.5f),
                Color.Transparent
            ),
            center = coreCenter,
            radius = coreRadius
        ),
        radius = coreRadius,
        center = coreCenter
    )
}

/**
 * Objetos de desenho reutilizáveis da chama (por nível): 2 Paths e 2 Brushes.
 * Brushes de gradiente não dependem do tamanho do canvas (o shader é criado no draw).
 */
private class FlameDrawCache(level: FlameLevel) {
    val glowPath = Path()
    val mainPath = Path()
    val glowBrush: Brush = Brush.verticalGradient(
        colors = level.gradientColors.map { it.copy(alpha = 0.3f) }
    )
    val mainBrush: Brush = Brush.verticalGradient(colors = level.gradientColors)
}

/**
 * Cria o path da forma de chama.
 */
private fun createFlamePath(
    centerX: Float,
    centerY: Float,
    radius: Float,
    flicker: Float,
    path: Path = Path()
): Path {
    return path.apply {
        rewind()
        // Ponto inferior (base da chama)
        val bottomY = centerY + radius * 0.8f

        // Ponto superior (ponta da chama)
        val topY = centerY - radius * 1.2f

        // Oscilação lateral
        val lateralOffset = sin(flicker * Math.PI.toFloat()) * radius * 0.1f

        moveTo(centerX, bottomY)

        // Lado esquerdo
        cubicTo(
            centerX - radius * 0.6f, centerY + radius * 0.3f,
            centerX - radius * 0.8f + lateralOffset, centerY - radius * 0.2f,
            centerX - radius * 0.3f + lateralOffset, topY + radius * 0.3f
        )

        // Ponta
        cubicTo(
            centerX - radius * 0.1f + lateralOffset, topY,
            centerX + radius * 0.1f + lateralOffset, topY,
            centerX + radius * 0.3f + lateralOffset, topY + radius * 0.3f
        )

        // Lado direito
        cubicTo(
            centerX + radius * 0.8f + lateralOffset, centerY - radius * 0.2f,
            centerX + radius * 0.6f, centerY + radius * 0.3f,
            centerX, bottomY
        )

        close()
    }
}

// ==================== Componentes Compostos ====================

/**
 * Badge de streak com chama e informações.
 */
@Composable
fun StreakBadge(
    streak: Int,
    modifier: Modifier = Modifier,
    showDaysLabel: Boolean = true
) {
    val level = FlameLevel.fromStreak(streak)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                brush = Brush.horizontalGradient(
                    colors = if (level != FlameLevel.NONE) {
                        level.colors.map { it.copy(alpha = 0.2f) }
                    } else {
                        val subtle = MaterialTheme.colorScheme.onSurfaceVariant
                        listOf(subtle.copy(alpha = 0.08f), subtle.copy(alpha = 0.08f))
                    }
                )
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StreakFlame(
            streak = streak,
            size = 32.dp,
            showLabel = false
        )

        Column {
            Text(
                text = stringResource(R.string.streak_games_count, streak),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (showDaysLabel) {
                Text(
                    text = stringResource(level.displayNameRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (level != FlameLevel.NONE) {
                        level.colors.first()
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

/**
 * Indicador compacto de streak para listas.
 */
@Composable
fun CompactStreakIndicator(
    streak: Int,
    modifier: Modifier = Modifier
) {
    if (streak <= 0) return

    val level = FlameLevel.fromStreak(streak)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(level.colors.first().copy(alpha = 0.15f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        StreakFlame(
            streak = streak,
            size = 16.dp,
            showLabel = false
        )

        Text(
            text = "$streak",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = level.colors.first()
        )
    }
}

/**
 * Card de streak com informações detalhadas.
 */
@Composable
fun StreakCard(
    currentStreak: Int,
    bestStreak: Int,
    modifier: Modifier = Modifier
) {
    val level = FlameLevel.fromStreak(currentStreak)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StreakFlame(
            streak = currentStreak,
            size = 64.dp,
            showLabel = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Barra de progresso para próximo nível
        val nextLevel = FlameLevel.entries.firstOrNull { it.minStreak > currentStreak }
        if (nextLevel != null) {
            val levelSpan = (nextLevel.minStreak - level.minStreak).coerceAtLeast(1)
            val progress = ((currentStreak - level.minStreak).toFloat() / levelSpan.toFloat())
                .coerceIn(0f, 1f)

            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(
                        R.string.streak_next_level,
                        stringResource(nextLevel.displayNameRes)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(4.dp))

                Box(
                    modifier = Modifier
                        .height(4.dp)
                        .width(120.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .semantics(mergeDescendants = true) {
                            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(120.dp * progress)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                brush = Brush.horizontalGradient(level.gradientColors)
                            )
                    )
                }

                Text(
                    text = stringResource(
                        R.string.streak_games_remaining,
                        nextLevel.minStreak - currentStreak
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Melhor streak
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.streak_record),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.streak_games_count, bestStreak),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (currentStreak >= bestStreak && currentStreak > 0) {
                    GamificationColors.FireOrange
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
}

/**
 * Animação de celebração quando atinge novo nível de streak.
 */
@Composable
fun StreakLevelUpAnimation(
    newLevel: FlameLevel,
    onAnimationComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scale = remember { Animatable(0f) }
    val reducedMotion = rememberReduceMotion()

    LaunchedEffect(newLevel) {
        scale.animateTo(
            targetValue = 1.2f,
            animationSpec = tween(
                durationMillis = MotionDuration.getMedium(reducedMotion),
                easing = MotionEasing.Standard
            )
        )
        scale.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = MotionDuration.getShort(reducedMotion),
                easing = MotionEasing.Standard
            )
        )
        onAnimationComplete()
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // graphicsLayer: escala na fase de draw, sem re-medir/re-layout a cada frame
            StreakFlame(
                streak = newLevel.minStreak,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
                size = 80.dp,
                showLabel = false
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(newLevel.displayNameRes),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = newLevel.colors.first()
            )

            Text(
                text = stringResource(R.string.streak_unlocked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
