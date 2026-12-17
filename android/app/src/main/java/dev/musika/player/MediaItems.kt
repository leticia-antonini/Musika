@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package dev.musika.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.musika.data.api.MusikaJson
import dev.musika.data.api.ServerUrl
import dev.musika.data.api.Track
import okhttp3.HttpUrl

private const val TRACK_KEY = "musika.track"
private const val RADIO_KEY = "musika.radio"

/**
 * Chave da faixa nos caches de áudio e id do download: o servidor entra junto, porque o mesmo id
 * em outro servidor é outra música.
 */
fun trackCacheKey(server: HttpUrl, id: Long) = "${serverKey(server)}/$id"

fun serverKey(server: HttpUrl) = "${server.host}:${server.port}${server.encodedPath.trimEnd('/')}"

/**
 * A faixa inteira vai nos extras, para a fila se reconstruir quando o app reconecta ao serviço. [radio]
 * marca as que entraram sozinhas no "continuar tocando".
 */
fun Track.toMediaItem(server: HttpUrl, radio: Boolean = false): MediaItem {
    val extras = Bundle().apply {
        putString(TRACK_KEY, MusikaJson.encodeToString(Track.serializer(), this@toMediaItem))
        if (radio) putBoolean(RADIO_KEY, true)
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artistName)
        .setAlbumTitle(albumTitle)
        .setAlbumArtist(albumArtistName)
        .setTrackNumber(trackNo)
        .setDiscNumber(discNo)
        .setReleaseYear(year)
        .setGenre(genre)
        .setDurationMs((duration * 1000).toLong())
        .setArtworkUri(coverId?.let { Uri.parse(ServerUrl.cover(server, it)) })
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .build()
    return MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(ServerUrl.stream(server, id))
        // A chave do cache não é a URL (que traz o token de outras formas e pode mudar de esquema).
        .setCustomCacheKey(trackCacheKey(server, id))
        .setMimeType(mime)
        .setMediaMetadata(metadata)
        .build()
}

/** Entrou sozinha, pelo "continuar tocando". */
fun MediaItem.isRadio(): Boolean = mediaMetadata.extras?.getBoolean(RADIO_KEY) == true

fun MediaItem.track(): Track? = mediaMetadata.extras?.getString(TRACK_KEY)?.let {
    runCatching { MusikaJson.decodeFromString<Track>(it) }.getOrNull()
}
