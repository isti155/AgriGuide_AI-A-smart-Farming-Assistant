package com.example.agri_guideai.utils

import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.RoadmapTask
import java.time.LocalDate
import java.time.temporal.ChronoUnit

fun computeEffectiveDayIndex(generationDate: LocalDate, selectedDate: LocalDate): Int {
    return (ChronoUnit.DAYS.between(generationDate, selectedDate)).toInt() - 1
}

fun mapRoadmapToUiTasks(response: RoadmapResponse): List<RoadmapTask> {
    response.roadmapDays?.let { days ->
        return days.flatMap { day ->
            day.tasks.map { task ->
                task.copy(start = day.date, end = day.date)
            }
        }
    }

    val tasks = response.roadmap ?: emptyList()
    return tasks.map { task ->
        val date = task.start ?: response.startDate
        task.copy(start = date, end = task.end ?: date)
    }
}
