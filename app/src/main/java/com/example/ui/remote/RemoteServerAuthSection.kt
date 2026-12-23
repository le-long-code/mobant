package com.example.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.GeneratedKeyPair
import com.example.data.remote.RemoteAuthMethod
import com.example.data.remote.RemoteProtocolMode
import com.example.data.remote.RemoteServerDraft
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemoteServerAuthSection(
    isEditingExisting: Boolean,
    hasExistingSecret: Boolean,
    draft: RemoteServerDraft,
    errors: Map<String, String>,
    availableAuthMethods: List<RemoteAuthMethod>,
    generatedKeyPair: GeneratedKeyPair?,
    onDraftChange: (RemoteServerDraft) -> Unit,
    onGenerateKey: (String) -> Unit,
    onImportKey: () -> Unit,
    onCopyPublicKey: (String) -> Unit,
    onShowPublicKeyQr: (GeneratedKeyPair) -> Unit,
) {
    Text("Authentication (Encrypted in Keystore)", style = MaterialTheme.typography.labelLarge)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        availableAuthMethods.forEach { method ->
            FilterChip(
                selected = draft.authMethod == method,
                onClick = { onDraftChange(draft.copy(authMethod = method)) },
                label = { Text(method.label) },
            )
        }
    }

    if (isEditingExisting && hasExistingSecret && draft.authMethod != RemoteAuthMethod.NONE) {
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
                onCheckedChange = { onDraftChange(draft.copy(keepExistingSecret = it)) },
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
                        onClick = onImportKey,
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
                                TextButton(onClick = { onCopyPublicKey(generatedKeyPair.openSshPublicKey) }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy Public Key")
                                }
                                TextButton(onClick = { onShowPublicKeyQr(generatedKeyPair) }) {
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
                    onValueChange = { onDraftChange(draft.copy(privateKeyPemInput = it)) },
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
                    onValueChange = { onDraftChange(draft.copy(keyPassphraseInput = it)) },
                    label = { Text("Key Passphrase (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RemoteAuthMethod.PASSWORD -> {
                OutlinedTextField(
                    value = draft.passwordInput,
                    onValueChange = { onDraftChange(draft.copy(passwordInput = it)) },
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
                    onValueChange = { onDraftChange(draft.copy(bearerTokenInput = it)) },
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
                    onValueChange = { onDraftChange(draft.copy(basicPasswordInput = it)) },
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
            onValueChange = { onDraftChange(draft.copy(bearerTokenInput = it)) },
            label = { Text("Optional HTTPS Bearer Token") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
