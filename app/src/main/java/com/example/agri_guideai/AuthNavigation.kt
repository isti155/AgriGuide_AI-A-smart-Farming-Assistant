// File: AuthNavigation.kt
package com.example.agri_guideai

import android.app.Activity
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.agri_guideai.auth.LoginViewModel
import com.example.agri_guideai.LoginScreen
import com.example.agri_guideai.auth.RegistrationViewModel
import com.example.agri_guideai.auth.RegistrationScreen

/**
 * Defines the authentication routes for Login and Registration screens.
 * Minimal defensive checks added when starting MainActivity.
 */
sealed class AuthScreen(val route: String) {
    object Login : AuthScreen("login")
    object Register : AuthScreen("register")
}

@Composable
fun AuthNavigationGraph(onLoginSuccess: (() -> Unit)? = null) {

    val navController = rememberNavController()
    val context = LocalContext.current
    val loginViewModel: LoginViewModel = viewModel()
    val registrationViewModel: RegistrationViewModel = viewModel()

    val handleLoginSuccess: () -> Unit = onLoginSuccess ?: {
        try {
            // Navigate to MainActivity (contains Dashboard + Weather + Planner + Scan)
            val intent = Intent(context, MainActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            context.startActivity(intent)

            // Close AuthActivity so cannot go back
            (context as? Activity)?.finish()
        } catch (e: Exception) {
            Log.e("AuthNavigation", "Failed to navigate to MainActivity: ${e.message}", e)
        }
    }

    NavHost(
        navController = navController,
        startDestination = AuthScreen.Login.route
    ) {

        /* ---------------- LOGIN SCREEN ---------------- */
        composable(AuthScreen.Login.route) {
            LoginScreen(
                authViewModel = loginViewModel,
                onNavigateToRegister = {
                    navController.navigate(AuthScreen.Register.route)
                },
                onLoginSuccess = handleLoginSuccess
            )
        }


        /* ---------------- REGISTER SCREEN ---------------- */
        composable(AuthScreen.Register.route) {

            RegistrationScreen(
                authViewModel = registrationViewModel,
                onNavigateToLogin = {
                    try {
                        navController.popBackStack()
                    } catch (e: Exception) {
                        Log.e("AuthNavigation", "Navigation error: ${e.message}", e)
                    }
                },
                onRegistrationSuccess = { email ->
                    loginViewModel.prefillEmail(email)
                    loginViewModel.setInfoMessage("Account created! Please sign in.")
                    try {
                        navController.popBackStack(AuthScreen.Login.route, inclusive = false)
                    } catch (_: Exception) {
                        navController.navigate(AuthScreen.Login.route)
                    }
                }
            )
        }
    }
}
