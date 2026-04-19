package com.aidetect

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth

class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val auth = FirebaseAuth.getInstance()
        val prefs = getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
        val isRegistered = prefs.getBoolean("device_registered", false)

        when {
            auth.currentUser == null -> {
                // User not logged in, go to Login
                startActivity(Intent(this, LoginActivity::class.java))
            }
            !isRegistered -> {
                // Logged in but device not linked to backend, go to Device Registration
                startActivity(Intent(this, DeviceRegistrationActivity::class.java))
            }
            else -> {
                // Everything set, go to Dashboard
                startActivity(Intent(this, MainActivity::class.java))
            }
        }
        finish()
    }
}
