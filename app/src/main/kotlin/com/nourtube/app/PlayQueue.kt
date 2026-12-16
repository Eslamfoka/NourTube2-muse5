package com.nourtube.app

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide "play next" queue, GreenTuber-style: videos the user explicitly enqueues from the
 * per-video options sheet ([VideoActionsViewModel]'s `enqueue` option), played in FIFO order as
 * each currently-playing video finishes (see the player route's `onPlaybackEnded` wiring in
 * [NourTubeApp]).
 *
 * Deliberately in-memory only (not persisted like [com.nourtube.app.library.api.WatchLaterRepository]
 * -- a play queue is a session-scoped ordering concern, not a saved list), and deliberately a plain
 * `@Singleton` rather than an interface behind a repository module: it has no persistence/IO to
 * abstract, the same reasoning [com.nourtube.app.record.ScreenRecordController] uses for its own
 * process-wide `MutableStateFlow`.
 */
@Singleton
class PlayQueue @Inject constructor() {

    private val _items = MutableStateFlow<List<Video>>(emptyList())

    /** Queued videos in play order (next-up first). */
    val items: StateFlow<List<Video>> = _items.asStateFlow()

    /** Appends [video] to the end of the queue; a no-op if [video]'s id is already queued. */
    fun add(video: Video) {
        if (_items.value.any { it.id == video.id }) return
        _items.value = _items.value + video
    }

    /**
     * Puts [video] at the front of the queue so it plays right after the current one (v1.16.0,
     * "Play next"). If it was already queued further back it moves forward rather than appearing twice.
     */
    fun addNext(video: Video) {
        _items.value = listOf(video) + _items.value.filterNot { it.id == video.id }
    }

    /**
     * Replaces what is queued with [videos], in order (v1.16.0, a folder's "Play all"). The played
     * history is kept, so ⏮ still reaches what was playing before.
     */
    fun replaceWith(videos: List<Video>) {
        _items.value = videos.distinctBy { it.id }
    }

    /** Removes the queued video with [videoId], if present. */
    fun remove(videoId: String) {
        _items.value = _items.value.filterNot { it.id == videoId }
    }

    /**
     * Videos already played out of this queue, most recent first. Backs [previous] and, when
     * [repeatQueue] is on, refills the queue once it empties.
     *
     * [popNext] used to simply discard what it returned, which is why there was no way to go back.
     */
    private val _played = MutableStateFlow<List<Video>>(emptyList())

    private val _repeatQueue = MutableStateFlow(false)

    /**
     * When true, an exhausted queue refills from what was already played instead of ending.
     *
     * Distinct from `PlayerViewModel.setRepeatEnabled`, which loops the CURRENT video and (by
     * design, see `PlaybackEndedGuard`) stops the queue advancing at all. This one is about the
     * queue as a whole, so the two can be on independently without contradicting each other.
     */
    val repeatQueue: StateFlow<Boolean> = _repeatQueue.asStateFlow()

    fun setRepeatQueue(enabled: Boolean) {
        _repeatQueue.value = enabled
    }

    /**
     * Removes and returns the first queued video, or `null` if the queue is empty.
     *
     * The returned video is remembered so [previous] can come back to it. When the queue empties
     * and [repeatQueue] is on, the played list is turned back into the queue -- so a repeating
     * queue plays round rather than stopping.
     */
    fun popNext(): Video? {
        val next = _items.value.firstOrNull()
        if (next == null) {
            if (!_repeatQueue.value) return null
            val replay = _played.value.reversed()
            if (replay.isEmpty()) return null
            _played.value = emptyList()
            _items.value = replay
            return popNext()
        }
        _items.value = _items.value.drop(1)
        _played.value = listOf(next) + _played.value
        return next
    }

    /**
     * Steps back one video: returns the one played before the current one, and pushes the current
     * one back to the front of the queue so ⏭ returns to it rather than skipping past it.
     *
     * Note [_played]'s head is the video playing **now** -- [popNext] records what it hands out --
     * so "previous" is the second entry, not the first. Returning the first would hand back the
     * video already on screen, which is what an earlier draft did.
     *
     * `null` while fewer than two videos have played: ⏮ on the first video of a queue is a no-op,
     * not an error.
     */
    fun previous(): Video? {
        val played = _played.value
        if (played.size < 2) return null
        val current = played[0]
        val target = played[1]
        _played.value = played.drop(1)
        if (_items.value.none { it.id == current.id }) {
            _items.value = listOf(current) + _items.value
        }
        return target
    }

    /**
     * Randomises the pending queue. Only the not-yet-played items move -- already-played history is
     * left alone, since shuffling the past would make [previous] jump somewhere the user never was.
     */
    fun shuffle() {
        if (_items.value.size < 2) return
        _items.value = _items.value.shuffled()
    }

    /**
     * Moves the queued video with [videoId] one position earlier (i.e. swaps it with its
     * predecessor), letting the user promote a video so it plays sooner. A no-op if [videoId]
     * isn't queued or is already at the front -- see [move]'s doc for the shared swap mechanics.
     */
    fun moveUp(videoId: String) {
        val index = _items.value.indexOfFirst { it.id == videoId }
        if (index <= 0) return
        move(index, index - 1)
    }

    /**
     * Moves the queued video with [videoId] one position later (i.e. swaps it with its successor),
     * letting the user demote a video so it plays later. A no-op if [videoId] isn't queued or is
     * already at the back -- see [move]'s doc for the shared swap mechanics.
     */
    fun moveDown(videoId: String) {
        val items = _items.value
        val index = items.indexOfFirst { it.id == videoId }
        if (index < 0 || index >= items.lastIndex) return
        move(index, index + 1)
    }

    /**
     * Swaps the queued videos at [fromIndex] and [toIndex] (both must be valid indices into
     * [items]; out-of-range indices are a no-op). Backs [moveUp]/[moveDown], which only ever pass
     * adjacent indices, but implemented as a general swap rather than an adjacent-only one since
     * that's no more code and keeps the door open for a future non-adjacent reorder (e.g.
     * drag-and-drop) without another StateFlow-mutation method.
     */
    fun move(fromIndex: Int, toIndex: Int) {
        val items = _items.value
        if (fromIndex == toIndex) return
        if (fromIndex !in items.indices || toIndex !in items.indices) return
        _items.value = items.toMutableList().apply {
            val moved = removeAt(fromIndex)
            add(toIndex, moved)
        }
    }

    /** Empties the queue, including the played history that backs [previous] and repeat. */
    fun clear() {
        _items.value = emptyList()
        _played.value = emptyList()
    }

    /**
     * Drops every queued video whose channel is not in [allowedChannelIds] (v1.14.0, YouTube Kids
     * Mode). Returns how many were removed.
     *
     * **[_played] is filtered too, and that is the part that is easy to miss.** With
     * [repeatQueue] on, [popNext] refills the queue from the played history once it empties — so
     * purging only [_items] would let a non-approved video the child had already watched come back
     * around by itself, after the mode was switched on.
     *
     * A video with a `null` channelId is removed, matching the feed's default-closed rule: an
     * unknown channel is not an approved one. Applied by `KidsQueueGuard`, which owns the *when*.
     */
    fun retainOnlyChannels(allowedChannelIds: Set<String>): Int {
        val before = _items.value.size + _played.value.size
        fun allowed(video: Video) = video.channelId != null && video.channelId in allowedChannelIds
        _items.value = _items.value.filter(::allowed)
        _played.value = _played.value.filter(::allowed)
        return before - (_items.value.size + _played.value.size)
    }

    /**
     * Seeds the queue with [videos] saved from a previous app run (Round 15 — the queue used to be
     * memory-only, so an app restart silently dropped everything the user had lined up). Only fills
     * an EMPTY queue: if the user already queued something this session, their fresh choices win
     * over the restored ones.
     */
    fun restore(videos: List<Video>) {
        if (_items.value.isNotEmpty() || videos.isEmpty()) return
        _items.value = videos.distinctBy { it.id }
    }
}
