package com.nourtube.app.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings ▸ Resolver ▸ "Resolver instances" must hold **cobalt API endpoints**, never a video link.
 *
 * ## The defect this pins
 *
 * The owner's own screenshot of the failure had `https://www.facebook.com/share/v/1SGx8E818y/`
 * typed into the *Resolver instances* box — an easy mistake, since it is a text field asking for a
 * URL that sits directly under the paragraph about pasting video links.
 *
 * [ResolverSettingsStore.instances] uses the user's list **instead of**
 * [ResolverSettingsStore.DEFAULT_INSTANCES], and [ResolverSettingsStore.parseInstances] accepted
 * anything beginning `http`. So that one mis-paste silently pointed every resolve at facebook.com,
 * which answers HTML rather than the cobalt JSON — and Facebook, Instagram, X and the TikTok
 * fallback all stopped resolving at once, with nothing on screen connecting it to the setting.
 *
 * A content site is never a cobalt instance, so dropping those entries costs a real configuration
 * nothing and makes the mis-paste self-healing: the list falls back to the shipped defaults.
 */
class ResolverInstancesTest {

    @Test
    fun `a pasted facebook video link is not accepted as a resolver instance`() {
        assertEquals(emptyList<String>(), ResolverSettingsStore.parseInstances("https://www.facebook.com/share/v/1SGx8E818y/"))
    }

    @Test
    fun `a pasted link from any content site is rejected`() {
        listOf(
            "https://www.facebook.com/reel/123",
            "https://fb.watch/abc/",
            "https://www.instagram.com/reel/xyz/",
            "https://vt.tiktok.com/ZS123/",
            "https://www.tiktok.com/@user/video/123",
            "https://x.com/user/status/123",
            "https://twitter.com/user/status/123",
            "https://www.youtube.com/watch?v=abc",
            "https://youtu.be/abc",
        ).forEach { assertEquals(it, emptyList<String>(), ResolverSettingsStore.parseInstances(it)) }
    }

    /** A mis-paste must fall back to the shipped defaults rather than leaving no resolver at all. */
    @Test
    fun `rejecting the mis-paste leaves the defaults in play`() {
        val parsed = ResolverSettingsStore.parseInstances("https://www.facebook.com/share/v/1SGx8E818y/")
        assertTrue(parsed.isEmpty())
        assertTrue(ResolverSettingsStore.DEFAULT_INSTANCES.isNotEmpty())
    }

    /** A genuine self-hosted instance keeps working exactly as before — this is not a whitelist. */
    @Test
    fun `real cobalt instances are still accepted`() {
        val parsed = ResolverSettingsStore.parseInstances(
            "https://co.otomir23.me/\n http://192.168.1.9:9000 , https://cobalt.my-domain.example",
        )
        assertEquals(
            listOf("https://co.otomir23.me", "http://192.168.1.9:9000", "https://cobalt.my-domain.example"),
            parsed,
        )
    }

    /** Only the mis-pasted entry is dropped; a valid instance on another line survives. */
    @Test
    fun `a good instance beside a mis-pasted link is kept`() {
        assertEquals(
            listOf("https://co.otomir23.me"),
            ResolverSettingsStore.parseInstances("https://www.facebook.com/share/v/1SGx8E818y/\nhttps://co.otomir23.me"),
        )
    }

    /**
     * The host must be matched as a host, not with `contains` — a self-hosted instance is allowed to
     * have any name at all, including one that mentions a site it resolves.
     */
    @Test
    fun `a self-hosted instance whose name merely mentions a site is kept`() {
        assertEquals(
            listOf("https://cobalt.facebook-tools.example"),
            ResolverSettingsStore.parseInstances("https://cobalt.facebook-tools.example"),
        )
    }

    /** The Settings screen needs to know it should warn, so the rejection is reportable. */
    @Test
    fun `a rejected entry is detectable for the settings warning`() {
        assertTrue(ResolverSettingsStore.holdsOnlyRejectedEntries("https://www.facebook.com/share/v/1SGx8E818y/"))
        assertFalse(ResolverSettingsStore.holdsOnlyRejectedEntries("https://co.otomir23.me"))
        assertFalse(ResolverSettingsStore.holdsOnlyRejectedEntries(""))
        assertFalse(ResolverSettingsStore.holdsOnlyRejectedEntries("   "))
    }
}
