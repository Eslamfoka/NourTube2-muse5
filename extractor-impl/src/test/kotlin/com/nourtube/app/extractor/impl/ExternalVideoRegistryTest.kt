package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.11.8 turned these ids from a counter (`ext_1`, `ext_2` ...) into a hash of the source URL.
 * That one change is what gives Links & Shared its dedupe, its watched badges and its working
 * resume, so the determinism is worth pinning directly.
 */
class ExternalVideoRegistryTest {

    private val tiktokUrl = "https://www.tiktok.com/@someone/video/1234567890"
    private val facebookUrl = "https://www.facebook.com/watch/?v=987654321"

    @Test
    fun `the same source url always yields the same id`() {
        assertEquals(ExternalVideoRegistry.idFor(tiktokUrl), ExternalVideoRegistry.idFor(tiktokUrl))
    }

    @Test
    fun `the same link registered twice occupies one id`() {
        // Why imports and downloads cannot silently duplicate.
        val registry = ExternalVideoRegistry()

        val first = registry.register("https://cdn.example/a.mp4", "Clip", tiktokUrl)
        val second = registry.register("https://cdn.example/a-resigned.mp4", "Clip", tiktokUrl)

        assertEquals(first, second)
    }

    @Test
    fun `different source urls yield different ids`() {
        assertNotEquals(ExternalVideoRegistry.idFor(tiktokUrl), ExternalVideoRegistry.idFor(facebookUrl))
    }

    @Test
    fun `an id is recognised as external and is url-safe`() {
        val id = ExternalVideoRegistry.idFor(tiktokUrl)

        assertTrue(ExternalVideoRegistry.isExternalId(id))
        // It rides in a navigation route, so anything needing escaping would break the route.
        assertTrue(id.all { it.isLetterOrDigit() || it == '_' })
    }

    @Test
    fun `a youtube video id is not mistaken for an external one`() {
        assertFalse(ExternalVideoRegistry.isExternalId("dQw4w9WgXcQ"))
    }

    @Test
    fun `a registered id resolves to its stream url and title`() {
        val registry = ExternalVideoRegistry()

        val id = registry.register("https://cdn.example/a.mp4", "My clip", tiktokUrl)

        assertEquals(ExternalVideo("https://cdn.example/a.mp4", "My clip"), registry.resolve(id))
    }

    @Test
    fun `an unregistered id resolves to null rather than throwing`() {
        assertNull(ExternalVideoRegistry().resolve("ext_deadbeef"))
    }

    @Test
    fun `update re-points an id at a freshly resolved url without changing the id`() {
        // Media URLs are signed and expire within hours; the id must survive re-resolution or the
        // watched state and resume position saved against it would be orphaned.
        val registry = ExternalVideoRegistry()
        val id = registry.register("https://cdn.example/expired.mp4", "Clip", tiktokUrl)

        registry.update(id, "https://cdn.example/fresh.mp4", "Clip")

        assertEquals(id, ExternalVideoRegistry.idFor(tiktokUrl))
        assertEquals("https://cdn.example/fresh.mp4", registry.resolve(id)?.url)
    }

    @Test
    fun `rehydrate restores saved entries under their original ids`() {
        // What makes a saved link play after an app restart.
        val idBefore = ExternalVideoRegistry.idFor(tiktokUrl)
        val registry = ExternalVideoRegistry()

        registry.rehydrate(listOf(Triple(tiktokUrl, "https://cdn.example/a.mp4", "Clip")))

        assertEquals("https://cdn.example/a.mp4", registry.resolve(idBefore)?.url)
    }

    @Test
    fun `register defaults the identity to the url itself`() {
        // The external browser's grabbed URL is the stable identity it has.
        val registry = ExternalVideoRegistry()

        val id = registry.register("https://example.com/video.mp4", "Grabbed")

        assertEquals(ExternalVideoRegistry.idFor("https://example.com/video.mp4"), id)
    }
}
