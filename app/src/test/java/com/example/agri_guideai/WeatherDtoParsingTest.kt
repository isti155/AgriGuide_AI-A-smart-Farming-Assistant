package com.example.agri_guideai

import com.example.agri_guideai.network.OpenWeatherCurrentResponse
import com.example.agri_guideai.network.OpenWeatherForecastResponse
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class WeatherDtoParsingTest {

    private val gson = Gson()

    @Test
    fun `parses sample openweather json without crashing`() {
        val currentJson = """
            {"main":{"temp":30.5,"humidity":65,"feels_like":31.0},
             "wind":{"speed":3.5},
             "weather":[{"id":800}],
             "dt":1733726400}
        """.trimIndent()

        val forecastJson = """
            {"list":[
                {"dt":1733726400,"dt_txt":"2024-12-09 12:00:00",
                 "main":{"temp_min":28.0,"temp_max":31.0},
                 "rain":{"3h":1.2}},
                {"dt":1733736400,"dt_txt":"2024-12-09 15:00:00",
                 "main":{"temp_min":27.0,"temp_max":29.0}}
            ]}
        """.trimIndent()

        val current = gson.fromJson(currentJson, OpenWeatherCurrentResponse::class.java)
        val forecast = gson.fromJson(forecastJson, OpenWeatherForecastResponse::class.java)

        assertNotNull(current)
        assertNotNull(forecast.list)
        assertEquals(800, current.weather?.firstOrNull()?.id)

        val visual = WeatherAssets.visualFor(current.weather?.firstOrNull()?.id)
        assertEquals(WeatherType.SUNNY, visual.type)
    }
}
