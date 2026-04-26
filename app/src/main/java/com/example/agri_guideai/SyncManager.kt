package com.example.agri_guideai

import android.content.Context
import android.util.Log
import androidx.work.*
import java.util.concurrent.TimeUnit

object SyncManager {

    private const val SYNC_WORK_TAG = "agri_sync_worker"

    // ------------------------------------------------------
    // PERIODIC SYNC (Runs every X hours)
    // ------------------------------------------------------
    fun schedulePeriodicSync(context: Context, repeatIntervalHours: Long = 6) {

        Log.i("SyncManager", "Scheduling periodic sync every $repeatIntervalHours hours.")

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)     // Needs internet
            .setRequiresBatteryNotLow(true)                    // Avoids running on low battery
            .build()

        val request = PeriodicWorkRequestBuilder<SyncWorker>(
            repeatIntervalHours,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                30,                                              // Retry after 30 seconds minimum
                TimeUnit.SECONDS
            )
            .addTag(SYNC_WORK_TAG)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SYNC_WORK_TAG,
            ExistingPeriodicWorkPolicy.KEEP,                     // Prevent duplication
            request
        )
    }

    // ------------------------------------------------------
    // IMMEDIATE SYNC (One-time, triggers instantly)
    // ------------------------------------------------------
    fun enqueueImmediateSync(context: Context) {

        Log.i("SyncManager", "Enqueuing immediate sync request.")

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.LINEAR,                            // Simpler retry pattern
                20,                                              // Retry after 20 seconds
                TimeUnit.SECONDS
            )
            .addTag("${SYNC_WORK_TAG}_immediate")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "${SYNC_WORK_TAG}_immediate",
            ExistingWorkPolicy.REPLACE,                          // Always update immediate job
            request
        )
    }
}
