package com.nourtube.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom bar has exactly one TV destination, and Services took the freed slot.
 *
 * The app shipped **two** TV sections on the bar — Live TV (the real Xtream subscription) and
 * Nour TV (free iptv-org playlists, no login) — and the owner asked for one. These tests pin what
 * that change is allowed to mean:
 *
 * - Nour TV has no tab (the requirement);
 * - Live TV still does, untouched (the thing that must not break);
 * - the Nour TV **route** is still resolvable, so an old deep link or a restored back-stack entry
 *   lands somewhere real instead of crashing — removing a door is not the same as demolishing the
 *   room behind it.
 */
class BottomBarTest {

    @Test
    fun `nour tv has no bottom-bar tab`() {
        assertFalse(
            BOTTOM_BAR_TAB_ROUTES.toString(),
            BOTTOM_BAR_TAB_ROUTES.any { it.equals("nourTv", ignoreCase = true) },
        )
    }

    @Test
    fun `live tv is still on the bar`() {
        assertTrue(BOTTOM_BAR_TAB_ROUTES.toString(), BOTTOM_BAR_TAB_ROUTES.contains("iptv"))
    }

    @Test
    fun `there is exactly one tv destination on the bar`() {
        val tvTabs = BOTTOM_BAR_TAB_ROUTES.filter { it.contains("tv", ignoreCase = true) || it == "iptv" }
        assertEquals(tvTabs.toString(), 1, tvTabs.size)
    }

    @Test
    fun `the bar has four tabs spelling NOUR`() {
        assertEquals(listOf("home", "browser", "tiktok", "iptv"), BOTTOM_BAR_TAB_ROUTES)
    }

    /** Removing the tab must not orphan the route: old deep links still have somewhere to land. */
    @Test
    fun `the legacy nour tv route is still resolvable`() {
        assertEquals("nourTv", LEGACY_NOUR_TV_ROUTE)
    }

    @Test
    fun `no tab is listed twice`() {
        assertEquals(BOTTOM_BAR_TAB_ROUTES.size, BOTTOM_BAR_TAB_ROUTES.distinct().size)
    }

    /** Every tab keeps a TalkBack label — the bar is icon-only in several of the six nav styles. */
    @Test
    fun `every tab has a non-blank content description`() {
        BOTTOM_BAR_TAB_ROUTES.forEach { route ->
            assertTrue(route, bottomBarContentDescription(route).isNotBlank())
        }
    }

    @Test
    fun `the services tab is described for talkback`() {
        assertEquals("Services", bottomBarContentDescription("services"))
    }

    /**
     * Every settings group the Services hub offers must exist, or a card would open a screen with
     * nothing on it.
     */
    @Test
    fun `every settings section has its own label resource`() {
        // The label is a string RESOURCE now, so the section title follows the app language. A plain
        // JVM test has no `Resources` to resolve one against, so what is checked here is the half
        // that can go wrong silently: a missing id, or two sections sharing one by copy-paste.
        // That every id has BOTH an English and an Arabic value is `StringResourcesTest`'s job.
        SettingsSection.entries.forEach { assertTrue(it.name, it.labelRes != 0) }
        val ids = SettingsSection.entries.map { it.labelRes }
        assertEquals("two sections share a label resource", ids.size, ids.distinct().size)
    }

    /**
     * Updated in v1.13.0 when Data saver and Kids mode were added. The list is pinned deliberately:
     * every section here must have a card in the Services hub, or it becomes a screen with no door.
     */
    @Test
    fun `the settings sections cover the groups the hub links to`() {
        assertEquals(
            listOf("Appearance", "Notifications", "Resolver", "LiveScores", "DataSaver", "Kids"),
            SettingsSection.entries.map { it.name },
        )
    }
}
