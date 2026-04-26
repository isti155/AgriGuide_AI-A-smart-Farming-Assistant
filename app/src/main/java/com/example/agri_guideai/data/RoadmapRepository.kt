package com.example.agri_guideai.data

import android.util.Log
import com.example.agri_guideai.BuildConfig
import com.example.agri_guideai.IrrigationPredictionRequest
import com.example.agri_guideai.IrrigationPredictionResponse
import com.example.agri_guideai.network.AiApiClient
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.network.CropRequest
import com.example.agri_guideai.network.CropResponse
import com.example.agri_guideai.network.DiseaseResponse
import com.example.agri_guideai.network.CurrentConditions
import com.example.agri_guideai.network.DailyWeather
import com.example.agri_guideai.network.HourlyWeather
import com.example.agri_guideai.network.RoadmapApi
import com.example.agri_guideai.network.RoadmapRegenerateRequest
import com.example.agri_guideai.network.RoadmapRegenerateResponse
import com.example.agri_guideai.network.RoadmapRequest
import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.WeatherApi
import com.example.agri_guideai.network.WeatherSummaryResponse
import com.example.agri_guideai.network.safeApiCall
import com.example.agri_guideai.network.RetrofitClient
import com.google.gson.Gson
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneOffset
import java.io.File
import kotlin.math.max
import kotlin.math.min
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

class RoadmapRepository {

    private val roadmapService = RoadmapApi.retrofitService
    private val aiService = AiApiClient.service
    private val cropService = RetrofitClient.cropService
    private val weatherService = WeatherApi.service
    private val gson = Gson()

    suspend fun generateRoadmap(request: RoadmapRequest): ApiResult<RoadmapResponse> {
        Log.d("RoadmapRepository", "generateRoadmap -> ${BuildConfig.ROADMAP_BASE_URL} payload=$request")
        return safeApiCall {
            val response = roadmapService.generateRoadmap(request)
            if (!response.isSuccessful || response.body() == null) {
                throw Exception("Invalid response from server")
            }
            response.body()!!
        }
    }

    suspend fun getWeatherSummary(
        lat: Double,
        lon: Double,
        days: Int = 7
    ): ApiResult<WeatherSummaryResponse> {
        return safeApiCall {
            Log.d("RoadmapRepository", "Requesting weather lat=$lat lon=$lon days=$days")
            // Call OpenWeather directly to avoid local backend reachability issues on devices.
            val apiKey = BuildConfig.OPENWEATHER_API_KEY
            val currentResp = weatherService.getCurrentWeather(lat, lon, apiKey, "metric")
            if (!currentResp.isSuccessful || currentResp.body() == null) {
                throw Exception("Invalid response from OpenWeather (current): ${currentResp.code()}")
            }

            val forecastResp = weatherService.getForecast(lat, lon, apiKey, "metric")
            if (!forecastResp.isSuccessful || forecastResp.body() == null) {
                throw Exception("Invalid response from OpenWeather (forecast): ${forecastResp.code()}")
            }

            val currentBody = currentResp.body()!!
            val forecastBody = forecastResp.body()!!

            val current = CurrentConditions(
                temperatureC = currentBody.main?.temp,
                humidity = currentBody.main?.humidity,
                precipitation = (currentBody.rain?.get("1h") ?: currentBody.rain?.get("3h") ?: 0.0) +
                        (currentBody.snow?.get("1h") ?: currentBody.snow?.get("3h") ?: 0.0),
                windSpeed = currentBody.wind?.speed,
                apparentTemperature = currentBody.main?.feels_like,
                weatherCode = currentBody.weather?.firstOrNull()?.id,
                observedAt = currentBody.dt?.let { Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC).toString() }
            )

            val hourly = mutableMapOf<String, HourlyWeather>()
            val daily = mutableMapOf<String, DailyWeather>()

            forecastBody.list.orEmpty().forEach { entry ->
                val precip = (entry.rain?.get("3h") ?: 0.0) + (entry.snow?.get("3h") ?: 0.0)
                val dateTime = entry.dtTxt
                    ?: entry.dt?.let { Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC).toLocalDateTime().toString() }
                    ?: return@forEach
                val dateKey = dateTime.take(10)

                hourly[dateTime.replace(" ", "T")] = HourlyWeather(precip = precip)

                val existing = daily[dateKey]
                val updatedPrecip = (existing?.precip ?: 0.0) + precip
                val updatedMax = if (existing?.tempMax != null && entry.main?.temp_max != null) {
                    max(existing.tempMax, entry.main.temp_max)
                } else {
                    existing?.tempMax ?: entry.main?.temp_max
                }
                val updatedMin = if (existing?.tempMin != null && entry.main?.temp_min != null) {
                    min(existing.tempMin, entry.main.temp_min)
                } else {
                    existing?.tempMin ?: entry.main?.temp_min
                }

                daily[dateKey] = DailyWeather(
                    precip = updatedPrecip,
                    tempMax = updatedMax,
                    tempMin = updatedMin
                )
            }

            val limitedDaily = daily.toSortedMap().entries.take(days).associate { it.key to it.value }
            val warnings = if (limitedDaily.values.any { (it.precip ?: 0.0) >= 20.0 }) {
                listOf("Heavy rain expected in the next few days")
            } else emptyList()

            Log.d("RoadmapRepository", "Weather summary ready: hourly=${hourly.size} daily=${limitedDaily.size}")

            WeatherSummaryResponse(
                lat = lat,
                lon = lon,
                current = current,
                daily = limitedDaily,
                hourly = hourly.toSortedMap(),
                warnings = warnings
            )
        }
    }

    suspend fun regenerate(request: RoadmapRegenerateRequest): ApiResult<RoadmapRegenerateResponse> {
        return safeApiCall {
            val response = roadmapService.regenerateRoadmap(request)
            val body = response.body()
            if (!response.isSuccessful || body == null) {
                val error = response.errorBody()?.string()
                throw Exception("Invalid response from server" + (error?.let { ": $it" } ?: ""))
            }
            body
        }
    }

    suspend fun predictCrop(request: CropRequest): ApiResult<CropResponse> {
        val clients: List<Pair<String, suspend () -> retrofit2.Response<CropResponse>>> = listOf(
            "crop" to { cropService.predictCrop(request) },
            "ai" to { aiService.predictCrop(request) }
        )

        var lastError: String? = null
        clients.forEach { (label, call) ->
            var attempt = 0
            var backoff = 500L
            while (attempt < 2) {
                try {
                    Log.d("RoadmapRepository", "predictCrop attempt=${attempt + 1} via=$label payload=${gson.toJson(request)}")
                    val response = call()
                    if (response.isSuccessful && response.body() != null) {
                        return ApiResult.Success(response.body()!!)
                    }
                    val errorBody = response.errorBody()?.string()
                    lastError = "Server error (${response.code()}) from $label: ${errorBody ?: "empty body"}"
                    if (response.code() >= 500 && attempt < 1) {
                        attempt++
                        delay(backoff)
                        backoff *= 2
                        continue
                    }
                    break
                } catch (e: SocketTimeoutException) {
                    lastError = "Timeout from $label: ${e.message}"
                } catch (e: IOException) {
                    lastError = "Network failure from $label: ${e.message}"
                } catch (e: Exception) {
                    lastError = "Unexpected error from $label: ${e.message}"
                }

                attempt++
                if (attempt < 2) {
                    delay(backoff)
                    backoff *= 2
                }
            }
        }

        return when {
            lastError?.contains("Network failure") == true -> ApiResult.NetworkError
            else -> ApiResult.Error("Prediction failed. Last error: ${lastError ?: "unknown"}")
        }
    }

    suspend fun detectDiseaseImage(imageFile: File): ApiResult<DiseaseResponse> {
        return safeApiCall {
            if (!imageFile.exists() || imageFile.length() == 0L) {
                throw IllegalArgumentException("Image file missing or empty.")
            }
            if (imageFile.length() > 6 * 1024 * 1024) {
                throw IllegalArgumentException("Image file exceeds 6MB limit.")
            }
            val mime = "image/jpeg"
            Log.d("RoadmapRepository", "detectDiseaseImage file=${imageFile.name} size=${imageFile.length()} mime=$mime")
            val part = MultipartBody.Part.createFormData(
                name = "image",
                filename = imageFile.name,
                body = imageFile.asRequestBody(mime.toMediaType())
            )
            val response = aiService.detectDisease(part)
            if (!response.isSuccessful || response.body() == null) {
                val code = response.code()
                val msg = response.errorBody()?.string()
                throw Exception("Invalid response from server (code=$code): ${msg ?: "empty body"}")
            }
            response.body()!!
        }
    }

    suspend fun predictIrrigation(request: IrrigationPredictionRequest): ApiResult<IrrigationPredictionResponse> {
        Log.d("RoadmapRepository", "predictIrrigation -> ${BuildConfig.AI_BASE_URL} payload=$request")
        return safeApiCall {
            val response = aiService.predictIrrigation(request)
            if (!response.isSuccessful || response.body() == null) {
                val code = response.code()
                val msg = response.errorBody()?.string()
                throw Exception("Invalid response from server (code=$code): ${msg ?: "empty body"}")
            }
            response.body()!!
        }
    }
}
