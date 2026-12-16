package com.nourtube.desktop

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit

/**
 * Diagnostic only — NOT part of the app. The app's resolver accepts ONLY progressive (muxed)
 * streams, so this counts how often YouTube actually serves one, across a realistic spread of
 * content rather than two hand-picked classics.
 *
 * Run: cd desktop && ./gradlew.bat runExtractDiag
 */
fun main() = runBlocking {
    val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    NewPipe.init(quietDownloader(http))

    // A spread that looks like the owner's actual usage: Arabic content, football, music, news,
    // long-form, shorts-style. Region-specific queries matter — the owner is in Egypt.
    val queries = listOf("اخبار مصر", "مباراة الاهلي", "quran", "music 2026", "news today")

    val videos = LinkedHashMap<String, String>()
    for (q in queries) {
        runCatching {
            val e = ServiceList.YouTube.getSearchExtractor(q)
            e.fetchPage()
            e.initialPage.items.filterIsInstance<StreamInfoItem>().take(5)
        }.getOrDefault(emptyList()).forEach { videos[it.url] = "[$q] ${it.name}" }
    }

    println("=== progressive (muxed) stream census — ${videos.size} real videos ===\n")
    println("%-44s %6s %6s %6s  %-16s %s".format("VIDEO", "MUXED", "VONLY", "AUDIO", "EXTRACT", "URL FETCH"))
    println("-".repeat(112))

    var noMuxed = 0
    var failed = 0
    var ok = 0
    var deadUrl = 0
    var liveUrl = 0

    for ((url, label) in videos) {
        runCatching { StreamInfo.getInfo(ServiceList.YouTube, url) }
            .onSuccess { info ->
                val muxed = info.videoStreams?.size ?: 0
                if (muxed == 0) noMuxed++ else ok++

                // The census used to stop here, at "a stream object exists". That is NOT the same as
                // "the app can play it": if YouTube's signature/nsig deobfuscation silently produces a
                // throttled or unsigned URL, NewPipe still hands back a fully-populated VideoStream and
                // only the actual GET reveals the 403. Probe one byte of the stream the app would pick.
                val probe = if (muxed == 0) "-" else probeStreamUrl(http, info.videoStreams[0].content)
                if (probe.startsWith("OK")) liveUrl++ else if (muxed > 0) deadUrl++

                println(
                    "%-44s %6d %6d %6d  %-16s %s".format(
                        label.take(44), muxed, info.videoOnlyStreams?.size ?: 0,
                        info.audioStreams?.size ?: 0,
                        if (muxed == 0) "NO MUXED" else "ok",
                        probe,
                    ),
                )
            }
            .onFailure {
                failed++
                println("%-44s  EXTRACTION FAILED: %s / %s".format(
                    label.take(44), it::class.java.simpleName, it.message?.take(60)))
            }
    }

    println("\n" + "=".repeat(112))
    println("extracted: $ok    no progressive stream: $noMuxed    extraction failed: $failed")
    println("stream URLs that actually serve bytes: $liveUrl    dead (403/redirect/error): $deadUrl")
    if (noMuxed > 0) {
        println("\n>>> $noMuxed video(s) extract fine but have NO muxed stream. The app rejects exactly")
        println(">>> these in NewPipeStreamResolver.optionsFromInfo() -> \"This video can't be played\".")
    }
    if (deadUrl > 0) {
        println("\n>>> $deadUrl video(s) extract fine but their stream URL does NOT serve bytes.")
        println(">>> That is YouTube-side (signature/nsig deobfuscation), NOT the app build.")
    }
}

/** One-byte ranged GET of the real stream URL — the only proof it is genuinely playable. */
private fun probeStreamUrl(client: OkHttpClient, streamUrl: String): String = runCatching {
    val req = okhttp3.Request.Builder().url(streamUrl).header("Range", "bytes=0-1").build()
    client.newCall(req).execute().use { r ->
        if (r.code in 200..299) "OK ${r.code}" else "DEAD ${r.code} ${r.message.take(20)}"
    }
}.getOrElse { "DEAD ${it::class.java.simpleName}" }

private fun quietDownloader(client: OkHttpClient) = object : org.schabi.newpipe.extractor.downloader.Downloader() {
    override fun execute(
        request: org.schabi.newpipe.extractor.downloader.Request,
    ): org.schabi.newpipe.extractor.downloader.Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        val data = request.dataToSend()
        if (data != null) {
            builder.method(request.httpMethod(), okhttp3.RequestBody.create(null, data))
        } else {
            builder.method(request.httpMethod(), null)
        }
        request.headers().forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        client.newCall(builder.build()).execute().use { resp ->
            return org.schabi.newpipe.extractor.downloader.Response(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                resp.body?.string(),
                resp.request.url.toString(),
            )
        }
    }
}
