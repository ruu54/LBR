package com.lbr.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

object LbrColors {
    val Canvas = Color(0xFF090B10)
    val Surface = Color(0xFF121620)
    val Card = Color(0xFF1B2130)
    val Border = Color(0xFF2A3246)
    val TextPrimary = Color(0xFFF3F5FA)
    val TextMuted = Color(0xFF9BA6BC)
    val Violet = Color(0xFF8B5CF6)
    val CyanMint = Color(0xFF06B6D4)
    val WarmRose = Color(0xFFF43F5E)
    val AmberGold = Color(0xFFF59E0B)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Rose = Color(0xFFFB7185)

    val AccentSwatches = listOf(
        "Electric Violet" to 0xFF8B5CF6L,
        "Cyan Mint" to 0xFF06B6D4L,
        "Warm Rose" to 0xFFF43F5EL,
        "Amber Gold" to 0xFFF59E0BL
    )
}

data class LbrPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val card: Color,
    val border: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val accent: Color,
    val healthy: Color,
    val warning: Color,
    val care: Color
)

val LocalLbrPalette = staticCompositionLocalOf {
    LbrPalette(
        isDark = true,
        canvas = LbrColors.Canvas,
        surface = LbrColors.Surface,
        card = LbrColors.Card,
        border = LbrColors.Border,
        textPrimary = LbrColors.TextPrimary,
        textMuted = LbrColors.TextMuted,
        accent = LbrColors.Violet,
        healthy = LbrColors.Emerald,
        warning = LbrColors.Amber,
        care = LbrColors.Rose
    )
}

@Composable
fun LbrTheme(
    darkTheme: Boolean = true,
    accentColor: Color = LbrColors.Violet,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) {
        LbrPalette(
            isDark = true,
            canvas = Color(0xFF090B10),
            surface = Color(0xFF121620),
            card = Color(0xFF1B2130),
            border = Color(0xFF2A3246),
            textPrimary = Color(0xFFF3F5FA),
            textMuted = Color(0xFF9BA6BC),
            accent = accentColor,
            healthy = Color(0xFF10B981),
            warning = Color(0xFFF59E0B),
            care = Color(0xFFFB7185)
        )
    } else {
        LbrPalette(
            isDark = false,
            canvas = Color(0xFFF6F7FB),
            surface = Color(0xFFFFFFFF),
            card = Color(0xFFEEF1F7),
            border = Color(0xFFD7DFEE),
            textPrimary = Color(0xFF111622),
            textMuted = Color(0xFF536079),
            accent = accentColor,
            healthy = Color(0xFF059669),
            warning = Color(0xFFD97706),
            care = Color(0xFFE11D48)
        )
    }

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = accentColor,
            onPrimary = Color.White,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.card,
            onSurfaceVariant = palette.textMuted,
            outline = palette.border,
            secondary = palette.healthy,
            error = palette.care
        )
    } else {
        lightColorScheme(
            primary = accentColor,
            onPrimary = Color.White,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.card,
            onSurfaceVariant = palette.textMuted,
            outline = palette.border,
            secondary = palette.healthy,
            error = palette.care
        )
    }

    CompositionLocalProvider(LocalLbrPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
