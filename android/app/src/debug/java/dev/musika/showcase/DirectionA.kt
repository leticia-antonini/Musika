package dev.musika.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Direção A, "Flutuante": navegação numa barra flutuante (FloatingToolbar) e mini player em
// pílula acima dela; carrossel do M3; o player herda a cor da capa.

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeA() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 200.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(20.dp, 24.dp, 20.dp, 8.dp)) {
                    Text("Boa tarde,", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Leticia", style = MaterialTheme.typography.displayMediumEmphasized)
                }
            }
            item { MixCardA() }
            item { SectionTitle("Adicionados recentemente") }
            item {
                HorizontalMultiBrowseCarousel(
                    state = rememberCarouselState { fakeAlbums.size },
                    preferredItemWidth = 200.dp,
                    itemSpacing = 8.dp,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    modifier = Modifier.height(200.dp),
                ) { i ->
                    Box(Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge)) {
                        FakeCover(fakeAlbums[i], Modifier.fillMaxSize())
                        Text(
                            fakeAlbums[i].title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                        )
                    }
                }
            }
            item { SectionTitle("Tocadas recentemente") }
            items(fakeTracks.take(4)) { FakeTrackRow(it, RoundedCornerShape(16.dp)) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MiniPlayerA()
            HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
                val items = listOf(Icons.Rounded.Home, Icons.Rounded.LibraryMusic, Icons.Rounded.Search, Icons.AutoMirrored.Rounded.PlaylistPlay)
                items.forEachIndexed { i, icon ->
                    if (i == 0) {
                        FilledIconButton(onClick = {}, modifier = Modifier.width(64.dp)) { Icon(icon, null) }
                    } else {
                        IconButton(onClick = {}, modifier = Modifier.width(64.dp)) { Icon(icon, null) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MixCardA() {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(36.dp),
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Seu mix", style = MaterialTheme.typography.headlineMediumEmphasized)
                Text("50 músicas aleatórias", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {}, shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Tocar")
                }
            }
            Box(Modifier.size(120.dp)) {
                FakeCover(fakeAlbums[2], Modifier.size(78.dp).align(Alignment.TopEnd), MaterialShapes.Cookie7Sided.toShape())
                FakeCover(fakeAlbums[1], Modifier.size(70.dp).align(Alignment.BottomStart), MaterialShapes.Clover4Leaf.toShape())
                FakeCover(fakeAlbums[4], Modifier.size(48.dp).align(Alignment.BottomEnd).offset((-6).dp), MaterialShapes.Sunny.toShape())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MiniPlayerA() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = CircleShape,
        shadowElevation = 6.dp,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FakeCover(fakeAlbums[0], Modifier.size(48.dp), CircleShape)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Avenida", style = MaterialTheme.typography.titleSmall)
                Text("Os Ventania", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledIconButton(onClick = {}, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Pause, null) }
            IconButton(onClick = {}) { Icon(Icons.Rounded.SkipNext, null) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AlbumA() {
    val album = fakeAlbums[1]
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        item {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                FakeCover(album, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.55f to Color.Transparent, 1f to MaterialTheme.colorScheme.surface),
                    ),
                )
                Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                    Text(album.title, style = MaterialTheme.typography.displaySmallEmphasized)
                    Text("${album.artist} · ${album.year} · 5 músicas", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {},
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).height(ButtonDefaults.MediumContainerHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Tocar", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
                }
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(56.dp), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Shuffle, null)
                }
                FilledTonalIconToggleButton(checked = true, onCheckedChange = {}, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.Favorite, null)
                }
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.Download, null) }
            }
        }
        items(fakeTracks.size.coerceAtMost(5)) { i ->
            val t = fakeTracks[i].copy(album = album)
            FakeTrackRow(t, RoundedCornerShape(12.dp), favorite = i == 1, playing = i == 0, leading = {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerA() {
    val album = fakeAlbums[0]
    dev.musika.ui.theme.MusikaTheme(seed = album.colors[0]) {
        Column(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surface)),
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}) { Icon(Icons.Rounded.ExpandMore, null) }
                Text(
                    "Tocando de Cidade Neon",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = {}) { Icon(Icons.Rounded.MoreVert, null) }
            }
            Spacer(Modifier.height(24.dp))
            FakeCover(album, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(48.dp))
            Spacer(Modifier.height(32.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Avenida", style = MaterialTheme.typography.headlineMediumEmphasized)
                    Text("Os Ventania", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconToggleButton(checked = true, onCheckedChange = {}) { Icon(Icons.Rounded.Favorite, null) }
            }
            Spacer(Modifier.height(20.dp))
            LinearWavyProgressIndicator(progress = { 0.38f }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("1:13", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text("3:12", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconToggleButton(checked = false, onCheckedChange = {}) { Icon(Icons.Rounded.Shuffle, null) }
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(64.dp), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.SkipPrevious, null)
                }
                FilledIconButton(
                    onClick = {},
                    modifier = Modifier.size(width = 112.dp, height = 80.dp),
                    shapes = IconButtonDefaults.shapes(),
                ) { Icon(Icons.Rounded.Pause, null, Modifier.size(36.dp)) }
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(64.dp), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.SkipNext, null)
                }
                IconToggleButton(checked = true, onCheckedChange = {}) { Icon(Icons.Rounded.Repeat, null) }
            }
            Spacer(Modifier.weight(1f))
            HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(bottom = 16.dp)) {
                IconButton(onClick = {}) { Icon(Icons.Rounded.Lyrics, null) }
                IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Download, null) }
            }
        }
    }
}
