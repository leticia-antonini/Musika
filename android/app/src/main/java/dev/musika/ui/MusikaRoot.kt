package dev.musika.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.musika.container
import dev.musika.data.session.SessionState
import dev.musika.ui.login.LoginScreen
import dev.musika.ui.login.LoginViewModel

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
                else -> MainScreen()
            }
        }
    }
}
