package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.SubscriptionsFeedStore
import com.nourtube.app.library.api.WatchedEntry
import com.nourtube.app.library.api.WatchedVideosRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory stand-ins for the two v1.11.8 stores the subscription-backed view models now read,
 * shared by [SubscriptionsViewModelTest], [BrowseViewModelTest] and [NotificationsViewModelTest].
 *
 * They mirror the real implementations' observable behaviour (newest-first, deduped by id,
 * timestamp written together with the feed) rather than stubbing it out, because the view-model
 * tests are asserting things like "a watched video leaves the feed" that only mean something if the
 * fake behaves like the store.
 */
class FakeSubscriptionsFeedStore(
    initialFeed: List<Video> = emptyList(),
    initialRefreshedAt: Long = 0L,
) : SubscriptionsFeedStore {

    private val feedState = MutableStateFlow(initialFeed)
    private val refreshedAtState = MutableStateFlow(initialRefreshedAt)

    /** How many times [save] has been called -- lets tests assert a refresh was, or was not, run. */
    var saveCount = 0
        private set

    override val feed: Flow<List<Video>> = feedState.asStateFlow()
    override val lastRefreshedAtMillis: Flow<Long> = refreshedAtState.asStateFlow()

    override suspend fun save(videos: List<Video>, nowMillis: Long) {
        saveCount++
        feedState.value = videos.distinctBy { it.id }
        refreshedAtState.value = nowMillis
    }

    override suspend fun trimToWindow(nowMillis: Long, windowMs: Long) {
        val cutoff = nowMillis - windowMs
        feedState.value = feedState.value.filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
    }
}

class FakeWatchedVideosRepository(initial: List<WatchedEntry> = emptyList()) : WatchedVideosRepository {

    private val state = MutableStateFlow(initial)

    override val watched: Flow<List<WatchedEntry>> = state.asStateFlow()
    override val watchedIds: Flow<Set<String>> = state.map { entries -> entries.map { it.video.id }.toSet() }

    override suspend fun markWatched(video: Video, watchedAtMillis: Long) {
        state.value = listOf(WatchedEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
    }

    override suspend fun unmarkWatched(videoId: String) {
        state.value = state.value.filterNot { it.video.id == videoId }
    }

    override suspend fun prune(limit: Int): Int {
        val result = state.value
        if (result.size <= limit) return 0
        state.value = result.take(limit)
        return result.size - limit
    }
}

/**
 * In-memory [KidsModeSettings] for the view-model and refresher tests.
 *
 * Behaves like the real store in the one way the tests depend on: the state is *observable*, so a
 * test can flip Kids Mode mid-test and assert the feed reacts, which is exactly the transition the
 * feature has to get right. The PIN is a plain string here rather than a hash -- these tests are
 * about filtering, and `KidsModeRulesTest` already covers hashing and verification.
 */
class FakeKidsModeSettings(
    enabled: Boolean = false,
    disabled: Set<String> = emptySet(),
    private val pin: String? = null,
) : com.nourtube.app.library.api.KidsModeSettings {

    private val enabledState = MutableStateFlow(enabled)
    private val disabledState = MutableStateFlow(disabled)

    override val kidsModeEnabled: Flow<Boolean> = enabledState.asStateFlow()
    override val disabledChannelIds: Flow<Set<String>> = disabledState.asStateFlow()

    override suspend fun enable() { enabledState.value = true }

    override suspend fun disable() { enabledState.value = false }

    override suspend fun setChannelEnabled(channelId: String, enabled: Boolean) {
        disabledState.value = disabledState.value.toMutableSet().apply {
            if (enabled) remove(channelId) else add(channelId)
        }
    }

    override suspend fun setAllChannelsEnabled(allChannelIds: List<String>, enabled: Boolean) {
        disabledState.value = if (enabled) emptySet() else allChannelIds.toSet()
    }

    override fun parentPinIsSet(): Boolean = !pin.isNullOrBlank()

    override fun verifyParentPin(pin: String): Boolean = !this.pin.isNullOrBlank() && pin == this.pin
}
