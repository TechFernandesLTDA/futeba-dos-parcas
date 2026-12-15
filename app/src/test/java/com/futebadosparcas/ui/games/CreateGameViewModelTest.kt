package com.futebadosparcas.ui.games

import com.futebadosparcas.data.repository.AuthRepository
import com.futebadosparcas.data.repository.CreateGameDraftRepository
import com.futebadosparcas.data.repository.GameRepository
import com.futebadosparcas.data.repository.GroupRepository
import com.futebadosparcas.domain.model.Field
import com.futebadosparcas.domain.model.GameVisibility
import com.futebadosparcas.domain.model.Location
import com.futebadosparcas.domain.repository.AddressRepository
import com.futebadosparcas.domain.repository.GameTemplateRepository
import com.futebadosparcas.domain.repository.NotificationRepository
import com.futebadosparcas.domain.repository.ScheduleRepository
import com.futebadosparcas.domain.service.FieldAvailabilityService
import com.futebadosparcas.domain.service.TimeSuggestionService
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("CreateGameViewModel Tests")
@ExtendWith(MockLogExtension::class)
class CreateGameViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var gameRepository: GameRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var gameTemplateRepository: GameTemplateRepository
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var groupRepository: GroupRepository
    private lateinit var notificationRepository: NotificationRepository
    private lateinit var draftRepository: CreateGameDraftRepository
    private lateinit var timeSuggestionService: TimeSuggestionService
    private lateinit var fieldAvailabilityService: FieldAvailabilityService
    private lateinit var addressRepository: AddressRepository
    private lateinit var viewModel: CreateGameViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        gameRepository = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        gameTemplateRepository = mockk(relaxed = true)
        scheduleRepository = mockk(relaxed = true)
        groupRepository = mockk(relaxed = true)
        notificationRepository = mockk(relaxed = true)
        draftRepository = mockk(relaxed = true)
        timeSuggestionService = mockk(relaxed = true)
        fieldAvailabilityService = mockk(relaxed = true)
        addressRepository = mockk(relaxed = true)

        coEvery { authRepository.getCurrentFirebaseUser() } returns null
        coEvery { groupRepository.getValidGroupsForGame() } returns Result.success(emptyList())
        coEvery { groupRepository.getGroupById(any()) } returns Result.success(com.futebadosparcas.domain.model.Group())
        coEvery { gameRepository.checkTimeConflict(any(), any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { gameRepository.getFieldBusySlots(any(), any(), any(), any()) } returns Result.success(emptyList())
        coEvery { notificationRepository.batchCreateNotifications(any()) } returns Result.success(Unit)
        coEvery { gameTemplateRepository.getUserTemplates(any()) } returns Result.success(emptyList())
        coEvery { draftRepository.hasDraft() } returns false
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Nested
    @DisplayName("Estado Inicial")
    inner class InitialStateTests {

        @Test
        @DisplayName("Estado inicial deve ser Idle")
        fun `initial state is Idle`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            assertEquals(CreateGameUiState.Idle, viewModel.uiState.value)
        }

        @Test
        @DisplayName("currentStep inicial eh LOCATION")
        fun `initial currentStep is LOCATION`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            assertEquals(CreateGameStep.LOCATION, viewModel.currentStep.value)
        }

        @Test
        @DisplayName("selectedVisibility inicial eh GROUP_ONLY")
        fun `initial selectedVisibility is GROUP_ONLY`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            assertEquals(GameVisibility.GROUP_ONLY, viewModel.selectedVisibility.value)
        }
    }

    @Nested
    @DisplayName("Wizard Navegacao")
    inner class WizardNavigationTests {

        @Test
        @DisplayName("nextStep avanca para DETAILS")
        fun `nextStep advances to DETAILS`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.nextStep()
            assertEquals(CreateGameStep.DETAILS, viewModel.currentStep.value)
        }

        @Test
        @DisplayName("nextStep no CONFIRMATION nao avanca")
        fun `nextStep at CONFIRMATION does not advance`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.goToStep(CreateGameStep.CONFIRMATION)
            viewModel.nextStep()
            assertEquals(CreateGameStep.CONFIRMATION, viewModel.currentStep.value)
        }

        @Test
        @DisplayName("previousStep volta um passo")
        fun `previousStep goes back one step`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.goToStep(CreateGameStep.DATETIME)
            viewModel.previousStep()
            assertEquals(CreateGameStep.DETAILS, viewModel.currentStep.value)
        }

        @Test
        @DisplayName("previousStep no LOCATION nao volta")
        fun `previousStep at LOCATION does not go back`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.previousStep()
            assertEquals(CreateGameStep.LOCATION, viewModel.currentStep.value)
        }
    }

    @Nested
    @DisplayName("Selecao de Local e Quadra")
    inner class LocationAndFieldTests {

        @Test
        @DisplayName("setLocation atualiza local selecionado")
        fun `setLocation updates selected location`() {
            val location = Location(id = "loc-1", name = "Quadra do Parque", address = "Rua A, 123")
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setLocation(location)
            assertEquals(location, viewModel.selectedLocation.value)
        }

        @Test
        @DisplayName("setField atualiza quadra selecionada")
        fun `setField updates selected field`() {
            val field = Field(id = "field-1", locationId = "loc-1", name = "Quadra 1")
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setField(field)
            assertEquals(field, viewModel.selectedField.value)
        }

        @Test
        @DisplayName("setLocation limpa quadra selecionada")
        fun `setLocation clears selected field`() {
            val oldField = Field(id = "field-1", locationId = "loc-1", name = "Quadra 1")
            val newLocation = Location(id = "loc-2", name = "Outra Quadra", address = "Rua B, 456")
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setField(oldField)
            assertEquals(oldField, viewModel.selectedField.value)

            viewModel.setLocation(newLocation)
            assertNull(viewModel.selectedField.value)
        }
    }

    @Nested
    @DisplayName("Data e Horario")
    inner class DateTimeTests {

        @Test
        @DisplayName("setDate atualiza data selecionada")
        fun `setDate updates selected date`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setDate(2026, 5, 15)
            assertEquals(LocalDate.of(2026, 6, 15), viewModel.selectedDate.value)
        }

        @Test
        @DisplayName("setTime atualiza horario selecionado")
        fun `setTime updates selected time`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setTime(20, 0)
            assertEquals(LocalTime.of(20, 0), viewModel.selectedTime.value)
        }

        @Test
        @DisplayName("setEndTime atualiza horario de termino")
        fun `setEndTime updates end time`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setEndTime(22, 0)
            assertEquals(LocalTime.of(22, 0), viewModel.selectedEndTime.value)
        }
    }

    @Nested
    @DisplayName("Visibilidade e Grupo")
    inner class VisibilityAndGroupTests {

        @Test
        @DisplayName("setVisibility altera visibilidade")
        fun `setVisibility changes visibility`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setVisibility(GameVisibility.PUBLIC_OPEN)
            assertEquals(GameVisibility.PUBLIC_OPEN, viewModel.selectedVisibility.value)
        }

        @Test
        @DisplayName("selectGroup seleciona grupo")
        fun `selectGroup selects group`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.selectGroup(
                com.futebadosparcas.data.model.UserGroup(id = "grp-1", groupId = "grp-1", groupName = "Pelada")
            )
            assertNotNull(viewModel.selectedGroup.value)
            assertEquals("grp-1", viewModel.selectedGroup.value?.id)
        }
    }

    @Nested
    @DisplayName("Preco por Jogador")
    inner class PriceTests {

        @Test
        @DisplayName("updatePricePerPlayer calcula preco por jogador")
        fun `updatePricePerPlayer calculates price per player`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.updatePricePerPlayer(price = 100.0, maxPlayers = 10)
            assertEquals(10.0, viewModel.pricePerPlayer.value)
        }

        @Test
        @DisplayName("setManualPricePerPlayer define preco manual")
        fun `setManualPricePerPlayer sets manual price`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.setManualPricePerPlayer(25.0)
            assertEquals(25.0, viewModel.pricePerPlayer.value)
        }
    }

    @Nested
    @DisplayName("Goleiros e Times (#2400)")
    inner class GoalkeepersAndTeamsTests {

        private fun newViewModel() = CreateGameViewModel(
            gameRepository, authRepository, gameTemplateRepository,
            scheduleRepository, groupRepository, notificationRepository,
            draftRepository, timeSuggestionService, fieldAvailabilityService,
            addressRepository
        )

        @Test
        @DisplayName("defaults iniciais sao 3 goleiros e 2 times")
        fun `initial defaults are 3 goalkeepers and 2 teams`() {
            viewModel = newViewModel()
            assertEquals(3, viewModel.maxGoalkeepers.value)
            assertEquals(2, viewModel.numberOfTeams.value)
        }

        @Test
        @DisplayName("setMaxGoalkeepers dentro do range atualiza valor")
        fun `setMaxGoalkeepers within range updates value`() {
            viewModel = newViewModel()
            viewModel.setMaxGoalkeepers(0)
            assertEquals(0, viewModel.maxGoalkeepers.value)
            viewModel.setMaxGoalkeepers(4)
            assertEquals(4, viewModel.maxGoalkeepers.value)
        }

        @Test
        @DisplayName("setMaxGoalkeepers acima do max faz clamp para 4")
        fun `setMaxGoalkeepers above max clamps to 4`() {
            viewModel = newViewModel()
            viewModel.setMaxGoalkeepers(5)
            assertEquals(4, viewModel.maxGoalkeepers.value)
        }

        @Test
        @DisplayName("setMaxGoalkeepers abaixo do min faz clamp para 0")
        fun `setMaxGoalkeepers below min clamps to 0`() {
            viewModel = newViewModel()
            viewModel.setMaxGoalkeepers(-1)
            assertEquals(0, viewModel.maxGoalkeepers.value)
        }

        @Test
        @DisplayName("setNumberOfTeams dentro do range atualiza valor")
        fun `setNumberOfTeams within range updates value`() {
            viewModel = newViewModel()
            viewModel.setNumberOfTeams(4)
            assertEquals(4, viewModel.numberOfTeams.value)
        }

        @Test
        @DisplayName("setNumberOfTeams abaixo do min faz clamp para 2")
        fun `setNumberOfTeams below min clamps to 2`() {
            viewModel = newViewModel()
            viewModel.setNumberOfTeams(1)
            assertEquals(2, viewModel.numberOfTeams.value)
        }

        @Test
        @DisplayName("setNumberOfTeams acima do max faz clamp para 4")
        fun `setNumberOfTeams above max clamps to 4`() {
            viewModel = newViewModel()
            viewModel.setNumberOfTeams(10)
            assertEquals(4, viewModel.numberOfTeams.value)
        }
    }

    @Nested
    @DisplayName("CEP Lookup")
    inner class CepLookupTests {

        @Test
        @DisplayName("lookupCep com CEP curto nao faz nada")
        fun `lookupCep with short cep does nothing`() {
            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )

            viewModel.lookupCep("123")
            coVerify(exactly = 0) { addressRepository.getAddressByCep(any()) }
        }
    }

    @Nested
    @DisplayName("Grupos e Convocação na Criação")
    inner class GroupSelectionAndSummonTests {

        @Test
        @DisplayName("auto-seleciona o primeiro grupo valido e encerra loading ao carregar grupos")
        fun `loadGroups auto-selects first eligible group and clears loading`() = runTest {
            val grupo = com.futebadosparcas.data.model.UserGroup(
                id = "grupo-1",
                groupId = "grupo-1",
                groupName = "Clube das quintas",
                role = "OWNER",
                memberCount = 1,
                groupStatus = "ACTIVE"
            )
            coEvery { groupRepository.getValidGroupsForGame() } returns Result.success(listOf(grupo))

            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )
            advanceUntilIdle()

            assertFalse(viewModel.isGroupsLoading.value)
            assertEquals(listOf(grupo), viewModel.availableGroups.value)
            assertEquals(grupo, viewModel.selectedGroup.value)
        }

        @Test
        @DisplayName("saveGame convoca apenas outros membros e confirma o proprio dono via confirmPresence")
        fun `saveGame summons only other members and auto-confirms owner`() = runTest {
            val ownerId = "uid-owner"
            val otherId = "uid-member-2"
            val grupo = com.futebadosparcas.data.model.UserGroup(
                id = "grupo-1",
                groupId = "grupo-1",
                groupName = "Clube das quintas",
                role = "OWNER",
                memberCount = 7,
                groupStatus = "ACTIVE"
            )
            coEvery { groupRepository.getValidGroupsForGame() } returns Result.success(listOf(grupo))
            coEvery { authRepository.getCurrentUserId() } returns ownerId
            coEvery { gameRepository.createGame(any()) } answers {
                val g = firstArg<com.futebadosparcas.domain.model.Game>()
                Result.success(g.copy(id = "game-created-1"))
            }
            coEvery { gameRepository.getGameConfirmations("game-created-1") } returns Result.success(emptyList())
            coEvery { groupRepository.getGroupMembers("grupo-1") } returns Result.success(
                listOf(
                    com.futebadosparcas.data.model.GroupMember(
                        id = ownerId, userId = ownerId, userName = "Renan", role = "OWNER", status = "ACTIVE"
                    ),
                    com.futebadosparcas.data.model.GroupMember(
                        id = otherId, userId = otherId, userName = "Eduardo", role = "MEMBER", status = "ACTIVE"
                    )
                )
            )
            coEvery { gameRepository.summonPlayers(any(), any()) } returns Result.success(Unit)
            coEvery { gameRepository.confirmPresence(any(), any(), any()) } returns Result.success(
                com.futebadosparcas.domain.model.GameConfirmation(id = "game-created-1_$ownerId")
            )

            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )
            advanceUntilIdle()

            viewModel.setLocation(Location(id = "loc-1", name = "Arena"))
            viewModel.setField(Field(id = "field-1", locationId = "loc-1", name = "Quadra 1", type = "SOCIETY"))
            val targetDate = LocalDate.now().plusDays(2)
            viewModel.setDate(targetDate.year, targetDate.monthValue - 1, targetDate.dayOfMonth)
            viewModel.setTime(19, 30)
            viewModel.setEndTime(21, 0)

            viewModel.saveGame(gameId = null, ownerName = "Renan", price = 20.0, maxPlayers = 14, recurrence = "none")
            advanceUntilIdle()

            assertInstanceOf(CreateGameUiState.Success::class.java, viewModel.uiState.value)
            coVerify(exactly = 1) {
                gameRepository.summonPlayers(
                    "game-created-1",
                    match { summons -> summons.size == 1 && summons.first().userId == otherId }
                )
            }
            coVerify(exactly = 1) { gameRepository.confirmPresence("game-created-1", "FIELD", false) }
        }

        @Test
        @DisplayName("saveGame rejeita horario de termino igual ao inicio sem virar 24h")
        fun `saveGame rejects equal start and end time`() = runTest(testDispatcher) {
            val grupo = com.futebadosparcas.data.model.UserGroup(
                id = "grupo-1",
                groupId = "grupo-1",
                groupName = "Pelada de Quinta",
                role = "OWNER",
                memberCount = 7,
                groupStatus = "ACTIVE"
            )
            coEvery { groupRepository.getValidGroupsForGame() } returns Result.success(listOf(grupo))

            viewModel = CreateGameViewModel(
                gameRepository, authRepository, gameTemplateRepository,
                scheduleRepository, groupRepository, notificationRepository,
                draftRepository, timeSuggestionService, fieldAvailabilityService,
                addressRepository
            )
            advanceUntilIdle()

            viewModel.setLocation(Location(id = "loc-1", name = "Arena"))
            viewModel.setField(Field(id = "field-1", locationId = "loc-1", name = "Quadra 1", type = "SOCIETY"))
            val targetDate = LocalDate.now().plusDays(2)
            viewModel.setDate(targetDate.year, targetDate.monthValue - 1, targetDate.dayOfMonth)
            viewModel.setTime(19, 0)
            viewModel.setEndTime(19, 0)

            viewModel.saveGame(gameId = null, ownerName = "Renan", price = 20.0, maxPlayers = 14, recurrence = "none")
            advanceUntilIdle()

            val state = viewModel.uiState.value as? CreateGameUiState.Error
            assertTrue(state != null && state.message.contains("termino"))
            coVerify(exactly = 0) { gameRepository.createGame(any()) }
        }
    }
}
