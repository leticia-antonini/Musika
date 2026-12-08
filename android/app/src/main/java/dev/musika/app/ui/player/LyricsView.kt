package dev.musika.app.ui.player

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.Lyrics
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.rememberLoadable

/**
 * Letra da faixa atual. Se o .lrc for sincronizado, destaca a linha em andamento, rola
 * automaticamente e permite tocar numa linha para pular até ela.
 */
@Composable
fun LyricsView(trackId: Long, positionMs: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val repo = LocalAppActions.current.repository
    val lyrics = rememberLoadable(trackId) { repo.lyrics(trackId) }
    Box(modifier) {
        LoadableContent(lyrics) { value ->
            if (value == null || value.lines.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text("Esta música não tem letra.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (value.synced) {
                SyncedLyrics(value, positionMs, onSeek)
            } else {
                PlainLyrics(value)
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, positionMs: Long, onSeek: (Long) -> Unit) {
    val current = remember(lyrics, positionMs) { lyrics.lines.indexOfLast { it.timeMs <= positionMs } }
    val listState = rememberLazyListState()
    LaunchedEffect(current) {
        // Mantém a linha atual perto do topo, com duas linhas de contexto acima.
        if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 24.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(lyrics.lines) { i, line ->
            val active = i == current
            val color by animateColorAsState(
                when {
                    active -> MaterialTheme.colorScheme.primary
                    i < current -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
                label = "lyricColor",
            )
            Text(
                text = line.text.ifEmpty { "♪" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = color,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeek(line.timeMs) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics) {
    LazyColumn(contentPadding = PaddingValues(vertical = 24.dp), modifier = Modifier.fillMaxSize()) {
        itemsIndexed(lyrics.lines) { _, line ->
            Text(line.text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 4.dp))
        }
    }
}
