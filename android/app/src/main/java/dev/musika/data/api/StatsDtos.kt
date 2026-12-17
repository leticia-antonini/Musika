package dev.musika.data.api

import kotlinx.serialization.Serializable

// Espelham server/src/listening/ (history.ts, stats.ts, lastfm.ts). Mudou um lado, mude o outro junto.

/** Uma escuta do histórico; [track] é a faixa da biblioteca, quando a escuta está ligada a uma. */
@Serializable
data class Play(
    val id: Long,
    val playedAt: Long,
    val title: String,
    val artist: String,
    val album: String,
    /** "musika" ou "lastfm". */
    val source: String,
    val track: Track? = null,
) {
    val imported: Boolean get() = source == "lastfm"
}

@Serializable
data class RemovedCount(val removed: Int)

@Serializable
data class ListenTotals(
    val plays: Int,
    val seconds: Long,
    /** Parte do tempo foi estimada (escutas importadas sem duração). */
    val estimated: Boolean = false,
    val tracks: Int,
    val artists: Int,
    val albums: Int,
    val days: Int,
)

@Serializable
data class TopArtist(
    val key: String,
    val name: String,
    val plays: Int,
    val seconds: Long,
    val artistId: Long? = null,
    val coverId: String? = null,
)

@Serializable
data class TopAlbum(
    val key: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val seconds: Long,
    val albumId: Long? = null,
    val coverId: String? = null,
)

@Serializable
data class TopTrack(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val plays: Int,
    val seconds: Long,
    val track: Track? = null,
)

/** [key] é "2026-12-17", "2026-12" ou "2026", conforme [Timeline.unit]. */
@Serializable
data class TimelineBucket(val key: String, val plays: Int, val seconds: Long)

@Serializable
data class Timeline(
    /** "day", "month" ou "year". */
    val unit: String,
    val buckets: List<TimelineBucket>,
)

@Serializable
data class StatsOverview(
    val from: Long,
    val to: Long,
    val totals: ListenTotals,
    /** O mesmo período logo antes; null em "sempre". */
    val previous: ListenTotals? = null,
    val topArtists: List<TopArtist>,
    val topAlbums: List<TopAlbum>,
    val topTracks: List<TopTrack>,
    val timeline: Timeline,
    /** Escutas por hora do dia (0–23). */
    val hours: List<Int>,
    /** Escutas por dia da semana, segunda primeiro. */
    val weekdays: List<Int>,
    val newArtists: Int,
)

@Serializable
data class MissingTrack(val title: String, val artist: String, val plays: Int)

@Serializable
data class MissingArtist(val name: String, val plays: Int)

@Serializable
data class MissingFromLibrary(val tracks: List<MissingTrack>, val artists: List<MissingArtist>)

@Serializable
data class NewArtists(val count: Int, val top: List<TopArtist>)

@Serializable
data class Streak(val days: Int, val start: String, val end: String)

@Serializable
data class TopDay(val date: String, val plays: Int)

@Serializable
data class YearRecap(
    val year: Int,
    val totals: ListenTotals,
    val topArtists: List<TopArtist>,
    val topAlbums: List<TopAlbum>,
    val topTracks: List<TopTrack>,
    val newArtists: NewArtists,
    /** Escutas por mês, janeiro primeiro. */
    val months: List<Int>,
    /** 1–12, ou null sem escutas. */
    val topMonth: Int? = null,
    val longestStreak: Streak? = null,
    val topDay: TopDay? = null,
)

@Serializable
data class LastfmJob(
    /** "queued", "running", "completed" ou "failed". */
    val status: String,
    /** "api" (pela API do Last.fm) ou "file" (arquivo exportado). */
    val source: String = "api",
    val username: String,
    val createdAt: Long,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val total: Int,
    val done: Int,
    val imported: Int,
    val skipped: Int,
    val matched: Int,
    val error: String? = null,
) {
    val active: Boolean get() = status == "queued" || status == "running"
}

@Serializable
data class LastfmAccount(
    /** O servidor tem a API key do Last.fm. */
    val available: Boolean,
    val username: String? = null,
    val importedAt: Long? = null,
    val job: LastfmJob? = null,
)

@Serializable
data class LastfmUsername(val username: String)
