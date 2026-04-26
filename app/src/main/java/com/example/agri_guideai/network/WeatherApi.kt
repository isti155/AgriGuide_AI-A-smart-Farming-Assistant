package com.example.agri_guideai.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

data class OwMain(
    val temp: Double? = null,
    val humidity: Double? = null,
    val feels_like: Double? = null,
    val temp_min: Double? = null,
    val temp_max: Double? = null
)

data class OwWeatherDesc(
    val id: Int? = null
)

data class OwWind(
    val speed: Double? = null
)

data class OpenWeatherCurrentResponse(
    val main: OwMain? = null,
    val weather: List<OwWeatherDesc>? = null,
    val wind: OwWind? = null,
    val rain: Map<String, Double>? = null,
    val snow: Map<String, Double>? = null,
    val dt: Long? = null
)

data class OpenWeatherForecastEntry(
    @com.google.gson.annotations.SerializedName("dt_txt")
    val dtTxt: String? = null,
    val dt: Long? = null,
    val main: OwMain? = null,
    val rain: Map<String, Double>? = null,
    val snow: Map<String, Double>? = null
)

data class OpenWeatherForecastResponse(
    val list: List<OpenWeatherForecastEntry>? = null
)

interface OpenWeatherApiService {
    @GET("weather")
    suspend fun getCurrentWeather(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("appid") apiKey: String,
        @Query("units") units: String = "metric"
    ): Response<OpenWeatherCurrentResponse>

    @GET("forecast")
    suspend fun getForecast(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("appid") apiKey: String,
        @Query("units") units: String = "metric"
    ): Response<OpenWeatherForecastResponse>
}

object WeatherApi {
    private const val OPENWEATHER_BASE = "https://api.openweathermap.org/data/2.5/"

    private val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val client = OkHttpClient.Builder()
        .addInterceptor(logging)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val service: OpenWeatherApiService by lazy {
        Retrofit.Builder()
            .baseUrl(OPENWEATHER_BASE)
            .addConverterFactory(GsonConverterFactory.create())
            .client(client)
            .build()
            .create(OpenWeatherApiService::class.java)
    }
}
