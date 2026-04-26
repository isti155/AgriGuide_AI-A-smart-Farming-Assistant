package com.example.agri_guideai

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.agri_guideai.ui.theme.AgriGuideAITheme
import com.example.agri_guideai.auth.SessionManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SplashActivity : ComponentActivity() {

    private val sessionManager by lazy { SessionManager(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AgriGuideAITheme {
                AnimatedSplashScreen(
                    onAnimationFinished = {
                        navigateNext()
                    }
                )
            }
        }
    }

    private fun navigateNext() {
        lifecycleScope.launch {
            val session = runCatching { sessionManager.sessionFlow.first() }.getOrNull()
            val target = if (session?.isLoggedIn == true) MainActivity::class.java else AuthActivity::class.java
            val intent = Intent(this@SplashActivity, target)
            startActivity(intent)
            finish()
        }
    }
}

@Composable
fun AnimatedSplashScreen(onAnimationFinished: () -> Unit) {
    var startAnimation by remember { mutableStateOf(false) }

    // This will animate the alpha (transparency) of the text
    val alphaAnim = animateFloatAsState(
        targetValue = if (startAnimation) 1f else 0f,
        animationSpec = tween(
            durationMillis = 1500, // Text fade-in duration
            delayMillis = 500 // Wait 0.5s before starting the fade-in
        ),
        label = "textAlphaAnimation"
    )

    // This effect runs only once when the composable enters the screen
    LaunchedEffect(key1 = true) {
        startAnimation = true // Start the animations
        delay(4000) // The total duration of your splash screen (e.g., 4 seconds)
        onAnimationFinished() // Signal that the animation is done
    }

    // --- THIS IS THE CORRECTED LAYOUT ---
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        // Layer 1: The Lottie Animation (The Background)
        val compositionResult = rememberLottieComposition(
            LottieCompositionSpec.RawRes(R.raw.leaf_animation)
        )
        val composition = compositionResult.value

        if (composition != null) {
            LottieAnimation(
                composition = composition,
                iterations = Int.MAX_VALUE,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            safePainter(WeatherAssets.leafIcon, WeatherAssets.fallbackUnknown)?.let {
                Icon(
                    painter = it,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    tint = Color(0xFF2E7D32)
                )
            }
        }

        // Layer 2: A second Box on top, to center the text perfectly
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // Your App Name
            Text(
                text = "AgriGuide AI",
                modifier = Modifier.alpha(alphaAnim.value), // Apply the animated alpha
                color = Color.Black, // Use a color that stands out against the animation
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
    // ----------------------------------------
}
