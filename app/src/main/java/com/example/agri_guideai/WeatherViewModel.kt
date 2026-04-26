package com.example.agri_guideai

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.data.RoadmapRepository
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.network.WeatherSummaryResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WeatherUiState(
    val isLoading: Boolean = true,
    val summary: WeatherSummaryResponse? = null,
    val error: String? = null,
    val lastUpdated: Long? = null
)

class WeatherViewModel(
    private val repo: RoadmapRepository = RoadmapRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(WeatherUiState())
    val uiState: StateFlow<WeatherUiState> = _uiState
    private var lastRequestAt = 0L

    fun loadWeather(lat: Double, lon: Double, days: Int = 7) {
        val now = System.currentTimeMillis()
        if (now - lastRequestAt < 1200 && _uiState.value.isLoading) {
            Log.d("WeatherViewModel", "Skip duplicate weather request")
            return
        }
        lastRequestAt = now

        _uiState.update { it.copy(isLoading = true, error = null) }

        viewModelScope.launch {
            try {
                when (val result = repo.getWeatherSummary(lat, lon, days)) {
                    is ApiResult.Success -> _uiState.update {
                        it.copy(
                            isLoading = false,
                            summary = result.data,
                            error = null,
                            lastUpdated = System.currentTimeMillis()
                        )
                    }

                    is ApiResult.Error -> _uiState.update {
                        Log.e("WeatherViewModel", "Weather error ${result.message}")
                        val message = result.message.ifEmpty { "Weather unavailable - tap to retry" }
                        it.copy(isLoading = false, summary = null, error = message)
                    }

                    is ApiResult.NetworkError -> _uiState.update {
                        Log.e("WeatherViewModel", "Weather network error")
                        it.copy(isLoading = false, summary = null, error = "Network error")
                    }

                    is ApiResult.UnknownError -> _uiState.update {
                        Log.e("WeatherViewModel", "Weather unknown error")
                        it.copy(isLoading = false, summary = null, error = "Unexpected error")
                    }
                }
            } catch (e: Exception) {
                Log.e("WeatherViewModel", "Weather fetch failed", e)
                _uiState.update {
                    it.copy(isLoading = false, summary = null, error = e.message ?: "Unexpected error")
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}
