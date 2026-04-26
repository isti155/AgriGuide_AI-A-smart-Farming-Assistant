// CultivationPlannerScreen.kt - FINAL FIXED VERSION (NO TYPE ERRORS)
package com.example.agri_guideai

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.example.agri_guideai.calendar.AdvancedRoadmapCalendar
import com.example.agri_guideai.data.FirestoreRepository
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.RoadmapRepository
import com.example.agri_guideai.logic.LogicBrain
import com.example.agri_guideai.logic.SavedAiResult
import com.example.agri_guideai.network.RoadmapRequest
import com.example.agri_guideai.network.RoadmapResponse
import com.example.agri_guideai.network.RoadmapSoilPayload
import com.example.agri_guideai.network.RoadmapTask
import com.example.agri_guideai.network.RoadmapDay
import com.example.agri_guideai.network.ApiResult
import com.example.agri_guideai.network.WeatherSummaryResponse
import com.example.agri_guideai.notifications.scheduleTaskNotification
import com.example.agri_guideai.ui.components.PrimaryElevatedButton
import com.example.agri_guideai.ui.components.RoundedCard
import com.example.agri_guideai.ui.components.ShimmerPlaceholder
import com.example.agri_guideai.ui.theme.AgriGuideAITheme
import com.example.agri_guideai.ui.theme.AppGreen
import com.example.agri_guideai.ui.components.SessionUserHeader
import com.example.agri_guideai.utils.computeInsights
import com.example.agri_guideai.utils.getCurrentLocationSuspend
import com.example.agri_guideai.utils.NetworkUtil
import com.example.agri_guideai.utils.mapRoadmapToUiTasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.Instant
import java.time.ZoneOffset
import com.example.agri_guideai.InsightData
import com.example.agri_guideai.SoilReferenceData
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Warning
import com.example.agri_guideai.BuildConfig
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.foundation.rememberScrollState
import com.google.gson.Gson

// ---------------------------
// DATA MODELS
// ---------------------------
data class SelectionOption(val value: String, val label: String)

data class RoadmapStepData(
    val icon: Int,
    val title: String,
    val description: String,
    val startDate: String?,
    val endDate: String?,
    val durationDays: Long?,
    val status: String? = null,
    val weatherNote: String? = null,
    val timelineLabel: String? = null,
    val progress: Float = 0f,
    val stepNumber: Int = 0,
    val tasks: List<String> = emptyList(),
    val dayLabel: String? = null,
    val deadlineLabel: String? = null,
    val prerequisites: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

data class PlannerResult(
    val roadmap: List<RoadmapStepData>,
    val insights: List<InsightData>,
    val roadmapDays: List<RoadmapDay>,
    val calendarTasks: List<RoadmapTask>,
    val generationDate: LocalDate
)

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CultivationPlannerScreen(
    navController: NavController,
    weatherViewModel: WeatherViewModel = viewModel()
) {

    val context = LocalContext.current
    val repo = remember { RoadmapRepository() }
    val firestoreRepo = remember { FirestoreRepository() }
    val localRepo = remember { LocalRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Inputs
    var selectedSoilType by remember { mutableStateOf("") }
    var selectedSeason by remember { mutableStateOf("") }
    var selectedCrop by remember { mutableStateOf("") }
    var irrigationType by remember { mutableStateOf("Surface") }
    var fieldSize by remember { mutableStateOf("") }
    var fertilizerPlan by remember { mutableStateOf("Split doses (basal + top dress)") }

    // Soil + climate (prefilled from Soil Test)
    var soilPh by remember { mutableStateOf("") }
    var soilMoisture by remember { mutableStateOf("") }
    var soilN by remember { mutableStateOf("") }
    var soilP by remember { mutableStateOf("") }
    var soilK by remember { mutableStateOf("") }
    var soilOm by remember { mutableStateOf("") }
    var rainfall by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf("") }
    var humidity by remember { mutableStateOf("") }
    var soilPrefillNote by remember { mutableStateOf<String?>(null) }
    var weatherPrefillNote by remember { mutableStateOf<String?>(null) }
    var lastSoilSignature by remember { mutableStateOf<String?>(null) }
    var lastWeatherAppliedAt by remember { mutableStateOf<Long?>(null) }

    // GPS
    var gpsLat by remember { mutableStateOf<Double?>(null) }
    var gpsLon by remember { mutableStateOf<Double?>(null) }
    var isFetchingGPS by remember { mutableStateOf(false) }
    var gpsError by remember { mutableStateOf<String?>(null) }

    // Planner state
    var plannerResult by remember { mutableStateOf<PlannerResult?>(null) }
    var isGenerating by remember { mutableStateOf(false) }
    var generateError by remember { mutableStateOf<String?>(null) }

    // Dropdown options
    val soilTypes = stringArrayResource(R.array.soil_types).toList()
    val soilTextureOptions = remember(soilTypes) {
        val translations = mapOf(
            "Alluvial (Ganges Floodplain)" to "Poli mati (Ganga bonobhumi)",
            "Sandy Loam" to "Balu doansh",
            "Clay Loam" to "Entel doansh",
            "Silty Clay" to "Silt kada mati",
            "Peat / Haor Soil" to "Haor peat mati",
            "Coastal Saline" to "Upokuliya lobonakta mati",
            "Sandy" to "Balu mati",
            "Clay" to "Entel mati",
            "Loam" to "Doansh mati"
        )
        soilTypes.distinct().map { value ->
            SelectionOption(value = value, label = translations[value] ?: value)
        }
    }

    val seasons = stringArrayResource(R.array.seasons_bangladesh).toList()
    val crops = stringArrayResource(R.array.crops_bangladesh).toList().sorted()
    val cropOptions = remember(crops) { crops.map { SelectionOption(it, it) } }
    val irrigationOptions = listOf("Surface", "Flooded", "Drip", "Sprinkler")
    val fertilizerOptions = listOf(
        "Split doses (basal + top dress)",
        "Compost heavy + light urea",
        "Urea/DAP balanced for cereals",
        "Organic with biofertilizer boost"
    )
    val soilDefaults = SoilReferenceData.parameterRanges

    val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    val plannerSoilFlow = remember(localRepo) { localRepo.plannerSoilInputFlow() }
    val cachedSoilInputs by plannerSoilFlow.collectAsState(initial = null)

    LaunchedEffect(cachedSoilInputs) {
        cachedSoilInputs?.let { state ->
            val signature = state.signature()
            if (signature != lastSoilSignature) {
                applySoilInputPrefill(
                    state = state,
                    overrideExisting = true,
                    currentValues = {
                        mapOf(
                            "ph" to soilPh,
                            "moisture" to soilMoisture,
                            "n" to soilN,
                            "p" to soilP,
                            "k" to soilK,
                            "om" to soilOm,
                            "rain" to rainfall,
                            "temp" to temperature,
                            "humidity" to humidity
                        )
                    },
                    onPh = { soilPh = it },
                    onMoisture = { soilMoisture = it },
                    onN = { soilN = it },
                    onP = { soilP = it },
                    onK = { soilK = it },
                    onOm = { soilOm = it },
                    onRain = { rainfall = it },
                    onTemp = { temperature = it },
                    onHumidity = { humidity = it }
                )
                soilPrefillNote = "Auto-filled from latest soil test"
                lastSoilSignature = signature
            }
        }
    }

    LaunchedEffect(Unit) {
        val latestSaved = withContext(Dispatchers.IO) { localRepo.getLatestSoilTest() }
        if (cachedSoilInputs == null && latestSaved != null) {
            val state = SoilInputState(
                ph = latestSaved.ph?.formatToField() ?: "",
                nitrogen = latestSaved.n?.formatToField() ?: "",
                phosphorus = latestSaved.p?.formatToField() ?: "",
                potassium = latestSaved.k?.formatToField() ?: "",
                organicMatter = latestSaved.organicMatter?.formatToField() ?: "",
                moisture = latestSaved.moisture?.formatToField() ?: "",
                rainfall = rainfall,
                temperature = temperature,
                humidity = humidity
            )
            applySoilInputPrefill(
                state = state,
                overrideExisting = true,
                currentValues = {
                    mapOf(
                        "ph" to soilPh,
                        "moisture" to soilMoisture,
                        "n" to soilN,
                        "p" to soilP,
                        "k" to soilK,
                        "om" to soilOm,
                        "rain" to rainfall,
                        "temp" to temperature,
                        "humidity" to humidity
                    )
                },
                onPh = { soilPh = it },
                onMoisture = { soilMoisture = it },
                onN = { soilN = it },
                onP = { soilP = it },
                onK = { soilK = it },
                onOm = { soilOm = it },
                onRain = { rainfall = it },
                onTemp = { temperature = it },
                onHumidity = { humidity = it }
            )
            soilPrefillNote = "Auto-filled from last saved soil test"
            lastSoilSignature = state.signature()
        }
    }

    // Location launcher
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->

        val allowed = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        if (!allowed) {
            gpsError = "Location permission is required."
            return@rememberLauncherForActivityResult
        }

        scope.launch {
            isFetchingGPS = true
            try {
                val loc = getCurrentLocationSuspend(context)
                gpsLat = loc.latitude
                gpsLon = loc.longitude
                gpsError = null
            } catch (e: Exception) {
                gpsError = "Unable to fetch location: ${e.message}"
            } finally {
                isFetchingGPS = false
            }
        }
    }

    val weatherUiState by weatherViewModel.uiState.collectAsState()

    LaunchedEffect(gpsLat, gpsLon) {
        val lat = gpsLat
        val lon = gpsLon
        if (lat != null && lon != null) {
            weatherViewModel.loadWeather(lat, lon, 7)
        }
    }

    LaunchedEffect(weatherUiState.lastUpdated) {
        val summary = weatherUiState.summary ?: return@LaunchedEffect
        val updatedAt = weatherUiState.lastUpdated ?: return@LaunchedEffect
        if (lastWeatherAppliedAt == updatedAt) return@LaunchedEffect

        val dailyPrecip = summary.daily?.entries?.firstOrNull()?.value?.precip
        val current = summary.current

        var filled = false

        current?.temperatureC?.let {
            if (temperature.isBlank()) {
                temperature = it.formatToField()
                filled = true
            }
        }
        current?.humidity?.let {
            if (humidity.isBlank()) {
                humidity = it.formatToField()
                filled = true
            }
        }
        val precipSource = current?.precipitation ?: dailyPrecip
        precipSource?.let {
            if (rainfall.isBlank()) {
                rainfall = it.formatToField()
                filled = true
            }
        }

        if (filled) weatherPrefillNote = "Auto-filled from live weather"
        lastWeatherAppliedAt = updatedAt
    }

    val backgroundBrush = Brush.verticalGradient(listOf(Color(0xFFF9FFFA), Color(0xFFE8F5EC)))

    Scaffold(
        topBar = {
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
                        Column {
                            Text("Cultivation Planner", fontWeight = FontWeight.ExtraBold, color = Color.White)
                            Text(
                                "AI-assisted farming roadmap",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { navController.navigateUp() }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_arrow_back),
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                    },
                    actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        actionIconContentColor = Color.White,
                        navigationIconContentColor = Color.White
                    )
                )
            }
        }
    ) { padding ->

        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(backgroundBrush),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {

            // INPUT CARD
            item {
                PlannerSectionCard(
                    icon = R.drawable.ic_cultivation,
                    title = "Field & Crop",
                    subtitle = "Organize the basics before generating your roadmap",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        InputGroupLabel(text = "Crop & season", iconRes = R.drawable.ic_corn)
                        PlannerTwoColumnRow(
                            first = {
                                SelectionDropdownInput(
                                    label = "Crop",
                                    options = cropOptions,
                                    selectedValue = selectedCrop,
                                    onOptionSelected = { selectedCrop = it.value },
                                    supportingText = "Search all 44 crops",
                                    searchable = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            second = {
                                DropdownInput(
                                    label = "Season",
                                    options = seasons,
                                    selectedOption = selectedSeason,
                                    onOptionSelected = { selectedSeason = it },
                                    supportingText = "Align sowing with season",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        )

                        InputGroupLabel(text = "Soil & irrigation style", iconRes = R.drawable.ic_soil)
                        PlannerTwoColumnRow(
                            first = {
                                SelectionDropdownInput(
                                    label = "Soil Texture",
                                    options = soilTextureOptions,
                                    selectedValue = selectedSoilType,
                                    onOptionSelected = { selectedSoilType = it.value },
                                    supportingText = "Labels shown in Bangla; values stay model-ready",
                                    searchable = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            },
                            second = {
                                DropdownInput(
                                    label = "Irrigation Type",
                                    options = irrigationOptions,
                                    selectedOption = irrigationType,
                                    onOptionSelected = { irrigationType = it },
                                    supportingText = "Surface, flooded, drip, or sprinkler",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        )

                        InputGroupLabel(text = "Area & nutrient plan", iconRes = R.drawable.ic_fertilizer)
                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Field Size (acre)",
                                    value = fieldSize,
                                    onValueChange = { fieldSize = it },
                                    supporting = "Use decimal acres; keep units consistent",
                                    placeholder = "e.g. 2.5",
                                    leadingIcon = R.drawable.ic_area,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            },
                            second = {
                                DropdownInput(
                                    label = "Fertilizer Plan",
                                    options = fertilizerOptions,
                                    selectedOption = fertilizerPlan,
                                    onOptionSelected = { fertilizerPlan = it },
                                    supportingText = "Adjust doses per crop stage",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        )
                    }
                }
            }

            // SOIL + WEATHER CARD
            item {
                PlannerSectionCard(
                    icon = R.drawable.ic_weather_cloud,
                    title = "Soil & Weather",
                    subtitle = "Auto-filled from soil tests and live weather; still editable",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            soilPrefillNote?.let {
                                Text(it, color = AppGreen, style = MaterialTheme.typography.labelMedium)
                            }
                            weatherPrefillNote?.let {
                                Text(it, color = AppGreen, style = MaterialTheme.typography.labelMedium)
                            }
                            if (soilPrefillNote == null && weatherPrefillNote == null) {
                                Text(
                                    "Keep values updated for more accurate roadmap dates.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        InputGroupLabel(text = "Soil health", iconRes = R.drawable.ic_soil_test)
                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Soil pH",
                                    value = soilPh,
                                    onValueChange = { soilPh = it },
                                    supporting = "Target ${soilDefaults["ph"]?.idealRange ?: "5.5-7.5"}",
                                    placeholder = "6.5",
                                    leadingIcon = R.drawable.ic_soil,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            },
                            second = {
                                PlannerTextField(
                                    label = "Organic Matter (%)",
                                    value = soilOm,
                                    onValueChange = { soilOm = it },
                                    supporting = "Typical ${soilDefaults["om"]?.idealRange ?: "2-5%"}",
                                    placeholder = "3.5",
                                    leadingIcon = R.drawable.ic_fertilizer,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            }
                        )

                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Nitrogen N (kg/ha)",
                                    value = soilN,
                                    onValueChange = { soilN = it },
                                    supporting = "Dataset median ${soilDefaults["n"]?.exampleValue() ?: ""}",
                                    placeholder = "120",
                                    leadingIcon = R.drawable.ic_fertilizer,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            },
                            second = {
                                PlannerTextField(
                                    label = "Phosphorus P (kg/ha)",
                                    value = soilP,
                                    onValueChange = { soilP = it },
                                    supporting = "Target ${soilDefaults["p"]?.idealRange ?: ""}",
                                    placeholder = "60",
                                    leadingIcon = R.drawable.ic_fertilizer,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            }
                        )

                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Potassium K (kg/ha)",
                                    value = soilK,
                                    onValueChange = { soilK = it },
                                    supporting = "Target ${soilDefaults["k"]?.idealRange ?: ""}",
                                    placeholder = "80",
                                    leadingIcon = R.drawable.ic_fertilizer,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            },
                            second = {
                                PlannerTextField(
                                    label = "Soil Moisture (%)",
                                    value = soilMoisture,
                                    onValueChange = { soilMoisture = it },
                                    supporting = "Workable ${soilDefaults["moisture"]?.idealRange ?: ""}",
                                    placeholder = "22",
                                    leadingIcon = R.drawable.ic_humidity,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            }
                        )

                        InputGroupLabel(text = "Climate snapshot", iconRes = R.drawable.ic_weather)
                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Rainfall (mm/month)",
                                    value = rainfall,
                                    onValueChange = { rainfall = it },
                                    supporting = "Local range ${soilDefaults["rainfall"]?.idealRange ?: ""}",
                                    placeholder = "120",
                                    leadingIcon = R.drawable.ic_rain,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            },
                            second = {
                                PlannerTextField(
                                    label = "Temperature (C)",
                                    value = temperature,
                                    onValueChange = { temperature = it },
                                    supporting = "Avg ${soilDefaults["temperature"]?.exampleValue() ?: ""}",
                                    placeholder = "28",
                                    leadingIcon = R.drawable.ic_temp,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Next
                                    )
                                )
                            }
                        )

                        PlannerTwoColumnRow(
                            first = {
                                PlannerTextField(
                                    label = "Humidity (%)",
                                    value = humidity,
                                    onValueChange = { humidity = it },
                                    supporting = "Typical ${soilDefaults["humidity"]?.idealRange ?: ""}",
                                    placeholder = "70",
                                    leadingIcon = R.drawable.ic_humidity,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done
                                    )
                                )
                            },
                            second = null
                        )
                    }
                }
            }

            // GPS CARD
            item {
                PlannerSectionCard(
                    icon = R.drawable.ic_location,
                    title = "Location",
                    subtitle = "Roadmap and weather insights use your current GPS",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {

                        if (gpsLat != null && gpsLon != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusChip(label = "Lat ${"%.5f".format(gpsLat!!)}")
                                StatusChip(label = "Lon ${"%.5f".format(gpsLon!!)}")
                            }
                            Text("Using device GPS for roadmap calculations.", color = AppGreen)
                        } else {
                            Text("No GPS location detected yet.", color = Color.Gray)
                        }

                        gpsError?.let { Text(it, color = Color.Red, fontSize = 13.sp) }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {

                            PrimaryElevatedButton(
                                onClick = {
                                    locationPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                text = if (isFetchingGPS) "Fetching..." else "Use Current Location",
                                enabled = !isFetchingGPS
                            )

                            FilledTonalButton(
                                onClick = {
                                    gpsLat = null
                                    gpsLon = null
                                    gpsError = null
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text("Clear") }
                        }
                    }
                }
            }

            // GENERATE BUTTON
            item {

                PlannerSectionCard(
                    icon = R.drawable.ic_generate,
                    title = "Generate roadmap",
                    subtitle = "Combine your inputs with AI to build a calendar-ready plan",
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Text(
                        "Tip: location and crop are required. Soil and weather make the plan smarter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PrimaryElevatedButton(
                        onClick = {

                            if (gpsLat == null || gpsLon == null) {
                                Toast.makeText(context, "Please enable location first.", Toast.LENGTH_LONG).show()
                                return@PrimaryElevatedButton
                            }

                            if (selectedCrop.isBlank()) {
                                Toast.makeText(context, "Please select a crop.", Toast.LENGTH_LONG).show()
                                return@PrimaryElevatedButton
                            }

                            isGenerating = true
                            generateError = null
                            plannerResult = null
                            val generatedOn = LocalDate.now()

                            scope.launch(Dispatchers.IO) {
                                val snapshot = PlannerSoilSnapshot(
                                    ph = soilPh.toDoubleOrNull() ?: soilDefaults["ph"]?.median ?: 6.5,
                                    moisture = soilMoisture.toDoubleOrNull() ?: soilDefaults["moisture"]?.median ?: 22.5,
                                    n = soilN.toDoubleOrNull() ?: soilDefaults["n"]?.median ?: 100.0,
                                    p = soilP.toDoubleOrNull() ?: soilDefaults["p"]?.median ?: 60.0,
                                    k = soilK.toDoubleOrNull() ?: soilDefaults["k"]?.median ?: 64.0,
                                    organicMatter = soilOm.toDoubleOrNull() ?: soilDefaults["om"]?.median ?: 3.0,
                                    rainfall = rainfall.toDoubleOrNull() ?: soilDefaults["rainfall"]?.median,
                                    temperature = temperature.toDoubleOrNull() ?: soilDefaults["temperature"]?.median,
                                    humidity = humidity.toDoubleOrNull() ?: soilDefaults["humidity"]?.median
                                )

                                val cropForApi = selectedCrop.substringBefore(" (").ifBlank { "Rice" }
                                val apiStartDate = generatedOn.plusDays(1)

                                val req = RoadmapRequest(
                                    crop = cropForApi,
                                    startDate = apiStartDate.toString(),
                                    gpsCoordinates = listOf(gpsLat!!, gpsLon!!),
                                    region = "Local",
                                    aezZone = null,
                                    season = selectedSeason,
                                    soilTexture = selectedSoilType.ifBlank { "Loam" },
                                    irrigationType = irrigationType,
                                    soilData = snapshot.toPayload()
                                )

                                try {
                                    val usingLocalRoadmap = BuildConfig.ROADMAP_BASE_URL.contains("127.0.0.1") ||
                                            BuildConfig.ROADMAP_BASE_URL.contains("localhost")
                                    val gson = Gson()
                                    var roadmapResponse: RoadmapResponse? = null

                                    if (!NetworkUtil.isInternetAvailable(context) && !usingLocalRoadmap) {
                                        roadmapResponse = LogicBrain.generateRoadmapFallback(context, req)
                                        withContext(Dispatchers.Main) {
                                            generateError = "No network - logic roadmap loaded."
                                        }
                                    } else {
                                        val apiResult: ApiResult<RoadmapResponse> = try {
                                            repo.generateRoadmap(req)
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                generateError = "Server unreachable: ${e.message}"
                                            }
                                            ApiResult.Error(e.message ?: "Server unreachable")
                                        }

                                        roadmapResponse = when (apiResult) {
                                            is ApiResult.Success -> apiResult.data
                                            is ApiResult.Error -> {
                                                withContext(Dispatchers.Main) {
                                                    generateError = apiResult.message ?: "Server error"
                                                }
                                                LogicBrain.generateRoadmapFallback(context, req)
                                            }
                                            is ApiResult.NetworkError -> {
                                                withContext(Dispatchers.Main) {
                                                    generateError = "No internet"
                                                }
                                                LogicBrain.generateRoadmapFallback(context, req)
                                            }
                                            is ApiResult.UnknownError -> {
                                                withContext(Dispatchers.Main) {
                                                    generateError = "Unexpected error"
                                                }
                                                LogicBrain.generateRoadmapFallback(context, req)
                                            }
                                        }
                                    }

                                    if (roadmapResponse == null) {
                                        roadmapResponse = LogicBrain.generateRoadmapFallback(context, req)
                                    }

                                    // ! FIXED soil_data (no more Map<String, Any?>)
                                    val soilMap = req.soilData?.let {
                                        mapOf(
                                            "pH" to it.ph,
                                            "moisture" to it.moisture,
                                            "N" to it.nitrogen,
                                            "P" to it.phosphorus,
                                            "K" to it.potassium,
                                            "organic_matter" to it.organicMatter,
                                            "rainfall" to it.rainfall,
                                            "temperature" to it.temperature,
                                            "humidity" to it.humidity
                                        )
                                    } ?: emptyMap<String, Any?>()

                                    val inputMap = mapOf(
                                        "crop" to req.crop,
                                        "start_date" to req.startDate,
                                        "gps_coordinates" to req.gpsCoordinates,
                                        "region" to req.region,
                                        "aez_zone" to req.aezZone,
                                        "season" to req.season,
                                        "soil_texture" to req.soilTexture,
                                        "irrigation_type" to req.irrigationType,
                                        "field_size_acre" to fieldSize.toDoubleOrNull(),
                                        "fertilizer_plan" to fertilizerPlan,
                                        "soil_data" to soilMap,
                                    )

                                    val outputMap = roadmapToMap(roadmapResponse)

                                    var docId: String? = null
                                    try {
                                        docId = firestoreRepo.saveRoadmap(inputMap, outputMap)
                                    } catch (_: Exception) {}

                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            localRepo.saveRoadmapLocal(
                                                crop = req.crop,
                                                startDate = req.startDate,
                                                inputJson = gson.toJson(inputMap),
                                                outputJson = gson.toJson(outputMap),
                                                docId = docId
                                            )
                                        }
                                        runCatching { localRepo.saveLastRoadmapJson(gson.toJson(outputMap)) }
                                        val timestamp = DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))
                                        runCatching {
                                            localRepo.appendSavedAiResult(
                                                SavedAiResult(
                                                    type = "Roadmap",
                                                    title = req.crop,
                                                    summary = "Engine=${if (generateError == null) "ai_model" else "logic"} start=${req.startDate}",
                                                    timestampIso = timestamp,
                                                    payloadJson = gson.toJson(outputMap)
                                                )
                                            )
                                        }
                                    }

                                    val flatTasks = mapRoadmapToUiTasks(roadmapResponse)
                                    val generationDate = parseDate(roadmapResponse.generationDate) ?: generatedOn

                                    flatTasks.forEach { t ->
                                        try {
                                            val iso = t.start ?: return@forEach
                                            LocalDate.parse(iso, dateFormatter)
                                            scheduleTaskNotification(
                                                context = context,
                                                title = t.name,
                                                message = t.details,
                                                isoDate = iso,
                                                docId = docId
                                            )
                                        } catch (_: Exception) {}
                                    }

                                    val steps = buildRoadmapSteps(
                                        roadmapResponse,
                                        flatTasks,
                                        snapshot,
                                        irrigationType,
                                        selectedSeason,
                                        cropForApi,
                                        fertilizerPlan,
                                        weatherUiState.summary,
                                        generationDate,
                                        soilTexture = selectedSoilType.ifBlank { null }
                                    )

                                    val insights = computeInsights(roadmapResponse, flatTasks)
                                    val calendarTasks = buildCalendarTasks(
                                        roadmapResponse,
                                        flatTasks,
                                        generationDate
                                    )
                                    val resolvedRoadmapDays = roadmapResponse.roadmapDays
                                        ?: roadmapResponse.roadmap?.mapIndexed { idx, task ->
                                            RoadmapDay(
                                                dayIndex = idx,
                                                date = task.start ?: apiStartDate.toString(),
                                                tasks = listOf(task)
                                            )
                                        }
                                        ?: emptyList()

                                    withContext(Dispatchers.Main) {
                                        plannerResult = PlannerResult(
                                            roadmap = steps,
                                            insights = insights,
                                            roadmapDays = resolvedRoadmapDays,
                                            calendarTasks = calendarTasks,
                                            generationDate = generationDate
                                        )
                                    }

                                } catch (e: Exception) {
                                    val fallbackResponse = LogicBrain.generateRoadmapFallback(context, req)
                                    val flatTasks = mapRoadmapToUiTasks(fallbackResponse)
                                    val generationDate = parseDate(fallbackResponse.generationDate) ?: generatedOn
                                    val steps = buildRoadmapSteps(
                                        fallbackResponse,
                                        flatTasks,
                                        snapshot,
                                        irrigationType,
                                        selectedSeason,
                                        cropForApi,
                                        fertilizerPlan,
                                        weatherUiState.summary,
                                        generationDate,
                                        soilTexture = selectedSoilType.ifBlank { null }
                                    )
                                    val insights = computeInsights(fallbackResponse, flatTasks)
                                    val calendarTasks = buildCalendarTasks(
                                        fallbackResponse,
                                        flatTasks,
                                        generationDate
                                    )
                                    val resolvedRoadmapDays = fallbackResponse.roadmapDays
                                        ?: fallbackResponse.roadmap?.mapIndexed { idx, task ->
                                            RoadmapDay(
                                                dayIndex = idx,
                                                date = task.start ?: apiStartDate.toString(),
                                                tasks = listOf(task)
                                            )
                                        }
                                        ?: emptyList()

                                    withContext(Dispatchers.Main) {
                                        generateError = "Failed to generate via AI; showing logic fallback. ${e.message}"
                                        plannerResult = PlannerResult(
                                            roadmap = steps,
                                            insights = insights,
                                            roadmapDays = resolvedRoadmapDays,
                                            calendarTasks = calendarTasks,
                                            generationDate = generationDate
                                        )
                                    }
                                } finally {
                                    withContext(Dispatchers.Main) {
                                        isGenerating = false
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        text = if (isGenerating) "Generating..." else "Generate Roadmap",
                        enabled = !isGenerating
                    )
                }
            }

            // RESULT SECTION
            item {

                Crossfade(
                    targetState = Triple(isGenerating, plannerResult, generateError),
                    animationSpec = tween(360, easing = FastOutSlowInEasing)
                ) { (loading, result, error) ->

                    when {
                        loading -> {
                            RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

                                    ShimmerPlaceholder(
                                        modifier = Modifier.fillMaxWidth().height(18.dp),
                                        cornerRadius = 8,
                                        heightDp = 16
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ShimmerPlaceholder(
                                        modifier = Modifier.fillMaxWidth().height(14.dp),
                                        cornerRadius = 8,
                                        heightDp = 14
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    ShimmerPlaceholder(
                                        modifier = Modifier.fillMaxWidth().height(120.dp),
                                        cornerRadius = 12,
                                        heightDp = 120
                                    )
                                }
                            }
                        }

                        result != null -> {

                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {

                                if (result.insights.isNotEmpty()) {
                                    RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text("Insights", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                result.insights.forEach { insight ->
                                                    Card(modifier = Modifier.weight(1f)) {
                                                        Column(modifier = Modifier.padding(12.dp)) {
                                                            Icon(
                                                                painter = painterResource(id = insight.icon),
                                                                contentDescription = insight.title,
                                                                tint = AppGreen,
                                                                modifier = Modifier.size(28.dp)
                                                            )
                                                            Spacer(Modifier.height(6.dp))
                                                            Text(
                                                                insight.title,
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 14.sp
                                                            )
                                                            Text(
                                                                insight.description,
                                                                fontSize = 12.sp,
                                                                color = Color.Gray
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                CultivationRoadmapSection(result.roadmap)

                                RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("Calendar View", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Timeline stays separated from roadmap to prevent overlap.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        AdvancedRoadmapCalendar(
                                            roadmapDays = result.roadmapDays,
                                            generationDate = result.generationDate,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        error != null -> {
                            RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Notice", fontWeight = FontWeight.Bold)
                                    Text(error, color = Color.Red)
                                }
                            }
                        }

                        else -> {
                            RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                Column {
                                    Text("No roadmap generated yet",
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Select inputs and press Generate Roadmap",
                                        color = Color.Gray
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PlannerSoilSnapshot(
    val ph: Double,
    val moisture: Double,
    val n: Double,
    val p: Double,
    val k: Double,
    val organicMatter: Double,
    val rainfall: Double?,
    val temperature: Double?,
    val humidity: Double?
)

private fun PlannerSoilSnapshot.toPayload(): RoadmapSoilPayload =
    RoadmapSoilPayload(
        ph = ph,
        moisture = moisture,
        nitrogen = n,
        phosphorus = p,
        potassium = k,
        organicMatter = organicMatter,
        rainfall = rainfall,
        temperature = temperature,
        humidity = humidity
    )

private fun applySoilInputPrefill(
    state: SoilInputState,
    overrideExisting: Boolean,
    currentValues: () -> Map<String, String?>,
    onPh: (String) -> Unit,
    onMoisture: (String) -> Unit,
    onN: (String) -> Unit,
    onP: (String) -> Unit,
    onK: (String) -> Unit,
    onOm: (String) -> Unit,
    onRain: (String) -> Unit,
    onTemp: (String) -> Unit,
    onHumidity: (String) -> Unit
) {
    val current = currentValues()

    fun apply(value: String, key: String, setter: (String) -> Unit) {
        if (value.isBlank()) return
        val existing = current[key]
        if (overrideExisting || existing.isNullOrBlank()) setter(value)
    }

    apply(state.ph, "ph", onPh)
    apply(state.moisture, "moisture", onMoisture)
    apply(state.nitrogen, "n", onN)
    apply(state.phosphorus, "p", onP)
    apply(state.potassium, "k", onK)
    apply(state.organicMatter, "om", onOm)
    apply(state.rainfall, "rain", onRain)
    apply(state.temperature, "temp", onTemp)
    apply(state.humidity, "humidity", onHumidity)
}

private fun SoilInputState.signature(): String =
    listOf(ph, nitrogen, phosphorus, potassium, organicMatter, moisture, rainfall, temperature, humidity)
        .joinToString("|")

private fun Double.formatToField(decimals: Int = 1): String =
    "%.${decimals}f".format(this).trimEnd('0').trimEnd('.')

private fun buildRoadmapSteps(
    roadmap: RoadmapResponse,
    flatTasks: List<RoadmapTask>,
    soil: PlannerSoilSnapshot,
    irrigationType: String,
    season: String,
    crop: String,
    fertilizerPlan: String,
    weather: WeatherSummaryResponse?,
    generatedAt: LocalDate = LocalDate.now(),
    soilTexture: String? = null
): List<RoadmapStepData> {
    val tasks = flatTasks
    val land = tasks.firstOrNull { it.name.contains("land", ignoreCase = true) }
    val sow = tasks.firstOrNull {
        it.name.contains("plant", ignoreCase = true) ||
                it.name.contains("sow", ignoreCase = true) ||
                it.name.contains("transplant", ignoreCase = true)
    }
    val ferts = tasks.filter { it.name.contains("fert", ignoreCase = true) }
    val irrigations = tasks.filter { it.name.contains("irrig", ignoreCase = true) }
    val pest = tasks.firstOrNull { it.name.contains("pest", ignoreCase = true) || it.name.contains("disease", ignoreCase = true) }
    val harvest = tasks.firstOrNull { it.name.contains("harvest", ignoreCase = true) }

    val displayFormatter = DateTimeFormatter.ofPattern("MMM d")
    val dayZero = generatedAt
    val dayOne = generatedAt.plusDays(1)

    val earliestTaskStart = tasks.mapNotNull { parseDate(it.start) }.minOrNull()
    val initialStart = earliestTaskStart ?: parseDate(roadmap.startDate) ?: dayOne
    val alignedStart = if (initialStart.isBefore(dayOne)) dayOne else initialStart
    val latestTaskEnd = tasks.mapNotNull { parseDate(it.end) }.maxOrNull()
    val totalDuration = latestTaskEnd?.let { ChronoUnit.DAYS.between(alignedStart, it).coerceAtLeast(0) + 1 }

    fun aligned(date: LocalDate?): LocalDate? = date?.let { if (it.isBefore(dayOne)) dayOne else it }
    fun durationForDates(start: LocalDate?, end: LocalDate?): Long? {
        val s = aligned(start) ?: return null
        val e = aligned(end) ?: s
        return ChronoUnit.DAYS.between(s, e).coerceAtLeast(0) + 1
    }

    fun progressFor(duration: Long?): Float {
        val total = totalDuration ?: return 0f
        if (duration == null || total <= 0) return 0f
        return (duration.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    fun dayNumber(date: LocalDate) = ChronoUnit.DAYS.between(dayZero, date).coerceAtLeast(1)
    fun dayLabel(date: LocalDate?) = date?.let { "Day ${dayNumber(it)} (${it.format(displayFormatter)})" }
    fun composeTimelineLabel(start: LocalDate?, end: LocalDate?): String? {
        val s = aligned(start) ?: alignedStart
        val e = aligned(end) ?: s
        val dayPart = listOfNotNull(dayLabel(s), if (e != s) dayLabel(e) else null).joinToString(" - ").ifBlank { null }
        val datePart = when {
            s == null && e == null -> null
            s == e -> s.format(displayFormatter)
            else -> "${s.format(displayFormatter)} to ${e.format(displayFormatter)}"
        }
        return listOfNotNull(dayPart, datePart).joinToString(" | ").ifBlank { null }
    }

    fun deadlineLabel(end: LocalDate?) = end?.let { "Complete by ${it.format(displayFormatter)} (Day ${dayNumber(it)})" }
    fun warnings(): List<String> = weather?.warnings.orEmpty()

    val rainOutlook = weather?.daily?.maxOfOrNull { it.value.precip ?: 0.0 } ?: 0.0
    val heatRisk = weather?.daily?.values?.any { (it.tempMax ?: 0.0) > 34.0 } == true
    val humidityRisk = weather?.current?.humidity ?: soil.humidity ?: 0.0

    val landStart = aligned(parseDate(land?.start)) ?: alignedStart
    val landEnd = aligned(parseDate(land?.end)) ?: landStart.plusDays(3)
    val plantingStart = aligned(parseDate(sow?.start)) ?: landEnd.plusDays(1)
    val plantingEnd = aligned(parseDate(sow?.end)) ?: plantingStart.plusDays(2)
    val fertStart = aligned(parseDate(ferts.firstOrNull()?.start)) ?: plantingStart.plusDays(10)
    val fertEnd = aligned(parseDate(ferts.lastOrNull()?.end)) ?: fertStart
    val irrigationStart = aligned(parseDate(irrigations.firstOrNull()?.start)) ?: plantingStart.plusDays(2)
    val irrigationEnd = aligned(parseDate(irrigations.lastOrNull()?.end)) ?: irrigationStart.plusDays(1)
    val harvestStart = aligned(parseDate(harvest?.start))
        ?: alignedStart.plusDays((roadmap.predictedOffsets?.get("Harvest Days") ?: 0.0).toLong().coerceAtLeast(30))
    val harvestEnd = aligned(parseDate(harvest?.end)) ?: harvestStart.plusDays(7)
    val cropCareEnd = harvestStart
    val pestStart = aligned(parseDate(pest?.start)) ?: plantingStart.plusDays(25)
    val pestEnd = aligned(parseDate(pest?.end)) ?: harvestStart

    val spacingHint = spacingHintForCrop(crop)

    val landTasks = mutableListOf<String>().apply {
        add("Remove residues, run two cross-ploughings, then level; keep soil workable around ${"%.0f".format(soil.moisture)}% moisture.")
        add("Open 25-30 cm drains every 5-6 m so heavy showers leave quickly.")
        if (soil.organicMatter < 2.5) add("Blend 1.5-2.0 t/acre well-rotted compost before the last pass to lift organic matter.")
        if (soil.ph < 5.8) add("Broadcast 0.8-1.2 t/acre ag-lime with final tillage; avoid mixing with urea the same day.")
        if (soil.ph > 7.5) add("Add 20-25 kg/acre gypsum plus extra compost to buffer salinity and high pH.")
    }

    val soilTasks = mutableListOf<String>().apply {
        add("Balance pH (${soil.ph}) and organic matter (${soil.organicMatter}%) before sowing; keep amendments shallow for quick response.")
        add("Target basal NPK near ${soil.n.toInt()}/${soil.p.toInt()}/${soil.k.toInt()} kg/ha; follow $fertilizerPlan for splits.")
        add("Band micronutrients only if tests show gaps; avoid piling fertilizer directly on seed.")
        soilTexture?.let { add("Match water and tillage to $it soils; prevent crusting on lighter textures.") }
    }

    val sowTasks = mutableListOf<String>().apply {
        add("Use certified seed; treat with a fungicide + insecticide seed dressing before sowing.")
        add("Spacing guide: $spacingHint on moist, firm seedbeds; no standing water in the first 48 hours.")
        add("For hard seed, soak 8-12 hours then shade-dry before sowing; press seed lightly for good contact.")
        add("Align with the $season window and shift by a day if heavy rain is forecast on sowing day.")
    }

    val irrigationInterval = when {
        soil.moisture < 18 -> 3
        soil.moisture < 30 -> 5
        else -> 7
    }
    val irrigationTasks = mutableListOf<String>().apply {
        add("Settle seed/seedlings with a light $irrigationType irrigation immediately after sowing/transplanting.")
        add("Irrigate every $irrigationInterval days; shorten intervals during hot or windy spells to prevent crusting.")
        add("Use mulch or shallow hoeing to conserve moisture; drain furrows quickly after rain.")
        add("Skip irrigation if 10+ mm rain is expected within 48 hours.")
        if (heatRisk) add("Shift irrigation to early morning or evening during forecasted heat (>34°C).")
        if (rainOutlook > 10) add("Keep drains clear; forecast shows up to ${"%.0f".format(rainOutlook)} mm rain this week.")
    }

    val fertTasks = mutableListOf<String>().apply {
        add("Basal: incorporate compost with balanced NPK just before planting to anchor early growth.")
        add("Topdress at early vegetative stage with urea/DAP blend; follow with light irrigation or moist soil.")
        add("Second split near flowering or tuber bulking; place 5-7 cm away from the row to avoid root burn.")
        add("Add biofertilizer or foliar micronutrients if canopy looks pale or stunted.")
    }

    val managementTasks = listOf(
        "Weed at 15-20 and 35-40 days after sowing to keep rows open for airflow.",
        "Mulch or earth-up to anchor roots and conserve moisture; repair bunds and drains after each rain.",
        "Stake or trellis tall/vining crops; prune excess suckers to improve light penetration."
    )

    val pestTasks = mutableListOf<String>().apply {
        add("Scout weekly at dawn; check underside of leaves for eggs or early larvae.")
        add("Use pheromone/sticky traps and border trap crops to reduce moths and aphids entering the plot.")
        add("Rotate preventive fungicides during humid spells; avoid repeating the same mode of action.")
        add("Remove diseased plants and sanitize tools to stop spread.")
    }

    val harvestTasks = mutableListOf<String>().apply {
        add("Start harvest when ~85% of heads/fruits reach maturity; avoid over-ripening or lodging.")
        add("Choose a dry forecast window; prepare tarps/mats for drying and aerated crates for transport.")
        add("Dry produce to safe moisture and clean storage areas before loading.")
    }

    val landStep = RoadmapStepData(
        icon = iconStringToDrawable(land?.icon ?: "plough"),
        title = "Land Preparation",
        description = "Level, drain, and enrich the seedbed before sowing.",
        startDate = land?.start ?: landStart.toString(),
        endDate = land?.end ?: landEnd.toString(),
        durationDays = durationForDates(landStart, landEnd),
        status = "Prepare field",
        weatherNote = weatherNoteForRange(landStart.toString(), landEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(landStart, landEnd),
        progress = progressFor(durationForDates(landStart, landEnd)),
        stepNumber = 1,
        tasks = landTasks,
        dayLabel = dayLabel(landStart),
        deadlineLabel = deadlineLabel(landEnd),
        prerequisites = listOf("Finish drains and leveling before nutrient application"),
        warnings = warnings()
    )

    val soilStep = RoadmapStepData(
        icon = iconStringToDrawable("soil"),
        title = "Soil Correction & Base Nutrition",
        description = "Balance pH, organic matter, and basal nutrients using soil test values.",
        startDate = land?.start ?: landStart.toString(),
        endDate = land?.end ?: landEnd.toString(),
        durationDays = durationForDates(landStart, landEnd),
        status = "Balance soil",
        weatherNote = weatherNoteForRange(landStart.toString(), landEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(landStart, landEnd),
        progress = progressFor(durationForDates(landStart, landEnd)),
        stepNumber = 2,
        tasks = soilTasks,
        dayLabel = dayLabel(landStart),
        deadlineLabel = deadlineLabel(landEnd),
        prerequisites = listOf("Apply lime/gypsum at least 7 days before planting when needed"),
        warnings = warnings()
    )

    val sowStep = RoadmapStepData(
        icon = iconStringToDrawable(sow?.icon ?: "sowing"),
        title = "Seed Selection & Sowing",
        description = "Use treated, spaced seed in the $season window; keep seedbeds firm and moist.",
        startDate = sow?.start ?: plantingStart.toString(),
        endDate = sow?.end ?: plantingEnd.toString(),
        durationDays = durationForDates(plantingStart, plantingEnd),
        status = "Planting",
        weatherNote = weatherNoteForRange(plantingStart.toString(), plantingEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(plantingStart, plantingEnd),
        progress = progressFor(durationForDates(plantingStart, plantingEnd)),
        stepNumber = 3,
        tasks = sowTasks,
        dayLabel = dayLabel(plantingStart),
        deadlineLabel = deadlineLabel(plantingEnd),
        prerequisites = listOf("Seed treated and basal nutrients applied"),
        warnings = warnings()
    )

    val irrigationStep = RoadmapStepData(
        icon = iconStringToDrawable("irrigation"),
        title = "Irrigation Schedule",
        description = "Keep moisture steady without waterlogging; adjust intervals to field and forecast.",
        startDate = irrigations.firstOrNull()?.start ?: irrigationStart.toString(),
        endDate = irrigations.lastOrNull()?.end ?: irrigationEnd.toString(),
        durationDays = durationForDates(irrigationStart, irrigationEnd),
        status = "Water plan",
        weatherNote = weatherNoteForRange(irrigationStart.toString(), irrigationEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(irrigationStart, irrigationEnd),
        progress = progressFor(durationForDates(irrigationStart, irrigationEnd)),
        stepNumber = 4,
        tasks = irrigationTasks,
        dayLabel = dayLabel(irrigationStart),
        deadlineLabel = deadlineLabel(irrigationEnd),
        prerequisites = listOf("Bed drainage open; avoid irrigating into forecast rain"),
        warnings = warnings()
    )

    val fertStep = RoadmapStepData(
        icon = iconStringToDrawable("fertilizer"),
        title = "Fertilizer Application",
        description = "Split basal and topdressings to match crop demand and soil test gaps.",
        startDate = ferts.firstOrNull()?.start ?: fertStart.toString(),
        endDate = ferts.lastOrNull()?.end ?: fertEnd.toString(),
        durationDays = durationForDates(fertStart, fertEnd),
        status = "Nutrition",
        weatherNote = weatherNoteForRange(fertStart.toString(), fertEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(fertStart, fertEnd),
        progress = progressFor(durationForDates(fertStart, fertEnd)),
        stepNumber = 5,
        tasks = fertTasks,
        dayLabel = dayLabel(fertStart),
        deadlineLabel = deadlineLabel(fertEnd),
        prerequisites = listOf("Soil moisture adequate; avoid fertilizing just before heavy rain"),
        warnings = warnings()
    )

    val managementStep = RoadmapStepData(
        icon = iconStringToDrawable("default"),
        title = "Crop Management & Cultural Care",
        description = "Weed, mulch, train, and keep canopy airy between planting and harvest.",
        startDate = plantingEnd.toString(),
        endDate = cropCareEnd?.toString(),
        durationDays = durationForDates(plantingEnd, cropCareEnd),
        status = "In-field care",
        weatherNote = weatherNoteForRange(plantingEnd.toString(), cropCareEnd?.toString(), weather),
        timelineLabel = composeTimelineLabel(plantingEnd, cropCareEnd),
        progress = progressFor(durationForDates(plantingEnd, cropCareEnd)),
        stepNumber = 6,
        tasks = managementTasks,
        dayLabel = dayLabel(plantingEnd),
        deadlineLabel = deadlineLabel(cropCareEnd),
        prerequisites = listOf("Maintain weekly field walks for weeds and drainage repair"),
        warnings = warnings()
    )

    val pestStep = RoadmapStepData(
        icon = iconStringToDrawable(pest?.icon ?: "pest"),
        title = "Pest & Disease Prevention",
        description = "Scout routinely, rotate chemistries, and remove infection sources early.",
        startDate = pest?.start ?: pestStart.toString(),
        endDate = pest?.end ?: pestEnd.toString(),
        durationDays = durationForDates(pestStart, pestEnd),
        status = "Protection",
        weatherNote = weatherNoteForRange(pestStart.toString(), pestEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(pestStart, pestEnd),
        progress = progressFor(durationForDates(pestStart, pestEnd)),
        stepNumber = 7,
        tasks = pestTasks,
        dayLabel = dayLabel(pestStart),
        deadlineLabel = deadlineLabel(pestEnd),
        prerequisites = listOf("Traps installed and seed treatment completed"),
        warnings = buildList {
            addAll(warnings())
            if (humidityRisk > 80) add("High humidity - prioritize fungicide rotation and evening irrigation avoidance.")
        }
    )

    val harvestStep = RoadmapStepData(
        icon = iconStringToDrawable(harvest?.icon ?: "harvest"),
        title = "Harvest Preparation",
        description = "Time harvest to a dry window; prepare drying and storage ahead of cut/pick.",
        startDate = harvest?.start ?: harvestStart.toString(),
        endDate = harvest?.end ?: harvestEnd.toString(),
        durationDays = durationForDates(harvestStart, harvestEnd),
        status = "Finish strong",
        weatherNote = weatherNoteForRange(harvestStart.toString(), harvestEnd.toString(), weather),
        timelineLabel = composeTimelineLabel(harvestStart, harvestEnd),
        progress = progressFor(durationForDates(harvestStart, harvestEnd)),
        stepNumber = 8,
        tasks = harvestTasks,
        dayLabel = dayLabel(harvestStart),
        deadlineLabel = deadlineLabel(harvestEnd),
        prerequisites = listOf("Drying space cleared; tools and crates sanitized"),
        warnings = warnings()
    )

    return listOf(
        landStep,
        soilStep,
        sowStep,
        irrigationStep,
        fertStep,
        managementStep,
        pestStep,
        harvestStep
    )
}

private fun buildCalendarTasks(
    roadmap: RoadmapResponse,
    flatTasks: List<RoadmapTask>,
    generatedAt: LocalDate
): List<RoadmapTask> {
    val dayOne = generatedAt.plusDays(1)
    val enriched = mutableListOf<RoadmapTask>()

    flatTasks.forEach { task ->
        val startDate = parseDate(task.start) ?: dayOne
        val safeStart = if (startDate.isBefore(dayOne)) dayOne else startDate
        val detailParts = mutableListOf<String>()
        if (task.details.isNotBlank()) detailParts += task.details
        if (task.timeWindow.isNotBlank()) detailParts += "Window: ${task.timeWindow}"
        if (task.aiNotes.isNotBlank()) detailParts += task.aiNotes
        val mergedDetails = detailParts.joinToString(" - ").ifBlank { "Follow roadmap guidance for ${task.name}." }

        enriched += task.copy(
            start = safeStart.toString(),
            end = safeStart.toString(),
            details = mergedDetails
        )
    }

    return enriched.sortedBy { it.start }
}


private fun spacingHintForCrop(crop: String): String = when {
    crop.contains("rice", true) -> "20-25 cm rows with 2-3 seedlings per hill"
    crop.contains("wheat", true) -> "20 cm rows, 3-4 cm sowing depth"
    crop.contains("maize", true) || crop.contains("corn", true) -> "60-75 cm rows x 20-25 cm plants"
    crop.contains("potato", true) || crop.contains("tuber", true) -> "60 cm rows x ~20 cm tuber spacing"
    crop.contains("tomato", true) || crop.contains("chili", true) || crop.contains("pepper", true) -> "60-75 cm rows x 45-60 cm plants"
    crop.contains("okra", true) -> "45 cm rows x 30 cm plants"
    crop.contains("lentil", true) || crop.contains("gram", true) || crop.contains("pea", true) -> "25-30 cm rows, shallow sowing"
    crop.contains("onion", true) || crop.contains("garlic", true) -> "20 cm rows x 10 cm plants"
    else -> "30-45 cm rows with in-row spacing set by variety"
}

private fun formatDateRange(start: String?, end: String?): String {
    val startDate = parseDate(start)
    val endDate = parseDate(end)
    val label: (LocalDate?) -> String? = { date ->
        date?.format(DateTimeFormatter.ofPattern("MMM d"))
    }
    return when {
        startDate == null && endDate == null -> "as soon as the field is ready"
        startDate != null && endDate != null -> {
            if (startDate == endDate) "on ${label(startDate)}"
            else "from ${label(startDate)} to ${label(endDate)}"
        }
        startDate != null -> "on ${label(startDate)}"
        else -> "by ${label(endDate)}"
    }
}

private fun computeDurationDays(start: String?, end: String?): Long? {
    val startDate = parseDate(start) ?: return null
    val endDate = parseDate(end) ?: return null
    return ChronoUnit.DAYS.between(startDate, endDate).coerceAtLeast(0) + 1
}

private fun parseDate(value: String?): LocalDate? =
    runCatching { LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()

private fun weatherNoteForRange(start: String?, end: String?, weather: WeatherSummaryResponse?): String? {
    val daily = weather?.daily ?: return null
    val target = parseDate(start) ?: parseDate(end) ?: return null
    val forecast = daily[target.toString()] ?: daily.entries
        .sortedBy { it.key }
        .firstOrNull { entry ->
            parseDate(entry.key)?.let { !it.isBefore(target) } == true
        }?.value

    forecast ?: return null

    val notes = mutableListOf<String>()
    forecast.precip?.let {
        if (it > 12) notes += "Heavy rain expected (~${"%.0f".format(it)} mm); secure drainage."
        else if (it > 4) notes += "Showers likely; moderate irrigation."
        else if (it < 2) notes += "Dry spell expected; keep irrigation intervals tight."
    }
    forecast.tempMax?.let {
        if (it > 34) notes += "High daytime heat; work early and protect seedlings."
    }
    forecast.tempMin?.let {
        if (it < 14) notes += "Cool nights ahead; watch germination and moisture."
    }
    weather?.current?.humidity?.let {
        if (it > 85) notes += "Humidity is high; increase airflow and rotate preventive fungicides."
        else if (it < 45) notes += "Low humidity; monitor moisture to avoid stress."
    }

    return notes.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

// =====================================================================
// Convert Roadmap -> Map for Firestore (FULLY FIXED)
// =====================================================================
fun roadmapToMap(roadmap: RoadmapResponse): Map<String, Any> {

    val days: List<RoadmapDay> = roadmap.roadmapDays
        ?: roadmap.roadmap?.mapIndexed { index, task ->
            RoadmapDay(dayIndex = index, date = task.start ?: roadmap.startDate, tasks = listOf(task))
        }
        ?: emptyList()
    val dayList = days.map { day ->
        mapOf(
            "day_index" to day.dayIndex,
            "date" to day.date,
            "tasks" to day.tasks.map { t ->
                mapOf(
                    "title" to t.name,
                    "description" to t.details,
                    "duration_minutes" to t.durationMinutes,
                    "priority" to t.priority,
                    "materials" to t.materials,
                    "weather_sensitive" to t.weatherSensitive,
                    "time_window" to t.timeWindow,
                    "ai_notes" to t.aiNotes
                )
            }
        )
    }

    val safePredictedOffsets = roadmap.predictedOffsets ?: emptyMap()

    val safeWeatherSnapshot = roadmap.weatherSnapshot ?: emptyMap()

    val safeForecastDaily = roadmap.forecastDaily?.mapValues {
        (it.value as? Map<*, *>)?.mapValues { entry -> entry.value ?: "" } ?: (it.value ?: "")
    } ?: emptyMap()

    return mapOf(
        "crop" to roadmap.crop,
        "generation_date" to roadmap.generationDate,
        "start_date" to roadmap.startDate,
        "predicted_offsets" to safePredictedOffsets,
        "weather_snapshot" to safeWeatherSnapshot,
        "forecast_daily" to safeForecastDaily,
        "roadmap" to dayList
    )
}

// =====================================================================
// ICON CONVERTER
// =====================================================================
fun iconStringToDrawable(iconString: String?): Int {
    return when (iconString) {
        "prep", "field_prep", "plough" -> R.drawable.ic_field_prep
        "soil", "soil_amend" -> R.drawable.ic_soil
        "sowing", "seedling", "planting" -> R.drawable.ic_sowing
        "fertilizer", "fert" -> R.drawable.ic_fertilizer
        "irrigation", "water" -> R.drawable.ic_irrigation
        "pest", "disease" -> R.drawable.ic_pest
        "harvest" -> R.drawable.ic_harvest
        else -> R.drawable.ic_default_task
    }
}

// =====================================================================
// UI HELPERS
// =====================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionDropdownInput(
    label: String,
    options: List<SelectionOption>,
    selectedValue: String,
    onOptionSelected: (SelectionOption) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    searchable: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember {
        mutableStateOf(options.firstOrNull { it.value == selectedValue }?.label ?: selectedValue)
    }

    LaunchedEffect(selectedValue, options) {
        query = options.firstOrNull { it.value == selectedValue }?.label ?: selectedValue
    }

    val filtered = remember(query, options, searchable) {
        if (!searchable || query.isBlank()) options
        else options.filter { opt ->
            opt.label.contains(query, ignoreCase = true) ||
                    opt.value.contains(query, ignoreCase = true)
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                value = if (searchable) query else options.firstOrNull { it.value == selectedValue }?.label
                    ?: query,
                onValueChange = {
                    if (searchable) {
                        query = it
                        expanded = true
                    }
                },
                readOnly = !searchable,
                placeholder = { Text("Select") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor()
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                filtered.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            onOptionSelected(option)
                            query = option.label
                            expanded = false
                        }
                    )
                }
            }
        }

        supportingText?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownInput(
    label: String,
    options: List<String>,
    selectedOption: String,
    onOptionSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                value = selectedOption,
                onValueChange = {},
                readOnly = true,
                placeholder = { Text("Select") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor()
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onOptionSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }

        supportingText?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlannerSectionCard(
    icon: Int,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    accent: Color = AppGreen,
    content: @Composable ColumnScope.() -> Unit
) {
    val base = MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp)
    val overlay = MaterialTheme.colorScheme.surfaceColorAtElevation(8.dp)
    RoundedCard(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        elevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            base,
                            overlay.copy(alpha = 0.72f)
                        )
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            brush = Brush.linearGradient(
                                listOf(accent.copy(alpha = 0.2f), accent.copy(alpha = 0.12f))
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = icon),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun InputGroupLabel(text: String, iconRes: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(
                    color = AppGreen.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = AppGreen,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(text, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun StatusChip(label: String) {
    Surface(
        color = AppGreen.copy(alpha = 0.12f),
        shape = RoundedCornerShape(50)
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = AppGreen,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun PlannerTwoColumnRow(
    first: @Composable () -> Unit,
    second: (@Composable () -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) { first() }
        Box(modifier = Modifier.weight(1f)) { second?.invoke() ?: Spacer(modifier = Modifier.height(0.dp)) }
    }
}

@Composable
fun PlannerTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    supporting: String? = null,
    placeholder: String? = null,
    leadingIcon: Int? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            leadingIcon = leadingIcon?.let {
                {
                    Icon(
                        painter = painterResource(id = it),
                        contentDescription = null,
                        tint = AppGreen
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = keyboardOptions
        )
        supporting?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CultivationRoadmapSection(steps: List<RoadmapStepData>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Cultivation Roadmap",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)
            ),
            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                steps.forEachIndexed { index, step ->
                    RoadmapStep(
                        step = step,
                        isFirst = index == 0,
                        isLast = index == steps.lastIndex,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (index != steps.lastIndex) {
                        Divider(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RoadmapStep(
    step: RoadmapStepData,
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Column(
            modifier = Modifier.width(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!isFirst) {
                Box(
                    modifier = Modifier
                        .height(18.dp)
                        .width(4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppGreen.copy(alpha = 0.55f))
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(AppGreen),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = step.icon),
                    contentDescription = null,
                    tint = Color.White
                )
            }

            if (!isLast) {
                Box(
                    modifier = Modifier
                        .height(18.dp)
                        .width(4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppGreen.copy(alpha = 0.55f))
                )
            }
        }

        ElevatedCard(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ),
            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (step.stepNumber > 0) {
                        Text(
                            "Step ${step.stepNumber}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = AppGreen
                        )
                    }
                    Text(
                        step.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    step.status?.let { MiniChip(text = it) }
                    step.dayLabel?.let { MiniChip(text = it, icon = Icons.Outlined.Schedule) }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    step.startDate?.let { MiniChip(text = "Start ${formatDisplayDate(it)}", icon = Icons.Outlined.Schedule) }
                    step.endDate?.let { MiniChip(text = "End ${formatDisplayDate(it)}", icon = Icons.Outlined.Schedule) }
                    step.durationDays?.let { MiniChip(text = "${it}d") }
                    step.deadlineLabel?.let { MiniChip(text = it) }
                }

                step.timelineLabel?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LinearProgressIndicator(
                    progress = { step.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                )

                Text(
                    step.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (step.tasks.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        step.tasks.forEach { taskText ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(AppGreen)
                                )
                                Text(
                                    taskText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (step.prerequisites.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Prerequisites",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        step.prerequisites.forEach { pre ->
                            Text(
                                pre,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (step.warnings.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f))
                            .padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                "Risks",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        step.warnings.forEach { warn ->
                            Text(
                                warn,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                step.weatherNote?.let { note ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .padding(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cloud,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniChip(text: String, icon: ImageVector? = null) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            icon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatDisplayDate(raw: String?): String =
    parseDate(raw)?.format(DateTimeFormatter.ofPattern("MMM d")) ?: (raw ?: "")

// =====================================================================
// MOCK RESULT
// =====================================================================
@RequiresApi(Build.VERSION_CODES.O)
private fun getMockPlannerResultWithOriginal(): PlannerResult {
    return PlannerResult(
        roadmap = listOf(
            RoadmapStepData(
                icon = R.drawable.ic_field_prep,
                title = "Land Preparation",
                description = "Level plots, keep workable moisture, and add compost before final tillage.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Prepare field",
                weatherNote = "Awaiting live weather sync",
                timelineLabel = "Set after GPS",
                progress = 0.15f
            ),
            RoadmapStepData(
                icon = R.drawable.ic_soil,
                title = "Soil Nutrient Correction",
                description = "Balance pH toward neutral and target balanced NPK with organic matter support.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Balance soil",
                weatherNote = "Use recent soil test where available",
                timelineLabel = "Set after GPS",
                progress = 0.1f
            ),
            RoadmapStepData(
                icon = R.drawable.ic_sowing,
                title = "Sowing Timeline",
                description = "Use treated seed, maintain 20-25 cm rows, and avoid waterlogging at germination.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Planting",
                weatherNote = "Weather-aligned after GPS fetch",
                timelineLabel = "Set after GPS",
                progress = 0.15f
            ),
            RoadmapStepData(
                icon = R.drawable.ic_irrigation,
                title = "Irrigation",
                description = "Surface irrigate lightly every 5-7 days; pause if heavy rain is forecast.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Water plan",
                weatherNote = "Live forecast will adjust intervals",
                timelineLabel = "Set after GPS",
                progress = 0.12f
            ),
            RoadmapStepData(
                icon = R.drawable.ic_fertilizer,
                title = "Fertilizer Plan",
                description = "Apply basal NPK at planting and top-dress around tillering/flowering.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Nutrition",
                weatherNote = "Use split doses; avoid heavy rain windows",
                timelineLabel = "Set after GPS",
                progress = 0.12f
            ),
            RoadmapStepData(
                icon = R.drawable.ic_harvest,
                title = "Harvest",
                description = "Harvest at the correct maturity stage for maximum yield.",
                startDate = null,
                endDate = null,
                durationDays = null,
                status = "Finish strong",
                weatherNote = "Plan drying space ahead of rainfall",
                timelineLabel = "Set after GPS",
                progress = 0.1f
            )
        ),
        insights = emptyList(),
        roadmapDays = emptyList(),
        calendarTasks = emptyList(),
        generationDate = LocalDate.now()
    )
}

@RequiresApi(Build.VERSION_CODES.O)
@Preview(showBackground = true)
@Composable
fun PreviewPlanner() {
    AgriGuideAITheme {
        CultivationPlannerScreen(rememberNavController())
    }
}
