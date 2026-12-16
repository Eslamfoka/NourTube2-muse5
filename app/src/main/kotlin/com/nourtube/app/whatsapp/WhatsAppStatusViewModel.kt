package com.nourtube.app.whatsapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nourtube.app.R

/** A pending share: the copied, shareable URI and the MIME type to advertise. */
data class WhatsAppShareRequest(val uri: Uri, val mimeType: String)

/**
 * Drives the WhatsApp saver: which app and which folder is being browsed, whether access has been
 * granted for it, what's in it, and the outcome of a save.
 */
@HiltViewModel
class WhatsAppStatusViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: WhatsAppMediaRepository,
) : ViewModel() {

    private val textStore = CapturedTextStore(context)

    /** Text statuses captured off-screen by the accessibility service, newest first, live-updating. */
    val capturedTexts: StateFlow<List<CapturedText>> =
        textStore.flow().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Whether the text-capture accessibility service is switched on in system settings. */
    private val _textCaptureEnabled = MutableStateFlow(false)
    val textCaptureEnabled: StateFlow<Boolean> = _textCaptureEnabled.asStateFlow()

    /** False on Plus/Shared, which don't declare the capture service — the Text tab is hidden. */
    val textCaptureAvailable: Boolean = WhatsAppStatusAccessibilityService.isDeclared(context)

    /** Full-screen preview: the index into [items] currently shown, or null when closed. */
    private val _previewIndex = MutableStateFlow<Int?>(null)
    val previewIndex: StateFlow<Int?> = _previewIndex.asStateFlow()

    /** One-shot share intent for the screen to launch, then clear via [shareHandled]. */
    private val _shareRequest = MutableStateFlow<WhatsAppShareRequest?>(null)
    val shareRequest: StateFlow<WhatsAppShareRequest?> = _shareRequest.asStateFlow()

    private val _source = MutableStateFlow(WhatsAppSource.Standard)
    val source: StateFlow<WhatsAppSource> = _source.asStateFlow()

    private val _folderKind = MutableStateFlow(WhatsAppFolderKind.Statuses)
    val folderKind: StateFlow<WhatsAppFolderKind> = _folderKind.asStateFlow()

    private val _items = MutableStateFlow<List<WhatsAppMediaItem>>(emptyList())
    val items: StateFlow<List<WhatsAppMediaItem>> = _items.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /** False until the user grants the folder — the screen shows the explain-and-grant state. */
    private val _hasAccess = MutableStateFlow(false)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    /** Ids currently being copied, so their tiles can show progress and ignore repeat taps. */
    private val _saving = MutableStateFlow<Set<Uri>>(emptySet())
    val saving: StateFlow<Set<Uri>> = _saving.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** One-shot user-facing result; the screen shows it and calls [messageShown]. */
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
    }

    fun selectSource(source: WhatsAppSource) {
        if (_source.value == source) return
        _source.value = source
        refresh()
    }

    fun selectFolder(kind: WhatsAppFolderKind) {
        if (_folderKind.value == kind) return
        _folderKind.value = kind
        refresh()
    }

    /**
     * The folders the current selection reads. Statuses is one folder; chat media is two (video and
     * images), listed together and re-sorted by date so the grid reads as one timeline.
     */
    private fun currentFolders(): List<String> = when (_folderKind.value) {
        WhatsAppFolderKind.Statuses -> listOf(_source.value.statusesPath)
        WhatsAppFolderKind.ChatMedia -> _source.value.chatFolders
        WhatsAppFolderKind.Text -> emptyList() // text statuses aren't files — nothing to list here
    }

    /** The folder the picker should open at — the first of the current selection. */
    fun folderToGrant(): String = currentFolders().first()

    fun pickerIntent(): Intent = repository.folderPickerIntent(folderToGrant())

    /** True once the app holds All-files access — then no folder picking is needed at all. */
    fun hasAllFilesAccess(): Boolean = repository.hasAllFilesAccess()

    /** The system settings screen for granting All-files access. */
    fun allFilesAccessIntent(): Intent = repository.allFilesAccessIntent()

    fun refresh() {
        // The Text tab reads captured statuses, not a folder — no storage access needed. Re-check
        // whether the capture service is on (the user may have just toggled it in system settings).
        if (_folderKind.value == WhatsAppFolderKind.Text) {
            _isLoading.value = false
            _hasAccess.value = true
            _textCaptureEnabled.value = WhatsAppStatusAccessibilityService.isEnabled(context)
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            val folders = currentFolders()
            // Chat media spans two folders; access to either is enough to show something.
            _hasAccess.value = folders.any { repository.hasAccessTo(it) }
            _items.value = if (_hasAccess.value) {
                folders.flatMap { repository.listMedia(it) }.sortedByDescending { it.lastModifiedMillis }
            } else {
                emptyList()
            }
            _isLoading.value = false
        }
    }

    /** The user came back from the system folder picker. */
    fun onFolderPicked(treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            val granted = repository.rememberGrant(treeUri)
            if (granted == null) {
                _message.value = context.getString(R.string.wa_folder_unreadable)
                return@launch
            }
            val wanted = folderToGrant()
            if (!grantCovers(granted, wanted)) {
                // Better to say which folder is needed than to show an empty grid and let the user
                // conclude they have no statuses.
                _message.value = context.getString(R.string.wa_wrong_folder, granted, wanted)
            }
            refresh()
        }
    }

    fun save(item: WhatsAppMediaItem) {
        if (item.uri in _saving.value) return
        viewModelScope.launch {
            _saving.value = _saving.value + item.uri
            _message.value = when (val outcome = repository.save(item)) {
                is SaveOutcome.Saved -> context.getString(R.string.wa_saved_to_gallery)
                is SaveOutcome.Failed -> outcome.reason
            }
            _saving.value = _saving.value - item.uri
        }
    }

    /** Save everything currently listed, reporting one summary rather than a toast per file. */
    fun saveAll() {
        val toSave = _items.value
        if (toSave.isEmpty()) return
        viewModelScope.launch {
            _saving.value = _saving.value + toSave.map { it.uri }
            var saved = 0
            var failed = 0
            toSave.forEach { item ->
                when (repository.save(item)) {
                    is SaveOutcome.Saved -> saved++
                    is SaveOutcome.Failed -> failed++
                }
                _saving.value = _saving.value - item.uri
            }
            _message.value = buildString {
                append(context.getString(R.string.wa_saved_count, saved))
                if (failed > 0) append(context.getString(R.string.wa_saved_failed_suffix, failed))
            }
        }
    }

    // --- Full-screen preview: open one to review it before deciding to download or share. ---

    fun openPreview(item: WhatsAppMediaItem) {
        val idx = _items.value.indexOfFirst { it.uri == item.uri }
        if (idx >= 0) _previewIndex.value = idx
    }

    fun closePreview() {
        _previewIndex.value = null
    }

    // --- Share: copy the status through our FileProvider, then hand the URI to the screen. ---

    fun share(item: WhatsAppMediaItem) {
        viewModelScope.launch {
            val uri = repository.shareUri(item)
            if (uri == null) {
                _message.value = context.getString(R.string.wa_share_failed)
            } else {
                _shareRequest.value = WhatsAppShareRequest(uri, repository.shareMimeType(item))
            }
        }
    }

    fun shareHandled() {
        _shareRequest.value = null
    }

    // --- Text statuses (captured by the accessibility service). ---

    /** The system Accessibility settings screen, where the capture service is turned on or off. */
    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun deleteText(id: Long) {
        textStore.delete(id)
    }

    fun clearTexts() {
        textStore.clear()
    }

    /** Surface a one-shot message (e.g. "Copied to clipboard") through the usual snackbar channel. */
    fun notify(text: String) {
        _message.value = text
    }

    fun messageShown() {
        _message.value = null
    }
}
