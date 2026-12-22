package com.example.child

import android.app.Application
import android.content.Intent
import com.example.child.data.ChildApiFactory
import com.example.child.data.ChildPreferences
import com.example.child.data.ChildSignalingClient
import com.example.child.webrtc.WebRtcSenderManager

class ChildApplication : Application() {
    lateinit var prefs: ChildPreferences
        private set
    lateinit var apiFactory: ChildApiFactory
        private set
    lateinit var signaling: ChildSignalingClient
        private set
    lateinit var webRtcSender: WebRtcSenderManager
        private set

    // Ephemeral MediaProjection grant kept in memory while active
    @Volatile
    var mediaProjectionData: Intent? = null

    override fun onCreate() {
        super.onCreate()
        prefs = ChildPreferences(this)
        apiFactory = ChildApiFactory(tokenProvider = { prefs.getDeviceToken() })
        signaling = ChildSignalingClient(apiFactory.okHttp)
        webRtcSender = WebRtcSenderManager(this)
    }
}
