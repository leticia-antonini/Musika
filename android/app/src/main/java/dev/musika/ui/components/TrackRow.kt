package dev.musika.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownloadOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.musika.offline.OfflineStatus
import dev.musika.offline.OfflineTrack
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.data.api.Track
import dev.musika.ui.common.formatDuration
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.LocalNavigator

/**
 * Linha de faixa de qualquer lista. Toque toca a lista a partir dela; o menu (ou toque longo)
 * tem tocar a seguir, fila, playlist, álbum, artista e baixar.
 *
 * @param number mostra o número da faixa no lugar da capa (tela de álbum).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    favorite: Boolean = false,
    number: Int? = null,
    showAlbumLink: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val actions = LocalTrackActions.current
    val nav = LocalNavigator.current
    val offline = LocalOfflineTracks.current[track.id]
    var menu by remember(track.id) { mutableStateOf(false) }
    Row(
        modifier
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                if (playing) {
                    Icon(Icons.Rounded.Equalizer, "Tocando", tint = MaterialTheme.colorScheme.primary)
                } else {
                    Text(
                        "$number",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                Cover(track.coverId, Modifier.size(56.dp), RoundedCornerShape(14.dp))
                if (playing) Icon(Icons.Rounded.Equalizer, "Tocando", tint = MaterialTheme.colorScheme.primaryFixed)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (offline != null) {
                    OfflineBadge(offline)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    "${track.artistName} · ${formatDuration(track.duration)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            IconToggleButton(checked = favorite, onCheckedChange = { actions.toggleFavorite(track) }) {
                Icon(
                    if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (favorite) "Tirar das favoritas" else "Favoritar",
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Mais opções") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                fun item(label: String, icon: ImageVector, action: () -> Unit) = @Composable {
                    DropdownMenuItem(
                        text = { Text(label) },
                        leadingIcon = { Icon(icon, null) },
                        onClick = {
                            menu = false
                            action()
                        },
                    )
                }
                item("Tocar a seguir", Icons.Rounded.SkipNext) { actions.playNext(track) }()
                item("Adicionar à fila", Icons.AutoMirrored.Rounded.QueueMusic) { actions.enqueue(listOf(track)) }()
                item("Adicionar à playlist", Icons.AutoMirrored.Rounded.PlaylistAdd) { actions.addToPlaylist(listOf(track)) }()
                if (showAlbumLink) item("Ir para o álbum", Icons.Rounded.Album) { nav.open(AlbumRoute(track.albumId)) }()
                val artists = track.artistRefs
                artists.forEach { artist ->
                    val label = if (artists.size == 1) "Ir para o artista" else "Ir para ${artist.name}"
                    item(label, Icons.Rounded.Person) { nav.open(ArtistRoute(artist.id)) }()
                }
                if (actions.canEdit) item("Editar informações", Icons.Rounded.Edit) { actions.edit(track) }()
                if (offline == null || offline.status == OfflineStatus.Failed) {
                    item("Baixar", Icons.Rounded.Download) { actions.download(listOf(track)) }()
                } else {
                    item(
                        if (offline.status == OfflineStatus.Done) "Remover download" else "Cancelar download",
                        Icons.Rounded.FileDownloadOff,
                    ) { actions.removeDownload(listOf(track)) }()
                }
            }
        }
    }
}

/** Ícone pequeno ao lado do artista: baixada, baixando (com progresso) ou falhou. */
@Composable
fun OfflineBadge(offline: OfflineTrack) {
    when (offline.status) {
        OfflineStatus.Done -> Icon(
            Icons.Rounded.DownloadDone,
            "Baixada",
            Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        OfflineStatus.Failed -> Icon(
            Icons.Rounded.ErrorOutline,
            "Falha ao baixar",
            Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        else -> CircularProgressIndicator(
            progress = { offline.progress },
            modifier = Modifier.size(14.dp).semantics { contentDescription = "Baixando" },
            strokeWidth = 2.dp,
        )
    }
}
