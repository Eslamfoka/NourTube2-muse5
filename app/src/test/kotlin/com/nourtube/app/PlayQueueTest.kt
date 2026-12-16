package com.nourtube.app

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQueueTest {

    private fun video(id: String) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
    )

    @Test
    fun `items starts empty`() {
        val queue = PlayQueue()

        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `restore fills an empty queue`() {
        val queue = PlayQueue()

        queue.restore(listOf(video("v1"), video("v2"), video("v3")))

        assertEquals(listOf("v1", "v2", "v3"), queue.items.value.map { it.id })
    }

    @Test
    fun `restore never overwrites a queue the user already filled`() {
        val queue = PlayQueue()
        queue.add(video("fresh"))

        queue.restore(listOf(video("old1"), video("old2")))

        assertEquals(listOf("fresh"), queue.items.value.map { it.id })
    }

    @Test
    fun `restore dedupes by id`() {
        val queue = PlayQueue()

        queue.restore(listOf(video("v1"), video("v1"), video("v2")))

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `persistence codec round-trips a long queue in order`() {
        val videos = (1..25).map { video("v$it") }

        val decoded = parseQueuedVideos(encodeQueuedVideos(videos))

        assertEquals(videos.map { it.id }, decoded.map { it.id })
        assertEquals("Video v1", decoded.first().title)
        assertEquals(100, decoded.first().durationSeconds)
    }

    @Test
    fun `persistence codec survives corrupt json`() {
        assertTrue(parseQueuedVideos("not json at all").isEmpty())
    }

    @Test
    fun `add appends to the end`() {
        val queue = PlayQueue()

        queue.add(video("v1"))
        queue.add(video("v2"))

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `add ignores a video whose id is already queued`() {
        val queue = PlayQueue()
        val first = video("v1")
        val duplicate = first.copy(title = "Different title, same id")

        queue.add(first)
        queue.add(duplicate)

        assertEquals(1, queue.items.value.size)
        assertEquals("Video v1", queue.items.value.single().title)
    }

    @Test
    fun `remove drops the matching video by id`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.remove("v1")

        assertEquals(listOf("v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `remove is a no-op when the id is not queued`() {
        val queue = PlayQueue()
        queue.add(video("v1"))

        queue.remove("does-not-exist")

        assertEquals(listOf("v1"), queue.items.value.map { it.id })
    }

    @Test
    fun `popNext returns and removes the first queued video, in FIFO order`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))
        queue.add(video("v3"))

        val first = queue.popNext()
        val second = queue.popNext()

        assertEquals("v1", first?.id)
        assertEquals("v2", second?.id)
        assertEquals(listOf("v3"), queue.items.value.map { it.id })
    }

    @Test
    fun `popNext returns null when the queue is empty`() {
        val queue = PlayQueue()

        assertNull(queue.popNext())
    }

    @Test
    fun `clear empties the queue`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.clear()

        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `moveUp swaps a middle video with its predecessor`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))
        queue.add(video("v3"))

        queue.moveUp("v2")

        assertEquals(listOf("v2", "v1", "v3"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveUp is a no-op for the video already at the front`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.moveUp("v1")

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveUp is a no-op for a single-item queue`() {
        val queue = PlayQueue()
        queue.add(video("v1"))

        queue.moveUp("v1")

        assertEquals(listOf("v1"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveUp is a no-op when the id is not queued`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.moveUp("does-not-exist")

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveDown swaps a middle video with its successor`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))
        queue.add(video("v3"))

        queue.moveDown("v2")

        assertEquals(listOf("v1", "v3", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveDown is a no-op for the video already at the back`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.moveDown("v2")

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveDown is a no-op for a single-item queue`() {
        val queue = PlayQueue()
        queue.add(video("v1"))

        queue.moveDown("v1")

        assertEquals(listOf("v1"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveDown is a no-op when the id is not queued`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.moveDown("does-not-exist")

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveUp and moveDown on a two-item queue swap the pair`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.moveDown("v1")

        assertEquals(listOf("v2", "v1"), queue.items.value.map { it.id })

        queue.moveUp("v1")

        assertEquals(listOf("v1", "v2"), queue.items.value.map { it.id })
    }

    @Test
    fun `moveUp only reorders the affected pair, leaving the rest of the queue untouched`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))
        queue.add(video("v3"))
        queue.add(video("v4"))

        queue.moveUp("v3")

        assertEquals(listOf("v1", "v3", "v2", "v4"), queue.items.value.map { it.id })
    }

    // --- v1.11.8: shuffle, repeat and previous ---------------------------------------------

    @Test
    fun `shuffle keeps every queued video, losing none`() {
        val queue = PlayQueue()
        val videos = (1..20).map { video("v$it") }
        videos.forEach(queue::add)

        queue.shuffle()

        assertEquals(videos.map { it.id }.toSet(), queue.items.value.map { it.id }.toSet())
        assertEquals(20, queue.items.value.size)
    }

    @Test
    fun `shuffling fewer than two videos is a no-op`() {
        val queue = PlayQueue()
        queue.add(video("only"))

        queue.shuffle()

        assertEquals(listOf("only"), queue.items.value.map { it.id })
    }

    @Test
    fun `previous returns the video before the current one, not the current one`() {
        val queue = PlayQueue()
        queue.add(video("a"))
        queue.add(video("b"))
        queue.popNext()  // now playing a
        queue.popNext()  // now playing b

        val back = queue.previous()

        assertEquals("a", back?.id)
        // b is queued again, so skipping forward returns to it rather than skipping past it.
        assertEquals(listOf("b"), queue.items.value.map { it.id })
    }

    @Test
    fun `previous on the first video of a queue is a no-op`() {
        val queue = PlayQueue()
        queue.add(video("a"))
        queue.popNext()  // now playing a -- there is nothing before it

        assertNull(queue.previous())
    }

    @Test
    fun `previous before anything has played is a no-op`() {
        val queue = PlayQueue()
        queue.add(video("a"))

        assertNull(queue.previous())
        assertEquals(listOf("a"), queue.items.value.map { it.id })
    }

    @Test
    fun `an exhausted queue ends when repeat is off`() {
        val queue = PlayQueue()
        queue.add(video("a"))
        queue.popNext()

        assertNull(queue.popNext())
    }

    @Test
    fun `an exhausted queue refills from what was played when repeat is on`() {
        val queue = PlayQueue()
        queue.add(video("a"))
        queue.add(video("b"))
        queue.setRepeatQueue(true)
        assertEquals("a", queue.popNext()?.id)
        assertEquals("b", queue.popNext()?.id)

        // Round two, in the original order rather than reversed.
        assertEquals("a", queue.popNext()?.id)
        assertEquals("b", queue.popNext()?.id)
    }

    @Test
    fun `repeat on an empty queue that never played anything still ends`() {
        val queue = PlayQueue()
        queue.setRepeatQueue(true)

        assertNull(queue.popNext())
    }

    @Test
    fun `clear also forgets the played history`() {
        val queue = PlayQueue()
        queue.add(video("a"))
        queue.popNext()

        queue.clear()

        assertNull(queue.previous())
    }

    // --- v1.14.0: YouTube Kids Mode queue guard -------------------------------------------
    //
    // Filtering the feed stops a child FINDING a non-approved video; it does nothing about one
    // already queued when the mode is switched on. That queue would otherwise keep playing
    // straight through, under a kids feed showing innocently above it.

    private fun videoOn(id: String, channelId: String?) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
    )

    @Test
    fun `retainOnlyChannels drops queued videos from channels that are not allowed`() {
        val queue = PlayQueue()
        queue.add(videoOn("kid", "ch-allowed"))
        queue.add(videoOn("general", "ch-other"))

        val removed = queue.retainOnlyChannels(setOf("ch-allowed"))

        assertEquals(1, removed)
        assertEquals(listOf("kid"), queue.items.value.map { it.id })
    }

    /** Default-closed, matching the feed: an unknown channel is not an approved one. */
    @Test
    fun `retainOnlyChannels drops a queued video with no channel id`() {
        val queue = PlayQueue()
        queue.add(videoOn("unknown", null))

        queue.retainOnlyChannels(setOf("ch-allowed"))

        assertTrue(queue.items.value.isEmpty())
    }

    /**
     * The easy-to-miss half: with repeat on, popNext refills the queue from the PLAYED history, so
     * a purge that only cleaned `items` would let a non-approved video come back around by itself.
     */
    @Test
    fun `retainOnlyChannels also purges the played history that repeat refills from`() {
        val queue = PlayQueue()
        queue.setRepeatQueue(true)
        queue.add(videoOn("general", "ch-other"))
        queue.popNext() // moves it into the played history

        queue.retainOnlyChannels(setOf("ch-allowed"))

        assertTrue(queue.items.value.isEmpty())
        // Nothing left to refill from, so repeat cannot resurrect it.
        assertNull(queue.popNext())
    }

    @Test
    fun `retainOnlyChannels leaves an already-clean queue untouched`() {
        val queue = PlayQueue()
        queue.add(videoOn("kid1", "ch-allowed"))
        queue.add(videoOn("kid2", "ch-allowed"))

        val removed = queue.retainOnlyChannels(setOf("ch-allowed"))

        assertEquals(0, removed)
        assertEquals(listOf("kid1", "kid2"), queue.items.value.map { it.id })
    }

    @Test
    fun `addNext puts a video first and moves it forward if already queued`() {
        val queue = PlayQueue()
        queue.add(video("v1"))
        queue.add(video("v2"))

        queue.addNext(video("v3"))
        assertEquals(listOf("v3", "v1", "v2"), queue.items.value.map { it.id })

        queue.addNext(video("v2"))
        assertEquals(listOf("v2", "v3", "v1"), queue.items.value.map { it.id })
    }

    @Test
    fun `replaceWith swaps the queued videos and drops duplicates`() {
        val queue = PlayQueue()
        queue.add(video("old"))

        queue.replaceWith(listOf(video("a"), video("b"), video("a")))

        assertEquals(listOf("a", "b"), queue.items.value.map { it.id })
    }
}
