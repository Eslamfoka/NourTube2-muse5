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

class PromoCodePurchaseProvider @Inject constructor(
    private val entitlementWriter: EntitlementWriter,
) : PurchaseProvider {

    override suspend fun offers(): List<VipOffer> = emptyList()

    override suspend fun purchase(offer: VipOffer): PurchaseResult =
        PurchaseResult.Failed("Direct purchase is not supported yet; redeem a promo code instead")

    override suspend fun redeemPromoCode(code: String): PurchaseResult {
        val durationDays = VALID_CODES[code.uppercase()]
            ?: return PurchaseResult.Failed("Invalid promo code")
        val expiresAt = Instant.now().plus(durationDays.toLong(), ChronoUnit.DAYS)
        val entitlement = entitlementWriter.grant(VipTier.VIP, expiresAt, EntitlementSource.PROMO_CODE)
        return PurchaseResult.Success(entitlement)
    }

    companion object {
        private val VALID_CODES = mapOf(
            "NOURTUBE30" to 30,
            "NOURTUBE365" to 365,
        )
    }
}
