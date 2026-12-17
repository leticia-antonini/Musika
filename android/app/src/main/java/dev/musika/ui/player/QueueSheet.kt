package dev.musika.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.player.PlayerController
import dev.musika.player.PlayerState
import dev.musika.ui.common.formatDuration
import dev.musika.ui.common.plural
import dev.musika.ui.components.Cover
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Fila: tocar uma faixa, tirar da fila ou arrastar pela alça para mudar a ordem. */
@Composable
fun QueueSheet(state: PlayerState, player: PlayerController, onDismiss: () -> Unit) {
    // Cópia local para o arrasto ficar fluido; o player recebe cada movimento.
    var items by remember { mutableStateOf(state.queue.withIndex().map { (i, t) -> QueueEntry(t, i) }) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(state.queue) {
        if (!dragging) items = state.queue.withIndex().map { (i, t) -> QueueEntry(t, nextKey++) }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
        player.move(from.index, to.index)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column {
            Text(
                "Fila · ${plural(state.queue.size, "música", "músicas")}",
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(items, key = { _, e -> e.key }) { i, entry ->
                    ReorderableItem(reorder, key = entry.key) { isDragging ->
                        val current = i == state.index
                        Surface(
                            color = when {
                                isDragging -> MaterialTheme.colorScheme.surfaceContainerHighest
                                current -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            shape = RoundedCornerShape(20.dp),
                            shadowElevation = if (isDragging) 8.dp else 0.dp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().clickable { player.skipTo(i) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Cover(entry.track.coverId, Modifier.size(48.dp), RoundedCornerShape(12.dp))
                                    if (current) Icon(Icons.Rounded.Equalizer, "Tocando", tint = MaterialTheme.colorScheme.primaryFixed)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        (if (entry.track.id in state.radioIds) "Parecida · " else "") +
                                            "${entry.track.artistName} · ${formatDuration(entry.track.duration)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (!current) {
                                    IconButton(onClick = { player.remove(i) }) { Icon(Icons.Rounded.Close, "Tirar da fila") }
                                }
                                IconButton(
                                    onClick = {},
                                    modifier = Modifier.draggableHandle(
                                        onDragStarted = { dragging = true },
                                        onDragStopped = { dragging = false },
                                    ),
                                ) { Icon(Icons.Rounded.DragHandle, "Arrastar para mover") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private var nextKey = 0

private data class QueueEntry(val track: dev.musika.data.api.Track, val key: Int)
