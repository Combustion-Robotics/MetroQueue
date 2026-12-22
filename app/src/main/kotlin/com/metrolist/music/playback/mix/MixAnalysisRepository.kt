/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import android.content.Context
import android.os.Process
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Song analyses for smart mix: from the on-disk cache, or decoded from cached audio and analysed
 * on a single low-priority thread. Nothing is downloaded for it, except by [analyzeStream].
 */
@UnstableApi
class MixAnalysisRepository(
    context: Context,
    caches: List<Cache>,
) {
    sealed interface Outcome {
        class Ready(
            val analysis: MixAnalysis,
        ) : Outcome

        /** The audio isn't cached yet; asking again later may succeed. */
        data object Pending : Outcome

        /** This region can't be analysed. */
        data object Unavailable : Outcome
    }

    private val store = MixAnalysisStore(File(context.noBackupFilesDir, STORE_FILE))
    private val decoder = MixAudioDecoder(caches)
    private val dispatcher =
        Executors
            .newSingleThreadExecutor { runnable ->
                Thread(
                    {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                        runnable.run()
                    },
                    "MixAnalysis",
                )
            }.asCoroutineDispatcher()

    private val index = TempoKeyIndex(File(context.noBackupFilesDir, INDEX_FILE))
    private val indexLoad =
        CoroutineScope(dispatcher).launch { index.load { store.all().map { (mediaId, analysis) -> mediaId to analysis.tempoKey } } }

    /** Tempo and key by song id, of every song analysed so far; empty until loaded. */
    val tempoKeys: StateFlow<Map<String, TempoKey>> = index.entries

    /** [tempoKeys] once they are loaded. */
    suspend fun awaitTempoKeys(): Map<String, TempoKey> {
        indexLoad.join()
        return tempoKeys.value
    }

    // Confined to the analysis thread: regions that failed to decode or analyse in this session,
    // and how often decoding a region ran into uncached data
    private val unavailable = HashSet<String>()
    private val cacheMisses = HashMap<String, Int>()

    /**
     * A stored analysis from an older version gets what it lacks from cached audio, if it is
     * still cached: the [MixAnalysis.musicalKey], and with [withWaveform] the [MixAnalysis.waveform].
     */
    suspend fun analysis(
        mediaId: String,
        region: MixRegion,
        durationHintMs: Long,
        withWaveform: Boolean = false,
    ): Outcome =
        withContext(dispatcher) {
            val stored = store.get(mediaId, region)
            if (stored != null && stored.musicalKey != null && (stored.waveform != null || !withWaveform)) {
                return@withContext Outcome.Ready(stored)
            }
            val key = "${region.name}:$mediaId"
            if (stored != null) {
                if (key in unavailable) return@withContext Outcome.Ready(stored)
                val decoded = decode(mediaId, region, durationHintMs)
                if (decoded !is MixAudioDecoder.Result.Decoded) {
                    // Not cached may change later; anything else would fail again
                    if (decoded != MixAudioDecoder.Result.NotCached) markUnavailable(key)
                    return@withContext Outcome.Ready(stored)
                }
                val pcm = decoded.pcm
                // The rest stays as analysed before
                val updated =
                    stored.copy(
                        waveform = stored.waveform ?: MixAnalyzer.waveform(pcm.samples, pcm.sampleRate, pcm.startMs),
                        musicalKey = stored.musicalKey ?: MixAnalyzer.estimateKey(regionSamples(pcm, region).first, pcm.sampleRate),
                    )
                save(mediaId, region, updated)
                return@withContext Outcome.Ready(updated)
            }
            if (key in unavailable) return@withContext Outcome.Unavailable
            finish(mediaId, region, decode(mediaId, region, durationHintMs))
        }

    /**
     * Analyses both ends of [mediaId] where that isn't done yet, from cached audio or else from the
     * stream that [open] returns (null when there is none). False when the stream couldn't be read.
     */
    suspend fun analyzeStream(
        mediaId: String,
        open: suspend () -> MixStreamSource?,
    ): Boolean {
        var source: MixStreamSource? = null
        for (region in MixRegion.entries) {
            if (analysis(mediaId, region, C.TIME_UNSET) != Outcome.Pending) continue
            val stream = source ?: open()?.also { source = it } ?: return false
            // Off the analysis thread, which the playing songs need, as the network may be slow
            val decoded = withContext(Dispatchers.IO) { decoder.decode(stream, region == MixRegion.TAIL, REGION_MS) }
            withContext(dispatcher) { finish(mediaId, region, decoded) }
            if (stream.readFailed) return false
        }
        return true
    }

    private fun finish(
        mediaId: String,
        region: MixRegion,
        decoded: MixAudioDecoder.Result,
    ): Outcome {
        val key = "${region.name}:$mediaId"
        return when (decoded) {
            MixAudioDecoder.Result.NotCached -> Outcome.Pending
            // Retried once, as more may be cached by then; decoding is too costly to keep trying
            MixAudioDecoder.Result.CacheMiss -> {
                val misses = (cacheMisses[key] ?: 0) + 1
                if (misses >= MAX_CACHE_MISSES) {
                    cacheMisses.remove(key)
                    markUnavailable(key)
                    Outcome.Unavailable
                } else {
                    if (cacheMisses.size >= MAX_UNAVAILABLE) cacheMisses.clear()
                    cacheMisses[key] = misses
                    Outcome.Pending
                }
            }
            MixAudioDecoder.Result.Failed -> {
                markUnavailable(key)
                Outcome.Unavailable
            }
            is MixAudioDecoder.Result.Decoded -> {
                val analysis = analyze(decoded.pcm, region)
                if (analysis == null) {
                    markUnavailable(key)
                    Outcome.Unavailable
                } else {
                    save(mediaId, region, analysis)
                    Outcome.Ready(analysis)
                }
            }
        }
    }

    private fun save(
        mediaId: String,
        region: MixRegion,
        analysis: MixAnalysis,
    ) {
        store.put(mediaId, region, analysis)
        index.add(mediaId, analysis.tempoKey)
    }

    /** The stored analysis only; never decodes or analyses anything. */
    suspend fun storedAnalysis(
        mediaId: String,
        region: MixRegion,
    ): MixAnalysis? = withContext(Dispatchers.IO) { store.get(mediaId, region) }

    /**
     * Decodes [WAVEFORM_MS] for the waveform; the start of a song may only be cached a little past
     * the analysed region, which is enough for the analysis alone.
     */
    private suspend fun decode(
        mediaId: String,
        region: MixRegion,
        durationHintMs: Long,
    ): MixAudioDecoder.Result {
        val fromEnd = region == MixRegion.TAIL
        val result = decoder.decode(mediaId, fromEnd, WAVEFORM_MS, durationHintMs)
        if (fromEnd || result is MixAudioDecoder.Result.Decoded || result == MixAudioDecoder.Result.Failed) return result
        return decoder.decode(mediaId, false, REGION_MS, durationHintMs)
    }

    /** Analyses the [REGION_MS] at the start or end of [pcm]; the waveform covers all of it. */
    private fun analyze(
        pcm: DecodedPcm,
        region: MixRegion,
    ): MixAnalysis? {
        val (samples, startMs) = regionSamples(pcm, region)
        return MixAnalyzer
            .analyze(samples, pcm.sampleRate, startMs, pcm.trackDurationMs)
            ?.copy(waveform = MixAnalyzer.waveform(pcm.samples, pcm.sampleRate, pcm.startMs))
    }

    /** The [REGION_MS] at the start or end of [pcm], and the track position it starts at. */
    private fun regionSamples(
        pcm: DecodedPcm,
        region: MixRegion,
    ): Pair<FloatArray, Long> {
        val regionLength = (REGION_MS * pcm.sampleRate / 1000).toInt()
        val from =
            if (region == MixRegion.TAIL) {
                ((pcm.trackDurationMs - REGION_MS - pcm.startMs) * pcm.sampleRate / 1000).toInt().coerceIn(0, pcm.samples.size)
            } else {
                0
            }
        val to = if (region == MixRegion.TAIL) pcm.samples.size else minOf(regionLength, pcm.samples.size)
        val samples = if (from == 0 && to == pcm.samples.size) pcm.samples else pcm.samples.copyOfRange(from, to)
        return samples to pcm.startMs + from * 1000L / pcm.sampleRate
    }

    fun release() = dispatcher.close()

    private fun markUnavailable(key: String) {
        if (unavailable.size >= MAX_UNAVAILABLE) unavailable.clear()
        unavailable += key
    }

    companion object {
        /** Length of the analysed start and end of a song. */
        const val REGION_MS = 30_000L

        /** Length of the start and end of a song kept as a waveform. */
        const val WAVEFORM_MS = 45_000L
        private const val STORE_FILE = "mix_analysis.json"
        private const val INDEX_FILE = "tempo_key_index.jsonl"
        private const val MAX_UNAVAILABLE = 200
        private const val MAX_CACHE_MISSES = 2
    }
}
