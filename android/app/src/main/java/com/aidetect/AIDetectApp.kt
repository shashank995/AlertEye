package com.aidetect

import android.app.Application

class AIDetectApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DetectionRepository.init(this)
    }
}
