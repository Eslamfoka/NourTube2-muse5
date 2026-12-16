package com.nourtube.app.core.common

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * What actually went wrong on the network, as opposed to what the user was previously told.
 *
 * ## Why this exists
 *
 * On 2026-08-21 the owner reported that with a device-level VPN running, YouTube videos would not
 * play, while the app itself — and YouTube inside the app's own browser tab — worked fine. The
 * failure was measured on the device, through the tunnel:
 *
 * ```
 * exit address : 178.105.208.231  (Hetzner Online GmbH, Germany — a datacenter range)
 * POST https://www.youtube.com/youtubei/v1/player   ->  HTTP 200
 *   "status": "LOGIN_REQUIRED"
 *   "reason": "Sign in to confirm that you're not a bot"
 * ```
 *
 * Not a 403, not a 429, not DNS, not TLS, not a blocked port — every one of those was probed and
 * came back clean. YouTube served a perfectly successful HTTP response whose *body* refused the
 * exit address. NewPipeExtractor turns that into `SignInConfirmNotBotException`, which is a
 * `ParsingException` and therefore an `ExtractionException` — but **not** a
 * `ContentNotAvailableException`. So the app's error text fell through to the generic extraction
 * branch and said:
 *
 * > "YouTube didn't answer with the details this time. Tap to try again."
 *
 * Tapping again could never work: the verdict is about the IP address, and it will be identical
 * for as long as that VPN server is in use. The owner was handed advice that was guaranteed to
 * waste their time, for a video that was not broken.
 *
 * ## What this type fixes
 *
 * One sentence for four different causes is the bug. A rejected exit address, a VPN whose DNS
 * cannot resolve, a tunnel too slow to finish a request, and a genuinely removed video each want a
 * *different* response from the person reading them, so each gets its own kind here and its own
 * wording in [networkFailureMessage].
 *
 * Kept in `:core-common` — plain Kotlin, no Android and no NewPipeExtractor/Media3 types — because
 * three separate layers need the same vocabulary: the YouTube extractor, the Media3 playback
 * listener, and the IPTV portal client. Each maps *its own* library's exceptions onto these kinds;
 * only the wording lives in one place.
 */
enum class NetworkFailureKind {
    /**
     * The service refused this exit address as automated traffic — YouTube's "Sign in to confirm
     * you're not a bot", or an IPTV portal's datacenter block. Commercial and free VPNs exit
     * through hosting providers, which is exactly the reputation signal these checks look for.
     *
     * **Not retryable.** The answer is a property of the address, not of the moment.
     */
    VPN_IP_REJECTED,

    /** Too many requests from this address — HTTP 429, or a captcha challenge. Clears with time. */
    RATE_LIMITED,

    /** The hostname would not resolve. Under a VPN this is usually the tunnel's own DNS servers. */
    DNS_UNRESOLVED,

    /** The request was accepted but never finished in time — a slow or congested tunnel. */
    TIMED_OUT,

    /** The TLS handshake failed. Under a VPN, an interception proxy is the usual cause. */
    TLS_FAILED,

    /** The connection could not be established at all — refused, unreachable, no route. */
    NO_ROUTE,

    /**
     * An already-resolved media URL was refused (403). YouTube signs `googlevideo` URLs against the
     * exit address that requested them — `ip=` is inside the `sparams` list, verified by
     * measurement — so a stream resolved on one network cannot be fetched from another. Changing
     * VPN state mid-session produces exactly this. Unlike [VPN_IP_REJECTED] it *is* fixable by
     * re-resolving, which is why it is a separate kind.
     */
    STREAM_URL_REJECTED,

    /** The service genuinely will not serve this item: private, deleted, age- or region-blocked. */
    CONTENT_UNAVAILABLE,

    /** The response arrived but could not be understood — the service changed shape on us. */
    EXTRACTION_FAILED,

    /**
     * A network failure that is real but unnamed — an `IOException` none of the specific cases
     * above matched (a reset, a broken pipe, a truncated body).
     *
     * Kept apart from [UNKNOWN] because the two want different words: this one can honestly tell
     * the user to check their connection, while [UNKNOWN] must not, since it may not be a network
     * problem at all.
     */
    CONNECTION_LOST,

    /** Something went wrong that none of the above describes. Never guess in the message. */
    UNKNOWN,
}

/**
 * How deep to walk a cause chain. A guard, not a style choice: this runs on a user's device inside
 * a failure path, and a two-throwable cycle (`a.cause == b`, `b.cause == a`) would otherwise spin
 * forever. Mirrors the same bound `StreamInfoCache`'s logging uses.
 */
private const val MAX_CAUSE_DEPTH = 8

/**
 * The kind of transport failure buried anywhere in [error]'s cause chain, or `null` when nothing in
 * the chain is a transport failure at all (so a caller can go on to try its own library's types).
 *
 * **The chain walk is the point.** OkHttp, NewPipeExtractor and Media3 all wrap: a
 * `SocketTimeoutException` typically arrives two or three levels down inside an
 * `ExtractionException` or a `PlaybackException`. A classifier that inspected only the outermost
 * throwable would report every one of those as an unremarkable IO error — which is precisely the
 * flattening this file exists to undo.
 *
 * Ordering within a level matters: [SocketTimeoutException] is checked before its supertype
 * `java.net.SocketException`-family entries, and [UnknownHostException] before the generic
 * [IOException] catch-all, so the most specific answer wins.
 */
fun classifyTransportFailure(error: Throwable): NetworkFailureKind? {
    var sawIoFailure = false
    var current: Throwable? = error
    var depth = 0
    val seen = HashSet<Throwable>()
    while (current != null && depth < MAX_CAUSE_DEPTH && seen.add(current)) {
        when (current) {
            is UnknownHostException -> return NetworkFailureKind.DNS_UNRESOLVED
            is SocketTimeoutException -> return NetworkFailureKind.TIMED_OUT
            is SSLException -> return NetworkFailureKind.TLS_FAILED
            is ConnectException, is NoRouteToHostException, is PortUnreachableException ->
                return NetworkFailureKind.NO_ROUTE
            is IOException -> sawIoFailure = true
        }
        current = current.cause
        depth++
    }
    // An IOException we could not name is still a genuine network failure. Reporting it as
    // CONNECTION_LOST rather than UNKNOWN is what lets the message say "check your connection"
    // truthfully — UNKNOWN may not be a network problem at all, and must not claim to be.
    return if (sawIoFailure) NetworkFailureKind.CONNECTION_LOST else null
}

/**
 * The kind implied by an HTTP status code, or `null` for a status that isn't a failure.
 *
 * `403` maps to [NetworkFailureKind.STREAM_URL_REJECTED] because that is what it means in this app:
 * the only place the code is seen is on an already-signed media URL whose signature no longer
 * matches the requesting address.
 */
fun classifyHttpStatus(code: Int): NetworkFailureKind? = when {
    code in 200..299 -> null
    code == 403 -> NetworkFailureKind.STREAM_URL_REJECTED
    code == 429 -> NetworkFailureKind.RATE_LIMITED
    code == 404 || code == 410 -> NetworkFailureKind.CONTENT_UNAVAILABLE
    code in 500..599 -> NetworkFailureKind.UNKNOWN
    else -> NetworkFailureKind.UNKNOWN
}

/**
 * A sentence the person reading it can act on.
 *
 * [vpnActive] is read from `ConnectivityManager` at the moment of failure and it changes the advice
 * for every network-shaped kind, because the useful next step genuinely differs: with a tunnel up,
 * "try another server or turn it off" is a real remedy; without one, naming a VPN would send the
 * owner hunting for a setting that isn't on. It deliberately does **not** change the wording for
 * [NetworkFailureKind.CONTENT_UNAVAILABLE] — a private video is private either way.
 *
 * [service] is interpolated so the IPTV portal client reuses all of this without rewording, and so
 * the text never says "YouTube" about something that isn't.
 */
fun networkFailureMessage(
    kind: NetworkFailureKind,
    vpnActive: Boolean,
    service: String = "YouTube",
): String = when (kind) {
    NetworkFailureKind.VPN_IP_REJECTED ->
        if (vpnActive) {
            "This VPN server is being rejected by $service. Try another VPN server/location, " +
                "or turn off VPN."
        } else {
            "$service is treating this connection as automated traffic and is asking for a " +
                "sign-in. This usually clears by itself — try again later, or switch network."
        }

    NetworkFailureKind.RATE_LIMITED ->
        if (vpnActive) {
            "$service is rate-limiting this VPN server — its address is shared with many other " +
                "people. Try another VPN server/location, or turn off VPN."
        } else {
            "$service is rate-limiting this connection. Wait a moment and try again."
        }

    NetworkFailureKind.DNS_UNRESOLVED ->
        if (vpnActive) {
            "The VPN's DNS can't look up $service's address. Try another VPN server/location, " +
                "or turn off VPN."
        } else {
            "Couldn't look up $service's address — a DNS or connection problem. Check your " +
                "connection and try again."
        }

    NetworkFailureKind.TIMED_OUT ->
        if (vpnActive) {
            "The VPN connection is too slow to reach $service right now. Try another VPN " +
                "server/location, or turn off VPN."
        } else {
            "$service took too long to answer. Check your connection and try again."
        }

    NetworkFailureKind.TLS_FAILED ->
        if (vpnActive) {
            "The secure connection to $service failed through this VPN. Try another VPN " +
                "server/location, or turn off VPN."
        } else {
            "The secure connection to $service failed. Check your connection, date and time, " +
                "then try again."
        }

    NetworkFailureKind.NO_ROUTE ->
        if (vpnActive) {
            "The VPN accepted the connection but nothing reached $service. Try another VPN " +
                "server/location, or turn off VPN."
        } else {
            "Couldn't open a connection to $service. Check your connection and try again."
        }

    NetworkFailureKind.STREAM_URL_REJECTED ->
        if (vpnActive) {
            "This video's link was issued to a different address, so $service refused it — the " +
                "network changed after it was loaded. Tap Retry for a fresh link, and keep the " +
                "VPN steady while it plays."
        } else {
            "This video's link has expired. Tap Retry to get a fresh one."
        }

    // Deliberately identical on both branches: whether a tunnel is up has no bearing on a video
    // its owner made private.
    NetworkFailureKind.CONTENT_UNAVAILABLE ->
        "$service won't share this one — it may be private, removed, or blocked in your region."

    NetworkFailureKind.EXTRACTION_FAILED ->
        if (vpnActive) {
            "$service answered with something this app couldn't read. If it keeps happening, " +
                "try turning the VPN off."
        } else {
            "$service didn't answer with the details this time. Tap to try again."
        }

    NetworkFailureKind.CONNECTION_LOST ->
        if (vpnActive) {
            "The connection to $service dropped through the VPN. Try another VPN server/location, " +
                "or turn off VPN."
        } else {
            "Couldn't reach $service. Check your connection and try again."
        }

    NetworkFailureKind.UNKNOWN ->
        if (vpnActive) {
            "Something went wrong loading this while the VPN was on. If it keeps happening, try " +
                "turning the VPN off."
        } else {
            "Something went wrong loading this. Tap to try again."
        }
}

/**
 * The bold line above [networkFailureMessage] on the player's error screen.
 *
 * `PlayerScreen` used to print a fixed *"This video can't be played"* over every failure alike. For
 * a rejected VPN exit that heading is simply untrue — the video is fine, the address isn't — and it
 * is the first thing the owner reads. Only [NetworkFailureKind.CONTENT_UNAVAILABLE] is genuinely
 * about the video, so only it keeps the original wording.
 */
fun networkFailureHeadline(kind: NetworkFailureKind): String = when (kind) {
    NetworkFailureKind.VPN_IP_REJECTED -> "Blocked because of your VPN"
    NetworkFailureKind.RATE_LIMITED -> "Too many requests from this connection"
    NetworkFailureKind.DNS_UNRESOLVED -> "Couldn't look up the address"
    NetworkFailureKind.TIMED_OUT -> "The connection timed out"
    NetworkFailureKind.TLS_FAILED -> "The secure connection failed"
    NetworkFailureKind.NO_ROUTE -> "Couldn't reach the server"
    NetworkFailureKind.STREAM_URL_REJECTED -> "This link is no longer valid"
    NetworkFailureKind.CONTENT_UNAVAILABLE -> "This video can't be played"
    NetworkFailureKind.EXTRACTION_FAILED -> "Couldn't read the answer"
    NetworkFailureKind.CONNECTION_LOST -> "The connection dropped"
    NetworkFailureKind.UNKNOWN -> "Something went wrong"
}
