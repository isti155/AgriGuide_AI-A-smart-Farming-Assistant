package com.example.agri_guideai.utils

import com.example.agri_guideai.InsightData
import com.example.agri_guideai.R
import com.example.agri_guideai.iconStringToDrawable
import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.RoadmapTask
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit


fun computeInsights(roadmap: RoadmapResponse, flatTasks: List<RoadmapTask>): List<InsightData> {

    val insights = mutableListOf<InsightData>()
    val sdf = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val today = LocalDate.now()

    // 1 - Next Task
    val nextTask = flatTasks
        .filter { !it.start.isNullOrBlank() }
        .sortedBy { it.start }
        .firstOrNull {
            runCatching { LocalDate.parse(it.start, sdf) }.getOrNull()?.let { date -> date >= today } == true
        }

    if (nextTask != null) {
        insights.add(
            InsightData(
                icon = iconStringToDrawable(nextTask.icon),
                title = "Next Task",
                description = "${nextTask.name} on ${nextTask.start}"
            )
        )
    } else {
        insights.add(
            InsightData(
                icon = R.drawable.ic_check_circle,
                title = "No Upcoming Tasks",
                description = "You are up to date"
            )
        )
    }


    // 2 - Days until Harvest
    val harvestTask = flatTasks.find {
        it.name.contains("harvest", ignoreCase = true)
    }

    if (harvestTask != null) {
        val harvestDate = runCatching { LocalDate.parse(harvestTask.start, sdf) }.getOrNull()
        val days = if (harvestDate != null) ChronoUnit.DAYS.between(today, harvestDate) else null

        days?.let {
            insights.add(
                InsightData(
                    icon = R.drawable.ic_harvest,
                    title = "Harvest in",
                    description = "$days days"
                )
            )
        }
    }


    // 3 - Irrigation event count
    val irrigationCount = flatTasks.count {
        it.name.contains("irrigation", ignoreCase = true)
    }

    insights.add(
        InsightData(
            icon = R.drawable.ic_irrigation,
            title = "Irrigation Events",
            description = "$irrigationCount total"
        )
    )


    // 4 - Weather Insight
    val rain7 = (roadmap.weatherSnapshot?.get("next7_rain_mm") as? Number)?.toDouble() ?: 0.0

    if (rain7 > 20) {
        insights.add(
            InsightData(
                icon = R.drawable.ic_rain,
                title = "Rain Expected",
                description = "High rainfall next 7 days (${rain7}mm)"
            )
        )
    } else {
        insights.add(
            InsightData(
                icon = R.drawable.ic_sunny,
                title = "Weather Forecast",
                description = "${rain7}mm rain expected in next 7 days"
            )
        )
    }

    return insights
}
