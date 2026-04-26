package com.example.agri_guideai

import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object IrrigationUtils {

    private const val PREFS = "irrigation_prefs"
    private const val KEY_CROP = "crop"
    private const val KEY_SOIL_MOISTURE = "soil_moisture"
    private const val KEY_LAST_IRRIGATION = "last_irrigation"
    private const val KEY_AREA = "area"
    private const val KEY_TIME = "time"

    fun waterSensitivity(crop: String): String {
        val high = setOf("Rice", "Jute", "Banana", "Sugarcane", "Watermelon")
        val low = setOf("Millet", "Mustard", "Lentils", "Coriander")
        return when {
            high.contains(crop) -> "high"
            low.contains(crop) -> "low"
            else -> "medium"
        }
    }

    fun thresholdForCrop(crop: String): Double = when (waterSensitivity(crop)) {
        "high" -> 60.0
        "medium" -> 45.0
        else -> 35.0
    }

    fun estimateWaterLiters(areaHa: Double, crop: String): Int {
        val m3perHa = when (waterSensitivity(crop)) {
            "high" -> 6000.0
            "medium" -> 4200.0
            else -> 2800.0
        }
        val liters = (m3perHa * areaHa).toInt()
        return liters.coerceIn(0, 2_000_000)
    }

    fun shouldDelayForRain(rainTomorrowMm: Double, delayThresholdMm: Double = 5.0): Boolean =
        rainTomorrowMm >= delayThresholdMm

    fun shouldIrrigateNow(soilMoisture: Double, threshold: Double, rainTomorrowMm: Double = 0.0): Boolean =
        soilMoisture < threshold && rainTomorrowMm < 3.0

    fun computeNextIrrigationDate(
        soilMoisture: Double,
        threshold: Double,
        dailyDepletion: Double,
        rainNext3d: Double,
        today: LocalDate = LocalDate.now()
    ): LocalDate {
        val effectiveMoisture = soilMoisture + (rainNext3d * 0.6)
        val days = ((effectiveMoisture - threshold) / dailyDepletion).coerceAtLeast(1.0)
        return today.plusDays(days.toLong())
    }

    fun buildRecommendation(
        crop: String,
        soilMoisture: Double,
        fieldAreaHa: Double,
        rainTomorrow: Double,
        rainNext3d: Double,
        thresholdOverride: Double? = null
    ): IrrigationRecommendation {
        val threshold = thresholdOverride ?: thresholdForCrop(crop)
        val dailyDepletion = when (waterSensitivity(crop)) {
            "high" -> 3.0
            "medium" -> 2.2
            else -> 1.5
        }

        return when {
            shouldIrrigateNow(soilMoisture, threshold, rainTomorrow) -> {
                IrrigationRecommendation(
                    type = IrrigationRecommendationType.IRRIGATE_NOW,
                    date = LocalDate.now(),
                    reason = "Soil moisture ${"%.1f".format(soilMoisture)}% below safe ${"%.0f".format(threshold)}%",
                    suggestedVolumeLiters = estimateWaterLiters(fieldAreaHa, crop),
                    confidence = 0.9
                )
            }

            shouldDelayForRain(rainTomorrow) -> {
                IrrigationRecommendation(
                    type = IrrigationRecommendationType.DELAY,
                    date = LocalDate.now().plusDays(1),
                    reason = "Rain expected tomorrow (${rainTomorrow}mm).",
                    suggestedVolumeLiters = 0,
                    confidence = 0.82
                )
            }

            else -> {
                val next = computeNextIrrigationDate(
                    soilMoisture = soilMoisture,
                    threshold = threshold,
                    dailyDepletion = dailyDepletion,
                    rainNext3d = rainNext3d
                )
                IrrigationRecommendation(
                    type = IrrigationRecommendationType.SCHEDULE,
                    date = next,
                    reason = "Projected to reach ${"%.0f".format(threshold)}% on ${next}.",
                    suggestedVolumeLiters = estimateWaterLiters(fieldAreaHa, crop),
                    confidence = 0.76
                )
            }
        }
    }

    fun savePlannerSettings(
        context: Context,
        crop: String,
        soilMoisture: Double,
        lastIrr: LocalDate,
        area: String,
        time: String
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString(KEY_CROP, crop)
            putFloat(KEY_SOIL_MOISTURE, soilMoisture.toFloat())
            putString(KEY_LAST_IRRIGATION, lastIrr.toString())
            putString(KEY_AREA, area)
            putString(KEY_TIME, time)
            apply()
        }
    }

    fun loadPlannerSettings(context: Context): Map<String, Any?> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return mapOf(
            KEY_CROP to prefs.getString(KEY_CROP, null),
            KEY_SOIL_MOISTURE to prefs.getFloat(KEY_SOIL_MOISTURE, 40f).toDouble(),
            KEY_LAST_IRRIGATION to prefs.getString(KEY_LAST_IRRIGATION, LocalDate.now().minusDays(3).toString()),
            KEY_AREA to prefs.getString(KEY_AREA, "0.5"),
            KEY_TIME to prefs.getString(KEY_TIME, "07:00")
        )
    }

    /** Schedules a daily worker to fire a notification when the target date is reached. */
    fun scheduleIrrigationReminder(
        context: Context,
        date: LocalDate,
        timeHHmm: String,
        reminderId: String
    ) {
        val now = LocalDate.now()
        val daysUntil = java.time.temporal.ChronoUnit.DAYS.between(now, date).coerceAtLeast(0)

        val data = workDataOf(
            "target_date" to date.toString(),
            "reminder_id" to reminderId,
            "title" to "Irrigation Reminder",
            "message" to "Time to irrigate your field ($date at $timeHHmm)"
        )

        val request = PeriodicWorkRequestBuilder<IrrigationWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(daysUntil, TimeUnit.DAYS)
            .setInputData(data)
            .addTag(reminderId)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            reminderId,
            ExistingPeriodicWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelIrrigationReminder(context: Context, reminderId: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(reminderId)
    }

    fun sendNotification(
        context: Context,
        title: String,
        message: String,
        notificationId: Int = 1001
    ) {
        val channelId = "agriguide_task_channel"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setContentTitle(title)
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_irrigation)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    }
}
