package com.nourtube.desktop

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The cache exists to be thrown away at the right moment — see [StreamUrlCache]'s class doc. These
 * cover the two behaviours that make the difference between a working recovery and a silent no-op:
 * [StreamUrlCache.invalidateAll] actually clearing, and `forceRefresh` actually bypassing.
 */
class StreamUrlCacheTest {

    private class FakeClock(var nowMs: Long = 0L)

    private fun cache(clock: FakeClock, ttlMs: Long = 1_000L) =
        StreamUrlCache<String>(ttlMs = ttlMs, nowMs = { clock.nowMs })

    @Test
    fun `a second lookup inside the ttl is served without loading again`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)
        var loads = 0

        val first = cache.get("id") { loads++; "url-1" }
        clock.nowMs = 500
        val second = cache.get("id") { loads++; "url-2" }

        assertEquals("url-1", first)
        assertEquals("url-1", second)
        assertEquals(1, loads)
    }

    @Test
    fun `an expired entry loads again`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)
        var loads = 0

        cache.get("id") { loads++; "url-1" }
        clock.nowMs = 1_001
        val second = cache.get("id") { loads++; "url-2" }

        assertEquals("url-2", second)
        assertEquals(2, loads)
    }

    @Test
    fun `forceRefresh bypasses a live entry`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)
        cache.get("id") { "stale-url" }

        // This is the recovery path after the CDN refused an already-issued URL. Serving the cached
        // value here would hand back the very link that was just refused, and the retry would do
        // nothing at all while looking like it had tried.
        val refreshed = cache.get("id", forceRefresh = true) { "fresh-url" }

        assertEquals("fresh-url", refreshed)
    }

    @Test
    fun `forceRefresh replaces the cached value for later lookups too`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)
        cache.get("id") { "stale-url" }
        cache.get("id", forceRefresh = true) { "fresh-url" }

        val next = cache.get("id") { "should-not-load" }

        assertEquals("fresh-url", next)
    }

    @Test
    fun `invalidateAll clears every entry`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)
        cache.get("a") { "url-a" }
        cache.get("b") { "url-b" }
        assertEquals(2, cache.size())

        cache.invalidateAll()

        assertEquals(0, cache.size())
        assertEquals("reloaded", cache.get("a") { "reloaded" })
    }

    @Test
    fun `a failed load is not cached`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)

        val failed = cache.get("id") { null }
        val thenSucceeded = cache.get("id") { "url" }

        // Pinning a transient failure in place for the whole TTL would turn one bad moment into ten
        // minutes of a video refusing to open.
        assertEquals(null, failed)
        assertEquals("url", thenSucceeded)
    }

    @Test
    fun `entries are kept per key`() = runTest {
        val clock = FakeClock()
        val cache = cache(clock)

        assertEquals("url-a", cache.get("a") { "url-a" })
        assertEquals("url-b", cache.get("b") { "url-b" })
        assertEquals("url-a", cache.get("a") { "reloaded-a" })
    }
}
