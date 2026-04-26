package com.example.agri_guideai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.auth.GoogleAuthManager
import com.example.agri_guideai.auth.SessionManager
import com.example.agri_guideai.auth.SessionState
import com.example.agri_guideai.data.DataStoreManager
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.network.DiseaseResponse
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class SettingsState(
    val isDarkMode: Boolean = false,
    val isNotificationsEnabled: Boolean = false,
    val isAutoWeatherUpdateEnabled: Boolean = false,
    val isAutoIrrigationAlertsEnabled: Boolean = false,
    val dataUsage: String = "wifi_only",
    val language: String = "en",
    val userEmail: String? = null,
    val userName: String? = null,
    val appVersion: String = "1.0", // Replace with dynamic version
    val isLoading: Boolean = false,
    val error: String? = null,
    val lastDiseaseSummary: String? = null
)

class SettingsViewModel(
    private val dataStoreManager: DataStoreManager,
    private val localRepository: LocalRepository,
    private val sessionManager: SessionManager,
    private val googleAuthManager: GoogleAuthManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsState())
    val uiState: StateFlow<SettingsState> = _uiState.asStateFlow()
    private val gson = Gson()

    init {
        loadAllPreferencesAndUserInfo()
    }

    private fun loadAllPreferencesAndUserInfo() {
        viewModelScope.launch {
            combine(
                dataStoreManager.isDarkMode,
                dataStoreManager.isNotificationsEnabled,
                dataStoreManager.isAutoWeatherUpdateEnabled,
                dataStoreManager.isAutoIrrigationAlertsEnabled,
                dataStoreManager.dataUsage,
                dataStoreManager.language,
                dataStoreManager.lastDiseaseFlow(),
                sessionManager.sessionFlow
            ) { values ->
                val isDarkMode = values[0] as Boolean
                val notifications = values[1] as Boolean
                val weather = values[2] as Boolean
                val irrigation = values[3] as Boolean
                val data = values[4] as String
                val lang = values[5] as String
                val lastDisease = values[6] as String?
                val session = values[7] as SessionState
                SettingsState(
                    isDarkMode = isDarkMode,
                    isNotificationsEnabled = notifications,
                    isAutoWeatherUpdateEnabled = weather,
                    isAutoIrrigationAlertsEnabled = irrigation,
                    dataUsage = data,
                    language = lang,
                    userEmail = session.email,
                    userName = session.name,
                    lastDiseaseSummary = summarizeLastDisease(lastDisease)
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    fun setDarkMode(isDarkMode: Boolean) {
        viewModelScope.launch { dataStoreManager.setDarkMode(isDarkMode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStoreManager.setNotificationsEnabled(enabled) }
    }

    fun setAutoWeatherUpdateEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStoreManager.setAutoWeatherUpdateEnabled(enabled) }
    }

    fun setAutoIrrigationAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStoreManager.setAutoIrrigationAlertsEnabled(enabled) }
    }

    fun setDataUsage(dataUsage: String) {
        viewModelScope.launch { dataStoreManager.setDataUsage(dataUsage) }
    }

    fun setLanguage(language: String) {
        viewModelScope.launch { dataStoreManager.setLanguage(language) }
    }

    fun updatePassword(newPassword: String, onComplete: (Boolean, String?) -> Unit) {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
        if (user == null) {
            onComplete(false, "No authenticated user found. Please sign in again.")
            return
        }
        user.updatePassword(newPassword)
            .addOnSuccessListener { onComplete(true, null) }
            .addOnFailureListener { ex ->
                val message = ex.localizedMessage ?: "Unable to update password right now."
                onComplete(false, message)
            }
    }

    fun onSignOut(onSignedOut: () -> Unit) {
        viewModelScope.launch {
            googleAuthManager.clearGoogleSession()
            sessionManager.clearSession()
            onSignedOut()
        }
    }

    fun onDeleteAccount(onDeleted: () -> Unit) {
        // TODO: Implement account deletion logic
    }
    
    fun clearLocalData() {
        viewModelScope.launch {
            localRepository.clearAllLocalData()
        }
    }

    private fun summarizeLastDisease(json: String?): String? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val resp = gson.fromJson(json, DiseaseResponse::class.java)
            val name = resp.disease ?: resp.guide?.commonName ?: "Unknown"
            val confidence = resp.confidence?.let { "${"%.0f".format(it * 100)}%" } ?: "--"
            val fallback = if (resp.usedFallback == true) " (offline estimate)" else ""
            "Latest: $name $confidence$fallback"
        }.getOrNull()
    }
}

