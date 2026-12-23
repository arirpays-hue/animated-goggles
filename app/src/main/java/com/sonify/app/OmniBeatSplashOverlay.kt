package com.sonify.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

@Composable
fun OmniBeatSplashOverlay(
    holdDurationMs: Long = 850L,
    fadeDurationMs: Int = 340,
    onFinished: () -> Unit = {}
) {
    var visible by remember { mutableStateOf(true) }
    if (!visible) return

    val containerAlpha = remember { Animatable(1f) }
    val logoScale = remember { Animatable(0.94f) }
    val sloganAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        logoScale.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(Unit) {
        delay(80L)
        sloganAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
        )
        delay(holdDurationMs)
        containerAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = fadeDurationMs, easing = FastOutSlowInEasing)
        )
        visible = false
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(999f)
            .alpha(containerAlpha.value)
            .background(Color(0xFF101211))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        Image(
            painter = painterResource(id = R.drawable.splash_logo_round),
            contentDescription = "OmniBeat",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.Center)
                .size(216.dp)
                .graphicsLayer {
                    scaleX = logoScale.value
                    scaleY = logoScale.value
                }
        )

        Image(
            painter = painterResource(id = R.drawable.splash_slogan),
            contentDescription = "Every Sound. One Place.",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp)
                .padding(bottom = 44.dp)
                .fillMaxWidth(0.78f)
                .alpha(sloganAlpha.value)
        )
    }
}
