package com.nourtube.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.classifyHttpStatus
import com.nourtube.app.core.common.classifyTransportFailure

/**
 * Maps a Media3 playback failure onto the app-wide [NetworkFailureKind].
 *
 * ## Why this exists
 *
 * Before v1.15.0 the string `onPlayerError` did not appear anywhere in this repository. Every
 * failure that happened *after* a successful extraction — the player fetching the actual video
 * bytes — was therefore completely silent: no message, no log line, nothing for the user to act on
 * and nothing for a later session to debug from. The player simply sat there.
 *
 * That gap matters most under a VPN, because there is a failure mode that lands squarely in it.
 * YouTube signs each `googlevideo` URL against the exit address that requested it (`ip=` sits
 * inside the URL's own `sparams`, verified by measurement). So a video whose stream URL was
 * resolved on one network and played on another gets a clean extraction followed by a **403 on the
 * media fetch** — which is exactly [NetworkFailureKind.STREAM_URL_REJECTED], and exactly what a VPN
 * connecting or dropping mid-session produces.
 *
 * ## The split
 *
 * [classifyPlaybackFailure] is a thin adapter that pulls three plain values out of Media3's
 * exception; [classifyPlaybackFailure] (the four-argument overload below) holds all the actual
 * decisions and is pure, so it is directly unit-testable without an Android runtime. The same split
 * this codebase already uses for `toVideoDetails` and `WatchedRule`, and for the same reason: a
 * `PlaybackException` cannot be constructed in a plain JVM test (its constructor reads
 * `SystemClock.elapsedRealtime()`), and neither can an `InvalidResponseCodeException` (it needs a
 * `DataSpec`, which needs a `Uri`).
 */
fun classifyPlaybackFailure(error: PlaybackException): NetworkFailureKind =
    classifyPlaybackFailure(
        errorCode = error.errorCode,
        cause = error,
        responseCode = findResponseCode(error),
    )

/**
 * The pure core: everything the classification actually decides, from three plain values.
 *
 * Order is deliberate and load-bearing:
 *
 * 1. **[responseCode] first**, when there is one — it is the most specific fact available. Both a
 *    403 and a 404 reach Media3 as `ERROR_CODE_IO_BAD_HTTP_STATUS`, but one is a link that can be
 *    re-resolved and the other is content that is gone.
 * 2. **Then the cause chain**, via [classifyTransportFailure], which walks *down* it — Media3 wraps
 *    aggressively, so a `SocketTimeoutException` typically sits two levels below the top.
 * 3. **Then Media3's own error code**, as the fallback for failures where no useful cause survived
 *    the wrapping.
 */
fun classifyPlaybackFailure(
    errorCode: Int,
    cause: Throwable?,
    responseCode: Int?,
): NetworkFailureKind {
    if (responseCode != null) {
        classifyHttpStatus(responseCode)?.let { return it }
    }
    cause?.let { classifyTransportFailure(it)?.let { kind -> return kind } }
    return when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> NetworkFailureKind.TIMED_OUT
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> NetworkFailureKind.NO_ROUTE
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> NetworkFailureKind.STREAM_URL_REJECTED
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> NetworkFailureKind.CONTENT_UNAVAILABLE
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        -> NetworkFailureKind.EXTRACTION_FAILED
        else -> NetworkFailureKind.UNKNOWN
    }
}

/**
 * The HTTP status buried in a Media3 failure, or `null` if it wasn't an HTTP status failure.
 *
 * Bounded at 8 like every other cause walk in this app: this runs on a user's device inside a
 * failure path, and a cyclic cause chain would otherwise spin forever.
 */
private fun findResponseCode(error: Throwable): Int? =
    generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
        .take(8)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()
        ?.responseCode

/**
 * Whether a playback failure is worth re-resolving the stream for.
 *
 * A [NetworkFailureKind.STREAM_URL_REJECTED] means the *link* is dead, not the video — a fresh
 * extraction produces a URL signed for the address the app is on now, and playback proceeds.
 *
 * [NetworkFailureKind.CONTENT_UNAVAILABLE] *at this stage* means the same thing. This function is
 * only consulted on playback-stage failures — after extraction already succeeded and handed the
 * player a URL — so a 404/410 or file-not-found here is the CDN refusing a stale or rotated
 * `googlevideo` link, not a verdict on the video. (A video that is genuinely private, removed or
 * region-blocked never reaches playback: the extractor throws `ContentNotAvailableException`
 * first, and that failure path does not consult this function.) One force-refreshed re-resolve
 * either produces a working link or fails again, and the second failure is shown as-is.
 *
 * Those are the two cases where the app can genuinely fix itself, so they are worth telling apart
 * from the cases where re-resolving would just repeat the same failure after another wait.
 */
fun isWorthReresolving(kind: NetworkFailureKind): Boolean =
    kind == NetworkFailureKind.STREAM_URL_REJECTED || kind == NetworkFailureKind.CONTENT_UNAVAILABLE
