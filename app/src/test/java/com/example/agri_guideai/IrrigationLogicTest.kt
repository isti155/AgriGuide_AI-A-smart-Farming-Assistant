package com.example.agri_guideai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class IrrigationLogicTest {

    @Test
    fun `should irrigate now when moisture below threshold and no rain`() {
        assertTrue(IrrigationUtils.shouldIrrigateNow(35.0, 40.0, rainTomorrowMm = 0.0))
        assertFalse(IrrigationUtils.shouldIrrigateNow(45.0, 40.0, rainTomorrowMm = 0.0))
    }

    @Test
    fun `should delay when rain above threshold`() {
        assertTrue(IrrigationUtils.shouldDelayForRain(6.0))
        assertFalse(IrrigationUtils.shouldDelayForRain(2.0))
    }

    @Test
    fun `compute next irrigation date respects depletion and rainfall`() {
        val today = LocalDate.of(2024, 1, 1)
        val dateNoRain = IrrigationUtils.computeNextIrrigationDate(
            soilMoisture = 60.0,
            threshold = 40.0,
            dailyDepletion = 2.0,
            rainNext3d = 0.0,
            today = today
        )
        assertEquals(LocalDate.of(2024, 1, 11), dateNoRain)

        val dateWithRain = IrrigationUtils.computeNextIrrigationDate(
            soilMoisture = 60.0,
            threshold = 40.0,
            dailyDepletion = 2.0,
            rainNext3d = 10.0,
            today = today
        )
        // extra rain extends interval; date should not be earlier than base
        assertTrue(dateWithRain.isAfter(dateNoRain) || dateWithRain.isEqual(dateNoRain))
    }
}
