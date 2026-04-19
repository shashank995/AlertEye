package com.aidetect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.aidetect.databinding.ActivityDetectionListBinding

class DetectionListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetectionListBinding
    private lateinit var adapter: DetectionAdapter
    private val detections = mutableListOf<Detection>()
    private var currentType: String = ""

    private val detectionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AlertFirebaseService.ACTION_NEW_DETECTION) {
                val type = intent.getStringExtra("type") ?: ""
                if (DetectionRepository.getCategory(type) == currentType) {
                    loadDetections(currentType, null)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetectionListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        currentType = intent.getStringExtra("EXTRA_TYPE") ?: "Fire"
        val highlightId = intent.getStringExtra("EXTRA_HIGHLIGHT_ID")
        
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        updateTitle()
        
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        setupRecyclerView(highlightId)
        loadDetections(currentType, highlightId)
        registerDetectionReceiver()
    }

    private fun updateTitle() {
        val count = DetectionRepository.getCountByType(currentType)
        supportActionBar?.title = "$currentType Detections ($count)"
    }

    private fun setupRecyclerView(highlightId: String?) {
        // Pass the mutable list to the adapter
        adapter = DetectionAdapter(detections, highlightId)
        binding.rvDetections.layoutManager = LinearLayoutManager(this)
        binding.rvDetections.adapter = adapter
    }

    private fun loadDetections(type: String, highlightId: String?) {
        val filteredList = DetectionRepository.getDetectionsByType(type)
        detections.clear()
        detections.addAll(filteredList)
        adapter.notifyDataSetChanged()
        
        binding.tvEmpty.visibility = if (detections.isEmpty()) View.VISIBLE else View.GONE
        updateTitle()
        
        if (highlightId != null) {
            val position = detections.indexOfFirst { it.id == highlightId }
            if (position != -1) {
                binding.rvDetections.post {
                    binding.rvDetections.scrollToPosition(position)
                }
            }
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

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(detectionReceiver)
    }
}
