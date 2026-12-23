package com.futebadosparcas.ui.core

import com.futebadosparcas.compose.di.koinInjectOrNull
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import com.futebadosparcas.domain.model.CommunityVenueIntelligenceFormatter
import com.futebadosparcas.domain.model.OwnerClaimDraft
import com.futebadosparcas.domain.model.BadgeDefinition
import com.futebadosparcas.domain.model.CashboxAppStatus
import com.futebadosparcas.domain.model.CashboxCategory
import com.futebadosparcas.domain.model.CashboxEntry
import com.futebadosparcas.domain.model.CashboxEntryType
import com.futebadosparcas.domain.model.CashboxSummary
import com.futebadosparcas.domain.model.Group
import com.futebadosparcas.domain.model.GroupMember
import com.futebadosparcas.domain.model.GroupMemberRole
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.model.PlayerRankingItem
import com.futebadosparcas.domain.model.RankingCategory
import com.futebadosparcas.domain.repository.CashboxRepository
import com.futebadosparcas.domain.repository.GamificationRepository
import com.futebadosparcas.domain.repository.GroupRepository
import com.futebadosparcas.domain.repository.LocationRepository
import com.futebadosparcas.domain.repository.RankingRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.domain.util.GroupWhatsAppBuilder
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Clock
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.back
import com.futebadosparcas.compose.resources.report_action_player_cd
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.futebadosparcas.compose.resources.badges_route_count
import com.futebadosparcas.compose.resources.badges_route_earned_section
import com.futebadosparcas.compose.resources.badges_route_empty_body
import com.futebadosparcas.compose.resources.badges_route_empty_title
import com.futebadosparcas.compose.resources.badges_route_intro_body
import com.futebadosparcas.compose.resources.badges_route_load_error
import com.futebadosparcas.compose.resources.badges_route_locked_cd
import com.futebadosparcas.compose.resources.badges_route_locked_section
import com.futebadosparcas.compose.resources.badges_route_progress
import com.futebadosparcas.compose.resources.badges_route_title
import com.futebadosparcas.compose.resources.badges_route_unavailable
import com.futebadosparcas.compose.resources.route_unavailable_retry
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.ui.text.style.TextAlign
import com.futebadosparcas.domain.repository.StatisticsRepository
import com.futebadosparcas.compose.resources.player_stats_assists
import com.futebadosparcas.compose.resources.player_stats_cards
import com.futebadosparcas.compose.resources.player_stats_cards_value
import com.futebadosparcas.compose.resources.player_stats_draws
import com.futebadosparcas.compose.resources.player_stats_empty_body_mine
import com.futebadosparcas.compose.resources.player_stats_empty_body_other
import com.futebadosparcas.compose.resources.player_stats_empty_title
import com.futebadosparcas.compose.resources.player_stats_games
import com.futebadosparcas.compose.resources.player_stats_goals
import com.futebadosparcas.compose.resources.player_stats_goals_per_game
import com.futebadosparcas.compose.resources.player_stats_load_error
import com.futebadosparcas.compose.resources.player_stats_losses
import com.futebadosparcas.compose.resources.player_stats_missing
import com.futebadosparcas.compose.resources.player_stats_mvps
import com.futebadosparcas.compose.resources.player_stats_saves
import com.futebadosparcas.compose.resources.player_stats_section_attack
import com.futebadosparcas.compose.resources.player_stats_section_more
import com.futebadosparcas.compose.resources.player_stats_section_results
import com.futebadosparcas.compose.resources.player_stats_title_mine
import com.futebadosparcas.compose.resources.player_stats_win_rate
import com.futebadosparcas.compose.resources.player_stats_wins
import com.futebadosparcas.compose.resources.route_owner_stats_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

private sealed interface RouteLoadState<out T> {
    data object Loading : RouteLoadState<Nothing>
    data class Success<T>(val data: T) : RouteLoadState<T>
    data class Error(val message: String) : RouteLoadState<Nothing>
}

@Composable
fun RankingRouteScreen(
    onNavigateBack: () -> Unit,
    currentUserId: String? = null,
    onSubmitReport: (suspend (targetId: String, targetName: String, reasonCode: String, details: String) -> ReportOutcome)? = null,
    onBlockReported: (suspend (targetId: String, targetName: String) -> Boolean)? = null,
) {
    var reportTarget by remember { mutableStateOf<PlayerRankingItem?>(null) }
    val repository: RankingRepository? = koinInjectOrNull<RankingRepository>()
    var retryKey by remember { mutableStateOf(0) }
    var state by remember(repository, retryKey) {
        mutableStateOf<RouteLoadState<List<PlayerRankingItem>>>(RouteLoadState.Loading)
    }

    LaunchedEffect(repository, retryKey) {
        state = if (repository == null) {
            RouteLoadState.Error("Ranking indisponível neste ambiente.")
        } else {
            repository.getRanking(RankingCategory.GOALS, limit = 10).fold(
                onSuccess = { RouteLoadState.Success(it) },
                onFailure = { RouteLoadState.Error(FirestoreErrorMapper.toUserMessage(it.message, "carregar o ranking")) }
            )
        }
    }

    OverviewScaffold(
        title = "Ranking",
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        OverviewBody(
            paddingValues = paddingValues,
            state = state,
            onRetry = { retryKey += 1 }
        ) { ranking ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = 880.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OverviewIntro(
                        icon = Icons.Default.EmojiEvents,
                        title = "Artilheiros",
                        body = "Top 10 jogadores por gols no histórico."
                    )
                }
                if (ranking.isEmpty()) {
                    item {
                        OverviewCard {
                            Text(
                                text = "Nenhum jogador no ranking ainda",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Participe de partidas para registrar gols e aparecer entre os artilheiros.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(
                        items = ranking,
                        key = { it.userId },
                        contentType = { "ranking_item" }
                    ) { item ->
                        OverviewCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${item.rank}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.nickname ?: item.playerName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.gamesPlayed} jogos",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = item.value.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (onSubmitReport != null && item.userId != currentUserId) {
                                    val playerName = item.nickname ?: item.playerName
                                    IconButton(onClick = { reportTarget = item }) {
                                        Icon(
                                            imageVector = Icons.Default.Flag,
                                            contentDescription = stringResource(
                                                Res.string.report_action_player_cd,
                                                playerName
                                            )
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

    val target = reportTarget
    if (target != null && onSubmitReport != null) {
        val targetName = target.nickname ?: target.playerName
        ReportDialog(
            targetType = ReportTargetType.PLAYER,
            targetName = targetName,
            onDismiss = { reportTarget = null },
            onSubmit = { reason, details -> onSubmitReport(target.userId, targetName, reason, details) },
            onBlock = onBlockReported?.let { block -> { block(target.userId, targetName) } },
        )
    }
}

@Composable
fun BadgesRouteScreen(
    currentUserId: String?,
    onNavigateBack: () -> Unit
) {
    val repository: GamificationRepository? = koinInjectOrNull<GamificationRepository>()
    var retryKey by remember { mutableStateOf(0) }
    var state by remember(repository, currentUserId, retryKey) {
        mutableStateOf<RouteLoadState<BadgeCollection>>(RouteLoadState.Loading)
    }
    val unavailableMessage = stringResource(Res.string.badges_route_unavailable)
    val loadErrorMessage = stringResource(Res.string.badges_route_load_error)

    // As conquistas do jogador ficam em `user_badges` (gravadas pelas Cloud Functions).
    // A coleção raiz `badges` está vazia em produção, por isso a tela antiga ficava sem itens.
    LaunchedEffect(repository, currentUserId, retryKey) {
        state = when {
            repository == null || currentUserId.isNullOrBlank() -> RouteLoadState.Error(unavailableMessage)
            else -> repository.getUserBadges(currentUserId).fold(
                onSuccess = { RouteLoadState.Success(buildBadgeCollection(it)) },
                onFailure = { RouteLoadState.Error(loadErrorMessage) }
            )
        }
    }

    OverviewScaffold(
        title = stringResource(Res.string.badges_route_title),
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        OverviewBody(
            paddingValues = paddingValues,
            state = state,
            onRetry = { retryKey += 1 }
        ) { collection ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = 880.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OverviewIntro(
                        icon = Icons.Default.MilitaryTech,
                        title = stringResource(
                            Res.string.badges_route_progress,
                            collection.earned.size,
                            collection.earned.size + collection.locked.size
                        ),
                        body = stringResource(Res.string.badges_route_intro_body)
                    )
                }
                item {
                    BadgeSectionTitle(stringResource(Res.string.badges_route_earned_section))
                }
                if (collection.earned.isEmpty()) {
                    item {
                        OverviewCard {
                            Text(
                                text = stringResource(Res.string.badges_route_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(Res.string.badges_route_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(
                        items = collection.earned,
                        key = { "earned_${it.definition.id}" },
                        contentType = { "earned_badge" }
                    ) { earned ->
                        BadgeRow(
                            badge = earned.definition,
                            trailing = if (earned.count > 1) {
                                stringResource(Res.string.badges_route_count, earned.count)
                            } else {
                                earned.definition.rarity.displayName
                            },
                            unlocked = true
                        )
                    }
                }
                if (collection.locked.isNotEmpty()) {
                    item {
                        BadgeSectionTitle(stringResource(Res.string.badges_route_locked_section))
                    }
                    items(
                        items = collection.locked,
                        key = { "locked_${it.id}" },
                        contentType = { "locked_badge" }
                    ) { badge ->
                        BadgeRow(
                            badge = badge,
                            trailing = badge.rarity.displayName,
                            unlocked = false
                        )
                    }
                }
            }
        }
    }
}

/**
 * Estatísticas de um jogador no iOS, lidas de `statistics/{uid}` (gravado pelas Cloud Functions).
 * Antes esta rota mostrava só um aviso fixo de "ainda não disponível no iPhone".
 */
@Composable
fun PlayerStatsRouteScreen(
    userId: String?,
    isCurrentUser: Boolean,
    onNavigateBack: () -> Unit
) {
    val repository: StatisticsRepository? = koinInjectOrNull<StatisticsRepository>()
    var retryKey by remember { mutableStateOf(0) }
    var state by remember(repository, userId, retryKey) {
        mutableStateOf<RouteLoadState<PlayerStatsSummary>>(RouteLoadState.Loading)
    }
    val missingMessage = stringResource(Res.string.player_stats_missing)
    val loadErrorMessage = stringResource(Res.string.player_stats_load_error)

    LaunchedEffect(repository, userId, retryKey) {
        state = when {
            repository == null || userId.isNullOrBlank() -> RouteLoadState.Error(missingMessage)
            else -> repository.getUserStatistics(userId).fold(
                onSuccess = { RouteLoadState.Success(buildPlayerStatsSummary(it)) },
                onFailure = { RouteLoadState.Error(loadErrorMessage) }
            )
        }
    }

    OverviewScaffold(
        title = stringResource(
            if (isCurrentUser) Res.string.player_stats_title_mine else Res.string.route_owner_stats_title
        ),
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        OverviewBody(
            paddingValues = paddingValues,
            state = state,
            onRetry = { retryKey += 1 }
        ) { summary ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = 880.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (summary.isEmpty) {
                    item {
                        OverviewIntro(
                            icon = Icons.Default.QueryStats,
                            title = stringResource(Res.string.player_stats_empty_title),
                            body = stringResource(
                                if (isCurrentUser) Res.string.player_stats_empty_body_mine
                                else Res.string.player_stats_empty_body_other
                            )
                        )
                    }
                } else {
                    item {
                        OverviewIntro(
                            icon = Icons.Default.QueryStats,
                            title = stringResource(Res.string.player_stats_games, summary.games),
                            body = stringResource(Res.string.player_stats_win_rate, summary.winRatePercent)
                        )
                    }
                    item {
                        StatTilesCard(
                            title = stringResource(Res.string.player_stats_section_results),
                            tiles = listOf(
                                stringResource(Res.string.player_stats_wins) to summary.wins.toString(),
                                stringResource(Res.string.player_stats_draws) to summary.draws.toString(),
                                stringResource(Res.string.player_stats_losses) to summary.losses.toString()
                            )
                        )
                    }
                    item {
                        StatTilesCard(
                            title = stringResource(Res.string.player_stats_section_attack),
                            tiles = listOf(
                                stringResource(Res.string.player_stats_goals) to summary.goals.toString(),
                                stringResource(Res.string.player_stats_assists) to summary.assists.toString(),
                                stringResource(Res.string.player_stats_goals_per_game) to formatOneDecimal(summary.goalsPerGame)
                            )
                        )
                    }
                    item {
                        StatTilesCard(
                            title = stringResource(Res.string.player_stats_section_more),
                            tiles = listOf(
                                stringResource(Res.string.player_stats_saves) to summary.saves.toString(),
                                stringResource(Res.string.player_stats_mvps) to summary.mvps.toString(),
                                stringResource(Res.string.player_stats_cards) to
                                    stringResource(Res.string.player_stats_cards_value, summary.yellowCards, summary.redCards)
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTilesCard(
    title: String,
    tiles: List<Pair<String, String>>
) {
    OverviewCard {
        BadgeSectionTitle(title)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tiles.forEach { (label, value) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun BadgeSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(top = 4.dp)
            .semantics { heading() }
    )
}

@Composable
private fun BadgeRow(
    badge: BadgeDefinition,
    trailing: String,
    unlocked: Boolean
) {
    val lockedLabel = stringResource(Res.string.badges_route_locked_cd)
    OverviewCard(
        modifier = Modifier
            .alpha(if (unlocked) 1f else 0.6f)
            .semantics(mergeDescendants = true) {
                if (!unlocked) stateDescription = lockedLabel
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = badge.emoji,
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = badge.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (badge.description.isNotBlank()) {
                    Text(
                        text = badge.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun LocationsRouteScreen(onNavigateBack: () -> Unit) {
    val repository: LocationRepository? = koinInjectOrNull<LocationRepository>()
    val uriHandler = LocalUriHandler.current
    var retryKey by remember { mutableStateOf(0) }
    var state by remember(repository, retryKey) {
        mutableStateOf<RouteLoadState<List<Location>>>(RouteLoadState.Loading)
    }

    LaunchedEffect(repository, retryKey) {
        state = if (repository == null) {
            RouteLoadState.Error("Locais indisponíveis neste ambiente.")
        } else {
            repository.getAllLocations().fold(
                onSuccess = { RouteLoadState.Success(it.take(20)) },
                onFailure = { RouteLoadState.Error(FirestoreErrorMapper.toUserMessage(it.message, "carregar os locais")) }
            )
        }
    }

    OverviewScaffold(
        title = "Locais",
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        OverviewBody(
            paddingValues = paddingValues,
            state = state,
            onRetry = { retryKey += 1 }
        ) { locations ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = 880.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OverviewIntro(
                        icon = Icons.Default.LocationOn,
                        title = "Inteligência Comunitária",
                        body = "Locais ativos com preços, validações cruzadas e ranking alimentados pelos boleiros."
                    )
                }
                item {
                    OverviewCard {
                        Text(
                            text = "Comunidade autossuficiente de quadras",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Cadastre quadras, envie e valide fotos, converse na resenha e ganhe XP de Colaborador (Em Campo + Comunidade) com bônus semanal em 2/4/8 semanas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Fotos +15 XP", "Validação +10 XP", "Resenha +5 XP", "Missão 10s +25 XP").forEach { tag ->
                                FilterChip(
                                    selected = true,
                                    onClick = {
                                        runCatching { uriHandler.openUri("https://futebadosparcas.com.br/locations") }
                                    },
                                    label = { Text(tag, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching { uriHandler.openUri("https://futebadosparcas.com.br/locations") }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = "Cadastro e Ranking",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = {
                                    val draft = OwnerClaimDraft(
                                        locationId = "",
                                        locationName = "Minha Quadra",
                                        city = "",
                                        state = ""
                                    )
                                    val mailto = CommunityVenueIntelligenceFormatter.buildOwnerClaimMailtoUrl(draft)
                                    runCatching { uriHandler.openUri(mailto) }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = "É dono de quadra?",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (locations.isEmpty()) {
                    item {
                        OverviewCard {
                            Text(
                                text = "Nenhum local cadastrado",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Os locais disponíveis para partidas aparecerão aqui assim que forem cadastrados.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(locations, key = { it.id }) { location ->
                        OverviewCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = location.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = location.getFullAddress(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = buildList {
                                        if (location.communityVerifiedCount > 0) {
                                            add("Verificada pela comunidade (${location.communityVerifiedCount})")
                                        }
                                        if (location.allowedFootwear.isNotEmpty()) {
                                            add(location.allowedFootwear.take(2).joinToString(" • "))
                                        }
                                        if (!location.whatsapp.isNullOrBlank()) {
                                            add("WhatsApp")
                                        }
                                    }
                                    if (metaParts.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = metaParts.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    TextButton(
                                        onClick = {
                                            val draft = OwnerClaimDraft(
                                                locationId = location.id,
                                                locationName = location.name,
                                                city = location.city,
                                                state = location.state,
                                                gamesCount = location.gamesCount,
                                                reviewsCount = location.ratingCount,
                                                contributorsCount = location.communityVerifiedCount
                                            )
                                            val mailto = CommunityVenueIntelligenceFormatter.buildOwnerClaimMailtoUrl(draft)
                                            runCatching { uriHandler.openUri(mailto) }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(
                                            text = "Sou o dono desta quadra",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
}

private data class CashboxRouteData(
    val summary: CashboxSummary,
    val history: List<CashboxEntry>,
    val groupName: String,
    val canManage: Boolean
)

private data class CashboxFetchBundle(
    val summary: Result<CashboxSummary>,
    val history: Result<List<CashboxEntry>>,
    val group: Group?,
    val members: List<GroupMember>
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CashboxRouteScreen(
    groupId: String?,
    currentUserId: String? = null,
    onNavigateBack: () -> Unit,
    onShareStatement: ((String) -> Unit)? = null
) {
    val repository: CashboxRepository? = koinInjectOrNull<CashboxRepository>()
    val groupRepository: GroupRepository? = koinInjectOrNull<GroupRepository>()
    val scope = rememberCoroutineScope()

    var retryKey by remember(groupId) { mutableStateOf(0) }
    var isRefreshing by remember(groupId) { mutableStateOf(false) }
    var filterType by remember(groupId) { mutableStateOf("ALL") } // ALL | INCOME | EXPENSE
    var addEntryType by remember(groupId) { mutableStateOf<CashboxEntryType?>(null) }
    var entryToVoid by remember(groupId) { mutableStateOf<CashboxEntry?>(null) }
    var actionFeedback by remember(groupId) { mutableStateOf<String?>(null) }
    var actionLoading by remember(groupId) { mutableStateOf(false) }

    var state by remember(repository, groupId, retryKey) {
        mutableStateOf<RouteLoadState<CashboxRouteData>>(RouteLoadState.Loading)
    }

    LaunchedEffect(repository, groupRepository, groupId, currentUserId, retryKey) {
        state = when {
            groupId.isNullOrBlank() -> RouteLoadState.Error("Selecione um grupo antes de abrir o caixa.")
            repository == null -> RouteLoadState.Error("Caixa indisponível neste ambiente.")
            else -> {
                val (summary, history, loadedGroup, members) = coroutineScope {
                    val summaryDeferred = async { repository.getSummary(groupId) }
                    val historyDeferred = async { repository.getHistory(groupId, limit = 30) }
                    val groupDeferred = async { groupRepository?.getGroupById(groupId)?.getOrNull() }
                    val membersDeferred = async { groupRepository?.getGroupMembers(groupId)?.getOrNull().orEmpty() }
                    CashboxFetchBundle(
                        summary = summaryDeferred.await(),
                        history = historyDeferred.await(),
                        group = groupDeferred.await(),
                        members = membersDeferred.await()
                    )
                }
                val resolvedName = loadedGroup?.name?.ifBlank { "Grupo" } ?: "Grupo"
                val canManage = !currentUserId.isNullOrBlank() && (
                    loadedGroup?.ownerId == currentUserId ||
                        members.any {
                            val role = it.getRoleEnum()
                            it.userId == currentUserId &&
                                (role == GroupMemberRole.OWNER || role == GroupMemberRole.ADMIN)
                        }
                )
                if (summary.isSuccess && history.isSuccess) {
                    RouteLoadState.Success(
                        CashboxRouteData(
                            summary = summary.getOrThrow(),
                            history = history.getOrThrow(),
                            groupName = resolvedName,
                            canManage = canManage
                        )
                    )
                } else {
                    val error = summary.exceptionOrNull() ?: history.exceptionOrNull()
                    RouteLoadState.Error(FirestoreErrorMapper.toUserMessage(error?.message, "carregar o caixa"))
                }
            }
        }
        isRefreshing = false
    }

    OverviewScaffold(
        title = "Caixa",
        onNavigateBack = onNavigateBack
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                retryKey += 1
            },
            modifier = Modifier.fillMaxSize()
        ) {
            OverviewBody(
                paddingValues = paddingValues,
                state = state,
                onRetry = { retryKey += 1 }
            ) { data ->
                val filteredHistory = remember(data.history, filterType) {
                    when (filterType) {
                        "INCOME" -> data.history.filter { it.isIncome() }
                        "EXPENSE" -> data.history.filter { !it.isIncome() }
                        else -> data.history
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = 880.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "cashbox_intro") {
                        OverviewIntro(
                            icon = Icons.Default.AttachMoney,
                            title = "Caixa • ${data.groupName}",
                            body = "Saldo, receitas, despesas e prestação de contas do grupo."
                        )
                    }
                    item(key = "cashbox_summary") {
                        OverviewCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CashboxMetric("Saldo", GroupWhatsAppBuilder.formatBrl(data.summary.balance))
                                CashboxMetric("Receitas", GroupWhatsAppBuilder.formatBrl(data.summary.totalIncome))
                                CashboxMetric("Despesas", GroupWhatsAppBuilder.formatBrl(data.summary.totalExpense))
                                CashboxMetric("Movimentações", data.summary.entryCount.toString())

                                if (data.canManage) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { addEntryType = CashboxEntryType.INCOME },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Entrada")
                                        }
                                        FilledTonalButton(
                                            onClick = { addEntryType = CashboxEntryType.EXPENSE },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Saída")
                                        }
                                    }
                                }

                                if (onShareStatement != null && !groupId.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val msg = GroupWhatsAppBuilder.buildCashboxStatementMessage(
                                                groupId = groupId,
                                                groupName = data.groupName,
                                                balance = data.summary.balance,
                                                totalIncome = data.summary.totalIncome,
                                                totalExpense = data.summary.totalExpense
                                            )
                                            onShareStatement(msg)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Chat,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Enviar prestação no WhatsApp",
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (!actionFeedback.isNullOrBlank()) {
                                    Text(
                                        text = actionFeedback.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    item(key = "cashbox_filters") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "ALL" to "Todas (${data.history.size})",
                                "INCOME" to "Entradas",
                                "EXPENSE" to "Saídas"
                            ).forEach { (key, label) ->
                                FilterChip(
                                    selected = filterType == key,
                                    onClick = { filterType = key },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    if (filteredHistory.isEmpty()) {
                        item(key = "cashbox_empty") {
                            OverviewCard {
                                Text(
                                    text = "Nenhuma movimentação registrada",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "As receitas e despesas lançadas no caixa deste grupo aparecerão aqui.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(filteredHistory, key = { it.id }) { entry ->
                            OverviewCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.getCategoryDisplayName(),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = entry.description.ifBlank { "Sem descrição" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = GroupWhatsAppBuilder.formatBrl(entry.getSignedAmount()),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (entry.isIncome()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        }
                                    )
                                    if (data.canManage && entry.status != CashboxAppStatus.VOIDED.name) {
                                        IconButton(onClick = { entryToVoid = entry }) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Estornar lançamento",
                                                tint = MaterialTheme.colorScheme.error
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
    }

    // Dialog de novo lançamento (Entrada / Saída)
    addEntryType?.let { type ->
        val categories = remember(type) {
            if (type == CashboxEntryType.INCOME) {
                listOf(CashboxCategory.MONTHLY_FEE, CashboxCategory.WEEKLY_FEE, CashboxCategory.SINGLE_PAYMENT, CashboxCategory.DONATION)
            } else {
                listOf(CashboxCategory.FIELD_RENTAL, CashboxCategory.EQUIPMENT, CashboxCategory.CELEBRATION, CashboxCategory.REFUND)
            }
        }
        var selectedCategory by remember(type) { mutableStateOf(categories.first()) }
        var amountText by remember(type) { mutableStateOf("") }
        var description by remember(type) { mutableStateOf("") }
        var formError by remember(type) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!actionLoading) addEntryType = null },
            title = { Text(if (type == CashboxEntryType.INCOME) "Registrar Entrada" else "Registrar Saída") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it; formError = null },
                        label = { Text("Valor (R$)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it; formError = null },
                        label = { Text("Descrição") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat.displayName) }
                            )
                        }
                    }
                    if (!formError.isNullOrBlank()) {
                        Text(
                            text = formError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = amountText.trim().replace(',', '.').toDoubleOrNull()
                        if (amount == null || amount <= 0.0) {
                            formError = "Informe um valor maior que zero."
                            return@Button
                        }
                        if (description.isBlank()) {
                            formError = "Informe uma descrição."
                            return@Button
                        }
                        if (actionLoading || repository == null || groupId.isNullOrBlank()) return@Button
                        actionLoading = true
                        scope.launch {
                            try {
                                val now = Clock.System.now().toEpochMilliseconds()
                                val entry = CashboxEntry(
                                    type = type.name,
                                    category = selectedCategory.name,
                                    amount = amount,
                                    description = description.trim(),
                                    createdById = currentUserId.orEmpty(),
                                    referenceDate = now,
                                    createdAt = now
                                )
                                repository.addEntry(groupId, entry).fold(
                                    onSuccess = {
                                        addEntryType = null
                                        actionFeedback = "Lançamento registrado com sucesso!"
                                        retryKey += 1
                                    },
                                    onFailure = { err ->
                                        formError = FirestoreErrorMapper.toUserMessage(err.message, "salvar lançamento")
                                    }
                                )
                            } finally {
                                actionLoading = false
                            }
                        }
                    },
                    enabled = !actionLoading
                ) {
                    Text(if (actionLoading) "Salvando..." else "Salvar")
                }
            },
            dismissButton = {
                TextButton(onClick = { addEntryType = null }, enabled = !actionLoading) {
                    Text("Cancelar")
                }
            }
        )
    }

    // Confirmação explícita antes de estornar lançamento
    entryToVoid?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!actionLoading) entryToVoid = null },
            title = { Text("Estornar lançamento?") },
            text = {
                Text("Deseja estornar \"${target.description.ifBlank { target.getCategoryDisplayName() }}\" (${GroupWhatsAppBuilder.formatBrl(target.amount)})? O saldo será recalculado.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (actionLoading || repository == null || groupId.isNullOrBlank()) return@Button
                        actionLoading = true
                        scope.launch {
                            try {
                                repository.deleteEntry(groupId, target.id).fold(
                                    onSuccess = {
                                        entryToVoid = null
                                        actionFeedback = "Lançamento estornado."
                                        retryKey += 1
                                    },
                                    onFailure = { err ->
                                        entryToVoid = null
                                        actionFeedback = FirestoreErrorMapper.toUserMessage(err.message, "estornar o lançamento")
                                    }
                                )
                            } finally {
                                actionLoading = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    enabled = !actionLoading
                ) {
                    Text("Estornar")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToVoid = null }, enabled = !actionLoading) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun OverviewScaffold(
    title: String,
    onNavigateBack: () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            AdaptiveTopBar(
                title = title,
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.back)
                        )
                    }
                }
            )
        },
        content = content
    )
}

@Composable
private fun <T> OverviewBody(
    paddingValues: PaddingValues,
    state: RouteLoadState<T>,
    onRetry: (() -> Unit)? = null,
    success: @Composable (T) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        when (state) {
            RouteLoadState.Loading -> CircularProgressIndicator(modifier = Modifier.padding(top = 32.dp))
            is RouteLoadState.Error -> OverviewCard(modifier = Modifier.widthIn(max = 880.dp)) {
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error
                )
                if (onRetry != null) {
                    OutlinedButton(onClick = onRetry) {
                        Text(stringResource(Res.string.route_unavailable_retry))
                    }
                }
            }
            is RouteLoadState.Success -> success(state.data)
        }
    }
}

@Composable
private fun OverviewIntro(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String
) {
    OverviewCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OverviewCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }
}

@Composable
private fun CashboxMetric(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}
