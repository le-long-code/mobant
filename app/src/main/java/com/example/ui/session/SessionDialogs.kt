package com.example.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.session.LocalUserSummary
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceRbacPolicy
import com.example.core.session.WorkspaceSummary

/**
 * Prompts for a 4-8 digit PIN when switching into a PIN-protected local user profile.
 */
@Composable
fun PinPromptDialog(
    targetUser: LocalUserSummary,
    onSubmitPin: (pin: String, onError: (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember(targetUser.id) { mutableStateOf("") }
    var error by remember(targetUser.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
        title = { Text("Unlock ${targetUser.displayName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter the 4–8 digit PIN for this local profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { updated ->
                        if (updated.length <= 8 && updated.all(Char::isDigit)) {
                            pin = updated
                            error = null
                        }
                    },
                    label = { Text("PIN") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { msg -> { Text(msg) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_prompt_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pin.length !in 4..8) {
                        error = "PIN must be 4 to 8 digits."
                        return@Button
                    }
                    onSubmitPin(pin) { err ->
                        if (err != null) {
                            error = err
                        } else {
                            onDismiss()
                        }
                    }
                },
                enabled = pin.length >= 4,
                modifier = Modifier.testTag("pin_prompt_confirm_button"),
            ) {
                Text("Switch")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/**
 * Dialog to copy or move a workspace artifact into another writable workspace
 * that the active user belongs to. Move is disabled when the active role lacks DELETE_CONTENT.
 */
@Composable
fun CopyOrMoveArtifactDialog(
    artifactName: String,
    sourceWorkspaceId: Long,
    accessibleWorkspaces: List<WorkspaceSummary>,
    canMoveFromSource: Boolean,
    onConfirm: (targetWorkspace: WorkspaceSummary, moveInsteadOfCopy: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val destinations = remember(accessibleWorkspaces, sourceWorkspaceId) {
        accessibleWorkspaces.filter {
            it.id != sourceWorkspaceId && WorkspaceRbacPolicy.isAllowed(it.role, WorkspaceAction.WRITE_CONTENT)
        }
    }
    var selectedWorkspaceId by remember(destinations) {
        mutableStateOf(destinations.firstOrNull()?.id)
    }
    var moveMode by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.session_copy_or_move_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = artifactName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !moveMode,
                        onClick = { moveMode = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("copy_move_segment_copy"),
                    ) {
                        Text("Copy")
                    }
                    SegmentedButton(
                        selected = moveMode,
                        onClick = { if (canMoveFromSource) moveMode = true },
                        enabled = canMoveFromSource,
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("copy_move_segment_move"),
                    ) {
                        Text("Move")
                    }
                }

                if (!canMoveFromSource) {
                    Text(
                        text = "Your role in the current workspace only allows copying out, not moving/deleting.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (destinations.isEmpty()) {
                    Text(
                        text = "No other writable workspaces are available for this user.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        destinations.forEach { ws ->
                            val selected = ws.id == selectedWorkspaceId
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedWorkspaceId = ws.id }
                                    .testTag("copy_move_target_${ws.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    WorkspaceAccentDot(colorKey = ws.accentColorKey, size = 10.dp)
                                    Text(
                                        text = ws.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    WorkspaceRoleBadge(role = ws.role)
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val target = destinations.firstOrNull { it.id == selectedWorkspaceId }
            Button(
                onClick = {
                    if (target != null) {
                        onConfirm(target, moveMode)
                        onDismiss()
                    }
                },
                enabled = target != null,
                modifier = Modifier.testTag("copy_move_confirm_button"),
            ) {
                Text(if (moveMode) "Move" else "Copy")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
