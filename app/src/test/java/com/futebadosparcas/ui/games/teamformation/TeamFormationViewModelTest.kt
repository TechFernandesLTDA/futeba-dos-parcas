package com.futebadosparcas.ui.games.teamformation

import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.model.ConfirmationStatus
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.util.MockLogExtension
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("TeamFormationViewModel Tests")
@ExtendWith(MockLogExtension::class)
class TeamFormationViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var gameRepository: GameRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var savedFormationRepository: SavedFormationRepository
    private lateinit var firestore: FirebaseFirestore
    private lateinit var viewModel: TeamFormationViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
        gameRepository = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        savedFormationRepository = mockk(relaxed = true)
        firestore = mockk(relaxed = true)

        val usersCol = mockk<CollectionReference>(relaxed = true)
        val userDoc = mockk<DocumentReference>(relaxed = true)
        val userSnap = mockk<DocumentSnapshot>(relaxed = true)
        every { firestore.collection("users") } returns usersCol
        every { usersCol.document(any()) } returns userDoc
        every { userDoc.get() } returns Tasks.forResult(userSnap)
        every { userSnap.exists() } returns false

        val confirmations = listOf(
            GameConfirmation(
                id = "g1_u1",
                gameId = "g1",
                userId = "u1",
                userName = "Jogador 1",
                position = "FIELD",
                status = ConfirmationStatus.CONFIRMED.name
            ),
            GameConfirmation(
                id = "g1_u2",
                gameId = "g1",
                userId = "u2",
                userName = "Jogador 2",
                position = "FIELD",
                status = ConfirmationStatus.CONFIRMED.name
            )
        )
        coEvery { gameRepository.getGameConfirmations("g1") } returns Result.success(confirmations)
        coEvery { gameRepository.getGameTeams("g1") } returns Result.success(emptyList())
        every { authRepository.getCurrentUserId() } returns "u1"
        coEvery { savedFormationRepository.getSavedFormations("u1") } returns Result.success(emptyList())

        viewModel = TeamFormationViewModel(
            gameRepository = gameRepository,
            authRepository = authRepository,
            savedFormationRepository = savedFormationRepository,
            firestore = firestore
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun loadAndAssignTwoPlayers() {
        viewModel.loadGame("g1")
    }

    @Test
    fun `confirmTeams reutiliza IDs gerados em generateTeams ao chamar updateTeams`() =
        runTest(dispatcher) {
            loadAndAssignTwoPlayers()
            advanceUntilIdle()
            assertInstanceOf(TeamFormationUiState.Ready::class.java, viewModel.uiState.value)

            viewModel.movePlayerToTeam("u1", 0)
            viewModel.movePlayerToTeam("u2", 1)

            val generated = listOf(
                Team(id = "gen-team-1", gameId = "g1", name = "Time 1", playerIds = emptyList()),
                Team(id = "gen-team-2", gameId = "g1", name = "Time 2", playerIds = emptyList())
            )
            coEvery { gameRepository.clearGameTeams("g1") } returns Result.success(Unit)
            coEvery { gameRepository.generateTeams("g1", 2, false) } returns Result.success(generated)
            coEvery { gameRepository.updateTeams(any()) } returns Result.success(Unit)

            viewModel.confirmTeams()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                gameRepository.updateTeams(match { teams ->
                    teams.size == 2 &&
                        teams[0].id == "gen-team-1" &&
                        teams[0].playerIds == listOf("u1") &&
                        teams[1].id == "gen-team-2" &&
                        teams[1].playerIds == listOf("u2")
                })
            }
            val ready = viewModel.uiState.value as TeamFormationUiState.Ready
            assertEquals("Times confirmados com sucesso", ready.userMessage)
        }

    @Test
    fun `confirmTeams quando updateTeams falha informa erro sanitizado e nao sucesso`() =
        runTest(dispatcher) {
            loadAndAssignTwoPlayers()
            advanceUntilIdle()
            viewModel.movePlayerToTeam("u1", 0)
            viewModel.movePlayerToTeam("u2", 1)

            val generated = listOf(
                Team(id = "gen-team-1", gameId = "g1", name = "Time 1"),
                Team(id = "gen-team-2", gameId = "g1", name = "Time 2")
            )
            coEvery { gameRepository.clearGameTeams("g1") } returns Result.success(Unit)
            coEvery { gameRepository.generateTeams("g1", 2, false) } returns Result.success(generated)
            coEvery { gameRepository.updateTeams(any()) } returns
                Result.failure(RuntimeException("PERMISSION_DENIED: Missing permissions"))

            viewModel.confirmTeams()
            advanceUntilIdle()

            val ready = viewModel.uiState.value as TeamFormationUiState.Ready
            val msg = ready.userMessage.orEmpty()
            assertTrue(msg.isNotBlank())
            assertFalse(msg.contains("Times confirmados com sucesso"))
            assertFalse(msg.contains("PERMISSION_DENIED"))
        }

    @Test
    fun `saveFormation rejeita nome em branco sem chamar repository`() = runTest(dispatcher) {
        loadAndAssignTwoPlayers()
        advanceUntilIdle()
        viewModel.movePlayerToTeam("u1", 0)
        viewModel.movePlayerToTeam("u2", 1)

        viewModel.saveFormation("   ")
        advanceUntilIdle()

        coVerify(exactly = 0) { savedFormationRepository.saveFormation(any()) }
    }
}
