package com.nourtube.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The update check must not die because one host is having a bad day.
 *
 * ## What happened
 *
 * The owner tapped "Check for updates" with v1.11.14 (78) published and live, and got
 * *"Couldn't check right now."* The release was fine; `raw.githubusercontent.com` was not. Measured
 * on 2026-08-17, three consecutive attempts for the very same file returned **Timeout, then 429,
 * then 503**, while the identical file served from jsDelivr and from the GitHub contents API both
 * answered `200` with `min_version_code = 78`.
 *
 * `fetchRemoteConfig` made **one** attempt against **one** host and mapped any non-200 to null, so a
 * transient CDN wobble left a *forced*-update mechanism with no way through — the one mechanism that
 * must keep working, since it is how every fix reaches the owner and everyone they share the app
 * with.
 *
 * ## What this pins
 *
 * The same file, from the same repository, reachable by more than one route. These are mirrors of
 * one source of truth, not new sources: GitHub serves all three, and the content is byte-identical.
 * Nothing here changes what is trusted.
 */
class UpdateConfigMirrorsTest {

    private val personal = "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update.json"
    private val shared = "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update-shared.json"

    @Test
    fun `the configured url is always tried first`() {
        assertEquals(personal, updateConfigMirrors(personal).first())
    }

    @Test
    fun `a raw githubusercontent url gains a jsdelivr and an api mirror`() {
        val mirrors = updateConfigMirrors(personal)
        assertEquals(3, mirrors.size)
        assertTrue(mirrors.toString(), mirrors.any { it.startsWith("https://cdn.jsdelivr.net/gh/") })
        assertTrue(mirrors.toString(), mirrors.any { it.startsWith("https://api.github.com/repos/") })
    }

    /** Each flavour keeps its OWN config file — mixing them would install the wrong package. */
    @Test
    fun `the mirrors point at the same file, not at update dot json for every flavour`() {
        updateConfigMirrors(shared).forEach {
            assertTrue(it, it.contains("update-shared.json"))
        }
    }

    @Test
    fun `the mirrors keep the owner repo and branch`() {
        updateConfigMirrors(personal).forEach {
            assertTrue(it, it.contains("Eslamfoka/nourtubeapk"))
        }
        assertTrue(updateConfigMirrors(personal).any { it.contains("@main/") || it.contains("/main/") })
    }

    /**
     * A self-hosted or otherwise non-GitHub config is used exactly as given. Inventing mirrors for a
     * host we know nothing about would send the update check somewhere the owner never configured.
     */
    @Test
    fun `a non-github url gets no invented mirrors`() {
        val custom = "https://updates.example.com/nourtube.json"
        assertEquals(listOf(custom), updateConfigMirrors(custom))
    }

    @Test
    fun `a blank url yields nothing to try`() {
        assertEquals(emptyList<String>(), updateConfigMirrors(""))
        assertEquals(emptyList<String>(), updateConfigMirrors("   "))
    }

    @Test
    fun `no mirror is listed twice`() {
        val mirrors = updateConfigMirrors(personal)
        assertEquals(mirrors.size, mirrors.distinct().size)
    }
}
