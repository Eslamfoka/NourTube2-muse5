package com.nourtube.app.vip.billing

import com.nourtube.app.vip.api.PurchaseProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VipBillingModule {

    @Binds
    @Singleton
    abstract fun bindPurchaseProvider(impl: PromoCodePurchaseProvider): PurchaseProvider
}
