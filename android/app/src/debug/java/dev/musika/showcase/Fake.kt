package dev.musika.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp

data class FakeAlbum(val title: String, val artist: String, val year: Int, val colors: List<Color>)
data class FakeTrack(val title: String, val artist: String, val album: FakeAlbum, val duration: String)

val fakeAlbums = listOf(
    FakeAlbum("Cidade Neon", "Os Ventania", 2021, listOf(Color(0xFFFF5F6D), Color(0xFF6A3093))),
    FakeAlbum("Jardim de Inverno", "Clara Mendes", 2024, listOf(Color(0xFF43C6AC), Color(0xFF191654))),
    FakeAlbum("Marés Distantes", "Aurora Vale", 2023, listOf(Color(0xFFF7971E), Color(0xFFFFD200))),
    FakeAlbum("Vento Sul", "Nara Lins", 2019, listOf(Color(0xFF00C6FF), Color(0xFF0072FF))),
    FakeAlbum("Pedra e Sal", "Trio Aroeira", 2022, listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0))),
    FakeAlbum("Luz Baixa", "Caio Brandão", 2020, listOf(Color(0xFF3CA55C), Color(0xFFB5AC49))),
)

val fakeTracks = listOf(
    FakeTrack("Avenida", "Os Ventania", fakeAlbums[0], "3:12"),
    FakeTrack("Lareira", "Clara Mendes", fakeAlbums[1], "1:51"),
    FakeTrack("Areia Quente", "Aurora Vale", fakeAlbums[2], "2:08"),
    FakeTrack("Farol", "Nara Lins", fakeAlbums[3], "4:01"),
    FakeTrack("Rua Sete", "Os Ventania", fakeAlbums[0], "2:47"),
    FakeTrack("Geada", "Clara Mendes", fakeAlbums[1], "3:30"),
    FakeTrack("Sal Grosso", "Trio Aroeira", fakeAlbums[4], "5:02"),
)

/** Capa falsa: gradiente com um disco, no lugar das capas reais. */
@Composable
fun FakeCover(album: FakeAlbum, modifier: Modifier = Modifier, shape: Shape = RectangleShape) {
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(album.colors)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Album, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.onSizeChanged { })
    }
}

val Dp0 = 0.dp
