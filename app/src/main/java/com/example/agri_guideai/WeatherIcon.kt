package com.example.agri_guideai

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.WeatherThemeExtensions.gradientFor
import com.example.agri_guideai.ui.theme.HorizonGold
import com.example.agri_guideai.ui.theme.HorizonGreen
import com.example.agri_guideai.ui.theme.LeafyAccent
import com.example.agri_guideai.ui.theme.RainBlue
import com.example.agri_guideai.ui.theme.SkyBlueDeep
import com.example.agri_guideai.ui.theme.SkyBlueMid

enum class WeatherType { SUNNY, CLOUDY, RAIN, STORM, SNOW, WINDY, FOG, UNKNOWN }

data class WeatherVisual(
    val type: WeatherType,
    val label: String,
    @DrawableRes val iconRes: Int,
    val gradient: List<Color>,
    val accent: Color
)

object WeatherAssets {

    val humidityIcon = R.drawable.ic_weather_humidity
    val windIcon = R.drawable.ic_weather_wind
    val rainIcon = R.drawable.ic_weather_rain
    val sunnyIcon = R.drawable.ic_weather_sun
    val cloudyIcon = R.drawable.ic_weather_cloud
    val stormIcon = R.drawable.ic_weather_storm
    val snowIcon = R.drawable.ic_weather_snow
    val farmIcon = R.drawable.ic_farm_field
    val leafIcon = R.drawable.ic_leaf_outline
    val fallbackSunny = R.drawable.ic_weather_fallback_sun
    val fallbackCloud = R.drawable.ic_weather_fallback_cloud
    val fallbackRain = R.drawable.ic_weather_fallback_rain
    val fallbackWind = R.drawable.ic_weather_fallback_wind
    val fallbackUnknown = R.drawable.ic_weather_fallback_unknown

    fun visualFor(code: Int?): WeatherVisual {
        val type = when (code) {
            in 200..232 -> WeatherType.STORM
            in 300..531 -> WeatherType.RAIN
            in 600..622 -> WeatherType.SNOW
            in 700..781 -> WeatherType.FOG
            800 -> WeatherType.SUNNY
            801, 802 -> WeatherType.CLOUDY
            803, 804 -> WeatherType.CLOUDY
            else -> WeatherType.UNKNOWN
        }

        val label = when (type) {
            WeatherType.SUNNY -> "Sunny"
            WeatherType.CLOUDY -> "Partly Cloudy"
            WeatherType.RAIN -> "Rainy"
            WeatherType.STORM -> "Stormy"
            WeatherType.SNOW -> "Snowy"
            WeatherType.WINDY -> "Windy"
            WeatherType.FOG -> "Foggy"
            WeatherType.UNKNOWN -> "Weather update"
        }

        val icon = when (type) {
            WeatherType.SUNNY -> sunnyIcon
            WeatherType.CLOUDY, WeatherType.FOG -> cloudyIcon
            WeatherType.RAIN -> rainIcon
            WeatherType.STORM -> stormIcon
            WeatherType.SNOW -> snowIcon
            WeatherType.WINDY -> windIcon
            WeatherType.UNKNOWN -> fallbackUnknown
        }

        val accent = when (type) {
            WeatherType.SUNNY -> HorizonGold
            WeatherType.RAIN, WeatherType.STORM -> RainBlue
            WeatherType.SNOW -> SkyBlueMid
            WeatherType.WINDY -> HorizonGreen
            WeatherType.FOG -> SkyBlueMid
            WeatherType.CLOUDY -> SkyBlueDeep
            WeatherType.UNKNOWN -> LeafyAccent
        }

        return WeatherVisual(
            type = type,
            label = label,
            iconRes = icon,
            gradient = gradientFor(type),
            accent = accent
        )
    }
}

@Composable
fun WeatherIcon(
    visual: WeatherVisual,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    animated: Boolean = true
) {
    val fallbackId = when (visual.type) {
        WeatherType.SUNNY -> WeatherAssets.fallbackSunny
        WeatherType.CLOUDY, WeatherType.FOG -> WeatherAssets.fallbackCloud
        WeatherType.RAIN, WeatherType.STORM -> WeatherAssets.fallbackRain
        WeatherType.WINDY -> WeatherAssets.fallbackWind
        WeatherType.SNOW -> WeatherAssets.snowIcon
        WeatherType.UNKNOWN -> WeatherAssets.fallbackUnknown
    }
    val painter = safePainter(visual.iconRes, fallbackId = fallbackId)
    val transition = rememberInfiniteTransition(label = "weather-icon-pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "weather-icon-scale"
    )

    val iconPainter = painter ?: rememberVectorPainter(image = Icons.Outlined.WbSunny)

    Image(
        painter = iconPainter,
        contentDescription = visual.label,
        modifier = modifier
            .size(size)
            .scale(if (animated) scale else 1f)
    )
}

@Composable
fun safePainter(@DrawableRes resourceId: Int?, @DrawableRes fallbackId: Int = WeatherAssets.fallbackUnknown): Painter? {
    val primary = resourceId?.let { runCatching { painterResource(id = it) }.getOrNull() }
    if (primary != null) return primary
    return runCatching { painterResource(id = fallbackId) }.getOrNull()
}

@Composable
fun safePainterResource(@DrawableRes id: Int?): Painter? = safePainter(id)
