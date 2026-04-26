package com.example.agri_guideai

import android.app.DatePickerDialog
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.agri_guideai.ui.components.SessionUserHeader
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun IrrigationPlannerScreen(
    navController: NavController,
    viewModel: IrrigationPlannerViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(state.error) {
        state.error?.let { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
    }

    var showDatePicker by remember { mutableStateOf(false) }
    val calendar = Calendar.getInstance()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Irrigation Planner", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back"
                        )
                    }
                },
                actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        val background = Brush.verticalGradient(
            listOf(Color(0xFFF7FFF7), Color(0xFFEFFFF2))
        )
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(background)
        ) {
            if (state.isLoading || state.forecastLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    SummaryCard(
                        state = state,
                        onRefresh = { viewModel.fetchForecast() }
                    )
                }

                item {
                    FieldSelectorCard(
                        crop = state.cropName,
                        area = state.fieldAreaHa,
                        onCropSelected = { viewModel.updateCrop(it) },
                        onAreaChanged = { viewModel.updateArea(it) }
                    )
                }

                item {
                    ManualInputCard(
                        state = state,
                        onMoistureChange = { viewModel.updateManualMoisture(it) },
                        onThresholdChange = { viewModel.updateThreshold(it) },
                        onDatePick = { showDatePicker = true }
                    )
                }

                item {
                    ForecastCard(state.forecast)
                }

                item {
                    RecommendationCard(
                        state = state,
                        onPredict = { viewModel.predictIrrigation() },
                        onIrrigateNow = {
                            viewModel.scheduleManual(
                                LocalDate.now(),
                                "Manual irrigate now",
                                state.recommendation?.suggestedVolumeLiters
                            )
                            IrrigationUtils.sendNotification(context, "Irrigate today", "Manual irrigation scheduled")
                        },
                        onSchedule = {
                            viewModel.scheduleManual(
                                state.manualIrrigationDate ?: LocalDate.now().plusDays(1),
                                "Scheduled by farmer",
                                state.recommendation?.suggestedVolumeLiters
                            )
                        },
                        onDelay = {
                            val delayed = state.nextIrrigationDate?.plusDays(1) ?: LocalDate.now().plusDays(1)
                            viewModel.scheduleManual(delayed, "Delayed due to rain", state.recommendation?.suggestedVolumeLiters)
                        }
                    )
                }

                if (state.alerts.isNotEmpty()) {
                    item {
                        AlertList(state.alerts)
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val picked = LocalDate.of(year, month + 1, dayOfMonth)
                viewModel.updateManualDate(picked)
                showDatePicker = false
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }
}

@Composable
private fun SummaryCard(state: IrrigationPlannerUiState, onRefresh: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Current Summary", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                MetricPill(
                    icon = Icons.Default.WaterDrop,
                    label = "Soil Moisture",
                    value = state.manualSoilMoisture?.let { "${"%.1f".format(it)}%" }
                        ?: state.soilMoisture?.let { "${"%.1f".format(it)}%" } ?: "Enter value",
                    modifier = Modifier.weight(1f)
                )
                MetricPill(
                    icon = Icons.Default.Schedule,
                    label = "Next Irrigation",
                    value = state.nextIrrigationDate?.toString() ?: "Not set",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Crop: ${state.cropName} | Area: ${"%.2f".format(state.fieldAreaHa)} ha",
                color = Color(0xFF2F5D3A),
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Refresh forecast")
                }
                OutlinedButton(onClick = { /* future: navigate to soil test */ }, modifier = Modifier.weight(1f)) {
                    Text("Update soil data")
                }
            }
        }
    }
}

@Composable
private fun MetricPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color(0xFFF5F8F5), RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Color(0xFF2F5D3A))
            Spacer(Modifier.width(6.dp))
            Text(label, color = Color.Gray, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun FieldSelectorCard(
    crop: String,
    area: Double,
    onCropSelected: (String) -> Unit,
    onAreaChanged: (String) -> Unit
) {
    val crops = listOf("Rice", "Wheat", "Maize", "Potatoes", "Tomatoes", "Onions", "Banana")
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Field & Crop", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Crop", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                DropdownField(options = crops, value = crop, onValueChange = onCropSelected)
            }
            OutlinedTextField(
                value = "%.2f".format(area),
                onValueChange = onAreaChanged,
                label = { Text("Field area (ha)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun DropdownField(options: List<String>, value: String, onValueChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier,
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F8F5))
    ) {
        Row(
            Modifier
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(value, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { expanded = !expanded }) {
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
        androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(opt) },
                    onClick = {
                        onValueChange(opt)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ManualInputCard(
    state: IrrigationPlannerUiState,
    onMoistureChange: (String) -> Unit,
    onThresholdChange: (String) -> Unit,
    onDatePick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Manual overrides", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            OutlinedTextField(
                value = state.manualSoilMoisture?.toString()
                    ?: state.soilMoisture?.toString().orEmpty(),
                onValueChange = onMoistureChange,
                label = { Text("Soil moisture (%)") },
                singleLine = true,
                trailingIcon = { Icon(Icons.Default.WaterDrop, contentDescription = null) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = state.customThreshold?.toString().orEmpty(),
                onValueChange = onThresholdChange,
                label = { Text("Custom safe threshold (%)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Manual irrigation date:", fontWeight = FontWeight.Medium)
                TextButton(onClick = onDatePick) {
                    Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(state.manualIrrigationDate?.toString() ?: "Pick date")
                }
            }
            Text(
                "Provide manual values if sensors are offline. AI will use your inputs when available.",
                color = Color.Gray,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun ForecastCard(forecast: List<IrrigationForecastDay>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("3-day weather outlook", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (forecast.isEmpty()) {
                Text("No forecast available. Refresh to fetch latest weather.", color = Color.Gray)
            } else {
                forecast.forEach { day ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF5F8F5), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Cloud, contentDescription = null, tint = Color(0xFF2F5D3A))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(day.date.toString(), fontWeight = FontWeight.SemiBold)
                            Text("Rain: ${"%.1f".format(day.precipMm)} mm", color = Color.Gray, fontSize = 12.sp)
                        }
                        Text(
                            listOfNotNull(
                                day.maxTemp?.let { "Max ${"%.0f".format(it)} deg" },
                                day.minTemp?.let { "Min ${"%.0f".format(it)} deg" }
                            ).joinToString(" | "),
                            fontSize = 12.sp,
                            color = Color(0xFF2F5D3A)
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun RecommendationCard(
    state: IrrigationPlannerUiState,
    onPredict: () -> Unit,
    onIrrigateNow: () -> Unit,
    onSchedule: () -> Unit,
    onDelay: () -> Unit
) {
    val rec = state.recommendation
    val bgColor = when (rec?.type) {
        IrrigationRecommendationType.IRRIGATE_NOW -> Color(0xFFFFF0ED)
        IrrigationRecommendationType.DELAY -> Color(0xFFEFF6FF)
        else -> Color(0xFFEFF7EF)
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Recommendation", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            EngineBadge(
                engine = state.engineUsed,
                usedFallback = state.usedFallback
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = bgColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = rec?.type?.let { it.name.replace("_", " ").lowercase().replaceFirstChar(Char::uppercase) }
                            ?: "Tap predict to get a plan",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(rec?.reason ?: "Weather, soil, and crop data will be combined to schedule irrigation.", color = Color.DarkGray)
                    if (rec?.date != null) {
                        Text("Next irrigation date: ${rec.date}", fontWeight = FontWeight.SemiBold)
                    }
                    if (rec?.suggestedVolumeLiters != null && rec.suggestedVolumeLiters > 0) {
                        Text("Suggested water: ${rec.suggestedVolumeLiters} L", color = Color(0xFF2F5D3A))
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onPredict,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2F5D3A))
                ) {
                    Text("Predict irrigation", color = Color.White)
                }
                OutlinedButton(onClick = onIrrigateNow, modifier = Modifier.weight(1f)) {
                    Text("Irrigate now")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                ElevatedButton(onClick = onSchedule, modifier = Modifier.weight(1f)) {
                    Text("Schedule")
                }
                ElevatedButton(onClick = onDelay, modifier = Modifier.weight(1f)) {
                    Text("Snooze / Delay")
                }
            }
        }
    }
}

@Composable
private fun EngineBadge(engine: String, usedFallback: Boolean) {
    val bg = if (usedFallback) Color(0xFFFFF4E5) else Color(0xFFE6F4EA)
    val textColor = if (usedFallback) Color(0xFF8A4B05) else Color(0xFF1B5E20)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        val label = if (usedFallback) "Logic engine" else "AI model"
        Text("$label • $engine", color = textColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AlertList(alerts: List<IrrigationAlert>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        alerts.forEach { alert ->
            val color = when (alert.severity) {
                "critical" -> Color(0xFFFFE6E0)
                "warning" -> Color(0xFFFFF5E0)
                else -> Color(0xFFE8F0FF)
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = color),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(alert.title, fontWeight = FontWeight.Bold)
                    Text(alert.message, color = Color.DarkGray)
                }
            }
        }
    }
}
