package com.example.agri_guideai

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.FirestoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Log
import com.example.agri_guideai.utils.NetworkUtil
import java.io.IOException

class SyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {

        val localRepo = LocalRepository(applicationContext)
        val firestoreRepo = FirestoreRepository()

        if (!NetworkUtil.isInternetAvailable(applicationContext)) {
            Log.i("SyncWorker", "No internet - retry later.")
            return@withContext Result.retry()
        }

        return@withContext try {

            val unsynced = try {
                localRepo.getUnsyncedRoadmaps()
            } catch (e: Exception) {
                Log.e("SyncWorker", "Error reading local DB: ${e.message}", e)
                return@withContext Result.retry()
            }

            if (unsynced.isEmpty()) {
                Log.i("SyncWorker", "No unsynced roadmaps.")
                return@withContext Result.success()
            }

            var transientErrors = 0
            var permanentErrors = 0
            var successCount = 0

            for (item in unsynced) {
                try {

                    val docId = firestoreRepo.saveRoadmapFromLocal(
                        item.rawPayloadJson,
                        item.outputJson
                    )

                    if (!docId.isNullOrBlank()) {
                        localRepo.markRoadmapSynced(item.id, docId)
                        successCount++
                    } else {
                        Log.w("SyncWorker", "Null docId for item=${item.id}. Retrying later.")
                        transientErrors++
                    }

                } catch (e: Exception) {

                    Log.w("SyncWorker", "Failed syncing item ${item.id}: ${e.message}", e)

                    when (e) {
                        is IOException -> transientErrors++
                        else -> {
                            permanentErrors++
                            try {
                                localRepo.appendSyncError(item.id, e.message ?: "Unknown error")
                            } catch (_: Exception) {}
                        }
                    }
                }
            }

            Log.i(
                "SyncWorker",
                "Sync summary -> success=$successCount, transient=$transientErrors, permanent=$permanentErrors"
            )

            when {
                transientErrors > 0 -> Result.retry()
                else -> Result.success()
            }

        } catch (e: Exception) {
            Log.e("SyncWorker", "Fatal worker error: ${e.message}", e)
            Result.retry()
        }
    }
}
