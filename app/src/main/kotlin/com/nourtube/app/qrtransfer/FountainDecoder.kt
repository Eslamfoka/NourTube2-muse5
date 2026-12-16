package com.nourtube.app.qrtransfer

/**
 * Rebuilds a payload from fountain-coded frames arriving in any order, with gaps and duplicates.
 *
 * **Belief propagation ("peeling"), not Gaussian elimination.** Repeatedly: find a frame that is
 * down to one unknown block — that frame *is* that block — then XOR the newly known block out of
 * every other frame that references it, which may reduce those to one unknown in turn, and cascade.
 * It is O(frames × degree) rather than O(K³), which is what makes it viable on a phone while a
 * camera is also running.
 *
 * Feed it with [offer]; it reports [isComplete] and hands back the payload from [result]. Frames for
 * a different session are rejected, so pointing the camera at a restarted sender doesn't mix two
 * files together.
 */
class FountainDecoder(
    val header: FrameHeader,
) {
    /** Recovered blocks, null until known. */
    private val blocks = arrayOfNulls<ByteArray>(header.blockCount)

    /** Frames not yet reduced to a known block: the still-unknown indices and the running XOR. */
    private data class Pending(val unknown: MutableSet<Int>, val value: ByteArray)

    private val pending = mutableListOf<Pending>()

    /** Sequence numbers already seen — a camera re-reads the same frame many times over. */
    private val seenSeq = HashSet<Int>()

    var recoveredCount: Int = 0
        private set

    val isComplete: Boolean get() = recoveredCount >= header.blockCount

    /** Distinct frames taken in. Progress is shown against this, not against raw camera reads. */
    var acceptedFrames: Int = 0
        private set

    /**
     * Takes one decoded frame. Returns true if it was new and useful.
     *
     * Duplicates are dropped on sight: at 30 frames a second a camera will read the same QR code
     * repeatedly, and letting those through would inflate the progress bar to 100% while the file
     * stayed unfinished.
     */
    fun offer(frame: DecodedFrame): Boolean {
        if (frame.header.sessionId != header.sessionId) return false
        if (isComplete) return false
        if (!seenSeq.add(frame.header.seq)) return false
        acceptedFrames++

        val indices = FountainCode.selectBlocks(frame.header.seq, header.blockCount)
        val unknown = mutableSetOf<Int>()
        val value = frame.payload.copyOf()
        for (index in indices) {
            val known = blocks[index]
            if (known != null) xorInto(value, known) else unknown.add(index)
        }
        when (unknown.size) {
            0 -> return true // Carried nothing new; harmless.
            1 -> {
                solve(unknown.first(), value)
                return true
            }
            else -> {
                pending.add(Pending(unknown, value))
                return true
            }
        }
    }

    /**
     * Records block [index] and cascades: every pending frame that referenced it loses one unknown,
     * and any that drops to a single unknown is itself solved, which may cascade again.
     *
     * Iterative with an explicit work list rather than recursive — a long chain on a large file
     * would otherwise be able to overflow the stack, and a crash mid-transfer is the one failure
     * mode this whole design exists to avoid.
     */
    private fun solve(index: Int, value: ByteArray) {
        val work = ArrayDeque<Pair<Int, ByteArray>>()
        work.add(index to value)
        while (work.isNotEmpty()) {
            val (blockIndex, blockValue) = work.removeFirst()
            if (blocks[blockIndex] != null) continue
            blocks[blockIndex] = blockValue
            recoveredCount++

            val iterator = pending.iterator()
            val solved = mutableListOf<Pair<Int, ByteArray>>()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (!entry.unknown.remove(blockIndex)) continue
                xorInto(entry.value, blockValue)
                when (entry.unknown.size) {
                    0 -> iterator.remove() // Became redundant; nothing to learn from it.
                    1 -> {
                        solved.add(entry.unknown.first() to entry.value)
                        iterator.remove()
                    }
                }
            }
            work.addAll(solved)
        }
    }

    /**
     * The finished payload, or null while blocks are still missing. Trimmed to the header's real
     * byte count so the last block's zero padding doesn't end up in the file.
     */
    fun result(): ByteArray? {
        if (!isComplete) return null
        val out = ByteArray(header.totalBytes)
        var offset = 0
        for (block in blocks) {
            if (block == null) return null
            val take = minOf(header.blockSize, header.totalBytes - offset)
            if (take <= 0) break
            block.copyInto(out, offset, 0, take)
            offset += take
        }
        return out
    }

    /** 0f..1f, by blocks recovered — the only measure that reflects actual progress. */
    fun progress(): Float =
        if (header.blockCount == 0) 1f else recoveredCount.toFloat() / header.blockCount

    private fun xorInto(target: ByteArray, other: ByteArray) {
        val n = minOf(target.size, other.size)
        for (i in 0 until n) target[i] = (target[i].toInt() xor other[i].toInt()).toByte()
    }
}
