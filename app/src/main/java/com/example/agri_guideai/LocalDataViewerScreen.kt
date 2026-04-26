package com.example.agri_guideai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.example.agri_guideai.data.local.entities.DiseaseScanEntity
import com.example.agri_guideai.data.local.entities.RoadmapEntity
import com.example.agri_guideai.data.local.entities.SoilTestEntity
import com.example.agri_guideai.logic.SavedAiResult
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalDataViewerScreen(navController: NavController) {
    val context = LocalContext.current
    val viewModel: LocalDataViewerViewModel = viewModel(factory = LocalDataViewerViewModelFactory(context.applicationContext))
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableStateOf(0) }
    var showDeleteDialog by remember { mutableStateOf<Any?>(null) }

    if (showDeleteDialog != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text("Confirm Deletion") },
            text = { Text("Are you sure you want to delete this item? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        when (val item = showDeleteDialog) {
                            is RoadmapEntity -> viewModel.deleteRoadmap(item)
                            is SoilTestEntity -> viewModel.deleteSoilTest(item)
                            is DiseaseScanEntity -> viewModel.deleteDiseaseScan(item)
                        }
                        showDeleteDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                Button(onClick = { showDeleteDialog = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Data Viewer") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("AI Results") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Roadmaps") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Soil Tests") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Disease Scans") })
            }

            if (uiState.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                when (selectedTab) {
                    0 -> SavedResultsList(uiState.savedAiResults)
                    1 -> RoadmapsList(uiState.roadmaps, onDelete = { showDeleteDialog = it })
                    2 -> SoilTestsList(uiState.soilTests, onDelete = { showDeleteDialog = it })
                    3 -> DiseaseScansList(uiState.diseaseScans, onDelete = { showDeleteDialog = it })
                }
            }
        }
    }
}

@Composable
private fun SavedResultsList(items: List<SavedAiResult>) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items) { result ->
            val parsed = remember(result.payloadJson) { parseSavedResult(result) }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${result.type}: ${result.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    parsed.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    parsed.details.forEach { Text("- $it", style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    result.timestampIso?.let { Text("Saved: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        if (items.isEmpty()) {
            item {
                Text(
                    "No saved AI results yet. Run crop, disease, irrigation, or roadmap flows to populate this list.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun RoadmapsList(roadmaps: List<RoadmapEntity>, onDelete: (RoadmapEntity) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(roadmaps) { roadmap ->
            val preview = remember(roadmap.id, roadmap.outputJson) { roadmapPreview(roadmap.outputJson) }
            val expanded = remember(roadmap.id) { mutableStateOf(false) }
            val tasksToShow = if (expanded.value) preview.tasks else preview.upcoming
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(roadmap.crop, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Start: ${roadmap.startDate} | Created: ${roadmap.createdAtIso}", style = MaterialTheme.typography.bodyMedium)
                    Text("Tasks: ${preview.taskCount}", style = MaterialTheme.typography.bodyMedium)
                    if (tasksToShow.isNotEmpty()) {
                        Text(if (expanded.value) "All tasks" else "Upcoming tasks", style = MaterialTheme.typography.labelLarge)
                        tasksToShow.forEach { Text("- $it", style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (preview.tasks.size > preview.upcoming.size) {
                            TextButton(onClick = { expanded.value = !expanded.value }) {
                                Text(if (expanded.value) "Hide roadmap" else "View full roadmap")
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = { onDelete(roadmap) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
        if (roadmaps.isEmpty()) {
            item { Text("No roadmaps saved yet.", modifier = Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun SoilTestsList(soilTests: List<SoilTestEntity>, onDelete: (SoilTestEntity) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(soilTests) { test ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Soil Test", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("pH ${test.ph} | Moisture ${test.moisture}", style = MaterialTheme.typography.bodyMedium)
                    Text("N ${test.n} | P ${test.p} | K ${test.k}", style = MaterialTheme.typography.bodyMedium)
                    test.organicMatter?.let { Text("Organic Matter: $it", style = MaterialTheme.typography.bodyMedium) }
                    test.notes.takeIf { !it.isNullOrBlank() }?.let { Text("Notes: $it", style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = { onDelete(test) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
        if (soilTests.isEmpty()) {
            item { Text("No soil tests saved yet.", modifier = Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun DiseaseScansList(scans: List<DiseaseScanEntity>, onDelete: (DiseaseScanEntity) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(scans) { scan ->
            val parsed = remember(scan.detailsJson) { parseDiseaseDetails(scan) }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(parsed.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Confidence: ${parsed.confidence}", style = MaterialTheme.typography.bodyMedium)
                    parsed.severity?.let { Text("Severity: $it", style = MaterialTheme.typography.bodyMedium) }
                    parsed.advice?.let { Text("Advice: $it", style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    Text("Timestamp: ${scan.timestampIso}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = { onDelete(scan) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
        if (scans.isEmpty()) {
            item { Text("No disease scans saved yet.", modifier = Modifier.padding(16.dp)) }
        }
    }
}

private data class RoadmapPreview(val taskCount: Int, val upcoming: List<String>, val tasks: List<String>)
private data class ParsedSavedResult(val subtitle: String?, val details: List<String>)
private data class ParsedDisease(val label: String, val confidence: String, val severity: String?, val advice: String?)

private fun roadmapPreview(outputJson: String): RoadmapPreview {
    return try {
        val obj = JSONObject(outputJson)
        val roadmap = obj.optJSONArray("roadmap") ?: JSONArray()
        val firstTasks = mutableListOf<String>()
        val allTasks = mutableListOf<String>()

        for (i in 0 until roadmap.length()) {
            val task = roadmap.optJSONObject(i)
            val name = task?.optString("name").orEmpty()
            val start = task?.optString("start").orEmpty()
            val end = task?.optString("end").orEmpty()
            if (name.isNotBlank()) {
                val schedule = when {
                    start.isNotBlank() && end.isNotBlank() -> "$start to $end"
                    start.isNotBlank() -> start
                    else -> ""
                }
                val line = if (schedule.isNotBlank()) "$name - $schedule" else name
                allTasks.add(line)
                if (firstTasks.size < 3) firstTasks.add(line)
            }
        }

        RoadmapPreview(
            taskCount = roadmap.length(),
            upcoming = firstTasks,
            tasks = allTasks.ifEmpty { firstTasks }
        )
    } catch (_: Exception) {
        RoadmapPreview(taskCount = 0, upcoming = emptyList(), tasks = emptyList())
    }
}

private fun parseSavedResult(result: SavedAiResult): ParsedSavedResult {
    val details = mutableListOf<String>()
    var subtitle: String? = result.summary
    val payload = result.payloadJson
    if (!payload.isNullOrBlank()) {
        try {
            val obj = JSONObject(payload)
            when (result.type.lowercase()) {
                "crop" -> {
                    val rec = obj.optString("recommended_crop", obj.optString("predicted_crop", result.title))
                    val scsi = obj.optInt("scsi", -1)
                    if (scsi >= 0) details.add("Suitability: $scsi%")
                    subtitle = "Recommended crop: $rec"
                    obj.optJSONArray("recommended_improvements")?.let { arr ->
                        for (i in 0 until minOf(2, arr.length())) {
                            arr.optString(i)?.takeIf { it.isNotBlank() }?.let { details.add(it) }
                        }
                    }
                }
                "irrigation" -> {
                    val rec = obj.optString("recommendation", result.title)
                    val next = obj.optString("next_irrigation_date")
                    subtitle = "Irrigation: $rec"
                    if (next.isNotBlank()) details.add("Next date: $next")
                    val liters = obj.optDouble("suggested_volume_liters", Double.NaN)
                    if (!liters.isNaN()) details.add("Volume: ${liters.toInt()} L")
                }
                "roadmap" -> {
                    val count = obj.optJSONArray("roadmap")?.length() ?: 0
                    val crop = obj.optString("crop", result.title)
                    subtitle = "$crop - $count tasks"
                }
                "disease" -> {
                    val label = obj.optString("disease", result.title)
                    val conf = obj.optDouble("confidence", Double.NaN)
                    val severity = obj.optString("severity")
                    val confText = (conf * 100).takeIf { !it.isNaN() }?.let { "%.1f%%".format(it) } ?: "--"
                    subtitle = "$label - $confText"
                    if (severity.isNotBlank()) details.add("Severity: $severity")
                    obj.optJSONArray("prevention")?.let { arr ->
                        if (arr.length() > 0) details.add("Prevention: ${arr.optString(0)}")
                    }
                }
            }
        } catch (_: Exception) {
        }
    }
    return ParsedSavedResult(subtitle = subtitle, details = details)
}

private fun parseDiseaseDetails(scan: DiseaseScanEntity): ParsedDisease {
    val label = scan.label ?: "Unknown"
    var severity: String? = null
    var advice: String? = null
    var confidence = scan.confidence?.let { "%.1f%%".format(it * 100) } ?: "--"
    val raw = scan.detailsJson
    if (!raw.isNullOrBlank()) {
        try {
            val obj = JSONObject(raw)
            val guide = obj.optJSONObject("guide")
            severity = obj.optString("severity").ifBlank { null } ?: obj.optString("severity_text").ifBlank { null }
            advice = obj.optString("advice").ifBlank { null } ?: guide?.optString("common_name")
            val conf = obj.optDouble("confidence", Double.NaN)
            if (!conf.isNaN()) confidence = "%.1f%%".format(conf * 100)
        } catch (_: Exception) {
        }
    }
    return ParsedDisease(label = label, confidence = confidence, severity = severity, advice = advice)
}

