package dev.musika.ui.common

import dev.musika.AppContainer
import dev.musika.data.api.LyricsJob
import dev.musika.data.api.LyricsJobRequest
import dev.musika.data.api.TranscodeStatus
import dev.musika.data.api.attempt

/**
 * Pede ao servidor que busque no LRCLIB as letras que faltam em [path] ("" = biblioteca toda) e espera
 * a tarefa terminar. O progresso aparece pelas tarefas ao vivo (`AppContainer.jobs`). Só admin.
 */
suspend fun searchLyrics(app: AppContainer, path: String): Result<LyricsJob> {
    val job = attempt { app.api.fetchLyrics(LyricsJobRequest(path)) }.getOrElse { return Result.failure(it) }
    app.jobs.put { it.copy(lyrics = listOf(job) + it.lyrics.filter { l -> l.id != job.id }) }
    return Result.success(app.jobs.awaitFinished({ it.lyrics.find { l -> l.id == job.id } }) { it.active })
}

/** Resumo de uma busca terminada, para o aviso. */
fun lyricsSummary(job: LyricsJob): String = when {
    job.total == 0 -> "Todas as músicas já têm letra."
    job.status == TranscodeStatus.Failed -> job.error ?: "A busca de letras falhou."
    else -> buildString {
        append(if (job.found == 1) "1 letra encontrada" else "${job.found} letras encontradas")
        if (job.notFound > 0) append(", ${plural(job.notFound, "música sem letra", "músicas sem letra")} no LRCLIB")
        if (job.failed > 0) append(", ${job.failed} com erro")
        append('.')
    }
}

/** Texto de progresso de uma busca em andamento. */
fun lyricsProgress(job: LyricsJob): String =
    if (job.total == 0) "Procurando músicas sem letra…" else "Buscando letras · ${job.done} de ${job.total}"
