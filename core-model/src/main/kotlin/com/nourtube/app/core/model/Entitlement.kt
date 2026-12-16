package com.nourtube.app.core.model

import java.time.Instant

data class Entitlement(
    val tier: VipTier,
    val expiresAt: Instant?,
    val source: EntitlementSource,
    val features: Set<Feature>,
) {
    companion object {
        fun free(): Entitlement = Entitlement(
            tier = VipTier.FREE,
            expiresAt = null,
            source = EntitlementSource.DEBUG_FAKE,
            features = emptySet(),
        )
    }
}
