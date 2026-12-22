/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Puts songs in an order where each one mixes well into the next, by tempo and key. */
object SmartReorder {
    /**
     * The indices of [songs] in their new order. The first song stays first; after it always comes
     * the closest song left. Songs without a clear tempo or key keep their order, at the end.
     */
    fun order(songs: List<TempoKey?>): List<Int> {
        if (songs.isEmpty()) return emptyList()
        val (known, unknown) = songs.indices.drop(1).partition { songs[it]?.isKnown == true }
        val left = known.toMutableList()
        val order = mutableListOf(0)
        while (left.isNotEmpty()) {
            val last = songs[order.last()]
            // minBy takes the first of equals, so ties keep their order
            val next = left.minBy { cost(last, songs[it]) }
            left.remove(next)
            order += next
        }
        return order + unknown
    }

    private fun cost(
        from: TempoKey?,
        to: TempoKey?,
    ): Double = tempoCost(from?.tempo, to?.tempo) + keyCost(from?.confidentKey, to?.confidentKey)

    /** 1 for each [TEMPO_STEP] of difference; half and double time count as the same tempo. */
    private fun tempoCost(
        from: Float?,
        to: Float?,
    ): Double {
        if (from == null || to == null) return UNKNOWN_COST
        val octaves = log2(to.toDouble() / from)
        return (2.0.pow(abs(octaves - octaves.roundToInt())) - 1) / TEMPO_STEP
    }

    /** 0 for the same key, 1 for a neighbour on the Camelot wheel, up to [MAX_KEY_COST]. */
    private fun keyCost(
        from: MusicalKey?,
        to: MusicalKey?,
    ): Double {
        if (from == null || to == null) return UNKNOWN_COST
        val steps = abs(from.camelotNumber - to.camelotNumber).let { minOf(it, 12 - it) }
        val mode = if (from.minor == to.minor) 0 else 1
        return (steps + mode).toDouble().coerceAtMost(MAX_KEY_COST)
    }

    // About the widest gap smart mix still matches
    private const val TEMPO_STEP = 0.06

    // Beyond this keys clash, however far apart
    private const val MAX_KEY_COST = 3.0

    // Between a match and a clash
    private const val UNKNOWN_COST = 2.0
}
