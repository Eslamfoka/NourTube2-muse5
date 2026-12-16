package com.nourtube.app.browser

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {
    @After fun reset() { AdBlocker.enabled = false }

    @Test
    fun `ad networks and their subdomains are blocked when on`() {
        AdBlocker.enabled = true
        assertTrue(AdBlocker.shouldBlock("https://securepubads.g.doubleclick.net/gampad/ads?x=1", isMainFrame = false))
        assertTrue(AdBlocker.shouldBlock("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", isMainFrame = false))
        assertTrue(AdBlocker.shouldBlock("https://cdn.taboola.com/libtrc/x/loader.js", isMainFrame = false))
        assertTrue(AdBlocker.shouldBlock("http://POPADS.NET/pop.js", isMainFrame = false))
    }

    @Test
    fun `pages, look-alikes, video and login hosts are never blocked`() {
        AdBlocker.enabled = true
        assertFalse(AdBlocker.shouldBlock("https://doubleclick.net/", isMainFrame = true)) // the page itself
        assertFalse(AdBlocker.shouldBlock("https://notdoubleclick.net/a.js", isMainFrame = false))
        assertFalse(AdBlocker.shouldBlock("https://rr3---sn-x.googlevideo.com/videoplayback", isMainFrame = false))
        assertFalse(AdBlocker.shouldBlock("https://www.youtube.com/s/player/base.js", isMainFrame = false))
        assertFalse(AdBlocker.shouldBlock("https://connect.facebook.net/en_US/sdk.js", isMainFrame = false))
        assertFalse(AdBlocker.shouldBlock("https://accounts.google.com/o/oauth2", isMainFrame = false))
        assertFalse(AdBlocker.shouldBlock("data:text/plain,hi", isMainFrame = false))
    }

    @Test
    fun `nothing is blocked when off`() {
        AdBlocker.enabled = false
        assertFalse(AdBlocker.shouldBlock("https://securepubads.g.doubleclick.net/gampad/ads", isMainFrame = false))
    }
}

class AdBlockerPathTest {
    @Test
    fun `banner paths on a site's own domain are ad paths`() {
        org.junit.Assert.assertTrue(AdBlocker.isAdPath("https://example.com/ads/top.jpg"))
        org.junit.Assert.assertTrue(AdBlocker.isAdPath("https://example.com/img/banner_728x90.gif"))
        org.junit.Assert.assertTrue(AdBlocker.isAdPath("https://example.com/pagead/show.js?x=1"))
    }

    @Test
    fun `ordinary paths are not, even with ad inside a word`() {
        org.junit.Assert.assertFalse(AdBlocker.isAdPath("https://example.com/uploads/photo.jpg"))
        org.junit.Assert.assertFalse(AdBlocker.isAdPath("https://example.com/downloads/app.apk"))
        org.junit.Assert.assertFalse(AdBlocker.isAdPath("https://example.com/headline.png"))
        org.junit.Assert.assertFalse(AdBlocker.isAdPath("https://example.com/"))
        org.junit.Assert.assertFalse(AdBlocker.isAdPath("https://example.com/ads")) // a page called "ads", not a folder
    }
}
