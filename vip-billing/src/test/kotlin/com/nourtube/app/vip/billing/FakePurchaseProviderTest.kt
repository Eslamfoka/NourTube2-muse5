package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FakePurchaseProviderTest {

    private class FakeEntitlementWriter : EntitlementWriter {
        override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement =
            Entitlement(tier, expiresAt, source, emptySet())
    }

    @Test
    fun `purchase grants VIP instantly from a debug fake source`() = runTest {
        val provider = FakePurchaseProvider(FakeEntitlementWriter())
        val offer = provider.offers().first()

        val result = provider.purchase(offer)

        assertTrue(result is PurchaseResult.Success)
        assertEquals(VipTier.VIP, (result as PurchaseResult.Success).entitlement.tier)
        assertEquals(EntitlementSource.DEBUG_FAKE, result.entitlement.source)
    }
}
