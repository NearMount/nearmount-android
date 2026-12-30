package com.nearmount.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

/** Brand palette matched to the NearMount Fluent 2 icon and design tokens. */
object Brand {
    val Bg = Color(0xFF0A0E13)
    val BgDeep = Color(0xFF06090D)
    val Surface = Color(0xFF141B23)
    val Raised = Color(0xFF1B2530)
    val Line = Color(0xFF263241)
    val Text = Color(0xFFF2F6FA)
    val Muted = Color(0xFF9FB0C3)
    val Accent = Color(0xFF4DA3FF)
    val OnAccent = Color(0xFF061725)
    val Success = Color(0xFF35D08A)
    val Warning = Color(0xFFF2C14E)
    val Danger = Color(0xFFFF6B6B)
    val LineStrong = Color(0xFF2E3B4A)
    val Overlay = Color(0xFF223042)
    val Violet = Color(0xFF7C5CFF)
}

/** Material 3 dark scheme built on the NearMount Fluent blue seed. */
private val DarkBlue = darkColorScheme(
    primary = Color(0xFF4DA3FF),
    onPrimary = Color(0xFF061A2B),
    primaryContainer = Color(0xFF0F6CBD),
    onPrimaryContainer = Color(0xFFE5F2FF),
    secondary = Color(0xFF9FB0C3),
    onSecondary = Color(0xFF17232F),
    secondaryContainer = Color(0xFF263241),
    onSecondaryContainer = Color(0xFFC8D6E5),
    tertiary = Color(0xFF77B7F7),
    onTertiary = Color(0xFF062A45),
    tertiaryContainer = Color(0xFF115EA3),
    onTertiaryContainer = Color(0xFFDCEEFF),
    background = Brand.Bg,
    onBackground = Color(0xFFE6EEF6),
    surface = Color(0xFF141B23),
    onSurface = Color(0xFFE6EEF6),
    surfaceVariant = Color(0xFF263241),
    onSurfaceVariant = Color(0xFF9FB0C3),
    surfaceContainerLowest = Color(0xFF06090D),
    surfaceContainerLow = Color(0xFF101720),
    surfaceContainer = Color(0xFF141B23),
    surfaceContainerHigh = Color(0xFF1B2530),
    surfaceContainerHighest = Color(0xFF223042),
    outline = Color(0xFF3A4B5E),
    outlineVariant = Color(0xFF263241),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE6EEF6),
    inverseOnSurface = Color(0xFF111820),
    inversePrimary = Color(0xFF0F6CBD),
    scrim = Color(0xFF000000),
)

/** Material 3 light scheme built on the same Fluent blue seed. */
private val LightBlue = lightColorScheme(
    primary = Color(0xFF0F6CBD),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC7E1FF),
    onPrimaryContainer = Color(0xFF04365E),
    secondary = Color(0xFF3B5266),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E6F2),
    onSecondaryContainer = Color(0xFF1A2B38),
    tertiary = Color(0xFF115EA3),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD6ECFF),
    onTertiaryContainer = Color(0xFF0B2A46),
    background = Color(0xFFF5F8FC),
    onBackground = Color(0xFF101820),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101820),
    surfaceVariant = Color(0xFFE2EAF2),
    onSurfaceVariant = Color(0xFF3B4A59),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FBFF),
    surfaceContainer = Color(0xFFF2F6FB),
    surfaceContainerHigh = Color(0xFFECF2F9),
    surfaceContainerHighest = Color(0xFFE5EDF6),
    outline = Color(0xFF6B7C8D),
    outlineVariant = Color(0xFFC8D4E0),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF101820),
    inverseOnSurface = Color(0xFFEFF4FA),
    inversePrimary = Color(0xFF4DA3FF),
    scrim = Color(0xFF000000),
)

/** Fixed Fluent blue Material 3 pair; dynamic colour is intentionally not used. */
@Composable
fun NearMountTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(dark) {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, true)
            window.statusBarColor = if (dark) 0xFF0A0E13.toInt() else 0xFFF5F8FC.toInt()
        }
        onDispose { }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkBlue else LightBlue,
        content = content,
    )
}
