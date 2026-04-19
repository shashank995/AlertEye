package com.aidetect

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object DetectionRepository {
    private const val TAG = "DetectionRepo"
    private val allDetections = mutableListOf<Detection>()
    private var context: Context? = null
    private val gson = Gson()
    
    fun init(ctx: Context) {
        if (context == null) {
            context = ctx.applicationContext
        }
        loadFromStorage()
    }

    fun isFireRelated(type: String): Boolean {
        val t = type.lowercase()
        return t.contains("fire") || t.contains("smoke") || t.contains("flame")
    }

    fun getCategory(type: String): String {
        return if (isFireRelated(type)) "Fire" else "Accident"
    }

    fun addDetection(detection: Detection) {
        loadFromStorage()
        if (allDetections.none { it.id == detection.id }) {
            allDetections.add(0, detection)
            saveToStorage()
        }
    }

    fun getDetectionById(id: String): Detection? {
        loadFromStorage()
        return allDetections.find { it.id == id }
    }

    fun removeDetection(id: String) {
        loadFromStorage()
        allDetections.removeAll { it.id == id }
        saveToStorage()
    }

    fun getDetectionsByType(category: String): List<Detection> {
        loadFromStorage()
        return allDetections.filter { getCategory(it.type) == category }
    }

    fun getCountByType(category: String): Int {
        return getDetectionsByType(category).size
    }

    private fun saveToStorage() {
        context?.let {
            val prefs = it.getSharedPreferences("detections_prefs", Context.MODE_PRIVATE)
            val json = gson.toJson(allDetections)
            prefs.edit().putString("all_detections", json).apply()
        }
    }

    private fun loadFromStorage() {
        context?.let {
            val prefs = it.getSharedPreferences("detections_prefs", Context.MODE_PRIVATE)
            val json = prefs.getString("all_detections", null)
            if (json != null) {
                try {
                    val typeToken = object : TypeToken<List<Detection>>() {}.type
                    val saved: List<Detection> = gson.fromJson(json, typeToken)
                    allDetections.clear()
                    allDetections.addAll(saved)
                } catch (e: Exception) {
                    Log.e(TAG, "Error loading detections", e)
                }
            }
        }
    }
}
