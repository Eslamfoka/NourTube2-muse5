package com.nourtube.desktop

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Diagnostic only — NOT part of the app.
 *
 * Question it answers: **why does YouTube playback fail when Android routes through a
 * device-level VPN, while the app itself and the rest of its sections keep working?**
 *
 * The mechanism this exists to prove or disprove is **exit-IP locking of googlevideo URLs**.
 * YouTube signs a stream URL against the address that asked for it (the `ip=` query parameter,
 * covered by `sparams`). If the bytes are then requested from a *different* exit IP, the CDN
 * answers 403 — with a perfectly healthy extraction behind it.
 *
 * A device-level VPN produces that mismatch three ways, and this run tells them apart:
 *   1. extraction happened before the VPN came up and the result was cached (the app caches
 *      StreamInfo for 10 minutes and nothing invalidates it on a network change);
 *   2. the VPN exits through a pool of addresses, so two connections leave by two IPs;
 *   3. the VPN's exit is a datacenter range YouTube refuses outright.
 *
 * The cross-IP test here needs no VPN: if this machine has both IPv4 and IPv6 connectivity,
 * forcing the byte fetch onto the *other* family gives a genuinely different source address,
 * which is exactly the condition a VPN transition creates.
 *
 * Run: cd desktop && ./gradlew.bat runVpnRoutingDiag
 */
fun main() {
    val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    header("1. WHAT THIS MACHINE LOOKS LIKE TO YOUTUBE")
    val v4 = publicIp(http.newBuilder().dns(family4).build(), "https://api.ipify.org")
    val v6 = publicIp(http.newBuilder().dns(family6).build(), "https://api64.ipify.org")
    println("public IPv4 exit : $v4")
    println("public IPv6 exit : $v6")
    val haveTwoExits = v4.isIp() && v6.isIp() && v4 != v6
    println(
        if (haveTwoExits) {
            "=> two distinct exit IPs available — the cross-IP test below is REAL."
        } else {
            "=> only one exit IP; the cross-IP test cannot run here (it will report SKIPPED)."
        },
    )

    header("2. DNS")
    for (host in listOf("www.youtube.com", "youtubei.googleapis.com", "redirector.googlevideo.com")) {
        val r = runCatching { InetAddress.getAllByName(host).joinToString(", ") { it.hostAddress } }
        println("%-42s %s".format(host, r.getOrElse { "FAILED ${it::class.java.simpleName}: ${it.message}" }))
    }

    header("3. EXTRACTION (exactly what the app does)")
    NewPipe.init(diagDownloader(http))
    // Pick a video that is live right now rather than hard-coding one that may since have gone:
    // a stale id fails as ContentNotAvailableException and would be mistaken for a routing verdict.
    val watch = System.getenv("NOURTUBE_DIAG_WATCH_URL")
        ?: runCatching {
            val e = ServiceList.YouTube.getSearchExtractor("news today")
            e.fetchPage()
            e.initialPage.items
                .filterIsInstance<org.schabi.newpipe.extractor.stream.StreamInfoItem>()
                .first { it.url.contains("watch?v=") }
                .url
        }.getOrElse {
            println("Could not even search YouTube: " + chain(it))
            return
        }
    println("test video: $watch")
    val info = runCatching { StreamInfo.getInfo(ServiceList.YouTube, watch) }
        .onFailure { e ->
            println("EXTRACTION FAILED: " + chain(e))
            println()
            println(">>> Extraction itself is the failure. The stream-URL tests below need it to succeed.")
            return
        }
        .getOrThrow()
    println("extracted OK: \"${info.name}\"")
    println(
        "muxed=${info.videoStreams?.size ?: 0}  " +
            "videoOnly=${info.videoOnlyStreams?.size ?: 0}  " +
            "audio=${info.audioStreams?.size ?: 0}",
    )

    val streamUrl = info.videoStreams?.firstOrNull()?.content
        ?: info.audioStreams?.firstOrNull()?.content
        ?: run {
            println("No stream URL at all — nothing further to test.")
            return
        }

    header("4. IS THE STREAM URL LOCKED TO OUR EXIT IP?")
    val params = queryParams(streamUrl)
    println("host      : ${java.net.URI(streamUrl).host}")
    for (k in listOf("ip", "ipbits", "expire", "sparams", "mn", "mime", "source")) {
        println("%-10s: %s".format(k, params[k] ?: "(absent)"))
    }
    val lockedIp = params["ip"]
    val sparams = params["sparams"].orEmpty()
    println()
    when {
        lockedIp == null ->
            println(">>> No ip= parameter. This URL is NOT pinned to a source address by that field.")
        !sparams.split(",").contains("ip") ->
            println(">>> ip=$lockedIp present but NOT listed in sparams — not signed over, so an exit change may be tolerated.")
        else ->
            println(">>> ip=$lockedIp IS covered by sparams. The URL is SIGNED AGAINST THIS EXIT ADDRESS.")
    }
    if (lockedIp != null) {
        val verdict = if (lockedIp == v4 || lockedIp == v6) "MATCH" else "DIFFERENT from both measured exits"
        println("    measured exits: v4=$v4  v6=$v6  ->  $verdict")
    }

    header("5. FETCHING THE BYTES — SAME EXIT IP")
    probe("as the app plays it (Media3 Chrome UA)", http, streamUrl, MEDIA3_UA)
    probe("as the extractor fetched it (no UA override)", http, streamUrl, null)
    probe("Android-app UA", http, streamUrl, "com.google.android.youtube/19.09.37 (Linux; U; Android 14)")

    header("6. FETCHING THE BYTES — DIFFERENT EXIT IP  (what a VPN transition does)")
    if (!haveTwoExits) {
        println("SKIPPED — this machine has only one usable exit address.")
    } else {
        val extractedOverV6 = lockedIp != null && lockedIp.contains(":")
        val otherFamily = if (extractedOverV6) family4 else family6
        val otherLabel = if (extractedOverV6) "IPv4" else "IPv6"
        println("URL was signed for ${if (extractedOverV6) "an IPv6" else "an IPv4"} source; re-fetching over $otherLabel.")
        probe("same URL, $otherLabel exit", http.newBuilder().dns(otherFamily).build(), streamUrl, MEDIA3_UA)
        println()
        println(">>> If that line is 403 while section 5 was 200/206, exit-IP locking is CONFIRMED:")
        println(">>> a stream URL resolved on one network cannot be played on another — exactly what")
        println(">>> happens when a device-level VPN comes up between resolve and play.")
    }

    header("7. REDIRECTS AND TLS ON THE WATCH PAGE")
    runCatching {
        http.newBuilder().followRedirects(false).build()
            .newCall(Request.Builder().url(watch).build())
            .execute().use { r ->
                println("watch page: HTTP ${r.code} ${r.message}  location=${r.header("Location") ?: "(none)"}")
                println("tls       : ${r.handshake?.tlsVersion} / ${r.handshake?.cipherSuite}")
                val cert = r.handshake?.peerCertificates?.firstOrNull() as? java.security.cert.X509Certificate
                println("peer cert : ${cert?.subjectX500Principal}")
                println("issuer    : ${cert?.issuerX500Principal}")
            }
    }.onFailure { println("watch page FAILED: " + chain(it)) }

    header("DONE")
}

private const val MEDIA3_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/120.0.0.0 Safari/537.36"

private val family4 = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet4Address>()
}

private val family6 = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).filterIsInstance<Inet6Address>()
}

private fun String.isIp() = matches(Regex("^[0-9a-fA-F:.]+$"))

private fun publicIp(client: OkHttpClient, url: String): String = runCatching {
    client.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string()?.trim().orEmpty() }
}.getOrElse { "unavailable (${it::class.java.simpleName})" }

private fun probe(label: String, client: OkHttpClient, url: String, userAgent: String?) {
    val b = Request.Builder().url(url).header("Range", "bytes=0-1023")
    if (userAgent != null) b.header("User-Agent", userAgent)
    val outcome = runCatching {
        client.newCall(b.build()).execute().use { r ->
            val bytes = r.body?.bytes()?.size ?: 0
            "HTTP ${r.code} ${r.message}  bytes=$bytes  ${r.header("Content-Type") ?: ""}"
        }
    }.getOrElse { "THREW " + chain(it) }
    println("%-46s %s".format(label, outcome))
}

private fun queryParams(url: String): Map<String, String> =
    java.net.URI(url).rawQuery.orEmpty().split("&").mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }.toMap()

private fun chain(e: Throwable): String =
    generateSequence(e) { it.cause.takeIf { c -> c !== it } }.take(6)
        .joinToString(" <- ") { "${it::class.java.simpleName}: ${it.message.orEmpty().take(140)}" }

private fun header(t: String) {
    println()
    println("=".repeat(96))
    println(t)
    println("=".repeat(96))
}

private fun diagDownloader(client: OkHttpClient) = object : org.schabi.newpipe.extractor.downloader.Downloader() {
    override fun execute(
        request: org.schabi.newpipe.extractor.downloader.Request,
    ): org.schabi.newpipe.extractor.downloader.Response {
        val builder = Request.Builder().url(request.url())
        val data = request.dataToSend()
        if (data != null) {
            builder.method(request.httpMethod(), okhttp3.RequestBody.create(null, data))
        } else {
            builder.method(request.httpMethod(), null)
        }
        request.headers().forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        client.newCall(builder.build()).execute().use { resp ->
            println("   HTTP ${resp.code} ${request.httpMethod()} ${request.url().take(92)}")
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
