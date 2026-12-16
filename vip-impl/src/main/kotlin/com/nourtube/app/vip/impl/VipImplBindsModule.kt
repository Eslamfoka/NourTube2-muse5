package com.nourtube.app.vip.impl

import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.EntitlementWriter
import com.nourtube.app.vip.api.FeatureGate
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VipImplBindsModule {

    @Binds
    @Singleton
    abstract fun bindEntitlementRepository(impl: LocalEntitlementRepository): EntitlementRepository

    @Binds
    @Singleton
    abstract fun bindEntitlementWriter(impl: LocalEntitlementRepository): EntitlementWriter

    @Binds
    @Singleton
    abstract fun bindFeatureGate(impl: DefaultFeatureGate): FeatureGate
}
