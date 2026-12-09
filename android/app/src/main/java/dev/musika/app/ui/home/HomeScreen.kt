package dev.musika.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Shuffle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.musika.app.ui.components.HeaderAction
import dev.musika.app.ui.components.Loadable
import dev.musika.app.ui.components.ScreenHeader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.musika.app.data.api.Album
import dev.musika.app.data.api.Track
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.CoverCard
import dev.musika.app.ui.components.CoverTransition
import dev.musika.app.ui.components.LoadableContent
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.components.TrackRow
import dev.musika.app.ui.components.rememberTrackListState
import dev.musika.app.ui.components.rememberLoadable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private data class HomeData(val recentAlbums: List<Album>, val recent: List<Track>, val top: List<Track>)

@Composable
fun HomeScreen(
    username: String,
    onAlbum: (Long, CoverTransition?) -> Unit,
    onFavorites: () -> Unit,
    onSettings: () -> Unit,
    contentPadding: PaddingValues,
) {
    val actions = LocalAppActions.current
    val repo = actions.repository
    val scope = rememberCoroutineScope()
    val trackList = rememberTrackListState()
    val data = rememberLoadable {
        coroutineScope {
            val albums = async { repo.recentAlbums() }
            val recent = async { repo.recentlyPlayed() }
            val top = async { repo.mostPlayed() }
            HomeData(albums.await(), recent.await(), top.await())
        }
    }

    val playMix: () -> Unit = {
        scope.launch {
            runCatching { repo.randomTracks() }
                .onSuccess { actions.player.play(it) }
                .onFailure { actions.showMessage("Não foi possível montar o mix.") }
        }
    }
    // As capas da colagem vêm dos álbuns recentes; até chegarem, ficam formas coloridas.
    val loaded = data.state
    val collage = if (loaded is Loadable.Ready) loaded.value.recentAlbums.take(5).map { it.coverId } else emptyList()

    LazyColumn(contentPadding = contentPadding) {
        item {
            ScreenHeader("Olá, $username", subtitle = "O que vamos ouvir hoje?") {
                HeaderAction(Icons.Default.Favorite, "Favoritas", onFavorites)
                HeaderAction(Icons.Default.Settings, "Configurações", onSettings)
            }
        }
        item { MixHero(collage, onPlay = playMix) }
        item {
            LoadableContent(data) { home ->
                Column {
                    if (home.recentAlbums.isNotEmpty()) {
                        SectionTitle("Adicionados recentemente")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(home.recentAlbums, key = { it.id }, contentType = { "album" }) { album ->
                                val cover = CoverTransition("album-${album.id}@home", album.coverId)
                                CoverCard(
                                    album.title,
                                    album.artistName,
                                    album.coverId,
                                    onClick = { onAlbum(album.id, cover) },
                                    sharedKey = cover.key,
                                )
                            }
                        }
                    }
                    if (home.recent.isNotEmpty()) {
                        SectionTitle("Tocadas recentemente")
                        home.recent.take(8).forEachIndexed { i, track ->
                            TrackRow(track, trackList, onClick = { actions.player.play(home.recent, i) })
                        }
                    }
                    if (home.top.isNotEmpty()) {
                        SectionTitle("Mais tocadas")
                        home.top.take(8).forEachIndexed { i, track ->
                            TrackRow(track, trackList, onClick = { actions.player.play(home.top, i) })
                        }
                    }
                    if (home.recentAlbums.isEmpty()) {
                        SectionTitle("Sua biblioteca está vazia")
                        Text(
                            "Adicione músicas pelo painel admin do servidor.",
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Destaque do Início: "Seu mix" em letras grandes, um botão de tocar enorme e uma colagem de
 * capas em formas diferentes (pílula inclinada e círculos).
 */
@Composable
private fun MixHero(coverIds: List<String?>, onPlay: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Seu\nmix",
                    style = MaterialTheme.typography.displayLarge.copy(lineHeight = 60.sp),
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Uma seleção aleatória da sua biblioteca",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            FilledIconButton(
                onClick = onPlay,
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
                modifier = Modifier.size(104.dp),
            ) {
                Icon(Icons.Default.Shuffle, contentDescription = "Tocar mix aleatório", modifier = Modifier.size(44.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        CoverCollage(coverIds)
    }
}

@Composable
private fun CoverCollage(coverIds: List<String?>) {
    val colors = MaterialTheme.colorScheme
    // Capas em formas diferentes espalhadas pelo espaço: pílula inclinada no centro, dois
    // círculos, um quadrado arredondado inclinado e uma forma ondulada.
    BoxWithConstraints(Modifier.fillMaxWidth().height(340.dp)) {
        val bigWidth = maxWidth * 0.6f
        CollageCover(
            coverIds.getOrNull(0),
            colors.primaryContainer,
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 40.dp)
                .size(width = bigWidth, height = 140.dp)
                .graphicsLayer { rotationZ = -35f }
                .clip(CircleShape),
        )
        CollageCover(
            coverIds.getOrNull(1),
            colors.tertiaryContainer,
            Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 8.dp).size(84.dp).clip(CircleShape),
        )
        CollageCover(
            coverIds.getOrNull(2),
            colors.secondaryContainer,
            Modifier.align(Alignment.TopEnd).padding(end = 4.dp, top = 128.dp).size(80.dp).clip(CircleShape),
        )
        CollageCover(
            coverIds.getOrNull(3),
            colors.secondaryContainer,
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, bottom = 8.dp)
                .size(110.dp)
                .graphicsLayer { rotationZ = -14f }
                .clip(RoundedCornerShape(30.dp)),
        )
        CollageCover(
            coverIds.getOrNull(4),
            colors.primaryContainer,
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 4.dp).size(120.dp).clip(WavyCircleShape),
        )
    }
}

/** Círculo de borda ondulada (oito ondas), para variar as formas da colagem. */
private val WavyCircleShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = minOf(cx, cy)
    val waves = 8
    val depth = radius * 0.08f
    val steps = 160
    for (i in 0..steps) {
        val angle = (i.toFloat() / steps) * 2f * PI.toFloat()
        val r = radius - depth + depth * cos(waves * angle)
        val x = cx + r * cos(angle)
        val y = cy + r * sin(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
private fun CollageCover(coverId: String?, placeholder: Color, modifier: Modifier) {
    val url = LocalAppActions.current.repository.coverUrl(coverId)
    Box(modifier.background(placeholder), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.MusicNote, contentDescription = null, tint = contentColorFor(placeholder).copy(alpha = 0.6f))
        // Crossfade quando a capa chega, para não "estalar" sobre a forma colorida.
        AnimatedContent(
            targetState = url,
            transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(200)) },
            label = "collageCover",
            modifier = Modifier.fillMaxSize(),
        ) { target ->
            if (target != null) {
                AsyncImage(
                    model = target,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize())
            }
        }
    }
}
