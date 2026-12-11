@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.offline

import android.content.Context
import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import dev.musika.data.api.MusikaJson
import dev.musika.data.api.ServerUrl
import dev.musika.data.api.Track
import dev.musika.data.session.SessionStore
import dev.musika.data.settings.SettingsStore
import androidx.media3.exoplayer.scheduler.Requirements
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.musika.player.MediaCaches
import dev.musika.player.serverKey
import dev.musika.player.trackCacheKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

enum class OfflineStatus { Queued, Downloading, Done, Failed }

data class OfflineTrack(val track: Track, val status: OfflineStatus, val progress: Float, val bytes: Long)

/**
 * Downloads para ouvir offline, sobre o DownloadManager do Media3. A faixa inteira (JSON) vai em
 * `DownloadRequest.data`, então o índice de downloads do Media3 já guarda tudo que a tela
 * "Baixadas" e o player precisam, sem banco próprio.
 */
class OfflineManager(
    private val context: Context,
    private val session: SessionStore,
    caches: MediaCaches,
    settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val manager = DownloadManager(context, caches.database, caches.downloads, caches.downloadDataSource(), Executors.newFixedThreadPool(3)).apply {
        maxParallelDownloads = 3
        minRetryCount = 3
    }

    private val _tracks = MutableStateFlow<Map<Long, OfflineTrack>>(emptyMap())

    /** Tudo que foi pedido para baixar, por id da faixa (inclui as que estão na fila ou falharam). */
    val tracks: StateFlow<Map<Long, OfflineTrack>> = _tracks.asStateFlow()

    private var ticker: Job? = null

    init {
        // "Baixar só no Wi-Fi": o DownloadManager pausa sozinho enquanto a rede não serve.
        scope.launch {
            settings.settings.map { it.downloadsWifiOnly }.distinctUntilChanged().collect { wifiOnly ->
                manager.requirements = Requirements(if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
            }
        }
        // Trocar de servidor (ou entrar de novo) muda quais downloads valem.
        scope.launch { session.state.collect { if (manager.isInitialized) reload() } }
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = reload()
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) = reload()
            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = reload()
        })
        if (manager.isInitialized) reload()
    }

    private fun reload() {
        val all = mutableMapOf<Long, OfflineTrack>()
        manager.downloadIndex.getDownloads().use { cursor ->
            while (cursor.moveToNext()) cursor.download.toOffline()?.let { all[it.track.id] = it }
        }
        _tracks.value = all
        if (all.values.any { it.status == OfflineStatus.Downloading || it.status == OfflineStatus.Queued }) startTicker()
    }

    /** O índice não avisa o progresso; enquanto algo baixa, lê os downloads ativos 2x por segundo. */
    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(500)
                val active = manager.currentDownloads
                if (active.isEmpty()) break
                _tracks.value = _tracks.value.toMutableMap().apply {
                    active.forEach { d -> d.toOffline()?.let { put(it.track.id, it) } }
                }
            }
        }
    }

    fun download(tracks: List<Track>) {
        val server = session.server ?: return
        val current = _tracks.value
        tracks.filter { current[it.id]?.status != OfflineStatus.Done }.distinctBy { it.id }.forEach { t ->
            val key = trackCacheKey(server, t.id)
            val request = DownloadRequest.Builder(key, Uri.parse(ServerUrl.stream(server, t.id)))
                .setCustomCacheKey(key)
                .setMimeType(t.mime)
                .setData(MusikaJson.encodeToString(Track.serializer(), t).encodeToByteArray())
                .build()
            DownloadService.sendAddDownload(context, MusikaDownloadService::class.java, request, false)
        }
    }

    fun remove(trackIds: Collection<Long>) {
        val server = session.server ?: return
        trackIds.forEach {
            DownloadService.sendRemoveDownload(context, MusikaDownloadService::class.java, trackCacheKey(server, it), false)
        }
    }

    /** Remove os downloads deste servidor. */
    fun removeAll() = remove(_tracks.value.keys)

    private fun Download.toOffline(): OfflineTrack? {
        val server = session.server ?: return null
        if (!request.id.startsWith(serverKey(server) + "/")) return null
        val track = runCatching { MusikaJson.decodeFromString<Track>(request.data.decodeToString()) }.getOrNull() ?: return null
        val status = when (state) {
            Download.STATE_COMPLETED -> OfflineStatus.Done
            Download.STATE_DOWNLOADING -> OfflineStatus.Downloading
            Download.STATE_FAILED -> OfflineStatus.Failed
            Download.STATE_REMOVING -> return null
            else -> OfflineStatus.Queued
        }
        val progress = if (status == OfflineStatus.Done) 1f else (percentDownloaded.takeIf { it >= 0 } ?: 0f) / 100f
        return OfflineTrack(track, status, progress, bytesDownloaded)
    }
}
