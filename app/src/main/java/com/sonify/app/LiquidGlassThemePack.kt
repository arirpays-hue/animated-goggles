@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// =====================================================================
// 1. DESIGN MODE ENUM, COLOR PALETTES, PREFERENCES & PERSISTENT STORE
// =====================================================================

enum class AppDesignMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    CLASSIC(
        labelHe = "סגנון רגיל (קלאסי)",
        labelEn = "Classic (Regular)",
        descHe = "הממשק הכהה והמוכר של Sonify",
        descEn = "The classic dark Sonify interface"
    ),
    LIQUID_GLASS(
        labelHe = "זכוכית נוזלית (Liquid Glass)",
        labelEn = "Liquid Glass",
        descHe = "ממשק זכוכית צף וחי עם טשטוש אופטי, עיוות עדשה, הברקה ואנימציות נוזליות",
        descEn = "Floating frosted glass UI with real backdrop blur, lens refraction, sheen & fluid animations"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

enum class LiquidGlassColorTheme(val labelHe: String, val labelEn: String, val swatchHex: Long) {
    CRYSTAL_AQUA("קריסטל אקווה", "Crystal Aqua", 0xFF64D2FFL),
    DYNAMIC_ALBUM("דינמי לפי השיר", "Dynamic Track", 0xFF8E9EFFL),
    PLATINUM_FROST("פלטינה צלולה", "Platinum Frost", 0xFFEAF2FAL),
    EMERALD_GLASS("אמרלד זכוכית", "Emerald Glass", 0xFF30D158L);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class LiquidGlassPreset(val labelHe: String, val labelEn: String) {
    CRYSTAL("קריסטל צלול", "Crystal Clear"),
    OBSIDIAN("זכוכית מעושנת", "Smoked Obsidian"),
    VIVID_PRISM("פריזמה חיה", "Vivid Prism"),
    SUBTLE_LIGHT("עדין וחסכוני", "Subtle & Light");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class LiquidGlassDesignPrefs(
    val designMode: AppDesignMode = AppDesignMode.CLASSIC,
    val colorTheme: LiquidGlassColorTheme = LiquidGlassColorTheme.CRYSTAL_AQUA,
    val refractionIntensity: Float = 0.95f,
    val specularGlossIntensity: Float = 0.90f,
    val opticalGlintIntensity: Float = 0.85f,
    val glassTransparency: Float = 0.54f,
    val tiltReactivityEnabled: Boolean = true,
    val ambientAuraBackdropEnabled: Boolean = true,
    val autoLightOnWeakDevice: Boolean = true
)

object LiquidGlassDesignStore {
    private const val PREF_NAME = "sonify_liquid_glass_design_prefs"

    private val _prefs = MutableStateFlow(LiquidGlassDesignPrefs())
    val prefs: StateFlow<LiquidGlassDesignPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): LiquidGlassDesignPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val parsedMode = runCatching {
                AppDesignMode.valueOf(p.getString("design_mode", AppDesignMode.CLASSIC.name) ?: AppDesignMode.CLASSIC.name)
            }.getOrDefault(AppDesignMode.CLASSIC)
            val parsedTheme = runCatching {
                LiquidGlassColorTheme.valueOf(p.getString("color_theme", LiquidGlassColorTheme.CRYSTAL_AQUA.name) ?: LiquidGlassColorTheme.CRYSTAL_AQUA.name)
            }.getOrDefault(LiquidGlassColorTheme.CRYSTAL_AQUA)
            val loadedPrefs = LiquidGlassDesignPrefs(
                designMode = parsedMode,
                colorTheme = parsedTheme,
                refractionIntensity = p.getFloat("refraction_intensity", 0.95f).coerceIn(0.25f, 1.40f),
                specularGlossIntensity = p.getFloat("specular_gloss", 0.90f).coerceIn(0.20f, 1.40f),
                opticalGlintIntensity = p.getFloat("optical_glint", 0.85f).coerceIn(0f, 1.35f),
                glassTransparency = p.getFloat("glass_transparency", 0.54f).coerceIn(0.25f, 0.85f),
                tiltReactivityEnabled = p.getBoolean("tilt_reactivity", true),
                ambientAuraBackdropEnabled = p.getBoolean("ambient_aura", true),
                autoLightOnWeakDevice = p.getBoolean("auto_light_weak", true)
            )
            _prefs.value = loadedPrefs
            loaded = true
            return loadedPrefs
        }
    }

    fun update(context: Context, transform: (LiquidGlassDesignPrefs) -> LiquidGlassDesignPrefs): LiquidGlassDesignPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("design_mode", next.designMode.name)
            .putString("color_theme", next.colorTheme.name)
            .putFloat("refraction_intensity", next.refractionIntensity.coerceIn(0.25f, 1.40f))
            .putFloat("specular_gloss", next.specularGlossIntensity.coerceIn(0.20f, 1.40f))
            .putFloat("optical_glint", next.opticalGlintIntensity.coerceIn(0f, 1.35f))
            .putFloat("glass_transparency", next.glassTransparency.coerceIn(0.25f, 0.85f))
            .putBoolean("tilt_reactivity", next.tiltReactivityEnabled)
            .putBoolean("ambient_aura", next.ambientAuraBackdropEnabled)
            .putBoolean("auto_light_weak", next.autoLightOnWeakDevice)
            .apply()
        return next
    }

    fun applyPreset(context: Context, preset: LiquidGlassPreset): LiquidGlassDesignPrefs {
        return update(context) { cur ->
            when (preset) {
                LiquidGlassPreset.CRYSTAL -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    colorTheme = LiquidGlassColorTheme.CRYSTAL_AQUA,
                    refractionIntensity = 1.05f,
                    specularGlossIntensity = 1.00f,
                    opticalGlintIntensity = 0.92f,
                    glassTransparency = 0.64f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.OBSIDIAN -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    colorTheme = LiquidGlassColorTheme.PLATINUM_FROST,
                    refractionIntensity = 0.82f,
                    specularGlossIntensity = 0.80f,
                    opticalGlintIntensity = 0.65f,
                    glassTransparency = 0.36f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.VIVID_PRISM -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    colorTheme = LiquidGlassColorTheme.DYNAMIC_ALBUM,
                    refractionIntensity = 1.32f,
                    specularGlossIntensity = 1.22f,
                    opticalGlintIntensity = 1.15f,
                    glassTransparency = 0.62f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.SUBTLE_LIGHT -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    refractionIntensity = 0.55f,
                    specularGlossIntensity = 0.58f,
                    opticalGlintIntensity = 0.42f,
                    glassTransparency = 0.46f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = false
                )
            }
        }
    }

    fun resetToDefaults(context: Context) {
        val def = LiquidGlassDesignPrefs()
        _prefs.value = def
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun reloadFromDisk(context: Context) {
        loaded = false
        ensureLoaded(context)
    }
}

// =====================================================================
// 2. LIVE RUNTIME OPTICAL STATE & COHESIVE PALETTE
// =====================================================================

class LiquidGlassRuntimeState {
    var isActive by mutableStateOf(false)
    var isLightweight by mutableStateOf(false)
    var tiltX by mutableFloatStateOf(0f)
    var tiltY by mutableFloatStateOf(0f)
    var accentColor by mutableStateOf(SpotifyGreen)
    var colorTheme by mutableStateOf(LiquidGlassColorTheme.CRYSTAL_AQUA)
    var refractionIntensity by mutableFloatStateOf(0.95f)
    var specularGlossIntensity by mutableFloatStateOf(0.90f)
    var opticalGlintIntensity by mutableFloatStateOf(0.85f)
    var glassTransparency by mutableFloatStateOf(0.54f)
    var ambientAuraEnabled by mutableStateOf(true)

    val resolvedAccent: Color
        get() = if (!isActive) {
            SpotifyGreen
        } else {
            when (colorTheme) {
                LiquidGlassColorTheme.CRYSTAL_AQUA -> Color(0xFF64D2FF)
                LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFFEAF2FA)
                LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF30D158)
                LiquidGlassColorTheme.DYNAMIC_ALBUM -> {
                    // Lift dark album colors so they always look luminous & legible on dark glass
                    val lum = 0.299f * accentColor.red + 0.587f * accentColor.green + 0.114f * accentColor.blue
                    if (lum < 0.42f) lerp(accentColor, Color(0xFF9BE7FF), 0.58f)
                    else lerp(accentColor, Color.White, 0.20f)
                }
            }
        }

    val onResolvedAccent: Color
        get() {
            val c = resolvedAccent
            val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
            return if (lum > 0.54f) Color(0xFF070A0F) else Color.White
        }
}

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassRuntimeState() }

fun liquidGlassSheetContainerColor(lg: LiquidGlassRuntimeState): Color {
    return if (lg.isActive) {
        Color(0xFF11151E).copy(alpha = (0.95f - lg.glassTransparency * 0.08f).coerceIn(0.86f, 0.95f))
    } else {
        SpotifyDarkSurface
    }
}

// =====================================================================
// 3. LIVING AMBIENT LIGHT BACKDROP (Deep Atmospheric Color Blooms)
// =====================================================================

@Composable
fun LiquidGlassAmbientBackdrop(
    accentColor: Color = LocalLiquidGlass.current.accentColor,
    modifier: Modifier = Modifier,
    pureBlackOverride: Boolean = false
) {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return

    if (pureBlackOverride) {
        Box(modifier = modifier.fillMaxSize().background(Color.Black))
        return
    }

    val themeSeed = when (lg.colorTheme) {
        LiquidGlassColorTheme.CRYSTAL_AQUA -> lerp(Color(0xFF1E78B8), accentColor, 0.35f)
        LiquidGlassColorTheme.PLATINUM_FROST -> lerp(Color(0xFF425166), accentColor, 0.25f)
        LiquidGlassColorTheme.EMERALD_GLASS -> lerp(Color(0xFF198A48), accentColor, 0.35f)
        LiquidGlassColorTheme.DYNAMIC_ALBUM -> accentColor
    }
    val animatedAccent by animateColorAsState(
        targetValue = themeSeed,
        animationSpec = tween(800),
        label = "lg_backdrop_accent"
    )
    val driftPhase = if (!lg.isLightweight && lg.ambientAuraEnabled) {
        val infinite = rememberInfiniteTransition(label = "lg_aura_drift")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 22_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "lg_aura_phase"
        )
        p
    } else {
        0f
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF090C12),
                0.50f to Color(0xFF06080D),
                1f to Color(0xFF04060A)
            )
        )

        if (!lg.ambientAuraEnabled) return@Canvas

        val tx = lg.tiltX.coerceIn(-1f, 1f)
        val ty = lg.tiltY.coerceIn(-1f, 1f)
        val parallaxX = tx * (w * 0.06f)
        val parallaxY = ty * (h * 0.035f)
        val auraScale = (0.70f + lg.glassTransparency * 0.38f).coerceIn(0.58f, 1.05f)

        // Upper-left atmospheric color cloud
        val orb1 = Offset(
            x = w * (0.22f + 0.07f * cos(driftPhase)) + parallaxX,
            y = h * (0.12f + 0.035f * sin(driftPhase)) + parallaxY
        )
        drawCircle(
            brush = Brush.radialGradient(
                0f to animatedAccent.copy(alpha = (0.30f * auraScale).coerceAtMost(0.38f)),
                0.55f to animatedAccent.copy(alpha = 0.09f * auraScale),
                1f to Color.Transparent,
                center = orb1,
                radius = w * 0.86f
            ),
            radius = w * 0.86f,
            center = orb1
        )

        // Mid-right cool sapphire mist
        val orb2 = Offset(
            x = w * (0.86f - 0.06f * sin(driftPhase)) - parallaxX * 0.65f,
            y = h * (0.48f + 0.05f * cos(driftPhase)) + parallaxY * 0.55f
        )
        val coolBloom = when (lg.colorTheme) {
            LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFF7B8FA8)
            LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF28B89A)
            else -> Color(0xFF32A8FF)
        }
        drawCircle(
            brush = Brush.radialGradient(
                0f to coolBloom.copy(alpha = (0.16f * auraScale).coerceAtMost(0.24f)),
                0.58f to coolBloom.copy(alpha = 0.05f * auraScale),
                1f to Color.Transparent,
                center = orb2,
                radius = w * 0.78f
            ),
            radius = w * 0.78f,
            center = orb2
        )

        // Lower indigo-prism horizon glow (feeds rich color right into the frosted mini-player & bottom dock!)
        val orb3 = Offset(
            x = w * (0.35f + 0.08f * sin(driftPhase + 1.5f)) + parallaxX * 0.75f,
            y = h * (0.90f - 0.03f * cos(driftPhase + 1.1f)) - parallaxY * 0.6f
        )
        val lowerTint = lerp(Color(0xFF5B6BFF), animatedAccent, 0.42f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to lowerTint.copy(alpha = (0.22f * auraScale).coerceAtMost(0.30f)),
                0.58f to Color(0xFF1D2248).copy(alpha = 0.08f * auraScale),
                1f to Color.Transparent,
                center = orb3,
                radius = w * 0.88f
            ),
            radius = w * 0.88f,
            center = orb3
        )
    }
}

// =====================================================================
// 4. TACTILE LIQUID GLASS PRESS ANIMATION (Jelly Squish + Touch Light Bloom!)
// =====================================================================

fun Modifier.liquidGlassClickable(
    cornerRadius: Dp = 18.dp,
    pressedScale: Float = 0.955f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) {
        return@composed this.spotifyPressClickable(pressedScale = pressedScale, enabled = enabled, onClick = onClick)
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val latestOnClick by rememberUpdatedState(onClick)
    val scaleXAnim = remember { Animatable(1f) }
    val scaleYAnim = remember { Animatable(1f) }
    val flashAlphaAnim = remember { Animatable(0f) }
    var touchPos by remember { mutableStateOf(Offset.Unspecified) }

    this
        .graphicsLayer {
            scaleX = scaleXAnim.value
            scaleY = scaleYAnim.value
        }
        .drawWithContent {
            drawContent()
            val fa = flashAlphaAnim.value
            if (fa > 0.008f && size.width > 2f && size.height > 2f) {
                val crPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                val origin = if (touchPos != Offset.Unspecified) touchPos else Offset(size.width / 2f, size.height / 2f)
                val rad = maxOf(size.width, size.height) * (0.45f + (1f - fa) * 0.55f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = (0.34f * fa).coerceAtMost(0.40f)),
                        0.55f to lg.resolvedAccent.copy(alpha = (0.14f * fa).coerceAtMost(0.20f)),
                        1f to Color.Transparent,
                        center = origin,
                        radius = rad.coerceAtLeast(18f)
                    ),
                    cornerRadius = CornerRadius(crPx, crPx)
                )
            }
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                touchPos = down.position
                scope.launch {
                    launch {
                        scaleXAnim.animateTo(
                            pressedScale + 0.015f,
                            spring(dampingRatio = 0.65f, stiffness = 700f)
                        )
                    }
                    launch {
                        scaleYAnim.animateTo(
                            pressedScale,
                            spring(dampingRatio = 0.65f, stiffness = 700f)
                        )
                    }
                    flashAlphaAnim.snapTo(0.85f)
                }

                val up = waitForUpOrCancellation()
                scope.launch {
                    launch {
                        scaleXAnim.animateTo(
                            1f,
                            spring(dampingRatio = 0.44f, stiffness = 420f)
                        )
                    }
                    launch {
                        scaleYAnim.animateTo(
                            1f,
                            spring(dampingRatio = 0.44f, stiffness = 420f)
                        )
                    }
                    flashAlphaAnim.animateTo(0f, tween(durationMillis = 280))
                }
                if (up != null && !up.isConsumed) {
                    up.consume()
                    runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    latestOnClick()
                }
            }
        }
}

// =====================================================================
// 5. CLEAN 2-TIER OPTICAL LIQUID GLASS MODIFIERS (ZERO OUTLINE SPAM!)
//    - Tier 1: liquidGlassCard -> Subtle smoked translucent panel + 0.6dp whisper hairline
//    - Tier 2: liquidGlassSurface -> Floating chrome capsule with clean 1px Fresnel specular sheen
// =====================================================================

fun Modifier.liquidGlassCard(
    cornerRadius: Dp = 18.dp,
    tintColor: Color = Color(0xFF161A23),
    tintStrength: Float = 0.25f,
    activeGlow: Boolean = false
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return@composed this

    val shape = RoundedCornerShape(cornerRadius)
    this
        .clip(shape)
        .drawWithContent {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) {
                drawContent()
                return@drawWithContent
            }
            val crPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
            val corner = CornerRadius(crPx, crPx)
            val tx = lg.tiltX.coerceIn(-1f, 1f)
            val ty = lg.tiltY.coerceIn(-1f, 1f)
            val transp = lg.glassTransparency.coerceIn(0.25f, 0.85f)
            val gloss = lg.specularGlossIntensity.coerceIn(0.20f, 1.40f)

            // Smooth, readable frosted smoked glass fill (NO harsh gray/white border soup!)
            val baseAlpha = ((0.76f - transp * 0.34f) + tintStrength * 0.16f).coerceIn(0.42f, 0.84f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to lerp(tintColor, Color.White, 0.08f).copy(alpha = (baseAlpha + 0.05f).coerceAtMost(0.88f)),
                    0.5f to tintColor.copy(alpha = baseAlpha),
                    1f to lerp(tintColor, Color(0xFF080A10), 0.30f).copy(alpha = (baseAlpha + 0.04f).coerceAtMost(0.88f))
                ),
                cornerRadius = corner
            )

            if (activeGlow) {
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to lg.resolvedAccent.copy(alpha = 0.22f),
                        0.7f to lg.resolvedAccent.copy(alpha = 0.05f),
                        1f to Color.Transparent,
                        center = Offset(w * (0.5f + tx * 0.25f), h * 0.25f),
                        radius = maxOf(w, h) * 0.78f
                    ),
                    cornerRadius = corner
                )
            }

            drawContent()

            // Single ultra-refined 0.65dp hairline top-catch specular edge (clean, breathable!)
            val inset = 0.4.dp.toPx()
            val topAlpha = (0.16f * gloss).coerceIn(0.08f, 0.26f)
            val botAlpha = (0.05f * gloss).coerceIn(0.02f, 0.10f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topAlpha),
                        Color.White.copy(alpha = topAlpha * 0.22f),
                        Color.White.copy(alpha = botAlpha)
                    ),
                    start = Offset(w * (0.5f + tx * 0.45f), 0f),
                    end = Offset(w * (0.5f - tx * 0.45f), h * (1f - ty * 0.15f))
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 0.65.dp.toPx())
            )
        }
}

fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 20.dp,
    tintColor: Color = Color(0xFF181D27),
    tintStrength: Float = 0.34f,
    rimBoost: Float = 1.0f,
    activeGlow: Boolean = false
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return@composed this

    val shape = RoundedCornerShape(cornerRadius)
    this
        .clip(shape)
        .drawWithContent {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) {
                drawContent()
                return@drawWithContent
            }

            val crPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
            val corner = CornerRadius(crPx, crPx)
            val tx = lg.tiltX.coerceIn(-1f, 1f)
            val ty = lg.tiltY.coerceIn(-1f, 1f)
            val rawLx = tx * 1.15f
            val rawLy = ty * 0.90f - 0.62f
            val lLen = sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
            val lDirX = rawLx / lLen
            val lDirY = rawLy / lLen

            val transp = lg.glassTransparency.coerceIn(0.25f, 0.85f)
            val gloss = (lg.specularGlossIntensity * rimBoost).coerceIn(0.20f, 1.40f)
            val glint = (lg.opticalGlintIntensity * rimBoost).coerceIn(0f, 1.35f)

            // 1. Clean high-legibility frosted crystal body
            val bodyBaseAlpha = ((0.76f - transp * 0.34f) + tintStrength * 0.22f).coerceIn(0.40f, 0.86f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(tintColor, Color.White, 0.14f).copy(alpha = (bodyBaseAlpha + 0.08f).coerceAtMost(0.90f)),
                        tintColor.copy(alpha = bodyBaseAlpha),
                        lerp(tintColor, Color(0xFF07090F), 0.32f).copy(alpha = (bodyBaseAlpha + 0.06f).coerceAtMost(0.90f))
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.42f), 0f),
                    end = Offset(w * (0.5f - lDirX * 0.42f), h)
                ),
                cornerRadius = corner
            )

            // 2. Subtle internal luminous caustic pool (shifts gently with phone tilt)
            if (!lg.isLightweight && (activeGlow || glint > 0.15f)) {
                val causticX = (w * (0.5f - lDirX * 0.32f)).coerceIn(0f, w)
                val causticY = (h * (0.5f - lDirY * 0.30f)).coerceIn(0f, h)
                val poolColor = if (activeGlow) lg.resolvedAccent else Color(0xFFB4EAFF)
                val poolAlpha = if (activeGlow) 0.24f else (0.065f * glint).coerceAtMost(0.11f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to poolColor.copy(alpha = poolAlpha),
                        0.65f to poolColor.copy(alpha = poolAlpha * 0.22f),
                        1f to Color.Transparent,
                        center = Offset(causticX, causticY),
                        radius = maxOf(w, h) * 0.72f
                    ),
                    cornerRadius = corner
                )
            }

            drawContent()

            // 3. Single razor-clean 0.85dp curved Fresnel rim + smooth tilt-following specular arc
            val inset = 0.5.dp.toPx()
            val strokeTopLeft = Offset(inset, inset)
            val strokeSize = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f))
            val rimAlpha = (0.24f * gloss).coerceIn(0.10f, 0.38f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.16f),
                        Color(0xFFC8EFFF).copy(alpha = rimAlpha * 0.45f)
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.50f), h * (0.5f + lDirY * 0.52f)),
                    end = Offset(w * (0.5f - lDirX * 0.50f), h * (0.5f - lDirY * 0.52f))
                ),
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = corner,
                style = Stroke(width = 0.80.dp.toPx())
            )

            if (!lg.isLightweight && glint > 0.08f) {
                val hotX = (w * 0.5f + lDirX * (w * 0.46f)).coerceIn(0f, w)
                val hotY = (h * 0.5f + lDirY * (h * 0.50f)).coerceIn(0f, h)
                val hotRadius = (minOf(w, h) * 0.90f).coerceIn(24.dp.toPx(), 110.dp.toPx())
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = (0.48f * glint).coerceAtMost(0.68f)),
                        0.42f to Color(0xFFE4F8FF).copy(alpha = (0.16f * glint).coerceAtMost(0.24f)),
                        1f to Color.Transparent,
                        center = Offset(hotX, hotY),
                        radius = hotRadius
                    ),
                    topLeft = strokeTopLeft,
                    size = strokeSize,
                    cornerRadius = corner,
                    style = Stroke(width = 0.95.dp.toPx())
                )
            }
        }
}

fun Modifier.liquidGlassPill(
    selected: Boolean = false,
    accentColor: Color? = null,
    cornerRadius: Dp = 50.dp
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return@composed this

    val effAccent = accentColor ?: lg.resolvedAccent
    this.liquidGlassSurface(
        cornerRadius = cornerRadius,
        tintColor = if (selected) lerp(effAccent, Color(0xFF15202E), 0.38f) else Color(0xFF1B202C),
        tintStrength = if (selected) 0.72f else 0.28f,
        rimBoost = if (selected) 1.12f else 0.86f,
        activeGlow = selected
    )
}

fun Modifier.liquidGlassTopBevel(
    cornerRadius: Dp = 26.dp
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return@composed this

    this.drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@drawWithContent
        val tx = lg.tiltX.coerceIn(-1f, 1f)
        val gloss = lg.specularGlossIntensity.coerceIn(0.25f, 1.40f)
        val crPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
        val corner = CornerRadius(crPx, crPx)
        val inset = 0.5.dp.toPx()

        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = (0.28f * gloss).coerceAtMost(0.46f)),
                0.08f to Color(0xFFA8EEFF).copy(alpha = (0.10f * gloss).coerceAtMost(0.18f)),
                0.18f to Color.Transparent
            ),
            topLeft = Offset(inset, inset),
            size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
            cornerRadius = corner,
            style = Stroke(width = 0.95.dp.toPx())
        )
        if (!lg.isLightweight) {
            val hotX = (w * (0.5f + tx * 0.36f)).coerceIn(24.dp.toPx(), (w - 24.dp.toPx()).coerceAtLeast(24.dp.toPx()))
            drawRoundRect(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = (0.52f * gloss).coerceAtMost(0.72f)),
                    0.45f to Color(0xFFD8F6FF).copy(alpha = 0.14f),
                    1f to Color.Transparent,
                    center = Offset(hotX, 1.5.dp.toPx()),
                    radius = w * 0.28f
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 1.1.dp.toPx())
            )
        }
    }
}

// =====================================================================
// 6. ANIMATED SLIDING LIQUID GLASS SEGMENTED PILL BAR
//    (Glides & stretches like a physical liquid droplet across filter tabs!)
// =====================================================================

@Composable
fun <T> LiquidGlassSegmentedBar(
    items: List<T>,
    selectedItem: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() } // index -> (leftX, width)

    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val lensLeftAnim = remember { Animatable(0f) }
    val lensWidthAnim = remember { Animatable(0f) }
    val lensStretchAnim = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(selectedIndex, items.size, itemBounds[selectedIndex]) {
        val bounds = itemBounds[selectedIndex] ?: return@LaunchedEffect
        val (targetX, targetW) = bounds
        if (!initialized) {
            lensLeftAnim.snapTo(targetX)
            lensWidthAnim.snapTo(targetW)
            initialized = true
        } else {
            val dist = abs(targetX - lensLeftAnim.value)
            val peakStretch = (1.06f + (dist / 600f).coerceAtMost(0.14f))
            scope.launch {
                launch {
                    lensStretchAnim.animateTo(peakStretch, tween(85))
                    lensStretchAnim.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 360f))
                }
                launch {
                    lensLeftAnim.animateTo(
                        targetValue = targetX,
                        animationSpec = spring(dampingRatio = 0.66f, stiffness = 380f)
                    )
                }
                launch {
                    lensWidthAnim.animateTo(
                        targetValue = targetW,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f)
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF151923), tintStrength = 0.22f, rimBoost = 0.85f)
            .horizontalScroll(scrollState)
            .padding(3.dp)
    ) {
        Box(modifier = Modifier.wrapContentWidth()) {
            // Sliding luminous liquid glass droplet behind the active tab label
            if (initialized && lensWidthAnim.value > 4f) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val h = size.height
                    val stretch = lensStretchAnim.value.coerceIn(0.92f, 1.22f)
                    val baseW = lensWidthAnim.value
                    val w = baseW * stretch
                    val left = (lensLeftAnim.value - (w - baseW) * 0.5f).coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                    val cr = CornerRadius(h / 2f, h / 2f)
                    val tx = lg.tiltX.coerceIn(-1f, 1f)

                    val accent = lg.resolvedAccent
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to lerp(accent, Color.White, 0.30f).copy(alpha = 0.36f),
                            0.55f to accent.copy(alpha = 0.22f),
                            1f to accent.copy(alpha = 0.16f)
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(w, h),
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.58f),
                                accent.copy(alpha = 0.32f),
                                Color.White.copy(alpha = 0.14f)
                            ),
                            start = Offset(left + w * (0.5f + tx * 0.45f), 0f),
                            end = Offset(left + w * (0.5f - tx * 0.45f), h)
                        ),
                        topLeft = Offset(left + 0.5.dp.toPx(), 0.5.dp.toPx()),
                        size = Size((w - 1.dp.toPx()).coerceAtLeast(1f), (h - 1.dp.toPx()).coerceAtLeast(1f)),
                        cornerRadius = cr,
                        style = Stroke(width = 0.95.dp.toPx())
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.forEachIndexed { idx, item ->
                    val isSelected = idx == selectedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.68f),
                        animationSpec = tween(180),
                        label = "lg_seg_txt"
                    )
                    Box(
                        modifier = Modifier
                            .onGloballyPositioned { coords ->
                                val x = coords.positionInParent().x
                                val w = coords.size.width.toFloat()
                                if (w > 2f) {
                                    val prev = itemBounds[idx]
                                    if (prev == null || abs(prev.first - x) > 0.5f || abs(prev.second - w) > 0.5f) {
                                        itemBounds[idx] = x to w
                                    }
                                }
                            }
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                onSelect(item)
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelFor(item),
                            color = textColor,
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 7. DEDICATED LIQUID GLASS DESIGN MODE SETTINGS PAGE & LIVE PREVIEW
// =====================================================================

@Composable
fun LiquidGlassDesignSettingsPage(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val lgPrefs by LiquidGlassDesignStore.prefs.collectAsState()
    val lgRuntime = LocalLiquidGlass.current
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    LaunchedEffect(Unit) {
        LiquidGlassDesignStore.ensureLoaded(context)
        LowEndDeviceTurboBooster.ensureLoaded(context)
    }

    val isGlassOn = lgPrefs.designMode == AppDesignMode.LIQUID_GLASS
    val supportsAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val previewTabs = remember(isEn) {
        if (isEn) listOf("Crystal", "Motion", "Optics") else listOf("קריסטל", "תנועה", "אופטיקה")
    }
    var selectedPreviewTab by remember { mutableStateOf(previewTabs.first()) }

    val previewState = remember { LiquidGlassRuntimeState() }
    SideEffect {
        previewState.isActive = true
        previewState.isLightweight = false
        previewState.tiltX = lgRuntime.tiltX
        previewState.tiltY = lgRuntime.tiltY
        previewState.accentColor = Color(state.dynamicAccentColor)
        previewState.colorTheme = lgPrefs.colorTheme
        previewState.refractionIntensity = lgPrefs.refractionIntensity
        previewState.specularGlossIntensity = lgPrefs.specularGlossIntensity
        previewState.opticalGlintIntensity = lgPrefs.opticalGlintIntensity
        previewState.glassTransparency = lgPrefs.glassTransparency
        previewState.ambientAuraEnabled = lgPrefs.ambientAuraBackdropEnabled
    }
    val activeUiAccent = if (lgRuntime.isActive) lgRuntime.resolvedAccent else SpotifyGreen

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Interactive Optical Preview (Tap tabs to feel sliding droplet & tap mini card for jelly flash!)
        CompositionLocalProvider(LocalLiquidGlass provides previewState) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tx = previewState.tiltX
                    val accent = previewState.resolvedAccent
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to accent.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                            center = Offset(size.width * (0.24f + tx * 0.14f), size.height * 0.34f),
                            radius = size.height * 0.72f
                        ),
                        radius = size.height * 0.72f,
                        center = Offset(size.width * (0.24f + tx * 0.14f), size.height * 0.34f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color(0xFF6B5CFF).copy(alpha = 0.45f),
                            1f to Color.Transparent,
                            center = Offset(size.width * (0.78f - tx * 0.14f), size.height * 0.72f),
                            radius = size.height * 0.68f
                        ),
                        radius = size.height * 0.68f,
                        center = Offset(size.width * (0.78f - tx * 0.14f), size.height * 0.72f)
                    )
                }

                Column(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .liquidGlassPill(selected = isGlassOn)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isGlassOn) str.t("זכוכית נוזלית פעילה", "Liquid Glass Active")
                                else str.t("תצוגה מקדימה חיה", "Live Optical Preview"),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .liquidGlassPill(selected = false)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (supportsAgsl) "GPU Blur • 3D Tilt" else "3D Optical Glass",
                                color = previewState.resolvedAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Live interactive sliding droplet demo right inside Settings!
                    LiquidGlassSegmentedBar(
                        items = previewTabs,
                        selectedItem = selectedPreviewTab,
                        labelFor = { it },
                        onSelect = { selectedPreviewTab = it },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    // Mini refractive glass player mockup (tap to test tactile liquid squish & flash!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                cornerRadius = 20.dp,
                                tintColor = Color(0xFF161C28),
                                tintStrength = 0.36f,
                                rimBoost = 1.05f,
                                activeGlow = true
                            )
                            .liquidGlassClickable(cornerRadius = 20.dp) { }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(previewState.resolvedAccent, Color(0xFF3A7BD5), Color(0xFF7B5CFF))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.currentTrack?.title ?: str.t("לחץ והטה לבדיקת התנועה", "Tap & tilt to test fluid physics"),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = str.t("טשטוש GPU • השתקפות • עיוות עדשה", "GPU Frosted Blur • Reflection • Lens Warp"),
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.92f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF0A0D12), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        // 2. Main Design Mode Selector Card (Classic vs Liquid Glass)
        val cardMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
        }
        Column(modifier = cardMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = activeUiAccent, modifier = Modifier.size(20.dp))
                Text(
                    str.t("מצב עיצוב כללי של האפליקציה", "App-Wide Design Mode"),
                    color = activeUiAccent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                )
            }
            Text(
                str.t(
                    "בחר בין העיצוב הרגיל לבין מצב הזכוכית הנוזלית — עם טשטוש זכוכית חלבית אמיתי, פלטת צבעים תואמת ואנימציות נוזליות.",
                    "Switch between Classic mode and full Liquid Glass mode — real frosted backdrop blur, cohesive palette & fluid animations."
                ),
                color = SpotifySubtle,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            AppDesignMode.entries.forEach { mode ->
                val sel = lgPrefs.designMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lgRuntime.isActive) {
                                Modifier.liquidGlassCard(
                                    cornerRadius = 15.dp,
                                    tintColor = if (sel) lerp(activeUiAccent, Color(0xFF101620), 0.72f) else Color(0xFF141821),
                                    tintStrength = if (sel) 0.55f else 0.18f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                            }
                        )
                        .liquidGlassClickable(cornerRadius = 15.dp) {
                            LiquidGlassDesignStore.update(context) { it.copy(designMode = mode) }
                            if (mode == AppDesignMode.LIQUID_GLASS) {
                                SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS) }
                                vm.notifyStatus(str.t("מצב זכוכית נוזלית הופעל בכל האפליקציה", "Liquid Glass Design Mode enabled"))
                            } else {
                                vm.notifyStatus(str.t("חזרת למצב העיצוב הרגיל", "Switched back to Classic Design Mode"))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = sel,
                        onClick = {
                            LiquidGlassDesignStore.update(context) { it.copy(designMode = mode) }
                            if (mode == AppDesignMode.LIQUID_GLASS) {
                                SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS) }
                                vm.notifyStatus(str.t("מצב זכוכית נוזלית הופעל בכל האפליקציה", "Liquid Glass Design Mode enabled"))
                            } else {
                                vm.notifyStatus(str.t("חזרת למצב העיצוב הרגיל", "Switched back to Classic Design Mode"))
                            }
                        },
                        colors = RadioButtonDefaults.colors(selectedColor = activeUiAccent)
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            mode.label(isEn),
                            color = if (sel) activeUiAccent else SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                        Text(mode.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp, lineHeight = 15.sp)
                    }
                }
            }
        }

        // 3. Matching Color Palette Selector Card
        val paletteCardMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
        }
        Column(modifier = paletteCardMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Palette, null, tint = activeUiAccent, modifier = Modifier.size(19.dp))
                Text(
                    str.t("פלטת צבעים תואמת לזכוכית הנוזלית", "Liquid Glass Color Palette"),
                    color = activeUiAccent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.5.sp
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LiquidGlassColorTheme.entries) { theme ->
                    val sel = lgPrefs.colorTheme == theme
                    Row(
                        modifier = Modifier
                            .then(
                                if (lgRuntime.isActive) Modifier.liquidGlassPill(selected = sel, accentColor = Color(theme.swatchHex))
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color(0xFF1E3242) else SpotifyCard)
                            )
                            .liquidGlassClickable(cornerRadius = 50.dp) {
                                LiquidGlassDesignStore.update(context) { it.copy(colorTheme = theme) }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(Color(theme.swatchHex))
                        )
                        Text(
                            text = theme.label(isEn),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 4. One-Tap Glass Presets & Optical Engine Tuning
        val tuningMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
        }
        Column(modifier = tuningMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                str.t("כוונון אופטיקה, עיוות, הברקה והשתקפות", "Optical Refraction, Gloss & Reflection Tuning"),
                color = activeUiAccent,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.5.sp
            )

            Text(str.t("סגנונות מוכנים בלחיצה:", "1-Tap Glass Presets:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LiquidGlassPreset.entries) { preset ->
                    AssistChip(
                        onClick = {
                            LiquidGlassDesignStore.applyPreset(context, preset)
                            SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS) }
                            vm.notifyStatus(str.t("הופעל סגנון: ${preset.labelHe}", "Applied preset: ${preset.labelEn}"))
                        },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = activeUiAccent, modifier = Modifier.size(15.dp)) },
                        label = { Text(preset.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            LiquidGlassSliderRow(
                title = str.t("עיוות עדשה ושבירת אור פריזמטית", "Lens Distortion & Chromatic Refraction"),
                valueText = "${(lgPrefs.refractionIntensity * 100f).toInt()}%",
                value = lgPrefs.refractionIntensity,
                range = 0.25f..1.40f,
                accentColor = activeUiAccent
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(refractionIntensity = v) } }

            LiquidGlassSliderRow(
                title = str.t("הברקה והשתקפות שפת הזכוכית", "Specular Gloss & Glass Rim Reflection"),
                valueText = "${(lgPrefs.specularGlossIntensity * 100f).toInt()}%",
                value = lgPrefs.specularGlossIntensity,
                range = 0.20f..1.40f,
                accentColor = activeUiAccent
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(specularGlossIntensity = v) } }

            LiquidGlassSliderRow(
                title = str.t("ניצנוץ אופטי והחזר אור פנימי", "Optical Glint & Internal Caustics"),
                valueText = "${(lgPrefs.opticalGlintIntensity * 100f).toInt()}%",
                value = lgPrefs.opticalGlintIntensity,
                range = 0f..1.35f,
                accentColor = activeUiAccent
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(opticalGlintIntensity = v) } }

            LiquidGlassSliderRow(
                title = str.t("שקיפות קריסטלית (מעושן ↔ צלול)", "Crystal Clarity (Smoked ↔ Clear)"),
                valueText = "${(lgPrefs.glassTransparency * 100f).toInt()}%",
                value = lgPrefs.glassTransparency,
                range = 0.25f..0.85f,
                accentColor = activeUiAccent
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(glassTransparency = v) } }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            LiquidGlassToggleRow(
                title = str.t("השתקפות והברקה לפי זווית הטלפון", "3D Tilt-Reactive Reflection & Sheen"),
                subtitle = str.t("משתמש בחיישן ההטיה כדי להזיז את האור וההשתקפות בזמן אמת", "Uses device tilt sensor to sweep light & reflections live"),
                checked = lgPrefs.tiltReactivityEnabled,
                accentColor = activeUiAccent
            ) { on -> LiquidGlassDesignStore.update(context) { it.copy(tiltReactivityEnabled = on) } }

            LiquidGlassToggleRow(
                title = str.t("רקע הילה דינמי מתחת לזכוכית", "Living Ambient Aura Behind Glass"),
                subtitle = str.t("מאיר בעדינות את צבע השיר מתחת לכרטיסי הזכוכית לעומק מירבי", "Softly glows track colors behind glass surfaces for rich depth"),
                checked = lgPrefs.ambientAuraBackdropEnabled,
                accentColor = activeUiAccent
            ) { on -> LiquidGlassDesignStore.update(context) { it.copy(ambientAuraBackdropEnabled = on) } }

            LiquidGlassToggleRow(
                title = str.t("התאמה אוטומטית למכשירים חלשים", "Auto-Optimize on Weak Devices"),
                subtitle = if (turboPolicy.isLowEndActive) {
                    str.t("מצב טורבו פעיל — מפעיל זכוכית קלילה לשמירה על מהירות", "Low-End Turbo active — lightweight glass enabled for speed")
                } else {
                    str.t("עובר אוטומטית לגרסה קלילה במכשירים חלשים או חיסכון סוללה", "Automatically simplifies shaders on weak or battery-saving devices")
                },
                checked = lgPrefs.autoLightOnWeakDevice,
                accentColor = activeUiAccent
            ) { on -> LiquidGlassDesignStore.update(context) { it.copy(autoLightOnWeakDevice = on) } }

            OutlinedButton(
                onClick = {
                    LiquidGlassDesignStore.update(context) {
                        LiquidGlassDesignPrefs(designMode = it.designMode)
                    }
                    vm.notifyStatus(str.t("ערכי הזכוכית הנוזלית אופסו לברירת המחדל", "Liquid Glass optics reset to defaults"))
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.RestartAlt, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("אפס כוונון אופטי לברירת מחדל", "Reset Optical Tuning to Defaults"), color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LiquidGlassSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accentColor: Color = SpotifyGreen,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(valueText, color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
        )
    }
}

@Composable
private fun LiquidGlassToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accentColor: Color = SpotifyGreen,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accentColor)
        )
    }
}
