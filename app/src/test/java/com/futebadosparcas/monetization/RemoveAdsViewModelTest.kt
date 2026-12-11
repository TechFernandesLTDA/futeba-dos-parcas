package com.futebadosparcas.monetization

import com.futebadosparcas.R
import com.futebadosparcas.domain.monetization.AdsState
import com.futebadosparcas.domain.monetization.AdsStateStore
import com.futebadosparcas.domain.monetization.StoreAnswer
import com.futebadosparcas.domain.monetization.StorePurchase
import com.futebadosparcas.domain.monetization.StorePurchaseState
import com.futebadosparcas.domain.monetization.MonetizationConfig
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private class FakeAdsStateStore : AdsStateStore {
    val map = mutableMapOf<String, Boolean>()
    override fun getBoolean(key: String): Boolean = map[key] ?: false
    override fun putBoolean(key: String, value: Boolean) {
        map[key] = value
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("RemoveAdsViewModel")
@ExtendWith(MockLogExtension::class)
class RemoveAdsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var billing: PlayBillingManager
    private lateinit var adsController: AdsController
    private lateinit var adsState: AdsState
    private lateinit var purchaseEvents: MutableSharedFlow<PurchaseEvent>

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        purchaseEvents = MutableSharedFlow(extraBufferCapacity = 8)
        billing = mockk(relaxed = true)
        adsController = mockk(relaxed = true)
        adsState = AdsState(FakeAdsStateStore())
        every { billing.purchaseEvents } returns purchaseEvents
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `retryLoadOffer recupera preco apos falha inicial`() = runTest {
        coEvery { billing.loadOffer() } returnsMany listOf(null, SubscriptionOffer("R$ 9,99"))

        val vm = RemoveAdsViewModel(billing, adsController, adsState)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.loading)
        assertNull(vm.uiState.value.price)

        vm.retryLoadOffer()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.loading)
        assertEquals("R$ 9,99", vm.uiState.value.price)
    }

    @Test
    fun `restore atualiza entitlement e mostra feedback correspondente`() = runTest {
        coEvery { billing.loadOffer() } returns SubscriptionOffer("R$ 9,99")
        coEvery { billing.queryEntitlement() } returnsMany listOf(
            StoreAnswer.Unavailable,
            StoreAnswer.Answered(emptyList()),
            StoreAnswer.Answered(
                listOf(
                    StorePurchase(
                        productId = MonetizationConfig.PRODUCT_ID_SEM_ANUNCIOS_ANUAL,
                        state = StorePurchaseState.PURCHASED,
                    )
                )
            ),
        )

        val vm = RemoveAdsViewModel(billing, adsController, adsState)
        advanceUntilIdle()

        vm.restore()
        advanceUntilIdle()
        assertEquals(R.string.remove_ads_msg_unavailable, vm.uiState.value.messageResId)
        assertFalse(vm.uiState.value.adsFree)

        vm.restore()
        advanceUntilIdle()
        assertEquals(R.string.remove_ads_msg_nothing_to_restore, vm.uiState.value.messageResId)
        assertFalse(vm.uiState.value.adsFree)

        vm.restore()
        advanceUntilIdle()
        assertEquals(R.string.remove_ads_msg_restored, vm.uiState.value.messageResId)
        assertTrue(vm.uiState.value.adsFree)
        verify(atLeast = 3) { adsController.onEntitlementChanged() }
    }

    @Test
    fun `purchaseEvents atualizam estado de compra`() = runTest {
        coEvery { billing.loadOffer() } returns SubscriptionOffer("R$ 9,99")
        val vm = RemoveAdsViewModel(billing, adsController, adsState)
        advanceUntilIdle()

        purchaseEvents.tryEmit(PurchaseEvent.Pending)
        advanceUntilIdle()
        assertEquals(R.string.remove_ads_msg_pending, vm.uiState.value.messageResId)
        assertFalse(vm.uiState.value.adsFree)

        purchaseEvents.tryEmit(PurchaseEvent.Completed)
        advanceUntilIdle()
        assertEquals(R.string.remove_ads_msg_done, vm.uiState.value.messageResId)
        assertTrue(vm.uiState.value.adsFree)
    }
}
