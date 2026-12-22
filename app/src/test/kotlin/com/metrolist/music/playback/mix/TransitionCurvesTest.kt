/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TransitionCurvesTest {
    private val curve = listOf(CurvePoint(0.2f, 1f), CurvePoint(0.4f, 0.5f), CurvePoint(0.8f, 0f))

    @Test
    fun `a curve is linear between its points and holds outside them`() {
        assertEquals(1.0, curve.at(0.0), EPSILON)
        assertEquals(1.0, curve.at(0.2), EPSILON)
        assertEquals(0.75, curve.at(0.3), EPSILON)
        assertEquals(0.25, curve.at(0.6), EPSILON)
        assertEquals(0.0, curve.at(1.0), EPSILON)
    }

    @Test
    fun `odd curves from another device stay in range`() {
        assertEquals(1.0, emptyList<CurvePoint>().at(0.5), EPSILON)
        assertEquals(1.0, listOf(CurvePoint(0f, 7f)).at(0.5), EPSILON)
        // Two points at the same time are a step
        val step = listOf(CurvePoint(0f, 1f), CurvePoint(0.5f, 1f), CurvePoint(0.5f, 0f))
        assertEquals(1.0, step.at(0.5), EPSILON)
        assertEquals(0.0, step.at(0.51), EPSILON)
    }

    @Test
    fun `a dragged point stays between its neighbours and in range`() {
        assertEquals(CurvePoint(0.8f, 0.3f), curve.withPoint(1, 0.95f, 0.3f, outgoing = true)[1])
        assertEquals(CurvePoint(0.3f, 1f), curve.withPoint(1, 0.3f, 1.4f, outgoing = true)[1])
        assertEquals(CurvePoint(1f, 0f), curve.withPoint(2, 2f, -1f, outgoing = true)[2])
    }

    @Test
    fun `the point where a song plays on its own only moves in time`() {
        assertEquals(CurvePoint(0.1f, 1f), curve.withPoint(0, 0.1f, 0.4f, outgoing = true)[0])
        val incoming = listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.5f), CurvePoint(1f, 1f))
        assertEquals(CurvePoint(0.9f, 1f), incoming.withPoint(2, 0.9f, 0.4f, outgoing = false)[2])
        assertEquals(CurvePoint(0f, 0.4f), incoming.withPoint(0, 0f, 0.4f, outgoing = false)[0])
    }

    @Test
    fun `every preset has three ordered points and joins up with the songs playing on their own`() {
        val all =
            VolumePreset.entries.map { it.applyTo(TransitionCurves()) } +
                EqPreset.entries.map { it.applyTo(TransitionCurves()) } +
                FilterPreset.entries.map { it.applyTo(TransitionCurves()) }
        for (curves in all) {
            for (kind in CurveKind.entries) {
                for ((song, joint) in listOf(curves.outgoing to 0, curves.incoming to 2)) {
                    val points = song[kind]
                    assertEquals(3, points.size)
                    assertEquals(points.sortedBy { it.t }, points)
                    assertEquals(1f, points[joint].v)
                }
            }
        }
    }

    @Test
    fun `presets are recognised, and only for what they set`() {
        for (style in TransitionStyle.entries) {
            val curves = TransitionCurves.of(style)
            assertEquals(1, VolumePreset.entries.count { it.matches(curves) })
            assertEquals(1, EqPreset.entries.count { it.matches(curves) })
            assertEquals(1, FilterPreset.entries.count { it.matches(curves) })
        }
        val swapped = EqPreset.BASS_SWAP.applyTo(TransitionCurves.of(TransitionStyle.FILTER))
        assertTrue(FilterPreset.SWEEP.matches(swapped))
    }

    @Test
    fun `style presets follow the shapes the styles play without curves`() {
        val fade = TransitionCurves.of(TransitionStyle.FADE)
        val filter = TransitionCurves.of(TransitionStyle.FILTER)
        for (step in 0..20) {
            val p = step / 20.0
            assertEquals((1 - p).pow(2), fade.outgoing.volume.at(p), 0.07)
            assertEquals(1 - (1 - p).pow(2), fade.incoming.volume.at(p), 0.07)
            if (p in 0.2..1.0) {
                val outgoingOctaves = octaves(highPassHz(filter.outgoing.filter.at(p)), 40.0 * 37.5.pow(p.pow(0.6)))
                assertEquals(0.0, outgoingOctaves, 0.8)
            }
            val incomingOctaves = octaves(lowPassHz(filter.incoming.filter.at(p)), 400.0 * 50.0.pow((p / 0.9).coerceAtMost(1.0).pow(1.5)))
            assertEquals(0.0, incomingOctaves, 0.8)
        }
        // One bassline at a time around the swap
        assertEquals(0.0, filter.incoming.low.at(0.45), EPSILON)
        assertEquals(1.0, filter.incoming.low.at(0.55), EPSILON)
        val rise = TransitionCurves.of(TransitionStyle.RISE)
        assertEquals(0.0, rise.incoming.low.at(0.7), EPSILON)
        assertEquals(1.0, rise.incoming.low.at(0.85), EPSILON)
    }

    @Test
    fun `flat EQ and filter need no audio effect`() {
        assertFalse(TransitionCurves.of(TransitionStyle.FADE).outgoing.hasFx)
        assertTrue(TransitionCurves.of(TransitionStyle.FILTER).incoming.hasFx)
    }

    private fun octaves(
        a: Double,
        b: Double,
    ) = kotlin.math.log2(a / b)

    private companion object {
        const val EPSILON = 1e-6
    }
}
