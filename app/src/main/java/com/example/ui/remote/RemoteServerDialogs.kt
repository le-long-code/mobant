package com.example.ui.remote

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RemoteServerEntity
import com.example.data.remote.GeneratedKeyPair
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteTransferProgress
import com.example.data.remote.SshKeyGenerator
import com.example.data.remote.TofuPromptState
import com.example.data.remote.TofuStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning

@Composable
fun PublicKeyQrDialog(
    keyPair: GeneratedKeyPair,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val qrBitmap = remember(keyPair.openSshPublicKey) {
        SshKeyGenerator.renderQrBitmap(keyPair.openSshPublicKey, sizePx = 512)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ed25519 Public Key") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .background(Color.White, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR code for OpenSSH public key",
                            modifier = Modifier.size(200.dp),
                        )
                    }
                }
                Text(
                    text = keyPair.fingerprintSha256,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = keyPair.openSshPublicKey,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            Button(onClick = { clipboard.setText(AnnotatedString(keyPair.openSshPublicKey)) }) {
                Text("Copy Key")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun TofuHostKeyDialog(
    prompt: TofuPromptState,
    onTrustAndPin: () -> Unit,
    onCancel: () -> Unit,
) {
    val isMismatch = prompt.status == TofuStatus.MISMATCH
    var confirmRotate by remember(prompt) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = if (isMismatch) Icons.Filled.Warning else Icons.Filled.Security,
                contentDescription = null,
                tint = if (isMismatch) StatusError else StatusWarning,
            )
        },
        title = {
            Text(
                text = if (isMismatch) "Host Key Changed!" else "Verify New SSH Host",
                color = if (isMismatch) StatusError else MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isMismatch) {
                        "WARNING: ${prompt.incoming.hostPortKey} presented a different host key than the one pinned on this tablet. This can indicate server reinstallation or an interception attempt."
                    } else {
                        "First time connecting to ${prompt.incoming.hostPortKey}. Confirm this fingerprint matches your server before pinning it."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (isMismatch) StatusError else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Incoming (${prompt.incoming.algorithm})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = prompt.incoming.fingerprintSha256,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        )
                        if (isMismatch && prompt.pinnedFingerprint != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Previously Pinned (${prompt.pinnedAlgorithm ?: "ssh"})",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusError,
                            )
                            Text(
                                text = prompt.pinnedFingerprint,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            )
                        }
                    }
                }
                if (isMismatch) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = confirmRotate,
                            onCheckedChange = { confirmRotate = it },
                            modifier = Modifier.testTag("tofu_confirm_rotate_checkbox"),
                        )
                        Text(
                            text = "I verified this server legitimately rotated its SSH host key.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onTrustAndPin,
                enabled = !isMismatch || confirmRotate,
                colors = if (isMismatch) {
                    ButtonDefaults.buttonColors(containerColor = StatusError)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.testTag("tofu_trust_pin_button"),
            ) {
                Text(if (isMismatch) "Rotate & Trust Key" else "Trust & Pin")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("tofu_cancel_button")) {
                Text("Cancel")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SendToServerDialog(
    request: SendToServerRequest,
    servers: List<RemoteServerEntity>,
    transferProgress: RemoteTransferProgress?,
    isSending: Boolean,
    errorMessage: String?,
    onSend: (RemoteServerEntity, useHttps: Boolean, remoteDirOrPath: String, useMultipart: Boolean) -> Unit,
    onAddServerRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var selectedServerId by remember(servers) { mutableStateOf(servers.firstOrNull()?.id) }
    val selectedServer = servers.firstOrNull { it.id == selectedServerId }
    val mode = selectedServer?.let { RemoteProtocolMode.fromStored(it.protocolMode) }

    var useHttps by remember(selectedServer?.id) {
        mutableStateOf(mode == RemoteProtocolMode.HTTPS)
    }
    var targetPath by remember(selectedServer?.id, useHttps) {
        mutableStateOf(
            if (useHttps) "/upload" else (selectedServer?.baseRemotePath ?: "/"),
        )
    }
    var useMultipart by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.CloudUpload, contentDescription = null) },
        title = { Text("Send to Remote Server") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(request.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${Formatter.formatShortFileSize(context, request.sizeBytes)} • ${request.mimeType}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (servers.isEmpty()) {
                    Text(
                        "No remote servers configured yet. Add an SSH/SFTP or HTTPS server to publish artifacts directly from MOBANT.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = onAddServerRequested) {
                        Text("Open Remote Servers")
                    }
                } else {
                    Text("Target Server", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        servers.forEach { server ->
                            FilterChip(
                                selected = server.id == selectedServerId,
                                onClick = { selectedServerId = server.id },
                                label = { Text(server.name) },
                            )
                        }
                    }

                    if (mode == RemoteProtocolMode.COMBINED) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useHttps,
                                onClick = { useHttps = false },
                                label = { Text("SFTP") },
                            )
                            FilterChip(
                                selected = useHttps,
                                onClick = { useHttps = true },
                                label = { Text("HTTPS") },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = targetPath,
                        onValueChange = { targetPath = it },
                        label = { Text(if (useHttps) "Upload Endpoint Path" else "Remote Destination Folder") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("send_server_path_input"),
                    )

                    if (useHttps) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = useMultipart,
                                onClick = { useMultipart = true },
                                label = { Text("Multipart POST") },
                            )
                            FilterChip(
                                selected = !useMultipart,
                                onClick = { useMultipart = false },
                                label = { Text("Raw PUT") },
                            )
                        }
                    }
                }

                if (isSending && transferProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { transferProgress.fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "${Formatter.formatShortFileSize(context, transferProgress.bytesTransferred)} / ${Formatter.formatShortFileSize(context, transferProgress.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = StatusError)
                }
            }
        },
        confirmButton = {
            if (selectedServer != null) {
                Button(
                    onClick = { onSend(selectedServer, useHttps, targetPath, useMultipart) },
                    enabled = !isSending,
                    modifier = Modifier.testTag("send_server_confirm_button"),
                ) {
                    Text(if (isSending) "Sending..." else "Send Now")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isSending) "Cancel" else "Close")
            }
        },
    )
}
