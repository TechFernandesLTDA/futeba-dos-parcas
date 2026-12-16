package com.futebadosparcas.ui.core

import com.futebadosparcas.domain.artes.ArteId
import com.futebadosparcas.ui.artes.ArteDeEstado
import com.futebadosparcas.compose.di.koinViewModelOrNull
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.futebadosparcas.ui.adaptive.PlatformChromeKind
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.adaptive.platformChromeKind
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.compose.resources.Res
import com.futebadosparcas.compose.resources.games_card_cd_no_status
import com.futebadosparcas.compose.resources.games_card_cd_with_status
import com.futebadosparcas.compose.resources.games_confirmed_count
import com.futebadosparcas.compose.resources.games_create_game_cd
import com.futebadosparcas.compose.resources.games_create_new_game
import com.futebadosparcas.compose.resources.games_empty_description
import com.futebadosparcas.compose.resources.games_empty_title
import com.futebadosparcas.compose.resources.games_error_title
import com.futebadosparcas.compose.resources.games_schedule_at
import com.futebadosparcas.compose.resources.games_schedule_time_not_defined
import com.futebadosparcas.compose.resources.games_status_cancelled_label
import com.futebadosparcas.compose.resources.games_status_confirmed_label
import com.futebadosparcas.compose.resources.games_status_finished_label
import com.futebadosparcas.compose.resources.games_status_live_label
import com.futebadosparcas.compose.resources.games_status_open_label
import com.futebadosparcas.compose.resources.games_status_scheduled_label
import com.futebadosparcas.compose.resources.games_time_inline
import com.futebadosparcas.compose.resources.games_time_missing
import com.futebadosparcas.compose.resources.games_title
import com.futebadosparcas.compose.resources.retry
import com.futebadosparcas.domain.model.GameWithConfirmations
import com.futebadosparcas.ui.adaptive.AdaptiveTopBar
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * GamesScreen – Tela principal de listagem de jogos do Futeba dos Parças.
 *
 * Exibe uma lista vertical com cards de jogo, estados de loading/empty/error
 * e um FAB para criar novo jogo.
 * ViewModel obtido via koinViewModel().
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GamesScreen(
    viewModel: GamesViewModel? = koinViewModelOrNull<GamesViewModel>(),
    onGameClick: (String) -> Unit = {},
    onCreateGameClick: () -> Unit = {}
) {
    val fallbackState = remember {
        mutableStateOf<GamesUiState>(GamesUiState.Error("Dados de jogos indisponíveis neste ambiente."))
    }
    val fallbackRefreshing = remember { mutableStateOf(false) }
    val uiState by (viewModel?.uiState?.collectAsStateWithLifecycle() ?: fallbackState)
    val isRefreshing by (viewModel?.isRefreshing?.collectAsStateWithLifecycle() ?: fallbackRefreshing)
    val title = stringResource(Res.string.games_title)
    val createGameCd = stringResource(Res.string.games_create_game_cd)
    val isCupertino = platformChromeKind == PlatformChromeKind.Cupertino

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("ALL") }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            AdaptiveTopBar(
                title = title,
                containerColor = MaterialTheme.colorScheme.surface,
                actions = {
                    if (isCupertino) {
                        IconButton(onClick = onCreateGameClick) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = createGameCd,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (!isCupertino) {
                FloatingActionButton(
                    onClick = onCreateGameClick,
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = createGameCd
                    )
                }
            }
        }
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel?.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                val contentMaxWidth = if (maxWidth >= 840.dp) 920.dp else 720.dp
                when (val state = uiState) {
                    is GamesUiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = contentMaxWidth),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    is GamesUiState.Success -> {
                        GamesList(
                            games = state.games,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            selectedFilter = selectedFilter,
                            onFilterChange = { selectedFilter = it },
                            onGameClick = onGameClick,
                            bottomPadding = if (isCupertino) 24.dp else 88.dp,
                            maxWidth = contentMaxWidth
                        )
                    }
                    is GamesUiState.Empty -> {
                        GamesEmptyState(
                            onCreateGameClick = onCreateGameClick,
                            maxWidth = contentMaxWidth
                        )
                    }
                    is GamesUiState.Error -> {
                        GamesErrorState(
                            message = state.message,
                            onRetry = { viewModel?.loadGames() },
                            maxWidth = contentMaxWidth
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// Componentes internos da tela
// =============================================================================

private val OPEN_GAME_STATUSES = setOf("SCHEDULED", "OPEN")

/**
 * Lista de cards de jogos com busca e filtros 2027
 */
@Composable
private fun GamesList(
    games: List<GameWithConfirmations>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedFilter: String,
    onFilterChange: (String) -> Unit,
    onGameClick: (String) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp,
    maxWidth: androidx.compose.ui.unit.Dp
) {
    val filteredGames = remember(games, searchQuery, selectedFilter) {
        val q = searchQuery.trim().lowercase()
        games.filter { item ->
            val filterOk = when (selectedFilter) {
                "OPEN" -> item.game.status.uppercase() in OPEN_GAME_STATUSES &&
                    (item.game.maxPlayers <= 0 || item.game.playersCount < item.game.maxPlayers)
                "CONFIRMED" -> item.isUserConfirmed
                "LIVE" -> item.game.status.uppercase() == "LIVE"
                else -> true
            }
            val queryOk = q.isEmpty() ||
                item.game.locationName.lowercase().contains(q) ||
                item.game.locationAddress.lowercase().contains(q) ||
                item.game.groupName.orEmpty().lowercase().contains(q) ||
                item.game.gameType.lowercase().contains(q)
            filterOk && queryOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().adaptiveContentWidth(maxWidth = maxWidth),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "games_search_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Buscar por quadra, grupo ou tipo") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpar busca")
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "Todos (${games.size})",
                        "OPEN" to "Com vagas",
                        "CONFIRMED" to "Confirmados",
                        "LIVE" to "Ao vivo"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = selectedFilter == key,
                            onClick = { onFilterChange(key) },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 40.dp)
                        )
                    }
                }
            }
        }

        if (filteredGames.isEmpty()) {
            item(key = "games_filtered_empty") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Nenhum jogo encontrado com esse filtro",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Limpe a busca ou troque o filtro para ver outras peladas.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        FilledTonalButton(
                            onClick = {
                                onSearchQueryChange("")
                                onFilterChange("ALL")
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Limpar filtros")
                        }
                    }
                }
            }
        } else {
            items(filteredGames, key = { it.game.id }) { game ->
                GameCard(
                    game = game,
                    onClick = { onGameClick(game.game.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * Card individual de jogo
 */
@Composable
private fun GameCard(
    game: GameWithConfirmations,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheduleDescription = if (game.game.time.isNotEmpty()) {
        stringResource(Res.string.games_schedule_at, game.game.date, game.game.time)
    } else {
        stringResource(Res.string.games_schedule_time_not_defined, game.game.date)
    }
    val statusText = if (game.game.status.isNotEmpty()) {
        gameStatusText(game.game.status)
    } else {
        null
    }
    val locationDescription = buildString {
        append(game.game.locationName)
        if (game.game.locationAddress.isNotEmpty()) {
            append(", ")
            append(game.game.locationAddress)
        }
    }
    val cardContentDescription = if (statusText != null) {
        stringResource(
            Res.string.games_card_cd_with_status,
            locationDescription,
            scheduleDescription,
            game.game.playersCount,
            statusText
        )
    } else {
        stringResource(
            Res.string.games_card_cd_no_status,
            locationDescription,
            scheduleDescription,
            game.game.playersCount
        )
    }

    Card(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 120.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = cardContentDescription
                role = Role.Button
            },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Linha superior: local + badge tipo
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = game.game.locationName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (game.game.locationAddress.isNotEmpty()) {
                        Text(
                            text = game.game.locationAddress,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                // Badge de tipo de campo com par container/onContainer (WCAG 2.2 AA)
                val (fieldBg, fieldFg) = gameFieldTypeColors(game.game.gameType)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = fieldBg,
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Text(
                        text = game.game.gameType,
                        style = MaterialTheme.typography.labelSmall,
                        color = fieldFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Data e hora
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (game.game.time.isNotEmpty()) {
                        stringResource(Res.string.games_time_inline, game.game.date, game.game.time)
                    } else {
                        stringResource(Res.string.games_time_missing, game.game.date)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (game.game.time.isEmpty()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            // Confirmações e status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (game.game.maxPlayers > 0) {
                        "${game.game.playersCount}/${game.game.maxPlayers}"
                    } else {
                        stringResource(Res.string.games_confirmed_count, game.game.playersCount)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.weight(1f))

                if (game.game.status.isNotEmpty()) {
                    val (statusBg, statusFg) = gameStatusColors(game.game.status)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = statusBg,
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Text(
                            text = gameStatusText(game.game.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            if (game.game.maxPlayers > 0) {
                val progress = (game.game.playersCount.toFloat() / game.game.maxPlayers.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            }
        }
    }
}

/**
 * Estado vazio – nenhum jogo agendado com CTA para criar jogo
 */
@Composable
private fun GamesEmptyState(
    onCreateGameClick: () -> Unit,
    maxWidth: androidx.compose.ui.unit.Dp
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = maxWidth)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArteDeEstado(id = ArteId.PRANCHETA_VAZIA)
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(Res.string.games_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(Res.string.games_empty_description),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .padding(bottom = 24.dp)
        )
        FilledTonalButton(
            onClick = onCreateGameClick,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .heightIn(min = 48.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(Res.string.games_create_new_game),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Estado de erro com botão de retry
 */
@Composable
private fun GamesErrorState(
    message: String,
    onRetry: () -> Unit,
    maxWidth: androidx.compose.ui.unit.Dp
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = maxWidth)
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArteDeEstado(id = ArteId.BOLA_NA_TRAVE)
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(Res.string.games_error_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 16.dp),
            textAlign = TextAlign.Center
        )
        Button(onClick = onRetry) {
            Text(stringResource(Res.string.retry))
        }
    }
}

// =============================================================================
// Funções auxiliares de cor e texto (precisam ser @Composable para acessar
// MaterialTheme.colorScheme)
// =============================================================================

/**
 * Retorna par semântico (container, onContainer) para tipo de campo (WCAG 2.2 AA).
 */
@Composable
private fun gameFieldTypeColors(fieldType: String): Pair<Color, Color> = when (fieldType.lowercase()) {
    "society" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    "futsal"  -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    "grama", "campo" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    "areia"   -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    else      -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * Retorna par semântico (container, onContainer) para status do jogo (WCAG 2.2 AA).
 */
@Composable
private fun gameStatusColors(status: String): Pair<Color, Color> = when (status.uppercase()) {
    "OPEN", "SCHEDULED" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    "CONFIRMED" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    "LIVE"      -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    "FINISHED"  -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    "CANCELLED" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    else        -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * Traduz o status do jogo para texto legível
 */
@Composable
private fun gameStatusText(status: String): String = when (status.uppercase()) {
    "OPEN"      -> stringResource(Res.string.games_status_open_label)
    "CONFIRMED" -> stringResource(Res.string.games_status_confirmed_label)
    "SCHEDULED" -> stringResource(Res.string.games_status_scheduled_label)
    "LIVE"      -> stringResource(Res.string.games_status_live_label)
    "FINISHED"  -> stringResource(Res.string.games_status_finished_label)
    "CANCELLED" -> stringResource(Res.string.games_status_cancelled_label)
    else        -> status
}
