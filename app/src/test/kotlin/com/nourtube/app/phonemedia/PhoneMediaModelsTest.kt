package com.nourtube.app.phonemedia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMediaModelsTest {

    private fun file(name: String, folder: String, modified: Long, audio: Boolean = false) = PhoneMediaItem(
        uri = "content://media/external/video/media/${name.hashCode()}",
        fileName = name,
        folderPath = folder,
        isAudio = audio,
        modifiedAtMillis = modified,
        durationMs = 1_000,
        sizeBytes = 10,
    )

    @Test
    fun `files are grouped by folder and newest first inside each folder`() {
        val items = listOf(
            file("old.mp4", "DCIM/Camera/", 100),
            file("new.mp4", "DCIM/Camera/", 300),
            file("voice.opus", "WhatsApp/Media/WhatsApp Voice Notes/", 200, audio = true),
        )

        val folders = groupIntoFolders(items)

        assertEquals(listOf("Camera", "WhatsApp Voice Notes"), folders.map { it.name })
        assertEquals(listOf("new.mp4", "old.mp4"), folders[0].items.map { it.fileName })
    }

    @Test
    fun `the folder holding the newest file comes first`() {
        val items = listOf(
            file("a.mp4", "DCIM/Camera/", 100),
            file("b.mp3", "Download/", 900, audio = true),
        )

        assertEquals("Download", groupIntoFolders(items).first().name)
    }

    @Test
    fun `search matches every word of the name in any order, ignoring case`() {
        val items = listOf(
            file("VID-20261101-WA0003.mp4", "WhatsApp/", 100),
            file("Holiday 2026.mp4", "DCIM/", 200),
            file("song.mp3", "Music/", 300, audio = true),
        )

        assertEquals(listOf("VID-20261101-WA0003.mp4"), searchPhoneMedia(items, "wa 2026").map { it.fileName })
        assertEquals(listOf("Holiday 2026.mp4", "VID-20261101-WA0003.mp4"), searchPhoneMedia(items, "2026").map { it.fileName })
        assertTrue(searchPhoneMedia(items, "   ").isEmpty())
    }

    @Test
    fun `filter keeps only videos or only audio`() {
        val items = listOf(file("a.mp4", "x/", 1), file("b.mp3", "x/", 2, audio = true))

        assertEquals(listOf("a.mp4"), items.filteredBy(PhoneMediaFilter.Video).map { it.fileName })
        assertEquals(listOf("b.mp3"), items.filteredBy(PhoneMediaFilter.Audio).map { it.fileName })
        assertEquals(2, items.filteredBy(PhoneMediaFilter.All).size)
    }

    @Test
    fun `title drops only the last extension`() {
        assertEquals("holiday.clip", titleFromFileName("holiday.clip.mp4"))
        assertEquals("README", titleFromFileName("README"))
        assertEquals(".hidden", titleFromFileName(".hidden"))
    }

    @Test
    fun `folder names and paths`() {
        assertEquals("Camera", folderNameFromPath("DCIM/Camera/"))
        assertEquals("Camera", folderNameFromPath("DCIM/Camera"))
        assertEquals("", folderNameFromPath(""))
        assertEquals("DCIM/Camera/", relativeFolderOf("/storage/emulated/0/DCIM/Camera/a.mp4", "/storage/emulated/0"))
        assertEquals("", relativeFolderOf("/storage/emulated/0/a.mp4", "/storage/emulated/0/"))
    }
}
