package com.example.ui.texteditor

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Warm editorial paper & monospace color tokens scoped specifically to the Text Editor
 * mini-app canvas, preserving MOBANT's Studio Command Deck chrome across the rest of the app.
 */
@Immutable
data class EditorialPaperColors(
    val canvas: Color,
    val paperSheet: Color,
    val paperElevated: Color,
    val ruleBorder: Color,
    val ink: Color,
    val inkMuted: Color,
    val accent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val savedSage: Color,
    val warningAmber: Color,
    val dangerInk: Color,
    val codeBackground: Color,
    val quoteBar: Color,
    val selectionTint: Color,
)

val LightEditorialPaperColors = EditorialPaperColors(
    canvas = Color(0xFFFAF6EE),
    paperSheet = Color(0xFFFFFDF8),
    paperElevated = Color(0xFFF3ECE0),
    ruleBorder = Color(0xFFE5DCCB),
    ink = Color(0xFF231F1A),
    inkMuted = Color(0xFF6B6052),
    accent = Color(0xFFB45309),
    accentContainer = Color(0xFFFAE6CC),
    onAccentContainer = Color(0xFF5C2802),
    savedSage = Color(0xFF2E7D6B),
    warningAmber = Color(0xFFB45309),
    dangerInk = Color(0xFFB3261E),
    codeBackground = Color(0xFFF2ECE1),
    quoteBar = Color(0xFFD1BFA3),
    selectionTint = Color(0x44B45309),
)

val DarkEditorialPaperColors = EditorialPaperColors(
    canvas = Color(0xFF1B1814),
    paperSheet = Color(0xFF231F1A),
    paperElevated = Color(0xFF2C2620),
    ruleBorder = Color(0xFF383128),
    ink = Color(0xFFEDE6D8),
    inkMuted = Color(0xFFB0A493),
    accent = Color(0xFFE8A44A),
    accentContainer = Color(0xFF42311A),
    onAccentContainer = Color(0xFFFFE2B8),
    savedSage = Color(0xFF5DB5A4),
    warningAmber = Color(0xFFE8A44A),
    dangerInk = Color(0xFFF28B82),
    codeBackground = Color(0xFF171411),
    quoteBar = Color(0xFF695A47),
    selectionTint = Color(0x4DE8A44A),
)

val LocalEditorialPaperColors = staticCompositionLocalOf { LightEditorialPaperColors }

fun editorialPaperColorsFor(isDarkTheme: Boolean): EditorialPaperColors =
    if (isDarkTheme) DarkEditorialPaperColors else LightEditorialPaperColors
