package com.nourtube.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** A TikTok video with a no-watermark playable MP4 URL. */
data class TikTokVideo(val id: String, val title: String, val playUrl: String, val cover: String?, val author: String)

/**
 * TikTok feed via the public **tikwm** resolver — the same source the Android app uses (TikTok's own
 * site blocks anonymous scraping, so a resolver that returns a clean MP4 is the reliable path). Feed
 * and search; each item carries a directly-playable URL. Best-effort — empty if every mirror is down.
 */
object TikTok {
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private val hosts = listOf("https://www.tikwm.com", "https://tikwm.com")

    // feed/list needs a region; without it tikwm returns {"code":-1,"msg":"region empty"}.
    suspend fun trending(): List<TikTokVideo> = list("/api/feed/list?region=US&count=30")

    suspend fun search(query: String): List<TikTokVideo> =
        list("/api/feed/search?keywords=${enc(query)}&count=30")

    private suspend fun list(path: String): List<TikTokVideo> = withContext(Dispatchers.IO) {
        for (host in hosts) {
            val body = runCatching {
                http.newCall(Request.Builder().url(host + path).build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else null
                }
            }.getOrNull()
            if (body != null) {
                val parsed = parse(body, host)
                if (parsed.isNotEmpty()) return@withContext parsed
            }
        }
        emptyList()
    }

    private fun parse(json: String, host: String): List<TikTokVideo> = runCatching {
        val root = JSONObject(json)
        if (root.optInt("code", -1) != 0) return@runCatching emptyList()
        // search returns data.videos (object); feed/list returns data as a bare array.
        val arr: JSONArray = when (val data = root.opt("data")) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("videos") ?: return@runCatching emptyList()
            else -> return@runCatching emptyList()
        }
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val play = listOf("hdplay", "play", "wmplay")
                .firstNotNullOfOrNull { key -> o.optString(key).takeIf { it.isNotBlank() } } ?: return@mapNotNull null
            val author = o.optJSONObject("author")
                ?.let { it.optString("unique_id").ifBlank { it.optString("nickname") } }.orEmpty()
            val cover = o.optString("cover").ifBlank { o.optString("origin_cover") }.takeIf { it.isNotBlank() }
            TikTokVideo(
                id = o.optString("video_id").ifBlank { o.optString("id") }.ifBlank { "tt-$i" },
                title = o.optString("title"),
                playUrl = play.absolute(host),
                cover = cover?.absolute(host),
                author = author,
            )
        }
    }.getOrDefault(emptyList())

    private fun String.absolute(host: String): String = if (startsWith("http")) this else host + this
    private fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")
}
