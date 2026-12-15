package com.futebadosparcas.ui.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.GameWithConfirmations
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Estados semânticos para a UI de listagem de jogos
 */
sealed class GamesUiState {
    /** Carregando dados iniciais */
    object Loading : GamesUiState()

    /** Nenhum jogo encontrado */
    object Empty : GamesUiState()

    /** Jogos carregados com sucesso */
    data class Success(val games: List<GameWithConfirmations>) : GamesUiState()

    /** Erro ao carregar */
    data class Error(val message: String) : GamesUiState()
}

/**
 * ViewModel da tela de jogos
 *
 * - Carrega todos os jogos com contagem de confirmações via fluxo reativo
 * - Gerencia os estados: Loading, Empty, Success, Error e pull-to-refresh
 * - Cancela coletas anteriores antes de reiniciar (evita vazamento de coletores)
 */
class GamesViewModel(
    private val observeGames: () -> Flow<Result<List<GameWithConfirmations>>>
) : ViewModel() {

    private val _uiState = MutableStateFlow<GamesUiState>(GamesUiState.Loading)
    val uiState: StateFlow<GamesUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private var loadJob: Job? = null

    init {
        loadGames()
    }

    /**
     * Inicia ou reinicia a coleta do fluxo de jogos com contagem de confirmações.
     */
    fun loadGames(isPullRefresh: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (isPullRefresh) {
                _isRefreshing.value = true
            } else {
                _uiState.value = GamesUiState.Loading
            }
            observeGames()
                .catch { e ->
                    _isRefreshing.value = false
                    _uiState.value = GamesUiState.Error(
                        FirestoreErrorMapper.toUserMessage(e.message, "carregar os jogos")
                    )
                }
                .collect { result ->
                    _isRefreshing.value = false
                    result.fold(
                        onSuccess = { games ->
                            _uiState.value = if (games.isEmpty()) {
                                GamesUiState.Empty
                            } else {
                                GamesUiState.Success(games)
                            }
                        },
                        onFailure = { error ->
                            _uiState.value = GamesUiState.Error(
                                FirestoreErrorMapper.toUserMessage(error.message, "carregar os jogos")
                            )
                        }
                    )
                }
        }
    }

    fun refresh() = loadGames(isPullRefresh = true)

    override fun onCleared() {
        super.onCleared()
        loadJob?.cancel()
    }
}