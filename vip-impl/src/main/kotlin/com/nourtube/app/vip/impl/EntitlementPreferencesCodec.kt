package com.nourtube.app.vip.impl

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.VipTier
import java.time.Instant

private val KEY_TIER = stringPreferencesKey("vip_tier")
private val KEY_EXPIRES_AT = longPreferencesKey("vip_expires_at")
private val KEY_SOURCE = stringPreferencesKey("vip_source")
private val KEY_FEATURES = stringPreferencesKey("vip_features")

internal fun Preferences.toEntitlement(): Entitlement {
    val storedTier = this[KEY_TIER]?.let { VipTier.valueOf(it) }
        // NourTube is built for personal, single-owner use: nothing has been persisted yet
        // (first launch, or a cleared DataStore) means the owner, not a locked-out free user.
        // Default to a fully unlocked VIP entitlement instead of FREE so every Feature is
        // available with no promo code. See LocalEntitlementRepositoryTest for the contract.
        ?: return Entitlement(VipTier.VIP, null, EntitlementSource.DEBUG_FAKE, VipRules.featuresFor(VipTier.VIP))
    val expiresAt = this[KEY_EXPIRES_AT]?.let { Instant.ofEpochSecond(it) }
    val source = this[KEY_SOURCE]?.let { EntitlementSource.valueOf(it) } ?: EntitlementSource.DEBUG_FAKE
    val features = this[KEY_FEATURES]
        ?.split(",")
        ?.filter { it.isNotBlank() }
        ?.map { Feature.valueOf(it) }
        ?.toSet()
        ?: emptySet()
    return Entitlement(storedTier, expiresAt, source, features)
}

internal fun MutablePreferences.fromEntitlement(entitlement: Entitlement) {
    this[KEY_TIER] = entitlement.tier.name
    val expiresAt = entitlement.expiresAt
    if (expiresAt != null) {
        this[KEY_EXPIRES_AT] = expiresAt.epochSecond
    } else {
        remove(KEY_EXPIRES_AT)
    }
    this[KEY_SOURCE] = entitlement.source.name
    this[KEY_FEATURES] = entitlement.features.joinToString(",") { it.name }
}
