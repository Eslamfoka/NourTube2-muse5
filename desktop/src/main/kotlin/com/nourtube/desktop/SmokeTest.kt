package com.nourtube.desktop

import kotlinx.coroutines.runBlocking
import java.io.File
import com.nourtube.app.core.common.AppResult

/**
 * Headless smoke test — exercises the real, non-GUI code paths (network + download + bundled data) so
 * they can be verified without launching the window. Run with:  `./gradlew.bat runSmokeTest`
 */
fun main() = runBlocking {
    fun line(label: String, ok: Boolean, detail: String = "") =
        println("${if (ok) "PASS" else "FAIL"}  $label${if (detail.isNotEmpty()) "  — $detail" else ""}")

    println("== NourTube Desktop smoke test ==")

    // 1. Bundled Nour TV account (shared build) decodes + actually logs in.
    val creds = bundledCredentials()
    println("bundled server: ${creds.serverUrl}  user: ${creds.username}")
    val login = XtreamClient.login(creds)
    line(
        "IPTV bundled account login",
        login is AppResult.Success,
        // A failure now carries the reason, so a smoke-test run through a bad network says so
        // instead of blaming the account.
        login.errorOrNull()?.message ?: "auth ok",
    )

    // 2. Live categories fetch (proves the Nour TV browse path).
    val cats = XtreamClient.liveCategories(creds).valueOrNull().orEmpty()
    line("IPTV live categories", cats.isNotEmpty(), "${cats.size} categories")
    if (cats.isNotEmpty()) {
        val chans = XtreamClient.liveChannels(creds, cats.first().id).valueOrNull().orEmpty()
        line("IPTV channels in '${cats.first().name}'", chans.isNotEmpty(), "${chans.size} channels")
        if (chans.isNotEmpty()) println("     sample stream URL: ${XtreamClient.streamUrl(creds, chans.first().streamId)}")
    }

    // 3. VOD categories (Movies).
    val vod = XtreamClient.vodCategories(creds).valueOrNull().orEmpty()
    line("IPTV movie categories", vod.isNotEmpty(), "${vod.size} categories")

    // 4. Bundled YouTube subscriptions.
    val subs = Subscriptions.bundled
    line("bundled subscriptions", subs.isNotEmpty(), "${subs.size} channels")

    // 4b. YouTube resolution — the two claims Slice 1 makes, checked against the live service.
    println("-- youtube --")
    when (val search = YouTube.search("lofi")) {
        is AppResult.Failure -> line("YouTube search", false, search.error.message)
        is AppResult.Success -> {
            line("YouTube search", search.value.isNotEmpty(), "${search.value.size} results")
            val first = search.value.firstOrNull()
            if (first != null) {
                when (val resolved = YouTube.resolve(first.id)) {
                    is AppResult.Failure -> line("YouTube resolve", false, resolved.error.message)
                    is AppResult.Success -> {
                        val opts = resolved.value
                        val best = opts.playbacks.first()
                        val chosen = opts.default
                        opts.playbacks.take(6).forEach {
                            println("     ${it.qualityLabel}${if (it.isAdaptive) "  (adaptive)" else "  (muxed)"}")
                        }
                        line("YouTube resolve", true, "${opts.playbacks.size} qualities — \"${opts.title.take(40)}\"")
                        // THE claim of this slice: the muxed ceiling is lifted. Before, the player
                        // took videoStreams.firstOrNull() and got 360p.
                        line(
                            "  best quality is above 360p",
                            (best.heightPx ?: 0) > 360,
                            "best = ${best.qualityLabel}, starts on ${chosen.qualityLabel}",
                        )
                        line(
                            "  an adaptive pair was found",
                            opts.playbacks.any { it.isAdaptive && it.audioUrl != null },
                            "${opts.playbacks.count { it.isAdaptive }} adaptive of ${opts.playbacks.size}",
                        )
                    }
                }
            }
        }
    }

    // A video id that cannot resolve must produce a CLASSIFIED failure with a readable sentence —
    // not an empty list, which is what every failure used to look like.
    when (val bad = YouTube.resolve("https://www.youtube.com/watch?v=aaaaaaaaaaa")) {
        is AppResult.Success -> line("bad video id reports a reason", false, "unexpectedly resolved")
        is AppResult.Failure -> line(
            "bad video id reports a reason",
            bad.error.message.isNotBlank(),
            bad.error.headline?.let { "$it — ${bad.error.message}" } ?: bad.error.message,
        )
    }

    // 4c. The subscriptions feed — the machinery slice 2 added, end to end.
    println("-- feed --")
    run {
        // Three channels, not all 61: this proves the fetch -> window -> order -> persist path
        // without making the smoke test a five-minute, 61-request burst at YouTube.
        val sample = Subscriptions.bundled.take(3)
        val tmpFeed = File.createTempFile("nourtube-smoke-feed", ".json").also { it.deleteOnExit() }
        val refresher = DesktopFeedRefresher(DesktopFeedStore(tmpFeed))
        refresher.refresh(sample)
        val videos = refresher.videos.value
        line("feed refresh (${sample.size} channels)", videos.isNotEmpty(), "${videos.size} videos in the 48h window")

        // The upload timestamp is what every feed window depends on; without it the 24h view is
        // empty no matter how many videos were fetched.
        val dated = videos.count { it.uploadedAtMillis != null }
        line("  videos carry an upload time", dated > 0, "$dated of ${videos.size} dated")

        val ids = videos.map { it.id }
        line("  ids are bare video ids, not URLs", ids.none { it.startsWith("http") }, ids.firstOrNull() ?: "-")

        // Persisted and read back — a restart must show the feed before any network call.
        DesktopFeedStore(tmpFeed).let { store ->
            val reloaded = store.load()
            line("  feed survives a reload", reloaded.size == videos.size, "${reloaded.size} restored")
        }

        val within24h = com.nourtube.app.feature.browse.subscriptionsWindow(videos, System.currentTimeMillis())
        line("  24h window is a subset of the cache", within24h.size <= videos.size, "${within24h.size} in last 24h")
    }

    // 5. Download engine — fetch a small real file through the same Downloader the queue uses.
    val tmp = File.createTempFile("nourtube-smoke", ".bin")
    val dlOk = Downloader.download("https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main/update.json", tmp) { _, _ -> }
    line("download engine", dlOk && tmp.length() > 0, "${tmp.length()} bytes")
    tmp.delete()

    // 6. TikTok — trending AND search, with a playable-URL check.
    println("-- tiktok --")
    val ttFeed = TikTok.trending()
    line("TikTok trending", ttFeed.isNotEmpty(), "${ttFeed.size} videos")
    if (ttFeed.isNotEmpty()) {
        val v = ttFeed.first()
        line("  trending item is playable", v.playUrl.startsWith("http"), "@${v.author}  ${v.playUrl.take(60)}…")
    }
    val ttSearch = TikTok.search("football")
    line("TikTok search('football')", ttSearch.isNotEmpty(), "${ttSearch.size} videos")

    // 7. VPN — server fetch (retry, it's an intermittent public API), config validity, OpenVPN install.
    println("-- vpn --")
    var vpn = VpnGate.fetchServers()
    var tries = 1
    while (vpn.isEmpty() && tries < 3) { kotlinx.coroutines.delay(1500); vpn = VpnGate.fetchServers(); tries++ }
    line("VPN Gate servers (tries=$tries)", vpn.isNotEmpty(), "${vpn.size} servers")
    if (vpn.isNotEmpty()) {
        val s = vpn.first()
        val validConfig = s.ovpnConfig.contains("remote ", ignoreCase = true) && s.ovpnConfig.contains("client", ignoreCase = true)
        line("  server .ovpn config valid", validConfig, "${s.country} ${s.hostName} ${"%.1f".format(s.speedMbps)}Mbps")
    }
    val ovpn = VpnController.openvpnPath()
    line("OpenVPN installed on this PC", ovpn != null, ovpn ?: "not found — app will tell the user to install it")

    // 8. Download QUEUE — enqueue 3 real files, watch them go Queued -> Running -> Completed serially.
    println("-- download queue --")
    val base = "https://raw.githubusercontent.com/Eslamfoka/nourtubeapk/main"
    DownloadManager.enqueue("queue-1", "$base/update.json")
    DownloadManager.enqueue("queue-2", "$base/update-shared.json")
    DownloadManager.enqueue("queue-3", "$base/update.json")
    line("queue accepted 3 items", DownloadManager.items.size == 3, "${DownloadManager.items.size} items")

    // Poll up to 30s for all to finish. Also confirm serial execution (never >1 Running at once).
    var maxConcurrent = 0
    var waited = 0
    while (waited < 30_000) {
        val running = DownloadManager.items.count { it.status == DownloadStatus.Running }
        if (running > maxConcurrent) maxConcurrent = running
        val done = DownloadManager.items.all {
            it.status == DownloadStatus.Completed || it.status == DownloadStatus.Failed || it.status == DownloadStatus.Cancelled
        }
        if (done) break
        kotlinx.coroutines.delay(300); waited += 300
    }
    DownloadManager.items.forEach { println("     ${it.title}: ${it.status} ${it.progress}% -> ${it.target.name}") }
    val allDone = DownloadManager.items.all { it.status == DownloadStatus.Completed }
    line("all 3 downloads completed", allDone)
    line("ran serially (<=1 at a time)", maxConcurrent <= 1, "max concurrent = $maxConcurrent")
    val filesExist = DownloadManager.items.all { it.target.exists() && it.target.length() > 0 }
    line("files written to disk", filesExist, "in ${MediaFiles.downloads}")
    // Clean up the test files.
    DownloadManager.items.forEach { runCatching { it.target.delete() } }

    println("== done ==")
}
