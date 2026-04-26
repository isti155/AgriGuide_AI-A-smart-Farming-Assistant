package com.example.agri_guideai

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.agri_guideai.ui.components.SessionUserHeader
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoilTestScreen(
    navController: NavController,
    viewModel: CropRecommendationViewModel = viewModel()
) {
    val context = LocalContext.current
    val inputState by viewModel.inputs.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var reportUri by remember { mutableStateOf<Uri?>(null) }
    val reportPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            reportUri = uri
            scope.launch { snackbarHostState.showSnackbar("Report attached: ${uri.lastPathSegment ?: "Soil report"}") }
        } else {
            scope.launch { snackbarHostState.showSnackbar("No file selected") }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            viewModel.prefillWeather(context)
        } else {
            scope.launch { snackbarHostState.showSnackbar("Location permission needed to pre-fill weather data.") }
        }
    }

    LaunchedEffect(Unit) {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { snackbarHostState.showSnackbar(it) }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Soil Test & Recommendation", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        val showResult = uiState.result.hasContent()

        Crossfade(
            targetState = when {
                uiState.loading -> "loading"
                showResult -> "result"
                else -> "input"
            },
            animationSpec = tween(durationMillis = 350),
            modifier = Modifier
                .padding(innerPadding)
                .padding(16.dp)
        ) { state ->
            when (state) {
                "loading" -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                }

                "result" -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item {
                            ResultHeader(
                                onBack = {
                                    viewModel.resetAll()
                                    reportUri = null
                                },
                                onRegenerate = { viewModel.fetchRecommendation(context) }
                            )
                        }

                        item {
                            ResultSummaryCard(result = uiState.result)
                        }
                    }
                }

                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item { SoilHeaderCard() }
                        item { SampleSoilTestReportCard() }
                        item {
                            UploadReportSection(
                                uri = reportUri,
                                onUploadClick = { reportPicker.launch("*/*") }
                            )
                        }
                        item {
                            ManualSoilEntrySection(
                                input = inputState,
                                onInputChange = viewModel,
                                ranges = SoilReferenceData.parameterRanges
                            )
                        }
                        item {
                            PrimaryActionButtons(
                                isLoading = uiState.loading,
                                onGetRecommendation = { viewModel.fetchRecommendation(context) },
                                onClear = {
                                    viewModel.resetAll()
                                    reportUri = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SoilHeaderCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(8.dp, shape = RoundedCornerShape(18.dp)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Science, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Field Soil Health", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Enter soil lab values or upload a report. Ranges come from local soil tests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadReportSection(uri: Uri?, onUploadClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Upload Soil Test Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FilledTonalButton(onClick = onUploadClick, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Attach PDF / Image")
            }
            Text(
                "Upload your government/research soil test PDF or image. The system will extract values automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            uri?.let {
                Text(
                    "Selected: ${it.lastPathSegment ?: it.toString()}",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun ManualSoilEntrySection(
    input: SoilInputState,
    onInputChange: CropRecommendationViewModel,
    ranges: Map<String, SoilParameterRange>
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionCard(title = "Soil Chemistry", icon = Icons.Outlined.Science) {
            ParameterInputField(
                label = "Soil pH",
                value = input.ph,
                placeholder = ranges["ph"]?.placeholder ?: "",
                supporting = "Ideal ${ranges["ph"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Science,
                onValueChange = onInputChange::updatePh
            )
            ParameterInputField(
                label = "Nitrogen (N)",
                value = input.nitrogen,
                placeholder = ranges["n"]?.placeholder ?: "",
                supporting = "Typical ${ranges["n"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Eco,
                onValueChange = onInputChange::updateNitrogen
            )
            ParameterInputField(
                label = "Phosphorus (P)",
                value = input.phosphorus,
                placeholder = ranges["p"]?.placeholder ?: "",
                supporting = "Typical ${ranges["p"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Eco,
                onValueChange = onInputChange::updatePhosphorus
            )
            ParameterInputField(
                label = "Potassium (K)",
                value = input.potassium,
                placeholder = ranges["k"]?.placeholder ?: "",
                supporting = "Typical ${ranges["k"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Eco,
                onValueChange = onInputChange::updatePotassium
            )
            ParameterInputField(
                label = "Organic Matter",
                value = input.organicMatter,
                placeholder = ranges["om"]?.placeholder ?: "",
                supporting = "Healthy soil keeps ${ranges["om"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Eco,
                onValueChange = onInputChange::updateOrganicMatter
            )
        }

        SectionCard(title = "Weather Factors", icon = Icons.Outlined.WbSunny) {
            ParameterInputField(
                label = "Temperature (C)",
                value = input.temperature,
                placeholder = ranges["temperature"]?.placeholder ?: "",
                supporting = "Dataset median ${ranges["temperature"]?.exampleValue() ?: ""}",
                icon = Icons.Outlined.Thermostat,
                onValueChange = onInputChange::updateTemperature
            )
            ParameterInputField(
                label = "Rainfall (mm/month)",
                value = input.rainfall,
                placeholder = ranges["rainfall"]?.placeholder ?: "",
                supporting = "Local range ${ranges["rainfall"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Cloud,
                onValueChange = onInputChange::updateRainfall
            )
            ParameterInputField(
                label = "Humidity (%)",
                value = input.humidity,
                placeholder = ranges["humidity"]?.placeholder ?: "",
                supporting = "Ideal ${ranges["humidity"]?.idealRange ?: ""}",
                icon = Icons.Outlined.Cloud,
                onValueChange = onInputChange::updateHumidity
            )
        }

        SectionCard(title = "Field Conditions", icon = Icons.Outlined.WaterDrop) {
            ParameterInputField(
                label = "Soil Moisture (%)",
                value = input.moisture,
                placeholder = ranges["moisture"]?.placeholder ?: "",
                supporting = "Workable moisture ${ranges["moisture"]?.idealRange ?: ""}",
                icon = Icons.Outlined.WaterDrop,
                onValueChange = onInputChange::updateMoisture
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Divider()
            content()
        }
    }
}

@Composable
private fun ParameterInputField(
    label: String,
    value: String,
    placeholder: String,
    supporting: String? = null,
    icon: ImageVector? = null,
    onValueChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            leadingIcon = icon?.let { { Icon(it, contentDescription = null) } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, keyboardType = KeyboardType.Decimal)
        )
        supporting?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PrimaryActionButtons(
    isLoading: Boolean,
    onGetRecommendation: () -> Unit,
    onClear: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onGetRecommendation,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isLoading) "Working..." else "Submit for Recommendation", fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Outlined.DeleteSweep, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Clear all")
        }
    }
}

@Composable
private fun ResultHeader(onBack: () -> Unit, onRegenerate: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(onClick = onBack) {
            Text("Back to inputs")
        }
        ElevatedButton(onClick = onRegenerate) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Regenerate")
        }
    }
}

@Composable
private fun ResultSummaryCard(
    result: SoilResultState
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Recommendation Summary", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            result.recommendedCrop?.let {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                        .padding(12.dp)
                        .fillMaxWidth()
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Recommended Crop", fontWeight = FontWeight.SemiBold)
                        Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            } ?: Text("Recommended crop: Pending", color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (result.topK.isNotEmpty()) {
                Text("Top Matches", fontWeight = FontWeight.SemiBold)
                val maxScore = result.topK.maxOfOrNull { it.second }?.takeIf { it > 0f }
                result.topK.forEach { (crop, rawScore) ->
                    val normalized = maxScore?.let { (rawScore / it).coerceAtLeast(0f) } ?: 0f
                    val percent = (normalized * 100).roundToInt().coerceIn(0, 100)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(crop, fontWeight = FontWeight.Medium)
                            Text("$percent%", fontWeight = FontWeight.SemiBold)
                        }
                        LinearProgressIndicator(
                            progress = { normalized.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }
                }
            }

            result.scsi?.let { scsi ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Field Condition Index", fontWeight = FontWeight.SemiBold)
                        Text("$scsi - ${result.scsiText ?: "Soil condition"}", color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }

            if (result.improvements.isNotEmpty()) {
                Text("Suggested Improvements", fontWeight = FontWeight.SemiBold)
                result.improvements.take(4).forEach {
                    Text("- $it", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (result.advice.isNotEmpty()) {
                Divider()
                Text("Soil Health Insights", fontWeight = FontWeight.Bold)
                result.advice.forEach { advice ->
                    SoilAdviceRow(advice)
                }
            }
        }
    }
}

@Composable
private fun SoilAdviceRow(advice: SoilAdvice) {
    val statusColor = when (advice.status) {
        "Below normal" -> MaterialTheme.colorScheme.error
        "Above normal" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), shape = RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(advice.parameter, fontWeight = FontWeight.SemiBold)
            Text(advice.status, color = statusColor, fontWeight = FontWeight.Bold)
        }
        Text(advice.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(advice.improvement, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
