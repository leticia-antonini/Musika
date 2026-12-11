package dev.musika.ui.admin

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.CreateUserRequest
import dev.musika.data.api.UpdateUserRequest
import dev.musika.data.api.User
import dev.musika.data.api.attempt
import dev.musika.data.api.userMessage
import dev.musika.ui.common.Load
import dev.musika.ui.common.LoadViewModel
import dev.musika.ui.components.ErrorState
import dev.musika.ui.components.ListPage
import dev.musika.ui.components.LoadingState
import dev.musika.ui.settings.PasswordField
import kotlinx.coroutines.launch

class UsersViewModel(private val app: AppContainer) : LoadViewModel<List<User>>() {
    val myId = app.session.user?.id

    init {
        start()
    }

    override suspend fun load() = app.api.users()

    /** Roda [block] no servidor; recarrega a lista no sucesso e devolve o erro (ou null). */
    fun run(onDone: (String?) -> Unit, block: suspend () -> Unit) {
        viewModelScope.launch {
            val result = attempt { block() }
            if (result.isSuccess) refresh()
            onDone(result.exceptionOrNull()?.userMessage())
        }
    }

    fun create(username: String, password: String, admin: Boolean, onDone: (String?) -> Unit) =
        run(onDone) { app.api.createUser(CreateUserRequest(username, password, if (admin) "admin" else "user")) }

    fun setRole(user: User, admin: Boolean, onDone: (String?) -> Unit) =
        run(onDone) { app.api.updateUser(user.id, UpdateUserRequest(role = if (admin) "admin" else "user")) }

    fun setPassword(user: User, password: String, onDone: (String?) -> Unit) =
        run(onDone) { app.api.updateUser(user.id, UpdateUserRequest(password = password)) }

    fun delete(user: User, onDone: (String?) -> Unit) = run(onDone) { app.api.deleteUser(user.id) }
}

private sealed interface UserDialog {
    data object Create : UserDialog
    data class Password(val user: User) : UserDialog
    data class Delete(val user: User) : UserDialog
}

@Composable
fun UsersScreen(vm: UsersViewModel) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<UserDialog?>(null) }
    val toast = { msg: String -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
    ListPage(
        "Contas",
        refreshing = vm.refreshing,
        onRefresh = vm::refresh,
        actions = { IconButton(onClick = { dialog = UserDialog.Create }) { Icon(Icons.Rounded.PersonAdd, "Nova conta") } },
    ) {
        when (val state = vm.state) {
            Load.Loading -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { LoadingState() } }
            is Load.Error -> item { Box(Modifier.fillParentMaxHeight(0.6f)) { ErrorState(state.message, vm::retry) } }
            is Load.Ready -> items(state.value, key = { it.id }) { user ->
                var menu by remember { mutableStateOf(false) }
                val me = user.id == vm.myId
                ListItem(
                    headlineContent = { Text(if (me) "${user.username} (você)" else user.username) },
                    supportingContent = { Text(if (user.isAdmin) "Administrador" else "Usuário") },
                    leadingContent = { Icon(if (user.isAdmin) Icons.Rounded.AdminPanelSettings else Icons.Rounded.Person, null) },
                    trailingContent = if (me) null else {
                        {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Opções de ${user.username}") }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                if (!me) {
                                    DropdownMenuItem(
                                        text = { Text(if (user.isAdmin) "Tornar usuário" else "Tornar administrador") },
                                        leadingIcon = { Icon(Icons.Rounded.AdminPanelSettings, null) },
                                        onClick = {
                                            menu = false
                                            vm.setRole(user, !user.isAdmin) { it?.let(toast) }
                                        },
                                    )
                                }
                                if (!me) {
                                    // A própria senha muda em Configurações (pede a atual e mantém este aparelho).
                                    DropdownMenuItem(
                                        text = { Text("Definir senha") },
                                        leadingIcon = { Icon(Icons.Rounded.Key, null) },
                                        onClick = { menu = false; dialog = UserDialog.Password(user) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Remover conta") },
                                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                        onClick = { menu = false; dialog = UserDialog.Delete(user) },
                                    )
                                }
                            }
                        }
                        }
                    },
                )
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        UserDialog.Create -> CreateUserDialog(onDismiss = { dialog = null }) { name, password, admin, done ->
            vm.create(name, password, admin) { error ->
                done(error)
                if (error == null) {
                    dialog = null
                    toast("Conta $name criada.")
                }
            }
        }
        is UserDialog.Password -> SetPasswordDialog(d.user, onDismiss = { dialog = null }) { password, done ->
            vm.setPassword(d.user, password) { error ->
                done(error)
                if (error == null) {
                    dialog = null
                    toast("Senha trocada; ${d.user.username} sai dos outros aparelhos.")
                }
            }
        }
        is UserDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text("Remover ${d.user.username}?") },
            text = { Text("As playlists, favoritas e o histórico dessa conta são apagados. Não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    vm.delete(d.user) { toast(it ?: "Conta removida.") }
                }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun CreateUserDialog(onDismiss: () -> Unit, create: (String, String, Boolean, (String?) -> Unit) -> Unit) {
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(Icons.Rounded.PersonAdd, null) },
        title = { Text("Nova conta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Usuário") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField("Senha (mín. 8 caracteres)", password) { password = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(admin, { admin = it })
                    Text("Administrador")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && name.isNotBlank() && password.length >= 8, onClick = {
                saving = true
                create(name.trim(), password, admin) { error = it; saving = false }
            }) { Text("Criar") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun SetPasswordDialog(user: User, onDismiss: () -> Unit, save: (String, (String?) -> Unit) -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = { Icon(Icons.Rounded.Key, null) },
        title = { Text("Senha de ${user.username}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField("Nova senha (mín. 8 caracteres)", password) { password = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && password.length >= 8, onClick = {
                saving = true
                save(password) { error = it; saving = false }
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Cancelar") } },
    )
}


