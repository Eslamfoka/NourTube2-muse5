package com.nourtube.app

import androidx.media3.common.Player
import app.cash.turbine.test
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.feature.downloads.DownloadManager
import com.nourtube.app.feature.downloads.DownloadStatus
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.player.NowPlaying
import com.nourtube.app.player.PlayerConnection
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class VideoActionsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private fun video(
        id: String = "v1",
        channelId: String? = "https://www.youtube.com/channel/UC1",
        channelName: String = "Channel One",
        channelAvatarUrl: String? = "https://example.com/avatar.jpg",
    ) = Video(
        id = id,
        title = "Video $id",
        channelName = channelName,
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
        channelAvatarUrl = channelAvatarUrl,
    )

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

    private class FakePlaylistsRepository : PlaylistsRepository {
        private val state = MutableStateFlow<List<Playlist>>(emptyList())
        override val playlists: Flow<List<Playlist>> = state.asStateFlow()
        val createCalls = mutableListOf<String>()
        val addVideoCalls = mutableListOf<Pair<String, Video>>()
        private var nextId = 0

        override suspend fun create(name: String): String {
            createCalls += name
            val id = "playlist-${nextId++}"
            state.value = state.value + Playlist(id, name, emptyList())
            return id
        }

        override suspend fun rename(id: String, name: String) = Unit
        override suspend fun delete(id: String) = Unit

        override suspend fun addVideo(playlistId: String, video: Video) {
            addVideoCalls += playlistId to video
            state.value = state.value.map { if (it.id == playlistId) it.copy(videos = it.videos + video) else it }
        }

        override suspend fun removeVideo(playlistId: String, videoId: String) = Unit
    }

    private class FakeHiddenContentRepository : HiddenContentRepository {
        private val hiddenVideos = MutableStateFlow<Set<String>>(emptySet())
        private val hiddenChannels = MutableStateFlow<Set<String>>(emptySet())
        override val hiddenVideoIds: Flow<Set<String>> = hiddenVideos.asStateFlow()
        override val hiddenChannelIds: Flow<Set<String>> = hiddenChannels.asStateFlow()
        val hideVideoCalls = mutableListOf<String>()
        val hideChannelCalls = mutableListOf<String>()

        override suspend fun hideVideo(videoId: String) {
            hideVideoCalls += videoId
            hiddenVideos.value = hiddenVideos.value + videoId
        }

        override suspend fun hideChannel(channelId: String) {
            hideChannelCalls += channelId
            hiddenChannels.value = hiddenChannels.value + channelId
        }
    }

    private class FakeSubscriptionsRepository(initiallySubscribed: Set<String> = emptySet()) : SubscriptionsRepository {
        private val subscribedIds = MutableStateFlow(initiallySubscribed)
        private val channels = MutableStateFlow<List<SubscribedChannel>>(emptyList())
        override val subscriptions: Flow<List<SubscribedChannel>> = channels.asStateFlow()
        val subscribeCalls = mutableListOf<SubscribedChannel>()
        val unsubscribeCalls = mutableListOf<String>()

        override suspend fun subscribe(channel: SubscribedChannel) {
            subscribeCalls += channel
            subscribedIds.value = subscribedIds.value + channel.channelId
            channels.value = channels.value + channel
        }

        override suspend fun subscribeAll(channels: List<SubscribedChannel>) =
            throw UnsupportedOperationException("not used by VideoActionsViewModel")

        override suspend fun unsubscribe(channelId: String) {
            unsubscribeCalls += channelId
            subscribedIds.value = subscribedIds.value - channelId
        }

        override fun isSubscribed(channelId: String): Flow<Boolean> = subscribedIds.map { it.contains(channelId) }
    }

    private class FakeWatchHistoryRepository : WatchHistoryRepository {
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        val recordCalls = mutableListOf<Pair<Video, Long>>()

        override suspend fun record(video: Video, watchedAtMillis: Long) {
            recordCalls += video to watchedAtMillis
            state.value = listOf(HistoryEntry(video, watchedAtMillis)) + state.value
        }

        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class FakeDownloadManager : DownloadManager {
        val enqueuedRequests = mutableListOf<Triple<String, String, Boolean>>()
        private var nextId = 0

        override fun enqueueDownload(videoId: String, videoTitle: String, audioOnly: Boolean, streamUrl: String?): UUID {
            enqueuedRequests += Triple(videoId, videoTitle, audioOnly)
            return UUID(0L, (nextId++).toLong())
        }

        override fun observeDownload(workId: UUID): Flow<DownloadStatus> = MutableSharedFlow()
    }

    private class FakeFeatureGate(unlocked: Boolean = true) : FeatureGate {
        val unlockedState = MutableStateFlow(unlocked)
        override fun isUnlocked(feature: Feature): Boolean = unlockedState.value
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = unlockedState
    }

    /** Records every [playStream]/[connect] call -- backs the "background" option's tests. */
    private class FakePlayerConnection : PlayerConnection {
        override val isPlaying = MutableStateFlow(false)
        override val isConnected = MutableStateFlow(false)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        var connectCallCount = 0
        var playedUrl: String? = null

        /** v1.9.3: where playback was told to start -- the resume position, or 0. */
        var playedStartPositionMs: Long = -1L
        var playedVideoId: String? = null
        var playedTitle: String? = null
        var playedChannelName: String? = null
        var playedSubtitles: List<SubtitleTrack> = emptyList()
        var playCallCount = 0

        /**
         * Simulates whatever the connected session already has loaded, independent of anything
         * this fake's own [playStream] records -- mirrors `PlayerViewModelTest.FakePlayerConnection`'s
         * identical field/reasoning: the real connection's controller is a `@Singleton` that can
         * already be playing something *before* [startPlaybackViaConnection] is even called (e.g.
         * this same video already started via a previous "background"/"popup" tap, or via the
         * Player screen itself). `null` (the default) matches a fresh/never-played session.
         */
        var stubCurrentMediaId: String? = null

        /**
         * Simulates [Player.STATE_IDLE]/[Player.STATE_ENDED] on the connected session -- `true`
         * (the default) matches a fresh/never-played session. Set to `false` to simulate "already
         * playing or paused mid-video" for reattach tests.
         */
        var stubIsIdleOrEnded: Boolean = true

        override suspend fun connect() {
            connectCallCount++
        }

        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) {
            playedUrl = streamUrl
            playedStartPositionMs = startPositionMs
            playedVideoId = videoId
            playedTitle = title
            playedChannelName = channelName
            playedSubtitles = subtitles
        }

        override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun selectSubtitle(languageCode: String?) = Unit
        override fun pause() = Unit
        override fun play() {
            playCallCount++
        }
        override fun stop() = Unit
        override fun setRepeatMode(enabled: Boolean) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun setVideoTrackDisabled(disabled: Boolean) = Unit
        override fun currentMediaId(): String? = stubCurrentMediaId
        override fun isIdleOrEnded(): Boolean = stubIsIdleOrEnded
        override fun getVolume(): Float = 1f
        override fun isVideoTrackDisabled(): Boolean = false
        override fun getPlaybackSpeed(): Float = 1f
    }

    /** [resolveOptions] returns whatever [result] is given, recording the [videoId] it was asked for. */
    private class FakeStreamResolver(private val result: AppResult<StreamOptions>) : StreamResolver {
        var requestedVideoId: String? = null

        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            throw UnsupportedOperationException("VideoActionsViewModel resolves via resolveOptions only")

        override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> {
            requestedVideoId = videoId
            return result
        }
    }

    private val sampleStreamOptions = StreamOptions(
        variants = listOf(
            StreamVariant(url = "https://example.com/video-720p.mp4", qualityLabel = "720p", heightPx = 720),
            StreamVariant(url = "https://example.com/video-360p.mp4", qualityLabel = "360p", heightPx = 360),
        ),
        subtitles = emptyList(),
        defaultVariantIndex = 0,
    )

    private lateinit var watchLaterRepository: FakeVideoListRepository
    private lateinit var likedVideosRepository: FakeVideoListRepository
    private lateinit var playlistsRepository: FakePlaylistsRepository
    private lateinit var hiddenContentRepository: FakeHiddenContentRepository
    private lateinit var subscriptionsRepository: FakeSubscriptionsRepository
    private lateinit var watchHistoryRepository: FakeWatchHistoryRepository
    private lateinit var downloadManager: FakeDownloadManager
    private lateinit var featureGate: FakeFeatureGate
    private lateinit var playQueue: PlayQueue

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        watchLaterRepository = FakeVideoListRepository()
        likedVideosRepository = FakeVideoListRepository()
        playlistsRepository = FakePlaylistsRepository()
        hiddenContentRepository = FakeHiddenContentRepository()
        subscriptionsRepository = FakeSubscriptionsRepository()
        watchHistoryRepository = FakeWatchHistoryRepository()
        downloadManager = FakeDownloadManager()
        featureGate = FakeFeatureGate(unlocked = true)
        playQueue = PlayQueue()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        playerConnection: PlayerConnection = FakePlayerConnection(),
        streamResolver: StreamResolver = FakeStreamResolver(AppResult.Success(sampleStreamOptions)),
        resumePositions: com.nourtube.app.player.ResumePositionSource =
            com.nourtube.app.player.NoOpResumePositionSource,
    ) = VideoActionsViewModel(
        watchLaterRepository = watchLaterRepository,
        likedVideosRepository = likedVideosRepository,
        playlistsRepository = playlistsRepository,
        hiddenContentRepository = hiddenContentRepository,
        subscriptionsRepository = subscriptionsRepository,
        watchHistoryRepository = watchHistoryRepository,
        downloadManager = downloadManager,
        featureGate = featureGate,
        playQueue = playQueue,
        playerConnection = playerConnection,
        streamResolver = streamResolver,
        resumePositions = resumePositions,
    )

    // ---- activeVideo / options list construction ----

    @Test
    fun `no active video means an empty options list`() = runTest {
        val viewModel = newViewModel()

        assertNull(viewModel.activeVideo.value)
        assertTrue(viewModel.options.value.isEmpty())
    }

    @Test
    fun `open sets activeVideo and builds the base options list`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video(channelId = null))

        val keys = viewModel.options.value.map { it.key }
        assertEquals(
            listOf("play", "download", "background", "play_popup", "add_playlist", "enqueue", "watch_later", "like", "not_interested"),
            keys,
        )
    }

    @Test
    fun `dismiss clears activeVideo and empties the options list`() = runTest {
        val viewModel = newViewModel()
        viewModel.open(video())

        viewModel.dismiss()

        assertNull(viewModel.activeVideo.value)
        assertTrue(viewModel.options.value.isEmpty())
    }

    @Test
    fun `subscribe and dont_recommend options are omitted when channelId is null`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video(channelId = null))

        val keys = viewModel.options.value.map { it.key }
        assertFalse(keys.contains("subscribe"))
        assertFalse(keys.contains("unsubscribe"))
        assertFalse(keys.contains("dont_recommend"))
    }

    @Test
    fun `channel options include dont_recommend and subscribe when not yet subscribed`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video(channelId = "https://www.youtube.com/channel/UC1"))

        val keys = viewModel.options.value.map { it.key }
        assertTrue(keys.contains("dont_recommend"))
        assertTrue(keys.contains("subscribe"))
        assertFalse(keys.contains("unsubscribe"))
    }

    @Test
    fun `channel options show unsubscribe once already subscribed`() = runTest {
        val channelId = "https://www.youtube.com/channel/UC1"
        subscriptionsRepository = FakeSubscriptionsRepository(initiallySubscribed = setOf(channelId))
        val viewModel = newViewModel()

        viewModel.open(video(channelId = channelId))

        val keys = viewModel.options.value.map { it.key }
        assertTrue(keys.contains("unsubscribe"))
        assertFalse(keys.contains("subscribe"))
    }

    @Test
    fun `watch_later label flips based on contains`() = runTest {
        val target = video(id = "v1")
        val viewModel = newViewModel()
        viewModel.open(target)
        assertEquals(R.string.vopt_watch_later_add, viewModel.options.value.first { it.key == "watch_later" }.labelRes)

        watchLaterRepository.add(target)

        assertEquals(R.string.vopt_watch_later_remove, viewModel.options.value.first { it.key == "watch_later" }.labelRes)
    }

    @Test
    fun `like label flips based on contains`() = runTest {
        val target = video(id = "v1")
        val viewModel = newViewModel()
        viewModel.open(target)
        assertEquals(R.string.vopt_like, viewModel.options.value.first { it.key == "like" }.labelRes)

        likedVideosRepository.add(target)

        assertEquals(R.string.vopt_unlike, viewModel.options.value.first { it.key == "like" }.labelRes)
    }

    // ---- play ----

    @Test
    fun `play records watch history and navigates, then closes the sheet`() = runTest {
        val target = video(id = "v42")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("play")
            val event = awaitItem()
            assertTrue(event is VideoActionEvent.NavigateToPlayer)
            assertEquals("v42", (event as VideoActionEvent.NavigateToPlayer).videoId)
        }
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `recordAndPlay records watch history then emits NavigateToPlayer independent of the sheet`() = runTest {
        val target = video(id = "v7")
        val viewModel = newViewModel()

        viewModel.events.test {
            viewModel.recordAndPlay(target)
            val event = awaitItem()
            assertEquals(VideoActionEvent.NavigateToPlayer("v7"), event)
        }
        assertEquals(listOf("v7"), watchHistoryRepository.recordCalls.map { it.first.id })
    }

    // ---- download ----

    @Test
    fun `download enqueues the full video when the gate is unlocked`() = runTest {
        featureGate.unlockedState.value = true
        val target = video(id = "v9")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("download")

        assertEquals(listOf(Triple("v9", target.title, false)), downloadManager.enqueuedRequests)
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `download emits RequirePaywall and does not enqueue when the gate is locked`() = runTest {
        featureGate.unlockedState.value = false
        val viewModel = newViewModel()
        viewModel.open(video())

        viewModel.events.test {
            viewModel.onOption("download")
            assertEquals(VideoActionEvent.RequirePaywall, awaitItem())
        }
        assertTrue(downloadManager.enqueuedRequests.isEmpty())
    }

    // ---- background ----

    @Test
    fun `background is offered as an option`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video())

        assertTrue(viewModel.options.value.any { it.key == "background" })
        assertEquals(
            R.string.vopt_background,
            viewModel.options.value.first { it.key == "background" }.labelRes,
        )
    }

    @Test
    fun `background records watch history, starts playback via the player connection, and shows a snackbar`() = runTest {
        val target = video(id = "v40")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playing_background), awaitItem())
        }
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
        assertEquals(1, playerConnection.connectCallCount)
        assertEquals("https://example.com/video-720p.mp4", playerConnection.playedUrl)
        assertEquals(target.id, playerConnection.playedVideoId)
        assertEquals(target.title, playerConnection.playedTitle)
        // Round 6 Task 5: the channel travels with the title into media metadata (notification subtitle).
        assertEquals(target.channelName, playerConnection.playedChannelName)
        assertNull(viewModel.activeVideo.value)
    }

    /**
     * v1.9.3 regression guard for the owner's repeat complaint — "I watched a video, closed the app,
     * opened it again and it started from the beginning".
     *
     * Background/popup playback starts the stream on the session ITSELF, and the player screen then
     * sees the video already live and takes its "reattach, don't restart" path — so if the resume
     * position isn't applied right here, nothing downstream ever applies it. Asserting the position
     * reaches `playStream` is what pins that down; asserting merely that a position was *read* would
     * not have caught the original bug.
     */
    @Test
    fun `background playback starts at the saved resume position, not zero`() = runTest {
        val target = video(id = "v41")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            playerConnection = playerConnection,
            resumePositions = FakeResumePositions(mapOf("v41" to 90_000L)),
        )
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playing_background), awaitItem())
        }
        assertEquals(90_000L, playerConnection.playedStartPositionMs)
    }

    @Test
    fun `background playback of a never-watched video starts at zero`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            playerConnection = playerConnection,
            resumePositions = FakeResumePositions(emptyMap()),
        )
        viewModel.open(video(id = "v42"))

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playing_background), awaitItem())
        }
        assertEquals(0L, playerConnection.playedStartPositionMs)
    }

    /** Saved positions by video id; [save] is irrelevant to these tests, so it's dropped. */
    private class FakeResumePositions(
        private val positions: Map<String, Long>,
    ) : com.nourtube.app.player.ResumePositionSource {
        override suspend fun positionFor(videoId: String): Long = positions[videoId] ?: 0L
        override suspend fun save(videoId: String, positionMs: Long, durationMs: Long) = Unit
    }

    @Test
    fun `background never emits NavigateToPlayer`() = runTest {
        val target = video(id = "v41")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            val event = awaitItem()
            assertTrue(event is VideoActionEvent.ShowSnackbar)
        }
    }

    @Test
    fun `background shows an error snackbar and does not start playback when stream resolution fails`() = runTest {
        val target = video(id = "v42")
        val playerConnection = FakePlayerConnection()
        val streamResolver = FakeStreamResolver(AppResult.Failure(AppError("no stream")))
        val viewModel = newViewModel(playerConnection = playerConnection, streamResolver = streamResolver)
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playback_failed), awaitItem())
        }
        assertNull(playerConnection.playedUrl)
        // The history record still happens -- mirrors recordAndPlay recording before the
        // navigate/play half, regardless of whether that half later succeeds.
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
    }

    // ---- background/popup reattach guard (final-review Important finding 1) ----
    //
    // Mirrors PlayerViewModel.init's reattach check (Round 5 Task 9's Critical fix): tapping
    // "Start playing in the background"/"Start playing in a popup" for a video that's already
    // loaded and live on the shared session (e.g. it also appears in a list being browsed while
    // playing elsewhere) must not re-resolve the stream and restart it from position 0 via
    // playStream's setMediaItem -- it should just make sure playback is actually running.

    @Test
    fun `background skips playStream and resumes playback when the connection already has this video active`() = runTest {
        val target = video(id = "v60")
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "v60"
            stubIsIdleOrEnded = false
            isPlaying.value = false
        }
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playing_background), awaitItem())
        }
        assertNull(playerConnection.playedUrl)
        assertEquals(1, playerConnection.playCallCount)
        // History is still recorded -- WatchHistoryRepository.record moves an existing entry to
        // the front, so re-recording an already-playing video is harmless, not a bug.
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
    }

    @Test
    fun `background does not call play again when the connection's video is already playing`() = runTest {
        val target = video(id = "v61")
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "v61"
            stubIsIdleOrEnded = false
            isPlaying.value = true
        }
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.onOption("background")

        assertNull(playerConnection.playedUrl)
        assertEquals(0, playerConnection.playCallCount)
    }

    @Test
    fun `background still calls playStream when the connection holds a different video`() = runTest {
        val target = video(id = "v62")
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "some-other-video"
            stubIsIdleOrEnded = false
        }
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.onOption("background")

        assertEquals("v62", playerConnection.playedVideoId)
        assertEquals(0, playerConnection.playCallCount)
    }

    @Test
    fun `background emits RequirePaywall and neither records history nor starts playback when the gate is locked`() = runTest {
        featureGate.unlockedState.value = false
        val target = video(id = "v43")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("background")
            assertEquals(VideoActionEvent.RequirePaywall, awaitItem())
        }
        assertTrue(watchHistoryRepository.recordCalls.isEmpty())
        assertEquals(0, playerConnection.connectCallCount)
        assertNull(viewModel.activeVideo.value)
    }

    // ---- play_popup ----

    @Test
    fun `play_popup is offered as an option`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video())

        assertTrue(viewModel.options.value.any { it.key == "play_popup" })
        assertEquals(
            R.string.vopt_popup,
            viewModel.options.value.first { it.key == "play_popup" }.labelRes,
        )
    }

    @Test
    fun `play_popup emits RequestPopupPlayer for the active video without starting playback itself`() = runTest {
        val target = video(id = "v50")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(playerConnection = playerConnection)
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("play_popup")
            assertEquals(VideoActionEvent.RequestPopupPlayer(target), awaitItem())
        }
        // Unlike "background", requesting the popup doesn't itself touch playback or history --
        // that only happens once the caller confirms the overlay permission and calls
        // startPopupPlayback (see that function's own tests below).
        assertTrue(watchHistoryRepository.recordCalls.isEmpty())
        assertEquals(0, playerConnection.connectCallCount)
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `play_popup emits RequirePaywall and no RequestPopupPlayer when the gate is locked`() = runTest {
        featureGate.unlockedState.value = false
        val target = video(id = "v51")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("play_popup")
            assertEquals(VideoActionEvent.RequirePaywall, awaitItem())
        }
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `startPopupPlayback records watch history, starts playback via the player connection, and invokes onReady`() = runTest {
        val target = video(id = "v52")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(playerConnection = playerConnection)
        var onReadyCallCount = 0

        viewModel.startPopupPlayback(target) { onReadyCallCount++ }

        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
        assertEquals(1, playerConnection.connectCallCount)
        assertEquals("https://example.com/video-720p.mp4", playerConnection.playedUrl)
        assertEquals(target.id, playerConnection.playedVideoId)
        assertEquals(1, onReadyCallCount)
    }

    @Test
    fun `startPopupPlayback skips playStream and resumes playback when the connection already has this video active`() = runTest {
        val target = video(id = "v63")
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "v63"
            stubIsIdleOrEnded = false
            isPlaying.value = false
        }
        val viewModel = newViewModel(playerConnection = playerConnection)
        var onReadyCallCount = 0

        viewModel.startPopupPlayback(target) { onReadyCallCount++ }

        assertNull(playerConnection.playedUrl)
        assertEquals(1, playerConnection.playCallCount)
        assertEquals(1, onReadyCallCount)
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
    }

    @Test
    fun `startPopupPlayback shows an error snackbar and does not invoke onReady when stream resolution fails`() = runTest {
        val target = video(id = "v53")
        val playerConnection = FakePlayerConnection()
        val streamResolver = FakeStreamResolver(AppResult.Failure(AppError("no stream")))
        val viewModel = newViewModel(playerConnection = playerConnection, streamResolver = streamResolver)
        var onReadyCallCount = 0

        viewModel.events.test {
            viewModel.startPopupPlayback(target) { onReadyCallCount++ }
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playback_failed), awaitItem())
        }
        assertNull(playerConnection.playedUrl)
        assertEquals(0, onReadyCallCount)
        // The history record still happens -- mirrors playInBackground's "record first" ordering.
        assertEquals(listOf(target), watchHistoryRepository.recordCalls.map { it.first })
    }

    // ---- add_playlist ----

    @Test
    fun `add_playlist emits ShowPlaylistPicker for the active video and closes the sheet`() = runTest {
        val target = video(id = "v3")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("add_playlist")
            assertEquals(VideoActionEvent.ShowPlaylistPicker(target), awaitItem())
        }
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `addToPlaylist emits ShowPlaylistPicker independent of the sheet -- backs the Player screen's Add To button`() = runTest {
        val target = video(id = "v44")
        val viewModel = newViewModel()

        viewModel.events.test {
            viewModel.addToPlaylist(target)
            assertEquals(VideoActionEvent.ShowPlaylistPicker(target), awaitItem())
        }
    }

    @Test
    fun `addToExistingPlaylist delegates to the repository`() = runTest {
        val target = video(id = "v3")
        val viewModel = newViewModel()

        viewModel.addToExistingPlaylist("playlist-0", target)

        assertEquals(listOf("playlist-0" to target), playlistsRepository.addVideoCalls)
    }

    @Test
    fun `createPlaylistAndAddVideo creates then adds`() = runTest {
        val target = video(id = "v3")
        val viewModel = newViewModel()

        viewModel.createPlaylistAndAddVideo("My mix", target)

        assertEquals(listOf("My mix"), playlistsRepository.createCalls)
        assertEquals(listOf("playlist-0" to target), playlistsRepository.addVideoCalls)
    }

    // ---- enqueue ----

    @Test
    fun `enqueue is offered as an option`() = runTest {
        val viewModel = newViewModel()

        viewModel.open(video())

        assertTrue(viewModel.options.value.any { it.key == "enqueue" })
        assertEquals(R.string.vopt_enqueue, viewModel.options.value.first { it.key == "enqueue" }.labelRes)
    }

    @Test
    fun `enqueue adds the video to the play queue and shows a snackbar`() = runTest {
        val target = video(id = "v20")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("enqueue")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_added_to_queue), awaitItem())
        }
        assertEquals(listOf("v20"), playQueue.items.value.map { it.id })
        assertNull(viewModel.activeVideo.value)
    }

    @Test
    fun `enqueue a video already queued shows an already-queued snackbar without duplicating it`() = runTest {
        val target = video(id = "v21")
        playQueue.add(target)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("enqueue")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_already_queued), awaitItem())
        }
        assertEquals(listOf("v21"), playQueue.items.value.map { it.id })
    }

    // ---- watch_later / like toggles ----

    @Test
    fun `watch_later adds when not already saved`() = runTest {
        val target = video(id = "v5")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("watch_later")

        assertEquals(listOf(target), watchLaterRepository.addCalls)
        assertTrue(watchLaterRepository.removeCalls.isEmpty())
    }

    @Test
    fun `watch_later removes when already saved`() = runTest {
        val target = video(id = "v5")
        watchLaterRepository.add(target)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("watch_later")

        assertEquals(listOf("v5"), watchLaterRepository.removeCalls)
    }

    @Test
    fun `like adds when not already liked`() = runTest {
        val target = video(id = "v6")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("like")

        assertEquals(listOf(target), likedVideosRepository.addCalls)
    }

    @Test
    fun `like removes when already liked`() = runTest {
        val target = video(id = "v6")
        likedVideosRepository.add(target)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("like")

        assertEquals(listOf("v6"), likedVideosRepository.removeCalls)
    }

    // ---- not_interested / dont_recommend ----

    @Test
    fun `not_interested hides the video and shows a snackbar`() = runTest {
        val target = video(id = "v8")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("not_interested")
            assertEquals(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_not_interested), awaitItem())
        }
        assertEquals(listOf("v8"), hiddenContentRepository.hideVideoCalls)
    }

    @Test
    fun `dont_recommend hides the channel and shows a snackbar`() = runTest {
        val channelId = "https://www.youtube.com/channel/UC9"
        val target = video(id = "v10", channelId = channelId)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.events.test {
            viewModel.onOption("dont_recommend")
            val event = awaitItem()
            assertTrue(event is VideoActionEvent.ShowSnackbar)
        }
        assertEquals(listOf(channelId), hiddenContentRepository.hideChannelCalls)
    }

    // ---- subscribe / unsubscribe ----

    @Test
    fun `subscribe stores a SubscribedChannel built from the video's channel metadata`() = runTest {
        val channelId = "https://www.youtube.com/channel/UC11"
        val target = video(id = "v11", channelId = channelId, channelName = "Cool Channel", channelAvatarUrl = "https://example.com/a.jpg")
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("subscribe")

        val stored = subscriptionsRepository.subscribeCalls.single()
        assertEquals(channelId, stored.channelId)
        assertEquals("Cool Channel", stored.name)
        assertEquals("https://example.com/a.jpg", stored.avatarUrl)
    }

    @Test
    fun `subscribe falls back to an empty avatar url when the video has none`() = runTest {
        val channelId = "https://www.youtube.com/channel/UC12"
        val target = video(id = "v12", channelId = channelId, channelAvatarUrl = null)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("subscribe")

        assertEquals("", subscriptionsRepository.subscribeCalls.single().avatarUrl)
    }

    @Test
    fun `unsubscribe delegates to the repository with the video's channelId`() = runTest {
        val channelId = "https://www.youtube.com/channel/UC13"
        subscriptionsRepository = FakeSubscriptionsRepository(initiallySubscribed = setOf(channelId))
        val target = video(id = "v13", channelId = channelId)
        val viewModel = newViewModel()
        viewModel.open(target)

        viewModel.onOption("unsubscribe")

        assertEquals(listOf(channelId), subscriptionsRepository.unsubscribeCalls)
    }
}
