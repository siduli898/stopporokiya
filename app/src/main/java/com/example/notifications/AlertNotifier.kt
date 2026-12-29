package com.example.notifications

import android.Manifest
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
import com.example.MainActivity
import com.example.R

object AlertNotifier {
    const val CHANNEL_CRITICAL = "astha_alerts_critical"
    const val CHANNEL_WARNING = "astha_alerts_warning"
    const val CHANNEL_INFO = "astha_alerts_info"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val critical = NotificationChannel(
            CHANNEL_CRITICAL,
            "Critical Safety Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Tamper, SIM change, wrong PIN, and Device Admin alerts"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 280, 120, 280)
        }

        val warning = NotificationChannel(
            CHANNEL_WARNING,
            "Safety Warnings",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Safe zone exits, GPS off, airplane mode, and low battery warnings"
        }

        val info = NotificationChannel(
            CHANNEL_INFO,
            "Status Updates",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Routine device lock and protection status updates"
        }

        manager.createNotificationChannel(critical)
        manager.createNotificationChannel(warning)
        manager.createNotificationChannel(info)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showAlert(
        context: Context,
        notificationId: Int,
        title: String,
        message: String,
        severity: String,
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val normalized = severity.uppercase()
        val channelId = when (normalized) {
            "CRITICAL" -> CHANNEL_CRITICAL
            "WARNING" -> CHANNEL_WARNING
            else -> CHANNEL_INFO
        }
        val priority = when (normalized) {
            "CRITICAL" -> NotificationCompat.PRIORITY_HIGH
            "WARNING" -> NotificationCompat.PRIORITY_DEFAULT
            else -> NotificationCompat.PRIORITY_LOW
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_alerts", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { "Astha Safety Alert" })
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
