package com.example.agri_guideai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.local.entities.DiseaseScanEntity
import com.example.agri_guideai.data.local.entities.RoadmapEntity
import com.example.agri_guideai.data.local.entities.SoilTestEntity
import com.example.agri_guideai.logic.SavedAiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LocalDataState(
    val roadmaps: List<RoadmapEntity> = emptyList(),
    val soilTests: List<SoilTestEntity> = emptyList(),
    val diseaseScans: List<DiseaseScanEntity> = emptyList(),
    val savedAiResults: List<SavedAiResult> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class LocalDataViewerViewModel(
    private val localRepository: LocalRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(LocalDataState())
    val uiState: StateFlow<LocalDataState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val roadmaps = localRepository.getLocalRoadmaps()
                val soilTests = localRepository.getSoilTests()
                val diseaseScans = localRepository.getDiseaseScans()
                val savedAiResults = localRepository.savedAiResultsFlow().firstOrNull().orEmpty()
                _uiState.update {
                    it.copy(
                        roadmaps = roadmaps,
                        soilTests = soilTests,
                        diseaseScans = diseaseScans,
                        savedAiResults = savedAiResults,
                        isLoading = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "Failed to load local data.", isLoading = false) }
            }
        }
    }

    fun deleteRoadmap(roadmap: RoadmapEntity) {
        viewModelScope.launch {
            localRepository.deleteRoadmap(roadmap)
            refresh()
        }
    }

    fun deleteSoilTest(soilTest: SoilTestEntity) {
        viewModelScope.launch {
            localRepository.deleteSoilTest(soilTest)
            refresh()
        }
    }

    fun deleteDiseaseScan(diseaseScan: DiseaseScanEntity) {
        viewModelScope.launch {
            localRepository.deleteDiseaseScan(diseaseScan)
            refresh()
        }
    }
}
