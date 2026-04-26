package com.example.agri_guideai.network

import android.util.Log
import com.example.agri_guideai.BuildConfig
import com.example.agri_guideai.MyApp
import com.example.agri_guideai.utils.NetworkUtil
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

object RetrofitClient {
    private const val CONNECT_TIMEOUT_SEC = 30L
    private const val READ_TIMEOUT_SEC = 30L
    private const val WRITE_TIMEOUT_SEC = 30L
    private const val CALL_TIMEOUT_SEC = 30L

    private val bodyLogger = HttpLoggingInterceptor { message ->
        Log.d("OkHttpBody", message)
    }.apply { level = HttpLoggingInterceptor.Level.BODY }

    private val retryInterceptor = Interceptor { chain ->
        var attempt = 0
        val maxAttempts = 2
        var lastException: IOException? = null

        while (attempt < maxAttempts) {
            try {
                return@Interceptor chain.proceed(chain.request())
            } catch (io: IOException) {
                lastException = io
                attempt++
                if (attempt >= maxAttempts) break
                Thread.sleep(150) // small backoff to let reverse socket settle
            }
        }
        throw lastException ?: IOException("Unknown network error")
    }

    private val connectivityInterceptor = Interceptor { chain ->
        val request = chain.request()
        val host = request.url.host.lowercase()
        val loopback = host == "127.0.0.1" || host == "localhost" || host == "10.0.2.2"
        val hasNetwork = runCatching { NetworkUtil.isInternetAvailable(MyApp.context) }.getOrElse { true }
        if (!loopback && !hasNetwork) {
            throw IOException("No network available for ${request.url}")
        }
        chain.proceed(request)
    }

    private val requestLogger = Interceptor { chain ->
        val request = chain.request()
        val started = System.nanoTime()
        Log.d("OkHttpRequest", "${request.method} ${request.url}")
        try {
            val response = chain.proceed(request)
            val tookMs = (System.nanoTime() - started) / 1_000_000
            Log.d("OkHttpResponse", "code=${response.code} took=${tookMs}ms url=${response.request.url}")
            response
        } catch (e: Exception) {
            Log.e("OkHttpRequest", "Request failed for ${request.url}", e)
            throw e
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(retryInterceptor)
            .addInterceptor(connectivityInterceptor)
            .addInterceptor(requestLogger)
            .addInterceptor(bodyLogger)
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun ensureTrailingSlash(url: String): String =
        if (url.endsWith("/")) url else "$url/"

    fun <T> createService(baseUrl: String, service: Class<T>): T =
        Retrofit.Builder()
            .baseUrl(ensureTrailingSlash(baseUrl))
            .addConverterFactory(GsonConverterFactory.create())
            .client(client)
            .build()
            .create(service)

    // Point to local models running on different ports
    private const val LOCAL_AI_URL = "http://127.0.0.1:5002/" // For ai_endpoints.py
    private const val LOCAL_CROP_URL = "http://127.0.0.1:5000/" // For app.py
    private const val LOCAL_ROADMAP_URL = "http://127.0.0.1:5001/" // For app2.py

    val aiService: AiApiService by lazy {
        createService(LOCAL_AI_URL, AiApiService::class.java)
    }

    val cropService: CropApiService by lazy {
        createService(LOCAL_CROP_URL, CropApiService::class.java)
    }

    val roadmapService: RoadmapApiService by lazy {
        createService(LOCAL_ROADMAP_URL, RoadmapApiService::class.java)
    }
}
