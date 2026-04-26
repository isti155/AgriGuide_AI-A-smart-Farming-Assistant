package com.example.agri_guideai

import com.google.gson.annotations.SerializedName
import java.time.LocalDate
import java.time.LocalDateTime

enum class IrrigationRecommendationType {
    IRRIGATE_NOW,
    DELAY,
    SCHEDULE
}

data class IrrigationPredictionRequest(
    @SerializedName("soil_moisture") val soilMoisture: Double,
    val crop: String,
    @SerializedName("location") val location: List<Double>,
    @SerializedName("recent_rain_mm") val recentRainMm: Double? = null,
    @SerializedName("field_area_ha") val fieldAreaHa: Double? = null,
    @SerializedName("crop_stage") val cropStage: String? = null
)

data class IrrigationPredictionResponse(
    @SerializedName("recommendation") val recommendation: String,
    @SerializedName("next_irrigation_date") val nextIrrigationDate: String?,
    val reason: String?,
    @SerializedName("suggested_volume_liters") val suggestedVolumeLiters: Int?,
    val confidence: Double?,
    val forecast: Map<String, Any>? = null
)

data class IrrigationForecastDay(
    val date: LocalDate,
    val precipMm: Double,
    val maxTemp: Double?,
    val minTemp: Double?
)

data class IrrigationRecommendation(
    val type: IrrigationRecommendationType,
    val date: LocalDate?,
    val reason: String,
    val suggestedVolumeLiters: Int?,
    val confidence: Double? = null
)

data class IrrigationAlert(
    val title: String,
    val message: String,
    val severity: String = "info"
)

data class StoredIrrigationSchedule(
    val dateIso: String? = null,
    val reason: String? = null,
    val volumeLiters: Int? = null
)

data class IrrigationPlannerUiState(
    val isLoading: Boolean = false,
    val forecastLoading: Boolean = false,
    val soilMoisture: Double? = null,
    val manualSoilMoisture: Double? = null,
    val cropName: String = "Rice",
    val fieldAreaHa: Double = 0.5,
    val customThreshold: Double? = null,
    val forecast: List<IrrigationForecastDay> = emptyList(),
    val lastRainMm: Double? = null,
    val recommendation: IrrigationRecommendation? = null,
    val alerts: List<IrrigationAlert> = emptyList(),
    val nextIrrigationDate: LocalDate? = null,
    val error: String? = null,
    val manualIrrigationDate: LocalDate? = null,
    val lastUpdated: LocalDateTime? = null,
    val engineUsed: String = "logic_engine",
    val usedFallback: Boolean = true
)
