package dev.musika.ui.deezer

import dev.musika.data.api.DownloadJob
import dev.musika.data.api.DownloadKind
import dev.musika.data.api.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DeezerLabelsTest {
    private fun job(status: DownloadStatus, progress: Double = 0.0, ok: Int = 0, failed: Int = 0) = DownloadJob(
        id = "1", type = DownloadKind.Album, deezerId = "302127", title = "Discovery", bitrate = "320",
        status = status, createdAt = 0, progress = progress, completedTracks = ok, failedTracks = failed,
    )

    @Test fun bitrate() {
        assertEquals("FLAC", bitrateLabel("flac"))
        assertEquals("MP3 320 kbps", bitrateLabel("320"))
        assertEquals("MP3 128 kbps", bitrateLabel("128"))
    }

    @Test fun status() {
        assertEquals("Na fila", statusLabel(job(DownloadStatus.Queued)))
        assertEquals("Baixando 42%", statusLabel(job(DownloadStatus.Downloading, progress = 42.7)))
        assertEquals("Concluído · 14 músicas", statusLabel(job(DownloadStatus.Completed, ok = 14)))
        assertEquals("Concluído · 1 música", statusLabel(job(DownloadStatus.Completed, ok = 1)))
        assertEquals(
            "Concluído com erros · 12 ok, 2 falharam",
            statusLabel(job(DownloadStatus.CompletedWithErrors, ok = 12, failed = 2)),
        )
        assertEquals("Falhou", statusLabel(job(DownloadStatus.Failed)))
    }
}
