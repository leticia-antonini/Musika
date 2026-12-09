package dev.musika.app.ui.login

import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.musika.app.data.MusikaRepository
import dev.musika.app.data.SessionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException

@Composable
fun LoginScreen(repository: MusikaRepository, sessions: SessionStore) {
    var server by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    val password = rememberTextFieldState()
    var loading by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (server.isEmpty()) sessions.lastServerUrl.first()?.let { server = it.trimEnd('/') }
    }

    fun submit() {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            try {
                repository.login(server, username, password.text.toString())
            } catch (e: HttpException) {
                error = if (e.code() == 401) "Usuário ou senha incorretos." else "O servidor respondeu ${e.code()}."
            } catch (e: IOException) {
                error = "Não foi possível conectar ao servidor. Confira o endereço."
            } catch (e: Exception) {
                error = e.message ?: "Erro ao entrar."
            } finally {
                loading = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
            Icon(
                Icons.Default.GraphicEq,
                null,
                Modifier.padding(18.dp).size(48.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("Musika", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Text(
            "Conecte-se ao seu servidor",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val fieldModifier = Modifier.fillMaxWidth()
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Endereço do servidor") },
                    placeholder = { Text("192.168.0.10:4533") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = fieldModifier,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Usuário") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = fieldModifier,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedSecureTextField(
                    state = password,
                    label = { Text("Senha") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    onKeyboardAction = { submit() },
                    modifier = fieldModifier,
                )
                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { submit() },
                    enabled = server.isNotBlank() && username.isNotBlank() && password.text.isNotEmpty() && !loading,
                    shapes = ButtonDefaults.shapes(),
                    modifier = fieldModifier.heightIn(min = ButtonDefaults.MediumContainerHeight),
                ) {
                    if (loading) {
                        CircularWavyProgressIndicator(Modifier.size(24.dp))
                    } else {
                        Text("Entrar", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight))
                    }
                }
            }
        }
    }
}
