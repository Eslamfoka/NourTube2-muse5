package com.nourtube.app.core.common

/**
 * Provider channel/VOD names arrive stuffed with quality and codec tags
 * ("BEIN+SPORT+2+H265+POWER+8M"). The viewer wants the channel's name, not its broadcast
 * parameters: plus/underscore separators become spaces and pure tech-tag tokens are dropped.
 * Display-only; the raw name is still what we store and what we match portal data on.
 *
 * Conservative by design: a token is dropped only when it is unambiguously a tech tag, and if
 * cleaning would leave nothing the original is returned untouched.
 */

/** Whole-token tags that never belong in a displayed name. */
private val TECH_TAGS = setOf(
    // codecs / containers
    "h264", "h265", "x264", "x265", "hevc", "avc", "vp9", "av1", "mpeg", "mp4", "mkv", "ts",
    "aac", "ac3", "eac3", "mp3", "dts",
    // resolution / quality
    "sd", "hd", "fhd", "uhd", "4k", "8k", "hdr", "hdr10", "sdr", "hq", "lq",
    "cam", "hdcam", "hdrip", "webrip", "web-dl", "webdl", "bluray", "bdrip", "dvdrip",
    // provider noise
    "vip", "multi", "raw", "power", "backup", "bk", "alt", "test", "new", "old",
)

/** Numeric broadcast parameters: 8M, 100MBPS, 50FPS, 1080P, 60HZ. */
private val NUMERIC_TAG = Regex("(?i)\\d+\\s*(m|mbps|fps|hz|p|kbps)")

/** A bare resolution like "1080" or "2160" as its own token. */
private val BARE_RESOLUTION = Regex("(480|576|720|1080|1440|2160|4320)")

/**
 * Returns [raw] cleaned for display: separators normalised to spaces, tech-tag tokens removed,
 * whitespace collapsed. Returns [raw] unchanged when it has no separator noise and no tags, or
 * when cleaning would erase the whole name.
 */
fun cleanProviderName(raw: String): String {
    if (raw.isBlank()) return raw
    val spaced = raw.replace('+', ' ').replace('_', ' ')
    val cleaned = spaced
        .split(' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .filterNot { token ->
            token.lowercase() in TECH_TAGS ||
                NUMERIC_TAG.matches(token) ||
                BARE_RESOLUTION.matches(token)
        }
        .joinToString(" ")
        .trim()
    return cleaned.ifBlank { raw }
}
