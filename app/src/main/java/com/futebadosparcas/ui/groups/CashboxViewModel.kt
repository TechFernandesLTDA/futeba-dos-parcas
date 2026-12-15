package com.futebadosparcas.ui.groups

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futebadosparcas.domain.model.CashboxCategory
import com.futebadosparcas.domain.model.CashboxEntryType
import com.futebadosparcas.domain.model.GroupMemberRole
import com.futebadosparcas.domain.repository.CashboxRepository
import com.futebadosparcas.domain.util.FirestoreErrorMapper
import com.futebadosparcas.data.repository.GroupRepository
import com.futebadosparcas.data.model.AndroidCashboxEntry
import com.futebadosparcas.data.model.AndroidCashboxSummary
import com.futebadosparcas.data.model.AndroidCashboxFilter
import com.futebadosparcas.data.model.toAndroidCashboxEntry
import com.futebadosparcas.data.model.toAndroidCashboxEntries
import com.futebadosparcas.data.model.toAndroidCashboxSummary
import com.futebadosparcas.data.model.toKmpCashboxEntry
import com.futebadosparcas.data.model.toKmpCashboxFilter
import com.futebadosparcas.data.model.createAndroidCashboxEntry
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CashboxViewModel(
    private val cashboxRepository: CashboxRepository,
    private val groupRepository: GroupRepository
) : ViewModel() {

    private val _userRole = MutableStateFlow<GroupMemberRole?>(null)
    val userRole: StateFlow<GroupMemberRole?> = _userRole

    private val _summaryState = MutableStateFlow<CashboxSummaryState>(CashboxSummaryState.Loading)
    val summaryState: StateFlow<CashboxSummaryState> = _summaryState

    private val _historyState = MutableStateFlow<CashboxHistoryState>(CashboxHistoryState.Loading)
    val historyState: StateFlow<CashboxHistoryState> = _historyState

    private val _actionState = MutableStateFlow<CashboxActionState>(CashboxActionState.Idle)
    val actionState: StateFlow<CashboxActionState> = _actionState

    private val _currentFilter = MutableStateFlow<AndroidCashboxFilter?>(null)
    val currentFilter: StateFlow<AndroidCashboxFilter?> = _currentFilter

    private val _groupName = MutableStateFlow("")
    val groupName: StateFlow<String> = _groupName

    private var currentGroupId: String? = null
    private var groupNameJob: Job? = null
    private var userRoleJob: Job? = null
    private var summaryJob: Job? = null
    private var historyJob: Job? = null
    private var actionJob: Job? = null

    fun loadCashbox(groupId: String) {
        currentGroupId = groupId
        loadUserRole(groupId)
        loadGroupName(groupId)
        observeSummary(groupId)
        observeHistory(groupId)
    }

    private fun loadGroupName(groupId: String) {
        groupNameJob?.cancel()
        groupNameJob = viewModelScope.launch {
            val group = groupRepository.getGroupById(groupId).getOrNull()
            if (group != null && group.name.isNotBlank()) {
                _groupName.value = group.name
            }
        }
    }

    private fun loadUserRole(groupId: String) {
        userRoleJob?.cancel()
        userRoleJob = viewModelScope.launch {
            val role = groupRepository.getMyRoleInGroup(groupId).getOrNull()
            _userRole.value = role?.let { GroupMemberRole.valueOf(it.name) }
        }
    }

    private fun observeSummary(groupId: String) {
        summaryJob?.cancel()
        summaryJob = cashboxRepository.getSummaryFlow(groupId)
            .onEach { kmpSummary ->
                val androidSummary = kmpSummary.toAndroidCashboxSummary()
                _summaryState.value = CashboxSummaryState.Success(androidSummary)
            }
            .catch { e ->
                _summaryState.value = CashboxSummaryState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar saldo")
                )
            }
            .launchIn(viewModelScope)
    }

    private val monthFormat = SimpleDateFormat("MMMM yyyy", Locale.forLanguageTag("pt-BR"))

    private fun observeHistory(groupId: String) {
        historyJob?.cancel()
        historyJob = cashboxRepository.getHistoryFlow(groupId)
            .onEach { kmpEntries ->
                val androidEntries = kmpEntries.toAndroidCashboxEntries()
                _historyState.value = if (androidEntries.isEmpty()) {
                    CashboxHistoryState.Empty
                } else {
                    val groupedItems = groupEntriesByMonth(androidEntries)
                    CashboxHistoryState.Success(groupedItems)
                }
            }
            .catch { e ->
                _historyState.value = CashboxHistoryState.Error(
                    FirestoreErrorMapper.toUserMessage(e.message, "Erro ao carregar histórico")
                )
            }
            .launchIn(viewModelScope)
    }

    private fun groupEntriesByMonth(entries: List<AndroidCashboxEntry>): List<CashboxListItem> {
        val result = mutableListOf<CashboxListItem>()
        val grouped = entries.groupBy { entry ->
            val date = entry.createdAt ?: entry.referenceDate
            val cal = java.util.Calendar.getInstance()
            cal.time = date
            cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            cal.time
        }

        // Sort months descending
        val sortedMonths = grouped.keys.sortedDescending()

        for (month in sortedMonths) {
            val monthTitle = monthFormat.format(month).replaceFirstChar { it.uppercase() }
            result.add(CashboxListItem.Header(monthTitle))
            
            val monthEntries = grouped[month] ?: emptyList()
            // Entries are already sorted descending by repository typically, but let's ensure
            result.addAll(monthEntries.map { CashboxListItem.Entry(it) })
        }

        return result
    }

    fun addEntry(
        type: CashboxEntryType,
        category: CashboxCategory,
        amount: Double,
        description: String,
        customCategory: String? = null,
        playerId: String? = null,
        playerName: String? = null,
        gameId: String? = null,
        referenceDate: Date = Date(),
        receiptUri: Uri? = null
    ) {
        val groupId = currentGroupId ?: return
        if (!amount.isFinite() || amount <= 0.0) {
            _actionState.value = CashboxActionState.Error("Informe um valor válido maior que zero")
            return
        }
        val trimmedDescription = description.trim()
        if (trimmedDescription.isEmpty()) {
            _actionState.value = CashboxActionState.Error("Informe uma descrição para o lançamento")
            return
        }
        if (actionJob?.isActive == true) return

        actionJob = viewModelScope.launch {
            _actionState.value = CashboxActionState.Loading

            val userId = groupRepository.getCurrentUserId() ?: run {
                _actionState.value = CashboxActionState.Error("Usuário não autenticado")
                return@launch
            }
            val userName = groupRepository.getCurrentUserName().getOrElse {
                _actionState.value = CashboxActionState.Error(
                    FirestoreErrorMapper.toUserMessage(it.message, "Erro ao obter nome do usuário")
                )
                return@launch
            }

            val androidEntry = createAndroidCashboxEntry(
                type = type.name,
                category = category.name,
                createdById = userId,
                createdByName = userName,
                customCategory = customCategory,
                amount = amount,
                description = trimmedDescription,
                playerId = playerId,
                playerName = playerName,
                gameId = gameId,
                referenceDate = referenceDate
            )

            val kmpEntry = androidEntry.toKmpCashboxEntry()
            val receiptFilePath = receiptUri?.toString()

            val result = cashboxRepository.addEntry(groupId, kmpEntry, receiptFilePath)

            result.fold(
                onSuccess = {
                    _actionState.value = CashboxActionState.Success(
                        if (type == CashboxEntryType.INCOME) "Entrada registrada" else "Saída registrada"
                    )
                },
                onFailure = { error ->
                    _actionState.value = CashboxActionState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "registrar no caixa")
                    )
                }
            )
        }
    }

    fun addIncome(
        category: CashboxCategory,
        amount: Double,
        description: String,
        playerId: String? = null,
        playerName: String? = null,
        receiptUri: Uri? = null // Added receiptUri parameter
    ) {
        addEntry(
            type = CashboxEntryType.INCOME,
            category = category,
            amount = amount,
            description = description,
            playerId = playerId,
            playerName = playerName,
            receiptUri = receiptUri // Pass receiptUri
        )
    }

    fun addExpense(
        category: CashboxCategory,
        amount: Double,
        description: String,
        gameId: String? = null,
        receiptUri: Uri? = null // Added receiptUri parameter
    ) {
        addEntry(
            type = CashboxEntryType.EXPENSE,
            category = category,
            amount = amount,
            description = description,
            gameId = gameId,
            receiptUri = receiptUri // Pass receiptUri
        )
    }

    fun deleteEntry(entryId: String) {
        val groupId = currentGroupId ?: return
        if (entryId.isBlank() || actionJob?.isActive == true) return

        actionJob = viewModelScope.launch {
            _actionState.value = CashboxActionState.Loading

            val result = cashboxRepository.deleteEntry(groupId, entryId)

            result.fold(
                onSuccess = {
                    _actionState.value = CashboxActionState.Success("Entrada removida")
                },
                onFailure = { error ->
                    _actionState.value = CashboxActionState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "remover lançamento")
                    )
                }
            )
        }
    }

    fun applyFilter(filter: AndroidCashboxFilter) {
        val groupId = currentGroupId ?: return

        // Cancela o listener em tempo real para não sobrescrever os resultados filtrados
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _currentFilter.value = filter
            _historyState.value = CashboxHistoryState.Loading

            val kmpFilter = filter.toKmpCashboxFilter()
            val result = cashboxRepository.getHistoryFiltered(groupId, kmpFilter)

            result.fold(
                onSuccess = { kmpEntries ->
                    val androidEntries = kmpEntries.toAndroidCashboxEntries()
                    _historyState.value = if (androidEntries.isEmpty()) {
                        CashboxHistoryState.Empty
                    } else {
                        val groupedItems = groupEntriesByMonth(androidEntries)
                        CashboxHistoryState.Success(groupedItems)
                    }
                },
                onFailure = { error ->
                    _historyState.value = CashboxHistoryState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "filtrar histórico do caixa")
                    )
                }
            )
        }
    }

    fun clearFilter() {
        val groupId = currentGroupId ?: return
        _currentFilter.value = null
        observeHistory(groupId)
    }

    fun filterByType(type: CashboxEntryType) {
        // AndroidCashboxFilter já usa enums domain.model
        applyFilter(AndroidCashboxFilter(type = type))
    }

    fun filterByCategory(category: CashboxCategory) {
        // AndroidCashboxFilter já usa enums domain.model
        applyFilter(AndroidCashboxFilter(category = category))
    }

    fun filterByDateRange(startDate: Date, endDate: Date) {
        applyFilter(AndroidCashboxFilter(startDate = startDate, endDate = endDate))
    }

    fun filterByPlayer(playerId: String) {
        applyFilter(AndroidCashboxFilter(playerId = playerId))
    }

    fun loadEntriesByMonth(year: Int, month: Int) {
        val groupId = currentGroupId ?: return

        // Cancela o listener em tempo real para não sobrescrever a consulta mensal
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            _historyState.value = CashboxHistoryState.Loading

            val result = cashboxRepository.getEntriesByMonth(groupId, year, month)

            result.fold(
                onSuccess = { kmpEntries ->
                    val androidEntries = kmpEntries.toAndroidCashboxEntries()
                    _historyState.value = if (androidEntries.isEmpty()) {
                        CashboxHistoryState.Empty
                    } else {
                        val groupedItems = groupEntriesByMonth(androidEntries)
                        CashboxHistoryState.Success(groupedItems)
                    }
                },
                onFailure = { error ->
                    _historyState.value = CashboxHistoryState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "carregar extrato do mês")
                    )
                }
            )
        }
    }

    fun recalculateBalance() {
        val groupId = currentGroupId ?: return
        if (actionJob?.isActive == true) return

        actionJob = viewModelScope.launch {
            _actionState.value = CashboxActionState.Loading

            val result = cashboxRepository.recalculateBalance(groupId)

            result.fold(
                onSuccess = { kmpSummary ->
                    val androidSummary = kmpSummary.toAndroidCashboxSummary()
                    val formattedBalance = androidSummary.getFormattedBalance()
                    _actionState.value = CashboxActionState.Success(
                        "Saldo recalculado: $formattedBalance"
                    )
                },
                onFailure = { error ->
                    _actionState.value = CashboxActionState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "recalcular saldo")
                    )
                }
            )
        }
    }

    fun getTotalsByCategory() {
        val groupId = currentGroupId ?: return

        viewModelScope.launch {
            val result = cashboxRepository.getHistory(groupId, limit = 1000)

            result.fold(
                onSuccess = { kmpEntries ->
                    // Calcular totais por categoria localmente
                    val totalsByCategory = mutableMapOf<CashboxCategory, Double>()
                    for (entry in kmpEntries) {
                        val category = try {
                            CashboxCategory.valueOf(entry.category)
                        } catch (e: Exception) {
                            CashboxCategory.OTHER
                        }
                        val currentAmount = totalsByCategory[category] ?: 0.0
                        // Despesas reduzem o total da categoria (#1604)
                        val delta = if (entry.type == "EXPENSE") -entry.amount else entry.amount
                        totalsByCategory[category] = currentAmount + delta
                    }
                    _actionState.value = CashboxActionState.TotalsByCategory(totalsByCategory)
                },
                onFailure = { error ->
                    _actionState.value = CashboxActionState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "calcular totais por categoria")
                    )
                }
            )
        }
    }

    fun getTotalsByPlayer() {
        val groupId = currentGroupId ?: return

        viewModelScope.launch {
            val result = cashboxRepository.getHistory(groupId, limit = 1000)

            result.fold(
                onSuccess = { kmpEntries ->
                    // Calcular totais por jogador localmente
                    val totalsByPlayer = mutableMapOf<String, Double>()
                    for (entry in kmpEntries) {
                        val playerName = entry.playerName ?: "Desconhecido"
                        val currentAmount = totalsByPlayer[playerName] ?: 0.0
                        totalsByPlayer[playerName] = currentAmount + entry.amount
                    }
                    _actionState.value = CashboxActionState.TotalsByPlayer(totalsByPlayer)
                },
                onFailure = { error ->
                    _actionState.value = CashboxActionState.Error(
                        FirestoreErrorMapper.toUserMessage(error.message, "calcular totais por jogador")
                    )
                }
            )
        }
    }

    fun resetActionState() {
        _actionState.value = CashboxActionState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        groupNameJob?.cancel()
        userRoleJob?.cancel()
        summaryJob?.cancel()
        historyJob?.cancel()
        actionJob?.cancel()
    }
}

sealed class CashboxSummaryState {
    object Loading : CashboxSummaryState()
    data class Success(val summary: AndroidCashboxSummary) : CashboxSummaryState()
    data class Error(val message: String) : CashboxSummaryState()
}

sealed class CashboxHistoryState {
    object Loading : CashboxHistoryState()
    object Empty : CashboxHistoryState()
    data class Success(val items: List<CashboxListItem>) : CashboxHistoryState()
    data class Error(val message: String) : CashboxHistoryState()
}

sealed class CashboxActionState {
    object Idle : CashboxActionState()
    object Loading : CashboxActionState()
    data class Success(val message: String) : CashboxActionState()
    data class TotalsByCategory(val totals: Map<CashboxCategory, Double>) : CashboxActionState()
    data class TotalsByPlayer(val totals: Map<String, Double>) : CashboxActionState()
    data class Error(val message: String) : CashboxActionState()
}
