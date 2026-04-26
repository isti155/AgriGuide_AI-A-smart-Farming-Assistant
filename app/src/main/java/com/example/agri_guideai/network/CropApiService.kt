package com.example.agri_guideai.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Dedicated client for the crop service running on port 5000.
 * Endpoint: POST /predict
 */
interface CropApiService {
    @POST("/predict")
    suspend fun predictCrop(@Body payload: CropRequest): Response<CropResponse>
}
