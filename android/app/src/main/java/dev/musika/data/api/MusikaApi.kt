package dev.musika.data.api

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** `/api/v1` do servidor Musika (server/src/api/routes.ts). */
interface MusikaApi {
    @GET("server") suspend fun server(): ServerInfo

    @POST("auth/login") suspend fun login(@Body body: LoginRequest): LoginResponse

    @POST("auth/logout") suspend fun logout()

    @GET("me") suspend fun me(): User

    @GET("tracks") suspend fun tracks(
        @Query("limit") limit: Int = 100,
        @Query("offset") offset: Int = 0,
        @Query("albumId") albumId: Long? = null,
        @Query("artistId") artistId: Long? = null,
    ): List<Track>

    @GET("tracks/random") suspend fun randomTracks(@Query("limit") limit: Int = 50): List<Track>

    @GET("tracks/{id}") suspend fun track(@Path("id") id: Long): Track

    @GET("tracks/{id}/lyrics") suspend fun lyrics(@Path("id") id: Long): Lyrics

    @POST("tracks/{id}/lyrics/translation") suspend fun translateLyrics(@Path("id") id: Long): LyricsTranslation

    @GET("albums") suspend fun albums(
        @Query("limit") limit: Int = 100,
        @Query("offset") offset: Int = 0,
        @Query("artistId") artistId: Long? = null,
    ): List<Album>

    @GET("albums/recent") suspend fun recentAlbums(@Query("limit") limit: Int = 20): List<Album>

    @GET("albums/{id}") suspend fun album(@Path("id") id: Long): AlbumDetail

    @GET("artists") suspend fun artists(
        @Query("limit") limit: Int = 100,
        @Query("offset") offset: Int = 0,
    ): List<Artist>

    @GET("artists/{id}") suspend fun artist(@Path("id") id: Long): ArtistDetail

    @GET("search") suspend fun search(@Query("q") q: String, @Query("limit") limit: Int = 20): SearchResult

    @GET("folders") suspend fun folder(@Query("path") path: String = ""): FolderListing

    @GET("playlists") suspend fun playlists(): List<Playlist>

    @POST("playlists") suspend fun createPlaylist(@Body body: CreatePlaylistRequest): PlaylistDetail

    @GET("playlists/{id}") suspend fun playlist(@Path("id") id: Long): PlaylistDetail

    @PATCH("playlists/{id}") suspend fun updatePlaylist(
        @Path("id") id: Long,
        @Body body: UpdatePlaylistRequest,
    ): PlaylistDetail

    @POST("playlists/{id}/tracks") suspend fun appendToPlaylist(
        @Path("id") id: Long,
        @Body body: TrackIdsRequest,
    ): PlaylistDetail

    @DELETE("playlists/{id}") suspend fun deletePlaylist(@Path("id") id: Long)

    @GET("favorites") suspend fun favorites(): List<Track>

    @GET("favorites/ids") suspend fun favoriteIds(): List<Long>

    @PUT("favorites/{id}") suspend fun addFavorite(@Path("id") id: Long)

    @DELETE("favorites/{id}") suspend fun removeFavorite(@Path("id") id: Long)

    @POST("plays") suspend fun recordPlay(@Body body: PlayRequest)

    @POST("plays/batch") suspend fun recordPlays(@Body body: PlayBatch): PlayBatchResult

    /** Mixes automáticos: humores e as mais ouvidas de ontem e da semana passada, no fuso do aparelho. */
    @GET("smart/mixes") suspend fun mixes(@Query("utcOffset") utcOffset: Int): List<Mix>

    @GET("smart/mixes/{key}") suspend fun mix(@Path("key") key: String, @Query("utcOffset") utcOffset: Int): MixDetail

    @POST("smart/mixes/{key}/save") suspend fun saveMix(@Path("key") key: String, @Query("utcOffset") utcOffset: Int): PlaylistDetail

    /** Lançamentos dos artistas mais ouvidos que faltam na biblioteca. */
    @GET("smart/releases") suspend fun releases(): List<Release>

    /** Só admin: baixa o álbum para a biblioteca. */
    @POST("smart/releases/{id}/download") suspend fun downloadRelease(@Path("id") id: Long): Release

    @POST("smart/releases/{id}/dismiss") suspend fun dismissRelease(@Path("id") id: Long)

    /** Descobrir (só admin): músicas novas do Deezer baixadas em Descobertas/. */
    @GET("smart/discover") suspend fun discover(): DiscoverState

    @POST("smart/discover/run") suspend fun runDiscover(): DiscoverState

    /** "Gostei": baixa o álbum inteiro (não favorita). */
    @POST("smart/discoveries/{id}/keep") suspend fun keepDiscovery(@Path("id") id: Long): DiscoverState

    @POST("smart/discoveries/{id}/reject") suspend fun rejectDiscovery(@Path("id") id: Long): DiscoverState

    /** Músicas da biblioteca parecidas com [RadioRequest.seeds], para continuar quando a fila acaba. */
    @POST("radio") suspend fun radio(@Body body: RadioRequest): List<Track>

    /** Músicas puladas no começo (o rádio e os mixes passam a evitar). */
    @POST("skips/batch") suspend fun recordSkips(@Body body: SkipBatch): PlayBatchResult

    /** Histórico, da mais recente para a mais antiga; [before] é o playedAt da última da página anterior. */
    @GET("plays") suspend fun plays(@Query("before") before: Long? = null, @Query("limit") limit: Int = 50): List<Play>

    @DELETE("plays/{id}") suspend fun deletePlay(@Path("id") id: Long)

    @DELETE("plays/imported") suspend fun deleteImportedPlays(): RemovedCount

    @GET("stats") suspend fun stats(
        @Query("from") from: Long?,
        @Query("to") to: Long?,
        @Query("utcOffset") utcOffset: Int,
    ): StatsOverview

    @GET("stats/top/artists") suspend fun topArtists(
        @Query("from") from: Long?,
        @Query("to") to: Long?,
        @Query("offset") offset: Int,
        @Query("limit") limit: Int = 50,
    ): List<TopArtist>

    @GET("stats/top/albums") suspend fun topAlbums(
        @Query("from") from: Long?,
        @Query("to") to: Long?,
        @Query("offset") offset: Int,
        @Query("limit") limit: Int = 50,
    ): List<TopAlbum>

    @GET("stats/top/tracks") suspend fun topTracks(
        @Query("from") from: Long?,
        @Query("to") to: Long?,
        @Query("offset") offset: Int,
        @Query("limit") limit: Int = 50,
    ): List<TopTrack>

    @GET("stats/missing") suspend fun missingFromLibrary(@Query("limit") limit: Int = 100): MissingFromLibrary

    @GET("stats/years") suspend fun statsYears(@Query("utcOffset") utcOffset: Int): List<Int>

    @GET("stats/year/{year}") suspend fun yearRecap(@Path("year") year: Int, @Query("utcOffset") utcOffset: Int): YearRecap

    @GET("me/lastfm") suspend fun lastfm(): LastfmAccount

    @PUT("me/lastfm") suspend fun setLastfmUser(@Body body: LastfmUsername): LastfmAccount

    @DELETE("me/lastfm") suspend fun forgetLastfm()

    @POST("me/lastfm/import") suspend fun importLastfm(): LastfmAccount

    /** Histórico exportado do Last.fm (JSON de lastfm.ghan.nl/export), o arquivo inteiro no corpo. */
    @POST("me/lastfm/file") suspend fun importLastfmFile(@Body file: RequestBody): LastfmAccount

    @GET("plays/recent") suspend fun recentlyPlayed(@Query("limit") limit: Int = 20): List<Track>

    @GET("plays/top") suspend fun mostPlayed(@Query("limit") limit: Int = 20): List<Track>

    @GET("downloads") suspend fun downloads(): List<DownloadJob>

    @GET("downloads/search") suspend fun searchDownloads(
        @Query("q") q: String,
        @Query("type") type: String? = null,
    ): List<DownloadSearchResult>

    @POST("downloads") suspend fun enqueueDownload(@Body body: DownloadRequest): DownloadJob

    @GET("downloads/artists/{id}") suspend fun deezerArtist(@Path("id") id: String): DeezerArtistPage

    @GET("transcodes") suspend fun transcodes(): List<TranscodeJob>

    @POST("transcodes") suspend fun transcode(@Body body: TranscodeRequest): TranscodeJob

    @GET("lyrics/jobs") suspend fun lyricsJobs(): List<LyricsJob>

    @GET("lyrics/jobs/{id}") suspend fun lyricsJob(@Path("id") id: String): LyricsJob

    @POST("lyrics/jobs") suspend fun fetchLyrics(@Body body: LyricsJobRequest): LyricsJob

    @PUT("me/password") suspend fun changePassword(@Body body: ChangePasswordRequest): TokenResponse

    // Só admin (server/src/api/admin.ts)

    @POST("admin/scan") suspend fun scan(): ScanResult

    @PUT("admin/tracks/{id}") suspend fun editTrack(@Path("id") id: Long, @Body body: MetadataEdit): MetadataResult

    @POST("admin/tracks/{id}/unlock") suspend fun unlockTrack(@Path("id") id: Long): Track

    @POST("admin/files/folders") suspend fun createFolder(@Body body: CreateFolderRequest): PathResponse

    @POST("admin/files/move") suspend fun move(@Body body: MoveRequest): PathResponse

    @POST("admin/files/delete") suspend fun delete(@Body body: PathRequest): DeleteResponse

    @Multipart
    @POST("admin/files/upload") suspend fun upload(
        @Part("folder") folder: RequestBody,
        @Part files: List<MultipartBody.Part>,
    ): UploadResult

    @GET("admin/stats") suspend fun stats(): LibraryOverview

    @GET("admin/jobs") suspend fun adminJobs(): List<AdminJob>

    @POST("admin/jobs/organize") suspend fun organize(): AdminJob

    @POST("admin/jobs/covers") suspend fun fixCovers(): AdminJob

    @POST("admin/jobs/upgrade") suspend fun upgrade(@Body body: PathRequest): AdminJob

    @POST("admin/jobs/translate") suspend fun translateAll(@Body body: PathRequest): AdminJob

    @GET("admin/users") suspend fun users(): List<User>

    @POST("admin/users") suspend fun createUser(@Body body: CreateUserRequest): User

    @PATCH("admin/users/{id}") suspend fun updateUser(@Path("id") id: Long, @Body body: UpdateUserRequest): User

    @DELETE("admin/users/{id}") suspend fun deleteUser(@Path("id") id: Long)
}
