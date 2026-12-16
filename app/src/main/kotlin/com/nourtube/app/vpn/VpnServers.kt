package com.nourtube.app.vpn

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One connectable VPN server (an entry of a country's `config_list`). [ovpnConfig] is the full
 * `.ovpn` file contents that a real OpenVPN engine would consume to establish the tunnel (B6).
 */
data class VpnServerConfig(
    val serverName: String,
    val ovpnConfig: String,
    val type: String,
) {
    val isPremium: Boolean get() = type.equals("premium", ignoreCase = true)
}

/** A country grouping one or more [VpnServerConfig] servers. */
data class VpnCountry(
    val country: String,
    val flag: String,
    val servers: List<VpnServerConfig>,
)

/**
 * The outcome of a server-list fetch: the catalog plus, when it's empty, *why*. The UI used to get a
 * bare empty list for "the endpoint is dead", "you're offline" and "this country has no servers"
 * alike, and could only say "couldn't load servers" — [error] lets it say something actionable.
 */
data class VpnServerResult(
    val countries: List<VpnCountry>,
    val error: String? = null,
)

/** How many servers to keep per country — the fastest ones. VPN Gate lists hundreds. */
private const val MAX_SERVERS_PER_COUNTRY = 8

/**
 * Pure parser for **VPN Gate**'s public CSV catalog (`vpngate.net/api/iphone/`).
 *
 * VPN Gate is the University of Tsukuba's academic public-relay experiment: volunteers run the
 * servers and the whole catalog — including a ready-to-use `.ovpn` for every server, base64-encoded
 * in the last column — is served anonymously with no account. That's what makes it a legitimate
 * replacement for the dead third-party endpoint this used to call: the configs are real, so the
 * ics-openvpn engine can actually establish a tunnel with them.
 *
 * Shape: a `*vpn_servers` marker line, a `#`-prefixed header, one CSV row per server, and a closing
 * `*`. Columns used here are HostName (0), Ping (3), Speed (4), CountryLong (5), CountryShort (6)
 * and OpenVPN_ConfigData_Base64 (14).
 *
 * Deliberately defensive: short rows, rows with an unusable config, and countries left with no
 * servers are dropped rather than throwing, so a column change degrades to fewer servers instead of
 * a crash.
 */
fun parseVpnGateCsv(csv: String): List<VpnCountry> {
    val rows = csv.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("*") && !it.startsWith("#") }
        .toList()

    val servers = rows.mapNotNull { line ->
        val cols = line.split(',')
        if (cols.size < 15) return@mapNotNull null
        val hostName = cols[0].trim()
        val countryLong = cols[5].trim().ifBlank { "Unknown" }
        val countryShort = cols[6].trim()
        val config = decodeBase64OrNull(cols[14].trim()) ?: return@mapNotNull null
        // A config without a remote line can't connect — drop it rather than offering a dead server.
        if (!config.contains("remote ")) return@mapNotNull null

        val pingMs = cols[3].trim().toIntOrNull()
        val speedBps = cols[4].trim().toLongOrNull() ?: 0L
        val mbps = speedBps / 1_000_000.0

        VpnGateServer(
            countryLong = countryLong,
            countryShort = countryShort,
            // What the picker shows: the numbers that actually decide which server to tap.
            label = buildString {
                append(hostName.ifBlank { "server" })
                if (mbps >= 0.1) append(" · %.0f Mbps".format(mbps))
                if (pingMs != null && pingMs > 0) append(" · ${pingMs}ms")
            },
            config = config,
            speedBps = speedBps,
        )
    }

    return servers
        .groupBy { it.countryLong }
        .map { (country, list) ->
            VpnCountry(
                country = country,
                flag = flagEmojiFor(list.firstOrNull()?.countryShort.orEmpty()),
                servers = list.sortedByDescending { it.speedBps }
                    .take(MAX_SERVERS_PER_COUNTRY)
                    .map { VpnServerConfig(it.label, it.config, "free") },
            )
        }
        .filter { it.servers.isNotEmpty() }
        .sortedBy { it.country }
}

/**
 * Directives the bundled OpenVPN binary can't parse, which must be removed from a `.ovpn` before it
 * reaches the engine.
 *
 * The native binary shipped in the AAR identifies itself as **`2.5_master`** — a snapshot taken
 * before `ncp-ciphers` was renamed to `data-ciphers`. It doesn't merely ignore the newer spelling;
 * it treats it as a fatal config error and exits:
 *
 * ```
 * Options error: Unrecognized option or missing or extra parameter(s) in android.conf:34:
 *   data-ciphers (2.5_master)
 * Process exited with exit value 1
 * ```
 *
 * Every VPN Gate config contains `data-ciphers`, so every connection died at parse time, before a
 * single packet was sent. Dropping the line costs nothing: those configs also carry
 * `cipher AES-128-CBC` with the identical value (verified across the live catalog), which fully
 * specifies the cipher for this client. Translating to `ncp-ciphers` was the alternative, but that
 * bets on exactly which snapshot the binary is; removing a redundant line doesn't.
 */
private val UNSUPPORTED_OVPN_DIRECTIVES = setOf("data-ciphers", "data-ciphers-fallback")

/**
 * Strips directives the bundled OpenVPN binary would refuse ([UNSUPPORTED_OVPN_DIRECTIVES]) from a
 * `.ovpn` config, leaving everything else — including inline `<ca>`/`<cert>`/`<key>` blocks —
 * untouched.
 *
 * Content inside an inline block is deliberately never inspected: it's base64 certificate data, not
 * directives, and a line there that happened to begin with a matched word must not be removed.
 * Applied to imported configs too, since a config exported from another app can carry the same
 * newer syntax. Pure.
 */
fun sanitizeOvpnConfig(config: String): String {
    var insideInlineBlock = false
    return config.lineSequence().filter { line ->
        val trimmed = line.trim()
        when {
            // <ca>, <cert>, <key>, <tls-auth>… — everything until the matching close is opaque data.
            trimmed.startsWith("</") -> { insideInlineBlock = false; true }
            trimmed.startsWith("<") -> { insideInlineBlock = true; true }
            insideInlineBlock -> true
            else -> trimmed.substringBefore(' ').lowercase() !in UNSUPPORTED_OVPN_DIRECTIVES
        }
    }.joinToString("\n")
}

private data class VpnGateServer(
    val countryLong: String,
    val countryShort: String,
    val label: String,
    val config: String,
    val speedBps: Long,
)

/**
 * Base64-decode a VPN Gate config column to the `.ovpn` text, or null if it isn't valid base64.
 * `java.util.Base64` (not `android.util.Base64`) keeps this pure JVM and unit-testable; it's
 * available from API 26, which is this app's minSdk.
 */
private fun decodeBase64OrNull(encoded: String): String? = runCatching {
    String(java.util.Base64.getMimeDecoder().decode(encoded), Charsets.UTF_8)
}.getOrNull()?.takeIf { it.isNotBlank() }

/**
 * `JP` -> 🇯🇵. Regional-indicator letters sit at U+1F1E6 + (letter - 'A'), so a two-letter ISO code
 * maps straight onto its flag with no lookup table. Blank for anything that isn't two A–Z letters.
 */
internal fun flagEmojiFor(countryCode: String): String {
    val code = countryCode.trim().uppercase()
    if (code.length != 2 || !code.all { it in 'A'..'Z' }) return ""
    return buildString {
        code.forEach { appendCodePoint(0x1F1E6 + (it - 'A')) }
    }
}

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray
private fun JsonElement?.string(): String = (this as? JsonPrimitive)?.contentOrNull ?: ""

/**
 * Pure, dependency-free (no network, no Android) parser for the VPN server API's JSON response, so
 * it's unit-testable in isolation -- the same discipline the rest of this codebase's parsers follow.
 *
 * Accepts the documented shape `{"servers":[{"country","flag","config_list":[{"server_name",
 * "ovpn_config","type"}]}]}`, and tolerates a bare top-level array. It's deliberately defensive:
 * malformed entries, servers with an empty `ovpn_config`, and countries left with no usable servers
 * are dropped rather than throwing, so a small shape change degrades to fewer servers instead of a
 * crash. Returns an empty list on anything it can't parse.
 */
fun parseVpnServers(json: String): List<VpnCountry> {
    val root = runCatching { lenientJson.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
    val serversArray = when (root) {
        is JsonObject -> root["servers"]?.asArrayOrNull()
        is JsonArray -> root
        else -> null
    } ?: return emptyList()

    return serversArray.mapNotNull { element ->
        val country = element.asObjectOrNull() ?: return@mapNotNull null
        val servers = (country["config_list"]?.asArrayOrNull() ?: JsonArray(emptyList())).mapNotNull { entry ->
            val server = entry.asObjectOrNull() ?: return@mapNotNull null
            val ovpn = server["ovpn_config"].string()
            if (ovpn.isBlank()) return@mapNotNull null
            VpnServerConfig(
                serverName = server["server_name"].string().ifBlank { "Server" },
                ovpnConfig = ovpn,
                type = server["type"].string().ifBlank { "free" },
            )
        }
        if (servers.isEmpty()) return@mapNotNull null
        VpnCountry(
            country = country["country"].string().ifBlank { "Unknown" },
            flag = country["flag"].string(),
            servers = servers,
        )
    }
}
