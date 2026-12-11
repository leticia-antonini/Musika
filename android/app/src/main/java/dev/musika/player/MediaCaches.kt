@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.io.File

/**
 * Dois caches em disco, com a mesma chave por faixa ("track-<id>"):
 * - [downloads]: o que a pessoa baixou para ouvir offline; só sai quando ela remove.
 * - [stream]: o que já tocou (até [maxStreamBytes], o mais antigo sai primeiro).
 * O player lê dos downloads, depois do cache de streaming, depois da rede (com o token da API).
 */
class MediaCaches(context: Context, http: OkHttpClient, maxStreamBytes: Long = 1L shl 30) {
    val database = StandaloneDatabaseProvider(context)

    val stream = SimpleCache(File(context.cacheDir, "media"), LeastRecentlyUsedCacheEvictor(maxStreamBytes), database)

    val downloads = SimpleCache(File(context.filesDir, "downloads"), NoOpCacheEvictor(), database)

    val http: DataSource.Factory = OkHttpDataSource.Factory(http)

    /** Bytes ocupados pelo cache de streaming (chame fora da thread principal). */
    fun streamBytes(): Long = stream.cacheSpace

    /** Esvazia o cache de streaming; os downloads ficam (chame fora da thread principal). */
    fun clearStream() = stream.keys.toList().forEach { runCatching { stream.removeResource(it) } }

    /**
     * Fonte dos downloads: o que já está no cache de streaming é copiado de lá, o resto vem da
     * rede, sem gravar no cache de streaming. Guardar uma música que acabou de tocar não baixa
     * de novo.
     */
    fun downloadDataSource(): DataSource.Factory = CacheDataSource.Factory()
        .setCache(stream)
        .setUpstreamDataSourceFactory(http)
        .setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    fun playbackDataSource(): DataSource.Factory {
        val streaming = CacheDataSource.Factory()
            .setCache(stream)
            .setUpstreamDataSourceFactory(http)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return CacheDataSource.Factory()
            .setCache(downloads)
            .setUpstreamDataSourceFactory(streaming)
            // Tocar não grava nos downloads; só o DownloadManager grava ali.
            .setCacheWriteDataSinkFactory(null)
    }
}
