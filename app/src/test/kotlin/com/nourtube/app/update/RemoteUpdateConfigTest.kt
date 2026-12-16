package com.nourtube.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteUpdateConfigTest {

    @Test
    fun `parses a full config`() {
        val json = """{"min_version_code":5,"kill":false,"message":"Please update","download_url":"https://x/app.apk"}"""
        val config = parseRemoteUpdateConfig(json)!!
        assertEquals(5L, config.minVersionCode)
        assertFalse(config.kill)
        assertEquals("Please update", config.message)
        assertEquals("https://x/app.apk", config.downloadUrl)
    }

    @Test
    fun `missing fields fall back to safe defaults`() {
        val config = parseRemoteUpdateConfig("{}")!!
        assertEquals(0L, config.minVersionCode)
        assertFalse(config.kill)
        assertEquals("", config.downloadUrl)
    }

    @Test
    fun `garbage input parses to null so the caller can fail open`() {
        assertNull(parseRemoteUpdateConfig("not json"))
        assertNull(parseRemoteUpdateConfig(""))
        assertNull(parseRemoteUpdateConfig("[]"))
    }

    @Test
    fun `blocks an install older than the version floor`() {
        val config = RemoteUpdateConfig(minVersionCode = 5)
        assertTrue(config.blocks(installedVersionCode = 4))
        assertFalse(config.blocks(installedVersionCode = 5))
        assertFalse(config.blocks(installedVersionCode = 6))
    }

    @Test
    fun `kill blocks every install regardless of version`() {
        val config = RemoteUpdateConfig(minVersionCode = 0, kill = true)
        assertTrue(config.blocks(installedVersionCode = 999))
    }

    /**
     * v1.9.5: `latest_version_code` lets the owner announce a release without forcing it, so the
     * update NOTIFICATION can fire on a version the update GATE would still let pass.
     */
    @Test
    fun `available version prefers latest_version_code when it is ahead of the floor`() {
        val config = parseRemoteUpdateConfig(
            """{"min_version_code":51,"latest_version_code":57}""",
        )!!
        assertEquals(57L, config.availableVersionCode())
        assertFalse(config.blocks(installedVersionCode = 56))
    }

    @Test
    fun `available version falls back to the forced floor when latest is absent`() {
        val config = parseRemoteUpdateConfig("""{"min_version_code":57}""")!!
        assertEquals(57L, config.availableVersionCode())
        assertTrue(config.blocks(installedVersionCode = 56))
    }

    /** Muse 5: the feed may publish the APK's SHA-256; only a well-formed hash is kept. */
    @Test
    fun `apk_sha256 is parsed and normalised, garbage is dropped`() {
        val good = parseRemoteUpdateConfig(
            """{"apk_sha256":"  ${"A".repeat(64)}  "}""",
        )!!
        assertEquals("a".repeat(64), good.apkSha256)
        val bad = parseRemoteUpdateConfig("""{"apk_sha256":"not-a-hash"}""")!!
        assertEquals("", bad.apkSha256)
        val absent = parseRemoteUpdateConfig("{}")!!
        assertEquals("", absent.apkSha256)
    }

    /** Muse 5: a cleartext download URL is never fetched — it is dropped at parse time. */
    @Test
    fun `a cleartext download_url is dropped`() {
        val config = parseRemoteUpdateConfig(
            """{"download_url":"http://x/app.apk"}""",
        )!!
        assertEquals("", config.downloadUrl)
    }

    @Test
    fun `a stale latest_version_code never lowers the announced version`() {
        val config = parseRemoteUpdateConfig(
            """{"min_version_code":57,"latest_version_code":51}""",
        )!!
        assertEquals(57L, config.availableVersionCode())
    }
}
