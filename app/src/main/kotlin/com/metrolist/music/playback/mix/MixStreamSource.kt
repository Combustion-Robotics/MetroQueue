/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import android.media.MediaDataSource
import java.io.IOException

/** Audio the decoder reads from. */
abstract class MixAudioSource : MediaDataSource() {
    /** A read failed, so what was decoded is incomplete. */
    @Volatile var readFailed = false
        protected set
}

/**
 * A song of [length] bytes read over the network, only the parts that are needed: [fetch] gets
 * whole blocks, which are kept, as MediaExtractor reads little by little and jumps back and forth.
 */
class MixStreamSource(
    private val length: Long,
    private val fetch: (position: Long, length: Int) -> ByteArray,
) : MixAudioSource() {
    private val blocks = HashMap<Long, ByteArray>()

    // MediaExtractor may call back from a binder thread
    @Synchronized
    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position >= length) return -1
        if (size == 0) return 0
        val index = position / BLOCK_BYTES
        val block =
            blocks.getOrPut(index) {
                val start = index * BLOCK_BYTES
                val expected = minOf(BLOCK_BYTES, length - start).toInt()
                try {
                    fetch(start, expected).also { if (it.size != expected) throw IOException("Got ${it.size} of $expected bytes") }
                } catch (e: Exception) {
                    readFailed = true
                    throw e as? IOException ?: IOException(e)
                }
            }
        val from = (position % BLOCK_BYTES).toInt()
        val count = minOf(size, block.size - from)
        block.copyInto(buffer, offset, from, from + count)
        return count
    }

    override fun getSize(): Long = length

    override fun close() = Unit

    private companion object {
        const val BLOCK_BYTES = 256 * 1024L
    }
}
