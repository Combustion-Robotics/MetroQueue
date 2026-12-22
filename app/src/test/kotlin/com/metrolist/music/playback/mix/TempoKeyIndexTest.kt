/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.playback.mix

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TempoKeyIndexTest {
    private val dir = Files.createTempDirectory("mix").toFile()
    private val file = File(dir, "index.jsonl")
    private val aMinor = MusicalKey(tonic = 9, minor = true, confidence = 0.8f)

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun loaded(initial: List<Pair<String, TempoKey>> = emptyList()) = TempoKeyIndex(file).apply { load { initial } }

    @Test
    fun `label shows only what is clear`() {
        assertEquals("124 · 8A", TempoKey(123.6f, 0.9f, aMinor).label)
        assertEquals("124", TempoKey(124f, 0.9f, aMinor.copy(confidence = 0.2f)).label)
        assertEquals("8A", TempoKey(124f, 0.2f, aMinor).label)
        assertNull(TempoKey(124f, 0.2f).label)
    }

    @Test
    fun `the clearer end of a song wins, separately for tempo and key`() {
        val index = loaded()
        index.add("a", TempoKey(120f, 0.9f, aMinor.copy(tonic = 0, confidence = 0.1f)))
        index.add("a", TempoKey(60f, 0.3f, aMinor))
        assertEquals(TempoKey(120f, 0.9f, aMinor), index.entries.value["a"])
        assertEquals(index.entries.value, loaded().entries.value)
    }

    @Test
    fun `starts with earlier analyses when there is no file yet`() {
        val initial = listOf("a" to TempoKey(120f, 0.9f), "b" to TempoKey(90f, 0.9f))
        assertEquals(initial.toMap(), loaded(initial).entries.value)
        assertEquals(initial.toMap(), loaded().entries.value)
    }

    @Test
    fun `a line cut off by a crash loses only that song`() {
        loaded().add("a", TempoKey(120f, 0.9f))
        file.appendText("\n{\"id\":\"b\",\"val")
        loaded().add("c", TempoKey(90f, 0.9f))
        assertEquals(setOf("a", "c"), loaded().entries.value.keys)
    }
}
