package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Feature
import kotlinx.coroutines.flow.Flow

interface FeatureGate {
    fun isUnlocked(feature: Feature): Boolean
    fun observeUnlocked(feature: Feature): Flow<Boolean>
}
