package dev.musika.ui.deezer

import dev.musika.data.api.DeezerRelease
import dev.musika.data.api.DownloadJob
import dev.musika.data.api.DownloadKind
import dev.musika.data.api.DownloadStatus
import dev.musika.data.api.RecordType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals("Opus", bitrateLabel("opus"))
    }

    @Test fun retry() {
        val failed = job(DownloadStatus.Failed)
        assertTrue(canRetry(failed, listOf(failed)))
        assertTrue(canRetry(job(DownloadStatus.CompletedWithErrors), emptyList()))
        assertFalse(canRetry(job(DownloadStatus.Completed), emptyList()))
        assertFalse(canRetry(job(DownloadStatus.Downloading), emptyList()))
        // Pedido de novo depois: o botão some do job antigo.
        val again = failed.copy(id = "2", status = DownloadStatus.Queued, createdAt = 10)
        assertFalse(canRetry(failed, listOf(again, failed)))
    }

    @Test fun releases() {
        val release = DeezerRelease("1", "Discovery", recordType = RecordType.Album, year = 2001, tracks = 14, inLibrary = true)
        assertEquals("2001 · 14 faixas", releaseSubtitle(release))
        assertEquals("1 faixa", releaseSubtitle(release.copy(year = null, tracks = 1)))
        assertEquals("", releaseSubtitle(release.copy(year = null, tracks = null)))
        assertEquals("EPs", sectionTitle(RecordType.Ep))
        assertEquals("Coletâneas", sectionTitle(RecordType.Compilation))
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
        assertEquals("Convertendo para Opus", statusLabel(job(DownloadStatus.Transcoding)))
    }
}
