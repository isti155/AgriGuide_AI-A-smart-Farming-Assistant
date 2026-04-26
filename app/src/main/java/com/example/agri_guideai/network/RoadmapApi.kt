package com.example.agri_guideai.network

import com.example.agri_guideai.BuildConfig
import com.google.gson.annotations.SerializedName
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

// ----------------------------
// Data Models (normalized schema)
// ----------------------------
data class RoadmapTask(
    @SerializedName(value = "title", alternate = ["name"])
    val name: String = "",
    @SerializedName(value = "description", alternate = ["details"])
    val details: String = "",
    @SerializedName("duration_minutes")
    val durationMinutes: Int = 60,
    val priority: String = "medium",
    val materials: List<String> = emptyList(),
    @SerializedName("weather_sensitive")
    val weatherSensitive: Boolean = false,
    @SerializedName("time_window")
    val timeWindow: String = "",
    @SerializedName("ai_notes")
    val aiNotes: String = "",
    // Legacy compatibility fields (set when we flatten days)
    val start: String? = null,
    val end: String? = null,
    val icon: String? = "task"
)

data class RoadmapDay(
    @SerializedName("day_index")
    val dayIndex: Int = 0,
    val date: String = "",
    val tasks: List<RoadmapTask> = emptyList()
)

data class RoadmapResponse(
    val status: String? = null,
    @SerializedName("generation_date")
    val generationDate: String = "",
    @SerializedName("start_date")
    val startDate: String = "",
    val crop: String = "",
    @SerializedName("gps_coordinates")
    val gpsCoordinates: List<Double>? = null,
    @SerializedName("predicted_offsets")
    val predictedOffsets: Map<String, Double?>? = null,
    @SerializedName("weather_snapshot")
    val weatherSnapshot: Map<String, Any>? = null,
    @SerializedName("forecast_daily")
    val forecastDaily: Map<String, Any>? = null,
    val roadmap: List<RoadmapTask>? = null,
    @SerializedName("roadmap_days")
    val roadmapDays: List<RoadmapDay>? = null
)

data class RoadmapSoilPayload(
    @SerializedName("pH") val ph: Double? = null,
    @SerializedName("moisture") val moisture: Double? = null,
    @SerializedName("N") val nitrogen: Double? = null,
    @SerializedName("P") val phosphorus: Double? = null,
    @SerializedName("K") val potassium: Double? = null,
    @SerializedName("organic_matter") val organicMatter: Double? = null,
    @SerializedName("rainfall") val rainfall: Double? = null,
    @SerializedName("temperature") val temperature: Double? = null,
    @SerializedName("humidity") val humidity: Double? = null
)

data class RoadmapRequest(
    val crop: String,
    @SerializedName("start_date")
    val startDate: String,
    @SerializedName("gps_coordinates")
    val gpsCoordinates: List<Double>,
    val region: String? = null,
    @SerializedName("aez_zone")
    val aezZone: String? = null,
    val season: String? = null,
    @SerializedName("soil_texture")
    val soilTexture: String? = null,
    @SerializedName("irrigation_type")
    val irrigationType: String? = null,
    @SerializedName("soil_data")
    val soilData: RoadmapSoilPayload? = null
)

data class RoadmapRegenerateRequest(
    @SerializedName("roadmap_doc_id")
    val roadmapDocId: String? = null,
    val payload: RoadmapRequest? = null
)

data class RoadmapRegenerateResponse(
    val regenerated: RoadmapResponse? = null,
    val status: String? = null,
    val reason: String? = null,
    val suggestion: String? = null
)

// ----------------------------
// Weather data models
// ----------------------------
data class CurrentConditions(
    @SerializedName("temperature_c")
    val temperatureC: Double?,
    val humidity: Double?,
    val precipitation: Double?,
    @SerializedName("wind_speed")
    val windSpeed: Double?,
    @SerializedName("apparent_temperature")
    val apparentTemperature: Double?,
    @SerializedName("weather_code")
    val weatherCode: Int?,
    @SerializedName("observed_at")
    val observedAt: String?
)

data class DailyWeather(
    val precip: Double?,
    @SerializedName("temp_max")
    val tempMax: Double?,
    @SerializedName("temp_min")
    val tempMin: Double?
)

data class HourlyWeather(
    val precip: Double?
)

data class WeatherSummaryResponse(
    val lat: Double,
    val lon: Double,
    val current: CurrentConditions?,
    val daily: Map<String, DailyWeather>?,
    val hourly: Map<String, HourlyWeather>?,
    val warnings: List<String>?
)

// ----------------------------
// Retrofit Services
// ----------------------------
interface RoadmapApiService {
    @POST("/api/generate_roadmap_ai")
    suspend fun generateRoadmap(@Body req: RoadmapRequest): Response<RoadmapResponse>

    @POST("/api/regenerate_roadmap")
    suspend fun regenerateRoadmap(@Body payload: RoadmapRegenerateRequest): Response<RoadmapRegenerateResponse>

    @GET("/api/weather_summary")
    suspend fun getWeatherSummary(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("days") days: Int = 7
    ): Response<WeatherSummaryResponse>
}

// ----------------------------
// Retrofit Instances
// ----------------------------
object RoadmapApi {

    private val roadmapBaseUrl = BuildConfig.ROADMAP_BASE_URL

    val retrofitService: RoadmapApiService by lazy {
        RetrofitClient.createService(roadmapBaseUrl, RoadmapApiService::class.java)
    }
}
