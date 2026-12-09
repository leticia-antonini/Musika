package dev.musika.app.data

import android.os.Build
import dev.musika.app.data.api.ChangePasswordRequest
import dev.musika.app.data.api.DownloadJob
import dev.musika.app.data.api.DownloadRequest
import dev.musika.app.data.api.DownloadSearchResult
import dev.musika.app.data.api.CreatePlaylistRequest
import dev.musika.app.data.api.LoginRequest
import dev.musika.app.data.api.Lyrics
import dev.musika.app.data.api.MusikaApi
import dev.musika.app.data.api.PlayRequest
import dev.musika.app.data.api.Track
import dev.musika.app.data.api.TrackIdsRequest
import dev.musika.app.data.api.UpdatePlaylistRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import retrofit2.HttpException

class NotLoggedInException : IllegalStateException("Sessão encerrada.")

/** Ponto único de acesso ao servidor para a UI e o player. */
class MusikaRepository(private val sessions: SessionStore, private val apis: ApiProvider) {
    private val _favoriteIds = MutableStateFlow<Set<Long>>(emptySet())
    val favoriteIds: StateFlow<Set<Long>> = _favoriteIds.asStateFlow()

    private val session get() = sessions.current ?: throw NotLoggedInException()
    private val api: MusikaApi get() = apis.forServer(session.serverUrl)

    fun streamUrl(trackId: Long): String = "${session.serverUrl}api/v1/tracks/$trackId/stream"

    fun coverUrl(coverId: String?): String? =
        coverId?.let { id -> sessions.current?.let { "${it.serverUrl}api/v1/covers/$id" } }

    suspend fun login(serverInput: String, username: String, password: String) {
        val url = normalizeServerUrl(serverInput)
        val anon = apis.forServer(url)
        anon.server() // falha cedo se o endereço não for um servidor Musika
        val res = anon.login(LoginRequest(username.trim(), password, Build.MODEL))
        sessions.save(Session(url, res.token, res.user.username, res.user.role))
        refreshFavorites()
    }

    suspend fun logout() {
        runCatching { api.logout() }
        sessions.clear()
        _favoriteIds.value = emptySet()
    }

    suspend fun changePassword(current: String, new: String) {
        val res = api.changePassword(ChangePasswordRequest(current, new))
        sessions.updateToken(res.token)
    }

    suspend fun downloads(): List<DownloadJob> = api.downloads()
    suspend fun searchDownloads(query: String, type: String?) = api.searchDownloads(query, type)
    suspend fun enqueueDownload(item: DownloadSearchResult, bitrate: String) =
        api.enqueueDownload(DownloadRequest(item.type, item.id, item.title, bitrate))

    suspend fun recentAlbums() = api.recentAlbums()
    suspend fun recentlyPlayed() = api.recentlyPlayed()
    suspend fun mostPlayed() = api.mostPlayed()
    suspend fun randomTracks() = api.randomTracks()
    /** Letra da faixa, ou null se ela não tiver arquivo .lrc. */
    suspend fun lyrics(trackId: Long): Lyrics? =
        try {
            api.lyrics(trackId)
        } catch (e: HttpException) {
            if (e.code() == 404) null else throw e
        }

    suspend fun albums(offset: Int = 0) = api.albums(limit = 500, offset = offset)
    suspend fun album(id: Long) = api.album(id)
    suspend fun artists(offset: Int = 0) = api.artists(limit = 500, offset = offset)
    suspend fun artist(id: Long) = api.artist(id)
    suspend fun tracks(offset: Int = 0) = api.tracks(limit = 500, offset = offset)
    suspend fun search(query: String) = api.search(query)
    suspend fun folder(path: String) = api.folder(path)

    suspend fun playlists() = api.playlists()
    suspend fun playlist(id: Long) = api.playlist(id)
    suspend fun createPlaylist(name: String, trackIds: List<Long> = emptyList()) =
        api.createPlaylist(CreatePlaylistRequest(name, trackIds))
    suspend fun renamePlaylist(id: Long, name: String) = api.updatePlaylist(id, UpdatePlaylistRequest(name = name))
    suspend fun setPlaylistTracks(id: Long, trackIds: List<Long>) =
        api.updatePlaylist(id, UpdatePlaylistRequest(trackIds = trackIds))
    suspend fun addToPlaylist(id: Long, trackIds: List<Long>) = api.addToPlaylist(id, TrackIdsRequest(trackIds))
    suspend fun deletePlaylist(id: Long) = api.deletePlaylist(id)

    suspend fun favorites(): List<Track> = api.favorites()

    suspend fun refreshFavorites() {
        _favoriteIds.value = api.favoriteIds().toSet()
    }

    /** Atualização otimista: a UI muda na hora e volta atrás se o servidor recusar. */
    suspend fun toggleFavorite(trackId: Long) {
        val wasFavorite = trackId in _favoriteIds.value
        _favoriteIds.update { if (wasFavorite) it - trackId else it + trackId }
        try {
            if (wasFavorite) api.removeFavorite(trackId) else api.addFavorite(trackId)
        } catch (e: Exception) {
            _favoriteIds.update { if (wasFavorite) it + trackId else it - trackId }
            throw e
        }
    }

    suspend fun recordPlay(trackId: Long) {
        runCatching { api.recordPlay(PlayRequest(trackId)) }
    }
}
