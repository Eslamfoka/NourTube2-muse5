package com.nourtube.app.iptv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvHistoryStoreTest {

    private fun channel(id: String) = IptvChannel(id, "Channel $id", null, null)

    @Test
    fun `record puts the newest channel first`() = runTest {
        val store = InMemoryIptvHistoryStore()
        store.record(channel("1"))
        store.record(channel("2"))
        assertEquals(listOf("2", "1"), store.channels.first().map { it.streamId })
    }

    @Test
    fun `re-recording an existing channel moves it to the front without duplicating`() = runTest {
        val store = InMemoryIptvHistoryStore()
        store.record(channel("1"))
        store.record(channel("2"))
        store.record(channel("1"))
        assertEquals(listOf("1", "2"), store.channels.first().map { it.streamId })
    }

    @Test
    fun `history caps at 30 dropping the oldest`() = runTest {
        val store = InMemoryIptvHistoryStore()
        (1..31).forEach { store.record(channel(it.toString())) }
        val ids = store.channels.first().map { it.streamId }
        assertEquals(30, ids.size)
        assertEquals("31", ids.first())
        assertTrue("1" !in ids)
    }

    @Test
    fun `clearAll empties the history`() = runTest {
        val store = InMemoryIptvHistoryStore()
        store.record(channel("1"))
        store.clearAll()
        assertTrue(store.channels.first().isEmpty())
    }
}
