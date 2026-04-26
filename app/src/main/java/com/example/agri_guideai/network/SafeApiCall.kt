package com.example.agri_guideai.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

suspend fun <T> safeApiCall(apiCall: suspend () -> T): ApiResult<T> {
    return withContext(Dispatchers.IO) {
        try {
            ApiResult.Success(apiCall())
        } catch (e: HttpException) {
            ApiResult.Error("Server error: ${e.message()}", e.code())
        } catch (e: SocketTimeoutException) {
            ApiResult.Error("Server timeout, please try again.")
        } catch (e: IOException) {
            ApiResult.NetworkError
        } catch (e: Exception) {
            ApiResult.Error("An unexpected error occurred: ${e.message}")
        }
    }
}
