package com.nourtube.app.library.impl

import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.InboxStateRepository
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.PlayerPrefsRepository
import com.nourtube.app.library.api.PlaylistsRepository
import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscriptionsFeedStore
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.library.api.WatchedVideosRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class LibraryBindsModule {

    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun bindSubscriptionsRepository(impl: SubscriptionsRepositoryImpl): SubscriptionsRepository

    @Binds
    @Singleton
    abstract fun bindWatchHistoryRepository(impl: WatchHistoryRepositoryImpl): WatchHistoryRepository

    @Binds
    @Singleton
    abstract fun bindWatchLaterRepository(impl: WatchLaterRepositoryImpl): WatchLaterRepository

    @Binds
    @Singleton
    abstract fun bindLikedVideosRepository(impl: LikedVideosRepositoryImpl): LikedVideosRepository

    @Binds
    @Singleton
    abstract fun bindPlaylistsRepository(impl: PlaylistsRepositoryImpl): PlaylistsRepository

    @Binds
    @Singleton
    abstract fun bindHiddenContentRepository(impl: HiddenContentRepositoryImpl): HiddenContentRepository

    @Binds
    @Singleton
    abstract fun bindInboxStateRepository(impl: InboxStateRepositoryImpl): InboxStateRepository

    @Binds
    @Singleton
    abstract fun bindPlayerPrefsRepository(impl: PlayerPrefsRepositoryImpl): PlayerPrefsRepository

    @Binds
    @Singleton
    abstract fun bindSearchHistoryRepository(impl: SearchHistoryRepositoryImpl): SearchHistoryRepository

    @Binds
    @Singleton
    abstract fun bindWatchedVideosRepository(impl: WatchedVideosRepositoryImpl): WatchedVideosRepository

    @Binds
    @Singleton
    abstract fun bindSubscriptionsFeedStore(impl: SubscriptionsFeedStoreImpl): SubscriptionsFeedStore
}
