package dev.musika.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.musika.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking

data class AppSettings(
    val theme: ThemeMode = ThemeMode.System,
    /** Cores do papel de parede; desligado usa a cor da marca. */
    val dynamicColor: Boolean = true,
    /** Limite do cache de streaming (o que já tocou), em MB. Vale ao abrir o app de novo. */
    val streamCacheMb: Int = 1024,
    /** Downloads para ouvir offline só em rede não medida (Wi-Fi). */
    val downloadsWifiOnly: Boolean = false,
    /** Toda música que começa a tocar vai também para as baixadas (ouvir offline). */
    val saveStreamed: Boolean = false,
    /** Procurar versão nova do app no GitHub ao abrir. */
    val checkUpdates: Boolean = true,
    /** Quando a fila acaba, continuar com músicas parecidas da biblioteca. */
    val continueSimilar: Boolean = true,
)

/** Opções do limite do cache de streaming, em MB. */
val STREAM_CACHE_OPTIONS = listOf(256, 512, 1024, 2048, 4096, 8192)

private val Context.settingsData by preferencesDataStore("settings")

/** Preferências do aparelho (não da conta): tema, cache, downloads e atualizações. */
class SettingsStore(private val context: Context, scope: CoroutineScope) {
    /** Lido uma vez de forma síncrona: o tamanho do cache e o tema precisam do valor ao abrir. */
    val initial: AppSettings = runBlocking { read(context.settingsData.data.first()) }

    val settings: StateFlow<AppSettings> = context.settingsData.data
        .map(::read)
        .stateIn(scope, SharingStarted.Eagerly, initial)

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.settingsData.edit { prefs ->
            val next = transform(read(prefs))
            prefs[THEME] = next.theme.name
            prefs[DYNAMIC] = next.dynamicColor
            prefs[CACHE] = next.streamCacheMb
            prefs[WIFI] = next.downloadsWifiOnly
            prefs[SAVE_STREAMED] = next.saveStreamed
            prefs[UPDATES] = next.checkUpdates
            prefs[CONTINUE_SIMILAR] = next.continueSimilar
        }
    }

    private fun read(prefs: Preferences) = AppSettings(
        theme = prefs[THEME]?.let { name -> ThemeMode.entries.find { it.name == name } } ?: ThemeMode.System,
        dynamicColor = prefs[DYNAMIC] ?: true,
        streamCacheMb = prefs[CACHE] ?: 1024,
        downloadsWifiOnly = prefs[WIFI] ?: false,
        saveStreamed = prefs[SAVE_STREAMED] ?: false,
        checkUpdates = prefs[UPDATES] ?: true,
        continueSimilar = prefs[CONTINUE_SIMILAR] ?: true,
    )

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val CACHE = intPreferencesKey("stream_cache_mb")
        val WIFI = booleanPreferencesKey("downloads_wifi_only")
        val SAVE_STREAMED = booleanPreferencesKey("save_streamed")
        val UPDATES = booleanPreferencesKey("check_updates")
        val CONTINUE_SIMILAR = booleanPreferencesKey("continue_similar")
    }
}
