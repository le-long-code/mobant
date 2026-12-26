package com.example.ui.tutorials

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R

enum class SlideshowOverlayMode {
    FREE_ZONES,
    SPOTLIGHT,
    NONE,
    ;

    fun next(): SlideshowOverlayMode = when (this) {
        FREE_ZONES -> SPOTLIGHT
        SPOTLIGHT -> NONE
        NONE -> FREE_ZONES
    }
}

@Composable
internal fun SlideshowEmptyState(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onClose)
    Surface(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F16))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("slideshow_player_root"),
        color = Color(0xFF0A0F16),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.slideshow_no_active_slides), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.slideshow_no_active_slides_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.72f),
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onClose,
                modifier = Modifier.testTag("slideshow_close_button"),
            ) {
                Text(stringResource(R.string.slideshow_close))
            }
        }
    }
}

@Composable
internal fun SlideshowImmersiveEffect(
    activity: Activity?,
    isFullscreen: Boolean,
    keepAwake: Boolean,
) {
    // Keep display awake during fullscreen presentation or hands-free auto-play,
    // and hide system bars when in immersive fullscreen mode. Always restore on dispose.
    DisposableEffect(activity, isFullscreen, keepAwake) {
        val window = activity?.window
        if (window != null) {
            if (keepAwake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullscreen) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window ?: return@onDispose
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.getInsetsController(w, w.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

internal fun handleSlideshowKeyEvent(
    keyEvent: KeyEvent,
    overviewOpen: Boolean,
    isZoomed: Boolean,
    isFullscreen: Boolean,
    slideCount: Int,
    onDismissOverview: () -> Unit,
    onResetZoom: () -> Unit,
    onExitFullscreen: () -> Unit,
    onClose: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleOverview: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onJumpFirst: () -> Unit,
    onJumpLast: () -> Unit,
    onToggleAutoPlay: () -> Unit,
    onToggleSpotlight: () -> Unit,
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    isEditingFreeZones: Boolean = false,
    onExitEditFreeZones: () -> Unit = {},
    onUndoZone: () -> Unit = {},
    onRedoZone: () -> Unit = {},
    onNudgeZone: (dx: Float, dy: Float) -> Unit = { _, _ -> },
): Boolean {
    if (keyEvent.type != KeyEventType.KeyDown) return false
    if (isEditingFreeZones && !overviewOpen) {
        if (keyEvent.isCtrlPressed && keyEvent.key == Key.Z) {
            if (keyEvent.isShiftPressed) onRedoZone() else onUndoZone()
            return true
        }
        if (keyEvent.isCtrlPressed && keyEvent.key == Key.Y) {
            onRedoZone()
            return true
        }
        val step = if (keyEvent.isShiftPressed) 0.05f else 0.01f
        when (keyEvent.key) {
            Key.DirectionLeft -> {
                onNudgeZone(-step, 0f)
                return true
            }
            Key.DirectionRight -> {
                onNudgeZone(step, 0f)
                return true
            }
            Key.DirectionUp -> {
                onNudgeZone(0f, -step)
                return true
            }
            Key.DirectionDown -> {
                onNudgeZone(0f, step)
                return true
            }
            else -> Unit
        }
    }
    return when (keyEvent.key) {
        Key.Escape -> {
            when {
                overviewOpen -> onDismissOverview()
                isZoomed -> onResetZoom()
                isEditingFreeZones -> onExitEditFreeZones()
                isFullscreen -> onExitFullscreen()
                else -> onClose()
            }
            true
        }
        Key.F -> {
            onToggleFullscreen()
            true
        }
        Key.G, Key.O -> {
            onToggleOverview()
            true
        }
        Key.DirectionRight, Key.Spacebar, Key.Enter, Key.PageDown -> {
            if (!overviewOpen) {
                onNext()
                true
            } else {
                false
            }
        }
        Key.DirectionLeft, Key.PageUp -> {
            if (!overviewOpen) {
                onPrev()
                true
            } else {
                false
            }
        }
        Key.MoveHome -> {
            if (!overviewOpen) {
                onJumpFirst()
                true
            } else {
                false
            }
        }
        Key.MoveEnd -> {
            if (!overviewOpen) {
                onJumpLast()
                true
            } else {
                false
            }
        }
        Key.P -> {
            if (!overviewOpen && slideCount > 1) {
                onToggleAutoPlay()
                true
            } else {
                false
            }
        }
        Key.S -> {
            onToggleSpotlight()
            true
        }
        Key.Equals, Key.Plus, Key.NumPadAdd -> {
            if (!overviewOpen) {
                onZoomIn()
                true
            } else {
                false
            }
        }
        Key.Minus, Key.NumPadSubtract -> {
            if (!overviewOpen) {
                onZoomOut()
                true
            } else {
                false
            }
        }
        Key.R, Key.Z, Key.Zero -> {
            onResetZoom()
            true
        }
        else -> false
    }
}

internal tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
