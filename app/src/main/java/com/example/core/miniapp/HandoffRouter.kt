package com.example.core.miniapp

/**
 * Centralized mediator that routes typed [HandoffAction] commands between mini-apps
 * and records handoff audit events in a single place instead of duplicating log calls.
 */
class HandoffRouter(
    private val navigateTo: (MiniAppId) -> Unit,
    private val logHandoff: (from: String, to: String, actionLabel: String, artifactName: String) -> Unit,
    private val displayNameFor: (MiniAppId) -> String = { id ->
        MiniAppRegistry.moduleFor(id).descriptor?.title ?: id.route
    },
    private val onOpenArtifactInFiles: (HandoffAction.OpenArtifactInFiles) -> Unit = {},
    private val onCaptureIntoFolder: (HandoffAction.CaptureIntoFolder) -> Unit = {},
    private val onEditImage: (HandoffAction.EditImageInEditor) -> Unit = {},
    private val onEditPdf: (HandoffAction.EditPdfInEditor) -> Unit = {},
    private val onInspectPdf: (HandoffAction.InspectPdfInEditor) -> Unit = {},
    private val onEditText: (HandoffAction.EditTextInEditor) -> Unit = {},
    private val onSendToRemoteServer: (HandoffAction.SendToRemoteServer) -> Unit = {},
    private val onSendToMcpTool: (HandoffAction.SendToMcpTool) -> Unit = {},
    private val onOpenUrlInBrowser: (HandoffAction.OpenUrlInBrowser) -> Unit = {},
) {
    /**
     * Dispatches [action] from [source], logs the audit event centrally, and navigates if required.
     */
    fun dispatch(
        source: MiniAppId,
        action: HandoffAction,
        overrideSourceLabel: String? = null,
    ) {
        val fromLabel = overrideSourceLabel?.takeIf { it.isNotBlank() } ?: displayNameFor(source)
        val target = action.targetMiniApp
        val toLabel = displayNameFor(target)

        when (action) {
            is HandoffAction.OpenArtifactInFiles -> onOpenArtifactInFiles(action)
            is HandoffAction.CaptureIntoFolder -> onCaptureIntoFolder(action)
            is HandoffAction.EditImageInEditor -> onEditImage(action)
            is HandoffAction.EditPdfInEditor -> onEditPdf(action)
            is HandoffAction.InspectPdfInEditor -> onInspectPdf(action)
            is HandoffAction.EditTextInEditor -> onEditText(action)
            is HandoffAction.SendToRemoteServer -> onSendToRemoteServer(action)
            is HandoffAction.SendToMcpTool -> onSendToMcpTool(action)
            is HandoffAction.OpenUrlInBrowser -> onOpenUrlInBrowser(action)
        }

        if (action.shouldLog) {
            logHandoff(fromLabel, toLabel, action.actionLabel, action.artifactName)
        }
        if (action.shouldNavigate) {
            navigateTo(target)
        }
    }

    /**
     * Convenience helper for logging a handoff when an external callback performs the target launch.
     */
    fun recordEvent(
        from: String,
        to: MiniAppId,
        actionLabel: String,
        artifactName: String,
    ) {
        logHandoff(from, displayNameFor(to), actionLabel, artifactName)
    }
}
