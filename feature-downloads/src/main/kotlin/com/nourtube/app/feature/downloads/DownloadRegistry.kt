package com.nourtube.app.feature.downloads

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What kind of thing a download is — drives the label in the Download Manager (Round 21). */
enum class DownloadKind { VIDEO, AUDIO, STREAM, FILE }

/** One remembered download: the WorkManager job [workId] plus display info. */
data class DownloadEntry(
    val workId: String,
    val title: String,
    val kind: DownloadKind,
    val createdAt: Long,
)

/**
 * Round 21: a persistent registry of every download the app has started, across ALL paths —
 * YouTube video/audio ([WorkManagerDownloadManager]), IPTV VOD + external/resolver files
 * ([com.nourtube.app.iptv.WorkManagerIptvDownloadManager]). It only stores the WorkManager job id +
 * display info; live status/progress is read back off WorkManager by [DownloadManagerViewModel], so
 * there's no second source of truth to keep in sync.
 *
 * [record]/[remove] are non-suspending so download-enqueue call sites (which are synchronous) can
 * record without a coroutine. Backed by SharedPreferences (no new dependency in this module).
 */
interface DownloadRegistry {
    /** All remembered downloads, newest first. */
    val entries: Flow<List<DownloadEntry>>
    fun record(workId: UUID, title: String, kind: DownloadKind)
    fun remove(workId: String)

    /** A resumed link download is a new WorkManager request: keep its row (title, kind, position), new id. */
    fun replaceWorkId(oldWorkId: String, newWorkId: UUID)
}

@Singleton
class SharedPrefsDownloadRegistry @Inject constructor(
    @ApplicationContext context: Context,
) : DownloadRegistry {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _entries = MutableStateFlow(load())
    override val entries: Flow<List<DownloadEntry>> = _entries.asStateFlow()

    override fun record(workId: UUID, title: String, kind: DownloadKind) {
        val entry = DownloadEntry(workId.toString(), title, kind, System.currentTimeMillis())
        // De-dupe by workId, newest first, capped.
        val next = (listOf(entry) + _entries.value.filterNot { it.workId == entry.workId }).take(CAP)
        _entries.value = next
        persist(next)
    }

    override fun replaceWorkId(oldWorkId: String, newWorkId: UUID) {
        val next = _entries.value.map { if (it.workId == oldWorkId) it.copy(workId = newWorkId.toString()) else it }
        _entries.value = next
        persist(next)
    }

    override fun remove(workId: String) {
        val next = _entries.value.filterNot { it.workId == workId }
        _entries.value = next
        persist(next)
    }

    // One record per line; fields split by '|'. The title is Base64-encoded so it can never contain
    // a '|' or newline; the other fields (UUID / enum name / digits) are delimiter-free by nature.
    // Malformed records are skipped rather than failing the whole load.
    private fun load(): List<DownloadEntry> =
        prefs.getString(KEY, "").orEmpty()
            .split("\n").filter { it.isNotBlank() }
            .mapNotNull { record ->
                val parts = record.split("|")
                if (parts.size != 4) return@mapNotNull null
                val kind = runCatching { DownloadKind.valueOf(parts[2]) }.getOrNull() ?: return@mapNotNull null
                val title = runCatching { String(Base64.getDecoder().decode(parts[1]), Charsets.UTF_8) }.getOrDefault("")
                DownloadEntry(parts[0], title, kind, parts[3].toLongOrNull() ?: 0L)
            }
            .sortedByDescending { it.createdAt }

    private fun persist(list: List<DownloadEntry>) {
        val encoded = list.joinToString("\n") { entry ->
            val encodedTitle = Base64.getEncoder().encodeToString(entry.title.toByteArray(Charsets.UTF_8))
            "${entry.workId}|$encodedTitle|${entry.kind.name}|${entry.createdAt}"
        }
        prefs.edit().putString(KEY, encoded).apply()
    }

    private companion object {
        const val PREFS = "nourtube_download_registry"
        const val KEY = "downloads"
        const val CAP = 300
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadRegistryModule {
    @Binds
    @Singleton
    abstract fun bindDownloadRegistry(impl: SharedPrefsDownloadRegistry): DownloadRegistry
}
