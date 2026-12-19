package com.example.ui.tutorials

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.export.PatchBenchmarkStrategyResult
import com.example.data.export.RepoAssetEncoding
import com.example.data.export.TutorialPatchBenchmarkReport
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialPatchBenchmarkDialog(
    isBenchmarking: Boolean,
    progressText: String,
    report: TutorialPatchBenchmarkReport?,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onApplyWinner: (RepoAssetEncoding) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val winner = report?.winningStrategy
    val maxBytes = remember(report) {
        report?.strategies?.maxOfOrNull { it.totalArchiveBytes }?.coerceAtLeast(1L) ?: 1L
    }

    AlertDialog(
        onDismissRequest = { if (!isBenchmarking) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Analytics,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("Patch Strategy Benchmark")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("patch_benchmark_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isBenchmarking) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = progressText.ifBlank { "Comparing all 4 encoding strategies…" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Measures compressed archive bytes, encode/decode ms & pixel SHA-256 integrity.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (report != null) {
                    // Winner summary banner
                    if (winner != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.58f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("benchmark_winner_banner"),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (winner.allVerified) {
                                            Icons.Filled.CheckCircle
                                        } else {
                                            Icons.Filled.Warning
                                        },
                                        contentDescription = if (winner.allVerified) "All pixels verified" else "Verification warning",
                                        tint = if (winner.allVerified) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Best: ${winner.strategy.label}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(Formatter.formatShortFileSize(context, winner.totalArchiveBytes))
                                        if (winner.strategy != RepoAssetEncoding.FULL_PNG) {
                                            val pct = String.format(Locale.US, "%.1f%%", winner.savingsPercentVsPng)
                                            append(" • ")
                                            append(if (winner.savedBytesVsPng >= 0L) "$pct smaller vs PNG" else "${pct.removePrefix("-")} larger vs PNG")
                                        } else {
                                            append(" • Baseline")
                                        }
                                        append(" • ${winner.verifiedStepCount}/${winner.totalStepCount} pixel-verified")
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "${report.totalSteps} step(s) • ${report.resolutionSummary} • SDK ${report.deviceSdkInt} • Keyframe every ${report.keyframeInterval}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    // 4 Strategy comparison cards
                    report.strategies.forEach { strategyResult ->
                        BenchmarkStrategyCard(
                            result = strategyResult,
                            isWinner = winner?.strategy == strategyResult.strategy,
                            maxBytes = maxBytes,
                        )
                    }

                    // Report export actions
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExportJson,
                            modifier = Modifier.testTag("benchmark_export_json_button"),
                        ) {
                            Icon(Icons.Filled.DataObject, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export JSON")
                        }
                        OutlinedButton(
                            onClick = onExportCsv,
                            modifier = Modifier.testTag("benchmark_export_csv_button"),
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export CSV")
                        }
                    }
                } else {
                    Text(
                        text = "No benchmark report yet. Select a tutorial with at least 2 slides and run the 4-way benchmark.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (!isBenchmarking && winner != null) {
                Button(
                    onClick = { onApplyWinner(winner.strategy) },
                    modifier = Modifier.testTag("benchmark_apply_winner_button"),
                ) {
                    Text("Use ${winner.strategy.shortLabel}")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBenchmarking,
                modifier = Modifier.testTag("benchmark_close_button"),
            ) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun BenchmarkStrategyCard(
    result: PatchBenchmarkStrategyResult,
    isWinner: Boolean,
    maxBytes: Long,
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    val fraction = (result.totalArchiveBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.03f, 1f)
    val barColor = when {
        !result.allVerified -> MaterialTheme.colorScheme.error
        isWinner -> MaterialTheme.colorScheme.primary
        result.strategy.usesPatches -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isWinner) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = if (isWinner) 1.5.dp else 1.dp,
            color = if (isWinner) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("benchmark_strategy_${result.strategy.name}"),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = result.strategy.label + if (isWinner) "  •  Best" else "",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isWinner) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = result.actualCodecLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = Formatter.formatShortFileSize(context, result.totalArchiveBytes),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                    )
                    val deltaText = if (result.strategy == RepoAssetEncoding.FULL_PNG) {
                        "Baseline"
                    } else {
                        val sign = if (result.savedBytesVsPng >= 0L) "-" else "+"
                        "$sign${String.format(Locale.US, "%.1f%%", kotlin.math.abs(result.savingsPercentVsPng))}"
                    }
                    Text(
                        text = deltaText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (result.savedBytesVsPng > 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            // Proportional horizontal bar
            Box(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                    drawRoundRect(
                        color = trackColor,
                        size = Size(size.width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    )
                    drawRoundRect(
                        color = barColor,
                        size = Size(size.width * fraction, size.height),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    )
                }
            }

            Text(
                text = "enc ${result.encodeTotalMs}ms • dec ${result.decodeTotalMs}ms • " +
                    "${result.keyframeCount} KF / ${result.patchCount} patch / ${result.totalFallbackCount} fb • " +
                    "${result.verifiedStepCount}/${result.totalStepCount} OK",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Expandable per-step toggle (48dp min touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded }
                    .padding(top = 2.dp)
                    .testTag("benchmark_expand_${result.strategy.name}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (expanded) "Hide per-step metrics" else "Show per-step metrics (${result.stepMetrics.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse step metrics" else "Expand step metrics",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    result.stepMetrics.forEach { m ->
                        val dirtyPct = String.format(Locale.US, "%.0f%%", m.dirtyPixelRatio * 100f)
                        val bboxPct = String.format(Locale.US, "%.0f%%", m.bboxAreaRatio * 100f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "#${m.stepIndex + 1} ${m.stepTitle.ifBlank { m.role.label }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${m.role.label} • diff $dirtyPct • bbox $bboxPct • ${m.encodeMs}/${m.decodeMs}ms",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = Formatter.formatShortFileSize(context, m.storedBytes.toLong()),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                )
                                Icon(
                                    imageVector = if (m.hashVerified) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                                    contentDescription = if (m.hashVerified) "Verified" else "Mismatch",
                                    tint = if (m.hashVerified) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
