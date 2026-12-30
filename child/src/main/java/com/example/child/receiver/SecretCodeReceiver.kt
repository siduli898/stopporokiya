package com.example.child.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.child.MainActivity
import com.example.child.util.DiscreetModeHelper

/**
 * Lets a parent reopen Astha Bird by dialing *#*#27842#*#* (ASTHA)
 * when the home-screen launcher icon is hidden.
 * Note: On some Android 10+ devices that restrict background launches from
 * dialer broadcasts, Settings -> Apps -> Astha Bird remains the guaranteed way.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val host = intent.data?.host
        if (action == "android.provider.Telephony.SECRET_CODE" &&
            host == DiscreetModeHelper.SECRET_CODE_DIGITS
        ) {
            runCatching {
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                }
                context.startActivity(openIntent)
            }.onFailure { err ->
                Log.w("AsthaSecretCode", "Unable to launch MainActivity from secret code", err)
            }
        }
    }
}
