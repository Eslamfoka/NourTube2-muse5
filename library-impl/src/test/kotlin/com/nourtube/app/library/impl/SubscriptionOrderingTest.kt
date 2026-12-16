package com.nourtube.app.library.impl

import com.nourtube.app.library.api.SubscribedChannel
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The owner subscribes to ~20 channels and wants them in a hand-picked order (v1.11.8). The order
 * is stored as a bare list of channelIds under its own key rather than as a field on
 * [SubscribedChannel], so every existing path that writes a channel -- Takeout import,
 * `DefaultSubscriptionsSeeder`, the video options sheet -- keeps working untouched.
 *
 * That choice makes the order and the channel list two independently-edited things, which is
 * exactly where the interesting cases live: an order naming a channel the user has since
 * unsubscribed from, a channel subscribed after the order was saved, an order saved twice. These
 * tests pin all of them, because the failure mode of getting them wrong is a channel silently
 * vanishing from the user's own feed.
 */
class SubscriptionOrderingTest {

    private fun channel(id: String, subscribedAtMillis: Long) = SubscribedChannel(
        channelId = id,
        name = "Channel $id",
        avatarUrl = "https://example.com/$id.jpg",
        subscribedAtMillis = subscribedAtMillis,
    )

    private val a = channel("a", 1_000L)
    private val b = channel("b", 2_000L)
    private val c = channel("c", 3_000L)

    @Test
    fun `no custom order falls back to newest-subscribed first`() {
        val result = orderSubscriptions(listOf(a, b, c), emptyList())

        assertEquals(listOf("c", "b", "a"), result.map { it.channelId })
    }

    @Test
    fun `a full custom order is honoured exactly`() {
        val result = orderSubscriptions(listOf(a, b, c), listOf("a", "c", "b"))

        assertEquals(listOf("a", "c", "b"), result.map { it.channelId })
    }

    @Test
    fun `channels missing from the order follow it, newest-subscribed first`() {
        // Only "a" was dragged; b and c were subscribed later and have never been ordered.
        val result = orderSubscriptions(listOf(a, b, c), listOf("a"))

        assertEquals(listOf("a", "c", "b"), result.map { it.channelId })
    }

    @Test
    fun `an id for an unsubscribed channel is ignored rather than producing a hole`() {
        val result = orderSubscriptions(listOf(a, b), listOf("a", "deleted", "b"))

        assertEquals(listOf("a", "b"), result.map { it.channelId })
    }

    @Test
    fun `a repeated id in the order is applied once`() {
        val result = orderSubscriptions(listOf(a, b), listOf("b", "b", "a"))

        assertEquals(listOf("b", "a"), result.map { it.channelId })
    }

    @Test
    fun `every subscribed channel survives ordering`() {
        // The load-bearing invariant: whatever the order says, the user never loses a channel.
        val channels = listOf(a, b, c)

        val result = orderSubscriptions(channels, listOf("c", "ghost"))

        assertEquals(channels.size, result.size)
        assertEquals(setOf("a", "b", "c"), result.map { it.channelId }.toSet())
    }

    @Test
    fun `ordering an empty subscription list is empty, not a crash`() {
        assertEquals(emptyList<SubscribedChannel>(), orderSubscriptions(emptyList(), listOf("a")))
    }
}
