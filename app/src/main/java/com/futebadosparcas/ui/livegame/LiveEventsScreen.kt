package com.futebadosparcas.ui.livegame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.domain.model.GameEvent
import com.futebadosparcas.domain.model.GameEventType
import com.futebadosparcas.domain.model.LIVE_REACTION_EMOJIS
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.theme.AppDimensions

/**
 * LiveEventsScreen - Exibe eventos ao vivo de um jogo com reações em tempo real,
 * badges automáticos (Dobradinha, Hat-trick, Paredão) e exclusão autorizada.
 */
@Composable
fun LiveEventsScreen(
    viewModel: LiveEventsViewModel,
    onEventClick: (eventId: String) -> Unit = {},
    gameId: String = "",
    currentUserId: String? = null,
    isManager: Boolean = false,
    isLive: Boolean = false,
    teamNamesById: Map<String, String> = emptyMap(),
    onActionMessage: (String) -> Unit = {}
) {
    val events by viewModel.events.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val busyEventIds by viewModel.busyEventIds.collectAsStateWithLifecycle()

    LaunchedEffect(gameId) {
        if (gameId.isNotEmpty()) {
            viewModel.observeEvents(gameId)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.actionMessage.collect { msg ->
            if (msg.isNotBlank()) {
                onActionMessage(msg)
            }
        }
    }

    val badgesByEventId = remember(events) {
        computeEventMilestoneBadges(events)
    }

    var eventPendingDelete by remember { mutableStateOf<GameEvent?>(null) }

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
                    onRetry = { viewModel.observeEvents(gameId) }
                ),
                modifier = Modifier.fillMaxSize()
            )
        } else if (events.isEmpty()) {
            LiveEventsEmptyState()
        } else {
            LiveEventsContent(
                events = events,
                badgesByEventId = badgesByEventId,
                busyEventIds = busyEventIds,
                currentUserId = currentUserId,
                isManager = isManager,
                isLive = isLive,
                teamNamesById = teamNamesById,
                onEventClick = onEventClick,
                onDeleteRequest = { eventPendingDelete = it },
                onToggleReaction = { eventId, emoji ->
                    if (!currentUserId.isNullOrBlank()) {
                        viewModel.toggleReaction(eventId, currentUserId, emoji)
                    }
                }
            )
        }
    }

    val pendingDelete = eventPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { eventPendingDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.live_game_delete_event_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.live_game_delete_event_confirm,
                        getEventTypeLabel(pendingDelete.eventType),
                        pendingDelete.playerName
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = pendingDelete
                        eventPendingDelete = null
                        viewModel.deleteEvent(gameId.ifBlank { target.gameId }, target.id)
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { eventPendingDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

/**
 * Calcula badges automáticos de marco individual em ordem cronológica:
 * - 2º gol do jogador -> Dobradinha
 * - 3º+ gol do jogador -> Hat-trick
 * - 5ª+ defesa do jogador -> Paredão
 */
internal fun computeEventMilestoneBadges(events: List<GameEvent>): Map<String, EventMilestoneBadge> {
    if (events.isEmpty()) return emptyMap()
    val chronological = events.sortedWith(
        compareBy<GameEvent> { it.createdAt ?: Long.MAX_VALUE }
            .thenBy { it.minute }
            .thenBy { it.id }
    )
    val goalsByPlayer = mutableMapOf<String, Int>()
    val savesByPlayer = mutableMapOf<String, Int>()
    val result = mutableMapOf<String, EventMilestoneBadge>()

    for (evt in chronological) {
        if (evt.playerId.isBlank() || evt.id.isBlank()) continue
        when (evt.getEventTypeEnum()) {
            GameEventType.GOAL -> {
                val count = (goalsByPlayer[evt.playerId] ?: 0) + 1
                goalsByPlayer[evt.playerId] = count
                if (count == 2) {
                    result[evt.id] = EventMilestoneBadge.BRACE
                } else if (count >= 3) {
                    result[evt.id] = EventMilestoneBadge.HAT_TRICK
                }
            }
            GameEventType.SAVE -> {
                val count = (savesByPlayer[evt.playerId] ?: 0) + 1
                savesByPlayer[evt.playerId] = count
                if (count >= 5) {
                    result[evt.id] = EventMilestoneBadge.WALL
                }
            }
            else -> Unit
        }
    }
    return result
}

internal enum class EventMilestoneBadge {
    BRACE,
    HAT_TRICK,
    WALL
}

@Composable
private fun LiveEventsContent(
    events: List<GameEvent>,
    badgesByEventId: Map<String, EventMilestoneBadge>,
    busyEventIds: Set<String>,
    currentUserId: String?,
    isManager: Boolean,
    isLive: Boolean,
    teamNamesById: Map<String, String>,
    onEventClick: (eventId: String) -> Unit,
    onDeleteRequest: (GameEvent) -> Unit,
    onToggleReaction: (eventId: String, emoji: String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(events, key = { it.id }, contentType = { "game_event" }) { event ->
            val canDelete = isLive && (
                isManager || (!currentUserId.isNullOrBlank() && event.createdBy == currentUserId)
                )
            GameEventCard(
                event = event,
                milestoneBadge = badgesByEventId[event.id],
                isBusy = event.id in busyEventIds,
                canDelete = canDelete,
                currentUserId = currentUserId,
                teamNamesById = teamNamesById,
                onClick = { onEventClick(event.id) },
                onDeleteClick = { onDeleteRequest(event) },
                onToggleReaction = { emoji -> onToggleReaction(event.id, emoji) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameEventCard(
    event: GameEvent,
    milestoneBadge: EventMilestoneBadge?,
    isBusy: Boolean,
    canDelete: Boolean,
    currentUserId: String?,
    teamNamesById: Map<String, String>,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onToggleReaction: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAllReactions by remember(event.id) { mutableStateOf(false) }

    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = getEventColor(event.eventType)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                    Icon(
                        imageVector = getEventIcon(event.eventType),
                        contentDescription = stringResource(R.string.cd_event_type_icon),
                        modifier = Modifier
                            .size(40.dp)
                            .padding(8.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = getEventTypeLabel(event.eventType),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        milestoneBadge?.let { badge ->
                            MilestoneBadgePill(badge)
                        }
                    }

                    Text(
                        text = event.playerName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!event.assistedById.isNullOrEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.live_game_assist_by,
                                event.assistedByName ?: event.assistedById.orEmpty()
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (event.getEventTypeEnum() == GameEventType.OWN_GOAL && !event.beneficiaryTeamId.isNullOrBlank()) {
                        val beneficiaryName = teamNamesById[event.beneficiaryTeamId] ?: event.beneficiaryTeamId.orEmpty()
                        Text(
                            text = stringResource(R.string.live_game_own_goal_for_team, beneficiaryName),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "${event.minute}'",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (canDelete) {
                    IconButton(
                        onClick = onDeleteClick,
                        enabled = !isBusy,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = stringResource(R.string.live_game_delete_event_cd),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Barra compacta de Reações Ao Vivo (WCAG touch target >= 48dp)
            if (!currentUserId.isNullOrBlank() || event.reactions.isNotEmpty()) {
                val activeReactions = LIVE_REACTION_EMOJIS.filter { emoji ->
                    !event.reactions[emoji].isNullOrEmpty()
                }
                val visibleEmojis = if (showAllReactions || activeReactions.isEmpty()) {
                    if (showAllReactions) LIVE_REACTION_EMOJIS else LIVE_REACTION_EMOJIS.take(4)
                } else {
                    activeReactions
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleEmojis.forEach { emoji ->
                        val users = event.reactions[emoji].orEmpty()
                        val count = users.size
                        val isSelected = !currentUserId.isNullOrBlank() && currentUserId in users
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                if (!currentUserId.isNullOrBlank()) {
                                    onToggleReaction(emoji)
                                }
                            },
                            enabled = !currentUserId.isNullOrBlank(),
                            label = {
                                Text(
                                    text = if (count > 0) "$emoji $count" else emoji,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }

                    if (!currentUserId.isNullOrBlank()) {
                        AssistChip(
                            onClick = { showAllReactions = !showAllReactions },
                            label = {
                                Text(
                                    text = if (showAllReactions) "−" else "+😊",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MilestoneBadgePill(badge: EventMilestoneBadge) {
    val label = when (badge) {
        EventMilestoneBadge.BRACE -> stringResource(R.string.live_game_badge_brace)
        EventMilestoneBadge.HAT_TRICK -> stringResource(R.string.live_game_badge_hat_trick)
        EventMilestoneBadge.WALL -> stringResource(R.string.live_game_badge_wall)
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun LiveEventsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.EventNote,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.live_game_no_events),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        Text(
            text = stringResource(R.string.live_game_no_events_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

@Composable
private fun getEventColor(eventType: String): androidx.compose.ui.graphics.Color {
    return com.futebadosparcas.ui.theme.MatchEventTheme.backgroundFor(eventType)
}

private fun getEventIcon(eventType: String) = when (eventType.uppercase()) {
    "GOAL" -> Icons.Default.Stars
    "OWN_GOAL" -> Icons.Default.SportsSoccer
    "SAVE" -> Icons.Default.SportsHandball
    "SUBSTITUTION" -> Icons.Default.Person
    "YELLOW_CARD" -> Icons.Default.Warning
    "RED_CARD" -> Icons.Default.Close
    "FOUL" -> Icons.Default.Gavel
    else -> Icons.AutoMirrored.Filled.EventNote
}

@Composable
private fun getEventTypeLabel(eventType: String): String {
    val normalized = eventType.uppercase()
    val prefix = when (normalized) {
        "GOAL" -> "⚽ "
        "OWN_GOAL" -> "🥅 "
        "SAVE" -> "🧤 "
        "SUBSTITUTION" -> "🔄 "
        "YELLOW_CARD" -> "🟨 "
        "RED_CARD" -> "🔴 "
        "FOUL" -> "⚠️ "
        else -> "📝 "
    }
    val label = when (normalized) {
        "GOAL" -> stringResource(R.string.live_game_event_goal)
        "OWN_GOAL" -> stringResource(R.string.live_game_own_goal)
        "SAVE" -> stringResource(R.string.live_game_save_label)
        "SUBSTITUTION" -> stringResource(R.string.live_game_event_substitution)
        "YELLOW_CARD" -> stringResource(R.string.live_game_event_yellow_card)
        "RED_CARD" -> stringResource(R.string.live_game_event_red_card)
        "FOUL" -> stringResource(R.string.live_game_event_foul)
        else -> stringResource(R.string.live_game_event_default)
    }
    return prefix + label
}
