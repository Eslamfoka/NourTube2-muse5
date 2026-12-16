package com.nourtube.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pins [ApkUpdateInstaller.parseContentRangeTotal]: a 416 response's `Content-Range` header is how
 * the resumable updater learns that a kept partial file is already the whole APK.
 */
class ApkUpdateInstallerTest {

    @Test
    fun `parses the total from a bytes star-slash-total header`() {
        assertEquals(122_368_091L, ApkUpdateInstaller.parseContentRangeTotal("bytes */122368091"))
    }

    @Test
    fun `rejects missing or malformed headers`() {
        assertNull(ApkUpdateInstaller.parseContentRangeTotal(null))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal(""))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal("bytes */abc"))
        assertNull(ApkUpdateInstaller.parseContentRangeTotal("bytes */0"))
    }

    /** Muse 5: SHA-256 of the empty input is the well-known constant — pins the hex wiring. */
    @Test
    fun `sha256Hex hashes a file's bytes`() {
        val file = File.createTempFile("apk-hash", ".bin")
        try {
            file.writeBytes(ByteArray(0))
            assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                ApkUpdateInstaller.sha256Hex(file),
            )
        } finally {
            file.delete()
        }
    }

    /** Muse 5: no published hash = no gate; a mismatch deletes the file and refuses. */
    @Test
    fun `verifyDownloaded gates on the published hash`() {
        val file = File.createTempFile("apk-verify", ".bin")
        try {
            file.writeBytes("apk".toByteArray())
            val hash = ApkUpdateInstaller.sha256Hex(file)
            assertTrue(ApkUpdateInstaller.verifyDownloaded(file, ""))
            assertTrue(ApkUpdateInstaller.verifyDownloaded(file, hash))
            assertTrue(file.exists())
            assertFalse(ApkUpdateInstaller.verifyDownloaded(file, "0".repeat(64)))
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `a range-form header still exposes the same total`() {
        // The 416 caller compares the total to the kept partial size, so parsing it from a
        // "bytes 0-100/200" header is correct — that header is well-formed, not malformed.
        assertEquals(200L, ApkUpdateInstaller.parseContentRangeTotal("bytes 0-100/200"))
    }
}
