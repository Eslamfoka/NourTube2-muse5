package com.nourtube.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cold-start crash guard (2026-12-10): only path-safe ids may become `player/{videoId}`. */
class PlayerNavigationTest {

    @Test
    fun `real ids from every source are accepted`() {
        assertTrue(isNavigablePlayerVideoId("dQw4w9WgXcQ"))          // YouTube
        assertTrue(isNavigablePlayerVideoId("a-_B1c2D3e4"))          // YouTube, - and _
        assertTrue(isNavigablePlayerVideoId("ext_9f2a1c0b7e"))       // external / phone media
        assertTrue(isNavigablePlayerVideoId(
            com.nourtube.app.iptv.encodeDirectStreamId("http://host:8080/live/u/p/123.ts?token=a/b"),
        ))                                                            // IPTV direct id
    }

    @Test
    fun `blank and missing ids are rejected - the literal player slash route`() {
        assertFalse(isNavigablePlayerVideoId(null))
        assertFalse(isNavigablePlayerVideoId(""))
        assertFalse(isNavigablePlayerVideoId("   "))
    }

    @Test
    fun `ids that would break route matching are rejected`() {
        listOf("abc/def", "abc?x=1", "abc#t", "a b", "abc\n", "a%2F", "{videoId}", "a&b", "a\\b")
            .forEach { assertFalse(it, isNavigablePlayerVideoId(it)) }
        assertFalse(isNavigablePlayerVideoId("a".repeat(5000)))
    }
}
