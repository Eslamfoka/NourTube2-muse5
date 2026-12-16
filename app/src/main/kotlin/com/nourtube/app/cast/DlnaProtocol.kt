package com.nourtube.app.cast

/**
 * The DLNA/UPnP wire format — discovery parsing, SOAP building, response reading — as pure
 * functions.
 *
 * ## Why DLNA rather than Google Cast
 *
 * The Cast SDK is a Google Play Services library, and **the owner's Huawei has no Play Services**.
 * That is the same trap already recorded for ML Kit during the QR work: the obvious choice would
 * have worked on every phone except the one that matters. DLNA is plain network protocol — SSDP over
 * UDP multicast to find renderers, then SOAP over HTTP to drive them — so it needs nothing from
 * Google, and most smart TVs (Samsung, LG, Sony, Philips, Hisense) speak it out of the box.
 *
 * No library: jUPnP/Cling are heavy and effectively unmaintained, and the shapes below are small and
 * fixed. Same call as the hand-rolled fountain codes in `qrtransfer`.
 *
 * Everything here is string work, so the awkward part — vendor-specific XML and the exact envelope
 * renderers expect — is unit-tested without a socket. See `DlnaProtocolTest`.
 */

/** A discovered renderer: what to show the user, and where to send commands. */
data class CastDevice(
    val friendlyName: String,
    /** Absolute URL of the AVTransport service's `controlURL`. */
    val controlUrl: String,
)

/** Where a cast is up to, as the renderer reports it. [durationMs] is null for a live stream. */
data class CastPosition(val positionMs: Long, val durationMs: Long?)

/** The AVTransport service every command below is addressed to. */
const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"

// --- SSDP ----------------------------------------------------------------------------------------

/** The `LOCATION` header of an SSDP response (header names are case-insensitive on the wire). */
fun parseSsdpLocation(response: String): String? =
    response.lineSequence()
        .firstOrNull { it.trim().startsWith("LOCATION:", ignoreCase = true) }
        ?.substringAfter(':', "")
        ?.trim()
        ?.takeIf { it.startsWith("http") }
        ?: response.lineSequence()
            .firstOrNull { it.trim().startsWith("LOCATION:", ignoreCase = true) }
            ?.trim()?.removePrefix("LOCATION:")?.removePrefix("location:")?.trim()
            ?.takeIf { it.startsWith("http") }

/**
 * Whether this SSDP response came from something that can actually play video.
 *
 * Routers, printers and NAS boxes answer the same multicast; offering them as cast targets would
 * give the user a list of devices that silently do nothing.
 */
fun isMediaRendererResponse(response: String): Boolean =
    response.contains("MediaRenderer", ignoreCase = true)

// --- device description ---------------------------------------------------------------------------

/**
 * Reads the renderer's description XML into a [CastDevice], or null when it cannot play video.
 *
 * Two details that matter in practice:
 *  - the **AVTransport** service is selected by type, never by position: `RenderingControl` (volume)
 *    is commonly listed first, and sending `Play` to it does nothing at all;
 *  - `controlURL` is usually **relative**, so it is resolved against [descriptionUrl].
 */
fun parseDeviceDescription(xml: String, descriptionUrl: String): CastDevice? {
    if (!xml.contains("<device", ignoreCase = true)) return null
    val name = tagValue(xml, "friendlyName")?.trim().orEmpty().ifBlank { "TV" }
    val controlUrl = avTransportControlUrl(xml) ?: return null
    return CastDevice(friendlyName = name, controlUrl = absoluteUrl(controlUrl, descriptionUrl) ?: return null)
}

/**
 * The `controlURL` of the `<service>` whose **`serviceType`** is AVTransport.
 *
 * Matched on the `serviceType` tag specifically, not on the service block as a whole: vendors
 * routinely name the path `/upnp/control/AVTransport1`, so a looser check would accept a device
 * that merely *routes* like a transport while offering none — and every command would then be sent
 * into the void.
 */
private fun avTransportControlUrl(xml: String): String? =
    Regex("""<service\b.*?</service>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        .findAll(xml)
        .map { it.value }
        .firstOrNull { tagValue(it, "serviceType")?.contains("AVTransport", ignoreCase = true) == true }
        ?.let { tagValue(it, "controlURL")?.trim() }
        ?.takeIf { it.isNotBlank() }

/** Resolves [url] against [baseUrl] when it is relative; absolute URLs pass through. */
private fun absoluteUrl(url: String, baseUrl: String): String? {
    if (url.startsWith("http://", true) || url.startsWith("https://", true)) return url
    return runCatching { java.net.URL(java.net.URL(baseUrl), url).toString() }.getOrNull()
}

/** The text of the first `<tag>…</tag>`, namespace prefix tolerated, entities decoded. */
private fun tagValue(xml: String, tag: String): String? =
    Regex("""<(?:\w+:)?${Regex.escape(tag)}\b[^>]*>(.*?)</(?:\w+:)?${Regex.escape(tag)}>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        .find(xml)?.groupValues?.get(1)?.let(::xmlUnescape)

// --- time ------------------------------------------------------------------------------------------

/**
 * `H:MM:SS[.mmm]` to milliseconds, or null.
 *
 * Null matters: renderers report `NOT_IMPLEMENTED` for a live stream's duration, and turning that
 * into `0` would make a live channel look like a zero-length video — and, worse, look "finished"
 * to the queue rule.
 */
fun parseUpnpTime(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size != 3) return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = parts[2].substringBefore('.').toLongOrNull() ?: return null
    val millis = parts[2].substringAfter('.', "").take(3).padEnd(3, '0').toLongOrNull() ?: 0L
    return ((hours * 3600 + minutes * 60 + seconds) * 1000) + millis
}

/** Milliseconds to the `H:MM:SS.mmm` a renderer expects for `Seek`. Never negative. */
fun formatUpnpTime(millis: Long): String {
    val safe = millis.coerceAtLeast(0L)
    val totalSeconds = safe / 1000
    return "%d:%02d:%02d.%03d".format(totalSeconds / 3600, (totalSeconds % 3600) / 60, totalSeconds % 60, safe % 1000)
}

// --- SOAP -------------------------------------------------------------------------------------------

/** The `SOAPACTION` header value for [action], quoted as the spec requires. */
fun soapActionHeader(action: String): String = "\"$AV_TRANSPORT#$action\""

/** A complete SOAP envelope for [action] with [arguments], in order. Values are XML-escaped. */
fun soapEnvelope(action: String, arguments: List<Pair<String, String>>): String {
    val body = arguments.joinToString("") { (name, value) -> "<$name>${xmlEscape(value)}</$name>" }
    return """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body><u:$action xmlns:u="$AV_TRANSPORT">$body</u:$action></s:Body></s:Envelope>"""
}

/**
 * The DIDL-Lite metadata sent alongside the URI.
 *
 * Renderers use it for the on-screen title, and several refuse to start without it at all. When
 * [subtitleUrl] is present it is advertised twice on purpose: the standard `res` entry with a
 * subtitle profile, and `sec:CaptionInfoEx`, which is what Samsung and LG actually read. Vendor
 * support is patchy, so sending both is the difference between subtitles appearing and not.
 */
fun didlLiteMetadata(title: String, url: String, mimeType: String, subtitleUrl: String?): String {
    val protocolInfo = "http-get:*:$mimeType:DLNA.ORG_OP=01;DLNA.ORG_FLAGS=01700000000000000000000000000000"
    val caption = subtitleUrl?.let {
        """<sec:CaptionInfoEx sec:type="srt">${xmlEscape(it)}</sec:CaptionInfoEx>""" +
            """<res protocolInfo="http-get:*:text/srt:*">${xmlEscape(it)}</res>"""
    }.orEmpty()
    return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """ +
        """xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """ +
        """xmlns:sec="http://www.sec.co.kr/"><item id="0" parentID="-1" restricted="1">""" +
        """<dc:title>${xmlEscape(title)}</dc:title>""" +
        """<upnp:class>object.item.videoItem</upnp:class>""" +
        """<res protocolInfo="${xmlEscape(protocolInfo)}">${xmlEscape(url)}</res>""" +
        caption +
        """</item></DIDL-Lite>"""
}

// --- responses ----------------------------------------------------------------------------------------

/** Reads `GetPositionInfo`: elapsed time, and total (null for a live stream). */
fun parsePositionInfo(xml: String): CastPosition? {
    val position = tagValue(xml, "RelTime")?.let(::parseUpnpTime) ?: return null
    return CastPosition(positionMs = position, durationMs = tagValue(xml, "TrackDuration")?.let(::parseUpnpTime))
}

/** Reads `GetTransportInfo`: `PLAYING`, `PAUSED_PLAYBACK`, `STOPPED`, `TRANSITIONING`. */
fun parseTransportState(xml: String): String? = tagValue(xml, "CurrentTransportState")?.trim()?.takeIf { it.isNotBlank() }

// --- queue mirroring ------------------------------------------------------------------------------------

/**
 * Whether the TV finishing a track should start the next queued item.
 *
 * `STOPPED` alone is not enough, and getting this wrong is user-visible: a renderer also reports
 * `STOPPED` **before the first track starts** and **immediately after the user presses stop**.
 * Advancing on either would skip a video the user never watched. So an advance additionally requires
 * that playback had started, and that the position actually reached the end.
 *
 * A live stream ([durationMs] null) can never satisfy the end condition, which is correct: an IPTV
 * channel does not "finish".
 */
fun shouldAdvanceCastQueue(
    transportState: String?,
    positionMs: Long,
    durationMs: Long?,
    hasStarted: Boolean,
): Boolean {
    if (!hasStarted || transportState != "STOPPED") return false
    val total = durationMs ?: return false
    if (total <= 0L) return false
    return positionMs >= total - END_TOLERANCE_MS
}

/** How close to the end counts as "finished" — renderers stop a beat early and report coarsely. */
private const val END_TOLERANCE_MS = 5_000L

// --- MIME ------------------------------------------------------------------------------------------------

/**
 * The MIME type to advertise for [url].
 *
 * Renderers are fussy: the wrong type is one of the commonest causes of a TV refusing a stream that
 * it can in fact decode. Guessed from the path (before the query, since CDN URLs carry long query
 * strings), defaulting to `video/mp4` — extensionless CDN URLs are the normal case for resolved
 * Facebook/TikTok links, and they are progressive MP4.
 */
fun castMimeTypeFor(url: String): String {
    val path = url.substringBefore('?').lowercase()
    return when {
        path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
        path.endsWith(".ts") -> "video/mp2t"
        path.endsWith(".mkv") -> "video/x-matroska"
        path.endsWith(".webm") -> "video/webm"
        path.endsWith(".mov") -> "video/quicktime"
        path.endsWith(".avi") -> "video/x-msvideo"
        else -> "video/mp4"
    }
}

// --- byte ranges (serving a downloaded file to the TV) ------------------------------------------------------

/**
 * Parses a `Range` request header into the byte range to serve, or null for "the whole file".
 *
 * Needed because casting a **downloaded** file means the TV fetches it over HTTP from the phone, and
 * seeking on the TV is a `Range` request. Without range support a seek either fails outright or
 * silently restarts the video. Malformed or non-byte ranges degrade to the whole file rather than
 * throwing — a bad header should not end a cast.
 */
fun parseRangeHeader(header: String?, totalLength: Long): LongRange? {
    val spec = header?.trim()?.takeIf { it.startsWith("bytes=", ignoreCase = true) }?.removePrefix("bytes=")
        ?: return null
    if (totalLength <= 0L) return null
    val start = spec.substringBefore('-').trim().toLongOrNull() ?: return null
    val endText = spec.substringAfter('-', "").trim()
    val end = if (endText.isEmpty()) totalLength - 1 else endText.toLongOrNull() ?: return null
    if (start < 0L || start > totalLength - 1) return null
    return start..end.coerceAtMost(totalLength - 1)
}

// --- XML escaping -------------------------------------------------------------------------------------------

/** Video titles routinely contain `&` and `<`; unescaped they make the envelope unparseable. */
private fun xmlEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

private fun xmlUnescape(value: String): String = value
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&apos;", "'")
    .replace("&amp;", "&")
