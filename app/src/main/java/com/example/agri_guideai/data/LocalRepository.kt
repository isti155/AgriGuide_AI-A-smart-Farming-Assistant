package com.example.agri_guideai.data

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.agri_guideai.data.local.AppDatabase
import com.example.agri_guideai.data.local.entities.DiseaseScanEntity
import com.example.agri_guideai.data.local.entities.RoadmapEntity
import com.example.agri_guideai.data.local.entities.SoilTestEntity
import com.example.agri_guideai.SoilInputState
import com.example.agri_guideai.StoredIrrigationSchedule
import com.example.agri_guideai.logic.SavedAiResult
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class LocalRepository(private val context: Context) {

    private val db = AppDatabase.getInstance(context)
    private val ds = DataStoreManager(context)
    private val gson = Gson()

    private fun nowIso(): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))

    /* -----------------------------------------------------
       ROADMAPS (offline cache + sync support)
    ------------------------------------------------------ */

    suspend fun saveRoadmapLocal(
        crop: String,
        startDate: String,
        inputJson: String,
        outputJson: String,
        docId: String?
    ) = withContext(Dispatchers.IO) {
        val ent = RoadmapEntity(
            docId = docId,
            crop = crop,
            startDate = startDate,
            createdAtIso = nowIso(),
            rawPayloadJson = inputJson,
            outputJson = outputJson,
            synced = docId != null
        )
        db.roadmapDao().insert(ent)
    }

    suspend fun getLocalRoadmaps() = withContext(Dispatchers.IO) {
        db.roadmapDao().getAll()
    }

    suspend fun getUnsyncedRoadmaps() = withContext(Dispatchers.IO) {
        db.roadmapDao().getUnsynced()
    }

    suspend fun markRoadmapSynced(localId: Long, docId: String) = withContext(Dispatchers.IO) {
        val ent = db.roadmapDao().getById(localId) ?: return@withContext
        db.roadmapDao().update(ent.copy(docId = docId, synced = true))
    }

    /* -----------------------------------------------------
       REQUIRED BY SyncWorker - append sync errors
    ------------------------------------------------------ */
    suspend fun appendSyncError(id: Long, message: String) = withContext(Dispatchers.IO) {
        // Currently no sync error table exists.
        // For now we only log the error to avoid crashes.
        Log.e("LocalRepository", "Sync error for roadmap=$id -> $message")
    }

    /* -----------------------------------------------------
       SOIL TESTS (always saved locally)
    ------------------------------------------------------ */

    suspend fun saveSoilTest(
        ph: Double?,
        moisture: Double?,
        n: Double?,
        p: Double?,
        k: Double?,
        om: Double?,
        notes: String?
    ) = withContext(Dispatchers.IO) {
        val ent = SoilTestEntity(
            timestampIso = nowIso(),
            ph = ph,
            moisture = moisture,
            n = n,
            p = p,
            k = k,
            organicMatter = om,
            notes = notes
        )
        db.soilTestDao().insert(ent)
    }

    suspend fun getSoilTests() = withContext(Dispatchers.IO) {
        db.soilTestDao().getAll()
    }

    suspend fun getLatestSoilTest() = withContext(Dispatchers.IO) {
        db.soilTestDao().getLatest()
    }

    suspend fun cachePlannerSoilInputs(input: SoilInputState) = withContext(Dispatchers.IO) {
        try {
            ds.savePlannerSoilJson(gson.toJson(input))
        } catch (_: Exception) {
        }
    }

    suspend fun getCachedPlannerSoilInputs(): SoilInputState? = withContext(Dispatchers.IO) {
        val json = ds.plannerSoilJsonFlow().firstOrNull() ?: return@withContext null
        runCatching { gson.fromJson(json, SoilInputState::class.java) }.getOrNull()
    }

    fun plannerSoilInputFlow(): Flow<SoilInputState?> = ds.plannerSoilJsonFlow().map { json ->
        json?.let { runCatching { gson.fromJson(it, SoilInputState::class.java) }.getOrNull() }
    }

    suspend fun clearCachedPlannerSoilInputs() = withContext(Dispatchers.IO) {
        try {
            ds.clearPlannerSoilJson()
        } catch (_: Exception) {
        }
    }

    /* -----------------------------------------------------
       DISEASE SCANS (saved offline + cached for instant view)
    ------------------------------------------------------ */

    suspend fun saveDiseaseScan(
        imagePathOrBase64: String?,
        label: String?,
        conf: Double?,
        detailsJson: String?
    ) = withContext(Dispatchers.IO) {
        val ent = DiseaseScanEntity(
            timestampIso = nowIso(),
            imageBase64 = imagePathOrBase64,
            label = label,
            confidence = conf,
            detailsJson = detailsJson
        )
        db.diseaseScanDao().insert(ent)

        // Cache last disease result
        if (!detailsJson.isNullOrEmpty()) {
            ds.saveLastDiseaseJson(detailsJson)
        }
    }

    suspend fun getDiseaseScans() = withContext(Dispatchers.IO) {
        db.diseaseScanDao().getAll()
    }

    // Convert file -> Base64 for sync
    fun filePathToBase64(path: String?): String? {
        if (path == null) return null
        val file = File(path)
        if (!file.exists()) return null
        return Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }

    /* -----------------------------------------------------
       DATASTORE (preferences + cached values)
    ------------------------------------------------------ */

    suspend fun savePreferredIrrigationTime(time: String) = ds.savePreferredIrrigationTime(time)
    fun preferredIrrigationTimeFlow() = ds.preferredIrrigationTimeFlow()

    suspend fun saveDefaultFieldSize(sizeStr: String) = ds.saveDefaultFieldSize(sizeStr)
    fun defaultFieldSizeFlow() = ds.defaultFieldSizeFlow()

    suspend fun saveFavoriteCrops(csv: String) = ds.saveFavoriteCrops(csv)
    fun favoriteCropsFlow() = ds.favoriteCropsFlow()

    suspend fun saveLastWeather(json: String) = ds.saveLastWeatherJson(json)
    fun lastWeatherFlow() = ds.lastWeatherFlow()

    /* -----------------------------------------------------
       IRRIGATION (schedule + overrides)
    ------------------------------------------------------ */
    suspend fun saveIrrigationSchedule(schedule: StoredIrrigationSchedule) =
        ds.saveIrrigationScheduleJson(gson.toJson(schedule))

    fun irrigationScheduleFlow(): Flow<StoredIrrigationSchedule?> =
        ds.irrigationScheduleFlow().map { json ->
            json?.let { runCatching { gson.fromJson(it, StoredIrrigationSchedule::class.java) }.getOrNull() }
        }

    suspend fun saveLastIrrigationResult(json: String) = ds.saveLastIrrigationJson(json)
    fun lastIrrigationResultFlow(): Flow<String?> = ds.lastIrrigationResultFlow()

    suspend fun saveLastCropResult(json: String) = ds.saveLastCropResultJson(json)
    fun lastCropResultFlow(): Flow<String?> = ds.lastCropResultFlow()

    suspend fun saveLastRoadmapJson(json: String) = ds.saveLastRoadmapJson(json)
    fun lastRoadmapJsonFlow(): Flow<String?> = ds.lastRoadmapJsonFlow()

    suspend fun appendSavedAiResult(result: SavedAiResult) = withContext(Dispatchers.IO) {
        val existing = ds.savedAiResultsFlow().firstOrNull()
        val currentList = existing?.let {
            runCatching { gson.fromJson(it, Array<SavedAiResult>::class.java)?.toList() }.getOrNull()
        } ?: emptyList()
        val updated = (listOf(result) + currentList).distinctBy { it.timestampIso + it.type }.take(12)
        ds.saveSavedAiResultsJson(gson.toJson(updated))
    }

    fun savedAiResultsFlow(): Flow<List<SavedAiResult>> =
        ds.savedAiResultsFlow().map { json ->
            json?.let { runCatching { gson.fromJson(it, Array<SavedAiResult>::class.java)?.toList() }.getOrNull() }
                ?: emptyList()
        }

    suspend fun saveIrrigationThreshold(threshold: Double) =
        ds.saveIrrigationThreshold(threshold.toString())

    fun irrigationThresholdFlow(): Flow<Double?> =
        ds.irrigationThresholdFlow().map { it?.toDoubleOrNull() }

    suspend fun saveIrrigationManualMoisture(value: Double) =
        ds.saveIrrigationManualMoisture(value.toString())

    fun irrigationManualMoistureFlow(): Flow<Double?> =
        ds.irrigationManualMoistureFlow().map { it?.toDoubleOrNull() }

    /* -----------------------------------------------------
       DELETE INDIVIDUAL ITEMS (for Data Viewer)
    ------------------------------------------------------ */
    suspend fun deleteRoadmap(roadmap: RoadmapEntity) = withContext(Dispatchers.IO) {
        db.roadmapDao().delete(roadmap)
    }

    suspend fun deleteSoilTest(soilTest: SoilTestEntity) = withContext(Dispatchers.IO) {
        db.soilTestDao().delete(soilTest)
    }

    suspend fun deleteDiseaseScan(diseaseScan: DiseaseScanEntity) = withContext(Dispatchers.IO) {
        db.diseaseScanDao().delete(diseaseScan)
    }

    /* -----------------------------------------------------
       CLEAR ALL LOCAL DATA (Settings Screen)
    ------------------------------------------------------ */
    suspend fun clearAllLocalData() = withContext(Dispatchers.IO) {
        try {
            db.roadmapDao().clearAll()
            db.soilTestDao().clearAll()
            db.diseaseScanDao().clearAll()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
