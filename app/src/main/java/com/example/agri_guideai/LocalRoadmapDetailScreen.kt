package com.example.agri_guideai

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.data.local.entities.RoadmapEntity
import com.example.agri_guideai.network.RoadmapTask
import com.example.agri_guideai.ui.components.RoundedCard
import com.example.agri_guideai.ui.components.SessionUserHeader
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalRoadmapDetailScreen(
    navController: NavController,
    localId: Long
) {
    val scope = rememberCoroutineScope()

    // FIX: LocalContext must be called outside remember {}
    val ctx = LocalContext.current
    val repo = remember { LocalRepository(ctx) }

    var entity by remember { mutableStateOf<RoadmapEntity?>(null) }
    var tasks by remember { mutableStateOf<List<RoadmapTask>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val backgroundBrush = Brush.verticalGradient(
        listOf(Color(0xFFF8FFF8), Color(0xFFF4FFF4))
    )

    LaunchedEffect(localId) {
        scope.launch {
            try {
                val list = repo.getLocalRoadmaps()
                entity = list.firstOrNull { it.id == localId }

                entity?.let { ent ->
                    try {
                        val out = JSONObject(ent.outputJson)

                        val rawTasks = when {
                            out.has("roadmap") -> out.getJSONArray("roadmap")
                            out.has("tasks") -> out.getJSONArray("tasks")
                            else -> null
                        }

                        tasks = if (rawTasks != null) {
                            val arr = mutableListOf<RoadmapTask>()
                            // New schema: [{day_index, date, tasks:[...]}]
                            if (rawTasks.length() > 0 && rawTasks.optJSONObject(0)?.has("tasks") == true) {
                                for (i in 0 until rawTasks.length()) {
                                    val dayObj = rawTasks.optJSONObject(i) ?: continue
                                    val date = dayObj.optString("date", "")
                                    val dayTasks = dayObj.optJSONArray("tasks") ?: continue
                                    for (j in 0 until dayTasks.length()) {
                                        val t = dayTasks.optJSONObject(j) ?: continue
                                        arr.add(
                                            RoadmapTask(
                                                icon = t.optString("icon", "task"),
                                                name = t.optString("title", t.optString("name", "Task")),
                                                start = date,
                                                end = date,
                                                details = t.optString("description", t.optString("details", "")),
                                                durationMinutes = t.optInt("duration_minutes", 60),
                                                priority = t.optString("priority", "medium"),
                                                materials = (t.optJSONArray("materials") ?: org.json.JSONArray())
                                                    .let { ja -> (0 until ja.length()).mapNotNull { idx -> ja.optString(idx) } },
                                                weatherSensitive = t.optBoolean("weather_sensitive", false),
                                                timeWindow = t.optString("time_window", ""),
                                                aiNotes = t.optString("ai_notes", "")
                                            )
                                        )
                                    }
                                }
                            } else {
                                // Legacy flat tasks
                                for (i in 0 until rawTasks.length()) {
                                    val t = rawTasks.getJSONObject(i)
                                    arr.add(
                                        RoadmapTask(
                                            icon = t.optString("icon", "task"),
                                            name = t.optString("name", t.optString("task", "Task")),
                                            start = t.optString("start", ""),
                                            end = t.optString("end", ""),
                                            details = t.optString("description", t.optString("details", "")),
                                            durationMinutes = t.optInt("duration_minutes", 60),
                                            priority = t.optString("priority", "medium"),
                                            materials = emptyList(),
                                            weatherSensitive = t.optBoolean("weather_sensitive", false),
                                            timeWindow = t.optString("time_window", ""),
                                            aiNotes = t.optString("ai_notes", "")
                                        )
                                    )
                                }
                            }
                            arr
                        } else emptyList()

                    } catch (e: Exception) {
                        Log.w("LocalRoadmapDetail", "parse error", e)
                    }
                }

            } catch (e: Exception) {
                error = e.message
            }

            isLoading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Local Roadmap") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Text("Back")
                    }
                },
                actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) }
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
                    .padding(16.dp)
            ) {

                when {
                    isLoading -> {
                        CircularProgressIndicator()
                        return@Column
                    }

                    error != null -> {
                        Text("Error: $error", color = Color.Red)
                        return@Column
                    }
                }

                entity?.let { ent ->
                    RoundedCard {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Crop: ${ent.crop}", fontSize = 18.sp)
                            Text("Start: ${ent.startDate}", color = Color.Gray)
                            Text(
                                "Synced: ${ent.synced}",
                                color = if (ent.synced) Color.Green else Color.Red
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                } ?: Text("Roadmap not found.", color = Color.Gray)

                if (tasks.isNotEmpty()) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(tasks) { t ->
                            RoundedCard {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(t.name, fontSize = 16.sp)
                                    Text("From: ${t.start}", color = Color.Gray)
                                    Text("To: ${t.end}", color = Color.Gray)
                                    Text("Duration: ${t.durationMinutes} min - Priority: ${t.priority}", color = Color.Gray)
                                    if (t.timeWindow.isNotBlank()) Text("Window: ${t.timeWindow}", color = Color.Gray)
                                    if (t.details.isNotEmpty()) Text(t.details)
                                    if (t.aiNotes.isNotBlank()) Text(t.aiNotes, color = Color.Gray)
                                }
                            }
                        }
                    }
                } else {
                    Text("No tasks parsed from roadmap output.", color = Color.Gray)
                }
            }
        }
    }
}
