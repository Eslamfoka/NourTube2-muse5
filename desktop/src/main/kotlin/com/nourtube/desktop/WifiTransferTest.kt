package com.nourtube.desktop

import com.nourtube.app.qrtransfer.WifiDownload
import com.nourtube.app.qrtransfer.WifiTransferClient
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * Headless end-to-end check of the Wi-Fi fast path: `./gradlew.bat runWifiTest`.
 *
 * The optical path can be unit-tested on the Android side because the codec is pure functions. The
 * Wi-Fi path can't — it is a real socket, a real HTTP exchange and a real token check, and the two
 * halves live in different modules. This runs the actual [DesktopWifiServer] against the actual
 * [WifiTransferClient] the phone uses, over the loopback the machine really has, so a broken header
 * or an off-by-one in the token comparison shows up here rather than on the owner's phone.
 *
 * Follows the same "main() + registered JavaExec" convention as [SmokeTestKt] and [VpnConnectTestKt].
 */
fun main() = runBlocking {
    var failures = 0
    fun check(name: String, ok: Boolean, detail: String = "") {
        println(if (ok) "  PASS  $name" else "  FAIL  $name ${detail}".trimEnd())
        if (!ok) failures++
    }

    println("Wi-Fi transfer test")

    // 4 MB of incompressible bytes: big enough that a truncated stream or a wrong Content-Length
    // shows up, small enough to stay instant on loopback.
    val bytes = ByteArray(4 * 1024 * 1024).also { Random(7).nextBytes(it) }
    val file = File.createTempFile("nourtube-wifi-", ".bin").apply { writeBytes(bytes); deleteOnExit() }

    val server = DesktopWifiServer(file)
    val url = server.start()
    if (url == null) {
        println("  SKIP  no LAN address on this machine (a VPN-only or offline PC) — nothing to test")
        return@runBlocking
    }
    println("  url   $url")

    check("URL passes the client's guard", WifiTransferClient.isTransferUrl(url), url)
    check("totalBytes matches the file", server.totalBytes == bytes.size.toLong(), "${server.totalBytes}")

    // A wrong token must not serve the file. This is the whole security model: anyone on the LAN can
    // reach the port, only someone who saw the screen knows the token.
    val tampered = url.dropLast(1) + if (url.last() == 'a') 'b' else 'a'
    when (val bad = WifiTransferClient.download(tampered) { _, _ -> }) {
        is WifiDownload.Success -> check("wrong token is refused", false, "served ${bad.payload.size} bytes")
        is WifiDownload.Failure -> check("wrong token is refused", true)
    }

    var lastRead = 0L
    var sawProgress = false
    when (val result = WifiTransferClient.download(url) { read, total ->
        if (read > lastRead) sawProgress = true
        lastRead = read
        if (total != bytes.size.toLong()) failures++
    }) {
        is WifiDownload.Success -> {
            check("payload arrives byte-identical", result.payload.contentEquals(bytes), "${result.payload.size} bytes")
            check("name header survives", result.name == file.name, result.name)
            check("progress was reported", sawProgress)
        }
        is WifiDownload.Failure -> check("download succeeds", false, result.reason)
    }

    check("server reports completion", server.completed)
    check("bytesSent equals the file size", server.bytesSent == bytes.size.toLong(), "${server.bytesSent}")

    // The code is meant to be scannable by a whole room, so a second recipient must succeed --
    // and must get the same bytes, not a truncated stream from a half-reset server.
    when (val second = WifiTransferClient.download(url) { _, _ -> }) {
        is WifiDownload.Success ->
            check("a second recipient gets the same file", second.payload.contentEquals(bytes))
        is WifiDownload.Failure -> check("a second recipient gets the same file", false, second.reason)
    }
    check("both downloads are counted", server.downloadCount == 2, "${server.downloadCount}")

    // Closing is the sender's explicit stop, and it must actually stop.
    server.close()
    when (WifiTransferClient.download(url) { _, _ -> }) {
        is WifiDownload.Success -> check("close() ends the share", false, "still serving")
        is WifiDownload.Failure -> check("close() ends the share", true)
    }

    println(if (failures == 0) "ALL PASS" else "$failures FAILED")
    if (failures != 0) exitProcess(1)
}
