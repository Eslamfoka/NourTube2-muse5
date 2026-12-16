package com.nourtube.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * How much of a YouTube file to ask for at a time.
 *
 * Measured 2026-12-15 on 720p video-only files: ranges of 1-11 MB arrived at full speed (1-2 MB/s),
 * while a 20 MB range and an open-ended request were both held to ~100-250 KB/s. 5 MB leaves a wide
 * margin below that limit and is still many seconds of video per request.
 */
internal const val YOUTUBE_CHUNK_BYTES: Long = 5L * 1024 * 1024

/**
 * The size of the YouTube file behind a URL, or null when it should be fetched the ordinary way.
 *
 * Only plain file URLs (`*.googlevideo.com/videoplayback?...&clen=<bytes>`) qualify. Live/HLS
 * segments use a longer path and are already small; every other site is left alone.
 */
internal fun youtubeFileLength(host: String?, path: String?, query: String?): Long? {
    if (host == null || !host.endsWith(".googlevideo.com", ignoreCase = true)) return null
    if (path != "/videoplayback") return null
    return query?.split('&')
        ?.firstOrNull { it.startsWith("clen=") }
        ?.removePrefix("clen=")
        ?.toLongOrNull()
        ?.takeIf { it > 0 }
}

/** Reads [totalLength] bytes as consecutive requests of at most [chunkSize]. No Android types. */
internal class ChunkedRangeReader(
    private val upstream: Upstream,
    private val totalLength: Long,
    private val chunkSize: Long,
) {
    interface Upstream {
        @Throws(IOException::class)
        fun open(offset: Long, length: Long)

        /** Bytes read, or -1 at the end of the currently open range. */
        @Throws(IOException::class)
        fun read(buffer: ByteArray, offset: Int, length: Int): Int

        @Throws(IOException::class)
        fun close()
    }

    private var position = 0L
    private var chunkStart = 0L
    private var chunkEnd = 0L

    @Throws(IOException::class)
    fun open() = openNextChunk()

    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (position < totalLength) {
            if (position == chunkEnd) {
                upstream.close()
                openNextChunk()
            }
            val n = upstream.read(buffer, offset, minOf(length.toLong(), chunkEnd - position).toInt())
            if (n != -1) {
                position += n
                return n
            }
            // The connection ended early. Carry on from this byte, unless this request delivered
            // nothing at all: then report it, so the player's own retry policy takes over.
            if (position == chunkStart) throw IOException("No data at byte $position of $totalLength")
            chunkEnd = position
        }
        return -1
    }

    private fun openNextChunk() {
        val length = minOf(chunkSize, totalLength - position)
        upstream.open(position, length)
        chunkStart = position
        chunkEnd = position + length
    }
}

/**
 * Fetches YouTube's separate video and audio files in [YOUTUBE_CHUNK_BYTES] pieces; passes every
 * other request straight to [upstream].
 *
 * **Why (owner report 2026-12-15: video freezes after a few seconds, audio-only still plays).**
 * YouTube stopped offering a combined video+audio file, so playback uses the two separate ones, and
 * it limits an open-ended request for those to about playback speed or less. ExoPlayer makes exactly
 * that kind of request for a progressive file, so the buffer drained and the picture stopped.
 */
@UnstableApi
internal class YoutubeChunkedDataSource(private val upstream: DataSource) : DataSource {

    private var reader: ChunkedRangeReader? = null

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        reader = null
        val uri = dataSpec.uri
        val available = youtubeFileLength(uri.host, uri.path, uri.encodedQuery)
            ?.minus(dataSpec.position)
            ?.takeIf { it > 0 && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET }
            ?: return upstream.open(dataSpec)
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            available
        } else {
            minOf(dataSpec.length, available)
        }
        val chunked = ChunkedRangeReader(
            object : ChunkedRangeReader.Upstream {
                override fun open(offset: Long, length: Long) {
                    upstream.open(dataSpec.subrange(offset, length))
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    upstream.read(buffer, offset, length) // C.RESULT_END_OF_INPUT is -1
                override fun close() = upstream.close()
            },
            totalLength = length,
            chunkSize = YOUTUBE_CHUNK_BYTES,
        )
        chunked.open()
        reader = chunked
        return length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        reader?.read(buffer, offset, length) ?: upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        reader = null
        upstream.close()
    }
}
