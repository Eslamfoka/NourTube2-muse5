package com.nourtube.app.vip.impl

import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import org.junit.Assert.assertEquals
import org.junit.Test

class VipRulesTest {

    @Test
    fun `VIP tier grants the full feature set`() {
        val features = VipRules.featuresFor(VipTier.VIP)

        assertEquals(
            setOf(
                Feature.NO_ADS,
                Feature.BACKGROUND_PLAYBACK,
                Feature.POPUP_PLAYER,
                Feature.DOWNLOADS,
                Feature.HD_DOWNLOADS,
                Feature.SCREEN_RECORD,
            ),
            features,
        )
    }

    @Test
    fun `FREE tier grants no features`() {
        assertEquals(emptySet<Feature>(), VipRules.featuresFor(VipTier.FREE))
    }
}
