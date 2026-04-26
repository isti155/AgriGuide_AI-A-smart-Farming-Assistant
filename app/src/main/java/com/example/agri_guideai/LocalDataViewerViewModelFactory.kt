package com.example.agri_guideai

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.agri_guideai.data.LocalRepository

class LocalDataViewerViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LocalDataViewerViewModel::class.java)) {
            val localRepository = LocalRepository(context)
            @Suppress("UNCHECKED_CAST")
            return LocalDataViewerViewModel(localRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
