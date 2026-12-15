package com.futebadosparcas.ui.weekly

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.*

data class WeeklyPlayer(
    val userId: String = "",
    val userName: String = "",
    val userPhoto: String? = null,
    val points: Int = 0,
    val goals: Int = 0,
    val assists: Int = 0,
    val mvp: Int = 0,
    val wins: Int = 0,
    val bolaMurcha: Int = 0
)

sealed class WeeklyRankingUiState {
    data object Loading : WeeklyRankingUiState()
    data class Success(val weekKey: String, val players: List<WeeklyPlayer>) : WeeklyRankingUiState()
    data object Empty : WeeklyRankingUiState()
    data class Error(val message: String) : WeeklyRankingUiState()
}

class WeeklyRankingViewModel(
    private val firestore: FirebaseFirestore
) : ViewModel() {

    private val _uiState = MutableStateFlow<WeeklyRankingUiState>(WeeklyRankingUiState.Loading)
    val uiState: StateFlow<WeeklyRankingUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.value = WeeklyRankingUiState.Loading
            try {
                val weekKey = getWeekKey()
                val doc = firestore.collection("weekly-rankings")
                    .document(weekKey)
                    .get()
                    .await()

                if (!doc.exists()) {
                    _uiState.value = WeeklyRankingUiState.Empty
                    return@launch
                }

                val rankings = doc.get("rankings") as? List<Map<String, Any>> ?: emptyList()
                val players = rankings.map { map ->
                    WeeklyPlayer(
                        userId = map["userId"] as? String ?: "",
                        userName = map["userName"] as? String ?: "Jogador",
                        userPhoto = map["userPhoto"] as? String,
                        points = (map["points"] as? Number)?.toInt() ?: 0,
                        goals = (map["goals"] as? Number)?.toInt() ?: 0,
                        assists = (map["assists"] as? Number)?.toInt() ?: 0,
                        mvp = (map["mvp"] as? Number)?.toInt() ?: 0,
                        wins = (map["wins"] as? Number)?.toInt() ?: 0,
                        bolaMurcha = (map["bolaMurcha"] as? Number)?.toInt() ?: 0
                    )
                }

                if (players.isEmpty()) {
                    _uiState.value = WeeklyRankingUiState.Empty
                } else {
                    _uiState.value = WeeklyRankingUiState.Success(weekKey, players)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = WeeklyRankingUiState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar ranking")
                )
            }
        }
    }

    /**
     * Espelha exatamente functions/src/growth/weekly-ranking.ts#getWeekKey em BRT (America/Sao_Paulo).
     */
    private fun getWeekKey(): String {
        val brtTz = TimeZone.getTimeZone("America/Sao_Paulo")
        val now = Calendar.getInstance(brtTz, Locale.US)
        val year = now.get(Calendar.YEAR)
        val dayOfYearZeroBased = now.get(Calendar.DAY_OF_YEAR) - 1
        val jan1 = Calendar.getInstance(brtTz, Locale.US).apply {
            clear()
            set(year, Calendar.JANUARY, 1)
        }
        val jan1Dow0 = jan1.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0=Dom .. 6=Sab
        val weekNum = ((dayOfYearZeroBased + jan1Dow0) / 7) + 1
        return "$year-${String.format(Locale.US, "%02d", weekNum)}"
    }

    override fun onCleared() {
        super.onCleared()
        loadJob?.cancel()
    }
}
