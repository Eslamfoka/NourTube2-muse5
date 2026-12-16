package com.nourtube.app.feature.downloads.favorites

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.ytdlp.extractFirstUrl
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpFailure
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A saved link. [options] is empty until the background read finishes ([state] READY). */
data class FavoriteItem(
    val id: String,
    val url: String,
    val title: String?,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val site: String?,
    val options: List<QualityOption>,
    val state: State,
    val failure: YtDlpFailure? = null,
    val addedAt: Long,
) {
    enum class State { PROCESSING, READY, FAILED }

    /** What the Analyze/download code needs. No info JSON: yt-dlp re-reads the link at download time. */
    fun toMedia(): AnalyzedMedia = AnalyzedMedia(url, title ?: url, thumbnailUrl, durationSeconds, null, site, options, null)
}

enum class AddResult { ADDED, ALREADY, INVALID }

/** Favorites: "save this link now, download it later". */
interface Favorites {
    val items: StateFlow<List<FavoriteItem>>

    /** From the share sheet: saves the link at once and reads it in the background. */
    fun addUrl(text: String): AddResult

    /** From the Analyze screen, already read. Returns false when the link was already saved. */
    fun addAnalyzed(media: AnalyzedMedia): Boolean
    fun retry(id: String)
    fun remove(id: String)
    fun removeAll()
}

@Singleton
class FavoriteRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : Favorites {
    private val prefs = context.getSharedPreferences("nourtube_link_favorites", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(decodeFavorites(prefs.getString(KEY, null)))
    override val items: StateFlow<List<FavoriteItem>> = _items.asStateFlow()

    override fun addUrl(text: String): AddResult {
        val url = extractFirstUrl(text) ?: return AddResult.INVALID
        if (findByUrl(url) != null) return AddResult.ALREADY
        val item = FavoriteItem(
            id = UUID.randomUUID().toString(), url = url, title = null, thumbnailUrl = null, durationSeconds = null,
            site = null, options = emptyList(), state = FavoriteItem.State.PROCESSING, addedAt = System.currentTimeMillis(),
        )
        save { listOf(item) + it }
        startRead(item)
        return AddResult.ADDED
    }

    override fun addAnalyzed(media: AnalyzedMedia): Boolean {
        if (findByUrl(media.sourceUrl) != null) return false
        save { listOf(media.toFavorite(UUID.randomUUID().toString(), System.currentTimeMillis())) + it }
        return true
    }

    override fun retry(id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        update(id) { it.copy(state = FavoriteItem.State.PROCESSING, failure = null) }
        startRead(item)
    }

    override fun remove(id: String) = save { list -> list.filterNot { it.id == id } }

    override fun removeAll() = save { emptyList() }

    /** Called by [FavoriteReadWorker]. */
    internal fun complete(id: String, media: AnalyzedMedia) =
        update(id) { media.toFavorite(it.id, it.addedAt).copy(url = it.url) }

    internal fun fail(id: String, failure: YtDlpFailure) =
        update(id) { it.copy(state = FavoriteItem.State.FAILED, failure = failure) }

    internal fun get(id: String): FavoriteItem? = _items.value.firstOrNull { it.id == id }

    private fun findByUrl(url: String) = _items.value.firstOrNull { sameLink(it.url, url) }

    private fun startRead(item: FavoriteItem) {
        val request = OneTimeWorkRequestBuilder<FavoriteReadWorker>()
            .setInputData(workDataOf(FavoriteReadWorker.KEY_ID to item.id, FavoriteReadWorker.KEY_URL to item.url))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("favorite-${item.id}", ExistingWorkPolicy.REPLACE, request)
    }

    private fun update(id: String, change: (FavoriteItem) -> FavoriteItem) =
        save { list -> list.map { if (it.id == id) change(it) else it } }

    @Synchronized
    private fun save(change: (List<FavoriteItem>) -> List<FavoriteItem>) {
        _items.value = change(_items.value)
        prefs.edit().putString(KEY, encodeFavorites(_items.value)).apply()
    }

    private companion object {
        const val KEY = "items"
    }
}

private fun AnalyzedMedia.toFavorite(id: String, addedAt: Long) = FavoriteItem(
    id = id, url = sourceUrl, title = title, thumbnailUrl = thumbnailUrl, durationSeconds = durationSeconds,
    site = site, options = options, state = FavoriteItem.State.READY, addedAt = addedAt,
)

/** The same link even if one copy has a trailing slash, different case in the host, or share tracking (`si=`, `igsh=`). */
fun sameLink(a: String, b: String): Boolean = normalizeLink(a) == normalizeLink(b)

private val TRACKING_PARAMS = setOf("si", "igsh", "igshid", "feature", "utm_source", "utm_medium", "utm_campaign", "mibextid", "t")

internal fun normalizeLink(url: String): String {
    val noFragment = url.substringBefore('#')
    val base = noFragment.substringBefore('?').trimEnd('/')
    val scheme = base.substringBefore("://", "").lowercase()
    val rest = base.substringAfter("://")
    val host = rest.substringBefore('/').lowercase().removePrefix("www.").removePrefix("m.")
    val path = rest.substringAfter('/', "")
    val query = noFragment.substringAfter('?', "").split('&')
        .filter { it.isNotEmpty() && it.substringBefore('=').lowercase() !in TRACKING_PARAMS }
        .sorted().joinToString("&")
    return "$scheme://$host/$path" + if (query.isNotEmpty()) "?$query" else ""
}

private val json = Json { ignoreUnknownKeys = true }

fun encodeFavorites(items: List<FavoriteItem>): String = buildJsonArray {
    items.forEach { f ->
        add(
            buildJsonObject {
                put("id", f.id); put("url", f.url)
                f.title?.let { put("title", it) }
                f.thumbnailUrl?.let { put("thumb", it) }
                f.durationSeconds?.let { put("dur", it) }
                f.site?.let { put("site", it) }
                put("state", f.state.name)
                f.failure?.let { put("fail", it.name) }
                put("added", f.addedAt)
                putJsonArray("opts") {
                    f.options.forEach { o ->
                        add(
                            buildJsonObject {
                                put("kind", o.kind.name); put("label", o.label); put("sel", o.formatSelector); put("ext", o.extension)
                                o.estimatedBytes?.let { put("bytes", it) }
                                o.height?.let { put("h", it) }
                            },
                        )
                    }
                }
            },
        )
    }
}.toString()

fun decodeFavorites(text: String?): List<FavoriteItem> {
    if (text.isNullOrBlank()) return emptyList()
    val array = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val state = runCatching { FavoriteItem.State.valueOf(o.s("state")!!) }.getOrNull() ?: return@mapNotNull null
        val opts = (o["opts"] as? JsonArray).orEmpty().mapNotNull { oe ->
            val q = oe as? JsonObject ?: return@mapNotNull null
            QualityOption(
                kind = runCatching { QualityOption.Kind.valueOf(q.s("kind")!!) }.getOrNull() ?: return@mapNotNull null,
                label = q.s("label") ?: return@mapNotNull null,
                formatSelector = q.s("sel") ?: return@mapNotNull null,
                extension = q.s("ext") ?: "mp4",
                estimatedBytes = (q["bytes"] as? JsonPrimitive)?.longOrNull,
                height = (q["h"] as? JsonPrimitive)?.intOrNull,
            )
        }
        FavoriteItem(
            id = o.s("id") ?: return@mapNotNull null,
            url = o.s("url") ?: return@mapNotNull null,
            title = o.s("title"),
            thumbnailUrl = o.s("thumb"),
            durationSeconds = (o["dur"] as? JsonPrimitive)?.longOrNull,
            site = o.s("site"),
            options = opts,
            state = state,
            failure = o.s("fail")?.let { n -> YtDlpFailure.entries.firstOrNull { it.name == n } },
            addedAt = (o["added"] as? JsonPrimitive)?.longOrNull ?: 0L,
        )
    }
}

private fun JsonObject.s(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

@Module
@InstallIn(SingletonComponent::class)
abstract class FavoritesModule {
    @Binds
    @Singleton
    abstract fun bindFavorites(impl: FavoriteRepository): Favorites
}
