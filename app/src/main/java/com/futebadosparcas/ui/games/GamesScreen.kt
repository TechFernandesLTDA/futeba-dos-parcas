package com.futebadosparcas.ui.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.domain.artes.ArteId
import com.futebadosparcas.ui.components.AnimatedStateContainer
import com.futebadosparcas.ui.components.artes.ArteDeEstado
import com.futebadosparcas.ui.components.StateType
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameGender
import com.futebadosparcas.data.repository.GameFilterType
import com.futebadosparcas.ui.components.design.AppTopBar
import com.futebadosparcas.ui.components.ShimmerGameCard
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.ui.adaptive.ExpandedListDetailPane
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.adaptive.rememberWindowSizeClass
import com.futebadosparcas.ui.adaptive.WindowWidthSizeClass
import com.futebadosparcas.R
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.ui.res.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * GamesScreen - Tela de listagem de jogos em Jetpack Compose
 *
 * Features:
 * - Listagem responsiva (grid ou lista)
 * - Filtros por tipo (Todos, Abertos, Meus Jogos)
 * - Cards com informações do jogo
 * - Estados de loading, success, error
 * - Pull-to-refresh (via Fragment)
 * - Navegação via callbacks
 */
@Composable
fun GamesScreen(
    viewModel: GamesViewModel,
    onGameClick: (gameId: String) -> Unit = {},
    onCreateGameClick: () -> Unit = {},
    onEditGameClick: (String) -> Unit = {},
    onMvpVoteClick: (String) -> Unit = {},
    onTacticalBoardClick: () -> Unit = {},
    onNotificationsClick: () -> Unit = {},
    onGroupsClick: () -> Unit = {},
    onMapClick: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            AppTopBar.Root(
                unreadCount = unreadCount,
                onNavigateNotifications = onNotificationsClick,
                onNavigateGroups = onGroupsClick,
                onNavigateMap = onMapClick
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateGameClick,
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_game))
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Transições animadas entre estados (fade + slide)
            AnimatedStateContainer(
                targetState = uiState,
                stateMapper = { state ->
                    when (state) {
                        is GamesUiState.Loading -> StateType.LOADING
                        is GamesUiState.Success -> StateType.SUCCESS
                        is GamesUiState.Empty -> StateType.EMPTY
                        is GamesUiState.Error -> StateType.ERROR
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "gamesStateTransition"
            ) { currentState ->
                when (currentState) {
                    is GamesUiState.Loading -> {
                        GamesLoadingState()
                    }
                    is GamesUiState.Success -> {
                        GamesSuccessContent(
                            games = currentState.games,
                            onGameClick = onGameClick,
                            onEditGameClick = onEditGameClick,
                            onMvpVoteClick = onMvpVoteClick,
                            onTacticalBoardClick = onTacticalBoardClick,
                            viewModel = viewModel,
                            onFilterChange = { filterType ->
                                viewModel.loadGames(filterType)
                            }
                        )
                    }
                    is GamesUiState.Empty -> {
                        GamesEmptyState(
                            onCreateGameClick = onCreateGameClick
                        )
                    }
                    is GamesUiState.Error -> {
                        GamesErrorState(
                            message = currentState.message,
                            onRetry = {
                                viewModel.loadGames()
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Conteúdo quando temos jogos para exibir.
 *
 * Compact: lista de coluna única.
 * Medium/Expanded: grid de 2 colunas para melhor uso do espaço.
 */
@Composable
private fun GamesSuccessContent(
    games: List<GameWithConfirmations>,
    onGameClick: (gameId: String) -> Unit,
    onEditGameClick: (gameId: String) -> Unit,
    onMvpVoteClick: (gameId: String) -> Unit,
    onTacticalBoardClick: () -> Unit,
    onFilterChange: (GameFilterType) -> Unit,
    viewModel: GamesViewModel
) {
    var selectedFilter by remember { mutableStateOf(GameFilterType.ALL) }
    // Filtro de genero client-side (FASE 3). null = "Todos" (sem filtro).
    var selectedGender by remember { mutableStateOf<GameGender?>(null) }
    var selectedGameId by rememberSaveable { mutableStateOf<String?>(null) }
    val windowSizeClass = rememberWindowSizeClass()

    // Lista filtrada por genero. GameGender.fromString trata jogos legados
    // (sem campo gender) como MIXED. Derivada uma unica vez e usada por ambos
    // os ramos de renderizacao (lista compact + grid medium/expanded).
    val filteredGames = remember(games, selectedGender) {
        val g = selectedGender
        if (g == null) games
        else games.filter { GameGender.fromString(it.game.gender) == g }
    }

    // Prefetch detalhes dos primeiros 5 jogos quando a lista é carregada.
    // List não é estável no Compose; usamos chave derivada estável (ids dos jogos)
    // para evitar re-execução do efeito a cada recomposição.
    val gamesKey = remember(filteredGames) { filteredGames.joinToString(",") { it.game.id } }
    LaunchedEffect(gamesKey) {
        if (filteredGames.isNotEmpty()) {
            viewModel.prefetchGameDetails(filteredGames)
        }
    }

    LaunchedEffect(windowSizeClass.isExpanded, gamesKey) {
        if (windowSizeClass.isExpanded && filteredGames.none { it.game.id == selectedGameId }) {
            selectedGameId = filteredGames.firstOrNull()?.game?.id
        }
    }

    val listContent: @Composable ((String) -> Unit) -> Unit = { onGameSelected ->
        Column(modifier = Modifier.fillMaxSize()) {
            // Filtros de status (Todos/Abertos/Meus Jogos)
            GamesFilters(
                selectedFilter = selectedFilter,
                onFilterChange = { newFilter ->
                    selectedFilter = newFilter
                    onFilterChange(newFilter)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = windowSizeClass.horizontalPadding, vertical = AppDimensions.spacing_medium)
            )

            // Filtro de genero (Todos/Masculino/Feminino/Misto) — client-side
            GenderFilters(
                selectedGender = selectedGender,
                onGenderChange = { selectedGender = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = windowSizeClass.horizontalPadding)
            )

            GamesListContent(
                games = filteredGames,
                onGameClick = onGameSelected,
                windowSizeClass = windowSizeClass
            )
        }
    }

    ExpandedListDetailPane(
        selectedId = selectedGameId,
        onSelectId = { selectedGameId = it },
        compactContent = {
            listContent(onGameClick)
        },
        listPane = { onGameSelected ->
            listContent(onGameSelected)
        },
        detailPane = { gameId ->
            if (gameId == null) {
                GamesDetailPlaceholder()
            } else {
                key(gameId) {
                    val detailViewModel: GameDetailViewModel = koinViewModel()
                    GameDetailScreen(
                        viewModel = detailViewModel,
                        gameId = gameId,
                        onNavigateBack = { selectedGameId = null },
                        onNavigateToCreateGame = onEditGameClick,
                        onNavigateToMvpVote = onMvpVoteClick,
                        onNavigateToTacticalBoard = onTacticalBoardClick
                    )
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun GamesListContent(
    games: List<GameWithConfirmations>,
    onGameClick: (gameId: String) -> Unit,
    windowSizeClass: com.futebadosparcas.ui.adaptive.WindowSizeClass
) {
    if (windowSizeClass.widthSizeClass == WindowWidthSizeClass.COMPACT) {
        // Compact: lista vertical simples
        LazyColumn(
            // SECFIX #489: adaptiveContentWidth() centraliza em tablets/desktop
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(),
            contentPadding = PaddingValues(
                start = windowSizeClass.horizontalPadding,
                end = windowSizeClass.horizontalPadding,
                top = AppDimensions.spacing_small,
                bottom = AppDimensions.fab_clearance
            ),
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            items(games, key = { it.game.id }) { game ->
                GameCard(
                    game = game,
                    onClick = { onGameClick(game.game.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    } else {
        // Medium/Expanded: grid de 2 colunas
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            // SECFIX #489: adaptiveContentWidth() limita 840/1040dp + centraliza
            modifier = Modifier
                .fillMaxSize()
                .adaptiveContentWidth(),
            contentPadding = PaddingValues(
                start = windowSizeClass.horizontalPadding,
                end = windowSizeClass.horizontalPadding,
                top = AppDimensions.spacing_small,
                bottom = AppDimensions.fab_clearance
            ),
            horizontalArrangement = Arrangement.spacedBy(windowSizeClass.gridSpacing),
            verticalArrangement = Arrangement.spacedBy(windowSizeClass.gridSpacing)
        ) {
            items(games, key = { it.game.id }) { game ->
                GameCard(
                    game = game,
                    onClick = { onGameClick(game.game.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GamesDetailPlaceholder() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.game_details),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Filtros para tipos de jogos
 */
@Composable
private fun GamesFilters(
    selectedFilter: GameFilterType,
    onFilterChange: (GameFilterType) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
    ) {
        FilterChip(
            selected = selectedFilter == GameFilterType.ALL,
            onClick = { onFilterChange(GameFilterType.ALL) },
            label = { Text(stringResource(R.string.all_games)) },
            leadingIcon = {
                Icon(
                    imageVector = if (selectedFilter == GameFilterType.ALL) Icons.Default.Check else Icons.Default.FilterList,
                    contentDescription = stringResource(R.string.all_games),
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        )

        FilterChip(
            selected = selectedFilter == GameFilterType.OPEN,
            onClick = { onFilterChange(GameFilterType.OPEN) },
            label = { Text(stringResource(R.string.open_games)) },
            leadingIcon = {
                Icon(
                    imageVector = if (selectedFilter == GameFilterType.OPEN) Icons.Default.Check else Icons.Default.LockOpen,
                    contentDescription = stringResource(R.string.open_games),
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        )

        FilterChip(
            selected = selectedFilter == GameFilterType.MY_GAMES,
            onClick = { onFilterChange(GameFilterType.MY_GAMES) },
            label = { Text(stringResource(R.string.my_games)) },
            leadingIcon = {
                Icon(
                    imageVector = if (selectedFilter == GameFilterType.MY_GAMES) Icons.Default.Check else Icons.Default.Person,
                    contentDescription = stringResource(R.string.my_games),
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            }
        )
    }
}

/**
 * Filtro de genero do jogo (FASE 3) — client-side sobre a lista ja carregada.
 *
 * "Todos" (selectedGender == null) nao aplica filtro. Masculino/Feminino/Misto
 * filtram via [GameGender.fromString], que trata jogos legados como MIXED.
 */
@Composable
private fun GenderFilters(
    selectedGender: GameGender?,
    onGenderChange: (GameGender?) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
    ) {
        val allLabel = stringResource(R.string.game_gender_filter_all)
        FilterChip(
            selected = selectedGender == null,
            onClick = { onGenderChange(null) },
            label = { Text(allLabel) },
            modifier = Modifier.semantics { contentDescription = allLabel }
        )

        val maleLabel = stringResource(R.string.game_gender_male)
        FilterChip(
            selected = selectedGender == GameGender.MALE,
            onClick = { onGenderChange(GameGender.MALE) },
            label = { Text(maleLabel) },
            modifier = Modifier.semantics { contentDescription = maleLabel }
        )

        val femaleLabel = stringResource(R.string.game_gender_female)
        FilterChip(
            selected = selectedGender == GameGender.FEMALE,
            onClick = { onGenderChange(GameGender.FEMALE) },
            label = { Text(femaleLabel) },
            modifier = Modifier.semantics { contentDescription = femaleLabel }
        )

        val mixedLabel = stringResource(R.string.game_gender_mixed)
        FilterChip(
            selected = selectedGender == GameGender.MIXED,
            onClick = { onGenderChange(GameGender.MIXED) },
            label = { Text(mixedLabel) },
            modifier = Modifier.semantics { contentDescription = mixedLabel }
        )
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
    val dateTime = buildString {
        append(game.game.date)
        if (game.game.time.isNotEmpty()) append(" ${game.game.time}")
    }
    val players = "${game.game.playersCount} ${stringResource(R.string.confirmed_players)}"
    val cardCd = stringResource(R.string.cd_game_card, game.game.locationName, dateTime, players)

    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AppDimensions.card_min_height)
            .semantics(mergeDescendants = true) { contentDescription = cardCd },
        shape = RoundedCornerShape(AppDimensions.radius_medium),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
    ) {
        Column(
            modifier = Modifier.padding(AppDimensions.spacing_medium),
            verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            // Header com local e tipo de campo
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

                // Badge de genero (apenas MALE/FEMALE; MIXED/legado nao exibe badge)
                GenderBadge(
                    gender = game.game.gender,
                    modifier = Modifier.padding(start = AppDimensions.spacing_small)
                )

                // Badge de tipo de campo
                Surface(
                    shape = RoundedCornerShape(AppDimensions.spacing_small),
                    color = getFieldTypeColor(game.game.gameType),
                    modifier = Modifier.padding(start = AppDimensions.spacing_small)
                ) {
                    Text(
                        text = game.game.gameType,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_small, vertical = AppDimensions.spacing_extraSmall)
                    )
                }
            }

            // Data e hora
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(AppDimensions.icon_small),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = buildString {
                        append(game.game.date)
                        if (game.game.time.isNotEmpty()) {
                            append(" ${game.game.time}")
                        } else {
                            append(" (--:--)")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (game.game.time.isEmpty()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            // Confirmações
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    modifier = Modifier.size(AppDimensions.icon_small),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${game.game.playersCount} ${stringResource(R.string.confirmed_players)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.weight(1f))

                // Status badge
                if (game.game.status.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(AppDimensions.spacing_extraSmall),
                        color = getStatusColor(game.game.status),
                        modifier = Modifier.padding(end = AppDimensions.spacing_extraSmall)
                    ) {
                        Text(
                            text = getStatusText(game.game.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = AppDimensions.spacing_small, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Badge de genero do jogo (FASE 3).
 *
 * Regra: nao exibe nada para [GameGender.MIXED] (default/legado) — apenas
 * MALE/FEMALE recebem badge, evitando ruido visual em todos os jogos antigos.
 */
@Composable
private fun GenderBadge(
    gender: String,
    modifier: Modifier = Modifier
) {
    val parsed = GameGender.fromString(gender)
    if (parsed == GameGender.MIXED) return

    val label = when (parsed) {
        GameGender.MALE -> stringResource(R.string.game_gender_male)
        GameGender.FEMALE -> stringResource(R.string.game_gender_female)
        GameGender.MIXED -> return // inalcancavel (guard acima)
    }

    Surface(
        shape = RoundedCornerShape(AppDimensions.spacing_small),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier.semantics {
            contentDescription = label
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(
                horizontal = AppDimensions.spacing_small,
                vertical = AppDimensions.spacing_extraSmall
            )
        )
    }
}

/**
 * Estado de loading
 */
@Composable
private fun GamesLoadingState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(AppDimensions.spacing_medium),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
    ) {
        repeat(6) {
            ShimmerGameCard()
        }
    }
}

/**
 * Estado vazio - Nenhum jogo agendado com CTA para criar jogo
 */
@Composable
private fun GamesEmptyState(
    onCreateGameClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(AppDimensions.spacing_extraLarge),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Prancheta vazia: mesma arte do estado sem jogos no web e no iOS
        ArteDeEstado(id = ArteId.PRANCHETA_VAZIA)

        Spacer(modifier = Modifier.height(AppDimensions.spacing_extraLarge))

        Text(
            text = stringResource(R.string.empty_state_no_games_title_generic),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(AppDimensions.spacing_medium))

        Text(
            text = stringResource(R.string.empty_state_no_games_desc_generic),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .padding(bottom = AppDimensions.spacing_extraLarge)
        )

        FilledTonalButton(
            onClick = onCreateGameClick,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .heightIn(min = AppDimensions.height_button_large)
        ) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_game), modifier = Modifier.size(AppDimensions.spacing_medium))
            Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
            Text(stringResource(R.string.empty_state_no_games_action))
        }
    }
}

/**
 * Estado de erro
 */
@Composable
private fun GamesErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(AppDimensions.spacing_large),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(AppDimensions.avatar_large),
            tint = MaterialTheme.colorScheme.error
        )

        Spacer(modifier = Modifier.height(AppDimensions.spacing_large))

        Text(
            text = stringResource(R.string.error),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error
        )

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = AppDimensions.spacing_large),
            textAlign = TextAlign.Center
        )

        // Protege contra double-tap: desabilita o botão e mostra loading durante o retry
        var isRetrying by remember { mutableStateOf(false) }
        Button(
            onClick = {
                isRetrying = true
                onRetry()
            },
            enabled = !isRetrying
        ) {
            if (isRetrying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(AppDimensions.spacing_medium),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.retry), modifier = Modifier.size(AppDimensions.spacing_medium))
                Spacer(modifier = Modifier.width(AppDimensions.spacing_small))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

/**
 * Obtém cor baseada no tipo de campo
 */
private fun getFieldTypeColor(fieldType: String) = when (fieldType.lowercase()) {
    "society" -> com.futebadosparcas.ui.theme.FieldTypeColors.Society
    "futsal" -> com.futebadosparcas.ui.theme.FieldTypeColors.Futsal
    "grama", "campo" -> com.futebadosparcas.ui.theme.FieldTypeColors.Campo
    "areia" -> com.futebadosparcas.ui.theme.FieldTypeColors.Areia
    else -> com.futebadosparcas.ui.theme.FieldTypeColors.Outros
}

/**
 * Obtém cor baseada no status do jogo
 */
private fun getStatusColor(status: String) = when (status.uppercase()) {
    "OPEN" -> com.futebadosparcas.ui.theme.GameStatusColors.Scheduled
    "CONFIRMED" -> com.futebadosparcas.ui.theme.GameStatusColors.InProgress
    "SCHEDULED" -> com.futebadosparcas.ui.theme.GameStatusColors.Scheduled
    "LIVE" -> com.futebadosparcas.ui.theme.GameStatusColors.Full
    "FINISHED" -> com.futebadosparcas.ui.theme.GameStatusColors.Finished
    "CANCELLED" -> com.futebadosparcas.ui.theme.GameStatusColors.Cancelled
    else -> com.futebadosparcas.ui.theme.GameStatusColors.Finished
}

/**
 * Traduz o status do jogo para texto legível
 */
@Composable
private fun getStatusText(status: String): String = when (status.uppercase()) {
    "OPEN" -> stringResource(R.string.status_display_open)
    "CONFIRMED" -> stringResource(R.string.status_display_confirmed)
    "SCHEDULED" -> stringResource(R.string.status_display_scheduled)
    "LIVE" -> stringResource(R.string.status_display_live)
    "FINISHED" -> stringResource(R.string.status_display_finished)
    "CANCELLED" -> stringResource(R.string.status_display_cancelled)
    else -> status
}

private val gameDateTimeFormatter = object : ThreadLocal<java.text.SimpleDateFormat>() {
    override fun initialValue(): java.text.SimpleDateFormat =
        java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault())
}

/**
 * Formata data/hora do jogo sem realocar SimpleDateFormat a cada recomposição/scroll.
 */
private fun formatGameDateTime(timestamp: Long): String {
    return gameDateTimeFormatter.get()?.format(java.util.Date(timestamp)).orEmpty()
}
