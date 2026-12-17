package dev.musika.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Espelham os DTOs de server/src/library/catalog.ts, server/src/userdata.ts e
// server/src/downloader.ts. Mudou um lado, mude o outro no mesmo commit.

@Serializable
data class User(val id: Long, val username: String, val role: String, val createdAt: Long) {
    val isAdmin: Boolean get() = role == "admin"
}

@Serializable
data class ServerInfo(val name: String, val apiVersion: Int)

@Serializable
data class LoginRequest(val username: String, val password: String, val deviceName: String? = null)

@Serializable
data class LoginResponse(val token: String, val user: User)

@Serializable
data class ArtistRef(val id: Long, val name: String)

@Serializable
data class Track(
    val id: Long,
    val title: String,
    /** Artista principal (o primeiro de [artists]). */
    val artistId: Long,
    /** Todos os artistas juntos, para exibir ("A, B"). */
    val artistName: String,
    /** Artistas da faixa, na ordem; vazio em downloads offline feitos antes de existir o campo. */
    val artists: List<ArtistRef> = emptyList(),
    val albumId: Long,
    val albumTitle: String,
    val albumArtistName: String,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    /** Segundos. */
    val duration: Double,
    /** kbps. */
    val bitrate: Int? = null,
    val mime: String,
    val size: Long,
    val coverId: String? = null,
    val path: String,
    val folder: String,
    val metadataLocked: Boolean = false,
) {
    /** Artistas para navegar até a página de cada um. */
    val artistRefs: List<ArtistRef> get() = artists.ifEmpty { listOf(ArtistRef(artistId, artistName)) }
}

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
) {
    val album get() = Album(id, title, artistId, artistName, year, coverId, trackCount, duration)
}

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
data class SearchResult(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
)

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
data class CreatePlaylistRequest(val name: String, val trackIds: List<Long>? = null)

@Serializable
data class UpdatePlaylistRequest(val name: String? = null, val trackIds: List<Long>? = null)

@Serializable
data class TrackIdsRequest(val trackIds: List<Long>)

/** [playedAt] (ms) é quando a escuta começou; sem ele o servidor usa a hora em que recebeu. */
@Serializable
data class PlayRequest(val trackId: Long, val playedAt: Long? = null)

@Serializable
data class PlayBatch(val plays: List<PlayRequest>)

@Serializable
data class PlayBatchResult(val saved: Int)

@Serializable
data class RadioRequest(val seeds: List<Long>, val exclude: List<Long> = emptyList(), val limit: Int = 15)

@Serializable
data class SkipRequest(val trackId: Long, val skippedAt: Long, val positionMs: Long = 0)

@Serializable
data class SkipBatch(val skips: List<SkipRequest>)

@Serializable
data class LyricLine(val timeMs: Long, val text: String)

/** Letra de um .lrc ao lado da música (server/src/library/lyrics.ts). */
@Serializable
data class Lyrics(val synced: Boolean, val lines: List<LyricLine>)

/**
 * Tradução para pt-BR (server/src/library/translate.ts): as mesmas linhas da letra, na mesma ordem.
 * `sameLanguage` = a letra já está em português e `lines` vem vazio.
 */
@Serializable
data class LyricsTranslation(val sourceLanguage: String, val sameLanguage: Boolean, val lines: List<LyricLine>)

// Aba Baixar (só admin): server/src/downloader.ts.

@Serializable
enum class DownloadKind {
    @SerialName("track") Track,
    @SerialName("album") Album,
    @SerialName("artist") Artist,
    ;

    val wire: String get() = name.lowercase()
}

@Serializable
data class DownloadSearchResult(
    val type: DownloadKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String? = null,
)

@Serializable
data class DownloadRequest(val type: DownloadKind, val id: String, val title: String)

@Serializable
enum class DownloadStatus {
    @SerialName("queued") Queued,
    @SerialName("downloading") Downloading,
    /** Baixou em FLAC e está convertendo para Opus no servidor. */
    @SerialName("transcoding") Transcoding,
    @SerialName("completed") Completed,
    @SerialName("completed_with_errors") CompletedWithErrors,
    @SerialName("failed") Failed,
    ;

    val active: Boolean get() = this == Queued || this == Downloading || this == Transcoding
}

@Serializable
data class DownloadJob(
    val id: String,
    val type: DownloadKind,
    val deezerId: String,
    val title: String,
    val bitrate: String,
    val status: DownloadStatus,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    /** 0 a 100. */
    val progress: Double,
    val currentTrack: String? = null,
    val completedTracks: Int,
    val failedTracks: Int,
    val error: String? = null,
)

@Serializable
enum class RecordType {
    @SerialName("album") Album,
    @SerialName("ep") Ep,
    @SerialName("single") Single,
    @SerialName("compile") Compilation,
}

/** Lançamento na página de um artista do Deezer; [inLibrary] compara o título com a biblioteca. */
@Serializable
data class DeezerRelease(
    val id: String,
    val title: String,
    val coverUrl: String? = null,
    val recordType: RecordType,
    val year: Int? = null,
    val tracks: Int? = null,
    val inLibrary: Boolean,
)

@Serializable
data class DeezerTopTrack(
    val type: DownloadKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String? = null,
    val inLibrary: Boolean,
)

@Serializable
data class DeezerArtist(
    val id: String,
    val name: String,
    val pictureUrl: String? = null,
    val albums: Int? = null,
    val fans: Int? = null,
)

/** `GET /downloads/artists/:id`. */
@Serializable
data class DeezerArtistPage(val artist: DeezerArtist, val top: List<DeezerTopTrack>, val releases: List<DeezerRelease>)

// Conversão para Opus do que já está na biblioteca: server/src/library/transcode.ts.

@Serializable
data class TranscodeRequest(val path: String)

@Serializable
enum class TranscodeStatus {
    @SerialName("queued") Queued,
    @SerialName("running") Running,
    @SerialName("completed") Completed,
    @SerialName("completed_with_errors") CompletedWithErrors,
    @SerialName("failed") Failed,
}

@Serializable
data class TranscodeJob(
    val id: String,
    val path: String,
    val status: TranscodeStatus,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val total: Int,
    val done: Int,
    val failed: Int,
    val current: String? = null,
    val error: String? = null,
) {
    val active: Boolean get() = status == TranscodeStatus.Queued || status == TranscodeStatus.Running
}

// Busca de letras no LRCLIB: server/src/library/lrclib.ts. Os estados são os mesmos da conversão.

@Serializable
data class LyricsJobRequest(val path: String)

@Serializable
data class LyricsJob(
    val id: String,
    val path: String,
    val status: TranscodeStatus,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val total: Int,
    val done: Int,
    val found: Int,
    val notFound: Int,
    val failed: Int,
    val current: String? = null,
    val error: String? = null,
) {
    val active: Boolean get() = status == TranscodeStatus.Queued || status == TranscodeStatus.Running
}

@Serializable
data class ErrorBody(val error: String)

/** Mix automático: humor (análise de áudio) ou top de ontem/semana passada. */
@Serializable
data class Mix(
    val key: String,
    val name: String,
    val description: String,
    val kind: String,
    val coverIds: List<String> = emptyList(),
    val trackCount: Int,
)

@Serializable
data class MixDetail(
    val key: String,
    val name: String,
    val description: String,
    val kind: String,
    val coverIds: List<String> = emptyList(),
    val trackCount: Int,
    val tracks: List<Track>,
)

/** Uma música do Descobrir (status: pending, ready, keeping, kept, failed). */
@Serializable
data class Discovery(
    val id: Long,
    val status: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val reason: String,
    val error: String? = null,
    val createdAt: Long,
    val expiresAt: Long? = null,
    val track: Track? = null,
)

@Serializable
data class DiscoverState(
    val generating: Boolean,
    val lastRun: Long? = null,
    val error: String? = null,
    val items: List<Discovery>,
)

/** Lançamento recente de um artista que a conta ouve (status: new, downloading). */
@Serializable
data class Release(
    val id: Long,
    val deezerAlbumId: String,
    val artist: String,
    val title: String,
    val coverUrl: String? = null,
    val recordType: String,
    val releaseDate: String,
    val status: String,
)
