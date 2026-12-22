package com.example.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R

internal object TutorialCaptureNotifications {

    private const val REQ_OPEN_APP = 100
    private const val REQ_SNAP_NOW = 101
    private const val REQ_PAUSE_RESUME = 102
    private const val REQ_STOP = 103

    fun ensureNotificationChannel(
        context: Context,
        notificationManager: NotificationManager,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                TutorialCaptureService.CHANNEL_ID,
                context.getString(R.string.capture_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.capture_notification_channel_desc)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun startForegroundCompat(service: Service, notification: Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(
            service,
            TutorialCaptureService.NOTIFICATION_ID,
            notification,
            fgsType,
        )
    }

    fun buildNotification(
        context: Context,
        tutorialTitle: String,
        status: LiveCaptureStatus,
        capturedCount: Int,
        skippedCount: Int,
        autoPausedReason: String? = TutorialCaptureController.state.value.autoPausedReason,
    ): Notification {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            action = TutorialCaptureService.ACTION_OPEN_TUTORIALS_FROM_NOTIFICATION
            putExtra(TutorialCaptureService.EXTRA_OPEN_TUTORIALS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snapIntent = PendingIntent.getService(
            context,
            REQ_SNAP_NOW,
            Intent(context, TutorialCaptureService::class.java).apply {
                action = TutorialCaptureService.ACTION_SNAP_NOW
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseResumeIntent = PendingIntent.getService(
            context,
            REQ_PAUSE_RESUME,
            Intent(context, TutorialCaptureService::class.java).apply {
                action = TutorialCaptureService.ACTION_TOGGLE_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            context,
            REQ_STOP,
            Intent(context, TutorialCaptureService::class.java).apply {
                action = TutorialCaptureService.ACTION_STOP_CAPTURE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (status == LiveCaptureStatus.PAUSED) {
            "Paused: $tutorialTitle"
        } else {
            "Capturing: $tutorialTitle"
        }
        val contentText = autoPausedReason
            ?: "$capturedCount step(s) saved • $skippedCount skipped"
        val pauseResumeLabel = if (status == LiveCaptureStatus.PAUSED) {
            context.getString(R.string.capture_action_resume)
        } else {
            context.getString(R.string.capture_action_pause)
        }

        return NotificationCompat.Builder(context, TutorialCaptureService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tutorial_capture)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(R.string.capture_action_snap_now), snapIntent)
            .addAction(0, pauseResumeLabel, pauseResumeIntent)
            .addAction(0, context.getString(R.string.capture_action_stop), stopIntent)
            .build()
    }
}
