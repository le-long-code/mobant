package com.example.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureGroup
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState

data class MiniAppVisualAccent(
    val containerStart: Color,
    val containerEnd: Color,
    val iconTint: Color,
    val softChipBg: Color,
    val shortLabel: String,
)

@Composable
fun miniAppAccentFor(id: MiniAppId, isDarkTheme: Boolean): MiniAppVisualAccent = when (id) {
    MiniAppId.TUTORIALS -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFF4F46E5),
            containerEnd = Color(0xFF7C3AED),
            iconTint = Color.White,
            softChipBg = Color(0xFF312E81).copy(alpha = 0.55f),
            shortLabel = "Tutorials",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFF5B5CE6),
            containerEnd = Color(0xFF8B5CF6),
            iconTint = Color.White,
            softChipBg = Color(0xFFEEF2FF),
            shortLabel = "Tutorials",
        )
    }

    MiniAppId.FILES -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFFD97706),
            containerEnd = Color(0xFFF59E0B),
            iconTint = Color(0xFF1F1300),
            softChipBg = Color(0xFF78350F).copy(alpha = 0.50f),
            shortLabel = "Files",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFFF59E0B),
            containerEnd = Color(0xFFFBBF24),
            iconTint = Color(0xFF2B1900),
            softChipBg = Color(0xFFFFFBEB),
            shortLabel = "Files",
        )
    }

    MiniAppId.IMAGE_EDITOR -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFFE11D48),
            containerEnd = Color(0xFFF97316),
            iconTint = Color.White,
            softChipBg = Color(0xFF881337).copy(alpha = 0.50f),
            shortLabel = "Editor",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFFEC4899),
            containerEnd = Color(0xFFF97316),
            iconTint = Color.White,
            softChipBg = Color(0xFFFFF1F2),
            shortLabel = "Editor",
        )
    }

    MiniAppId.CAMERA -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFF0891B2),
            containerEnd = Color(0xFF06B6D4),
            iconTint = Color(0xFF002029),
            softChipBg = Color(0xFF164E63).copy(alpha = 0.55f),
            shortLabel = "Camera",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFF0EA5E9),
            containerEnd = Color(0xFF06B6D4),
            iconTint = Color.White,
            softChipBg = Color(0xFFECFEFF),
            shortLabel = "Camera",
        )
    }

    MiniAppId.UPDATES -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFF059669),
            containerEnd = Color(0xFF10B981),
            iconTint = Color(0xFF00261B),
            softChipBg = Color(0xFF064E3B).copy(alpha = 0.55f),
            shortLabel = "Updates",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFF10B981),
            containerEnd = Color(0xFF34D399),
            iconTint = Color(0xFF022C22),
            softChipBg = Color(0xFFECFDF5),
            shortLabel = "Updates",
        )
    }

    MiniAppId.DOCS -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFF2563EB),
            containerEnd = Color(0xFF38BDF8),
            iconTint = Color.White,
            softChipBg = Color(0xFF1E3A8A).copy(alpha = 0.50f),
            shortLabel = "Guide",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFF3B82F6),
            containerEnd = Color(0xFF38BDF8),
            iconTint = Color.White,
            softChipBg = Color(0xFFEFF6FF),
            shortLabel = "Guide",
        )
    }

    MiniAppId.REMOTE_SERVERS -> if (isDarkTheme) {
        MiniAppVisualAccent(
            containerStart = Color(0xFF0F766E),
            containerEnd = Color(0xFF0284C7),
            iconTint = Color.White,
            softChipBg = Color(0xFF134E4A).copy(alpha = 0.55f),
            shortLabel = "Servers",
        )
    } else {
        MiniAppVisualAccent(
            containerStart = Color(0xFF0D9488),
            containerEnd = Color(0xFF0284C7),
            iconTint = Color.White,
            softChipBg = Color(0xFFF0FDFA),
            shortLabel = "Servers",
        )
    }

    else -> MiniAppVisualAccent(
        containerStart = MaterialTheme.colorScheme.primary,
        containerEnd = MaterialTheme.colorScheme.tertiary,
        iconTint = MaterialTheme.colorScheme.onPrimary,
        softChipBg = MaterialTheme.colorScheme.surfaceVariant,
        shortLabel = "MOBANT",
    )
}

@Composable
fun ColorfulAppIconBadge(
    id: MiniAppId,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isDarkTheme: Boolean,
    badgeSize: Dp = 64.dp,
    iconSize: Dp = 32.dp,
    cornerRadius: Dp = 20.dp,
    showBadgeDot: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val accent = miniAppAccentFor(id, isDarkTheme)
    Box(modifier = modifier.size(badgeSize)) {
        Box(
            modifier = Modifier
                .size(badgeSize)
                .clip(RoundedCornerShape(cornerRadius))
                .background(
                    Brush.linearGradient(
                        colors = listOf(accent.containerStart, accent.containerEnd),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent.iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            )
        }
    }
}

@Composable
fun ProfileBadgeChip(
    profile: UserProfileState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (profile.baseProfile) {
        UserProfileLevel.STARTER -> MaterialTheme.colorScheme.primaryContainer
        UserProfileLevel.MEMBER -> MaterialTheme.colorScheme.secondaryContainer
        UserProfileLevel.MASTER -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = when (profile.baseProfile) {
        UserProfileLevel.STARTER -> MaterialTheme.colorScheme.onPrimaryContainer
        UserProfileLevel.MEMBER -> MaterialTheme.colorScheme.onSecondaryContainer
        UserProfileLevel.MASTER -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val label = if (profile.customizedCount > 0) {
        "${profile.baseProfile.shortBadge} · +${profile.customizedCount}"
    } else {
        "${profile.baseProfile.shortBadge} · Customize"
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.22f)),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("hub_profile_badge"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = "Open profile settings",
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MiniAppStarterTopBar(
    title: String,
    profile: UserProfileState,
    onBackHome: () -> Unit,
    onOpenCustomize: (ProfileFeatureGroup) -> Unit,
    featureGroup: ProfileFeatureGroup,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onBackHome)
                        .testTag("starter_back_home_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.profile_back_home),
                            modifier = Modifier.size(18.dp),
                        )
                        Icon(
                            imageVector = Icons.Filled.Home,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Home",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TextButton(
                onClick = { onOpenCustomize(featureGroup) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("miniapp_more_tools_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (profile.baseProfile == UserProfileLevel.STARTER) "More tools" else "Customize",
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun ProfileUpgradeHintPill(
    text: String,
    actionLabel: String = "Customize",
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(actionLabel, maxLines = 1)
            }
        }
    }
}
