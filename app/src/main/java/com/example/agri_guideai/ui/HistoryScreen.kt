package com.example.agri_guideai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.data.FirestoreRepositoryExtensions
import com.example.agri_guideai.data.RoadmapModel
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(
    firestoreRepo: FirestoreRepositoryExtensions // pass your repository
) {
    val scope = rememberCoroutineScope()

    var roadmaps by remember { mutableStateOf<List<RoadmapModel>>(emptyList()) }
    var soilTests by remember { mutableStateOf<List<Map<String, Any>>>(emptyList()) }
    var diseaseScans by remember { mutableStateOf<List<Map<String, Any>>>(emptyList()) }

    LaunchedEffect(Unit) {
        scope.launch {
            roadmaps = firestoreRepo.getRoadmapHistoryForUser("debug_user")
            soilTests = firestoreRepo.getSoilTestHistory()
            diseaseScans = firestoreRepo.getDiseaseScanHistory()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("History", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(12.dp))

        Text("Saved Roadmaps", style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
            items(roadmaps) { r ->
                Card(modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(text = r.title)
                            Text(text = "Created: ${r.createdAt}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                // delete from firestore
                                firestoreRepo.deleteRoadmap(r.docId)
                                roadmaps = firestoreRepo.getRoadmapHistoryForUser("debug_user")
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text("Soil Tests", style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)) {
            items(soilTests) { s ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("pH: ${s["soil_data"]?.let { (it as Map<String, Any>)["pH"] } ?: "-" }")
                        Text("Recommended: ${s["ai_output"]?.let { (it as Map<String, Any>)["recommended_crop"] } ?: "-" }")
                        val ts = s["createdAt"] ?: s["timestamp"]
                        Text("At: ${ts as? String ?: ts?.toString().orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text("Disease Scans", style = MaterialTheme.typography.titleMedium)
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp)) {
            items(diseaseScans) { d ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Diagnosis: ${d["diagnosis"] as? String ?: "-"}")
                        Text("Confidence: ${d["confidence"] as? String ?: "-"}")
                        val ts = d["createdAt"] ?: d["timestamp"]
                        Text("At: ${ts as? String ?: ts?.toString().orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
