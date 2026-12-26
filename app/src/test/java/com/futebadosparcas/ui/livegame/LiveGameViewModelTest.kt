package com.futebadosparcas.ui.livegame

import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.domain.model.Game
import com.futebadosparcas.domain.model.GameConfirmation
import com.futebadosparcas.domain.model.GameEvent
import com.futebadosparcas.domain.model.GameEventType
import com.futebadosparcas.domain.model.LiveClockControlResult
import com.futebadosparcas.domain.model.LiveClockStatus
import com.futebadosparcas.domain.model.LiveGamePeriod
import com.futebadosparcas.domain.model.LiveScore
import com.futebadosparcas.domain.model.Team
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.domain.repository.LiveGameRepository
import com.futebadosparcas.domain.usecase.livegame.AddGameEventUseCase
import com.futebadosparcas.domain.usecase.livegame.FinishLiveGameUseCase
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MockLogExtension::class)
class LiveGameViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var liveGameRepository: LiveGameRepository
    private lateinit var gameRepository: GameRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var viewModel: LiveGameViewModel

    private val gameFlow = MutableStateFlow(
        Result.success(Game(id = "game-1", ownerId = "owner-1", status = "LIVE"))
    )
    private val scoreFlow = MutableStateFlow<LiveScore?>(
        LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-a",
            team2Id = "team-b"
        )
    )
    private val teamsFlow = MutableStateFlow(
        Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2"))
            )
        )
    )
    private val confirmationsFlow = MutableStateFlow(
        Result.success(
            listOf(
                GameConfirmation(gameId = "game-1", userId = "p1", userName = "Um"),
                GameConfirmation(gameId = "game-1", userId = "p2", userName = "Dois")
            )
        )
    )

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        gameFlow.value = Result.success(
            Game(id = "game-1", ownerId = "owner-1", status = "LIVE")
        )
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-a",
            team2Id = "team-b"
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2"))
            )
        )
        confirmationsFlow.value = Result.success(
            listOf(
                GameConfirmation(gameId = "game-1", userId = "p1", userName = "Um"),
                GameConfirmation(gameId = "game-1", userId = "p2", userName = "Dois")
            )
        )
        liveGameRepository = mockk(relaxed = true)
        gameRepository = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)

        every { gameRepository.getGameDetailsFlow("game-1") } returns gameFlow
        every { liveGameRepository.observeLiveScore("game-1") } returns scoreFlow
        every { gameRepository.getGameTeamsFlow("game-1") } returns teamsFlow
        every { gameRepository.getGameConfirmationsFlow("game-1") } returns confirmationsFlow
        every { authRepository.getCurrentUserId() } returns "owner-1"

        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = mockk<AddGameEventUseCase>(relaxed = true),
            finishLiveGameUseCase = mockk<FinishLiveGameUseCase>(relaxed = true)
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `combina jogo placar times e confirmacoes sem refetch`() = runTest(dispatcher) {
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertInstanceOf(LiveGameUiState.Success::class.java, state)
        state as LiveGameUiState.Success
        assertEquals(listOf("p1"), state.team1Players.map { it.userId })
        assertEquals(listOf("p2"), state.team2Players.map { it.userId })
        assertEquals(true, state.isOwner)
        coVerify(exactly = 0) { gameRepository.getGameTeams(any()) }
        coVerify(exactly = 0) { gameRepository.getGameConfirmations(any()) }
    }

    @Test
    fun `co-organizador tem permissao de gerenciamento do jogo ao vivo`() = runTest(dispatcher) {
        val coOrgId = "co-organizer-1"
        gameFlow.value = Result.success(
            Game(
                id = "game-1",
                ownerId = "owner-1",
                coOrganizers = listOf(coOrgId),
                status = "LIVE"
            )
        )
        every { authRepository.getCurrentUserId() } returns coOrgId

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertInstanceOf(LiveGameUiState.Success::class.java, state)
        state as LiveGameUiState.Success
        assertEquals(true, state.isOwner)
    }

    @Test
    fun `documento de placar ausente mantem loading ate emissao real`() = runTest(dispatcher) {
        scoreFlow.value = null
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        assertInstanceOf(LiveGameUiState.Loading::class.java, viewModel.uiState.value)

        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-a",
            team2Id = "team-b"
        )
        advanceUntilIdle()

        assertInstanceOf(LiveGameUiState.Success::class.java, viewModel.uiState.value)
    }

    @Test
    fun `id de time ausente no placar produz erro em vez de fallback alfabetico`() = runTest(dispatcher) {
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-inexistente",
            team2Id = "team-b",
            team1Score = 4,
            team2Score = 1
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertInstanceOf(LiveGameUiState.Error::class.java, state)
        assertEquals(
            "Placar indisponível: times vinculados não foram encontrados.",
            (state as LiveGameUiState.Error).message
        )
    }

    @Test
    fun `mesmo time nos dois lados do placar produz erro`() = runTest(dispatcher) {
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-a",
            team2Id = "team-a",
            team1Score = 2,
            team2Score = 2
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        assertInstanceOf(LiveGameUiState.Error::class.java, viewModel.uiState.value)
    }

    @Test
    fun `rajada fora de ordem converge para o snapshot mais recente sem refetch`() = runTest(dispatcher) {
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        repeat(100) { score ->
            scoreFlow.value = LiveScore(
                id = "game-1",
                gameId = "game-1",
                team1Id = "team-b",
                team2Id = "team-a",
                team1Score = score,
                team2Score = score / 2
            )
        }
        confirmationsFlow.value = Result.success(
            confirmationsFlow.value.getOrThrow() +
                GameConfirmation(gameId = "game-1", userId = "p3", userName = "Tres")
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(
                    id = "team-a",
                    gameId = "game-1",
                    name = "A",
                    playerIds = listOf("p1")
                ),
                Team(
                    id = "team-b",
                    gameId = "game-1",
                    name = "B",
                    playerIds = listOf("p2", "p3")
                )
            )
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertEquals("team-b", state.team1.id)
        assertEquals(99, state.score.team1Score)
        assertEquals(listOf("p2", "p3"), state.team1Players.map { it.userId })
        coVerify(exactly = 0) { gameRepository.getGameTeams(any()) }
        coVerify(exactly = 0) { gameRepository.getGameConfirmations(any()) }
    }

    // ========== #3942: suporte a 2-4 times via mapa canônico `scores` ==========

    @Test
    fun `mapa scores com tres times renderiza todos na ordem com placares corretos`() = runTest(dispatcher) {
        // Backend (#3942) grava scores: {<teamId>: n} em vez de team1/team2.
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            scores = mapOf("team-a" to 2, "team-b" to 1, "team-c" to 3)
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2")),
                Team(id = "team-c", gameId = "game-1", name = "C", playerIds = listOf("p3"))
            )
        )
        confirmationsFlow.value = Result.success(
            listOf(
                GameConfirmation(gameId = "game-1", userId = "p1", userName = "Um"),
                GameConfirmation(gameId = "game-1", userId = "p2", userName = "Dois"),
                GameConfirmation(gameId = "game-1", userId = "p3", userName = "Tres")
            )
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertInstanceOf(LiveGameUiState.Success::class.java, state)
        state as LiveGameUiState.Success
        assertEquals(listOf("team-a", "team-b", "team-c"), state.teamScores.map { it.team.id })
        assertEquals(listOf(2, 1, 3), state.teamScores.map { it.score })
        assertEquals(listOf("p3"), state.teamScores[2].players.map { it.userId })
    }

    @Test
    fun `mapa scores com quatro times suporta o limite do dominio`() = runTest(dispatcher) {
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            scores = mapOf("team-a" to 0, "team-b" to 0, "team-c" to 0, "team-d" to 0)
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2")),
                Team(id = "team-c", gameId = "game-1", name = "C", playerIds = listOf("p3")),
                Team(id = "team-d", gameId = "game-1", name = "D", playerIds = listOf("p4"))
            )
        )
        confirmationsFlow.value = Result.success(
            listOf(
                GameConfirmation(gameId = "game-1", userId = "p1", userName = "Um"),
                GameConfirmation(gameId = "game-1", userId = "p2", userName = "Dois"),
                GameConfirmation(gameId = "game-1", userId = "p3", userName = "Tres"),
                GameConfirmation(gameId = "game-1", userId = "p4", userName = "Quatro")
            )
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertEquals(4, state.teamScores.size)
        assertEquals(listOf("team-a", "team-b", "team-c", "team-d"), state.teamScores.map { it.team.id })
    }

    @Test
    fun `mapa scores ignora times nao vinculados e mantem sucesso quando restam dois ou mais`() = runTest(dispatcher) {
        // team-fantasma existe no placar mas não na collection teams (doc órfão).
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            scores = mapOf("team-a" to 1, "team-fantasma" to 5, "team-b" to 2)
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2"))
            )
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertEquals(listOf("team-a", "team-b"), state.teamScores.map { it.team.id })
        assertEquals(listOf(1, 2), state.teamScores.map { it.score })
    }

    @Test
    fun `placar legado sem scores eh reconstruido a partir de team1 e team2`() = runTest(dispatcher) {
        // Doc gravado antes de #3942: sem campo `scores`. Fallback legado.
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            team1Id = "team-a",
            team1Score = 3,
            team2Id = "team-b",
            team2Score = 2
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertEquals(listOf("team-a", "team-b"), state.teamScores.map { it.team.id })
        assertEquals(listOf(3, 2), state.teamScores.map { it.score })
    }

    @Test
    fun `addGoal aceita gol de qualquer time valido em jogo de tres times`() = runTest(dispatcher) {
        val addGameEventUseCase = mockk<AddGameEventUseCase>(relaxed = true)
        coEvery { addGameEventUseCase(any()) } returns Result.success(
            GameEvent(
                id = "ev-3",
                gameId = "game-1",
                eventType = "GOAL",
                playerId = "p3",
                playerName = "Tres",
                teamId = "team-c"
            )
        )
        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = addGameEventUseCase,
            finishLiveGameUseCase = mockk<FinishLiveGameUseCase>(relaxed = true)
        )
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            scores = mapOf("team-a" to 0, "team-b" to 0, "team-c" to 0)
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2")),
                Team(id = "team-c", gameId = "game-1", name = "C", playerIds = listOf("p3"))
            )
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        // Gol do time 3 (team-c) — antes de #3942 isto era impossível de registrar.
        viewModel.addGoal("p3", "Tres", "team-c")
        advanceUntilIdle()

        coVerify(exactly = 1) {
            addGameEventUseCase(match {
                it.playerId == "p3" && it.teamId == "team-c"
            })
        }
    }

    @Test
    fun `addSave rejeita jogador fora do time selecionado e minuto negativo`() = runTest(dispatcher) {
        val addGameEventUseCase = mockk<AddGameEventUseCase>(relaxed = true)
        coEvery { addGameEventUseCase(any()) } returns Result.success(
            GameEvent(
                id = "ev-3",
                gameId = "game-1",
                eventType = "GOAL",
                playerId = "p3",
                playerName = "Tres",
                teamId = "team-c"
            )
        )
        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = addGameEventUseCase,
            finishLiveGameUseCase = mockk<FinishLiveGameUseCase>(relaxed = true)
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        // p1 pertence ao team-a, nao ao team-b
        viewModel.addSave("p1", "Um", "team-b", minute = 5)
        // Minuto negativo deve ser bloqueado mesmo no time correto
        viewModel.addSave("p1", "Um", "team-a", minute = -1)
        advanceUntilIdle()

        coVerify(exactly = 0) { addGameEventUseCase(any()) }
    }

    @Test
    fun `loadGame mapeia PERMISSION_DENIED sem expor erro tecnico cru`() = runTest(dispatcher) {
        gameFlow.value = Result.failure(RuntimeException("PERMISSION_DENIED: Missing or insufficient permissions"))

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Error
        assertFalse(state.message.contains("PERMISSION_DENIED"))
    }

    // ========== Live Game 2027: ADMIN, Espectador, Clock, OWN_GOAL, Anti-Farm & Undo ==========

    @Test
    fun `usuario ADMIN tem permissao isManager mesmo sem ser owner nem coOrganizer`() = runTest(dispatcher) {
        every { authRepository.getCurrentUserId() } returns "admin-99"
        coEvery { authRepository.getCurrentUser() } returns Result.success(
            User(id = "admin-99", name = "Admin", role = "ADMIN")
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertTrue(state.isManager)
        assertTrue(state.isOwner)
        assertTrue(state.canAddEvents)
    }

    @Test
    fun `espectador nao confirmado e nao gestor tem canAddEvents falso`() = runTest(dispatcher) {
        every { authRepository.getCurrentUserId() } returns "spectator-1"
        coEvery { authRepository.getCurrentUser() } returns Result.success(
            User(id = "spectator-1", name = "Torcedor", role = "PLAYER")
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val state = viewModel.uiState.value as LiveGameUiState.Success
        assertFalse(state.isManager)
        assertFalse(state.canAddEvents)
    }

    @Test
    fun `controlLiveGameClock atualiza serverOffsetMs para gestor e bloqueia nao gestor`() = runTest(dispatcher) {
        val localNow = 100_000L
        coEvery {
            liveGameRepository.controlLiveGameClock("game-1", "PAUSE", null, null)
        } returns Result.success(
            LiveClockControlResult(
                clockStatus = LiveClockStatus.PAUSED,
                period = LiveGamePeriod.FIRST_HALF,
                accumulatedSeconds = 320L,
                stoppageMinutes = 0,
                roundNumber = 1,
                serverNowMs = 102_500L
            )
        )
        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = mockk(relaxed = true),
            finishLiveGameUseCase = mockk(relaxed = true),
            nowEpochMsProvider = { localNow }
        )

        viewModel.loadGame("game-1")
        advanceUntilIdle()

        viewModel.togglePauseClock()
        advanceUntilIdle()

        coVerify(exactly = 1) { liveGameRepository.controlLiveGameClock("game-1", "PAUSE", null, null) }
        assertEquals(2_500L, viewModel.serverOffsetMs.value)

        // Agora com jogador comum não-gestor: deve bloquear chamada ao repositório
        every { authRepository.getCurrentUserId() } returns "p1"
        coEvery { authRepository.getCurrentUser() } returns Result.success(User(id = "p1", role = "PLAYER"))
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        viewModel.setPeriod(LiveGamePeriod.SECOND_HALF)
        advanceUntilIdle()

        coVerify(exactly = 0) { liveGameRepository.controlLiveGameClock("game-1", "SET_PERIOD", any(), any()) }
    }

    @Test
    fun `addOwnGoal resolve time adversario automaticamente em 2 times e exige selecao em 3 times`() = runTest(dispatcher) {
        val addUseCase = mockk<AddGameEventUseCase>()
        coEvery { addUseCase(any()) } answers {
            val p = firstArg<com.futebadosparcas.domain.usecase.livegame.AddGameEventParams>()
            Result.success(
                GameEvent(
                    id = "evt-og-1",
                    gameId = p.gameId,
                    eventType = p.eventType.name,
                    playerId = p.playerId,
                    teamId = p.teamId,
                    beneficiaryTeamId = p.beneficiaryTeamId,
                    minute = p.minute
                )
            )
        }
        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = addUseCase,
            finishLiveGameUseCase = mockk(relaxed = true)
        )

        // 2 times: p1 (team-a) faz gol contra -> beneficiaryTeamId automático = team-b
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        viewModel.addOwnGoal(playerId = "p1", playerName = "Um", teamId = "team-a", minute = 14)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            addUseCase(match {
                it.eventType == GameEventType.OWN_GOAL &&
                    it.playerId == "p1" &&
                    it.teamId == "team-a" &&
                    it.beneficiaryTeamId == "team-b" &&
                    it.minute == 14
            })
        }

        // 3 times sem beneficiaryTeamId: rejeita até informar o time beneficiado
        scoreFlow.value = LiveScore(
            id = "game-1",
            gameId = "game-1",
            scores = mapOf("team-a" to 0, "team-b" to 0, "team-c" to 0)
        )
        teamsFlow.value = Result.success(
            listOf(
                Team(id = "team-a", gameId = "game-1", name = "A", playerIds = listOf("p1")),
                Team(id = "team-b", gameId = "game-1", name = "B", playerIds = listOf("p2")),
                Team(id = "team-c", gameId = "game-1", name = "C", playerIds = listOf("p3"))
            )
        )
        advanceUntilIdle()

        viewModel.addOwnGoal(playerId = "p1", playerName = "Um", teamId = "team-a", beneficiaryTeamId = null, minute = 20)
        advanceUntilIdle()

        // Continua com apenas 1 chamada anterior
        coVerify(exactly = 1) { addUseCase(any()) }

        // Com beneficiaryTeamId explícito ("team-c") em 3 times: aceita
        viewModel.addOwnGoal(playerId = "p1", playerName = "Um", teamId = "team-a", beneficiaryTeamId = "team-c", minute = 20)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            addUseCase(match {
                it.eventType == GameEventType.OWN_GOAL &&
                    it.beneficiaryTeamId == "team-c"
            })
        }
    }

    @Test
    fun `filtro anti-auto-farm bloqueia auto-gol de jogador comum e undo desfaz evento em 1 toque`() = runTest(dispatcher) {
        val addUseCase = mockk<AddGameEventUseCase>()
        coEvery { addUseCase(any()) } returns Result.success(
            GameEvent(id = "evt-created-42", gameId = "game-1", eventType = "GOAL", playerId = "p2", teamId = "team-b")
        )
        coEvery { liveGameRepository.deleteGameEvent("game-1", "evt-created-42") } returns Result.success(Unit)
        every { authRepository.getCurrentUserId() } returns "p1"
        coEvery { authRepository.getCurrentUser() } returns Result.success(User(id = "p1", role = "PLAYER"))

        viewModel = LiveGameViewModel(
            liveGameRepository = liveGameRepository,
            gameRepository = gameRepository,
            authRepository = authRepository,
            addGameEventUseCase = addUseCase,
            finishLiveGameUseCase = mockk(relaxed = true)
        )
        viewModel.loadGame("game-1")
        advanceUntilIdle()

        val snackbars = mutableListOf<LiveGameSnackbarEvent>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.snackbarEvents.collect { snackbars += it }
        }

        // p1 tenta registrar gol para si mesmo -> bloqueado pelo filtro anti-auto-farm
        viewModel.addGoal(playerId = "p1", playerName = "Um", teamId = "team-a", minute = 8)
        advanceUntilIdle()
        coVerify(exactly = 0) { addUseCase(any()) }

        // p1 registra gol para outro atleta (p2 do team-b) -> permitido e emite undoEventId
        viewModel.addGoal(playerId = "p2", playerName = "Dois", teamId = "team-b", minute = 9)
        advanceUntilIdle()
        coVerify(exactly = 1) { addUseCase(any()) }
        assertEquals("evt-created-42", snackbars.last().undoEventId)

        // Undo 1-toque
        viewModel.undoGameEvent("evt-created-42")
        advanceUntilIdle()
        coVerify(exactly = 1) { liveGameRepository.deleteGameEvent("game-1", "evt-created-42") }

        collector.cancel()
    }

    @Test
    fun `computeEventMilestoneBadges identifica Dobradinha Hat-trick e Paredao`() {
        val events = listOf(
            GameEvent(id = "g1", eventType = "GOAL", playerId = "p1", createdAt = 1000L),
            GameEvent(id = "g2", eventType = "GOAL", playerId = "p1", createdAt = 2000L),
            GameEvent(id = "g3", eventType = "GOAL", playerId = "p1", createdAt = 3000L),
            GameEvent(id = "s1", eventType = "SAVE", playerId = "gk1", createdAt = 1100L),
            GameEvent(id = "s2", eventType = "SAVE", playerId = "gk1", createdAt = 1200L),
            GameEvent(id = "s3", eventType = "SAVE", playerId = "gk1", createdAt = 1300L),
            GameEvent(id = "s4", eventType = "SAVE", playerId = "gk1", createdAt = 1400L),
            GameEvent(id = "s5", eventType = "SAVE", playerId = "gk1", createdAt = 1500L),
        )

        val badges = computeEventMilestoneBadges(events)
        assertEquals(null, badges["g1"])
        assertEquals(EventMilestoneBadge.BRACE, badges["g2"])
        assertEquals(EventMilestoneBadge.HAT_TRICK, badges["g3"])
        assertEquals(null, badges["s4"])
        assertEquals(EventMilestoneBadge.WALL, badges["s5"])
    }

    @Test
    fun `emite eventos tateis corretos para gol gol contra defesa cartoes e desfazer`() {
        assertEquals(
            com.futebadosparcas.util.PeladaHapticEvent.GOAL,
            LiveGameViewModel.resolveHapticEventForGameEvent(GameEventType.GOAL)
        )
        assertEquals(
            com.futebadosparcas.util.PeladaHapticEvent.OWN_GOAL,
            LiveGameViewModel.resolveHapticEventForGameEvent(GameEventType.OWN_GOAL)
        )
        assertEquals(
            com.futebadosparcas.util.PeladaHapticEvent.SAVE,
            LiveGameViewModel.resolveHapticEventForGameEvent(GameEventType.SAVE)
        )
        assertEquals(
            com.futebadosparcas.util.PeladaHapticEvent.YELLOW_CARD,
            LiveGameViewModel.resolveHapticEventForGameEvent(GameEventType.YELLOW_CARD)
        )
        assertEquals(
            com.futebadosparcas.util.PeladaHapticEvent.RED_CARD,
            LiveGameViewModel.resolveHapticEventForGameEvent(GameEventType.RED_CARD)
        )
    }
}
