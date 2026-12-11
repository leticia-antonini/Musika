package dev.musika.ui.common

import dev.musika.data.api.LyricsJob
import dev.musika.data.api.LyricsJobRequest
import dev.musika.data.api.MusikaApi
import dev.musika.data.api.TranscodeStatus
import dev.musika.data.api.attempt
import kotlinx.coroutines.delay

/**
 * Pede ao servidor que busque no LRCLIB as letras que faltam em [path] ("" = biblioteca toda) e
 * acompanha a tarefa até terminar, chamando [onUpdate] a cada consulta. Só admin.
 */
suspend fun searchLyrics(api: MusikaApi, path: String, onUpdate: (LyricsJob) -> Unit): Result<LyricsJob> {
    var job = attempt { api.fetchLyrics(LyricsJobRequest(path)) }.getOrElse { return Result.failure(it) }
    onUpdate(job)
    while (job.active) {
        delay(2_000)
        attempt { api.lyricsJob(job.id) }.getOrNull()?.let {
            job = it
            onUpdate(it)
        }
    }
    return Result.success(job)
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
