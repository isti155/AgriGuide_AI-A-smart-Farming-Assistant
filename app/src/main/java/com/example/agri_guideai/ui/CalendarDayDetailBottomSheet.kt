package com.example.agri_guideai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.network.RoadmapTask
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun CalendarDayDetailBottomSheet(
    date: LocalDate,
    tasks: List<RoadmapTask>,
    onClose: () -> Unit,
    onScheduleReminder: (RoadmapTask) -> Unit,
    onMarkDone: (RoadmapTask) -> Unit
) {
    val scope = rememberCoroutineScope()
    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    Surface(
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 480.dp)
    ) {
        Column(modifier = Modifier
            .padding(16.dp)
            .fillMaxSize()) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = date.format(formatter), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Info, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (tasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No tasks for this day", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Surface
            }

            Column(modifier = Modifier.weight(1f)) {
                tasks.forEach { t ->
                    val start = runCatching { LocalDate.parse(t.start, formatter) }.getOrNull()
                    val end = runCatching { LocalDate.parse(t.end, formatter) }.getOrNull()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = t.name, style = MaterialTheme.typography.bodyLarge)
                            Spacer(modifier = Modifier.height(4.dp))
                            if (start != null) {
                                val dateLabel = if (end != null && end != start) {
                                    "${start.format(formatter)} to ${end.format(formatter)}"
                                } else start.format(formatter)
                                Text(text = dateLabel, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(text = t.details ?: "", style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Priority: ${t.priority}  -  Duration: ${t.durationMinutes} min",
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (t.timeWindow.isNotBlank()) {
                                Text(text = "Time: ${t.timeWindow}", style = MaterialTheme.typography.labelSmall)
                            }
                            if (t.materials.isNotEmpty()) {
                                Text(
                                    text = "Materials: ${t.materials.joinToString()}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (t.aiNotes.isNotBlank()) {
                                Text(text = t.aiNotes, style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Row {
                                IconButton(onClick = {
                                    scope.launch { onScheduleReminder(t) }
                                }) {
                                    Icon(Icons.Default.AlarmAdd, contentDescription = "Schedule")
                                }

                                IconButton(onClick = {
                                    scope.launch { onMarkDone(t) }
                                }) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = "Mark done")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    scope.launch { onClose() }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Close")
            }
        }
    }
}
