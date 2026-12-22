package com.example

import android.app.Application
import com.example.data.repository.NirapodRepository
import org.osmdroid.config.Configuration

class NirapodApplication : Application() {
    lateinit var repository: NirapodRepository
        private set

    override fun onCreate() {
        super.onCreate()
        // Identify app to OpenStreetMap tile servers per osmdroid usage policy.
        Configuration.getInstance().userAgentValue = "$packageName/1.0"
        repository = NirapodRepository(this)
    }
}
