package com.example.agri_guideai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.agri_guideai.data.FirestoreRepository
import com.example.agri_guideai.data.LocalRepository
import com.example.agri_guideai.ui.components.SessionUserHeader
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterialApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SavedRoadmapsScreen(navController: NavController) {

    val context = LocalContext.current   // [ok] ALWAYS read composable context first
    val firestoreRepo = remember { FirestoreRepository() }
    val localRepo = remember(context) { LocalRepository(context) }   // [ok] FIXED
    val scope = rememberCoroutineScope()

    var serverItems by remember { mutableStateOf<List<Pair<String, Map<String, Any>>>>(emptyList()) }
    var localItems by remember { mutableStateOf<List<com.example.agri_guideai.data.local.entities.RoadmapEntity>>(emptyList()) }
    var unsyncedCount by remember { mutableStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun loadAll() {
        val ctx = context
        scope.launch {
            isLoading = true
            errorMsg = null

            try {
                val online = isNetworkAvailable(ctx)
                serverItems = if (online) {
                    try { firestoreRepo.getUserRoadmaps() }
                    catch (_: Exception) { emptyList() }
                } else emptyList()
            } catch (e: Exception) {
                serverItems = emptyList()
                errorMsg = e.message
            }

            localItems = localRepo.getLocalRoadmaps()
            unsyncedCount = localItems.count { !it.synced }

            isLoading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        loadAll()
        SyncManager.schedulePeriodicSync(context, repeatIntervalHours = 6)
    }

    val pullRefreshState = rememberPullRefreshState(
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            loadAll()
        }
    )

    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFFF8FFF8), Color(0xFFF4FFF4))
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Saved Roadmaps") },
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (!isNetworkAvailable(context)) {
                                Toast.makeText(context, "No network - cannot sync now.", Toast.LENGTH_SHORT).show()
                                return@IconButton
                            }
                            SyncManager.enqueueImmediateSync(context)
                            Toast.makeText(context, "Sync started (background)", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Sync All")
                        }
                        SessionUserHeader(modifier = Modifier.padding(end = 8.dp))
                    }
                }
            )
        }
    ) { padding ->

        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(backgroundBrush)
                .pullRefresh(pullRefreshState)
        ) {

            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                // LOCAL ROADMAPS
                if (localItems.isNotEmpty()) {

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Local (cached) Roadmaps", style = MaterialTheme.typography.titleMedium)
                        if (unsyncedCount > 0) Text("$unsyncedCount unsynced", color = Color.Red)
                        else Text("All synced", color = Color.Green)
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(localItems) { ent ->

                            val ctx = context

                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {

                                    Text("Crop: ${ent.crop}", style = MaterialTheme.typography.titleMedium)
                                    Text("Start: ${ent.startDate}", color = Color.Gray)
                                    Spacer(Modifier.height(6.dp))

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                                        Button(
                                            onClick = {
                                                navController.navigate(Screen.LocalRoadmapDetail.createRoute(ent.id))
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Open") }

                                        if (!ent.synced) {

                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        if (!isNetworkAvailable(ctx)) {
                                                            Toast.makeText(ctx, "Offline - connect to sync", Toast.LENGTH_SHORT).show()
                                                            return@launch
                                                        }

                                                        try {
                                                            val docId = firestoreRepo.saveRoadmapFromLocal(
                                                                ent.rawPayloadJson.toString(),
                                                                ent.outputJson.toString()
                                                            )

                                                            if (!docId.isNullOrBlank()) {
                                                                localRepo.markRoadmapSynced(ent.id, docId)
                                                                loadAll()
                                                                Toast.makeText(ctx, "Synced successfully", Toast.LENGTH_SHORT).show()
                                                            } else {
                                                                Toast.makeText(ctx, "Sync failed", Toast.LENGTH_SHORT).show()
                                                            }

                                                        } catch (e: Exception) {
                                                            Toast.makeText(ctx, "Sync failed: ${e.message}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Sync") }

                                        } else {
                                            OutlinedButton(onClick = {}, modifier = Modifier.weight(1f)) {
                                                Text("Synced")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                } else {
                    Text("No local roadmaps", color = Color.Gray)
                }

                Spacer(Modifier.height(12.dp))

                // SERVER ROADMAPS
                Text("Server Roadmaps", style = MaterialTheme.typography.titleMedium)

                if (isLoading) {
                    CircularProgressIndicator()
                } else if (serverItems.isEmpty()) {
                    Text("No server roadmaps found", color = Color.Gray)
                } else {

                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {

                        items(serverItems) { (docId, doc) ->

                            val input = doc["input"] as? Map<*, *>
                            val output = doc["output"] as? Map<*, *>
                            val cropName =
                                (output?.get("crop") as? String)
                                    ?: (input?.get("crop") as? String)
                                    ?: "Unknown"

                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {

                                    Text("Crop: $cropName", style = MaterialTheme.typography.titleMedium)

                                    val created =
                                        (doc["createdAt"] as? com.google.firebase.Timestamp)
                                            ?.toDate()?.toString() ?: ""

                                    if (created.isNotEmpty()) Text("Created: $created", color = Color.Gray)

                                    Spacer(Modifier.height(6.dp))

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                                            Button(
                                                onClick = {
                                                    if (docId.isNotBlank()) {
                                                        navController.navigate(Screen.SavedRoadmapDetail.createRoute(docId))
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Open") }

                                        OutlinedButton(
                                            onClick = {
                                                if (docId.isNotBlank()) {
                                                    scope.launch {
                                                        firestoreRepo.deleteRoadmap(docId)
                                                        loadAll()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Delete") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PullRefreshIndicator(
                refreshing = refreshing,
                state = pullRefreshState,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

/* -----------------------------
   Helper functions (Non-Composable)
------------------------------ */

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val nw = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(nw) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private suspend fun FirestoreRepository.saveRoadmapFromLocal(
    input: String,
    output: String
): String? {
    val mapInput = mapOf("payload" to input)
    val mapOutput = mapOf("output" to output)
    return saveRoadmap(mapInput, mapOutput)
}
