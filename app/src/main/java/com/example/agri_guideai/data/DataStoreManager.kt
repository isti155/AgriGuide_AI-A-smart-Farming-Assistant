package com.example.agri_guideai.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "agri_prefs")

class DataStoreManager(private val context: Context) {

    companion object {
        val KEY_FAV_CROPS = stringPreferencesKey("fav_crops")
        val KEY_DEFAULT_FIELD_SIZE = stringPreferencesKey("default_field_size")
        val KEY_PREFERRED_IRRIGATION_TIME = stringPreferencesKey("preferred_irrigation_time")
        val KEY_LAST_WEATHER_JSON = stringPreferencesKey("last_weather_json")
        val KEY_LAST_DISEASE_JSON = stringPreferencesKey("last_disease_json")
        val KEY_PLANNER_SOIL_JSON = stringPreferencesKey("planner_soil_json")
        val KEY_IRRIGATION_SCHEDULE_JSON = stringPreferencesKey("irrigation_schedule_json")
        val KEY_IRRIGATION_THRESHOLD = stringPreferencesKey("irrigation_threshold")
        val KEY_IRRIGATION_MANUAL_MOISTURE = stringPreferencesKey("irrigation_manual_moisture")
        val KEY_LAST_CROP_RESULT_JSON = stringPreferencesKey("last_crop_result_json")
        val KEY_LAST_IRRIGATION_JSON = stringPreferencesKey("last_irrigation_result_json")
        val KEY_LAST_ROADMAP_JSON = stringPreferencesKey("last_roadmap_json")
        val KEY_SAVED_AI_RESULTS = stringPreferencesKey("saved_ai_results")

        // NEW KEYS FOR SETTINGS SCREEN
        val KEY_DARK_MODE = booleanPreferencesKey("dark_mode_enabled")
        val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val KEY_AUTO_WEATHER_UPDATE = booleanPreferencesKey("auto_weather_update_enabled")
        val KEY_AUTO_IRRIGATION_ALERTS = booleanPreferencesKey("auto_irrigation_alerts_enabled")
        val KEY_DATA_USAGE = stringPreferencesKey("data_usage")
        val KEY_LANGUAGE = stringPreferencesKey("language")
    }

    // -----------------------------
    // EXISTING FLOWS
    // -----------------------------
    suspend fun saveFavoriteCrops(csv: String) = context.dataStore.edit { it[KEY_FAV_CROPS] = csv }
    fun favoriteCropsFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_FAV_CROPS] }

    suspend fun saveDefaultFieldSize(size: String) = context.dataStore.edit { it[KEY_DEFAULT_FIELD_SIZE] = size }
    fun defaultFieldSizeFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_DEFAULT_FIELD_SIZE] }

    suspend fun savePreferredIrrigationTime(time: String) = context.dataStore.edit { it[KEY_PREFERRED_IRRIGATION_TIME] = time }
    fun preferredIrrigationTimeFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_PREFERRED_IRRIGATION_TIME] }

    suspend fun saveLastWeatherJson(json: String) = context.dataStore.edit { it[KEY_LAST_WEATHER_JSON] = json }
    fun lastWeatherFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_LAST_WEATHER_JSON] }

    suspend fun saveLastDiseaseJson(json: String) = context.dataStore.edit { it[KEY_LAST_DISEASE_JSON] = json }
    fun lastDiseaseFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_LAST_DISEASE_JSON] }

    suspend fun savePlannerSoilJson(json: String) = context.dataStore.edit { it[KEY_PLANNER_SOIL_JSON] = json }
    fun plannerSoilJsonFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_PLANNER_SOIL_JSON] }
    suspend fun clearPlannerSoilJson() = context.dataStore.edit { it.remove(KEY_PLANNER_SOIL_JSON) }

    suspend fun saveIrrigationScheduleJson(json: String) = context.dataStore.edit { it[KEY_IRRIGATION_SCHEDULE_JSON] = json }
    fun irrigationScheduleFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_IRRIGATION_SCHEDULE_JSON] }
    suspend fun saveIrrigationThreshold(threshold: String) = context.dataStore.edit { it[KEY_IRRIGATION_THRESHOLD] = threshold }
    fun irrigationThresholdFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_IRRIGATION_THRESHOLD] }
    suspend fun saveIrrigationManualMoisture(value: String) = context.dataStore.edit { it[KEY_IRRIGATION_MANUAL_MOISTURE] = value }
    fun irrigationManualMoistureFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_IRRIGATION_MANUAL_MOISTURE] }

    suspend fun saveLastCropResultJson(json: String) = context.dataStore.edit { it[KEY_LAST_CROP_RESULT_JSON] = json }
    fun lastCropResultFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_LAST_CROP_RESULT_JSON] }

    suspend fun saveLastIrrigationJson(json: String) = context.dataStore.edit { it[KEY_LAST_IRRIGATION_JSON] = json }
    fun lastIrrigationResultFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_LAST_IRRIGATION_JSON] }

    suspend fun saveLastRoadmapJson(json: String) = context.dataStore.edit { it[KEY_LAST_ROADMAP_JSON] = json }
    fun lastRoadmapJsonFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_LAST_ROADMAP_JSON] }

    suspend fun saveSavedAiResultsJson(json: String) = context.dataStore.edit { it[KEY_SAVED_AI_RESULTS] = json }
    fun savedAiResultsFlow(): Flow<String?> = context.dataStore.data.map { it[KEY_SAVED_AI_RESULTS] }

    // -----------------------------
    // NEW - SETTINGS PREFERENCES
    // -----------------------------
    val isDarkMode: Flow<Boolean> = context.dataStore.data.map { it[KEY_DARK_MODE] ?: false }
    suspend fun setDarkMode(enabled: Boolean) = context.dataStore.edit { it[KEY_DARK_MODE] = enabled }

    val isNotificationsEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_NOTIFICATIONS] ?: true }
    suspend fun setNotificationsEnabled(enabled: Boolean) = context.dataStore.edit { it[KEY_NOTIFICATIONS] = enabled }

    val isAutoWeatherUpdateEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_AUTO_WEATHER_UPDATE] ?: true }
    suspend fun setAutoWeatherUpdateEnabled(enabled: Boolean) = context.dataStore.edit { it[KEY_AUTO_WEATHER_UPDATE] = enabled }
    
    val isAutoIrrigationAlertsEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_AUTO_IRRIGATION_ALERTS] ?: true }
    suspend fun setAutoIrrigationAlertsEnabled(enabled: Boolean) = context.dataStore.edit { it[KEY_AUTO_IRRIGATION_ALERTS] = enabled }

    val dataUsage: Flow<String> = context.dataStore.data.map { it[KEY_DATA_USAGE] ?: "wifi_only" }
    suspend fun setDataUsage(dataUsage: String) = context.dataStore.edit { it[KEY_DATA_USAGE] = dataUsage }

    val language: Flow<String> = context.dataStore.data.map { it[KEY_LANGUAGE] ?: "en" }
    suspend fun setLanguage(language: String) = context.dataStore.edit { it[KEY_LANGUAGE] = language }
}
