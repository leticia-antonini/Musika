@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.io.File

/**
 * Cache do streaming: o que já tocou fica no disco (até [maxBytes], o mais antigo sai
 * primeiro) e toca de novo sem rede. O OkHttp é o da API, que põe o token.
 */
class MediaCaches(context: Context, http: OkHttpClient, maxBytes: Long = 1L shl 30) {
    private val database = StandaloneDatabaseProvider(context)

    val stream = SimpleCache(File(context.cacheDir, "media"), LeastRecentlyUsedCacheEvictor(maxBytes), database)

    val http: DataSource.Factory = OkHttpDataSource.Factory(http)

    fun playbackDataSource(): DataSource.Factory = CacheDataSource.Factory()
        .setCache(stream)
        .setUpstreamDataSourceFactory(http)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
}
