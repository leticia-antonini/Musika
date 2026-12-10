package dev.musika.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import dev.musika.container
import dev.musika.data.api.ServerUrl

/** URL da capa no servidor da sessão (o OkHttp do Coil põe o token). */
@Composable
fun coverUrl(coverId: String?): String? {
    val server = LocalContext.current.container.session.server ?: return null
    return coverId?.let { ServerUrl.cover(server, it) }
}

/** Capa de álbum, faixa ou playlist; sem capa, um ícone sobre a cor de superfície. */
@Composable
fun Cover(
    coverId: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    placeholder: ImageVector = Icons.Rounded.Album,
) {
    val url = coverUrl(coverId)
    var failed by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (url == null || failed) {
            Icon(placeholder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxSize(0.4f))
        } else {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxWidth().fillMaxSize(),
            )
        }
    }
}
