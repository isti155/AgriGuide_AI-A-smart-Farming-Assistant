package com.example.agri_guideai

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.ui.components.RoundedCard
import com.example.agri_guideai.ui.theme.AgriGuideAITheme
import com.example.agri_guideai.ui.theme.AppGreen
import com.example.agri_guideai.ui.components.SessionUserHeader
import com.example.agri_guideai.utils.NetworkUtil
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.firstOrNull
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(navController: NavController) {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localRepo = remember { LocalRepository(context) }
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    val weatherViewModel: WeatherViewModel = viewModel()
    val weatherState by weatherViewModel.uiState.collectAsState()

    var activeRoadmapsCount by remember { mutableIntStateOf(0) }
    var lastScan by remember { mutableStateOf<String?>(null) }
    var irrigationSchedule by remember { mutableStateOf<StoredIrrigationSchedule?>(null) }

    val online = remember { mutableStateOf(true) }
    var userLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var weatherErrorOverride by remember { mutableStateOf<String?>(null) }

    fun refreshWeather() {
        scope.launch(Dispatchers.IO) {
            if (!NetworkUtil.isInternetAvailable(context)) {
                withContext(Dispatchers.Main) {
                    weatherErrorOverride = "Offline: cannot fetch weather"
                }
                return@launch
            }

            val coords = userLocation ?: Pair(23.8103, 90.4125)
            withContext(Dispatchers.Main) {
                weatherErrorOverride = null
                weatherViewModel.loadWeather(coords.first, coords.second, 3)
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.getOrDefault(Manifest.permission.ACCESS_FINE_LOCATION, false) ||
            permissions.getOrDefault(Manifest.permission.ACCESS_COARSE_LOCATION, false)
        ) {
            scope.launch {
                try {
                    fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                        if (location != null) {
                            userLocation = Pair(location.latitude, location.longitude)
                            scope.launch { refreshWeather() }
                        }
                    }
                } catch (_: SecurityException) {
                }
            }
        } else {
            weatherErrorOverride = "Location permission is required for weather data."
        }
    }

    LaunchedEffect(Unit) {

        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )

        online.value = NetworkUtil.isInternetAvailable(context)

        // LAST SCAN
        scope.launch {
            val scans = localRepo.getDiseaseScans()
            lastScan = scans.firstOrNull()?.timestampIso ?: scans.firstOrNull()?.toString() ?: "--"
        }

        // ROADMAP COUNT
        scope.launch {
            val saved = localRepo.getLocalRoadmaps()
            activeRoadmapsCount = saved.size
        }

        // IRRIGATION SCHEDULE
        scope.launch {
            irrigationSchedule = localRepo.irrigationScheduleFlow().firstOrNull()
        }

        refreshWeather()
    }

    Scaffold(
        topBar = { DashboardTopBar() },
        containerColor = Color.Transparent
    ) { padding ->

        val backgroundBrush = Brush.verticalGradient(
            listOf(Color(0xFFF9FFFA), Color(0xFFF0FFF5))
        )

        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(backgroundBrush),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {

            // WELCOME
            item {
                val tips = listOf(
                    "Mulch around roots to lock in moisture on sunny days.",
                    "Walk the field at sunrise to spot pests before they spread.",
                    "Rotate crops after harvest to keep soil biology active.",
                    "Keep a 3 cm mulch cover to reduce water loss and weeds.",
                    "Pair organic compost with light irrigation for steady growth."
                )
                val calendar = Calendar.getInstance()
                val greeting = when (calendar.get(Calendar.HOUR_OF_DAY)) {
                    in 5..11 -> "Good morning, grower"
                    in 12..16 -> "Good afternoon, grower"
                    else -> "Good evening, grower"
                }
                val dailyTip = tips[calendar.get(Calendar.DAY_OF_YEAR) % tips.size]

                WelcomeTipCard(
                    greeting = greeting,
                    tip = dailyTip
                )
            }

            // HEADER
            item {
                if (!online.value) {
                    Spacer(Modifier.height(10.dp))
                    RoundedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_warning),
                                contentDescription = "Offline",
                                tint = MaterialTheme.colorScheme.error
                            )
                            Column {
                                Text(
                                    "Offline: weather, crop recommendation and AI features may be limited.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    "Connect to the internet to refresh data.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }

            // QUICK METRICS
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DashboardMetricCard(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.ic_roadmap,
                        title = "Active Roadmaps",
                        value = "$activeRoadmapsCount",
                        accent = AppGreen
                    )
                    DashboardMetricCard(
                        modifier = Modifier.weight(1f),
                        iconRes = R.drawable.ic_scan,
                        title = "Last Scan",
                        value = lastScan ?: "--",
                        accent = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // WEATHER CARD
            item {
                DashboardWeatherCard(
                    summary = weatherState.summary,
                    isLoading = weatherState.isLoading,
                    error = weatherErrorOverride ?: weatherState.error,
                    onRefresh = { refreshWeather() },
                    onOpenWeather = { navController.navigate(Screen.Weather.route) }
                )
            }

            // IRRIGATION CARD
            item {
                DashboardCard(
                    iconRes = R.drawable.ic_irrigation,
                    title = "Irrigation Planner",
                    description = irrigationSchedule?.dateIso?.let { "Next irrigation: $it" }
                        ?: "No irrigation scheduled. Predict and save water.",
                    onClick = { navController.navigate(Screen.IrrigationPlanner.route) }
                )
            }

            // NAVIGATION CARDS
            item {
                DashboardCard(
                    iconRes = R.drawable.ic_weather,
                    title = "Weather Forecast",
                    description = "View hourly & weekly weather details",
                    onClick = { navController.navigate(Screen.Weather.route) }
                )
            }

            item {
                DashboardCard(
                    iconRes = R.drawable.ic_roadmap,
                    title = "Cultivation Planner",
                    description = "Generate AI-based crop roadmap",
                    onClick = { navController.navigate(Screen.CultivationPlanner.route) }
                )
            }

            item {
                DashboardCard(
                    iconRes = R.drawable.ic_disease,
                    title = "Disease Detector",
                    description = "Scan crop leaf",
                    onClick = { navController.navigate(Screen.CropScan.route) }
                )
            }

            item {
                DashboardCard(
                    iconRes = R.drawable.ic_soil,
                    title = "Soil Test",
                    description = "Enter soil data & get crop recommendation",
                    onClick = { navController.navigate(Screen.SoilTest.route) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardTopBar() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        color = Color.Transparent
    ) {
        TopAppBar(
            modifier = Modifier.background(
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF0F8D3E),
                        Color(0xFF0B6A30)
                    )
                )
            ),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_leaf_outline),
                        contentDescription = "AgriGuideAI",
                        tint = Color.White,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "AgriGuideAI",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp
                        )
                        Text(
                            "Smart fields • Healthier yields",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.sp
                        )
                    }
                }
            },
            actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = Color.White,
                actionIconContentColor = Color.White
            )
        )
    }
}

@Composable
fun DashboardHeader() {
    RoundedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        shape = RoundedCornerShape(22.dp),
        elevation = 10.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFFE7F4EC),
                            Color(0xFFD2EBD9)
                        )
                    )
                )
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_leaf_outline),
                                contentDescription = null,
                                tint = AppGreen,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            "Dashboard",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F4F24)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Today's overview",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0F4F24)
                        )
                        Text(
                            "Stay on track with soil, weather, and water ready to go.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(text = "Stable weather", iconRes = R.drawable.ic_weather)
                        StatusPill(text = "Water saved", iconRes = R.drawable.ic_irrigation)
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AgriStatCard(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_soil,
                            title = "Soil",
                            value = "pH 6.5, Moist 22%"
                        )
                        AgriStatCard(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_weather,
                            title = "Weather",
                            value = "Clear, 28C"
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFFBDEEC5),
                                    Color(0xFF8AD29C)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_farm_field),
                        contentDescription = null,
                        tint = Color(0xFF0B5C2A),
                        modifier = Modifier.size(50.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeTipCard(
    modifier: Modifier = Modifier,
    greeting: String,
    tip: String
) {
    RoundedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        elevation = 12.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF0F9A44),
                            Color(0xFF0A6D32)
                        )
                    )
                )
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_leaf_outline),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                greeting,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Welcome to your green command center.",
                                color = Color.White.copy(alpha = 0.86f),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_insights),
                                contentDescription = null,
                                tint = Color(0xFFFFF5C0),
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Field tip",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    tip,
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.width(14.dp))

                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_farm_field),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(46.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, iconRes: Int) {
    Surface(
        color = Color.White.copy(alpha = 0.7f),
        shape = RoundedCornerShape(50),
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(id = iconRes),
                contentDescription = null,
                tint = AppGreen,
                modifier = Modifier.size(16.dp)
            )
            Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun AgriStatCard(
    modifier: Modifier = Modifier,
    iconRes: Int,
    title: String,
    value: String
) {
    Surface(
        modifier = modifier.height(76.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.9f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(id = iconRes),
                contentDescription = null,
                tint = AppGreen,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    value,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DashboardCard(iconRes: Int, title: String, description: String, onClick: () -> Unit) {
    RoundedCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 110.dp),
        shape = RoundedCornerShape(20.dp),
        elevation = 10.dp
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        )
                    )
                )
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        brush = Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                AppGreen.copy(alpha = 0.22f)
                            )
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(id = iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(Modifier.width(14.dp))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.width(12.dp))
            FilledTonalButton(
                onClick = onClick,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = AppGreen,
                    contentColor = Color.White
                ),
                modifier = Modifier.height(40.dp),
                elevation = ButtonDefaults.filledTonalButtonElevation(defaultElevation = 4.dp)
            ) {
                Text("Open")
            }
        }
    }
}

@Composable
private fun DashboardMetricCard(
    modifier: Modifier = Modifier,
    iconRes: Int,
    title: String,
    value: String,
    accent: Color
) {
    RoundedCard(
        modifier = modifier.heightIn(min = 96.dp),
        shape = RoundedCornerShape(18.dp),
        elevation = 10.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            accent.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        color = accent.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(id = iconRes),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun DashboardPreview() {
    AgriGuideAITheme {
        DashboardScreen(rememberNavController())
    }
}
