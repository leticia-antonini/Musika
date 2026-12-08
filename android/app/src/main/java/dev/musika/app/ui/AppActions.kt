package dev.musika.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import dev.musika.app.data.MusikaRepository
import dev.musika.app.playback.PlayerConnection

/** Dependências e ações globais disponíveis para qualquer tela via CompositionLocal. */
class AppActions(
    val repository: MusikaRepository,
    val player: PlayerConnection,
    /** Abre o seletor de playlist para adicionar as faixas. */
    val addToPlaylist: (trackIds: List<Long>) -> Unit,
    val showMessage: (String) -> Unit,
)

val LocalAppActions = staticCompositionLocalOf<AppActions> { error("AppActions não fornecido") }
