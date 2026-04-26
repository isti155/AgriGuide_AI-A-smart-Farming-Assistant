package com.example.agri_guideai.auth

import android.util.Patterns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agri_guideai.MyApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.ktx.userProfileChangeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class RegistrationUiState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null,
    val registrationComplete: Boolean = false
)

class RegistrationViewModel(
    private val sessionManager: SessionManager = SessionManager(MyApp.context)
) : ViewModel() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

    private val _uiState = MutableStateFlow(RegistrationUiState())
    val uiState = _uiState.asStateFlow()

    fun updateName(value: String) = _uiState.update { it.copy(name = value, error = null) }
    fun updateEmail(value: String) = _uiState.update { it.copy(email = value, error = null) }
    fun updatePassword(value: String) = _uiState.update { it.copy(password = value, error = null) }
    fun updateConfirmPassword(value: String) = _uiState.update { it.copy(confirmPassword = value, error = null) }

    fun clearSuccessFlag() = _uiState.update { it.copy(registrationComplete = false) }

    fun register() {
        val name = _uiState.value.name.trim()
        val email = _uiState.value.email.trim()
        val password = _uiState.value.password
        val confirm = _uiState.value.confirmPassword

        val error = validateInputs(name, email, password, confirm)
        if (error != null) {
            _uiState.update { it.copy(error = error) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, successMessage = null) }
            try {
                val existingMethods = auth.fetchSignInMethodsForEmail(email).await()
                if (!existingMethods.signInMethods.isNullOrEmpty()) {
                    throw FirebaseAuthUserCollisionException("duplicate", "Account already exists for this email.")
                }

                val result = auth.createUserWithEmailAndPassword(email, password).await()
                result.user?.updateProfile(
                    userProfileChangeRequest { displayName = name }
                )?.await()

                // Registration should land on login screen; no auto session to keep behavior explicit.
                sessionManager.clearSession()
                auth.signOut()

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        registrationComplete = true,
                        successMessage = "Account created! Please sign in."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = e.toHumanMessage()) }
            }
        }
    }

    private fun validateInputs(
        name: String,
        email: String,
        password: String,
        confirm: String
    ): String? {
        if (name.isBlank()) return "Please enter your name."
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
        if (password != confirm) return "Passwords do not match."
        return null
    }

    private fun Exception.toHumanMessage(): String {
        return when (this) {
            is FirebaseAuthUserCollisionException -> "An account with this email already exists."
            is FirebaseAuthInvalidCredentialsException -> "Invalid email address."
            is FirebaseNetworkException -> "Network error. Please try again."
            else -> this.message ?: "Registration failed."
        }
    }
}
