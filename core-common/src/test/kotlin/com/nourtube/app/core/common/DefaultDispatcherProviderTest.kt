package com.nourtube.app.core.common

import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultDispatcherProviderTest {

    @Test
    fun `exposes standard coroutine dispatchers`() {
        val provider = DefaultDispatcherProvider()

        assertEquals(Dispatchers.IO, provider.io)
        assertEquals(Dispatchers.Default, provider.default)
    }
}
