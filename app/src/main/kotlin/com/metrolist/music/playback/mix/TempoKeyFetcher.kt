/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch

/**
 * Finds the tempo and key of songs that haven't been analysed yet, one at a time in the
 * background. Playback comes first: both ask YouTube for streams, through the same token
 * generator, and YouTube blocks who asks for too many. Call it from the thread of [scope].
 *
 * @param canFetch whether the network may be used for it now. If not, songs wait for a later [request].
 * @param playbackLoading while true nothing is fetched, and a fetch that has started is dropped.
 * @param analyze false when the song's audio couldn't be fetched.
 */
class TempoKeyFetcher(
    private val scope: CoroutineScope,
    private val isKnown: suspend (mediaId: String) -> Boolean,
    private val canFetch: () -> Boolean,
    private val playbackLoading: Flow<Boolean>,
    private val pauseMs: Long = PAUSE_MS,
    private val longPauseMs: Long = LONG_PAUSE_MS,
    private val blockedPauseMs: Long = BLOCKED_PAUSE_MS,
    private val analyze: suspend (mediaId: String) -> Boolean,
) {
    private val pending = LinkedHashSet<String>()

    // Not tried twice in a session, as most failures would repeat
    private val tried = HashSet<String>()
    private var failuresInARow = 0
    private var job: Job? = null

    fun request(mediaIds: Collection<String>) {
        pending += mediaIds.filter { it !in tried }
        if (job?.isActive == true) return
        job =
            scope.launch {
                while (pending.isNotEmpty() && canFetch()) {
                    val mediaId = pending.first()
                    if (isKnown(mediaId)) {
                        pending -= mediaId
                        continue
                    }
                    // Also before the first song, which is often asked for just as playback starts
                    delay(pause())
                    if (!canFetch()) break
                    val fetched = analyzeWhilePlaybackIsReady(mediaId)
                    pending -= mediaId
                    tried += mediaId
                    failuresInARow = if (fetched) 0 else failuresInARow + 1
                }
            }
    }

    private fun pause() =
        when {
            failuresInARow >= MAX_FAILURES -> blockedPauseMs
            tried.size >= MAX_FAST_SONGS -> longPauseMs
            else -> pauseMs
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun analyzeWhilePlaybackIsReady(mediaId: String): Boolean =
        playbackLoading
            .mapLatest { loading -> if (loading) null else analyze(mediaId) }
            .filterNotNull()
            .first()

    private companion object {
        const val PAUSE_MS = 2_000L

        // YouTube allows about 300 songs an hour without an account, and playback needs some of them
        const val MAX_FAST_SONGS = 150
        const val LONG_PAUSE_MS = 15_000L

        // After this many failures in a row YouTube is probably refusing, and more would prolong that
        const val MAX_FAILURES = 3
        const val BLOCKED_PAUSE_MS = 30 * 60_000L
    }
}
