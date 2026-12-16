package com.nourtube.app.browser

import android.content.Context
import android.webkit.CookieManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.record.ScreenRecordController
import com.nourtube.app.vpn.VpnCountry
import com.nourtube.app.vpn.VpnManager
import com.nourtube.app.vpn.VpnServerApi
import com.nourtube.app.vpn.VpnServerConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where a brand-new tab lands: NourTube's own New Tab page, not somebody else's search engine. */
const val BROWSER_HOME_URL = "about:nourtube-newtab"

/** True when [url] is the internal New Tab page rather than a real web page. */
fun isNewTabUrl(url: String): Boolean = url == BROWSER_HOME_URL || url.isBlank()

/**
 * "Has the app been launched since the browser last opened?" — the one bit behind v1.9.2's
 * **one fresh tab on restart** (owner: the browser was coming back with every tab from last time).
 *
 * Tabs are held in memory by [BrowserTabManager], which lives on [BrowserViewModel], which the
 * bottom nav's saved back stack keeps alive for the whole app session. That's deliberate — leaving
 * the browser and coming back must not reload anything — but it also meant a stack of old tabs
 * greeted the owner every time they reopened the app without the process having actually died.
 *
 * A process singleton rather than persisted state: it only has to outlive one ViewModel, and if the
 * process *did* die there are no tabs to restore anyway. Starts `true` so the first browser open in
 * a new process counts as fresh.
 */
object BrowserSession {
    private var freshLaunch = true

    /** Called from `MainActivity.onCreate` on a real launch (not a configuration change). */
    fun markFreshLaunch() {
        freshLaunch = true
    }

    /** Returns whether this is the first browser open since the app launched, and clears the flag. */
    fun consumeFreshLaunch(): Boolean = freshLaunch.also { freshLaunch = false }
}

/** What the browser is showing right now — the page, the tab grid, or the omnibox's suggestions. */
enum class BrowserMode { PAGE, TABS, OMNIBOX }

/** SharedPreferences key of the browser's ad-blocker switch. */
private const val KEY_AD_BLOCK = "adBlock"

/**
 * Backs the Browser tab. Owns a [BrowserTabManager] (many tabs, each with its own WebView) rather
 * than the single persistent WebView this used to hold, plus the omnibox, bookmarks, top sites,
 * find-in-page and the browser's VPN controls.
 *
 * The manager and every WebView it holds live for as long as this ViewModel does, which the bottom
 * nav's saved back stack keeps alive across tab switches — so leaving and returning to the browser
 * is still instant and reloads nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BrowserViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val historyStore: BrowserHistoryStore,
    private val bookmarksStore: BrowserBookmarksStore,
    private val externalVideoRegistry: ExternalVideoRegistry,
    private val vpnManager: VpnManager,
    private val vpnServerApi: VpnServerApi,
    private val iptvDownloadManager: com.nourtube.app.iptv.IptvDownloadManager,
    screenRecordController: ScreenRecordController,
) : ViewModel() {

    // Explicit type: the onNewWindowRequested lambda refers back to `tabManager`, which the compiler
    // can't resolve while it's still inferring this property's type.
    val tabManager: BrowserTabManager = BrowserTabManager(
        appContext = appContext,
        onVisited = { url, title, isPrivate -> recordVisit(url, title, isPrivate) },
        onNewWindowRequested = { url, isPrivate ->
            tabManager.openTab(url = url, isPrivate = isPrivate, background = false)
        },
    )

    init {
        // Start with exactly one tab, on the owner's site (the browser's home).
        tabManager.openTab(OWNER_SITE_URL)
        // This IS the fresh state [onBrowserOpened] would otherwise reset to, so swallow the flag —
        // a brand-new ViewModel means the process was killed and there is nothing stale to clear.
        BrowserSession.consumeFreshLaunch()
    }

    // ---- tabs ----

    val tabs: StateFlow<List<BrowserTab>> = tabManager.tabs
    val activeTabId: StateFlow<Long> = tabManager.activeTabId

    private val activeTabFlow = combine(tabs, activeTabId) { list, id -> list.firstOrNull { it.id == id } }

    /** The active tab's current URL — what the omnibox shows when it isn't being edited. */
    val currentUrl: StateFlow<String> = activeTabFlow
        .flatMapLatest { it?.url ?: flowOf(BROWSER_HOME_URL) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BROWSER_HOME_URL)

    val currentTitle: StateFlow<String> = activeTabFlow
        .flatMapLatest { it?.title ?: flowOf("") }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** 0..100; 100 means idle. Drives the gold→red loading line under the toolbar. */
    val loadProgress: StateFlow<Int> = activeTabFlow
        .flatMapLatest { it?.progress ?: flowOf(100) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 100)

    val canGoBack: StateFlow<Boolean> = activeTabFlow
        .flatMapLatest { it?.canGoBack ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val canGoForward: StateFlow<Boolean> = activeTabFlow
        .flatMapLatest { it?.canGoForward ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val isDesktopMode: StateFlow<Boolean> = activeTabFlow
        .flatMapLatest { it?.isDesktopMode ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val capturedMediaUrl: StateFlow<String?> = activeTabFlow
        .flatMapLatest { it?.capturedMediaUrl ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Whether the active tab is a private one — drives the gold chrome and the "no history" note. */
    val isPrivate: StateFlow<Boolean> = activeTabFlow
        .flatMapLatest { flowOf(it?.isPrivate ?: false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The active tab is on NourTube's own New Tab page rather than a website. */
    val isOnNewTabPage: StateFlow<Boolean> = currentUrl
        .flatMapLatest { flowOf(isNewTabUrl(it)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun selectTab(id: Long) {
        tabManager.selectTab(id)
        _mode.value = BrowserMode.PAGE
    }

    fun closeTab(id: Long) = tabManager.closeTab(id)

    fun closeAllTabs(isPrivate: Boolean) = tabManager.closeAll(isPrivate)

    /**
     * Open a new tab. A background tab bumps the counter without leaving the current page.
     *
     * Lands on NourTube's New Tab page (omnibox + top-site tiles), NOT the owner's site — v1.9.2,
     * owner request: "the user must be able to open NEW tabs to browse other sites". The owner's
     * site stays the browser's *home*: it's what the browser opens on, what the Home button loads,
     * and the first tile on the New Tab page.
     */
    fun newTab(url: String = BROWSER_HOME_URL, isPrivate: Boolean = false, background: Boolean = false) {
        tabManager.openTab(url, isPrivate, background)
        if (!background) {
            _mode.value = BrowserMode.PAGE
            _omniboxText.value = ""
        }
    }

    /**
     * Called every time the Browser screen is entered. On the first entry after an app launch it
     * throws away whatever was open and starts again on one fresh home tab (owner request); on
     * every later entry within the same session it does nothing, so switching to another bottom-nav
     * tab and back keeps the page you were reading. See [BrowserSession].
     */
    fun onBrowserOpened() {
        if (BrowserSession.consumeFreshLaunch()) resetToHomeTab()
    }

    /** Close every tab (private included) and open one on the owner's site. */
    fun resetToHomeTab() {
        tabManager.closeEveryTab()
        tabManager.openTab(OWNER_SITE_URL)
        _omniboxText.value = ""
        _mode.value = BrowserMode.PAGE
    }

    /** Home: the owner's site. */
    fun goHome() {
        tabManager.loadInActiveTab(OWNER_SITE_URL)
        _omniboxText.value = ""
        _mode.value = BrowserMode.PAGE
    }

    // ---- navigation ----

    private val _mode = MutableStateFlow(BrowserMode.PAGE)
    val mode: StateFlow<BrowserMode> = _mode.asStateFlow()

    fun showTabs() {
        tabManager.activeTab?.captureThumbnail()
        _mode.value = BrowserMode.TABS
    }

    fun showPage() {
        _mode.value = BrowserMode.PAGE
    }

    /**
     * Focus the omnibox: seed it with the real URL (Chrome shows the host when idle and the full,
     * editable URL when you tap it) and switch to the suggestion list.
     */
    fun focusOmnibox() {
        _omniboxText.value = currentUrl.value.takeUnless(::isNewTabUrl).orEmpty()
        _mode.value = BrowserMode.OMNIBOX
    }

    /** Leave the omnibox without navigating — the page you were on is untouched. */
    fun dismissOmnibox() {
        _omniboxText.value = ""
        _mode.value = BrowserMode.PAGE
    }

    fun goBack() {
        val tab = tabManager.activeTab ?: return
        tab.webView?.takeIf { it.canGoBack() }?.goBack()
    }

    fun goForward() {
        val tab = tabManager.activeTab ?: return
        tab.webView?.takeIf { it.canGoForward() }?.goForward()
    }

    /** Reload the active tab — the reload button and the pull-to-refresh gesture both land here. */
    fun reload() {
        tabManager.activeTab?.webView?.reload()
    }

    fun stopLoading() {
        tabManager.activeTab?.webView?.stopLoading()
    }

    /** Load [raw] in the active tab, normalizing search terms / bare hosts / app-scheme links first. */
    fun loadUrl(raw: String) {
        if (isNewTabUrl(raw)) {
            // The New Tab page (omnibox + tiles). Until v1.9.2 this quietly redirected to the
            // owner's site, which left no way to reach a blank tab at all; "home is the owner's
            // site" now lives in [goHome] and in what the browser opens on.
            tabManager.loadInActiveTab(BROWSER_HOME_URL)
            _mode.value = BrowserMode.PAGE
            return
        }
        val url = normalizeBrowserInput(raw)
        if (url.isEmpty()) return
        tabManager.loadInActiveTab(url)
        _omniboxText.value = ""
        _mode.value = BrowserMode.PAGE
    }

    fun toggleDesktopMode() {
        val tab = tabManager.activeTab ?: return
        tab.setDesktopMode(!tab.isDesktopMode.value)
    }

    // ---- omnibox ----

    private val _omniboxText = MutableStateFlow("")
    val omniboxText: StateFlow<String> = _omniboxText.asStateFlow()

    private val _clipboardText = MutableStateFlow<String?>(null)

    fun onOmniboxTextChanged(text: String) {
        _omniboxText.value = text
    }

    /** The UI hands the clipboard in (reading it is an Activity-scoped concern, not a ViewModel one). */
    fun onClipboardAvailable(text: String?) {
        _clipboardText.value = text
    }

    fun submitOmnibox() = loadUrl(_omniboxText.value)

    /**
     * Live omnibox suggestions, merged from history, bookmarks, open tabs and the clipboard by the
     * pure [buildOmniboxSuggestions]. Recomputed on every keystroke — all in-memory, no network.
     */
    val suggestions: StateFlow<List<OmniboxSuggestion>> =
        combine(_omniboxText, history(), bookmarks(), tabs, _clipboardText) { query, hist, marks, openTabs, clip ->
            buildOmniboxSuggestions(
                query = query,
                history = hist,
                bookmarks = marks,
                openTabs = openTabs.map { OpenTabSummary(it.id, it.url.value, it.title.value) },
                clipboard = clip,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- find in page ----

    private val _findQuery = MutableStateFlow<String?>(null)
    /** Non-null while the find bar is open; the string is the current query. */
    val findQuery: StateFlow<String?> = _findQuery.asStateFlow()

    private val _findMatches = MutableStateFlow(0 to 0)
    /** `current to total` for the find bar's counter (1-based current, 0 when there are no hits). */
    val findMatches: StateFlow<Pair<Int, Int>> = _findMatches.asStateFlow()

    fun openFindInPage() {
        _findQuery.value = ""
        _findMatches.value = 0 to 0
    }

    fun closeFindInPage() {
        tabManager.activeTab?.webView?.clearMatches()
        _findQuery.value = null
        _findMatches.value = 0 to 0
    }

    fun onFindQueryChanged(query: String) {
        _findQuery.value = query
        val view = tabManager.activeTab?.webView ?: return
        if (query.isBlank()) {
            view.clearMatches()
            _findMatches.value = 0 to 0
        } else {
            view.findAllAsync(query)
        }
    }

    fun findNext(forward: Boolean) {
        tabManager.activeTab?.webView?.findNext(forward)
    }

    /** Reported by the WebView's `FindListener`, which the screen installs on the active tab. */
    fun onFindResults(activeMatchOrdinal: Int, numberOfMatches: Int) {
        _findMatches.value = (if (numberOfMatches == 0) 0 else activeMatchOrdinal + 1) to numberOfMatches
    }

    // ---- history, bookmarks, top sites ----

    private fun history() = historyStore.history

    private fun bookmarks() = bookmarksStore.bookmarks

    val historyEntries: StateFlow<List<BrowserHistoryEntry>> = historyStore.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarkEntries: StateFlow<List<BrowserBookmark>> = bookmarksStore.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** New Tab page tiles: the user's most-visited hosts, or the built-in set on a fresh install. */
    val topSites: StateFlow<List<TopSite>> = bookmarksStore.topSites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), defaultTopSites())

    /** Whether the active tab's page is bookmarked — drives the filled/outline bookmark icon. */
    val isCurrentPageBookmarked: StateFlow<Boolean> =
        combine(currentUrl, bookmarkEntries) { url, marks -> marks.any { it.url == url } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private fun recordVisit(url: String, title: String, isPrivate: Boolean) {
        if (isPrivate || url.isBlank() || isNewTabUrl(url)) return
        viewModelScope.launch {
            historyStore.record(url, title)
            bookmarksStore.recordVisit(url, title)
        }
    }

    fun toggleBookmark() {
        val url = currentUrl.value
        if (isNewTabUrl(url)) return
        val title = currentTitle.value.ifBlank { hostOf(url) }
        viewModelScope.launch {
            if (isCurrentPageBookmarked.value) bookmarksStore.removeBookmark(url)
            else bookmarksStore.addBookmark(url, title)
        }
    }

    fun removeBookmark(url: String) {
        viewModelScope.launch { bookmarksStore.removeBookmark(url) }
    }

    fun pinTopSite(url: String) {
        viewModelScope.launch { bookmarksStore.pinSite(url) }
    }

    fun unpinTopSite(url: String) {
        viewModelScope.launch { bookmarksStore.unpinSite(url) }
    }

    fun hideTopSite(url: String) {
        viewModelScope.launch { bookmarksStore.hideSite(url) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyStore.clear()
            bookmarksStore.clearTopSites()
        }
    }

    /**
     * "Clear browsing data" — and it now clears **all** of it.
     *
     * In 0.21.0 this only wiped cookies and the WebView cache, while history and the New Tab page's
     * tiles were cleared by a *different* action buried in the bookmarks sheet. So a site the owner
     * had visited stayed on the home page after they cleared everything they could find, which is
     * exactly the complaint. One action, everything gone:
     *
     * cookies · cache · form data · each tab's back/forward history · browsing history · top-site
     * tiles and pins.
     *
     * Sites the user explicitly removed stay removed (see [BrowserBookmarksStore.clearTopSites]).
     */
    // ---- Ad blocker ----

    private val browserPrefs = appContext.getSharedPreferences("nourtube_browser_prefs", Context.MODE_PRIVATE)
    private val _adBlockEnabled = MutableStateFlow(browserPrefs.getBoolean(KEY_AD_BLOCK, true))

    /** On by default: it only blocks known ad/tracker networks, never the page. */
    val adBlockEnabled: StateFlow<Boolean> = _adBlockEnabled.asStateFlow()

    init {
        AdBlocker.enabled = _adBlockEnabled.value
    }

    fun toggleAdBlock() {
        val next = !_adBlockEnabled.value
        _adBlockEnabled.value = next
        AdBlocker.enabled = next
        browserPrefs.edit().putBoolean(KEY_AD_BLOCK, next).apply()
        // Reload so the page drops (or gets back) the ads it already loaded.
        tabManager.activeTab?.webView?.reload()
    }

    fun clearBrowsingData() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        tabs.value.forEach { tab ->
            tab.webView?.apply {
                clearCache(true)
                clearFormData()
                // Without this the site is still reachable with Back, which doesn't read as "cleared".
                clearHistory()
            }
        }
        viewModelScope.launch {
            historyStore.clear()
            bookmarksStore.clearTopSites()
        }
    }

    // ---- video capture ----

    /**
     * Registers a raw video [url] grabbed from the current page and returns the synthetic id to open
     * in the player (raw-URL player path) — the player then gets its full feature set off that URL
     * (play, download, clip, screenshot, enqueue) via the normal StreamResolver flow.
     */
    fun registerExternal(url: String, title: String): String = externalVideoRegistry.register(url, title)

    /** Download a detected direct video [url] straight to the gallery (Movies/NourTubeDownloads). */
    fun downloadDetectedVideo(url: String, title: String) {
        iptvDownloadManager.enqueueDirectDownload(url, title.ifBlank { "NourTube Download" })
    }

    /** Whether a screen recording is in progress (shared with the player's "Record screen"). */
    val isScreenRecording: StateFlow<Boolean> = screenRecordController.isRecording

    // ---- VPN ----

    val vpnState = vpnManager.state
    val vpnStatusMessage = vpnManager.statusMessage
    val vpnSelectedServer = vpnManager.selectedServer
    val isVpnEngineAvailable: Boolean = vpnManager.isEngineAvailable

    /** OpenVPN's own log tail — the VPN sheet's "why didn't it connect?" section. */
    val vpnConnectionLog: StateFlow<List<String>> = vpnManager.connectionLog

    private val _vpnCountries = MutableStateFlow<List<VpnCountry>>(emptyList())
    val vpnCountries: StateFlow<List<VpnCountry>> = _vpnCountries.asStateFlow()

    private val _isLoadingVpnServers = MutableStateFlow(false)
    val isLoadingVpnServers: StateFlow<Boolean> = _isLoadingVpnServers.asStateFlow()

    private val _vpnLoadError = MutableStateFlow<String?>(null)
    /** Why the server list is empty, when it is — so the sheet can say something better than nothing. */
    val vpnLoadError: StateFlow<String?> = _vpnLoadError.asStateFlow()

    fun loadVpnServers(forceRefresh: Boolean = false) {
        if (_isLoadingVpnServers.value) return
        // Already have the list from this session's cache — don't flash a spinner over it.
        if (!forceRefresh && _vpnCountries.value.isNotEmpty()) return
        viewModelScope.launch {
            _isLoadingVpnServers.value = true
            _vpnLoadError.value = null
            val result = vpnServerApi.fetchServers(forceRefresh)
            _vpnCountries.value = result.countries
            _vpnLoadError.value = result.error
            _isLoadingVpnServers.value = false
        }
    }

    fun connectVpn(server: VpnServerConfig) = vpnManager.connect(server)

    fun disconnectVpn() = vpnManager.disconnect()

    override fun onCleared() {
        tabManager.destroyAll()
    }
}
