package com.example.core.designsystem.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.MobantSpacing

/**
 * Canonical empty, permission-prompt, or zero-data state shared across MOBANT mini-apps.
 */
@Composable
fun MobantEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier,
    primaryActionIcon: ImageVector? = null,
    primaryActionTestTag: String? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    secondaryActionTestTag: String? = null,
    errorMessage: String? = null,
    centeredInCard: Boolean = true,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val content: @Composable ColumnScope.() -> Unit = {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = iconContainerColor,
            modifier = Modifier.size(68.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = if (centeredInCard) TextAlign.Start else TextAlign.Center,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (centeredInCard) TextAlign.Start else TextAlign.Center,
        )
        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = if (centeredInCard) TextAlign.Start else TextAlign.Center,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .heightIn(min = MobantSpacing.minTouchTarget)
                    .then(if (primaryActionTestTag != null) Modifier.testTag(primaryActionTestTag) else Modifier),
            ) {
                if (primaryActionIcon != null) {
                    Icon(
                        imageVector = primaryActionIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MobantSpacing.sm))
                }
                Text(primaryActionLabel)
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                OutlinedButton(
                    onClick = onSecondaryAction,
                    modifier = Modifier
                        .heightIn(min = MobantSpacing.minTouchTarget)
                        .then(if (secondaryActionTestTag != null) Modifier.testTag(secondaryActionTestTag) else Modifier),
                ) {
                    Text(secondaryActionLabel)
                }
            }
        }
        extraContent?.invoke(this)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(MobantSpacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        if (centeredInCard) {
            Card(
                modifier = Modifier.widthIn(max = MobantSpacing.maxCardContentWidth),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(MobantSpacing.xl),
                    verticalArrangement = Arrangement.spacedBy(MobantSpacing.md),
                    content = content,
                )
            }
        } else {
            Column(
                modifier = Modifier.widthIn(max = MobantSpacing.maxCardContentWidth),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

/**
 * Shared hero card template for studio mini-apps (Image, PDF, Text, Tutorials) when no document is active.
 */
@Composable
fun ZeroStateLauncherCard(
    icon: ImageVector,
    title: String,
    description: String,
    primaryActionLabel: String,
    primaryActionIcon: ImageVector,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier,
    primaryActionTestTag: String? = null,
    isLoading: Boolean = false,
    loadingLabel: String = "Opening…",
    errorContent: (@Composable ColumnScope.() -> Unit)? = null,
    centerHeader: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    extraActions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(if (centerHeader) MobantSpacing.xl else 20.dp),
            horizontalAlignment = if (centerHeader) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(MobantSpacing.md),
        ) {
            if (centerHeader) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = iconContainerColor,
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.md),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = iconContainerColor,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(MobantSpacing.xxs)) {
                        Text(text = title, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            errorContent?.invoke(this)

            Button(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MobantSpacing.minTouchTarget)
                    .then(if (primaryActionTestTag != null) Modifier.testTag(primaryActionTestTag) else Modifier),
            ) {
                Icon(
                    imageVector = primaryActionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(MobantSpacing.sm))
                Text(primaryActionLabel)
            }

            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text(
                        text = loadingLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            extraActions?.invoke(this)
        }
    }
}
