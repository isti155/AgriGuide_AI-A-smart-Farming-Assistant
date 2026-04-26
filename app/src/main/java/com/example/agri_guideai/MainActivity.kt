package com.example.agri_guideai

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.example.agri_guideai.auth.SessionManager
import com.example.agri_guideai.auth.SessionState
import com.example.agri_guideai.data.FirestoreRepository
import com.example.agri_guideai.data.FirestoreRepositoryExtensions
import com.example.agri_guideai.data.local.AppDatabase
import com.example.agri_guideai.ui.HistoryScreen
import com.example.agri_guideai.ui.theme.AgriGuideAITheme
import com.example.agri_guideai.utils.NetworkUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// -------------------------------
// Bottom Navigation Item Model
// -------------------------------
data class BottomNavItem(
    val label: Int,
    val icon: Int,
    val route: String
)

class MainActivity : ComponentActivity() {

    private var lastNavTimestamp = 0L
    private val sessionManager by lazy { SessionManager(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize DB
        AppDatabase.getInstance(applicationContext)

        createNotificationChannel()

        try {
            SyncManager.schedulePeriodicSync(applicationContext)

            if (NetworkUtil.isInternetAvailable(applicationContext)) {
                SyncManager.enqueueImmediateSync(applicationContext)
            }
        } catch (_: Exception) {}

        lifecycleScope.launch {
            val session = try {
                sessionManager.sessionFlow.first()
            } catch (_: Exception) {
                SessionState()
            }

            if (!session.isLoggedIn) {
                startActivity(
                    Intent(this@MainActivity, AuthActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    }
                )
                finish()
                return@launch
            }

            setContent {
                AgriGuideAITheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        RequestNotificationPermission()
                        val sessionState by sessionManager.sessionFlow.collectAsState(initial = session)

                        LaunchedEffect(sessionState.isLoggedIn) {
                            if (!sessionState.isLoggedIn) {
                                startActivity(
                                    Intent(this@MainActivity, AuthActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    }
                                )
                                finish()
                            }
                        }

                        MainScreenView()
                    }
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "agriguide_task_channel",
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            )
            channel.description = "Notifications for tasks"

            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    fun safeNavigate(action: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastNavTimestamp < 500) return
        lastNavTimestamp = now
        try { action() } catch (_: Exception) {}
    }
}

@Composable
fun RequestNotificationPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {}

        LaunchedEffect(Unit) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
fun MainScreenView() {
    val navController = rememberNavController()
    Scaffold(
        bottomBar = { AppBottomNavigation(navController) }
    ) { padding ->
        AppNavHost(
            navController = navController,
            modifier = Modifier.padding(padding)
        )
    }
}

@Composable
fun UnsupportedScreen() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Text("This feature requires Android 8.0 (API 26)", modifier = Modifier.padding(16.dp))
    }
}

// ---------------------------------
// MAIN NAVIGATION HOST (UPDATED)
// ---------------------------------
@Composable
fun AppNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Dashboard.route,
        modifier = modifier
    ) {

        composable(Screen.Dashboard.route) { DashboardScreen(navController) }

        composable(Screen.CropScan.route) { CropScanScreen(navController) }

        composable(Screen.SoilTest.route) { SoilTestScreen(navController) }

        // CultivationPlannerScreen requires API 26
        composable(Screen.CultivationPlanner.route) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                CultivationPlannerScreen(navController)
            else UnsupportedScreen()
        }

        // WeatherScreen requires API 26
        composable(Screen.Weather.route) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WeatherScreen(navController)
            else UnsupportedScreen()
        }

        // IrrigationPlannerScreen requires API 26
        composable(Screen.IrrigationPlanner.route) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                IrrigationPlannerScreen(navController)
            else UnsupportedScreen()
        }

        // -------------------------
        // HISTORY (Still accessible)
        // -------------------------
        composable(Screen.History.route) {
            HistoryScreen(firestoreRepo = FirestoreRepositoryExtensions())
        }

        // -------------------------
        // NEW SETTINGS SCREEN
        // -------------------------
        composable(Screen.Settings.route) {
            SettingsScreen(navController)
        }

        composable(Screen.LocalDataViewer.route) {
            LocalDataViewerScreen(navController)
        }

        composable(Screen.FirestoreDataViewer.route) {
            FirestoreDataViewerScreen(navController)
        }

        // -------------------------
        // Saved Roadmap Detail
        // -------------------------
        composable(
            route = Screen.SavedRoadmapDetail.route,
            arguments = listOf(
                navArgument(Screen.SavedRoadmapDetail.ARG_DOC_ID) {
                    type = NavType.StringType
                }
            )
        ) {
            val docId = it.arguments?.getString(Screen.SavedRoadmapDetail.ARG_DOC_ID) ?: ""
            SavedRoadmapDetailScreen(navController, docId)
        }

        composable(
            route = Screen.LocalRoadmapDetail.route,
            arguments = listOf(
                navArgument(Screen.LocalRoadmapDetail.ARG_LOCAL_ID) {
                    type = NavType.LongType
                }
            )
        ) {
            val localId = it.arguments?.getLong(Screen.LocalRoadmapDetail.ARG_LOCAL_ID) ?: 0L
            LocalRoadmapDetailScreen(navController, localId)
        }
    }
}

// ---------------------------------
// BOTTOM NAVIGATION (UPDATED)
// ---------------------------------
@Composable
fun AppBottomNavigation(navController: NavHostController) {

    val items = listOf(
        BottomNavItem(R.string.nav_dashboard, R.drawable.ic_dashboard, Screen.Dashboard.route),
        BottomNavItem(R.string.nav_scan, R.drawable.ic_scan, Screen.CropScan.route),
        BottomNavItem(R.string.nav_planner, R.drawable.ic_roadmap, Screen.CultivationPlanner.route),
        BottomNavItem(R.string.nav_weather, R.drawable.ic_weather, Screen.Weather.route),
        BottomNavItem(R.string.nav_settings, R.drawable.ic_settings, Screen.Settings.route)
    )

    NavigationBar {

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route

        items.forEach { item ->

            NavigationBarItem(
                selected = currentRoute == item.route,
                onClick = {
                    if (item.route == Screen.Dashboard.route) {
                        navController.navigate(Screen.Dashboard.route) {
                            popUpTo(Screen.Dashboard.route) { inclusive = false }
                            launchSingleTop = true
                            restoreState = true
                        }
                    } else {
                        navController.navigate(item.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                label = { Text(stringResource(id = item.label)) }
            )
        }
    }
}
