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
    val BackgroundAccent: Color,
    val Surface: Color,
    val SurfaceElevated: Color,
    val Border: Color,
    val Primary: Color,
    val Secondary: Color,
    val TextPrimary: Color,
    val TextSecondary: Color,
    val Danger: Color,
    val Success: Color
)

private val DarkImmichPalette = ImmichColorPalette(
    Background = Color(0xFF0A0C10),
    BackgroundAccent = Color(0xFF131826),
    Surface = Color(0xFF141821),
    SurfaceElevated = Color(0xFF1E2432),
    Border = Color(0x26FFFFFF),
    Primary = Color(0xFF6366F1),
    Secondary = Color(0xFF38BDF8),
    TextPrimary = Color(0xFFF8FAFC),
    TextSecondary = Color(0xFF94A3B8),
    Danger = Color(0xFFF87171),
    Success = Color(0xFF34D399)
)

private val LightImmichPalette = ImmichColorPalette(
    Background = Color(0xFFF3F5FA),
    BackgroundAccent = Color(0xFFE8EEFB),
    Surface = Color(0xFFFFFFFF),
    SurfaceElevated = Color(0xFFE9EEF5),
    Border = Color(0x1F0F172A),
    Primary = Color(0xFF4F46E5),
    Secondary = Color(0xFF0284C7),
    TextPrimary = Color(0xFF0F172A),
    TextSecondary = Color(0xFF475569),
    Danger = Color(0xFFDC2626),
    Success = Color(0xFF059669)
)

private val LocalImmichColorPalette = staticCompositionLocalOf { DarkImmichPalette }

object ImmichColors {
    val Background: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Background
    val BackgroundAccent: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.BackgroundAccent
    val Surface: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Surface
    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.SurfaceElevated
    val Border: Color
        @Composable @ReadOnlyComposable get() = LocalImmichColorPalette.current.Border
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
