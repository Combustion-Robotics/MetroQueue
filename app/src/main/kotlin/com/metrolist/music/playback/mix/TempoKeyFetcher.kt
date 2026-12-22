/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Finds the tempo and key of songs that haven't been analysed yet, one at a time in the
 * background. Call it from the thread of [scope].
 *
 * @param canFetch whether the network may be used for it now. If not, songs wait for a later [request].
 * @param openStream the song's audio, or null when it isn't available.
 */
class TempoKeyFetcher(
    private val scope: CoroutineScope,
    private val repository: MixAnalysisRepository,
    private val canFetch: () -> Boolean,
    private val openStream: suspend (mediaId: String) -> MixStreamSource?,
) {
    private val pending = LinkedHashSet<String>()

    // Not tried twice in a session, as most failures would repeat
    private val tried = HashSet<String>()
    private var job: Job? = null

    fun request(mediaIds: Collection<String>) {
        pending += mediaIds.filter { it !in tried }
        if (job?.isActive == true) return
        job =
            scope.launch {
                val known = repository.tempoKeys
                repository.awaitTempoKeys()
                while (pending.isNotEmpty() && canFetch()) {
                    val mediaId = pending.first()
                    pending -= mediaId
                    if (mediaId in known.value) continue
                    tried += mediaId
                    repository.analyzeStream(mediaId) { openStream(mediaId) }
                }
            }
    }
}
