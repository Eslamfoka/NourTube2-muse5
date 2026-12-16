package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cobalt-style resolver client — the "server-side extraction engine" the Telegram FB/reel bots use,
 * called as an API. POSTs the page URL to a cobalt instance (imputnet/cobalt API) and reads back a
 * direct, PUBLIC, non-DRM media URL; cobalt refuses DRM/private content by design, which matches the
 * owner's personal-use, public-only intent. Tries each configured instance until one answers (the
 * same mirror-fallback the TikTok tikwm path uses).
 *
 * The parsing ([parseCobaltResponse]) is a pure function so the tunnel/redirect/picker/local-
 * processing response shapes are unit-tested without a network.
 */
@Singleton
class CobaltResolver @Inject constructor(
    private val settings: ResolverSettingsStore,
) {
    suspend fun resolve(url: String): TikTokVideo? =
        (resolveDetailed(url) as? ResolveOutcome.Resolved)?.video

    /**
     * Resolves [url], keeping **why** it failed rather than collapsing everything to null (v1.11.9).
     *
     * Instances are tried in order, and the outcome reported is the most *informative* one seen, not
     * simply the last: a definite answer from one instance (this video is private; this post is
     * gone) beats a dead instance's timeout, because the dead instance says nothing about the video.
     * Without that rule, one unreachable instance late in the list would overwrite a real diagnosis
     * with "temporary" -- or, before this release, with "private".
     */
    suspend fun resolveDetailed(url: String): ResolveOutcome = withContext(Dispatchers.IO) {
        val apiKey = settings.apiKey
        var best: ResolveOutcome.Failed? = null
        for (instance in settings.instances()) {
            val body = post(instance, url, apiKey)
            if (body == null) {
                // Instance unreachable: the weakest possible evidence, kept only as a last resort.
                if (best == null) best = ResolveOutcome.Failed(ResolveFailure.Temporary, "instance unreachable")
                continue
            }
            when (val outcome = parseCobaltOutcome(body, url)) {
                is ResolveOutcome.Resolved -> return@withContext outcome
                is ResolveOutcome.Failed -> if (best == null || best.reason == ResolveFailure.Temporary) {
                    best = outcome
                }
            }
        }
        best ?: ResolveOutcome.Failed(ResolveFailure.Temporary, "no instances configured")
    }

    private fun post(instance: String, url: String, apiKey: String): String? {
        val connection = runCatching { URL(instance).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.apply {
                requestMethod = "POST"
                // Short connect timeout so a dead instance in the fallback list fails fast instead of
                // stalling the whole resolve; the read timeout is longer for the extraction itself.
                connectTimeout = 8_000
                readTimeout = 20_000
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Api-Key $apiKey")
                setRequestProperty("User-Agent", "NourTube")
            }
            val payload = buildJsonObject {
                put("url", url)
                put("downloadMode", "auto")
                put("videoQuality", "1080")
                put("filenameStyle", "basic")
            }.toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            // cobalt returns JSON with error details on 4xx too, so read errorStream on failure.
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            stream?.bufferedReader()?.use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

private val cobaltJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses a cobalt API response into a playable [TikTokVideo], or null on error/unknown. Version-
 * robust: any status that carries a top-level `url` (tunnel / redirect / and older stream|success)
 * yields that direct/proxied media URL; `picker` yields the first video item; `local-processing`
 * yields the first `tunnel[]` source (best-effort). Pure.
 */
fun parseCobaltResponse(json: String, sourceUrl: String): TikTokVideo? =
    (parseCobaltOutcome(json, sourceUrl) as? ResolveOutcome.Resolved)?.video

/**
 * The same parse, but keeping the failure reason (v1.11.9).
 *
 * A cobalt error body looks like `{"status":"error","error":{"code":"error.api.fetch.short_link"}}`.
 * That code is the most reliable diagnosis the app will ever get about a link, and until this
 * release it was read, discarded, and replaced downstream with a hardcoded claim that the video was
 * private. [cobaltFailureFor] maps it; the raw code is carried in `detail` for logs.
 *
 * A body that parses but carries neither a media URL nor an error code is [ResolveFailure.NoVideo]:
 * the page was reached and simply has no video on it (a photo post), which is a different thing from
 * a failure to reach it.
 */
fun parseCobaltOutcome(json: String, sourceUrl: String): ResolveOutcome {
    val root = runCatching { cobaltJson.parseToJsonElement(json).jsonObject }.getOrNull()
        ?: return ResolveOutcome.Failed(ResolveFailure.Temporary, "unparseable response")

    val errorCode = (root["error"] as? JsonObject)?.get("code")?.jsonPrimitive?.contentOrNull
    if (errorCode != null) return ResolveOutcome.Failed(cobaltFailureFor(errorCode), errorCode)

    val candidate = directUrl(root) ?: pickerVideoUrl(root) ?: localProcessingUrl(root)
        ?: return ResolveOutcome.Failed(ResolveFailure.NoVideo, root["status"]?.jsonPrimitive?.contentOrNull)
    val mediaUrl = candidate.takeIf { it.startsWith("http") && !isImageUrl(it) }
        ?: return ResolveOutcome.Failed(ResolveFailure.NoVideo, "image-only result")

    val filename = root["filename"]?.jsonPrimitive?.contentOrNull
        ?: (root["output"] as? JsonObject)?.get("filename")?.jsonPrimitive?.contentOrNull
    return ResolveOutcome.Resolved(
        TikTokVideo(
            id = "res-" + sourceUrl.hashCode().toUInt().toString(16),
            description = (filename?.substringBeforeLast('.')).orEmpty().ifBlank { "External video" },
            author = hostLabel(sourceUrl),
            playUrl = mediaUrl,
            coverUrl = null,
            sourceUrl = sourceUrl,
        ),
    )
}

/** tunnel / redirect (and older stream|success) all put the media URL at the top level `url`. */
private fun directUrl(root: JsonObject): String? = root["url"]?.jsonPrimitive?.contentOrNull

/**
 * `picker`: return the first VIDEO (or gif) item's url. Deliberately does NOT fall back to a photo
 * item — a photo-only post (e.g. an Instagram image carousel) has no video, and handing the video
 * player a JPG would render a black/error frame instead of the honest "couldn't get a video" state.
 */
private fun pickerVideoUrl(root: JsonObject): String? {
    val items = root["picker"] as? JsonArray ?: return null
    return items.mapNotNull { it as? JsonObject }
        .firstOrNull { it["type"]?.jsonPrimitive?.contentOrNull.let { t -> t == "video" || t == "gif" } }
        ?.get("url")?.jsonPrimitive?.contentOrNull
}

/** `local-processing`: the `tunnel[]` array of source URLs; take the first (best-effort). */
private fun localProcessingUrl(root: JsonObject): String? =
    (root["tunnel"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull

/**
 * Whether a resolved media URL points straight at a STATIC image file (a photo post, not a video).
 * `.gif` is deliberately excluded — it's animated and the video player plays it (cobalt also often
 * re-encodes gifs to mp4), and the picker path accepts `type == "gif"`.
 */
private fun isImageUrl(url: String): Boolean {
    val path = url.substringBefore('?').lowercase()
    return listOf(".jpg", ".jpeg", ".png", ".webp", ".heic").any { path.endsWith(it) }
}

/** A short human label for the source (the host, `www.` stripped), used as the "author" line. */
private fun hostLabel(url: String): String =
    runCatching { URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
