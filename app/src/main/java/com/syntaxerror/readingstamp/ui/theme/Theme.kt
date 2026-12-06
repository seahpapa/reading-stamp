package com.syntaxerror.readingstamp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = Coral,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = CoralSoft,
    onPrimaryContainer = CoralDeep,
    secondary = Teal,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    secondaryContainer = TealSoft,
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF0B5A52),
    tertiary = Amber,
    onTertiary = androidx.compose.ui.graphics.Color.White,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = androidx.compose.ui.graphics.Color(0xFF7A4A00),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = PaperWarm,
    onSurfaceVariant = InkSoft,
    outline = Line,
    outlineVariant = Line,
    error = androidx.compose.ui.graphics.Color(0xFFCC3B3B)
)

private val DarkColors = darkColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFFFF8E8E),
    onPrimary = androidx.compose.ui.graphics.Color(0xFF5A1010),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF5C2A28),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFFFD9D7),
    secondary = androidx.compose.ui.graphics.Color(0xFF7CD9CE),
    onSecondary = androidx.compose.ui.graphics.Color(0xFF00332E),
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFF12443E),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFFC7F3EE),
    tertiary = androidx.compose.ui.graphics.Color(0xFFFFC978),
    onTertiary = androidx.compose.ui.graphics.Color(0xFF4A2A00),
    tertiaryContainer = androidx.compose.ui.graphics.Color(0xFF523512),
    onTertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE0B5),
    background = NightSurface,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInk,
    surfaceVariant = NightCard,
    onSurfaceVariant = NightInkSoft,
    outline = androidx.compose.ui.graphics.Color(0xFF4A423A),
    outlineVariant = androidx.compose.ui.graphics.Color(0xFF3A332C)
)

@Composable
fun ReadingStampTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ReadingStampTypography,
        content = content
    )
}
