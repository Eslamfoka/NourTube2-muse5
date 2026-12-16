package com.nourtube.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementTest {

    @Test
    fun `free entitlement has FREE tier and no features`() {
        val entitlement = Entitlement.free()

        assertEquals(VipTier.FREE, entitlement.tier)
        assertTrue(entitlement.features.isEmpty())
        assertEquals(EntitlementSource.DEBUG_FAKE, entitlement.source)
    }
}
