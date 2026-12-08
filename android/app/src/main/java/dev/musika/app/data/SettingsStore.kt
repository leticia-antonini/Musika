package dev.musika.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Tema escolhido nas Configurações. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(val themeMode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Preferências do app (independentes da conta), em DataStore próprio para sobreviver ao logout. */
class SettingsStore(private val context: Context, scope: CoroutineScope) {
    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
    }

    val state: StateFlow<AppSettings> = context.settingsDataStore.data
        .map { prefs ->
            AppSettings(
                themeMode = prefs[Keys.themeMode]
                    ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[Keys.dynamicColor] ?: true,
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.dynamicColor] = enabled }
    }
}
