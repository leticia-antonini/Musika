package dev.musika.ui.theme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.musika.ui.components.coverUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = HashMap<String, Color?>()

/** Cor marcante da capa (Palette), para gerar a paleta do "Tocando agora". */
@Composable
fun rememberCoverColor(coverId: String?): Color? {
    val context = LocalContext.current
    val url = coverUrl(coverId)
    var color by remember(url) { mutableStateOf(url?.let { cache[it] }) }
    LaunchedEffect(url) {
        if (url != null && !cache.containsKey(url)) {
            color = extract(context, url)
            cache[url] = color
        }
    }
    return color
}

private suspend fun extract(context: Context, url: String): Color? {
    val request = ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        val palette = Palette.from(result.image.toBitmap()).generate()
        val swatch = palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
        swatch?.rgb?.let { Color(it) }
    }
}
