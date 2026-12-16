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

class PromoCodePurchaseProviderTest {

    private class FakeEntitlementWriter : EntitlementWriter {
        var lastTier: VipTier? = null
        var lastSource: EntitlementSource? = null

        override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement {
            lastTier = tier
            lastSource = source
            return Entitlement(tier, expiresAt, source, emptySet())
        }
    }

    @Test
    fun `redeeming a valid code grants VIP from a promo code source`() = runTest {
        val writer = FakeEntitlementWriter()
        val provider = PromoCodePurchaseProvider(writer)

        val result = provider.redeemPromoCode("NOURTUBE30")

        assertTrue(result is PurchaseResult.Success)
        assertEquals(VipTier.VIP, writer.lastTier)
        assertEquals(EntitlementSource.PROMO_CODE, writer.lastSource)
    }

    @Test
    fun `redeeming an invalid code fails without granting anything`() = runTest {
        val writer = FakeEntitlementWriter()
        val provider = PromoCodePurchaseProvider(writer)

        val result = provider.redeemPromoCode("NOT-A-REAL-CODE")

        assertTrue(result is PurchaseResult.Failed)
        assertEquals(null, writer.lastTier)
    }
}
