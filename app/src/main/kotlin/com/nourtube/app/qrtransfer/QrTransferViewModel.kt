package com.nourtube.app.qrtransfer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.browse.TakeoutSubscriptionsParser
import com.nourtube.app.feature.browse.encodeSubscriptionsExport
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** What is being sent: the app's own setup, or an arbitrary file the user picked. */
enum class TransferMode { Setup, File }

/** A payload ready to send. */
data class OutgoingPayload(val name: String, val bytes: ByteArray, val kind: PayloadKind) {
    override fun equals(other: Any?): Boolean =
        other is OutgoingPayload && name == other.name && kind == other.kind &&
            bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * (31 * name.hashCode() + kind.hashCode()) + bytes.contentHashCode()
}

/**
 * Backs QR transfer: builds what to send and applies what arrives.
 *
 * **Setup mode is the one that earns its place.** At the ~1.15× overhead a fountain stream needs, a
 * subscription list is a few kilobytes and lands in a second or two; a downloaded film is tens of
 * minutes of holding two phones still. Both modes exist because the owner asked for both, but the
 * size gap between them is the whole story of this feature and the UI says so.
 */
@HiltViewModel
class QrTransferViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val subscriptionsRepository: SubscriptionsRepository,
) : ViewModel() {

    private val _outgoing = MutableStateFlow<OutgoingPayload?>(null)
    val outgoing: StateFlow<OutgoingPayload?> = _outgoing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /**
     * The Wi-Fi fast path. When both devices are on one network the QR carries only a URL and the
     * bytes go over Wi-Fi at 5–30 MB/s, versus roughly 0.15 MB/s for streaming the file optically —
     * and the camera's job ends the moment it reads one small static code, so nothing has to be held
     * still. QR streaming stays as the fallback for when there is no shared network.
     */
    private val _wifiUrl = MutableStateFlow<String?>(null)
    val wifiUrl: StateFlow<String?> = _wifiUrl.asStateFlow()

    private val _wifiSentBytes = MutableStateFlow(0L)
    val wifiSentBytes: StateFlow<Long> = _wifiSentBytes.asStateFlow()

    private val _wifiDone = MutableStateFlow(false)
    val wifiDone: StateFlow<Boolean> = _wifiDone.asStateFlow()

    /**
     * How many people have taken the file so far.
     *
     * The code stays live for everyone who scans it, so "done" is not an end state here — this is
     * the number that actually tells the sender whether it is working and when everyone has it.
     */
    private val _wifiDownloads = MutableStateFlow(0)
    val wifiDownloads: StateFlow<Int> = _wifiDownloads.asStateFlow()

    private var server: WifiTransferServer? = null
    private var pollJob: kotlinx.coroutines.Job? = null

    /**
     * Serves [outgoing] over the local network and publishes the URL for the QR.
     *
     * Returns false when there is no usable Wi-Fi address, which is the caller's cue to fall back to
     * optical streaming rather than leave the user staring at nothing.
     */
    fun startWifiShare(): Boolean {
        val payload = _outgoing.value ?: return false
        stopWifiShare()
        val created = WifiTransferServer(payload.bytes, payload.name, payload.kind)
        val url = created.start(context)
        if (url == null) {
            _message.value = "Not on Wi-Fi — falling back to the slower camera transfer."
            return false
        }
        server = created
        _wifiUrl.value = url
        _wifiDone.value = false
        _wifiSentBytes.value = 0L
        _wifiDownloads.value = 0
        // Polls for as long as the code is on screen rather than stopping at the first completed
        // download -- with several recipients, the first one finishing is not the end of anything.
        pollJob = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(250)
                val active = server ?: break
                _wifiSentBytes.value = active.bytesSent
                _wifiDownloads.value = active.downloadCount
                _wifiDone.value = active.completed
            }
        }
        return true
    }

    fun stopWifiShare() {
        pollJob?.cancel()
        pollJob = null
        runCatching { server?.close() }
        server = null
        _wifiUrl.value = null
        _wifiSentBytes.value = 0L
        _wifiDone.value = false
        _wifiDownloads.value = 0
    }

    /** Scanned a transfer URL: pull the file over Wi-Fi instead of frame by frame. */
    fun downloadOverWifi(url: String, onProgress: (Long, Long) -> Unit, onDone: () -> Unit) {
        viewModelScope.launch {
            when (val result = WifiTransferClient.download(url, onProgress)) {
                is WifiDownload.Success -> {
                    onReceived(result.name, result.kind, result.payload)
                    onDone()
                }
                is WifiDownload.Failure -> {
                    _message.value = result.reason
                    onDone()
                }
            }
        }
    }

    override fun onCleared() {
        stopWifiShare()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun clearOutgoing() {
        _outgoing.value = null
    }

    /** Packages this phone's subscriptions as the setup payload, reusing the existing export format. */
    fun prepareSetupPayload() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val channels = subscriptionsRepository.subscriptions.first()
                if (channels.isEmpty()) {
                    _message.value = "You have no subscriptions to share yet."
                    return@launch
                }
                val json = withContext(Dispatchers.Default) { encodeSubscriptionsExport(channels) }
                _outgoing.value = OutgoingPayload(
                    name = "nourtube-setup.json",
                    bytes = json.toByteArray(Charsets.UTF_8),
                    kind = PayloadKind.Setup,
                )
            } finally {
                _busy.value = false
            }
        }
    }

    /**
     * Reads a picked file into memory to send.
     *
     * In memory on purpose: the fountain encoder needs random access to every block for every frame,
     * so streaming from disk would mean re-reading the file dozens of times per second. That caps
     * what is sensible to send — hence the size warning in the UI rather than a silent stall.
     */
    fun prepareFilePayload(uri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = queryDisplayName(uri) ?: "file.bin"
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (bytes == null) null else OutgoingPayload(name, bytes, PayloadKind.File)
                    }.getOrNull()
                }
                if (loaded == null) {
                    _message.value = "Couldn't read that file."
                } else {
                    _outgoing.value = loaded
                }
            } finally {
                _busy.value = false
            }
        }
    }

    /** Applies a received payload: setup gets imported, anything else is saved to Downloads. */
    fun onReceived(name: String, kind: PayloadKind, payload: ByteArray) {
        viewModelScope.launch {
            when (kind) {
                PayloadKind.Setup -> importSetup(payload)
                PayloadKind.File -> saveToDownloads(name, payload)
            }
        }
    }

    private suspend fun importSetup(payload: ByteArray) {
        val parsed = withContext(Dispatchers.Default) {
            runCatching { TakeoutSubscriptionsParser.parse(payload.toString(Charsets.UTF_8)) }
                .getOrDefault(emptyList())
        }
        if (parsed.isEmpty()) {
            _message.value = "That transfer didn't contain any subscriptions."
            return
        }
        val now = System.currentTimeMillis()
        val existing = subscriptionsRepository.subscriptions.first().map { it.channelId }.toMutableSet()
        var added = 0
        val channels = parsed.mapIndexed { index, subscription ->
            if (existing.add(subscription.channelId)) added++
            SubscribedChannel(
                channelId = subscription.channelId,
                name = subscription.name,
                avatarUrl = "",
                // Preserve file order in a list that sorts newest-first, matching the file importer.
                subscribedAtMillis = now - index,
            )
        }
        subscriptionsRepository.subscribeAll(channels)
        _message.value = "Added $added new subscriptions (${parsed.size} in the transfer)."
    }

    /**
     * Writes a received file to the public Downloads folder.
     *
     * MediaStore on Android 10+, a direct path below it — the same split the app's existing
     * downloader and screenshot saver use, so received files land where the user already looks.
     */
    private suspend fun saveToDownloads(name: String, payload: ByteArray) {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/NourTube")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { it.write(payload) } ?: return@runCatching false
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                    true
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "NourTube",
                    ).apply { mkdirs() }
                    File(dir, name).writeBytes(payload)
                    true
                }
            }.getOrDefault(false)
        }
        _message.value = if (ok) "Saved $name to Downloads/NourTube." else "Couldn't save $name."
    }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
}
