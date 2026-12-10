package dev.musika.ui.offline

import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.musika.data.api.Track
import dev.musika.offline.OfflineStatus
import dev.musika.offline.OfflineTrack
import dev.musika.ui.common.formatLongDuration
import dev.musika.ui.common.plural
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.MessageState
import dev.musika.ui.components.PlayButtons
import dev.musika.ui.components.SectionTitle
import dev.musika.ui.components.TrackRow

/** Ordem de biblioteca: artista, álbum, disco, faixa. */
fun List<OfflineTrack>.libraryOrder(): List<Track> = map { it.track }.sortedWith(
    compareBy<Track>({ it.albumArtistName.lowercase() }, { it.albumTitle.lowercase() }, { it.discNo ?: 0 }, { it.trackNo ?: 0 }),
)

/** "Baixadas": o que dá para ouvir sem conexão, mais o que ainda está baixando. */
@Composable
fun OfflineScreen(offline: Map<Long, OfflineTrack>, favorites: Set<Long>, playingId: Long?, onRemoveAll: () -> Unit) {
    val actions = LocalTrackActions.current
    val context = LocalContext.current
    var confirm by rememberSaveable { mutableStateOf(false) }
    val done = offline.values.filter { it.status == OfflineStatus.Done }
    val pending = offline.values.filter { it.status != OfflineStatus.Done }
    val tracks = done.libraryOrder()
    val failed = pending.filter { it.status == OfflineStatus.Failed }.map { it.track }
    ListPage(
        "Baixadas",
        subtitle = if (done.isEmpty()) null else listOf(
            plural(done.size, "música", "músicas"),
            formatLongDuration(tracks.sumOf { it.duration }),
            Formatter.formatShortFileSize(context, done.sumOf { it.bytes }),
        ).joinToString(" · "),
        actions = {
            if (offline.isNotEmpty()) {
                IconButton(onClick = { confirm = true }) { Icon(Icons.Rounded.DeleteSweep, "Remover todas") }
            }
        },
    ) {
        if (offline.isEmpty()) {
            item {
                Box(Modifier.fillParentMaxHeight(0.7f)) {
                    MessageState(
                        Icons.Rounded.DownloadDone,
                        "Nada baixado ainda",
                        message = "Baixe álbuns, playlists ou músicas para ouvir sem conexão.",
                    )
                }
            }
            return@ListPage
        }
        if (pending.isNotEmpty()) {
            item {
                Column {
                    SectionTitle(if (failed.isNotEmpty()) "Baixando · ${failed.size} com falha" else "Baixando")
                    if (failed.isNotEmpty()) {
                        TextButton(onClick = { actions.download(failed) }, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Icon(Icons.Rounded.Refresh, null)
                            Text("Tentar de novo", Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
            itemsIndexed(pending.map { it.track }, key = { _, t -> "p${t.id}" }) { _, t ->
                TrackRow(t, {}, favorite = t.id in favorites)
            }
            if (tracks.isNotEmpty()) item { SectionTitle("Prontas para ouvir") }
        }
        if (tracks.isNotEmpty()) {
            item { PlayButtons(tracks) }
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                TrackRow(t, { actions.play(tracks, i) }, playing = t.id == playingId, favorite = t.id in favorites)
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Rounded.DeleteSweep, null) },
            title = { Text("Remover todos os downloads?") },
            text = { Text("As músicas saem do aparelho e voltam a tocar só com conexão. Nada é apagado do servidor.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; onRemoveAll() }) {
                    Text("Remover", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}
