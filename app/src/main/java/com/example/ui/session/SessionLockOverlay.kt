package com.example.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.session.LocalUserSummary

/**
 * Full-screen PIN / biometric session lock gate.
 * Blocks hardware Back bypass while the session remains locked.
 */
@Composable
fun SessionLockOverlay(
    activeUser: LocalUserSummary,
    canUseBiometric: Boolean,
    hasOtherUsers: Boolean,
    onUnlockWithPin: (pin: String, onError: (String?) -> Unit) -> Unit,
    onBiometricUnlockRequested: () -> Unit,
    onOpenSwitchUser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Prevent dismissing the lock gate via Back button.
    BackHandler(enabled = true) {}

    var pin by remember(activeUser.id) { mutableStateOf("") }
    var errorMessage by remember(activeUser.id) { mutableStateOf<String?>(null) }

    val trySubmitPin: () -> Unit = {
        if (pin.length in 4..8) {
            onUnlockWithPin(pin) { err ->
                if (err != null) {
                    errorMessage = err
                    pin = ""
                } else {
                    errorMessage = null
                    pin = ""
                }
            }
        } else {
            errorMessage = "Enter 4 to 8 digits."
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("session_lock_overlay"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    UserAvatarCircle(
                        initials = activeUser.initials,
                        colorKey = activeUser.avatarColorKey,
                        size = 56.dp,
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.session_lock_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.session_lock_subtitle, activeUser.displayName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // Masked PIN indicator dots
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(24.dp),
                    ) {
                        val dotCount = pin.length.coerceAtLeast(4).coerceAtMost(8)
                        for (i in 0 until dotCount) {
                            val filled = i < pin.length
                            Box(
                                modifier = Modifier
                                    .size(if (filled) 14.dp else 12.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (filled) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                            )
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("session_lock_error"),
                        )
                    }

                    // Numeric Keypad (>= 48dp touch targets)
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                row.forEach { digit ->
                                    KeypadDigitButton(
                                        digit = digit,
                                        onClick = {
                                            if (pin.length < 8) {
                                                pin += digit
                                                errorMessage = null
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    pin = ""
                                    errorMessage = null
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .size(width = 76.dp, height = 56.dp)
                                    .testTag("lock_key_clear"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = stringResource(R.string.session_lock_clear_cd),
                                )
                            }
                            KeypadDigitButton(
                                digit = "0",
                                onClick = {
                                    if (pin.length < 8) {
                                        pin += "0"
                                        errorMessage = null
                                    }
                                },
                            )
                            FilledTonalButton(
                                onClick = {
                                    if (pin.isNotEmpty()) {
                                        pin = pin.dropLast(1)
                                        errorMessage = null
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .size(width = 76.dp, height = 56.dp)
                                    .testTag("lock_key_backspace"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = stringResource(R.string.session_lock_backspace_cd),
                                )
                            }
                        }
                    }

                    Button(
                        onClick = trySubmitPin,
                        enabled = pin.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("lock_unlock_button"),
                    ) {
                        Text("Unlock")
                    }

                    if (canUseBiometric && activeUser.biometricEnabled) {
                        OutlinedButton(
                            onClick = onBiometricUnlockRequested,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("lock_biometric_button"),
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.session_lock_biometric_button))
                        }
                    }

                    if (hasOtherUsers) {
                        TextButton(
                            onClick = onOpenSwitchUser,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("lock_switch_user_button"),
                        ) {
                            Icon(Icons.Filled.SwitchAccount, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.session_lock_switch_user))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .size(width = 76.dp, height = 56.dp)
            .testTag("lock_key_$digit"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
