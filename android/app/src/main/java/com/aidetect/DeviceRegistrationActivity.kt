package com.aidetect

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aidetect.databinding.ActivityDeviceRegistrationBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

class DeviceRegistrationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDeviceRegistrationBinding
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val auth = FirebaseAuth.getInstance()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDeviceRegistrationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
        val savedUrl = prefs.getString("server_url", "http://192.168.1.36:8000")
        binding.etServerUrl.setText(savedUrl)

        binding.btnRegisterDevice.setOnClickListener {
            registerDevice()
        }

        binding.tvSkip.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
        
        // Show device IP for debugging
        val deviceIp = getDeviceIpAddress()
        if (deviceIp != null) {
            binding.tvSkip.text = "Device IP: $deviceIp (Tap to Skip)"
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

    private fun registerDevice() {
        var serverUrlInput = binding.etServerUrl.text.toString().trim().trimEnd('/')

        if (serverUrlInput.isEmpty()) {
            Toast.makeText(this, "Please enter server URL", Toast.LENGTH_SHORT).show()
            return
        }

        if (!serverUrlInput.startsWith("http://") && !serverUrlInput.startsWith("https://")) {
            serverUrlInput = "http://$serverUrlInput"
        }

        val serverUrl = serverUrlInput
        binding.registrationProgress.visibility = View.VISIBLE
        binding.btnRegisterDevice.isEnabled = false

        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) {
                hideLoading()
                Toast.makeText(this, "FCM Token Failed. Check internet.", Toast.LENGTH_SHORT).show()
                return@addOnCompleteListener
            }

            val token = task.result
            val userName = auth.currentUser?.displayName ?: auth.currentUser?.email ?: "User"
            
            val registerUrl = "$serverUrl/register"
            val body = JSONObject().apply {
                put("token", token)
                put("device_name", "$userName's ${Build.MODEL}")
            }.toString()

            val request = Request.Builder()
                .url(registerUrl)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    val responseBody = response.body?.string() ?: ""
                    runOnUiThread {
                        hideLoading()
                        if (response.isSuccessful) {
                            saveRegistrationAndFinish(serverUrl)
                        } else {
                            Toast.makeText(this@DeviceRegistrationActivity, "Server Error ${response.code}: $responseBody", Toast.LENGTH_LONG).show()
                        }
                    }
                }

                override fun onFailure(call: Call, e: IOException) {
                    runOnUiThread {
                        hideLoading()
                        val deviceIp = getDeviceIpAddress() ?: "Unknown"
                        val errorMsg = if (e.message?.contains("EHOSTUNREACH") == true || e.message?.contains("timed out") == true) {
                            "Cannot reach server at $serverUrl.\n1. Check if server is running.\n2. Ensure both device ($deviceIp) and computer are on same Wi-Fi.\n3. Check Firewall."
                        } else {
                            "Failed: ${e.message}"
                        }
                        Toast.makeText(this@DeviceRegistrationActivity, errorMsg, Toast.LENGTH_LONG).show()
                    }
                }
            })
        }
    }

    private fun saveRegistrationAndFinish(serverUrl: String) {
        getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE).edit()
            .putString("server_url", serverUrl)
            .putBoolean("device_registered", true)
            .apply()
        
        Toast.makeText(this, "Device Registered!", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun hideLoading() {
        binding.registrationProgress.visibility = View.GONE
        binding.btnRegisterDevice.isEnabled = true
    }
}
