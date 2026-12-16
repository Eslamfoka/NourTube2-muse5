package com.nourtube.app.vip.billing

import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import com.nourtube.app.vip.api.VipOffer
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Not bound in [VipBillingModule] - available for a future debug-menu "grant VIP instantly"
 * wiring, but the production Hilt graph currently injects [PromoCodePurchaseProvider].
 */
class FakePurchaseProvider @Inject constructor(
    private val entitlementWriter: EntitlementWriter,
) : PurchaseProvider {

    override suspend fun offers(): List<VipOffer> = listOf(
        VipOffer(id = "debug-instant", title = "Debug: Instant VIP", priceLabel = "Free (debug)", durationDays = 3650),
    )

    override suspend fun purchase(offer: VipOffer): PurchaseResult {
        val expiresAt = Instant.now().plus(offer.durationDays.toLong(), ChronoUnit.DAYS)
        val entitlement = entitlementWriter.grant(VipTier.VIP, expiresAt, EntitlementSource.DEBUG_FAKE)
        return PurchaseResult.Success(entitlement)
    }

    override suspend fun redeemPromoCode(code: String): PurchaseResult =
        PurchaseResult.Failed("FakePurchaseProvider does not support promo codes")
}
