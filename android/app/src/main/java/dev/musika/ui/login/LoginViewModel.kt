package dev.musika.ui.login

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.musika.AppContainer
import dev.musika.data.api.LoginRequest
import dev.musika.data.api.ServerUrl
import dev.musika.data.api.attempt
import dev.musika.data.api.httpStatus
import dev.musika.data.api.userMessage
import dev.musika.data.session.Session
import kotlinx.coroutines.launch

class LoginViewModel(private val app: AppContainer) : ViewModel() {
    var server by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch { app.session.lastServer()?.let { if (server.isEmpty()) server = it } }
    }

    val canSubmit get() = !loading && server.isNotBlank() && username.isNotBlank() && password.isNotEmpty()

    fun clearError() {
        error = null
    }

    fun submit() {
        if (!canSubmit) return
        val url = ServerUrl.normalize(server)
        if (url == null) {
            error = "Endereço inválido. Exemplo: 192.168.0.10:4533"
            return
        }
        loading = true
        error = null
        viewModelScope.launch {
            val api = app.client.forServer(url)
            val result = attempt {
                val info = api.server()
                check(info.name == "Musika") { "Esse endereço não é de um servidor Musika." }
                check(info.apiVersion == 1) { "Versão do servidor incompatível com o app (API ${info.apiVersion})." }
                api.login(LoginRequest(username.trim(), password, deviceName()))
            }
            result
                .onSuccess {
                    app.session.save(Session(url, it.token, it.user))
                    password = ""
                }
                .onFailure {
                    error = when {
                        it is IllegalStateException -> it.message
                        it.httpStatus == 404 -> "Esse endereço não é de um servidor Musika."
                        else -> it.userMessage()
                    }
                }
            loading = false
        }
    }

    private fun deviceName(): String {
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL
        return (if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model").take(100)
    }
}
