package com.futebadosparcas.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.futebadosparcas.ui.components.CachedProfileImage
import com.futebadosparcas.ui.home.GamificationSummary
import com.futebadosparcas.ui.components.team.TeamBadgeById
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.util.HapticManager
import com.futebadosparcas.util.LevelBadgeHelper
import androidx.compose.ui.res.painterResource
import com.futebadosparcas.ui.adaptive.rememberWindowSizeClass
import com.futebadosparcas.ui.adaptive.AdaptiveSpacing
import com.futebadosparcas.ui.adaptive.rememberAdaptiveSpacing
import com.futebadosparcas.R
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
@Composable
fun ExpressiveHubHeader(
    user: com.futebadosparcas.domain.model.User,
    summary: GamificationSummary,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier,
    statistics: com.futebadosparcas.domain.model.Statistics? = null,
    hapticManager: HapticManager? = null,
    onLevelClick: () -> Unit = {}
) {
    val windowSizeClass = rememberWindowSizeClass()
    val spacing = rememberAdaptiveSpacing()

    // VERSÃO ESTÁTICA para scroll suave - SEM animação
    val animatedProgress = (summary.progressPercent / 100f).coerceIn(0f, 1f)

    // Tamanhos adaptativos
    val photoSize = if (windowSizeClass.isCompact) 64.dp else 80.dp
    val badgeSize = if (windowSizeClass.isCompact) 28.dp else 36.dp
    val surfacePadding = if (windowSizeClass.isCompact) spacing.md else spacing.lg

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier
            .fillMaxWidth()
            .padding(spacing.contentPaddingHorizontal),
        shadowElevation = AppDimensions.elevation_none
    ) {
        Column(
            modifier = Modifier
                .padding(surfacePadding)
        ) {
            // Layout adaptativo: coluna única em compact, duas colunas em medium+
            if (windowSizeClass.isCompact) {
                // Layout compacto (portrait)
                CompactHeaderLayout(
                    user = user,
                    summary = summary,
                    statistics = statistics,
                    animatedProgress = animatedProgress,
                    photoSize = photoSize,
                    badgeSize = badgeSize,
                    onProfileClick = onProfileClick,
                    onLevelClick = onLevelClick,
                    hapticManager = hapticManager
                )
            } else {
                // Layout expandido (landscape/tablet)
                ExpandedHeaderLayout(
                    user = user,
                    summary = summary,
                    statistics = statistics,
                    animatedProgress = animatedProgress,
                    photoSize = photoSize,
                    badgeSize = badgeSize,
                    spacing = spacing,
                    onProfileClick = onProfileClick,
                    onLevelClick = onLevelClick,
                    hapticManager = hapticManager
                )
            }
        }
    }
}

@Composable
private fun CompactHeaderLayout(
    user: com.futebadosparcas.domain.model.User,
    summary: GamificationSummary,
    statistics: com.futebadosparcas.domain.model.Statistics?,
    animatedProgress: Float,
    photoSize: Dp,
    badgeSize: Dp,
    onProfileClick: () -> Unit,
    onLevelClick: () -> Unit,
    hapticManager: HapticManager?
) {
    val openProfileLabel = stringResource(R.string.hub_open_profile, user.getDisplayName())
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        // Foto do Usuário com Brasão
        Box(
            modifier = Modifier
                .clickable(
                    role = Role.Button,
                    onClickLabel = openProfileLabel
                ) {
                    hapticManager?.tick()
                    onProfileClick()
                }
                .semantics { contentDescription = openProfileLabel }
        ) {
            CachedProfileImage(
                photoUrl = user.photoUrl,
                userName = user.name,
                size = photoSize
            )

            // Brasão de Nível
            AsyncImage(
                model = LevelBadgeHelper.getBadgeForLevel(summary.level),
                contentDescription = LevelBadgeHelper.getBadgeDescription(summary.level, summary.levelName),
                modifier = Modifier
                    .size(badgeSize)
                    .align(Alignment.BottomEnd)
                    .offset(x = AppDimensions.spacing_extraSmall, y = AppDimensions.spacing_extraSmall)
            )
        }

        Spacer(modifier = Modifier.width(AppDimensions.spacing_large))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.hub_welcome_back),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = user.getDisplayName(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(AppDimensions.spacing_extraSmall))
                TeamBadgeById(
                    teamId = user.favoriteTeam,
                    iconSize = 28
                )
            }
        }

        // Badge de Nível (Expressivo) - Clicável para Rumo ao Estrelato
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .height(AppDimensions.spacing_huge)
                .clickable {
                    hapticManager?.tick()
                    onLevelClick()
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = AppDimensions.spacing_medium)
            ) {
                Text(
                    text = stringResource(R.string.hub_level_short, summary.level),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(20.dp))

    // Barra de XP
    XpProgressSection(summary = summary, animatedProgress = animatedProgress)

    if (statistics != null) {
        Spacer(modifier = Modifier.height(AppDimensions.spacing_large))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(AppDimensions.spacing_large))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            HeaderStatItem(stringResource(R.string.hub_stat_games), statistics.totalGames.toString())
            HeaderStatItem(stringResource(R.string.hub_stat_goals), statistics.totalGoals.toString())
            HeaderStatItem(stringResource(R.string.hub_stat_assists), statistics.totalAssists.toString())
            HeaderStatItem(stringResource(R.string.hub_stat_mvp), statistics.mvpCount.toString())
        }
    }
}

@Composable
private fun ExpandedHeaderLayout(
    user: com.futebadosparcas.domain.model.User,
    summary: GamificationSummary,
    statistics: com.futebadosparcas.domain.model.Statistics?,
    animatedProgress: Float,
    photoSize: Dp,
    badgeSize: Dp,
    spacing: com.futebadosparcas.ui.adaptive.AdaptiveSpacing,
    onProfileClick: () -> Unit,
    onLevelClick: () -> Unit,
    hapticManager: HapticManager?
) {
    val openProfileLabel = stringResource(R.string.hub_open_profile, user.getDisplayName())
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.lg)
    ) {
        // Coluna esquerda: Foto e info do usuário
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .clickable(
                        role = Role.Button,
                        onClickLabel = openProfileLabel
                    ) {
                        hapticManager?.tick()
                        onProfileClick()
                    }
                    .semantics { contentDescription = openProfileLabel }
            ) {
                CachedProfileImage(
                    photoUrl = user.photoUrl,
                    userName = user.name,
                    size = photoSize
                )

                AsyncImage(
                    model = LevelBadgeHelper.getBadgeForLevel(summary.level),
                    contentDescription = LevelBadgeHelper.getBadgeDescription(summary.level, summary.levelName),
                    modifier = Modifier
                        .size(badgeSize)
                        .align(Alignment.BottomEnd)
                        .offset(x = AppDimensions.spacing_extraSmall, y = AppDimensions.spacing_extraSmall)
                )
            }

            Spacer(modifier = Modifier.width(spacing.md))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.hub_welcome_back),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = user.getDisplayName(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(AppDimensions.spacing_extraSmall))
                    TeamBadgeById(
                        teamId = user.favoriteTeam,
                        iconSize = 28
                    )
                }

                Spacer(modifier = Modifier.height(spacing.xs))

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(36.dp)
                        .clickable {
                            hapticManager?.tick()
                            onLevelClick()
                        }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_large)
                    ) {
                        Text(
                            text = stringResource(R.string.hub_level_full, summary.level, summary.levelName),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Coluna direita: Estatísticas (se disponível)
        if (statistics != null) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                HeaderStatItem(stringResource(R.string.hub_stat_games), statistics.totalGames.toString())
                HeaderStatItem(stringResource(R.string.hub_stat_goals), statistics.totalGoals.toString())
                HeaderStatItem(stringResource(R.string.hub_stat_assists), statistics.totalAssists.toString())
                HeaderStatItem(stringResource(R.string.hub_stat_mvp), statistics.mvpCount.toString())
            }
        }
    }

    Spacer(modifier = Modifier.height(spacing.md))

    // Barra de XP (full width)
    XpProgressSection(summary = summary, animatedProgress = animatedProgress)
}

@Composable
private fun XpProgressSection(
    summary: GamificationSummary,
    animatedProgress: Float
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = summary.levelName.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${summary.progressPercent}%",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(AppDimensions.spacing_small))

        // Barra de Progresso Customizada (Gradiente)
        val clampedProgress = animatedProgress.coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppDimensions.spacing_medium)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(clampedProgress, 0f..1f) }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clampedProgress)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                GamificationColors.XpGreen,
                                GamificationColors.XpLightGreen
                            )
                        )
                    )
            )
        }

        Spacer(modifier = Modifier.height(AppDimensions.spacing_small))

        Text(
            text = if (summary.isMaxLevel) stringResource(R.string.hub_max_level_reached)
                   else stringResource(R.string.hub_xp_remaining, summary.nextLevelXp, summary.nextLevelName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun HeaderStatItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
