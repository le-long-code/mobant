package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun GuideDocsMiniAppScreen(
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current

    val tabs = listOf(
        "Tablet APK Install" to Icons.Filled.Android,
        "User Guide" to Icons.Filled.MenuBook,
        "Developer Guide" to Icons.Filled.Code,
        "AI Agent Spec" to Icons.Filled.SmartToy,
        "AI Cost Analysis" to Icons.Filled.AttachMoney,
    )

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 12.dp,
        ) {
            tabs.forEachIndexed { index, (title, icon) ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1) },
                    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("docs_tab_$index"),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (selectedTab) {
                0 -> TabletApkInstallGuideSection(onCopy = { clipboard.setText(AnnotatedString(it)) })
                1 -> UserGuideSection()
                2 -> DeveloperGuideSection()
                3 -> AgentContractSection()
                else -> CostAnalysisSection()
            }
        }
    }
}

@Composable
private fun TabletApkInstallGuideSection(onCopy: (String) -> Unit) {
    DocSectionCard(
        title = "1. Get the MOBANT APK from Google AI Studio (Tablet Workflow)",
        bullets = listOf(
            "Push to GitHub (Recommended for Tablets): Sync MOBANT via Google AI Studio's GitHub panel. The included .github/workflows/build-apk.yml workflow automatically compiles app-debug.apk in the cloud.",
            "Download on Tablet: Open your GitHub repo -> Actions -> latest run -> download 'mobant-debug-apk' and unzip app-debug.apk.",
            "Publish Panel: Use Google AI Studio's Publish panel for Google Play Internal Testing tracks (where supported).",
            "Missing Toolbar Menu on Tablet? Enable 'Desktop site' in your tablet browser to reveal Download ZIP and Install on Device (WebUSB).",
        ),
    )

    DocSectionCard(
        title = "2. Sideload app-debug.apk on Your Tablet",
        bullets = listOf(
            "Tap app-debug.apk in Android Files. If prompted about unknown apps, tap Settings -> Allow from this source -> go back -> Install.",
            "Optional local build if you exported ZIP or cloned via git:",
        ),
    )

    CodeSnippetCard(
        code = "./gradlew :app:assembleDebug\nadb install -r app/build/outputs/apk/debug/app-debug.apk",
        onCopy = { onCopy("./gradlew :app:assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk") },
    )

    DocSectionCard(
        title = "3. Android 17+ Tablet Behavior Checklist",
        bullets = listOf(
            "No locked portrait orientation: Rotate your tablet freely or run MOBANT in split-screen / desktop windowing.",
            "No broad storage prompts: MOBANT uses Scoped Workspace + SAF Folder Picker + Photo Picker.",
            "Repository reference: Full Markdown guide lives at docs/USER_GUIDE.md.",
        ),
    )
}

@Composable
private fun UserGuideSection() {
    DocSectionCard(
        title = "Camera & QR Mini-App",
        bullets = listOf(
            "Photo Mode: Captures full JPEG images straight into the selected Workspace folder.",
            "Video Mode: Records MP4 clips via CameraX VideoCapture; toggle Microphone Audio only when needed.",
            "QR Scan Mode: Decodes QR/DataMatrix/Aztec payloads completely offline and saves structured mobant.qr.v1 JSON files.",
            "Cross-App Handoff: Tap 'Open in Files' or the Latest Artifact pill to inspect, edit, or share immediately.",
        ),
    )

    DocSectionCard(
        title = "File Manager Mini-App",
        bullets = listOf(
            "Workspace Tab: Browse /captures, /qr_scans, /notes, /imports, or create custom project folders.",
            "Tablet Folders (SAF) Tab: Tap 'Mount Tablet Folder' to pin Downloads, Documents, or SD/USB folders persistently.",
            "Inline Inspector: View images, launch videos, edit Markdown/JSON/Text inline, rename, delete, or export via FileProvider.",
            "Capture Here: Jump from any File Manager folder straight into Camera pre-targeted to that folder.",
        ),
    )
}

@Composable
private fun DeveloperGuideSection() {
    DocSectionCard(
        title = "Architecture & Android 17+ (API 37) Compliance",
        bullets = listOf(
            "Adaptive UI: NavigationSuiteScaffold + BoxWithConstraints List-Detail panes respond seamlessly to Android 17+ unrestricted resizability.",
            "CameraX LifecycleCameraController: Handles sensor-to-display rotation and aspect ratios automatically in multi-window tablets.",
            "Persistence: Room + KSP indexes workspace artifacts, SAF tree URIs, and cross-app handoff events; DataStore stores user preferences.",
            "Adding Mini-Apps: Register a new MiniAppId + MiniAppDescriptor in MiniAppRegistry and add a route in MobantApp.",
            "Full documentation: See docs/DEVELOPER_GUIDE.md in the repository.",
        ),
    )
}

@Composable
private fun AgentContractSection() {
    DocSectionCard(
        title = "AI Agent Native Specification (docs/AGENTS.md)",
        bullets = listOf(
            "App Identity: MOBANT (applicationId com.aistudio.mobant.k7vpxm, namespace com.example).",
            "Inter-Mini-App Protocol: All cross-app jumps must flow through MobantViewModel handoff methods and log HandoffEventEntity.",
            "Storage Invariant: Never request MANAGE_EXTERNAL_STORAGE or READ_MEDIA_*; always use WorkspaceStorageEngine, SafFolderManager, or PickVisualMedia.",
            "Future AI Studio Integration: Firebase AI Logic (Firebase.ai) can plug directly into WorkspaceArtifactEntity text/image inputs as a new GEMINI mini-app.",
        ),
    )
}

@Composable
private fun CostAnalysisSection() {
    DocSectionCard(
        title = "Annual AI Cost Estimation (300 Active Days/Yr)",
        bullets = listOf(
            "Current On-Device Baseline (CameraX + ZXing QR + File Manager): $0 / year.",
            "Firebase AI Logic SDK + App Check: $0 platform markup (pay only for underlying Gemini tokens).",
            "Solo Operator (15 AI ops/day = 4,500/yr): $0/yr on AI Studio Free Tier, ~$4.29/yr on Flash-Lite, ~$11.60-$23.19/yr on Flash, ~$34.32/yr on Pro.",
            "5-User Team (100 AI ops/day = 30,000/yr): ~$28.33/yr on Flash-Lite, ~$76.47-$152.93/yr on Flash, ~$226.56/yr on Pro.",
            "25-User Field Team (500 AI ops/day = 150,000/yr): ~$141.63/yr on Flash-Lite, ~$382-$765/yr on Flash, ~$1,133/yr on Pro.",
        ),
    )

    DocSectionCard(
        title = "Token Optimization & Provider Best Practices",
        bullets = listOf(
            "Downscale upload copies of CameraX photos to <=768x768 (258 tokens/tile) while keeping full resolution locally.",
            "Route routine tagging/OCR to Flash-Lite and reserve Pro for complex multi-artifact reasoning.",
            "Enable Firebase App Check to block unauthorized API abuse and cap token spend.",
            "Full breakdown & Vertex AI vs Developer API comparison: See docs/COST_ANALYSIS.md.",
        ),
    )
}

@Composable
private fun DocSectionCard(
    title: String,
    bullets: List<String>,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            bullets.forEach { bullet ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Text(bullet, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CodeSnippetCard(
    code: String,
    onCopy: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            )
            OutlinedButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Command")
            }
        }
    }
}
