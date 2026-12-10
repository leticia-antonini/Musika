package dev.musika

import android.content.Context
import dev.musika.data.api.ApiClient
import dev.musika.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Dependências do app, criadas uma vez em [MusikaApp]. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = SessionStore(context, scope)
    val client = ApiClient(session)
    val api get() = client.api
}
