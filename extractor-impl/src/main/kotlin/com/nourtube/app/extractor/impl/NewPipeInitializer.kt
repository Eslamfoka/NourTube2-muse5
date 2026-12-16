package com.nourtube.app.extractor.impl

import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ensures `NewPipe.init(...)` -- NewPipeExtractor's required one-time global setup, registering
 * the [org.schabi.newpipe.extractor.downloader.Downloader] implementation every extraction call
 * goes through -- happens exactly once per process.
 *
 * Hilt guarantees a `@Singleton`-scoped class is constructed at most once per process, so taking
 * this class as a constructor dependency gives exactly-once initialization for free, with no
 * manual `AtomicBoolean`/double-checked-locking needed. [NewPipeContentSource] and
 * [NewPipeStreamResolver] both depend on this class (without calling any method on it) purely to
 * force Hilt to construct it -- and thus run this `init` block -- before either is used.
 */
@Singleton
class NewPipeInitializer @Inject constructor() {
    init {
        NewPipe.init(OkHttpNewPipeDownloader(extractionHttpClient()))
    }
}

/**
 * The extractor's HTTP client.
 *
 * Previously `OkHttpNewPipeDownloader` fell back to a bare `OkHttpClient()`, which means OkHttp's
 * defaults: **10 seconds** connect and read. Media3's playback client has always used 20s (see
 * `MediaHttpFactory`), so the two halves of a single video open disagreed about how patient to be —
 * and the extractor, which does far more work, was the impatient one.
 *
 * That gap surfaced with a device-level VPN. Resolving one video is a handful of round trips plus a
 * multi-megabyte fetch of YouTube's player JavaScript for `nsig` deobfuscation; a tunnel that adds
 * a few hundred milliseconds per hop can push that past ten seconds on a link that is working
 * perfectly well. The failure then arrived as a `SocketTimeoutException` wrapped in an
 * `ExtractionException` — indistinguishable, before [classifyExtractionFailure], from a parsing
 * bug.
 *
 * Matching Media3's 20s is the point: same patience on both sides of the same open. This is a
 * timeout only — no proxy, no DNS override, no socket factory, no network binding. Traffic follows
 * whatever route Android provides, which is the user's VPN when they have one up.
 */
private fun extractionHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    // Muse 5: readTimeout is per-read, so a connection that drips one byte every few seconds
    // (a congested VPN tunnel) could hold an extraction open forever. Bound the whole call.
    .callTimeout(90, TimeUnit.SECONDS)
    // YouTube's endpoints redirect (consent, region, googlevideo hand-offs) and NewPipeExtractor
    // reads the final URL back off the response. Both default to true; stated explicitly because
    // this client now exists to be configured, and a later edit shouldn't silently drop them.
    .followRedirects(true)
    .followSslRedirects(true)
    .build()
