package com.example.child.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class NirapodDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling Astha Anti-Uninstall Guard requires your parent PIN inside the Astha Child app."
    }
}
