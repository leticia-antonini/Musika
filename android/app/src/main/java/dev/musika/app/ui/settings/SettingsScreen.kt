package dev.musika.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.app.data.ThemeMode
import dev.musika.app.musika
import dev.musika.app.ui.LocalAppActions
import dev.musika.app.ui.components.SectionTitle
import dev.musika.app.ui.detail.BackTopBar
import dev.musika.app.ui.theme.supportsDynamicColor
import kotlinx.coroutines.launch

private val THEME_OPTIONS = listOf(
    ThemeMode.SYSTEM to "Seguir o sistema",
    ThemeMode.LIGHT to "Claro",
    ThemeMode.DARK to "Escuro",
)

@Composable
fun SettingsScreen(username: String, onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContext.current.musika
    val store = container.settings
    val settings by store.state.collectAsStateWithLifecycle()
    val repo = LocalAppActions.current.repository
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        BackTopBar("Configurações", onBack)
        LazyColumn(contentPadding = contentPadding) {
            item { SectionTitle("Tema") }
            item {
                Column(Modifier.selectableGroup()) {
                    THEME_OPTIONS.forEach { (mode, label) ->
                        val selected = settings.themeMode == mode
                        ListItem(
                            headlineContent = { Text(label) },
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            modifier = Modifier.selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { scope.launch { store.setThemeMode(mode) } },
                            ),
                        )
                    }
                }
            }
            if (supportsDynamicColor) {
                item {
                    ListItem(
                        headlineContent = { Text("Cores do papel de parede") },
                        supportingContent = { Text("Usa as cores dinâmicas do Android (Material You).") },
                        trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = null) },
                        modifier = Modifier.toggleable(
                            value = settings.dynamicColor,
                            role = Role.Switch,
                            onValueChange = { scope.launch { store.setDynamicColor(it) } },
                        ),
                    )
                }
            }
            item { HorizontalDivider() }
            item { SectionTitle("Conta") }
            item {
                ListItem(
                    headlineContent = { Text(username, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            container.sessions.current?.serverUrl.orEmpty(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Sair") },
                    leadingContent = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                    modifier = Modifier.clickable { scope.launch { repo.logout() } },
                )
            }
        }
    }
}
