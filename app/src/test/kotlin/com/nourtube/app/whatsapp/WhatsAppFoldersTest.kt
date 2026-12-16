package com.nourtube.app.whatsapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppFoldersTest {

    @Test
    fun `each app reads its own folder tree`() {
        assertEquals(
            "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
            WhatsAppSource.Standard.statusesPath,
        )
        assertEquals(
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses",
            WhatsAppSource.Business.statusesPath,
        )
    }

    @Test
    fun `chat media covers both the video and image folders`() {
        val folders = WhatsAppSource.Standard.chatFolders
        assertEquals(2, folders.size)
        assertTrue(folders.any { it.endsWith("WhatsApp Video") })
        assertTrue(folders.any { it.endsWith("WhatsApp Images") })
    }

    @Test
    fun `a grant on the exact folder covers it`() {
        val path = WhatsAppSource.Standard.statusesPath
        assertTrue(grantCovers(path, path))
    }

    @Test
    fun `a grant on a parent folder covers what is beneath it`() {
        // Some builds won't let the picker return a hidden folder, so the user may land higher up.
        assertTrue(grantCovers("Android/media/com.whatsapp", WhatsAppSource.Standard.statusesPath))
        assertTrue(grantCovers("Android/media/com.whatsapp/WhatsApp/Media", WhatsAppSource.Standard.statusesPath))
    }

    @Test
    fun `a grant elsewhere does not cover it`() {
        assertFalse(grantCovers("DCIM/Camera", WhatsAppSource.Standard.statusesPath))
        // A sibling whose name is a string prefix must not count as a parent.
        assertFalse(grantCovers("Android/media/com.whatsapp2", WhatsAppSource.Standard.statusesPath))
        assertFalse(grantCovers("", WhatsAppSource.Standard.statusesPath))
    }

    @Test
    fun `the business app's grant does not cover the standard app`() {
        assertFalse(
            grantCovers("Android/media/com.whatsapp.w4b", WhatsAppSource.Standard.statusesPath),
        )
    }

    @Test
    fun `only real media is listed`() {
        assertTrue(isSaveableWhatsAppMedia("STATUS-20260726-WA0007.mp4"))
        assertTrue(isSaveableWhatsAppMedia("IMG-20260726-WA0003.jpg"))
        // The status folder is full of these, and listing them makes the grid look broken.
        assertFalse(isSaveableWhatsAppMedia(".nomedia"))
        assertFalse(isSaveableWhatsAppMedia("thumbs.db"))
        assertFalse(isSaveableWhatsAppMedia("journal"))
        assertFalse(isSaveableWhatsAppMedia("notes.txt"))
    }

    @Test
    fun `videos are told apart from images`() {
        assertTrue(isWhatsAppVideo("clip.MP4"))
        assertTrue(isWhatsAppVideo("old.3gp"))
        assertFalse(isWhatsAppVideo("photo.jpg"))
        assertFalse(isWhatsAppVideo("sticker.webp"))
    }

    @Test
    fun `mime types come from the extension, not from WhatsApp's reporting`() {
        // WhatsApp frequently reports application/octet-stream, which would hide the saved file
        // from the gallery.
        assertEquals("video/mp4", whatsAppMimeType("STATUS-1.mp4"))
        assertEquals("image/jpeg", whatsAppMimeType("IMG-1.jpg"))
        assertEquals("image/png", whatsAppMimeType("shot.PNG"))
        assertEquals("image/webp", whatsAppMimeType("sticker.webp"))
    }

    @Test
    fun `an unknown extension still gets a usable mime type`() {
        assertEquals("image/jpeg", whatsAppMimeType("mystery"))
    }

    @Test
    fun `saved names keep the original but can't collide`() {
        val name = savedWhatsAppFileName("STATUS-20260726-WA0007.mp4", 1_700_000_000_000L)
        assertTrue(name, name.startsWith("STATUS-20260726-WA0007_"))
        assertTrue(name, name.endsWith(".mp4"))
        assertFalse(
            "two saves of the same file must differ",
            name == savedWhatsAppFileName("STATUS-20260726-WA0007.mp4", 1_700_000_000_001L),
        )
    }

    @Test
    fun `saved names are safe for the filesystem`() {
        val name = savedWhatsAppFileName("we/ird: name*?.mp4", 1L)
        assertFalse(name, name.contains('/'))
        assertFalse(name, name.contains(':'))
        assertFalse(name, name.contains('*'))
        assertTrue(name, name.endsWith(".mp4"))
    }

    @Test
    fun `a name with no extension still produces something`() {
        assertEquals("clip_5", savedWhatsAppFileName("clip", 5L))
        assertTrue(savedWhatsAppFileName("", 5L).isNotBlank())
    }

    @Test
    fun `grants round-trip through the encoding`() {
        val paths = listOf("Android/media/com.whatsapp/WhatsApp/Media/.Statuses", "DCIM/Camera")
        assertEquals(paths, decodeGrants(encodeGrants(paths)))
        assertTrue(decodeGrants(null).isEmpty())
        assertTrue(decodeGrants("").isEmpty())
        assertEquals(1, decodeGrants("\n  a/b  \n\n").size)
    }
}
