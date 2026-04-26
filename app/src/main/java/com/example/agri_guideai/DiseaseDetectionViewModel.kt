package com.example.agri_guideai

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.FirestoreRepository
import com.example.agri_guideai.data.RoadmapRepository
import com.example.agri_guideai.logic.LogicBrain
import com.example.agri_guideai.logic.LogicDiseaseResult
import com.example.agri_guideai.logic.SavedAiResult
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.network.DiseaseGuide
import com.example.agri_guideai.network.DiseasePrediction
import com.example.agri_guideai.network.DiseaseResponse
import com.example.agri_guideai.utils.prepareImageFile
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class DiseaseDisplay(
    val name: String,
    val confidence: Double,
    val severity: String,
    val description: String,
    val cure: List<String>,
    val prevention: List<String>,
    val predictions: List<DiseasePrediction> = emptyList(),
    val guideNotes: String? = null,
    val advice: String? = null,
    val usedFallback: Boolean = false,
    val modelUsed: String? = null,
    val trace: String? = null,
    val processingTime: Double? = null
)

data class DiseaseDetectionUiState(
    val imageUri: Uri? = null,
    val isLoading: Boolean = false,
    val result: DiseaseDisplay? = null,
    val rawResponse: DiseaseResponse? = null,
    val error: String? = null,
    val uploadedFile: File? = null
)

class DiseaseDetectionViewModel(
    private val repository: RoadmapRepository = RoadmapRepository(),
    private val gson: Gson = Gson(),
    private val firestoreRepo: FirestoreRepository = FirestoreRepository()
) : ViewModel() {

    companion object {
        private const val TAG = "DiseaseDetectionVM"
    }

    private fun logicToDiseaseResponse(logic: LogicDiseaseResult): DiseaseResponse {
        val cureElements = logic.treatment.map { JsonPrimitive(it) }
        val ranked = logic.candidates.ifEmpty { listOf(logic.label to logic.confidence) }
        val topScore = ranked.maxOfOrNull { it.second }?.coerceAtLeast(0.001) ?: 0.001
        val baseConf = logic.confidence.coerceIn(0.52, 0.95)
        val fallbackPredictions = ranked
            .sortedByDescending { it.second }
            .mapIndexed { idx, (name, score) ->
                val rel = (score / topScore).coerceIn(0.1, 1.0)
                val decay = (1.0 - idx * 0.12).coerceAtLeast(0.7)
                val conf = (baseConf * rel * decay).coerceIn(0.05, 0.97)
                DiseasePrediction(name, conf)
            }
            .take(3)
            .ifEmpty {
                listOf(
                    DiseasePrediction(logic.label, baseConf),
                    DiseasePrediction("Healthy", 0.35),
                    DiseasePrediction("Unknown", 0.25)
                )
            }
        return DiseaseResponse(
            status = "success",
            disease = logic.label,
            confidence = logic.confidence,
            severity = logic.severity,
            description = logic.description,
            cure = cureElements,
            prevention = logic.prevention,
            top3 = fallbackPredictions,
            predictions = fallbackPredictions,
            guide = DiseaseGuide(commonName = logic.label, bangladeshNotes = logic.reasoning),
            advice = logic.reasoning,
            modelUsed = "logic",
            usedFallback = true,
            trace = logic.reasoning,
            timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
        )
    }

    private val _uiState = MutableStateFlow(DiseaseDetectionUiState())
    val uiState: StateFlow<DiseaseDetectionUiState> = _uiState.asStateFlow()

    fun setImage(uri: Uri?) {
        _uiState.update { it.copy(imageUri = uri, error = null, result = null, rawResponse = null, uploadedFile = null) }
    }

    fun clear() {
        _uiState.value = DiseaseDetectionUiState()
    }

    fun analyze(context: Context) {
        val uri = _uiState.value.imageUri
        if (uri == null) {
            _uiState.update { it.copy(error = "Please select an image first.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            val localRepo = LocalRepository(context)
            var preparedFile: File? = null
            try {
                preparedFile = withContext(Dispatchers.IO) { prepareImageFile(context, uri) }
                val result = withContext(Dispatchers.IO) { repository.detectDiseaseImage(preparedFile!!) }
                Log.d(TAG, "detectDisease -> file=${preparedFile.name} size=${preparedFile.length()} result=$result")

                when (result) {
                    is ApiResult.Success -> {
                        val resp = result.data
                        val display = mapToDisplay(resp)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                result = display,
                                rawResponse = resp,
                                error = null,
                                uploadedFile = preparedFile
                            )
                        }

                        // persist locally (best effort)
                        withContext(Dispatchers.IO) {
                            val label = display.name
                            val conf = display.confidence
                            localRepo.saveDiseaseScan(
                                imagePathOrBase64 = preparedFile!!.absolutePath,
                                label = label,
                                conf = conf,
                                detailsJson = gson.toJson(resp)
                            )
                            runCatching {
                                val base64 = localRepo.filePathToBase64(preparedFile.absolutePath)
                                firestoreRepo.saveDiseaseScan(label, conf, base64, gson.fromJson(gson.toJsonTree(resp), Map::class.java) as Map<String, Any?>?)
                            }
                            persistSavedResult(
                                label,
                                conf,
                                gson.toJson(resp),
                                localRepo,
                                engine = resp.modelUsed ?: "ai_model"
                            )
                        }
                    }

                    is ApiResult.NetworkError -> runLogicFallback(preparedFile, localRepo, "Network unavailable or server offline.")

                    is ApiResult.Error -> runLogicFallback(
                        file = preparedFile,
                        localRepo = localRepo,
                        message = result.message ?: "Server error. Using logic fallback."
                    )

                    is ApiResult.UnknownError -> runLogicFallback(
                        file = preparedFile,
                        localRepo = localRepo,
                        message = "Unexpected error occurred. Using logic fallback."
                    )
                }
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Invalid image provided", e)
                _uiState.update { it.copy(isLoading = false, error = e.message ?: "Invalid image provided.") }
            } catch (e: Exception) {
                Log.e(TAG, "analyze failed", e)
                runLogicFallback(
                    file = preparedFile ?: _uiState.value.uploadedFile,
                    localRepo = localRepo,
                    message = e.message ?: "Failed to analyze image; using logic fallback."
                )
            }
        }
    }

    private fun mapToDisplay(resp: DiseaseResponse): DiseaseDisplay {
        val name = resp.guide?.commonName ?: resp.disease ?: "Unknown"
        val confidence = resp.confidence ?: 0.0
        val severity = resp.severity ?: "mild"
        val description = resp.description ?: resp.guide?.type ?: "No description"
        val cureSteps = flattenCure(resp.cure, resp.guide?.chemical, resp.guide?.organic)
        val prevention = resp.prevention ?: resp.guide?.prevention ?: emptyList()
        val predictions = (resp.top3 ?: resp.predictions ?: emptyList()).sortedByDescending { it.confidence ?: 0.0 }
        val notes = resp.guide?.bangladeshNotes
        return DiseaseDisplay(
            name = name,
            confidence = confidence,
            severity = severity,
            description = description,
            cure = cureSteps,
            prevention = prevention,
            predictions = predictions,
            guideNotes = notes,
            advice = resp.advice,
            usedFallback = resp.usedFallback == true,
            modelUsed = resp.modelUsed,
            trace = resp.trace,
            processingTime = resp.processing?.inferenceTime
        )
    }

    private fun flattenCure(
        cure: List<JsonElement>?,
        chemical: List<com.example.agri_guideai.network.TreatmentStep>?,
        organic: List<String>?
    ): List<String> {
        val out = mutableListOf<String>()
        chemical.orEmpty().forEach { step ->
            val name = step.name ?: ""
            val dosage = step.dosage?.let { " | Dose: $it" } ?: ""
            val freq = step.frequency?.let { " | Freq: $it" } ?: ""
            val notes = step.notes?.let { " | Notes: $it" } ?: ""
            val line = listOf(name, dosage, freq, notes).filter { it.isNotBlank() }.joinToString("")
            if (line.isNotBlank()) out.add(line)
        }
        organic.orEmpty().forEach { out.add(it) }
        cure.orEmpty().forEach { el ->
            if (el.isJsonPrimitive) {
                out.add(el.asString)
            } else if (el.isJsonObject) {
                val obj = el.asJsonObject
                val line = buildString {
                    obj.get("name")?.let { append(it.asString) }
                    obj.get("dosage")?.let { append(" | Dose: ").append(it.asString) }
                    obj.get("frequency")?.let { append(" | Freq: ").append(it.asString) }
                    obj.get("notes")?.let { append(" | Notes: ").append(it.asString) }
                }
                if (line.isNotBlank()) out.add(line)
            }
        }
        return out.distinct()
    }

    private suspend fun runLogicFallback(file: File?, localRepo: LocalRepository, message: String?) {
        val targetFile = file ?: _uiState.value.uploadedFile
        if (targetFile == null) {
            _uiState.update { it.copy(isLoading = false, error = message ?: "No image to analyze.") }
            return
        }
        val logic = LogicBrain.computeDiseaseFallback(targetFile.absolutePath)
        val fallbackResponse = logicToDiseaseResponse(logic)
        val display = mapToDisplay(fallbackResponse)
        _uiState.update {
            it.copy(
                isLoading = false,
                result = display,
                rawResponse = fallbackResponse,
                error = message,
                uploadedFile = targetFile
            )
        }

        withContext(Dispatchers.IO) {
            val json = gson.toJson(fallbackResponse)
            runCatching {
                localRepo.saveDiseaseScan(
                    imagePathOrBase64 = targetFile.absolutePath,
                    label = logic.label,
                    conf = logic.confidence,
                    detailsJson = json
                )
            }
            runCatching {
                val base64 = localRepo.filePathToBase64(targetFile.absolutePath)
                firestoreRepo.saveDiseaseScan(logic.label, logic.confidence, base64, gson.fromJson(json, Map::class.java) as Map<String, Any?>?)
            }
            persistSavedResult(
                label = logic.label,
                conf = logic.confidence,
                json = json,
                localRepo = localRepo,
                engine = fallbackResponse.modelUsed ?: "logic"
            )
        }
    }

    private suspend fun persistSavedResult(
        label: String?,
        conf: Double?,
        json: String,
        localRepo: LocalRepository,
        engine: String
    ) {
        val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
        runCatching {
            localRepo.appendSavedAiResult(
                SavedAiResult(
                    type = "Disease",
                    title = label ?: "Unknown",
                    summary = "$engine: ${conf?.let { "%.1f".format(it) } ?: "--"}% confidence",
                    timestampIso = timestamp,
                    payloadJson = json
                )
            )
        }
    }
}
