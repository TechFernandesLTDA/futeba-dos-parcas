package com.futebadosparcas.ui.game_experience

import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.util.MockLogExtension
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("VoteResultViewModel Tests")
@ExtendWith(MockLogExtension::class)
class VoteResultViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var gameRepository: GameRepository
    private lateinit var firestore: FirebaseFirestore
    private lateinit var auth: FirebaseAuth
    private lateinit var gamesCollection: CollectionReference
    private lateinit var gameDocRef: DocumentReference
    private lateinit var viewModel: VoteResultViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
        gameRepository = mockk(relaxed = true)
        firestore = mockk(relaxed = true)
        auth = mockk(relaxed = true)
        gamesCollection = mockk(relaxed = true)
        gameDocRef = mockk(relaxed = true)

        val firebaseUser = mockk<FirebaseUser>(relaxed = true)
        every { firebaseUser.uid } returns "user-1"
        every { auth.currentUser } returns firebaseUser
        every { firestore.collection("games") } returns gamesCollection
        every { gamesCollection.document("game-1") } returns gameDocRef

        val game = Game(
            id = "game-1",
            mvpId = "user-1",
            mvpVotes = 5,
            mvpTotalVotes = 6,
            votingConcludedAt = System.currentTimeMillis()
        )
        val confirmations = listOf(
            GameConfirmation(
                id = "game-1_user-1",
                gameId = "game-1",
                userId = "user-1",
                userName = "Craque",
                status = "CONFIRMED"
            )
        )
        every { gameRepository.getGameDetailsFlow("game-1") } returns flowOf(Result.success(game))
        every { gameRepository.getGameConfirmationsFlow("game-1") } returns flowOf(Result.success(confirmations))

        viewModel = VoteResultViewModel(gameRepository, firestore, auth)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `toggleVoteResultReaction em falha preserva podio Success e emite mensagem mapeada`() =
        runTest(dispatcher) {
            every { gameDocRef.update(any<Map<String, Any>>()) } returns
                Tasks.forException(RuntimeException("PERMISSION_DENIED: Missing or insufficient permissions"))

            viewModel.loadResults("game-1")
            advanceUntilIdle()
            assertInstanceOf(VoteResultUiState.Success::class.java, viewModel.uiState.value)

            val messageDeferred = async { viewModel.userMessage.first() }
            viewModel.toggleVoteResultReaction("game-1", "🔥")
            advanceUntilIdle()

            assertInstanceOf(VoteResultUiState.Success::class.java, viewModel.uiState.value)
            val msg = messageDeferred.await()
            assertTrue(msg.isNotBlank())
            assertFalse(msg.contains("PERMISSION_DENIED"))
        }
}
