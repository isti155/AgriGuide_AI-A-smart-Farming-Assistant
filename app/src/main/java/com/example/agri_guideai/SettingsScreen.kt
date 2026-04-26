package com.example.agri_guideai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController) {
    val context = LocalContext.current
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModelFactory(context.applicationContext))
    val uiState by viewModel.uiState.collectAsState()

    var showClearDataDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var resetMessage by remember { mutableStateOf<String?>(null) }
    var isSendingReset by remember { mutableStateOf(false) }

    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Confirm Clear Data") },
            text = { Text("Are you sure you want to delete all local roadmaps, soil tests, and disease scans? This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearLocalData()
                        showClearDataDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                Button(onClick = { showClearDataDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = {
                showResetDialog = false
                resetMessage = null
                newPassword = ""
                confirmPassword = ""
            },
            title = { Text("Change Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("New password") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("Confirm new password") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text(
                        "Update your password directly in the app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    resetMessage?.let {
                        Text(
                            it,
                            color = if (it.contains("sent", ignoreCase = true)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newPassword.length < 6) {
                            resetMessage = "Password must be at least 6 characters."
                            return@TextButton
                        }
                        if (newPassword != confirmPassword) {
                            resetMessage = "Passwords do not match."
                            return@TextButton
                        }
                        isSendingReset = true
                        resetMessage = null
                        viewModel.updatePassword(newPassword.trim()) { success, error ->
                            isSendingReset = false
                            resetMessage = if (success) {
                                "Password updated successfully."
                            } else {
                                error ?: "Unable to update password right now."
                            }
                            if (success) {
                                newPassword = ""
                                confirmPassword = ""
                            }
                        }
                    },
                    enabled = newPassword.isNotBlank() && confirmPassword.isNotBlank() && !isSendingReset
                ) {
                    Text(if (isSendingReset) "Updating..." else "Update password")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    resetMessage = null
                    isSendingReset = false
                    newPassword = ""
                    confirmPassword = ""
                }) {
                    Text("Close")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            item {
                SettingsSection("Account")
            }
            item {
                UserInfoRow(uiState.userName, uiState.userEmail)
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.Lock,
                    title = "Reset Password",
                    onClick = {
                        resetMessage = null
                        showResetDialog = true
                    }
                )
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.ExitToApp,
                    title = "Sign Out",
                    onClick = {
                        viewModel.onSignOut {
                            // This navigation logic assumes you have a "login" route
                            // and want to clear the back stack.
                            navController.navigate(Screen.Login.route) { // Use your actual login route
                                popUpTo(navController.graph.startDestinationId) {
                                    inclusive = true
                                }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
             item {
                SettingsClickableRow(
                    icon = Icons.Default.Delete,
                    title = "Delete Account",
                    onClick = {
                        // TODO: Show confirmation dialog before calling viewModel.onDeleteAccount
                    }
                )
            }

            item {
                SettingsSection("Preferences")
            }
            item {
                SettingsSwitchRow(
                    icon = Icons.Default.DarkMode,
                    title = "Dark Mode",
                    checked = uiState.isDarkMode,
                    onCheckedChange = viewModel::setDarkMode
                )
            }
            item {
                SettingsSwitchRow(
                    icon = Icons.Default.Notifications,
                    title = "Enable Notifications",
                    checked = uiState.isNotificationsEnabled,
                    onCheckedChange = viewModel::setNotificationsEnabled
                )
            }
            item {
                SettingsSwitchRow(
                    icon = Icons.Default.WbSunny,
                    title = "Auto-update Weather",
                    checked = uiState.isAutoWeatherUpdateEnabled,
                    onCheckedChange = viewModel::setAutoWeatherUpdateEnabled
                )
            }
            item {
                SettingsSwitchRow(
                    icon = Icons.Default.WaterDrop,
                    title = "Auto-irrigation Alerts",
                    checked = uiState.isAutoIrrigationAlertsEnabled,
                    onCheckedChange = viewModel::setAutoIrrigationAlertsEnabled
                )
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.DataUsage,
                    title = "Data Usage",
                    onClick = { /* TODO: Show data usage dialog */ }
                )
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.Language,
                    title = "Language",
                    onClick = { /* TODO: Show language selection dialog */ }
                )
            }

            item {
                SettingsSection("Data & Storage")
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.Storage,
                    title = "Local Data Viewer",
                    onClick = { navController.navigate(Screen.LocalDataViewer.route) }
                )
            }
            item {
                SettingsClickableRow(
                    icon = Icons.Default.Cloud,
                    title = "Firestore Data Viewer",
                    onClick = { navController.navigate(Screen.FirestoreDataViewer.route) }
                )
            }
             item {
                SettingsClickableRow(
                    icon = Icons.Default.DeleteForever,
                    title = "Clear Local Data",
                    onClick = { showClearDataDialog = true }
                )
            }

            item {
                SettingsSection("About")
            }
            item {
                SettingsInfoRow(icon = Icons.Default.Info, title = "App Version", subtitle = uiState.appVersion)
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp)
    )
}

@Composable
private fun UserInfoRow(name: String?, email: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.AccountCircle,
            contentDescription = "Account",
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(16.dp))
        Column {
            Text(text = name ?: "Not logged in", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(text = email ?: "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingsRow(icon = icon, title = title) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsClickableRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    SettingsRow(icon = icon, title = title, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun SettingsInfoRow(icon: ImageVector, title: String, subtitle: String) {
    SettingsRow(icon = icon, title = title) {
        Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = title, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (content != null) {
            Box(modifier = Modifier.padding(start = 8.dp)) {
                content()
            }
        }
    }
    Divider(modifier = Modifier.padding(horizontal = 16.dp))
}
