package com.example.agri_guideai.utils

fun isValidPh(value: String?): Boolean {
    return try {
        val v = value?.toFloat() ?: return false
        v in 0.0..14.0
    } catch (e: Exception) {
        false
    }
}

fun isValidPercentage(value: String?): Boolean {
    return try {
        val v = value?.toFloat() ?: return false
        v in 0.0..100.0
    } catch (e: Exception) {
        false
    }
}
