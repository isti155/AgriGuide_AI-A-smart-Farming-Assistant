package com.example.agri_guideai.network

import com.google.gson.annotations.SerializedName

data class CropResponse(
    val status: String? = null,
    @SerializedName("recommended_crop") val recommendedCrop: String? = null,
    @SerializedName("predicted_crop") val predictedCrop: String? = null,
    @SerializedName("top_k") val topK: List<TopKItem>? = null,
    @SerializedName("model_confidence") val modelConfidence: Double? = null,
    val scsi: Int? = null,
    @SerializedName("scsi_text") val scsiText: String? = null,
    val advice: String? = null,
    @SerializedName("recommended_improvements") val improvements: List<String>? = null,
    @SerializedName("suitability_breakdown") val suitabilityBreakdown: List<Map<String, Any>>? = null,
    @SerializedName("input_used") val inputUsed: Map<String, Any>? = null,
    val reason: String? = null,
    val suggestion: String? = null,
    val error: String? = null,
    val trace: String? = null
)

data class TopKItem(
    val crop: String? = null,
    val confidence: Double? = null
)
