package com.futebadosparcas.ui.games.owner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.futebadosparcas.ui.components.design.AppTopBar
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.futebadosparcas.data.model.BlockedPlayer
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.ui.components.CachedProfileImage
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.states.LoadingState
import com.futebadosparcas.ui.components.team.TeamBadgeById
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Locale
import com.futebadosparcas.R
import androidx.compose.ui.res.stringResource
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import org.koin.compose.viewmodel.koinViewModel

/**
 * Issue #64 / Modernizacao D15 (Onda C7):
 * Rota composable com injecao do BlockedPlayersViewModel e tratamento dos 4 estados
 * (Loading, Error, Empty, Success).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedPlayersRoute(
    gameId: String,
    onNavigateBack: () -> Unit,
    viewModel: BlockedPlayersViewModel = koinViewModel()
) {
    LaunchedEffect(gameId) {
        viewModel.load(gameId)
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val successState = uiState as? BlockedPlayersUiState.Success
    val userMessage = successState?.userMessage
    LaunchedEffect(userMessage) {
        if (!userMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(userMessage)
            viewModel.clearUserMessage()
        }
    }

    when (val state = uiState) {
        is BlockedPlayersUiState.Loading -> {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.owner_blocked_players),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                        },
                        colors = AppTopBar.surfaceColors()
                    )
                }
            ) { paddingValues ->
                LoadingState(modifier = Modifier.padding(paddingValues))
            }
        }
        is BlockedPlayersUiState.Error -> {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.owner_blocked_players),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onNavigateBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                        },
                        colors = AppTopBar.surfaceColors()
                    )
                }
            ) { paddingValues ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        type = EmptyStateType.Error(
                            title = stringResource(R.string.error_generic),
                            description = state.message,
                            onRetry = { viewModel.retry() }
                        )
                    )
                }
            }
        }
        is BlockedPlayersUiState.Success -> {
            BlockedPlayersScreen(
                blockedPlayers = state.blockedPlayers,
                availablePlayers = state.availablePlayers,
                onBlockPlayer = { userId, userName, reason ->
                    viewModel.blockPlayer(userId, userName, reason)
                },
                onUnblockPlayer = { userId ->
                    viewModel.unblockPlayer(userId)
                },
                onNavigateBack = onNavigateBack,
                snackbarHostState = snackbarHostState
            )
        }
    }
}

/**
 * Issue #64: Tela para gerenciar jogadores bloqueados
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedPlayersScreen(
    blockedPlayers: List<BlockedPlayer>,
    availablePlayers: List<GameConfirmation>,
    onBlockPlayer: (String, String, String) -> Unit,
    onUnblockPlayer: (String) -> Unit,
    onNavigateBack: () -> Unit,
    snackbarHostState: SnackbarHostState? = null
) {
    var showBlockDialog by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = {
            if (snackbarHostState != null) {
                SnackbarHost(snackbarHostState)
            }
        },
        topBar = {
            TopAppBar(
                title = {
                            Text(
                                text = stringResource(R.string.owner_blocked_players),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.semantics { heading() }
                            )
                        },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { showBlockDialog = true }) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = stringResource(R.string.owner_block_player))
                    }
                },
                colors = AppTopBar.surfaceColors()
            )
        }
    ) { paddingValues ->
        if (blockedPlayers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    type = EmptyStateType.NoData(
                        title = stringResource(R.string.owner_no_blocked_players),
                        description = stringResource(R.string.owner_no_blocked_players_desc)
                    )
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .adaptiveContentWidth()
                    .padding(paddingValues),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(blockedPlayers, key = { it.userId }) { player ->
                    BlockedPlayerCard(
                        player = player,
                        onUnblock = { onUnblockPlayer(player.userId) }
                    )
                }
            }
        }
    }

    if (showBlockDialog) {
        BlockPlayerDialog(
            availablePlayers = availablePlayers,
            onDismiss = { showBlockDialog = false },
            onBlock = { userId, userName, reason ->
                onBlockPlayer(userId, userName, reason)
                showBlockDialog = false
            }
        )
    }
}

@Composable
private fun BlockedPlayerCard(
    player: BlockedPlayer,
    onUnblock: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR")) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Block,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = player.userName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(4.dp))
                TeamBadgeById(
                    teamId = null,
                    iconSize = 18
                )
            }
                if (player.reason.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.owner_block_reason, player.reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                player.blockedAt?.let { date ->
                    Text(
                        text = stringResource(
                            R.string.owner_blocked_since,
                            dateFormat.format(date)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(onClick = onUnblock) {
                Icon(
                    imageVector = Icons.Default.RemoveCircleOutline,
                    contentDescription = stringResource(R.string.owner_unblock),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun BlockPlayerDialog(
    availablePlayers: List<GameConfirmation>,
    onDismiss: () -> Unit,
    onBlock: (String, String, String) -> Unit
) {
    var selectedPlayer by remember { mutableStateOf<GameConfirmation?>(null) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.owner_block_player)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.owner_block_player_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                // Player selection
                if (availablePlayers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.owner_no_players_to_block),
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Text(
                        text = stringResource(R.string.owner_select_player),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 200.dp)
                    ) {
                        items(availablePlayers, key = { it.userId }) { player ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedPlayer?.userId == player.userId,
                                    onClick = { selectedPlayer = player }
                                )
                                CachedProfileImage(
                                    photoUrl = player.userPhoto,
                                    userName = player.userName,
                                    size = 32.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = player.getDisplayName(),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            TeamBadgeById(
                                teamId = null,
                                iconSize = 18
                            )
                        }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text(stringResource(R.string.owner_block_reason_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    selectedPlayer?.let {
                        onBlock(it.userId, it.userName, reason)
                    }
                },
                enabled = selectedPlayer != null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(R.string.owner_block))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
