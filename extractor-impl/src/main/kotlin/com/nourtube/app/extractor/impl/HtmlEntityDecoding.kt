package com.nourtube.app.extractor.impl

/**
 * Decodes HTML entity references (`&#NNNN;` decimal, `&#xHHHH;`/`&#XHHHH;` hex, and the common
 * named entities `&amp;` `&lt;` `&gt;` `&quot;` `&apos;` `&nbsp;`) into their literal characters.
 *
 * **Why this exists**: [NewPipeContentSource.searchSuggestions] fetches live query suggestions
 * from YouTube's `suggestqueries-clients6.youtube.com/complete/search?client=youtube&...` endpoint
 * (see [org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeSuggestionExtractor],
 * decompiled to confirm this while diagnosing the bug this fixes). That endpoint is Google's
 * legacy "clients6" suggest API -- a holdover from an older XML/toolbar-oriented autocomplete
 * protocol -- and, for non-Latin-script queries, HTML-entity-escapes the suggestion text *inside*
 * its JSON response body (e.g. the JSON string value literally contains the eight characters
 * `&#1575;` rather than the one-character Arabic letter U+0627 `ا`). NewPipeExtractor's
 * `YoutubeSuggestionExtractor` parses that JSON with nanojson and returns each suggestion's raw
 * string value as-is -- nanojson only undoes *JSON* escaping, not *HTML* escaping, so the entity
 * references pass straight through to this app as literal text, rendering as
 * `&#1575;&#1604;&#1607;...` in the UI instead of Arabic. Neither NewPipeExtractor nor this app's
 * extractor-impl layer decoded them anywhere downstream, hence the bug.
 *
 * **Why not [android.text.Html.fromHtml]**: that's an Android-framework API -- unavailable in a
 * plain JVM unit test (this module's tests run on the JVM, not Robolectric/instrumented), and
 * overkill for unescaping a search string (it parses full HTML, builds a `Spanned`, etc.). This is
 * a small, pure, directly-unit-testable function instead.
 *
 * **Which other fields were checked and found *not* affected** (so intentionally left undecoded):
 * video titles, channel/uploader names, comment author/text, and video descriptions are all read
 * from a structurally different source -- YouTube's internal "innertube" JSON API (`/youtubei/v1/
 * ...`), via [org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamInfoItemExtractor.getName]
 * (decompiled to confirm) which resolves `videoInfo.title` through
 * `YoutubeParsingHelper.getTextFromObject` -- the standard "runs"/"simpleText" JSON text-run
 * reader every other NewPipeExtractor YouTube field (channel names, comment text/author,
 * descriptions) also goes through. That API returns plain Unicode text with no HTML-entity
 * escaping (a title like "Fish & Chips" appears as literal `Fish & Chips` in the JSON, never
 * `Fish &amp; Chips`), unlike the separate legacy suggest endpoint above. Running this decoder
 * over that text would be a no-op today but risks silently corrupting a legitimate title that
 * happens to contain a literal entity-shaped substring (e.g. a channel literally named
 * `AT&amp;T Fan Channel`) for zero benefit, so it's applied only where the investigation found a
 * real bug: [NewPipeContentSource.searchSuggestions].
 *
 * Also used (v1.15.5) by the app module's `decodeMetaText` for Open Graph titles of pasted links:
 * Facebook writes every Arabic letter of `og:title` as `&#x642;`, which showed as raw text.
 *
 * A single non-overlapping regex pass over the *original* string (rather than iterative/sequential
 * replacement) is used deliberately: it decodes each entity reference exactly once, so a
 * double-escaped input like `&amp;#39;` decodes to the literal text `&#39;` (one level of
 * unescaping) instead of continuing on to decode that produced text into `'` -- avoiding both
 * infinite-loop risk and over-decoding.
 *
 * Malformed or unrecognized references (no trailing `;`, an unknown named entity, a numeric
 * reference that isn't a valid Unicode code point) are left exactly as-is in the output -- this
 * function only ever removes entity references it's confident it decoded correctly.
 */
private val NAMED_HTML_ENTITIES: Map<String, String> = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to "\u00A0",
)

private val HTML_ENTITY_REGEX = Regex("&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);")

fun decodeHtmlEntities(input: String): String {
    // Cheap short-circuit: nothing to do for the overwhelming majority of strings (no '&' at all).
    if (!input.contains('&')) return input
    return HTML_ENTITY_REGEX.replace(input) { match ->
        val body = match.groupValues[1]
        when {
            body.startsWith("#x") || body.startsWith("#X") -> decodeCodePointOrPassThrough(
                body.substring(2),
                radix = 16,
                original = match.value,
            )
            body.startsWith("#") -> decodeCodePointOrPassThrough(
                body.substring(1),
                radix = 10,
                original = match.value,
            )
            else -> NAMED_HTML_ENTITIES[body] ?: match.value
        }
    }
}

private fun decodeCodePointOrPassThrough(digits: String, radix: Int, original: String): String = try {
    val codePoint = digits.toInt(radix)
    String(Character.toChars(codePoint))
} catch (e: NumberFormatException) {
    original
} catch (e: IllegalArgumentException) {
    // Character.toChars throws IllegalArgumentException for a code point outside the valid
    // Unicode range (e.g. negative, or beyond U+10FFFF) -- pass the reference through unchanged
    // rather than crash on a malformed/adversarial suggestion string.
    original
}
