package com.example.agri_guideai.network

import com.google.gson.annotations.SerializedName

/**
 * Matches the JSON schema expected by Backend/ai_endpoints.py for /api/predict_crop.
 * Keep keys aligned with crop_feature_map.json to avoid wildcard Map payloads.
 */
data class SoilPayload(
    @SerializedName("pH") val ph: Double,
    @SerializedName("moisture") val moisture: Double,
    @SerializedName("N") val nitrogen: Double? = null,
    @SerializedName("P") val phosphorus: Double? = null,
    @SerializedName("K") val potassium: Double? = null,
    @SerializedName("organic_matter") val organicMatter: Double? = null
)

data class CropRequest(
    @SerializedName("soil_data") val soilData: SoilPayload,
    @SerializedName("gps_coordinates") val gpsCoordinates: List<Double>? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("rainfall_mm") val rainfallMm: Double? = null,
    @SerializedName("temperature_c") val temperatureC: Double? = null,
    val humidity: Double? = null,
    @SerializedName("soil_texture") val soilTexture: String? = null,
    @SerializedName("irrigation_type") val irrigationType: String? = null,
    @SerializedName("water_table_depth") val waterTableDepth: Double? = null,
    @SerializedName("wind_speed_kmh") val windSpeedKmh: Double? = null,
    @SerializedName("farm_size_acres") val farmSizeAcres: Double? = null,
    @SerializedName("historical_yield") val historicalYield: Double? = null,
    @SerializedName("suitability_score") val suitabilityScore: Double? = null,
    @SerializedName("irrigation_frequency_per_week") val irrigationFrequencyPerWeek: Double? = null,
    @SerializedName("disease_prediction") val diseasePrediction: String? = null,
    @SerializedName("roadmap_step_1") val roadmapStep1: String? = null,
    @SerializedName("roadmap_step_2") val roadmapStep2: String? = null,
    @SerializedName("roadmap_step_3") val roadmapStep3: String? = null
)
