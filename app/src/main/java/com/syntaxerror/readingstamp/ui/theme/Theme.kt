package com.syntaxerror.readingstamp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * v1.1은 목업과 같은 밝은 화면 하나로 고정한다.
 * (시스템 다크 모드여도 흰 배경·파랑 톤을 유지한다.)
 */
private val LightColors = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = BlueSoft,
    onPrimaryContainer = BlueDeep,
    secondary = Success,
    onSecondary = Color.White,
    secondaryContainer = SuccessSoft,
    onSecondaryContainer = Success,
    tertiary = Amber,
    onTertiary = Color.White,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = Color(0xFF7A4A00),
    background = Canvas,
    onBackground = TextMain,
    surface = CardWhite,
    onSurface = TextMain,
    surfaceVariant = BlueSoft,
    onSurfaceVariant = TextSub,
    outline = CardBorder,
    outlineVariant = CardBorder,
    error = ErrorRed
)

@Composable
fun ReadingStampTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = ReadingStampTypography,
        content = content
    )
}
