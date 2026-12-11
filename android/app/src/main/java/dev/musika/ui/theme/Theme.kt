package dev.musika.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.PaletteStyle
import com.materialkolor.rememberDynamicColorScheme

/** Cor da marca quando as cores do papel de parede estão desligadas. */
val BrandSeed = Color(0xFFB69DF8)

enum class ThemeMode { System, Light, Dark }

/** Modo escolhido nas configurações, para temas aninhados (o do player) seguirem o mesmo. */
val LocalThemeMode = compositionLocalOf { ThemeMode.System }

/** Cor usada quando [MusikaTheme] não recebe uma: nula segue o papel de parede, senão a cor da marca. */
val LocalFallbackSeed = compositionLocalOf<Color?> { null }

/**
 * Tema do app: Material 3 Expressive (movimento por molas, formas e tipografia expressivas).
 *
 * @param seed quando não nulo, gera a paleta a partir dessa cor (cor fixa ou cor da capa no player);
 *   quando nulo, usa as cores dinâmicas do papel de parede.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MusikaTheme(
    mode: ThemeMode = LocalThemeMode.current,
    seed: Color? = null,
    fallbackSeed: Color? = LocalFallbackSeed.current,
    // Fidelity mantém o tom da cor de origem (capa); TonalSpot é o padrão do Material You.
    style: PaletteStyle = PaletteStyle.Fidelity,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val source = seed ?: fallbackSeed
    val colorScheme: ColorScheme = if (source != null) {
        rememberDynamicColorScheme(seedColor = source, isDark = dark, style = style)
    } else {
        val context = LocalContext.current
        remember(dark, context) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) }
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = MusikaTypography,
    ) {
        CompositionLocalProvider(LocalThemeMode provides mode, LocalFallbackSeed provides fallbackSeed, content = content)
    }
}
