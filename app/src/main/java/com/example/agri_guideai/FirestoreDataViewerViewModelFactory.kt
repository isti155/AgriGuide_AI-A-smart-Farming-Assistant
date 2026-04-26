package com.example.agri_guideai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.agri_guideai.data.FirestoreRepository

class FirestoreDataViewerViewModelFactory : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(FirestoreDataViewerViewModel::class.java)) {
            val firestoreRepository = FirestoreRepository()
            @Suppress("UNCHECKED_CAST")
            return FirestoreDataViewerViewModel(firestoreRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
