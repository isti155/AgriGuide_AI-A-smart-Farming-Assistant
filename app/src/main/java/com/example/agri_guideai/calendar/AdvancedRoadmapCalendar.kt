package com.example.agri_guideai.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.with
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.agri_guideai.network.RoadmapTask
import com.example.agri_guideai.network.RoadmapDay
import com.example.agri_guideai.ui.CalendarDayDetailBottomSheet
import com.example.agri_guideai.notifications.NotificationScheduler
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.agri_guideai.ui.theme.AppGreen
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.layout.IntrinsicSize

// Use same public function name for compatibility
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AdvancedRoadmapCalendar(
    roadmapDays: List<RoadmapDay>,
    generationDate: LocalDate,
    modifier: Modifier = Modifier
) {
    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val context = LocalContext.current

    LaunchedEffect(roadmapDays, generationDate) {
        val firstTaskDate = roadmapDays.mapNotNull {
            runCatching { LocalDate.parse(it.date, formatter) }.getOrNull()
        }.minOrNull()
        val start = firstTaskDate ?: generationDate.plusDays(1)
        selectedDate = start
        currentMonth = YearMonth.from(start)
        infoMessage = null
    }

    // Task lookup map: date -> tasks
    val tasksByDate = remember(roadmapDays) {
        roadmapDays.flatMap { day ->
            val date = runCatching { LocalDate.parse(day.date, formatter) }.getOrNull()
            if (date != null) {
                day.tasks.map { t -> date to t.copy(start = day.date, end = day.date) }
            } else emptyList()
        }.groupBy({ it.first }, { it.second })
    }

    var showDaySheet by remember { mutableStateOf(false) }
    var sheetDate by remember { mutableStateOf(LocalDate.now()) }
    val coroutineScope = rememberCoroutineScope()

    // mapping task type -> color
    val colorMap = mapOf(
        "Irrigation" to Color(0xFF4FC3F7),
        "Fertilizer" to Color(0xFF66BB6A),
        "Planting" to Color(0xFF8D6E63),
        "Land Preparation" to Color(0xFFFFB74D),
        "Pest" to Color(0xFFE57373),
        "Harvest" to Color(0xFFFFF176),
        "Soil Amendment" to Color(0xFF90A4AE),
        "Scheduled Fertilizer" to Color(0xFF43A047),
        "Deadline" to Color(0xFFFF8A65)
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        /* MONTH HEADER */
        MonthHeader(
            month = currentMonth,
            onPrevious = { currentMonth = currentMonth.minusMonths(1) },
            onNext = { currentMonth = currentMonth.plusMonths(1) }
        )

        AnimatedContent(
            targetState = currentMonth,
            transitionSpec = {
                if (targetState > initialState) {
                    slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(300)) with
                            slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(300))
                } else {
                    slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(300)) with
                            slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300))
                }
            }
        ) { month ->
            MonthGrid(
                yearMonth = month,
                selectedDate = selectedDate,
                onDateSelected = {
                selectedDate = it
                    val effectiveIdx = (ChronoUnit.DAYS.between(generationDate, it) - 1).toInt()
                    infoMessage = when {
                        effectiveIdx < 0 -> "Tasks begin the day after roadmap generation."
                        tasksByDate[it].isNullOrEmpty() -> "No tasks available for this date."
                        else -> null
                    }
                    sheetDate = it
                    showDaySheet = infoMessage == null
                },
                tasksByDate = tasksByDate,
                colorMap = colorMap
            )
        }

        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

        val todaysTasks = tasksByDate[selectedDate].orEmpty()
        if (infoMessage != null) {
            Text(infoMessage!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        } else {
            TaskListForDate(selectedDate = selectedDate, tasks = todaysTasks, colorMap = colorMap)
        }

        // Bottom sheet composable
        if (showDaySheet) {
            val tasksForSheet = tasksByDate[sheetDate].orEmpty()
            CalendarDayDetailBottomSheet(
                date = sheetDate,
                tasks = tasksForSheet,
                onClose = { showDaySheet = false },
                onScheduleReminder = { task ->
                    // schedule a reminder using NotificationScheduler
                    coroutineScope.launch {
                        NotificationScheduler.scheduleReminderForTask(context, task)
                        // show a small feedback (you can replace with Snackbar)
                        // You don't have direct Toast in composable; the NotificationScheduler triggers local notif.
                        showDaySheet = false
                    }
                },
                onMarkDone = { task ->
                    // Mark done -> we could call Firestore update here in future
                    // For now show the bottom sheet closed
                    showDaySheet = false
                }
            )
        }
    }
}

/* ----------------------------- supporting composables ----------------------------- */

@Composable
fun MonthHeader(
    month: YearMonth,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {

        IconButton(onClick = onPrevious) {
            Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = "Previous Month")
        }

        Text(
            text = month.month.name.lowercase().replaceFirstChar { it.uppercase() } +
                    " " + month.year,
            style = MaterialTheme.typography.titleMedium
        )

        IconButton(onClick = onNext) {
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Next Month")
        }
    }
}

@Composable
fun MonthGrid(
    yearMonth: YearMonth,
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    tasksByDate: Map<LocalDate, List<RoadmapTask>>,
    colorMap: Map<String, Color>
) {
    val firstDay = yearMonth.atDay(1)
    val lastDay = yearMonth.atEndOfMonth()

    val startOffset = firstDay.dayOfWeek.value % 7
    val totalDays = lastDay.dayOfMonth

    val days = (1..startOffset).map { null as LocalDate? } +
            (1..totalDays).map { day -> yearMonth.atDay(day) }

    Column {
        WeekLabels()
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            modifier = Modifier.height(330.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            items(days) { date ->
                DateCell(
                    date = date,
                    isSelected = date == selectedDate,
                    hasTasks = tasksByDate[date]?.isNotEmpty() == true,
                    taskCount = tasksByDate[date]?.size ?: 0,
                    onClick = {
                        if (date != null) onDateSelected(date)
                    },
                    colorMap = colorMap,
                    tasksForDate = tasksByDate[date].orEmpty()
                )
            }
        }
    }
}

@Composable
fun WeekLabels() {
    val labels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        labels.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun DateCell(
    date: LocalDate?,
    isSelected: Boolean,
    hasTasks: Boolean,
    taskCount: Int,
    onClick: () -> Unit,
    colorMap: Map<String, Color>,
    tasksForDate: List<RoadmapTask>
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(if (isSelected) AppGreen else MaterialTheme.colorScheme.surface)
            .clickable(enabled = date != null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (date == null) {
            // empty
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = date.dayOfMonth.toString(),
                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium
                )

                Spacer(modifier = Modifier.height(2.dp))

                if (hasTasks) {
                    // show up to 3 colored dots representing distinct task types
                    Row(horizontalArrangement = Arrangement.Center) {
                        val types = tasksForDate.map { it.name }.distinct().take(3)
                        types.forEach { type ->
                            val dotColor = colorMap[type] ?: MaterialTheme.colorScheme.primary
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .padding(2.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TaskListForDate(
    selectedDate: LocalDate,
    tasks: List<RoadmapTask>,
    colorMap: Map<String, Color>
) {
    val displayFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Tasks for ${selectedDate.format(displayFormatter)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "${tasks.size} task${if (tasks.size == 1) "" else "s"}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (tasks.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 1.dp,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            ) {
                Text(
                    "No tasks for this date",
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                tasks.forEach { task ->
                    TaskCardForDate(task = task, colorMap = colorMap)
                }
            }
        }
    }
}

@Composable
private fun TaskCardForDate(task: RoadmapTask, colorMap: Map<String, Color>) {
    val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    val displayFormatter = DateTimeFormatter.ofPattern("MMM d")
    val taskColor = colorMap.entries.firstOrNull { task.name.contains(it.key, ignoreCase = true) }?.value
        ?: MaterialTheme.colorScheme.primary
    val start = runCatching { LocalDate.parse(task.start, dateFormatter).format(displayFormatter) }.getOrNull()
    val end = runCatching { LocalDate.parse(task.end, dateFormatter).format(displayFormatter) }.getOrNull()

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                    .background(taskColor)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = task.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    start?.let { MetaChip(text = "Start $it", icon = Icons.Outlined.Schedule) }
                    if (end != null && end != start) {
                        MetaChip(text = "End $end", icon = Icons.Outlined.Schedule)
                    }
                    MetaChip(text = "${task.durationMinutes} min", icon = Icons.Outlined.Info)
                    MetaChip(text = "Priority ${task.priority}", icon = Icons.Outlined.Info)
                }
                if (task.timeWindow.isNotBlank()) {
                    MetaChip(text = "Time: ${task.timeWindow}", icon = Icons.Outlined.Schedule)
                }
                if (task.materials.isNotEmpty()) {
                    MetaChip(
                        text = "Materials: ${task.materials.joinToString()}",
                        icon = Icons.Outlined.Info
                    )
                }
                if (task.weatherSensitive) {
                    Text(
                        "Weather sensitive",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (task.details.isNotBlank()) {
                    Text(
                        text = task.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (task.aiNotes.isNotBlank()) {
                    Text(
                        "Notes: ${task.aiNotes}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaChip(text: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
