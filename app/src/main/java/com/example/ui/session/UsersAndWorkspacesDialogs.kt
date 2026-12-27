package com.example.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.profile.UserProfileLevel
import com.example.core.session.LocalUserSummary
import com.example.core.session.SessionDefaults
import com.example.core.session.WorkspaceMemberSummary
import com.example.core.session.WorkspaceRole
import com.example.core.session.WorkspaceSummary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorKeyPickerRow(
    selectedKey: String,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SessionVisualPalette.styles.forEach { style ->
            val selected = style.key == selectedKey
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(style.accent)
                    .then(
                        if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        else Modifier,
                    )
                    .clickable { onSelect(style.key) }
                    .testTag("color_swatch_${style.key}"),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "${style.label} selected",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateLocalUserDialog(
    canUseBiometric: Boolean,
    onCreate: (
        name: String,
        colorKey: String,
        defaultTier: UserProfileLevel,
        pin: String?,
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        defaultRole: WorkspaceRole,
        onError: (String?) -> Unit,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var colorKey by remember { mutableStateOf("indigo") }
    var defaultTier by remember { mutableStateOf(UserProfileLevel.MEMBER) }
    var defaultWsRole by remember { mutableStateOf(WorkspaceRole.EDITOR) }
    var pin by remember { mutableStateOf("") }
    var bioEnabled by remember { mutableStateOf(false) }
    var autoLockMinutes by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Local User") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_user_name_input"),
                )
                Text("Avatar color", style = MaterialTheme.typography.labelLarge)
                ColorKeyPickerRow(selectedKey = colorKey, onSelect = { colorKey = it })

                Text("Default UI experience tier", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UserProfileLevel.entries.forEach { level ->
                        FilterChip(
                            selected = defaultTier == level,
                            onClick = { defaultTier = level },
                            label = { Text(level.displayName) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                Text("Role in Personal workspace", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkspaceRole.entries.forEach { role ->
                        FilterChip(
                            selected = defaultWsRole == role,
                            onClick = { defaultWsRole = role },
                            label = { Text(role.displayName) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = pin,
                    onValueChange = { updated ->
                        if (updated.length <= 8 && updated.all(Char::isDigit)) {
                            pin = updated
                            error = null
                        }
                    },
                    label = { Text("Optional PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_user_pin_input"),
                )

                if (pin.isNotEmpty()) {
                    if (canUseBiometric) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Enable biometric unlock", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = bioEnabled, onCheckedChange = { bioEnabled = it })
                        }
                    }
                    Text("Auto-lock after idle", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SessionDefaults.AUTO_LOCK_PRESETS_MINUTES.forEach { mins ->
                            FilterChip(
                                selected = autoLockMinutes == mins,
                                onClick = { autoLockMinutes = mins },
                                label = { Text(if (mins == 0) "Off" else "${mins}m") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }

                if (!error.isNullOrBlank()) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isEmpty()) {
                        error = "Display name cannot be empty."
                        return@Button
                    }
                    if (pin.isNotEmpty() && pin.length !in 4..8) {
                        error = "PIN must be 4 to 8 digits."
                        return@Button
                    }
                    onCreate(
                        trimmed,
                        colorKey,
                        defaultTier,
                        pin.ifBlank { null },
                        bioEnabled && pin.isNotBlank(),
                        if (pin.isNotBlank()) autoLockMinutes else 0,
                        defaultWsRole,
                    ) { err ->
                        if (err != null) error = err else onDismiss()
                    }
                },
                modifier = Modifier.testTag("create_user_confirm_button"),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditUserLockDialog(
    user: LocalUserSummary,
    canUseBiometric: Boolean,
    onSave: (newPin: String?, biometricEnabled: Boolean, autoLockMinutes: Int, onError: (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var removePin by remember(user.id) { mutableStateOf(false) }
    var newPin by remember(user.id) { mutableStateOf("") }
    var bioEnabled by remember(user.id) { mutableStateOf(user.biometricEnabled) }
    var autoLockMinutes by remember(user.id) { mutableIntStateOf(user.autoLockMinutes) }
    var error by remember(user.id) { mutableStateOf<String?>(null) }

    val willHavePin = !removePin && (user.hasPin || newPin.isNotBlank())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lock Settings · ${user.displayName}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (user.hasPin) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Remove existing PIN", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = removePin, onCheckedChange = { removePin = it; if (it) newPin = "" })
                    }
                }
                if (!removePin) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { updated ->
                            if (updated.length <= 8 && updated.all(Char::isDigit)) {
                                newPin = updated
                                error = null
                            }
                        },
                        label = { Text(if (user.hasPin) "New PIN (leave blank to keep)" else "Set PIN (4–8 digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_lock_pin_input"),
                    )
                }
                if (willHavePin) {
                    if (canUseBiometric) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Enable biometric unlock", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = bioEnabled, onCheckedChange = { bioEnabled = it })
                        }
                    }
                    Text("Auto-lock after idle", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SessionDefaults.AUTO_LOCK_PRESETS_MINUTES.forEach { mins ->
                            FilterChip(
                                selected = autoLockMinutes == mins,
                                onClick = { autoLockMinutes = mins },
                                label = { Text(if (mins == 0) "Off" else "${mins}m") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pinArg = when {
                        removePin -> ""
                        newPin.isBlank() -> null
                        newPin.length !in 4..8 -> {
                            error = "PIN must be 4 to 8 digits."
                            return@Button
                        }
                        else -> newPin
                    }
                    onSave(pinArg, bioEnabled && willHavePin, if (willHavePin) autoLockMinutes else 0) { err ->
                        if (err != null) error = err else onDismiss()
                    }
                },
                modifier = Modifier.testTag("edit_lock_save_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
internal fun WorkspaceMetadataDialog(
    title: String,
    initialName: String,
    initialColorKey: String,
    confirmLabel: String,
    onConfirm: (name: String, colorKey: String, onError: (String?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var colorKey by remember(initialColorKey) { mutableStateOf(initialColorKey) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Workspace name") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("workspace_name_input"),
                )
                Text("Accent color", style = MaterialTheme.typography.labelLarge)
                ColorKeyPickerRow(selectedKey = colorKey, onSelect = { colorKey = it })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isEmpty()) {
                        error = "Workspace name cannot be empty."
                        return@Button
                    }
                    onConfirm(trimmed, colorKey) { err ->
                        if (err != null) error = err else onDismiss()
                    }
                },
                modifier = Modifier.testTag("workspace_dialog_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceMembersSheet(
    workspace: WorkspaceSummary,
    members: List<WorkspaceMemberSummary>,
    allUsers: List<LocalUserSummary>,
    canManageMembers: Boolean,
    onAssignRole: (userId: Long, role: WorkspaceRole) -> Unit,
    onRemoveMember: (userId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val memberIds = remember(members) { members.mapTo(HashSet()) { it.userId } }
    val nonMembers = remember(allUsers, memberIds) { allUsers.filter { it.id !in memberIds } }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WorkspaceAccentDot(colorKey = workspace.accentColorKey, size = 12.dp)
                Column {
                    Text(
                        text = "${workspace.name} · Members",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (canManageMembers) {
                            "Assign Owner, Editor, or Viewer access for each local user."
                        } else {
                            "Only workspace Owners can change memberships."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                members.forEach { member ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                UserAvatarCircle(
                                    initials = member.displayName.take(2),
                                    colorKey = member.avatarColorKey,
                                    size = 34.dp,
                                )
                                Text(
                                    text = member.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                WorkspaceRoleBadge(role = member.role)
                                if (canManageMembers && members.size > 1) {
                                    IconButton(
                                        onClick = { onRemoveMember(member.userId) },
                                        modifier = Modifier.testTag("remove_member_${member.userId}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Remove ${member.displayName}",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                            if (canManageMembers) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    WorkspaceRole.entries.forEach { role ->
                                        FilterChip(
                                            selected = member.role == role,
                                            onClick = { onAssignRole(member.userId, role) },
                                            label = { Text(role.displayName) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (canManageMembers && nonMembers.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Add other local users",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    nonMembers.forEach { user ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                UserAvatarCircle(
                                    initials = user.initials,
                                    colorKey = user.avatarColorKey,
                                    size = 30.dp,
                                )
                                Text(
                                    text = user.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { onAssignRole(user.id, WorkspaceRole.EDITOR) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Add Editor")
                                }
                                TextButton(
                                    onClick = { onAssignRole(user.id, WorkspaceRole.VIEWER) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Add Viewer")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
