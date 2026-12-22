/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Turns the analysis of the outgoing song's end (and, when known, the incoming song's start) into
 * a transition: where to start, for how long, where the next song starts, which style, and an
 * optional small tempo nudge on the incoming song.
 *
 * Style, first rule that applies: a fade-out is faded; matching tempos get a beat-aligned Filter
 * blend; clashing tempos, levels or keys echo out; an abrupt end cuts into a strong start or
 * rises into the next song; anything else fades.
 *
 * Length: clashing tempos or keys keep the overlap short (at most 4 s); matching tempos or
 * compatible keys ([Harmony.COMPATIBLE] on the Camelot wheel) blend for twice the configured
 * duration, both together for three times, up to 16 s. Keys only count when both are confident.
 * The tempo nudge keeps the pitch, so it doesn't change the keys.
 *
 * Tempos only match if the beats stay together: whatever tempo difference the nudge leaves
 * (none allowed, or too big to nudge) limits the blend to [MAX_DRIFT_BEATS] of drift, and
 * tempos that would drift apart within one bar count as clashing.
 */
object SmartMixPlanner {
    /** A transition and why it was planned that way. */
    data class Result(
        val plan: TransitionPlan,
        val reason: SmartMixReason,
    )

    /** [planWithReason] without the reason. */
    fun plan(
        outgoing: MixAnalysis,
        incoming: MixAnalysis?,
        trackDurationMs: Long,
        configuredDurationMs: Long,
        style: TransitionStyle?,
        allowTempoNudge: Boolean,
    ): TransitionPlan? = planWithReason(outgoing, incoming, trackDurationMs, configuredDurationMs, style, allowTempoNudge)?.plan

    /**
     * @param style the user's style, or null to choose one from the analysis.
     * @param allowTempoNudge whether the incoming song may play slightly faster or slower during
     *   the overlap to match the outgoing tempo.
     * @return null when [outgoing] doesn't belong to this track (another duration).
     */
    fun planWithReason(
        outgoing: MixAnalysis,
        incoming: MixAnalysis?,
        trackDurationMs: Long,
        configuredDurationMs: Long,
        style: TransitionStyle?,
        allowTempoNudge: Boolean,
    ): Result? {
        if (trackDurationMs <= 0 || abs(outgoing.trackDurationMs - trackDurationMs) > DURATION_TOLERANCE_MS) return null
        val endOfAudioMs = outgoing.endOfAudioMs.coerceAtMost(trackDurationMs)
        val latestStartMs = trackDurationMs - CUT_END_MARGIN_MS
        val earliestStartMs = outgoing.regionStartMs.coerceAtMost(latestStartMs)
        val outroMs = endOfAudioMs - outgoing.outroStartMs
        val fadesOut = outroMs >= FADE_OUT_MIN_MS
        val abruptEnd = outroMs < ABRUPT_END_MAX_MS

        val tempoRatio = incoming?.let { tempoRatio(outgoing, it) }
        val incomingSpeed = if (allowTempoNudge) nudgeSpeed(tempoRatio) else 1f
        val beatMs = outgoing.beatMs
        val alignedForMs = tempoRatio?.let { alignedForMs(beatMs, it / incomingSpeed) } ?: 0.0
        val tempoMatch =
            tempoRatio != null && abs(tempoRatio - 1) <= TEMPO_MATCH_TOLERANCE && alignedForMs >= beatMs * BEATS_PER_BAR
        val tempoClash = tempoRatio != null && !tempoMatch
        val levelClash = incoming != null && abs(outgoing.bodyDb - incoming.bodyDb) >= LEVEL_CLASH_DB
        val incomingStartsStrong = incoming != null && incoming.introEndMs - incoming.audioStartMs <= STRONG_START_MS
        val harmony = incoming?.let { harmony(outgoing, it) }
        val keysMatch = harmony == Harmony.COMPATIBLE
        val keyClash = harmony == Harmony.CLASH

        val styleReason =
            when {
                style != null -> null
                fadesOut -> StyleReason.FADES_OUT
                tempoMatch -> StyleReason.TEMPO_MATCH
                tempoClash -> StyleReason.TEMPO_CLASH
                keyClash -> StyleReason.KEY_CLASH
                levelClash -> StyleReason.LEVEL_CLASH
                abruptEnd && incomingStartsStrong -> StyleReason.ABRUPT_END_STRONG_START
                abruptEnd -> StyleReason.ABRUPT_END
                else -> StyleReason.DEFAULT
            }
        val chosenStyle = style ?: styleReason?.style ?: TransitionStyle.FADE
        val incomingStartMs = incoming?.let(::introSkipMs)

        if (chosenStyle == TransitionStyle.CUT) {
            val plan =
                TransitionPlan(
                    startPositionMs = endOfAudioMs.coerceIn(earliestStartMs, latestStartMs),
                    durationMs = 0L,
                    incomingStartMs = incomingStartMs,
                    style = chosenStyle,
                    allowEarlyStart = false,
                )
            // Nothing overlaps, so the tempos don't meet
            return Result(plan, SmartMixReason(style = styleReason, tempo = null, harmony = harmony, withIncoming = incoming != null))
        }

        var targetMs =
            when {
                tempoClash || keyClash -> configuredDurationMs.coerceAtMost(CLASH_MAX_MS)
                tempoMatch && keysMatch -> (configuredDurationMs * 3).coerceAtMost(MAX_BLEND_MS)
                tempoMatch || keysMatch -> (configuredDurationMs * 2).coerceAtMost(MAX_BLEND_MS)
                else -> configuredDurationMs
            }
        if (tempoMatch) targetMs = targetMs.coerceAtMost(alignedForMs.toLong())
        var durationMs =
            if (tempoMatch) {
                // Whole bars (or beats, for short blends) of the outgoing song
                val unitMs = if (targetMs >= beatMs * BEATS_PER_BAR) beatMs * BEATS_PER_BAR else beatMs
                (floor(targetMs / unitMs).coerceAtLeast(1.0) * unitMs).roundToLong()
            } else {
                targetMs
            }

        // A fade-out is where the song is already leaving; skip at most part of it
        var startMs =
            if (fadesOut) {
                maxOf(outgoing.outroStartMs, endOfAudioMs - durationMs - MAX_OUTRO_SKIP_MS)
            } else {
                endOfAudioMs - durationMs
            }

        if (tempoMatch && incoming != null && beatMs > 0) {
            // Land the incoming song's first beat on a beat of the outgoing one. Rounding down
            // keeps the overlap within the outgoing song's audio.
            val leadInMs = (incoming.firstBeatMs - (incomingStartMs ?: 0L)).coerceAtLeast(0L) / incomingSpeed.toDouble()
            val beats = floor((startMs + leadInMs - outgoing.beatPhaseMs) / beatMs)
            startMs = (outgoing.beatPhaseMs + beats * beatMs - leadInMs).roundToLong()
        }
        startMs = startMs.coerceIn(earliestStartMs, latestStartMs)
        // Don't keep the incoming song fading in long after the outgoing one has ended
        durationMs = durationMs.coerceAtMost(endOfAudioMs - startMs + END_OVERHANG_MS).coerceAtLeast(MIN_DURATION_MS)

        val plan =
            TransitionPlan(
                startPositionMs = startMs,
                durationMs = durationMs,
                incomingStartMs = incomingStartMs,
                style = chosenStyle,
                allowEarlyStart = false,
                echoDelayMs = echoDelayMs(outgoing),
                incomingSpeed = incomingSpeed,
            )
        val tempoFit =
            when {
                tempoMatch && incomingSpeed != 1f -> TempoFit.MATCHED
                tempoMatch -> TempoFit.ALIGNED
                tempoClash -> TempoFit.TOO_FAR
                else -> null
            }
        return Result(plan, SmartMixReason(style = styleReason, tempo = tempoFit, harmony = harmony, withIncoming = incoming != null))
    }

    /**
     * Outgoing over incoming tempo, folded by octaves to the nearest 1.0 (half and double time
     * mix fine), or null unless both tempos are confident.
     */
    fun tempoRatio(
        outgoing: MixAnalysis,
        incoming: MixAnalysis,
    ): Double? {
        if (!outgoing.hasConfidentTempo || !incoming.hasConfidentTempo) return null
        var ratio = outgoing.bpm.toDouble() / incoming.bpm
        while (ratio > OCTAVE_FOLD) ratio /= 2
        while (ratio < 1 / OCTAVE_FOLD) ratio *= 2
        return ratio
    }

    /** How the songs' keys go together, or null unless both are confident. */
    fun harmony(
        outgoing: MixAnalysis,
        incoming: MixAnalysis,
    ): Harmony? {
        val outgoingKey = outgoing.musicalKey?.takeIf { it.isConfident } ?: return null
        val incomingKey = incoming.musicalKey?.takeIf { it.isConfident } ?: return null
        return outgoingKey.harmonyWith(incomingKey)
    }

    /** Speed for the incoming song that matches [tempoRatio], or 1 when the tempos are too far apart or already match. */
    fun nudgeSpeed(tempoRatio: Double?): Float =
        if (tempoRatio != null && abs(tempoRatio - 1) in MIN_TEMPO_NUDGE..MAX_TEMPO_NUDGE) tempoRatio.toFloat() else 1f

    /**
     * How long two beat grids stay within [MAX_DRIFT_BEATS] of each other when their tempos
     * differ by [tempoRatio] (after any nudge); unlimited when they don't differ.
     */
    fun alignedForMs(
        beatMs: Double,
        tempoRatio: Double,
    ): Double {
        val drift = abs(tempoRatio - 1)
        return if (drift < MIN_DRIFT) Double.MAX_VALUE else beatMs * MAX_DRIFT_BEATS / drift
    }

    /** Echo repeats synced to the outgoing tempo, when it is known. */
    fun echoDelayMs(outgoing: MixAnalysis): Long? =
        if (outgoing.hasConfidentTempo) (outgoing.beatMs * ECHO_BEATS).roundToLong() else null

    // Same rules as the level-meter intro skip: only real leading silence, never half the song
    fun introSkipMs(incoming: MixAnalysis): Long {
        val silenceMs = incoming.audioStartMs
        if (silenceMs < INTRO_SKIP_MIN_MS || silenceMs >= incoming.trackDurationMs / 2) return 0L
        return (silenceMs - INTRO_SKIP_PREROLL_MS).coerceAtMost(INTRO_SKIP_MAX_MS)
    }

    private const val DURATION_TOLERANCE_MS = 2_000L
    private const val CUT_END_MARGIN_MS = 150L
    private const val FADE_OUT_MIN_MS = 3_000L
    private const val ABRUPT_END_MAX_MS = 1_500L
    private const val STRONG_START_MS = 1_000L
    private const val TEMPO_MATCH_TOLERANCE = 0.06
    private const val MIN_TEMPO_NUDGE = 0.005
    private const val MAX_TEMPO_NUDGE = 0.05
    private const val OCTAVE_FOLD = 1.414

    // A tenth of a beat (50 ms at 120 BPM) apart is where kicks start to flam
    private const val MAX_DRIFT_BEATS = 0.1
    private const val MIN_DRIFT = 1e-6
    private const val LEVEL_CLASH_DB = 8f
    private const val MAX_BLEND_MS = 16_000L
    private const val CLASH_MAX_MS = 4_000L
    private const val MIN_DURATION_MS = 1_000L
    private const val END_OVERHANG_MS = 500L
    private const val MAX_OUTRO_SKIP_MS = 8_000L
    private const val BEATS_PER_BAR = 4
    private const val ECHO_BEATS = 0.75
    private const val INTRO_SKIP_MIN_MS = 500L
    private const val INTRO_SKIP_MAX_MS = 10_000L
    private const val INTRO_SKIP_PREROLL_MS = 100L
}

/** Why smart mix picked a style, in the order its rules are checked. */
enum class StyleReason(
    val style: TransitionStyle,
) {
    FADES_OUT(TransitionStyle.FADE),
    TEMPO_MATCH(TransitionStyle.FILTER),
    TEMPO_CLASH(TransitionStyle.ECHO),
    KEY_CLASH(TransitionStyle.ECHO),
    LEVEL_CLASH(TransitionStyle.ECHO),
    ABRUPT_END_STRONG_START(TransitionStyle.CUT),
    ABRUPT_END(TransitionStyle.RISE),
    DEFAULT(TransitionStyle.FADE),
}

enum class TempoFit {
    /** The incoming song is nudged to the outgoing tempo, with the beats aligned. */
    MATCHED,

    /** Close enough without a nudge (or none allowed); the beats are aligned. */
    ALIGNED,
    TOO_FAR,
}

/**
 * Why smart mix planned a transition the way it did.
 *
 * @param style null when the user's style was used.
 * @param tempo null when a tempo is unknown, or nothing overlaps.
 * @param harmony null unless both keys are confident.
 * @param withIncoming false when planned from the outgoing song alone.
 */
data class SmartMixReason(
    val style: StyleReason?,
    val tempo: TempoFit?,
    val harmony: Harmony?,
    val withIncoming: Boolean,
)
