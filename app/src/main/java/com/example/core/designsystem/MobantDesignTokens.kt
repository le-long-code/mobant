package com.example.core.designsystem

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared spacing scale for MOBANT mini-apps.
 * Use these tokens instead of ad-hoc `.dp` literals in screen layouts and shared components.
 */
object MobantSpacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    val minTouchTarget: Dp = 48.dp
    val maxCardContentWidth: Dp = 560.dp
}

/**
 * Canonical pill shape for chips, status badges, and rounded studio buttons.
 */
val MobantPillShape = CircleShape

/**
 * Unified adaptive width classes & split-pane breakpoints shared across all mini-apps.
 */
enum class MobantLayoutClass {
    Compact,
    Medium,
    Expanded,
}

object MobantBreakpoints {
    val CompactMax: Dp = 600.dp
    val SplitPaneMin: Dp = 720.dp
    val ExpandedMin: Dp = 840.dp
    val CompactSidebarMax: Dp = 360.dp

    fun layoutClassFor(maxWidth: Dp): MobantLayoutClass = when {
        maxWidth >= ExpandedMin -> MobantLayoutClass.Expanded
        maxWidth >= CompactMax -> MobantLayoutClass.Medium
        else -> MobantLayoutClass.Compact
    }

    fun isSplitPane(maxWidth: Dp): Boolean = maxWidth >= SplitPaneMin
}

/**
 * Semantic workspace status colors provided alongside MaterialTheme.colorScheme.
 */
@Immutable
data class MobantExtendedColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val error: Color,
    val errorContainer: Color,
)

val LightMobantExtendedColors = MobantExtendedColors(
    success = Color(0xFF00796B),
    successContainer = Color(0xFFE0F2F1),
    warning = Color(0xFFB26A00),
    warningContainer = Color(0xFFFFF3E0),
    error = Color(0xFFC62828),
    errorContainer = Color(0xFFFFEBEE),
)

val DarkMobantExtendedColors = MobantExtendedColors(
    success = Color(0xFF26A69A),
    successContainer = Color(0xFF0F3532),
    warning = Color(0xFFFFB300),
    warningContainer = Color(0xFF3E2A00),
    error = Color(0xFFEF5350),
    errorContainer = Color(0xFF3F1616),
)

val LocalMobantExtendedColors = staticCompositionLocalOf { LightMobantExtendedColors }

/**
 * Per-mini-app visual identity tokens used by Hub cards, icon badges, and studio headers.
 * Defined once here and attached to each [com.example.core.miniapp.MiniAppModule].
 */
@Immutable
data class MiniAppAccentTokens(
    val containerStart: Color,
    val containerEnd: Color,
    val iconTint: Color,
    val softChipBg: Color,
    val shortLabel: String,
)

@Immutable
data class MiniAppAccentPalette(
    val light: MiniAppAccentTokens,
    val dark: MiniAppAccentTokens,
) {
    fun resolve(isDarkTheme: Boolean): MiniAppAccentTokens = if (isDarkTheme) dark else light
}

object MobantMiniAppAccents {
    val Tutorials = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF5B5CE6),
            containerEnd = Color(0xFF8B5CF6),
            iconTint = Color.White,
            softChipBg = Color(0xFFEEF2FF),
            shortLabel = "Tutorials",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF4F46E5),
            containerEnd = Color(0xFF7C3AED),
            iconTint = Color.White,
            softChipBg = Color(0xFF312E81).copy(alpha = 0.55f),
            shortLabel = "Tutorials",
        ),
    )

    val Files = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFFF59E0B),
            containerEnd = Color(0xFFFBBF24),
            iconTint = Color(0xFF2B1900),
            softChipBg = Color(0xFFFFFBEB),
            shortLabel = "Files",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFFD97706),
            containerEnd = Color(0xFFF59E0B),
            iconTint = Color(0xFF1F1300),
            softChipBg = Color(0xFF78350F).copy(alpha = 0.50f),
            shortLabel = "Files",
        ),
    )

    val ImageEditor = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFFEC4899),
            containerEnd = Color(0xFFF97316),
            iconTint = Color.White,
            softChipBg = Color(0xFFFFF1F2),
            shortLabel = "Editor",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFFE11D48),
            containerEnd = Color(0xFFF97316),
            iconTint = Color.White,
            softChipBg = Color(0xFF881337).copy(alpha = 0.50f),
            shortLabel = "Editor",
        ),
    )

    val PdfEditor = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFFDC2626),
            containerEnd = Color(0xFFF43F5E),
            iconTint = Color.White,
            softChipBg = Color(0xFFFEF2F2),
            shortLabel = "PDF",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFFB91C1C),
            containerEnd = Color(0xFFE11D48),
            iconTint = Color.White,
            softChipBg = Color(0xFF7F1D1D).copy(alpha = 0.52f),
            shortLabel = "PDF",
        ),
    )

    val TextEditor = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFFB45309),
            containerEnd = Color(0xFFD97706),
            iconTint = Color.White,
            softChipBg = Color(0xFFFAE6CC),
            shortLabel = "Text",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFFD97706),
            containerEnd = Color(0xFFE8A44A),
            iconTint = Color(0xFF231807),
            softChipBg = Color(0xFF42311A).copy(alpha = 0.65f),
            shortLabel = "Text",
        ),
    )

    val Camera = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF0EA5E9),
            containerEnd = Color(0xFF06B6D4),
            iconTint = Color.White,
            softChipBg = Color(0xFFECFEFF),
            shortLabel = "Camera",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF0891B2),
            containerEnd = Color(0xFF06B6D4),
            iconTint = Color(0xFF002029),
            softChipBg = Color(0xFF164E63).copy(alpha = 0.55f),
            shortLabel = "Camera",
        ),
    )

    val Updates = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF10B981),
            containerEnd = Color(0xFF34D399),
            iconTint = Color(0xFF022C22),
            softChipBg = Color(0xFFECFDF5),
            shortLabel = "Updates",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF059669),
            containerEnd = Color(0xFF10B981),
            iconTint = Color(0xFF00261B),
            softChipBg = Color(0xFF064E3B).copy(alpha = 0.55f),
            shortLabel = "Updates",
        ),
    )

    val Docs = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF3B82F6),
            containerEnd = Color(0xFF38BDF8),
            iconTint = Color.White,
            softChipBg = Color(0xFFEFF6FF),
            shortLabel = "Guide",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF2563EB),
            containerEnd = Color(0xFF38BDF8),
            iconTint = Color.White,
            softChipBg = Color(0xFF1E3A8A).copy(alpha = 0.50f),
            shortLabel = "Guide",
        ),
    )

    val RemoteServers = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF0D9488),
            containerEnd = Color(0xFF0284C7),
            iconTint = Color.White,
            softChipBg = Color(0xFFF0FDFA),
            shortLabel = "Servers",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF0F766E),
            containerEnd = Color(0xFF0284C7),
            iconTint = Color.White,
            softChipBg = Color(0xFF134E4A).copy(alpha = 0.55f),
            shortLabel = "Servers",
        ),
    )

    val McpServers = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF7C3AED),
            containerEnd = Color(0xFF06B6D4),
            iconTint = Color.White,
            softChipBg = Color(0xFFF3E8FF),
            shortLabel = "MCP",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF6D28D9),
            containerEnd = Color(0xFF0891B2),
            iconTint = Color.White,
            softChipBg = Color(0xFF3B0764).copy(alpha = 0.55f),
            shortLabel = "MCP",
        ),
    )

    val PapiHostHub = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF0E7490),
            containerEnd = Color(0xFF4F46E5),
            iconTint = Color.White,
            softChipBg = Color(0xFFECFEFF),
            shortLabel = "Agent Hub",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF0891B2),
            containerEnd = Color(0xFF4338CA),
            iconTint = Color.White,
            softChipBg = Color(0xFF164E63).copy(alpha = 0.55f),
            shortLabel = "Agent Hub",
        ),
    )

    val Browser = MiniAppAccentPalette(
        light = MiniAppAccentTokens(
            containerStart = Color(0xFF2563EB),
            containerEnd = Color(0xFF0EA5E9),
            iconTint = Color.White,
            softChipBg = Color(0xFFEFF6FF),
            shortLabel = "Browser",
        ),
        dark = MiniAppAccentTokens(
            containerStart = Color(0xFF1D4ED8),
            containerEnd = Color(0xFF0284C7),
            iconTint = Color.White,
            softChipBg = Color(0xFF1E3A8A).copy(alpha = 0.55f),
            shortLabel = "Browser",
        ),
    )
}
