/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TempoKeyFetcherTest {
    private val loading = MutableStateFlow(false)
    private val fetched = mutableListOf<String>()

    private fun CoroutineScope.fetcher(
        pauseMs: Long = 1,
        analyze: suspend (String) -> Boolean = { true },
    ) = TempoKeyFetcher(
        scope = this,
        isKnown = { it == "known" },
        canFetch = { true },
        playbackLoading = loading,
        pauseMs = pauseMs,
        longPauseMs = 60_000,
        blockedPauseMs = 60_000,
    ) {
        fetched += it
        analyze(it)
    }

    @Test
    fun `fetches what isn't known, once`() =
        runBlocking {
            val fetcher = fetcher()
            fetcher.request(listOf("a", "known", "b", "a"))
            delay(200)
            fetcher.request(listOf("a"))
            delay(200)
            assertEquals(listOf("a", "b"), fetched)
        }

    @Test
    fun `pauses before every song`() =
        runBlocking {
            val times = mutableListOf(System.nanoTime())
            fetcher(pauseMs = 100) { times.add(System.nanoTime()) }.request(listOf("a", "b"))
            delay(500)
            assertEquals(3, times.size)
            assertTrue(times.zipWithNext { from, to -> to - from }.all { it >= 95_000_000 })
        }

    @Test
    fun `slows down after many songs`() =
        runBlocking {
            fetcher(pauseMs = 0).request((1..200).map { "$it" })
            delay(500)
            assertEquals(150, fetched.size)
            coroutineContext.cancelChildren()
        }

    @Test
    fun `stops for a while after three failures in a row`() =
        runBlocking {
            fetcher { it == "ok" }.request(listOf("1", "2", "ok", "3", "4", "5", "6"))
            delay(300)
            assertEquals(listOf("1", "2", "ok", "3", "4", "5"), fetched)
            coroutineContext.cancelChildren()
        }

    @Test
    fun `makes way for playback and tries the song again after`() =
        runBlocking {
            var dropped = 0
            fetcher {
                if (dropped == 0) {
                    try {
                        awaitCancellation()
                    } catch (e: CancellationException) {
                        dropped++
                        throw e
                    }
                }
                true
            }.request(listOf("a", "b"))
            delay(100)
            loading.value = true
            delay(100)
            assertEquals(1, dropped)
            assertEquals(listOf("a"), fetched)
            loading.value = false
            delay(200)
            assertEquals(listOf("a", "a", "b"), fetched)
        }
}
