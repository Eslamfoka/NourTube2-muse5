package com.nourtube.app.iptv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class RepeatMode { OFF, ONE, ALL }

/**
 * Drives auto-play through the IPTV queue: once an item finishes, the player advances to the next one,
 * honouring **repeat** (off / one / all) and **shuffle** — plus manual next/previous. Held as a
 * process singleton (like the other IPTV session controllers) so the state survives the player being
 * recreated on each item; the player consults it on end-of-playback and the queue screen starts it.
 *
 * The order is a permutation of indices into the item list (identity when not shuffled), so shuffle
 * and repeat compose cleanly without mutating the underlying queue.
 */
object QueuePlaybackController {
    var active by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(RepeatMode.OFF)
        private set
    var shuffle by mutableStateOf(false)
        private set

    private var items: List<IptvQueueItem> = emptyList()
    private var order: List<Int> = emptyList()
    private var pos: Int = 0

    /** Begin queue playback of [queue], starting on the item at [startIndex] in the queue's order. */
    fun start(queue: List<IptvQueueItem>, startIndex: Int) {
        items = queue
        active = queue.isNotEmpty()
        order = buildOrder(queue.indices.toList(), shuffle)
        // Position the cursor on whichever order slot points at startIndex.
        pos = order.indexOf(startIndex).coerceAtLeast(0)
    }

    fun stop() {
        active = false
        items = emptyList()
        order = emptyList()
        pos = 0
    }

    fun current(): IptvQueueItem? = items.getOrNull(order.getOrElse(pos) { -1 })

    /** The next item to play when the current one ends, or null if the queue is finished. */
    fun next(): IptvQueueItem? {
        if (!active || items.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) return current()
        if (pos < order.lastIndex) {
            pos++
        } else if (repeatMode == RepeatMode.ALL) {
            order = buildOrder(items.indices.toList(), shuffle) // reshuffle each loop
            pos = 0
        } else {
            return null // reached the end, no repeat
        }
        return current()
    }

    /**
     * Non-mutating look at what [next] would play right now, so UI can dim a dead Next button:
     * an active-but-exhausted queue (last item, repeat off) must NOT present an enabled Next.
     * Repeat-all at the end reshuffles, so the exact item is unknowable here — any item means "has next".
     */
    fun peekNext(): IptvQueueItem? {
        if (!active || items.isEmpty()) return null
        if (repeatMode == RepeatMode.ONE) return current()
        if (pos < order.lastIndex) return items.getOrNull(order[pos + 1])
        return if (repeatMode == RepeatMode.ALL) items.firstOrNull() else null
    }

    /** Non-mutating look at what [previous] would play (mirrors its replay-at-start behaviour). */
    fun peekPrevious(): IptvQueueItem? {
        if (!active || items.isEmpty()) return null
        if (pos > 0) return items.getOrNull(order[pos - 1])
        return if (repeatMode == RepeatMode.ALL) items.getOrNull(order.lastIndex) else current()
    }

    /** Manual previous — wraps to the end when repeating all. */
    fun previous(): IptvQueueItem? {
        if (!active || items.isEmpty()) return null
        if (pos > 0) pos-- else if (repeatMode == RepeatMode.ALL) pos = order.lastIndex
        return current()
    }

    fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        if (items.isNotEmpty()) {
            val currentItemIndex = order.getOrElse(pos) { 0 }
            order = buildOrder(items.indices.toList(), shuffle)
            pos = order.indexOf(currentItemIndex).coerceAtLeast(0)
        }
    }

    private fun buildOrder(indices: List<Int>, shuffled: Boolean): List<Int> =
        if (shuffled) indices.shuffled() else indices
}
