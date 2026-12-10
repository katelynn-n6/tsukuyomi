package com.example.tsukuyomi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// Always dark: this app lives on a dual-screen handheld used for
// video, so a moonlit dark scheme is the only mode.
private val MoonlitScheme = darkColorScheme(
    primary = MoonSilver,
    onPrimary = NightSky,
    secondary = MoonGold,
    background = OLEDBlack,
    onBackground = MoonText,
    surface = NightSurface,
    onSurface = MoonText,
    surfaceVariant = NightSurface,
    onSurfaceVariant = MutedMoonText,
    primaryContainer = ChipNight,
    onPrimaryContainer = ChipMoon
)

@Composable
fun TsukuyomiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MoonlitScheme,
        typography = Typography,
        content = content
    )
}
