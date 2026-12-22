/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import kotlin.math.roundToInt

/** Tempo and key of a song, and how clear they are (0..1). */
@Serializable
data class TempoKey(
    val bpm: Float = 0f,
    val bpmConfidence: Float = 0f,
    val key: MusicalKey? = null,
) {
    val tempo: Float?
        get() = bpm.takeIf { it > 0f && bpmConfidence >= MixAnalysis.CONFIDENT_TEMPO }

    val confidentKey: MusicalKey?
        get() = key?.takeIf { it.isConfident }

    val isKnown: Boolean
        get() = tempo != null || confidentKey != null

    /** e.g. "124 · 8A", or only the part that is clear; null when neither is. */
    val label: String?
        get() =
            listOfNotNull(tempo?.roundToInt()?.toString(), confidentKey?.camelotCode)
                .joinToString(" · ")
                .ifEmpty { null }

    /** The clearer tempo and the clearer key of the two, e.g. from the start and the end of a song. */
    fun mergedWith(other: TempoKey): TempoKey {
        val tempo = if (other.bpmConfidence > bpmConfidence) other else this
        return TempoKey(tempo.bpm, tempo.bpmConfidence, listOfNotNull(key, other.key).maxByOrNull { it.confidence })
    }
}

val MixAnalysis.tempoKey: TempoKey
    get() = TempoKey(bpm, bpmConfidence, musicalKey)

/**
 * [TempoKey] of every song analysed so far, small enough to keep in memory for song rows. Stored
 * as one JSON line per change, the last line for a song being the current one. Call [load] and
 * [add] from one thread.
 */
class TempoKeyIndex(
    private val file: File,
) {
    @Serializable
    private class Line(
        val id: String,
        val value: TempoKey,
    )

    private val _entries = MutableStateFlow<Map<String, TempoKey>>(emptyMap())
    val entries: StateFlow<Map<String, TempoKey>> = _entries.asStateFlow()

    /** Reads the file; without one, starts with [initial] (what was analysed before the index existed). */
    fun load(initial: () -> List<Pair<String, TempoKey>>) {
        if (!file.exists()) {
            initial().forEach { (id, value) -> add(id, value) }
            return
        }
        val stored = HashMap<String, TempoKey>()
        try {
            file.forEachLine { line ->
                // A line may be cut off when the app was killed while writing it
                runCatching { json.decodeFromString(Line.serializer(), line) }.onSuccess { stored[it.id] = it.value }
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to read the tempo and key index")
        }
        _entries.value = stored
    }

    fun add(
        mediaId: String,
        value: TempoKey,
    ) {
        val known = _entries.value[mediaId]
        val merged = known?.mergedWith(value) ?: value
        if (merged == known) return
        _entries.value += mediaId to merged
        try {
            // The newline goes first, so a line cut off before doesn't spoil this one
            file.appendText("\n" + json.encodeToString(Line.serializer(), Line(mediaId, merged)))
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to save the tempo and key index")
        }
    }

    private companion object {
        const val TAG = "TempoKeyIndex"
        val json = Json { ignoreUnknownKeys = true }
    }
}
