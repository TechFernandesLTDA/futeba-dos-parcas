package com.futebadosparcas.ui.badges

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import com.futebadosparcas.ui.components.design.AppTopBar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.koin.compose.viewmodel.koinViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.data.model.Badge
import com.futebadosparcas.data.model.BadgeRarity
import com.futebadosparcas.data.model.BadgeType
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.animation.BadgeConfetti
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.ui.theme.LocalIsDarkTheme
import com.futebadosparcas.ui.theme.MotionDuration
import com.futebadosparcas.ui.theme.MotionEasing
import com.futebadosparcas.ui.theme.rememberReduceMotion
import java.text.SimpleDateFormat
import java.util.*
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth

/**
 * Tela principal de Badges/Conquistas em Jetpack Compose
 *
 * Features:
 * - Grid responsivo com badges
 * - Header com progresso total
 * - Filtros por categoria
 * - Estados: Loading (Shimmer), Empty, Success, Error
 * - Dialog de detalhes ao clicar
 * - Animações de desbloqueio
 * - Material3 com cores temáticas
 */
@Composable
fun BadgesScreen(
    modifier: Modifier = Modifier,
    viewModel: BadgesViewModel = koinViewModel(),
    onBackClick: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            BadgesTopBar(onBackClick = onBackClick)
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when (val state = uiState) {
                is BadgesUiState.Loading -> {
                    BadgesLoadingState()
                }
                is BadgesUiState.Error -> {
                    BadgesErrorState(
                        message = state.message,
                        onRetry = { viewModel.loadBadges() }
                    )
                }
                is BadgesUiState.Empty -> {
                    com.futebadosparcas.ui.components.modern.EmptyState(
                        icon = Icons.Default.EmojiEvents,
                        title = stringResource(R.string.badges_empty_title),
                        message = stringResource(R.string.badges_empty_message)
                    )
                }
                is BadgesUiState.Success -> {
                    BadgesSuccessContent(
                        state = state,
                        onCategorySelected = { category ->
                            viewModel.filterByCategory(category)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Top bar com título e botão de voltar
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BadgesTopBar(
    onBackClick: (() -> Unit)?
) {
    if (onBackClick != null) {
        AppTopBar.Secondary(
            titleResId = R.string.badges_title,
            onNavigateBack = onBackClick
        )
    } else {
        AppTopBar.Simple(
            titleResId = R.string.badges_title
        )
    }
}

/**
 * Conteúdo de sucesso com badges
 */
@Composable
private fun BadgesSuccessContent(
    state: BadgesUiState.Success,
    onCategorySelected: (BadgeCategory?) -> Unit
) {
    var selectedBadge by remember { mutableStateOf<BadgeWithData?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header com progresso
        BadgeProgressHeader(
            totalUnlocked = state.totalUnlocked,
            totalAvailable = BadgeType.entries.size
        )

        // Filtros por categoria
        BadgeCategoryTabs(
            selectedCategory = state.selectedCategory,
            onCategorySelected = onCategorySelected
        )

        // Grid de badges
        if (state.filteredBadges.isEmpty()) {
            // Empty state
            EmptyState(
                type = EmptyStateType.NoData(
                    title = stringResource(R.string.badges_no_badges),
                    description = if (state.selectedCategory != null) {
                        stringResource(R.string.badges_no_badges_category)
                    } else {
                        stringResource(R.string.badges_no_badges_general)
                    },
                    icon = Icons.Default.EmojiEvents
                ),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            BadgesGrid(
                badges = state.filteredBadges,
                onBadgeClick = { badge ->
                    selectedBadge = badge
                }
            )
        }
    }

    // Dialog de detalhes
    selectedBadge?.let { badge ->
        BadgeDetailDialog(
            badgeWithData = badge,
            onDismiss = { selectedBadge = null }
        )
    }
}

/**
 * Header com progresso total de badges
 */
@Composable
private fun BadgeProgressHeader(
    totalUnlocked: Int,
    totalAvailable: Int
) {
    // Valor estático pré-calculado (clamp evita >100% / NaN quando unlocked > available)
    val staticProgress = if (totalAvailable > 0) {
        (totalUnlocked.toFloat() / totalAvailable).coerceIn(0f, 1f)
    } else 0f
    val percentage = (staticProgress * 100).toInt()
    val progressDescription = "${stringResource(R.string.badges_progress)}: $totalUnlocked/$totalAvailable"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.badges_progress),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Progresso circular
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = progressDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(staticProgress, 0f..1f)
                }
            ) {
                CircularProgressIndicator(
                    progress = { staticProgress },
                    modifier = Modifier.size(120.dp),
                    strokeWidth = 8.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "$totalUnlocked/$totalAvailable",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "$percentage%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.badges_unlocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
        }
    }
}

/**
 * Tabs de filtro por categoria
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BadgeCategoryTabs(
    selectedCategory: BadgeCategory?,
    onCategorySelected: (BadgeCategory?) -> Unit
) {
    SecondaryScrollableTabRow(
        selectedTabIndex = when (selectedCategory) {
            null -> 0
            BadgeCategory.PERFORMANCE -> 1
            BadgeCategory.PRESENCA -> 2
            BadgeCategory.COMUNIDADE -> 3
            BadgeCategory.NIVEL -> 4
        },
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
        edgePadding = 16.dp,
        divider = {}
    ) {
        Tab(
            selected = selectedCategory == null,
            onClick = { onCategorySelected(null) },
            text = { Text(stringResource(R.string.badges_all)) }
        )
        BadgeCategory.entries.forEach { category ->
            Tab(
                selected = selectedCategory == category,
                onClick = { onCategorySelected(category) },
                text = { Text(getCategoryEmoji(category) + " " + category.displayName) }
            )
        }
    }

    HorizontalDivider(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/**
 * Grid de badges
 */
@Composable
private fun BadgesGrid(
    badges: List<BadgeWithData>,
    onBadgeClick: (BadgeWithData) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(
            items = badges,
            key = { "${it.userBadge.id}_${it.badge.id}" },
            contentType = { "badge" }
        ) { badgeWithData ->
            BadgeCard(
                badgeWithData = badgeWithData,
                onClick = { onBadgeClick(badgeWithData) }
            )
        }
    }
}

/**
 * Card de badge individual
 */
@Composable
private fun BadgeCard(
    badgeWithData: BadgeWithData,
    onClick: () -> Unit
) {
    val badge = badgeWithData.badge
    val rarityColor = getRarityColor(badge.rarity)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp)
            .clickable(role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Rarity label
            BadgeRarityLabel(rarity = badge.rarity)

            Spacer(modifier = Modifier.height(8.dp))

            // Badge icon/emoji com borda colorida
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .border(
                        width = 3.dp,
                        color = rarityColor,
                        shape = CircleShape
                    )
                    .background(
                        color = rarityColor.copy(alpha = 0.1f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = getBadgeEmoji(badge.type),
                    style = MaterialTheme.typography.displayMedium,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Nome da badge
            Text(
                text = badge.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Descrição
            Text(
                text = badge.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(min = 36.dp)
            )

            // Count (se > 1)
            if (badgeWithData.userBadge.count > 1) {
                BadgeCountChip(count = badgeWithData.userBadge.count)
            } else {
                Spacer(modifier = Modifier.heightIn(min = 24.dp))
            }
        }
    }
}

/**
 * Label de raridade da badge
 */
@Composable
private fun BadgeRarityLabel(rarity: BadgeRarity) {
    val rarityText = when (rarity) {
        BadgeRarity.COMUM -> stringResource(R.string.badges_rarity_comum)
        BadgeRarity.RARO -> stringResource(R.string.badges_rarity_raro)
        BadgeRarity.EPICO -> stringResource(R.string.badges_rarity_epico)
        BadgeRarity.LENDARIO -> stringResource(R.string.badges_rarity_lendario)
    }

    val rarityColor = getRarityColor(rarity)

    Surface(
        shape = MaterialTheme.shapes.small,
        color = rarityColor.copy(alpha = 0.15f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "🏆 $rarityText",
            style = MaterialTheme.typography.labelSmall,
            color = rarityColor,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }
}

/**
 * Chip com contador de badges
 */
@Composable
private fun BadgeCountChip(count: Int) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.heightIn(min = 24.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "×",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Dialog com detalhes da badge
 */
@Composable
private fun BadgeDetailDialog(
    badgeWithData: BadgeWithData,
    onDismiss: () -> Unit
) {
    val badge = badgeWithData.badge
    val userBadge = badgeWithData.userBadge
    val rarityColor = getRarityColor(badge.rarity)

    // #2724: motion de celebração no desbloqueio de badge.
    // Respeita reduced-motion do sistema.
    val reduceMotion = rememberReduceMotion()
    var showConfetti by remember { mutableStateOf(false) }
    LaunchedEffect(reduceMotion) {
        showConfetti = !reduceMotion
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(contentAlignment = Alignment.Center) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header
                Text(
                    text = stringResource(R.string.badges_unlocked_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Badge icon grande com animação
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .border(
                            width = 4.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    rarityColor.copy(alpha = 0.5f),
                                    rarityColor,
                                    rarityColor.copy(alpha = 0.5f)
                                )
                            ),
                            shape = CircleShape
                        )
                        .background(
                            color = rarityColor.copy(alpha = 0.1f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = getBadgeEmoji(badge.type),
                        style = MaterialTheme.typography.displayLarge,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Nome da badge
                Text(
                    text = badge.name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Descrição
                Text(
                    text = badge.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Raridade
                BadgeRarityLabel(rarity = badge.rarity)

                Spacer(modifier = Modifier.height(16.dp))

                // XP Reward
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = GamificationColors.XpGreen.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = "+${badge.xpReward} XP",
                        style = MaterialTheme.typography.titleMedium,
                        color = GamificationColors.XpGreen,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Data de desbloqueio
                userBadge.unlockedAt?.let { date ->
                    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR")) }
                    Text(
                        text = stringResource(R.string.badge_unlocked_at, dateFormat.format(date)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Contador (se > 1)
                if (userBadge.count > 1) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.badge_count_times, userBadge.count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Botão de fechar
                FilledTonalButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(stringResource(R.string.badges_continue))
                }
            }
        }

            // Overlay de confete sobre o dialog de desbloqueio de badge.
            BadgeConfetti(
                visible = showConfetti,
                onAnimationEnd = { showConfetti = false }
            )
        }
    }
}

/**
 * Estado de loading com shimmer
 */
@Composable
private fun BadgesLoadingState() {
    // UMA única infiniteTransition compartilhada por todos os shimmers
    val translate = rememberShimmerTranslate()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header shimmer
        BadgeProgressHeaderShimmer(translate = translate)

        // Tabs shimmer
        Spacer(modifier = Modifier.height(8.dp))

        // Grid shimmer
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 140.dp),
            modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(6, key = { "shimmer_$it" }, contentType = { "shimmer" }) {
                BadgeCardShimmer(translate = translate)
            }
        }
    }
}

/**
 * Translação compartilhada do shimmer (uma única infiniteTransition).
 * Retorna State para ser lido apenas na fase de desenho (sem recomposição por frame).
 */
@Composable
private fun rememberShimmerTranslate(): State<Float> {
    val reducedMotion = rememberReduceMotion()
    if (reducedMotion) {
        return remember { mutableFloatStateOf(500f) }
    }
    val transition = rememberInfiniteTransition(label = "shimmer")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = MotionDuration.Long,
                easing = MotionEasing.Standard
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_translate"
    )
}

/**
 * Fundo shimmer desenhado na fase de draw a partir da translação compartilhada.
 */
@Composable
private fun Modifier.shimmerBackground(translate: State<Float>): Modifier {
    val base = MaterialTheme.colorScheme.surfaceVariant
    val shimmerColors = remember(base) {
        listOf(
            base.copy(alpha = 0.9f),
            base.copy(alpha = 0.5f),
            base.copy(alpha = 0.9f)
        )
    }
    return drawBehind {
        val t = translate.value
        drawRect(
            Brush.linearGradient(
                colors = shimmerColors,
                start = Offset(t - 1000f, t - 1000f),
                end = Offset(t, t)
            )
        )
    }
}

/**
 * Shimmer do header de progresso
 */
@Composable
private fun BadgeProgressHeaderShimmer(translate: State<Float>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = MaterialTheme.shapes.large
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .shimmerBackground(translate)
        )
    }
}

/**
 * Shimmer do card de badge
 */
@Composable
private fun BadgeCardShimmer(translate: State<Float>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp),
        shape = MaterialTheme.shapes.large
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .shimmerBackground(translate)
        )
    }
}

/**
 * Estado de erro
 */
@Composable
private fun BadgesErrorState(
    message: String,
    onRetry: () -> Unit
) {
    EmptyState(
        type = EmptyStateType.Error(
            title = stringResource(R.string.badges_error_title),
            description = message,
            onRetry = onRetry
        ),
        modifier = Modifier.fillMaxSize()
    )
}

// ==================== UTILS ====================

/**
 * Retorna o emoji para cada tipo de badge
 */
private fun getBadgeEmoji(type: BadgeType): String {
    return when (type) {
        BadgeType.HAT_TRICK -> "⚽"
        BadgeType.PAREDAO -> "🧤"
        BadgeType.ARTILHEIRO_MES -> "👑"
        BadgeType.FOMINHA -> "🔥"
        BadgeType.STREAK_7 -> "📅"
        BadgeType.STREAK_30 -> "🗓️"
        BadgeType.ORGANIZADOR_MASTER -> "📋"
        BadgeType.INFLUENCER -> "✨"
        BadgeType.LENDA -> "🏆"
        BadgeType.FAIXA_PRETA -> "🥋"
        BadgeType.MITO -> "💎"
        BadgeType.FIRST_GAME -> "⚽"
        BadgeType.STREAK_3 -> "🔥"
        BadgeType.MVP_1 -> "⭐"
        BadgeType.MVP_10 -> "🌟"
        BadgeType.MVP_50 -> "👑"
        BadgeType.GOALS_10 -> "🥅"
        BadgeType.GOALS_100 -> "⚽"
        BadgeType.GOALS_500 -> "🎯"
        BadgeType.ASSISTS_50 -> "👟"
        BadgeType.ASSISTS_200 -> "🎭"
        BadgeType.WINS_10 -> "🏅"
        BadgeType.WINS_50 -> "🏆"
        BadgeType.GAMES_100 -> "🎖️"
        BadgeType.GAMES_500 -> "🏟️"
        BadgeType.ELITE_STRIKER -> "⚡"
        BadgeType.ELITE_MID -> "🎯"
        BadgeType.ELITE_DEFENDER -> "🛡️"
        BadgeType.ELITE_GOALKEEPER -> "🧤"
        BadgeType.FIVE_STAR_STRIKER -> "⭐"
        BadgeType.FIVE_STAR_MID -> "⭐"
        BadgeType.FIVE_STAR_DEFENDER -> "⭐"
        BadgeType.FIVE_STAR_GOALKEEPER -> "⭐"
    }
}

/**
 * Retorna o emoji para cada categoria
 */
private fun getCategoryEmoji(category: BadgeCategory): String {
    return when (category) {
        BadgeCategory.PERFORMANCE -> "⚽"
        BadgeCategory.PRESENCA -> "📅"
        BadgeCategory.COMUNIDADE -> "👥"
        BadgeCategory.NIVEL -> "🏆"
    }
}

/**
 * Retorna a cor para cada raridade
 */
@Composable
private fun getRarityColor(rarity: BadgeRarity): Color {
    val isDark = LocalIsDarkTheme.current
    return when (rarity) {
        BadgeRarity.COMUM -> if (isDark) com.futebadosparcas.ui.theme.BadgeRarityColorsDark.Common else com.futebadosparcas.ui.theme.BadgeRarityColors.Common
        BadgeRarity.RARO -> if (isDark) com.futebadosparcas.ui.theme.BadgeRarityColorsDark.Rare else com.futebadosparcas.ui.theme.BadgeRarityColors.Rare
        BadgeRarity.EPICO -> if (isDark) com.futebadosparcas.ui.theme.BadgeRarityColorsDark.Epic else com.futebadosparcas.ui.theme.BadgeRarityColors.Epic
        BadgeRarity.LENDARIO -> if (isDark) com.futebadosparcas.ui.theme.BadgeRarityColorsDark.Legendary else com.futebadosparcas.ui.theme.BadgeRarityColors.Legendary
    }
}

// ==================== PREVIEWS ====================

/**
 * Preview do header de progresso
 */
@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
private fun BadgeProgressHeaderPreview() {
    com.futebadosparcas.ui.theme.FutebaTheme {
        BadgeProgressHeader(totalUnlocked = 5, totalAvailable = 11)
    }
}

/**
 * Preview de um badge card
 */
@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
private fun BadgeCardPreview() {
    com.futebadosparcas.ui.theme.FutebaTheme {
        val sampleBadge = BadgeWithData(
            userBadge = com.futebadosparcas.data.model.UserBadge(
                id = "1",
                userId = "user1",
                badgeId = "badge1",
                count = 3,
                unlockedAt = Date()
            ),
            badge = Badge(
                id = "badge1",
                type = BadgeType.HAT_TRICK,
                name = "Hat-Trick",
                description = "Marque 3+ gols em uma partida",
                iconUrl = "",
                xpReward = 100,
                rarity = BadgeRarity.EPICO
            )
        )

        Box(modifier = Modifier.padding(16.dp).width(180.dp)) {
            BadgeCard(badgeWithData = sampleBadge, onClick = {})
        }
    }
}

/**
 * Preview do estado de loading
 */
@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
private fun BadgesLoadingStatePreview() {
    com.futebadosparcas.ui.theme.FutebaTheme {
        BadgesLoadingState()
    }
}
