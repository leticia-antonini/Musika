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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// Direção B, "Formas": tipografia grande e capas recortadas nas formas do M3 Expressive
// (biscoito, trevo, sol…); barra de navegação curta com o mini player encostado.

@Composable
private fun shapeFor(i: Int): Shape = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Arch,
    MaterialShapes.Sunny, MaterialShapes.Cookie4Sided, MaterialShapes.Pill,
)[i % 6].toShape()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeB() {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(span = { GridItemSpan(2) }) {
                Column(Modifier.statusBarsPadding().padding(top = 24.dp)) {
                    Text("Musika", style = MaterialTheme.typography.displayLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        FilterChip(selected = true, onClick = {}, label = { Text("Tudo") })
                        FilterChip(selected = false, onClick = {}, label = { Text("Favoritas") })
                        FilterChip(selected = false, onClick = {}, label = { Text("Baixadas") })
                    }
                }
            }
            item(span = { GridItemSpan(2) }) {
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.extraLarge) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        FakeCover(fakeAlbums[3], Modifier.size(104.dp), MaterialShapes.Cookie12Sided.toShape())
                        Spacer(Modifier.width(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Seu mix", style = MaterialTheme.typography.headlineSmallEmphasized)
                            Text("Feito agora, só para você", style = MaterialTheme.typography.bodyMedium)
                        }
                        FilledIconButton(
                            onClick = {},
                            modifier = Modifier.size(64.dp),
                            shape = MaterialShapes.Sunny.toShape(),
                        ) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(32.dp)) }
                    }
                }
            }
            item(span = { GridItemSpan(2) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recentes", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.weight(1f))
                    TextButton(onClick = {}) { Text("Ver tudo") }
                }
            }
            items(fakeAlbums.size) { i ->
                val a = fakeAlbums[i]
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FakeCover(a, Modifier.fillMaxWidth().aspectRatio(1f), shapeFor(i))
                    Text(a.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                FakeCover(fakeAlbums[0], Modifier.size(48.dp), MaterialShapes.Cookie9Sided.toShape())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Avenida", style = MaterialTheme.typography.titleSmall)
                    Text("Os Ventania", style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Pause, null) }
            }
        }
        ShortNavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            val labels = listOf("Início" to Icons.Rounded.Home, "Biblioteca" to Icons.Rounded.LibraryMusic, "Buscar" to Icons.Rounded.Search, "Playlists" to Icons.AutoMirrored.Rounded.PlaylistPlay)
            labels.forEachIndexed { i, (label, icon) ->
                ShortNavigationBarItem(selected = i == 0, onClick = {}, icon = { Icon(icon, null) }, label = { Text(label) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AlbumB() {
    val album = fakeAlbums[2]
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
        item {
            Column(
                Modifier.fillMaxWidth().statusBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FakeCover(album, Modifier.size(260.dp), MaterialShapes.Cookie12Sided.toShape())
                Spacer(Modifier.height(20.dp))
                Text(album.title, style = MaterialTheme.typography.displaySmallEmphasized, textAlign = TextAlign.Center)
                Text(album.artist, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text("${album.year} · 4 músicas · 6 min", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = {}, modifier = Modifier.size(56.dp), shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Shuffle, null) }
                    FilledIconButton(onClick = {}, modifier = Modifier.size(88.dp), shape = MaterialShapes.Sunny.toShape()) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(40.dp))
                    }
                    FilledTonalIconButton(onClick = {}, modifier = Modifier.size(56.dp), shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Download, null) }
                }
            }
        }
        item {
            Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.padding(horizontal = 12.dp)) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    fakeTracks.take(4).forEachIndexed { i, t ->
                        FakeTrackRow(t.copy(album = album), shapeFor(i), coverSize = 48.dp, favorite = i == 2, playing = i == 0)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerB() {
    val album = fakeAlbums[2]
    dev.musika.ui.theme.MusikaTheme(seed = album.colors[0]) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconButton(onClick = {}, modifier = Modifier.align(Alignment.Start)) { Icon(Icons.Rounded.ExpandMore, null) }
            Spacer(Modifier.height(16.dp))
            FakeCover(album, Modifier.fillMaxWidth().aspectRatio(1f), MaterialShapes.Cookie9Sided.toShape())
            Spacer(Modifier.height(28.dp))
            Text("Areia Quente", style = MaterialTheme.typography.displaySmallEmphasized, textAlign = TextAlign.Center)
            Text("Aurora Vale", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(20.dp))
            LinearWavyProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth().height(12.dp))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("1:19", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text("2:08", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(64.dp), shape = MaterialShapes.Cookie4Sided.toShape()) { Icon(Icons.Rounded.SkipPrevious, null) }
                FilledIconButton(onClick = {}, modifier = Modifier.size(104.dp), shape = MaterialShapes.Cookie9Sided.toShape()) {
                    Icon(Icons.Rounded.Pause, null, Modifier.size(44.dp))
                }
                FilledTonalIconButton(onClick = {}, modifier = Modifier.size(64.dp), shape = MaterialShapes.Cookie4Sided.toShape()) { Icon(Icons.Rounded.SkipNext, null) }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                IconButton(onClick = {}) { Icon(Icons.Rounded.Shuffle, null) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Lyrics, null) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.primary) }
                IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Repeat, null) }
            }
        }
    }
}
