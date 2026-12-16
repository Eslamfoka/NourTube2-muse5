package com.nourtube.app.feature.downloads.ytdlp

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One link download, kept across pauses. [key] is stable for the job's whole life. [workId] changes
 * on each resume, because a resume is a new WorkManager request. The worker's temp folder is named
 * after [key], so yt-dlp's `.part` file survives the pause and the download continues where it stopped.
 */
data class LinkJob(
    val key: String,
    val sourceUrl: String,
    val title: String,
    val formatSelector: String,
    val audioOnly: Boolean,
    val infoJsonPath: String?,
    val estimatedBytes: Long?,
    val workId: String,
    val paused: Boolean = false,
    /** Content URI of the saved file (MediaStore or the chosen folder), once finished. */
    val savedUri: String? = null,
    /** Sent to the server as the User-Agent (IPTV portals require their player's). */
    val userAgent: String? = null,
)

/** Persists [LinkJob]s in SharedPreferences, as one JSON array. */
@Singleton
class LinkJobStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _jobs = MutableStateFlow(decodeLinkJobs(prefs.getString(KEY, null)).associateBy { it.key })
    val jobs: StateFlow<Map<String, LinkJob>> = _jobs.asStateFlow()

    fun get(key: String): LinkJob? = _jobs.value[key]
    fun byWorkId(workId: String): LinkJob? = _jobs.value.values.firstOrNull { it.workId == workId }

    fun upsert(job: LinkJob) = save { it + (job.key to job) }
    fun remove(key: String) = save { it - key }
    fun update(key: String, change: (LinkJob) -> LinkJob) = save { map -> map[key]?.let { map + (key to change(it)) } ?: map }

    @Synchronized
    private fun save(change: (Map<String, LinkJob>) -> Map<String, LinkJob>) {
        _jobs.update(change)
        prefs.edit().putString(KEY, encodeLinkJobs(_jobs.value.values)).apply()
    }

    private companion object {
        const val PREFS = "nourtube_link_jobs"
        const val KEY = "jobs"
    }
}

private val json = Json { ignoreUnknownKeys = true }

/** Pure, so a corrupt or old preference can be tested to load as "no jobs" instead of crashing. */
fun encodeLinkJobs(jobs: Collection<LinkJob>): String = buildJsonArray {
    jobs.forEach { j ->
        add(
            buildJsonObject {
                put("key", j.key)
                put("url", j.sourceUrl)
                put("title", j.title)
                put("format", j.formatSelector)
                put("audio", j.audioOnly)
                j.infoJsonPath?.let { put("info", it) }
                j.estimatedBytes?.let { put("bytes", it) }
                put("work", j.workId)
                put("paused", j.paused)
                j.savedUri?.let { put("saved", it) }
                j.userAgent?.let { put("ua", it) }
            },
        )
    }
}.toString()

fun decodeLinkJobs(text: String?): List<LinkJob> {
    if (text.isNullOrBlank()) return emptyList()
    val array = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val o = element as? JsonObject ?: return@mapNotNull null
        LinkJob(
            key = o.s("key") ?: return@mapNotNull null,
            sourceUrl = o.s("url") ?: return@mapNotNull null,
            title = o.s("title").orEmpty(),
            formatSelector = o.s("format") ?: return@mapNotNull null,
            audioOnly = (o["audio"] as? JsonPrimitive)?.booleanOrNull ?: false,
            infoJsonPath = o.s("info"),
            estimatedBytes = (o["bytes"] as? JsonPrimitive)?.longOrNull,
            workId = o.s("work") ?: return@mapNotNull null,
            paused = (o["paused"] as? JsonPrimitive)?.booleanOrNull ?: false,
            savedUri = o.s("saved"),
            userAgent = o.s("ua"),
        )
    }
}

private fun JsonObject.s(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
