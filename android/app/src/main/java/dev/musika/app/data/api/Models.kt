package dev.musika.app.data.api

import kotlinx.serialization.Serializable

// Espelham os DTOs de server/src/library/catalog.ts e server/src/userdata.ts.
// Mudou um lado, mude o outro no mesmo PR.

@Serializable
data class User(val id: Long, val username: String, val role: String, val createdAt: Long)

@Serializable
data class ServerInfo(val name: String, val apiVersion: Int)

@Serializable
data class DownloadJob(
    val id: String,
    /** "track", "album" ou "artist". */
    val type: String,
    val deezerId: String,
    val title: String,
    val bitrate: String,
    val status: String,
    val createdAt: Long,
    val progress: Int = 0,
    val currentTrack: String? = null,
    val completedTracks: Int = 0,
    val failedTracks: Int = 0,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val error: String? = null,
)

@Serializable
data class DownloadRequest(val type: String, val id: String, val title: String, val bitrate: String = "320")

/** Resultado de GET /downloads/search: um item do Deezer que pode ser baixado. */
@Serializable
data class DownloadSearchResult(
    /** "track", "album" ou "artist". */
    val type: String,
    val id: String,
    val title: String,
    val subtitle: String = "",
    val coverUrl: String? = null,
)

@Serializable
data class LoginRequest(val username: String, val password: String, val deviceName: String? = null)

@Serializable
data class LoginResponse(val token: String, val user: User)

@Serializable
data class Track(
    val id: Long,
    val title: String,
    val artistId: Long,
    val artistName: String,
    val albumId: Long,
    val albumTitle: String,
    val albumArtistName: String,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val duration: Double,
    val bitrate: Int? = null,
    val mime: String,
    val size: Long,
    val coverId: String? = null,
    val path: String,
    val folder: String,
    val metadataLocked: Boolean = false,
)

@Serializable
data class Album(
    val id: Long,
    val title: String,
    val artistId: Long,
    val artistName: String,
    val year: Int? = null,
    val coverId: String? = null,
    val trackCount: Int,
    val duration: Double,
)

@Serializable
data class AlbumDetail(
    val id: Long,
    val title: String,
    val artistId: Long,
    val artistName: String,
    val year: Int? = null,
    val coverId: String? = null,
    val trackCount: Int,
    val duration: Double,
    val tracks: List<Track>,
)

@Serializable
data class Artist(
    val id: Long,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val coverId: String? = null,
)

@Serializable
data class ArtistDetail(
    val id: Long,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val coverId: String? = null,
    val albums: List<Album>,
    val tracks: List<Track>,
)

@Serializable
data class SearchResult(val tracks: List<Track>, val albums: List<Album>, val artists: List<Artist>)

@Serializable
data class FolderRef(val name: String, val path: String)

@Serializable
data class FolderListing(val path: String, val folders: List<FolderRef>, val tracks: List<Track>)

@Serializable
data class Playlist(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val duration: Double,
    val coverId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class PlaylistDetail(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val duration: Double,
    val coverId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val tracks: List<Track>,
)

@Serializable
data class CreatePlaylistRequest(val name: String, val trackIds: List<Long> = emptyList())

@Serializable
data class UpdatePlaylistRequest(val name: String? = null, val trackIds: List<Long>? = null)

@Serializable
data class TrackIdsRequest(val trackIds: List<Long>)

@Serializable
data class PlayRequest(val trackId: Long)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class TokenResponse(val token: String)

@Serializable
data class LyricLine(val timeMs: Long, val text: String)

/** Letra vinda de um .lrc ao lado da música (server/src/library/lyrics.ts). */
@Serializable
data class Lyrics(val synced: Boolean, val lines: List<LyricLine>)
