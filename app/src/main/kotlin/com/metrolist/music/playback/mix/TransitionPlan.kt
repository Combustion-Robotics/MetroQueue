/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlin.math.ceil
import kotlin.math.roundToLong

enum class TransitionStyle {
    FADE,

    /** Outgoing high-pass sweep, incoming low-pass opening up. */
    FILTER,

    /** Outgoing echo tail while its dry signal fades. */
    ECHO,

    /** Outgoing high-pass sweep with a slight lift, incoming bass held back until the drop. */
    RISE,

    /** No overlap: the incoming track starts at full volume at the start point. */
    CUT,
}

/**
 * How MusicService moves from the current track into the next one.
 *
 * @param startPositionMs position in the outgoing track at which the transition starts at the latest.
 * @param durationMs length of the overlap, in media time of the outgoing track.
 * @param incomingStartMs where the incoming track starts; null lets the engine skip its silent intro.
 * @param style how the two tracks are blended; every style but [TransitionStyle.CUT] keeps the fade curve.
 * @param allowEarlyStart whether the transition may start before [startPositionMs] once the
 *   outgoing track has audibly ended (faded out or gone silent).
 * @param echoDelayMs echo repeat interval for [TransitionStyle.ECHO] (e.g. synced to the tempo);
 *   null uses the default.
 * @param incomingSpeed playback speed of the incoming track during the overlap, e.g. 1.03 to match
 *   the outgoing tempo; it returns to normal speed in a few steps afterwards.
 * @param curves shapes to play instead of the style's own; null plays [style] as it is.
 */
data class TransitionPlan(
    val startPositionMs: Long,
    val durationMs: Long,
    val incomingStartMs: Long? = null,
    val style: TransitionStyle = TransitionStyle.FADE,
    val allowEarlyStart: Boolean = true,
    val echoDelayMs: Long? = null,
    val incomingSpeed: Float = 1f,
    val curves: TransitionCurves? = null,
) {
    /**
     * This transition started no earlier than [earliestStartMs], for a plan that is only ready
     * once its start has passed: it ends where it would have and overlaps for less. The start
     * moves by whole beats when [beatMs] is known, so beats aligned stay aligned. Null when less
     * than [minDurationMs] of overlap would be left.
     */
    fun startingNoEarlierThan(
        earliestStartMs: Long,
        beatMs: Double,
        minDurationMs: Long = MIN_LATE_DURATION_MS,
    ): TransitionPlan? {
        if (earliestStartMs <= startPositionMs) return this
        val lateMs = (earliestStartMs - startPositionMs).toDouble()
        val shiftMs = (if (beatMs > 0.0) ceil(lateMs / beatMs) * beatMs else lateMs).roundToLong()
        if (style == TransitionStyle.CUT || durationMs - shiftMs < minDurationMs) return null
        return copy(startPositionMs = startPositionMs + shiftMs, durationMs = durationMs - shiftMs)
    }

    companion object {
        const val MIN_LATE_DURATION_MS = 1_000L
    }
}

/** Where the transition out of a song comes from, in the order the engine checks. */
enum class TransitionSource { OFF, CUSTOM, GAPLESS, SMART, CROSSFADE }

/**
 * The transition the engine plans between two songs, for showing what it will do.
 *
 * @param plan null when no transition plays (Mix off, gapless album).
 * @param reason smart mix's reasons; null for other sources, or before the outgoing song is analysed.
 * @param fallback why smart mix fell back to a plain crossfade; null when it didn't.
 */
data class PlannedTransition(
    val source: TransitionSource,
    val plan: TransitionPlan? = null,
    val reason: SmartMixReason? = null,
    val fallback: SmartMixFallback? = null,
)

/** Why smart mix played a plain crossfade instead of a transition planned from the analysis. */
enum class SmartMixFallback {
    /** The end of the current song isn't analysed yet, e.g. not cached far enough. */
    NOT_ANALYSED_YET,

    /** The end of the current song can't be analysed: never fully cached, or undecodable. */
    NOT_ANALYSABLE,

    /** The analysis came too late for any overlap to be left. */
    TOO_LATE,
}
