package com.nourtube.app.iptv

import android.content.Context
import org.videolan.libvlc.LibVLC

/**
 * One process-wide libVLC engine (Round 12 performance pass). Every player in the app — IPTV
 * player, Live mini preview, Multi-Screen cells, the TikTok pager (which keeps ~3 pages composed),
 * and the floating/background service — previously spun up its OWN LibVLC instance: each is a
 * full native engine (JNI init + native heap + thread pools), which is exactly the "app feels
 * heavy" cost. libVLC's supported pattern is one engine, many MediaPlayers; per-stream tuning
 * stays possible via per-Media options.
 *
 * Never released: app-scoped by design (releasing while any MediaPlayer lives is a native crash;
 * the process exit reclaims it).
 */
object SharedLibVlc {
    @Volatile private var instance: LibVLC? = null

    fun get(context: Context): LibVLC =
        instance ?: synchronized(this) {
            instance ?: LibVLC(
                context.applicationContext,
                // The tuning every call site already agreed on: modest network buffer, and drop/skip
                // late frames so live streams never build the audio-ahead-of-video desync.
                arrayListOf("--network-caching=1500", "--drop-late-frames", "--skip-frames"),
            ).also { instance = it }
        }
}
