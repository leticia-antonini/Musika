package dev.musika.ui.common

import java.text.Normalizer
import java.util.Locale

/** 125.4 → "2:05"; 3725 → "1:02:05". */
fun formatDuration(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}

fun formatDurationMs(ms: Long): String = formatDuration(ms / 1000.0)

/** Duração longa por extenso: "42 min", "1 h 05 min". */
fun formatLongDuration(seconds: Double): String {
    val minutes = (seconds / 60).toLong()
    return if (minutes >= 60) String.format(Locale.ROOT, "%d h %02d min", minutes / 60, minutes % 60) else "$minutes min"
}

fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

/** Minúsculas e sem acentos, para filtrar sem diferenciar "Música" de "musica". */
fun foldForSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)

fun matchesFilter(query: String, vararg fields: String?): Boolean {
    val q = foldForSearch(query.trim())
    if (q.isEmpty()) return true
    return fields.any { it != null && foldForSearch(it).contains(q) }
}

/** Saudação pela hora do dia. */
fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Bom dia,"
    in 12..17 -> "Boa tarde,"
    else -> "Boa noite,"
}
