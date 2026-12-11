package dev.musika.data.session

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.musika.data.api.Credentials
import dev.musika.data.api.MusikaJson
import dev.musika.data.api.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class Session(val server: HttpUrl, val token: String, val user: User)

sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: Session) : SessionState
}

private val Context.sessionData by preferencesDataStore("session")

/**
 * Sessão atual: servidor, usuário e token (cifrado no disco por [TokenCipher]). O endereço do
 * último servidor fica salvo depois de sair, para preencher o login.
 */
class SessionStore(private val context: Context, private val scope: CoroutineScope) : Credentials {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val current get() = (_state.value as? SessionState.LoggedIn)?.session

    override val server: HttpUrl? get() = current?.server
    override val token: String? get() = current?.token
    val user: User? get() = current?.user

    init {
        scope.launch {
            val prefs = context.sessionData.data.first()
            val server = prefs[SERVER]?.toHttpUrlOrNull()
            val token = prefs[TOKEN]?.let(TokenCipher::decrypt)
            val user = prefs[USER]?.let { runCatching { MusikaJson.decodeFromString<User>(it) }.getOrNull() }
            _state.value = if (server != null && token != null && user != null) {
                SessionState.LoggedIn(Session(server, token, user))
            } else {
                SessionState.LoggedOut
            }
        }
    }

    suspend fun lastServer(): String? = context.sessionData.data.first()[SERVER]

    suspend fun save(session: Session) {
        context.sessionData.edit {
            it[SERVER] = session.server.toString().trimEnd('/')
            it[TOKEN] = TokenCipher.encrypt(session.token)
            it[USER] = MusikaJson.encodeToString(User.serializer(), session.user)
        }
        _state.value = SessionState.LoggedIn(session)
    }

    suspend fun updateUser(user: User) {
        val session = current ?: return
        save(session.copy(user = user))
    }

    /** Trocar a senha derruba as sessões; o servidor devolve um token novo para este aparelho. */
    suspend fun updateToken(token: String) {
        val session = current ?: return
        save(session.copy(token = token))
    }

    /** Sai da conta, mantendo o endereço do servidor para o próximo login. */
    suspend fun clear() {
        _state.value = SessionState.LoggedOut
        context.sessionData.edit {
            it.remove(TOKEN)
            it.remove(USER)
        }
    }

    override fun onUnauthorized() {
        if (current != null) scope.launch { clear() }
    }

    private companion object {
        val SERVER = stringPreferencesKey("server")
        val TOKEN = stringPreferencesKey("token")
        val USER = stringPreferencesKey("user")
    }
}
