package com.example.agri_guideai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.agri_guideai.data.FirestoreRepository
import com.example.agri_guideai.network.RoadmapTask
import com.example.agri_guideai.ui.components.RoundedCard
import com.example.agri_guideai.ui.components.ShimmerPlaceholder
import com.example.agri_guideai.ui.components.SessionUserHeader
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedRoadmapDetailScreen(
    navController: NavController,
    docId: String
) {
    val repo = remember { FirestoreRepository() }
    val scope = rememberCoroutineScope()

    var roadmap by remember { mutableStateOf<Map<String, Any>?>(null) }
    var tasks by remember { mutableStateOf<List<RoadmapTask>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFF8FFF8), Color(0xFFF4FFF4))
    )

    fun loadRoadmap() {
        isLoading = true
        errorMsg = null
        tasks = emptyList()
        roadmap = null

        scope.launch {
            try {
                val data = try {
                    repo.getRoadmap(docId)   // [ok] Corrected method call
                } catch (e: Exception) {
                    null
                } ?: throw Exception("Roadmap not found")

                roadmap = data

                @Suppress("UNCHECKED_CAST")
                val rawRoadmap = data["roadmap"]
                val flatTasks = mutableListOf<RoadmapTask>()

                if (rawRoadmap is List<*>) {
                    // New schema: list of day objects with tasks arrays
                    rawRoadmap.mapNotNull { it as? Map<*, *> }.forEach { day ->
                        val date = day["date"] as? String ?: ""
                        val dayTasks = (day["tasks"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                        dayTasks.forEach { t ->
                            flatTasks += RoadmapTask(
                                icon = t["icon"] as? String ?: "task",
                                name = (t["title"] ?: t["name"] ?: "Task") as String,
                                start = date,
                                end = date,
                                details = (t["description"] ?: t["details"] ?: "") as String,
                                durationMinutes = (t["duration_minutes"] as? Number)?.toInt() ?: 60,
                                priority = t["priority"] as? String ?: "medium",
                                materials = (t["materials"] as? List<*>)?.mapNotNull { m -> m as? String } ?: emptyList(),
                                weatherSensitive = t["weather_sensitive"] as? Boolean ?: false,
                                timeWindow = t["time_window"] as? String ?: "",
                                aiNotes = t["ai_notes"] as? String ?: ""
                            )
                        }
                    }
                } else {
                    val rawTasks =
                        (data["tasks"] as? List<*>)?.mapNotNull { it as? Map<String, Any> } ?: emptyList()
                    rawTasks.forEach { t ->
                        flatTasks += RoadmapTask(
                            icon = t["icon"] as? String ?: "task",
                            name = t["name"] as? String ?: "",
                            start = t["start"] as? String ?: "",
                            end = t["end"] as? String ?: "",
                            details = t["description"] as? String ?: t["details"] as? String ?: "",
                            durationMinutes = (t["duration_minutes"] as? Number)?.toInt() ?: 60,
                            priority = t["priority"] as? String ?: "medium",
                            materials = emptyList(),
                            weatherSensitive = t["weather_sensitive"] as? Boolean ?: false,
                            timeWindow = t["time_window"] as? String ?: "",
                            aiNotes = t["ai_notes"] as? String ?: ""
                        )
                    }
                }

                tasks = flatTasks

            } catch (e: Exception) {
                errorMsg = e.message ?: "Failed to load roadmap."
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(docId) { loadRoadmap() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Roadmap Details", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_back),
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { loadRoadmap() }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_refresh),
                                contentDescription = "Retry"
                            )
                        }
                        SessionUserHeader(modifier = Modifier.padding(end = 8.dp))
                    }
                },
                colors = TopAppBarDefaults.mediumTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                )
            )
        }
    ) { padding ->

        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(backgroundBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                if (isLoading) {
                    RoundedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            ShimmerPlaceholder(modifier = Modifier.fillMaxWidth().height(18.dp))
                            Spacer(Modifier.height(8.dp))
                            ShimmerPlaceholder(modifier = Modifier.fillMaxWidth().height(120.dp))
                        }
                    }
                } else if (errorMsg != null) {
                    RoundedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Failed to load roadmap", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(errorMsg ?: "Unknown error", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { loadRoadmap() }) {
                                Text("Retry")
                            }
                        }
                    }
                } else {
                    RoundedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                text = roadmap?.get("crop") as? String ?: "Roadmap",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            Text(
                                text = roadmap?.get("start_date") as? String ?: "",
                                color = Color.Gray
                            )
                        }
                    }

                    if (tasks.isEmpty()) {
                        RoundedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("No roadmap steps available", fontWeight = FontWeight.Bold)
                                Text("This roadmap was saved but contains no steps.", color = Color.Gray)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(tasks) { t ->
                                RoundedCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                            painter = painterResource(
                                                id = resolveIconResourceFromString(t.icon ?: "task")
                                            ),
                                            contentDescription = null
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(t.name, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.height(4.dp))
                                            Text(t.details, color = Color.Gray)
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                "Start: ${t.start}  -  End: ${t.end}",
                                                fontSize = 12.sp,
                                                color = Color.Gray
                                            )
                                            Text(
                                                "Duration: ${t.durationMinutes} min - Priority: ${t.priority}",
                                                fontSize = 12.sp,
                                                color = Color.Gray
                                            )
                                            if (t.timeWindow.isNotBlank()) {
                                                Text("Time: ${t.timeWindow}", fontSize = 12.sp, color = Color.Gray)
                                            }
                                            if (t.aiNotes.isNotBlank()) {
                                                Text(t.aiNotes, fontSize = 12.sp, color = Color.Gray)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun resolveIconResourceFromString(name: String): Int {
    return when (name.lowercase(Locale.getDefault())) {
        "field_prep", "field" -> R.drawable.ic_field_prep
        "sowing", "sow", "sowing_seed" -> R.drawable.ic_sowing
        "irrigation" -> R.drawable.ic_irrigation
        "harvest" -> R.drawable.ic_harvest
        else -> R.drawable.ic_task
    }
}
