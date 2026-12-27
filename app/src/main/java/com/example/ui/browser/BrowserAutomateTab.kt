package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.AutoActionType
import com.example.data.browser.AutoConsoleLevel
import com.example.data.browser.AutoElementRef
import com.example.data.browser.AutoStep
import com.example.data.browser.AutoStepStatus
import com.example.data.browser.BrowserAutomationUtils
import com.example.data.browser.ConsoleLogEntry
import com.example.data.browser.NetworkLogEntry
import com.example.data.browser.PageHealthAudit

private enum class AutoSubTab(val label: String) {
    SNAPSHOT("Snapshot"),
    FLOW("Flow"),
    LOGS("Logs"),
}

@Composable
internal fun AutomateTabContent(
    state: BrowserUiState,
    onRequestSnapshot: () -> Unit,
    onRequestAudit: () -> Unit,
    onRequestSomCapture: () -> Unit,
    onRequestCaptureBaseline: () -> Unit,
    onRequestDiffBaseline: () -> Unit,
    onRequestOcrAudit: () -> Unit,
    onHighlightRef: (String) -> Unit,
    onQuickAction: (AutoActionType, String, String) -> Unit,
    onAddStep: (AutoActionType, String, String) -> Unit,
    onRemoveStep: (String) -> Unit,
    onClearSteps: () -> Unit,
    onResetStepStatuses: () -> Unit,
    onRunAllSteps: () -> Unit,
    onRunSingleStep: (String) -> Unit,
    onStopFlow: () -> Unit,
    onApprovePendingStep: () -> Unit,
    onCancelPendingStep: () -> Unit,
    onToggleSafeMode: () -> Unit,
    onExportTrace: () -> Unit,
    onClearLogs: () -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
) {
    var activeSubTab by remember { mutableStateOf(AutoSubTab.SNAPSHOT) }
    var fillTargetEl by remember { mutableStateOf<AutoElementRef?>(null) }
    var fillAddToFlowOnly by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            AutoSubTab.entries.forEachIndexed { index, subTab ->
                val badge = when (subTab) {
                    AutoSubTab.SNAPSHOT -> state.autoSnapshot?.elements?.size ?: 0
                    AutoSubTab.FLOW -> state.autoSteps.size
                    AutoSubTab.LOGS -> state.autoConsoleLogs.count { it.level == AutoConsoleLevel.ERROR }
                }
                SegmentedButton(
                    selected = activeSubTab == subTab,
                    onClick = { activeSubTab = subTab },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = AutoSubTab.entries.size),
                    label = {
                        Text(
                            text = if (badge > 0) "${subTab.label} ($badge)" else subTab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.testTag("browser_auto_subtab_${subTab.name.lowercase()}"),
                )
            }
        }

        if (state.isAutoBusy || state.isAutoRunningFlow) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        when (activeSubTab) {
            AutoSubTab.SNAPSHOT -> AutoSnapshotSection(
                state = state,
                onRequestSnapshot = onRequestSnapshot,
                onRequestAudit = onRequestAudit,
                onRequestSomCapture = onRequestSomCapture,
                onRequestCaptureBaseline = onRequestCaptureBaseline,
                onRequestDiffBaseline = onRequestDiffBaseline,
                onRequestOcrAudit = onRequestOcrAudit,
                onHighlightRef = onHighlightRef,
                onQuickClick = { el -> onQuickAction(AutoActionType.CLICK, el.refId, "") },
                onQuickFill = { el ->
                    fillAddToFlowOnly = false
                    fillTargetEl = el
                },
                onAddClickStep = { el ->
                    onAddStep(AutoActionType.CLICK, el.refId, "")
                    activeSubTab = AutoSubTab.FLOW
                },
                onAddFillStep = { el ->
                    fillAddToFlowOnly = true
                    fillTargetEl = el
                },
                onCopyText = onCopyText,
            )

            AutoSubTab.FLOW -> AutoFlowSection(
                state = state,
                onToggleSafeMode = onToggleSafeMode,
                onAddStep = onAddStep,
                onRemoveStep = onRemoveStep,
                onClearSteps = onClearSteps,
                onResetStepStatuses = onResetStepStatuses,
                onRunAllSteps = onRunAllSteps,
                onRunSingleStep = onRunSingleStep,
                onStopFlow = onStopFlow,
                onApprovePendingStep = onApprovePendingStep,
                onCancelPendingStep = onCancelPendingStep,
                onExportTrace = onExportTrace,
            )

            AutoSubTab.LOGS -> AutoLogsSection(
                consoleLogs = state.autoConsoleLogs,
                networkLogs = state.autoNetworkLogs,
                lastNetworkActivityEpochMs = state.lastNetworkActivityEpochMs,
                onClearLogs = onClearLogs,
                onCopyText = onCopyText,
            )
        }
    }

    fillTargetEl?.let { el ->
        var textInput by remember(el.refId) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { fillTargetEl = null },
            title = { Text(if (fillAddToFlowOnly) "Add Fill Step (${el.refId})" else "Fill ${el.refId}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs)) {
                    Text(
                        text = el.summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { textInput = it },
                        label = { Text(if (el.isPassword) "Value (redacted in traces)" else "Value to enter") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("browser_auto_fill_dialog_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        fillTargetEl = null
                        if (fillAddToFlowOnly) {
                            onAddStep(AutoActionType.FILL, el.refId, textInput)
                            activeSubTab = AutoSubTab.FLOW
                        } else {
                            onQuickAction(AutoActionType.FILL, el.refId, textInput)
                        }
                    },
                    modifier = Modifier.testTag("browser_auto_fill_dialog_confirm"),
                ) {
                    Text(if (fillAddToFlowOnly) "Add Step" else "Fill")
                }
            },
            dismissButton = {
                TextButton(onClick = { fillTargetEl = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun AutoSnapshotSection(
    state: BrowserUiState,
    onRequestSnapshot: () -> Unit,
    onRequestAudit: () -> Unit,
    onRequestSomCapture: () -> Unit,
    onRequestCaptureBaseline: () -> Unit,
    onRequestDiffBaseline: () -> Unit,
    onRequestOcrAudit: () -> Unit,
    onHighlightRef: (String) -> Unit,
    onQuickClick: (AutoElementRef) -> Unit,
    onQuickFill: (AutoElementRef) -> Unit,
    onAddClickStep: (AutoElementRef) -> Unit,
    onAddFillStep: (AutoElementRef) -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
) {
    var visibleOnly by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    val snapshot = state.autoSnapshot

    Column(modifier = Modifier.fillMaxSize()) {
        // Primary controls
        Row(
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            Button(
                onClick = onRequestSnapshot,
                enabled = !state.isAutoBusy,
                modifier = Modifier
                    .weight(1f)
                    .testTag("browser_auto_snapshot_button"),
            ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Snapshot", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onRequestSomCapture,
                enabled = !state.isAutoBusy && snapshot != null,
                modifier = Modifier.testTag("browser_auto_som_button"),
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("SoM PNG", maxLines = 1)
            }
        }

        // Screen analysis chips
        Row(
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.md),
        ) {
            OutlinedButton(
                onClick = onRequestAudit,
                enabled = !state.isAutoBusy,
                modifier = Modifier.testTag("browser_auto_audit_button"),
            ) {
                Icon(Icons.Filled.HealthAndSafety, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Audit")
            }
            OutlinedButton(
                onClick = onRequestCaptureBaseline,
                enabled = !state.isAutoBusy,
                modifier = Modifier.testTag("browser_auto_baseline_button"),
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.hasAutoBaseline) "Reset Base" else "Baseline")
            }
            OutlinedButton(
                onClick = onRequestDiffBaseline,
                enabled = !state.isAutoBusy && state.hasAutoBaseline,
                modifier = Modifier.testTag("browser_auto_diff_button"),
            ) {
                Icon(Icons.Filled.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Diff")
            }
            OutlinedButton(
                onClick = onRequestOcrAudit,
                enabled = !state.isAutoBusy,
                modifier = Modifier.testTag("browser_auto_ocr_button"),
            ) {
                Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("OCR/PII")
            }
            if (snapshot != null) {
                OutlinedButton(
                    onClick = {
                        onCopyText(
                            BrowserAutomationUtils.formatSnapshotAsText(snapshot),
                            "Copied ${snapshot.elements.size} DOM refs.",
                        )
                    },
                    modifier = Modifier.testTag("browser_auto_copy_snapshot_button"),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Tree")
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = MobantSpacing.xs)
                .testTag("browser_auto_snapshot_list"),
            verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
        ) {
            state.autoAudit?.let { audit ->
                item(key = "auto_audit_card") {
                    PageAuditSummaryCard(audit)
                }
            }

            state.autoDiffReport?.let { diff ->
                item(key = "auto_diff_card") {
                    val extended = LocalMobantExtendedColors.current
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (diff.hasChanged) extended.warning.copy(alpha = 0.14f) else extended.success.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MobantSpacing.md),
                    ) {
                        Column(modifier = Modifier.padding(MobantSpacing.sm)) {
                            Text(
                                text = "Visual Diff vs ${diff.baselineLabel}",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = "${diff.changedRegionCountLabel} • dHash distance: ${diff.hammingDistance}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.autoOcrReport?.let { ocr ->
                item(key = "auto_ocr_card") {
                    val extended = LocalMobantExtendedColors.current
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (ocr.sensitiveCount > 0) extended.warning.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MobantSpacing.md),
                    ) {
                        Column(modifier = Modifier.padding(MobantSpacing.sm)) {
                            Text(
                                text = "OCR & PII Scan",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            val cats = if (ocr.sensitiveCategories.isNotEmpty()) {
                                " (${ocr.sensitiveCategories.joinToString(", ")})"
                            } else {
                                ""
                            }
                            Text(
                                text = "${ocr.lineCount} text lines • ${ocr.textCharCount} chars • ${ocr.sensitiveCount} sensitive hit(s)$cats",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.autoDomDiff?.let { domDiff ->
                if (domDiff.addedRefs.isNotEmpty() || domDiff.removedRefs.isNotEmpty()) {
                    item(key = "auto_dom_diff_card") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MobantSpacing.md),
                        ) {
                            Text(
                                text = "DOM diff: +${domDiff.addedRefs.size} added, -${domDiff.removedRefs.size} removed, ${domDiff.unchangedCount} unchanged",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = MobantSpacing.sm, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            if (snapshot == null) {
                item(key = "auto_empty") {
                    EmptyPanelMessage(
                        icon = Icons.Filled.AutoFixHigh,
                        title = "Analyze & automate this page",
                        subtitle = "Tap Snapshot to build a Playwright-style interactive DOM tree (e1, e2…), then highlight, click, fill, capture Set-of-Mark PNGs, run health audits, or export JSON traces.",
                    )
                }
                return@LazyColumn
            }

            item(key = "auto_filters") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier.padding(horizontal = MobantSpacing.md),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Filter refs, roles, labels…") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("browser_auto_search_input"),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = visibleOnly,
                            onClick = { visibleOnly = !visibleOnly },
                            label = { Text("In viewport (${snapshot.visibleCount})") },
                        )
                        if (snapshot.skippedCrossOriginFrames > 0) {
                            Text(
                                text = "${snapshot.skippedCrossOriginFrames} x-origin skipped",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            val q = searchQuery.trim().lowercase()
            val filtered = snapshot.elements.filter { el ->
                val matchesVis = !visibleOnly || el.isInViewport
                val matchesQ = q.isEmpty() ||
                    el.refId.lowercase().contains(q) ||
                    el.role.lowercase().contains(q) ||
                    el.name.lowercase().contains(q) ||
                    el.cssSelector.lowercase().contains(q)
                matchesVis && matchesQ
            }

            items(filtered, key = { it.refId }) { el ->
                AutoElementCard(
                    el = el,
                    onHighlight = { onHighlightRef(el.refId) },
                    onClick = { onQuickClick(el) },
                    onFill = { onQuickFill(el) },
                    onAddClickStep = { onAddClickStep(el) },
                    onAddFillStep = { onAddFillStep(el) },
                    onCopyLocator = {
                        onCopyText(el.preferredLocator, "Copied locator for ${el.refId}.")
                    },
                )
            }

            item { Spacer(Modifier.height(MobantSpacing.lg)) }
        }
    }
}

@Composable
private fun PageAuditSummaryCard(audit: PageHealthAudit) {
    val extended = LocalMobantExtendedColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (audit.totalIssues > 0) extended.warning.copy(alpha = 0.14f) else extended.success.copy(alpha = 0.14f),
        border = BorderStroke(
            1.dp,
            if (audit.totalIssues > 0) extended.warning.copy(alpha = 0.4f) else extended.success.copy(alpha = 0.4f),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md),
    ) {
        Column(
            modifier = Modifier.padding(MobantSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Page Health Audit • ${audit.totalIssues} issue(s)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Broken imgs: ${audit.brokenImageCount} • Missing alt: ${audit.missingAltCount} • Unlabeled inputs: ${audit.unlabeledInputCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Empty buttons/links: ${audit.emptyInteractiveCount} • Overflow X: ${audit.horizontalOverflowPx}px • JS errors: ${audit.pageErrorCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AutoElementCard(
    el: AutoElementRef,
    onHighlight: () -> Unit,
    onClick: () -> Unit,
    onFill: () -> Unit,
    onAddClickStep: () -> Unit,
    onAddFillStep: () -> Unit,
    onCopyLocator: () -> Unit,
) {
    val isEditable = el.role == "textbox" || el.role == "searchbox" || el.role == "combobox"
    val extended = LocalMobantExtendedColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md),
    ) {
        Column(
            modifier = Modifier.padding(start = MobantSpacing.sm, end = 4.dp, top = 6.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MobantPillShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = el.refId,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = el.role,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (el.isSensitiveTarget) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = "Sensitive control",
                        tint = extended.warning,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = el.name.ifBlank { el.placeholder.ifBlank { "<${el.tagName}>" } },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = el.preferredLocator,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onHighlight) {
                    Icon(Icons.Filled.FilterCenterFocus, contentDescription = "Highlight ${el.refId}", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onClick) {
                    Icon(Icons.Filled.TouchApp, contentDescription = "Click ${el.refId}", modifier = Modifier.size(18.dp))
                }
                if (isEditable) {
                    TextButton(onClick = onFill) { Text("Fill") }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { if (isEditable) onAddFillStep() else onAddClickStep() }) {
                    Icon(Icons.Filled.PlaylistAdd, contentDescription = "Add ${el.refId} to flow", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onCopyLocator) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy locator", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AutoFlowSection(
    state: BrowserUiState,
    onToggleSafeMode: () -> Unit,
    onAddStep: (AutoActionType, String, String) -> Unit,
    onRemoveStep: (String) -> Unit,
    onClearSteps: () -> Unit,
    onResetStepStatuses: () -> Unit,
    onRunAllSteps: () -> Unit,
    onRunSingleStep: (String) -> Unit,
    onStopFlow: () -> Unit,
    onApprovePendingStep: () -> Unit,
    onCancelPendingStep: () -> Unit,
    onExportTrace: () -> Unit,
) {
    var quickInput by remember { mutableStateOf("") }
    val pendingConfirmStep = remember(state.pendingConfirmStepId, state.autoSteps) {
        state.autoSteps.firstOrNull { it.id == state.pendingConfirmStepId }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            if (state.isAutoRunningFlow) {
                Button(
                    onClick = onStopFlow,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("browser_auto_stop_flow_button"),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            } else {
                Button(
                    onClick = onRunAllSteps,
                    enabled = state.autoSteps.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("browser_auto_run_flow_button"),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run Flow (${state.autoSteps.size})")
                }
            }
            OutlinedButton(
                onClick = onExportTrace,
                modifier = Modifier.testTag("browser_auto_export_trace_button"),
            ) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Trace")
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.md),
        ) {
            FilterChip(
                selected = state.autoSafeModeEnabled,
                onClick = onToggleSafeMode,
                leadingIcon = { Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (state.autoSafeModeEnabled) "Safe Mode ON" else "Safe Mode OFF") },
                modifier = Modifier.testTag("browser_auto_safe_mode_chip"),
            )
            if (state.autoSteps.isNotEmpty()) {
                TextButton(onClick = onResetStepStatuses) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset")
                }
                TextButton(onClick = onClearSteps) {
                    Text("Clear")
                }
            }
        }

        if (pendingConfirmStep != null) {
            val extended = LocalMobantExtendedColors.current
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = extended.warning.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, extended.warning),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
            ) {
                Column(
                    modifier = Modifier.padding(MobantSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                ) {
                    Text(
                        text = "Approve sensitive step?",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "${pendingConfirmStep.action.label}: ${pendingConfirmStep.targetLabel}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs)) {
                        Button(onClick = onApprovePendingStep) { Text("Approve & Run") }
                        OutlinedButton(onClick = onCancelPendingStep) { Text("Cancel") }
                    }
                }
            }
        }

        // Quick step builder
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            Column(
                modifier = Modifier.padding(MobantSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            ) {
                OutlinedTextField(
                    value = quickInput,
                    onValueChange = { quickInput = it },
                    placeholder = { Text("URL or text to wait for…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (quickInput.isNotBlank()) {
                                onAddStep(AutoActionType.NAVIGATE, "", quickInput.trim())
                                quickInput = ""
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Go To")
                    }
                    FilledTonalButton(
                        onClick = {
                            if (quickInput.isNotBlank()) {
                                onAddStep(AutoActionType.WAIT_TEXT, "", quickInput.trim())
                                quickInput = ""
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("Wait Text")
                    }
                    OutlinedButton(onClick = { onAddStep(AutoActionType.RELOAD, "", "") }) { Text("+ Reload") }
                    OutlinedButton(onClick = { onAddStep(AutoActionType.BACK, "", "") }) { Text("+ Back") }
                }
            }
        }

        if (state.autoSteps.isEmpty()) {
            EmptyPanelMessage(
                icon = Icons.Filled.PlayArrow,
                title = "No automation steps yet",
                subtitle = "Add steps from the Snapshot tab (+ button on any element) or add a Go To / Wait Text step above.",
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("browser_auto_flow_list"),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            ) {
                items(state.autoSteps, key = { it.id }) { step ->
                    AutoStepCard(
                        step = step,
                        isRunningAny = state.isAutoRunningFlow,
                        onRunOne = { onRunSingleStep(step.id) },
                        onRemove = { onRemoveStep(step.id) },
                    )
                }
                item { Spacer(Modifier.height(MobantSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun AutoStepCard(
    step: AutoStep,
    isRunningAny: Boolean,
    onRunOne: () -> Unit,
    onRemove: () -> Unit,
) {
    val extended = LocalMobantExtendedColors.current
    val badgeColor = when (step.status) {
        AutoStepStatus.PASS -> extended.success
        AutoStepStatus.FAIL -> extended.error
        AutoStepStatus.PAUSED -> extended.warning
        AutoStepStatus.RUNNING -> MaterialTheme.colorScheme.primary
        AutoStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = MobantSpacing.sm, top = 4.dp, bottom = 4.dp, end = 2.dp),
        ) {
            Icon(
                imageVector = when (step.status) {
                    AutoStepStatus.PASS -> Icons.Filled.CheckCircle
                    AutoStepStatus.FAIL -> Icons.Filled.ErrorOutline
                    AutoStepStatus.PAUSED -> Icons.Filled.Warning
                    else -> Icons.Filled.PlayArrow
                },
                contentDescription = step.status.label,
                tint = badgeColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(MobantSpacing.xs))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${step.action.label}: ${step.targetLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val valPart = when {
                    step.isPasswordValue -> "Value: ••••"
                    step.action == AutoActionType.FILL && step.value.isNotBlank() -> "Value: ${step.value}"
                    else -> ""
                }
                val meta = listOf(step.status.label, valPart, step.lastMessage).filter { it.isNotBlank() }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRunOne, enabled = !isRunningAny) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Run step", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove step", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AutoLogsSection(
    consoleLogs: List<ConsoleLogEntry>,
    networkLogs: List<NetworkLogEntry>,
    lastNetworkActivityEpochMs: Long,
    onClearLogs: () -> Unit,
    onCopyText: (text: String, notice: String) -> Unit,
) {
    var showNetwork by remember { mutableStateOf(false) }
    val extended = LocalMobantExtendedColors.current
    val idleMs = if (lastNetworkActivityEpochMs > 0L) (System.currentTimeMillis() - lastNetworkActivityEpochMs).coerceAtLeast(0L) else -1L
    val idleLabel = when {
        idleMs < 0L -> "No requests yet"
        idleMs >= 1500L -> "Network idle"
        else -> "Active"
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
        ) {
            FilterChip(
                selected = !showNetwork,
                onClick = { showNetwork = false },
                label = { Text("Console (${consoleLogs.size})") },
            )
            FilterChip(
                selected = showNetwork,
                onClick = { showNetwork = true },
                label = { Text("Network (${networkLogs.size})") },
            )
            Spacer(Modifier.weight(1f))
            if (consoleLogs.isNotEmpty() || networkLogs.isNotEmpty()) {
                TextButton(onClick = onClearLogs) { Text("Clear") }
            }
        }

        Text(
            text = "Status: $idleLabel",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MobantSpacing.md, vertical = 2.dp),
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

        if (!showNetwork) {
            if (consoleLogs.isEmpty()) {
                EmptyPanelMessage(
                    icon = Icons.Filled.Terminal,
                    title = "No console messages",
                    subtitle = "Errors, warnings, and logs emitted by the active page appear here live.",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(consoleLogs, key = { it.id }) { log ->
                        val tint = when (log.level) {
                            AutoConsoleLevel.ERROR -> extended.error
                            AutoConsoleLevel.WARN -> extended.warning
                            AutoConsoleLevel.LOG -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MobantSpacing.md),
                        ) {
                            Column(modifier = Modifier.padding(MobantSpacing.xs)) {
                                Text(
                                    text = "${log.level.label} • ${log.source.ifBlank { "page" }}:${log.lineNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (networkLogs.isEmpty()) {
                EmptyPanelMessage(
                    icon = Icons.Filled.Terminal,
                    title = "No network requests captured",
                    subtitle = "Requests loaded by the active WebView tab appear here passively without slowing page loading.",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(networkLogs, key = { it.id }) { req ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MobantSpacing.md),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = MobantSpacing.xs, top = 4.dp, bottom = 4.dp, end = 2.dp),
                            ) {
                                Surface(
                                    shape = MobantPillShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = req.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = req.host,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = req.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onCopyText(req.url, "Copied request URL.") }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy URL", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
