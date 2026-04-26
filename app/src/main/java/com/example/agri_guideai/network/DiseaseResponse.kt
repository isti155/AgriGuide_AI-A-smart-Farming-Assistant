package com.example.agri_guideai.network

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

data class DiseaseResponse(
    val status: String? = null,
    val disease: String? = null,
    val confidence: Double? = null,
    val severity: String? = null,
    val description: String? = null,
    val cure: List<JsonElement>? = null,
    val prevention: List<String>? = null,
    val top3: List<DiseasePrediction>? = null,
    val predictions: List<DiseasePrediction>? = null,
    val guide: DiseaseGuide? = null,
    val advice: String? = null,
    @SerializedName("used_fallback") val usedFallback: Boolean? = null,
    @SerializedName("model_used") val modelUsed: String? = null,
    val trace: String? = null,
    val processing: DiseaseProcessing? = null,
    val timestamp: String? = null
)

data class DiseasePrediction(
    val label: String? = null,
    val confidence: Double? = null
)

data class DiseaseGuide(
    @SerializedName("common_name") val commonName: String? = null,
    val crop: String? = null,
    val type: String? = null,
    @SerializedName("chemical_treatment") val chemical: List<TreatmentStep>? = null,
    @SerializedName("organic_treatment") val organic: List<String>? = null,
    val prevention: List<String>? = null,
    @SerializedName("bangladesh_notes") val bangladeshNotes: String? = null
)

data class TreatmentStep(
    val name: String? = null,
    val dosage: String? = null,
    val frequency: String? = null,
    val notes: String? = null
)

data class DiseaseProcessing(
    @SerializedName("input_size") val inputSize: List<Int>? = null,
    @SerializedName("request_id") val requestId: String? = null,
    @SerializedName("inference_time") val inferenceTime: Double? = null
)
