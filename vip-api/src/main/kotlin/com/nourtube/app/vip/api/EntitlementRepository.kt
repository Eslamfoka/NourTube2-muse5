package com.nourtube.app.vip.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Entitlement
import kotlinx.coroutines.flow.Flow

interface EntitlementRepository {
    fun observe(): Flow<Entitlement>
    suspend fun refresh(): AppResult<Unit>
}
