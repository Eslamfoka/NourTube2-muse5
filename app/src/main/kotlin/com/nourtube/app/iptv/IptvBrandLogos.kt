package com.nourtube.app.iptv

/**
 * Real logos for TV-brand groups (owner request, build 1032 feedback): "OSN", "MBC", "ROTANA",
 * "ART", "AL MAJD", "BEIN MOVIES" and friends show the brand's own logo instead of a generic icon.
 *
 * The logos are fetched at runtime (cached by Coil) from the public feed repo
 * Eslamfoka/NourTube2-apk/logos, a copy of publicly published brand logos (Wikimedia Commons and the
 * open tv-logo/tv-logos collection). If a logo cannot be fetched the tile falls back to its normal
 * icon, so a missing network never leaves a blank tile. Matching is whole-word on the group name, so
 * "ARTE" or "SMART" never match "ART". Pure and unit-tested.
 */
private const val LOGO_BASE = "https://raw.githubusercontent.com/Eslamfoka/NourTube2-apk/main/logos/"

private val LOGO_WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

fun brandLogoUrl(name: String): String? {
    val words = name.lowercase().split(LOGO_WORD_SPLIT).filter { it.isNotBlank() }.toSet()
    fun has(vararg w: String) = w.any { it in words }
    val file = when {
        has("bein") && has("movies", "movie") -> "bein-movies"
        has("bein") && has("4k") -> "bein-4k"
        has("bein") -> "bein"
        has("osn") -> "osn"
        has("mbc") -> "mbc"
        has("rotana", "\u0631\u0648\u062A\u0627\u0646\u0627") -> "rotana"
        has("majd", "almajd", "\u0627\u0644\u0645\u062C\u062F") -> "almajd"
        has("art") -> "art"
        // NoVa (Wikimedia Commons logo) plus a small badge derived from the rest of the name.
        has("nova") -> when {
            has("educational", "education", "edu") || name.contains("\u062A\u0639\u0644\u064A\u0645") -> "nova-edu"
            has("music", "musik") || name.contains("\u0645\u0648\u0633\u064A\u0642") -> "nova-music"
            has("vip") -> "nova-vip"
            has("stars", "star") -> "nova-stars"
            has("sport", "sports") -> "nova-sports"
            has("movies", "movie", "cinema", "films", "film") -> "nova-movies"
            has("kids", "kid", "junior") -> "nova-kids"
            has("news") -> "nova-news"
            else -> "nova-plain"
        }
        // Shahid (public-domain logo from Wikimedia Commons).
        has("shahid", "\u0634\u0627\u0647\u062F") -> "shahid"
        has("watchit", "\u0648\u0627\u062A\u0634") || (has("watch") && has("channels", "channel")) -> "watchit"
        (has("gobox") || (has("go") && has("box"))) -> "wm-gobox"
        has("stc") -> "stc"
        has("discovery") -> "discovery"
        has("fifa") -> "fifa-2026"
        has("islamic", "islam", "\u0627\u0633\u0644\u0627\u0645\u064A", "\u0625\u0633\u0644\u0627\u0645\u064A") -> "islamic"
        has("christian", "christians", "\u0645\u0633\u064A\u062D\u064A") -> "christian"
        has("news", "\u0627\u062E\u0628\u0627\u0631", "\u0623\u062E\u0628\u0627\u0631") -> "news"
        has("status") -> "status"
        // Drawn wordmark tiles for provider bouquets that have no public logo.
        has("mix") && has("live") && has("club") -> "wm-mix"
        has("play") && has("channels", "channel") -> "wm-play"
        has("max") && has("channels", "channel") -> "wm-max"
        has("majestic") && has("channels", "channel") -> "wm-majestic"
        has("world") && has("sport", "sports") -> "world-sports"
        // Thmanyah (the Saudi league broadcaster): Saudi flag with an 8.
        has("thmanayh", "thmanyah", "thamanyah", "thmanya") || name.contains("\u0627\u0644\u062B\u0645\u0627\u0646\u064A\u0629") -> "thmanayh"
        has("netflix") || name.contains("\u0646\u062A\u0641\u0644\u064A\u0643\u0633") -> "netflix"
        has("marvel") && has("dc") -> "marvel-dc"
        has("marvel") -> "marvel"
        has("dc") -> "dc"
        (has("tom") && has("jerry")) || (name.contains("\u062A\u0648\u0645") && name.contains("\u062C\u064A\u0631\u064A")) -> "tom-jerry"
        has("wwe") -> "wwe"
        has("ramadan") || name.contains("\u0631\u0645\u0636\u0627\u0646") -> "ramadan"
        has("theatre", "theater", "masrah", "masrahiyat") || name.contains("\u0645\u0633\u0631\u062D") -> "theatre"
        has("sport", "sports") && has("mix") && has("it") && has("de") -> "sport-mix-it-de"
        // Kids groups (also Arabic ones) get the kid-friendly picture: Arab flags, balloons, a smiley.
        has("kids", "kid", "children", "\u0627\u0637\u0641\u0627\u0644", "\u0623\u0637\u0641\u0627\u0644") && words.any { it.startsWith("arab") || it.startsWith("\u0639\u0631\u0628") } -> "arabic-kids"
        // Any "Arabic" group without a better brand logo: Palestine + Jerusalem ringed by Arab flags.
        words.any { it.startsWith("arab") || it.startsWith("\u0639\u0631\u0628") } -> "arabic-palestine"
        // Any other sports group: a ball on a pitch instead of the drawn red ball icon.
        has("sport", "sports", "\u0631\u064A\u0627\u0636\u0629", "\u0631\u064A\u0627\u0636\u064A") -> "sports-ball"
        else -> null
    } ?: return null
    return "$LOGO_BASE$file.png"
}
