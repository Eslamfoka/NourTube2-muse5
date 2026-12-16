package com.nourtube.app.library.api

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface ProfileRepository {
    val profile: Flow<UserProfile?>            // null => onboarding not completed
    suspend fun save(profile: UserProfile)
}

interface SubscriptionsRepository {
    val subscriptions: Flow<List<SubscribedChannel>>   // newest-subscribed first
    suspend fun subscribe(channel: SubscribedChannel)  // idempotent by channelId

    /**
     * Batch [subscribe]: writes every channel in [channels] in a single underlying storage
     * write, so callers importing many channels at once (e.g. a Google Takeout import) trigger
     * exactly one downstream emission on [subscriptions] instead of one per channel -- avoiding
     * an O(n) (or, combined with a reactive collector that re-fetches on every emission, O(n^2))
     * cascade for a large N. Idempotent by channelId like [subscribe]; a channelId repeated
     * within [channels] keeps only its *last* occurrence (matching what N sequential [subscribe]
     * calls with that id would leave behind). A no-op for an empty list -- no write, no
     * emission.
     */
    suspend fun subscribeAll(channels: List<SubscribedChannel>)

    suspend fun unsubscribe(channelId: String)
    fun isSubscribed(channelId: String): Flow<Boolean>

    /**
     * The user's manual channel ordering (v1.11.8), as channelIds in the order they want to see
     * them. Commonly a *partial* view of [subscriptions]: it names only channels that existed when
     * the reorder screen was last used, and may still name channels since unsubscribed.
     * `orderSubscriptions` in `:library-impl` is what reconciles the two, and [subscriptions]
     * already emits the reconciled result -- so ordinary readers of [subscriptions] need nothing
     * from here. This exists for the reorder screen, which has to render the order itself.
     *
     * Defaulted to "no custom order" rather than declared abstract: seven test files fake this
     * interface, and an abstract member would break every one of them for a feature none of them
     * exercise.
     */
    val channelOrder: Flow<List<String>> get() = flowOf(emptyList())

    /**
     * Replaces the manual ordering with [channelIds] (duplicates collapsed, first position wins).
     * Callers pass the whole resulting list rather than a delta, which makes a reorder idempotent
     * and means a dropped write can never leave a half-applied order.
     *
     * Defaulted to a no-op for the same reason as [channelOrder].
     */
    suspend fun setChannelOrder(channelIds: List<String>) = Unit
}

interface WatchHistoryRepository {
    val history: Flow<List<HistoryEntry>>      // newest first, capped at 500
    suspend fun record(video: Video, watchedAtMillis: Long) // re-watch moves entry to front
    suspend fun clear()
}

interface VideoListRepository {
    val videos: Flow<List<Video>>              // newest-added first
    suspend fun add(video: Video)              // idempotent by video.id
    suspend fun remove(videoId: String)
    fun contains(videoId: String): Flow<Boolean>
}

interface WatchLaterRepository : VideoListRepository

interface LikedVideosRepository : VideoListRepository

interface PlaylistsRepository {
    val playlists: Flow<List<Playlist>>
    suspend fun create(name: String): String   // returns new playlist id (UUID string)
    suspend fun rename(id: String, name: String)
    suspend fun delete(id: String)
    suspend fun addVideo(playlistId: String, video: Video)      // idempotent
    suspend fun removeVideo(playlistId: String, videoId: String)
}

interface HiddenContentRepository {
    val hiddenVideoIds: Flow<Set<String>>
    val hiddenChannelIds: Flow<Set<String>>
    suspend fun hideVideo(videoId: String)
    suspend fun hideChannel(channelId: String)
}

interface InboxStateRepository {
    val lastOpenedMillis: Flow<Long>           // 0 default
    suspend fun markOpened(nowMillis: Long)
}

/**
 * Round 21: read-side view of saved playback positions, so the Home "Continue watching" section can
 * find videos the user started but hasn't finished. The write side lives in `:player`'s
 * `ResumePositionSource`; both are implemented by the same `:app` store (which owns the DataStore).
 * A finished video (>=95% watched) has its entry cleared, so every id here is genuinely resumable.
 */
interface WatchProgressStore {
    /** videoId -> last playback position in ms, for every not-yet-finished video. */
    val progress: Flow<Map<String, Long>>
}

interface SearchHistoryRepository {
    val history: Flow<List<String>>            // newest-searched first, capped at 20
    suspend fun record(query: String)          // re-searching an existing query moves it to the front instead of duplicating
    suspend fun clear()
}
