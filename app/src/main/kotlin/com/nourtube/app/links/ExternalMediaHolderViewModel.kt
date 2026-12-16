package com.nourtube.app.links

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.player.ResumePositionSource
import com.nourtube.app.tiktok.TikTokVideo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Lets the Compose shell reach the process-wide [ExternalVideoRegistry] to hand an external video
 * to the shared player -- the same holder-ViewModel shape `AutoAdvanceHolderViewModel` already uses
 * for `QueueAutoAdvancer`.
 */
@HiltViewModel
class ExternalMediaHolderViewModel @Inject constructor(
    private val registry: ExternalVideoRegistry,
    private val resumePositions: ResumePositionSource,
) : ViewModel() {

    /**
     * Registers [video]'s resolved stream under its stable id and returns that id, ready to be
     * passed to the player route.
     *
     * [previewPositionMs] is written straight into the **existing** resume store rather than
     * through some new hand-off channel, so the shared player picks it up via the resume path it
     * already runs on every open (`PlayerViewModel` reads `resumePositions.positionFor(videoId)`
     * before it starts playback). Reusing that is the whole point: a hand-off mechanism built just
     * for this would be a second way to do something the app already does.
     *
     * A duration is required for the store to save anything, and the preview does not reliably know
     * one, so a nominal hour is passed. That is safe because the store only uses duration to decide
     * whether a position is "finished" (>=95%) -- and a preview position is never near that -- but
     * it is the reason a zero or tiny position is skipped rather than written.
     */
    fun openInPlayer(video: TikTokVideo, previewPositionMs: Long): String {
        val id = registry.register(
            url = video.playUrl,
            title = video.description.ifBlank { mediaSourceFor(video.webUrl).label + " video" },
            sourceUrl = video.webUrl,
        )
        if (previewPositionMs > MIN_HANDOFF_POSITION_MS) {
            viewModelScope.launch {
                runCatching { resumePositions.save(id, previewPositionMs, NOMINAL_DURATION_MS) }
            }
        }
        return id
    }

    private companion object {
        /** Below this the hand-off is not worth it -- opening at 0:01 reads as a bug, not a resume. */
        const val MIN_HANDOFF_POSITION_MS = 3_000L
        const val NOMINAL_DURATION_MS = 60 * 60 * 1000L
    }
}
