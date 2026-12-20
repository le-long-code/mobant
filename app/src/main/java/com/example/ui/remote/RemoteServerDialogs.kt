package com.example.ui.remote

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RemoteServerEntity
import com.example.data.remote.GeneratedKeyPair
import com.example.data.remote.RemoteAuthMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteServerDraft
import com.example.data.remote.RemoteTransferProgress
import com.example.data.remote.RemoteValidationAndSecurity
import com.example.data.remote.SshKeyGenerator
import com.example.data.remote.TofuPromptState
import com.example.data.remote.TofuStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerEditorDialog(
    initialServer: RemoteServerEntity?,
    hasExistingSecret: Boolean,
    generatedKeyPair: GeneratedKeyPair?,
    onGenerateKey: (String) -> Unit,
    onClearGeneratedKey: () -> Unit,
    onSave: (RemoteServerDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var draft by remember(initialServer?.id) {
        if (initialServer == null) {
            mutableStateOf(RemoteServerDraft())
        } else {
            mutableStateOf(
                RemoteServerDraft(
                    existingId = initialServer.id,
                    existingSecretAlias = initialServer.secretKeyAlias,
                    name = initialServer.name,
                    host = initialServer.host,
                    sshPortText = initialServer.sshPort.toString(),
                    protocolMode = RemoteProtocolMode.fromStored(initialServer.protocolMode),
                    username = initialServer.username,
                    authMethod = RemoteAuthMethod.fromStored(initialServer.authMethod),
                    baseRemotePath = initialServer.baseRemotePath,
                    httpsBaseUrl = initialServer.httpsBaseUrl,
                    allowCleartextHttp = initialServer.allowCleartextHttp,
                    requireBiometric = initialServer.requireBiometric,
                    isPinned = initialServer.isPinned,
                    keepExistingSecret = hasExistingSecret,
                ),
            )
        }
    }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showQrForKey by remember { mutableStateOf<GeneratedKeyPair?>(null) }

    LaunchedEffect(generatedKeyPair) {
        if (generatedKeyPair != null) {
            draft = draft.copy(
                authMethod = RemoteAuthMethod.SSH_KEY,
                privateKeyPemInput = generatedKeyPair.privateKeyPem,
                keepExistingSecret = false,
            )
        }
    }

    val keyFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val pem = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!pem.isNullOrBlank()) {
                draft = draft.copy(
                    authMethod = RemoteAuthMethod.SSH_KEY,
                    privateKeyPemInput = pem.trim(),
                    keepExistingSecret = false,
                )
            }
        }
    }

    val availableAuthMethods = remember(draft.protocolMode) {
        when (draft.protocolMode) {
            RemoteProtocolMode.SSH_SFTP -> listOf(RemoteAuthMethod.SSH_KEY, RemoteAuthMethod.PASSWORD)
            RemoteProtocolMode.HTTPS -> listOf(
                RemoteAuthMethod.BEARER_TOKEN,
                RemoteAuthMethod.BASIC_AUTH,
                RemoteAuthMethod.NONE,
            )
            RemoteProtocolMode.COMBINED -> listOf(
                RemoteAuthMethod.SSH_KEY,
                RemoteAuthMethod.PASSWORD,
                RemoteAuthMethod.BEARER_TOKEN,
                RemoteAuthMethod.NONE,
            )
        }
    }

    AlertDialog(
        onDismissRequest = {
            onClearGeneratedKey()
            onDismiss()
        },
        title = {
            Text(
                text = if (initialServer == null) "Add Remote Server" else "Edit ${initialServer.name}",
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { draft = draft.copy(name = it) },
                    label = { Text("Server Name") },
                    placeholder = { Text("e.g., Prod VPS or Homelab NAS") },
                    singleLine = true,
                    isError = errors.containsKey("name"),
                    supportingText = errors["name"]?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth().testTag("remote_form_name"),
                )

                Text("Protocols", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RemoteProtocolMode.entries.forEach { mode ->
                        FilterChip(
                            selected = draft.protocolMode == mode,
                            onClick = {
                                val nextAuth = when {
                                    mode == RemoteProtocolMode.HTTPS &&
                                        draft.authMethod in listOf(RemoteAuthMethod.SSH_KEY, RemoteAuthMethod.PASSWORD) ->
                                        RemoteAuthMethod.BEARER_TOKEN
                                    mode == RemoteProtocolMode.SSH_SFTP &&
                                        draft.authMethod !in listOf(RemoteAuthMethod.SSH_KEY, RemoteAuthMethod.PASSWORD) ->
                                        RemoteAuthMethod.SSH_KEY
                                    else -> draft.authMethod
                                }
                                draft = draft.copy(protocolMode = mode, authMethod = nextAuth)
                            },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("remote_mode_${mode.name.lowercase()}"),
                        )
                    }
                }

                if (draft.protocolMode.supportsSsh) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = draft.host,
                            onValueChange = { draft = draft.copy(host = it) },
                            label = { Text("Host / IP") },
                            placeholder = { Text("server.example.com") },
                            singleLine = true,
                            isError = errors.containsKey("host"),
                            supportingText = errors["host"]?.let { { Text(it) } },
                            modifier = Modifier.weight(1f).testTag("remote_form_host"),
                        )
                        OutlinedTextField(
                            value = draft.sshPortText,
                            onValueChange = { draft = draft.copy(sshPortText = it.filter(Char::isDigit).take(5)) },
                            label = { Text("Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = errors.containsKey("sshPort"),
                            modifier = Modifier.width(92.dp).testTag("remote_form_port"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = draft.username,
                            onValueChange = { draft = draft.copy(username = it) },
                            label = { Text("Username") },
                            placeholder = { Text("ubuntu") },
                            singleLine = true,
                            isError = errors.containsKey("username"),
                            supportingText = errors["username"]?.let { { Text(it) } },
                            modifier = Modifier.weight(1f).testTag("remote_form_username"),
                        )
                        OutlinedTextField(
                            value = draft.baseRemotePath,
                            onValueChange = { draft = draft.copy(baseRemotePath = it) },
                            label = { Text("Base Path") },
                            placeholder = { Text("/home/ubuntu") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("remote_form_base_path"),
                        )
                    }
                }

                if (draft.protocolMode.supportsHttps) {
                    OutlinedTextField(
                        value = draft.httpsBaseUrl,
                        onValueChange = { draft = draft.copy(httpsBaseUrl = it) },
                        label = { Text("HTTPS Base URL") },
                        placeholder = { Text("https://api.example.com") },
                        singleLine = true,
                        isError = errors.containsKey("httpsBaseUrl"),
                        supportingText = errors["httpsBaseUrl"]?.let { { Text(it) } },
                        modifier = Modifier.fillMaxWidth().testTag("remote_form_https_url"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = draft.allowCleartextHttp,
                            onCheckedChange = { draft = draft.copy(allowCleartextHttp = it) },
                        )
                        Text(
                            text = "Allow cleartext http:// (trusted LAN only)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!draft.protocolMode.supportsSsh && draft.authMethod == RemoteAuthMethod.BASIC_AUTH) {
                        OutlinedTextField(
                            value = draft.username,
                            onValueChange = { draft = draft.copy(username = it) },
                            label = { Text("Basic Auth Username") },
                            singleLine = true,
                            isError = errors.containsKey("username"),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                HorizontalDivider()
                Text("Authentication (Encrypted in Keystore)", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    availableAuthMethods.forEach { method ->
                        FilterChip(
                            selected = draft.authMethod == method,
                            onClick = { draft = draft.copy(authMethod = method) },
                            label = { Text(method.label) },
                        )
                    }
                }

                if (initialServer != null && hasExistingSecret && draft.authMethod != RemoteAuthMethod.NONE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Keep saved encrypted credential",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = draft.keepExistingSecret,
                            onCheckedChange = { draft = draft.copy(keepExistingSecret = it) },
                        )
                    }
                }

                if (!draft.keepExistingSecret) {
                    when (draft.authMethod) {
                        RemoteAuthMethod.SSH_KEY -> {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onGenerateKey(draft.name.ifBlank { "mobant-tablet" }) },
                                    modifier = Modifier.testTag("remote_generate_key_button"),
                                ) {
                                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Generate Ed25519")
                                }
                                OutlinedButton(
                                    onClick = { keyFilePicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.testTag("remote_import_key_button"),
                                ) {
                                    Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Import Key")
                                }
                            }
                            if (generatedKeyPair != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "Public key — add to ~/.ssh/authorized_keys",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = generatedKeyPair.openSshPublicKey,
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                onClick = { clipboard.setText(AnnotatedString(generatedKeyPair.openSshPublicKey)) },
                                            ) {
                                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Copy Public Key")
                                            }
                                            TextButton(onClick = { showQrForKey = generatedKeyPair }) {
                                                Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Show QR")
                                            }
                                        }
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = draft.privateKeyPemInput,
                                onValueChange = { draft = draft.copy(privateKeyPemInput = it) },
                                label = { Text("Private Key (PEM / OpenSSH)") },
                                minLines = 3,
                                maxLines = 5,
                                isError = errors.containsKey("secret"),
                                supportingText = errors["secret"]?.let { { Text(it) } },
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                modifier = Modifier.fillMaxWidth().testTag("remote_form_private_key"),
                            )
                            OutlinedTextField(
                                value = draft.keyPassphraseInput,
                                onValueChange = { draft = draft.copy(keyPassphraseInput = it) },
                                label = { Text("Key Passphrase (optional)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        RemoteAuthMethod.PASSWORD -> {
                            OutlinedTextField(
                                value = draft.passwordInput,
                                onValueChange = { draft = draft.copy(passwordInput = it) },
                                label = { Text("SSH Password") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                isError = errors.containsKey("secret"),
                                supportingText = errors["secret"]?.let { { Text(it) } },
                                modifier = Modifier.fillMaxWidth().testTag("remote_form_password"),
                            )
                        }
                        RemoteAuthMethod.BEARER_TOKEN -> {
                            OutlinedTextField(
                                value = draft.bearerTokenInput,
                                onValueChange = { draft = draft.copy(bearerTokenInput = it) },
                                label = { Text("Bearer / API Token") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                isError = errors.containsKey("secret"),
                                supportingText = errors["secret"]?.let { { Text(it) } },
                                modifier = Modifier.fillMaxWidth().testTag("remote_form_token"),
                            )
                        }
                        RemoteAuthMethod.BASIC_AUTH -> {
                            OutlinedTextField(
                                value = draft.basicPasswordInput,
                                onValueChange = { draft = draft.copy(basicPasswordInput = it) },
                                label = { Text("Basic Auth Password") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                isError = errors.containsKey("secret"),
                                supportingText = errors["secret"]?.let { { Text(it) } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        RemoteAuthMethod.NONE -> Unit
                    }
                }

                // Combined servers can also optionally store a bearer token for HTTPS endpoints
                if (draft.protocolMode == RemoteProtocolMode.COMBINED &&
                    draft.authMethod in listOf(RemoteAuthMethod.SSH_KEY, RemoteAuthMethod.PASSWORD) &&
                    !draft.keepExistingSecret
                ) {
                    OutlinedTextField(
                        value = draft.bearerTokenInput,
                        onValueChange = { draft = draft.copy(bearerTokenInput = it) },
                        label = { Text("Optional HTTPS Bearer Token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text("Require Biometric Unlock", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Uses fingerprint or device PIN before connecting",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = draft.requireBiometric,
                        onCheckedChange = { draft = draft.copy(requireBiometric = it) },
                        modifier = Modifier.testTag("remote_form_biometric_switch"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = RemoteValidationAndSecurity.validateServerDraft(draft)
                    if (result.isValid) {
                        errors = emptyMap()
                        onSave(draft)
                    } else {
                        errors = result.errors
                    }
                },
                modifier = Modifier.testTag("remote_save_server_button"),
            ) {
                Text(if (initialServer == null) "Save Server" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onClearGeneratedKey()
                    onDismiss()
                },
            ) {
                Text("Cancel")
            }
        },
    )

    showQrForKey?.let { kp ->
        PublicKeyQrDialog(keyPair = kp, onDismiss = { showQrForKey = null })
    }
}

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
