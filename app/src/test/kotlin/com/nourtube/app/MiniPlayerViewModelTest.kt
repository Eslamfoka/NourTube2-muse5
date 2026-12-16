package com.nourtube.app

import androidx.media3.common.Player
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.player.NowPlaying
import com.nourtube.app.player.NoOpResumePositionSource
import com.nourtube.app.player.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MiniPlayerViewModelTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `youtubeThumbnailUrl builds the hqdefault url for the video id`() {
        assertEquals("https://i.ytimg.com/vi/abc123/hqdefault.jpg", youtubeThumbnailUrl("abc123"))
    }

    // uiState is SharingStarted.Eagerly, so under the UnconfinedTestDispatcher set as Main the
    // combine collector runs synchronously at construction and on every source change -- reading
    // .value directly is deterministic (no Turbine subscription/timing needed).

    @Test
    fun `uiState is null when nothing is playing`() {
        val connection = FakePlayerConnection()
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        assertNull(viewModel.uiState.value)
    }

    @Test
    fun `uiState projects nowPlaying and isPlaying with a derived thumbnail`() {
        val connection = FakePlayerConnection()
        connection.nowPlaying.value = NowPlaying(videoId = "vid42", title = "Big Buck Bunny", channelName = "Blender")
        connection.isPlaying.value = true
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        val state = viewModel.uiState.value
        assertEquals("vid42", state?.videoId)
        assertEquals("Big Buck Bunny", state?.title)
        assertEquals("Blender", state?.channelName)
        assertEquals("https://i.ytimg.com/vi/vid42/hqdefault.jpg", state?.thumbnailUrl)
        assertEquals(true, state?.isPlaying)
    }

    @Test
    fun `uiState isPlaying tracks the connection's play state`() {
        val connection = FakePlayerConnection()
        connection.nowPlaying.value = NowPlaying(videoId = "vid42", title = "T", channelName = "C")
        connection.isPlaying.value = false
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        assertEquals(false, viewModel.uiState.value?.isPlaying)
        connection.isPlaying.value = true
        assertEquals(true, viewModel.uiState.value?.isPlaying)
    }

    @Test
    fun `uiState clears to null when the session stops`() {
        val connection = FakePlayerConnection()
        connection.nowPlaying.value = NowPlaying(videoId = "vid42", title = "T", channelName = "C")
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        assertEquals("vid42", viewModel.uiState.value?.videoId)
        connection.nowPlaying.value = null
        assertNull(viewModel.uiState.value)
    }

    @Test
    fun `onPlayPause pauses when playing and plays when paused`() {
        val connection = FakePlayerConnection()
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        connection.isPlaying.value = true
        viewModel.onPlayPause()
        assertEquals(1, connection.pauseCount)
        assertEquals(0, connection.playCount)

        connection.isPlaying.value = false
        viewModel.onPlayPause()
        assertEquals(1, connection.pauseCount)
        assertEquals(1, connection.playCount)
    }

    @Test
    fun `onClose stops the session`() {
        val connection = FakePlayerConnection()
        connection.nowPlaying.value = NowPlaying(videoId = "vid42", title = "T", channelName = "C")
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        viewModel.onClose()

        assertEquals(1, connection.stopCount)
        assertNull(connection.nowPlaying.value)
    }

    @Test
    fun `stopPlaybackForIptv stops any playing youtube session`() {
        // Entering the IPTV section must stop a YouTube video still playing in NourTube.
        val connection = FakePlayerConnection()
        connection.nowPlaying.value = NowPlaying(videoId = "vid42", title = "T", channelName = "C")
        val viewModel = MiniPlayerViewModel(connection, advancer(), PlayQueue(), NoopContentSource)

        viewModel.stopPlaybackForIptv()

        assertEquals(1, connection.stopCount)
        assertNull(connection.nowPlaying.value)
    }

    private class FakePlayerConnection : PlayerConnection {
        override val isPlaying = MutableStateFlow(false)
        override val isConnected = MutableStateFlow(false)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        var pauseCount = 0
        var playCount = 0

        /** Drives [MiniPlayerViewModel.hasWatchedEnoughToPrompt]; the interface default is 0. */
        var positionMs = 0L
        override fun currentPositionMs(): Long = positionMs
        var stopCount = 0

        override suspend fun connect() = Unit
        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) = Unit
        override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun selectSubtitle(languageCode: String?) = Unit
        override fun pause() {
            pauseCount++
        }
        override fun play() {
            playCount++
        }
        override fun stop() {
            stopCount++
            nowPlaying.value = null
        }
        override fun setRepeatMode(enabled: Boolean) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun setVideoTrackDisabled(disabled: Boolean) = Unit
        override fun currentMediaId(): String? = null
        override fun isIdleOrEnded(): Boolean = true
        override fun getVolume(): Float = 1f
        override fun isVideoTrackDisabled(): Boolean = false
        override fun getPlaybackSpeed(): Float = 1f
    }

    // Round 20: MiniPlayerViewModel now also takes the app-scoped QueueAutoAdvancer. These tests
    // only exercise the mini-player projection/controls, so a no-op-history advancer is enough.
    private fun advancer() = QueueAutoAdvancer(PlayQueue(), NoopWatchHistory(), NoopStreamResolver(), FakePlayerConnection(), NoOpResumePositionSource)

    private class NoopWatchHistory : WatchHistoryRepository {
        override val history: Flow<List<HistoryEntry>> = flowOf(emptyList())
        override suspend fun record(video: Video, watchedAtMillis: Long) = Unit
        override suspend fun clear() = Unit
    }

    private class NoopStreamResolver : StreamResolver {
        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            AppResult.Failure(AppError("noop"))
        override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> =
            AppResult.Failure(AppError("noop"))
    }

    /**
     * The mini-player's queue path ([MiniPlayerViewModel.enqueueById]) fetches video details, but
     * none of these tests exercise it — a source that always fails keeps construction honest without
     * pulling a whole fake extractor into this file.
     */
    private object NoopContentSource : com.nourtube.app.extractor.api.ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Failure(AppError("unused"))
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Failure(AppError("unused"))
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Failure(AppError("unused"))
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> = AppResult.Failure(AppError("unused"))
        override suspend fun fetchChannel(channelId: String): AppResult<com.nourtube.app.core.model.ChannelContent> =
            AppResult.Failure(AppError("unused"))
        override suspend fun fetchVideoDetails(videoId: String): AppResult<com.nourtube.app.core.model.VideoDetails> =
            AppResult.Failure(AppError("unused"))
        override suspend fun fetchComments(videoId: String): AppResult<List<com.nourtube.app.core.model.CommentItem>> =
            AppResult.Failure(AppError("unused"))
    }
}
