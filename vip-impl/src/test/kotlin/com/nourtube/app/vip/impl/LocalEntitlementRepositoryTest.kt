package com.nourtube.app.vip.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class LocalEntitlementRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newRepository() = LocalEntitlementRepository(
        PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
        ),
    )

    @Test
    fun `observe returns a fully unlocked VIP entitlement before any grant (personal-use default)`() = runTest {
        val repository = newRepository()

        val entitlement = repository.observe().first()

        assertEquals(VipTier.VIP, entitlement.tier)
        assertEquals(VipRules.featuresFor(VipTier.VIP), entitlement.features)
        assertEquals(Feature.entries.toSet(), entitlement.features)
    }

    @Test
    fun `grant persists tier, expiry, source and derived features, and observe reflects it`() = runTest {
        val repository = newRepository()
        val expiresAt = Instant.now().plusSeconds(3600)

        val granted = repository.grant(VipTier.VIP, expiresAt, EntitlementSource.PROMO_CODE)

        assertEquals(VipTier.VIP, granted.tier)
        assertEquals(expiresAt.epochSecond, granted.expiresAt?.epochSecond)
        assertEquals(EntitlementSource.PROMO_CODE, granted.source)
        assertEquals(VipRules.featuresFor(VipTier.VIP), granted.features)

        val observed = repository.observe().first()
        assertEquals(granted, observed)
    }
}
