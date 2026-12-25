package com.nexusai.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Design tokens for Nexus AI. Palette: white, mint tiles, soot in dark mode. Never violet. */
data class NexusColors(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val action: Color,
    val onAction: Color,
    val outline: Color,
    val danger: Color,
    val codeBackground: Color,
    val isDark: Boolean,
)

val LightNexusColors = NexusColors(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF3F3F3),
    raised = Color(0xFFFFFFFF),
    ink = Color(0xFF232323),
    muted = Color(0xFF686868),
    accent = Color(0xFFA1FFCB),
    onAccent = Color(0xFF232323),
    action = Color(0xFF232323),
    onAction = Color(0xFFFFFFFF),
    outline = Color(0xFFE4E4E4),
    danger = Color(0xFFB3261E),
    codeBackground = Color(0xFFF3F3F3),
    isDark = false,
)

val DarkNexusColors = NexusColors(
    background = Color(0xFF0F0F0F),
    surface = Color(0xFF1A1A1A),
    raised = Color(0xFF161616),
    ink = Color(0xFFF4F4F0),
    muted = Color(0xFF9B9B9B),
    accent = Color(0xFFD4FF9C),
    onAccent = Color(0xFF161616),
    action = Color(0xFFD4FF9C),
    onAction = Color(0xFF161616),
    outline = Color(0xFF2B2B2B),
    danger = Color(0xFFFF7A70),
    codeBackground = Color(0xFF171717),
    isDark = true,
)

val LocalNexusColors = staticCompositionLocalOf { LightNexusColors }

val nexusColors: NexusColors
    @Composable get() = LocalNexusColors.current

/** Soft radius scale: 10 / 14 / 20 / 28. */
val NexusShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NexusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val c = if (darkTheme) DarkNexusColors else LightNexusColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = c.action,
            onPrimary = c.onAction,
            secondary = c.accent,
            onSecondary = c.onAccent,
            tertiary = c.accent,
            background = c.background,
            onBackground = c.ink,
            surface = c.background,
            onSurface = c.ink,
            surfaceVariant = c.surface,
            onSurfaceVariant = c.muted,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface,
            surfaceContainerLow = c.background,
            outline = c.outline,
            outlineVariant = c.outline,
            error = c.danger,
            onError = Color(0xFF161616),
        )
    } else {
        lightColorScheme(
            primary = c.action,
            onPrimary = c.onAction,
            secondary = c.accent,
            onSecondary = c.onAccent,
            tertiary = c.accent,
            background = c.background,
            onBackground = c.ink,
            surface = c.background,
            onSurface = c.ink,
            surfaceVariant = c.surface,
            onSurfaceVariant = c.muted,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface,
            surfaceContainerLow = c.background,
            outline = c.outline,
            outlineVariant = c.outline,
            error = c.danger,
            onError = Color.White,
        )
    }
    CompositionLocalProvider(LocalNexusColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = NexusTypography,
            shapes = NexusShapes,
            content = content,
        )
    }
}
