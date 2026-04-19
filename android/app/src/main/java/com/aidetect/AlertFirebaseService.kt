package com.aidetect

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.text.SimpleDateFormat
import java.util.*

class AlertFirebaseService : FirebaseMessagingService() {

    companion object {
        private const val TAG = "FCMService"
        const val ACTION_NEW_DETECTION = "com.aidetect.NEW_DETECTION"
        private const val CHANNEL_ID = "ai_alerts"
        private const val CHANNEL_NAME = "AI Detection Alerts"
        const val EXTRA_NOTIFICATION_TYPE = "EXTRA_NOTIFICATION_TYPE"
        const val EXTRA_HIGHLIGHT_ID = "EXTRA_HIGHLIGHT_ID"
    }

    override fun onMessageReceived(message: RemoteMessage) {
        Log.d(TAG, "--- New Message Received ---")
        
        val data = message.data
        val notification = message.notification

        val title = notification?.title ?: "🚨 New Detection"
        val body = notification?.body ?: "Activity detected by camera"

        val type = data["type"] ?: data["category"] ?: run {
            if (title.contains("FIRE", true)) "Fire"
            else if (title.contains("ACCIDENT", true)) "Accident"
            else "Unknown"
        }

        processAndSave(data, title, body, type)
    }

    private fun processAndSave(data: Map<String, String>, displayTitle: String, displayBody: String, type: String) {
        val confidence = data["confidence"] ?: "0"
        val camera = data["camera"] ?: "Camera-01"
        
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val timestamp = data["timestamp"] ?: data["time"] ?: sdf.format(Date())
        
        // Get server URL to resolve relative paths
        val prefs = getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
        val serverUrl = prefs.getString("server_url", "")?.trimEnd('/') ?: ""

        // Try multiple possible keys for image and video
        var imageUrl = data["image_url"] ?: data["imageUrl"] ?: data["frame_url"] ?: data["image"] ?: data["frame"]
        var videoUrl = data["video_url"] ?: data["videoUrl"] ?: data["clip_url"] ?: data["video"]

        // Resolve relative URLs if they don't start with http
        if (imageUrl != null && !imageUrl!!.startsWith("http") && serverUrl.isNotEmpty()) {
            imageUrl = "$serverUrl/${imageUrl!!.trimStart('/')}"
        }
        if (videoUrl != null && !videoUrl!!.startsWith("http") && serverUrl.isNotEmpty()) {
            videoUrl = "$serverUrl/${videoUrl!!.trimStart('/')}"
        }
        
        // Extract Coordinates
        val lat = data["latitude"]?.toDoubleOrNull()
        val lng = data["longitude"]?.toDoubleOrNull()
        
        // Extract or format Location text
        var locationText = data["location"] ?: data["address"]
        if (locationText == null && lat != null && lng != null) {
            locationText = String.format(Locale.US, "%.5f, %.5f", lat, lng)
        } else if (locationText == null) {
            locationText = "Unknown Location"
        }
        
        val severity = data["severity"] ?: "HIGH"
        val id = data["id"] ?: System.currentTimeMillis().toString()

        DetectionRepository.init(applicationContext)

        val newDetection = Detection(
            id = id,
            type = type,
            confidence = confidence,
            camera = camera,
            timestamp = timestamp,
            imageUrl = imageUrl,
            videoUrl = videoUrl,
            location = locationText!!,
            latitude = lat,
            longitude = lng
        )
        
        DetectionRepository.addDetection(newDetection)

        showNotification(displayTitle, displayBody, severity, type, id)

        val intent = Intent(ACTION_NEW_DETECTION).apply {
            putExtra("id", id)
            putExtra("type", type)
        }
        sendBroadcast(intent)
    }

    override fun onNewToken(token: String) {
        getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE).edit()
            .putString("fcm_token", token).apply()
    }

    private fun showNotification(title: String, body: String, severity: String, type: String, id: String) {
        createChannel()

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            putExtra(EXTRA_HIGHLIGHT_ID, id)
        }
        
        val pendingIntent = PendingIntent.getActivity(
            this, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val color = when (severity) {
            "CRITICAL" -> 0xFFFF0000.toInt()
            "HIGH"     -> 0xFFFF6600.toInt()
            else       -> 0xFFFFCC00.toInt()
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setSound(sound)
            .setColor(color)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(id.hashCode(), notification)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }
}
