package dev.musika.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.app.data.ThemeMode
import dev.musika.app.data.UpdateState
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
        LazyColumn(
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "theme-title") { SectionTitle("Tema") }
            item(key = "theme-settings") {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Column(Modifier.selectableGroup()) {
                        THEME_OPTIONS.forEach { (mode, label) ->
                            val selected = settings.themeMode == mode
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                leadingContent = { RadioButton(selected = selected, onClick = null) },
                                modifier = Modifier.selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { scope.launch { store.setThemeMode(mode) } },
                                ),
                            ) { Text(label) }
                        }
                        if (supportsDynamicColor) {
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                supportingContent = { Text("Usa as cores dinâmicas do Android (Material You).") },
                                trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = null) },
                                modifier = Modifier.toggleable(
                                    value = settings.dynamicColor,
                                    role = Role.Switch,
                                    onValueChange = { scope.launch { store.setDynamicColor(it) } },
                                ),
                            ) { Text("Cores do papel de parede") }
                        }
                    }
                }
            }
            item(key = "update-title") { SectionTitle("Atualizações") }
            item(key = "update-settings") { UpdateCard() }
            item(key = "account-title") { SectionTitle("Conta") }
            item(key = "account-settings") {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Column {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            supportingContent = {
                                Text(
                                    container.sessions.current?.serverUrl.orEmpty(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        ) { Text(username, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        HorizontalDivider()
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null) },
                            modifier = Modifier.clickable { scope.launch { repo.logout() } },
                        ) { Text("Sair") }
                    }
                }
            }
        }
    }
}

/**
 * "Buscar atualizações": consulta a última release do GitHub e, se for mais nova, baixa o APK
 * e abre o instalador do Android (que sempre pede uma confirmação ao usuário).
 */
@Composable
private fun UpdateCard() {
    val updater = LocalContext.current.musika.updater
    val state by updater.state.collectAsStateWithLifecycle()
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading
    val (title, detail) = when (val s = state) {
        UpdateState.Idle -> "Buscar atualizações" to "Versão instalada: ${updater.currentVersion}"
        UpdateState.Checking -> "Buscando atualizações…" to "Versão instalada: ${updater.currentVersion}"
        UpdateState.UpToDate -> "O app está atualizado" to "Versão ${updater.currentVersion}. Toque para buscar de novo."
        is UpdateState.Downloading ->
            "Baixando ${s.version}…" to (s.progress?.let { "${(it * 100).toInt()}%" } ?: "Baixando o APK")
        is UpdateState.ReadyToInstall ->
            "Instalar ${s.version}" to "Toque para abrir o instalador e confirmar a atualização."
        is UpdateState.Failed -> "Não foi possível atualizar" to "${s.message} Toque para tentar de novo."
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Filled.SystemUpdate, contentDescription = null) },
            supportingContent = { Text(detail) },
            trailingContent = {
                when (val s = state) {
                    UpdateState.Checking -> CircularWavyProgressIndicator(Modifier.size(28.dp))
                    is UpdateState.Downloading -> {
                        val progress = s.progress
                        if (progress != null) {
                            CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(28.dp))
                        } else {
                            CircularWavyProgressIndicator(Modifier.size(28.dp))
                        }
                    }
                    else -> {}
                }
            },
            modifier = Modifier.clickable(enabled = !busy) {
                when (val s = state) {
                    is UpdateState.ReadyToInstall -> updater.install(s)
                    else -> updater.checkAndUpdate()
                }
            },
        ) { Text(title) }
    }
}
