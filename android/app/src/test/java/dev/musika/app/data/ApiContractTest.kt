package dev.musika.app.data

import dev.musika.app.data.api.AlbumDetail
import dev.musika.app.data.api.DownloadJob
import dev.musika.app.data.api.DownloadSearchResult
import dev.musika.app.data.api.LoginResponse
import dev.musika.app.data.api.Lyrics
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Garante que o app entende o JSON que o servidor produz (ver server/src/library/catalog.ts). */
class ApiContractTest {
    @Test
    fun parsesAlbumDetailFromServer() {
        val body = """
            {"id":1,"title":"Disco","artistId":2,"artistName":"Banda","year":null,"coverId":null,
             "trackCount":1,"duration":1.5,"tracks":[
               {"id":10,"title":"Abertura","artistId":2,"artistName":"Banda","albumId":1,"albumTitle":"Disco",
                "albumArtistName":"Banda","trackNo":1,"discNo":null,"year":null,"genre":null,"duration":1.5,
                "bitrate":128,"mime":"audio/wav","size":16044,"coverId":null,"path":"Banda/01.wav",
                "folder":"Banda","metadataLocked":false,"campoNovo":"ignorado"}]}
        """.trimIndent()
        val album = json.decodeFromString(AlbumDetail.serializer(), body)
        assertEquals("Disco", album.title)
        assertNull(album.year)
        assertEquals(1, album.tracks.single().trackNo)
    }

    @Test
    fun parsesLoginResponse() {
        val body = """{"token":"abc","user":{"id":1,"username":"admin","role":"admin","createdAt":1}}"""
        val res = json.decodeFromString(LoginResponse.serializer(), body)
        assertEquals("admin", res.user.role)
    }

    @Test
    fun parsesLyrics() {
        val body = """{"synced":true,"lines":[{"timeMs":1000,"text":"Oi"},{"timeMs":2000,"text":""}]}"""
        val lyrics = json.decodeFromString(Lyrics.serializer(), body)
        assertEquals(true, lyrics.synced)
        assertEquals(1000L, lyrics.lines.first().timeMs)
    }

    @Test
    fun parsesDownloadSearchResults() {
        val body = """
            [{"type":"track","id":"3135556","title":"Harder, Better, Faster, Stronger",
              "subtitle":"Daft Punk — Discovery","coverUrl":"https://cdn.example/a.jpg"},
             {"type":"album","id":"302127","title":"Discovery","subtitle":"Daft Punk · 14 faixas"}]
        """.trimIndent()
        val results = json.decodeFromString(ListSerializer(DownloadSearchResult.serializer()), body)
        assertEquals("3135556", results.first().id)
        assertNull(results.last().coverUrl)
    }

    @Test
    fun parsesDownloadJob() {
        val body = """
            {"id":"m1-1","type":"album","deezerId":"302127","title":"Discovery","bitrate":"320",
             "status":"queued","createdAt":1,"progress":0,"completedTracks":0,"failedTracks":0}
        """.trimIndent()
        val job = json.decodeFromString(DownloadJob.serializer(), body)
        assertEquals("album", job.type)
        assertEquals("Discovery", job.title)
    }

    @Test
    fun normalizesServerUrl() {
        assertEquals("http://192.168.0.10:4533/", normalizeServerUrl("192.168.0.10:4533"))
        assertEquals("https://musica.exemplo.com/", normalizeServerUrl(" https://musica.exemplo.com// "))
    }
}
