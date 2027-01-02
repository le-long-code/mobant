package com.example.ui.papihost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Focused dialogs for PapiHost v1.8.1 Project Doc Index viewer and allowlisted
 * read-only GitHub public repo manifest/file reader.
 */
@Composable
internal fun PapiHostV181Dialogs(
    hubState: PapiHostHubUiState,
    controller: PapiHostHubController,
) {
    // Project Doc detail dialog
    hubState.selectedProjectDoc?.let { doc ->
        AlertDialog(
            onDismissRequest = controller::clearSelectedProjectDoc,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(doc.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = controller::clearSelectedProjectDoc) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.papihost_close_detail_cd))
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!doc.untrustedNotice.isNullOrBlank()) {
                        Text(doc.untrustedNotice, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    val verifyTag = when (doc.sha256Verified) {
                        true -> "SHA-256 verified"
                        false -> "SHA-256 mismatch"
                        null -> "unverified"
                    }
                    Text(
                        text = "${doc.projectName} · ${doc.docType} · ${doc.visibility} · v${doc.version} · $verifyTag",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = doc.content.ifBlank { doc.summary.ifBlank { doc.logicalPath } },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                if (doc.content.isNotBlank()) {
                    Button(
                        onClick = { controller.saveProjectDocToWorkspace(doc) },
                        modifier = Modifier.testTag("papihost_save_project_doc_button"),
                    ) {
                        Text(stringResource(R.string.papihost_save_workspace))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = controller::clearSelectedProjectDoc) {
                    Text("Close")
                }
            },
        )
    }

    // GitHub manifest & docs_index dialog
    hubState.githubManifest?.let { manifest ->
        AlertDialog(
            onDismissRequest = controller::clearGithubManifest,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${manifest.owner}/${manifest.repo}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = controller::clearGithubManifest) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.papihost_close_detail_cd))
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!manifest.untrustedNotice.isNullOrBlank()) {
                        Text(manifest.untrustedNotice, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    Text(
                        text = "ref: ${manifest.ref.ifBlank { "default" }} · cache: ${manifest.cacheStatus.ifBlank { "n/a" }} · #${manifest.sha256.take(8)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (manifest.summary.isNotBlank()) {
                        Text(manifest.summary, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
                        onClick = { controller.openGithubReadme(manifest.owner, manifest.repo) },
                        modifier = Modifier.testTag("papihost_github_open_readme_button"),
                    ) {
                        Text(stringResource(R.string.papihost_open_readme))
                    }
                    if (manifest.docsIndex.isNotEmpty()) {
                        Text("Indexed Docs (${manifest.docsIndex.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        manifest.docsIndex.forEach { entry ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        controller.openGithubDoc(
                                            owner = manifest.owner,
                                            repo = manifest.repo,
                                            path = entry.path,
                                            expectedSha256 = entry.sha256.takeIf(String::isNotBlank),
                                        )
                                    },
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(entry.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = "${entry.path}${if (entry.sha256.isNotBlank()) " · #${entry.sha256.take(8)}" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (hubState.githubTree.isNotEmpty()) {
                        Text("docs/ (${hubState.githubTree.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        hubState.githubTree.filter { it.type == "blob" }.take(20).forEach { entry ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        controller.openGithubDoc(
                                            owner = manifest.owner,
                                            repo = manifest.repo,
                                            path = entry.path,
                                        )
                                    },
                            ) {
                                Text(entry.path, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = controller::clearGithubManifest) {
                    Text("Close")
                }
            },
        )
    }

    // GitHub read-only file dialog
    hubState.selectedGithubFile?.let { file ->
        AlertDialog(
            onDismissRequest = controller::clearSelectedGithubFile,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(file.path, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = controller::clearSelectedGithubFile) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.papihost_close_detail_cd))
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!file.untrustedNotice.isNullOrBlank()) {
                        Text(file.untrustedNotice, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    val verifyTag = when (file.sha256Verified) {
                        true -> "SHA-256 verified"
                        false -> "SHA-256 mismatch"
                        null -> "unpinned"
                    }
                    Text(
                        text = "${file.owner}/${file.repo} · $verifyTag · cache: ${file.cacheStatus.ifBlank { "n/a" }} · redacted: ${file.redactionsApplied}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(file.content, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                if (file.content.isNotBlank()) {
                    Button(
                        onClick = { controller.saveGithubFileToWorkspace(file) },
                        modifier = Modifier.testTag("papihost_save_github_file_button"),
                    ) {
                        Text(stringResource(R.string.papihost_save_workspace))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = controller::clearSelectedGithubFile) {
                    Text("Close")
                }
            },
        )
    }
}
