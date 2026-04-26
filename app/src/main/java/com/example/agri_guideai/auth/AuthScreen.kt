package com.example.agri_guideai.auth

import androidx.compose.runtime.Composable
import com.example.agri_guideai.AuthNavigationGraph

@Composable
fun AuthScreen(onLoginSuccess: () -> Unit) {
    AuthNavigationGraph(onLoginSuccess)
}
