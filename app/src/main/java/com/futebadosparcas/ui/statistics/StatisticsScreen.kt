package com.futebadosparcas.ui.statistics

import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.koin.compose.viewmodel.koinViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.futebadosparcas.domain.model.PlayerRankingItem
import com.futebadosparcas.ui.components.modern.EmptyState
import com.futebadosparcas.ui.components.modern.ErrorState
import com.futebadosparcas.ui.components.ShimmerBox
import com.futebadosparcas.ui.components.CachedProfileImage
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.util.ContrastHelper
import com.futebadosparcas.util.LevelBadgeHelper
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth

/**
 * Tela principal de Estatísticas com Jetpack Compose
 *
 * Exibe:
 * - Estatísticas pessoais do jogador (jogos, gols, assistências, presença)
 * - Gráfico de evolução de gols
 * - Top Artilheiros
 * - Top Goleiros
 * - Melhores Jogadores
 */
@Composable
fun StatisticsScreen(
    viewModel: StatisticsViewModel = koinViewModel(),
    onNavigateToRanking: () -> Unit,
    onNavigateToEvolution: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToLeague: () -> Unit = {},
    onPlayerClick: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    StatisticsContent(
        uiState = uiState,
        onRefresh = { viewModel.loadStatistics(forceRefresh = true) },
        onNavigateToRanking = onNavigateToRanking,
        onNavigateToEvolution = onNavigateToEvolution,
        onNavigateToLeague = onNavigateToLeague,
        onPlayerClick = onPlayerClick,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatisticsContent(
    uiState: StatisticsUiState,
    onRefresh: () -> Unit,
    onNavigateToRanking: () -> Unit,
    onNavigateToEvolution: () -> Unit,
    onNavigateToLeague: () -> Unit,
    onPlayerClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isRefreshing = uiState is StatisticsUiState.Loading

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        when (uiState) {
            is StatisticsUiState.Loading -> {
                StatisticsLoadingState()
            }
            is StatisticsUiState.Success -> {
                StatisticsSuccessContent(
                    statistics = uiState.statistics,
                    onNavigateToRanking = onNavigateToRanking,
                    onNavigateToEvolution = onNavigateToEvolution,
                    onNavigateToLeague = onNavigateToLeague,
                    onPlayerClick = onPlayerClick
                )
            }
            is StatisticsUiState.Empty -> {
                EmptyState(
                    icon = Icons.Default.BarChart,
                    title = stringResource(R.string.statistics_empty_title),
                    message = stringResource(R.string.statistics_empty_description)
                )
            }
            is StatisticsUiState.Error -> {
                ErrorState(
                    message = uiState.message,
                    onRetry = onRefresh,
                    actionText = stringResource(R.string.retry)
                )
            }
        }
    }
}

/**
 * Estado de Loading com Shimmer
 */
@Composable
private fun StatisticsLoadingState(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(AppDimensions.spacing_large),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_large)
    ) {
        // Título shimmer
        ShimmerBox(
            modifier = Modifier
                .width(200.dp)
                .height(32.dp),
            cornerRadius = 8.dp
        )

        // Botões de navegação shimmer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            repeat(2) {
                ShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    cornerRadius = 8.dp
                )
            }
        }

        // Card de estatísticas shimmer
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(AppDimensions.radius_large),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(AppDimensions.spacing_large),
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_large)
            ) {
                ShimmerBox(
                    modifier = Modifier
                        .width(150.dp)
                        .height(24.dp),
                    cornerRadius = 8.dp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
                ) {
                    repeat(2) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
                        ) {
                            ShimmerBox(
                                modifier = Modifier.size(32.dp),
                                cornerRadius = 16.dp
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .width(60.dp)
                                    .height(32.dp),
                                cornerRadius = 8.dp
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .width(50.dp)
                                    .height(16.dp),
                                cornerRadius = 4.dp
                            )
                        }
                    }
                }
            }
        }

        // Rankings shimmer
        repeat(3) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(80.dp),
                cornerRadius = 12.dp
            )
        }
    }
}

/**
 * Conteúdo de sucesso com todas as estatísticas
 */
@Composable
private fun StatisticsSuccessContent(
    statistics: CombinedStatistics,
    onNavigateToRanking: () -> Unit,
    onNavigateToEvolution: () -> Unit,
    onNavigateToLeague: () -> Unit,
    onPlayerClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(AppDimensions.spacing_large),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_large)
    ) {
        // Título
        item {
            Text(
                text = stringResource(R.string.statistics_my_stats),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Botões de navegação
        item {
            NavigationButtons(
                onNavigateToRanking = onNavigateToRanking,
                onNavigateToEvolution = onNavigateToEvolution,
                onNavigateToLeague = onNavigateToLeague
            )
        }

        // Card de estatísticas pessoais
        item {
            PersonalStatsCard(statistics = statistics.myStats)
        }

        // Gráfico de evolução de gols
        if (statistics.goalEvolution.isNotEmpty()) {
            item {
                GoalEvolutionCard(goalEvolution = statistics.goalEvolution)
            }
        }

        // Seção de Rankings
        item {
            Text(
                text = stringResource(R.string.statistics_rankings_general),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = AppDimensions.spacing_large)
            )
        }

        // Top Artilheiros
        if (statistics.topScorers.isNotEmpty()) {
            item {
                RankingSection(
                    title = stringResource(R.string.statistics_top_scorers),
                    rankingItems = statistics.topScorers,
                    icon = Icons.Default.SportsScore,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                    onPlayerClick = onPlayerClick
                )
            }
        }

        // Top Goleiros
        if (statistics.topGoalkeepers.isNotEmpty()) {
            item {
                RankingSection(
                    title = stringResource(R.string.statistics_top_goalkeepers),
                    rankingItems = statistics.topGoalkeepers,
                    icon = Icons.Default.Shield,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    onPlayerClick = onPlayerClick
                )
            }
        }

        // Melhores Jogadores
        if (statistics.bestPlayers.isNotEmpty()) {
            item {
                RankingSection(
                    title = stringResource(R.string.statistics_best_players),
                    rankingItems = statistics.bestPlayers,
                    icon = Icons.Default.Star,
                    iconTint = GamificationColors.Gold,
                    onPlayerClick = onPlayerClick
                )
            }
        }
    }
}

/**
 * Botões de navegação para Liga, Ranking e Evolução
 */
@Composable
private fun NavigationButtons(
    onNavigateToRanking: () -> Unit,
    onNavigateToEvolution: () -> Unit,
    onNavigateToLeague: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
    ) {
        // Botão principal: Liga (com seletor de período)
        Button(
            onClick = onNavigateToLeague,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary
            )
        ) {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
            Text(stringResource(R.string.statistics_league))
        }

        // Botões secundários: Ranking e Evolução
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            OutlinedButton(
                onClick = onNavigateToRanking,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Leaderboard,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
                Text(stringResource(R.string.statistics_rankings_general))
            }

            OutlinedButton(
                onClick = onNavigateToEvolution,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
                Text(stringResource(R.string.statistics_evolution))
            }
        }
    }
}

/**
 * Card de estatísticas pessoais
 */
@Composable
private fun PersonalStatsCard(
    statistics: com.futebadosparcas.domain.model.Statistics,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(AppDimensions.spacing_large),
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_large)
        ) {
            Text(
                text = stringResource(R.string.statistics_my_stats),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Primeira linha: Jogos e Gols
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
            ) {
                StatItem(
                    icon = Icons.Default.CalendarMonth,
                    iconTint = MaterialTheme.colorScheme.primary,
                    value = statistics.totalGames.toString(),
                    label = stringResource(R.string.games),
                    modifier = Modifier.weight(1f)
                )
                StatItem(
                    icon = Icons.Default.SportsScore,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                    value = statistics.totalGoals.toString(),
                    label = stringResource(R.string.goals),
                    modifier = Modifier.weight(1f)
                )
            }

            // Segunda linha: Melhor Jogador e Presença
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
            ) {
                StatItem(
                    icon = Icons.Default.Star,
                    iconTint = GamificationColors.Gold,
                    value = statistics.mvpCount.toString(),
                    label = stringResource(R.string.statistics_best_players),
                    modifier = Modifier.weight(1f)
                )
                StatItem(
                    icon = Icons.Default.CheckCircle,
                    iconTint = MaterialTheme.colorScheme.primary,
                    value = "${if (statistics.totalGames > 0) 100 else 0}%",
                    label = stringResource(R.string.presence_rate),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Item individual de estatística
 */
@Composable
private fun StatItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(AppDimensions.spacing_medium),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(32.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Card com gráfico de evolução de gols
 */
@Composable
private fun GoalEvolutionCard(
    goalEvolution: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(AppDimensions.spacing_large),
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_large)
        ) {
            Text(
                text = stringResource(R.string.statistics_goal_evolution),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            GoalEvolutionChart(
                data = goalEvolution,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            )
        }
    }
}

/**
 * Gráfico de evolução de gols (simplificado com Canvas)
 */
@Composable
private fun GoalEvolutionChart(
    data: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface

    if (data.isEmpty()) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.statistics_no_data),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    // Mantém a ordem cronológica do map (LinkedHashMap) — ordenar por chave quebra "1/2026" vs "11/2025".
    val sortedData = remember(data) { data.entries.toList() }
    val maxValue = remember(sortedData) { (sortedData.maxOfOrNull { it.value } ?: 1).coerceAtLeast(1) }
    val density = LocalDensity.current
    val areaBrush = remember(primaryColor) {
        Brush.verticalGradient(
            colors = listOf(primaryColor.copy(alpha = 0.3f), primaryColor.copy(alpha = 0.05f))
        )
    }
    val lineStroke = remember(density) {
        Stroke(width = with(density) { 3.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    Column(modifier = modifier) {
        // Gráfico
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .padding(vertical = AppDimensions.spacing_small)
                .drawWithCache {
                    val spacing = size.width / (sortedData.size - 1).coerceAtLeast(1)
                    val heightScale = size.height / maxValue.toFloat()
                    val points = sortedData.mapIndexed { index, entry ->
                        Offset(index * spacing, size.height - (entry.value * heightScale))
                    }
                    val areaPath = Path().apply {
                        moveTo(0f, size.height)
                        points.forEach { lineTo(it.x, it.y) }
                        lineTo(size.width, size.height)
                        close()
                    }
                    val linePath = Path().apply {
                        points.forEachIndexed { index, point ->
                            if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                        }
                    }
                    val gridStroke = 1.dp.toPx()
                    val outerRadius = 5.dp.toPx()
                    val innerRadius = 3.dp.toPx()
                    val gridColor = onSurfaceVariant.copy(alpha = 0.2f)

                    onDrawBehind {
                        // Grade horizontal
                        val gridLines = 4
                        repeat(gridLines) { i ->
                            val y = size.height * i / (gridLines - 1)
                            drawLine(
                                color = gridColor,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = gridStroke
                            )
                        }
                        // Área preenchida (gradiente)
                        drawPath(path = areaPath, brush = areaBrush)
                        // Linha
                        drawPath(path = linePath, color = primaryColor, style = lineStroke)
                        // Pontos
                        points.forEach { point ->
                            drawCircle(color = primaryColor, radius = outerRadius, center = point)
                            drawCircle(color = surfaceColor, radius = innerRadius, center = point)
                        }
                    }
                }
        )

        // Labels de data (eixo X)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            sortedData.forEachIndexed { index, entry ->
                if (index == 0 || index == sortedData.size - 1 || sortedData.size < 5) {
                    Text(
                        text = entry.key,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = MaterialTheme.typography.labelSmall.fontSize
                    )
                }
            }
        }
    }
}

/**
 * Seção de ranking com título e lista de jogadores
 */
@Composable
private fun RankingSection(
    title: String,
    rankingItems: List<PlayerRankingItem>,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    onPlayerClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
    ) {
        // Título da seção com ícone
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }

        // Lista de jogadores
        Column(
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            rankingItems.take(5).forEach { item ->
                RankingItem(
                    item = item,
                    onPlayerClick = onPlayerClick
                )
            }
        }
    }
}

/**
 * Item individual de ranking
 */
@Composable
private fun RankingItem(
    item: PlayerRankingItem,
    onPlayerClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val gamesLabel = stringResource(R.string.statistics_jogos)
    val averageLabel = stringResource(R.string.statistics_average)
    val locale = java.util.Locale.getDefault()
    val statsLine = remember(item.gamesPlayed, item.average, gamesLabel, averageLabel, locale) {
        "${item.gamesPlayed} $gamesLabel • $averageLabel: ${String.format(locale, "%.1f", item.average)}"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onPlayerClick(item.userId) },
        shape = RoundedCornerShape(AppDimensions.radius_medium),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
        ) {
            // Posição com destaque para top 3
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                val rankColor = when (item.rank) {
                    1 -> GamificationColors.Gold
                    2 -> GamificationColors.Silver
                    3 -> GamificationColors.Bronze
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(rankColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.rank.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (item.rank <= 3) ContrastHelper.getContrastingTextColor(rankColor) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Avatar do jogador com badge de nível
            Box(modifier = Modifier.size(48.dp)) {
                CachedProfileImage(
                    photoUrl = item.photoUrl,
                    userName = item.playerName,
                    size = 48.dp
                )

                AsyncImage(
                    model = LevelBadgeHelper.getBadgeForLevel(item.level),
                    contentDescription = stringResource(R.string.statistics_level_badge, item.level),
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.BottomEnd)
                )
            }

            // Informações do jogador
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.playerName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Pontuação/Valor
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.value.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.statistics_points),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
