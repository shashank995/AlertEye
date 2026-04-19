package com.aidetect

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aidetect.databinding.ActivityAdminLoginBinding

class AdminLoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAdminLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnAdminLogin.setOnClickListener {
            val adminId = binding.etAdminId.text.toString().trim()
            val adminPassword = binding.etAdminPassword.text.toString().trim()

            // Hardcoded admin credentials for registration control
            if (adminId == "admin" && adminPassword == "admin123") {
                startActivity(Intent(this, RegisterActivity::class.java))
                finish()
            } else {
                Toast.makeText(this, "Invalid Admin Credentials", Toast.LENGTH_SHORT).show()
            }
        }

        binding.tvUserLogin.setOnClickListener {
            finish()
        }
    }
}
