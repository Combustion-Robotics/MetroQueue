/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TransitionPlanTest {
    private val plan = TransitionPlan(startPositionMs = 200_000L, durationMs = 12_000L, style = TransitionStyle.FILTER)

    @Test
    fun `a plan still in time is kept`() {
        assertSame(plan, plan.startingNoEarlierThan(150_000L, beatMs = 500.0))
    }

    @Test
    fun `a late plan starts later and ends where it would have`() {
        val late = plan.startingNoEarlierThan(203_200L, beatMs = 0.0)!!

        assertEquals(203_200L, late.startPositionMs)
        assertEquals(plan.startPositionMs + plan.durationMs, late.startPositionMs + late.durationMs)
    }

    @Test
    fun `a late plan moves by whole beats`() {
        val late = plan.startingNoEarlierThan(203_200L, beatMs = 500.0)!!

        // 3.2 s late is 6.4 beats: start 7 beats later
        assertEquals(203_500L, late.startPositionMs)
        assertEquals(8_500L, late.durationMs)
    }

    @Test
    fun `too late leaves no transition`() {
        assertNull(plan.startingNoEarlierThan(211_500L, beatMs = 0.0))
        assertNull(TransitionPlan(200_000L, 0L, style = TransitionStyle.CUT).startingNoEarlierThan(200_001L, beatMs = 0.0))
    }
}
