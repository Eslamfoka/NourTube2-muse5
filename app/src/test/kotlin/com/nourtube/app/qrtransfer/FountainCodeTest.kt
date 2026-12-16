package com.nourtube.app.qrtransfer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The fountain codec is the one part of QR transfer with no visible failure mode: a subtle bug
 * doesn't crash, it just means the progress bar never reaches the end while the user holds two
 * phones together wondering why. So these tests simulate what a camera actually does — drops most
 * frames, sees them out of order, and reads the same one over and over.
 */
class FountainCodeTest {

    private fun header(totalBytes: Int, blockSize: Int, seq: Int = 0, session: Int = 42) =
        FrameHeader(session, totalBytes, blockSize, seq, PayloadKind.File, "test.bin")

    /** Runs a whole transfer, delivering frames through [deliver], and returns what was rebuilt. */
    private fun transfer(
        payload: ByteArray,
        blockSize: Int,
        maxFrames: Int = 20_000,
        deliver: (seq: Int) -> Boolean,
    ): ByteArray? {
        val blocks = FountainCode.splitIntoBlocks(payload, blockSize)
        val base = header(payload.size, blockSize)
        val decoder = FountainDecoder(base)
        var seq = 0
        while (!decoder.isComplete && seq < maxFrames) {
            if (deliver(seq)) {
                val encoded = FrameFormat.encode(
                    base.copy(seq = seq),
                    FountainCode.encodeFrame(blocks, seq, blockSize),
                )
                FrameFormat.decode(encoded)?.let { decoder.offer(it) }
            }
            seq++
        }
        return decoder.result()
    }

    @Test
    fun `a clean stream reconstructs the payload exactly`() {
        val payload = Random(1).nextBytes(5_000)
        val result = transfer(payload, blockSize = 200) { true }
        assertArrayEquals(payload, result)
    }

    /** The realistic case: a camera catches a minority of what the screen shows. */
    @Test
    fun `reconstructs when three quarters of frames are dropped`() {
        val payload = Random(2).nextBytes(8_000)
        val rng = Random(99)
        val result = transfer(payload, blockSize = 250) { rng.nextInt(4) == 0 }
        assertArrayEquals(payload, result)
    }

    @Test
    fun `reconstructs from frames delivered out of order`() {
        val payload = Random(3).nextBytes(4_000)
        val blockSize = 200
        val blocks = FountainCode.splitIntoBlocks(payload, blockSize)
        val base = header(payload.size, blockSize)
        val decoder = FountainDecoder(base)
        val order = (0 until 400).shuffled(Random(7))
        for (seq in order) {
            val encoded = FrameFormat.encode(base.copy(seq = seq), FountainCode.encodeFrame(blocks, seq, blockSize))
            FrameFormat.decode(encoded)?.let { decoder.offer(it) }
            if (decoder.isComplete) break
        }
        assertArrayEquals(payload, decoder.result())
    }

    /**
     * A camera re-reads the same on-screen QR dozens of times. Duplicates must not count as
     * progress — otherwise the bar races to 100% and stops while the file is still incomplete.
     */
    @Test
    fun `duplicate frames are rejected and do not inflate progress`() {
        val payload = Random(4).nextBytes(2_000)
        val blockSize = 200
        val blocks = FountainCode.splitIntoBlocks(payload, blockSize)
        val base = header(payload.size, blockSize)
        val decoder = FountainDecoder(base)

        val frame = FrameFormat.decode(
            FrameFormat.encode(base.copy(seq = 5), FountainCode.encodeFrame(blocks, 5, blockSize)),
        )!!
        assertTrue(decoder.offer(frame))
        val after = decoder.acceptedFrames
        repeat(50) { assertFalse(decoder.offer(frame)) }
        assertEquals(after, decoder.acceptedFrames)
    }

    /** Pointing the camera at a restarted sender must not blend two files together. */
    @Test
    fun `frames from another session are ignored`() {
        val decoder = FountainDecoder(header(1_000, 200, session = 1))
        val other = FrameFormat.decode(
            FrameFormat.encode(header(1_000, 200, seq = 0, session = 2), ByteArray(200)),
        )!!
        assertFalse(decoder.offer(other))
        assertEquals(0, decoder.acceptedFrames)
    }

    /** Overhead should be near the documented ~1.15×, not wildly worse. */
    @Test
    fun `decoding finishes within a reasonable overhead of the block count`() {
        val payload = Random(5).nextBytes(20_000)
        val blockSize = 250
        val blockCount = (payload.size + blockSize - 1) / blockSize
        val blocks = FountainCode.splitIntoBlocks(payload, blockSize)
        val base = header(payload.size, blockSize)
        val decoder = FountainDecoder(base)
        var seq = 0
        while (!decoder.isComplete && seq < 10_000) {
            FrameFormat.decode(
                FrameFormat.encode(base.copy(seq = seq), FountainCode.encodeFrame(blocks, seq, blockSize)),
            )?.let { decoder.offer(it) }
            seq++
        }
        assertTrue("never completed", decoder.isComplete)
        // Generous ceiling: this guards against a broken distribution, not against normal variance.
        assertTrue("needed $seq frames for $blockCount blocks", seq < blockCount * 3)
    }

    @Test
    fun `a payload smaller than one block still works`() {
        val payload = "NourTube".toByteArray()
        assertArrayEquals(payload, transfer(payload, blockSize = 700) { true })
    }

    @Test
    fun `a payload that exactly fills its blocks is not truncated or padded`() {
        val payload = Random(6).nextBytes(600)
        assertArrayEquals(payload, transfer(payload, blockSize = 200) { true })
    }

    // ---- determinism: the property both devices depend on ----

    @Test
    fun `block selection is identical for the same sequence number`() {
        repeat(200) { seq ->
            assertArrayEquals(
                FountainCode.selectBlocks(seq, 50),
                FountainCode.selectBlocks(seq, 50),
            )
        }
    }

    @Test
    fun `block selection stays in range and never repeats an index within a frame`() {
        for (seq in 0 until 500) {
            val picked = FountainCode.selectBlocks(seq, 40)
            assertTrue(picked.isNotEmpty())
            assertTrue(picked.all { it in 0 until 40 })
            assertEquals("frame $seq repeated an index", picked.size, picked.toSet().size)
        }
    }

    /** Without degree-1 frames there is nothing to seed peeling with and decoding stalls forever. */
    @Test
    fun `the distribution produces degree-one frames regularly`() {
        val degreeOne = (0 until 1_000).count { FountainCode.selectBlocks(it, 30).size == 1 }
        assertTrue("only $degreeOne degree-1 frames in 1000", degreeOne > 50)
    }

    // ---- frame format ----

    @Test
    fun `a frame round-trips through the wire format`() {
        val payload = Random(8).nextBytes(700)
        val original = FrameHeader(7, 12_345, 700, 99, PayloadKind.Setup, "subs.json")
        val decoded = FrameFormat.decode(FrameFormat.encode(original, payload))!!
        assertEquals(original, decoded.header)
        assertArrayEquals(payload, decoded.payload)
    }

    /**
     * A camera sees every QR code in the world, not just ours — posters, payment codes, Wi-Fi
     * configs. Anything unrecognised must come back null rather than a bad length or a crash.
     */
    @Test
    fun `foreign and malformed QR content is rejected safely`() {
        assertNull(FrameFormat.decode(ByteArray(0)))
        assertNull(FrameFormat.decode("https://example.com".toByteArray()))
        assertNull(FrameFormat.decode(ByteArray(FrameFormat.HEADER_SIZE))) // right size, wrong magic
        // Ours, but a version we don't speak.
        val good = FrameFormat.encode(header(1000, 700, 1), ByteArray(700))
        val futureVersion = good.copyOf().also { it[2] = 99 }
        assertNull(FrameFormat.decode(futureVersion))
        // Truncated mid-payload.
        assertNull(FrameFormat.decode(good.copyOf(FrameFormat.HEADER_SIZE + 10)))
    }

    @Test
    fun `a header claiming impossible sizes is rejected`() {
        val good = FrameFormat.encode(header(1000, 700, 1), ByteArray(700))
        val negativeTotal = good.copyOf().also {
            it[8] = 0xFF.toByte(); it[9] = 0xFF.toByte(); it[10] = 0xFF.toByte(); it[11] = 0xFF.toByte()
        }
        assertNull(FrameFormat.decode(negativeTotal))
    }

    @Test
    fun `blockCount is derived and rounds up`() {
        assertEquals(2, header(701, 700).blockCount)
        assertEquals(1, header(700, 700).blockCount)
        assertEquals(1, header(1, 700).blockCount)
    }

    @Test
    fun `result is null until every block is recovered`() {
        val decoder = FountainDecoder(header(2_000, 200))
        assertNull(decoder.result())
        assertEquals(0f, decoder.progress(), 0.001f)
        assertNotNull(FrameFormat.encode(header(2_000, 200), ByteArray(200)))
    }
}
