package dev.musika.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Direção C, "Compacta": mais conteúdo por tela, busca sempre no topo, barra de navegação padrão
// com mini player encaixado e barra de progresso; player clássico com prévia da letra.

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeC() {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.statusBarsPadding().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.weight(1f).height(56.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null)
                    Spacer(Modifier.width(12.dp))
                    Text("Buscar na sua música", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = {}) { Icon(Icons.Rounded.Settings, null) }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {}, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(8.dp)); Text("Seu mix")
                    }
                    OutlinedButton(onClick = {}, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Favorite, null); Spacer(Modifier.width(8.dp)); Text("Favoritas")
                    }
                }
            }
            item { SectionTitle("Adicionados recentemente") }
            item {
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(fakeAlbums) { a ->
                        Column(Modifier.width(128.dp)) {
                            FakeCover(a, Modifier.size(128.dp), MaterialTheme.shapes.large)
                            Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                            Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item { SectionTitle("Mais tocadas") }
            items(fakeTracks) { FakeTrackRow(it, MaterialTheme.shapes.small, coverSize = 44.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)) }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column {
                LinearProgressIndicator(progress = { 0.4f }, modifier = Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {})
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FakeCover(fakeAlbums[0], Modifier.size(44.dp), MaterialTheme.shapes.small)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Avenida", style = MaterialTheme.typography.titleSmall)
                        Text("Os Ventania", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = {}) { Icon(Icons.Rounded.Pause, null) }
                    IconButton(onClick = {}) { Icon(Icons.Rounded.SkipNext, null) }
                }
            }
        }
        NavigationBar {
            val labels = listOf("Início" to Icons.Rounded.Home, "Biblioteca" to Icons.Rounded.LibraryMusic, "Buscar" to Icons.Rounded.Search, "Playlists" to Icons.AutoMirrored.Rounded.PlaylistPlay)
            labels.forEachIndexed { i, (label, icon) ->
                NavigationBarItem(selected = i == 0, onClick = {}, icon = { Icon(icon, null) }, label = { Text(label) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AlbumC() {
    val album = fakeAlbums[3]
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        item {
            Row(Modifier.statusBarsPadding().padding(16.dp), verticalAlignment = Alignment.Bottom) {
                FakeCover(album, Modifier.size(148.dp), MaterialTheme.shapes.large)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("ÁLBUM", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(album.title, style = MaterialTheme.typography.headlineMediumEmphasized)
                    Text(album.artist, style = MaterialTheme.typography.titleMedium)
                    Text("${album.year} · 7 músicas · 24 min", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {}, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text("Tocar")
                }
                OutlinedButton(onClick = {}, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(8.dp)); Text("Aleatório")
                }
                IconButton(onClick = {}) { Icon(Icons.Rounded.MoreVert, null) }
            }
        }
        items(fakeTracks.size) { i ->
            FakeTrackRow(fakeTracks[i].copy(album = album), MaterialTheme.shapes.small, playing = i == 0, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 2.dp), leading = {
                Text("${i + 1}", modifier = Modifier.width(28.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerC() {
    val album = fakeAlbums[3]
    dev.musika.ui.theme.MusikaTheme(seed = album.colors[1]) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}) { Icon(Icons.Rounded.ExpandMore, null) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.MoreVert, null) }
            }
            FakeCover(album, Modifier.fillMaxWidth().aspectRatio(1f).padding(top = 8.dp), MaterialTheme.shapes.extraLarge)
            Spacer(Modifier.height(24.dp))
            Text("Farol", style = MaterialTheme.typography.headlineSmallEmphasized)
            Text("Nara Lins · Vento Sul", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(value = 0.3f, onValueChange = {}, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("1:12", style = MaterialTheme.typography.labelMedium); Spacer(Modifier.weight(1f)); Text("4:01", style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}) { Icon(Icons.Rounded.Shuffle, null) }
                IconButton(onClick = {}, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(32.dp)) }
                FilledIconButton(onClick = {}, modifier = Modifier.size(72.dp), shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Pause, null, Modifier.size(36.dp)) }
                IconButton(onClick = {}, modifier = Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, null, Modifier.size(32.dp)) }
                IconButton(onClick = {}) { Icon(Icons.Rounded.Repeat, null) }
            }
            Spacer(Modifier.weight(1f))
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Column(Modifier.padding(20.dp)) {
                    Text("Letra", style = MaterialTheme.typography.labelLarge)
                    Text("A luz do farol acende devagar", style = MaterialTheme.typography.titleLarge)
                    Text("e o mar responde em silêncio", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                }
            }
        }
    }
}
