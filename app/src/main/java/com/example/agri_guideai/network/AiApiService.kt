package com.example.agri_guideai.network

import okhttp3.MultipartBody
import com.example.agri_guideai.IrrigationPredictionRequest
import com.example.agri_guideai.IrrigationPredictionResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface AiApiService {
    // Crop recommendation
    @POST("/api/predict_crop")
    suspend fun predictCrop(@Body payload: CropRequest): Response<CropResponse>

    // Leaf disease detection (multipart upload)
    @Multipart
    @POST("/api/predict_disease")
    suspend fun detectDisease(
        @Part image: MultipartBody.Part
    ): Response<DiseaseResponse>

    // Irrigation planner
    @POST("/api/predict_irrigation")
    suspend fun predictIrrigation(@Body payload: IrrigationPredictionRequest): Response<IrrigationPredictionResponse>
}

object AiApiClient {
    val service: AiApiService by lazy {
        RetrofitClient.aiService
    }
}
