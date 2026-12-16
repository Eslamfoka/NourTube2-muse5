package com.nourtube.app.localization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The localization gate: **every app-owned string must exist in Arabic, in every module.**
 *
 * ## The bug this exists to stop coming back
 *
 * The owner reported an Arabic phone showing an English YouTube action menu ("Play", "Download",
 * "Go to channel"…) and a half-English Live TV screen ("Search in categories", "Continue Watching",
 * "Categories", the bottom navigation). None of it was a *translation* problem — the strings were
 * hard-coded English literals in Kotlin, so no translation could reach them, and a `values-ar/`
 * entry for them did not exist to be missing.
 *
 * Two things therefore have to hold, and both are checked here rather than by eye:
 *
 * 1. **Parity.** Every key in a module's `values/strings.xml` has an entry in `values-ar/`, and
 *    nothing extra is stranded in Arabic. A missing Arabic entry does not fail the build — Android
 *    silently falls back to English — which is exactly how a screen ends up half-translated.
 * 2. **Format-specifier agreement.** `%1$s`/`%1$d` placeholders must match between the two, or the
 *    Arabic build throws `IllegalFormatConversionException` **at the moment that screen is shown** —
 *    a crash no English test run would ever produce.
 *
 * `LocalizedScreensTest` covers the other half: that the screens actually *call* these resources
 * instead of carrying literals again.
 */
class StringResourcesTest {

    /** Every module that ships user-visible string resources. */
    private val modules = listOf(
        "app",
        "core-ui",
        "player",
        "feature-browse",
        "feature-downloads",
        "feature-library",
        "vip-ui",
    )

    @Test
    fun `every module has both an English and an Arabic strings file`() {
        modules.forEach { module ->
            assertTrue("$module is missing values/strings.xml", stringsFile(module, "values").isFile)
            assertTrue("$module is missing values-ar/strings.xml", stringsFile(module, "values-ar").isFile)
        }
    }

    @Test
    fun `every English string has an Arabic translation`() {
        modules.forEach { module ->
            val english = readStrings(module, "values")
            val arabic = readStrings(module, "values-ar")
            val missing = english.keys - arabic.keys
            assertTrue(
                "$module: ${missing.size} string(s) have no Arabic translation: " +
                    missing.sorted().joinToString(", "),
                missing.isEmpty(),
            )
        }
    }

    @Test
    fun `no Arabic string is stranded without an English default`() {
        modules.forEach { module ->
            val english = readStrings(module, "values")
            val arabic = readStrings(module, "values-ar")
            val stranded = arabic.keys - english.keys
            assertTrue(
                "$module: Arabic-only string(s) with no English default: ${stranded.sorted()}",
                stranded.isEmpty(),
            )
        }
    }

    /**
     * A duplicate `<string name="x">` silently wins or loses depending on file order, and the two
     * copies drift. AAPT does not reject them, so this does.
     */
    @Test
    fun `no string key is declared twice in the same file`() {
        modules.forEach { module ->
            listOf("values", "values-ar").forEach { qualifier ->
                val keys = readKeysInOrder(module, qualifier)
                val duplicates = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
                assertTrue("$module/$qualifier has duplicate keys: ${duplicates.sorted()}", duplicates.isEmpty())
            }
        }
    }

    /**
     * `getString(R.string.x, arg)` formats against whichever locale is active. If the Arabic value
     * has a placeholder the English one does not (or a `%1$d` where English has `%1$s`), the app
     * throws when that screen is drawn — only in Arabic, only on that screen.
     */
    @Test
    fun `format specifiers match between English and Arabic`() {
        val specifier = Regex("""%(\d+)\$([a-zA-Z])""")
        modules.forEach { module ->
            val english = readStrings(module, "values")
            val arabic = readStrings(module, "values-ar")
            english.forEach { (key, englishValue) ->
                val arabicValue = arabic[key] ?: return@forEach
                val en = specifier.findAll(englishValue).map { it.value }.toSet()
                val ar = specifier.findAll(arabicValue).map { it.value }.toSet()
                assertEquals("$module/$key: placeholders differ between en and ar", en, ar)
            }
        }
    }

    /**
     * The exact strings from the owner's screenshot of the YouTube action menu, with the Arabic they
     * asked for. Pinned by value, not merely by existence: this is the menu the bug report was
     * about, and "there is an Arabic entry" is not the same claim as "it says the right thing".
     */
    @Test
    fun `the video action menu carries the requested Arabic wording`() {
        val arabic = readStrings("app", "values-ar")
        val expected = mapOf(
            "vopt_play" to "تشغيل",
            "vopt_download" to "تنزيل",
            "vopt_go_to_channel" to "الانتقال إلى القناة",
            "vopt_background" to "التشغيل في الخلفية",
            "vopt_popup" to "التشغيل في نافذة منبثقة",
            "vopt_add_playlist" to "إضافة إلى قائمة التشغيل",
            "vopt_enqueue" to "إضافة إلى قائمة الانتظار",
            "vopt_watch_later_add" to "الإضافة إلى المشاهدة لاحقًا",
            "vopt_like" to "إعجاب",
            "vopt_not_interested" to "لست مهتمًا",
            "vopt_dont_recommend" to "عدم اقتراح هذه القناة",
        )
        expected.forEach { (key, value) ->
            assertEquals("app/$key", value, arabic[key])
        }
    }

    /** The English side of that same menu, so switching back to English is not silently reworded. */
    @Test
    fun `the video action menu keeps its English wording`() {
        val english = readStrings("app", "values")
        assertEquals("Play", english["vopt_play"])
        assertEquals("Download", english["vopt_download"])
        assertEquals("Go to channel", english["vopt_go_to_channel"])
        assertEquals("Start playing in the background", english["vopt_background"])
        assertEquals("Start playing in a popup", english["vopt_popup"])
        assertEquals("Add to playlist", english["vopt_add_playlist"])
        assertEquals("Enqueue", english["vopt_enqueue"])
        assertEquals("Add to Watch Later", english["vopt_watch_later_add"])
        assertEquals("Like", english["vopt_like"])
        assertEquals("Not interested", english["vopt_not_interested"])
        assertEquals("Don’t recommend channel", english["vopt_dont_recommend"])
    }

    /** The Live TV / category screen from the second screenshot, and the bottom navigation with it. */
    @Test
    fun `the IPTV and navigation labels carry the requested Arabic wording`() {
        val arabic = readStrings("app", "values-ar")
        val expected = mapOf(
            "iptv_search_in_categories" to "البحث في التصنيفات",
            "iptv_bucket_continue_watching" to "متابعة المشاهدة",
            "iptv_bucket_recently_added" to "أضيفت حديثًا",
            "iptv_categories_header" to "التصنيفات",
            "nav_home" to "الرئيسية",
            // Owner renamed the TikTok tab (2026-12-02): it now holds the feed, shared links and the downloader.
            "nav_tiktok" to "الفيديوهات والتنزيلات",
            "nav_library" to "المكتبة",
            "nav_browser" to "المتصفح",
            "nav_live_tv" to "البث المباشر",
            "nav_services" to "الخدمات",
        )
        expected.forEach { (key, value) -> assertEquals("app/$key", value, arabic[key]) }
    }

    /**
     * Live TV's own vocabulary — the words the owner listed for the IPTV screens — must be in Arabic
     * and must not have been left as the English they were.
     */
    @Test
    fun `the IPTV screen vocabulary is translated, not copied`() {
        val english = readStrings("app", "values")
        val arabic = readStrings("app", "values-ar")
        val keys = listOf(
            "iptv_live", "iptv_section_live_tv", "iptv_section_movies", "iptv_section_series",
            "iptv_search_placeholder", "iptv_no_results", "iptv_bucket_favourites",
            "iptv_queue_title", "iptv_detail_play", "iptv_player_keep_playing",
            "action_retry", "action_pause", "action_stop", "iptv_fullscreen",
            "iptv_nothing_here_yet", "iptv_catchup_load_failed",
        )
        keys.forEach { key ->
            val en = english[key] ?: error("app/values is missing $key")
            val ar = arabic[key] ?: error("app/values-ar is missing $key")
            assertTrue("app/$key is still English in values-ar: $ar", ar != en)
            assertTrue("app/$key has no Arabic letters in values-ar: $ar", ar.any { it in ARABIC_RANGE })
        }
    }

    /**
     * Arabic values must actually be Arabic.
     *
     * Not every entry can be: `settings_language_english` is deliberately the word "English" in both,
     * and a few carry only a product name or a number format. Those are listed here explicitly, so
     * adding a new untranslated entry has to be a decision rather than an oversight.
     */
    @Test
    fun `Arabic values are written in Arabic, apart from the declared exceptions`() {
        val untranslatable = setOf(
            // The language picker names each language in ITS OWN language, by design.
            "settings_language_english",
            "settings_language_arabic",
            // Pure format strings / punctuation, with nothing to translate.
            "iptv_selected_row_count", "iptv_player_scale_16_9", "iptv_player_scale_4_3",
            "fb_score", "fb_goal_body", "qr_name_and_size", "dl_kind_and_status",
            "browse_tab_with_count", "wa_page_of", "upd_percent", "playlist_picker_video_count",
            "br_find_counter", "br_tab_count", "services_card_cd",
            "dash_notif_feedback_body", "notif_new_videos_line",
            // A URL example, and product/protocol names that are not translated anywhere.
            "settings_resolver_placeholder", "dl_kind_stream", "br_vpn",
        )
        val english = readStrings("app", "values")
        val arabic = readStrings("app", "values-ar")
        val untranslated = english.keys
            .filter { it !in untranslatable }
            .filter { key ->
                val ar = arabic[key] ?: return@filter false
                // Something with no Arabic letters at all, and different from a pure-symbol value.
                ar.none { it in ARABIC_RANGE } && ar.any { it.isLetter() }
            }
        assertTrue(
            "app/values-ar has untranslated entries (add to `untranslatable` only deliberately): " +
                untranslated.sorted().joinToString(", "),
            untranslated.isEmpty(),
        )
    }

    private companion object {
        /** The Arabic Unicode block, enough to tell "translated" from "copied English". */
        val ARABIC_RANGE = '؀'..'ۿ'
    }

    // ---- reading the resource files ---------------------------------------------------------

    private fun stringsFile(module: String, qualifier: String) =
        File(repoRoot(), "$module/src/main/res/$qualifier/strings.xml")

    private fun readStrings(module: String, qualifier: String): Map<String, String> {
        val file = stringsFile(module, qualifier)
        require(file.isFile) { "missing $file" }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return buildMap {
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                put(element.getAttribute("name"), element.textContent)
            }
        }
    }

    private fun readKeysInOrder(module: String, qualifier: String): List<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stringsFile(module, qualifier))
        val nodes = doc.getElementsByTagName("string")
        return buildList {
            for (i in 0 until nodes.length) add((nodes.item(i) as Element).getAttribute("name"))
        }
    }

    /** A unit test runs with its module directory as the working directory; walk up to the root. */
    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return requireNotNull(dir) { "could not find the repository root from ${File(".").absolutePath}" }
    }
}
