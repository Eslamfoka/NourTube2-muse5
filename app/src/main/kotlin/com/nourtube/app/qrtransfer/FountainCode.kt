package com.nourtube.app.qrtransfer

/**
 * Luby-transform ("fountain") coding — the reason screen-to-camera transfer works at all.
 *
 * The sender splits the payload into `K` fixed-size blocks and then emits an **endless** stream of
 * frames. Frame `seq` carries the XOR of a pseudorandom subset of blocks, chosen deterministically
 * from `seq` alone. The receiver collects whatever frames its camera happens to catch — blurred,
 * duplicated, out of order, whole seconds missing — and once it holds roughly `K × 1.15` distinct
 * frames it can peel the original blocks back out.
 *
 * That is the whole trick: **there is no handshake, no retransmission and no back-channel.** A
 * camera pointed at a screen has no way to say "resend frame 47", so the stream is built never to
 * need it. It also means the receiver can start looking mid-stream and still finish.
 *
 * Sender and receiver must derive *identical* subsets from a sequence number, so everything here is
 * defined in exact integer arithmetic ([FrameRng], [degreeTable]) rather than anything whose result
 * could vary. The reference JavaScript implementation had to ship its own `log()` because engines
 * disagreed on the last bits; this side sidesteps that by building the degree table once from a
 * fixed integer CDF and never calling a transcendental function per frame.
 */
object FountainCode {

    /**
     * How many frames beyond `K` a receiver should expect to need. Luby transform decoding is
     * probabilistic: 1.15 is the overhead the reference implementation reports, and it is used here
     * only to show progress honestly — decoding finishes when it finishes, not at a fixed count.
     */
    const val TYPICAL_OVERHEAD = 1.15

    /**
     * The XOR of the blocks selected for [seq]. `blocks` must all be [blockSize] long — the caller
     * pads the payload's tail, and the true length travels in the header so the receiver can trim.
     */
    fun encodeFrame(blocks: List<ByteArray>, seq: Int, blockSize: Int): ByteArray {
        val out = ByteArray(blockSize)
        selectBlocks(seq, blocks.size).forEach { index ->
            val block = blocks[index]
            for (i in 0 until blockSize) out[i] = (out[i].toInt() xor block[i].toInt()).toByte()
        }
        return out
    }

    /**
     * Which block indices frame [seq] is built from. **The one function both sides must agree on.**
     *
     * Degree comes from a robust-soliton-shaped table; the members are then drawn without
     * replacement by a seeded PRNG. Seeding from `seq` alone is what lets a receiver that joined
     * late make sense of a frame it has no history for.
     */
    fun selectBlocks(seq: Int, blockCount: Int): IntArray {
        if (blockCount <= 0) return IntArray(0)
        if (blockCount == 1) return intArrayOf(0)
        val rng = FrameRng(seq)
        val degree = degreeFor(rng.next(), blockCount)
        // Partial Fisher-Yates: pick `degree` distinct indices without materialising a full
        // permutation, which matters because this runs per frame at video rates.
        val pool = IntArray(blockCount) { it }
        val picked = IntArray(degree)
        for (i in 0 until degree) {
            val j = i + (rng.next() % (blockCount - i).toUInt()).toInt()
            val tmp = pool[i]
            pool[i] = pool[j]
            pool[j] = tmp
            picked[i] = pool[i]
        }
        picked.sort()
        return picked
    }

    /**
     * Robust-soliton-shaped degree distribution, as an integer CDF over 1..blockCount.
     *
     * Built from the ideal soliton (`1/1` at degree 1, `1/(d(d-1))` after) which alone is fragile —
     * it produces too few degree-1 frames, so decoding stalls with nothing to start from. The extra
     * weight at degree 1 here is the "robust" spike that keeps the peeling process fed.
     *
     * Deliberately computed in scaled integers: a table derived from floating point would risk
     * sender and receiver disagreeing by one entry, which corrupts every frame that lands on the
     * boundary. Cached per block count because it is otherwise rebuilt for every frame.
     */
    private val tableCache = HashMap<Int, IntArray>()

    @Synchronized
    private fun degreeTable(blockCount: Int): IntArray = tableCache.getOrPut(blockCount) {
        val weights = IntArray(blockCount + 1)
        // Scale chosen so the smallest ideal-soliton weight we care about is still a whole number.
        val scale = 1_000_000L
        // Robust spike: a fixed share of frames are single blocks, so peeling always has a seed.
        weights[1] = (scale * 12 / 100).toInt()
        for (d in 1..blockCount) {
            val ideal = if (d == 1) scale / blockCount else scale / (d.toLong() * (d - 1))
            weights[d] = (weights[d] + ideal).toInt().coerceAtLeast(1)
        }
        // Turn into a cumulative table so a draw is one binary search.
        val cdf = IntArray(blockCount + 1)
        var running = 0L
        for (d in 1..blockCount) {
            running += weights[d]
            cdf[d] = running.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        cdf
    }

    private fun degreeFor(random: UInt, blockCount: Int): Int {
        val cdf = degreeTable(blockCount)
        val total = cdf[blockCount]
        if (total <= 0) return 1
        val draw = (random % total.toUInt()).toInt()
        // Linear scan from 1: the distribution is front-heavy, so this exits almost immediately.
        for (d in 1..blockCount) if (draw < cdf[d]) return d
        return blockCount
    }

    /**
     * Splits [payload] into [blockSize] blocks, zero-padding the last one. The real length rides in
     * the frame header, so the padding is trimmed on the far side rather than guessed at.
     */
    fun splitIntoBlocks(payload: ByteArray, blockSize: Int): List<ByteArray> {
        require(blockSize > 0) { "blockSize must be positive" }
        val count = (payload.size + blockSize - 1) / blockSize
        return (0 until count).map { i ->
            val block = ByteArray(blockSize)
            val start = i * blockSize
            payload.copyInto(block, 0, start, minOf(start + blockSize, payload.size))
            block
        }
    }
}

/**
 * The PRNG both ends run to agree on a frame's contents. **xorshift32 with a fixed mixing constant**
 * — chosen because it is exactly specified in 32-bit integer arithmetic, so it produces byte-for-byte
 * identical output on any platform. `java.util.Random` would also be specified, but tying the wire
 * format to a JDK class makes a future non-JVM receiver (a browser, a desktop build) harder than it
 * needs to be.
 */
internal class FrameRng(seq: Int) {
    // Mixed so that adjacent sequence numbers don't produce correlated first draws; a raw seq seed
    // makes consecutive frames pick overlapping block sets, which wastes camera time on duplicates.
    private var state: UInt = (seq.toUInt() * 2_654_435_761u) xor 0x9E3779B9u

    fun next(): UInt {
        var x = if (state == 0u) 0x1u else state
        x = x xor (x shl 13)
        x = x xor (x shr 17)
        x = x xor (x shl 5)
        state = x
        return x
    }
}
