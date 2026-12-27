package com.example.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.session.ActiveSessionState
import com.example.core.session.LocalUserSummary
import com.example.core.session.WorkspaceAction
import com.example.core.session.WorkspaceMemberSummary
import com.example.core.session.WorkspaceRbacPolicy
import com.example.core.session.WorkspaceRole
import com.example.core.session.WorkspaceSummary
import com.example.data.remote.BiometricAuthHelper
import com.example.ui.viewmodel.MobantViewModel
import kotlinx.coroutines.flow.Flow

/**
 * Full-screen adaptive manager for local user profiles, PIN/biometric locks,
 * isolated workspaces, and Owner/Editor/Viewer RBAC memberships.
 */
@Composable
fun UsersAndWorkspacesScreen(
    session: ActiveSessionState,
    localUsers: List<LocalUserSummary>,
    allWorkspaces: List<WorkspaceSummary>,
    accessibleWorkspaces: List<WorkspaceSummary>,
    viewModel: MobantViewModel,
    onClose: () -> Unit,
    onRequestSwitchUser: (LocalUserSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onClose() }

    val context = LocalContext.current
    val canUseBiometric = remember(context) { BiometricAuthHelper.canAuthenticate(context) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateUserDialog by remember { mutableStateOf(false) }
    var lockEditingUser by remember { mutableStateOf<LocalUserSummary?>(null) }
    var showCreateWorkspaceDialog by remember { mutableStateOf(false) }
    var renamingWorkspace by remember { mutableStateOf<WorkspaceSummary?>(null) }
    var membersWorkspace by remember { mutableStateOf<WorkspaceSummary?>(null) }
    var deletingWorkspace by remember { mutableStateOf<WorkspaceSummary?>(null) }

    val displayedWorkspaces = remember(allWorkspaces, accessibleWorkspaces, session.activeUser?.isAdmin) {
        if (session.activeUser?.isAdmin == true) allWorkspaces else accessibleWorkspaces
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("users_and_workspaces_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 1080.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("users_workspaces_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.session_back_cd),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.session_switcher_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.session_switcher_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                LocalOnlyNoticeBanner(modifier = Modifier.fillMaxWidth())

                Text(
                    text = stringResource(R.string.session_role_separation_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isWide = maxWidth >= 840.dp
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            UsersPane(
                                session = session,
                                users = localUsers,
                                onCreateUser = { showCreateUserDialog = true },
                                onSwitchUser = onRequestSwitchUser,
                                onEditLock = { lockEditingUser = it },
                                onLockNow = { viewModel.lockSession() },
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                            )
                            WorkspacesPane(
                                session = session,
                                workspaces = displayedWorkspaces,
                                accessibleIds = remember(accessibleWorkspaces) {
                                    accessibleWorkspaces.mapTo(HashSet()) { it.id }
                                },
                                onCreateWorkspace = { showCreateWorkspaceDialog = true },
                                onSwitchWorkspace = { viewModel.switchWorkspace(it.id) },
                                onRenameWorkspace = { renamingWorkspace = it },
                                onManageMembers = { membersWorkspace = it },
                                onDeleteWorkspace = { deletingWorkspace = it },
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PrimaryTabRow(selectedTabIndex = selectedTab) {
                                Tab(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    text = { Text("${stringResource(R.string.session_tab_users)} (${localUsers.size})") },
                                    modifier = Modifier.testTag("session_tab_users"),
                                )
                                Tab(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    text = { Text("${stringResource(R.string.session_tab_workspaces)} (${displayedWorkspaces.size})") },
                                    modifier = Modifier.testTag("session_tab_workspaces"),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                if (selectedTab == 0) {
                                    UsersPane(
                                        session = session,
                                        users = localUsers,
                                        onCreateUser = { showCreateUserDialog = true },
                                        onSwitchUser = onRequestSwitchUser,
                                        onEditLock = { lockEditingUser = it },
                                        onLockNow = { viewModel.lockSession() },
                                    )
                                } else {
                                    WorkspacesPane(
                                        session = session,
                                        workspaces = displayedWorkspaces,
                                        accessibleIds = remember(accessibleWorkspaces) {
                                            accessibleWorkspaces.mapTo(HashSet()) { it.id }
                                        },
                                        onCreateWorkspace = { showCreateWorkspaceDialog = true },
                                        onSwitchWorkspace = { viewModel.switchWorkspace(it.id) },
                                        onRenameWorkspace = { renamingWorkspace = it },
                                        onManageMembers = { membersWorkspace = it },
                                        onDeleteWorkspace = { deletingWorkspace = it },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateUserDialog) {
        CreateLocalUserDialog(
            canUseBiometric = canUseBiometric,
            onCreate = { name, color, tier, pin, bio, autoLock, role, onError ->
                viewModel.createLocalUser(
                    displayName = name,
                    avatarColorKey = color,
                    defaultTier = tier,
                    pin = pin,
                    biometricEnabled = bio,
                    autoLockMinutes = autoLock,
                    grantDefaultWorkspaceRole = role,
                    onComplete = onError,
                )
            },
            onDismiss = { showCreateUserDialog = false },
        )
    }

    lockEditingUser?.let { target ->
        EditUserLockDialog(
            user = target,
            canUseBiometric = canUseBiometric,
            onSave = { newPin, bio, autoLock, onError ->
                viewModel.updateUserLock(target.id, newPin, bio, autoLock, onError)
            },
            onDismiss = { lockEditingUser = null },
        )
    }

    if (showCreateWorkspaceDialog) {
        WorkspaceMetadataDialog(
            title = stringResource(R.string.session_create_workspace),
            initialName = "",
            initialColorKey = "sky",
            confirmLabel = "Create",
            onConfirm = { name, color, onError ->
                viewModel.createWorkspace(name, color, switchImmediately = true, onComplete = onError)
            },
            onDismiss = { showCreateWorkspaceDialog = false },
        )
    }

    renamingWorkspace?.let { target ->
        WorkspaceMetadataDialog(
            title = "Edit Workspace",
            initialName = target.name,
            initialColorKey = target.accentColorKey,
            confirmLabel = "Save",
            onConfirm = { name, color, onError ->
                viewModel.renameWorkspace(target.id, name, color, onComplete = onError)
            },
            onDismiss = { renamingWorkspace = null },
        )
    }

    membersWorkspace?.let { target ->
        val membersFlow: Flow<List<WorkspaceMemberSummary>> = remember(target.id) {
            viewModel.observeWorkspaceMembers(target.id)
        }
        val members by membersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
        val canManage = WorkspaceRbacPolicy.isAllowed(target.role, WorkspaceAction.MANAGE_MEMBERS) ||
            session.activeUser?.isAdmin == true
        WorkspaceMembersSheet(
            workspace = target,
            members = members,
            allUsers = localUsers,
            canManageMembers = canManage,
            onAssignRole = { uid, role -> viewModel.assignMemberRole(target.id, uid, role) },
            onRemoveMember = { uid -> viewModel.removeMember(target.id, uid) },
            onDismiss = { membersWorkspace = null },
        )
    }

    deletingWorkspace?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingWorkspace = null },
            title = { Text("Delete ${target.name}?") },
            text = {
                Text("This permanently deletes this workspace's database rows, local folder files, and scoped credentials. This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteWorkspace(target)
                        deletingWorkspace = null
                    },
                    modifier = Modifier.testTag("confirm_delete_workspace_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingWorkspace = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsersPane(
    session: ActiveSessionState,
    users: List<LocalUserSummary>,
    onCreateUser: () -> Unit,
    onSwitchUser: (LocalUserSummary) -> Unit,
    onEditLock: (LocalUserSummary) -> Unit,
    onLockNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Local Users",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            FilledTonalButton(
                onClick = onCreateUser,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("create_user_button"),
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.session_create_user))
            }
        }

        users.forEach { user ->
            val isActive = user.id == session.activeUserId
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isActive) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("user_card_${user.id}"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        UserAvatarCircle(
                            initials = user.initials,
                            colorKey = user.avatarColorKey,
                            size = 42.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = user.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (user.isAdmin) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                    ) {
                                        Text(
                                            text = "Admin",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Default UI tier: ${user.roleDefaultTier.displayName} · " +
                                    if (user.hasPin) {
                                        if (user.autoLockMinutes > 0) "PIN (${user.autoLockMinutes}m auto-lock)" else "PIN enabled"
                                    } else {
                                        "No PIN"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Active user",
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isActive) {
                            AssistChip(
                                onClick = { onSwitchUser(user) },
                                leadingIcon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Switch") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("switch_user_chip_${user.id}"),
                            )
                        }
                        AssistChip(
                            onClick = { onEditLock(user) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (user.hasPin) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(if (user.hasPin) "Lock Settings" else "Set PIN") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("edit_lock_chip_${user.id}"),
                        )
                        if (isActive && (user.hasPin || user.biometricEnabled)) {
                            AssistChip(
                                onClick = onLockNow,
                                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(stringResource(R.string.session_lock_now_action)) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspacesPane(
    session: ActiveSessionState,
    workspaces: List<WorkspaceSummary>,
    accessibleIds: Set<Long>,
    onCreateWorkspace: () -> Unit,
    onSwitchWorkspace: (WorkspaceSummary) -> Unit,
    onRenameWorkspace: (WorkspaceSummary) -> Unit,
    onManageMembers: (WorkspaceSummary) -> Unit,
    onDeleteWorkspace: (WorkspaceSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Workspaces",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            FilledTonalButton(
                onClick = onCreateWorkspace,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("create_workspace_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.session_create_workspace))
            }
        }

        workspaces.forEach { ws ->
            val isActive = ws.id == session.activeWorkspaceId
            val isAccessible = ws.id in accessibleIds
            val canManage = WorkspaceRbacPolicy.isAllowed(ws.role, WorkspaceAction.MANAGE_WORKSPACE)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isActive) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workspace_card_${ws.id}"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        WorkspaceAccentDot(colorKey = ws.accentColorKey, size = 14.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ws.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildString {
                                    if (ws.isDefault) append("Default · ")
                                    append("${ws.memberCount} member(s)")
                                    append(" · /${ws.storageSubdir.ifBlank { "mobant_workspace" }}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        WorkspaceRoleBadge(role = ws.role)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isActive && isAccessible) {
                            AssistChip(
                                onClick = { onSwitchWorkspace(ws) },
                                leadingIcon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Open") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("open_workspace_chip_${ws.id}"),
                            )
                        }
                        AssistChip(
                            onClick = { onManageMembers(ws) },
                            leadingIcon = { Icon(Icons.Filled.Group, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Members") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("members_workspace_chip_${ws.id}"),
                        )
                        if (canManage) {
                            AssistChip(
                                onClick = { onRenameWorkspace(ws) },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Edit") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                            if (!ws.isDefault) {
                                AssistChip(
                                    onClick = { onDeleteWorkspace(ws) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text("Delete") },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("delete_workspace_chip_${ws.id}"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
