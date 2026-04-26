package com.example.agri_guideai.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.agri_guideai.utils.NotificationUtils

class TaskNotificationWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val name = inputData.getString("task_name") ?: "Task Reminder"
        val details = inputData.getString("task_details") ?: ""
        val date = inputData.getString("task_date") ?: ""
        val title = "$name - ${date}"
        // Use your existing NotificationUtils to show notification
        try {
            NotificationUtils.showNotification(applicationContext, title, details)
            return Result.success()
        } catch (e: Exception) {
            return Result.retry()
        }
    }
}
