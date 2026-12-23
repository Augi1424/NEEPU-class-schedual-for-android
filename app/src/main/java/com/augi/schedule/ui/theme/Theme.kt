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
    onPrimary = Color(0xFF0A2B47),
    primaryContainer = Color(0xFF244366),
    onPrimaryContainer = Color(0xFFD3E4F7),
    secondary = Color(0xFFB6CED2),
    onSecondary = Color(0xFF1B3337),
    secondaryContainer = Color(0xFF314B4F),
    onSecondaryContainer = Color(0xFFD2E6EA),
    tertiary = Color(0xFFF2CA5C),
    onTertiary = Color(0xFF3C2D00),
    tertiaryContainer = Color(0xFF564500),
    onTertiaryContainer = Color(0xFFFFE08A),
    background = Color(0xFF121417),
    surface = Color(0xFF16191D),
    surfaceVariant = Color(0xFF252A30),
    onSurfaceVariant = Color(0xFFC4CBD4)
)

/**
 * @param darkTheme true=强制暗色，false=强制亮色，null=跟随系统。
 */
@Composable
fun KebiaoTheme(darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkTheme ?: isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        content = content
    )
}
