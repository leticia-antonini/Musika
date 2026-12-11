package dev.musika.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lyrics
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.musika.data.api.LyricsJob
import dev.musika.data.api.userMessage
import dev.musika.ui.common.lyricsProgress
import dev.musika.ui.common.lyricsSummary
import dev.musika.ui.common.searchLyrics
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import dev.musika.AppContainer
import dev.musika.BuildConfig
import dev.musika.ui.components.ListPage
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(app: AppContainer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var lyricsJob by remember { mutableStateOf<LyricsJob?>(null) }
    var searching by remember { mutableStateOf(false) }
    ListPage("Configurações", subtitle = "Musika ${BuildConfig.VERSION_NAME}") {
        item {
            ListItem(
                headlineContent = { Text(app.session.user?.username.orEmpty()) },
                supportingContent = { Text(if (app.session.user?.isAdmin == true) "Administrador" else "Usuário") },
                leadingContent = { Icon(Icons.Rounded.Person, null) },
            )
        }
        item {
            ListItem(
                headlineContent = { Text("Servidor") },
                supportingContent = { Text(app.session.server?.toString()?.trimEnd('/').orEmpty()) },
                leadingContent = { Icon(Icons.Rounded.Dns, null) },
            )
        }
        if (app.session.user?.isAdmin == true) {
            item {
                ListItem(
                    headlineContent = { Text("Buscar letras") },
                    supportingContent = {
                        Text(lyricsJob?.takeIf { searching }?.let(::lyricsProgress) ?: "Procura no LRCLIB as letras das músicas que ainda não têm")
                    },
                    leadingContent = { Icon(Icons.Rounded.Lyrics, null) },
                    modifier = Modifier.clickable(enabled = !searching) {
                        searching = true
                        scope.launch {
                            val result = searchLyrics(app.api, "") { lyricsJob = it }
                            searching = false
                            Toast.makeText(context, result.fold(::lyricsSummary) { it.userMessage() }, Toast.LENGTH_LONG).show()
                        }
                    },
                )
            }
        }
        item {
            ListItem(
                headlineContent = { Text("Sair") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                modifier = Modifier.clickable { scope.launch { app.logout() } },
            )
        }
    }
}
