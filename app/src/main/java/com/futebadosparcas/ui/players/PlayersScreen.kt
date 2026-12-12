package com.futebadosparcas.ui.players

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.futebadosparcas.data.model.UserGroup
import com.futebadosparcas.domain.model.FieldType
import com.futebadosparcas.domain.model.PlayerRatingRole
import com.futebadosparcas.ui.components.CachedProfileImage
import com.futebadosparcas.ui.components.team.TeamBadgeById
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.ui.components.EmptyPlayersState
import com.futebadosparcas.ui.components.EmptySearchState
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.ExpressiveFilterChip
import com.futebadosparcas.ui.components.PlayerCardShareHelper
import com.futebadosparcas.ui.components.ShimmerPlayerCard
import com.futebadosparcas.ui.components.design.AppTopBar
import com.futebadosparcas.ui.theme.bottomBarPadding
import com.futebadosparcas.ui.theme.GamificationColors
import com.futebadosparcas.ui.theme.gamificationTextColor
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import com.futebadosparcas.R
import com.futebadosparcas.ui.theme.AppDimensions
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics

/**
 * Tela de listagem de jogadores com Jetpack Compose
 *
 * Features:
 * - SearchBar com debounce automático
 * - Filtros por tipo de campo (Society, Futsal, Campo)
 * - Ordenação (Nome, Melhor Atacante, Melhor Goleiro)
 * - Pull-to-refresh
 * - Loading com Shimmer
 * - Empty states diferenciados
 * - Grid adaptativo (responsivo para tablets)
 * - Modo comparação de jogadores
 * - Material Design 3
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayersScreen(
    viewModel: PlayersViewModel,
    onNavigateNotifications: () -> Unit,
    onNavigateGroups: () -> Unit,
    onNavigateMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Estados do ViewModel
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
    // #4596 item 5: botão de convite só para quem é dono de grupo.
    val canInvite by viewModel.canInvite.collectAsStateWithLifecycle()

    // Estados locais
    var searchQuery by remember { mutableStateOf(viewModel.currentQuery) }
    var selectedFieldType by remember { mutableStateOf(viewModel.currentFieldType) }
    var selectedSortOption by remember { mutableStateOf(viewModel.currentSortOption) }
    var isComparisonMode by remember { mutableStateOf(false) }
    var selectedPlayers by remember { mutableStateOf(setOf<String>()) }

    // Estado para PlayerCard BottomSheet
    var selectedPlayerForCard by remember { mutableStateOf<User?>(null) }
    val playerCardSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Context para compartilhamento
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val shareScope = androidx.compose.runtime.rememberCoroutineScope()

    // Estado para Snackbar
    val snackbarHostState = remember { SnackbarHostState() }

    // Estado para dialog de seleção de grupo
    var groupSelectionData by remember { mutableStateOf<Pair<List<UserGroup>, User>?>(null) }

    // Observer para eventos de convite
    LaunchedEffect(Unit) {
        viewModel.inviteEvent.collect { event ->
            when (event) {
                is InviteUiEvent.InviteSent -> {
                    snackbarHostState.showSnackbar(
                        message = resources.getString(R.string.invite_sent_success, event.userName)
                    )
                }
                is InviteUiEvent.Error -> {
                    snackbarHostState.showSnackbar(
                        message = event.message
                    )
                }
                is InviteUiEvent.ShowGroupSelection -> {
                    groupSelectionData = event.groups to event.targetUser
                }
            }
        }
    }

    // Dialog de seleção de grupo
    groupSelectionData?.let { (groups, targetUser) ->
        GroupSelectionDialog(
            groups = groups,
            onGroupSelected = { groupId ->
                viewModel.sendInvite(groupId, targetUser)
                groupSelectionData = null
            },
            onDismiss = { groupSelectionData = null }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            AppTopBar.Root(
                unreadCount = unreadCount,
                onNavigateNotifications = onNavigateNotifications,
                onNavigateGroups = onNavigateGroups,
                onNavigateMap = onNavigateMap
            )
        },
        modifier = modifier
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // SearchBar e Filtros
                PlayersSearchAndFilters(
                    searchQuery = searchQuery,
                    onSearchQueryChange = {
                        searchQuery = it
                        viewModel.searchPlayers(it)
                    },
                    selectedFieldType = selectedFieldType,
                    onFieldTypeChange = {
                        selectedFieldType = it
                        viewModel.setFieldTypeFilter(it)
                    },
                    selectedSortOption = selectedSortOption,
                    onSortOptionChange = {
                        selectedSortOption = it
                        viewModel.setSortOption(it)
                    },
                    isComparisonMode = isComparisonMode,
                    onToggleComparisonMode = {
                        isComparisonMode = !isComparisonMode
                        if (!isComparisonMode) {
                            selectedPlayers = emptySet()
                        }
                    }
                )

                // Conteúdo baseado no estado
                // Usar weight(1f) para preencher o espaço restante após os filtros
                Box(modifier = Modifier.weight(1f)) {
                    when (val state = uiState) {
                        is PlayersUiState.Loading -> {
                            // Shimmer loading
                            PlayersLoadingContent(modifier = Modifier.fillMaxSize())
                        }

                        is PlayersUiState.Empty -> {
                            // Empty state
                            if (searchQuery.isNotBlank()) {
                                EmptySearchState(
                                    query = searchQuery,
                                    onClearSearch = {
                                        searchQuery = ""
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                EmptyPlayersState(
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        is PlayersUiState.Success -> {
                            // Lista de jogadores
                            PlayersListContent(
                                players = state.players,
                                isComparisonMode = isComparisonMode,
                                showInviteButton = canInvite,
                                selectedPlayers = selectedPlayers,
                                onPlayerClick = { user ->
                                    if (isComparisonMode) {
                                        selectedPlayers = if (selectedPlayers.contains(user.id)) {
                                            selectedPlayers - user.id
                                        } else if (selectedPlayers.size < 2) {
                                            selectedPlayers + user.id
                                        } else {
                                            selectedPlayers
                                        }

                                        // Se selecionou 2, carrega comparação
                                        if (selectedPlayers.size == 2) {
                                            val users = state.players.filter { it.id in selectedPlayers }
                                            if (users.size == 2) {
                                                viewModel.loadComparisonData(users[0], users[1])
                                            }
                                        }
                                    } else {
                                        // Abre o PlayerCard BottomSheet ao clicar no jogador
                                        selectedPlayerForCard = user
                                    }
                                },
                                onInviteClick = { user ->
                                    viewModel.invitePlayer(user)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        is PlayersUiState.Error -> {
                            // Error state
                            EmptyState(
                                type = EmptyStateType.Error(
                                    title = stringResource(R.string.players_error_title),
                                    description = state.message,
                                    actionLabel = stringResource(R.string.retry),
                                    onRetry = { viewModel.loadPlayers(searchQuery) }
                                ),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            // Dialog de Comparação
            val comparisonState by viewModel.comparisonState.collectAsStateWithLifecycle()
            if (comparisonState is ComparisonUiState.Ready) {
                val readyState = comparisonState as ComparisonUiState.Ready
                ComparePlayersUiDialog(
                    user1 = readyState.user1,
                    stats1 = readyState.stats1,
                    user2 = readyState.user2,
                    stats2 = readyState.stats2,
                    onDismiss = {
                        viewModel.resetComparison()
                        selectedPlayers = emptySet()
                        isComparisonMode = false
                    }
                )
            }

            // PlayerCard BottomSheet
            val selectedPlayerStats by viewModel.selectedPlayerStats.collectAsStateWithLifecycle()

            selectedPlayerForCard?.let { player ->
                // Carregar estatísticas quando o jogador é selecionado
                LaunchedEffect(player.id) {
                    viewModel.loadPlayerStats(player.id)
                }

                ModalBottomSheet(
                    onDismissRequest = {
                        selectedPlayerForCard = null
                        viewModel.clearPlayerStats()
                    },
                    sheetState = playerCardSheetState,
                    dragHandle = { BottomSheetDefaults.DragHandle() },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    PlayerCardContent(
                        user = player,
                        stats = selectedPlayerStats,
                        onClose = {
                            selectedPlayerForCard = null
                            viewModel.clearPlayerStats()
                        },
                        onShare = {
                            PlayerCardShareHelper.shareAsImage(
                                context = context,
                                user = player,
                                stats = selectedPlayerStats,
                                scope = shareScope,
                                generatedBy = resources.getString(R.string.app_name)
                            )
                        },
                        modifier = Modifier.padding(bottom = AppDimensions.spacing_huge)
                    )
                }
            }
        }
    }
}


/**
 * Barra de busca e filtros
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayersSearchAndFilters(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    selectedFieldType: FieldType?,
    onFieldTypeChange: (FieldType?) -> Unit,
    selectedSortOption: PlayersViewModel.SortOption,
    onSortOptionChange: (PlayersViewModel.SortOption) -> Unit,
    isComparisonMode: Boolean,
    onToggleComparisonMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(AppDimensions.spacing_large),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
    ) {
        // Barra de busca
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.players_search_hint_players)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = stringResource(R.string.players_content_description_search)
                )
            },
            trailingIcon = {
                Row {
                    // Botão comparar
                    IconButton(
                        onClick = onToggleComparisonMode,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = if (isComparisonMode) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    ) {
                        Icon(
                            imageVector = if (isComparisonMode) Icons.Default.Close else Icons.Outlined.Compare,
                            contentDescription = if (isComparisonMode) stringResource(R.string.players_content_description_cancel_compare) else stringResource(R.string.players_content_description_compare)
                        )
                    }

                    // Limpar busca
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = stringResource(R.string.players_content_description_clear_search)
                            )
                        }
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = { focusManager.clearFocus() }
            ),
            shape = RoundedCornerShape(AppDimensions.radius_full)
        )

        // Mensagem de modo comparação
        AnimatedVisibility(visible = isComparisonMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(AppDimensions.radius_small),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Text(
                    text = stringResource(R.string.players_select_two),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(AppDimensions.spacing_medium)
                )
            }
        }

        // Filtros por tipo de campo
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            ExpressiveFilterChip(
                selected = selectedFieldType == null,
                onClick = { onFieldTypeChange(null) },
                label = { Text(stringResource(R.string.players_filter_all)) },
                leadingIcon = if (selectedFieldType == null) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                } else null
            )

            ExpressiveFilterChip(
                selected = selectedFieldType == FieldType.SOCIETY,
                onClick = { onFieldTypeChange(FieldType.SOCIETY) },
                label = { Text(stringResource(R.string.players_filter_society)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedFieldType == FieldType.SOCIETY) Icons.Default.Check else Icons.Default.Sports,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )

            ExpressiveFilterChip(
                selected = selectedFieldType == FieldType.FUTSAL,
                onClick = { onFieldTypeChange(FieldType.FUTSAL) },
                label = { Text(stringResource(R.string.players_filter_futsal)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedFieldType == FieldType.FUTSAL) Icons.Default.Check else Icons.Default.SportsSoccer,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )

            ExpressiveFilterChip(
                selected = selectedFieldType == FieldType.CAMPO,
                onClick = { onFieldTypeChange(FieldType.CAMPO) },
                label = { Text(stringResource(R.string.players_filter_campo)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedFieldType == FieldType.CAMPO) Icons.Default.Check else Icons.Default.Grass,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }

        // Ordenação
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
        ) {
            ExpressiveFilterChip(
                selected = selectedSortOption == PlayersViewModel.SortOption.NAME,
                onClick = { onSortOptionChange(PlayersViewModel.SortOption.NAME) },
                label = { Text(stringResource(R.string.players_sort_name)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedSortOption == PlayersViewModel.SortOption.NAME) Icons.Default.Check else Icons.Default.SortByAlpha,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )

            ExpressiveFilterChip(
                selected = selectedSortOption == PlayersViewModel.SortOption.BEST_STRIKER,
                onClick = { onSortOptionChange(PlayersViewModel.SortOption.BEST_STRIKER) },
                label = { Text(stringResource(R.string.players_sort_striker)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedSortOption == PlayersViewModel.SortOption.BEST_STRIKER) Icons.Default.Check else Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )

            ExpressiveFilterChip(
                selected = selectedSortOption == PlayersViewModel.SortOption.BEST_GK,
                onClick = { onSortOptionChange(PlayersViewModel.SortOption.BEST_GK) },
                label = { Text(stringResource(R.string.players_sort_gk)) },
                leadingIcon = {
                    Icon(
                        imageVector = if (selectedSortOption == PlayersViewModel.SortOption.BEST_GK) Icons.Default.Check else Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
    }
}

/**
 * Conteúdo de loading com shimmer
 */
@Composable
private fun PlayersLoadingContent(
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = AppDimensions.spacing_large),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small),
        contentPadding = PaddingValues(vertical = AppDimensions.spacing_large)
    ) {
        items(8) {
            ShimmerPlayerCard()
        }
    }
}

/**
 * Lista de jogadores
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PlayersListContent(
    players: List<User>,
    isComparisonMode: Boolean,
    showInviteButton: Boolean,
    selectedPlayers: Set<String>,
    onPlayerClick: (User) -> Unit,
    onInviteClick: (User) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        // SECFIX #489: adaptiveContentWidth limita 840/1040dp em tablet+
        modifier = modifier
            .fillMaxSize()
            .adaptiveContentWidth()
            .padding(horizontal = AppDimensions.spacing_large),
        verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small),
        contentPadding = PaddingValues(vertical = AppDimensions.spacing_large)
    ) {
        items(
            items = players,
            key = { it.id }
        ) { player ->
            PlayerCard(
                player = player,
                isSelected = selectedPlayers.contains(player.id),
                isComparisonMode = isComparisonMode,
                showInviteButton = showInviteButton,
                onClick = { onPlayerClick(player) },
                onInviteClick = { onInviteClick(player) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

/**
 * Card de jogador individual
 */
@Composable
private fun PlayerCard(
    player: User,
    isSelected: Boolean,
    isComparisonMode: Boolean,
    showInviteButton: Boolean,
    onClick: () -> Unit,
    onInviteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AppDimensions.height_list_item, max = 120.dp)
            .semantics(mergeDescendants = true) { }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(AppDimensions.radius_large),
        elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(AppDimensions.spacing_medium),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Avatar
            CachedProfileImage(
                photoUrl = player.photoUrl,
                userName = player.getDisplayName(),
                size = 64.dp
            )

            Spacer(modifier = Modifier.width(AppDimensions.spacing_medium))

            // Informações
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                // Nome
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = player.getDisplayName(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(AppDimensions.spacing_extraSmall))
                    TeamBadgeById(
                        teamId = player.favoriteTeam,
                        iconSize = 20
                    )
                }

                // Ratings
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_medium)
                ) {
                    PlayerRatingBadge(
                        label = stringResource(R.string.players_rating_atk),
                        rating = player.getEffectiveRating(PlayerRatingRole.STRIKER),
                        color = MaterialTheme.colorScheme.tertiary
                    )

                    PlayerRatingBadge(
                        label = stringResource(R.string.players_rating_gk),
                        rating = player.getEffectiveRating(PlayerRatingRole.GOALKEEPER),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Nível/Badge e botão de convite
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
            ) {
                // Nível
                Surface(
                    shape = RoundedCornerShape(AppDimensions.radius_small),
                    color = GamificationColors.Gold.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = stringResource(R.string.players_level_format, player.level),
                        style = MaterialTheme.typography.labelMedium,
                        color = gamificationTextColor(GamificationColors.Gold),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = AppDimensions.spacing_small, vertical = AppDimensions.spacing_extraSmall)
                    )
                }

                // Botão de convite (apenas para o dono de grupo, fora do modo comparação — #4596 item 5)
                if (!isComparisonMode && showInviteButton) {
                    IconButton(
                        onClick = onInviteClick,
                        modifier = Modifier.size(AppDimensions.icon_extraLarge)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = stringResource(R.string.players_content_description_invite),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Checkbox de seleção (modo comparação)
            if (isComparisonMode) {
                Spacer(modifier = Modifier.width(AppDimensions.spacing_small))

                Checkbox(
                    checked = isSelected,
                    onCheckedChange = null // Handled by card click
                )
            }
        }
    }
}

/**
 * Badge de rating do jogador
 */
@Composable
private fun PlayerRatingBadge(
    label: String,
    rating: Double,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppDimensions.spacing_extraSmall)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium
        )

        Surface(
            shape = RoundedCornerShape(AppDimensions.spacing_extraSmall),
            color = color.copy(alpha = 0.15f)
        ) {
            Text(
                text = String.format("%.1f", rating),
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Dialog para selecionar grupo ao convidar jogador
 */
@Composable
private fun GroupSelectionDialog(
    groups: List<UserGroup>,
    onGroupSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Groups,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.select_group_for_invite),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(AppDimensions.spacing_small)
            ) {
                items(groups, key = { it.groupId }) { group ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGroupSelected(group.groupId) },
                        shape = RoundedCornerShape(AppDimensions.radius_medium),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(AppDimensions.spacing_large),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Group,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(AppDimensions.spacing_medium))
                            Text(
                                text = group.groupName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
