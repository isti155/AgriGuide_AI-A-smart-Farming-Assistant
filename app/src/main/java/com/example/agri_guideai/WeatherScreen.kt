package com.example.agri_guideai

import android.Manifest
import android.content.Context
import android.location.Geocoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.agri_guideai.network.CurrentConditions
import com.example.agri_guideai.ui.components.SessionUserHeader
import com.example.agri_guideai.ui.components.ShimmerPlaceholder
import com.example.agri_guideai.ui.theme.AppGreen
import com.example.agri_guideai.ui.theme.AppGreenLight
import com.example.agri_guideai.ui.theme.BackgroundLight
import com.example.agri_guideai.ui.theme.SkyBlueMid
import com.example.agri_guideai.ui.theme.SkyBlueSoft
import com.example.agri_guideai.utils.NetworkUtil
import com.example.agri_guideai.utils.getCurrentLocationSuspend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class HourlyDisplay(val timeLabel: String, val precipMm: Double?)
data class DailyDisplay(val dateLabel: String, val maxTemp: Double?, val minTemp: Double?, val precipMm: Double?)

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(navController: NavController, viewModel: WeatherViewModel = viewModel()) {

    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var lat by remember { mutableStateOf<Double?>(null) }
    var lon by remember { mutableStateOf<Double?>(null) }
    var locationLabel by remember { mutableStateOf<String?>(null) }

    var isGettingLocation by remember { mutableStateOf(false) }
    var hasRequestedWeather by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<String?>(null) }

    val uiState by viewModel.uiState.collectAsStateWithLifecycleSafe()

    val bgBrush = Brush.verticalGradient(
        listOf(SkyBlueSoft, BackgroundLight, Color.White)
    )

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted =
            perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        if (!granted) {
            locationError = "Location permission required."
            return@rememberLauncherForActivityResult
        }

        scope.launch {
            try {
                isGettingLocation = true
                val loc = getCurrentLocationSuspend(context)
                lat = loc.latitude
                lon = loc.longitude
            } catch (e: Exception) {
                locationError = e.message
            } finally {
                isGettingLocation = false
            }
        }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    fun loadWeather() {
        val la = lat
        val lo = lon

        if (la == null || lo == null) {
            locationError = "Please fetch GPS first."
            return
        }

        hasRequestedWeather = true

        if (!NetworkUtil.isInternetAvailable(context)) {
            locationError = "No internet available."
            return
        }

        viewModel.loadWeather(la, lo, 7)
    }

    LaunchedEffect(lat, lon) {
        val la = lat
        val lo = lon
        if (la != null && lo != null) {
            locationLabel = formatLatLon(la, lo)
            locationLabel = resolveLocationName(context, la, lo) ?: locationLabel
            if (!hasRequestedWeather) {
                loadWeather()
            }
        }
    }

    val dailyItems: List<DailyDisplay> = remember(uiState.summary) {
        val formatter = DateTimeFormatter.ISO_LOCAL_DATE
        uiState.summary?.daily
            ?.toList()
            ?.sortedBy { it.first }
            ?.map { (dateStr, w) ->
                val label = try {
                    val date = LocalDate.parse(dateStr, formatter)
                    date.dayOfWeek.name.lowercase().replaceFirstChar { it.titlecase() } + ", ${date.monthValue}/${date.dayOfMonth}"
                } catch (_: Exception) {
                    dateStr
                }
                DailyDisplay(
                    dateLabel = label,
                    maxTemp = w.tempMax,
                    minTemp = w.tempMin,
                    precipMm = w.precip
                )
            } ?: emptyList()
    }

    val hourlyItems: List<HourlyDisplay> = remember(uiState.summary) {
        uiState.summary?.hourly
            ?.toList()
            ?.sortedBy { it.first }
            ?.take(12)
            ?.map { (ts, w) ->
                val label = ts.substringAfterLast("T", ts).take(5)
                HourlyDisplay(label.ifEmpty { ts }, w.precip)
            } ?: emptyList()
    }

    val heroVisual = WeatherAssets.visualFor(uiState.summary?.current?.weatherCode)
    val farmerTip = remember(heroVisual.type, uiState.summary?.current) {
        when (heroVisual.type) {
            WeatherType.SUNNY -> "Ideal for drying crops and field inspection."
            WeatherType.RAIN -> "Delay fertilizer application to avoid washout."
            WeatherType.STORM -> "Secure equipment and postpone spraying."
            WeatherType.WINDY -> "Avoid pesticide spraying in strong winds."
            else -> "Monitor soil moisture and plan light tasks."
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Weather Forecast", fontWeight = FontWeight.Bold)
                        val subtitle = locationLabel ?: lat?.let { la -> lon?.let { lo -> formatLatLon(la, lo) } }
                        subtitle?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        safePainterResource(R.drawable.ic_arrow_back)?.let {
                            Icon(it, contentDescription = null)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { loadWeather() }, enabled = !uiState.isLoading) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                    }
                    SessionUserHeader(modifier = Modifier.padding(end = 8.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush),
        containerColor = Color.Transparent
    ) { padding ->

        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(bgBrush)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(16.dp)
            ) {

                item {
                    GPSCard(
                        lat = lat,
                        lon = lon,
                        isGettingLocation = isGettingLocation,
                        error = locationError,
                        requestGPS = {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                        setDhaka = {
                            lat = 23.8103
                            lon = 90.4125
                        }
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = { },
                            label = { Text("Eco sky view", fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.Outlined.WbSunny, contentDescription = null) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = Color.White.copy(alpha = 0.6f))
                        )
                        Button(
                            onClick = { loadWeather() },
                            enabled = lat != null && lon != null && !uiState.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = AppGreen)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (uiState.isLoading) "Loading..." else "Refresh Weather")
                        }
                    }
                }

                item {
                    Crossfade(uiState.isLoading) { loading ->
                        if (loading) {
                            ShimmerPlaceholder(
                                Modifier
                                    .fillMaxWidth()
                                    .height(220.dp)
                            )
                        } else {
                            CurrentWeatherCard(
                                current = uiState.summary?.current,
                                onRefresh = { loadWeather() }
                            )
                        }
                    }
                }

                item {
                    WeatherMetricsRow(uiState.summary?.current)
                }

                item {
                    FarmerTipsForToday(
                        tip = farmerTip,
                        humidity = uiState.summary?.current?.humidity,
                        wind = uiState.summary?.current?.windSpeed,
                        precip = uiState.summary?.current?.precipitation
                    )
                }

                item {
                    RainAndTempGauges(current = uiState.summary?.current)
                }

                if (hourlyItems.isNotEmpty()) {
                    item {
                        Text("Hourly (next 12 hours)", fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(hourlyItems) { HourlyWeatherCard(it) }
                        }
                    }
                }

                if (dailyItems.isNotEmpty()) {
                    item {
                        Text("7-Day Forecast", fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(dailyItems) { WeeklyForecastChip(it) }
                        }
                    }
                }

                item {
                    SunCycleCard()
                }

                item {
                    AnimatedVisibility(
                        visible = locationError != null || uiState.error != null,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        ErrorCard(locationError ?: uiState.error ?: "Weather data unavailable. Tap to retry.") { loadWeather() }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherMetricsRow(current: CurrentConditions?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        WeatherStatPill(
            iconRes = WeatherAssets.humidityIcon,
            label = "Humidity",
            value = current?.humidity?.let { "${"%.0f".format(it)}%" } ?: "--",
            accent = AppGreenLight,
            modifier = Modifier.weight(1f)
        )
        WeatherStatPill(
            iconRes = WeatherAssets.windIcon,
            label = "Wind",
            value = current?.windSpeed?.let { "${"%.1f".format(it)} m/s" } ?: "--",
            accent = SkyBlueMid,
            modifier = Modifier.weight(1f)
        )
        WeatherStatPill(
            iconRes = WeatherAssets.rainIcon,
            label = "Precip",
            value = current?.precipitation?.let { "${"%.1f".format(it)} mm" } ?: "--",
            accent = AppGreen,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun RainAndTempGauges(current: CurrentConditions?) {
    val temp = current?.temperatureC ?: 0.0
    val humidity = current?.humidity ?: 0.0
    val precip = current?.precipitation ?: 0.0
    val wind = current?.windSpeed ?: 0.0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.7f), shape = RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Field readiness", fontWeight = FontWeight.Bold)
        GaugeRow(
            title = "Rain probability",
            value = (precip / 15.0).coerceIn(0.0, 1.0),
            accent = SkyBlueMid,
            trailing = "${"%.1f".format(precip)} mm",
            iconRes = WeatherAssets.rainIcon
        )
        GaugeRow(
            title = "Temperature gauge",
            value = ((temp + 10) / 50.0).coerceIn(0.0, 1.0),
            accent = AppGreen,
            trailing = "${"%.1f".format(temp)}\u00B0C",
            iconRes = WeatherAssets.sunnyIcon
        )
        GaugeRow(
            title = "Humidity droplet",
            value = (humidity / 100.0).coerceIn(0.0, 1.0),
            accent = AppGreenLight,
            trailing = "${"%.0f".format(humidity)}%",
            iconRes = WeatherAssets.humidityIcon
        )
        GaugeRow(
            title = "Wind direction",
            value = (wind / 15.0).coerceIn(0.0, 1.0),
            accent = Color(0xFF1A8DBA),
            trailing = "${"%.1f".format(wind)} m/s | N/A dir",
            iconRes = WeatherAssets.windIcon
        )
    }
}

@Composable
private fun GaugeRow(title: String, value: Double, accent: Color, trailing: String, iconRes: Int? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (iconRes != null) {
                    safePainterResource(iconRes)?.let {
                        Icon(
                            painter = it,
                            contentDescription = title,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(title, fontWeight = FontWeight.Medium)
            }
            Text(trailing, color = Color.Gray)
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = value.toFloat(),
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(10.dp)),
            color = accent,
            trackColor = accent.copy(alpha = 0.2f)
        )
    }
}

@Composable
private fun FarmerTipsForToday(tip: String, humidity: Double?, wind: Double?, precip: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FarmingInsightBanner(message = tip, icon = WeatherAssets.leafIcon)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            val humidityFlag = humidity ?: 0.0
            val precipFlag = precip ?: 0.0
            if (humidityFlag > 70 && precipFlag < 5) {
                WeatherBadge(text = "Good weather for irrigation", icon = WeatherAssets.humidityIcon, tint = AppGreen)
            }
            if (precipFlag > 6) {
                WeatherBadge(text = "Watch for fungal risk", icon = R.drawable.ic_warning, tint = Color(0xFFB22C2C))
            }
            if ((wind ?: 0.0) > 8) {
                WeatherBadge(text = "Avoid pesticide spraying", icon = WeatherAssets.windIcon, tint = Color(0xFF1A8DBA))
            }
        }
    }
}

@Composable
private fun WeeklyForecastChip(item: DailyDisplay) {
    Column(
        modifier = Modifier
            .width(150.dp)
            .background(
                Brush.verticalGradient(listOf(SkyBlueSoft, Color.White)),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(item.dateLabel, fontWeight = FontWeight.SemiBold)
        Text("Max: ${item.maxTemp?.let { "${"%.1f".format(it)}\u00B0C" } ?: "--"}", color = Color(0xFF1D3A45))
        Text("Min: ${item.minTemp?.let { "${"%.1f".format(it)}\u00B0C" } ?: "--"}", color = Color.Gray)
        GaugeRow(
            title = "Rain",
            value = ((item.precipMm ?: 0.0) / 15.0).coerceIn(0.0, 1.0),
            accent = SkyBlueMid,
            trailing = "${item.precipMm?.let { "%.1f".format(it) } ?: "--"} mm"
        )
    }
}

@Composable
private fun SunCycleCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.7f), shape = RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Sunrise & Sunset", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                safePainterResource(WeatherAssets.sunnyIcon)?.let {
                    Icon(it, contentDescription = null, tint = AppGreen)
                }
                Text("Sunrise 6:05 AM", color = Color(0xFF1D3A45))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                safePainterResource(WeatherAssets.cloudyIcon)?.let {
                    Icon(it, contentDescription = null, tint = Color(0xFF0F2733))
                }
                Text("Sunset 5:45 PM", color = Color(0xFF1D3A45))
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
        safePainterResource(icon)?.let {
            Icon(it, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        }
        Text(text, color = tint, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun <T> StateFlow<T>.collectAsStateWithLifecycleSafe(): State<T> {
    // Minimal lifecycle-safe collector for environments without Lifecycle (previews/tests)
    return this.collectAsState()
}

private suspend fun resolveLocationName(context: Context, lat: Double, lon: Double): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            val geocoder = Geocoder(context, Locale.getDefault())
            val results = geocoder.getFromLocation(lat, lon, 1)
            val first = results?.firstOrNull()
            val locality = first?.locality?.takeIf { it.isNotBlank() }
                ?: first?.subAdminArea?.takeIf { it.isNotBlank() }
                ?: first?.adminArea?.takeIf { it.isNotBlank() }
            locality
        }.getOrNull()
    }

private fun formatLatLon(lat: Double, lon: Double): String = "Lat: %.4f, Lon: %.4f".format(lat, lon)






