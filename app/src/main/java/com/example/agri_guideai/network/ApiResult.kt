package com.example.agri_guideai.network

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String, val code: Int? = null) : ApiResult<Nothing>()
    object NetworkError : ApiResult<Nothing>()
    object UnknownError : ApiResult<Nothing>()
}
