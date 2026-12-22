/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.music.ui.menu

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.media3.common.MediaItem
import com.metrolist.music.R
import com.metrolist.music.playback.MusicService
import com.metrolist.music.playback.PlayerConnection
import com.metrolist.music.playback.queues.ListQueue
import com.metrolist.music.ui.component.Material3MenuItemData

@Composable
fun smartReorderMenuItem(onClick: () -> Unit) =
    Material3MenuItemData(
        title = { Text(stringResource(R.string.smart_reorder)) },
        description = { Text(stringResource(R.string.smart_reorder_desc)) },
        icon = {
            Icon(
                painter = painterResource(R.drawable.graphic_eq),
                contentDescription = null,
            )
        },
        onClick = onClick,
    )

/** What to tell the user about [order]. */
fun Context.smartReorderMessage(
    playerConnection: PlayerConnection,
    order: MusicService.SmartOrder,
): String =
    when {
        !order.isUnchanged && order.notAnalyzed > 0 ->
            resources.getQuantityString(R.plurals.smart_reorder_not_analyzed, order.notAnalyzed, order.notAnalyzed)
        !order.isUnchanged -> getString(R.string.smart_reorder_done)
        order.notAnalyzed == 0 -> getString(R.string.smart_reorder_unchanged)
        playerConnection.service.canAnalyzeOnline() -> getString(R.string.smart_reorder_analyzing)
        else -> getString(R.string.smart_reorder_needs_wifi)
    }

/**
 * Plays [items] in the order that mixes best, leaving the playlist as it is. Returns that order,
 * with [MusicService.SmartOrder.isUnchanged] when there was nothing to reorder and nothing plays.
 */
suspend fun playSmartReordered(
    playerConnection: PlayerConnection,
    title: String,
    items: List<MediaItem>,
): MusicService.SmartOrder {
    val order = playerConnection.service.smartOrder(items.map { it.mediaId })
    if (!order.isUnchanged) {
        // Shuffle may be kept across queues, which would undo the order
        playerConnection.player.shuffleModeEnabled = false
        playerConnection.playQueue(ListQueue(title = title, items = order.indices.map { items[it] }))
    }
    return order
}

/** [playSmartReordered] that tells the user in a toast. */
suspend fun Context.playSmartReorderedWithToast(
    playerConnection: PlayerConnection,
    title: String,
    items: List<MediaItem>,
) {
    val order = playSmartReordered(playerConnection, title, items)
    Toast.makeText(this, smartReorderMessage(playerConnection, order), Toast.LENGTH_LONG).show()
}
