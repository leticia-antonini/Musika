package dev.musika.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.musika.container
import dev.musika.data.api.attempt
import dev.musika.data.session.SessionState
import dev.musika.ui.login.LoginScreen
import dev.musika.ui.login.LoginViewModel
import kotlinx.coroutines.launch

@Composable
fun MusikaRoot() {
    val app = LocalContext.current.container
    val state by app.session.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = state::class,
            label = "sessão",
        ) { kind ->
            when (kind) {
                SessionState.Loading::class -> Box(Modifier.fillMaxSize())
                SessionState.LoggedOut::class -> LoginScreen(viewModel { LoginViewModel(app) })
                else -> {
                    val scope = rememberCoroutineScope()
                    val user = (state as? SessionState.LoggedIn)?.session?.user
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Olá, ${user?.username}", style = MaterialTheme.typography.headlineMedium)
                        Button(onClick = {
                            scope.launch {
                                attempt { app.api.logout() }
                                app.session.clear()
                            }
                        }) { Text("Sair") }
                    }
                }
            }
        }
    }
}
