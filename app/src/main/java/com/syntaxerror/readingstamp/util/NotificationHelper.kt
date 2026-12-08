package com.syntaxerror.readingstamp.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.syntaxerror.readingstamp.MainActivity
import com.syntaxerror.readingstamp.R

/** 리딩 리마인더 알림과 녹음 중 알림. */
object NotificationHelper {

    const val CHANNEL_ID = "reading_reminder"
    const val NOTIFICATION_ID = 4101

    /** 녹음 서비스가 녹음하는 동안 띄우는 알림. 소리 없이(IMPORTANCE_LOW) 시간만 보인다. */
    const val RECORDING_CHANNEL_ID = "recording"
    const val RECORDING_NOTIFICATION_ID = 4201

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_description)
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showReminder(context: Context) {
        if (!canPostNotifications(context)) return
        createChannel(context)

        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(context.getString(R.string.notification_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.notification_body)))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    fun createRecordingChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            RECORDING_CHANNEL_ID,
            context.getString(R.string.recording_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.recording_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 녹음 중 알림. 제목은 "또박리딩 녹음 중 · mm:ss"이고, 일시정지면 "일시정지됨", 9분이 넘었으면 "1분 남았어요"를 덧붙인다.
     * 누르면 앱을 연다.
     */
    fun recordingNotification(
        context: Context,
        elapsedSec: Long,
        paused: Boolean,
        warning: Boolean
    ): Notification {
        createRecordingChannel(context)
        val contentIntent = PendingIntent.getActivity(
            context,
            RECORDING_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val status = when {
            paused -> context.getString(R.string.recording_notification_paused)
            warning -> context.getString(R.string.recording_notification_one_minute_left)
            else -> null
        }
        return NotificationCompat.Builder(context, RECORDING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.recording_notification_title, minutesSeconds(elapsedSec)))
            .setContentText(status)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    // 125 -> "02:05". 기기 언어와 상관없이 ASCII 숫자다.
    private fun minutesSeconds(totalSec: Long): String {
        val safe = totalSec.coerceAtLeast(0L)
        val minutes = (safe / 60).toString().padStart(2, '0')
        val seconds = (safe % 60).toString().padStart(2, '0')
        return "$minutes:$seconds"
    }
}
