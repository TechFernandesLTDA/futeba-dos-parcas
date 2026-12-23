package com.futebadosparcas.ui.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import coil3.compose.AsyncImage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.util.LevelBadgeHelper
import com.futebadosparcas.util.LevelHelper
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.states.LoadingState
import com.futebadosparcas.ui.theme.ExpressiveShapeTokens

/**
 * Tela Rumo ao Estrelato - Jornada de Níveis
 *
 * Features:
 * - Níveis 0-20 com jogadores lendários
 * - Frases inspiradoras para cada nível
 * - Breakdown detalhado de fontes de XP
 * - Dicas e explicações para ganhar XP
 * - Clique nos níveis para ver badge em alta resolução
 * - Design Material 3 moderno
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LevelJourneyScreen(
    viewModel: ProfileViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.loadProfile()
    }

    // Estado para diálogo de badge expandido
    var expandedBadgeLevel by remember { mutableStateOf<Int?>(null) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.level_journey_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            when (val state = uiState) {
                is ProfileUiState.Success -> {
                    LevelJourneyContent(
                        currentLevel = state.user.level,
                        totalXP = state.user.experiencePoints,
                        contributorXP = state.user.contributorXp,
                        contributorWeeklyStreak = state.user.contributorWeeklyStreak,
                        onLevelClick = { level ->
                            if (level <= state.user.level) {
                                expandedBadgeLevel = level
                            }
                        }
                    )
                }
                is ProfileUiState.Loading -> {
                    LoadingState()
                }
                else -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.level_journey_error),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }

    // Diálogo para badge expandido
    expandedBadgeLevel?.let { level ->
        LevelBadgeDialog(
            level = level,
            onDismiss = { expandedBadgeLevel = null }
        )
    }
}

/**
 * Conteúdo principal da tela Rumo ao Estrelato
 */
@Composable
private fun LevelJourneyContent(
    currentLevel: Int,
    totalXP: Long,
    contributorXP: Long = 0L,
    contributorWeeklyStreak: Int = 0,
    onLevelClick: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    val progress = remember(totalXP) { LevelHelper.getProgressInCurrentLevel(totalXP) }
    val currentXP = progress.first
    val neededXP = progress.second
    val percentage = remember(totalXP) { LevelHelper.getProgressPercentage(totalXP) }
    val isMaxLevel = remember(currentLevel) { LevelHelper.isMaxLevel(currentLevel) }
    val maxLevel = remember { LevelHelper.getMaxLevel() }
    val allLevels = remember(maxLevel) { (0..maxLevel).toList() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Card do Nível Atual
        item(key = "current_level", contentType = "current_level") {
            CurrentLevelCard(
                level = currentLevel,
                totalXP = totalXP,
                currentXP = currentXP,
                neededXP = neededXP,
                percentage = percentage,
                isMaxLevel = isMaxLevel,
                onClick = { onLevelClick(currentLevel) }
            )
        }

        // Trilha Dupla de XP (Em Campo + Colaborador)
        item(key = "dual_xp_contributor", contentType = "dual_xp_contributor") {
            DualXpContributorCard(
                totalXP = totalXP,
                contributorXP = contributorXP,
                contributorWeeklyStreak = contributorWeeklyStreak
            )
        }

        // Seção de Como Ganhar XP
        item(key = "xp_guide", contentType = "xp_guide") {
            XpGuideSection()
        }

        // Divider com título
        item(key = "journey_divider", contentType = "divider") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Text(
                    text = stringResource(R.string.level_journey_your_journey),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
        }

        // Lista de todos os níveis
        itemsIndexed(
            items = allLevels,
            key = { _, level -> "level_$level" },
            contentType = { _, _ -> "level_item" }
        ) { _, level ->
            LevelJourneyItem(
                level = level,
                currentLevel = currentLevel,
                totalXP = totalXP,
                isMaxLevel = maxLevel,
                onClick = { onLevelClick(level) }
            )
        }

        // Espaço final
        item(key = "footer_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun DualXpContributorCard(
    totalXP: Long,
    contributorXP: Long,
    contributorWeeklyStreak: Int
) {
    val safeContributor = contributorXP.coerceAtLeast(0L)
    val athleteXP = (totalXP - safeContributor).coerceAtLeast(0L)
    val (tierLabel, baseXp, nextXp) = when {
        safeContributor >= 400L -> Triple("Embaixador", 400L, null)
        safeContributor >= 150L -> Triple("Curador", 150L, 400L)
        safeContributor >= 50L -> Triple("Boleiro Verificado", 50L, 150L)
        else -> Triple("Olheiro", 0L, 50L)
    }
    val progressFraction = if (nextXp != null && nextXp > baseXp) {
        ((safeContributor - baseXp).toFloat() / (nextXp - baseXp).toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trilha Dupla de XP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Em Campo + Colaborador somam no seu nível",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text(
                        text = tierLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Em Campo" to "$athleteXP XP",
                    "Colaborador" to "$safeContributor XP",
                    "Total" to "$totalXP XP"
                ).forEach { (label, value) ->
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (contributorWeeklyStreak > 0) {
                            "Sequência: $contributorWeeklyStreak sem."
                        } else {
                            "Sequência semanal: +25/+60/+120 XP"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (nextXp != null) "$safeContributor/$nextXp XP" else "Máximo",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }
    }
}

/**
 * Card do nível atual com design expressivo
 */
@Composable
private fun CurrentLevelCard(
    level: Int,
    totalXP: Long,
    currentXP: Long,
    neededXP: Long,
    percentage: Int,
    isMaxLevel: Boolean,
    onClick: () -> Unit
) {
    val levelName = remember(level) { LevelHelper.getLevelTitle(level) }
    val levelPhrase = remember(level) { LevelHelper.getLevelPhrase(level) }
    val nextLevelName = remember(level) { LevelHelper.getLevelTitle(level + 1) }
    val nextLevelXp = remember(level) { LevelHelper.getXPForLevel(level + 1) }
    val progressFraction = if (isMaxLevel || neededXP <= 0L) {
        if (isMaxLevel) 1f else 0f
    } else {
        (currentXP.toFloat() / neededXP.toFloat()).coerceIn(0f, 1f)
    }
    val progressLabel = stringResource(R.string.level_journey_progress)

    // Animação da rotação ao expandir/colapsar
    var expanded by remember { mutableStateOf(false) }
    val rotationAngle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "rotation"
    )

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        border = BorderStroke(
            2.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Badge do nível atual
            Box(
                modifier = Modifier.size(100.dp),
                contentAlignment = Alignment.Center
            ) {
                // Glow effect
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    GamificationColors.XpGreen.copy(alpha = 0.3f),
                                    Color.Transparent
                                )
                            ),
                            shape = ExpressiveShapeTokens.LevelHalo
                        )
                )

                AsyncImage(
                    model = LevelBadgeHelper.getBadgeForLevel(level),
                    contentDescription = stringResource(R.string.cd_level_journey_badge, level),
                    modifier = Modifier.size(90.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Nível e título
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.level_number, level),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = levelName,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Barra de progresso
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.level_journey_progress),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "$percentage%",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = GamificationColors.XpGreen
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .semantics {
                            contentDescription = "$progressLabel $percentage%"
                            progressBarRangeInfo = ProgressBarRangeInfo(progressFraction, 0f..1f)
                        },
                    color = GamificationColors.XpGreen,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$totalXP XP",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (!isMaxLevel) {
                        Text(
                            text = "$nextLevelXp XP",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Frase inspiradora (colapsável)
            Surface(
                onClick = { expanded = !expanded },
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = GamificationColors.XpGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.level_journey_level_quote),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = stringResource(if (expanded) R.string.level_journey_collapse_cd else R.string.level_journey_expand_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(24.dp)
                                .rotate(rotationAngle)
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically()
                    ) {
                        Text(
                            text = levelPhrase,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // XP restante
            if (!isMaxLevel) {
                val remaining = nextLevelXp - totalXP
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = GamificationColors.XpGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (remaining > 0) {
                                    stringResource(R.string.level_journey_xp_remaining_to, remaining, nextLevelName)
                                } else {
                                    stringResource(R.string.level_journey_next_level, nextLevelName)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            } else {
                // Nível máximo atingido
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = GamificationColors.Gold.copy(alpha = 0.3f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = GamificationColors.Gold,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.level_max_reached, levelName),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

/**
 * Item de nível na lista
 */
@Composable
private fun LevelJourneyItem(
    level: Int,
    currentLevel: Int,
    totalXP: Long,
    isMaxLevel: Int,
    onClick: () -> Unit
) {
    val isUnlocked = level <= currentLevel
    val isCurrent = level == currentLevel
    val levelName = remember(level) { LevelHelper.getLevelTitle(level) }
    val xpRequired = remember(level) { LevelHelper.getXPForLevel(level) }

    val cardColor = when {
        isCurrent -> MaterialTheme.colorScheme.primaryContainer
        isUnlocked -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    val borderColor = when {
        isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        isUnlocked -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        else -> Color.Transparent
    }

    if (isUnlocked) {
        Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor),
            border = if (borderColor != Color.Transparent) {
                BorderStroke(1.dp, borderColor)
            } else null
        ) {
            LevelJourneyItemContent(
                level = level,
                currentLevel = currentLevel,
                isUnlocked = isUnlocked,
                isCurrent = isCurrent,
                levelName = levelName,
                xpRequired = xpRequired
            )
        }
    } else {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor),
            border = if (borderColor != Color.Transparent) {
                BorderStroke(1.dp, borderColor)
            } else null
        ) {
            LevelJourneyItemContent(
                level = level,
                currentLevel = currentLevel,
                isUnlocked = isUnlocked,
                isCurrent = isCurrent,
                levelName = levelName,
                xpRequired = xpRequired
            )
        }
    }
}

@Composable
private fun LevelJourneyItemContent(
    level: Int,
    currentLevel: Int,
    isUnlocked: Boolean,
    isCurrent: Boolean,
    levelName: String,
    xpRequired: Long
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Badge do nível
        Box(
            modifier = Modifier.size(56.dp),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = LevelBadgeHelper.getBadgeForLevel(level),
                contentDescription = stringResource(R.string.cd_level_journey_badge, level),
                modifier = Modifier
                    .size(if (isCurrent) 52.dp else 44.dp)
                    .alpha(if (isUnlocked) 1f else 0.3f)
            )

            // Indicador de nivel atual
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.TopEnd)
                        .clip(ExpressiveShapeTokens.BadgeCounter)
                        .background(GamificationColors.XpGreen),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.level_journey_current_level_cd),
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

            // Info do nível
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.level_short, level),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isUnlocked) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                        }
                    )

                    if (isCurrent) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = GamificationColors.XpGreen
                        ) {
                            Text(
                                text = stringResource(R.string.level_current_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Text(
                    text = levelName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isUnlocked) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    }
                )

                // Mostrar XP necessário
                Text(
                    text = if (isUnlocked) {
                        stringResource(R.string.level_journey_unlocked)
                    } else {
                        "$xpRequired XP"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isUnlocked) {
                        GamificationColors.XpGreen
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    }
                )
            }

            // Status Icon
            Icon(
                imageVector = when {
                    isCurrent -> Icons.Default.Star
                    isUnlocked -> Icons.Default.Check
                    else -> Icons.Default.Lock
                },
                contentDescription = stringResource(when {
                    isCurrent -> R.string.level_journey_current_level_cd
                    isUnlocked -> R.string.level_journey_unlocked_cd
                    else -> R.string.level_journey_locked_cd
                }),
                modifier = Modifier.size(24.dp),
                tint = when {
                    isCurrent -> GamificationColors.XpGreen
                    isUnlocked -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                }
            )
    }
}

/**
 * Seção de guia de XP com breakdown detalhado
 */
@Composable
private fun XpGuideSection() {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.level_journey_how_to_earn_xp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(if (expanded) R.string.level_journey_collapse_cd else R.string.level_journey_expand_cd),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    XpSourceItem(stringResource(R.string.level_journey_xp_presence_title), stringResource(R.string.level_journey_xp_presence_value), stringResource(R.string.level_journey_xp_presence_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_goal_title), stringResource(R.string.level_journey_xp_goal_value), stringResource(R.string.level_journey_xp_goal_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_assist_title), stringResource(R.string.level_journey_xp_assist_value), stringResource(R.string.level_journey_xp_assist_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_save_title), stringResource(R.string.level_journey_xp_save_value), stringResource(R.string.level_journey_xp_save_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_win_title), stringResource(R.string.level_journey_xp_win_value), stringResource(R.string.level_journey_xp_win_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_mvp_title), stringResource(R.string.level_journey_xp_mvp_value), stringResource(R.string.level_journey_xp_mvp_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_hattrick_title), stringResource(R.string.level_journey_xp_hattrick_value), stringResource(R.string.level_journey_xp_hattrick_desc))
                    XpSourceItem(stringResource(R.string.level_journey_xp_streak_title), stringResource(R.string.level_journey_xp_streak_value), stringResource(R.string.level_journey_xp_streak_desc))

                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.level_journey_xp_tip_emoji),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Item de fonte de XP
 */
@Composable
private fun XpSourceItem(
    title: String,
    xp: String,
    description: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = xp,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = GamificationColors.XpGreen
            )
        }
    }
}

/**
 * Dialog para mostrar badge em alta resolução
 */
@Composable
private fun LevelBadgeDialog(
    level: Int,
    onDismiss: () -> Unit
) {
    val levelName = LevelHelper.getLevelTitle(level)
    val levelPhrase = LevelHelper.getLevelPhrase(level)
    val xpRequired = LevelHelper.getXPForLevel(level)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Botão fechar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.level_journey_close_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Badge grande
                Box(
                    modifier = Modifier.size(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Glow effect
                    Box(
                        modifier = Modifier
                            .size(200.dp)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        GamificationColors.XpGreen.copy(alpha = 0.4f),
                                        Color.Transparent
                                    )
                                ),
                                shape = ExpressiveShapeTokens.LevelHalo
                            )
                    )

                    AsyncImage(
                        model = LevelBadgeHelper.getBadgeForLevel(level),
                        contentDescription = stringResource(R.string.cd_level_journey_badge, level),
                        modifier = Modifier.size(160.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Nível
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = stringResource(R.string.level_number, level),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Nome
                Text(
                    text = levelName,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                // XP necessário
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "$xpRequired XP",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Frase inspiradora
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = levelPhrase,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        }
    }
}
