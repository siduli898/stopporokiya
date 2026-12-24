package com.example.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.child.ChildApplication
import com.example.child.service.ChildProtectionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_RESTART_PROTECTION = "com.example.child.ACTION_RESTART_PROTECTION"
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_QUICKBOOT_POWERON &&
            action != ACTION_RESTART_PROTECTION
        ) {
            return
        }
        val app = context.applicationContext as? ChildApplication ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (state.isPaired) {
                    val svc = Intent(context, ChildProtectionService::class.java)
                    ContextCompat.startForegroundService(context, svc)
                }
            }
            pending.finish()
        }
    }
}
