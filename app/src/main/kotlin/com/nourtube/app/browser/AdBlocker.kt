package com.nourtube.app.browser

/**
 * The browser's ad blocker. It blocks sub-requests (scripts, frames, images, pixels) to well-known
 * ad and tracker networks. It never blocks the page itself, and it leaves login and payment
 * domains alone (no connect.facebook.net, no accounts.google.com), so sites keep working.
 *
 * A compact, hand-picked host list rather than a full EasyList. The common ad networks are where
 * most ads, pop-unders and redirects come from, and matching a few dozen suffixes costs nothing per
 * request.
 *
 * [enabled] is read from WebView's network thread in `shouldInterceptRequest`, hence @Volatile.
 * [BrowserViewModel] restores it from the saved setting.
 */
object AdBlocker {
    @Volatile
    var enabled: Boolean = false

    /** True when [url] should get an empty response instead of loading. */
    fun shouldBlock(url: String, isMainFrame: Boolean): Boolean {
        if (!enabled || isMainFrame) return false
        val host = hostOf(url) ?: return false
        return isAdHost(host) || isAdPath(url)
    }

    /**
     * Banner files on a site's own domain ("/ads/banner.gif", "/pagead/…"). Whole path segments
     * only, so "/uploads/" or "/downloads/" never match.
     */
    fun isAdPath(url: String): Boolean {
        val path = url.substringAfter("://").substringAfter('/', "").substringBefore('?').lowercase()
        if (path.isEmpty()) return false
        val segments = path.split('/')
        return segments.dropLast(1).any { it in AD_PATH_SEGMENTS } ||
            AD_FILE_PATTERN.containsMatchIn(segments.last())
    }

    private val AD_PATH_SEGMENTS = setOf("ads", "adserver", "adservers", "banners", "pagead", "advert", "adverts", "advertisement", "adframe", "popunder")
    private val AD_FILE_PATTERN = Regex("""^(ad|ads|advert|banner)[_-]?(banner|\d+x\d+|top|side|leaderboard|skyscraper)?\.(gif|jpe?g|png|swf|js)$""")

    fun isAdHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return AD_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    private fun hostOf(url: String): String? =
        Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://([^/:?#@]+)""").find(url)?.groupValues?.get(1)

    private val AD_HOSTS = listOf(
        // Google ad serving (not google.com, youtube.com or googlevideo.com)
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "googletagservices.com", "imasdk.googleapis.com",
        // Exchanges and SSPs
        "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "criteo.com", "criteo.net", "pubmatic.com",
        "rubiconproject.com", "openx.net", "casalemedia.com", "indexww.com", "adform.net",
        "smartadserver.com", "3lift.com", "sharethrough.com", "teads.tv", "lijit.com", "sovrn.com",
        "gumgum.com", "spotxchange.com", "springserve.com", "smaato.net", "yieldmo.com",
        "media.net", "serving-sys.com", "advertising.com", "adtechus.com", "bidswitch.net",
        "contextweb.com", "districtm.io", "emxdgt.com", "rhythmone.com", "33across.com",
        // Content recommendation / native ads
        "taboola.com", "outbrain.com", "mgid.com", "revcontent.com", "adskeeper.co.uk", "adskeeper.com",
        // Pop-under, redirect and adult ad networks (the usual "a new tab opened by itself")
        "popads.net", "popcash.net", "propellerads.com", "propellerclick.com", "exoclick.com",
        "juicyads.com", "trafficjunky.net", "adsterra.com", "adsterratech.com", "hilltopads.net",
        "onclickads.net", "onclkds.com", "clickadu.com", "adcash.com", "a-ads.com", "bidvertiser.com",
        "admaven.com", "ad-maven.com", "galaksion.com", "pushground.com", "richpush.co",
        "monetag.com", "highperformanceformat.com", "profitablecpmrate.com", "realsrv.com",
        // Analytics and session-recording trackers
        "google-analytics.com", "googletagmanager.com", "analytics.google.com", "app-measurement.com",
        "hotjar.com", "hotjar.io", "mouseflow.com", "luckyorange.com", "luckyorange.net",
        "freshmarketer.com", "clarity.ms", "mc.yandex.ru", "mc.yandex.com",
        // Error trackers (they phone home, the page works without them)
        "bugsnag.com", "sentry-cdn.com", "browser.sentry-cdn.com",
        // Social-network ad pixels (not their login or content hosts)
        "ads-twitter.com", "ads.linkedin.com", "ads.pinterest.com", "log.pinterest.com", "ct.pinterest.com",
        "events.reddit.com", "analytics.tiktok.com", "ads.tiktok.com", "an.facebook.com", "pixel.facebook.com",
        // Yandex and other regional ad networks
        "an.yandex.ru", "yandexadexchange.net", "adfox.ru", "adfox.yandex.ru", "adriver.ru",
        // Measurement and verification pixels
        "moatads.com", "adsafeprotected.com", "doubleverify.com", "scorecardresearch.com",
        "quantserve.com", "bluekai.com", "zedo.com", "everesttech.net",
        // In-app ad SDK endpoints (also loaded by mobile web pages)
        "applovin.com", "unityads.unity3d.com", "adcolony.com", "inmobi.com", "chartboost.com",
        "vungle.com", "mopub.com",
    )
}
