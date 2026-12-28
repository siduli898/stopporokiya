package com.example.child.service

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.example.child.ChildApplication
import com.example.child.data.NotificationUploadRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Opt-in live notification listener for Nirapod Child.
 * Skips own package, ongoing system bars, empty payloads, and likely OTP/password prompts.
 */
class ChildNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        val app = applicationContext as? ChildApplication ?: return
        scope.launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (state.isPaired && !ChildProtectionService.isRunning) {
                    val svc = Intent(app, ChildProtectionService::class.java).apply {
                        putExtra(ChildProtectionService.EXTRA_FROM_BACKGROUND, true)
                    }
                    ContextCompat.startForegroundService(app, svc)
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Avoid forwarding sensitive authentication/OTP codes
        val lower = "$title $text".lowercase()
        val looksSensitive = lower.contains("verification code") ||
            lower.contains("one-time password") ||
            lower.contains("otp") ||
            lower.contains("security code") ||
            lower.contains("passcode") ||
            lower.contains("pin code") ||
            lower.contains("login code") ||
            lower.contains("2fa") ||
            lower.contains("password")
        val safePreview = if (looksSensitive) "[Hidden sensitive notification]" else text.take(240)

        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))

        val app = applicationContext as? ChildApplication ?: return
        scope.launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (!state.isPaired) return@launch
                app.apiFactory.service(state.vpsUrl).uploadNotification(
                    NotificationUploadRequest(
                        packageName = sbn.packageName.take(120),
                        appLabel = appLabel.take(60),
                        title = title.take(120),
                        textPreview = safePreview,
                        postedAtMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
