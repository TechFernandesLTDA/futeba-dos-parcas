package com.futebadosparcas.ui.livegame

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.domain.model.LivePlayerStats
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.ShimmerBox
import com.futebadosparcas.util.ContrastHelper
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.theme.AppDimensions

/**
 * LiveStatsScreen - Exibe estatísticas ao vivo dos jogadores
 *
 * Mostra:
 * - Lista de jogadores com suas estatísticas
 * - Gols, assistências, defesas (goleiro)
 * - Cartões amarelos e vermelhos
 * - Status: jogando ou substituído
 * - Posição do jogador
 *
 * Features:
 * - Auto-atualização via Firestore
 * - Ordenação por gols (automática no ViewModel)
 * - Loading state com shimmer
 * - Empty state quando sem jogadores
 * - Cores por time
 */
@Composable
fun LiveStatsScreen(
    viewModel: LiveStatsViewModel,
    onPlayerClick: (playerId: String) -> Unit = {},
    gameId: String = ""
) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    LaunchedEffect(gameId) {
        if (gameId.isNotEmpty()) {
            viewModel.observeStats(gameId)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (error != null) {
            EmptyState(
                type = EmptyStateType.Error(
                    title = stringResource(R.string.error),
                    description = error.orEmpty(),
                    actionLabel = stringResource(R.string.retry),
                    onRetry = { viewModel.observeStats(gameId) }
                ),
                modifier = Modifier.fillMaxSize()
            )
        } else if (stats.isEmpty()) {
            EmptyState(
                type = EmptyStateType.NoData(
                    title = stringResource(R.string.live_game_no_stats),
                    description = stringResource(R.string.live_game_no_stats_description),
                    icon = Icons.Default.BarChart
                ),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LiveStatsContent(
                stats = stats,
                onPlayerClick = onPlayerClick
            )
        }
    }
}

/**
 * Conteúdo quando temos estatísticas
 */
@Composable
private fun LiveStatsContent(
    stats: List<LivePlayerStats>,
    onPlayerClick: (playerId: String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(stats, key = { it.id }, contentType = { "player_stats" }) { playerStats ->
            PlayerStatsCard(
                stats = playerStats,
                onClick = { onPlayerClick(playerStats.playerId) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Card de estatísticas do jogador
 */
@Composable
private fun PlayerStatsCard(
    stats: LivePlayerStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 100.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Avatar do jogador
            Surface(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                shape = CircleShape
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stats.playerName.firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Informações do jogador
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.Center
            ) {
                // Nome e posição
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stats.playerName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    // Badge de posição
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = stats.position.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    // Badge de status
                    if (!stats.isPlaying) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = stringResource(R.string.live_game_substituted_out),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Estatísticas em grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Gols
                    StatBadge(
                        label = "⚽",
                        value = stats.goals.toString(),
                        modifier = Modifier.weight(1f),
                        isPrimary = true
                    )

                    // Assistências
                    StatBadge(
                        label = "🎯",
                        value = stats.assists.toString(),
                        modifier = Modifier.weight(1f)
                    )

                    // Defesas (exibe sempre que houver defesas > 0 ou posição for goleiro)
                    if (stats.saves > 0 || stats.position.lowercase() in listOf("goleiro", "goalkeeper")) {
                        StatBadge(
                            label = "🧤",
                            value = stats.saves.toString(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Gols contra (quando houver)
                    if (stats.ownGoals > 0) {
                        StatBadge(
                            label = "🥅",
                            value = stats.ownGoals.toString(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Cartões
                    if (stats.yellowCards > 0 || stats.redCards > 0) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (stats.yellowCards > 0) {
                                Surface(
                                    shape = RoundedCornerShape(2.dp),
                                    color = com.futebadosparcas.ui.theme.MatchEventColors.YellowCard
                                ) {
                                    Text(
                                        text = "×${stats.yellowCards}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ContrastHelper.getContrastingTextColor(com.futebadosparcas.ui.theme.MatchEventColors.YellowCard),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                            }

                            if (stats.redCards > 0) {
                                Surface(
                                    shape = RoundedCornerShape(2.dp),
                                    color = com.futebadosparcas.ui.theme.MatchEventColors.RedCard
                                ) {
                                    Text(
                                        text = "×${stats.redCards}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ContrastHelper.getContrastingTextColor(com.futebadosparcas.ui.theme.MatchEventColors.RedCard),
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Badge para mostrar uma estatística
 */
@Composable
private fun StatBadge(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    isPrimary: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isPrimary) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
        } else {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f)
        },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = MaterialTheme.typography.labelSmall.fontSize * 1.2f
            )

            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isPrimary) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
