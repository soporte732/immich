package com.immich.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

data class ImmichColorPalette(
    val Background: Color,
    val Surface: Color,
    val SurfaceElevated: Color,
    val Primary: Color,
    val Secondary: Color,
    val TextPrimary: Color,
    val TextSecondary: Color,
    val Danger: Color,
    val Success: Color
)

private val DarkImmichPalette = ImmichColorPalette(
    Background = Color(0xFF0F1115),
    Surface = Color(0xFF1A1D24),
    SurfaceElevated = Color(0xFF252A34),
    Primary = Color(0xFF5B6CFF),
    Secondary = Color(0xFF38BDF8),
    TextPrimary = Color(0xFFF3F4F6),
    TextSecondary = Color(0xFF9CA3AF),
    Danger = Color(0xFFEF4444),
    Success = Color(0xFF10B981)
)

private val LightImmichPalette = ImmichColorPalette(
    Background = Color(0xFFF1F4F9),
    Surface = Color(0xFFFFFFFF),
    SurfaceElevated = Color(0xFFE2E8F0),
    Primary = Color(0xFF4250AF),
    Secondary = Color(0xFF0284C7),
    TextPrimary = Color(0xFF111827),
    TextSecondary = Color(0xFF4B5563),
    Danger = Color(0xFFDC2626),
    Success = Color(0xFF059669)
)

private val LocalImmichColorPalette = staticCompositionLocalOf { DarkImmichPalette }

object ImmichColors {
    val Background: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Background
    val Surface: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Surface
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.SurfaceElevated
    val Primary: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Primary
    val Secondary: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Secondary
    val TextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.TextPrimary
    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.TextSecondary
    val Danger: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Danger
    val Success: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Success
}

@OptIn(ExperimentalTvMaterial3Api::class)
private val DarkTvColorScheme = darkColorScheme(
    primary = DarkImmichPalette.Primary,
    onPrimary = Color.White,
    secondary = DarkImmichPalette.Secondary,
    onSecondary = Color.Black,
    background = DarkImmichPalette.Background,
    onBackground = DarkImmichPalette.TextPrimary,
    surface = DarkImmichPalette.Surface,
    onSurface = DarkImmichPalette.TextPrimary,
    surfaceVariant = DarkImmichPalette.SurfaceElevated,
    onSurfaceVariant = DarkImmichPalette.TextSecondary,
    error = DarkImmichPalette.Danger
)

@OptIn(ExperimentalTvMaterial3Api::class)
private val LightTvColorScheme = lightColorScheme(
    primary = LightImmichPalette.Primary,
    onPrimary = Color.White,
    secondary = LightImmichPalette.Secondary,
    onSecondary = Color.White,
    background = LightImmichPalette.Background,
    onBackground = LightImmichPalette.TextPrimary,
    surface = LightImmichPalette.Surface,
    onSurface = LightImmichPalette.TextPrimary,
    surfaceVariant = LightImmichPalette.SurfaceElevated,
    onSurfaceVariant = LightImmichPalette.TextSecondary,
    error = LightImmichPalette.Danger
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ImmichTvTheme(
    lightMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = if (lightMode) LightImmichPalette else DarkImmichPalette
    val colorScheme = if (lightMode) LightTvColorScheme else DarkTvColorScheme
    CompositionLocalProvider(LocalImmichColorPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
