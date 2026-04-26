package com.example.agri_guideai

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.agri_guideai.data.DataStoreManager
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.auth.SessionManager
import com.example.agri_guideai.auth.GoogleAuthManager

class SettingsViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            val dataStoreManager = DataStoreManager(context)
            val localRepository = LocalRepository(context)
            val sessionManager = SessionManager(context)
            val googleAuthManager = GoogleAuthManager(context)
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(
                dataStoreManager,
                localRepository,
                sessionManager,
                googleAuthManager
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
