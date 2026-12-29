package com.example.child.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.child.ChildApplication
import com.example.child.service.ChildProtectionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AsthaBootReceiver"
        const val ACTION_RESTART_PROTECTION = "com.example.child.ACTION_RESTART_PROTECTION"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
        private const val WATCHDOG_REQUEST_CODE = 4301
        private const val WATCHDOG_INTERVAL_MS = 15L * 60L * 1000L

        fun scheduleWatchdog(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, BootReceiver::class.java).apply {
                    action = ACTION_RESTART_PROTECTION
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context.applicationContext,
                    WATCHDOG_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val firstTrigger = SystemClock.elapsedRealtime() + WATCHDOG_INTERVAL_MS
                alarmManager.setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    firstTrigger,
                    WATCHDOG_INTERVAL_MS,
                    pendingIntent,
                )
            }.onFailure {
                Log.w(TAG, "Failed to schedule watchdog alarm", it)
            }
        }

        fun cancelWatchdog(context: Context) {
            runCatching {
                val intent = Intent(context.applicationContext, BootReceiver::class.java).apply {
                    action = ACTION_RESTART_PROTECTION
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context.applicationContext,
                    WATCHDOG_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                ) ?: return@runCatching
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }.onFailure {
                Log.w(TAG, "Failed to cancel watchdog alarm", it)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON &&
            action != ACTION_HTC_QUICKBOOT_POWERON &&
            action != ACTION_RESTART_PROTECTION
        ) {
            return
        }
        val app = context.applicationContext as? ChildApplication ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (!state.isPaired) {
                    cancelWatchdog(context)
                    return@runCatching
                }
                // Always re-arm the 15-minute watchdog after reboot, update, or recovery
                scheduleWatchdog(context)

                // Avoid noisy restarts if the watchdog fires while the service is already alive
                if (action == ACTION_RESTART_PROTECTION && ChildProtectionService.isRunning) {
                    return@runCatching
                }

                val svc = Intent(context, ChildProtectionService::class.java).apply {
                    putExtra(ChildProtectionService.EXTRA_FROM_BACKGROUND, true)
                }
                ContextCompat.startForegroundService(context, svc)

                if (state.isLocked) {
                    val lockIntent = Intent(context, com.example.child.ui.LockScreenActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    runCatching { context.startActivity(lockIntent) }
                }
            }.onFailure {
                Log.w(TAG, "Unable to restart protection service from $action", it)
            }
            pending.finish()
        }
    }
}

