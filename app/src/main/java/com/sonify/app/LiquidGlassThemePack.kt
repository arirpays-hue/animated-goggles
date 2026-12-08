@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// =====================================================================
// 1. DESIGN MODE ENUM, PREFERENCES & PERSISTENT STORE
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
        descHe = "ממשק זכוכית שקוף וחי עם השתקפות, עיוות אופטי, הברקה ונצנוץ לפי זווית",
        descEn = "Refractive translucent glass UI with reflection, optical distortion, gloss & tilt sheen"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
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
    val refractionIntensity: Float = 0.92f,
    val specularGlossIntensity: Float = 0.92f,
    val opticalGlintIntensity: Float = 0.85f,
    val glassTransparency: Float = 0.58f,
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
            val loadedPrefs = LiquidGlassDesignPrefs(
                designMode = parsedMode,
                refractionIntensity = p.getFloat("refraction_intensity", 0.92f).coerceIn(0.25f, 1.40f),
                specularGlossIntensity = p.getFloat("specular_gloss", 0.92f).coerceIn(0.20f, 1.40f),
                opticalGlintIntensity = p.getFloat("optical_glint", 0.85f).coerceIn(0f, 1.35f),
                glassTransparency = p.getFloat("glass_transparency", 0.58f).coerceIn(0.25f, 0.85f),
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
                    refractionIntensity = 1.05f,
                    specularGlossIntensity = 1.05f,
                    opticalGlintIntensity = 0.95f,
                    glassTransparency = 0.72f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.OBSIDIAN -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    refractionIntensity = 0.80f,
                    specularGlossIntensity = 0.82f,
                    opticalGlintIntensity = 0.65f,
                    glassTransparency = 0.38f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.VIVID_PRISM -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    refractionIntensity = 1.35f,
                    specularGlossIntensity = 1.25f,
                    opticalGlintIntensity = 1.20f,
                    glassTransparency = 0.66f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.SUBTLE_LIGHT -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    refractionIntensity = 0.52f,
                    specularGlossIntensity = 0.58f,
                    opticalGlintIntensity = 0.42f,
                    glassTransparency = 0.48f,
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
// 2. LIVE RUNTIME OPTICAL STATE (Zero-Recomposition Draw-Phase Reads!)
// =====================================================================

class LiquidGlassRuntimeState {
    var isActive by mutableStateOf(false)
    var isLightweight by mutableStateOf(false)
    var tiltX by mutableFloatStateOf(0f)
    var tiltY by mutableFloatStateOf(0f)
    var accentColor by mutableStateOf(SpotifyGreen)
    var refractionIntensity by mutableFloatStateOf(0.92f)
    var specularGlossIntensity by mutableFloatStateOf(0.92f)
    var opticalGlintIntensity by mutableFloatStateOf(0.85f)
    var glassTransparency by mutableFloatStateOf(0.58f)
    var ambientAuraEnabled by mutableStateOf(true)
}

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassRuntimeState() }

fun liquidGlassSheetContainerColor(lg: LiquidGlassRuntimeState): Color {
    return if (lg.isActive) {
        Color(0xFF10131A).copy(alpha = (0.94f - lg.glassTransparency * 0.14f).coerceIn(0.80f, 0.94f))
    } else {
        SpotifyDarkSurface
    }
}

// =====================================================================
// 3. LIVING AMBIENT LIGHT BACKDROP (Gives Glass Real Color to Refract!)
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

    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(750),
        label = "lg_backdrop_accent"
    )
    val driftPhase = if (!lg.isLightweight && lg.ambientAuraEnabled) {
        val infinite = rememberInfiniteTransition(label = "lg_aura_drift")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18_000, easing = LinearEasing),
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
        // Deep obsidian crystal base
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF0A0D13),
                0.48f to Color(0xFF07090E),
                1f to Color(0xFF05070B)
            )
        )

        if (!lg.ambientAuraEnabled) return@Canvas

        val tx = lg.tiltX.coerceIn(-1f, 1f)
        val ty = lg.tiltY.coerceIn(-1f, 1f)
        val parallaxX = tx * (w * 0.08f)
        val parallaxY = ty * (h * 0.045f)
        val auraBoost = (0.72f + lg.glassTransparency * 0.45f).coerceIn(0.6f, 1.15f)

        // Orb 1: Top dynamic album-accent aura
        val orb1Center = Offset(
            x = w * (0.24f + 0.08f * cos(driftPhase)) + parallaxX,
            y = h * (0.14f + 0.04f * sin(driftPhase)) + parallaxY
        )
        drawCircle(
            brush = Brush.radialGradient(
                0f to animatedAccent.copy(alpha = (0.34f * auraBoost).coerceAtMost(0.46f)),
                0.52f to animatedAccent.copy(alpha = 0.12f * auraBoost),
                1f to Color.Transparent,
                center = orb1Center,
                radius = w * 0.82f
            ),
            radius = w * 0.82f,
            center = orb1Center
        )

        // Orb 2: Mid-right ice-cyan optical pool
        val orb2Center = Offset(
            x = w * (0.84f - 0.07f * sin(driftPhase)) - parallaxX * 0.75f,
            y = h * (0.44f + 0.06f * cos(driftPhase)) + parallaxY * 0.65f
        )
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color(0xFF38D4FF).copy(alpha = (0.20f * auraBoost).coerceAtMost(0.28f)),
                0.55f to Color(0xFF1A6FA8).copy(alpha = 0.08f * auraBoost),
                1f to Color.Transparent,
                center = orb2Center,
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = orb2Center
        )

        // Orb 3: Lower-left indigo-violet prism bloom (feeds right beneath the bottom glass dock & mini-player!)
        val orb3Center = Offset(
            x = w * (0.30f + 0.10f * sin(driftPhase + 1.4f)) + parallaxX * 0.85f,
            y = h * (0.86f - 0.04f * cos(driftPhase + 1.0f)) - parallaxY * 0.75f
        )
        val lowerTint = lerp(Color(0xFF7B5CFF), animatedAccent, 0.35f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to lowerTint.copy(alpha = (0.26f * auraBoost).coerceAtMost(0.36f)),
                0.55f to Color(0xFF281F5A).copy(alpha = 0.10f * auraBoost),
                1f to Color.Transparent,
                center = orb3Center,
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = orb3Center
        )
    }
}

// =====================================================================
// 4. OPTICAL LIQUID GLASS SURFACE & PILL MODIFIERS
//    (Curved Fresnel Reflection + Chromatic Refraction Bevel +
//     Angle-Driven Specular Gloss + Internal Caustic Glint!)
// =====================================================================

fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 18.dp,
    tintColor: Color = Color(0xFF1C202B),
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
            val refr = lg.refractionIntensity.coerceIn(0.25f, 1.40f)
            val gloss = (lg.specularGlossIntensity * rimBoost).coerceIn(0.20f, 1.55f)
            val glint = (lg.opticalGlintIntensity * rimBoost).coerceIn(0f, 1.50f)

            // 1. Frosted Translucent Glass Body (crystal clear when glassTransparency is high)
            val bodyBaseAlpha = ((0.64f - transp * 0.44f) + tintStrength * 0.24f).coerceIn(0.16f, 0.72f)
            val topLightAlpha = (0.14f + 0.08f * gloss).coerceAtMost(0.32f)
            val botLightAlpha = (0.06f + 0.05f * gloss).coerceAtMost(0.20f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(tintColor, Color.White, 0.24f).copy(alpha = (bodyBaseAlpha + topLightAlpha * 0.45f).coerceAtMost(0.84f)),
                        tintColor.copy(alpha = bodyBaseAlpha),
                        lerp(tintColor, Color(0xFF0A0D14), 0.35f).copy(alpha = (bodyBaseAlpha + botLightAlpha * 0.4f).coerceAtMost(0.86f))
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.45f), 0f),
                    end = Offset(w * (0.5f - lDirX * 0.45f), h)
                ),
                cornerRadius = corner
            )

            // 2. Internal Caustic Pool & Active Crystal Glow (shifts smoothly with phone angle!)
            if (!lg.isLightweight && (glint > 0.05f || activeGlow)) {
                val causticX = (w * (0.5f - lDirX * 0.34f)).coerceIn(0f, w)
                val causticY = (h * (0.5f - lDirY * 0.34f)).coerceIn(0f, h)
                val causticColor = if (activeGlow) lg.accentColor else Color(0xFF9CEEFF)
                val causticAlpha = ((if (activeGlow) 0.24f else 0.10f) * (0.6f + 0.4f * glint)).coerceAtMost(0.34f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to causticColor.copy(alpha = causticAlpha),
                        0.6f to causticColor.copy(alpha = causticAlpha * 0.25f),
                        1f to Color.Transparent,
                        center = Offset(causticX, causticY),
                        radius = maxOf(w, h) * 0.72f
                    ),
                    cornerRadius = corner
                )
            }

            // 3. Diagonal Optical Refraction Sweep across glass face (reacts to angle)
            if (!lg.isLightweight && gloss > 0.15f) {
                val sheenCenterX = w * (0.5f + tx * 0.38f)
                val sheenHalf = maxOf(w * 0.28f, 44.dp.toPx())
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = (0.055f * gloss).coerceAtMost(0.11f)),
                            Color.Transparent
                        ),
                        start = Offset(sheenCenterX - sheenHalf, 0f),
                        end = Offset(sheenCenterX + sheenHalf, h)
                    ),
                    cornerRadius = corner
                )
            }

            // Draw actual composable content cleanly on top of the frosted crystal body
            drawContent()

            // 4. Chromatic Edge Refraction Bevel (Subtle Cyan & Violet dispersion along curved edges)
            val inset = 0.6.dp.toPx()
            val strokeTopLeft = Offset(inset, inset)
            val strokeSize = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f))
            if (!lg.isLightweight && refr > 0.30f) {
                val prismAlpha = (0.19f * refr).coerceIn(0.06f, 0.32f)
                val dispShift = (0.85.dp.toPx() * refr).coerceAtMost(1.8.dp.toPx())
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF7BEBFF).copy(alpha = prismAlpha),
                            Color.Transparent,
                            Color(0xFFD0A8FF).copy(alpha = prismAlpha * 0.90f)
                        ),
                        start = Offset(w * (0.5f + lDirX * 0.5f), h * (0.5f + lDirY * 0.5f)),
                        end = Offset(w * (0.5f - lDirX * 0.5f), h * (0.5f - lDirY * 0.5f))
                    ),
                    topLeft = Offset(inset + lDirX * dispShift * 0.4f, inset),
                    size = strokeSize,
                    cornerRadius = corner,
                    style = Stroke(width = 1.1.dp.toPx())
                )
            }

            // 5. Continuous 360° Curved Fresnel Glass Rim
            val rimTopAlpha = (0.34f * gloss).coerceIn(0.12f, 0.62f)
            val rimBotAlpha = (0.14f * gloss).coerceIn(0.05f, 0.28f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimTopAlpha),
                        Color.White.copy(alpha = rimTopAlpha * 0.16f),
                        Color(0xFFCDEEFF).copy(alpha = rimBotAlpha)
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.50f), h * (0.5f + lDirY * 0.55f)),
                    end = Offset(w * (0.5f - lDirX * 0.50f), h * (0.5f - lDirY * 0.55f))
                ),
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = corner,
                style = Stroke(width = 0.95.dp.toPx())
            )

            // 6. Curved Optical Specular Glint Arc + Opposite Internal Bounce (Zero artificial stars!)
            if (!lg.isLightweight && glint > 0.05f) {
                val hotX = (w * 0.5f + lDirX * (w * 0.46f)).coerceIn(0f, w)
                val hotY = (h * 0.5f + lDirY * (h * 0.50f)).coerceIn(0f, h)
                val hotRadius = (minOf(w, h) * 0.95f).coerceIn(28.dp.toPx(), 130.dp.toPx())
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = (0.68f * glint).coerceAtMost(0.92f)),
                        0.36f to Color(0xFFE6FAFF).copy(alpha = (0.26f * glint).coerceAtMost(0.42f)),
                        1f to Color.Transparent,
                        center = Offset(hotX, hotY),
                        radius = hotRadius
                    ),
                    topLeft = strokeTopLeft,
                    size = strokeSize,
                    cornerRadius = corner,
                    style = Stroke(width = 1.25.dp.toPx())
                )

                val oppX = (w * 0.5f - lDirX * (w * 0.46f)).coerceIn(0f, w)
                val oppY = (h * 0.5f - lDirY * (h * 0.50f)).coerceIn(0f, h)
                val oppRadius = (minOf(w, h) * 0.78f).coerceIn(22.dp.toPx(), 105.dp.toPx())
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color(0xFFE4DAFF).copy(alpha = (0.28f * glint).coerceAtMost(0.45f)),
                        0.45f to Color(0xFFB2F0FF).copy(alpha = (0.12f * glint).coerceAtMost(0.22f)),
                        1f to Color.Transparent,
                        center = Offset(oppX, oppY),
                        radius = oppRadius
                    ),
                    topLeft = strokeTopLeft,
                    size = strokeSize,
                    cornerRadius = corner,
                    style = Stroke(width = 1.05.dp.toPx())
                )
            }
        }
}

fun Modifier.liquidGlassPill(
    selected: Boolean = false,
    accentColor: Color = SpotifyGreen,
    cornerRadius: Dp = 50.dp
): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive) return@composed this

    this.liquidGlassSurface(
        cornerRadius = cornerRadius,
        tintColor = if (selected) lerp(accentColor, Color(0xFF143822), 0.35f) else Color(0xFF202532),
        tintStrength = if (selected) 0.72f else 0.30f,
        rimBoost = if (selected) 1.20f else 0.92f,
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
        val glint = lg.opticalGlintIntensity.coerceIn(0f, 1.35f)
        val crPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
        val corner = CornerRadius(crPx, crPx)
        val inset = 0.6.dp.toPx()

        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = (0.40f * gloss).coerceAtMost(0.68f)),
                0.08f to Color(0xFFA8EEFF).copy(alpha = (0.14f * gloss).coerceAtMost(0.28f)),
                0.22f to Color.Transparent
            ),
            topLeft = Offset(inset, inset),
            size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
            cornerRadius = corner,
            style = Stroke(width = 1.15.dp.toPx())
        )
        if (!lg.isLightweight && glint > 0.05f) {
            val hotX = (w * (0.5f + tx * 0.36f)).coerceIn(24.dp.toPx(), (w - 24.dp.toPx()).coerceAtLeast(24.dp.toPx()))
            drawRoundRect(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = (0.72f * glint).coerceAtMost(0.95f)),
                    0.45f to Color(0xFFD8F6FF).copy(alpha = (0.22f * glint).coerceAtMost(0.36f)),
                    1f to Color.Transparent,
                    center = Offset(hotX, 2.dp.toPx()),
                    radius = w * 0.32f
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 1.4.dp.toPx())
            )
        }
    }
}

// =====================================================================
// 5. DEDICATED LIQUID GLASS DESIGN MODE SETTINGS PAGE & LIVE PREVIEW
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Interactive Live Optical Glass Preview Card (Reacts live to phone tilt & sliders!)
        val previewState = remember { LiquidGlassRuntimeState() }
        SideEffect {
            previewState.isActive = true
            previewState.isLightweight = false
            previewState.tiltX = lgRuntime.tiltX
            previewState.tiltY = lgRuntime.tiltY
            previewState.accentColor = Color(state.dynamicAccentColor)
            previewState.refractionIntensity = lgPrefs.refractionIntensity
            previewState.specularGlossIntensity = lgPrefs.specularGlossIntensity
            previewState.opticalGlintIntensity = lgPrefs.opticalGlintIntensity
            previewState.glassTransparency = lgPrefs.glassTransparency
            previewState.ambientAuraEnabled = lgPrefs.ambientAuraBackdropEnabled
        }

        CompositionLocalProvider(LocalLiquidGlass provides previewState) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(178.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
                // Vibrant floating color ribbons behind the preview glass so user sees transparency & sheen immediately
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tx = previewState.tiltX
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to SpotifyGreen.copy(alpha = 0.55f),
                            1f to Color.Transparent,
                            center = Offset(size.width * (0.22f + tx * 0.14f), size.height * 0.35f),
                            radius = size.height * 0.72f
                        ),
                        radius = size.height * 0.72f,
                        center = Offset(size.width * (0.22f + tx * 0.14f), size.height * 0.35f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color(0xFF47C8FF).copy(alpha = 0.48f),
                            1f to Color.Transparent,
                            center = Offset(size.width * (0.78f - tx * 0.14f), size.height * 0.65f),
                            radius = size.height * 0.68f
                        ),
                        radius = size.height * 0.68f,
                        center = Offset(size.width * (0.78f - tx * 0.14f), size.height * 0.65f)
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
                                .liquidGlassPill(selected = isGlassOn, accentColor = SpotifyGreen)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isGlassOn) str.t("זכוכית נוזלית פעילה", "Liquid Glass Active")
                                else str.t("תצוגה מקדימה חיה", "Live Optical Preview"),
                                color = SpotifyWhite,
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
                                color = Color(0xFFA8F2FF),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Mini refractive glass player mockup
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                cornerRadius = 18.dp,
                                tintColor = Color(state.dynamicAccentColor),
                                tintStrength = 0.30f,
                                rimBoost = 1.15f,
                                activeGlow = true
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(SpotifyGreen, Color(0xFF00B4D8), Color(0xFF7B5CFF))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.currentTrack?.title ?: str.t("הטה את הטלפון לראות הברקה", "Tilt phone to see specular sheen"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = str.t("השתקפות • עיוות עדשה • נצנוץ אופטי", "Reflection • Lens Refraction • Optical Glint"),
                                color = SpotifyWhite.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .liquidGlassPill(selected = true, accentColor = SpotifyGreen),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }

        // 2. Main Design Mode Selector Card (Classic vs Liquid Glass)
        val cardMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassSurface(cornerRadius = 18.dp)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
        }
        Column(modifier = cardMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                Text(
                    str.t("מצב עיצוב כללי של האפליקציה", "App-Wide Design Mode"),
                    color = SpotifyGreen,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp
                )
            }
            Text(
                str.t(
                    "בחר בין העיצוב הרגיל לבין מצב הזכוכית הנוזלית המלא — מעצב מחדש את מסך הבית, החיפוש, הספרייה, הנגן, התפריטים וההגדרות.",
                    "Switch between Classic mode and full Liquid Glass mode — restyles Home, Search, Library, Now Playing, Menus & Settings."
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
                                Modifier.liquidGlassSurface(
                                    cornerRadius = 14.dp,
                                    tintColor = if (sel) Color(0xFF143D26) else Color(0xFF1A1E28),
                                    tintStrength = if (sel) 0.65f else 0.25f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                            }
                        )
                        .clickable {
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
                        colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen)
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            mode.label(isEn),
                            color = if (sel) SpotifyGreen else SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                        Text(mode.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp, lineHeight = 15.sp)
                    }
                }
            }
        }

        // 3. One-Tap Glass Presets & Optical Engine Tuning
        val tuningMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassSurface(cornerRadius = 18.dp)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
        }
        Column(modifier = tuningMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                str.t("כוונון אופטיקה, עיוות, הברקה והשתקפות", "Optical Refraction, Gloss & Reflection Tuning"),
                color = SpotifyGreen,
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
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp)) },
                        label = { Text(preset.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Slider 1: Refraction & Lens Distortion
            LiquidGlassSliderRow(
                title = str.t("עיוות עדשה ושבירת אור פריזמטית", "Lens Distortion & Chromatic Refraction"),
                valueText = "${(lgPrefs.refractionIntensity * 100f).toInt()}%",
                value = lgPrefs.refractionIntensity,
                range = 0.25f..1.40f
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(refractionIntensity = v) } }

            // Slider 2: Specular Gloss & Reflection
            LiquidGlassSliderRow(
                title = str.t("הברקה והשתקפות שפת הזכוכית", "Specular Gloss & Glass Rim Reflection"),
                valueText = "${(lgPrefs.specularGlossIntensity * 100f).toInt()}%",
                value = lgPrefs.specularGlossIntensity,
                range = 0.20f..1.40f
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(specularGlossIntensity = v) } }

            // Slider 3: Optical Glint & Internal Caustics
            LiquidGlassSliderRow(
                title = str.t("ניצנוץ אופטי והחזר אור פנימי", "Optical Glint & Internal Caustics"),
                valueText = "${(lgPrefs.opticalGlintIntensity * 100f).toInt()}%",
                value = lgPrefs.opticalGlintIntensity,
                range = 0f..1.35f
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(opticalGlintIntensity = v) } }

            // Slider 4: Transparency / Crystal Clarity
            LiquidGlassSliderRow(
                title = str.t("שקיפות קריסטלית (מעושן ↔ צלול)", "Crystal Clarity (Smoked ↔ Clear)"),
                valueText = "${(lgPrefs.glassTransparency * 100f).toInt()}%",
                value = lgPrefs.glassTransparency,
                range = 0.25f..0.85f
            ) { v -> LiquidGlassDesignStore.update(context) { it.copy(glassTransparency = v) } }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Toggle 1: Hardware Tilt Sensor
            LiquidGlassToggleRow(
                title = str.t("השתקפות והברקה לפי זווית הטלפון", "3D Tilt-Reactive Reflection & Sheen"),
                subtitle = str.t("משתמש בחיישן ההטיה כדי להזיז את האור וההשתקפות בזמן אמת", "Uses device tilt sensor to sweep light & reflections live"),
                checked = lgPrefs.tiltReactivityEnabled
            ) { on -> LiquidGlassDesignStore.update(context) { it.copy(tiltReactivityEnabled = on) } }

            // Toggle 2: Living Ambient Aura Backdrop
            LiquidGlassToggleRow(
                title = str.t("רקע הילה דינמי מתחת לזכוכית", "Living Ambient Aura Behind Glass"),
                subtitle = str.t("מאיר בעדינות את צבע השיר מתחת לכרטיסי הזכוכית לעומק מירבי", "Softly glows track colors behind glass surfaces for rich depth"),
                checked = lgPrefs.ambientAuraBackdropEnabled
            ) { on -> LiquidGlassDesignStore.update(context) { it.copy(ambientAuraBackdropEnabled = on) } }

            // Toggle 3: Auto Lightweight on Weak Devices
            LiquidGlassToggleRow(
                title = str.t("התאמה אוטומטית למכשירים חלשים", "Auto-Optimize on Weak Devices"),
                subtitle = if (turboPolicy.isLowEndActive) {
                    str.t("מצב טורבו פעיל — מפעיל זכוכית קלילה לשמירה על מהירות", "Low-End Turbo active — lightweight glass enabled for speed")
                } else {
                    str.t("עובר אוטומטית לגרסה קלילה במכשירים חלשים או חיסכון סוללה", "Automatically simplifies shaders on weak or battery-saving devices")
                },
                checked = lgPrefs.autoLightOnWeakDevice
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
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(valueText, color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
        )
    }
}

@Composable
private fun LiquidGlassToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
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
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
        )
    }
}
