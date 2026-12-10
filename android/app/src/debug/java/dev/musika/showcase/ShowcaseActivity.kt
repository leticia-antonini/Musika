package dev.musika.showcase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.musika.ui.theme.MusikaTheme

/**
 * Vitrine com dados falsos. Abra com:
 * adb shell am start -n dev.musika.app/dev.musika.showcase.ShowcaseActivity -e tela a-home
 */
class ShowcaseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("tela") ?: "a-home"
        setContent {
            MusikaTheme {
                when (screen) {
                    "a-home" -> HomeA()
                    "a-album" -> AlbumA()
                    "a-player" -> PlayerA()
                    "b-home" -> HomeB()
                    "b-album" -> AlbumB()
                    "b-player" -> PlayerB()
                    "c-home" -> HomeC()
                    "c-album" -> AlbumC()
                    else -> PlayerC()
                }
            }
        }
    }
}
