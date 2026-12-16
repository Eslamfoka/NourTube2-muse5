package com.nourtube.app.feature.downloads.ytdlp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.extractor.api.YoutubeDownloadProbe
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpEngine
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Screen state for "paste a link → pick a quality → download". */
data class AnalyzeUiState(
    val input: String = "",
    val phase: Phase = Phase.Idle,
    val updatingEngine: Boolean = false,
) {
    sealed interface Phase {
        data object Idle : Phase
        data object Analyzing : Phase
        data class Ready(val media: AnalyzedMedia) : Phase
        data class Error(val failure: YtDlpFailure, val detail: String?) : Phase
    }
}

/** One-off events the screen shows as a snackbar. */
sealed interface AnalyzeEvent {
    /** [key] lets the snackbar's Cancel undo a wrong tap. */
    data class DownloadStarted(val label: String, val key: String) : AnalyzeEvent
    data class EngineUpdated(val version: String?) : AnalyzeEvent
    data object EngineUpdateFailed : AnalyzeEvent
    data object FavoriteAdded : AnalyzeEvent
    data object FavoriteAlready : AnalyzeEvent
}

@HiltViewModel
class AnalyzeLinkViewModel @Inject constructor(
    private val engine: YtDlpEngine,
    private val downloads: LinkDownloadQueue,
    youtube: YoutubeDownloadProbe,
    private val favorites: com.nourtube.app.feature.downloads.favorites.Favorites,
) : ViewModel() {

    private val analyzer = LinkAnalyzer(engine, youtube)

    private val _state = MutableStateFlow(AnalyzeUiState())
    val state: StateFlow<AnalyzeUiState> = _state.asStateFlow()

    private val _events = Channel<AnalyzeEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** Lets the screen say "Updating the engine…" rather than a silent minute of "Checking the link…". */
    val engineUpdating: StateFlow<Boolean> = engine.updating

    private var analyzeJob: Job? = null
    private var lastAnalyzedUrl: String? = null

    init {
        // Unpack Python + FFmpeg while the user is still pasting, so the first analyze is quicker.
        viewModelScope.launch { runCatching { engine.ensureReady() } }
    }

    fun onInputChange(text: String) = _state.update { it.copy(input = text) }

    /** Entry from a share/paste: fill the field and analyze straight away. Repeated calls with the same link are ignored. */
    fun analyzeShared(text: String) {
        val url = extractFirstUrl(text) ?: text
        // Skip only when this exact link is already being read or already showing its qualities.
        // Comparing with the text box instead (as before) skipped a link the user had typed but
        // never checked, and one whose last check failed (seen with the floating bubble).
        val phase = _state.value.phase
        val busyOrShown = phase is AnalyzeUiState.Phase.Analyzing || phase is AnalyzeUiState.Phase.Ready
        if (url == lastAnalyzedUrl && busyOrShown) return
        _state.update { it.copy(input = url) }
        analyze()
    }

    fun analyze() {
        val url = extractFirstUrl(_state.value.input)
        if (url == null) {
            _state.update { it.copy(phase = AnalyzeUiState.Phase.Error(YtDlpFailure.UNSUPPORTED_URL, null)) }
            return
        }
        analyzeJob?.cancel()
        lastAnalyzedUrl = url
        _state.update { it.copy(input = url, phase = AnalyzeUiState.Phase.Analyzing) }
        analyzeJob = viewModelScope.launch {
            val phase = try {
                AnalyzeUiState.Phase.Ready(analyzer.analyze(url))
            } catch (e: YtDlpException) {
                AnalyzeUiState.Phase.Error(e.failure, e.detail)
            }
            _state.update { it.copy(phase = phase) }
        }
    }

    fun download(option: QualityOption) {
        val media = (_state.value.phase as? AnalyzeUiState.Phase.Ready)?.media ?: return
        val key = downloads.enqueue(media, option)
        _events.trySend(AnalyzeEvent.DownloadStarted(option.label, key))
    }

    /** "Add to favorites" on the Analyze screen: saves the link with the qualities already read. */
    fun addToFavorites() {
        val media = (_state.value.phase as? AnalyzeUiState.Phase.Ready)?.media ?: return
        val added = favorites.addAnalyzed(media)
        _events.trySend(if (added) AnalyzeEvent.FavoriteAdded else AnalyzeEvent.FavoriteAlready)
    }

    /** Undo from the "Download started" snackbar: stops the job and deletes its partial file. */
    fun cancelDownload(key: String) = downloads.cancel(key)

    /** Sites change. A newer yt-dlp is usually the fix, so the error card offers this. */
    fun updateEngine() {
        if (_state.value.updatingEngine) return
        _state.update { it.copy(updatingEngine = true) }
        viewModelScope.launch {
            val event = try {
                AnalyzeEvent.EngineUpdated(engine.update())
            } catch (e: YtDlpException) {
                AnalyzeEvent.EngineUpdateFailed
            }
            _state.update { it.copy(updatingEngine = false) }
            _events.trySend(event)
        }
    }

    fun clear() {
        analyzeJob?.cancel()
        _state.value = AnalyzeUiState()
    }
}

private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

/** The first http(s) link inside shared or pasted text. Share sheets wrap links in extra words. */
fun extractFirstUrl(text: String): String? = URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')
