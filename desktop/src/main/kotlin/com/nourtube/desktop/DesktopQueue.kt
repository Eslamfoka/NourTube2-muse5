package com.nourtube.desktop

import com.nourtube.app.PlayQueue
import com.nourtube.app.core.model.Video
import com.nourtube.app.encodeQueuedVideos
import com.nourtube.app.parseQueuedVideos
import java.io.File

/**
 * The desktop's play queue.
 *
 * [PlayQueue] itself is the phone's, compiled from its source — order, repeat, shuffle, the played
 * history that makes "previous" work, and `retainOnlyChannels` for kids mode. Only the persistence
 * around it is written here, because the phone's sidecar uses DataStore.
 *
 * `PlayerControlBar` has carried the comment *"desktop has no play queue yet"* since v1.9.5, with
 * shuffle and next dimmed and inert. This is what makes those buttons real.
 *
 * The saved file uses the phone's own `encodeQueuedVideos`/`parseQueuedVideos`, so the two write the
 * same shape. Nothing carries a queue between the two machines today, but a divergent format would
 * only ever be discovered as a queue silently coming back empty.
 */
object DesktopQueue {
    val queue = PlayQueue()

    private val file = File(File(System.getProperty("user.home"), ".nourtube-desktop"), "queue.json")

    /** Restores the saved queue. Call once at startup, before anything adds to it. */
    fun restore() {
        val raw = runCatching { if (file.exists()) file.readText() else null }.getOrNull() ?: return
        parseQueuedVideos(raw).forEach { queue.add(it) }
    }

    /** Writes the current queue out. Best-effort — a failed write must never break playback. */
    fun persist() {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(encodeQueuedVideos(queue.items.value))
        }
    }

    /** Adds [video] and saves. */
    fun add(video: Video) {
        queue.add(video)
        persist()
    }

    /** Takes the next video, saves, and returns it — or null when the queue is empty. */
    fun popNext(): Video? = queue.popNext().also { persist() }

    /** Steps back to the previously played item, or null if there is none. */
    fun previous(): Video? = queue.previous().also { persist() }

    fun remove(videoId: String) {
        queue.remove(videoId)
        persist()
    }

    fun clear() {
        queue.clear()
        persist()
    }

    fun shuffle() {
        queue.shuffle()
        persist()
    }

    /**
     * Drops everything not on the kids allowlist, returning how many were removed.
     *
     * Entering kids mode with a queue already lined up would otherwise let a child play whatever an
     * adult queued earlier — the one hole that a filtered feed alone does not close.
     */
    fun retainOnlyChannels(allowedChannelIds: Set<String>): Int =
        queue.retainOnlyChannels(allowedChannelIds).also { if (it > 0) persist() }
}
