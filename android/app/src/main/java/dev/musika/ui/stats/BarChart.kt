package dev.musika.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Uma barra do gráfico: [label] embaixo (null = sem rótulo) e [detail] ao tocar. */
data class Bar(val value: Int, val label: String?, val detail: String)

/**
 * Gráfico de barras simples, desenhado no Canvas (sem biblioteca de gráficos). Tocar numa barra
 * mostra o [Bar.detail] dela no topo; sem toque, mostra [summary].
 */
@Composable
fun BarChart(bars: List<Bar>, summary: String, modifier: Modifier = Modifier, height: Dp = 140.dp) {
    if (bars.isEmpty()) return
    val max = (bars.maxOf { it.value }).coerceAtLeast(1)
    var selected by remember(bars) { mutableStateOf<Int?>(null) }
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.surfaceContainerHighest
    val dim = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    Column(modifier) {
        Text(
            selected?.let { bars[it].detail } ?: summary,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(bars) {
                    detectTapGestures { offset ->
                        val i = (offset.x / (size.width.toFloat() / bars.size)).toInt().coerceIn(0, bars.lastIndex)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            val slot = size.width / bars.size
            val gap = (slot * 0.25f).coerceAtMost(8.dp.toPx())
            val width = (slot - gap).coerceAtLeast(1f)
            val radius = CornerRadius((width / 2).coerceAtMost(6.dp.toPx()))
            bars.forEachIndexed { i, bar ->
                val x = i * slot + gap / 2
                // Trilho de fundo, para os dias sem escuta não sumirem.
                drawRoundRect(muted, Offset(x, 0f), Size(width, size.height), radius)
                if (bar.value > 0) {
                    val h = (size.height * bar.value / max).coerceAtLeast(width.coerceAtMost(4.dp.toPx()))
                    val color = if (selected == null || selected == i) primary else dim
                    drawRoundRect(color, Offset(x, size.height - h), Size(width, h), radius)
                }
            }
        }
        if (bars.any { it.label != null }) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                bars.forEach { bar ->
                    // O rótulo pode ser mais largo que a barra: fica centrado nela, sem cortar.
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (bar.label != null) {
                            Text(
                                bar.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.wrapContentWidth(unbounded = true),
                            )
                        }
                    }
                }
            }
        }
    }
}
