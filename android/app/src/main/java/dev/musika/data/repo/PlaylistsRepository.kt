package dev.musika.data.repo

import dev.musika.data.api.CreatePlaylistRequest
import dev.musika.data.api.MusikaApi
import dev.musika.data.api.PlaylistDetail
import dev.musika.data.api.TrackIdsRequest
import dev.musika.data.api.UpdatePlaylistRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Edições de playlist. Cada mudança aumenta [version], e as telas abertas (lista de playlists,
 * a playlist) recarregam ao ver o número mudar.
 */
class PlaylistsRepository(private val api: () -> MusikaApi) {
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private suspend fun <T> changing(block: suspend () -> T): T = block().also { _version.update { it + 1 } }

    suspend fun create(name: String, trackIds: List<Long> = emptyList()): PlaylistDetail =
        changing { api().createPlaylist(CreatePlaylistRequest(name.trim(), trackIds.ifEmpty { null })) }

    suspend fun rename(id: Long, name: String): PlaylistDetail =
        changing { api().updatePlaylist(id, UpdatePlaylistRequest(name = name.trim())) }

    /** Troca a lista inteira (reordenar e remover numa chamada só). */
    suspend fun setTracks(id: Long, trackIds: List<Long>): PlaylistDetail =
        changing { api().updatePlaylist(id, UpdatePlaylistRequest(trackIds = trackIds)) }

    suspend fun append(id: Long, trackIds: List<Long>): PlaylistDetail =
        changing { api().appendToPlaylist(id, TrackIdsRequest(trackIds)) }

    /** Guarda um mix automático como playlist (com a data no nome). */
    suspend fun saveMix(key: String, utcOffset: Int): PlaylistDetail = changing { api().saveMix(key, utcOffset) }

    suspend fun delete(id: Long) = changing { api().deletePlaylist(id) }
}
