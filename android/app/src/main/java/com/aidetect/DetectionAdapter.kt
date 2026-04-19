package com.aidetect

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.aidetect.databinding.ItemDetectionBinding
import com.bumptech.glide.Glide
import java.text.SimpleDateFormat
import java.util.*

class DetectionAdapter(
    private var detections: MutableList<Detection>,
    private val highlightId: String? = null
) : RecyclerView.Adapter<DetectionAdapter.DetectionViewHolder>() {

    class DetectionViewHolder(val binding: ItemDetectionBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DetectionViewHolder {
        val binding = ItemDetectionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DetectionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DetectionViewHolder, position: Int) {
        val detection = detections[position]
        with(holder.binding) {
            val isFire = DetectionRepository.isFireRelated(detection.type)
            tvType.text = if (isFire) "🔥 FIRE DETECTED" else "⚠️ ACCIDENT DETECTED"
            tvType.setTextColor(if (isFire) 0xFFFF5252.toInt() else 0xFFFFAB40.toInt())
            
            val conf = detection.confidence.toFloatOrNull()?.let { "${(it * 100).toInt()}%" } ?: detection.confidence
            tvConfidence.text = "Confidence: $conf"
            
            val formattedTime = try {
                if (detection.timestamp.length >= 19) {
                    val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                    val date = inputFormat.parse(detection.timestamp.take(19))
                    SimpleDateFormat("MMM dd, yyyy | HH:mm:ss", Locale.US).format(date!!)
                } else {
                    detection.timestamp
                }
            } catch (e: Exception) { 
                detection.timestamp 
            }
            
            tvDateTime.text = formattedTime
            tvCamera.text = "📷 Camera: ${detection.camera}"
            tvLocation.text = "📍 Location: ${detection.location}"

            // Resolve Relative Image URL
            val prefs = ivDetection.context.getSharedPreferences("ai_detect_prefs", Context.MODE_PRIVATE)
            val serverUrl = prefs.getString("server_url", "")?.trimEnd('/') ?: ""
            
            var fullImageUrl = detection.imageUrl
            if (fullImageUrl != null && !fullImageUrl.startsWith("http") && serverUrl.isNotEmpty()) {
                fullImageUrl = "$serverUrl/${fullImageUrl.trimStart('/')}"
            }

            Log.d("DetectionAdapter", "Loading image: $fullImageUrl")

            Glide.with(ivDetection.context)
                .load(fullImageUrl)
                .placeholder(android.R.color.darker_gray)
                .error(android.R.drawable.ic_menu_report_image)
                .into(ivDetection)

            if (!detection.videoUrl.isNullOrEmpty()) {
                btnViewClip.visibility = View.VISIBLE
                btnViewClip.setOnClickListener {
                    var fullVideoUrl = detection.videoUrl
                    if (!fullVideoUrl!!.startsWith("http") && serverUrl.isNotEmpty()) {
                        fullVideoUrl = "$serverUrl/${fullVideoUrl.trimStart('/')}"
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fullVideoUrl))
                    intent.setDataAndType(Uri.parse(fullVideoUrl), "video/*")
                    rootCard.context.startActivity(intent)
                }
            } else {
                btnViewClip.visibility = View.GONE
            }

            if (detection.id == highlightId) {
                rootCard.strokeWidth = 4
                rootCard.strokeColor = if (isFire) 0xFFFF5252.toInt() else 0xFFFFAB40.toInt()
                rootCard.cardElevation = 12f
            } else {
                rootCard.strokeWidth = 0
                rootCard.cardElevation = 4f
            }

            // Enhanced Map View: Shows a Pin with a Label at the incident location
            btnViewMap.setOnClickListener {
                val label = "${detection.type} Alert (${detection.camera})"
                val uri = if (detection.latitude != null && detection.longitude != null) {
                    // geo:0,0?q=lat,long(label) shows a pin with a name
                    Uri.parse("geo:0,0?q=${detection.latitude},${detection.longitude}(${Uri.encode(label)})")
                } else {
                    // Fallback to text search
                    Uri.parse("geo:0,0?q=${Uri.encode(detection.location)}")
                }

                val mapIntent = Intent(Intent.ACTION_VIEW, uri)
                mapIntent.setPackage("com.google.android.apps.maps")
                
                if (mapIntent.resolveActivity(rootCard.context.packageManager) != null) {
                    rootCard.context.startActivity(mapIntent)
                } else {
                    rootCard.context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                }
            }

            btnApprove.setOnClickListener {
                Toast.makeText(rootCard.context, "Incident Approved. Emergency services notified.", Toast.LENGTH_LONG).show()
                removeItem(position, detection.id)
            }

            btnDismiss.setOnClickListener {
                Toast.makeText(rootCard.context, "Alert Dismissed.", Toast.LENGTH_SHORT).show()
                removeItem(position, detection.id)
            }
        }
    }

    private fun removeItem(position: Int, id: String) {
        DetectionRepository.removeDetection(id)
        if (position < detections.size) {
            detections.removeAt(position)
            notifyItemRemoved(position)
            notifyItemRangeChanged(position, detections.size)
        }
    }

    override fun getItemCount() = detections.size
}
