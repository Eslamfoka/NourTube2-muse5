package com.nourtube.app.nourtv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvCredentialStore
import com.nourtube.app.iptv.xtreamM3uUrl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.nourtube.app.R

/** Which top-level Nour TV tab is showing (Yacine's LIVE TV / LIVE EVENT). */
enum class NourTvTab { LiveTv, LiveEvent }

/** The channel pane's state for the currently open section. */
sealed interface NourTvChannelsState {
    data object Loading : NourTvChannelsState
    data class Content(val channels: List<IptvChannel>) : NourTvChannelsState
    data class Error(val message: String) : NourTvChannelsState
}

/** Special section ids for the two local walls (not playlists). */
const val NOUR_TV_FAVORITES_ID = "__favorites__"
const val NOUR_TV_RECENTS_ID = "__recents__"

/**
 * Backs the Nour TV tab (Round 16, reshaped to Yacine's structure in Round 17): a flat category
 * list (built-in free playlists + the user's own) → a channel grid → the existing IPTV player;
 * plus a LIVE EVENT tab of today's football fixtures. No login anywhere.
 */
@HiltViewModel
class NourTvViewModel @Inject constructor(
    // The Application context, wrapped in the user's chosen language by AppLocale — this ViewModel
    // produces user-visible text (the two local section names, the load-failure messages, the
    // import toast), and a ViewModel has no other way to reach a translated string.
    @ApplicationContext private val context: Context,
    private val repository: NourTvRepository,
    private val store: NourTvStore,
    private val customStore: NourTvCustomStore,
    private val eventsRepository: NourTvEventsRepository,
    private val credentialStore: IptvCredentialStore,
) : ViewModel() {

    private val _tab = MutableStateFlow(NourTvTab.LiveTv)
    val tab: StateFlow<NourTvTab> = _tab.asStateFlow()

    /** A one-shot toast message (import result), consumed by the screen. */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    fun consumeToast() { _toast.value = null }

    /** The user's own added playlists, reactive. */
    val customSections: StateFlow<List<NourTvSection>> = customStore.sections
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val builtInSections: List<NourTvSection> = repository.builtInSections

    val favoriteUrls: StateFlow<Set<String>> = store.favoriteUrls
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val favorites: StateFlow<List<IptvChannel>> = store.favorites
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recents: StateFlow<List<IptvChannel>> = store.recents
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The open section's id, or null while on the category list. */
    private val _openSectionId = MutableStateFlow<String?>(null)
    val openSectionId: StateFlow<String?> = _openSectionId.asStateFlow()

    private val _channelsState = MutableStateFlow<NourTvChannelsState>(NourTvChannelsState.Loading)
    val channelsState: StateFlow<NourTvChannelsState> = _channelsState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** LIVE EVENT tab: today's football matches. */
    private val _eventsState = MutableStateFlow<NourTvEventsState>(NourTvEventsState.Loading)
    val eventsState: StateFlow<NourTvEventsState> = _eventsState.asStateFlow()

    private var loadJob: Job? = null
    private var eventsLoaded = false

    fun selectTab(tab: NourTvTab) {
        _tab.value = tab
        if (tab == NourTvTab.LiveEvent && !eventsLoaded) loadEvents()
    }

    fun openSection(sectionId: String) {
        _openSectionId.value = sectionId
        load(sectionId, force = false)
    }

    /**
     * Round 18: tapping a LIVE EVENT match jumps to the LIVE TV Sports section so the user can pick
     * a channel to watch it on. The free schedule doesn't say which channel airs a match (and free
     * lists don't carry beIN anyway), so this is the honest link: "here are your sports channels".
     * Falls back to the first available section if the built-in sports id ever changes.
     */
    fun openSportsFromEvent() {
        _tab.value = NourTvTab.LiveTv
        val sportsId = builtInSections.firstOrNull { it.id == "sports" }?.id
            ?: builtInSections.firstOrNull()?.id
            ?: return
        openSection(sportsId)
    }

    fun closeSection() {
        loadJob?.cancel()
        _openSectionId.value = null
    }

    fun refresh() {
        val id = _openSectionId.value ?: return
        _isRefreshing.value = true
        load(id, force = true)
    }

    fun retry() {
        val id = _openSectionId.value ?: return
        load(id, force = true)
    }

    fun sectionName(sectionId: String): String = when (sectionId) {
        NOUR_TV_FAVORITES_ID -> context.getString(R.string.nourtv_favorites)
        NOUR_TV_RECENTS_ID -> context.getString(R.string.nourtv_recently_watched)
        else -> (builtInSections + customSections.value).firstOrNull { it.id == sectionId }?.name.orEmpty()
    }

    private fun urlForSection(sectionId: String): String? =
        (builtInSections + customSections.value).firstOrNull { it.id == sectionId }?.playlistUrl

    private fun load(sectionId: String, force: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // Local walls are instant store reads — no network.
            if (sectionId == NOUR_TV_FAVORITES_ID || sectionId == NOUR_TV_RECENTS_ID) {
                val flow = if (sectionId == NOUR_TV_FAVORITES_ID) store.favorites else store.recents
                flow.collect { list ->
                    _isRefreshing.value = false
                    _channelsState.value = NourTvChannelsState.Content(list)
                }
                return@launch
            }
            val url = urlForSection(sectionId)
            if (url == null) {
                _isRefreshing.value = false
                _channelsState.value =
                    NourTvChannelsState.Error(context.getString(R.string.nourtv_list_gone))
                return@launch
            }
            if (!force) _channelsState.value = NourTvChannelsState.Loading
            val channels = runCatching { repository.channels(url, force) }.getOrDefault(emptyList())
            _isRefreshing.value = false
            _channelsState.value = if (channels.isEmpty()) {
                NourTvChannelsState.Error(
                    context.getString(R.string.nourtv_load_failed),
                )
            } else {
                NourTvChannelsState.Content(channels)
            }
        }
    }

    fun addCustomPlaylist(name: String, url: String) {
        viewModelScope.launch { customStore.add(name, url) }
    }

    /**
     * Round 18 one-tap import: pulls the user's OWN IPTV subscription (their saved Xtream login,
     * e.g. nv2egy) into Nour TV as a playlist, so their real beIN/sports lineup shows up without
     * typing a URL. No login stored → tells them to sign in on the Live TV tab first. This is the
     * legitimate path to premium channels: the user's paid portal, not a pirate backend.
     */
    fun importFromSubscription() {
        viewModelScope.launch {
            val creds = credentialStore.credentials.first()
            if (creds == null) {
                _toast.value = context.getString(R.string.nourtv_sign_in_first)
                return@launch
            }
            val // The portal USERNAME is the provider's; only the words around it are ours.
                label = context.getString(R.string.nourtv_my_subscription, creds.username)
            customStore.add(label, xtreamM3uUrl(creds))
            selectTab(NourTvTab.LiveTv)
            _toast.value = "Imported your subscription. Open \"$label\" to watch your channels."
        }
    }

    fun removeCustomPlaylist(sectionId: String) {
        viewModelScope.launch { customStore.remove(sectionId) }
    }

    fun toggleFavorite(channel: IptvChannel) {
        viewModelScope.launch { store.toggleFavorite(channel) }
    }

    /** Remember the channel on the Recents wall; called when the user opens it in the player. */
    fun recordWatched(channel: IptvChannel) {
        viewModelScope.launch { store.recordWatched(channel) }
    }

    fun loadEvents() {
        eventsLoaded = true
        _eventsState.value = NourTvEventsState.Loading
        viewModelScope.launch {
            val events = runCatching { eventsRepository.todayFootball() }.getOrDefault(emptyList())
            _eventsState.value = if (events.isEmpty()) {
                NourTvEventsState.Empty
            } else {
                NourTvEventsState.Content(events)
            }
        }
    }
}
