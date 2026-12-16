package com.nourtube.app.feature.browse

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * One subscription parsed out of an import file, before
 * [com.nourtube.app.library.api.SubscribedChannel]'s `avatarUrl`/`subscribedAtMillis` are filled in
 * by the caller -- neither export format below carries an avatar image or the original
 * subscription date, so [SubscriptionsViewModel.importFromTakeout] fills those in itself (blank
 * avatar, import-time timestamp).
 */
data class ParsedSubscription(val channelId: String, val name: String)

/**
 * Parses a Google Takeout `subscriptions.csv` export -- the only way real YouTube subscriptions can
 * get into this app, since NewPipeExtractor can't do authenticated account access (see
 * [com.nourtube.app.library.api.SubscriptionsRepository]'s class docs) -- into [ParsedSubscription]s.
 *
 * Takeout's CSV has a header row `Channel Id,Channel Url,Channel Title` (matched case-insensitively
 * here, so header casing/column-order differences across export vintages don't break parsing)
 * followed by one data row per subscribed channel. Fields follow basic RFC4180 CSV rules: `"` quotes
 * a field so it may contain commas, and `""` inside a quoted field is a literal `"`.
 *
 * Each row's `channelId` is built from the "Channel Id" column as the canonical
 * `https://www.youtube.com/channel/<UC...>` URL every other `channelId` in this app uses -- falling
 * back to the "Channel Url" column only when it's already in that canonical shape (some export
 * vintages omit "Channel Id"). Rows missing both an id and a title are skipped rather than failing
 * the whole import; a leading UTF-8 BOM and both CRLF and LF line endings are tolerated.
 *
 * Also accepts NewPipe's `subscriptions.json` export (`{"subscriptions": [{"url": ..., "name": ...},
 * ...]}`), detected by a leading `{` once the BOM/whitespace is stripped -- a low-cost bonus for
 * users migrating from that app, since its schema is already a plain `url`/`name` pair per channel.
 *
 * A completely empty file, a header-only CSV, or a file that's neither valid CSV nor that JSON shape
 * all yield an empty list; the caller reports "no subscriptions found" for an empty result rather
 * than this parser distinguishing "empty" from "invalid" -- there's no actionable difference for the
 * user either way.
 */
object TakeoutSubscriptionsParser {

    private const val CHANNEL_URL_PREFIX = "https://www.youtube.com/channel/"
    private val lenientJson = Json { ignoreUnknownKeys = true }

    fun parse(content: String): List<ParsedSubscription> {
        val withoutBom = content.removePrefix("﻿")
        val trimmed = withoutBom.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("{")) parseNewPipeJson(trimmed) else parseCsv(withoutBom)
    }

    private fun parseCsv(content: String): List<ParsedSubscription> {
        val lines = content.split("\r\n", "\n").filter { it.isNotBlank() }
        if (lines.size < 2) return emptyList() // header-only, or no rows at all

        val header = splitCsvLine(lines.first()).map { it.trim().lowercase() }
        val idIndex = header.indexOf("channel id")
        val urlIndex = header.indexOf("channel url")
        val titleIndex = header.indexOf("channel title")
        // Not an English Takeout header? Google translates the header row into the ACCOUNT's
        // locale (real-world find: an Arabic export begins "معرّف القناة,عنوان Url للقناة,عنوان
        // القناة"), so fall back to recognizing columns by their DATA shapes, which are universal.
        if (idIndex == -1 && urlIndex == -1) return parseCsvByContent(lines)

        return lines.drop(1).mapNotNull { line ->
            val fields = splitCsvLine(line)
            val id = fields.getOrNull(idIndex)?.trim()
            val url = fields.getOrNull(urlIndex)?.trim()
            val title = fields.getOrNull(titleIndex)?.trim()

            val channelId = when {
                !id.isNullOrBlank() -> CHANNEL_URL_PREFIX + id
                !url.isNullOrBlank() && url.startsWith(CHANNEL_URL_PREFIX) -> url
                else -> null
            }
            if (channelId == null || title.isNullOrBlank()) null else ParsedSubscription(channelId, title)
        }
    }

    /** A real YouTube channel id: "UC" + exactly 22 id-safe characters. */
    private val strictChannelIdRegex = Regex("^UC[A-Za-z0-9_-]{22}$")

    /**
     * Locale-independent CSV parsing for non-English Takeout headers: per row, find the field
     * shaped like a real channel id (strict `UC` + 22 chars), or extract one from a
     * `youtube.com/channel/...` URL field (any scheme — some exports use `http://`), and take the
     * LAST remaining non-blank, non-URL field as the title (Takeout puts the title last). The
     * translated header row matches neither shape, so it skips itself naturally.
     */
    private fun parseCsvByContent(lines: List<String>): List<ParsedSubscription> =
        lines.mapNotNull { line ->
            val fields = splitCsvLine(line).map { it.trim() }
            val id = fields.firstOrNull { strictChannelIdRegex.matches(it) }
            val urlId = fields.firstOrNull { it.contains("youtube.com/channel/") }
                ?.substringAfter("youtube.com/channel/")
                ?.substringBefore('/')
                ?.substringBefore('?')
                ?.takeIf { strictChannelIdRegex.matches(it) }
            val resolvedId = id ?: urlId ?: return@mapNotNull null
            val title = fields.lastOrNull { it.isNotBlank() && it != id && !it.contains("youtube.com/") }
            if (title.isNullOrBlank()) null else ParsedSubscription(CHANNEL_URL_PREFIX + resolvedId, title)
        }

    /**
     * Splits a single CSV line on basic RFC4180 rules: `"` toggles quoting (so a quoted field may
     * contain commas), and `""` inside a quoted field is an escaped literal `"`. Never throws --
     * an unterminated quote just runs to end-of-line, which [parseCsv]'s null/blank checks above
     * then naturally skip as a malformed row.
     */
    private fun splitCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        fields.add(current.toString())
                        current.clear()
                    }
                    else -> current.append(c)
                }
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }

    @Serializable
    private data class NewPipeExport(val subscriptions: List<NewPipeSubscription> = emptyList())

    @Serializable
    private data class NewPipeSubscription(val url: String? = null, val name: String? = null)

    private fun parseNewPipeJson(content: String): List<ParsedSubscription> {
        val export = try {
            lenientJson.decodeFromString<NewPipeExport>(content)
        } catch (e: SerializationException) {
            return emptyList()
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        return export.subscriptions.mapNotNull { sub ->
            val url = sub.url?.trim()
            val name = sub.name?.trim()
            if (url.isNullOrBlank() || name.isNullOrBlank()) null else ParsedSubscription(url, name)
        }
    }
}
