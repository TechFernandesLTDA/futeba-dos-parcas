package com.futebadosparcas.ui.groups

import com.futebadosparcas.data.model.AndroidCashboxFilter
import com.futebadosparcas.data.repository.GroupRepository
import com.futebadosparcas.domain.model.CashboxCategory
import com.futebadosparcas.domain.model.CashboxEntry
import com.futebadosparcas.domain.model.CashboxEntryType
import com.futebadosparcas.domain.model.CashboxSummary
import com.futebadosparcas.domain.model.Group
import com.futebadosparcas.domain.repository.CashboxRepository
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("CashboxViewModel Tests")
@ExtendWith(MockLogExtension::class)
class CashboxViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var cashboxRepository: CashboxRepository
    private lateinit var groupRepository: GroupRepository
    private lateinit var summaryFlow: MutableSharedFlow<CashboxSummary>
    private lateinit var historyFlow: MutableSharedFlow<List<CashboxEntry>>
    private lateinit var viewModel: CashboxViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        cashboxRepository = mockk(relaxed = true)
        groupRepository = mockk(relaxed = true)
        summaryFlow = MutableSharedFlow(replay = 1)
        historyFlow = MutableSharedFlow(replay = 1)

        every { cashboxRepository.getSummaryFlow("group-1") } returns summaryFlow
        every { cashboxRepository.getHistoryFlow("group-1") } returns historyFlow
        coEvery { groupRepository.getGroupById("group-1") } returns Result.success(
            Group(id = "group-1", name = "Pelada")
        )
        coEvery { groupRepository.getMyRoleInGroup("group-1") } returns Result.success(null)
        coEvery { groupRepository.getCurrentUserId() } returns "user-1"
        coEvery { groupRepository.getCurrentUserName() } returns Result.success("Renan")

        viewModel = CashboxViewModel(cashboxRepository, groupRepository)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `addEntry rejeita valor zero ou negativo sem chamar repository`() = runTest(testDispatcher) {
        viewModel.loadCashbox("group-1")
        advanceUntilIdle()

        viewModel.addIncome(CashboxCategory.OTHER, 0.0, "Mensalidade")
        assertInstanceOf(CashboxActionState.Error::class.java, viewModel.actionState.value)

        viewModel.addExpense(CashboxCategory.OTHER, -50.0, "Bola")
        assertInstanceOf(CashboxActionState.Error::class.java, viewModel.actionState.value)

        coVerify(exactly = 0) { cashboxRepository.addEntry(any(), any(), any()) }
    }

    @Test
    fun `addEntry rejeita descricao em branco sem chamar repository`() = runTest(testDispatcher) {
        viewModel.loadCashbox("group-1")
        advanceUntilIdle()

        viewModel.addIncome(CashboxCategory.OTHER, 35.0, "   ")

        assertInstanceOf(CashboxActionState.Error::class.java, viewModel.actionState.value)
        coVerify(exactly = 0) { cashboxRepository.addEntry(any(), any(), any()) }
    }

    @Test
    fun `applyFilter cancela listener realtime para nao sobrescrever resultado filtrado`() =
        runTest(testDispatcher) {
            val realtimeEntry = CashboxEntry(
                id = "e-realtime",
                type = CashboxEntryType.INCOME.name,
                amount = 50.0,
                description = "Entrada geral"
            )
            val filteredEntry = CashboxEntry(
                id = "e-filtered",
                type = CashboxEntryType.EXPENSE.name,
                amount = 20.0,
                description = "Despesa filtrada"
            )
            historyFlow.emit(listOf(realtimeEntry))
            coEvery { cashboxRepository.getHistoryFiltered("group-1", any()) } returns
                Result.success(listOf(filteredEntry))

            viewModel.loadCashbox("group-1")
            advanceUntilIdle()

            viewModel.applyFilter(AndroidCashboxFilter(type = com.futebadosparcas.domain.model.CashboxEntryType.EXPENSE))
            advanceUntilIdle()

            // Emissão tardia do listener realtime NÃO deve sobrescrever o estado filtrado
            historyFlow.emit(listOf(realtimeEntry))
            advanceUntilIdle()

            val state = viewModel.historyState.value as CashboxHistoryState.Success
            val entries = state.items.filterIsInstance<CashboxListItem.Entry>().map { it.entry }
            assertEquals(listOf("e-filtered"), entries.map { it.id })
        }

    @Test
    fun `observeSummary mapeia PERMISSION_DENIED sem expor erro cru`() = runTest(testDispatcher) {
        every { cashboxRepository.getSummaryFlow("group-err") } returns flow {
            throw RuntimeException("PERMISSION_DENIED: Missing or insufficient permissions")
        }
        every { cashboxRepository.getHistoryFlow("group-err") } returns flowOf(emptyList())
        coEvery { groupRepository.getGroupById("group-err") } returns Result.success(
            Group(id = "group-err", name = "Erro")
        )
        coEvery { groupRepository.getMyRoleInGroup("group-err") } returns Result.success(null)

        viewModel.loadCashbox("group-err")
        advanceUntilIdle()

        val state = viewModel.summaryState.value as CashboxSummaryState.Error
        assertFalse(state.message.contains("PERMISSION_DENIED"))
    }
}
