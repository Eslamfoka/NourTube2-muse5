package com.nourtube.app.feature.downloads.favorites

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nourtube.app.feature.downloads.ytdlp.LinkAnalyzer
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import com.nourtube.app.ytdlp.isTransient
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Reads a shared link in the background (title, thumbnail, qualities) and stores it in Favorites.
 * The user can leave the app. The Favorites list shows "Processing…" until it is done.
 */
@HiltWorker
class FavoriteReadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val analyzer: LinkAnalyzer,
    private val favorites: FavoriteRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        if (favorites.get(id) == null) return Result.success() // removed while queued
        return try {
            val media = analyzer.analyze(url)
            if (favorites.get(id) != null) favorites.complete(id, media)
            Result.success()
        } catch (e: YtDlpException) {
            if (e.failure.isTransient() && runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                favorites.fail(id, e.failure)
                Result.failure()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            favorites.fail(id, YtDlpFailure.UNKNOWN)
            Result.failure()
        }
    }

    companion object {
        const val KEY_ID = "favoriteId"
        const val KEY_URL = "favoriteUrl"
        private const val MAX_RETRIES = 2
    }
}
