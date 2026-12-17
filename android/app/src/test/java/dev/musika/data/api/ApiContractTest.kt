package dev.musika.data.api

import dev.musika.data.jobs.Jobs
import dev.musika.data.jobs.JobsUpdate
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

    @Test fun mixes() {
        val list = MusikaJson.decodeFromString(ListSerializer(Mix.serializer()), read("mixes.json"))
        assertEquals("day", list.first().key)
        assertTrue(list.any { it.kind == "mood" })
        val mix = MusikaJson.decodeFromString<MixDetail>(read("mix.json"))
        assertEquals(2, mix.tracks.size)
        assertEquals(mix.trackCount, mix.tracks.size)
    }

    @Test fun discover() {
        val state = MusikaJson.decodeFromString<DiscoverState>(read("discover.json"))
        assertFalse(state.generating)
        val item = state.items.single()
        assertEquals("ready", item.status)
        assertTrue(item.track!!.path.startsWith("Descobertas/"))
    }

    @Test fun releases() {
        val list = MusikaJson.decodeFromString(ListSerializer(Release.serializer()), read("releases.json"))
        assertEquals(2, list.size)
        assertEquals("new", list.first().status)
        assertNull(list[1].coverUrl)
    }

    @Test fun randomTracks() {
        val list = MusikaJson.decodeFromString(ListSerializer(Track.serializer()), read("random.json"))
        assertFalse(list.first().metadataLocked)
        assertEquals("audio/mpeg", list.first().mime)
        assertEquals(listOf(ArtistRef(2, "Clara Mendes"), ArtistRef(1, "Os Ventania")), list.first().artistRefs)
    }

    @Test fun trackWithoutArtistsFallsBackToMainArtist() {
        // Servidores antigos (e downloads offline antigos) não mandam `artists`.
        val page = MusikaJson.decodeFromString<ArtistDetail>(read("artist.json"))
        val track = page.tracks.first()
        assertEquals(listOf(ArtistRef(track.artistId, track.artistName)), track.artistRefs)
    }

    @Test fun lyricsJob() {
        val job = MusikaJson.decodeFromString<LyricsJob>(read("lyrics-job.json"))
        assertEquals(TranscodeStatus.CompletedWithErrors, job.status)
        assertEquals(2, job.notFound)
        assertFalse(job.active)
    }

    @Test fun lyrics() {
        val l = MusikaJson.decodeFromString<Lyrics>(read("lyrics.json"))
        assertTrue(l.synced)
        assertEquals(12_500L, l.lines[1].timeMs)
    }

    @Test fun lyricsTranslation() {
        val t = MusikaJson.decodeFromString<LyricsTranslation>(read("lyrics-translation.json"))
        assertEquals("EN", t.sourceLanguage)
        assertEquals(listOf("Olá", "", "Mundo"), t.lines.map { it.text })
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

    @Test fun deezerArtistPage() {
        val page = MusikaJson.decodeFromString<DeezerArtistPage>(read("deezer-artist.json"))
        assertEquals("Daft Punk", page.artist.name)
        assertTrue(page.top[0].inLibrary)
        assertEquals(DownloadKind.Track, page.top[1].type)
        assertNull(page.top[1].coverUrl)
        assertEquals(listOf(RecordType.Album, RecordType.Album, RecordType.Single, RecordType.Compilation), page.releases.map { it.recordType })
        assertNull(page.releases[2].year)
        assertEquals(13, page.releases[0].tracks)
    }

    @Test fun transcodes() {
        val jobs = MusikaJson.decodeFromString(ListSerializer(TranscodeJob.serializer()), read("transcodes.json"))
        assertEquals(TranscodeStatus.Running, jobs[0].status)
        assertEquals(3, jobs[0].done)
        assertEquals(TranscodeStatus.CompletedWithErrors, jobs[1].status)
        assertNull(jobs[1].current)
        assertEquals(
            """{"path":"Daft Punk"}""",
            MusikaJson.encodeToString(TranscodeRequest.serializer(), TranscodeRequest("Daft Punk")),
        )
    }

    @Test fun downloadingAndTranscodingAreActive() {
        val job = MusikaJson.decodeFromString<DownloadJob>(
            """{"id":"1","type":"album","deezerId":"2","title":"X","bitrate":"opus","status":"transcoding",""" +
                """"createdAt":0,"progress":95,"completedTracks":3,"failedTracks":0}""",
        )
        assertEquals(DownloadStatus.Transcoding, job.status)
        assertTrue(job.status.active)
    }

    @Test fun adminJobs() {
        val jobs = MusikaJson.decodeFromString(ListSerializer(AdminJob.serializer()), read("admin-jobs.json"))
        assertEquals(
            listOf(AdminJobKind.Translate, AdminJobKind.Upgrade, AdminJobKind.Covers, AdminJobKind.Organize),
            jobs.map { it.kind },
        )
        assertEquals(25, jobs[0].translated)
        assertEquals(14, jobs[0].skipped)
        assertEquals(TranscodeStatus.CompletedWithErrors, jobs[0].status)
        assertTrue(jobs[1].active)
        assertEquals(2, jobs[1].upgraded)
        assertEquals(3, jobs[2].found)
        assertEquals(TranscodeStatus.Failed, jobs[3].status)
        assertEquals("Biblioteca ocupada.", jobs[3].error)
    }

    @Test fun adminStats() {
        val o = MusikaJson.decodeFromString(LibraryOverview.serializer(), read("admin-stats.json"))
        assertEquals(512, o.tracks)
        assertEquals(4823019520L, o.size)
        assertEquals(LyricsOverview(402, 377, 110, 215, 64, 123), o.lyrics)
        assertEquals(19, o.lowQuality)
        assertEquals(FormatCount("OPUS", 450), o.formats.first())
    }

    @Test fun jobEvents() {
        val first = MusikaJson.decodeFromString(JobsUpdate.serializer(), read("events.json"))
        val jobs = Jobs().merge(first)
        assertEquals(42.0, jobs.downloads.single().progress.toDouble(), 0.0)
        assertEquals(30, jobs.lyrics.single().done)
        assertEquals(AdminJobKind.Translate, jobs.tasks.single().kind)
        assertEquals(setOf("d:k1", "l:l1", "Translate:t1"), jobs.activeKeys)

        // As mensagens seguintes trazem só as listas que mudaram.
        val next = MusikaJson.decodeFromString(JobsUpdate.serializer(), """{"lyrics":[]}""")
        val merged = jobs.merge(next)
        assertTrue(merged.lyrics.isEmpty())
        assertEquals(jobs.downloads, merged.downloads)
        assertEquals(jobs.tasks, merged.tasks)
    }

    @Test fun adminUsersAndUpload() {
        val users = MusikaJson.decodeFromString(ListSerializer(User.serializer()), read("admin-users.json"))
        assertEquals(listOf(false, true), users.map { it.isAdmin })
        val upload = MusikaJson.decodeFromString<UploadResult>(read("upload.json"))
        assertEquals(listOf("notas.txt"), upload.rejected)
    }

    @Test fun requestsEncodeLikeServerExpects() {
        assertEquals(
            """{"type":"album","id":"1","title":"X"}""",
            MusikaJson.encodeToString(DownloadRequest.serializer(), DownloadRequest(DownloadKind.Album, "1", "X")),
        )
        assertEquals(
            """{"name":"Nova"}""",
            MusikaJson.encodeToString(CreatePlaylistRequest.serializer(), CreatePlaylistRequest("Nova")),
        )
    }

    @Test fun listeningStats() {
        val s = MusikaJson.decodeFromString<StatsOverview>(read("stats.json"))
        assertEquals(2, s.totals.plays)
        assertTrue(s.totals.estimated)
        assertEquals("day", s.timeline.unit)
        assertEquals(7, s.timeline.buckets.size)
        assertEquals(24, s.hours.size)
        assertEquals(7, s.weekdays.size)
        assertTrue(s.topArtists.first { it.name == "Adele" }.artistId != null)
        assertNull(s.topArtists.first { it.name == "Radiohead" }.artistId)
        assertNull(s.topTracks.first { it.title == "Creep" }.track)
        assertEquals(0, s.previous?.plays)

        val y = MusikaJson.decodeFromString<YearRecap>(read("stats-year.json"))
        assertEquals(2025, y.year)
        assertEquals(12, y.months.size)
        assertEquals(12, y.topMonth)
        assertEquals(2, y.newArtists.count)

        val m = MusikaJson.decodeFromString<MissingFromLibrary>(read("stats-missing.json"))
        assertEquals("Creep", m.tracks.single().title)
        assertEquals("Radiohead", m.artists.single().name)
    }

    @Test fun playsAndLastfm() {
        val plays = MusikaJson.decodeFromString<List<Play>>(read("plays.json"))
        assertTrue(plays.first { it.title == "Creep" }.imported)
        assertEquals("Hello", plays.first { !it.imported }.track?.title)

        val a = MusikaJson.decodeFromString<LastfmAccount>(read("lastfm.json"))
        assertTrue(a.available)
        assertEquals("completed", a.job?.status)
        assertFalse(a.job?.active ?: true)
        assertEquals("api", a.job?.source)

        val file = MusikaJson.decodeFromString<LastfmAccount>(read("lastfm-file.json"))
        assertFalse(file.available)
        assertEquals(null, file.username)
        assertEquals("file", file.job?.source)
        assertTrue(file.job?.active ?: false)
    }
}
