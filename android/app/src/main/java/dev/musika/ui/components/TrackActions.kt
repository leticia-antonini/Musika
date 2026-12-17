package dev.musika.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.musika.offline.OfflineTrack
import dev.musika.data.api.Track

/** O que uma lista de faixas pode pedir ao app (player, favoritos, playlists). */
interface TrackActions {
    fun play(tracks: List<Track>, start: Int = 0)
    fun shuffle(tracks: List<Track>)
    fun playNext(track: Track)
    fun enqueue(tracks: List<Track>)
    fun toggleFavorite(track: Track)
    fun addToPlaylist(tracks: List<Track>)
    fun download(tracks: List<Track>)
    fun removeDownload(tracks: List<Track>)

    /** Conta admin: o menu da faixa ganha "Editar informações". */
    val canEdit: Boolean get() = false
    fun edit(track: Track) {}

    /** Faixa do Descobrir (só admin): "Gostei" baixa o álbum inteiro, sem favoritar. */
    fun isDiscovery(track: Track): Boolean = false
    fun keepDiscovery(track: Track) {}
}

/** Estado offline das faixas (baixada, baixando...), por id. */
val LocalOfflineTracks = compositionLocalOf<Map<Long, OfflineTrack>> { emptyMap() }

val LocalTrackActions = staticCompositionLocalOf<TrackActions> { error("TrackActions fora do MainScreen") }
