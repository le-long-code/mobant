package com.example.capture

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.example.MainActivity
import com.example.R

@RequiresApi(Build.VERSION_CODES.N)
class TutorialCaptureTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        syncTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val current = TutorialCaptureController.state.value
        if (current.isActive) {
            TutorialCaptureController.sendStop(applicationContext)
            syncTileState()
            return
        }

        val launchAction = {
            TutorialCaptureController.requestStartFromTile()
            val intent = Intent(this, MainActivity::class.java).apply {
                action = ACTION_TILE_LAUNCH_CAPTURE
                putExtra(EXTRA_START_LIVE_CAPTURE, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    REQ_TILE_LAUNCH,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }

        if (isLocked) {
            unlockAndRun { launchAction() }
        } else {
            launchAction()
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val captureState = TutorialCaptureController.state.value
        tile.label = getString(R.string.qs_tile_tutorial_capture)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_qs_tutorial_capture)

        when (captureState.status) {
            LiveCaptureStatus.CAPTURING -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "${captureState.capturedCount} steps • Live"
                }
            }
            LiveCaptureStatus.PAUSED -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "${captureState.capturedCount} steps • Paused"
                }
            }
            LiveCaptureStatus.IDLE -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Start capture"
                }
            }
        }
        tile.contentDescription = "${tile.label}: ${if (captureState.isActive) "Active" else "Inactive"}"
        tile.updateTile()
    }

    companion object {
        const val ACTION_TILE_LAUNCH_CAPTURE = "com.example.capture.TILE_LAUNCH_CAPTURE"
        const val EXTRA_START_LIVE_CAPTURE = "extra_start_live_capture"
        private const val REQ_TILE_LAUNCH = 201
    }
}
