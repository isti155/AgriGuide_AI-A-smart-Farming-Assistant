package com.example.agri_guideai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.data.FirestoreRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FirestoreDataState(
    val roadmaps: List<Pair<String, Map<String, Any>>> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

class FirestoreDataViewerViewModel(
    private val firestoreRepository: FirestoreRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FirestoreDataState())
    val uiState: StateFlow<FirestoreDataState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                val roadmaps = firestoreRepository.getUserRoadmaps()
                _uiState.update {
                    it.copy(
                        roadmaps = roadmaps,
                        isLoading = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "Failed to load Firestore data.", isLoading = false) }
            }
        }
    }

    fun deleteRoadmap(docId: String) {
        viewModelScope.launch {
            firestoreRepository.deleteRoadmap(docId)
            refresh()
        }
    }
}
