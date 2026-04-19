package com.aidetect

data class Detection(
    val id: String,
    val type: String,
    val confidence: String,
    val camera: String,
    val timestamp: String,
    val imageUrl: String?,
    val videoUrl: String? = null,
    val location: String = "Unknown Location",
    val latitude: Double? = null,
    val longitude: Double? = null
)
