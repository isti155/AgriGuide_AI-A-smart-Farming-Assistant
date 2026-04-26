package com.example.agri_guideai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.network.CurrentConditions
import com.example.agri_guideai.ui.theme.AppGreen
import com.example.agri_guideai.ui.theme.AppGreenLight
import com.example.agri_guideai.ui.theme.BackgroundLight
import com.example.agri_guideai.ui.theme.HorizonGold
import com.example.agri_guideai.ui.theme.SkyBlueMid
import com.example.agri_guideai.ui.theme.SkyBlueSoft

@Composable
fun GPSCard(
    lat: Double?,
    lon: Double?,
    isGettingLocation: Boolean,
    error: String?,
    requestGPS: () -> Unit,
    setDhaka: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.horizontalGradient(
                        listOf(AppGreen.copy(alpha = 0.12f), SkyBlueSoft, HorizonGold.copy(alpha = 0.18f))
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Location access", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(
                "Lat: ${lat?.let { "%.4f".format(it) } ?: "--"}  |  Lon: ${lon?.let { "%.4f".format(it) } ?: "--"}",
                color = Color(0xFF2E3A3A)
            )
            AnimatedVisibility(visible = error != null, enter = fadeIn(), exit = fadeOut()) {
                Text(error ?: "", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = requestGPS,
                    enabled = !isGettingLocation,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AppGreenLight)
                ) {
                    safePainterResource(R.drawable.ic_location)?.let {
                        Icon(
                            painter = it,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (isGettingLocation) "Fetching..." else "Use GPS")
                }
                OutlinedButton(
                    onClick = setDhaka,
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, AppGreen)
                ) {
                    Text("Use Dhaka", color = AppGreen, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun CurrentWeatherCard(
    current: CurrentConditions?,
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null
) {
    val visual = WeatherAssets.visualFor(current?.weatherCode)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            modifier = Modifier
                .background(Brush.linearGradient(visual.gradient))
                .padding(18.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WeatherIcon(visual = visual, size = 64.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Current Weather", fontWeight = FontWeight.Bold, color = Color(0xFF0F2733))
                        Text(visual.label, color = Color(0xFF1D3A45))
                    }
                    Spacer(Modifier.weight(1f))
                    onRefresh?.let {
                        val painter = safePainterResource(R.drawable.ic_refresh)
                        IconButton(onClick = it, modifier = Modifier.size(32.dp), enabled = painter != null) {
                            painter?.let { p ->
                                Icon(
                                    painter = p,
                                    contentDescription = "Refresh weather",
                                    tint = Color(0xFF0D4C4C)
                                )
                            }
                        }
                    }
                }

                val temp = current?.temperatureC?.let { "%.1f\u00B0C".format(it) } ?: "--"
                val feels = current?.apparentTemperature?.let { "%.1f\u00B0C".format(it) } ?: "--"
                Text(temp, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.displaySmall)
                Text("Feels like $feels", color = Color(0xFF1D3A45))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    WeatherStatPill(
                        iconRes = WeatherAssets.humidityIcon,
                        label = "Humidity",
                        value = current?.humidity?.let { "%.0f%%".format(it) } ?: "--",
                        accent = visual.accent,
                        modifier = Modifier.weight(1f)
                    )
                    WeatherStatPill(
                        iconRes = WeatherAssets.windIcon,
                        label = "Wind",
                        value = current?.windSpeed?.let { "%.1f m/s".format(it) } ?: "--",
                        accent = Color(0xFF1A8DBA),
                        modifier = Modifier.weight(1f)
                    )
                    WeatherStatPill(
                        iconRes = WeatherAssets.rainIcon,
                        label = "Rainfall",
                        value = current?.precipitation?.let { "%.1f mm".format(it) } ?: "--",
                        accent = HorizonGold,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun HourlyWeatherCard(item: HourlyDisplay) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier
            .width(120.dp)
            .height(110.dp)
            .shadow(6.dp, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(BackgroundLight, SkyBlueSoft.copy(alpha = 0.5f))
                    )
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(item.timeLabel, fontWeight = FontWeight.SemiBold, color = Color(0xFF163033))
            val precip = item.precipMm?.let { "%.1f".format(it) } ?: "--"
            LinearProgressIndicator(
                progress = ((item.precipMm ?: 0.0) / 10.0).coerceIn(0.0, 1.0).toFloat(),
                modifier = Modifier.fillMaxWidth(),
                color = SkyBlueMid
            )
            Text("Precip: $precip mm", color = Color(0xFF345F66))
        }
    }
}

@Composable
fun WeeklyWeatherCard(item: DailyDisplay) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(SkyBlueSoft, Color.White)
                    )
                )
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(item.dateLabel, fontWeight = FontWeight.SemiBold)
                val rain = item.precipMm?.let { "%.1f".format(it) } ?: "--"
                Text("Rain: $rain mm", color = Color.Gray)
                LinearProgressIndicator(
                    progress = ((item.precipMm ?: 0.0) / 20.0).coerceIn(0.0, 1.0).toFloat(),
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .padding(top = 6.dp),
                    color = AppGreenLight
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Max: ${item.maxTemp?.let { "%.1f\u00B0C".format(it) } ?: "--"}", fontWeight = FontWeight.SemiBold)
                Text("Min: ${item.minTemp?.let { "%.1f\u00B0C".format(it) } ?: "--"}", color = Color.Gray)
            }
        }
    }
}

@Composable
fun ErrorCard(message: String, retry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                safePainterResource(R.drawable.ic_warning)?.let {
                    Icon(
                        painter = it,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("Weather data unavailable. Tap to retry.", fontWeight = FontWeight.Bold)
            }
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
            Button(
                onClick = retry,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onErrorContainer)
            ) {
                Text("Retry", color = MaterialTheme.colorScheme.errorContainer)
            }
        }
    }
}

@Composable
fun WeatherStatPill(
    iconRes: Int,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.82f),
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.18f),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    safePainterResource(iconRes)?.let {
                        Icon(
                            painter = it,
                            contentDescription = label,
                            tint = accent
                        )
                    }
                }
            }
            Column {
                Text(label, fontSize = MaterialTheme.typography.labelSmall.fontSize, color = Color.Gray)
                Text(value, fontWeight = FontWeight.Bold, color = Color(0xFF0F2733))
            }
        }
    }
}

@Composable
fun FarmingInsightBanner(message: String, icon: Int = WeatherAssets.leafIcon) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFEDF9F1),
        border = BorderStroke(1.dp, AppGreen.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            safePainterResource(icon)?.let {
                Icon(painter = it, contentDescription = null, tint = AppGreen)
            }
            Column {
                Text("Farmer Tip", fontWeight = FontWeight.SemiBold, color = AppGreen)
                Text(message, color = Color(0xFF274138))
            }
        }
    }
}
