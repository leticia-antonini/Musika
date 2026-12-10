package dev.musika.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.musika.container
import dev.musika.data.api.Lyrics
import dev.musika.data.api.attempt
import dev.musika.data.api.httpStatus
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.LoadingState
import dev.musika.ui.components.MessageState

/** Índice da linha que está tocando: a última com tempo <= posição. */
fun currentLyricLine(lyrics: Lyrics, positionMs: Long): Int {
    if (!lyrics.synced) return -1
    var current = -1
    for ((i, line) in lyrics.lines.withIndex()) {
        if (line.timeMs <= positionMs) current = i else break
    }
    return current
}

@Composable
fun LyricsView(trackId: Long, positionMs: () -> Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val app = LocalContext.current.container
    val state by produceState<Load<Lyrics?>>(Load.Loading, trackId) {
        value = attempt { app.api.lyrics(trackId) }.fold(
            { Load.Ready(it) },
            { if (it.httpStatus == 404) Load.Ready(null) else Load.Error(it.userMessage()) },
        )
    }
    Box(modifier) {
        when (val s = state) {
            Load.Loading -> LoadingState()
            is Load.Error -> ErrorState(s.message, {})
            is Load.Ready -> {
                val lyrics = s.value
                if (lyrics == null || lyrics.lines.isEmpty()) {
                    MessageState(Icons.Rounded.Lyrics, "Sem letra", message = "Coloque um .lrc com o mesmo nome da música no servidor.")
                } else {
                    Lines(lyrics, positionMs, onSeek)
                }
            }
        }
    }
}

@Composable
private fun Lines(lyrics: Lyrics, positionMs: () -> Long, onSeek: (Long) -> Unit) {
    val list = rememberLazyListState()
    val current by remember(lyrics) { derivedStateOf { currentLyricLine(lyrics, positionMs()) } }
    LaunchedEffect(current) {
        if (current >= 0) {
            val viewport = list.layoutInfo.viewportSize.height
            list.animateScrollToItem(current, scrollOffset = -viewport / 3)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 120.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val active = i == current || !lyrics.synced
            val color by animateColorAsState(
                if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "linha",
            )
            Text(
                line.text.ifBlank { "♪" },
                style = if (lyrics.synced) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                fontWeight = if (i == current) FontWeight.Bold else FontWeight.Medium,
                color = color,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lyrics.synced) Modifier.clickable { onSeek(line.timeMs) } else Modifier)
                    .padding(vertical = 10.dp),
            )
        }
    }
}
