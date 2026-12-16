package com.nourtube.app.iptv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class IptvFavoritesTest {

    private val cnn = IptvChannel("10", "CNN", "http://logo/cnn.png", "1")
    private val bbc = IptvChannel("20", "BBC News", null, "2")

    @Test
    fun `encode then parse round-trips favorite channels`() {
        val json = encodeFavoriteChannels(listOf(cnn, bbc))
        // Reader is the existing Xtream live-stream parser (same field names).
        assertEquals(listOf(cnn, bbc), parseXtreamLiveStreams(json))
    }

    @Test
    fun `encode of empty list parses back to empty`() {
        assertEquals(emptyList<IptvChannel>(), parseXtreamLiveStreams(encodeFavoriteChannels(emptyList())))
    }

    @Test
    fun `encode then parse round-trips tv_archive catch-up info too`() {
        val archived = IptvChannel("30", "History", null, "3", tvArchive = true, tvArchiveDurationDays = 5)
        assertEquals(listOf(archived), parseXtreamLiveStreams(encodeFavoriteChannels(listOf(archived))))
    }

    @Test
    fun `in-memory store toggles a channel on and off`() = runTest {
        val store = InMemoryIptvFavoritesStore()
        assertEquals(emptyList<IptvChannel>(), store.favorites.first())

        store.toggle(cnn)
        assertEquals(listOf(cnn), store.favorites.first())

        store.toggle(bbc)
        assertEquals(listOf(cnn, bbc), store.favorites.first())

        // Toggling CNN again removes it (matched by streamId).
        store.toggle(cnn.copy(name = "CNN International"))
        assertEquals(listOf(bbc), store.favorites.first())
    }
}
