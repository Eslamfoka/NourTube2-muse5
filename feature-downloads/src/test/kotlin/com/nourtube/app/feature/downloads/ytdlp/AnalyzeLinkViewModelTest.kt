package com.nourtube.app.feature.downloads.ytdlp

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.extractor.api.YoutubeDownloadInfo
import com.nourtube.app.extractor.api.YoutubeDownloadProbe
import com.nourtube.app.extractor.api.YoutubeTrack
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpDownloadRequest
import com.nourtube.app.ytdlp.YtDlpEngine
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import com.nourtube.app.ytdlp.YtDlpProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyzeLinkViewModelTest {

    private val option = QualityOption(QualityOption.Kind.VIDEO, "720p", "sel", "mp4", 10L, 720)
    private val media = AnalyzedMedia("https://x/v", "Title", null, 10, null, "Site", listOf(option), null)

    private class FakeEngine(var result: () -> AnalyzedMedia) : YtDlpEngine {
        override val updating = kotlinx.coroutines.flow.MutableStateFlow(false)
        val analyzed = mutableListOf<String>()
        override suspend fun ensureReady() = Unit
        override suspend fun analyze(url: String, userAgent: String?): AnalyzedMedia {
            analyzed += url
            return result()
        }
        override suspend fun download(request: YtDlpDownloadRequest, workDir: File, processId: String, onProgress: (YtDlpProgress) -> Unit): File =
            error("not used")
        override fun cancel(processId: String) = false
        override suspend fun update(): String? = "2026.11.30"
        override suspend fun version(): String? = null
    }

    private class FakeQueue : LinkDownloadQueue {
        val enqueued = mutableListOf<Pair<AnalyzedMedia, QualityOption>>()
        val cancelled = mutableListOf<String>()
        override fun enqueue(media: AnalyzedMedia, option: QualityOption, userAgent: String?): String {
            enqueued += media to option
            return "job-${enqueued.size}"
        }
        override fun pause(key: String) = Unit
        override fun resume(key: String) = Unit
        override fun cancel(key: String) { cancelled += key }
    }

    private object NoYoutube : YoutubeDownloadProbe {
        override fun youtubeVideoId(url: String): String? = null
        override suspend fun probe(videoId: String): AppResult<YoutubeDownloadInfo> = error("not YouTube")
    }

    private class FakeYoutube(private val result: AppResult<YoutubeDownloadInfo>) : YoutubeDownloadProbe {
        override fun youtubeVideoId(url: String): String? = if ("youtube" in url) "abcdefghijk" else null
        override suspend fun probe(videoId: String) = result
    }

    private val ytInfo = YoutubeDownloadInfo(
        videoId = "abcdefghijk", title = "YT", thumbnailUrl = null, durationSeconds = 5, uploader = "U",
        videoTracks = listOf(YoutubeTrack(720, 30, 100, 2_000_000, hasAudio = false)),
        audioTracks = listOf(YoutubeTrack(null, null, 10, 128_000, hasAudio = true)),
    )

    @Test
    fun `YouTube links use the fast NewPipe probe and never start yt-dlp`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), FakeYoutube(AppResult.Success(ytInfo)), favs)
        vm.analyzeShared("https://www.youtube.com/watch?v=abcdefghijk")
        assertTrue(engine.analyzed.isEmpty())
        val ready = vm.state.value.phase as AnalyzeUiState.Phase.Ready
        assertEquals(listOf("720p", "MP3"), ready.media.options.map { it.label })
        assertEquals(110L, ready.media.options[0].estimatedBytes)
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", ready.media.sourceUrl)
    }

    @Test
    fun `when NewPipe fails, yt-dlp still reads the YouTube link`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), FakeYoutube(AppResult.Failure(AppError("boom"))), favs)
        vm.analyzeShared("https://www.youtube.com/watch?v=abcdefghijk")
        assertEquals(1, engine.analyzed.size)
        assertEquals(AnalyzeUiState.Phase.Ready(media), vm.state.value.phase)
    }

    private class FakeFavorites : com.nourtube.app.feature.downloads.favorites.Favorites {
        val added = mutableListOf<AnalyzedMedia>()
        override val items = kotlinx.coroutines.flow.MutableStateFlow(emptyList<com.nourtube.app.feature.downloads.favorites.FavoriteItem>())
        override fun addUrl(text: String) = com.nourtube.app.feature.downloads.favorites.AddResult.ADDED
        override fun addAnalyzed(media: AnalyzedMedia): Boolean {
            if (added.any { it.sourceUrl == media.sourceUrl }) return false
            added += media
            return true
        }
        override fun retry(id: String) = Unit
        override fun remove(id: String) = Unit
        override fun removeAll() = Unit
    }

    private val favs = FakeFavorites()

    @Test
    fun `add to favorites saves the analyzed media once`() {
        val vm = AnalyzeLinkViewModel(FakeEngine { media }, FakeQueue(), NoYoutube, favs)
        vm.analyzeShared("https://x/v")
        vm.addToFavorites()
        vm.addToFavorites()
        assertEquals(listOf(media), favs.added)
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shared text is reduced to its link and analyzed`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.analyzeShared("Look at this! https://www.instagram.com/reel/abc/?igsh=1 via app")
        assertEquals(listOf("https://www.instagram.com/reel/abc/?igsh=1"), engine.analyzed)
        assertEquals(AnalyzeUiState.Phase.Ready(media), vm.state.value.phase)
    }

    @Test
    fun `text without a link is an error, and nothing is analyzed`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.onInputChange("hello")
        vm.analyze()
        assertTrue(engine.analyzed.isEmpty())
        assertEquals(YtDlpFailure.UNSUPPORTED_URL, (vm.state.value.phase as AnalyzeUiState.Phase.Error).failure)
    }

    @Test
    fun `engine failure keeps its reason and detail for the error card`() {
        val engine = FakeEngine { throw YtDlpException(YtDlpFailure.PRIVATE, "ERROR: Private video") }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.analyzeShared("https://youtu.be/x")
        val error = vm.state.value.phase as AnalyzeUiState.Phase.Error
        assertEquals(YtDlpFailure.PRIVATE, error.failure)
        assertEquals("ERROR: Private video", error.detail)
    }

    @Test
    fun `picking a quality enqueues exactly that option`() {
        val queue = FakeQueue()
        val vm = AnalyzeLinkViewModel(FakeEngine { media }, queue, NoYoutube, favs)
        vm.analyzeShared("https://x/v")
        vm.download(option)
        assertEquals(listOf(media to option), queue.enqueued)
    }

    @Test
    fun `undo from the snackbar cancels that exact job`() {
        val queue = FakeQueue()
        val vm = AnalyzeLinkViewModel(FakeEngine { media }, queue, NoYoutube, favs)
        vm.analyzeShared("https://x/v")
        vm.download(option)
        vm.cancelDownload("job-1")
        assertEquals(listOf("job-1"), queue.cancelled)
    }

    @Test
    fun `the same shared link twice is analyzed once`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.analyzeShared("https://x/v")
        vm.analyzeShared("https://x/v")
        assertEquals(1, engine.analyzed.size)
    }

    @Test
    fun `a typed but unchecked link is still checked when shared`() {
        val engine = FakeEngine { media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.onInputChange("https://x/typed")
        vm.analyzeShared("https://x/typed")
        assertEquals(listOf("https://x/typed"), engine.analyzed)
    }

    @Test
    fun `a link whose last check failed is checked again when shared again`() {
        var fail = true
        val engine = FakeEngine { if (fail) throw YtDlpException(YtDlpFailure.NETWORK, null) else media }
        val vm = AnalyzeLinkViewModel(engine, FakeQueue(), NoYoutube, favs)
        vm.analyzeShared("https://x/v")
        fail = false
        vm.analyzeShared("https://x/v")
        assertEquals(2, engine.analyzed.size)
        assertEquals(AnalyzeUiState.Phase.Ready(media), vm.state.value.phase)
    }
}
