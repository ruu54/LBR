package com.lbr.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object LbrColors {
    val Canvas = Color(0xFF090B10)
    val Surface = Color(0xFF121620)
    val Card = Color(0xFF1B2130)
    val Border = Color(0xFF2A3246)
    val TextPrimary = Color(0xFFF3F5FA)
    val TextMuted = Color(0xFF9BA6BC)
    val Violet = Color(0xFF8B5CF6)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Rose = Color(0xFFFB7185)
}

private val LbrDarkColorScheme = darkColorScheme(
    primary = LbrColors.Violet,
    onPrimary = Color.White,
    background = LbrColors.Canvas,
    onBackground = LbrColors.TextPrimary,
    surface = LbrColors.Surface,
    onSurface = LbrColors.TextPrimary,
    surfaceVariant = LbrColors.Card,
    onSurfaceVariant = LbrColors.TextMuted,
    outline = LbrColors.Border,
    secondary = LbrColors.Emerald,
    error = LbrColors.Rose
)

@Composable
fun LbrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LbrDarkColorScheme,
        content = content
    )
}
