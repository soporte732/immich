package com.immich.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object ImmichColors {
    val Background = Color(0xFF0F1115)
    val Surface = Color(0xFF1A1D24)
    val SurfaceElevated = Color(0xFF252A34)
    val Primary = Color(0xFF5B6CFF)
    val Secondary = Color(0xFF38BDF8)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF9CA3AF)
    val Danger = Color(0xFFEF4444)
    val Success = Color(0xFF10B981)
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val DarkTvColorScheme = darkColorScheme(
    primary = ImmichColors.Primary,
    onPrimary = Color.White,
    secondary = ImmichColors.Secondary,
    onSecondary = Color.Black,
    background = ImmichColors.Background,
    onBackground = ImmichColors.TextPrimary,
    surface = ImmichColors.Surface,
    onSurface = ImmichColors.TextPrimary,
    surfaceVariant = ImmichColors.SurfaceElevated,
    onSurfaceVariant = ImmichColors.TextSecondary,
    error = ImmichColors.Danger
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ImmichTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkTvColorScheme,
        content = content
    )
}
