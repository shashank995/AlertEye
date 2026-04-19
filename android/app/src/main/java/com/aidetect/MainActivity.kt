package com.aidetect

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.aidetect.databinding.ActivityMainBinding
import com.google.firebase.auth.FirebaseAuth

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var auth: FirebaseAuth

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            Toast.makeText(this, "Notifications enabled", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Please enable notifications in settings", Toast.LENGTH_LONG).show()
        }
    }

    private val detectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AlertFirebaseService.ACTION_NEW_DETECTION) {
                updateCounts()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Initialize Repository with context for persistence
        DetectionRepository.init(this)

        auth = FirebaseAuth.getInstance()
        setSupportActionBar(binding.toolbar)
        
        setupCards()
        registerDetectionReceiver()
        updateCounts()
        askNotificationPermission()
        
        handleIntent(intent)
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val type = intent?.getStringExtra(AlertFirebaseService.EXTRA_NOTIFICATION_TYPE)
        val highlightId = intent?.getStringExtra(AlertFirebaseService.EXTRA_HIGHLIGHT_ID)
        
        Log.d("MainActivity", "Handling intent: type=$type, highlightId=$highlightId")
        
        if (type != null) {
            // Map type to display category locally
            val displayType = if (type.lowercase().contains("fire")) "Fire" else "Accident"
            openDetectionList(displayType, highlightId)
        }
    }

    private fun setupCards() {
        binding.cardFire.setOnClickListener {
            openDetectionList("Fire")
        }
        
        binding.cardAccident.setOnClickListener {
            openDetectionList("Accident")
        }
    }

    private fun openDetectionList(type: String, highlightId: String? = null) {
        val intent = Intent(this, DetectionListActivity::class.java).apply {
            putExtra("EXTRA_TYPE", type)
            if (highlightId != null) {
                putExtra("EXTRA_HIGHLIGHT_ID", highlightId)
            }
        }
        startActivity(intent)
    }

    private fun updateCounts() {
        runOnUiThread {
            binding.tvFireCount.text = "${DetectionRepository.getCountByType("Fire")} Alerts"
            binding.tvAccidentCount.text = "${DetectionRepository.getCountByType("Accident")} Alerts"
        }
    }

    private fun registerDetectionReceiver() {
        val filter = IntentFilter(AlertFirebaseService.ACTION_NEW_DETECTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(detectionReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(detectionReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        updateCounts()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(detectionReceiver)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_logout) {
            auth.signOut()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
