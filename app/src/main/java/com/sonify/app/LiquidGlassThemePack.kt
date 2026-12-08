@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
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
        descHe = "ממשק זכוכית שקוף ונקי עם השתקפות שפה, עיוות אופטי, הברקה ואנימציות חלקות",
        descEn = "Clean luminous glass UI with rim reflection, optical sheen, cohesive palette & fluid motion"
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
    val glassTransparency: Float = 0.56f,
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
                glassTransparency = p.getFloat("glass_transparency", 0.56f).coerceIn(0.25f, 0.85f),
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
                    glassTransparency = 0.66f,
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
                    glassTransparency = 0.64f,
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
// 2. LIVE RUNTIME OPTICAL STATE & MATERIAL 3 PALETTE OVERRIDE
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
    var glassTransparency by mutableFloatStateOf(0.56f)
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
                    val lum = 0.299f * accentColor.red + 0.587f * accentColor.green + 0.114f * accentColor.blue
                    if (lum < 0.44f) lerp(accentColor, Color(0xFF9DE8FF), 0.60f)
                    else lerp(accentColor, Color.White, 0.22f)
                }
            }
        }

    val onResolvedAccent: Color
        get() {
            val c = resolvedAccent
            val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
            return if (lum > 0.52f) Color(0xFF070A0F) else Color.White
        }
}

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassRuntimeState() }

/**
 * Harmonizes EVERY Material 3 component (FilterChip, AssistChip, Switch, Slider, Button, TextField)
 * across the entire app when Liquid Glass mode is enabled — zero default purple chips!
 */
@Composable
fun LiquidGlassMaterialThemeOverride(
    lg: LiquidGlassRuntimeState,
    content: @Composable () -> Unit
) {
    if (!lg.isActive) {
        content()
        return
    }
    val accent by animateColorAsState(
        targetValue = lg.resolvedAccent,
        animationSpec = tween(320),
        label = "lg_m3_accent"
    )
    val onAccent = lg.onResolvedAccent
    val baseScheme = MaterialTheme.colorScheme
    val glassScheme = remember(accent, onAccent, baseScheme) {
        baseScheme.copy(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = lerp(accent, Color(0xFF0F1624), 0.72f),
            onPrimaryContainer = Color.White,
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = lerp(accent, Color(0xFF101827), 0.70f),
            onSecondaryContainer = Color.White,
            tertiary = Color(0xFF9EE8FF),
            onTertiary = Color(0xFF061018),
            background = Color(0xFF070A11),
            onBackground = Color.White,
            surface = Color(0xFF111622),
            onSurface = Color.White,
            surfaceVariant = Color(0xFF182030),
            onSurfaceVariant = Color(0xFFB8C4D8),
            outline = Color.White.copy(alpha = 0.16f),
            outlineVariant = Color.White.copy(alpha = 0.08f)
        )
    }
    MaterialTheme(
        colorScheme = glassScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}

fun liquidGlassSheetContainerColor(lg: LiquidGlassRuntimeState): Color {
    return if (lg.isActive) {
        Color(0xFF101520).copy(alpha = (0.95f - lg.glassTransparency * 0.06f).coerceIn(0.88f, 0.95f))
    } else {
        SpotifyDarkSurface
    }
}

// =====================================================================
// 3. RICH ATMOSPHERIC GLASS BACKDROP (Luminous Depth Behind Translucent Cards)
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
        LiquidGlassColorTheme.CRYSTAL_AQUA -> lerp(Color(0xFF1C7DC4), accentColor, 0.28f)
        LiquidGlassColorTheme.PLATINUM_FROST -> lerp(Color(0xFF4C5F7A), accentColor, 0.22f)
        LiquidGlassColorTheme.EMERALD_GLASS -> lerp(Color(0xFF179150), accentColor, 0.28f)
        LiquidGlassColorTheme.DYNAMIC_ALBUM -> lerp(accentColor, Color(0xFF3E6BFF), 0.22f)
    }
    val animatedAccent by animateColorAsState(
        targetValue = themeSeed,
        animationSpec = tween(750),
        label = "lg_backdrop_accent"
    )
    val driftPhase = if (!lg.isLightweight && lg.ambientAuraEnabled) {
        val infinite = rememberInfiniteTransition(label = "lg_aura_drift")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 24_000, easing = LinearEasing),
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
        // Deep midnight slate canvas (rich enough for translucent glass cards to glow cleanly!)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF0C121D),
                0.45f to Color(0xFF080C14),
                1f to Color(0xFF05070D)
            )
        )

        if (!lg.ambientAuraEnabled) return@Canvas

        val tx = lg.tiltX.coerceIn(-1f, 1f)
        val ty = lg.tiltY.coerceIn(-1f, 1f)
        val parallaxX = tx * (w * 0.065f)
        val parallaxY = ty * (h * 0.035f)
        val auraScale = (0.78f + lg.glassTransparency * 0.42f).coerceIn(0.68f, 1.15f)

        // Upper atmospheric light bloom
        val orb1 = Offset(
            x = w * (0.20f + 0.08f * cos(driftPhase)) + parallaxX,
            y = h * (0.10f + 0.04f * sin(driftPhase)) + parallaxY
        )
        drawCircle(
            brush = Brush.radialGradient(
                0f to animatedAccent.copy(alpha = (0.38f * auraScale).coerceAtMost(0.46f)),
                0.50f to animatedAccent.copy(alpha = 0.14f * auraScale),
                1f to Color.Transparent,
                center = orb1,
                radius = w * 0.92f
            ),
            radius = w * 0.92f,
            center = orb1
        )

        // Mid-right luminous sapphire-cyan wash
        val orb2 = Offset(
            x = w * (0.86f - 0.06f * sin(driftPhase)) - parallaxX * 0.6f,
            y = h * (0.46f + 0.05f * cos(driftPhase)) + parallaxY * 0.5f
        )
        val coolBloom = when (lg.colorTheme) {
            LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFF7B90B0)
            LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF22B89A)
            else -> Color(0xFF2EA4FF)
        }
        drawCircle(
            brush = Brush.radialGradient(
                0f to coolBloom.copy(alpha = (0.22f * auraScale).coerceAtMost(0.28f)),
                0.55f to coolBloom.copy(alpha = 0.08f * auraScale),
                1f to Color.Transparent,
                center = orb2,
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = orb2
        )

        // Lower horizon glow (gives real luminous color for the bottom liquid glass dock to refract!)
        val orb3 = Offset(
            x = w * (0.36f + 0.09f * sin(driftPhase + 1.4f)) + parallaxX * 0.7f,
            y = h * (0.90f - 0.03f * cos(driftPhase + 1.0f)) - parallaxY * 0.5f
        )
        val lowerTint = lerp(Color(0xFF4F6BFF), animatedAccent, 0.45f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to lowerTint.copy(alpha = (0.28f * auraScale).coerceAtMost(0.36f)),
                0.55f to Color(0xFF1D2652).copy(alpha = 0.10f * auraScale),
                1f to Color.Transparent,
                center = orb3,
                radius = w * 0.92f
            ),
            radius = w * 0.92f,
            center = orb3
        )
    }
}

// =====================================================================
// 4. SCROLL-SAFE FLUID LIQUID GLASS PRESS ANIMATION
//    (Uses native InteractionSource -> ZERO false flash or squish while scrolling!)
// =====================================================================

fun Modifier.liquidGlassClickable(
    cornerRadius: Dp = 18.dp,
    pressedScale: Float = 0.968f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) {
        return@composed this.spotifyPressClickable(pressedScale = pressedScale, enabled = enabled, onClick = onClick)
    }

    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f),
        label = "lg_press_scale"
    )
    val pressSheen by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 80 else 220),
        label = "lg_press_sheen"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (pressSheen > 0.01f && size.width > 2f && size.height > 2f) {
                val crPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.09f * pressSheen),
                    cornerRadius = CornerRadius(crPx, crPx)
                )
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            onClick()
        }
}

// =====================================================================
// 5. AIRY LUMINOUS TRANSLUCENT LIQUID GLASS SURFACES (ZERO GRAY BOXES!)
// =====================================================================

fun Modifier.liquidGlassCard(
    cornerRadius: Dp = 18.dp,
    tintColor: Color = Color.White,
    tintStrength: Float = 0.07f,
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

            // Airy translucent luminous wash so the deep atmospheric aura shines smoothly THROUGH every card!
            val isNeutralTint = tintColor == Color.White || tintColor == Color(0xFF161A23) || tintColor == Color(0xFF141821)
            val topWashAlpha = (0.115f - transp * 0.035f).coerceIn(0.065f, 0.13f)
            val botWashAlpha = (0.055f - transp * 0.015f).coerceIn(0.032f, 0.07f)

            if (isNeutralTint) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = topWashAlpha),
                        0.55f to Color(0xFFDCEBFF).copy(alpha = (topWashAlpha + botWashAlpha) * 0.45f),
                        1f to Color.White.copy(alpha = botWashAlpha)
                    ),
                    cornerRadius = corner
                )
            } else {
                val safeStrength = tintStrength.coerceIn(0.12f, 0.55f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(tintColor, Color.White, 0.16f).copy(alpha = (safeStrength * 0.52f).coerceIn(0.12f, 0.36f)),
                        1f to tintColor.copy(alpha = (safeStrength * 0.34f).coerceIn(0.08f, 0.26f))
                    ),
                    cornerRadius = corner
                )
            }

            if (activeGlow) {
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to lg.resolvedAccent.copy(alpha = 0.24f),
                        0.72f to lg.resolvedAccent.copy(alpha = 0.05f),
                        1f to Color.Transparent,
                        center = Offset(w * (0.5f + tx * 0.22f), h * 0.20f),
                        radius = maxOf(w, h) * 0.82f
                    ),
                    cornerRadius = corner
                )
            }

            drawContent()

            // Whisper-thin directional top-catch glass specular edge (0.6dp — never looks like a harsh border!)
            val inset = 0.35.dp.toPx()
            val topEdgeAlpha = (0.19f * gloss).coerceIn(0.09f, 0.30f)
            val botEdgeAlpha = (0.04f * gloss).coerceIn(0.015f, 0.08f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topEdgeAlpha),
                        Color.White.copy(alpha = topEdgeAlpha * 0.18f),
                        Color.White.copy(alpha = botEdgeAlpha)
                    ),
                    start = Offset(w * (0.5f + tx * 0.42f), 0f),
                    end = Offset(w * (0.5f - tx * 0.42f), h * (1f - ty * 0.12f))
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 0.60.dp.toPx())
            )
        }
}

fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 20.dp,
    tintColor: Color = Color(0xFF182030),
    tintStrength: Float = 0.28f,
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
            val rawLx = tx * 1.10f
            val rawLy = ty * 0.85f - 0.65f
            val lLen = sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
            val lDirX = rawLx / lLen
            val lDirY = rawLy / lLen

            val transp = lg.glassTransparency.coerceIn(0.25f, 0.85f)
            val gloss = (lg.specularGlossIntensity * rimBoost).coerceIn(0.20f, 1.35f)
            val glint = (lg.opticalGlintIntensity * rimBoost).coerceIn(0f, 1.30f)

            // Clean translucent crystal body with airy luminous sheen
            val bodyBaseAlpha = ((0.56f - transp * 0.30f) + tintStrength * 0.22f).coerceIn(0.20f, 0.68f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(tintColor, Color.White, 0.18f).copy(alpha = (bodyBaseAlpha + 0.08f).coerceAtMost(0.76f)),
                        tintColor.copy(alpha = bodyBaseAlpha),
                        lerp(tintColor, Color(0xFF070A12), 0.25f).copy(alpha = (bodyBaseAlpha + 0.04f).coerceAtMost(0.76f))
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.40f), 0f),
                    end = Offset(w * (0.5f - lDirX * 0.40f), h)
                ),
                cornerRadius = corner
            )

            if (!lg.isLightweight && (activeGlow || glint > 0.20f)) {
                val causticX = (w * (0.5f - lDirX * 0.30f)).coerceIn(0f, w)
                val causticY = (h * (0.5f - lDirY * 0.28f)).coerceIn(0f, h)
                val poolColor = if (activeGlow) lg.resolvedAccent else Color(0xFFB4EAFF)
                val poolAlpha = if (activeGlow) 0.22f else (0.055f * glint).coerceAtMost(0.09f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to poolColor.copy(alpha = poolAlpha),
                        0.68f to poolColor.copy(alpha = poolAlpha * 0.18f),
                        1f to Color.Transparent,
                        center = Offset(causticX, causticY),
                        radius = maxOf(w, h) * 0.72f
                    ),
                    cornerRadius = corner
                )
            }

            drawContent()

            val inset = 0.45.dp.toPx()
            val strokeTopLeft = Offset(inset, inset)
            val strokeSize = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f))
            val rimAlpha = (0.24f * gloss).coerceIn(0.10f, 0.38f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.16f),
                        Color(0xFFC8EFFF).copy(alpha = rimAlpha * 0.40f)
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.48f), h * (0.5f + lDirY * 0.50f)),
                    end = Offset(w * (0.5f - lDirX * 0.48f), h * (0.5f - lDirY * 0.50f))
                ),
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = corner,
                style = Stroke(width = 0.75.dp.toPx())
            )

            if (!lg.isLightweight && glint > 0.10f) {
                val hotX = (w * 0.5f + lDirX * (w * 0.46f)).coerceIn(0f, w)
                val hotY = (h * 0.5f + lDirY * (h * 0.50f)).coerceIn(0f, h)
                val hotRadius = (minOf(w, h) * 0.88f).coerceIn(22.dp.toPx(), 105.dp.toPx())
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = (0.46f * glint).coerceAtMost(0.65f)),
                        0.42f to Color(0xFFE4F8FF).copy(alpha = (0.14f * glint).coerceAtMost(0.22f)),
                        1f to Color.Transparent,
                        center = Offset(hotX, hotY),
                        radius = hotRadius
                    ),
                    topLeft = strokeTopLeft,
                    size = strokeSize,
                    cornerRadius = corner,
                    style = Stroke(width = 0.90.dp.toPx())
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
    if (selected) {
        this.liquidGlassSurface(
            cornerRadius = cornerRadius,
            tintColor = lerp(effAccent, Color(0xFF142234), 0.34f),
            tintStrength = 0.65f,
            rimBoost = 1.08f,
            activeGlow = true
        )
    } else {
        this.liquidGlassCard(
            cornerRadius = cornerRadius,
            tintColor = Color.White,
            tintStrength = 0.08f,
            activeGlow = false
        )
    }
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
                0f to Color.White.copy(alpha = (0.26f * gloss).coerceAtMost(0.42f)),
                0.08f to Color(0xFFA8EEFF).copy(alpha = (0.09f * gloss).coerceAtMost(0.16f)),
                0.18f to Color.Transparent
            ),
            topLeft = Offset(inset, inset),
            size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
            cornerRadius = corner,
            style = Stroke(width = 0.90.dp.toPx())
        )
        if (!lg.isLightweight) {
            val hotX = (w * (0.5f + tx * 0.36f)).coerceIn(24.dp.toPx(), (w - 24.dp.toPx()).coerceAtLeast(24.dp.toPx()))
            drawRoundRect(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = (0.48f * gloss).coerceAtMost(0.68f)),
                    0.45f to Color(0xFFD8F6FF).copy(alpha = 0.14f),
                    1f to Color.Transparent,
                    center = Offset(hotX, 1.5.dp.toPx()),
                    radius = w * 0.28f
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 1.05.dp.toPx())
            )
        }
    }
}

@Composable
fun LiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconTint: Color = SpotifyWhite
) {
    val lg = LocalLiquidGlass.current
    Box(
        modifier = modifier
            .size(size)
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(cornerRadius = 50.dp)
                        .liquidGlassClickable(cornerRadius = 50.dp, pressedScale = 0.92f, onClick = onClick)
                } else {
                    Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onClick)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = iconTint, modifier = Modifier.size(21.dp))
    }
}

// =====================================================================
// 6. SILKY BUG-FREE SLIDING LIQUID GLASS SEGMENTED PILL BAR
//    (RTL & LTR Safe, Auto-Scrolls to Active Pill, Zero Race Conditions!)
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
    val scrollState = rememberScrollState()
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() } // index -> (leftX, width)

    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val targetBounds = itemBounds[selectedIndex]
    val hasBounds = targetBounds != null && targetBounds.second > 2f

    var hasSnappedInitial by remember { mutableStateOf(false) }
    LaunchedEffect(hasBounds) {
        if (hasBounds && !hasSnappedInitial) {
            hasSnappedInitial = true
        }
    }

    // Smooth auto-scroll so partially hidden pills glide cleanly into view when selected
    LaunchedEffect(selectedIndex, targetBounds, viewportWidthPx) {
        val (bx, bw) = targetBounds ?: return@LaunchedEffect
        if (viewportWidthPx > 0) {
            val desiredScroll = (bx + bw / 2f - viewportWidthPx / 2f)
                .roundToInt()
                .coerceIn(0, scrollState.maxValue)
            if (abs(scrollState.value - desiredScroll) > 12) {
                scrollState.animateScrollTo(desiredScroll, tween(260))
            }
        }
    }

    val animLeft by animateFloatAsState(
        targetValue = targetBounds?.first ?: 0f,
        animationSpec = if (!hasSnappedInitial) tween(0) else spring(dampingRatio = 0.78f, stiffness = 460f),
        label = "lg_seg_left"
    )
    val animWidth by animateFloatAsState(
        targetValue = targetBounds?.second ?: 0f,
        animationSpec = if (!hasSnappedInitial) tween(0) else spring(dampingRatio = 0.80f, stiffness = 460f),
        label = "lg_seg_width"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.065f))
            .drawWithContent {
                drawContent()
                val cr = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.16f),
                        1f to Color.White.copy(alpha = 0.05f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = 0.6.dp.toPx())
                )
            }
            .onSizeChanged { viewportWidthPx = it.width }
            .horizontalScroll(scrollState)
            .padding(3.dp)
    ) {
        Box(modifier = Modifier.wrapContentWidth()) {
            // Sliding luminous liquid glass droplet behind the active tab
            if (hasBounds && animWidth > 4f) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val h = size.height
                    val w = animWidth.coerceIn(8f, size.width)
                    val left = animLeft.coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                    val cr = CornerRadius(h / 2f, h / 2f)
                    val tx = lg.tiltX.coerceIn(-1f, 1f)
                    val accent = lg.resolvedAccent

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to lerp(accent, Color.White, 0.35f).copy(alpha = 0.34f),
                            0.55f to accent.copy(alpha = 0.22f),
                            1f to accent.copy(alpha = 0.14f)
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(w, h),
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.52f),
                                accent.copy(alpha = 0.30f),
                                Color.White.copy(alpha = 0.12f)
                            ),
                            start = Offset(left + w * (0.5f + tx * 0.42f), 0f),
                            end = Offset(left + w * (0.5f - tx * 0.42f), h)
                        ),
                        topLeft = Offset(left + 0.45.dp.toPx(), 0.45.dp.toPx()),
                        size = Size((w - 0.9.dp.toPx()).coerceAtLeast(1f), (h - 0.9.dp.toPx()).coerceAtLeast(1f)),
                        cornerRadius = cr,
                        style = Stroke(width = 0.85.dp.toPx())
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
                        targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.66f),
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
                            .padding(horizontal = 13.dp, vertical = 6.5.dp),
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
        // 1. Live Interactive Optical Preview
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
                            0f to Color(0xFF5B6BFF).copy(alpha = 0.42f),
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
                                text = if (supportsAgsl) "AGSL GPU • 3D Tilt" else "3D Optical Glass",
                                color = previewState.resolvedAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    LiquidGlassSegmentedBar(
                        items = previewTabs,
                        selectedItem = selectedPreviewTab,
                        labelFor = { it },
                        onSelect = { selectedPreviewTab = it },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                cornerRadius = 18.dp,
                                tintColor = Color(0xFF161E2E),
                                tintStrength = 0.36f,
                                rimBoost = 1.05f,
                                activeGlow = true
                            )
                            .liquidGlassClickable(cornerRadius = 18.dp) { }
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
                                text = str.t("שקיפות צלולה • השתקפות • עיוות עדשה", "Luminous Glass • Reflection • Lens Refraction"),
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
                    "בחר בין העיצוב הרגיל לבין מצב הזכוכית הנוזלית — ממשק שקוף, פלטת צבעים אחידה ואנימציות חלקות.",
                    "Switch between Classic mode and full Liquid Glass mode — luminous translucent surfaces, unified palette & fluid motion."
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
                                    tintColor = if (sel) activeUiAccent else Color.White,
                                    tintStrength = if (sel) 0.34f else 0.06f,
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
