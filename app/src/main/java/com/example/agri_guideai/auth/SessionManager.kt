package com.example.agri_guideai.auth

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Locale

private val Context.sessionDataStore by preferencesDataStore(name = "session_store")

data class SessionState(
    val isLoggedIn: Boolean = false,
    val userId: String? = null,
    val name: String? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val loginTimestamp: Long = 0L,
    val provider: String? = null
) {
    fun firstName(): String {
        val base = when {
            !name.isNullOrBlank() -> name
            !email.isNullOrBlank() -> email.substringBefore("@")
            else -> ""
        }.trim()

        if (base.isEmpty()) return ""
        val first = base.split(" ").firstOrNull().orEmpty()
        return first.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }
    }
}

class SessionManager(private val context: Context) {

    companion object {
        private val KEY_IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_NAME = stringPreferencesKey("user_name")
        private val KEY_EMAIL = stringPreferencesKey("user_email")
        private val KEY_PHOTO = stringPreferencesKey("user_photo")
        private val KEY_LOGIN_TS = longPreferencesKey("login_timestamp")
        private val KEY_PROVIDER = stringPreferencesKey("auth_provider")
    }

    val sessionFlow: Flow<SessionState> = context.sessionDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            SessionState(
                isLoggedIn = prefs[KEY_IS_LOGGED_IN] ?: false,
                userId = prefs[KEY_USER_ID],
                name = prefs[KEY_NAME],
                email = prefs[KEY_EMAIL],
                photoUrl = prefs[KEY_PHOTO],
                loginTimestamp = prefs[KEY_LOGIN_TS] ?: 0L,
                provider = prefs[KEY_PROVIDER]
            )
        }

    suspend fun saveSession(
        userId: String,
        name: String?,
        email: String?,
        photoUrl: String?,
        provider: String,
        loginTimestamp: Long = System.currentTimeMillis()
    ) {
        context.sessionDataStore.edit { prefs ->
            prefs[KEY_IS_LOGGED_IN] = true
            prefs[KEY_USER_ID] = userId
            prefs[KEY_NAME] = name ?: ""
            prefs[KEY_EMAIL] = email ?: ""
            prefs[KEY_PHOTO] = photoUrl ?: ""
            prefs[KEY_LOGIN_TS] = loginTimestamp
            prefs[KEY_PROVIDER] = provider
        }
    }

    suspend fun clearSession() {
        context.sessionDataStore.edit { prefs ->
            prefs[KEY_IS_LOGGED_IN] = false
            prefs[KEY_USER_ID] = ""
            prefs[KEY_NAME] = ""
            prefs[KEY_EMAIL] = ""
            prefs[KEY_PHOTO] = ""
            prefs[KEY_LOGIN_TS] = 0L
            prefs[KEY_PROVIDER] = ""
        }
    }
}
