package dev.musika.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import dev.musika.data.api.Track

/** O que uma lista de faixas pode pedir ao app (player, favoritos, playlists). */
interface TrackActions {
    fun play(tracks: List<Track>, start: Int = 0)
    fun shuffle(tracks: List<Track>)
    fun playNext(track: Track)
    fun enqueue(tracks: List<Track>)
    fun toggleFavorite(track: Track)
    fun addToPlaylist(tracks: List<Track>)
    fun download(tracks: List<Track>)
}

val LocalTrackActions = staticCompositionLocalOf<TrackActions> { error("TrackActions fora do MainScreen") }
