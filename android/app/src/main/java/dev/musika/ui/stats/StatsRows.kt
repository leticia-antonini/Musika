package dev.musika.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.musika.data.api.TopAlbum
import dev.musika.data.api.TopArtist
import dev.musika.data.api.TopTrack
import dev.musika.ui.components.Cover
import dev.musika.ui.components.LocalTrackActions
import dev.musika.ui.components.TrackRow
import dev.musika.ui.nav.AlbumRoute
import dev.musika.ui.nav.ArtistRoute
import dev.musika.ui.nav.LocalNavigator

fun playsLabel(plays: Int) = if (plays == 1) "1 escuta" else "${formatCount(plays)} escutas"

/** Linha de um top: posição, capa, textos e contagem. Sem [onClick] o item não está na biblioteca. */
@Composable
fun RankRow(
    rank: Int,
    title: String,
    subtitle: String,
    cover: @Composable () -> Unit,
    onClick: (() -> Unit)?,
) {
    val dim = onClick == null
    Row(
        Modifier
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$rank",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        Spacer(Modifier.width(8.dp))
        cover()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TopArtistRow(rank: Int, artist: TopArtist) {
    val nav = LocalNavigator.current
    RankRow(
        rank,
        artist.name,
        "${playsLabel(artist.plays)} · ${formatListenTime(artist.seconds)}",
        { Cover(artist.coverId, Modifier.size(52.dp), CircleShape, placeholder = Icons.Rounded.Person) },
        artist.artistId?.let { id -> { nav.open(ArtistRoute(id)) } },
    )
}

@Composable
fun TopAlbumRow(rank: Int, album: TopAlbum) {
    val nav = LocalNavigator.current
    RankRow(
        rank,
        album.title,
        "${album.artist} · ${playsLabel(album.plays)}",
        { Cover(album.coverId, Modifier.size(52.dp), RoundedCornerShape(12.dp)) },
        album.albumId?.let { id -> { nav.open(AlbumRoute(id)) } },
    )
}

/**
 * Faixa de um top. Na biblioteca, vira um [TrackRow] (tocar, menu) com a contagem ao lado;
 * fora dela, só o texto.
 */
@Composable
fun TopTrackRow(rank: Int, top: TopTrack, playable: List<TopTrack>, playingId: Long?, favorites: Set<Long>) {
    val actions = LocalTrackActions.current
    val track = top.track
    if (track == null) {
        RankRow(
            rank,
            top.title,
            "${top.artist} · ${playsLabel(top.plays)}",
            { Cover(null, Modifier.size(52.dp), RoundedCornerShape(12.dp), placeholder = Icons.Rounded.MusicNote) },
            null,
        )
        return
    }
    val tracks = playable.mapNotNull { it.track }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$rank",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = 12.dp).widthIn(min = 28.dp),
        )
        TrackRow(
            track,
            { actions.play(tracks, tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)) },
            modifier = Modifier.weight(1f),
            playing = track.id == playingId,
            favorite = track.id in favorites,
            trailing = {
                Text(
                    "${formatCount(top.plays)}×",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
    }
}
