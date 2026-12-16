package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.SubscriptionsFeedStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_FEED = stringPreferencesKey("subscriptions_feed_json")
internal val KEY_FEED_REFRESHED_AT = longPreferencesKey("subscriptions_feed_refreshed_at")

@Singleton
class SubscriptionsFeedStoreImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : SubscriptionsFeedStore {

    override val feed: Flow<List<Video>> = dataStore.data.map { prefs ->
        decodeVideoList(prefs[KEY_FEED]).map { it.toVideo() }
    }

    override val lastRefreshedAtMillis: Flow<Long> = dataStore.data.map { prefs ->
        prefs[KEY_FEED_REFRESHED_AT] ?: 0L
    }

    /**
     * Both keys are written in **one** `edit`, so the feed and the timestamp that describes it can
     * never disagree. Two separate writes could be interrupted between them, leaving a fresh
     * timestamp over a stale feed -- which would suppress refreshes for ten minutes with the wrong
     * content on screen.
     */
    override suspend fun save(videos: List<Video>, nowMillis: Long) {
        val stored = videos.distinctBy { it.id }.map { StoredVideo.fromVideo(it) }
        dataStore.edit { prefs ->
            prefs[KEY_FEED] = encodeVideoList(stored)
            prefs[KEY_FEED_REFRESHED_AT] = nowMillis
        }
    }

    /**
     * Deliberately does **not** touch [KEY_FEED_REFRESHED_AT]: trimming is not a refresh, and
     * stamping it here would tell the app the feed had just been re-fetched when it had only been
     * pruned.
     */
    override suspend fun trimToWindow(nowMillis: Long, windowMs: Long) {
        val cutoff = nowMillis - windowMs
        dataStore.edit { prefs ->
            val kept = decodeVideoList(prefs[KEY_FEED])
                .filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
            prefs[KEY_FEED] = encodeVideoList(kept)
        }
    }
}
