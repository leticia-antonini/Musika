package dev.musika.data.api

import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Decodifica respostas reais do servidor (src/test/resources/contract/). */
class ApiContractTest {
    private fun read(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("contract/$name")) { "fixture $name" }.readText()

    @Test fun login() {
        val r = MusikaJson.decodeFromString<LoginResponse>(read("login.json"))
        assertEquals("tok_exemplo", r.token)
        assertTrue(r.user.isAdmin)
    }

    @Test fun album() {
        val a = MusikaJson.decodeFromString<AlbumDetail>(read("album.json"))
        assertEquals(a.trackCount, a.tracks.size)
        val t = a.tracks.first()
        assertEquals(a.id, t.albumId)
        assertNull(t.discNo)
        assertTrue(t.duration > 0)
        assertEquals(a.title, a.album.title)
    }

    @Test fun artist() {
        val a = MusikaJson.decodeFromString<ArtistDetail>(read("artist.json"))
        assertEquals(a.albumCount, a.albums.size)
        assertTrue(a.tracks.all { it.artistId == a.id })
    }

    @Test fun searchAndFolders() {
        val s = MusikaJson.decodeFromString<SearchResult>(read("search.json"))
        assertTrue(s.tracks.isNotEmpty() || s.albums.isNotEmpty() || s.artists.isNotEmpty())
        val f = MusikaJson.decodeFromString<FolderListing>(read("folders.json"))
        assertEquals("", f.path)
        assertTrue(f.folders.isNotEmpty())
    }

    @Test fun randomTracks() {
        val list = MusikaJson.decodeFromString(ListSerializer(Track.serializer()), read("random.json"))
        assertFalse(list.first().metadataLocked)
        assertEquals("audio/mpeg", list.first().mime)
    }

    @Test fun lyrics() {
        val l = MusikaJson.decodeFromString<Lyrics>(read("lyrics.json"))
        assertTrue(l.synced)
        assertEquals(12_500L, l.lines[1].timeMs)
    }

    @Test fun downloads() {
        val jobs = MusikaJson.decodeFromString(ListSerializer(DownloadJob.serializer()), read("downloads.json"))
        assertEquals(DownloadStatus.Downloading, jobs[0].status)
        assertTrue(jobs[0].status.active)
        assertEquals(DownloadKind.Track, jobs[1].type)
        assertEquals("Faixa indisponível.", jobs[1].error)
        val results = MusikaJson.decodeFromString(
            ListSerializer(DownloadSearchResult.serializer()),
            read("download-search.json"),
        )
        assertNull(results[1].coverUrl)
        assertEquals("album", results[0].type.wire)
    }

    @Test fun requestsEncodeLikeServerExpects() {
        assertEquals(
            """{"type":"album","id":"1","title":"X","bitrate":"flac"}""",
            MusikaJson.encodeToString(DownloadRequest.serializer(), DownloadRequest(DownloadKind.Album, "1", "X", "flac")),
        )
        assertEquals(
            """{"name":"Nova"}""",
            MusikaJson.encodeToString(CreatePlaylistRequest.serializer(), CreatePlaylistRequest("Nova")),
        )
    }
}
