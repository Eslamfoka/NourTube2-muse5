package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import java.time.Instant

interface EntitlementWriter {
    suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement
}
