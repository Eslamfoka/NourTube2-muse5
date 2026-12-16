package com.nourtube.app

import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.tiktok.InMemoryTikTokImportedStore
import com.nourtube.app.tiktok.TikTokVideo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The saved-link registry must be populated at app start, not only when Links & Shared is opened.
 *
 * This is the fix for "TikTok/Facebook/Instagram links download but do not play": the registry is
 * in-memory and was rehydrated solely from `LinksViewModel.init`, so after Android killed the
 * backgrounded app a saved link had no stream to play — while downloading, which reads the
 * persisted URL directly and never touches the registry, carried on working.
 */
class ExternalMediaRehydratorTest {

    private val pageUrl = "https://www.facebook.com/watch/?v=987654321"
    private val mediaUrl = "https://video.xx.fbcdn.net/v/clip.mp4?oe=ABC"

    private fun savedLink() = TikTokVideo(
        id = "saved",
        description = "A reel",
        author = "facebook.com",
        playUrl = mediaUrl,
        coverUrl = null,
        sourceUrl = pageUrl,
    )

    @Test
    fun `a saved link is playable without ever opening Links and Shared`() = runTest {
        val store = InMemoryTikTokImportedStore()
        store.add(savedLink())
        val registry = ExternalVideoRegistry()
        // The precondition -- and the bug: nothing has registered it yet.
        assertNull(registry.resolve(ExternalVideoRegistry.idFor(pageUrl)))

        ExternalMediaRehydrator(store, registry).rehydrateOnce()

        val entry = registry.resolve(ExternalVideoRegistry.idFor(pageUrl))
        assertNotNull("the saved link must resolve after app start", entry)
        assertEquals(mediaUrl, entry?.url)
    }

    /** A link saved later in the session is registered too, so it plays without a restart. */
    @Test
    fun `a link saved after start is registered as well`() = runTest {
        val store = InMemoryTikTokImportedStore()
        val registry = ExternalVideoRegistry()
        ExternalMediaRehydrator(store, registry).rehydrateOnce()

        store.add(savedLink())
        ExternalMediaRehydrator(store, registry).rehydrateOnce()

        assertNotNull(registry.resolve(ExternalVideoRegistry.idFor(pageUrl)))
    }

    /** The id is keyed on the PAGE url, so a refreshed media URL lands on the same id. */
    @Test
    fun `a re-resolved media url keeps the same id`() = runTest {
        val store = InMemoryTikTokImportedStore()
        val registry = ExternalVideoRegistry()
        ExternalMediaRehydrator(store, registry).rehydrateOnce()

        store.add(savedLink())
        store.add(savedLink().copy(playUrl = "https://video.xx.fbcdn.net/v/clip.mp4?oe=FRESH"))
        ExternalMediaRehydrator(store, registry).rehydrateOnce()

        val entry = registry.resolve(ExternalVideoRegistry.idFor(pageUrl))
        assertEquals("https://video.xx.fbcdn.net/v/clip.mp4?oe=FRESH", entry?.url)
    }
}
