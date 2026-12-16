package com.nourtube.app.localization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The other half of the localization gate: **the screens must ask for a resource, not carry a
 * literal.**
 *
 * `StringResourcesTest` proves every English string has an Arabic one. That is worth nothing if the
 * screen never looks a string up — which is exactly what the reported bug was. The YouTube action
 * menu had a perfectly good `values-ar/` beside it and still showed English, because
 * `VideoActionsViewModel` built `VideoOption("play", "Play", …)` from a Kotlin literal that no
 * translation could ever reach.
 *
 * So this reads the source of the screens the report named and fails on a user-visible English
 * literal in them. It is a source-text check, not a UI test, on purpose: it runs in the ordinary
 * JVM unit-test suite (this repo has no instrumentation set-up and the owner's device is the only
 * Android runtime available), it is fast, and it catches the fault at the place that causes it.
 *
 * The scope is **every UI module**, not a curated list: the owner's follow-up was "i need to make
 * arabic for any think not only this list", so a literal anywhere fails this. What may stay English
 * is named one by one in `allowedLiterals`, with the reason.
 */
class LocalizedScreensTest {

    /**
     * Every Kotlin source in every module that draws UI. Not a curated list — the owner's
     * instruction was "Arabic for anything, not only this list", so the guard covers the whole app
     * and the exceptions are named one by one below.
     */
    private val guardedModules = listOf(
        "app", "core-ui", "player", "feature-browse", "feature-downloads", "feature-library", "vip-ui",
    )

    /**
     * The only user-facing literals allowed to stay as they are, each because translating it would
     * be wrong — not because it was missed.
     *
     * Add to this list only with a reason. "It is hard to translate" is not one.
     */
    private val allowedLiterals = setOf(
        // The NourTube wordmark, drawn letter-group by letter-group in the top bar. A brand name is
        // not translated, and the two halves are coloured separately.
        "Nour", "Tube", "VIP",
        // The three build editions on the install-QR screen. These are the names of the APKs
        // themselves — the file a person downloads is called this.
        "NourTube", "NourTube Plus", "NourTube Shared",
    )

    /**
     * Lines to skip: Compose's animation APIs take a `label` too, and that one is a debug name for
     * the inspector, not something a person ever reads.
     */
    private val notUserFacing = Regex("""animate|updateTransition|rememberInfiniteTransition""")

    /**
     * Compose call sites whose string argument is read by a person: the text on screen, the label on
     * a control, the placeholder in a box, and the description TalkBack speaks.
     */
    private val userFacing = listOf(
        Regex("""\bText\s*\(\s*(?:text\s*=\s*)?"([^"\\\n]{2,})"""),
        Regex("""contentDescription\s*=\s*"([^"\\\n]{2,})"""),
        Regex("""\bplaceholder\s*=\s*\{\s*Text\s*\(\s*"([^"\\\n]{2,})"""),
        Regex("""\blabel\s*=\s*"([^"\\\n]{2,})"""),
        Regex("""\btitle\s*=\s*\{\s*Text\s*\(\s*"([^"\\\n]{2,})"""),
        Regex("""headlineContent\s*=\s*\{\s*Text\s*\(\s*"([^"\\\n]{2,})"""),
        Regex("""supportingContent\s*=\s*\{\s*Text\s*\(\s*"([^"\\\n]{2,})"""),
        Regex("""\btext\s*=\s*\{\s*Text\s*\(\s*"([^"\\\n]{2,})"""),
    )

    /** Interpolations and bare numbers: there is no English in them to translate. */
    private val interpolationOnly = Regex("""^[\s\p{Punct}]*\$[{\w]""")

    /**
     * A `label = "…"` whose value is a bare camelCase identifier is Compose's animation label —
     * a name for the inspector, never shown. `animateFloatAsState` often wraps across lines, so the
     * line-level skip above cannot see it.
     */
    private val debugLabel = Regex("""^[a-z][A-Za-z0-9]*$""")

    @Test
    fun `no screen anywhere carries a user-facing English literal`() {
        val offenders = mutableListOf<String>()
        guardedModules.forEach { module ->
            File(repoRoot(), "$module/src/main").walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val path = file.relativeTo(repoRoot()).invariantSeparatorsPath
                    stripComments(file.readLines()).forEachIndexed { index, line ->
                        if (notUserFacing.containsMatchIn(line)) return@forEachIndexed
                        userFacing.forEach { pattern ->
                            pattern.findAll(line).forEach { match ->
                                val text = match.groupValues[1]
                                val translatable = text.any { it.isLetter() } &&
                                    text !in allowedLiterals &&
                                    !interpolationOnly.containsMatchIn(text) &&
                                    !debugLabel.matches(text)
                                if (translatable) offenders += "$path:${index + 1}  \"$text\""
                            }
                        }
                    }
                }
        }
        assertTrue(
            "User-facing English literal(s) found — use stringResource / getString instead " +
                "(or add to `allowedLiterals` with a reason):\n" + offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    /**
     * The surfaces the owner reported, named explicitly so they can never be dropped from the sweep
     * above by a file move or a rename.
     */
    @Test
    fun `the reported screens are still covered by the sweep`() {
        listOf(
            "core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/VideoOptionsSheet.kt",
            "app/src/main/kotlin/com/nourtube/app/VideoActionsViewModel.kt",
            "app/src/main/kotlin/com/nourtube/app/VideoOptionsHost.kt",
            "app/src/main/kotlin/com/nourtube/app/iptv/IptvBrowseScreen.kt",
            "app/src/main/kotlin/com/nourtube/app/iptv/IptvHomeScreen.kt",
            "app/src/main/kotlin/com/nourtube/app/NourNavBar.kt",
        ).forEach { path ->
            assertTrue("guarded file no longer exists: $path", File(repoRoot(), path).isFile)
        }
    }

    /**
     * The action menu's labels must be resource IDS all the way from where they are built.
     *
     * A `ViewModel` cannot resolve a string: it has no `Context`, so it cannot see the language the
     * user picked. Building a finished label there is precisely the shape of the original bug, and
     * it would compile and pass every other test.
     */
    @Test
    fun `the video action menu is built from resource ids, not strings`() {
        val source = File(repoRoot(), "app/src/main/kotlin/com/nourtube/app/VideoActionsViewModel.kt").readText()
        val optionCalls = argumentsOfCallsTo("VideoOption", source)
        assertTrue("no VideoOption(...) calls found — has the file moved?", optionCalls.isNotEmpty())
        optionCalls.forEach { args ->
            assertTrue("VideoOption built from a literal label: VideoOption($args)", "R.string." in args)
        }
        // And the sheet must resolve those ids rather than expect finished text.
        val sheet = File(
            repoRoot(),
            "core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/VideoOptionsSheet.kt",
        ).readText()
        assertTrue("VideoOption should carry a @StringRes labelRes", "@StringRes val labelRes: Int" in sheet)
        assertTrue("the sheet should resolve labelRes", "stringResource(option.labelRes)" in sheet)
    }

    /**
     * The argument text of every `name(...)` call in [source], parenthesis-matched.
     *
     * A plain `name\(([^)]*)\)` regex stops at the first `)`, which for a multi-line entry is the
     * one closing an inner `if (…)` — and then "does this call use R.string" reads the wrong text.
     * That is not hypothetical: it is what this test got wrong first time round.
     */
    private fun argumentsOfCallsTo(name: String, source: String): List<String> = buildList {
        var index = source.indexOf("$name(")
        while (index >= 0) {
            var depth = 0
            var cursor = index + name.length
            val start = cursor + 1
            while (cursor < source.length) {
                when (source[cursor]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                cursor++
            }
            if (depth == 0 && cursor < source.length) add(source.substring(start, cursor))
            index = source.indexOf("$name(", cursor.coerceAtLeast(index + 1))
        }
    }

    /**
     * Provider data must NOT be translated.
     *
     * The IPTV sidebar mixes our five special buckets with the portal's own category names
     * ("English Movies 2026", "Arabic Movies 2026"). Only the buckets have resource ids; a portal
     * row falls through to its own name untouched. Translating those would invent data the provider
     * never sent — and would break the name matching the category icons and the search box do.
     */
    @Test
    fun `only app-owned IPTV buckets are translated, provider categories are passed through`() {
        val labels = File(repoRoot(), "app/src/main/kotlin/com/nourtube/app/iptv/IptvLabels.kt").readText()
        listOf("SPECIAL_ALL", "SPECIAL_FAVOURITES", "SPECIAL_HISTORY", "SPECIAL_CONTINUE", "SPECIAL_RECENT")
            .forEach { assertTrue("$it should map to a string resource", it in labels) }
        assertTrue(
            "a row that is not one of ours must fall through to the portal's own name",
            "else -> null" in labels && "?: row.name" in labels,
        )

        // And the bucketing logic itself stays pure — no R reference, because the desktop build and
        // the unit tests compile it without an Android resource system.
        val buckets = File(repoRoot(), "app/src/main/kotlin/com/nourtube/app/iptv/IptvBuckets.kt").readText()
        assertTrue("IptvBuckets must not reference R", "R.string" !in buckets)
    }

    /**
     * Arabic must lay out right-to-left, not merely read as Arabic.
     *
     * Three things have to be true together, and each is checked where it lives: the manifest opts
     * the app into RTL at all; the locale wrapper sets the layout direction from the chosen locale
     * (otherwise the configuration carries Arabic text in a left-to-right layout); and it uses
     * `setLocales`, so a resource missing in Arabic falls back to the app's English rather than to
     * whatever the phone's language happens to be.
     */
    @Test
    fun `Arabic gets an RTL layout, from the manifest and the locale wrapper`() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        assertTrue("the app must declare android:supportsRtl", "android:supportsRtl=\"true\"" in manifest)

        val wrapper = File(
            repoRoot(),
            "core-ui/src/main/kotlin/com/nourtube/app/core/ui/locale/AppLocaleWrapper.kt",
        ).readText()
        assertTrue("the wrapper must set the layout direction", "setLayoutDirection(locale)" in wrapper)
        assertTrue("the wrapper must replace the whole locale list", "config.setLocales(locales)" in wrapper)
    }

    /**
     * Every context that renders text must be wrapped in the chosen language, not just the Activity.
     *
     * A `Service` gets its own context from the framework and does not inherit the Application's, so
     * before this each notification the app posts stayed in the phone's language while the screens
     * were Arabic. Each of these overrides is the fix for one such surface.
     */
    @Test
    fun `the Application and every text-showing Service apply the app language`() {
        val wrapped = mapOf(
            "app/src/main/kotlin/com/nourtube/app/MainActivity.kt" to "AppLocale.wrap(newBase)",
            "app/src/main/kotlin/com/nourtube/app/NourTubeApplication.kt" to "AppLocale.wrap(base)",
            "app/src/main/kotlin/com/nourtube/app/iptv/IptvPlaybackService.kt" to "AppLocaleWrapper.wrap(base)",
            "app/src/main/kotlin/com/nourtube/app/popup/PopupPlayerService.kt" to "AppLocaleWrapper.wrap(base)",
            "app/src/main/kotlin/com/nourtube/app/record/ScreenRecordService.kt" to "AppLocaleWrapper.wrap(base)",
            "player/src/main/kotlin/com/nourtube/app/player/PlaybackService.kt" to "AppLocaleWrapper.wrap(base)",
        )
        wrapped.forEach { (path, expected) ->
            val source = File(repoRoot(), path).readText()
            assertTrue("$path must wrap its base context: $expected", expected in source)
            assertTrue("$path must override attachBaseContext", "attachBaseContext" in source)
        }
    }

    /** English stays English: the default resources are not accidentally Arabic. */
    @Test
    fun `English resources stay English`() {
        val english = File(repoRoot(), "app/src/main/res/values/strings.xml").readText()
        val arabicLetters = english.count { it in '؀'..'ۿ' }
        // `settings_language_arabic` is the word العربية, by design, and the THREAD nav style names
        // the Arabic word نور it draws. Nothing else in the English file should be Arabic.
        assertTrue(
            "values/strings.xml contains unexpected Arabic text ($arabicLetters Arabic characters)",
            arabicLetters < 40,
        )
        assertEquals("English", readString(english, "settings_language_english"))
        assertEquals("Home", readString(english, "nav_home"))
        assertEquals("Live TV", readString(english, "nav_live_tv"))
        assertEquals("Search in categories", readString(english, "iptv_search_in_categories"))
    }

    // ---- helpers ------------------------------------------------------------------------------

    private fun readString(xml: String, key: String): String? =
        Regex("""<string name="$key">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)

    /** Strips `//` and `/* */` so a comment quoting old English text never fails the check. */
    private fun stripComments(lines: List<String>): List<String> {
        var inBlock = false
        return lines.map { raw ->
            var line = raw
            if (inBlock) {
                if ("*/" in line) {
                    line = line.substringAfter("*/"); inBlock = false
                } else {
                    return@map ""
                }
            }
            while ("/*" in line) {
                val after = line.substringAfter("/*")
                if ("*/" in after) {
                    line = line.substringBefore("/*") + after.substringAfter("*/")
                } else {
                    line = line.substringBefore("/*"); inBlock = true; break
                }
            }
            val slashes = line.indexOf("//")
            if (slashes >= 0 && line.take(slashes).count { it == '"' } % 2 == 0) {
                line = line.take(slashes)
            }
            line
        }
    }

    private fun repoRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return requireNotNull(dir) { "could not find the repository root from ${File(".").absolutePath}" }
    }
}
