package com.example.agri_guideai

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.network.WeatherSummaryResponse
import com.example.agri_guideai.ui.components.ShimmerPlaceholder
import com.example.agri_guideai.ui.theme.AppGreen
import com.example.agri_guideai.ui.theme.AppGreenLight
import com.example.agri_guideai.ui.theme.HorizonGreen
import com.example.agri_guideai.ui.theme.SkyBlueSoft

@Composable
fun DashboardWeatherCard(
    summary: WeatherSummaryResponse?,
    isLoading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onOpenWeather: () -> Unit
) {
    Crossfade(targetState = Triple(isLoading, error, summary)) { state ->
        when {
            state.first -> LoadingWeatherCard()
            state.second != null -> WeatherErrorCard(state.second ?: "Weather unavailable", onRefresh)
            state.third != null -> WeatherContentCard(summary = state.third, onRefresh = onRefresh, onOpenWeather = onOpenWeather)
            else -> WeatherErrorCard("Weather data unavailable. Tap to retry.", onRefresh)
        }
    }
}

@Composable
private fun LoadingWeatherCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .background(Brush.linearGradient(listOf(SkyBlueSoft, Color.White)))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShimmerPlaceholder(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
            )
            ShimmerPlaceholder(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
            )
            ShimmerPlaceholder(
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(18.dp)
            )
        }
    }
}

@Composable
private fun WeatherErrorCard(message: String, onRefresh: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Weather data unavailable. Tap to retry.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
            Button(onClick = onRefresh) { Text("Retry") }
        }
    }
}

@Composable
private fun WeatherContentCard(
    summary: WeatherSummaryResponse?,
    onRefresh: () -> Unit,
    onOpenWeather: () -> Unit
) {
    val current = summary?.current
    val visual = WeatherAssets.visualFor(current?.weatherCode)
    val tempText = current?.temperatureC?.let { "${"%.0f".format(it)}\u00B0C" } ?: "--"
    val humidity = current?.humidity ?: 0.0
    val precip = current?.precipitation ?: 0.0
    val refreshIcon = safePainter(R.drawable.ic_refresh, WeatherAssets.fallbackUnknown)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenWeather() },
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .background(Brush.linearGradient(visual.gradient))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Weather now", fontWeight = FontWeight.Bold, color = Color(0xFF0F2F3A))
                    Text(visual.label, color = Color(0xFF1D3A45))
                }
                Spacer(modifier = Modifier.weight(1f))
                if (refreshIcon != null) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            painter = refreshIcon,
                            contentDescription = "Refresh weather",
                            tint = Color(0xFF0D4C4C)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                WeatherIcon(visual = visual, size = 68.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(tempText, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.displaySmall)
                    Text(
                        "Feels like ${current?.apparentTemperature?.let { "${"%.1f".format(it)}\u00B0C" } ?: "--"}",
                        color = Color(0xFF1D3A45)
                    )
                    Text(
                        "Lat ${summary?.lat?.formatLatLon()} | Lon ${summary?.lon?.formatLatLon()}",
                        color = Color(0xFF1E464A)
                    )
                }
                Spacer(Modifier.weight(1f))
                AnimatedFieldIcon()
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WeatherStatPill(
                    iconRes = WeatherAssets.humidityIcon,
                    label = "Humidity",
                    value = current?.humidity?.let { "${"%.0f".format(it)}%" } ?: "--",
                    accent = visual.accent,
                    modifier = Modifier.weight(1f)
                )
                WeatherStatPill(
                    iconRes = WeatherAssets.windIcon,
                    label = "Wind",
                    value = current?.windSpeed?.let { "${"%.1f".format(it)} m/s" } ?: "--",
                    accent = AppGreenLight,
                    modifier = Modifier.weight(1f)
                )
                WeatherStatPill(
                    iconRes = WeatherAssets.rainIcon,
                    label = "Rainfall",
                    value = if (precip > 0) "${"%.1f".format(precip)} mm" else "Light",
                    accent = HorizonGreen,
                    modifier = Modifier.weight(1f)
                )
            }

            InsightBadges(humidity = humidity, precip = precip)

            Button(
                onClick = onOpenWeather,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppGreen, contentColor = Color.White)
            ) {
                safePainter(R.drawable.ic_weather, WeatherAssets.fallbackUnknown)?.let {
                    Icon(painter = it, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text("Open full forecast")
            }
        }
    }
}

@Composable
private fun InsightBadges(humidity: Double, precip: Double) {
    val irrigationGood = humidity in 50.0..85.0 && precip < 5
    val fungalRisk = precip >= 8

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FarmingInsightBanner(
            message = "Today's farming insight: Keep an eye on soil moisture for even crop growth.",
            icon = WeatherAssets.farmIcon
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (irrigationGood) {
                WeatherBadge(text = "Good weather for irrigation", icon = WeatherAssets.leafIcon, tint = AppGreen)
            }
            if (fungalRisk) {
                WeatherBadge(
                    text = "Watch for fungal risk",
                    icon = R.drawable.ic_warning,
                    tint = Color(0xFFB22C2C)
                )
            }
        }
    }
}

@Composable
private fun WeatherBadge(text: String, icon: Int, tint: Color) {
    Row(
        modifier = Modifier
            .background(
                color = tint.copy(alpha = 0.12f),
                shape = RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        safePainter(icon, WeatherAssets.fallbackUnknown)?.let {
            Icon(painter = it, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Text(text, color = tint, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AnimatedFieldIcon() {
    val transition = rememberInfiniteTransition(label = "field-icon")
    val scale by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "field-scale"
    )
    Box(
        modifier = Modifier
            .size(64.dp)
            .scale(scale)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.7f), Color.Transparent)
                ),
                shape = RoundedCornerShape(18.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        safePainter(WeatherAssets.farmIcon, WeatherAssets.fallbackUnknown)?.let {
            Icon(
                painter = it,
                contentDescription = null,
                tint = AppGreen,
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

private fun Double.formatLatLon(): String = "%.3f".format(this)


