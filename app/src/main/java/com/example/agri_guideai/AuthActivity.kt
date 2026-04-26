// File: AuthActivity.kt
package com.example.agri_guideai

import android.os.Bundle
import android.util.Log
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.lifecycleScope
import com.example.agri_guideai.auth.SessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The entry activity for authentication (Login + Register).
 * After login, user is navigated to MainActivity where the full app exists.
 *
 * Minimal defensive wrapper added around setContent to avoid rare inflation crashes.
 */
class AuthActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sessionManager = SessionManager(applicationContext)

        lifecycleScope.launch {
            try {
                val session = sessionManager.sessionFlow.first()
                if (session.isLoggedIn) {
                    startActivity(
                        Intent(this@AuthActivity, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                    )
                    finish()
                    return@launch
                }
            } catch (e: Exception) {
                Log.e("AuthActivity", "Session check failed: ${e.message}", e)
            }

            try {
                setContent {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        AuthNavigationGraph()
                    }
                }
            } catch (e: Exception) {
                Log.e("AuthActivity", "UI inflation failed: ${e.message}", e)
                throw e
            }
        }
    }
}
