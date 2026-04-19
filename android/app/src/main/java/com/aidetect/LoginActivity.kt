package com.aidetect

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aidetect.databinding.ActivityLoginBinding
import com.google.firebase.auth.FirebaseAuth

class LoginActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var binding: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()

        // Handle "Remember Me" pre-fill
        val prefs = getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
        val rememberedUsername = prefs.getString("remembered_username", "")
        val isRemembered = prefs.getBoolean("remember_me", false)

        if (isRemembered && !rememberedUsername.isNullOrEmpty()) {
            binding.etUsername.setText(rememberedUsername)
            binding.cbRememberMe.isChecked = true
        }

        if (auth.currentUser != null) {
            proceedAfterLogin()
        }

        binding.btnLogin.setOnClickListener {
            loginUser()
        }

        binding.tvRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }

    private fun loginUser() {
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString().trim()
        val rememberMe = binding.cbRememberMe.isChecked

        if (username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Please fill all fields", Toast.LENGTH_SHORT).show()
            return
        }

        // Firebase Auth requires an email. 
        val email = if (username.contains("@")) username else "$username@aidetect.com"

        binding.loginProgress.visibility = View.VISIBLE
        binding.btnLogin.isEnabled = false

        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                binding.loginProgress.visibility = View.GONE
                binding.btnLogin.isEnabled = true
                if (task.isSuccessful) {
                    saveRememberMe(username, rememberMe)
                    proceedAfterLogin()
                } else {
                    Toast.makeText(this, "Authentication failed: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                }
            }
    }

    private fun saveRememberMe(username: String, rememberMe: Boolean) {
        val prefs = getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
        with(prefs.edit()) {
            if (rememberMe) {
                putString("remembered_username", username)
                putBoolean("remember_me", true)
            } else {
                remove("remembered_username")
                putBoolean("remember_me", false)
            }
            apply()
        }
    }

    private fun proceedAfterLogin() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
