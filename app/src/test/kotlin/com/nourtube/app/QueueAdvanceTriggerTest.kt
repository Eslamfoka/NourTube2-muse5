package com.nourtube.app

import androidx.media3.common.Player
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.player.NoOpResumePositionSource
import com.nourtube.app.player.NowPlaying
import com.nourtube.app.player.PlaybackCommands
import com.nourtube.app.player.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.inject.Provider

/**
 * v1.11.4 regression: **the queue must advance without any UI in existence.**
 *
 * The owner reported that queued videos stopped playing once the current one finished. Root cause:
 * `playbackEndedSignal()` and `PlaybackCommands.skipNext` are `replay = 0` hot flows, and their only
 * collectors were two `LaunchedEffect`s inside `NourTubeApp`'s Compose scaffold. An emission with no
 * subscriber is discarded, so once Android destroyed `MainActivity` under still-running background
 * playback — routine on the owner's phone — every "video finished" went nowhere and the queue froze.
 *
 * These tests deliberately construct NO ViewModel and NO composition; the only thing standing
 * between the signal and the next video playing is [QueueAdvanceTrigger]. Before the fix there was
 * nothing here to construct at all, which is exactly the point.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QueueAdvanceTriggerTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String) = Video(id = id, title = "V$id", channelName = "C", thumbnailUrl = "", durationSeconds = 1)

    @Test
    fun `a video ending plays the next queued one with no UI collector`() = runTest {
        val queue = PlayQueue().apply { add(video("a")); add(video("b")) }
        val connection = FakeConn()
        val advancer = advancer(queue, connection)

        QueueAdvanceTrigger(connection, Provider { advancer }).start()
        connection.endPlayback()

        assertEquals("a", connection.lastPlayedVideoId)
        assertEquals(listOf("b"), queue.items.value.map { it.id })
        // The player screen is what the request is FOR -- it is published either way, and simply
        // goes unread when nothing is on screen to read it.
        assertEquals("a", advancer.pendingNavigation.value?.video?.id)
    }

    @Test
    fun `the notification skip-next button plays the next queued one with no UI collector`() = runTest {
        val queue = PlayQueue().apply { add(video("a")) }
        val connection = FakeConn()
        val advancer = advancer(queue, connection)

        QueueAdvanceTrigger(connection, Provider { advancer }).start()
        PlaybackCommands.requestSkipNext()

        assertEquals("a", connection.lastPlayedVideoId)
        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `two ends in a row walk the queue one item at a time`() = runTest {
        val queue = PlayQueue().apply { add(video("a")); add(video("b")) }
        val connection = FakeConn()
        val advancer = advancer(queue, connection)

        QueueAdvanceTrigger(connection, Provider { advancer }).start()
        connection.endPlayback()
        connection.endPlayback()

        assertEquals("b", connection.lastPlayedVideoId)
        assertEquals(listOf("a", "b"), connection.playedVideoIds)
        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `start is idempotent so one end never advances twice`() = runTest {
        val queue = PlayQueue().apply { add(video("a")); add(video("b")) }
        val connection = FakeConn()
        val advancer = advancer(queue, connection)
        val trigger = QueueAdvanceTrigger(connection, Provider { advancer })

        trigger.start()
        trigger.start()
        connection.endPlayback()

        assertEquals(listOf("a"), connection.playedVideoIds)
    }

    @Test
    fun `the session is reconnected before the next video is started`() {
        // playStream is a silent no-op on a disconnected MediaController, so an advance that skipped
        // this would report success while nothing played -- the second way the next video could
        // "not work" after a process trim tore the controller down.
        val queue = PlayQueue().apply { add(video("a")) }
        val connection = FakeConn()
        val advancer = advancer(queue, connection)

        QueueAdvanceTrigger(connection, Provider { advancer }).start()
        connection.endPlayback()

        assertEquals(listOf("connect", "play:a"), connection.calls)
    }

    private fun advancer(queue: PlayQueue, connection: PlayerConnection) = QueueAutoAdvancer(
        queue,
        FakeHistory(),
        FakeStreamResolver(),
        connection,
        NoOpResumePositionSource,
    )

    private class FakeHistory : WatchHistoryRepository {
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) = Unit
        override suspend fun clear() = Unit
    }

    private class FakeStreamResolver : StreamResolver {
        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            AppResult.Failure(AppError("the advancer plays via resolveOptions"))
        override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> =
            AppResult.Success(StreamOptions(variants = listOf(StreamVariant("https://stream/$videoId.mp4", "720p", 720)), subtitles = emptyList(), defaultVariantIndex = 0))
    }

    /** A PlayerConnection whose "video finished" signal the test drives directly, as the real session does. */
    private class FakeConn : PlayerConnection {
        val calls = mutableListOf<String>()
        val playedVideoIds = mutableListOf<String>()
        val lastPlayedVideoId: String? get() = playedVideoIds.lastOrNull()

        // Same shape as the real MediaControllerPlayerConnection's signal, replay = 0 included --
        // which is the whole point: an end emitted with nobody subscribed is gone.
        private val ended = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        override fun playbackEndedSignal(): Flow<Unit> = ended.asSharedFlow()

        /**
         * Ends the video, first asserting that something is actually listening. Checking
         * `tryEmit`'s return value would NOT do: it reports true on a subscriber-less `replay = 0`
         * flow and silently discards the value, which is precisely the bug these tests cover.
         */
        fun endPlayback() {
            assertEquals("nobody is subscribed -- the end signal would be discarded", 1, ended.subscriptionCount.value)
            ended.tryEmit(Unit)
        }

        override val isPlaying = MutableStateFlow(false)
        override val isConnected = MutableStateFlow(true)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        override suspend fun connect() { calls += "connect" }
        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) {
            calls += "play:$videoId"
            playedVideoIds += videoId
        }
        override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun selectSubtitle(languageCode: String?) = Unit
        override fun pause() = Unit
        override fun play() = Unit
        override fun stop() = Unit
        override fun setRepeatMode(enabled: Boolean) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun setVideoTrackDisabled(disabled: Boolean) = Unit
        override fun currentMediaId(): String? = null
        override fun isIdleOrEnded(): Boolean = true
        override fun getVolume(): Float = 1f
        override fun isVideoTrackDisabled(): Boolean = false
        override fun getPlaybackSpeed(): Float = 1f
    }
}
