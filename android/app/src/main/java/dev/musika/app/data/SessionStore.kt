package dev.musika.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class Session(val serverUrl: String, val token: String, val username: String, val role: String) {
    val isAdmin get() = role == "admin"
}

sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: Session) : SessionState
}

private val Context.dataStore by preferencesDataStore(name = "session")

/** Guarda a sessão atual (servidor + token) em DataStore e a expõe como StateFlow. */
class SessionStore(private val context: Context, scope: CoroutineScope) {
    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val token = stringPreferencesKey("token")
        val username = stringPreferencesKey("username")
        val role = stringPreferencesKey("role")
        val lastServerUrl = stringPreferencesKey("last_server_url")
    }

    val state: StateFlow<SessionState> = context.dataStore.data
        .map { prefs ->
            val url = prefs[Keys.serverUrl]
            val token = prefs[Keys.token]
            if (url != null && token != null) {
                SessionState.LoggedIn(
                    Session(url, token, prefs[Keys.username].orEmpty(), prefs[Keys.role] ?: "user"),
                )
            } else {
                SessionState.LoggedOut
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, SessionState.Loading)

    val lastServerUrl = context.dataStore.data.map { it[Keys.lastServerUrl] }

    val current: Session? get() = (state.value as? SessionState.LoggedIn)?.session

    suspend fun save(session: Session) {
        context.dataStore.edit {
            it[Keys.serverUrl] = session.serverUrl
            it[Keys.token] = session.token
            it[Keys.username] = session.username
            it[Keys.role] = session.role
            it[Keys.lastServerUrl] = session.serverUrl
        }
    }

    suspend fun updateToken(token: String) {
        context.dataStore.edit { it[Keys.token] = token }
    }

    suspend fun clear() {
        context.dataStore.edit {
            it.remove(Keys.token)
            it.remove(Keys.serverUrl)
            it.remove(Keys.username)
            it.remove(Keys.role)
        }
    }
}

/** Normaliza o endereço digitado: adiciona http:// se faltar e garante a barra final. */
fun normalizeServerUrl(input: String): String {
    var url = input.trim().trimEnd('/')
    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
    return "$url/"
}
