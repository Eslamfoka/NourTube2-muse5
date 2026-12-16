package com.nourtube.app.player

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchedVideosRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The real [WatchedMarker] `:player`'s `PlayerViewModel` injects (v1.11.8). Lives in `:app` for the
 * same reason [WatchPositionStore] does: this is where the library repositories are, and `:player`
 * deliberately cannot depend on `:library-api`.
 *
 * The player knows the video's id, title and channel but not its thumbnail, and a Watched list of
 * grey rectangles would be a poor list. So the record is upgraded from **watch history**, which
 * `PlayerLibraryBridge.onVideoOpened` has already written by the time anything is watched -- it
 * carries the real thumbnail and view count. The player's own values are the fallback when history
 * holds nothing better (an id-only stub, or a video opened by a path that didn't record one).
 */
@Singleton
class WatchedMarkerImpl @Inject constructor(
    private val watchedVideosRepository: WatchedVideosRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
) : WatchedMarker {

    override suspend fun markWatched(
        videoId: String,
        title: String,
        channelName: String,
        thumbnailUrl: String,
        durationSeconds: Int,
    ) {
        val known = runCatching {
            watchHistoryRepository.history.first().firstOrNull { it.video.id == videoId }?.video
        }.getOrNull()

        // A history entry recorded as an id-only stub (title == id, see PlayerLibraryBridge) is not
        // richer than what the player just handed us, so it does not win.
        val video = known?.takeIf { it.title.isNotBlank() && it.title != videoId }
            ?: Video(
                id = videoId,
                title = title.ifBlank { videoId },
                channelName = channelName,
                thumbnailUrl = thumbnailUrl,
                durationSeconds = durationSeconds,
            )

        watchedVideosRepository.markWatched(video, System.currentTimeMillis())
    }
}

/** Binds [WatchedMarkerImpl] as the [WatchedMarker] `:player`'s PlayerViewModel injects. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WatchedMarkerModule {
    @Binds
    abstract fun bindWatchedMarker(impl: WatchedMarkerImpl): WatchedMarker
}
