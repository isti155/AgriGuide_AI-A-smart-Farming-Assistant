package com.example.agri_guideai.auth

import android.content.Intent
import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.MyApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val success: Boolean = false
)

class LoginViewModel(
    private val sessionManager: SessionManager = SessionManager(MyApp.context),
    private val googleAuthManager: GoogleAuthManager = GoogleAuthManager(MyApp.context)
) : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState = _uiState.asStateFlow()

    fun updateEmail(value: String) = _uiState.update { it.copy(email = value, error = null) }

    fun updatePassword(value: String) = _uiState.update { it.copy(password = value, error = null) }

    fun prefillEmail(value: String) = _uiState.update { it.copy(email = value) }

    fun setInfoMessage(message: String?) = _uiState.update { it.copy(info = message) }

    fun consumeSuccess() = _uiState.update { it.copy(success = false) }

    fun setError(message: String?) = _uiState.update { it.copy(error = message) }

    fun googleSignInIntent(): Intent = googleAuthManager.getSignInIntent()

    fun loginWithEmailPassword() {
        val email = _uiState.value.email.trim()
        val password = _uiState.value.password

        val validationError = validateCredentials(email, password)
        if (validationError != null) {
            _uiState.update { it.copy(error = validationError) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, info = null) }
            try {
                val result = auth.signInWithEmailAndPassword(email, password).await()
                val user = result.user ?: throw IllegalStateException("Unable to load user profile")

                val displayName = user.displayName?.takeIf { it.isNotBlank() }
                    ?: email.substringBefore("@")

                sessionManager.saveSession(
                    userId = user.uid,
                    name = displayName,
                    email = user.email ?: email,
                    photoUrl = user.photoUrl?.toString(),
                    provider = "password"
                )

                _uiState.update { it.copy(isLoading = false, success = true, error = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.toHumanMessage()) }
            }
        }
    }

    fun handleGoogleIntent(data: Intent?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, info = null) }
            try {
                val account = googleAuthManager.getAccountFromIntent(data)
                    ?: throw IllegalStateException("Google sign-in cancelled")

                val idToken = account.idToken ?: throw IllegalStateException("Missing Google token")
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                val result = auth.signInWithCredential(credential).await()
                val user = result.user ?: throw IllegalStateException("No Firebase user")

                val displayName = user.displayName?.takeIf { it.isNotBlank() }
                    ?: account.displayName?.takeIf { it.isNotBlank() }
                    ?: account.email?.substringBefore("@")
                    ?: "User"

                sessionManager.saveSession(
                    userId = user.uid,
                    name = displayName,
                    email = user.email ?: account.email,
                    photoUrl = user.photoUrl?.toString(),
                    provider = "google"
                )

                _uiState.update { it.copy(isLoading = false, success = true, error = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.toHumanMessage()) }
            }
        }
    }

    private fun validateCredentials(email: String, password: String): String? {
        if (email.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            return "Enter a valid email address."
        }
        if (password.length < 8) {
            return "Password must be at least 8 characters."
        }
        val hasDigit = password.any { it.isDigit() }
        val hasLower = password.any { it.isLowerCase() }
        if (!hasDigit || !hasLower) {
            return "Password must include a number and a lowercase letter."
        }
        return null
    }

    private fun Exception.toHumanMessage(): String {
        return when (this) {
            is FirebaseAuthInvalidCredentialsException -> "Invalid credentials. Check your email or password."
            is FirebaseAuthInvalidUserException -> "Account not found. Please register first."
            is FirebaseNetworkException -> "Network error. Please try again."
            else -> this.message ?: "Authentication failed."
        }
    }
}
