package com.nourtube.app.player

import androidx.lifecycle.SavedStateHandle
import androidx.media3.common.Player
import app.cash.turbine.test
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.NoVpnState
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val sampleVariant = StreamVariant(
        url = "https://example.com/BigBuckBunny.mp4",
        qualityLabel = "720p",
        heightPx = 720,
    )
    private val sampleSubtitle = SubtitleTrack(
        url = "https://example.com/BigBuckBunny.ar.vtt",
        languageCode = "ar",
        languageName = "Arabic",
        mimeType = "text/vtt",
    )
    private val sampleOptions = StreamOptions(
        variants = listOf(
            sampleVariant,
            StreamVariant(url = "https://example.com/BigBuckBunny.360p.mp4", qualityLabel = "360p", heightPx = 360),
        ),
        subtitles = listOf(sampleSubtitle),
        defaultVariantIndex = 0,
        title = "Big Buck Bunny",
        channelName = "Blender Foundation",
    )

    /** Resolves only once [complete] is called, so tests can observe the Loading state deterministically. */
    private class DeferredStreamResolver : StreamResolver {
        val optionsDeferred = CompletableDeferred<AppResult<StreamOptions>>()
        var requestedVideoId: String? = null

        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            throw UnsupportedOperationException("PlayerViewModel resolves via resolveOptions only")

        override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> {
            requestedVideoId = videoId
            return optionsDeferred.await()
        }
    }

    private class ImmediateStreamResolver(private val result: AppResult<StreamOptions>) : StreamResolver {
        /** Records whether the last resolveOptions asked for a cache-bypassing fetch. */
        var lastForceRefresh: Boolean? = null
        var requestedVideoId: String? = null

        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            throw UnsupportedOperationException("PlayerViewModel resolves via resolveOptions only")

        override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> {
            requestedVideoId = videoId
            lastForceRefresh = forceRefresh
            return result
        }
    }

    private class FakePlayerConnection : PlayerConnection {
        /**
         * Lets a test push a playback-stage failure, the way Media3's `onPlayerError` does on a
         * real device. `extraBufferCapacity = 1` mirrors the real connection so `tryEmit` succeeds
         * without a subscriber racing it.
         */
        val playbackFailures = MutableSharedFlow<PlaybackFailure>(extraBufferCapacity = 1)
        override fun playbackFailureSignal(): Flow<PlaybackFailure> = playbackFailures

        override val isPlaying = MutableStateFlow(false)
        override val isConnected = MutableStateFlow(false)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        var connectCalled = false
        var stopCallCount = 0
        var playedUrl: String? = null
        var playedVideoId: String? = null
        var playedTitle: String? = null
        var playedChannelName: String? = null
        var playedSubtitles: List<SubtitleTrack> = emptyList()
        var playStreamCallCount = 0
        var switchedUrl: String? = null
        var switchedSubtitles: List<SubtitleTrack> = emptyList()
        var switchVariantCallCount = 0
        var playbackSpeed: Float? = null
        var setPlaybackSpeedCallCount = 0
        var selectSubtitleCallCount = 0
        var selectedLanguageCode: String? = null
        var repeatModeEnabled: Boolean? = null
        var repeatModeCallCount = 0
        var volume: Float? = null
        var pauseCallCount = 0
        var playCallCount = 0

        // Round 9 resume-on-rewatch.
        var seekedToMs: Long? = null
        var stubCurrentPositionMs: Long = 0
        var stubDurationMs: Long = 0
        override fun seekTo(positionMs: Long) { seekedToMs = positionMs }
        override fun currentPositionMs(): Long = stubCurrentPositionMs
        override fun durationMs(): Long = stubDurationMs

        /**
         * Doubles as both [setVideoTrackDisabled]'s recorded value and [isVideoTrackDisabled]'s
         * backing state -- the same single-field "pre-existing session state, also updated by
         * later calls" pattern [volume] already uses for [setVolume]/[getVolume]. A test can seed
         * this to `true` *before* constructing the [PlayerViewModel] to simulate Music player mode
         * having been left enabled on the singleton controller by a previous video's ViewModel.
         */
        var videoTrackDisabled: Boolean? = null
        var setVideoTrackDisabledCallCount = 0

        /**
         * Simulates whatever the connected session already has loaded, independent of anything
         * this fake's own [playStream] records -- exactly like the real
         * `MediaControllerPlayerConnection`'s `@Singleton` controller, which can already be playing
         * something *before* a given [PlayerViewModel] is even constructed (e.g. started via
         * `VideoActionsViewModel.playInBackground`, or left running by a previous `PlayerViewModel`
         * that was destroyed on backgrounding). `null` (the default) matches a fresh/never-played
         * session, same as the real connection's [currentMediaId] before any `playStream` call.
         */
        var stubCurrentMediaId: String? = null

        /**
         * Simulates [Player.STATE_IDLE]/[Player.STATE_ENDED] on the connected session -- `true` (the
         * default) matches a fresh/never-played session, same as the real connection's
         * [isIdleOrEnded] before any `playStream` call. Set to `false` to simulate "already playing
         * or paused mid-video" for reattach tests.
         */
        var stubIsIdleOrEnded: Boolean = true

        /** v1.9.3: where playStream was told to begin -- the resume position, or 0. */
        var playedStartPositionMs: Long = -1L

        override suspend fun connect() {
            connectCalled = true
        }

        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) {
            playStreamCallCount++
            playedUrl = streamUrl
            playedStartPositionMs = startPositionMs
            playedVideoId = videoId
            playedTitle = title
            playedChannelName = channelName
            playedSubtitles = subtitles
        }

        override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) {
            switchedUrl = streamUrl
            switchedSubtitles = subtitles
            switchVariantCallCount++
        }

        override fun setPlaybackSpeed(speed: Float) {
            playbackSpeed = speed
            setPlaybackSpeedCallCount++
        }

        override fun selectSubtitle(languageCode: String?) {
            selectedLanguageCode = languageCode
            selectSubtitleCallCount++
        }

        override fun pause() {
            pauseCallCount++
        }

        override fun play() {
            playCallCount++
        }

        override fun stop() {
            stopCallCount++
            nowPlaying.value = null
        }

        override fun setRepeatMode(enabled: Boolean) {
            repeatModeEnabled = enabled
            repeatModeCallCount++
        }

        override fun setVolume(volume: Float) {
            this.volume = volume
        }

        override fun setVideoTrackDisabled(disabled: Boolean) {
            videoTrackDisabled = disabled
            setVideoTrackDisabledCallCount++
        }

        override fun currentMediaId(): String? = stubCurrentMediaId

        override fun isIdleOrEnded(): Boolean = stubIsIdleOrEnded

        override fun getVolume(): Float = volume ?: 1f

        override fun isVideoTrackDisabled(): Boolean = videoTrackDisabled ?: false

        override fun getPlaybackSpeed(): Float = playbackSpeed ?: 1f
    }

    /** Simulates the real [PlayerConnection.connect] throwing, e.g. a MediaController session-connect failure. */
    private class ThrowingConnectPlayerConnection : PlayerConnection {
        override val isPlaying = MutableStateFlow(false)
        override val isConnected = MutableStateFlow(false)
        override val nowPlaying = MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null

        override suspend fun connect() {
            throw SecurityException("session connect failed")
        }

        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) = Unit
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

    private class FakeFeatureGate(private val unlocked: Boolean) : FeatureGate {
        override fun isUnlocked(feature: Feature): Boolean = unlocked
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = MutableStateFlow(unlocked)
    }

    private class FakeResumePositionSource(
        private val positions: MutableMap<String, Long> = mutableMapOf(),
    ) : ResumePositionSource {
        val saved = mutableListOf<Triple<String, Long, Long>>()
        override suspend fun positionFor(videoId: String): Long = positions[videoId] ?: 0L
        override suspend fun save(videoId: String, positionMs: Long, durationMs: Long) {
            saved += Triple(videoId, positionMs, durationMs)
        }
    }

    private fun newViewModel(
        videoId: String = "big-buck-bunny",
        streamResolver: StreamResolver,
        playerConnection: PlayerConnection = FakePlayerConnection(),
        featureGate: FeatureGate = FakeFeatureGate(unlocked = false),
        resumePositions: ResumePositionSource = NoOpResumePositionSource,
        vpnState: VpnState = NoVpnState,
    ) = PlayerViewModel(
        savedStateHandle = SavedStateHandle(mapOf("videoId" to videoId)),
        streamResolver = streamResolver,
        playerConnection = playerConnection,
        featureGate = featureGate,
        resumePositions = resumePositions,
        vpnState = vpnState,
    )

    /** A [VpnState] a test can set, standing in for a device-level tunnel being up. */
    private class FakeVpnState(private val active: Boolean) : VpnState {
        override fun isActive(): Boolean = active
    }

    // ---- playback-stage failures (v1.15.0) ----

    /**
     * The self-healing case. YouTube signs `googlevideo` URLs against the exit address that
     * fetched them, so a stream resolved before a VPN came up is refused with 403 afterwards. The
     * video is fine and a fresh extraction fixes it, so the app re-resolves once rather than
     * dropping an error screen on the user.
     */
    @Test
    fun `a rejected stream URL re-resolves once instead of erroring`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = resolver, playerConnection = connection)
        assertEquals(PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals("an ordinary open must NOT bypass the cache", false, resolver.lastForceRefresh)
        val playsBefore = connection.playStreamCallCount

        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))

        assertEquals("should recover, not show an error", PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals("should have re-resolved and replayed", playsBefore + 1, connection.playStreamCallCount)
        // Without this the re-resolve is served the SAME cached links the CDN just refused, and
        // the whole recovery silently does nothing.
        assertEquals("the re-resolve must bypass the cache", true, resolver.lastForceRefresh)
    }

    /** Once only — a link that keeps being refused is a real answer, not a loop. */
    @Test
    fun `a second rejected stream URL stops re-resolving and reports it`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = resolver, playerConnection = connection)

        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))
        val playsAfterFirst = connection.playStreamCallCount
        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))

        assertTrue("second failure must surface", viewModel.uiState.value is PlayerUiState.Error)
        assertEquals("must not re-resolve again", playsAfterFirst, connection.playStreamCallCount)
    }

    /**
     * Muse 5 solution 4: a load that times out (now surfaced by the no-data retry cap instead of
     * retrying silently) runs the same forced-fallback recovery as a refused link.
     */
    @Test
    fun `a playback timeout recovers instead of erroring immediately`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = resolver, playerConnection = connection)
        val playsBefore = connection.playStreamCallCount

        connection.playbackFailures.emit(
            PlaybackFailure(
                NetworkFailureKind.TIMED_OUT,
                "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            ),
        )

        assertEquals("should recover, not show an error", PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals("recovery should replay", playsBefore + 1, connection.playStreamCallCount)
    }

    /** Muse 5 solution 4: when recovery is exhausted the error state carries the raw code. */
    @Test
    fun `a final playback failure carries its error code`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = resolver, playerConnection = connection)

        val failure = PlaybackFailure(
            NetworkFailureKind.STREAM_URL_REJECTED,
            "ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)",
        )
        connection.playbackFailures.emit(failure)
        connection.playbackFailures.emit(failure)

        val state = viewModel.uiState.value as PlayerUiState.Error
        assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)", state.errorCode)
    }

    /**
     * The report's headline requirement, at the playback stage: a rejected VPN exit must say so,
     * and must not be titled "This video can't be played".
     */
    @Test
    fun `a rejected VPN exit during playback names the VPN and does not blame the video`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = resolver,
            playerConnection = connection,
            vpnState = FakeVpnState(active = true),
        )

        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.VPN_IP_REJECTED))

        val state = viewModel.uiState.value as PlayerUiState.Error
        assertTrue(state.message, state.message.contains("VPN server"))
        assertTrue(state.message, state.message.contains("turn off"))
        assertNotEquals("This video can't be played", state.headline)
    }

    /** Without a tunnel up, the same failure must not send the user hunting for a VPN setting. */
    @Test
    fun `a playback failure without a VPN does not mention one`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = resolver,
            playerConnection = connection,
            vpnState = FakeVpnState(active = false),
        )

        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.DNS_UNRESOLVED))

        val state = viewModel.uiState.value as PlayerUiState.Error
        assertFalse(state.message, state.message.contains("VPN"))
    }

    /** An explicit user Retry re-arms the one-shot: they may have switched VPN server meanwhile. */
    @Test
    fun `retry re-arms the automatic re-resolve`() = runTest {
        val resolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val connection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = resolver, playerConnection = connection)

        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))
        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))
        assertTrue(viewModel.uiState.value is PlayerUiState.Error)

        viewModel.retry()
        val playsAfterRetry = connection.playStreamCallCount
        connection.playbackFailures.emit(PlaybackFailure(NetworkFailureKind.STREAM_URL_REJECTED))

        assertEquals("re-resolve should be available again", PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals(playsAfterRetry + 1, connection.playStreamCallCount)
    }

    /**
     * v1.9.3: the saved position is handed to [PlayerConnection.playStream] itself, not applied as
     * a `seekTo` afterwards.
     *
     * These two tests used to assert the opposite (`seekedToMs == 42_000`) and passed the whole
     * time the owner's "it started from the beginning" bug was live — because a seek issued *here*
     * is only reached on the player screen's own fresh-open path, and the paths that actually
     * restarted their videos (background/popup playback, queue auto-advance) never came through it.
     * Asserting the start position travels WITH the play command is what covers all of them.
     */
    @Test
    fun `a fresh open starts playback at the saved position`() = runTest {
        val playerConnection = FakePlayerConnection()
        val resume = FakeResumePositionSource(mutableMapOf("big-buck-bunny" to 42_000L))
        newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
            resumePositions = resume,
        )
        assertEquals(42_000L, playerConnection.playedStartPositionMs)
        // No separate seek: seeking after the fact is what left a visible flash of frame 0.
        assertNull(playerConnection.seekedToMs)
    }

    @Test
    fun `a fresh open with no saved position starts at zero`() = runTest {
        val playerConnection = FakePlayerConnection()
        newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
            resumePositions = FakeResumePositionSource(),
        )
        assertEquals(0L, playerConnection.playedStartPositionMs)
        assertNull(playerConnection.seekedToMs)
    }

    /** The resume notice ("Resumed from 0:42 · Start over") only appears when it really resumed. */
    @Test
    fun `resuming surfaces the resumed-from position, and clears on request`() = runTest {
        val resume = FakeResumePositionSource(mutableMapOf("big-buck-bunny" to 42_000L))
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = FakePlayerConnection(),
            resumePositions = resume,
        )
        assertEquals(42_000L, viewModel.resumedFromMs.value)
        viewModel.clearResumeNotice()
        assertEquals(0L, viewModel.resumedFromMs.value)
    }

    @Test
    fun `starting from the beginning surfaces no resume notice`() = runTest {
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = FakePlayerConnection(),
            resumePositions = FakeResumePositionSource(),
        )
        assertEquals(0L, viewModel.resumedFromMs.value)
    }

    @Test
    fun `saveProgress persists the current position and duration`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentPositionMs = 30_000
            stubDurationMs = 120_000
        }
        val resume = FakeResumePositionSource()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
            resumePositions = resume,
        )
        viewModel.saveProgress()
        assertEquals(Triple("big-buck-bunny", 30_000L, 120_000L), resume.saved.single())
    }

    @Test
    fun `saveProgress is a no-op when position or duration is not meaningful yet`() = runTest {
        val playerConnection = FakePlayerConnection() // position/duration both 0
        val resume = FakeResumePositionSource()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
            resumePositions = resume,
        )
        viewModel.saveProgress()
        assertTrue(resume.saved.isEmpty())
    }

    @Test
    fun `uiState starts Loading then becomes Ready once the stream resolves`() = runTest {
        val streamResolver = DeferredStreamResolver()
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.uiState.test {
            assertEquals(PlayerUiState.Loading, awaitItem())

            streamResolver.optionsDeferred.complete(AppResult.Success(sampleOptions))

            assertEquals(PlayerUiState.Ready, awaitItem())
        }

        assertEquals("big-buck-bunny", streamResolver.requestedVideoId)
        assertTrue(playerConnection.connectCalled)
        assertEquals(1, playerConnection.playStreamCallCount)
        assertEquals(sampleVariant.url, playerConnection.playedUrl)
        assertEquals("big-buck-bunny", playerConnection.playedVideoId)
        // Round 6 Task 5: the real resolved title/channel are stamped as media metadata (what the
        // notification renders), not the raw videoId that used to be passed here.
        assertEquals("Big Buck Bunny", playerConnection.playedTitle)
        assertEquals("Blender Foundation", playerConnection.playedChannelName)
        assertEquals(sampleOptions.subtitles, playerConnection.playedSubtitles)
    }

    @Test
    fun `playStream falls back to the videoId when the resolved title is blank`() = runTest {
        // A video whose extractor returned no name (blank title) must not produce an empty
        // notification -- init falls back to the videoId so there's always something to show.
        val blankTitleOptions = sampleOptions.copy(title = "", channelName = "")
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            videoId = "no-title-vid",
            streamResolver = ImmediateStreamResolver(AppResult.Success(blankTitleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.uiState.test {
            assertEquals(PlayerUiState.Ready, awaitItem())
        }

        assertEquals("no-title-vid", playerConnection.playedTitle)
        assertEquals("", playerConnection.playedChannelName)
    }

    @Test
    fun `uiState becomes Error when the stream resolver fails`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Failure(AppError("no sample stream")))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            videoId = "unknown-id",
            streamResolver = streamResolver,
            playerConnection = playerConnection,
        )

        viewModel.uiState.test {
            assertEquals(PlayerUiState.Error("no sample stream"), awaitItem())
        }

        assertNull(playerConnection.playedUrl)
    }

    @Test
    fun `uiState becomes Error instead of crashing when playerConnection connect throws`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = ThrowingConnectPlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state is PlayerUiState.Error)
        }
    }

    @Test
    fun `isBackgroundPlaybackUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isBackgroundPlaybackUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `isPopupPlayerUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isPopupPlayerUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `isDownloadsUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isDownloadsUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `isScreenRecordUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isScreenRecordUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `controlsUiState reflects the resolved variants, subtitles, and default index once ready`() = runTest {
        val streamResolver = DeferredStreamResolver()
        val viewModel = newViewModel(streamResolver = streamResolver)

        viewModel.controlsUiState.test {
            assertEquals(PlayerControlsUiState(), awaitItem())

            streamResolver.optionsDeferred.complete(AppResult.Success(sampleOptions))

            val ready = awaitItem()
            assertEquals(sampleOptions.variants, ready.variants)
            assertEquals(sampleOptions.defaultVariantIndex, ready.selectedVariantIndex)
            assertEquals(sampleOptions.subtitles, ready.subtitles)
            assertNull(ready.selectedSubtitleTrack)
            assertEquals(1f, ready.speed)
        }
    }

    @Test
    fun `selectVariant switches the connection and updates the selected index`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectVariant(1)

        assertEquals(1, viewModel.controlsUiState.value.selectedVariantIndex)
        assertEquals(sampleOptions.variants[1].url, playerConnection.switchedUrl)
        assertEquals(sampleOptions.subtitles, playerConnection.switchedSubtitles)
    }

    @Test
    fun `selectVariant is a no-op for an out-of-range index`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectVariant(99)

        assertEquals(0, viewModel.controlsUiState.value.selectedVariantIndex)
        assertEquals(0, playerConnection.switchVariantCallCount)
    }

    @Test
    fun `selectVariant is a no-op when re-selecting the already-selected index`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectVariant(0)

        assertEquals(0, playerConnection.switchVariantCallCount)
    }

    @Test
    fun `selectSpeed updates state and forwards to the connection`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectSpeed(1.5f)

        assertEquals(1.5f, viewModel.controlsUiState.value.speed)
        assertEquals(1.5f, playerConnection.playbackSpeed)
    }

    // ---- hold-speed gesture (review findings 1/2: PlayerScreen's videoSurfaceGestures delegates
    // the actual speed bookkeeping to these two methods rather than owning speedBeforeHold itself,
    // so the "restore only if unchanged" guard is unit-testable here without a Compose UI harness)

    @Test
    fun `beginHoldSpeedGesture jumps playback to the hold multiplier`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.beginHoldSpeedGesture(3f)

        assertEquals(3f, viewModel.controlsUiState.value.speed)
        assertEquals(3f, playerConnection.playbackSpeed)
    }

    @Test
    fun `endHoldSpeedGesture restores the pre-hold speed when nothing changed it mid-hold`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )
        viewModel.selectSpeed(1.5f)

        viewModel.beginHoldSpeedGesture(3f)
        viewModel.endHoldSpeedGesture()

        assertEquals(1.5f, viewModel.controlsUiState.value.speed)
        assertEquals(1.5f, playerConnection.playbackSpeed)
    }

    @Test
    fun `endHoldSpeedGesture keeps a speed explicitly chosen mid-hold instead of stomping it`() = runTest {
        // Simulates the review's exact scenario: a second finger opens the T7 speed chip/menu
        // while the hold-speed finger is still down, and the user picks 2x. Releasing the hold
        // must not silently revert that explicit choice back to the pre-hold speed.
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )
        viewModel.selectSpeed(1f)

        viewModel.beginHoldSpeedGesture(3f)
        viewModel.selectSpeed(2f)
        viewModel.endHoldSpeedGesture()

        assertEquals(2f, viewModel.controlsUiState.value.speed)
        assertEquals(2f, playerConnection.playbackSpeed)
    }

    @Test
    fun `endHoldSpeedGesture without a preceding beginHoldSpeedGesture is a no-op`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )
        viewModel.selectSpeed(1.5f)

        viewModel.endHoldSpeedGesture()

        assertEquals(1.5f, viewModel.controlsUiState.value.speed)
    }

    @Test
    fun `a second endHoldSpeedGesture call after the first is a no-op, not a double restore`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )
        viewModel.selectSpeed(1.5f)

        viewModel.beginHoldSpeedGesture(3f)
        viewModel.endHoldSpeedGesture()
        viewModel.selectSpeed(2f)
        viewModel.endHoldSpeedGesture()

        assertEquals(2f, viewModel.controlsUiState.value.speed)
    }

    @Test
    fun `selectSubtitle updates state and forwards the language code`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectSubtitle(sampleSubtitle)

        assertEquals(sampleSubtitle, viewModel.controlsUiState.value.selectedSubtitleTrack)
        assertEquals("ar", playerConnection.selectedLanguageCode)
    }

    @Test
    fun `selectSubtitle with null turns captions off`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.selectSubtitle(sampleSubtitle)
        viewModel.selectSubtitle(null)

        assertNull(viewModel.controlsUiState.value.selectedSubtitleTrack)
        assertNull(playerConnection.selectedLanguageCode)
        assertEquals(2, playerConnection.selectSubtitleCallCount)
    }

    // ---- setRepeatEnabled ----

    @Test
    fun `setRepeatEnabled true forwards repeat-one to the connection`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.setRepeatEnabled(true)

        assertEquals(true, playerConnection.repeatModeEnabled)
        assertEquals(1, playerConnection.repeatModeCallCount)
    }

    @Test
    fun `setRepeatEnabled false forwards repeat-off to the connection`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.setRepeatEnabled(false)

        assertEquals(false, playerConnection.repeatModeEnabled)
    }

    // ---- mute doesn't leak across videos (review finding 3) ----

    @Test
    fun `a fresh PlayerViewModel resets the connection's volume to 1f once playback starts`() = runTest {
        // MediaControllerPlayerConnection's real controller is a singleton that outlives any one
        // PlayerViewModel/video (see its class doc) -- toggleMute's setVolume(0f) from a *previous*
        // video would otherwise still be in effect on this fresh video's connection even though
        // _isMuted here defaults to false. Asserting on the connection's volume (not just isMuted)
        // is the point: this is exactly the gap the review finding describes -- UI state alone
        // looking right was never the bug.
        val playerConnection = FakePlayerConnection()

        newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(1f, playerConnection.volume)
    }

    // ---- reattach vs. fresh open (Round 5 Task 9 review, Critical + Important findings) ----
    //
    // PlayerViewModel.init used to call playStream/setVolume(1f) unconditionally on every
    // construction, even when the connected session was already playing this same video (e.g.
    // re-navigating to the Player screen after backgrounding, or after
    // VideoActionsViewModel.playInBackground started it). playStream's setMediaItem restarts
    // position to 0, and setVolume(1f) silently discards a mute the user set before leaving --
    // neither should happen on a true reattach.

    @Test
    fun `init does not call playStream or reset volume when the connection already has this video active`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            // Simulates a mute set before backgrounding, still in effect on the singleton
            // controller -- must survive the reattach untouched.
            volume = 0f
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals(0, playerConnection.playStreamCallCount)
        assertNull(playerConnection.playedUrl)
        // Still 0f (the pre-existing mute), not reset back to 1f.
        assertEquals(0f, playerConnection.volume)
    }

    @Test
    fun `reattach becomes Ready immediately without waiting for stream options to resolve`() = runTest {
        // Round 6 A3: reopening a live video (e.g. tapping the mini-player) must show the player
        // instantly, not block on a network resolveOptions call. Here resolveOptions never completes,
        // yet the reattach must still be Ready right away.
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
        }
        val streamResolver = DeferredStreamResolver()

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = streamResolver,
            playerConnection = playerConnection,
        )

        assertEquals(PlayerUiState.Ready, viewModel.uiState.value)
        assertEquals(0, playerConnection.playStreamCallCount)
    }

    @Test
    fun `init still resolves stream options and syncs isMuted from the connection on reattach`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            volume = 0f
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        val controls = viewModel.controlsUiState.value
        assertEquals(sampleOptions.variants, controls.variants)
        assertEquals(sampleOptions.defaultVariantIndex, controls.selectedVariantIndex)
        assertEquals(sampleOptions.subtitles, controls.subtitles)
        assertTrue(viewModel.isMuted.value)
    }

    @Test
    fun `init syncs isMuted false on reattach when the connection is unmuted`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            volume = 1f
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertFalse(viewModel.isMuted.value)
    }

    @Test
    fun `init takes the fresh playStream path and resets volume when the connection holds a different video`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "some-other-video"
            stubIsIdleOrEnded = false
        }

        newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(1, playerConnection.playStreamCallCount)
        assertEquals(sampleVariant.url, playerConnection.playedUrl)
        assertEquals("big-buck-bunny", playerConnection.playedVideoId)
        assertEquals(1f, playerConnection.volume)
    }

    @Test
    fun `init takes the fresh playStream path when the matching video is idle or ended, not a live reattach`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = true
        }

        newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(1, playerConnection.playStreamCallCount)
        assertEquals(1f, playerConnection.volume)
    }

    // ---- Music player mode leak across reattach/fresh-open (Round 5 Task 9 fix-pass re-review,
    // remaining Important finding) ----
    //
    // setVideoTrackDisabled is the same kind of player-level, singleton-controller-persisted
    // setting setVolume is -- Music player mode enabled on one video leaks onto the next
    // open/reattach unless init explicitly syncs (reattach) or resets (fresh) it, exactly like the
    // isMuted/getVolume pattern above.

    @Test
    fun `init syncs isMusicPlayerMode true on reattach when the connection has the video track disabled`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            // Simulates Music player mode enabled before backgrounding, still in effect on the
            // singleton controller -- must be reflected in the new ViewModel's isMusicPlayerMode
            // rather than defaulting to false and rendering a black video surface over live audio.
            videoTrackDisabled = true
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertTrue(viewModel.isMusicPlayerMode.value)
        // A sync, not a fresh call -- the reattach branch must only read the existing state, not
        // reissue setVideoTrackDisabled.
        assertEquals(0, playerConnection.setVideoTrackDisabledCallCount)
    }

    @Test
    fun `init syncs isMusicPlayerMode false on reattach when the connection has the video track enabled`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            videoTrackDisabled = false
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertFalse(viewModel.isMusicPlayerMode.value)
    }

    @Test
    fun `init resets the connection's video track to enabled on a fresh open`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            // Simulates Music player mode left enabled by a previous video's ViewModel, still in
            // effect on the singleton controller -- the exact analogue of the stale-volume bug
            // setVolume(1f) on this same fresh path already fixes.
            videoTrackDisabled = true
        }

        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(false, playerConnection.videoTrackDisabled)
        assertFalse(viewModel.isMusicPlayerMode.value)
    }

    // ---- Playback speed leak across reattach/fresh-open (final-review Critical finding) ----
    //
    // setPlaybackSpeed is the same kind of player-level, singleton-controller-persisted setting
    // setVolume/setVideoTrackDisabled are -- a speed set on one video (via the T7 speed chip or a
    // T8 hold-speed gesture) leaks onto the next open/reattach unless init explicitly syncs
    // (reattach) or resets (fresh) it, exactly like the isMuted/getVolume and
    // isMusicPlayerMode/isVideoTrackDisabled patterns above. T9's reset/sync pass covered volume
    // and video-track-disabled but never revisited speed -- this is that fix.

    @Test
    fun `init resets the connection's playback speed to 1f on a fresh open`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            // Simulates 2x speed left in effect by a previous video's ViewModel (T7 speed chip or
            // T8 hold-speed gesture), still in effect on the singleton controller -- the exact
            // analogue of the stale-volume/stale-video-track bugs setVolume(1f)/
            // setVideoTrackDisabled(false) on this same fresh path already fix.
            playbackSpeed = 2f
        }

        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(1f, playerConnection.playbackSpeed)
        assertEquals(1f, viewModel.controlsUiState.value.speed)
    }

    @Test
    fun `init syncs controlsUiState speed from the connection on reattach instead of assuming 1x`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            // Simulates 2x speed set via the T7 speed chip before backgrounding, still in effect
            // on the singleton controller -- must be reflected in the new ViewModel's
            // controlsUiState rather than defaulting to the construction-time 1f every
            // PlayerControlsUiState starts at.
            playbackSpeed = 2f
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(2f, viewModel.controlsUiState.value.speed)
        // A sync, not a fresh call -- the reattach branch must only read the existing speed, not
        // reissue setPlaybackSpeed (which would be indistinguishable from a real reset here).
        assertEquals(0, playerConnection.setPlaybackSpeedCallCount)
    }

    @Test
    fun `init syncs controlsUiState speed to 1x on reattach when the connection is already at normal speed`() = runTest {
        val playerConnection = FakePlayerConnection().apply {
            stubCurrentMediaId = "big-buck-bunny"
            stubIsIdleOrEnded = false
            playbackSpeed = 1f
        }

        val viewModel = newViewModel(
            videoId = "big-buck-bunny",
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertEquals(1f, viewModel.controlsUiState.value.speed)
    }

    // ---- toggleMute ----

    @Test
    fun `toggleMute mutes then unmutes, forwarding volume to the connection`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.toggleMute()

        assertTrue(viewModel.isMuted.value)
        assertEquals(0f, playerConnection.volume)

        viewModel.toggleMute()

        assertFalse(viewModel.isMuted.value)
        assertEquals(1f, playerConnection.volume)
    }

    // ---- selectSleepTimer ----

    @Test
    fun `selectSleepTimer reflects the selected duration immediately`() = runTest {
        val viewModel = newViewModel(streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)))

        viewModel.selectSleepTimer(45)

        assertEquals(45, viewModel.sleepTimerMinutes.value)
    }

    @Test
    fun `selectSleepTimer pauses playback once its delay elapses, then resets to Off`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.selectSleepTimer(15)
        // The delayed pause runs on Dispatchers.Main (= testDispatcher, set in setUp()), which is its
        // own independent TestCoroutineScheduler from runTest's -- advanced directly here rather than
        // via this block's own (unrelated) virtual clock.
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, playerConnection.pauseCallCount)
        assertNull(viewModel.sleepTimerMinutes.value)
    }

    @Test
    fun `selectSleepTimer with a new duration cancels the previous timer instead of stacking`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.selectSleepTimer(15)
        viewModel.selectSleepTimer(30)
        testDispatcher.scheduler.advanceUntilIdle()

        // Exactly one pause -- the cancelled 15-minute timer must not also fire.
        assertEquals(1, playerConnection.pauseCallCount)
    }

    @Test
    fun `selecting Off cancels a running timer before it ever pauses`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.selectSleepTimer(15)
        viewModel.selectSleepTimer(null)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, playerConnection.pauseCallCount)
        assertNull(viewModel.sleepTimerMinutes.value)
    }

    // ---- setMusicPlayerMode / isMusicPlayerMode ----

    @Test
    fun `isMusicPlayerMode defaults to false`() = runTest {
        val viewModel = newViewModel(streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)))

        assertFalse(viewModel.isMusicPlayerMode.value)
    }

    @Test
    fun `setMusicPlayerMode true flips isMusicPlayerMode and disables the video track`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.setMusicPlayerMode(true)

        assertTrue(viewModel.isMusicPlayerMode.value)
        assertEquals(true, playerConnection.videoTrackDisabled)
    }

    @Test
    fun `setMusicPlayerMode false re-enables the video track`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )
        viewModel.setMusicPlayerMode(true)

        viewModel.setMusicPlayerMode(false)

        assertFalse(viewModel.isMusicPlayerMode.value)
        assertEquals(false, playerConnection.videoTrackDisabled)
        // 3, not 2: init's fresh-open path now also calls setVideoTrackDisabled(false) once
        // (the Round 5 Task 9 fix-pass re-review fix, mirroring setVolume(1f)), before this test's
        // own setMusicPlayerMode(true)/setMusicPlayerMode(false) pair adds two more.
        assertEquals(3, playerConnection.setVideoTrackDisabledCallCount)
    }

    @Test
    fun `setMusicPlayerMode never touches playback itself`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        viewModel.setMusicPlayerMode(true)

        assertEquals(0, playerConnection.pauseCallCount)
        // playedUrl/playedTitle only ever get set by PlayerViewModel.init's own playStream call
        // (asserted elsewhere) -- setMusicPlayerMode must not issue a second one.
        assertEquals("Big Buck Bunny", playerConnection.playedTitle)
    }

    // ---- v1.16.1: phone audio files open in Music player mode ----

    @Test
    fun `an audio file opens in Music player mode with the video track disabled`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions.copy(isAudioFile = true))),
            playerConnection = playerConnection,
        )

        assertTrue(viewModel.isMusicPlayerMode.value)
        assertEquals(true, playerConnection.videoTrackDisabled)
        assertTrue(AutoMusicMode.active)
    }

    @Test
    fun `a video still opens with the video surface`() = runTest {
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions)),
            playerConnection = playerConnection,
        )

        assertFalse(viewModel.isMusicPlayerMode.value)
        assertEquals(false, playerConnection.videoTrackDisabled)
        assertFalse(AutoMusicMode.active)
    }

    @Test
    fun `switching Music mode by hand makes it the user's choice`() = runTest {
        val viewModel = newViewModel(
            streamResolver = ImmediateStreamResolver(AppResult.Success(sampleOptions.copy(isAudioFile = true))),
        )

        viewModel.setMusicPlayerMode(true)

        assertFalse(AutoMusicMode.active)
    }
}
