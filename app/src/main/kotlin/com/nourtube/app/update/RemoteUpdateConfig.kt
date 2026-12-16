package com.nourtube.app.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The owner-controlled remote update policy (Round 9): a small JSON the app author hosts at a plain
 * URL, fetched on launch, that lets the author force an update or disable a shared build remotely.
 *
 * JSON shape (every field optional, safe defaults):
 * ```
 * { "min_version_code": 3, "kill": false,
 *   "message": "A new version is required.",
 *   "download_url": "https://.../NourTube.apk" }
 * ```
 * - [minVersionCode]: installs older than this must update (0 = no floor).
 * - [kill]: if true, the app is blocked regardless of version (a hard remote off-switch).
 * - [message]/[downloadUrl]: shown on the blocking dialog.
 * - [apkSha256]: Muse 5 — the SHA-256 of the APK at [downloadUrl], when the feed publishes
 *   one. The downloaded file is verified against it before install; a cleartext
 *   (`http://`) [downloadUrl] is dropped at parse time, never fetched.
 */
data class RemoteUpdateConfig(
    val minVersionCode: Long = 0,
    val kill: Boolean = false,
    val message: String = "A new version of NourTube is required.",
    val downloadUrl: String = "",
    /**
     * The newest version on offer, when it is ahead of [minVersionCode] — i.e. an update that is
     * available but not yet *forced*. Optional: `0` means "there is nothing beyond the floor", and
     * [availableVersionCode] falls back to [minVersionCode].
     */
    val latestVersionCode: Long = 0,
    /**
     * SHA-256 (lowercase hex, 64 chars) of the APK [downloadUrl] points at, or "" when the
     * feed does not publish one — verification only engages when this is non-blank.
     */
    val apkSha256: String = "",
) {
    /** Whether an install at [installedVersionCode] must be blocked from proceeding. */
    fun blocks(installedVersionCode: Long): Boolean = kill || installedVersionCode < minVersionCode

    /**
     * The newest version this config announces — what [UpdateNotificationWorker] compares against to
     * decide there's something worth telling the user about. Usually the forced floor, since the
     * owner's flow raises `min_version_code` on every release; `latest_version_code` lets them
     * announce a release without forcing it.
     */
    fun availableVersionCode(): Long = maxOf(minVersionCode, latestVersionCode)
}

/** Parses the remote config JSON. Returns null on anything malformed so the caller can fail OPEN. */
fun parseRemoteUpdateConfig(json: String): RemoteUpdateConfig? {
    val root = runCatching { LENIENT_JSON.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    val default = RemoteUpdateConfig()
    return RemoteUpdateConfig(
        minVersionCode = root["min_version_code"]?.jsonPrimitive?.longOrNull ?: default.minVersionCode,
        kill = root["kill"]?.jsonPrimitive?.booleanOrNull ?: default.kill,
        message = root["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: default.message,
        downloadUrl = root["download_url"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() && it.startsWith("https://", ignoreCase = true) }
            ?: default.downloadUrl,
        latestVersionCode = root["latest_version_code"]?.jsonPrimitive?.longOrNull ?: default.latestVersionCode,
        apkSha256 = root["apk_sha256"]?.jsonPrimitive?.contentOrNull
            ?.trim()?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
            ?: default.apkSha256,
    )
}

private val LENIENT_JSON = Json { ignoreUnknownKeys = true; isLenient = true }
