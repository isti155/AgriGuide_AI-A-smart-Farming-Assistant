package com.example.agri_guideai.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.*
import com.example.agri_guideai.network.RoadmapTask
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object NotificationScheduler {

    /**
     * Schedules a reminder for the given roadmap task.
     * The default reminder is scheduled at 9:00 AM local time on task.start - 1 day.
     */
    fun scheduleReminderForTask(context: Context, task: RoadmapTask) {
        // Basic safety: require a start date
        val start = try { LocalDate.parse(task.start) } catch (e: Exception) { return }
        val reminderDate = start.minusDays(1) // 1 day before
        val reminderTime = task.timeWindow.split("-").firstOrNull()?.let {
            runCatching { LocalTime.parse(it.trim()) }.getOrNull()
        } ?: LocalTime.of(9, 0)
        scheduleForDateTime(context, task, reminderDate, reminderTime)
    }

    fun scheduleForDateTime(context: Context, task: RoadmapTask, date: LocalDate, time: LocalTime) {
        val now = java.time.ZonedDateTime.now()
        val scheduleZdt = date.atTime(time).atZone(ZoneId.systemDefault())
        val delayMillis = java.time.Duration.between(now, scheduleZdt).toMillis()
        val finalDelay = if (delayMillis < 0) 0L else delayMillis

        val data = workDataOf(
            "task_name" to task.name,
            "task_details" to (task.details ?: ""),
            "task_date" to task.start
        )

        val request = OneTimeWorkRequestBuilder<TaskNotificationWorker>()
            .setInitialDelay(finalDelay, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()

        WorkManager.getInstance(context).enqueue(request)
    }
}
