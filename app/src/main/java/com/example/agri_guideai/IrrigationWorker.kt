package com.example.agri_guideai

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Worker that runs daily, checks whether the target date is reached and sends a notification.
 * Uses inputData: "target_date", "reminder_id", "title", "message"
 */
class IrrigationWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val target = inputData.getString("target_date") ?: return@withContext Result.success()
            val title = inputData.getString("title") ?: "Irrigation Reminder"
            val message = inputData.getString("message") ?: "Time to irrigate your field."

            val targetDate = LocalDate.parse(target)
            val today = LocalDate.now()

            if (!today.isBefore(targetDate)) {
                // Fire notification
                IrrigationUtils.sendNotification(applicationContext, title, message, notificationId = targetDate.hashCode())
                // Optionally cancel future repeats for this reminder tag (one-off behaviour)
                val reminderId = inputData.getString("reminder_id")
                reminderId?.let { IrrigationUtils.cancelIrrigationReminder(applicationContext, it) }
            }

            Result.success()
        } catch (e: Exception) {
            Result.failure()
        }
    }
}
