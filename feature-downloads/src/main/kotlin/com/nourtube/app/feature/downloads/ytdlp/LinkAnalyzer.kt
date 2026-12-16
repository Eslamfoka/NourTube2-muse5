package com.nourtube.app.feature.downloads.ytdlp

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.extractor.api.YoutubeDownloadProbe
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.YtDlpEngine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "What can be downloaded from this link", shared by the Analyze screen and the Favorites worker.
 *
 * YouTube links are read by NewPipe (about a second). Other sites, or YouTube when NewPipe fails,
 * are read by yt-dlp. Throws [com.nourtube.app.ytdlp.YtDlpException] when nothing can be read.
 */
@Singleton
class LinkAnalyzer @Inject constructor(
    private val engine: YtDlpEngine,
    private val youtube: YoutubeDownloadProbe,
) {
    suspend fun analyze(url: String, userAgent: String? = null): AnalyzedMedia =
        fastYoutube(url) ?: engine.analyze(url, userAgent)

    private suspend fun fastYoutube(url: String): AnalyzedMedia? {
        val id = youtube.youtubeVideoId(url) ?: return null
        val info = (youtube.probe(id) as? AppResult.Success)?.value ?: return null
        return youtubeInfoToMedia(info).takeIf { it.options.isNotEmpty() }
    }
}
