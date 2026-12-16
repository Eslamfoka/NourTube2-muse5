package com.nourtube.app.iptv

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the IPTV seams to their Phase 1 (Xtream + DataStore) implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class IptvModule {

    @Binds
    abstract fun bindIptvSourceFactory(impl: XtreamIptvSourceFactory): IptvSourceFactory

    @Binds
    abstract fun bindIptvCredentialStore(impl: DataStoreIptvCredentialStore): IptvCredentialStore

    @Binds
    abstract fun bindIptvFavoritesStore(impl: DataStoreIptvFavoritesStore): IptvFavoritesStore

    @Binds
    abstract fun bindIptvParentalStore(impl: DataStoreIptvParentalStore): IptvParentalStore

    @Binds
    abstract fun bindIptvDownloadManager(impl: WorkManagerIptvDownloadManager): IptvDownloadManager

    @Binds
    abstract fun bindIptvPositionStore(impl: DataStoreIptvPositionStore): IptvPositionStore

    @Binds
    abstract fun bindIptvHistoryStore(impl: DataStoreIptvHistoryStore): IptvHistoryStore

    @Binds
    abstract fun bindIptvQualityChoiceStore(impl: DataStoreIptvQualityChoiceStore): IptvQualityChoiceStore
}
