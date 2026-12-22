/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlinx.serialization.Serializable
import kotlin.math.pow

/** A value [v] (0..1) at [t] (0..1 across the overlap). */
@Serializable
data class CurvePoint(
    val t: Float,
    val v: Float,
)

/** Three points in order of time; linear between them, and holding the first and last value outside. */
typealias Curve = List<CurvePoint>

enum class CurveKind { VOLUME, LOW, MID, HIGH, FILTER }

/** One song's side of a transition. 1 is always untouched: full volume, flat EQ band, open filter. */
@Serializable
data class SongCurves(
    val volume: Curve = FLAT,
    val low: Curve = FLAT,
    val mid: Curve = FLAT,
    val high: Curve = FLAT,
    /** High-pass on the outgoing song, low-pass on the incoming one. */
    val filter: Curve = FLAT,
) {
    /** Whether anything but the volume changes. */
    val hasFx: Boolean get() = !(low.isFlat && mid.isFlat && high.isFlat && filter.isFlat)

    operator fun get(kind: CurveKind): Curve =
        when (kind) {
            CurveKind.VOLUME -> volume
            CurveKind.LOW -> low
            CurveKind.MID -> mid
            CurveKind.HIGH -> high
            CurveKind.FILTER -> filter
        }

    fun with(
        kind: CurveKind,
        curve: Curve,
    ): SongCurves =
        when (kind) {
            CurveKind.VOLUME -> copy(volume = curve)
            CurveKind.LOW -> copy(low = curve)
            CurveKind.MID -> copy(mid = curve)
            CurveKind.HIGH -> copy(high = curve)
            CurveKind.FILTER -> copy(filter = curve)
        }
}

/**
 * What the user drew for a transition, instead of its style's built-in shapes. The style still
 * decides whether there is an echo, and is what versions without curves play.
 */
@Serializable
data class TransitionCurves(
    val outgoing: SongCurves = SongCurves(),
    val incoming: SongCurves = SongCurves(),
) {
    companion object {
        /** The presets closest to what [style] plays without curves. */
        fun of(style: TransitionStyle): TransitionCurves {
            val volume = VolumePreset.SMOOTH.applyTo(TransitionCurves())
            return when (style) {
                TransitionStyle.FADE, TransitionStyle.ECHO, TransitionStyle.CUT -> volume
                TransitionStyle.FILTER -> FilterPreset.SWEEP.applyTo(EqPreset.BASS_SWAP.applyTo(volume))
                TransitionStyle.RISE -> FilterPreset.SWEEP_OUT.applyTo(EqPreset.BASS_DROP.applyTo(volume))
            }
        }
    }
}

enum class VolumePreset(
    private val outgoing: Curve,
    private val incoming: Curve,
) {
    /** The engine's own fade. */
    SMOOTH(curve(0f, 1f, 0.5f, 0.25f, 1f, 0f), curve(0f, 0f, 0.5f, 0.75f, 1f, 1f)),

    /** Equal power: no dip in the middle. */
    EVEN(curve(0f, 1f, 0.5f, 0.71f, 1f, 0f), curve(0f, 0f, 0.5f, 0.71f, 1f, 1f)),
    QUICK_SWAP(curve(0.45f, 1f, 0.5f, 0.5f, 0.55f, 0f), curve(0.45f, 0f, 0.5f, 0.5f, 0.55f, 1f)),
    HOLD_THEN_DROP(curve(0f, 1f, 0.75f, 1f, 1f, 0f), curve(0f, 0f, 0.25f, 1f, 1f, 1f)),
    SLOW_BUILD(curve(0f, 1f, 0.6f, 0.8f, 1f, 0f), curve(0f, 0f, 0.7f, 0.3f, 1f, 1f)),
    BOTH_FULL(FLAT, FLAT),
    ;

    fun applyTo(curves: TransitionCurves) =
        TransitionCurves(curves.outgoing.copy(volume = outgoing), curves.incoming.copy(volume = incoming))

    fun matches(curves: TransitionCurves) = applyTo(curves) == curves
}

enum class EqPreset(
    private val outgoing: SongCurves,
    private val incoming: SongCurves,
) {
    FLAT(SongCurves(), SongCurves()),

    /** One bassline at a time, swapped halfway. */
    BASS_SWAP(SongCurves(low = OUT_AT_HALF), SongCurves(low = IN_AT_HALF)),
    BASS_BLEND(SongCurves(low = OUT_SLOWLY), SongCurves(low = IN_SLOWLY)),

    /** The bass goes, and comes back with the new song. */
    BASS_DROP(SongCurves(low = OUT_AT_HALF), SongCurves(low = curve(0f, 0f, 0.7f, 0f, 0.85f, 1f))),

    /** Mids, where voices are, one song at a time. */
    VOCAL_SWAP(SongCurves(mid = OUT_AT_HALF), SongCurves(mid = IN_AT_HALF)),

    /** Highs first, then mids, then the bass. */
    BAND_BY_BAND(
        SongCurves(
            low = curve(0.7f, 1f, 0.75f, 0.5f, 0.8f, 0f),
            mid = OUT_AT_HALF,
            high = curve(0.2f, 1f, 0.25f, 0.5f, 0.3f, 0f),
        ),
        SongCurves(
            low = curve(0.7f, 0f, 0.75f, 0.5f, 0.8f, 1f),
            mid = IN_AT_HALF,
            high = curve(0.2f, 0f, 0.25f, 0.5f, 0.3f, 1f),
        ),
    ),
    ;

    fun applyTo(curves: TransitionCurves) =
        TransitionCurves(
            curves.outgoing.copy(low = outgoing.low, mid = outgoing.mid, high = outgoing.high),
            curves.incoming.copy(low = incoming.low, mid = incoming.mid, high = incoming.high),
        )

    fun matches(curves: TransitionCurves) = applyTo(curves) == curves
}

enum class FilterPreset(
    private val outgoing: Curve,
    private val incoming: Curve,
) {
    OFF(FLAT, FLAT),

    /** The outgoing song thins out while the incoming one opens up. */
    SWEEP(SWEEP_CLOSE, SWEEP_OPEN),
    SWEEP_OUT(SWEEP_CLOSE, FLAT),
    OPEN_UP(FLAT, SWEEP_OPEN),
    LATE_SWEEP(curve(0f, 1f, 0.6f, 1f, 1f, 0f), curve(0f, 0f, 0.6f, 0f, 1f, 1f)),
    QUICK_SWEEP(OUT_AT_HALF, IN_AT_HALF),
    ;

    fun applyTo(curves: TransitionCurves) =
        TransitionCurves(curves.outgoing.copy(filter = outgoing), curves.incoming.copy(filter = incoming))

    fun matches(curves: TransitionCurves) = applyTo(curves) == curves
}

private val FLAT: Curve = curve(0f, 1f, 0.5f, 1f, 1f, 1f)
private val OUT_AT_HALF: Curve = curve(0.45f, 1f, 0.5f, 0.5f, 0.55f, 0f)
private val IN_AT_HALF: Curve = curve(0.45f, 0f, 0.5f, 0.5f, 0.55f, 1f)
private val OUT_SLOWLY: Curve = curve(0f, 1f, 0.5f, 0.5f, 1f, 0f)
private val IN_SLOWLY: Curve = curve(0f, 0f, 0.5f, 0.5f, 1f, 1f)
private val SWEEP_CLOSE: Curve = curve(0f, 1f, 0.3f, 0.43f, 1f, 0f)
private val SWEEP_OPEN: Curve = curve(0f, 0f, 0.5f, 0.41f, 0.9f, 1f)

private fun curve(
    t0: Float,
    v0: Float,
    t1: Float,
    v1: Float,
    t2: Float,
    v2: Float,
): Curve = listOf(CurvePoint(t0, v0), CurvePoint(t1, v1), CurvePoint(t2, v2))

val Curve.isFlat: Boolean get() = all { it.v == 1f }

/** The curve's value at [progress]. Called on the audio thread, so it doesn't allocate. */
fun Curve.at(progress: Double): Double {
    if (isEmpty()) return 1.0
    for (i in indices) {
        val point = this[i]
        if (progress > point.t) continue
        if (i == 0) return point.v.toDouble().coerceIn(0.0, 1.0)
        val previous = this[i - 1]
        val position = (progress - previous.t) / (point.t.toDouble() - previous.t)
        return (previous.v + (point.v - previous.v) * position).coerceIn(0.0, 1.0)
    }
    return last().v.toDouble().coerceIn(0.0, 1.0)
}

/**
 * The curve with point [index] dragged to ([t], [v]), kept between its neighbours. Where a song
 * goes over into playing on its own (the outgoing one's first point, the incoming one's last)
 * it is untouched, so there is no jump: that point only moves in time.
 */
fun Curve.withPoint(
    index: Int,
    t: Float,
    v: Float,
    outgoing: Boolean,
): Curve {
    val earliest = if (index == 0) 0f else this[index - 1].t
    val latest = if (index == lastIndex) 1f else this[index + 1].t
    val joint = index == if (outgoing) 0 else lastIndex
    val moved = CurvePoint(t.coerceIn(earliest, latest), if (joint) 1f else v.coerceIn(0f, 1f))
    return mapIndexed { i, point -> if (i == index) moved else point }
}

/** Gain of an EQ band whose curve is at [value]. */
fun eqGainDb(value: Double): Double = EQ_KILL_DB * (1.0 - value)

/** Cutoff of the outgoing song's filter at [value]. */
fun highPassHz(value: Double): Double = 1_500.0 * (20.0 / 1_500.0).pow(value)

/** Cutoff of the incoming song's filter at [value]. */
fun lowPassHz(value: Double): Double = 400.0 * (20_000.0 / 400.0).pow(value)

private const val EQ_KILL_DB = -26.0
