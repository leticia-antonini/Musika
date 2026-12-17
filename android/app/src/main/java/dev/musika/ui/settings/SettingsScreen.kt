package dev.musika.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.musika.AppContainer
import dev.musika.BuildConfig
import dev.musika.data.api.ChangePasswordRequest
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.data.settings.STREAM_CACHE_OPTIONS
import dev.musika.ui.components.ListPage
import dev.musika.ui.nav.LastfmRoute
import dev.musika.ui.nav.LibraryToolsRoute
import dev.musika.ui.nav.LocalNavigator
import dev.musika.ui.nav.UsersRoute
import dev.musika.ui.theme.ThemeMode
import dev.musika.update.AppRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tamanho legível ("512 MB", "1,5 GB"). */
fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble()).replace(".0 ", " ")
    bytes >= 1L shl 20 -> "${bytes shr 20} MB"
    else -> "${bytes shr 10} KB"
}

@Composable
fun SettingsScreen(app: AppContainer) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val nav = LocalNavigator.current
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val isAdmin = app.session.user?.isAdmin == true
    var cacheDialog by remember { mutableStateOf(false) }
    var passwordDialog by remember { mutableStateOf(false) }
    var cacheUsed by remember { mutableLongStateOf(0L) }
    var refreshCache by remember { mutableStateOf(0) }
    LaunchedEffect(refreshCache) { cacheUsed = withContext(Dispatchers.IO) { app.media.streamBytes() } }

    var checking by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<AppRelease?>(null) }

    fun update(transform: (dev.musika.data.settings.AppSettings) -> dev.musika.data.settings.AppSettings) {
        scope.launch { app.settings.update(transform) }
    }

    ListPage("Configurações", subtitle = "Musika ${BuildConfig.VERSION_NAME}") {
        item { Section("Conta") }
        item {
            ListItem(
                headlineContent = { Text(app.session.user?.username.orEmpty()) },
                supportingContent = { Text(if (isAdmin) "Administrador" else "Usuário") },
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
                headlineContent = { Text("Trocar senha") },
                supportingContent = { Text("Os outros aparelhos saem da conta") },
                leadingContent = { Icon(Icons.Rounded.Key, null) },
                modifier = Modifier.clickable { passwordDialog = true },
            )
        }
        item {
            ListItem(
                headlineContent = { Text("Importar do Last.fm") },
                supportingContent = { Text("Traz o seu histórico para as estatísticas") },
                leadingContent = { Icon(Icons.Rounded.CloudSync, null) },
                modifier = Modifier.clickable { nav.open(LastfmRoute) },
            )
        }

        item { Section("Aparência") }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Tema", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 40.dp, bottom = 8.dp))
                val labels = mapOf(ThemeMode.System to "Sistema", ThemeMode.Light to "Claro", ThemeMode.Dark to "Escuro")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 40.dp)) {
                    ThemeMode.entries.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = settings.theme == mode,
                            onClick = { update { it.copy(theme = mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        ) { Text(labels.getValue(mode)) }
                    }
                }
            }
        }
        item {
            SwitchItem(
                "Cores do papel de parede",
                if (settings.dynamicColor) "As cores seguem o papel de parede" else "Usa o roxo do Musika",
                Icons.Rounded.Palette,
                settings.dynamicColor,
            ) { on -> update { it.copy(dynamicColor = on) } }
        }

        item { Section("Reprodução") }
        item {
            SwitchItem(
                "Continuar tocando",
                "Quando a fila acaba, entram músicas parecidas da biblioteca",
                Icons.Rounded.AllInclusive,
                settings.continueSimilar,
            ) { on -> update { it.copy(continueSimilar = on) } }
        }

        item { Section("Armazenamento") }
        item {
            ListItem(
                headlineContent = { Text("Cache de streaming") },
                supportingContent = {
                    Text("${formatBytes(cacheUsed)} de ${formatBytes(settings.streamCacheMb.toLong() shl 20)} · o que já tocou fica guardado")
                },
                leadingContent = { Icon(Icons.Rounded.DataUsage, null) },
                modifier = Modifier.clickable { cacheDialog = true },
            )
        }
        item {
            ListItem(
                headlineContent = { Text("Limpar cache de streaming") },
                supportingContent = { Text("Não apaga as músicas baixadas") },
                leadingContent = { Icon(Icons.Rounded.DeleteSweep, null) },
                modifier = Modifier.clickable {
                    scope.launch {
                        withContext(Dispatchers.IO) { app.media.clearStream() }
                        refreshCache++
                        Toast.makeText(context, "Cache limpo.", Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        item {
            SwitchItem(
                "Baixar só no Wi-Fi",
                "Downloads para ouvir offline esperam uma rede sem limite de dados",
                Icons.Rounded.Wifi,
                settings.downloadsWifiOnly,
            ) { on -> update { it.copy(downloadsWifiOnly = on) } }
        }
        item {
            SwitchItem(
                "Guardar o que tocar",
                "Cada música tocada fica salva nas baixadas para ouvir offline",
                Icons.Rounded.DownloadForOffline,
                settings.saveStreamed,
            ) { on -> update { it.copy(saveStreamed = on) } }
        }

        if (isAdmin) {
            item { Section("Servidor (admin)") }
            item {
                ListItem(
                    headlineContent = { Text("Ferramentas da biblioteca") },
                    supportingContent = { Text("Varrer, letras, tradução, organizar pastas, capas, baixar de novo em 320") },
                    leadingContent = { Icon(Icons.Rounded.Build, null) },
                    modifier = Modifier.clickable { nav.open(LibraryToolsRoute) },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Contas") },
                    supportingContent = { Text("Criar, remover, trocar senha e papel") },
                    leadingContent = { Icon(Icons.Rounded.Group, null) },
                    modifier = Modifier.clickable { nav.open(UsersRoute) },
                )
            }
        }

        item { Section("Atualizações") }
        item {
            SwitchItem(
                "Procurar ao abrir",
                "Avisa quando sair uma versão nova no GitHub",
                Icons.Rounded.Update,
                settings.checkUpdates,
            ) { on -> update { it.copy(checkUpdates = on) } }
        }
        item {
            ListItem(
                headlineContent = { Text("Procurar atualização") },
                supportingContent = { Text(if (checking) "Procurando…" else "Versão instalada: ${BuildConfig.VERSION_NAME}") },
                leadingContent = { Icon(Icons.Rounded.SystemUpdate, null) },
                modifier = Modifier.clickable(enabled = !checking) {
                    checking = true
                    scope.launch {
                        attempt { app.updater.check() }
                            .onSuccess {
                                if (it == null) Toast.makeText(context, "O app está atualizado.", Toast.LENGTH_SHORT).show()
                                release = it
                            }
                            .onFailure { Toast.makeText(context, "Não deu para procurar: ${it.userMessage()}", Toast.LENGTH_LONG).show() }
                        checking = false
                    }
                },
            )
        }

        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        item {
            ListItem(
                headlineContent = { Text("Sair") },
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                modifier = Modifier.clickable { scope.launch { app.logout() } },
            )
        }
    }

    if (cacheDialog) {
        AlertDialog(
            onDismissRequest = { cacheDialog = false },
            title = { Text("Limite do cache") },
            text = {
                Column {
                    STREAM_CACHE_OPTIONS.forEach { mb ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = settings.streamCacheMb == mb,
                                role = Role.RadioButton,
                                onClick = {
                                    update { it.copy(streamCacheMb = mb) }
                                    cacheDialog = false
                                    if (mb != app.settings.initial.streamCacheMb) {
                                        Toast.makeText(context, "Vale na próxima vez que o app abrir.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = settings.streamCacheMb == mb, onClick = null)
                            Spacer(Modifier.padding(start = 12.dp))
                            Text(formatBytes(mb.toLong() shl 20))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { cacheDialog = false }) { Text("Fechar") } },
        )
    }
    if (passwordDialog) ChangePasswordDialog(app, onDismiss = { passwordDialog = false })
    release?.let { UpdateDialog(app, it, onDismiss = { release = null }) }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.selectable(selected = checked, role = Role.Switch) { onChange(!checked) },
    )
}

@Composable
private fun ChangePasswordDialog(app: AppContainer, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(Icons.Rounded.Key, null) },
        title = { Text("Trocar senha") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField("Senha atual", current) { current = it }
                PasswordField("Nova senha", new) { new = it }
                PasswordField("Repita a nova senha", confirm) { confirm = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && current.isNotEmpty() && new.isNotEmpty(),
                onClick = {
                    when {
                        new != confirm -> error = "As senhas novas não batem."
                        new.length < 8 -> error = "A senha precisa de pelo menos 8 caracteres."
                        else -> {
                            saving = true
                            scope.launch {
                                attempt { app.api.changePassword(ChangePasswordRequest(current, new)) }
                                    .onSuccess {
                                        app.session.updateToken(it.token)
                                        Toast.makeText(context, "Senha trocada.", Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    }
                                    .onFailure { error = it.userMessage() }
                                saving = false
                            }
                        }
                    }
                },
            ) { Text("Trocar") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Mostra as novidades da versão e baixa/instala o APK. */
@Composable
fun UpdateDialog(app: AppContainer, release: AppRelease, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var progress by remember { mutableStateOf<Float?>(null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    AlertDialog(
        onDismissRequest = { job?.cancel(); onDismiss() },
        icon = { Icon(Icons.Rounded.SystemUpdate, null) },
        title = { Text("Musika ${release.version}") },
        text = {
            Column {
                Text(
                    release.notes.ifBlank { "Uma versão nova está disponível." },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()),
                )
                progress?.let {
                    Spacer(Modifier.height(16.dp))
                    LinearWavyProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = job == null,
                onClick = {
                    if (!app.updater.canInstall()) {
                        Toast.makeText(context, "Permita que o Musika instale apps e toque de novo.", Toast.LENGTH_LONG).show()
                        context.startActivity(app.updater.permissionIntent())
                        return@TextButton
                    }
                    job = scope.launch {
                        progress = 0f
                        attempt { app.updater.download(release) { p -> progress = p } }
                            .onSuccess { install(context, app, it); onDismiss() }
                            .onFailure { Toast.makeText(context, it.userMessage(), Toast.LENGTH_LONG).show() }
                        progress = null
                        job = null
                    }
                },
            ) { Text(if (progress != null) "Baixando…" else "Atualizar (${formatBytes(release.size)})") }
        },
        dismissButton = { TextButton(onClick = { job?.cancel(); onDismiss() }) { Text("Agora não") } },
    )
}

private fun install(context: Context, app: AppContainer, apk: java.io.File) {
    context.startActivity(app.updater.installIntent(apk))
}
