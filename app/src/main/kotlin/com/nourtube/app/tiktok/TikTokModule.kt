package com.nourtube.app.tiktok

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the TikTok favorites store to its DataStore implementation (Round 10). */
@Module
@InstallIn(SingletonComponent::class)
abstract class TikTokModule {
    @Binds
    abstract fun bindTikTokFavoritesStore(impl: DataStoreTikTokFavoritesStore): TikTokFavoritesStore

    @Binds
    abstract fun bindTikTokImportedStore(impl: DataStoreTikTokImportedStore): TikTokImportedStore
}
