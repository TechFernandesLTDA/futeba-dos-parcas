package com.futebadosparcas.ui.publicgames

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.futebadosparcas.ui.components.design.AppTopBar
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.futebadosparcas.R
import com.futebadosparcas.ui.adaptive.adaptiveContentWidth
import com.futebadosparcas.ui.components.EmptyState
import com.futebadosparcas.ui.components.EmptyStateType
import com.futebadosparcas.ui.components.states.ErrorState
import com.futebadosparcas.ui.components.states.LoadingState
import com.google.firebase.auth.FirebaseAuth
import org.koin.compose.viewmodel.koinViewModel
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PublicGamesScreen(
    viewModel: PublicGamesViewModel = koinViewModel(),
    onBackClick: () -> Unit,
    onGameClick: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val joinState by viewModel.joinState.collectAsStateWithLifecycle()
    val auth = koinInject<FirebaseAuth>()
    val userId = auth.currentUser?.uid ?: ""
    val snackbarHostState = remember { SnackbarHostState() }
    val joinedSuccessMsg = stringResource(R.string.public_games_joined_success)
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        if (uiState !is PublicGamesUiState.Loading) {
            isRefreshing = false
        }
    }

    LaunchedEffect(joinState) {
        when (val current = joinState) {
            is JoinGameState.Success -> {
                snackbarHostState.showSnackbar(joinedSuccessMsg)
                viewModel.load()
            }
            is JoinGameState.Error -> {
                snackbarHostState.showSnackbar(current.message)
            }
            else -> {}
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.public_games),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                colors = AppTopBar.surfaceColors()
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                viewModel.load()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (val state = uiState) {
                is PublicGamesUiState.Loading -> LoadingState()
                is PublicGamesUiState.Error -> ErrorState(
                    message = state.message,
                    onRetry = { viewModel.load() }
                )
                is PublicGamesUiState.Empty -> EmptyState(
                    type = EmptyStateType.NoData(
                        title = stringResource(R.string.public_games_empty),
                        description = stringResource(R.string.public_games_empty_desc)
                    )
                )
                is PublicGamesUiState.Success -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().adaptiveContentWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.games, key = { it.id }) { game ->
                            val isFull = game.playersCount >= game.maxPlayers
                            Card(
                                onClick = { onGameClick(game.id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = game.locationName.ifEmpty { stringResource(R.string.game_fallback) },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (game.locationAddress.isNotEmpty()) {
                                                Text(
                                                    text = game.locationAddress,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (isFull) {
                                            Text(
                                                text = stringResource(R.string.public_games_lotado),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        } else {
                                            Button(
                                                onClick = { viewModel.joinGame(game.id, userId) },
                                                enabled = joinState !is JoinGameState.Loading,
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(stringResource(R.string.quero_jogar))
                                            }
                                        }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        AssistChip(
                                            onClick = { onGameClick(game.id) },
                                            label = { Text(game.date) },
                                            leadingIcon = { Icon(Icons.Filled.CalendarMonth, null, Modifier.size(16.dp)) }
                                        )
                                        AssistChip(
                                            onClick = { onGameClick(game.id) },
                                            label = { Text(game.time) },
                                            leadingIcon = { Icon(Icons.Filled.Schedule, null, Modifier.size(16.dp)) }
                                        )
                                        AssistChip(
                                            onClick = { onGameClick(game.id) },
                                            label = {
                                                Text(
                                                    "${game.playersCount}/${game.maxPlayers}",
                                                    color = if (isFull)
                                                        MaterialTheme.colorScheme.error
                                                    else MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            leadingIcon = { Icon(Icons.Filled.People, null, Modifier.size(16.dp)) }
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
