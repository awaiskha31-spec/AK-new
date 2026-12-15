package com.example

import android.app.Application
import com.example.ai.ensureFirebaseAppInitialized

class AkMotorsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ensureFirebaseAppInitialized(this)
    }
}
