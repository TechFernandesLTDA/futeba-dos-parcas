package com.futebadosparcas.ui.home.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameStatus
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.ui.games.GameWithConfirmations
import com.futebadosparcas.ui.util.getCachedDateFormat
import java.util.Date
import java.util.Locale
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.util.toDate
import com.futebadosparcas.ui.theme.AppDimensions
import com.futebadosparcas.domain.artes.ArteId
import com.futebadosparcas.ui.components.artes.ArteDaPelada
import androidx.compose.foundation.layout.heightIn

/**
 * Seção de próximos jogos na Home com status de confirmação (CMD-29)
 *
 * Exibe jogos organizados por status:
 * - "Para confirmar": jogos SCHEDULED onde usuário não confirmou
 * - "Confirmados": jogos CONFIRMED ou onde usuário já confirmou
 * - Cards claros com ações rápidas (confirmar/cancelar/ver detalhes)
 * - Estados: vazio, loading
 */
@Composable
fun UpcomingGamesSection(
    games: List<GameWithConfirmations>,
    onGameClick: (gameId: String) -> Unit,
    modifier: Modifier = Modifier,
    onConfirmClick: (gameId: String) -> Unit = {},
    onSeeAllClick: () -> Unit = {}
) {
    if (games.isEmpty()) return

    // FIX #584/H9: era `remember { derivedStateOf { games.filter ... } }.value`
    // — quebrado: `games` é param (não State), derivedStateOf nunca observa,
    // e remember sem key captura referência inicial. Resultado: dados stale
    // quando parent passa nova lista.
    // Correto: remember(games) re-roda quando referência muda.
    val (pendingGames, confirmedGames) = remember(games) {
        val pending = ArrayList<GameWithConfirmations>()
        val confirmed = ArrayList<GameWithConfirmations>()
        for (item in games) {
            val gameStatus = item.game.getStatusEnum()
            if (!item.isUserConfirmed && gameStatus == GameStatus.SCHEDULED) {
                pending.add(item)
            }
            if (item.isUserConfirmed || gameStatus == GameStatus.CONFIRMED) {
                confirmed.add(item)
            }
        }
        pending to confirmed
    }

    Column(modifier = modifier) {
        // Seção "Para Confirmar" - Prioridade máxima
        if (pendingGames.isNotEmpty()) {
            GamesByStatusSection(
                title = stringResource(R.string.upcoming_games_pending),
                count = pendingGames.size,
                icon = Icons.Default.NotificationsActive,
                iconTint = MaterialTheme.colorScheme.error,
                games = pendingGames,
                onGameClick = onGameClick,
                onConfirmClick = onConfirmClick,
                onSeeAllClick = onSeeAllClick,
                isPending = true,
                mostrarCampo = true
            )
        }

        // Seção "Confirmados"
        if (confirmedGames.isNotEmpty()) {
            if (pendingGames.isNotEmpty()) {
                Spacer(modifier = Modifier.height(AppDimensions.spacing_small))
            }
            GamesByStatusSection(
                title = stringResource(R.string.upcoming_games_confirmed),
                count = confirmedGames.size,
                icon = Icons.Default.CheckCircle,
                iconTint = GamificationColors.XpGreen,
                games = confirmedGames,
                onGameClick = onGameClick,
                onConfirmClick = onConfirmClick,
                onSeeAllClick = onSeeAllClick,
                isPending = false,
                mostrarCampo = pendingGames.isEmpty()
            )
        }
    }
}

/**
 * Seção de jogos agrupados por status
 */
@Composable
private fun GamesByStatusSection(
    title: String,
    count: Int,
    icon: ImageVector,
    iconTint: Color,
    games: List<GameWithConfirmations>,
    onGameClick: (gameId: String) -> Unit,
    onConfirmClick: (gameId: String) -> Unit,
    onSeeAllClick: () -> Unit,
    isPending: Boolean,
    mostrarCampo: Boolean = false
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppDimensions.spacing_large),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        colors = CardDefaults.cardColors(
            containerColor = if (isPending) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isPending) AppDimensions.elevation_medium else AppDimensions.elevation_small),
        border = if (isPending) {
            BorderStroke(
                width = 1.5.dp,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            )
        } else null
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Faixa com a arte do campo no primeiro card da seção (spec ARTES_DA_PELADA)
            if (mostrarCampo) {
                ArteDaPelada(
                    id = ArteId.CAMPO,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 140.dp)
                        .padding(
                            start = AppDimensions.spacing_large,
                            end = AppDimensions.spacing_large,
                            top = AppDimensions.spacing_medium
                        )
                )
            }

            // Header da seção
            SectionHeader(
                title = title,
                count = count,
                icon = icon,
                iconTint = iconTint
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                modifier = Modifier.padding(horizontal = AppDimensions.spacing_large)
            )

            // Lista de jogos
            Column(
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                games.forEach { gameWithConfirmations ->
                    GameConfirmationCard(
                        gameWithConfirmations = gameWithConfirmations,
                        onGameClick = { onGameClick(gameWithConfirmations.game.id) },
                        onConfirmClick = { onConfirmClick(gameWithConfirmations.game.id) },
                        isPending = isPending,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_medium, vertical = AppDimensions.spacing_extraSmall)
                    )
                }
            }

            // Footer com ver todos
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { role = Role.Button }
                    .clickable(onClick = onSeeAllClick)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.03f))
                    .padding(AppDimensions.spacing_medium),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.upcoming_games_see_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Header da seção de jogos
 */
@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    icon: ImageVector,
    iconTint: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AppDimensions.spacing_large, AppDimensions.spacing_medium, AppDimensions.spacing_large, AppDimensions.spacing_small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Surface(
            color = iconTint.copy(alpha = 0.15f),
            shape = RoundedCornerShape(AppDimensions.radius_medium)
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelMedium,
                color = iconTint,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = AppDimensions.spacing_extraSmall)
            )
        }
    }
}

/**
 * Card de jogo com status de confirmação (CMD-29)
 * Ações rápidas: confirmar, cancelar, ver detalhes
 */
@Composable
private fun GameConfirmationCard(
    gameWithConfirmations: GameWithConfirmations,
    onGameClick: () -> Unit,
    onConfirmClick: () -> Unit,
    modifier: Modifier = Modifier,
    isPending: Boolean = false
) {
    val game = gameWithConfirmations.game
    val isUserConfirmed = gameWithConfirmations.isUserConfirmed
    val gameStatus = game.getStatusEnum()

    // Descrição acessível do card (TalkBack lê uma vez)
    val statusText = when {
        gameStatus == GameStatus.CONFIRMED -> stringResource(R.string.upcoming_games_status_confirmed)
        isUserConfirmed -> stringResource(R.string.upcoming_games_status_user_confirmed)
        else -> stringResource(R.string.upcoming_games_status_pending)
    }
    val location = game.locationName.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.public_games_location_unknown)
    val dateTime = formatGameDateTime(game.dateTime.toDate())
    val confirmedText = "${gameWithConfirmations.confirmedCount}/${game.maxPlayers}"
    val cardCd = stringResource(R.string.cd_game_confirmation_card, location, dateTime, confirmedText, statusText)

    // Definir cores baseadas no status
    val statusColor = when {
        isPending -> MaterialTheme.colorScheme.error
        gameStatus == GameStatus.CONFIRMED -> GamificationColors.XpGreen
        isUserConfirmed -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }

    val statusBackgroundColor = when {
        isPending -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
        gameStatus == GameStatus.CONFIRMED -> MaterialTheme.colorScheme.tertiaryContainer
        isUserConfirmed -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = cardCd }
            .clickable(onClick = onGameClick),
        shape = RoundedCornerShape(AppDimensions.radius_medium),
        colors = CardDefaults.cardColors(
            containerColor = if (isPending) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.1f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isPending) AppDimensions.elevation_medium else 1.dp),
        border = if (isPending) {
            BorderStroke(AppDimensions.elevation_small, statusColor.copy(alpha = 0.3f))
        } else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppDimensions.spacing_medium),
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Indicador visual de status (mais destacado para pendentes)
            Box(
                modifier = Modifier
                    .size(AppDimensions.icon_extraLarge)
                    .clip(RoundedCornerShape(AppDimensions.radius_medium))
                    .background(statusBackgroundColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPending) {
                        Icons.Default.NotificationsActive
                    } else if (isUserConfirmed || gameStatus == GameStatus.CONFIRMED) {
                        Icons.Default.CheckCircle
                    } else {
                        Icons.Default.NotificationsNone
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(AppDimensions.icon_medium)
                )
            }

            // Informações do jogo
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                // Local
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = game.locationName.takeIf { it.isNotEmpty() } ?: stringResource(R.string.public_games_location_unknown),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isPending) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isPending) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Data e hora
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatGameDateTime(game.dateTime.toDate()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Confirmados
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
                ) {
                    Icon(
                        imageVector = Icons.Default.People,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = statusColor
                    )
                    Text(
                        text = buildString {
                            append("${gameWithConfirmations.confirmedCount}/${game.maxPlayers}")
                            if (game.maxGoalkeepers > 0) {
                                append(" • ${game.goalkeepersCount}/${game.maxGoalkeepers} goleiros")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = if (isPending) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            // Status e botão de ação
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                // Badge de status
                Surface(
                    color = statusBackgroundColor,
                    shape = RoundedCornerShape(AppDimensions.radius_small)
                ) {
                    Text(
                        text = when {
                            gameStatus == GameStatus.CONFIRMED -> stringResource(R.string.upcoming_games_status_confirmed)
                            isUserConfirmed -> stringResource(R.string.upcoming_games_status_user_confirmed)
                            else -> stringResource(R.string.upcoming_games_status_pending)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_small, vertical = AppDimensions.spacing_extraSmall),
                        fontWeight = if (isPending) FontWeight.Bold else FontWeight.Medium
                    )
                }

                // Botão de ação rápida
                if (!isUserConfirmed && gameStatus == GameStatus.SCHEDULED) {
                    Button(
                        onClick = onConfirmClick,
                        modifier = Modifier.height(AppDimensions.spacing_huge),
                        contentPadding = PaddingValues(horizontal = AppDimensions.spacing_medium, vertical = AppDimensions.spacing_none),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isPending) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        ),
                        shape = RoundedCornerShape(AppDimensions.radius_small)
                    ) {
                        Text(stringResource(R.string.confirm), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/**
 * Formata data/hora do jogo para exibição
 */
private fun formatGameDateTime(date: Date?): String {
    if (date == null) return "Data não definida"

    val now = Date()
    val diffMs = date.time - now.time
    val diffDays = (diffMs / (1000 * 60 * 60 * 24)).toInt()

    return when {
        diffDays == 0 -> {
            // Hoje - mostrar apenas hora
            val timeFormat = getCachedDateFormat("HH:mm", Locale.getDefault())
            "Hoje às ${timeFormat.format(date)}"
        }
        diffDays == 1 -> {
            // Amanhã
            val timeFormat = getCachedDateFormat("HH:mm", Locale.getDefault())
            "Amanhã às ${timeFormat.format(date)}"
        }
        diffDays < 7 -> {
            // Esta semana - mostrar dia da semana + hora
            val dayFormat = getCachedDateFormat("EEE", Locale.getDefault())
            val timeFormat = getCachedDateFormat("HH:mm", Locale.getDefault())
            "${dayFormat.format(date).replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }} às ${timeFormat.format(date)}"
        }
        else -> {
            // Outra data - mostrar dd/MM HH:mm
            val format = getCachedDateFormat("dd/MM HH:mm", Locale.getDefault())
            format.format(date)
        }
    }
}

/**
 * Formata data/hora do jogo para exibição (versão simplificada)
 */
fun formatGameDateTimeSimple(date: Date?): String {
    if (date == null) return ""
    val format = getCachedDateFormat("dd/MM - HH:mm", Locale.getDefault())
    return format.format(date)
}
