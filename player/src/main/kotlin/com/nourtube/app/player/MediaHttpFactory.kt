package com.nourtube.app.player

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource

/**
 * The HTTP stack every ExoPlayer in the app uses (v1.11.12). **Hardening, not a proven fix.**
 *
 * ## Honest status — read this before crediting it with anything
 *
 * This was written to test a hypothesis about the owner's report that Facebook/Instagram/TikTok
 * *download* but do not *play*: that playback used Media3's default `User-Agent` (every hand-rolled
 * HTTP call in the app sets a browser-ish one — `IptvDownloadWorker`, `TikTokSource`, `XtreamApi`)
 * and that the CDNs were refusing it.
 *
 * **The hypothesis was DISPROVEN by measurement on 2026-08-13.** A live `v19.tiktokcdn.com` URL and
 * a live `video-*.xx.fbcdn.net` URL both answered **HTTP 206** to Media3's default agent, to a
 * browser agent, and to no `User-Agent` header at all. So the agent is not why playback fails, and
 * **nothing here should be described as fixing that report.**
 *
 * It is kept for two narrower reasons that stand on their own:
 *
 *  - **`allowCrossProtocolRedirects`.** `DefaultHttpDataSource` refuses an `https → http` hop by
 *    default and fails the load. Meta/TikTok media URLs do redirect, and cobalt's `tunnel` responses
 *    hand back a URL that redirects again. This removes a real failure mode.
 *  - **Agent consistency.** Some CDNs tie a signed URL to the agent that requested it; resolving
 *    with one agent and playing with another is a 403 that looks exactly like an expired link. Using
 *    the same string `TikTokSource` resolves with removes that class of mismatch.
 *
 * The actual cause of "it doesn't play" is still **unidentified** — see HANDOFF.md.
 */
@UnstableApi
object MediaHttpFactory {

    /**
     * A desktop-browser User-Agent.
     *
     * Deliberately the same string `TikTokSource.DESKTOP_UA` uses, so the agent that *resolved* a
     * media URL is the agent that then *plays* it — some CDNs tie a signed URL to the agent that
     * requested it, and a mismatch there is a 403 that looks exactly like an expired link.
     */
    const val USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36"

    /**
     * Muse 5, team "solution 4": explicit, conservative network timeouts inside the player.
     *
     * [READ_TIMEOUT_MS] is a socket read timeout — it fires only when *no bytes arrive* for that
     * long and resets on every byte delivered, so a slow connection that is still moving data is
     * never cut off; there is deliberately no total-download deadline here. A connection that
     * goes silent fails within [READ_TIMEOUT_MS] instead of spinning, and the retry cap in
     * [NoDataCappedLoadErrorPolicy] then bounds how many such silent attempts happen in a row.
     */
    const val CONNECT_TIMEOUT_MS: Int = 20_000
    const val READ_TIMEOUT_MS: Int = 20_000

    /** HTTP data sources carrying [USER_AGENT] and following cross-protocol redirects. */
    fun httpDataSourceFactory(): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)

    /**
     * A media source factory for [ExoPlayer.Builder.setMediaSourceFactory].
     *
     * Wrapped in [DefaultDataSource.Factory] rather than used bare so **local** media still works:
     * the app also plays `content://` and `file://` URIs (downloads, WhatsApp Status), which an
     * HTTP-only factory cannot open. [YoutubeChunkedDataSource] sits on the HTTP side: without it
     * YouTube's separate video/audio files arrive too slowly to play.
     */
    fun mediaSourceFactory(context: Context): MediaSource.Factory {
        // One progress tracker + retry gate per player: the no-data streak spans every load this
        // player makes (merged video+audio included), not each segment separately. The policy
        // only bounds retries and surfaces the error; PlayerViewModel's buffering watchdog stays
        // the single owner of the switch-to-fallback decision.
        val progress = LoadProgressTracker()
        val base = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context) {
                ProgressTrackingDataSource(
                    YoutubeChunkedDataSource(httpDataSourceFactory().createDataSource()),
                    progress,
                )
            },
        )
        base.setLoadErrorHandlingPolicy(NoDataCappedLoadErrorPolicy(progress))
        return MergingAwareFactory(base)
    }

    /**
     * Plays "ntmerge://x?v=<videoUrl>&a=<audioUrl>" (separate video-only and audio-only tracks) by
     * merging them; every other URI goes straight to the default factory.
     */
    private class MergingAwareFactory(private val base: DefaultMediaSourceFactory) : MediaSource.Factory {
        override fun setDrmSessionManagerProvider(p: androidx.media3.exoplayer.drm.DrmSessionManagerProvider): MediaSource.Factory {
            base.setDrmSessionManagerProvider(p); return this
        }
        override fun setLoadErrorHandlingPolicy(p: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy): MediaSource.Factory {
            base.setLoadErrorHandlingPolicy(p); return this
        }
        override fun getSupportedTypes(): IntArray = base.supportedTypes
        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val uri = mediaItem.localConfiguration?.uri
            if (uri != null && uri.scheme == "ntmerge") {
                val v = uri.getQueryParameter("v")
                val a = uri.getQueryParameter("a")
                if (v != null && a != null) {
                    return MergingMediaSource(
                        base.createMediaSource(MediaItem.fromUri(v)),
                        base.createMediaSource(MediaItem.fromUri(a)),
                    )
                }
            }
            return base.createMediaSource(mediaItem)
        }
    }
}
