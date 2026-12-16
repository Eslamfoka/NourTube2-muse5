package com.nourtube.app.vip.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.EntitlementSource
import com.nourtube.app.core.model.VipTier
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.EntitlementWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalEntitlementRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : EntitlementRepository, EntitlementWriter {

    override fun observe(): Flow<Entitlement> = dataStore.data.map { it.toEntitlement() }

    override suspend fun refresh(): AppResult<Unit> = try {
        dataStore.data.first()
        AppResult.Success(Unit)
    } catch (e: IOException) {
        AppResult.Failure(AppError("Failed to read local entitlement", e))
    }

    override suspend fun grant(tier: VipTier, expiresAt: Instant?, source: EntitlementSource): Entitlement {
        // Persisted storage only retains second-level precision (see EntitlementPreferencesCodec),
        // so the returned entitlement is truncated to match what a subsequent observe() will yield.
        val storedExpiresAt = expiresAt?.let { Instant.ofEpochSecond(it.epochSecond) }
        val entitlement = Entitlement(tier, storedExpiresAt, source, VipRules.featuresFor(tier))
        dataStore.edit { prefs -> prefs.fromEntitlement(entitlement) }
        return entitlement
    }
}
