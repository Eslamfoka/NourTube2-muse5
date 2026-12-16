package com.nourtube.app.extractor.impl

import android.util.Log
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.networkFailureHeadline
import com.nourtube.app.core.common.networkFailureMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How long a fetched [StreamInfo] stays reusable.
 *
 * **Raised from 120s to 10 minutes in v1.11.14**, against the owner's report that opening a video
 * "takes many sec". The dominant cost of an open is running YouTube's obfuscated `nsig` script
 * through Rhino, which Android forces into interpreted mode — unavoidable the first time, and pure
 * waste every time after. Two minutes was short enough that the ordinary loop of backing out of a
 * video and opening it again, or returning to one watched earlier in the session, paid that cost
 * afresh.
 *
 * This adds **no** requests — it strictly removes them, so it cannot contribute to the request-burst
 * throttling documented in v1.11.3. The bound on how long it may safely be is stream-URL expiry:
 * YouTube's `googlevideo` URLs carry an `expire` several hours out, so ten minutes stays far inside
 * the window where a cached entry is still playable.
 */
private const val CACHE_TTL_MS = 600_000L

/**
 * How many videos' info to keep.
 *
 * 12 → 24 alongside the TTL rise: a longer window is only useful if entries survive it, and 12 was
 * small enough that a scroll through a feed could evict a video the user was about to reopen. Still
 * a de-duplicating cache, not an archive — a `StreamInfo` is a modest object and 24 is bounded.
 */
private const val MAX_CACHED = 24

/** Attempts per request: the first try plus two retries. */
private const val MAX_ATTEMPTS = 3

/** Backoff before retry 1 and retry 2. Short — a person is staring at a spinner. */
private val RETRY_DELAYS_MS = longArrayOf(400L, 1_200L)

/**
 * One shared, de-duplicating, retrying front door to `StreamInfo.getInfo()`.
 *
 * **The bug this fixes.** Opening a video fired *two* independent `StreamInfo.getInfo()` calls for
 * the same id, back to back: `PlayerViewModel` → [NewPipeStreamResolver] to resolve the playable
 * stream, and `PlayerDetailsViewModel` → [NewPipeContentSource.fetchVideoDetails] to fill the info
 * panel. `NewPipeContentSource` documented this as a deliberate tradeoff. It stopped being harmless:
 * YouTube throttles bursts of identical requests from one IP, so the second call was the one that
 * got refused — which is exactly the shape of the failure the owner saw, a video that plays fine
 * with "Failed to fetch video details" printed underneath it.
 *
 * Three things address it, in order of how much they matter:
 *
 * 1. **De-duplication.** Both callers now come through here. The second one arriving while the first
 *    is still in flight *joins* it ([inFlight]) rather than opening its own connection, so one player
 *    open is one request instead of two.
 * 2. **A short TTL cache.** A repeat within [CACHE_TTL_MS] — re-opening the same video, rotating the
 *    screen, the details panel retrying — is served from memory with no network at all.
 * 3. **Retry with backoff.** What's left of genuine transient failures (a throttle, a dropped
 *    connection, a signature-cipher hiccup) is retried up to [MAX_ATTEMPTS] times. Permanent
 *    failures — private, deleted, age- or region-blocked — are [isPermanent] and returned
 *    immediately, because retrying those just makes the user wait longer for the same answer.
 *
 * Failures are never cached, so a retry after a failure always goes back to the network.
 */
@Singleton
class StreamInfoCache @Inject constructor() {

    private data class Entry(val info: StreamInfo, val fetchedAtMs: Long)

    /** A fetch result stamped when the fetch finished, not when a caller got around to reading it. */
    private data class Fetched(val result: Result<StreamInfo>, val fetchedAtMs: Long)

    /** Access-ordered so eviction drops the least-recently-used entry. */
    private val cache = object : LinkedHashMap<String, Entry>(MAX_CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_CACHED
    }

    private val inFlight = mutableMapOf<String, Deferred<Fetched>>()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The [StreamInfo] for [videoId] — from cache, by joining an in-flight fetch, or by fetching it
     * with retries. Both the stream resolver and the details fetcher call this.
     */
    suspend fun get(videoId: String): Result<StreamInfo> {
        while (true) {
            var fresh: StreamInfo? = null
            var job: Deferred<Fetched>? = null

            mutex.withLock {
                val entry = cache[videoId]
                if (entry != null && System.currentTimeMillis() - entry.fetchedAtMs < CACHE_TTL_MS) {
                    fresh = entry.info
                } else {
                    // Stale entries are dropped here rather than re-checked on every call.
                    if (entry != null) cache.remove(videoId)
                    // getOrPut is what makes a concurrent second caller join the first one's fetch
                    // instead of starting its own — the de-duplication this class exists for.
                    job = inFlight.getOrPut(videoId) {
                        scope.async { Fetched(fetchWithRetries(videoId), System.currentTimeMillis()) }
                    }
                }
            }

            fresh?.let { return Result.success(it) }
            val running = job ?: continue
            val fetched = running.await()
            // Muse 5: a fetch nobody waited for (every caller was cancelled while it ran) used
            // to sit in inFlight completed, then be served to the next caller and re-cached with
            // a fresh timestamp — resurrecting stream URLs signed for a network the device may
            // have left long ago. A result older than the TTL is discarded and fetched again.
            val stale = fetched.result.isSuccess &&
                System.currentTimeMillis() - fetched.fetchedAtMs >= CACHE_TTL_MS
            mutex.withLock {
                // Identity check: a later caller may already have replaced this entry.
                if (inFlight[videoId] === running) inFlight.remove(videoId)
                // Only successes are cached, stamped at fetch time — a failure must be able to
                // retry against the network.
                if (!stale) {
                    fetched.result.getOrNull()?.let { cache[videoId] = Entry(it, fetched.fetchedAtMs) }
                }
            }
            if (!stale) return fetched.result
        }
    }

    /**
     * Drop one entry — used when the app wants a genuinely fresh fetch (an explicit user retry).
     * Muse 5: the in-flight entry goes too. Without that, a force-refresh joined the fetch that
     * was already running — the very fetch whose links had just been refused — and handed back
     * the same dead URLs, making the recovery a no-op. The abandoned fetch still finishes, but
     * its identity check keeps it out of the cache.
     */
    suspend fun invalidate(videoId: String) {
        mutex.withLock {
            cache.remove(videoId)
            inFlight.remove(videoId)
        }
    }

    /**
     * Drop every cached entry, because the network this app leaves by has changed.
     *
     * **This is the second half of the VPN fix, and it is not about error messages.** YouTube signs
     * each `googlevideo` URL against the exit address that requested it: the URL carries `ip=<our
     * address>`, and `ip` sits inside its own `sparams` list, so the signature covers it. Measured
     * on a live URL:
     *
     * ```
     * sparams = expire,ei,ip,id,itag,source,requiressl,xpc,bui,spc,vprv,svpuc,mime,rqh,gir,clen,...
     *                    ^^
     * ```
     *
     * A `StreamInfo` therefore is not network-neutral data — it is a set of links that only work
     * from the address that fetched them. Entries live for ten minutes ([CACHE_TTL_MS]), and
     * turning a VPN on or off takes a moment, so without this a video resolved before the tunnel
     * came up would be *served from cache* afterwards and its stream URLs refused by the CDN. The
     * user would see a video that will not start, with no error and nothing to retry into, and it
     * would persist for the rest of the TTL.
     *
     * Called from `NetworkChangeInvalidator` on Android's `onAvailable`/`onLost` callbacks. Only
     * the cache is cleared; nothing here changes routing.
     */
    suspend fun invalidateAll() {
        mutex.withLock {
            val dropped = cache.size
            cache.clear()
            // Fetches started on the old network must not repopulate the cache with URLs signed
            // for the old exit address when they land.
            inFlight.clear()
            if (dropped > 0) Log.i("NourTubeExtract", "network changed — dropped $dropped cached stream(s)")
        }
    }

    private suspend fun fetchWithRetries(videoId: String): Result<StreamInfo> {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var lastError: Throwable? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            val result = runCatching { StreamInfo.getInfo(ServiceList.YouTube, watchUrl) }
            result.onSuccess { return Result.success(it) }
            val error = result.exceptionOrNull() ?: return Result.failure(
                IllegalStateException("StreamInfo.getInfo returned neither a value nor an error"),
            )
            lastError = error
            // Anything that isn't a transient network/extraction hiccup won't get better by asking
            // again, and anything we can't classify is rethrown rather than swallowed.
            if (isPermanent(error) || !isRetryable(error)) {
                logExtractionFailure(videoId, attempt, error, giveUp = true)
                return Result.failure(error)
            }
            logExtractionFailure(videoId, attempt, error, giveUp = false)
            if (attempt < RETRY_DELAYS_MS.size) delay(RETRY_DELAYS_MS[attempt])
        }
        return Result.failure(lastError ?: IllegalStateException("No attempts were made for $videoId"))
    }

    /**
     * Whether asking again could plausibly succeed. Only the two exception families NewPipeExtractor
     * throws for network and parsing trouble qualify; anything else (a programming error, an OOM)
     * propagates instead of being retried three times and then reported as a fetch failure.
     */
    private fun isRetryable(error: Throwable): Boolean =
        error is IOException || error is ExtractionException

    /**
     * A definitive "no" — asking again cannot change the answer, so the user gets it immediately
     * instead of after two pointless waits.
     *
     * [ContentNotAvailableException] is the parent of private, deleted, age-restricted,
     * region-blocked and members-only in NewPipeExtractor, so one check covers all of those.
     *
     * **[NetworkFailureKind.VPN_IP_REJECTED] joined them in v1.15.0.** YouTube's "Sign in to confirm
     * you're not a bot" is a judgement about the *exit address*, not about this moment: the tunnel
     * is already established, so a retry 400 ms later leaves from the identical IP and is refused
     * identically. The old behaviour burned all three attempts plus 1.6 s of backoff to arrive at
     * the answer it already had. Note this is deliberately keyed on the classified *kind* rather
     * than on the exception type, so it keeps working through the locale hazard documented on
     * [classifyExtractionFailure].
     */
    private fun isPermanent(error: Throwable): Boolean =
        error is ContentNotAvailableException ||
            classifyExtractionFailure(error) == NetworkFailureKind.VPN_IP_REJECTED
}

/**
 * The one place an extraction failure becomes visible.
 *
 * Before this existed, `extractor-impl` logged nothing at all and `PlayerScreen` replaced the
 * computed reason with a fixed "This video can't be played". A whole debugging session went into
 * unzipping the shipped APK and grepping `classes.dex` for NewPipe and Rhino classes — work that a
 * single logged exception class would have made unnecessary. The full cause chain is printed
 * because the interesting part is usually the *bottom* of it: an `IOException` wrapping a
 * `SocketTimeoutException` is a network stall, but one wrapping a 429 is YouTube throttling the
 * device's IP, and those want opposite responses from the user.
 */
private fun logExtractionFailure(videoId: String, attempt: Int, error: Throwable, giveUp: Boolean) {
    // take(6) is a guard, not a style choice: a self-referencing cause is handled by the !== check,
    // but a two-throwable cycle (a.cause == b, b.cause == a) would otherwise spin forever, and this
    // runs on a user's device inside a failure path.
    val chain = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
        .take(6)
        .joinToString(" <- ") { "${it::class.java.simpleName}: ${it.message.orEmpty().take(160)}" }
    val verdict = if (giveUp) "giving up" else "will retry"
    Log.w("NourTubeExtract", "getInfo($videoId) attempt ${attempt + 1}/$MAX_ATTEMPTS failed, $verdict — $chain")
}

/**
 * A message a person can act on, for a failed video-details fetch.
 *
 * The old text was `Failed to fetch video details for videoId="kgaIClin81c"` — an internal
 * identifier and a verb, printed in red across the info panel. It told the owner nothing about
 * whether to wait, retry, or give up.
 *
 * **v1.15.0 widened it past four buckets.** The four were still too few: with a device-level VPN
 * running, YouTube's "Sign in to confirm you're not a bot" verdict on the tunnel's datacenter exit
 * address landed in the generic `ExtractionException` bucket and read *"YouTube didn't answer with
 * the details this time. Tap to try again."* Tapping again cannot clear a judgement about an IP
 * address. Classification now lives in [classifyExtractionFailure] and the wording in
 * [networkFailureMessage], which both this and the Media3 playback listener and the IPTV portal
 * client share, so the three can never drift apart.
 *
 * [vpnActive] comes from [com.nourtube.app.core.common.VpnState] at the moment of failure. It is
 * only ever used to choose wording — nothing in this app routes around a VPN.
 */
fun videoDetailsErrorMessage(error: Throwable, vpnActive: Boolean = false): String =
    networkFailureMessage(classifyExtractionFailure(error), vpnActive)

/** The bold heading the player screen shows above [videoDetailsErrorMessage]. */
fun videoDetailsErrorHeadline(error: Throwable): String =
    networkFailureHeadline(classifyExtractionFailure(error))
