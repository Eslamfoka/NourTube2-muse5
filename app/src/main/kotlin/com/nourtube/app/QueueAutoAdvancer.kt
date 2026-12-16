package com.nourtube.app

import androidx.lifecycle.ViewModel
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.player.PlayerConnection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A video the advancer has started playing and would like the shell to open the player screen for.
 *
 * Carries [requestedAtMs] (wall clock) because the advance now happens whether or not any UI exists
 * to act on it — see [QueueAutoAdvancer.pendingNavigation].
 */
data class QueueNavigationRequest(val video: Video, val requestedAtMs: Long)

/**
 * Round 20: drives queue auto-advance from an APP-scoped component instead of the player composable.
 *
 * The old path fired from a [com.nourtube.app.player.PlaybackEndedGuard] listener living inside
 * `PlayerScreen`, and ran the record+navigate in [PlayerLibraryBridge]'s `viewModelScope` — both
 * scoped to the player back-stack entry. So when a video ended while the user had browsed away (the
 * mini-player is showing, the player screen disposed), nothing advanced; and an advance racing the
 * screen tear-down could be cancelled mid-way. That's the "sometimes the next video plays, sometimes
 * not" the owner reported.
 *
 * This @Singleton lives for the whole process. The player screen feeds it the current video's id +
 * related videos + auto-queue flag; [QueueAdvanceTrigger] (started from `NourTubeApplication`, not
 * from any screen) calls [onPlaybackEnded] when a video finishes.
 *
 * **v1.11.4 — why starting playback and navigating to it are now separate.** Until this version the
 * advance took a `navigate` lambda and was driven by a collector inside `NourTubeApp`'s Compose
 * scaffold, which made playing the next video conditional on a composition being alive. It is not:
 * this app plays in the background by design (mini-player, screen-off audio, the popup player, the
 * media notification), and when Android destroys `MainActivity` while `PlaybackService` keeps
 * playing, that collector dies with it. Advancing is now unconditional and finishes on this
 * @Singleton's own scope; opening the player screen is a *request* published on [pendingNavigation]
 * that the shell picks up if and when it exists. The owner's report — "I put a video in the queue
 * list but after the running video finishes the next one doesn't work" — is that gap.
 */
@Singleton
class QueueAutoAdvancer @Inject constructor(
    private val playQueue: PlayQueue,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val streamResolver: StreamResolver,
    private val playerConnection: PlayerConnection,
    private val resumePositions: com.nourtube.app.player.ResumePositionSource,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var autoQueueEnabled: Boolean = false

    @Volatile
    var currentVideoId: String? = null

    @Volatile
    var relatedVideos: List<Video> = emptyList()

    /**
     * True while an advance is resolving/starting. A video finishing and the notification's ⏭ both
     * land here, and resolving a stream is a network call, so without this a ⏭ tapped just as the
     * video ran out would start two videos and consume two queue entries for one skip.
     */
    @Volatile
    private var advancing = false

    private val _pendingNavigation = MutableStateFlow<QueueNavigationRequest?>(null)

    /**
     * The video most recently started by an advance, for the shell to open the player screen on.
     *
     * Deliberately state rather than an event: an advance can complete with no UI in existence at
     * all, and this is the one part of it that genuinely needs a UI. The shell drops requests older
     * than a minute (see `NourTubeApp`) so reopening the app long afterwards doesn't yank the user
     * onto a player screen they didn't ask for.
     */
    val pendingNavigation: StateFlow<QueueNavigationRequest?> = _pendingNavigation.asStateFlow()

    /** Clears [request] if it's still the pending one — called by the shell once it has navigated. */
    fun consumeNavigation(request: QueueNavigationRequest) {
        _pendingNavigation.compareAndSet(request, null)
    }

    /** Updated from the player screen so an off-screen advance still knows the auto-queue context. */
    fun updateContext(currentVideoId: String?, relatedVideos: List<Video>, autoQueueEnabled: Boolean) {
        this.currentVideoId = currentVideoId
        this.relatedVideos = relatedVideos
        this.autoQueueEnabled = autoQueueEnabled
    }

    /**
     * Advances to the next PLAYABLE video, skipping any that won't resolve. Candidate order mirrors
     * [PlayerLibraryBridge.advanceToNext]'s precedence: queued items first (in order), then — only
     * when auto-queue is on — related videos (excluding the one that just finished). The first
     * candidate whose stream resolves is recorded into watch history, removed from the queue if it
     * came from there, started directly on the session, and published on [pendingNavigation].
     *
     * Round 25: a candidate that fails to resolve (deleted / private / age- or region-restricted —
     * e.g. YouTube's "unavailable" videos) is SKIPPED rather than navigated to. The old path always
     * navigated to whatever it picked, so an unresolvable next video dropped the raw
     * "Failed to resolve stream options for videoId=…" Error screen (the reported dead-end) and, worse,
     * left that bad item at the head of the queue so every future advance jammed on it. Now each
     * unresolvable queued item is dropped from the queue as it's skipped, and when nothing resolves we
     * simply don't navigate (no dead-end). Runs in an app-scoped coroutine with a [NonCancellable]
     * history write so the advance can't be torn apart by the player screen going away.
     */
    /**
     * Resolves the video the next advance would pick, purely to warm
     * [com.nourtube.app.extractor.impl.StreamInfoCache], so that when the current video actually
     * ends the advance is a cache hit instead of a fresh YouTube extraction.
     *
     * **Deliberately does nothing else.** No history write, no queue mutation, no session command,
     * no [pendingNavigation] — this runs while the user is still watching something else, and any
     * visible effect here would be a bug rather than a speed-up. The result is discarded; the only
     * thing kept is the cache entry it leaves behind.
     *
     * Failures are swallowed on purpose: an unresolvable candidate is [onPlaybackEnded]'s problem to
     * skip when the time comes, and it already does that. Nothing about a prefetch should be able to
     * surface an error to someone who never asked for one.
     *
     * Called at most once per video — see [shouldPrefetchNext], which owns that guarantee.
     */
    fun prefetchNext() {
        if (advancing) return // an advance is already resolving this exact candidate
        val candidate = nextCandidate() ?: return
        scope.launch { runCatching { streamResolver.resolveOptions(candidate.id) } }
    }

    /**
     * The video [onPlaybackEnded] would try first — queued items before related ones, mirroring its
     * precedence exactly so the prefetch warms the entry that will actually be used.
     */
    private fun nextCandidate(): Video? =
        playQueue.items.value.firstOrNull()
            ?: if (autoQueueEnabled) relatedVideos.firstOrNull { it.id != currentVideoId } else null

    fun onPlaybackEnded() {
        // Snapshots taken up front; iterating these immutable lists stays safe while we mutate the
        // underlying queue via playQueue.remove(...) inside the loop.
        val queued = playQueue.items.value
        val related = if (autoQueueEnabled) relatedVideos.filter { it.id != currentVideoId } else emptyList()
        if (queued.isEmpty() && related.isEmpty()) return
        if (advancing) return
        advancing = true
        scope.launch {
            try {
                // v1.11.4: the session may have disconnected since the last command (the service was
                // stopped, or the process was trimmed and the controller torn down). playStream is a
                // silent no-op without a live controller, so the advance would "succeed" while
                // nothing played. connect() early-returns when already connected.
                runCatching { playerConnection.connect() }
                for (candidate in queued) {
                    if (tryPlay(candidate, fromQueue = true)) return@launch
                    // Resolve failed: drop the bad item so the queue doesn't stick on it, then keep going.
                    playQueue.remove(candidate.id)
                }
                for (candidate in related) {
                    if (tryPlay(candidate, fromQueue = false)) return@launch
                }
                // Nothing playable — leave the session stopped instead of opening a dead-end Error screen.
            } finally {
                advancing = false
            }
        }
    }

    /**
     * Resolves [candidate]'s stream and, on success, records it, removes it from the queue (when
     * [fromQueue]), starts it directly on the session (so it plays even backgrounded — Compose pauses
     * recomposition in the background, so a navigation-driven playStream wouldn't fire until reopen),
     * and asks the shell to open it. Returns whether it started playing; `false` means the caller
     * should skip it.
     */
    private suspend fun tryPlay(candidate: Video, fromQueue: Boolean): Boolean {
        // resolveOptions, not resolveStream: it is the path that plays a multi-language video's
        // ORIGINAL audio (video-only + original track) instead of the muxed stream, whose single
        // baked-in track can be an AI dub — the same pick the player screen makes.
        val resolved = runCatching { streamResolver.resolveOptions(candidate.id) }.getOrNull()
        if (resolved !is AppResult.Success) return false
        val options = resolved.value
        val variant = options.variants.getOrNull(options.defaultVariantIndex) ?: return false
        withContext(NonCancellable) {
            watchHistoryRepository.record(candidate, System.currentTimeMillis())
        }
        if (fromQueue) playQueue.remove(candidate.id)
        // Start where the user left this video, not at zero — an auto-advanced video can perfectly
        // well be one they part-watched before. Passing it to playStream (rather than seeking
        // after) is also what keeps the player screen's reattach path from stranding it at the
        // beginning; see PlayerConnection.playStream's doc.
        playerConnection.playStream(
            variant.url,
            candidate.id,
            candidate.title,
            candidate.channelName,
            options.subtitles,
            startPositionMs = resumePositions.positionFor(candidate.id),
        )
        // v1.16.1: an audio file plays in Music player mode; a video after one gets its picture
        // back. A Music mode the user chose themselves is left alone (see AutoMusicMode).
        com.nourtube.app.player.AutoMusicMode.videoTrackDisabledFor(options.isAudioFile)
            ?.let(playerConnection::setVideoTrackDisabled)
        _pendingNavigation.value = QueueNavigationRequest(candidate, System.currentTimeMillis())
        return true
    }
}

/** Exposes the @Singleton [QueueAutoAdvancer] to the player-route composable (Hilt can't inject a @Singleton straight into a Composable). */
@HiltViewModel
class AutoAdvanceHolderViewModel @Inject constructor(
    val autoAdvancer: QueueAutoAdvancer,
) : ViewModel()
