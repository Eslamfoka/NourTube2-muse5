package com.nourtube.app.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * YouTube delivers a separate video/audio file at barely playback speed (or slower) when it is asked
 * for in one open-ended request, and at full speed when asked for in pieces. These pin that the
 * player never sends the slow kind, and that cutting the file up loses or repeats no byte.
 */
class ChunkedRangeReaderTest {

    /** Serves [data] by range and records every range asked for. */
    private class FakeServer(val data: ByteArray) : ChunkedRangeReader.Upstream {
        val requests = mutableListOf<Pair<Long, Long>>()
        var truncateNextOpenTo: Int? = null
        var failNextOpen = false
        private var pos = 0
        private var end = 0

        override fun open(offset: Long, length: Long) {
            requests += offset to length
            if (failNextOpen) throw IOException("refused")
            pos = offset.toInt()
            end = minOf(pos + (truncateNextOpenTo ?: length.toInt()), data.size)
            truncateNextOpenTo = null
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= end) return -1
            val n = minOf(length, end - pos, 7) // short reads, like a real socket
            data.copyInto(buffer, offset, pos, pos + n)
            pos += n
            return n
        }

        override fun close() = Unit
    }

    private fun readAll(reader: ChunkedRangeReader): ByteArray {
        val out = mutableListOf<Byte>()
        val buffer = ByteArray(16)
        while (true) {
            val n = reader.read(buffer, 0, buffer.size)
            if (n == -1) return out.toByteArray()
            for (i in 0 until n) out += buffer[i]
        }
    }

    private val data = ByteArray(250) { it.toByte() }

    @Test
    fun `whole file arrives intact in bounded pieces`() {
        val server = FakeServer(data)
        val reader = ChunkedRangeReader(server, totalLength = 250, chunkSize = 100)
        reader.open()
        assertArrayEquals(data, readAll(reader))
        assertEquals(listOf(0L to 100L, 100L to 100L, 200L to 50L), server.requests)
    }

    @Test
    fun `an exact multiple of the piece size asks for nothing past the end`() {
        val server = FakeServer(data.copyOf(200))
        val reader = ChunkedRangeReader(server, totalLength = 200, chunkSize = 100)
        reader.open()
        assertEquals(200, readAll(reader).size)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `only the first piece is requested until it has been read`() {
        val server = FakeServer(data)
        ChunkedRangeReader(server, totalLength = 250, chunkSize = 100).open()
        assertEquals(listOf(0L to 100L), server.requests)
    }

    @Test
    fun `a piece cut short resumes from the byte it stopped at`() {
        val server = FakeServer(data).apply { truncateNextOpenTo = 40 }
        val reader = ChunkedRangeReader(server, totalLength = 250, chunkSize = 100)
        reader.open()
        assertArrayEquals(data, readAll(reader))
        assertEquals(40L, server.requests[1].first)
    }

    @Test
    fun `a server with nothing more to give is an error, not an endless loop or a false end`() {
        val server = FakeServer(data.copyOf(120))
        val reader = ChunkedRangeReader(server, totalLength = 250, chunkSize = 100)
        reader.open()
        try {
            readAll(reader)
            fail("expected an IOException")
        } catch (expected: IOException) {
            assertTrue(server.requests.size < 5)
        }
    }

    @Test
    fun `a refused later piece surfaces its error`() {
        val server = FakeServer(data)
        val reader = ChunkedRangeReader(server, totalLength = 250, chunkSize = 100)
        reader.open()
        server.failNextOpen = true
        try {
            readAll(reader)
            fail("expected an IOException")
        } catch (expected: IOException) {
            assertEquals("refused", expected.message)
        }
    }

    @Test
    fun `file length is read from a separate-track youtube url only`() {
        val host = "rr3---sn-x.googlevideo.com"
        assertEquals(189519874L, youtubeFileLength(host, "/videoplayback", "expire=1&clen=189519874&dur=2"))
        assertEquals(5L, youtubeFileLength(host, "/videoplayback", "clen=5"))
        assertNull("no length", youtubeFileLength(host, "/videoplayback", "expire=1"))
        assertNull("xclen is not clen", youtubeFileLength(host, "/videoplayback", "xclen=5"))
        assertNull("garbage", youtubeFileLength(host, "/videoplayback", "clen=abc"))
        assertNull("live segment", youtubeFileLength(host, "/videoplayback/id/1/seg.ts", "clen=5"))
        assertNull("other site", youtubeFileLength("v19.tiktokcdn.com", "/videoplayback", "clen=5"))
        assertNull("lookalike", youtubeFileLength("evilgooglevideo.com", "/videoplayback", "clen=5"))
        assertNull("local file", youtubeFileLength(null, "/videoplayback", null))
    }

    @Test
    fun `piece size stays below the size youtube was measured to slow down`() {
        assertTrue(YOUTUBE_CHUNK_BYTES <= 10L * 1024 * 1024)
    }
}
