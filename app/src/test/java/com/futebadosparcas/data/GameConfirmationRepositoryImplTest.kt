package com.futebadosparcas.data

import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.platform.firebase.FirebaseDataSource
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@DisplayName("GameConfirmationRepositoryImpl Tests")
@ExtendWith(MockLogExtension::class)
class GameConfirmationRepositoryImplTest {

    private lateinit var dataSource: FirebaseDataSource
    private lateinit var repository: GameConfirmationRepositoryImpl

    private val currentUser = User(id = "user-new", name = "Jogador Novo")
    private val openGame = Game(
        id = "game-1",
        status = "SCHEDULED",
        maxPlayers = 4,
        maxGoalkeepers = 1,
        date = "2099-12-31",
        time = "20:00"
    )

    @BeforeEach
    fun setup() {
        dataSource = mockk(relaxed = true)
        coEvery { dataSource.getCurrentUser() } returns Result.success(currentUser)
        coEvery { dataSource.getGameById("game-1") } returns Result.success(openGame)
        coEvery { dataSource.getGameConfirmations("game-1") } returns Result.success(emptyList())
        coEvery {
            dataSource.confirmPresence(any(), any(), any(), any(), any(), any())
        } answers {
            Result.success(
                GameConfirmation(
                    id = "game-1_user-new",
                    gameId = firstArg(),
                    userId = secondArg(),
                    position = arg(4),
                    status = "CONFIRMED"
                )
            )
        }
        repository = GameConfirmationRepositoryImpl(dataSource)
    }

    @Test
    fun `confirmPresence aceita FIELD e delega para dataSource`() = runTest {
        val result = repository.confirmPresence("game-1", "FIELD", isCasual = false)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            dataSource.confirmPresence("game-1", "user-new", "Jogador Novo", null, "FIELD", false)
        }
    }

    @Test
    fun `confirmPresence aceita LINE e delega para dataSource`() = runTest {
        val result = repository.confirmPresence("game-1", "LINE", isCasual = false)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            dataSource.confirmPresence("game-1", "user-new", "Jogador Novo", null, "LINE", false)
        }
    }

    @Test
    fun `confirmPresence contabiliza confirmacoes LINE e FIELD contra capacidade`() = runTest {
        coEvery { dataSource.getGameConfirmations("game-1") } returns Result.success(
            listOf(
                GameConfirmation(id = "1", gameId = "game-1", userId = "u1", position = "LINE", status = "CONFIRMED"),
                GameConfirmation(id = "2", gameId = "game-1", userId = "u2", position = "FIELD", status = "CONFIRMED"),
                GameConfirmation(id = "3", gameId = "game-1", userId = "u3", position = "LINE", status = "PENDING"),
                GameConfirmation(id = "4", gameId = "game-1", userId = "u4", position = "GOALKEEPER", status = "CONFIRMED")
            )
        )

        val result = repository.confirmPresence("game-1", "FIELD", isCasual = false)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Jogo lotado") == true)
        coVerify(exactly = 0) { dataSource.confirmPresence(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `confirmPresence rejeita posicao invalida`() = runTest {
        val result = repository.confirmPresence("game-1", "STRIKER", isCasual = false)

        assertTrue(result.isFailure)
        assertEquals(IllegalArgumentException::class.java, result.exceptionOrNull()?.javaClass)
        coVerify(exactly = 0) { dataSource.confirmPresence(any(), any(), any(), any(), any(), any()) }
    }
}
