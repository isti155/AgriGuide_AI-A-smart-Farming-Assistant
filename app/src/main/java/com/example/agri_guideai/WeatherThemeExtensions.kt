package com.example.agri_guideai

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.ui.theme.HorizonGreen
import com.example.agri_guideai.ui.theme.HorizonGold
import com.example.agri_guideai.ui.theme.SkyBlueDeep
import com.example.agri_guideai.ui.theme.SkyBlueMid
import com.example.agri_guideai.ui.theme.SkyBlueSoft
import com.example.agri_guideai.ui.theme.StormIndigo

/**
 * Lightweight helpers to keep weather gradients consistent across cards/screens.
 */
object WeatherThemeExtensions {

    val SunnyGradient = listOf(SkyBlueSoft, SkyBlueMid, HorizonGold)
    val CloudyGradient = listOf(SkyBlueSoft, SkyBlueMid, SkyBlueDeep)
    val StormGradient = listOf(StormIndigo, SkyBlueDeep)
    val RainGradient = listOf(SkyBlueSoft, SkyBlueDeep)
    val WindyGradient = listOf(SkyBlueSoft, HorizonGreen)

    fun gradientFor(type: WeatherType): List<Color> = when (type) {
        WeatherType.SUNNY -> SunnyGradient
        WeatherType.RAIN -> RainGradient
        WeatherType.STORM -> StormGradient
        WeatherType.CLOUDY -> CloudyGradient
        WeatherType.WINDY -> WindyGradient
        WeatherType.FOG -> CloudyGradient
        WeatherType.SNOW -> listOf(SkyBlueSoft, Color.White)
        WeatherType.UNKNOWN -> CloudyGradient
    }
}

fun Brush.Companion.weather(colors: List<Color>): Brush =
    Brush.linearGradient(colors, tileMode = TileMode.Clamp)

fun Modifier.weatherHighlight(colors: List<Color>): Modifier = this.drawBehind {
    val brush = Brush.linearGradient(
        colors = colors,
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    drawRoundRect(
        brush = brush,
        size = size,
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx(), 18.dp.toPx())
    )
}
