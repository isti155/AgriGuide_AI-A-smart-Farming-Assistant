package com.example.agri_guideai

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.BuildConfig
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.RoadmapRepository
import com.example.agri_guideai.logic.LogicBrain
import com.example.agri_guideai.logic.SavedAiResult
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.utils.NetworkUtil
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class IrrigationPlannerViewModel(
    private val repo: RoadmapRepository = RoadmapRepository(),
    private val localRepo: LocalRepository = LocalRepository(MyApp.context)
) : ViewModel() {

    companion object {
        private const val TAG = "IrrigationVM"
    }

    private val _uiState = MutableStateFlow(IrrigationPlannerUiState())
    val uiState: StateFlow<IrrigationPlannerUiState> = _uiState
    private val gson = Gson()

    init {
        viewModelScope.launch {
            loadCachedSchedule()
            loadOverrides()
            loadLatestSoil()
            loadLastCropRecommendation()
            fetchForecast()
        }
    }

    private suspend fun loadLatestSoil() = withContext(Dispatchers.IO) {
        runCatching { localRepo.getLatestSoilTest() }.getOrNull()?.let { latest ->
            _uiState.update { it.copy(soilMoisture = latest.moisture ?: it.soilMoisture) }
        }
    }

    private suspend fun loadLastCropRecommendation() = withContext(Dispatchers.IO) {
        val last = localRepo.lastCropResultFlow().firstOrNull() ?: return@withContext
        val crop = runCatching {
            val map = gson.fromJson(last, Map::class.java)
            map["bestCrop"] as? String ?: map["recommended"] as? String ?: map["recommended_crop"] as? String
        }.getOrNull()
        crop?.let { name ->
            _uiState.update { state ->
                if (state.cropName.isBlank() || state.cropName == "Rice") state.copy(cropName = name) else state
            }
        }
    }

    private suspend fun loadCachedSchedule() = withContext(Dispatchers.IO) {
        val saved = localRepo.irrigationScheduleFlow().firstOrNull()
        saved?.let { stored ->
            _uiState.update { state ->
                state.copy(
                    nextIrrigationDate = state.nextIrrigationDate ?: stored.dateIso?.let(LocalDate::parse),
                    recommendation = state.recommendation ?: stored.recommendationFromStored(),
                )
            }
        }
    }

    private fun StoredIrrigationSchedule.recommendationFromStored(): IrrigationRecommendation? {
        val date = dateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (date == null) return null
        return IrrigationRecommendation(
            type = IrrigationRecommendationType.SCHEDULE,
            date = date,
            reason = reason ?: "Saved schedule",
            suggestedVolumeLiters = volumeLiters
        )
    }

    private suspend fun loadOverrides() = withContext(Dispatchers.IO) {
        localRepo.irrigationThresholdFlow().firstOrNull()?.let { value ->
            _uiState.update { it.copy(customThreshold = value) }
        }
        localRepo.irrigationManualMoistureFlow().firstOrNull()?.let { value ->
            _uiState.update { it.copy(manualSoilMoisture = value) }
        }
    }

    fun updateCrop(name: String) = _uiState.update { it.copy(cropName = name) }

    fun updateArea(area: String) {
        val parsed = area.toDoubleOrNull() ?: itOrDefault(_uiState.value.fieldAreaHa)
        _uiState.update { it.copy(fieldAreaHa = parsed) }
    }

    private fun itOrDefault(current: Double): Double = if (current <= 0) 0.5 else current

    fun updateManualMoisture(value: String) {
        _uiState.update { it.copy(manualSoilMoisture = value.toDoubleOrNull()) }
    }

    fun updateThreshold(value: String) {
        _uiState.update { it.copy(customThreshold = value.toDoubleOrNull()) }
    }

    fun updateManualDate(date: LocalDate?) {
        _uiState.update { it.copy(manualIrrigationDate = date) }
    }

    fun fetchForecast(lat: Double = 23.8103, lon: Double = 90.4125) {
        viewModelScope.launch {
            _uiState.update { it.copy(forecastLoading = true, error = null) }
            when (val result = repo.getWeatherSummary(lat, lon, 3)) {
                is ApiResult.Success -> {
                    val forecast = result.data.daily.orEmpty()
                        .toList()
                        .sortedBy { it.first }
                        .take(3)
                        .map { (key, value) ->
                            val date = runCatching { LocalDate.parse(key.take(10)) }.getOrElse { LocalDate.now() }
                            IrrigationForecastDay(
                                date = date,
                                precipMm = value.precip ?: 0.0,
                                maxTemp = value.tempMax,
                                minTemp = value.tempMin
                            )
                        }
                    val lastRain = forecast.firstOrNull()?.precipMm
                    _uiState.update {
                        it.copy(
                            forecast = forecast,
                            forecastLoading = false,
                            lastRainMm = lastRain
                        )
                    }
                }

                is ApiResult.Error -> _uiState.update { it.copy(forecastLoading = false, error = result.message) }
                is ApiResult.NetworkError -> _uiState.update { it.copy(forecastLoading = false, error = "Network error") }
                is ApiResult.UnknownError -> _uiState.update { it.copy(forecastLoading = false, error = "Unexpected error") }
            }
        }
    }

    fun predictIrrigation(useBackend: Boolean = true, lat: Double = 23.8103, lon: Double = 90.4125) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val state = _uiState.value
                val soil = state.manualSoilMoisture ?: state.soilMoisture ?: 45.0
                val threshold = state.customThreshold ?: IrrigationUtils.thresholdForCrop(state.cropName)
                val rainTomorrow = state.forecast.getOrNull(1)?.precipMm ?: 0.0
                val rainNext3 = state.forecast.take(3).sumOf { it.precipMm }

                val humidityGuess = state.lastRainMm?.let { if (it > 10) 88.0 else 68.0 }
                val (logicRec, warnings) = LogicBrain.buildIrrigationFallback(
                    crop = state.cropName,
                    soilMoisture = soil,
                    humidity = humidityGuess,
                    rainTomorrow = rainTomorrow,
                    rainNext3d = rainNext3,
                    fieldAreaHa = state.fieldAreaHa,
                    overrideThreshold = threshold
                )

                var finalRec = logicRec
                var engineUsed = "logic_engine"
                var usedFallback = true

                val canCallBackend = useBackend && (NetworkUtil.isInternetAvailable(MyApp.context) || isLocalAiBase())
                if (canCallBackend) {
                    val apiPayload = IrrigationPredictionRequest(
                        soilMoisture = soil,
                        crop = state.cropName,
                        location = listOf(lat, lon),
                        recentRainMm = rainNext3,
                        fieldAreaHa = state.fieldAreaHa,
                        cropStage = "mid"
                    )
                    Log.d(TAG, "Calling backend irrigation -> ${BuildConfig.AI_BASE_URL} payload=$apiPayload")
                    when (val api = repo.predictIrrigation(apiPayload)) {
                        is ApiResult.Success -> {
                            val body = api.data
                            Log.d(TAG, "Irrigation response=$body")
                            val date = body.nextIrrigationDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                            val type = when (body.recommendation.lowercase()) {
                                "irrigate_today" -> IrrigationRecommendationType.IRRIGATE_NOW
                                "delay" -> IrrigationRecommendationType.DELAY
                                else -> IrrigationRecommendationType.SCHEDULE
                            }
                            finalRec = IrrigationRecommendation(
                                type = type,
                                date = date,
                                reason = body.reason ?: finalRec.reason,
                                suggestedVolumeLiters = body.suggestedVolumeLiters ?: finalRec.suggestedVolumeLiters,
                                confidence = body.confidence ?: finalRec.confidence
                            )
                            engineUsed = "ai_model"
                            usedFallback = false
                        }

                        is ApiResult.Error -> _uiState.update { it.copy(error = api.message) }
                        is ApiResult.NetworkError -> _uiState.update { it.copy(error = "Network unavailable") }
                        is ApiResult.UnknownError -> _uiState.update { it.copy(error = "Unexpected server error") }
                        else -> Unit
                    }
                }

                val alerts = mutableListOf<IrrigationAlert>()
                if (finalRec.type == IrrigationRecommendationType.IRRIGATE_NOW) {
                    alerts.add(IrrigationAlert("Moisture low", "Irrigate today to avoid stress.", "critical"))
                    IrrigationUtils.sendNotification(
                        MyApp.context,
                        "Irrigation needed",
                        finalRec.reason
                    )
                } else if (IrrigationUtils.shouldDelayForRain(rainTomorrow)) {
                    alerts.add(IrrigationAlert("Rain expected", "Rain expected tomorrow. Delay irrigation.", "info"))
                }
                warnings.forEach { warn ->
                    alerts.add(IrrigationAlert("Safety", warn, "warning"))
                }

                val nextDate = finalRec.date ?: state.manualIrrigationDate
                _uiState.update {
                    it.copy(
                        recommendation = finalRec,
                        nextIrrigationDate = nextDate,
                        alerts = alerts,
                        isLoading = false,
                        lastUpdated = LocalDateTime.now(),
                        engineUsed = engineUsed,
                        usedFallback = usedFallback
                    )
                }

                persistSchedule(finalRec)
                persistIrrigationResult(finalRec, engineUsed, warnings, soil, threshold, rainTomorrow, rainNext3)
                saveOverrides(threshold, state.manualSoilMoisture)
            } catch (e: Exception) {
                Log.e(TAG, "predictIrrigation failed", e)
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "Error computing recommendation") }
            }
        }
    }

    private fun isLocalAiBase(): Boolean {
        val base = BuildConfig.AI_BASE_URL.lowercase()
        return base.contains("127.0.0.1") || base.contains("localhost")
    }

    private fun persistSchedule(rec: IrrigationRecommendation) {
        viewModelScope.launch(Dispatchers.IO) {
            val schedule = StoredIrrigationSchedule(
                dateIso = rec.date?.toString(),
                reason = rec.reason,
                volumeLiters = rec.suggestedVolumeLiters
            )
            runCatching { localRepo.saveIrrigationSchedule(schedule) }
        }
    }

    private fun saveOverrides(threshold: Double, manualMoisture: Double?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { localRepo.saveIrrigationThreshold(threshold) }
            if (manualMoisture != null) {
                runCatching { localRepo.saveIrrigationManualMoisture(manualMoisture) }
            }
        }
    }

    private fun persistIrrigationResult(
        rec: IrrigationRecommendation,
        engine: String,
        warnings: List<String>,
        soil: Double,
        threshold: Double,
        rainTomorrow: Double,
        rainNext3: Double
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val payload = mapOf(
                "engine" to engine,
                "recommendation" to rec.type.name,
                "date" to rec.date?.toString(),
                "reason" to rec.reason,
                "volumeLiters" to rec.suggestedVolumeLiters,
                "warnings" to warnings,
                "soilMoisture" to soil,
                "threshold" to threshold,
                "rainTomorrow" to rainTomorrow,
                "rainNext3d" to rainNext3
            )
            val json = gson.toJson(payload)
            runCatching { localRepo.saveLastIrrigationResult(json) }
            val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
            runCatching {
                localRepo.appendSavedAiResult(
                    SavedAiResult(
                        type = "Irrigation",
                        title = rec.type.name,
                        summary = "${engine}: ${rec.reason}",
                        timestampIso = timestamp,
                        payloadJson = json
                    )
                )
            }
        }
    }

    fun scheduleManual(date: LocalDate?, reason: String, volume: Int?) {
        val rec = IrrigationRecommendation(
            type = IrrigationRecommendationType.SCHEDULE,
            date = date,
            reason = reason,
            suggestedVolumeLiters = volume
        )
        _uiState.update {
            it.copy(
                recommendation = rec,
                nextIrrigationDate = date,
                engineUsed = "manual_override",
                usedFallback = false
            )
        }
        persistSchedule(rec)
    }
}
