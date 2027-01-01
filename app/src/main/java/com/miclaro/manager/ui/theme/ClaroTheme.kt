package com.miclaro.manager.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ClaroRed = Color(0xFFDA291C)
val ClaroGoodDark = Color(0xFF4ADE80)
val ClaroGoodLight = Color(0xFF16A34A)
val ClaroPromoAmber = Color(0xFFF59E0B)
val ClaroInfoDark = Color(0xFF38BDF8)
val ClaroInfoLight = Color(0xFF0284C7)

private val DarkColors = darkColorScheme(
    primary = ClaroRed,
    onPrimary = Color.White,
    secondary = Color(0xFFECEEF2),
    onSecondary = Color(0xFF111215),
    background = Color(0xFF111215),
    onBackground = Color(0xFFECEEF2),
    surface = Color(0xFF181A1F),
    onSurface = Color(0xFFECEEF2),
    surfaceVariant = Color(0xFF1F2228),
    onSurfaceVariant = Color(0xFFA0A5B1),
    surfaceContainerLow = Color(0xFF181A1F),
    surfaceContainer = Color(0xFF1B1D23),
    surfaceContainerHigh = Color(0xFF1F2228),
    outline = Color(0xFF2D313A),
    outlineVariant = Color(0xFF252830),
    error = Color(0xFFEF4444),
    onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = ClaroRed,
    onPrimary = Color.White,
    secondary = Color(0xFF111215),
    onSecondary = Color.White,
    background = Color(0xFFF6F6F7),
    onBackground = Color(0xFF111215),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111215),
    surfaceVariant = Color(0xFFF1F2F4),
    onSurfaceVariant = Color(0xFF525660),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF6F6F7),
    surfaceContainerHigh = Color(0xFFECEDF0),
    outline = Color(0xFFD6D9DF),
    outlineVariant = Color(0xFFE5E7EB),
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun ClaroTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
