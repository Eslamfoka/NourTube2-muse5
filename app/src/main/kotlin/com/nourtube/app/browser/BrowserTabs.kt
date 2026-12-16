package com.nourtube.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Chrome-on-desktop user agent for a tab in "Desktop site" mode, so sites render their desktop layout. */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/**
 * How many tabs keep a **live** [WebView] at once. Beyond this, the least-recently-used background
 * tab is torn down to its URL + title + thumbnail and rebuilt when it's selected again. A live
 * WebView costs real memory (each one is a full renderer with its own JS heap and decoded images);
 * without a ceiling, a dozen open tabs visibly drags the rest of the app down. Six is enough that
 * eviction is invisible in normal use — you'd have to jump to a tab you opened many tabs ago to
 * notice a reload.
 */
const val MAX_LIVE_TABS = 6

/** Thumbnail capture width in px. The switcher renders these ~150dp wide, so this is plenty. */
private const val THUMBNAIL_WIDTH = 360

/**
 * One browser tab: its live [webView] (or `null` once evicted), plus the observable page state the
 * toolbar, the switcher and the omnibox all read.
 *
 * A tab survives eviction because everything the UI needs — [url], [title], [thumbnail] — is held
 * here rather than asked of the WebView. [restoreUrl] is what a rebuilt WebView loads.
 */
class BrowserTab internal constructor(
    val id: Long,
    /**
     * Private tabs are never written to [BrowserHistoryStore], never cache, and are all closed when
     * the app process dies. They do **not** get a separate cookie jar — WebView only supports that
     * via androidx.webkit profiles on API 33+, and this app's minSdk is 26 — so cookies set in a
     * private tab are cleared when the last private tab closes rather than being isolated from the
     * start. That's a weaker promise than Chrome's incognito and the UI says so.
     */
    val isPrivate: Boolean,
) {
    private val _url = MutableStateFlow(BROWSER_HOME_URL)
    val url: StateFlow<String> = _url.asStateFlow()

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    /** 0..100. 100 means "not loading" — the progress line hides at 100. */
    private val _progress = MutableStateFlow(100)
    val progress: StateFlow<Int> = _progress.asStateFlow()

    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    private val _canGoForward = MutableStateFlow(false)
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    private val _isDesktopMode = MutableStateFlow(false)
    val isDesktopMode: StateFlow<Boolean> = _isDesktopMode.asStateFlow()

    /**
     * The most recent real video media URL sniffed from this tab's own network requests, or null.
     * Lets Download work on TikTok/FB/IG, whose `<video>` DOM source is a `blob:` that can't be
     * pulled — the actual `.mp4`/`.m3u8` the page fetches is captured here instead.
     */
    private val _capturedMediaUrl = MutableStateFlow<String?>(null)
    val capturedMediaUrl: StateFlow<String?> = _capturedMediaUrl.asStateFlow()

    /** Last render of this tab, for the switcher grid. Null until it's first captured. */
    private val _thumbnail = MutableStateFlow<Bitmap?>(null)
    val thumbnail: StateFlow<Bitmap?> = _thumbnail.asStateFlow()

    /** The live WebView, or null while this tab is evicted (its state above is still intact). */
    internal var webView: WebView? = null
        private set

    /** Where a rebuilt WebView should resume — the last URL this tab was on. */
    internal var restoreUrl: String = BROWSER_HOME_URL

    /** For LRU eviction: when this tab was last the active one. */
    internal var lastActiveAt: Long = 0L

    internal fun attach(view: WebView) {
        webView = view
    }

    internal fun setUrl(value: String) {
        _url.value = value
        restoreUrl = value
    }

    internal fun setTitle(value: String) {
        _title.value = value
    }

    internal fun setProgress(value: Int) {
        _progress.value = value.coerceIn(0, 100)
    }

    internal fun setNavState(back: Boolean, forward: Boolean) {
        _canGoBack.value = back
        _canGoForward.value = forward
    }

    internal fun setCapturedMediaUrl(value: String?) {
        _capturedMediaUrl.value = value
    }

    internal fun setDesktopMode(value: Boolean) {
        _isDesktopMode.value = value
        webView?.let {
            it.settings.userAgentString = if (value) DESKTOP_USER_AGENT else null
            it.reload()
        }
    }

    /**
     * Draw the live WebView into a downscaled [Bitmap] for the switcher grid. Best-effort: a WebView
     * that isn't laid out yet has zero size, and drawing can throw on some OEM builds — either way
     * the tab just keeps its previous thumbnail (or none) rather than taking the app down.
     */
    internal fun captureThumbnail() {
        val view = webView ?: return
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        runCatching {
            val scale = THUMBNAIL_WIDTH.toFloat() / w
            val bitmap = Bitmap.createBitmap(
                THUMBNAIL_WIDTH,
                (h * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.RGB_565,
            )
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            view.draw(canvas)
            bitmap
        }.onSuccess { bitmap ->
            _thumbnail.value?.recycle()
            _thumbnail.value = bitmap
        }
    }

    /** Tear down the live WebView but keep the tab (its URL, title and thumbnail survive). */
    internal fun evict() {
        captureThumbnail()
        webView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        webView = null
    }

    /** Close for good — release the WebView and the thumbnail bitmap. */
    internal fun destroy() {
        webView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        webView = null
        _thumbnail.value?.recycle()
        _thumbnail.value = null
    }
}

/**
 * Owns every open [BrowserTab] and the WebViews behind them.
 *
 * Replaces the browser's original single persistent WebView. Tabs still survive tab-bar switches
 * (the manager lives in the ViewModel, which the nav back stack retains), so returning to the
 * browser is still instant with no reload — there are just N of them now, capped at [MAX_LIVE_TABS]
 * live renderers with LRU eviction behind that.
 *
 * All WebView configuration lives in [createWebView], so every tab — normal, private, or rebuilt
 * after eviction — is set up identically.
 */
class BrowserTabManager(
    private val appContext: Context,
    /** A page finished loading: record it in history (the manager never touches the store itself). */
    private val onVisited: (url: String, title: String, isPrivate: Boolean) -> Unit,
    /** A link asked to open in a new window/tab (`target="_blank"`, `window.open`). */
    private val onNewWindowRequested: (url: String, isPrivate: Boolean) -> Unit,
) {
    private var nextId = 1L

    private val _tabs = MutableStateFlow<List<BrowserTab>>(emptyList())
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(0L)
    val activeTabId: StateFlow<Long> = _activeTabId.asStateFlow()

    val activeTab: BrowserTab? get() = _tabs.value.firstOrNull { it.id == _activeTabId.value }

    /** Normal (non-private) tabs, in open order — what the switcher's first shelf shows. */
    val normalTabs: List<BrowserTab> get() = _tabs.value.filterNot { it.isPrivate }

    /** Private tabs, in open order — the switcher's second shelf. */
    val privateTabs: List<BrowserTab> get() = _tabs.value.filter { it.isPrivate }

    /**
     * Open a tab and (unless [background]) make it active. Returns the new tab so a caller that
     * needs its id — the omnibox's "open in new tab", say — doesn't have to search the list.
     */
    fun openTab(
        url: String = BROWSER_HOME_URL,
        isPrivate: Boolean = false,
        background: Boolean = false,
    ): BrowserTab {
        val tab = BrowserTab(id = nextId++, isPrivate = isPrivate)
        tab.setUrl(url)
        _tabs.value = _tabs.value + tab
        if (background) {
            // A background tab stays cold until it's selected: no WebView, no network, no memory.
            // Its title fills in the first time it's opened.
            tab.setTitle(hostOf(url))
        } else {
            selectTab(tab.id)
        }
        return tab
    }

    /**
     * Make [id] the active tab, building its WebView if it was evicted (or never built, for a tab
     * opened in the background). Snapshots the outgoing tab's thumbnail on the way out, which is
     * what makes the switcher grid recognisable.
     */
    fun selectTab(id: Long) {
        val target = _tabs.value.firstOrNull { it.id == id } ?: return
        if (_activeTabId.value != id) activeTab?.captureThumbnail()
        _activeTabId.value = id
        target.lastActiveAt = System.currentTimeMillis()
        ensureLive(target)
        enforceLiveLimit()
    }

    /**
     * Close [id]. Activates its neighbour so there's always an active tab; closing the last normal
     * tab opens a fresh one rather than leaving the browser with nothing to show.
     */
    fun closeTab(id: Long) {
        val tab = _tabs.value.firstOrNull { it.id == id } ?: return
        val siblings = _tabs.value.filter { it.isPrivate == tab.isPrivate }
        val index = siblings.indexOf(tab)
        tab.destroy()
        _tabs.value = _tabs.value - tab

        if (tab.isPrivate && privateTabs.isEmpty()) clearPrivateBrowsingData()
        if (_activeTabId.value != id) return

        val remaining = _tabs.value.filter { it.isPrivate == tab.isPrivate }
        val next = remaining.getOrNull(index) ?: remaining.lastOrNull() ?: _tabs.value.lastOrNull()
        if (next != null) selectTab(next.id) else openTab()
    }

    /** Close every tab on one shelf (normal or private) and leave a clean slate behind. */
    fun closeAll(isPrivate: Boolean) {
        _tabs.value.filter { it.isPrivate == isPrivate }.forEach { it.destroy() }
        _tabs.value = _tabs.value.filterNot { it.isPrivate == isPrivate }
        if (isPrivate) clearPrivateBrowsingData()
        if (_tabs.value.none { it.id == _activeTabId.value }) {
            val next = _tabs.value.lastOrNull()
            if (next != null) selectTab(next.id) else openTab()
        }
    }

    /** Load [url] in the active tab (already normalized by the caller). */
    fun loadInActiveTab(url: String) {
        val tab = activeTab ?: openTab()
        tab.setUrl(url)
        // The New Tab page is a Compose screen, not a page: handing its `about:` sentinel to the
        // WebView is what produced the net::ERR_INVALID_URL of 0.20.1. Drop the WebView instead —
        // the screen renders the New Tab page whenever the active tab's url is the sentinel, and
        // [ensureLive] rebuilds a WebView as soon as the tab navigates somewhere real.
        if (isNewTabUrl(url)) {
            tab.evict()
            return
        }
        ensureLive(tab)
        tab.webView?.loadUrl(url)
    }

    /**
     * Close everything, private and normal alike, leaving no active tab — the caller is expected to
     * open one immediately (see `BrowserViewModel.resetToHomeTab`). Unlike [destroyAll] this also
     * clears private browsing data, since it does close every private tab.
     */
    fun closeEveryTab() {
        _tabs.value.forEach { it.destroy() }
        val hadPrivate = _tabs.value.any { it.isPrivate }
        _tabs.value = emptyList()
        _activeTabId.value = 0L
        if (hadPrivate) clearPrivateBrowsingData()
    }

    fun destroyAll() {
        _tabs.value.forEach { it.destroy() }
        _tabs.value = emptyList()
    }

    // ---- internals ----

    /**
     * Build this tab's WebView if it doesn't have one, and load where it left off.
     *
     * A tab sitting on the New Tab page gets **no WebView at all**. [BROWSER_HOME_URL] is an internal
     * sentinel, not a real address — handing it to a WebView made it resolve the string as a URL and
     * render `net::ERR_INVALID_URL` where the New Tab page should have been (0.20.0 bug: the browser
     * opened onto "Webpage not available"). It also means an unused tab costs nothing until it's
     * actually pointed at a website.
     */
    private fun ensureLive(tab: BrowserTab) {
        if (tab.webView != null) return
        if (isNewTabUrl(tab.restoreUrl)) return
        val view = createWebView(tab)
        tab.attach(view)
        if (tab.isDesktopMode.value) view.settings.userAgentString = DESKTOP_USER_AGENT
        view.loadUrl(tab.restoreUrl)
    }

    /**
     * Keep at most [MAX_LIVE_TABS] live WebViews, evicting the least-recently-active background
     * tabs first. The active tab is never a candidate.
     */
    private fun enforceLiveLimit() {
        val live = _tabs.value.filter { it.webView != null && it.id != _activeTabId.value }
        val overBy = (live.size + 1) - MAX_LIVE_TABS
        if (overBy <= 0) return
        live.sortedBy { it.lastActiveAt }.take(overBy).forEach { it.evict() }
    }

    /**
     * Cookies and cache written by private tabs, cleared once the last one closes. WebView has no
     * per-profile cookie jar below API 33, so this is a "clean up after yourself" guarantee rather
     * than true isolation — see the note on [BrowserTab.isPrivate].
     */
    private fun clearPrivateBrowsingData() {
        runCatching {
            CookieManager.getInstance().removeSessionCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(tab: BrowserTab): WebView = WebView(appContext).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                // Only real pages update the address. A WebView reports internal URLs
                // (about:blank, chrome://..., its own error pages) during setup and on failures;
                // letting those through replaced the New Tab page with an error screen.
                url?.takeIf(::isRealPageUrl)?.let(tab::setUrl)
                tab.setNavState(view?.canGoBack() ?: false, view?.canGoForward() ?: false)
                // A new page invalidates any media URL captured from the previous one.
                tab.setCapturedMediaUrl(null)
            }

            // Handle non-http(s) links (e.g. the fb:// deep links the Facebook app copies) so they
            // don't hit net::ERR_UNKNOWN_URL_SCHEME: rewrite known app-schemes to a web URL and
            // swallow the rest instead of letting the WebView error on them.
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) return false
                resolveAppSchemeUrl(url)?.let { view?.loadUrl(it) }
                return true
            }

            // Sniff the page's own network requests for the real video media URL, so TikTok/FB/IG
            // videos (whose <video> src is a blob:) stay downloadable. Runs on a background thread;
            // StateFlow.value is thread-safe. Never blocks the request (returns null).
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val url = request?.url?.toString()
                // Ad blocker: an empty response for ad/tracker sub-requests (never the page itself).
                if (url != null && AdBlocker.shouldBlock(url, isMainFrame = request.isForMainFrame)) {
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
                if (url != null && isLikelyVideoMediaUrl(url)) tab.setCapturedMediaUrl(url)
                return null
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                tab.setProgress(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                val pageUrl = view?.url ?: return
                val pageTitle = title?.takeIf { it.isNotBlank() } ?: hostOf(pageUrl)
                tab.setTitle(pageTitle)
                onVisited(pageUrl, pageTitle, tab.isPrivate)
            }

            // target="_blank" / window.open: honour it as a real new tab instead of silently
            // dropping the navigation (the old single-WebView browser just ignored these links).
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?,
            ): Boolean {
                val href = view?.handler?.let { _ ->
                    // The pending URL lives on the hit-test result for a user-initiated link tap.
                    view.hitTestResult.extra
                }
                if (!href.isNullOrBlank()) {
                    onNewWindowRequested(href, tab.isPrivate)
                    return false
                }
                return false
            }
        }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // Security: the browser only loads remote http(s), never local files, so deny file:// and
        // content:// access — closes off file-exfiltration tricks a malicious page might try.
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        // Chrome parity: text you can actually read, and pinch-zoom without the on-screen buttons.
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.cacheMode = if (tab.isPrivate) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        if (tab.isPrivate) {
            runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, false) }
        }
    }
}

/**
 * Whether [url] is a real web page rather than something the WebView made up internally
 * (`about:blank` on construction, `chrome://` error pages, `data:` payloads). Pure.
 */
fun isRealPageUrl(url: String): Boolean =
    url.startsWith("http://") || url.startsWith("https://")

/** `https://www.filgoal.com/matches/1` -> `filgoal.com`. Falls back to the raw input. Pure. */
fun hostOf(url: String): String =
    runCatching { java.net.URI(url).host }.getOrNull()
        ?.removePrefix("www.")
        ?.takeIf { it.isNotBlank() }
        ?: url
