package com.nourtube.app.vip.api

import com.nourtube.app.core.model.Entitlement

sealed class PurchaseResult {
    data class Success(val entitlement: Entitlement) : PurchaseResult()
    object Cancelled : PurchaseResult()
    data class Failed(val reason: String) : PurchaseResult()
}
