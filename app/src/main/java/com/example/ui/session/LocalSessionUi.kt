package com.example.ui.session

import androidx.compose.runtime.compositionLocalOf
import com.example.core.session.ActiveSessionState

/**
 * Ambient UI callbacks allowing any shell header, drawer, or settings card
 * to display the active session and open the switcher sheet or manager screen.
 */
data class SessionUiHost(
    val session: ActiveSessionState = ActiveSessionState(),
    val onOpenSwitcherSheet: () -> Unit = {},
    val onOpenUsersAndWorkspaces: () -> Unit = {},
    val onLockNow: () -> Unit = {},
)

val LocalSessionUiHost = compositionLocalOf { SessionUiHost() }
