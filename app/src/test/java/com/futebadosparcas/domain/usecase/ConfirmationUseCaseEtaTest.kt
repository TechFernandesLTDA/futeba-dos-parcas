package com.futebadosparcas.domain.usecase

import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.data.repository.WaitlistRepository
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.NotificationRepository
import com.futebadosparcas.domain.repository.UserRepository
import com.futebadosparcas.util.MockLogExtension
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@DisplayName("ConfirmationUseCase ETA & Root Collection Tests")
@ExtendWith(MockLogExtension::class)
class ConfirmationUseCaseEtaTest {

    private lateinit var firestore: FirebaseFirestore
    private lateinit var confirmationsCol: CollectionReference
    private lateinit var confirmationDoc: DocumentReference
    private lateinit var gameRepository: GameRepository
    private lateinit var userRepository: UserRepository
    private lateinit var useCase: ConfirmationUseCase

    @BeforeEach
    fun setup() {
        firestore = mockk(relaxed = true)
        confirmationsCol = mockk(relaxed = true)
        confirmationDoc = mockk(relaxed = true)
        userRepository = mockk(relaxed = true)

        coEvery { userRepository.getCurrentUser() } returns Result.success(
            User(id = "user-1", name = "Jogador")
        )
        every { firestore.collection("confirmations") } returns confirmationsCol
        every { confirmationsCol.document("game-1_user-1") } returns confirmationDoc
        every { confirmationDoc.update(any<Map<String, Any?>>()) } returns Tasks.forResult(null)

        gameRepository = mockk(relaxed = true)
        useCase = ConfirmationUseCase(
            gameRepository = gameRepository,
            waitlistRepository = mockk<WaitlistRepository>(relaxed = true),
            notificationRepository = mockk<NotificationRepository>(relaxed = true),
            userRepository = userRepository,
            firestore = firestore,
            functions = mockk<FirebaseFunctions>(relaxed = true)
        )
    }

    @Test
    fun `markOnTheWay atualiza colecao raiz confirmations por documentId composto`() = runTest {
        val result = useCase.markOnTheWay("game-1", 15)

        assertTrue(result.isSuccess)
        verify(exactly = 1) { firestore.collection("confirmations") }
        verify(exactly = 1) { confirmationsCol.document("game-1_user-1") }
        verify(exactly = 1) { confirmationDoc.update(match<Map<String, Any?>> { it["eta_minutes"] == 15 && it["is_on_the_way"] == true }) }
    }

    @Test
    fun `markOnTheWay e updateEta rejeitam etaMinutes fora de 0_240`() = runTest {
        assertTrue(useCase.markOnTheWay("game-1", -5).isFailure)
        assertTrue(useCase.markOnTheWay("game-1", 241).isFailure)
        assertTrue(useCase.updateEta("game-1", -1).isFailure)
        assertTrue(useCase.updateEta("game-1", 300).isFailure)

        verify(exactly = 0) { confirmationDoc.update(any<Map<String, Any?>>()) }
    }

    @Test
    fun `setManualPlayerPresence delega para callable via gameRepository`() = runTest {
        coEvery { gameRepository.setManualPlayerPresence("game-1", "user-2", true) } returns Result.success(Unit)

        val result = useCase.setManualPlayerPresence("game-1", "user-2", true)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { gameRepository.setManualPlayerPresence("game-1", "user-2", true) }
    }
}
