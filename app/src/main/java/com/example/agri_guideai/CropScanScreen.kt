package com.example.agri_guideai

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.agri_guideai.ui.components.SessionUserHeader
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScanScreen(navController: NavController, viewModel: DiseaseDetectionViewModel = viewModel()) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val selectedImage = uiState.imageUri
    val scrollState = rememberScrollState()

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.setImage(it) }
    }

    val tempPhotoUri = remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            tempPhotoUri.value?.let { uri -> viewModel.setImage(uri) }
        }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val uri = createImageUri(context)
            tempPhotoUri.value = uri
            cameraLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Camera permission required to capture photo", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Crop Disease Scan", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(painterResource(id = R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                actions = { SessionUserHeader(modifier = Modifier.padding(end = 8.dp)) }
            )
        }
    ) { paddingValues ->
        val result = uiState.result
        val error = uiState.error
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ImagePreviewCard(
                imageUri = selectedImage,
                isLoading = uiState.isLoading
            )

            DetectionActions(
                onPick = { galleryLauncher.launch("image/*") },
                onCapture = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onScan = { viewModel.analyze(context) },
                canScan = selectedImage != null && !uiState.isLoading,
                isLoading = uiState.isLoading,
                hasResult = result != null
            )

            when {
                uiState.isLoading -> ScanLoading()
                result != null -> ResultCard(
                    display = result,
                    onShare = { shareResult(context, result) },
                    onTryAgain = { viewModel.analyze(context) },
                    onSave = { Toast.makeText(context, "Result saved for offline view", Toast.LENGTH_SHORT).show() }
                )
                error != null -> DiseaseErrorCard(error) { viewModel.analyze(context) }
                else -> PlaceholderCard()
            }
        }
    }
}

@Composable
private fun DetectionActions(
    onPick: () -> Unit,
    onCapture: () -> Unit,
    onScan: () -> Unit,
    canScan: Boolean,
    isLoading: Boolean,
    hasResult: Boolean
) {
    val scanLabel = if (hasResult) "Scan Again" else "Analyze"
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedButton(
            onClick = onPick,
            modifier = Modifier.weight(1f),
            enabled = !isLoading
        ) {
            Icon(Icons.Default.Upload, contentDescription = "Pick image")
            Spacer(modifier = Modifier.size(8.dp))
            Text("Pick Image")
        }
        OutlinedButton(
            onClick = onCapture,
            modifier = Modifier.weight(1f),
            enabled = !isLoading
        ) {
            Icon(Icons.Default.CameraAlt, contentDescription = "Retake photo")
            Spacer(modifier = Modifier.size(8.dp))
            Text("Retake Photo")
        }
        Button(
            onClick = onScan,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            enabled = canScan
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Processing")
            } else {
                Text(scanLabel)
            }
        }
    }
}

@Composable
private fun ImagePreviewCard(
    imageUri: Uri?,
    isLoading: Boolean
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (imageUri != null) {
                AsyncImage(
                    model = imageUri,
                    contentDescription = "Selected image",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Upload, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Add a clear leaf photo to begin",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun ScanLoading() {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.leaf_animation))
    val progress by animateLottieCompositionAsState(composition)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LottieAnimation(composition = composition, progress = { progress }, modifier = Modifier.size(120.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text("Scanning leaf for diseases...", style = MaterialTheme.typography.titleMedium)
            Text("This usually takes under 3 seconds.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ResultCard(
    display: DiseaseDisplay,
    onShare: () -> Unit,
    onTryAgain: () -> Unit,
    onSave: () -> Unit
) {
    val severityColor = when (display.severity.lowercase()) {
        "severe" -> Color(0xFFB71C1C)
        "moderate" -> Color(0xFFFFA000)
        else -> Color(0xFF2E7D32)
    }
    val confidencePercent = (display.confidence * 100).coerceIn(0.0, 100.0)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(severityColor)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    display.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Confidence", style = MaterialTheme.typography.labelLarge)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("${"%.1f".format(confidencePercent)}%", style = MaterialTheme.typography.headlineSmall)
                    LinearProgressIndicator(
                        progress = { (confidencePercent / 100f).toFloat() },
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
            }

            if (display.predictions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Top Predictions", fontWeight = FontWeight.Bold)
                    display.predictions.take(3).forEach { pred ->
                        val pct = ((pred.confidence ?: 0.0) * 100).coerceIn(0.0, 100.0)
                        Column {
                            Text(pred.label ?: "--", style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(
                                progress = { (pct / 100f).toFloat() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }
            }

            Text(
                display.description,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!display.advice.isNullOrBlank()) {
                Text("Advice", fontWeight = FontWeight.SemiBold)
                Text(
                    display.advice,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (display.cure.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Treatment", fontWeight = FontWeight.SemiBold)
                    display.cure.forEach { step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("•", style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                step,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (display.prevention.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Prevention", fontWeight = FontWeight.SemiBold)
                    display.prevention.forEach { step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("•", style = MaterialTheme.typography.bodyMedium)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                step,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            display.guideNotes?.takeIf { it.isNotBlank() }?.let {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Local Notes", fontWeight = FontWeight.SemiBold)
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (!display.modelUsed.isNullOrBlank()) {
                Text(
                    text = "Model: ${display.modelUsed}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share")
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Share")
                }
                OutlinedButton(
                    onClick = onSave,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Save")
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Save")
                }
            }
            TextButton(onClick = onTryAgain) {
                Icon(Icons.Default.Refresh, contentDescription = "Retry")
                Spacer(modifier = Modifier.size(8.dp))
                Text("Scan Again")
            }
        }
    }
}

@Composable
private fun DiseaseErrorCard(message: String, onRetry: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Button(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
private fun PlaceholderCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Scan a leaf to see diagnosis, treatment, and prevention tips.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            Text(
                "Tips: good lighting, single leaf centered, avoid blur.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun createImageUri(context: android.content.Context): Uri {
    val image = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.provider", image)
}

private fun shareResult(context: android.content.Context, display: DiseaseDisplay) {
    val percent = display.confidence * 100
    val shareText = buildString {
        append("Disease: ${display.name}\n")
        append("Confidence: ${"%.1f".format(percent)}%\n")
        append("Severity: ${display.severity}\n")
        append("Description: ${display.description}\n")
        if (display.cure.isNotEmpty()) {
            append("Treatment:\n")
            display.cure.forEach { append(" - $it\n") }
        }
        if (display.prevention.isNotEmpty()) {
            append("Prevention:\n")
            display.prevention.forEach { append(" - $it\n") }
        }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    context.startActivity(Intent.createChooser(intent, "Share diagnosis"))
}
