package com.nourtube.app.feature.downloads

import app.cash.turbine.test
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.vip.api.FeatureGate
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val sampleVideo = Video(
        id = "big-buck-bunny",
        title = "Big Buck Bunny",
        channelName = "Blender Foundation",
        thumbnailUrl = "https://example.com/thumb.jpg",
        durationSeconds = 596,
    )

    private class FakeFeatureGate : FeatureGate {
        val unlockedState = MutableStateFlow(false)
        override fun isUnlocked(feature: Feature): Boolean = unlockedState.value
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = unlockedState
    }

    private class FakeContentSource(private val result: AppResult<List<Video>>) : ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = result
        override suspend fun fetchMusic(): AppResult<List<Video>> = result
        override suspend fun search(query: String): AppResult<List<Video>> = result
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            AppResult.Success(emptyList())
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not supported in this fake"))
    }

    private class FakeDownloadManager : DownloadManager {
        val statusFlows = mutableMapOf<UUID, MutableSharedFlow<DownloadStatus>>()
        val enqueuedRequests = mutableListOf<Triple<String, String, Boolean>>()
        private var nextId = 0

        override fun enqueueDownload(videoId: String, videoTitle: String, audioOnly: Boolean, streamUrl: String?): UUID {
            enqueuedRequests += Triple(videoId, videoTitle, audioOnly)
            val id = UUID(0L, (nextId++).toLong())
            statusFlows[id] = MutableSharedFlow(replay = 1)
            return id
        }

        override fun observeDownload(workId: UUID): Flow<DownloadStatus> =
            statusFlows.getValue(workId)

        suspend fun emitStatus(workId: UUID, status: DownloadStatus) {
            statusFlows.getValue(workId).emit(status)
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newViewModel(
        contentSource: ContentSource = FakeContentSource(AppResult.Success(listOf(sampleVideo))),
        downloadManager: DownloadManager = FakeDownloadManager(),
        featureGate: FeatureGate = FakeFeatureGate(),
    ) = DownloadsViewModel(contentSource, downloadManager, featureGate)

    @Test
    fun `downloadsUnlocked reflects the feature gate and updates live`() = runTest {
        val gate = FakeFeatureGate()
        val viewModel = newViewModel(featureGate = gate)

        viewModel.downloadsUnlocked.test {
            assertEquals(false, awaitItem())

            gate.unlockedState.value = true

            assertEquals(true, awaitItem())
        }
    }

    @Test
    fun `videos loads the home feed from ContentSource`() = runTest {
        val viewModel = newViewModel(contentSource = FakeContentSource(AppResult.Success(listOf(sampleVideo))))

        viewModel.videos.test {
            assertEquals(listOf(sampleVideo), awaitItem())
        }
    }

    @Test
    fun `videos is empty when ContentSource fails`() = runTest {
        val viewModel = newViewModel(contentSource = FakeContentSource(AppResult.Failure(AppError("boom"))))

        viewModel.videos.test {
            assertTrue(awaitItem().isEmpty())
        }
    }

    @Test
    fun `downloadVideo enqueues a non-audio-only download and tracks its status`() = runTest {
        val downloadManager = FakeDownloadManager()
        val viewModel = newViewModel(downloadManager = downloadManager)

        viewModel.downloadStatusByKey.test {
            assertTrue(awaitItem().isEmpty())

            viewModel.downloadVideo(sampleVideo.id, sampleVideo.title)

            val queuedMap = awaitItem()
            assertEquals(DownloadStatus.Queued, queuedMap[downloadStatusKey(sampleVideo.id, audioOnly = false)])

            val workId = downloadManager.statusFlows.keys.single()
            downloadManager.emitStatus(workId, DownloadStatus.Succeeded)

            val succeededMap = awaitItem()
            assertEquals(DownloadStatus.Succeeded, succeededMap[downloadStatusKey(sampleVideo.id, audioOnly = false)])
        }

        assertEquals(Triple(sampleVideo.id, sampleVideo.title, false), downloadManager.enqueuedRequests.single())
    }

    @Test
    fun `downloadAudio and downloadVideo track independent status keys for the same video`() = runTest {
        val downloadManager = FakeDownloadManager()
        val viewModel = newViewModel(downloadManager = downloadManager)

        viewModel.downloadVideo(sampleVideo.id, sampleVideo.title)
        viewModel.downloadAudio(sampleVideo.id, sampleVideo.title)

        val statusMap = viewModel.downloadStatusByKey.value
        assertEquals(DownloadStatus.Queued, statusMap[downloadStatusKey(sampleVideo.id, audioOnly = false)])
        assertEquals(DownloadStatus.Queued, statusMap[downloadStatusKey(sampleVideo.id, audioOnly = true)])
        assertEquals(
            setOf(
                Triple(sampleVideo.id, sampleVideo.title, false),
                Triple(sampleVideo.id, sampleVideo.title, true),
            ),
            downloadManager.enqueuedRequests.toSet(),
        )
    }
}
