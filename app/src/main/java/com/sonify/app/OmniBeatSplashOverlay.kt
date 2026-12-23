package com.sonify.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/**
 * Full-screen OmniBeat launch splash overlay:
 * - On regular days: displays the round 3D liquid-glass OmniBeat logo centered on screen
 * - On Jewish holidays (including Hanukkah 1..8 candles): automatically swaps in the matching
 *   3D liquid-glass pink-to-blue holiday emblem with animated flames!
 * - Always anchors the 3D liquid-glass slogan ("Every Sound. One Place.") cleanly at the bottom.
 */
@Composable
fun OmniBeatSplashOverlay(
    holdDurationMs: Long = 850L,
    fadeDurationMs: Int = 340,
    onFinished: () -> Unit = {}
) {
    var visible by remember { mutableStateOf(true) }
    if (!visible) return

    val context = LocalContext.current
    val holidayPrefs by JewishHolidayCalendarEngine.prefs.collectAsState()
    val activeHoliday = remember(context, holidayPrefs.enabled) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
    }
    val isHolidayLaunch = holidayPrefs.enabled && activeHoliday.holiday != JewishHolidayType.REGULAR
    val effectiveHoldMs = if (isHolidayLaunch) maxOf(holdDurationMs, 1250L) else holdDurationMs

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
        delay(effectiveHoldMs)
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
        SonifyDynamicBrandLogo(
            size = 216.dp,
            holidayOverride = activeHoliday,
            animateFlames = true,
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    scaleX = logoScale.value
                    scaleY = logoScale.value
                }
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 36.dp)
                .padding(bottom = 44.dp)
                .alpha(sloganAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isHolidayLaunch && holidayPrefs.showHolidayGreetingOnSplash) {
                val greet = activeHoliday.subtitleHe.ifBlank { activeHoliday.holiday.greetingHe }
                if (greet.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0x38FF4D9E),
                                        Color(0x3D7E57E2),
                                        Color(0x382FA9F5)
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = greet,
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Image(
                painter = painterResource(id = R.drawable.splash_slogan),
                contentDescription = "Every Sound. One Place.",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(0.78f)
            )
        }
    }
}
