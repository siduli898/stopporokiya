package com.example.notifications

import android.util.Log
import com.example.NirapodApplication
import com.example.data.repository.NirapodRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Real Firebase Cloud Messaging client for instant wake-up safety alerts.
 * Gracefully no-ops when google-services.json is not yet bundled; VPS WebSocket
 * fallback handles real-time alert delivery whenever connected.
 */
class AsthaFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? NirapodApplication ?: return
        serviceScope.launch {
            app.repository.registerPushToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val title = message.notification?.title
            ?: data["title"]
            ?: "Astha Safety Alert"
        val body = message.notification?.body
            ?: data["message"]
            ?: data["body"]
            ?: "Open Astha Nest to review a new safety alert."
        val severity = data["severity"] ?: "WARNING"
        val id = (data["alertId"]?.hashCode() ?: message.messageId?.hashCode() ?: System.currentTimeMillis().toInt())

        AlertNotifier.showAlert(
            context = applicationContext,
            notificationId = id,
            title = title,
            message = body,
            severity = severity,
        )
    }

    companion object {
        private const val TAG = "AsthaFcm"

        fun isFirebaseInitialized(context: android.content.Context): Boolean {
            return runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
        }

        fun fetchAndSyncFcmTokenSafely(
            context: android.content.Context,
            repository: NirapodRepository,
            scope: CoroutineScope,
        ) {
            if (!isFirebaseInitialized(context)) return
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (!token.isNullOrBlank()) {
                            scope.launch(Dispatchers.IO) {
                                repository.registerPushToken(token)
                            }
                        }
                    }
                    .addOnFailureListener { ex ->
                        Log.d(TAG, "FCM token unavailable: ${ex.localizedMessage}")
                    }
            }
        }
    }
}
