package dev.musika.data.api

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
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

    @GET("lyrics/jobs/{id}") suspend fun lyricsJob(@Path("id") id: String): LyricsJob

    @POST("lyrics/jobs") suspend fun fetchLyrics(@Body body: LyricsJobRequest): LyricsJob
}
