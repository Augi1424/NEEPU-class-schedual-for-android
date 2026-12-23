package com.augi.schedule.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF2B5B84),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4F7),
    onPrimaryContainer = Color(0xFF12314D),
    secondary = Color(0xFF4F6367),
    secondaryContainer = Color(0xFFD2E6EA),
    tertiary = Color(0xFF745B00),
    tertiaryContainer = Color(0xFFFFE08A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FCAFA),
    primaryContainer = Color(0xFF244366),
    secondary = Color(0xFFB6CED2),
    tertiary = Color(0xFFF2CA5C)
)

@Composable
fun KebiaoTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content
    )
}
