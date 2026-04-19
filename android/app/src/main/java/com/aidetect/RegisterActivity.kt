package com.aidetect

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aidetect.databinding.ActivityRegisterBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.messaging.FirebaseMessaging
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

class RegisterActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var binding: ActivityRegisterBinding
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()

        binding.btnRegister.setOnClickListener {
            registerUserAndDevice()
        }

        binding.tvLogin.setOnClickListener {
            finish()
        }

        // Diagnostic: Display phone's local IP
        val deviceIp = getDeviceIpAddress()
        if (deviceIp != null) {
            binding.tvLogin.text = "Device IP: $deviceIp | Back to Login"
        }
    }

    private fun getDeviceIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        return address.hostAddress
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    private fun registerUserAndDevice() {
        val name = binding.etName.text.toString().trim()
        val username = binding.etUsername.text.toString().trim()
        val password = binding.etPassword.text.toString().trim()
        val rememberMe = binding.cbRememberMe.isChecked
        var serverUrlInput = binding.etServerUrl.text.toString().trim().trimEnd('/')

        if (name.isEmpty() || username.isEmpty() || password.isEmpty() || serverUrlInput.isEmpty()) {
            Toast.makeText(this, "Please fill all fields", Toast.LENGTH_SHORT).show()
            return
        }

        if (password.length < 6) {
            Toast.makeText(this, "Password should be at least 6 characters", Toast.LENGTH_SHORT).show()
            return
        }

        // Auto-fix for localhost ONLY on emulators
        val isEmulator = (Build.BRAND.startsWith("generic") && Build.DEVICE.startsWith("generic"))
                || Build.FINGERPRINT.contains("generic")
                || Build.PRODUCT.contains("sdk")
                || Build.MODEL.contains("Emulator")
        
        if (serverUrlInput.contains("localhost") || serverUrlInput.contains("127.0.0.1")) {
            if (isEmulator) {
                serverUrlInput = serverUrlInput.replace("localhost", "10.0.2.2").replace("127.0.0.1", "10.0.2.2")
                binding.etServerUrl.setText(serverUrlInput)
            } else {
                Toast.makeText(this, "On physical phones, use your computer's IP (e.g. 192.168.x.x)", Toast.LENGTH_LONG).show()
                return
            }
        }

        if (!serverUrlInput.startsWith("http://") && !serverUrlInput.startsWith("https://")) {
            serverUrlInput = "http://$serverUrlInput"
        }

        val serverUrl = serverUrlInput
        val email = if (username.contains("@")) username else "$username@aidetect.com"

        binding.registerProgress.visibility = View.VISIBLE
        binding.btnRegister.isEnabled = false

        auth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                if (task.isSuccessful) {
                    saveRememberMe(username, rememberMe)
                    val user = auth.currentUser
                    val profileUpdates = UserProfileChangeRequest.Builder()
                        .setDisplayName(name)
                        .build()

                    user?.updateProfile(profileUpdates)?.addOnCompleteListener {
                        fetchTokenAndRegisterDevice(name, serverUrl)
                    }
                } else {
                    if (task.exception?.message?.contains("already in use") == true) {
                        saveRememberMe(username, rememberMe)
                        fetchTokenAndRegisterDevice(name, serverUrl)
                    } else {
                        hideLoading()
                        Toast.makeText(this, "Auth Failed: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                    }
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

    private fun fetchTokenAndRegisterDevice(name: String, serverUrl: String) {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) {
                hideLoading()
                Toast.makeText(this, "FCM Token Failed: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                proceedToMain()
                return@addOnCompleteListener
            }

            val token = task.result
            registerWithBackend(name, token, serverUrl)
        }
    }

    private fun registerWithBackend(name: String, token: String, serverUrl: String) {
        val registerUrl = "$serverUrl/register"
        Log.d("AIDetect", "Attempting connection to: $registerUrl")

        val body = JSONObject().apply {
            put("token", token)
            put("device_name", "$name's ${Build.MODEL}")
        }.toString()

        val request = Request.Builder()
            .url(registerUrl)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                runOnUiThread {
                    hideLoading()
                    if (response.isSuccessful) {
                        getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE).edit()
                            .putString("server_url", serverUrl)
                            .putBoolean("device_registered", true)
                            .apply()
                        Toast.makeText(this@RegisterActivity, "Registered on server successfully!", Toast.LENGTH_SHORT).show()
                        proceedToMain()
                    } else {
                        Log.e("AIDetect", "Server Error: ${response.code} at $registerUrl")
                        Toast.makeText(this@RegisterActivity, "Server Error ${response.code}: Check backend logs", Toast.LENGTH_LONG).show()
                        // Don't proceed, let them fix the URL or check server
                    }
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                Log.e("AIDetect", "Connection failure to $registerUrl", e)
                runOnUiThread {
                    hideLoading()
                    val deviceIp = getDeviceIpAddress() ?: "Unknown"
                    val errorDetail = if (e.message?.contains("EHOSTUNREACH") == true) {
                        "No route to host. 1. Check Wi-Fi 2. Check Firewall 3. Use Computer IP."
                    } else {
                        e.message
                    }
                    Toast.makeText(this@RegisterActivity, "Connection Failed: $errorDetail", Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun hideLoading() {
        binding.registerProgress.visibility = View.GONE
        binding.btnRegister.isEnabled = true
    }

    private fun proceedToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finishAffinity()
    }
}
