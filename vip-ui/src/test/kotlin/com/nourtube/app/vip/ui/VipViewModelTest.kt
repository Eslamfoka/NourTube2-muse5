package com.nourtube.app.vip.ui

import app.cash.turbine.test
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import com.nourtube.app.vip.api.VipOffer
import com.nourtube.app.core.common.AppResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VipViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeEntitlementRepository(initial: Entitlement) : EntitlementRepository {
        val state = MutableStateFlow(initial)
        override fun observe(): Flow<Entitlement> = state
        override suspend fun refresh(): AppResult<Unit> = AppResult.Success(Unit)
    }

    private class FakePurchaseProvider(private val result: PurchaseResult) : PurchaseProvider {
        override suspend fun offers(): List<VipOffer> = emptyList()
        override suspend fun purchase(offer: VipOffer): PurchaseResult = result
        override suspend fun redeemPromoCode(code: String): PurchaseResult = result
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `entitlement reflects the repository state`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val viewModel = VipViewModel(repository, FakePurchaseProvider(PurchaseResult.Cancelled))

        viewModel.entitlement.test {
            assertEquals(VipTier.FREE, awaitItem().tier)

            repository.state.value = Entitlement.free().copy(tier = VipTier.VIP, source = EntitlementSource.PROMO_CODE)

            assertEquals(VipTier.VIP, awaitItem().tier)
        }
    }

    @Test
    fun `redeemPromoCode success emits a message event`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val granted = Entitlement.free().copy(tier = VipTier.VIP)
        val viewModel = VipViewModel(repository, FakePurchaseProvider(PurchaseResult.Success(granted)))

        viewModel.events.test {
            viewModel.redeemPromoCode("NOURTUBE30")
            val event = awaitItem()
            assertTrue(event is VipUiEvent.Message)
        }
    }
}
