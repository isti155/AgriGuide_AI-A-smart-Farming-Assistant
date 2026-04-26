package com.example.agri_guideai

import com.example.agri_guideai.network.RoadmapDay
import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.RoadmapTask
import com.example.agri_guideai.utils.computeEffectiveDayIndex
import com.example.agri_guideai.utils.mapRoadmapToUiTasks
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RoadmapUtilsTest {

    @Test
    fun `computeEffectiveDayIndex respects D plus one rule`() {
        val generationDate = LocalDate.parse("2024-01-01")
        val selectedNextDay = LocalDate.parse("2024-01-02")
        val selectedBefore = LocalDate.parse("2023-12-31")
        val selectedFuture = LocalDate.parse("2024-01-10")

        assertEquals(0, computeEffectiveDayIndex(generationDate, selectedNextDay))
        assertEquals(-1, computeEffectiveDayIndex(generationDate, generationDate))
        assertEquals(-2, computeEffectiveDayIndex(generationDate, selectedBefore))
        assertEquals(8, computeEffectiveDayIndex(generationDate, selectedFuture))
    }

    @Test
    fun `mapRoadmapToUiTasks flattens day tasks and adds dates`() {
        val response = RoadmapResponse(
            status = "success",
            generationDate = "2024-01-01",
            startDate = "2024-01-02",
            crop = "Rice",
            gpsCoordinates = listOf(1.0, 2.0),
            predictedOffsets = emptyMap(),
            weatherSnapshot = emptyMap(),
            forecastDaily = emptyMap(),
            roadmap = listOf(
                RoadmapDay(
                    dayIndex = 1,
                    date = "2024-01-02",
                    tasks = listOf(
                        RoadmapTask(
                            name = "Land preparation",
                            details = "Prep field",
                            durationMinutes = 90,
                            priority = "high",
                            materials = listOf("Hoe"),
                            weatherSensitive = true,
                            timeWindow = "06:00-08:00",
                            aiNotes = "Test"
                        )
                    )
                )
            )
        )

        val flat = mapRoadmapToUiTasks(response)
        assertEquals(1, flat.size)
        assertEquals("2024-01-02", flat.first().start)
        assertEquals(flat.first().start, flat.first().end)
        assertEquals("Land preparation", flat.first().name)
    }
}
