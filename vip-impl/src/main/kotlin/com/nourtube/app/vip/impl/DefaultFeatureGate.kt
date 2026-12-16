package com.nourtube.app.vip.impl

import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultFeatureGate @Inject constructor(
    entitlementRepository: EntitlementRepository,
    dispatcherProvider: DispatcherProvider,
) : FeatureGate {

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    private val currentEntitlement: StateFlow<Entitlement> = entitlementRepository.observe()
        // NourTube is a personal, single-owner build: every Feature is unlocked by default, with
        // no promo code. The repository's own default (nothing persisted yet) already reflects
        // that -- see LocalEntitlementRepository/EntitlementPreferencesCodec -- but observe() may
        // not have emitted yet (e.g. the underlying DataStore's first real read is still async) by
        // the time a caller does a synchronous isUnlocked() check right after construction, such as
        // on the very first Compose frame at cold start. Seeding stateIn's placeholder with the same
        // fully unlocked entitlement (rather than Entitlement.free()) closes that race so isUnlocked
        // never reports a feature as locked before the real entitlement has had a chance to load.
        .stateIn(
            scope,
            SharingStarted.Eagerly,
            Entitlement(VipTier.VIP, null, EntitlementSource.DEBUG_FAKE, VipRules.featuresFor(VipTier.VIP)),
        )

    override fun isUnlocked(feature: Feature): Boolean =
        feature in currentEntitlement.value.features

    override fun observeUnlocked(feature: Feature): Flow<Boolean> =
        currentEntitlement.map { feature in it.features }.distinctUntilChanged()
}
