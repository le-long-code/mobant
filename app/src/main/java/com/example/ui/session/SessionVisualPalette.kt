package com.example.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.session.AvatarAndAccentPalette
import com.example.core.session.WorkspaceRole

data class SessionAccentStyle(
    val key: String,
    val label: String,
    val accent: Color,
    val container: Color,
    val onContainer: Color,
)

/**
 * Maps semantic color keys from [AvatarAndAccentPalette] to balanced Material accents
 * for user avatars and workspace indicators.
 */
object SessionVisualPalette {
    val styles: List<SessionAccentStyle> = listOf(
        SessionAccentStyle("teal", "Teal", Color(0xFF00838F), Color(0xFF00838F).copy(alpha = 0.16f), Color(0xFF00ACC1)),
        SessionAccentStyle("indigo", "Indigo", Color(0xFF3F51B5), Color(0xFF3F51B5).copy(alpha = 0.16f), Color(0xFF5C6BC0)),
        SessionAccentStyle("amber", "Amber", Color(0xFFE65100), Color(0xFFF59E0B).copy(alpha = 0.18f), Color(0xFFF59E0B)),
        SessionAccentStyle("coral", "Coral", Color(0xFFD84315), Color(0xFFFF7043).copy(alpha = 0.18f), Color(0xFFFF7043)),
        SessionAccentStyle("emerald", "Emerald", Color(0xFF2E7D32), Color(0xFF43A047).copy(alpha = 0.18f), Color(0xFF43A047)),
        SessionAccentStyle("slate", "Slate", Color(0xFF455A64), Color(0xFF607D8B).copy(alpha = 0.18f), Color(0xFF78909C)),
        SessionAccentStyle("plum", "Plum", Color(0xFF6A1B9A), Color(0xFFAB47BC).copy(alpha = 0.18f), Color(0xFFAB47BC)),
        SessionAccentStyle("sky", "Sky", Color(0xFF0277BD), Color(0xFF29B6F6).copy(alpha = 0.18f), Color(0xFF29B6F6)),
    )

    fun styleFor(key: String?): SessionAccentStyle {
        val normalized = AvatarAndAccentPalette.normalize(key, "teal")
        return styles.firstOrNull { it.key == normalized } ?: styles.first()
    }
}

@Composable
fun UserAvatarCircle(
    initials: String,
    colorKey: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val style = SessionVisualPalette.styleFor(colorKey)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(style.accent),
    ) {
        Text(
            text = initials.take(2).uppercase(),
            style = if (size >= 40.dp) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
fun WorkspaceAccentDot(
    colorKey: String,
    size: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val style = SessionVisualPalette.styleFor(colorKey)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(style.accent),
    )
}

@Composable
fun WorkspaceRoleBadge(
    role: WorkspaceRole,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = when (role) {
        WorkspaceRole.OWNER -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        WorkspaceRole.EDITOR -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        WorkspaceRole.VIEWER -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (role == WorkspaceRole.VIEWER) {
                Icon(
                    imageVector = Icons.Filled.Visibility,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = role.displayName,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun LocalOnlyNoticeBanner(
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.session_local_only_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
