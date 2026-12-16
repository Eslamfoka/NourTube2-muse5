package com.nourtube.app

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.HoldSpeed
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.PlayerPrefs
import com.nourtube.app.library.api.PlayerPrefsRepository
import com.nourtube.app.library.api.PlayerResizeMode
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.player.HoldSpeedOption
import com.nourtube.app.player.ResizeMode
import com.nourtube.app.record.ScreenRecordController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerLibraryBridgeTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeWatchHistoryRepository : WatchHistoryRepository {
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        val recordCalls = mutableListOf<Pair<Video, Long>>()

        // 0 by default -- every existing test relies on record() completing synchronously under
        // UnconfinedTestDispatcher without calling advanceUntilIdle(). Set to a positive value to
        // give a genuine in-flight suspension point (mirrors PlaylistDetailViewModelTest's
        // FakePlaylistsRepository.delete(), which does the same for the NonCancellable fix it
        // covers) for tests that need to cancel the caller's scope mid-write.
        var recordDelayMillis: Long = 0

        override suspend fun record(video: Video, watchedAtMillis: Long) {
            delay(recordDelayMillis)
            recordCalls += video to watchedAtMillis
            state.value = listOf(HistoryEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
        }

        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class FakeVideoListRepository : WatchLaterRepository, LikedVideosRepository {
        private val state = MutableStateFlow<List<Video>>(emptyList())
        override val videos: Flow<List<Video>> = state.asStateFlow()
        val addCalls = mutableListOf<Video>()
        val removeCalls = mutableListOf<String>()

        override suspend fun add(video: Video) {
            addCalls += video
            if (state.value.none { it.id == video.id }) state.value = listOf(video) + state.value
        }

        override suspend fun remove(videoId: String) {
            removeCalls += videoId
            state.value = state.value.filterNot { it.id == videoId }
        }

        override fun contains(videoId: String): Flow<Boolean> = state.map { list -> list.any { it.id == videoId } }
    }

    /** Mirrors [PlayerPrefsRepositoryImpl][com.nourtube.app.library.impl.PlayerPrefsRepositoryImpl]'s observable-update contract without any real DataStore -- same fake-over-a-MutableStateFlow shape as [FakeWatchHistoryRepository]/[FakeVideoListRepository] above. */
    private class FakePlayerPrefsRepository : PlayerPrefsRepository {
        private val state = MutableStateFlow(PlayerPrefs())
        override val prefs: Flow<PlayerPrefs> = state.asStateFlow()

        override suspend fun update(transform: (PlayerPrefs) -> PlayerPrefs) {
            state.value = transform(state.value)
        }
    }

    private lateinit var watchHistoryRepository: FakeWatchHistoryRepository
    private lateinit var likedVideosRepository: FakeVideoListRepository
    private lateinit var watchLaterRepository: FakeVideoListRepository
    private lateinit var playQueue: PlayQueue
    private lateinit var playerPrefsRepository: FakePlayerPrefsRepository
    private lateinit var screenRecordController: ScreenRecordController

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        watchHistoryRepository = FakeWatchHistoryRepository()
        likedVideosRepository = FakeVideoListRepository()
        watchLaterRepository = FakeVideoListRepository()
        playQueue = PlayQueue()
        playerPrefsRepository = FakePlayerPrefsRepository()
        screenRecordController = ScreenRecordController()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newBridge() = PlayerLibraryBridge(
        watchHistoryRepository = watchHistoryRepository,
        likedVideosRepository = likedVideosRepository,
        watchLaterRepository = watchLaterRepository,
        playQueue = playQueue,
        playerPrefsRepository = playerPrefsRepository,
        screenRecordController = screenRecordController,
    )

    // ---- onVideoOpened / watch history ----

    @Test
    fun `onVideoOpened records history using videoId as the title when none is given`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1")

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals("v1", recorded.id)
        assertEquals("v1", recorded.title)
    }

    @Test
    fun `onVideoOpened records history using the given title when one is provided`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1", "Real Title")

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals("v1", recorded.id)
        assertEquals("Real Title", recorded.title)
    }

    @Test
    fun `calling onVideoOpened again with a resolved title re-records without duplicating`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1")
        bridge.onVideoOpened("v1", "Real Title")

        assertEquals(2, watchHistoryRepository.recordCalls.size)
        assertEquals("v1", watchHistoryRepository.recordCalls[0].first.title)
        assertEquals("Real Title", watchHistoryRepository.recordCalls[1].first.title)
        // The fake mirrors WatchHistoryRepositoryImpl's real de-dupe-by-id behavior: a single
        // entry survives, carrying the upgraded title.
        val entries = watchHistoryRepository.history.first()
        assertEquals(1, entries.size)
        assertEquals("Real Title", entries.single().video.title)
    }

    @Test
    fun `onVideoOpened after a rich entry exists preserves its title and thumbnail and moves it to front`() = runTest {
        val bridge = newBridge()
        val richVideo = Video(
            id = "v1",
            title = "Rich Title",
            channelName = "Rich Channel",
            thumbnailUrl = "https://example.com/thumb.jpg",
            durationSeconds = 120,
        )
        watchHistoryRepository.record(richVideo, watchedAtMillis = 1L)
        watchHistoryRepository.record(Video(id = "v2", title = "v2", channelName = "", thumbnailUrl = "", durationSeconds = 0), watchedAtMillis = 2L)

        bridge.onVideoOpened("v1")

        val recorded = watchHistoryRepository.recordCalls.last().first
        assertEquals("v1", recorded.id)
        assertEquals("Rich Title", recorded.title)
        assertEquals("https://example.com/thumb.jpg", recorded.thumbnailUrl)
        assertEquals("Rich Channel", recorded.channelName)
        // Moved to front, not duplicated.
        val entries = watchHistoryRepository.history.first()
        assertEquals("v1", entries.first().video.id)
        assertEquals(2, entries.size)
    }

    @Test
    fun `onVideoOpened with no prior entry records the stub`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1")

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals("v1", recorded.id)
        assertEquals("v1", recorded.title)
        assertEquals("", recorded.thumbnailUrl)
    }

    // ---- currentVideo ----

    @Test
    fun `currentVideo is null before any video is opened`() = runTest {
        val bridge = newBridge()

        bridge.currentVideo.test {
            assertNull(awaitItem())
        }
    }

    @Test
    fun `currentVideo reflects the most recently opened video, upgraded to the richest known entry`() = runTest {
        val bridge = newBridge()
        val richVideo = Video(
            id = "v1",
            title = "Rich Title",
            channelName = "Rich Channel",
            thumbnailUrl = "https://example.com/thumb.jpg",
            durationSeconds = 120,
        )
        watchHistoryRepository.record(richVideo, watchedAtMillis = 1L)

        bridge.onVideoOpened("v1")

        val current = bridge.currentVideo.value
        assertEquals("v1", current?.id)
        assertEquals("Rich Title", current?.title)
        assertEquals("https://example.com/thumb.jpg", current?.thumbnailUrl)
    }

    // ---- isLiked / toggleLike ----

    @Test
    fun `toggleLike after a rich history entry uses the rich video`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")

        // A rich entry lands in history after the bridge's own (stub) record call -- e.g. the
        // options-sheet "Play" path, or simply this being a re-open of a video watched earlier
        // this session. bestKnownVideo must be re-consulted at like-time, not rely on the stub
        // captured when onVideoOpened first ran.
        val richVideo = Video(
            id = "v1",
            title = "Rich Title",
            channelName = "Rich Channel",
            thumbnailUrl = "https://example.com/thumb.jpg",
            durationSeconds = 120,
        )
        watchHistoryRepository.record(richVideo, watchedAtMillis = 5L)

        bridge.toggleLike()

        val liked = likedVideosRepository.addCalls.single()
        assertEquals("v1", liked.id)
        assertEquals("Rich Title", liked.title)
        assertEquals("https://example.com/thumb.jpg", liked.thumbnailUrl)
    }

    @Test
    fun `isLiked is false before any video is opened`() = runTest {
        val bridge = newBridge()

        bridge.isLiked.test {
            assertFalse(awaitItem())
        }
    }

    @Test
    fun `isLiked reflects the liked-videos repository for the current video`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")

        bridge.isLiked.test {
            assertFalse(awaitItem())

            bridge.toggleLike()

            assertTrue(awaitItem())
        }
        assertEquals(listOf("v1"), likedVideosRepository.addCalls.map { it.id })
    }

    @Test
    fun `toggleLike removes when already liked`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")
        bridge.toggleLike()

        bridge.toggleLike()

        assertEquals(listOf("v1"), likedVideosRepository.removeCalls)
    }

    @Test
    fun `toggleLike is a no-op when no video has been opened`() = runTest {
        val bridge = newBridge()

        bridge.toggleLike()

        assertTrue(likedVideosRepository.addCalls.isEmpty())
        assertTrue(likedVideosRepository.removeCalls.isEmpty())
    }

    // ---- isInWatchLater / toggleWatchLater ----

    @Test
    fun `isInWatchLater reflects the watch-later repository for the current video`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v2")

        bridge.isInWatchLater.test {
            assertFalse(awaitItem())

            bridge.toggleWatchLater()

            assertTrue(awaitItem())
        }
        assertEquals(listOf("v2"), watchLaterRepository.addCalls.map { it.id })
    }

    @Test
    fun `toggleWatchLater removes when already saved`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v2")
        bridge.toggleWatchLater()

        bridge.toggleWatchLater()

        assertEquals(listOf("v2"), watchLaterRepository.removeCalls)
    }

    @Test
    fun `switching to a different video resets isLiked and isInWatchLater to the new video's state`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")
        bridge.toggleLike()
        bridge.toggleWatchLater()
        assertTrue(bridge.isLiked.value)
        assertTrue(bridge.isInWatchLater.value)

        bridge.onVideoOpened("v2")

        assertFalse(bridge.isLiked.value)
        assertFalse(bridge.isInWatchLater.value)
    }

    // ---- play queue ----

    @Test
    fun `queuedVideos mirrors the play queue`() = runTest {
        val bridge = newBridge()
        val queued = Video(id = "q1", title = "Queued", channelName = "", thumbnailUrl = "", durationSeconds = 0)

        bridge.queuedVideos.test {
            assertTrue(awaitItem().isEmpty())

            playQueue.add(queued)

            assertEquals(listOf(queued), awaitItem())
        }
    }

    @Test
    fun `removeQueued removes the matching video from the play queue`() = runTest {
        val bridge = newBridge()
        val queued = Video(id = "q1", title = "Queued", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        playQueue.add(queued)

        bridge.removeQueued("q1")

        assertTrue(playQueue.items.value.isEmpty())
    }

    @Test
    fun `moveQueuedUp promotes the matching video in the play queue`() = runTest {
        val bridge = newBridge()
        val first = Video(id = "q1", title = "First", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        val second = Video(id = "q2", title = "Second", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        playQueue.add(first)
        playQueue.add(second)

        bridge.moveQueuedUp("q2")

        assertEquals(listOf("q2", "q1"), playQueue.items.value.map { it.id })
    }

    @Test
    fun `moveQueuedDown demotes the matching video in the play queue`() = runTest {
        val bridge = newBridge()
        val first = Video(id = "q1", title = "First", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        val second = Video(id = "q2", title = "Second", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        playQueue.add(first)
        playQueue.add(second)

        bridge.moveQueuedDown("q1")

        assertEquals(listOf("q2", "q1"), playQueue.items.value.map { it.id })
    }

    @Test
    fun `advanceToNext records the queued video then removes it and navigates, exactly once`() = runTest {
        val bridge = newBridge()
        val queued = Video(
            id = "q1",
            title = "Rich Queued Title",
            channelName = "Rich Channel",
            thumbnailUrl = "https://example.com/thumb.jpg",
            durationSeconds = 42,
        )
        playQueue.add(queued)
        val navigated = mutableListOf<Video>()

        bridge.advanceToNext { navigated += it }
        advanceUntilIdle()

        assertEquals(listOf(queued), watchHistoryRepository.recordCalls.map { it.first })
        assertTrue(playQueue.items.value.isEmpty())
        assertEquals(listOf(queued), navigated)
    }

    @Test
    fun `advanceToNext is a no-op and does not navigate when the queue is empty`() = runTest {
        val bridge = newBridge()
        var navigated = false

        bridge.advanceToNext { navigated = true }
        advanceUntilIdle()

        assertTrue(watchHistoryRepository.recordCalls.isEmpty())
        assertFalse(navigated)
    }

    // ---- advanceToNext / auto-queue (Round 5 Task 10) ----

    @Test
    fun `advanceToNext is a no-op when the queue is empty, auto-queue is off, and related videos exist`() = runTest {
        val bridge = newBridge()
        val related = Video(id = "r1", title = "Related", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        var navigated = false

        bridge.advanceToNext(relatedVideos = listOf(related)) { navigated = true }
        advanceUntilIdle()

        assertTrue(watchHistoryRepository.recordCalls.isEmpty())
        assertFalse(navigated)
    }

    @Test
    fun `advanceToNext auto-advances to the first related video when the queue is empty and auto-queue is on`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("current")
        bridge.toggleAutoQueue()
        val related = Video(id = "r1", title = "Related", channelName = "Chan", thumbnailUrl = "https://x/r1.jpg", durationSeconds = 10)
        val navigated = mutableListOf<Video>()

        bridge.advanceToNext(relatedVideos = listOf(related)) { navigated += it }
        advanceUntilIdle()

        // onVideoOpened's own stub record ("current") plus the auto-advance's record ("r1").
        assertEquals(listOf("current", "r1"), watchHistoryRepository.recordCalls.map { it.first.id })
        assertEquals(listOf(related), navigated)
    }

    @Test
    fun `advanceToNext prefers the play queue over auto-queue even when auto-queue is on and related videos exist`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("current")
        bridge.toggleAutoQueue()
        val queued = Video(id = "q1", title = "Queued", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        val related = Video(id = "r1", title = "Related", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        playQueue.add(queued)
        val navigated = mutableListOf<Video>()

        bridge.advanceToNext(relatedVideos = listOf(related)) { navigated += it }
        advanceUntilIdle()

        assertEquals(listOf(queued), navigated)
        assertTrue(playQueue.items.value.isEmpty())
        // The related video was never touched -- only the queued one was recorded.
        assertFalse(watchHistoryRepository.recordCalls.map { it.first.id }.contains("r1"))
    }

    @Test
    fun `advanceToNext skips a related video that is the same as the one that just finished`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("current")
        bridge.toggleAutoQueue()
        val self = Video(id = "current", title = "Self", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        val other = Video(id = "r2", title = "Other", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        val navigated = mutableListOf<Video>()

        bridge.advanceToNext(relatedVideos = listOf(self, other)) { navigated += it }
        advanceUntilIdle()

        assertEquals(listOf(other), navigated)
    }

    @Test
    fun `advanceToNext is a no-op when auto-queue is on but every related video is the one that just finished`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("current")
        bridge.toggleAutoQueue()
        val self = Video(id = "current", title = "Self", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        var navigated = false

        bridge.advanceToNext(relatedVideos = listOf(self)) { navigated = true }
        advanceUntilIdle()

        // Only onVideoOpened's own stub record -- no second record from an auto-advance attempt.
        assertEquals(listOf("current"), watchHistoryRepository.recordCalls.map { it.first.id })
        assertFalse(navigated)
    }

    @Test
    fun `advanceToNext auto-queue pick still records via NonCancellable but skips navigate if the scope is cancelled mid-record`() = runTest {
        // Same race as the queue-path test below, but for the auto-queue branch: the write must
        // still finish even if the caller's back-press cancels viewModelScope while it's in flight.
        watchHistoryRepository.recordDelayMillis = 100
        val bridge = newBridge()
        bridge.onVideoOpened("current")
        advanceUntilIdle()
        bridge.toggleAutoQueue()
        val related = Video(id = "r1", title = "Related", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        var navigated: Video? = null

        bridge.advanceToNext(relatedVideos = listOf(related)) { navigated = it }
        bridge.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(listOf("current", "r1"), watchHistoryRepository.recordCalls.map { it.first.id })
        assertNull(navigated)
    }

    @Test
    fun `advanceToNext leaves the video queued and does not navigate if the scope is cancelled mid-record`() = runTest {
        // Mirrors PlaylistDetailViewModelTest's "delete finishes even when the view model scope is
        // cancelled immediately after": simulates the user tapping back at the exact moment
        // playback ends, cancelling this back-stack-entry-scoped bridge's viewModelScope while the
        // watch-history write is still suspended in flight. The Round-5 Task-3 review's Important
        // finding: PlayQueue.popNext() used to run synchronously *before* the suspending record()
        // call, so this exact race popped the video off the queue but the cancelled coroutine
        // never recorded or navigated to it -- silently losing it. advanceToNext only peeks the
        // head until after the write settles, so a cancellation here must leave the video sitting
        // right where it was: still queued, never removed, and the caller's navigate callback never
        // invoked (the user's back-press wins -- no forced re-entry into the player).
        watchHistoryRepository.recordDelayMillis = 100
        val bridge = newBridge()
        val queued = Video(id = "q1", title = "Queued", channelName = "", thumbnailUrl = "", durationSeconds = 0)
        playQueue.add(queued)
        var navigated: Video? = null

        bridge.advanceToNext { navigated = it }
        bridge.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(listOf(queued), playQueue.items.value)
        assertNull(navigated)
    }

    // ---- player prefs (Round 5 Task 8's settings sheet) ----

    @Test
    fun `resizeMode defaults to FIT and reflects onSelectResizeMode`() = runTest {
        val bridge = newBridge()

        bridge.resizeMode.test {
            assertEquals(ResizeMode.FIT, awaitItem())

            bridge.onSelectResizeMode(ResizeMode.ZOOM)

            assertEquals(ResizeMode.ZOOM, awaitItem())
        }
        assertEquals(PlayerResizeMode.ZOOM, playerPrefsRepository.prefs.first().resizeMode)
    }

    @Test
    fun `repeatEnabled defaults to false and toggleRepeat flips it`() = runTest {
        val bridge = newBridge()

        bridge.repeatEnabled.test {
            assertFalse(awaitItem())

            bridge.toggleRepeat()

            assertTrue(awaitItem())

            bridge.toggleRepeat()

            assertFalse(awaitItem())
        }
    }

    @Test
    fun `brightnessGestureEnabled defaults to true and toggleBrightnessGesture flips it`() = runTest {
        val bridge = newBridge()

        bridge.brightnessGestureEnabled.test {
            assertTrue(awaitItem())

            bridge.toggleBrightnessGesture()

            assertFalse(awaitItem())
        }
    }

    @Test
    fun `zoomGestureEnabled defaults to true and toggleZoomGesture flips it`() = runTest {
        val bridge = newBridge()

        bridge.zoomGestureEnabled.test {
            assertTrue(awaitItem())

            bridge.toggleZoomGesture()

            assertFalse(awaitItem())
        }
    }

    @Test
    fun `holdSpeed defaults to X3 and reflects onSelectHoldSpeed`() = runTest {
        val bridge = newBridge()

        bridge.holdSpeed.test {
            assertEquals(HoldSpeedOption.X3, awaitItem())

            bridge.onSelectHoldSpeed(HoldSpeedOption.OFF)

            assertEquals(HoldSpeedOption.OFF, awaitItem())
        }
        assertEquals(HoldSpeed.OFF, playerPrefsRepository.prefs.first().holdSpeed)
    }

    @Test
    fun `autoQueueEnabled defaults to false and toggleAutoQueue flips it`() = runTest {
        val bridge = newBridge()

        bridge.autoQueueEnabled.test {
            assertFalse(awaitItem())

            bridge.toggleAutoQueue()

            assertTrue(awaitItem())

            bridge.toggleAutoQueue()

            assertFalse(awaitItem())
        }
    }

    @Test
    fun `toggling one pref leaves the others untouched`() = runTest {
        val bridge = newBridge()

        bridge.toggleRepeat()

        val prefs = playerPrefsRepository.prefs.first()
        assertEquals(PlayerResizeMode.FIT, prefs.resizeMode)
        assertTrue(prefs.brightnessGestureEnabled)
        assertTrue(prefs.zoomGestureEnabled)
        assertEquals(HoldSpeed.X3, prefs.holdSpeed)
        assertFalse(prefs.autoQueueEnabled)
    }

    // ---- isRecording ----

    @Test
    fun `isRecording mirrors the screen record controller`() = runTest {
        val bridge = newBridge()

        bridge.isRecording.test {
            assertFalse(awaitItem())

            screenRecordController.isRecording.value = true

            assertTrue(awaitItem())
        }
    }
}
