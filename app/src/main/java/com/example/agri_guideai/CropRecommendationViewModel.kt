package com.example.agri_guideai

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.RoadmapRepository
import com.example.agri_guideai.logic.LogicBrain
import com.example.agri_guideai.logic.LogicCropInput
import com.example.agri_guideai.logic.LogicCropResult
import com.example.agri_guideai.logic.SavedAiResult
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.network.CropRequest
import com.example.agri_guideai.network.CropResponse
import com.example.agri_guideai.network.SoilPayload
import com.example.agri_guideai.utils.NetworkUtil
import com.example.agri_guideai.utils.getCurrentLocationSuspend
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val TAG = "CropRecoVM"

data class SoilInputState(
    val ph: String = "",
    val nitrogen: String = "",
    val phosphorus: String = "",
    val potassium: String = "",
    val organicMatter: String = "",
    val moisture: String = "",
    val rainfall: String = "",
    val temperature: String = "",
    val humidity: String = ""
)

data class SoilResultState(
    val recommendedCrop: String? = null,
    val topK: List<Pair<String, Float>> = emptyList(),
    val scsi: Int? = null,
    val scsiText: String? = null,
    val improvements: List<String> = emptyList(),
    val advice: List<SoilAdvice> = emptyList()
) {
    fun hasContent(): Boolean =
        recommendedCrop != null || topK.isNotEmpty() || scsi != null || advice.isNotEmpty() || improvements.isNotEmpty()
}

data class SoilTestUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val result: SoilResultState = SoilResultState()
)

class CropRecommendationViewModel(
    private val repo: RoadmapRepository = RoadmapRepository(),
    private val localRepo: LocalRepository = LocalRepository(MyApp.context),
    private val firestoreRepo: com.example.agri_guideai.data.FirestoreRepository = com.example.agri_guideai.data.FirestoreRepository()
) : ViewModel() {

    private var lastKnownLocation: Pair<Double, Double>? = null

    private val _inputs = MutableStateFlow(SoilInputState())
    val inputs = _inputs.asStateFlow()

    private val _uiState = MutableStateFlow(SoilTestUiState())
    val uiState = _uiState.asStateFlow()

    private val gson = Gson()

    private fun Double.toFieldString(): String {
        return "%.1f".format(this).trimEnd('0').trimEnd('.')
    }

    fun updatePh(value: String) = updateAndCache { it.copy(ph = value) }
    fun updateNitrogen(value: String) = updateAndCache { it.copy(nitrogen = value) }
    fun updatePhosphorus(value: String) = updateAndCache { it.copy(phosphorus = value) }
    fun updatePotassium(value: String) = updateAndCache { it.copy(potassium = value) }
    fun updateOrganicMatter(value: String) = updateAndCache { it.copy(organicMatter = value) }
    fun updateMoisture(value: String) = updateAndCache { it.copy(moisture = value) }
    fun updateRainfall(value: String) = updateAndCache { it.copy(rainfall = value) }
    fun updateTemperature(value: String) = updateAndCache { it.copy(temperature = value) }
    fun updateHumidity(value: String) = updateAndCache { it.copy(humidity = value) }

    private fun updateAndCache(block: (SoilInputState) -> SoilInputState) {
        _inputs.update(block)
        cachePlannerInputs()
    }

    fun resetAll() {
        _inputs.value = SoilInputState()
        _uiState.value = SoilTestUiState()
        viewModelScope.launch(Dispatchers.IO) {
            localRepo.clearCachedPlannerSoilInputs()
        }
    }

    fun fetchRecommendation(context: Context) {
        val phVal = _inputs.value.ph.toDoubleOrNull()
        val moistureVal = _inputs.value.moisture.toDoubleOrNull()

        if (phVal == null || phVal !in 0.0..14.0) {
            _uiState.update { it.copy(error = "Enter a valid pH (0-14).") }
            return
        }
        if (moistureVal == null || moistureVal !in 0.0..100.0) {
            _uiState.update { it.copy(error = "Enter valid soil moisture (0-100%).") }
            return
        }

        val n = _inputs.value.nitrogen.toDoubleOrNull()
        val p = _inputs.value.phosphorus.toDoubleOrNull()
        val k = _inputs.value.potassium.toDoubleOrNull()
        val om = _inputs.value.organicMatter.toDoubleOrNull()
        val rainfall = _inputs.value.rainfall.toDoubleOrNull()
        val temperature = _inputs.value.temperature.toDoubleOrNull()
        val humidity = _inputs.value.humidity.toDoubleOrNull()

        val adviceFromDataset = SoilReferenceData.buildAdvice(
            mapOf(
                "ph" to phVal,
                "n" to n,
                "p" to p,
                "k" to k,
                "om" to om,
                "moisture" to moistureVal,
                "rainfall" to rainfall,
                "temperature" to temperature,
                "humidity" to humidity
            )
        )

        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null, result = SoilResultState(advice = adviceFromDataset)) }

            cachePlannerInputs()
            refreshLocationIfNeeded(context)

            val soilData = SoilPayload(
                ph = phVal,
                moisture = moistureVal,
                nitrogen = n,
                phosphorus = p,
                potassium = k,
                organicMatter = om
            )

            val payload = buildCropRequest(
                soilData = soilData,
                rainfall = rainfall,
                temperature = temperature,
                humidityVal = humidity
            )

            val payloadJson = gson.toJson(payload)
            Log.d(TAG, "Sending payload to /api/predict_crop: $payloadJson")

            val offline = !NetworkUtil.isInternetAvailable(context)
            val usingLocalhost = isLocalAiBase()
            if (offline && !usingLocalhost) {
                runLogicFallback(
                    context = context,
                    adviceFromDataset = adviceFromDataset,
                    logicInput = LogicCropInput(
                        ph = phVal,
                        moisture = moistureVal,
                        nitrogen = n,
                        phosphorus = p,
                        potassium = k,
                        organicMatter = om,
                        rainfall = rainfall,
                        temperature = temperature,
                        humidity = humidity
                    ),
                    message = "Offline: using logic engine."
                )
                saveLocal(phVal, moistureVal, n, p, k, om)
                return@launch
            }

            try {
                val result = withContext(Dispatchers.IO) { repo.predictCrop(payload) }

                Log.d(TAG, "Response from /api/predict_crop: $result")

                when (result) {
                    is ApiResult.Success -> handleSuccess(result.data, adviceFromDataset)
                    is ApiResult.Error -> runLogicFallback(
                        context = context,
                        adviceFromDataset = adviceFromDataset,
                        logicInput = LogicCropInput(
                            ph = phVal,
                            moisture = moistureVal,
                            nitrogen = n,
                            phosphorus = p,
                            potassium = k,
                            organicMatter = om,
                            rainfall = rainfall,
                            temperature = temperature,
                            humidity = humidity
                        ),
                        message = result.message ?: "Server error. Showing logic fallback."
                    )

                    is ApiResult.NetworkError -> runLogicFallback(
                        context = context,
                        adviceFromDataset = adviceFromDataset,
                        logicInput = LogicCropInput(
                            ph = phVal,
                            moisture = moistureVal,
                            nitrogen = n,
                            phosphorus = p,
                            potassium = k,
                            organicMatter = om,
                            rainfall = rainfall,
                            temperature = temperature,
                            humidity = humidity
                        ),
                        message = "Network error or timeout. Using logic fallback."
                    )

                    is ApiResult.UnknownError -> runLogicFallback(
                        context = context,
                        adviceFromDataset = adviceFromDataset,
                        logicInput = LogicCropInput(
                            ph = phVal,
                            moisture = moistureVal,
                            nitrogen = n,
                            phosphorus = p,
                            potassium = k,
                            organicMatter = om,
                            rainfall = rainfall,
                            temperature = temperature,
                            humidity = humidity
                        ),
                        message = "Unexpected error. Using logic fallback."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "predictCrop crashed", e)
                runLogicFallback(
                    context = context,
                    adviceFromDataset = adviceFromDataset,
                    logicInput = LogicCropInput(
                        ph = phVal,
                        moisture = moistureVal,
                        nitrogen = n,
                        phosphorus = p,
                        potassium = k,
                        organicMatter = om,
                        rainfall = rainfall,
                        temperature = temperature,
                        humidity = humidity
                    ),
                    message = "Prediction failed: ${e.message ?: "unknown error"}"
                )
            }

            saveLocal(phVal, moistureVal, n, p, k, om)
        }
    }

    private suspend fun refreshLocationIfNeeded(context: Context) {
        if (lastKnownLocation != null) return
        try {
            val location = getCurrentLocationSuspend(context)
            lastKnownLocation = location.latitude to location.longitude
            Log.d(TAG, "Captured location for crop request: $lastKnownLocation")
        } catch (e: Exception) {
            Log.w(TAG, "Unable to capture location for crop request; proceeding without GPS", e)
        }
    }

    private fun buildCropRequest(
        soilData: SoilPayload,
        rainfall: Double?,
        temperature: Double?,
        humidityVal: Double?
    ): CropRequest {
        val gps = lastKnownLocation
        val coords = gps?.let { listOf(it.first, it.second) } ?: listOf(23.8103, 90.4125)
        return CropRequest(
            soilData = soilData,
            gpsCoordinates = coords,
            latitude = gps?.first ?: coords[0],
            longitude = gps?.second ?: coords[1],
            rainfallMm = rainfall,
            temperatureC = temperature,
            humidity = humidityVal,
            soilTexture = "Loam",
            irrigationType = "Surface"
        )
    }

    private fun handleSuccess(body: CropResponse, adviceFromDataset: List<SoilAdvice>) {
        val recommendedCrop = body.recommendedCrop ?: body.predictedCrop ?: body.reason ?: "Pending"
        val topK = body.topK?.map { (it.crop ?: "") to ((it.confidence ?: 0.0).toFloat()) } ?: emptyList()
        val scsi = body.scsi
        val scsiText = body.scsiText
        val improvements = buildList {
            addAll(body.improvements.orEmpty())
            body.advice?.let { add(it) }
        }

        _uiState.update {
            it.copy(
                loading = false,
                result = SoilResultState(
                    recommendedCrop = recommendedCrop,
                    topK = topK,
                    scsi = scsi,
                    scsiText = scsiText,
                    improvements = (improvements + adviceFromDataset.map { adv -> adv.improvement }).distinct(),
                    advice = adviceFromDataset
                )
            )
        }

        persistApiCropResult(
            recommended = recommendedCrop,
            topK = topK,
            scsi = scsi,
            advice = (improvements + adviceFromDataset.map { adv -> adv.improvement }).distinct()
        )
    }

    private fun persistApiCropResult(
        recommended: String?,
        topK: List<Pair<String, Float>>,
        scsi: Int?,
        advice: List<String>
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val payload = mapOf(
                "engine" to "ai_model",
                "recommended" to recommended,
                "topK" to topK,
                "scsi" to scsi,
                "advice" to advice
            )
            val json = gson.toJson(payload)
            runCatching { localRepo.saveLastCropResult(json) }
            val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
            runCatching {
                localRepo.appendSavedAiResult(
                    SavedAiResult(
                        type = "Crop",
                        title = recommended ?: "Unknown",
                        summary = "Model: ${scsi ?: 0}% suitability, alt=${topK.firstOrNull()?.first ?: "n/a"}",
                        timestampIso = timestamp,
                        payloadJson = json
                    )
                )
            }
        }
    }

    private suspend fun runLogicFallback(
        context: Context,
        adviceFromDataset: List<SoilAdvice>,
        logicInput: LogicCropInput,
        message: String? = null
    ) {
        val logicResult = LogicBrain.computeCropFallback(context, logicInput, adviceFromDataset)
        val state = SoilResultState(
            recommendedCrop = logicResult.bestCrop,
            topK = logicResult.alternatives.map { it.first to it.second.toFloat() },
            scsi = logicResult.suitabilityPercent,
            scsiText = "Offline suitability estimate",
            improvements = (logicResult.improvements + logicResult.soilAdvice.map { it.improvement }).distinct(),
            advice = logicResult.soilAdvice
        )
        _uiState.update { it.copy(loading = false, error = message, result = state) }
        persistCropLogic(logicResult)
    }

    private fun persistCropLogic(result: LogicCropResult) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = gson.toJson(result)
            runCatching { localRepo.saveLastCropResult(json) }
            val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
            runCatching {
                localRepo.appendSavedAiResult(
                    SavedAiResult(
                        type = "Crop",
                        title = result.bestCrop,
                        summary = "Logic: ${result.suitabilityPercent}% | alt=${result.alternatives.firstOrNull()?.first ?: "n/a"}",
                        timestampIso = timestamp,
                        payloadJson = json
                    )
                )
            }
        }
    }

    fun prefillWeather(context: Context) {
        viewModelScope.launch {
            try {
                if (!NetworkUtil.isInternetAvailable(context)) return@launch
                val location = getCurrentLocationSuspend(context)
                lastKnownLocation = location.latitude to location.longitude
                val wx = repo.getWeatherSummary(location.latitude, location.longitude, days = 3)
                if (wx is ApiResult.Success) {
                    val current = wx.data.current
                    val dailyPrecip = wx.data.daily?.values?.firstOrNull()?.precip
                    _inputs.update { state ->
                        state.copy(
                            temperature = current?.temperatureC?.let { if (state.temperature.isBlank()) it.toFieldString() else state.temperature }
                                ?: state.temperature,
                            humidity = current?.humidity?.let { if (state.humidity.isBlank()) it.toFieldString() else state.humidity }
                                ?: state.humidity,
                            rainfall = (current?.precipitation ?: dailyPrecip)?.let { if (state.rainfall.isBlank()) it.toFieldString() else state.rainfall }
                                ?: state.rainfall
                        )
                    }
                    cachePlannerInputs()
                }
            } catch (_: Exception) {
                // Silent fail to avoid interrupting soil input flow
            }
        }
    }

    private suspend fun saveLocal(
        ph: Double?,
        moisture: Double?,
        n: Double?,
        p: Double?,
        k: Double?,
        om: Double?
    ) {
        withContext(Dispatchers.IO) {
            localRepo.saveSoilTest(ph, moisture, n, p, k, om, null)
            runCatching {
                val soilMap = mapOf(
                    "pH" to ph,
                    "moisture" to moisture,
                    "N" to n,
                    "P" to p,
                    "K" to k,
                    "OM" to om
                )
                val aiOut = _uiState.value.result.recommendedCrop?.let { mapOf("recommended_crop" to it) }
                firestoreRepo.saveSoilTest(soilMap, aiOut)
            }
        }
    }

    private fun cachePlannerInputs() {
        viewModelScope.launch(Dispatchers.IO) {
            localRepo.cachePlannerSoilInputs(_inputs.value)
        }
    }

    private fun isLocalAiBase(): Boolean {
        val aiBase = BuildConfig.AI_BASE_URL.lowercase()
        val cropBase = BuildConfig.CROP_BASE_URL.lowercase()
        return aiBase.contains("127.0.0.1") || aiBase.contains("localhost") ||
                cropBase.contains("127.0.0.1") || cropBase.contains("localhost")
    }
}
