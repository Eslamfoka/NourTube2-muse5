package com.nourtube.app.phonemedia

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.PlayQueue
import com.nourtube.app.R
import com.nourtube.app.core.model.Video
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the On this phone screen shows. */
data class PhoneMediaUiState(
    val hasAccess: Boolean = false,
    val isLoading: Boolean = true,
    val filter: PhoneMediaFilter = PhoneMediaFilter.All,
    val query: String = "",
    /** The open folder's path, or null on the folder list. */
    val openFolderPath: String? = null,
    val folders: List<PhoneMediaFolder> = emptyList(),
    /** The open folder's files, or the search results while searching. */
    val files: List<PhoneMediaItem> = emptyList(),
) {
    val isSearching: Boolean get() = query.isNotBlank()
    val openFolder: PhoneMediaFolder? get() = folders.firstOrNull { it.path == openFolderPath }
}

/**
 * Library › On this phone (v1.16.0), and the "Open with NourTube" entry.
 *
 * Every phone file reaches the player exactly as a WhatsApp status does: registered under a stable
 * `ext_` id ([PhoneMediaStore], which also remembers it across restarts), then opened on the normal
 * player route. That is why background play, lock-screen controls, popup, speed, cast and the
 * mixed queue all work for these files with no player change.
 */
@HiltViewModel
class PhoneMediaViewModel @Inject constructor(
    // Wrapped in the app language by AppLocale -- the folder-less "channel" label is read by the user.
    @ApplicationContext private val context: Context,
    private val repository: PhoneMediaRepository,
    private val store: PhoneMediaStore,
    private val playQueue: PlayQueue,
) : ViewModel() {

    private val allItems = MutableStateFlow<List<PhoneMediaItem>>(emptyList())
    private val controls = MutableStateFlow(PhoneMediaUiState())

    val uiState: StateFlow<PhoneMediaUiState> = combine(allItems, controls) { items, c ->
        val visible = items.filteredBy(c.filter)
        val folders = groupIntoFolders(visible)
        val files = when {
            c.query.isNotBlank() -> searchPhoneMedia(visible, c.query)
            c.openFolderPath != null -> folders.firstOrNull { it.path == c.openFolderPath }?.items.orEmpty()
            else -> emptyList()
        }
        c.copy(folders = folders, files = files)
    }.flowOn(Dispatchers.Default) // grouping/sorting thousands of files must not run on Main
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PhoneMediaUiState())

    init {
        refresh()
    }

    /** Re-reads access and the file list -- also called when returning from the settings screen. */
    fun refresh() {
        viewModelScope.launch {
            val access = repository.hasAccess()
            controls.value = controls.value.copy(hasAccess = access, isLoading = access && allItems.value.isEmpty())
            allItems.value = if (access) repository.loadAll() else emptyList()
            controls.value = controls.value.copy(isLoading = false)
        }
    }

    val usesSettingsScreenForAccess: Boolean get() = repository.usesSettingsScreenForAccess
    fun allFilesAccessIntent(): Intent = repository.allFilesAccessIntent()

    fun setQuery(query: String) { controls.value = controls.value.copy(query = query) }
    fun setFilter(filter: PhoneMediaFilter) { controls.value = controls.value.copy(filter = filter) }
    fun openFolder(path: String) { controls.value = controls.value.copy(openFolderPath = path) }

    /** Handles back: leaves search first, then the open folder. False when there is nothing to close. */
    fun back(): Boolean {
        val c = controls.value
        controls.value = when {
            c.query.isNotEmpty() -> c.copy(query = "")
            c.openFolderPath != null -> c.copy(openFolderPath = null)
            else -> return false
        }
        return true
    }

    suspend fun thumbnail(item: PhoneMediaItem): Bitmap? = repository.thumbnail(item)

    /** Registers [item] and returns the id to open on the player route. */
    fun playerIdFor(item: PhoneMediaItem): String = store.register(item.uri, item.title, item.isAudio)

    fun addToQueue(item: PhoneMediaItem) = playQueue.add(item.toVideo())

    fun playNext(item: PhoneMediaItem) = playQueue.addNext(item.toVideo())

    /**
     * "Play all" / "Shuffle" on a folder: the first file opens in the player, the rest replace the
     * queue, so they play one after another -- screen locked included.
     */
    fun playAll(items: List<PhoneMediaItem>, shuffle: Boolean): String? {
        val ordered = if (shuffle) items.shuffled() else items
        if (ordered.isEmpty()) return null
        val ids = store.registerAll(ordered.map { PhoneMediaEntry(it.uri, it.title, it.isAudio) })
        playQueue.replaceWith(ordered.drop(1).zip(ids.drop(1)) { item, id -> item.toVideo(id) })
        return ids.first()
    }

    private fun PhoneMediaItem.toVideo(id: String = store.register(uri, title, isAudio)): Video = Video(
        id = id,
        title = title,
        channelName = folderName.ifBlank { context.getString(R.string.phone_media_title) },
        thumbnailUrl = "",
        durationSeconds = (durationMs / 1000L).toInt(),
        uploadedAtMillis = modifiedAtMillis.takeIf { it > 0L },
    )
}

/** A phone file another app handed to NourTube, with the intent flags that carry its read grant. */
data class IncomingMediaRequest(val uri: Uri, val flags: Int, val mimeType: String? = null)

/**
 * "Open with NourTube" from another app. Separate from [PhoneMediaViewModel] because it lives at
 * the app scaffold, and that one scans the whole phone the moment it is created.
 */
@HiltViewModel
class PhoneMediaOpenViewModel @Inject constructor(
    private val repository: PhoneMediaRepository,
    private val store: PhoneMediaStore,
) : ViewModel() {
    /** Returns the id to open on the player route. */
    suspend fun openIncoming(request: IncomingMediaRequest): String {
        val incoming = repository.prepareIncoming(request.uri, request.flags, request.mimeType)
        return store.register(incoming.playUri, incoming.title, incoming.isAudio)
    }
}
