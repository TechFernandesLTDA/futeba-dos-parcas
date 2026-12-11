package com.futebadosparcas.ui.main

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("ReviewEvents")
class ReviewEventsTest {

    @Test
    fun `ignora eventId em branco e entrega id valido aparado`() = runTest {
        val received = mutableListOf<ReviewEvents.SuccessMoment>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            received += ReviewEvents.events.first()
        }

        ReviewEvents.emitSuccessMoment("   ")
        assertTrue(received.isEmpty())

        ReviewEvents.emitSuccessMoment(" game_123 ", positiveMoment = true)
        assertEquals(listOf(ReviewEvents.SuccessMoment("game_123", true)), received)
        job.cancel()
    }
}
