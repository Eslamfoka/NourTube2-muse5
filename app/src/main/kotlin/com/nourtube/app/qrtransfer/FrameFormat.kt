package com.nourtube.app.qrtransfer

/**
 * Every frame is **self-describing**: a receiver that starts watching halfway through a stream must
 * be able to make full sense of the very next frame it reads, with no handshake and no history.
 * That is why the header repeats the session, the total size and the block geometry on *every*
 * frame rather than sending them once up front — a "header frame" the receiver happened to miss
 * would make the whole stream undecodable.
 *
 * ```
 * offset size field
 * 0      2    magic  'N','Q'   — reject anything that isn't ours before trusting a byte of it
 * 2      1    version           — refuse a stream a future sender produced
 * 3      1    kind              — PayloadKind ordinal (setup export vs arbitrary file)
 * 4      4    sessionId         — changes when the sender restarts; keeps two files from mixing
 * 8      4    totalBytes        — real payload length, so the last block's padding is trimmed
 * 12     2    blockSize
 * 14     4    seq               — the ONLY input to which blocks this frame carries
 * 18     2    nameLength        — UTF-8 file name follows the header
 * ---- 20 bytes ----
 * 20     n    name (UTF-8)
 * 20+n   *    payload (blockSize bytes)
 * ```
 */
object FrameFormat {
    const val HEADER_SIZE = 20
    const val VERSION = 1
    private const val MAGIC_0 = 'N'.code.toByte()
    private const val MAGIC_1 = 'Q'.code.toByte()

    /**
     * Payload bytes per frame.
     *
     * **Lowered from 700 after the first real test read almost nothing.** Frame size decides QR
     * density, and density decides whether a camera can read it at all:
     *
     * | block | frame ≈ | QR version | modules across |
     * |---|---|---|---|
     * | 700 | 740 B | ~20 | **97** |
     * | 250 | 290 B | ~12 | **65** |
     *
     * A 97-module code needs roughly 1.5× the pixels-per-module of a 65-module one to decode, and
     * a phone held at arm's length simply doesn't have them. Fewer bytes per frame but a frame that
     * actually *decodes* is far more throughput than a dense frame that doesn't — a read that fails
     * carries zero bytes, not fewer.
     */
    const val DEFAULT_BLOCK_SIZE = 250

    fun encode(header: FrameHeader, payload: ByteArray): ByteArray {
        val nameBytes = header.name.toByteArray(Charsets.UTF_8)
        val out = ByteArray(HEADER_SIZE + nameBytes.size + payload.size)
        out[0] = MAGIC_0
        out[1] = MAGIC_1
        out[2] = VERSION.toByte()
        out[3] = header.kind.ordinal.toByte()
        writeInt(out, 4, header.sessionId)
        writeInt(out, 8, header.totalBytes)
        writeShort(out, 12, header.blockSize)
        writeInt(out, 14, header.seq)
        writeShort(out, 18, nameBytes.size)
        nameBytes.copyInto(out, HEADER_SIZE)
        payload.copyInto(out, HEADER_SIZE + nameBytes.size)
        return out
    }

    /**
     * Parses a frame, or null if it isn't one of ours.
     *
     * Every field is range-checked before use. A camera pointed at the world will decode all sorts
     * of QR codes — a poster, a payment code, a Wi-Fi config — and a malformed or hostile one must
     * come back null, never a negative length or an out-of-bounds copy.
     */
    fun decode(bytes: ByteArray): DecodedFrame? {
        if (bytes.size < HEADER_SIZE) return null
        if (bytes[0] != MAGIC_0 || bytes[1] != MAGIC_1) return null
        if (bytes[2].toInt() != VERSION) return null
        val kindOrdinal = bytes[3].toInt()
        val kind = PayloadKind.entries.getOrNull(kindOrdinal) ?: return null
        val sessionId = readInt(bytes, 4)
        val totalBytes = readInt(bytes, 8)
        val blockSize = readShort(bytes, 12)
        val seq = readInt(bytes, 14)
        val nameLength = readShort(bytes, 18)
        if (totalBytes <= 0 || blockSize <= 0 || seq < 0 || nameLength < 0) return null
        if (bytes.size < HEADER_SIZE + nameLength + blockSize) return null
        val name = String(bytes, HEADER_SIZE, nameLength, Charsets.UTF_8)
        val payload = bytes.copyOfRange(HEADER_SIZE + nameLength, HEADER_SIZE + nameLength + blockSize)
        return DecodedFrame(
            header = FrameHeader(sessionId, totalBytes, blockSize, seq, kind, name),
            payload = payload,
        )
    }

    private fun writeInt(out: ByteArray, at: Int, value: Int) {
        out[at] = (value ushr 24).toByte()
        out[at + 1] = (value ushr 16).toByte()
        out[at + 2] = (value ushr 8).toByte()
        out[at + 3] = value.toByte()
    }

    private fun writeShort(out: ByteArray, at: Int, value: Int) {
        out[at] = (value ushr 8).toByte()
        out[at + 1] = value.toByte()
    }

    private fun readInt(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF shl 24) or
            (bytes[at + 1].toInt() and 0xFF shl 16) or
            (bytes[at + 2].toInt() and 0xFF shl 8) or
            (bytes[at + 3].toInt() and 0xFF)

    private fun readShort(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF shl 8) or (bytes[at + 1].toInt() and 0xFF)
}

/** What the payload is, so the receiver knows whether to import it or save it as a file. */
enum class PayloadKind { Setup, File }

data class FrameHeader(
    val sessionId: Int,
    val totalBytes: Int,
    val blockSize: Int,
    val seq: Int,
    val kind: PayloadKind,
    val name: String,
) {
    /** How many blocks the payload was split into — derived, never transmitted, so it can't disagree. */
    val blockCount: Int get() = (totalBytes + blockSize - 1) / blockSize
}

data class DecodedFrame(val header: FrameHeader, val payload: ByteArray) {
    // ByteArray in a data class: identity equals would make duplicate detection silently wrong, so
    // these are spelled out rather than left to the generated versions.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedFrame) return false
        return header == other.header && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int = 31 * header.hashCode() + payload.contentHashCode()
}
