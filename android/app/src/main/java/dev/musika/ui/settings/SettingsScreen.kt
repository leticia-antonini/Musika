package dev.musika.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Dns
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
        item {
            ListItem(
                headlineContent = { Text("Sair") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                modifier = Modifier.clickable { scope.launch { app.logout() } },
            )
        }
    }
}
