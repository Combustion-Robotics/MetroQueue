/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.ui.component

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.metrolist.music.LocalPlayerConnection
import com.metrolist.music.constants.ShowTempoKeyKey
import com.metrolist.music.utils.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// A song has to stay in view this long to be analysed, so scrolling past doesn't fetch it
private const val REQUEST_DELAY_MS = 1_000L

/**
 * Tempo and key of a song, e.g. "124 · 8A", when that is turned on in the Mix settings and the
 * song has been analysed. A song that hasn't been is analysed in the background.
 */
@Composable
fun TempoKeyBadge(songId: String) {
    val enabled by rememberPreference(ShowTempoKeyKey, defaultValue = false)
    if (!enabled) return
    val service = LocalPlayerConnection.current?.service ?: return
    val flow = remember(service, songId) { service.tempoKeys.map { it[songId] }.distinctUntilChanged() }
    val tempoKey by flow.collectAsStateWithLifecycle(initialValue = service.tempoKeys.value[songId])

    if (tempoKey == null) {
        LaunchedEffect(songId) {
            delay(REQUEST_DELAY_MS)
            service.requestTempoKeys(listOf(songId))
        }
    }
    tempoKey?.label?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier = Modifier.padding(end = 6.dp),
        )
    }
}
