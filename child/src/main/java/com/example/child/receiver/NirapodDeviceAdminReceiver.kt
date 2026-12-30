package com.example.child.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.example.child.ChildApplication
import com.example.child.data.AlertUploadRequest
import com.example.child.util.DeviceOwnerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NirapodDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        if (!com.example.child.util.AdminUnlockSession.isTemporarilyUnlocked()) {
            runCatching {
                val lockIntent = Intent(context, com.example.child.ui.AdminLockActivity::class.java).apply {
                    putExtra(
                        com.example.child.ui.AdminLockActivity.EXTRA_REASON,
                        "Deactivating Astha Anti-Uninstall Guard requires the Parent PIN.",
                    )
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                    )
                }
                context.startActivity(lockIntent)
            }
        }
        return "Disabling Astha Anti-Uninstall Guard requires your parent PIN inside the Astha Bird app."
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        DeviceOwnerManager.applyStrictPolicies(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        val app = context.applicationContext as? ChildApplication ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val state = app.prefs.pairingState.first()
                if (state.isPaired) {
                    app.apiFactory.service(state.vpsUrl).postAlert(
                        AlertUploadRequest(
                            type = "ADMIN_DISABLED",
                            severity = "CRITICAL",
                            title = "Device Admin disabled",
                            message = "Anti-uninstall protection was turned off on this phone.",
                        ),
                    )
                }
            }
            pending.finish()
        }
    }
}
