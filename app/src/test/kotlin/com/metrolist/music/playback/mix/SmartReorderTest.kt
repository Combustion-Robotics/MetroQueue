/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartReorderTest {
    private fun song(
        bpm: Float,
        key: MusicalKey? = null,
    ) = TempoKey(bpm, bpmConfidence = 1f, key = key)

    private fun key(
        tonic: Int,
        minor: Boolean = true,
        confidence: Float = 1f,
    ) = MusicalKey(tonic, minor, confidence)

    @Test
    fun `each song is followed by the closest tempo left`() {
        assertEquals(listOf(0, 3, 1, 2), SmartReorder.order(listOf(song(120f), song(128f), song(140f), song(123f))))
    }

    @Test
    fun `half and double time are the same tempo`() {
        assertEquals(listOf(0, 2, 1), SmartReorder.order(listOf(song(70f), song(80f), song(140f))))
    }

    @Test
    fun `compatible keys come before clashing ones at the same tempo`() {
        // A minor (8A), then E minor (9A) before E flat minor (2A)
        val songs = listOf(song(120f, key(9)), song(120f, key(3)), song(120f, key(4)))
        assertEquals(listOf(0, 2, 1), SmartReorder.order(songs))
    }

    @Test
    fun `songs without a clear tempo or key go last in their order`() {
        val unclear = TempoKey(bpm = 100f, bpmConfidence = 0.1f, key = key(9, confidence = 0.1f))
        val songs = listOf(song(120f), null, song(160f), unclear, song(121f), null)
        assertEquals(listOf(0, 4, 2, 1, 3, 5), SmartReorder.order(songs))
    }

    @Test
    fun `the first song stays first even when it is unknown`() {
        assertEquals(listOf(0, 1, 3, 2), SmartReorder.order(listOf(null, song(120f), song(150f), song(125f))))
    }

    @Test
    fun `equal songs keep their order`() {
        assertEquals((0 until 5).toList(), SmartReorder.order(List(5) { song(120f, key(9)) }))
        assertEquals(emptyList<Int>(), SmartReorder.order(emptyList()))
    }
}
