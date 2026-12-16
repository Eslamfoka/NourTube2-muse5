package com.nourtube.app.vip.api

interface PurchaseProvider {
    suspend fun offers(): List<VipOffer>
    suspend fun purchase(offer: VipOffer): PurchaseResult
    suspend fun redeemPromoCode(code: String): PurchaseResult
}
