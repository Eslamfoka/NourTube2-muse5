package com.nourtube.app.iptv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvParentalTest {

    @Test
    fun `in-memory store starts with no pin configured`() = runTest {
        val store = InMemoryIptvParentalStore()
        assertNull(store.pin.first())
    }

    @Test
    fun `setPin then clearPin round-trips`() = runTest {
        val store = InMemoryIptvParentalStore()
        store.setPin("1234")
        assertEquals("1234", store.pin.first())

        store.clearPin()
        assertNull(store.pin.first())
    }

    @Test
    fun `setPin replaces a previously set pin`() = runTest {
        val store = InMemoryIptvParentalStore()
        store.setPin("1234")
        store.setPin("5678")
        assertEquals("5678", store.pin.first())
    }
}
