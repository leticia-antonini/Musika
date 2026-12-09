package dev.musika.app.ui.theme

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tema da música que está tocando: as cores de destaque (primária, secundária, terciária e
 * seus containers) passam a vir da capa, e trocam com uma transição suave a cada faixa. O
 * resto do esquema (superfícies, erro) continua o do app. Sem capa, vale o tema normal.
 */
@Composable
fun ArtworkTheme(artworkUri: Any?, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val dark = base.surface.luminance() < 0.5f
    val seed = rememberArtworkSeed(artworkUri)
    val target = remember(seed, base, dark) { seed?.let { base.withSeed(it, dark) } ?: base }
    MaterialTheme(colorScheme = animateAccents(target), content = content)
}

/** Cor dominante da capa (ou nula enquanto carrega / sem capa). Guardada em cache por URI. */
@Composable
private fun rememberArtworkSeed(artworkUri: Any?): Color? {
    val context = LocalContext.current
    val key = artworkUri?.toString()
    var seed by remember(key) { mutableStateOf(key?.let { SeedCache[it] }) }
    LaunchedEffect(key) {
        if (key == null || seed != null) return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(artworkUri)
            .size(96)
            // Bitmaps de hardware não permitem ler os pixels.
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@LaunchedEffect
        val color = withContext(Dispatchers.Default) { dominantColor(result.image.toBitmap()) }
        SeedCache.put(key, color)
        seed = color
    }
    return seed
}

private val SeedCache = LruCache<String, Color>(64)

/**
 * Escolhe a cor da capa: agrupa os pixels por matiz (em 24 faixas) e fica com a faixa mais
 * representativa, pesando mais os pixels saturados. Capas quase sem cor caem na média.
 */
internal fun dominantColor(bitmap: Bitmap): Color {
    val w = bitmap.width
    val h = bitmap.height
    val step = maxOf(1, minOf(w, h) / 48)
    val weights = FloatArray(BUCKETS)
    val sums = Array(BUCKETS) { FloatArray(3) }
    var avgR = 0f
    var avgG = 0f
    var avgB = 0f
    var count = 0
    val hsl = FloatArray(3)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val p = bitmap.getPixel(x, y)
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            avgR += r
            avgG += g
            avgB += b
            count++
            ColorUtils.RGBToHSL(r, g, b, hsl)
            val (hue, sat, light) = Triple(hsl[0], hsl[1], hsl[2])
            if (sat > 0.2f && light in 0.15f..0.85f) {
                val bucket = ((hue / 360f) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
                val weight = sat * (1f - kotlin.math.abs(light - 0.5f))
                weights[bucket] += weight
                sums[bucket][0] += r * weight
                sums[bucket][1] += g * weight
                sums[bucket][2] += b * weight
            }
            x += step
        }
        y += step
    }
    val best = weights.indices.maxByOrNull { weights[it] } ?: 0
    val total = weights.sum()
    // Pouca cor de verdade (capa em preto e branco): usa a média, que vira um tom neutro.
    if (count == 0 || total < count * 0.02f) {
        val n = count.coerceAtLeast(1)
        return Color(avgR / n / 255f, avgG / n / 255f, avgB / n / 255f)
    }
    val wsum = weights[best]
    return Color(sums[best][0] / wsum / 255f, sums[best][1] / wsum / 255f, sums[best][2] / wsum / 255f)
}

private const val BUCKETS = 24

/** Cor no espaço HSL, com saturação e luminosidade limitadas a 0..1. */
private fun hsl(hue: Float, sat: Float, light: Float): Color =
    Color(ColorUtils.HSLToColor(floatArrayOf((hue + 360f) % 360f, sat.coerceIn(0f, 1f), light.coerceIn(0f, 1f))))

/**
 * Deriva as cores de destaque a partir de [seed], com tons próximos aos do Material: no tema
 * escuro, cores claras sobre containers escuros; no claro, o inverso. A terciária gira a matiz
 * para dar um contraste complementar (ex.: o botão de tocar).
 */
internal fun ColorScheme.withSeed(seed: Color, dark: Boolean): ColorScheme {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(
        android.graphics.Color.rgb((seed.red * 255).toInt(), (seed.green * 255).toInt(), (seed.blue * 255).toInt()),
        out,
    )
    val hue = out[0]
    // Capas sem cor viram um tema quase neutro, mas com um leve toque da matiz.
    val s = out[1].coerceIn(0.08f, 0.75f)
    val accent = s.coerceAtLeast(0.35f).takeIf { out[1] > 0.12f } ?: 0.1f
    val tHue = hue + 60f
    return if (dark) {
        copy(
            primary = hsl(hue, accent, 0.76f),
            onPrimary = hsl(hue, accent, 0.16f),
            primaryContainer = hsl(hue, s * 0.8f, 0.24f),
            onPrimaryContainer = hsl(hue, accent, 0.88f),
            inversePrimary = hsl(hue, accent, 0.4f),
            secondary = hsl(hue, s * 0.4f, 0.76f),
            onSecondary = hsl(hue, s * 0.4f, 0.16f),
            secondaryContainer = hsl(hue, s * 0.35f, 0.3f),
            onSecondaryContainer = hsl(hue, s * 0.4f, 0.88f),
            tertiary = hsl(tHue, accent, 0.76f),
            onTertiary = hsl(tHue, accent, 0.16f),
            tertiaryContainer = hsl(tHue, accent * 0.7f, 0.3f),
            onTertiaryContainer = hsl(tHue, accent, 0.88f),
        )
    } else {
        copy(
            primary = hsl(hue, accent, 0.36f),
            onPrimary = Color.White,
            primaryContainer = hsl(hue, accent, 0.86f),
            onPrimaryContainer = hsl(hue, accent, 0.14f),
            inversePrimary = hsl(hue, accent, 0.76f),
            secondary = hsl(hue, s * 0.4f, 0.38f),
            onSecondary = Color.White,
            secondaryContainer = hsl(hue, s * 0.45f, 0.88f),
            onSecondaryContainer = hsl(hue, s * 0.4f, 0.14f),
            tertiary = hsl(tHue, accent, 0.36f),
            onTertiary = Color.White,
            tertiaryContainer = hsl(tHue, accent, 0.86f),
            onTertiaryContainer = hsl(tHue, accent, 0.14f),
        )
    }
}

/** Anima as cores de destaque para a troca de faixa não "piscar" o tema. */
@Composable
private fun animateAccents(target: ColorScheme): ColorScheme {
    return target.copy(
        primary = anim(target.primary, "primary"),
        onPrimary = anim(target.onPrimary, "onPrimary"),
        primaryContainer = anim(target.primaryContainer, "primaryContainer"),
        onPrimaryContainer = anim(target.onPrimaryContainer, "onPrimaryContainer"),
        secondary = anim(target.secondary, "secondary"),
        onSecondary = anim(target.onSecondary, "onSecondary"),
        secondaryContainer = anim(target.secondaryContainer, "secondaryContainer"),
        onSecondaryContainer = anim(target.onSecondaryContainer, "onSecondaryContainer"),
        tertiary = anim(target.tertiary, "tertiary"),
        onTertiary = anim(target.onTertiary, "onTertiary"),
        tertiaryContainer = anim(target.tertiaryContainer, "tertiaryContainer"),
        onTertiaryContainer = anim(target.onTertiaryContainer, "onTertiaryContainer"),
    )
}

@Composable
private fun anim(color: Color, label: String): Color = animateColorAsState(color, tween(600), label = label).value
