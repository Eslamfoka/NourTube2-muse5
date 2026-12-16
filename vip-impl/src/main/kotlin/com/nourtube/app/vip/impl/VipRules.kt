package com.nourtube.app.vip.impl

import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier

internal object VipRules {
    fun featuresFor(tier: VipTier): Set<Feature> = when (tier) {
        VipTier.FREE -> emptySet()
        VipTier.VIP -> setOf(
            Feature.NO_ADS,
            Feature.BACKGROUND_PLAYBACK,
            Feature.POPUP_PLAYER,
            Feature.DOWNLOADS,
            Feature.HD_DOWNLOADS,
            Feature.SCREEN_RECORD,
        )
    }
}
