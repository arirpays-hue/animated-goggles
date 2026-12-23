@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.view.Surface
import android.view.WindowManager
import java.io.File
import java.util.Locale
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// =====================================================================
// 1. DESIGN MODE ENUM, BESPOKE LIQUID GLASS PALETTES & PERSISTENT STORE
// =====================================================================

enum class AppDesignMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    CLASSIC(
        labelHe = "סגנון רגיל (קלאסי)",
        labelEn = "Classic (Regular)",
        descHe = "הממשק הכהה והמוכר של OmniBeat",
        descEn = "The classic dark OmniBeat interface"
    ),
    LIQUID_GLASS(
        labelHe = "זכוכית נוזלית (Liquid Glass)",
        labelEn = "Liquid Glass",
        descHe = "ממשק זכוכית מרחף וייחודי עם פלטת Aurora חדשה, מסגרות קריסטל ואנימציות נוזליות מלאות",
        descEn = "Signature floating spatial glass UI with Aurora palette, crystal frames & fluid physics"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

enum class LiquidGlassColorTheme(val labelHe: String, val labelEn: String, val swatchHex: Long, val secondaryHex: Long) {
    CRYSTAL_AQUA("אורורה ספיר", "Aurora Sapphire", 0xFF38C6FFL, 0xFF8B7AFFL),
    DYNAMIC_ALBUM("פריזמה לפי השיר", "Album Prism", 0xFF7B9CFFL, 0xFFC084FCL),
    PLATINUM_FROST("כסף קריסטלי", "Liquid Silver", 0xFFC7E0F8L, 0xFF7C94C0L),
    EMERALD_GLASS("אורורה מנטה", "Aurora Mint", 0xFF2FA9F5L, 0xFF38BDF8L);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class LiquidGlassPreset(val labelHe: String, val labelEn: String) {
    CRYSTAL("אורורה צלולה", "Clear Aurora"),
    OBSIDIAN("זכוכית כסופה", "Liquid Silver"),
    VIVID_PRISM("פריזמה חיה", "Vivid Prism"),
    SUBTLE_LIGHT("עדין וחסכוני", "Subtle & Light");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class BottomNavGlassPreset(val labelHe: String, val labelEn: String) {
    IOS_CRYSTAL("iOS 26 קריסטל", "iOS 26 Crystal"),
    WATER_DROPLET("טיפת מים צלולה", "Pure Water Drop"),
    FROSTED_SAPPHIRE("ספיר חלבי", "Frosted Sapphire"),
    PRISM_CINEMA("פריזמה קולנועית", "Prism Cinema");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class LiquidGlassDesignPrefs(
    val designMode: AppDesignMode = AppDesignMode.CLASSIC,
    val colorTheme: LiquidGlassColorTheme = LiquidGlassColorTheme.CRYSTAL_AQUA,
    val refractionIntensity: Float = 0.98f,
    val specularGlossIntensity: Float = 0.95f,
    val opticalGlintIntensity: Float = 0.88f,
    val glassTransparency: Float = 0.58f,
    val tiltReactivityEnabled: Boolean = true,
    val allElementsTiltReactivityEnabled: Boolean = true,
    val ambientAuraBackdropEnabled: Boolean = true,
    val autoLightOnWeakDevice: Boolean = true,
    // Dedicated Photorealistic Bottom Navigation Bar Optical Sliders
    val dockBlurStrength: Float = 0.68f,
    val dockRefractionIntensity: Float = 1.12f,
    val dockChromaticDispersion: Float = 0.88f,
    val dockLensMagnification: Float = 0.85f,
    val dockReflectionIntensity: Float = 1.08f,
    val dockRimBrightness: Float = 1.00f,
    val dockBevelThickness: Float = 1.00f,
    val dockTransparency: Float = 0.68f,
    val dockElevationShadow: Float = 0.88f,
    val dockShimmerSpeed: Float = 0.62f,
    val dockTiltSensitivity: Float = 1.10f,
    val dockCornerRoundness: Float = 1.00f,
    val dockHorizontalMarginDp: Float = 12f,
    val dockLensPhysicsBounce: Float = 1.00f,
    val dockOrientationReflectionEnabled: Boolean = true,
    val dockRefractionTiltDirectionEnabled: Boolean = true
)

data class LiquidGlassProcessorSupport(
    val isSupported: Boolean,
    val processorLabel: String,
    val cores: Int,
    val ramGb: Float,
    val maxFreqGhz: Float,
    val reasonHe: String,
    val reasonEn: String
) {
    fun reason(isEn: Boolean): String = if (isEn) reasonEn else reasonHe
}

data class AllElementsTiltStatus(
    val effectiveActive: Boolean,
    val hardwareSupported: Boolean,
    val runtimePausedReasonHe: String? = null,
    val runtimePausedReasonEn: String? = null,
    val hw: LiquidGlassProcessorSupport
) {
    fun runtimePausedReason(isEn: Boolean): String? = if (isEn) runtimePausedReasonEn else runtimePausedReasonHe
}

/**
 * Hardware Processor / SoC Capability Guard for Full-Screen Tilt-Reactive Liquid Glass.
 * Enables all-elements 3D tilt reactivity ONLY on devices with a capable high-performance SoC
 * (Snapdragon 8-series / strong 7-series, Dimensity 8000/9000, Tensor, Exynos flagship/1480+, Kirin 9000+,
 * or verified modern 8-core 64-bit >=2.55GHz / >=6GB RAM hardware).
 */
object LiquidGlassProcessorGuard {
    @Volatile private var cachedHw: LiquidGlassProcessorSupport? = null

    private val UNSUPPORTED_SOC_TOKENS = listOf(
        "HELIO", "MT67", "MT65", "MT6833", "MT6835", "MT6853", "MT6855",
        "SM4", "SM61", "SM62", "SM63", "SM64", "SDM4", "SDM6", "QCM",
        "UNISOC", "SPREADTRUM", "UMS9", "SC98", "T606", "T610", "T612", "T616", "T618", "T620",
        "S5E3830", "S5E8535", "S5E8825", "S5E8835",
        "EXYNOS 850", "EXYNOS850", "EXYNOS 1280", "EXYNOS1280",
        "EXYNOS 1330", "EXYNOS1330", "EXYNOS 1380", "EXYNOS1380"
    )

    private val SUPPORTED_SOC_TOKENS = listOf(
        // Qualcomm Snapdragon 8-series, Elite & strong 7-series
        "SM82", "SM83", "SM84", "SM85", "SM86", "SM87", "SM88", "SM89",
        "SM7475", "SM7550", "SM7635", "SM7675", "SM77", "SM78",
        "SNAPDRAGON 8", "8 ELITE", "8 GEN", "7+ GEN", "7 GEN 3", "7 GEN 4",
        "KALAMA", "PINEAPPLE", "TARO", "LAHAINA", "KONA", "CLIFFS",
        // MediaTek Dimensity 8000 & 9000 series
        "MT689", "MT698", "MT699", "DIMENSITY 8", "DIMENSITY 9",
        // Samsung Exynos Flagship & Upper-Mid (1480/1580/2100/2200/2400/2500/2600)
        "S5E99", "S5E8845", "S5E8855", "S5E8865",
        "EXYNOS 21", "EXYNOS21", "EXYNOS 22", "EXYNOS22",
        "EXYNOS 24", "EXYNOS24", "EXYNOS 25", "EXYNOS25", "EXYNOS 26", "EXYNOS26",
        "EXYNOS 1480", "EXYNOS1480", "EXYNOS 1580", "EXYNOS1580",
        // Google Tensor
        "TENSOR", "GS101", "GS201", "ZUMA", "MALIBU",
        // HiSilicon Kirin Flagship
        "KIRIN 9000", "KIRIN9000", "KIRIN 9010", "KIRIN 9020", "KIRIN 990"
    )

    private fun readMaxCpuFreqGhz(): Float {
        var maxKhz = 0L
        for (i in 0 until 12) {
            val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            if (!f.exists()) continue
            val khz = runCatching { f.readText().trim().toLongOrNull() ?: 0L }.getOrDefault(0L)
            if (khz > maxKhz) maxKhz = khz
        }
        return if (maxKhz > 0L) maxKhz / 1_000_000f else 0f
    }

    fun inspectHardware(context: Context): LiquidGlassProcessorSupport {
        cachedHw?.let { return it }
        synchronized(this) {
            cachedHw?.let { return it }
            val appCtx = context.applicationContext
            val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { am?.getMemoryInfo(memInfo) }
            val totalBytes = memInfo.totalMem
            val ramGb = if (totalBytes > 0L) totalBytes.toFloat() / (1024f * 1024f * 1024f) else 0f
            val isLowRam = am?.isLowRamDevice == true
            val cores = Runtime.getRuntime().availableProcessors()
            val is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
            val maxFreqGhz = readMaxCpuFreqGhz()

            val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.orEmpty().trim()
            } else ""
            val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MANUFACTURER.orEmpty().trim()
            } else ""
            val hwStr = Build.HARDWARE.orEmpty().trim()
            val boardStr = Build.BOARD.orEmpty().trim()

            val cleanSoc = socModel.takeIf { it.isNotBlank() && !it.equals("UNKNOWN", true) }.orEmpty()
            val cleanMfg = socMfg.takeIf { it.isNotBlank() && !it.equals("UNKNOWN", true) }.orEmpty()
            val processorLabel = when {
                cleanSoc.isNotBlank() && cleanMfg.isNotBlank() && !cleanSoc.contains(cleanMfg, ignoreCase = true) ->
                    "$cleanMfg $cleanSoc"
                cleanSoc.isNotBlank() -> cleanSoc
                hwStr.isNotBlank() -> hwStr
                else -> boardStr.ifBlank { "CPU" }
            }

            val combined = "$cleanMfg $cleanSoc $hwStr $boardStr".uppercase(Locale.US)
            val hitsUnsupported = UNSUPPORTED_SOC_TOKENS.any { tok -> combined.contains(tok) }
            val hitsSupported = SUPPORTED_SOC_TOKENS.any { tok -> combined.contains(tok) }

            val hardUnsupported = isLowRam ||
                !is64Bit ||
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                cores < 6 ||
                (totalBytes > 0L && ramGb < 5.1f)

            val supported = when {
                hardUnsupported -> false
                hitsUnsupported -> false
                hitsSupported -> true
                else -> cores >= 8 && ramGb >= 5.3f && (
                    maxFreqGhz >= 2.55f ||
                        (maxFreqGhz <= 0f && ramGb >= 7.2f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    )
            }

            val specParts = buildList {
                add(processorLabel)
                if (maxFreqGhz >= 1.0f) add(String.format(Locale.US, "%.2fGHz", maxFreqGhz))
                if (ramGb >= 1.0f) add(String.format(Locale.US, "%.1fGB RAM", ramGb))
            }.joinToString(" • ")

            val result = if (supported) {
                LiquidGlassProcessorSupport(
                    isSupported = true,
                    processorLabel = processorLabel,
                    cores = cores,
                    ramGb = ramGb,
                    maxFreqGhz = maxFreqGhz,
                    reasonHe = "מעבד תומך זוהה ($specParts)",
                    reasonEn = "Supported processor detected ($specParts)"
                )
            } else {
                LiquidGlassProcessorSupport(
                    isSupported = false,
                    processorLabel = processorLabel,
                    cores = cores,
                    ramGb = ramGb,
                    maxFreqGhz = maxFreqGhz,
                    reasonHe = "מעבד לא תומך ($specParts) — מופעל בסרגל התחתון בלבד לחיסכון במשאבים",
                    reasonEn = "Processor not supported ($specParts) — bottom bar only to save resources"
                )
            }
            cachedHw = result
            return result
        }
    }

    fun evaluateRuntime(
        context: Context,
        prefs: LiquidGlassDesignPrefs,
        isLowEndTurboActive: Boolean,
        performanceMode: PerformanceMotionMode
    ): AllElementsTiltStatus {
        val hw = inspectHardware(context)
        if (!hw.isSupported) {
            return AllElementsTiltStatus(
                effectiveActive = false,
                hardwareSupported = false,
                hw = hw
            )
        }
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        return when {
            isLowEndTurboActive -> AllElementsTiltStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית כי מצב טורבו למכשירים חלשים פעיל",
                runtimePausedReasonEn = "Paused while Low-End Device Turbo is active",
                hw = hw
            )
            performanceMode != PerformanceMotionMode.FULL_60FPS -> AllElementsTiltStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה בפרופיל ביצועים קל / חסכוני",
                runtimePausedReasonEn = "Paused in Lightweight / Battery motion profile",
                hw = hw
            )
            powerSave -> AllElementsTiltStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה אוטומטית במצב חיסכון בסוללה",
                runtimePausedReasonEn = "Auto-paused while Battery Saver is active",
                hw = hw
            )
            else -> AllElementsTiltStatus(
                effectiveActive = prefs.tiltReactivityEnabled && prefs.allElementsTiltReactivityEnabled,
                hardwareSupported = true,
                hw = hw
            )
        }
    }
}

data class BottomBarOrientationSensorSupport(
    val isSupported: Boolean,
    val has3DOrientation: Boolean,
    val sensorLabelHe: String,
    val sensorLabelEn: String
) {
    fun label(isEn: Boolean): String = if (isEn) sensorLabelEn else sensorLabelHe
}

data class BottomBarOrientationStatus(
    val effectiveActive: Boolean,
    val hardwareSupported: Boolean,
    val runtimePausedReasonHe: String? = null,
    val runtimePausedReasonEn: String? = null,
    val hw: BottomBarOrientationSensorSupport
) {
    fun runtimePausedReason(isEn: Boolean): String? = if (isEn) runtimePausedReasonEn else runtimePausedReasonHe
}

/**
 * Hardware Sensor Capability Guard for Bottom-Bar Orientation-Reactive Reflections.
 * Detects 3D orientation sensors (Game Rotation Vector / Rotation Vector / Gyro) with automatic
 * fallback to Gravity/Accelerometer, and cleanly disables the toggle on unsupported devices.
 */
object LiquidGlassOrientationGuard {
    @Volatile private var cachedSensor: BottomBarOrientationSensorSupport? = null

    fun inspectSensorHardware(context: Context): BottomBarOrientationSensorSupport {
        cachedSensor?.let { return it }
        synchronized(this) {
            cachedSensor?.let { return it }
            val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val hasGameRot = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
            val hasRot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
            val hasGravity = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) != null
            val hasAccel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

            val support = when {
                hasGameRot -> BottomBarOrientationSensorSupport(
                    isSupported = true,
                    has3DOrientation = true,
                    sensorLabelHe = "חיישן כיוון 3D (Game Rotation Vector)",
                    sensorLabelEn = "3D Orientation (Game Rotation Vector)"
                )
                hasRot -> BottomBarOrientationSensorSupport(
                    isSupported = true,
                    has3DOrientation = true,
                    sensorLabelHe = "חיישן כיוון 3D (Rotation Vector / Gyro)",
                    sensorLabelEn = "3D Orientation (Rotation Vector / Gyro)"
                )
                hasGravity -> BottomBarOrientationSensorSupport(
                    isSupported = true,
                    has3DOrientation = false,
                    sensorLabelHe = "חיישן כבידה והטיה (Gravity Sensor)",
                    sensorLabelEn = "Gravity Tilt Sensor"
                )
                hasAccel -> BottomBarOrientationSensorSupport(
                    isSupported = true,
                    has3DOrientation = false,
                    sensorLabelHe = "חיישן הטיה (Accelerometer)",
                    sensorLabelEn = "Accelerometer Tilt Sensor"
                )
                else -> BottomBarOrientationSensorSupport(
                    isSupported = false,
                    has3DOrientation = false,
                    sensorLabelHe = "לא זוהה חיישן כיוון או הטיה במכשיר",
                    sensorLabelEn = "No orientation or tilt sensor detected"
                )
            }
            cachedSensor = support
            return support
        }
    }

    fun evaluateBottomBarRuntime(
        context: Context,
        prefs: LiquidGlassDesignPrefs,
        isLowEndTurboActive: Boolean,
        performanceMode: PerformanceMotionMode
    ): BottomBarOrientationStatus {
        val hw = inspectSensorHardware(context)
        if (!hw.isSupported) {
            return BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = false,
                hw = hw
            )
        }
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = pm?.isPowerSaveMode == true
        return when {
            isLowEndTurboActive -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית כי מצב טורבו למכשירים חלשים פעיל",
                runtimePausedReasonEn = "Temporarily paused while Low-End Turbo is active",
                hw = hw
            )
            performanceMode != PerformanceMotionMode.FULL_60FPS -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית במצב ביצועים מופחת (דורש 60FPS)",
                runtimePausedReasonEn = "Temporarily paused in reduced motion mode (requires 60FPS)",
                hw = hw
            )
            powerSave -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית כי חיסכון סוללה פעיל במכשיר",
                runtimePausedReasonEn = "Temporarily paused while Battery Saver is enabled",
                hw = hw
            )
            else -> BottomBarOrientationStatus(
                effectiveActive = prefs.dockOrientationReflectionEnabled,
                hardwareSupported = true,
                hw = hw
            )
        }
    }

    /**
     * Hardware Capability Guard for Directional Underlying-Text Distortion (AGSL Refraction) by Device Orientation.
     * Requires BOTH Android 13+ (API 33 RuntimeShader AGSL) AND an orientation/tilt sensor.
     */
    fun evaluateBottomBarRefractionTiltRuntime(
        context: Context,
        prefs: LiquidGlassDesignPrefs,
        isLowEndTurboActive: Boolean,
        performanceMode: PerformanceMotionMode
    ): BottomBarOrientationStatus {
        val sensorHw = inspectSensorHardware(context)
        val hasAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (!hasAgsl) {
            return BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = false,
                hw = BottomBarOrientationSensorSupport(
                    isSupported = false,
                    has3DOrientation = sensorHw.has3DOrientation,
                    sensorLabelHe = "דורש Android 13 ומעלה (AGSL GPU) לעיוות הכתב שמתחת",
                    sensorLabelEn = "Requires Android 13+ (AGSL GPU) to refract text underneath"
                )
            )
        }
        if (!sensorHw.isSupported) {
            return BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = false,
                hw = sensorHw
            )
        }
        val combinedHw = BottomBarOrientationSensorSupport(
            isSupported = true,
            has3DOrientation = sensorHw.has3DOrientation,
            sensorLabelHe = "AGSL GPU + ${sensorHw.sensorLabelHe}",
            sensorLabelEn = "AGSL GPU + ${sensorHw.sensorLabelEn}"
        )
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        return when {
            isLowEndTurboActive -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית כי מצב טורבו למכשירים חלשים פעיל",
                runtimePausedReasonEn = "Temporarily paused while Low-End Turbo is active",
                hw = combinedHw
            )
            performanceMode != PerformanceMotionMode.FULL_60FPS -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית במצב ביצועים מופחת (דורש 60FPS)",
                runtimePausedReasonEn = "Temporarily paused in reduced motion mode (requires 60FPS)",
                hw = combinedHw
            )
            powerSave -> BottomBarOrientationStatus(
                effectiveActive = false,
                hardwareSupported = true,
                runtimePausedReasonHe = "מושהה זמנית כי חיסכון סוללה פעיל במכשיר",
                runtimePausedReasonEn = "Temporarily paused while Battery Saver is enabled",
                hw = combinedHw
            )
            else -> BottomBarOrientationStatus(
                effectiveActive = prefs.dockRefractionTiltDirectionEnabled,
                hardwareSupported = true,
                hw = combinedHw
            )
        }
    }
}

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
                refractionIntensity = p.getFloat("refraction_intensity", 0.98f).coerceIn(0.25f, 1.40f),
                specularGlossIntensity = p.getFloat("specular_gloss", 0.95f).coerceIn(0.20f, 1.40f),
                opticalGlintIntensity = p.getFloat("optical_glint", 0.88f).coerceIn(0f, 1.35f),
                glassTransparency = p.getFloat("glass_transparency", 0.58f).coerceIn(0.25f, 0.85f),
                tiltReactivityEnabled = p.getBoolean("tilt_reactivity", true),
                allElementsTiltReactivityEnabled = p.getBoolean("all_elements_tilt_reactivity", true),
                ambientAuraBackdropEnabled = p.getBoolean("ambient_aura", true),
                autoLightOnWeakDevice = p.getBoolean("auto_light_weak", true),
                dockBlurStrength = p.getFloat("dock_blur_strength", 0.68f).coerceIn(0f, 1.40f),
                dockRefractionIntensity = p.getFloat("dock_refraction", 1.12f).coerceIn(0.20f, 1.60f),
                dockChromaticDispersion = p.getFloat("dock_chromatic", 0.88f).coerceIn(0f, 1.60f),
                dockLensMagnification = p.getFloat("dock_lens_mag", 0.85f).coerceIn(0f, 1.50f),
                dockReflectionIntensity = p.getFloat("dock_reflection", 1.08f).coerceIn(0f, 1.60f),
                dockRimBrightness = p.getFloat("dock_rim_bright", 1.00f).coerceIn(0.10f, 1.60f),
                dockBevelThickness = p.getFloat("dock_bevel_thick", 1.00f).coerceIn(0.45f, 1.60f),
                dockTransparency = p.getFloat("dock_transparency", 0.68f).coerceIn(0.20f, 0.95f),
                dockElevationShadow = p.getFloat("dock_shadow", 0.88f).coerceIn(0f, 1.50f),
                dockShimmerSpeed = p.getFloat("dock_shimmer_speed", 0.62f).coerceIn(0f, 1.60f),
                dockTiltSensitivity = p.getFloat("dock_tilt_sens", 1.10f).coerceIn(0.25f, 1.80f),
                dockCornerRoundness = p.getFloat("dock_corner_round", 1.00f).coerceIn(0.45f, 1.00f),
                dockHorizontalMarginDp = p.getFloat("dock_margin_dp", 12f).coerceIn(4f, 28f),
                dockLensPhysicsBounce = p.getFloat("dock_physics_bounce", 1.00f).coerceIn(0.30f, 1.50f),
                dockOrientationReflectionEnabled = p.getBoolean("dock_orientation_reflection", p.getBoolean("tilt_reactivity", true)),
                dockRefractionTiltDirectionEnabled = p.getBoolean("dock_refraction_tilt_dir", true)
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
            .putBoolean("all_elements_tilt_reactivity", next.allElementsTiltReactivityEnabled)
            .putBoolean("ambient_aura", next.ambientAuraBackdropEnabled)
            .putBoolean("auto_light_weak", next.autoLightOnWeakDevice)
            .putFloat("dock_blur_strength", next.dockBlurStrength.coerceIn(0f, 1.40f))
            .putFloat("dock_refraction", next.dockRefractionIntensity.coerceIn(0.20f, 1.60f))
            .putFloat("dock_chromatic", next.dockChromaticDispersion.coerceIn(0f, 1.60f))
            .putFloat("dock_lens_mag", next.dockLensMagnification.coerceIn(0f, 1.50f))
            .putFloat("dock_reflection", next.dockReflectionIntensity.coerceIn(0f, 1.60f))
            .putFloat("dock_rim_bright", next.dockRimBrightness.coerceIn(0.10f, 1.60f))
            .putFloat("dock_bevel_thick", next.dockBevelThickness.coerceIn(0.45f, 1.60f))
            .putFloat("dock_transparency", next.dockTransparency.coerceIn(0.20f, 0.95f))
            .putFloat("dock_shadow", next.dockElevationShadow.coerceIn(0f, 1.50f))
            .putFloat("dock_shimmer_speed", next.dockShimmerSpeed.coerceIn(0f, 1.60f))
            .putFloat("dock_tilt_sens", next.dockTiltSensitivity.coerceIn(0.25f, 1.80f))
            .putFloat("dock_corner_round", next.dockCornerRoundness.coerceIn(0.45f, 1.00f))
            .putFloat("dock_margin_dp", next.dockHorizontalMarginDp.coerceIn(4f, 28f))
            .putFloat("dock_physics_bounce", next.dockLensPhysicsBounce.coerceIn(0.30f, 1.50f))
            .putBoolean("dock_orientation_reflection", next.dockOrientationReflectionEnabled)
            .putBoolean("dock_refraction_tilt_dir", next.dockRefractionTiltDirectionEnabled)
            .apply()
        return next
    }

    fun applyBottomNavPreset(context: Context, preset: BottomNavGlassPreset): LiquidGlassDesignPrefs {
        return update(context) { cur ->
            when (preset) {
                BottomNavGlassPreset.IOS_CRYSTAL -> cur.copy(
                    dockBlurStrength = 0.68f,
                    dockRefractionIntensity = 1.12f,
                    dockChromaticDispersion = 0.88f,
                    dockLensMagnification = 0.85f,
                    dockReflectionIntensity = 1.08f,
                    dockRimBrightness = 1.00f,
                    dockBevelThickness = 1.00f,
                    dockTransparency = 0.68f,
                    dockElevationShadow = 0.88f,
                    dockShimmerSpeed = 0.62f,
                    dockTiltSensitivity = 1.10f,
                    dockCornerRoundness = 1.00f,
                    dockHorizontalMarginDp = 12f,
                    dockLensPhysicsBounce = 1.00f
                )
                BottomNavGlassPreset.WATER_DROPLET -> cur.copy(
                    dockBlurStrength = 0.24f,
                    dockRefractionIntensity = 1.42f,
                    dockChromaticDispersion = 1.10f,
                    dockLensMagnification = 1.28f,
                    dockReflectionIntensity = 1.24f,
                    dockRimBrightness = 1.16f,
                    dockBevelThickness = 1.14f,
                    dockTransparency = 0.86f,
                    dockElevationShadow = 0.96f,
                    dockShimmerSpeed = 0.78f,
                    dockTiltSensitivity = 1.28f,
                    dockCornerRoundness = 1.00f,
                    dockHorizontalMarginDp = 14f,
                    dockLensPhysicsBounce = 1.30f
                )
                BottomNavGlassPreset.FROSTED_SAPPHIRE -> cur.copy(
                    dockBlurStrength = 1.20f,
                    dockRefractionIntensity = 0.82f,
                    dockChromaticDispersion = 0.42f,
                    dockLensMagnification = 0.58f,
                    dockReflectionIntensity = 0.92f,
                    dockRimBrightness = 0.84f,
                    dockBevelThickness = 1.15f,
                    dockTransparency = 0.44f,
                    dockElevationShadow = 0.95f,
                    dockShimmerSpeed = 0.35f,
                    dockTiltSensitivity = 0.90f,
                    dockCornerRoundness = 0.92f,
                    dockHorizontalMarginDp = 10f,
                    dockLensPhysicsBounce = 0.82f
                )
                BottomNavGlassPreset.PRISM_CINEMA -> cur.copy(
                    dockBlurStrength = 0.52f,
                    dockRefractionIntensity = 1.38f,
                    dockChromaticDispersion = 1.48f,
                    dockLensMagnification = 1.12f,
                    dockReflectionIntensity = 1.36f,
                    dockRimBrightness = 1.30f,
                    dockBevelThickness = 1.26f,
                    dockTransparency = 0.76f,
                    dockElevationShadow = 1.25f,
                    dockShimmerSpeed = 1.05f,
                    dockTiltSensitivity = 1.35f,
                    dockCornerRoundness = 1.00f,
                    dockHorizontalMarginDp = 14f,
                    dockLensPhysicsBounce = 1.18f
                )
            }
        }
    }

    fun resetBottomNavDefaults(context: Context): LiquidGlassDesignPrefs {
        return applyBottomNavPreset(context, BottomNavGlassPreset.IOS_CRYSTAL)
    }

    fun applyPreset(context: Context, preset: LiquidGlassPreset): LiquidGlassDesignPrefs {
        return update(context) { cur ->
            when (preset) {
                LiquidGlassPreset.CRYSTAL -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    colorTheme = LiquidGlassColorTheme.CRYSTAL_AQUA,
                    refractionIntensity = 1.05f,
                    specularGlossIntensity = 1.02f,
                    opticalGlintIntensity = 0.94f,
                    glassTransparency = 0.64f,
                    tiltReactivityEnabled = true,
                    ambientAuraBackdropEnabled = true
                )
                LiquidGlassPreset.OBSIDIAN -> cur.copy(
                    designMode = AppDesignMode.LIQUID_GLASS,
                    colorTheme = LiquidGlassColorTheme.PLATINUM_FROST,
                    refractionIntensity = 0.86f,
                    specularGlossIntensity = 0.88f,
                    opticalGlintIntensity = 0.72f,
                    glassTransparency = 0.44f,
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
                    refractionIntensity = 0.58f,
                    specularGlossIntensity = 0.62f,
                    opticalGlintIntensity = 0.46f,
                    glassTransparency = 0.48f,
                    tiltReactivityEnabled = true,
                    allElementsTiltReactivityEnabled = false,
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
// 2. LIVE RUNTIME OPTICAL STATE, SEMANTIC THEME TOKENS & M3 OVERRIDE
// =====================================================================

// Recursion-safe raw Classic constants (allows Theme.kt's SpotifyGreen/SpotifyDarkSurface/SpotifyCard to delegate safely!)
val ClassicSpotifyGreen = Color(0xFF1DB954)
val ClassicSpotifyBlack = Color(0xFF121212)
val ClassicSpotifyDarkSurface = Color(0xFF181818)
val ClassicSpotifyCard = Color(0xFF282828)
val ClassicSpotifyHighlight = Color(0xFF1A1638)

/**
 * Global Compose-observable palette synced live with LiquidGlassRuntimeState.
 * Wiring Theme.kt's SpotifyGreen / SpotifyDarkSurface / SpotifyCard / SpotifyBlack to this object
 * instantly themes ALL external Pack & Feature screens (DailyPowerTools, Wrapped, SonifyPlus, etc.)!
 */
object LiquidGlassGlobalPalette {
    var isActive by mutableStateOf(false)
    var accent by mutableStateOf(ClassicSpotifyGreen)
    var secondary by mutableStateOf(Color(0xFF0D47A1))
    var onAccent by mutableStateOf(Color.Black)
    var darkSurface by mutableStateOf(ClassicSpotifyDarkSurface)
    var card by mutableStateOf(ClassicSpotifyCard)
    var canvasBg by mutableStateOf(ClassicSpotifyBlack)
    var highlightTint by mutableStateOf(ClassicSpotifyHighlight)

    fun syncFrom(state: LiquidGlassRuntimeState) {
        isActive = state.isActive
        if (!state.isActive) {
            accent = ClassicSpotifyGreen
            secondary = Color(0xFF0D47A1)
            onAccent = Color.Black
            darkSurface = ClassicSpotifyDarkSurface
            card = ClassicSpotifyCard
            canvasBg = ClassicSpotifyBlack
            highlightTint = ClassicSpotifyHighlight
        } else {
            val acc = state.resolvedAccent
            accent = acc
            secondary = state.resolvedSecondary
            onAccent = state.onResolvedAccent
            darkSurface = lerp(Color(0xFF0E1729), acc, 0.06f).copy(alpha = 0.88f)
            card = lerp(Color(0xFF162238), acc, 0.08f).copy(alpha = 0.86f)
            canvasBg = state.canvasBottomColor
            highlightTint = lerp(acc, Color(0xFF0D1729), 0.72f).copy(alpha = 0.90f)
        }
    }
}

class LiquidGlassRuntimeState {
    var isActive by mutableStateOf(false)
    var isLightweight by mutableStateOf(false)
    var allElementsTiltActive by mutableStateOf(false)
    var tiltX by mutableFloatStateOf(0f)
    var tiltY by mutableFloatStateOf(0f)
    var accentColor by mutableStateOf(ClassicSpotifyGreen)
    var colorTheme by mutableStateOf(LiquidGlassColorTheme.CRYSTAL_AQUA)
    var refractionIntensity by mutableFloatStateOf(0.98f)
    var specularGlossIntensity by mutableFloatStateOf(0.95f)
    var opticalGlintIntensity by mutableFloatStateOf(0.88f)
    var glassTransparency by mutableFloatStateOf(0.58f)
    var ambientAuraEnabled by mutableStateOf(true)

    val resolvedAccent: Color
        get() = if (!isActive) {
            ClassicSpotifyGreen
        } else {
            when (colorTheme) {
                LiquidGlassColorTheme.CRYSTAL_AQUA -> Color(0xFF38C6FF)
                LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFFBBD9F8)
                LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF2FA9F5)
                LiquidGlassColorTheme.DYNAMIC_ALBUM -> {
                    val lum = 0.299f * accentColor.red + 0.587f * accentColor.green + 0.114f * accentColor.blue
                    if (lum < 0.45f) lerp(accentColor, Color(0xFF7CD4FF), 0.62f)
                    else lerp(accentColor, Color.White, 0.18f)
                }
            }
        }

    val resolvedSecondary: Color
        get() = if (!isActive) {
            Color(0xFF0D47A1)
        } else {
            when (colorTheme) {
                LiquidGlassColorTheme.CRYSTAL_AQUA -> Color(0xFF8B7AFF)
                LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFF768EB8)
                LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF38BDF8)
                LiquidGlassColorTheme.DYNAMIC_ALBUM -> lerp(resolvedAccent, Color(0xFF9C7AFF), 0.55f)
            }
        }

    val onResolvedAccent: Color
        get() {
            val c = resolvedAccent
            val lum = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
            return if (lum > 0.50f) Color(0xFF050914) else Color.White
        }

    val canvasTopColor: Color
        get() = when (colorTheme) {
            LiquidGlassColorTheme.CRYSTAL_AQUA -> Color(0xFF0A1224)
            LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFF0D111A)
            LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF0A0D1C)
            LiquidGlassColorTheme.DYNAMIC_ALBUM -> lerp(Color(0xFF0B1120), accentColor, 0.16f)
        }

    val canvasBottomColor: Color
        get() = when (colorTheme) {
            LiquidGlassColorTheme.CRYSTAL_AQUA -> Color(0xFF040710)
            LiquidGlassColorTheme.PLATINUM_FROST -> Color(0xFF06080E)
            LiquidGlassColorTheme.EMERALD_GLASS -> Color(0xFF0A0D1C)
            LiquidGlassColorTheme.DYNAMIC_ALBUM -> Color(0xFF04070F)
        }
}

val LocalLiquidGlass = staticCompositionLocalOf { LiquidGlassRuntimeState() }

// Global Semantic Theme Tokens — 100% Classic when off, 100% Aurora Liquid Glass when on!
@Composable
fun lgAccent(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) lg.resolvedAccent else ClassicSpotifyGreen
}

@Composable
fun lgSecondary(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) lg.resolvedSecondary else Color(0xFF0D47A1)
}

@Composable
fun lgOnAccent(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) lg.onResolvedAccent else Color.Black
}

@Composable
fun lgSheetBg(): Color = liquidGlassSheetContainerColor(LocalLiquidGlass.current)

@Composable
fun lgSurfaceBg(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) {
        lerp(Color(0xFF0F182B), lg.resolvedAccent, 0.05f).copy(alpha = 0.88f)
    } else ClassicSpotifyDarkSurface
}

@Composable
fun lgCardBg(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) {
        lerp(Color(0xFF162238), lg.resolvedAccent, 0.07f).copy(alpha = 0.80f)
    } else ClassicSpotifyCard
}

@Composable
fun lgHighlightTint(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) {
        lerp(lg.resolvedAccent, Color(0xFF0D1729), 0.70f).copy(alpha = 0.92f)
    } else ClassicSpotifyHighlight
}

@Composable
fun lgCanvasBg(): Color {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) lg.canvasBottomColor else ClassicSpotifyBlack
}

@Composable
fun lgPlayOrbBrush(): Brush {
    val lg = LocalLiquidGlass.current
    return if (lg.isActive) {
        Brush.linearGradient(
            listOf(
                lerp(lg.resolvedAccent, Color.White, 0.25f),
                lg.resolvedAccent,
                lg.resolvedSecondary
            )
        )
    } else {
        Brush.linearGradient(listOf(ClassicSpotifyGreen, ClassicSpotifyGreen))
    }
}

fun liquidGlassSheetContainerColor(lg: LiquidGlassRuntimeState): Color {
    return if (lg.isActive) {
        lerp(Color(0xFF0B1324), lg.resolvedAccent, 0.05f).copy(alpha = 0.98f)
    } else {
        ClassicSpotifyDarkSurface
    }
}

/**
 * Harmonizes EVERY Material 3 component (FilterChip, AssistChip, Switch, Slider, Button, TextField)
 * across the entire app when Liquid Glass mode is enabled.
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
    val secondary by animateColorAsState(
        targetValue = lg.resolvedSecondary,
        animationSpec = tween(320),
        label = "lg_m3_secondary"
    )
    val onAccent = lg.onResolvedAccent
    val baseScheme = MaterialTheme.colorScheme
    val glassScheme = remember(accent, secondary, onAccent, baseScheme) {
        baseScheme.copy(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = lerp(accent, Color(0xFF0B1426), 0.72f),
            onPrimaryContainer = Color.White,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = lerp(accent, Color(0xFF0E182D), 0.68f),
            onSecondaryContainer = Color.White,
            tertiary = Color(0xFF7CE8FF),
            onTertiary = Color(0xFF05101A),
            background = Color(0xFF050914),
            onBackground = Color.White,
            surface = Color(0xFF0E1627),
            onSurface = Color.White,
            surfaceVariant = Color(0xFF162238),
            onSurfaceVariant = Color(0xFFB8C7E0),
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

// =====================================================================
// 3. LIVING AURORA GLASS BACKDROP (Rich Atmospheric Light Field)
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

    val primarySeed = when (lg.colorTheme) {
        LiquidGlassColorTheme.CRYSTAL_AQUA -> lerp(Color(0xFF1A9BFF), accentColor, 0.22f)
        LiquidGlassColorTheme.PLATINUM_FROST -> lerp(Color(0xFF6B85AD), accentColor, 0.20f)
        LiquidGlassColorTheme.EMERALD_GLASS -> lerp(Color(0xFF2FA9F5), accentColor, 0.22f)
        LiquidGlassColorTheme.DYNAMIC_ALBUM -> lerp(accentColor, Color(0xFF42A8FF), 0.20f)
    }
    val secondarySeed = lg.resolvedSecondary

    val animPrimary by animateColorAsState(primarySeed, tween(780), label = "lg_aurora_p")
    val animSecondary by animateColorAsState(secondarySeed, tween(780), label = "lg_aurora_s")

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.verticalGradient(
                0f to lg.canvasTopColor,
                0.48f to lerp(lg.canvasTopColor, lg.canvasBottomColor, 0.55f),
                1f to lg.canvasBottomColor
            )
        )

        if (!lg.ambientAuraEnabled) return@Canvas

        val auraScale = (0.82f + lg.glassTransparency * 0.42f).coerceIn(0.72f, 1.20f)
        val parallaxX = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) * (w * 0.08f) else 0f
        val parallaxY = if (lg.allElementsTiltActive) lg.tiltY.coerceIn(-1f, 1f) * (h * 0.045f) else 0f

        // 1. Top-Start Aurora Glacier Bloom (parallax ONLY on supported processors)
        val orb1 = Offset(x = w * 0.24f + parallaxX, y = h * 0.11f + parallaxY)
        drawCircle(
            brush = Brush.radialGradient(
                0f to animPrimary.copy(alpha = (0.44f * auraScale).coerceAtMost(0.52f)),
                0.48f to animPrimary.copy(alpha = 0.16f * auraScale),
                1f to Color.Transparent,
                center = orb1,
                radius = w * 0.96f
            ),
            radius = w * 0.96f,
            center = orb1
        )

        // 2. Mid-End Amethyst / Sapphire Nebula Ribbon
        val orb2 = Offset(x = w * 0.86f - parallaxX * 0.7f, y = h * 0.47f + parallaxY * 0.55f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to animSecondary.copy(alpha = (0.30f * auraScale).coerceAtMost(0.38f)),
                0.52f to animSecondary.copy(alpha = 0.10f * auraScale),
                1f to Color.Transparent,
                center = orb2,
                radius = w * 0.88f
            ),
            radius = w * 0.88f,
            center = orb2
        )

        // 3. Lower Refractive Horizon Glow (illuminates the bottom Liquid Glass dock!)
        val orb3 = Offset(x = w * 0.42f + parallaxX * 0.75f, y = h * 0.87f - parallaxY * 0.5f)
        val horizonColor = lerp(animPrimary, animSecondary, 0.50f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to horizonColor.copy(alpha = (0.34f * auraScale).coerceAtMost(0.42f)),
                0.55f to animSecondary.copy(alpha = 0.10f * auraScale),
                1f to Color.Transparent,
                center = orb3,
                radius = w * 0.96f
            ),
            radius = w * 0.96f,
            center = orb3
        )
    }
}

// =====================================================================
// 4. BESPOKE LIQUID GLASS ANIMATIONS (Replaces Classic Press & Transitions!)
// =====================================================================

/**
 * Scroll-safe fluid Liquid Glass press interaction:
 * - In Liquid Glass mode: elastic spring depression + luminous inner refraction sheen + tactile haptic!
 * - In Classic mode: delegates identically to spotifyPressClickable.
 */
fun Modifier.lgPress(
    cornerRadius: Dp = 18.dp,
    pressedScale: Float = 0.958f,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = liquidGlassClickable(
    cornerRadius = cornerRadius,
    pressedScale = pressedScale,
    enabled = enabled,
    onClick = onClick
)

fun Modifier.liquidGlassClickable(
    cornerRadius: Dp = 18.dp,
    pressedScale: Float = 0.958f,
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
        animationSpec = spring(dampingRatio = 0.54f, stiffness = 460f),
        label = "lg_press_scale"
    )
    val pressSheen by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 75 else 240, easing = FastOutSlowInEasing),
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
                val corner = CornerRadius(crPx, crPx)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.16f * pressSheen),
                        0.6f to lg.resolvedAccent.copy(alpha = 0.09f * pressSheen),
                        1f to Color.Transparent
                    ),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.34f * pressSheen),
                    cornerRadius = corner,
                    style = Stroke(width = 1.dp.toPx())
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

/**
 * Staggered fluid glass float-in entrance animation (ONLY active in Liquid Glass mode).
 */
fun Modifier.lgGlassEnter(staggerIndex: Int = 0): Modifier = composed {
    val lg = LocalLiquidGlass.current
    if (!lg.isActive || lg.isLightweight) return@composed this

    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val waitMs = (staggerIndex.coerceIn(0, 6) * 28L)
        if (waitMs > 0L) delay(waitMs)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f)
        )
    }
    this.graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        val sc = 0.962f + 0.038f * p
        scaleX = sc
        scaleY = sc
        translationY = with(density) { (10.dp.toPx()) * (1f - p) }
    }
}

// =====================================================================
// 5. SIGNATURE SPATIAL LIQUID GLASS SURFACES & ORBS
// =====================================================================

fun Modifier.liquidGlassCard(
    cornerRadius: Dp = 18.dp,
    tintColor: Color = Color.White,
    tintStrength: Float = 0.08f,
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
            val tx = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) else -0.22f
            val ty = if (lg.allElementsTiltActive) lg.tiltY.coerceIn(-1f, 1f) else -0.15f
            val transp = lg.glassTransparency.coerceIn(0.25f, 0.85f)
            val gloss = lg.specularGlossIntensity.coerceIn(0.20f, 1.40f)

            val isNeutralTint = tintColor == Color.White || tintColor == Color(0xFF161A23) || tintColor == Color(0xFF141821)
            val topWashAlpha = (0.135f - transp * 0.042f).coerceIn(0.075f, 0.145f)
            val botWashAlpha = (0.055f - transp * 0.015f).coerceIn(0.030f, 0.075f)

            if (isNeutralTint) {
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = topWashAlpha),
                            lerp(Color(0xFFC8E4FF), lg.resolvedAccent, 0.18f).copy(alpha = (topWashAlpha + botWashAlpha) * 0.42f),
                            Color(0xFF0A1224).copy(alpha = (0.28f - transp * 0.10f).coerceIn(0.14f, 0.28f))
                        ),
                        start = Offset(w * (0.25f + tx * 0.30f), 0f),
                        end = Offset(w * (0.75f - tx * 0.30f), h)
                    ),
                    cornerRadius = corner
                )
            } else {
                val safeStrength = tintStrength.coerceIn(0.14f, 0.62f)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            lerp(tintColor, Color.White, 0.22f).copy(alpha = (safeStrength * 0.56f).coerceIn(0.14f, 0.42f)),
                            tintColor.copy(alpha = (safeStrength * 0.36f).coerceIn(0.10f, 0.30f))
                        ),
                        start = Offset(w * (0.3f + tx * 0.25f), 0f),
                        end = Offset(w * (0.7f - tx * 0.25f), h)
                    ),
                    cornerRadius = corner
                )
            }

            if (activeGlow) {
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to lg.resolvedAccent.copy(alpha = 0.28f),
                        0.68f to lg.resolvedSecondary.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = Offset(w * (0.5f + tx * 0.25f), h * 0.18f),
                        radius = maxOf(w, h) * 0.85f
                    ),
                    cornerRadius = corner
                )
            }

            drawContent()

            // Crisp directional top-catch glass specular rim
            val inset = 0.4.dp.toPx()
            val topEdgeAlpha = (0.24f * gloss).coerceIn(0.11f, 0.36f)
            val botEdgeAlpha = (0.06f * gloss).coerceIn(0.02f, 0.11f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topEdgeAlpha),
                        lg.resolvedAccent.copy(alpha = topEdgeAlpha * 0.30f),
                        Color.White.copy(alpha = botEdgeAlpha)
                    ),
                    start = Offset(w * (0.5f + tx * 0.45f), 0f),
                    end = Offset(w * (0.5f - tx * 0.45f), h * (1f - ty * 0.12f))
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                cornerRadius = corner,
                style = Stroke(width = 0.70.dp.toPx())
            )
        }
}

fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 20.dp,
    tintColor: Color = Color(0xFF142036),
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
            val tx = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) else -0.22f
            val ty = if (lg.allElementsTiltActive) lg.tiltY.coerceIn(-1f, 1f) else -0.15f
            val rawLx = tx * 1.10f
            val rawLy = ty * 0.85f - 0.65f
            val lLen = sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
            val lDirX = rawLx / lLen
            val lDirY = rawLy / lLen

            val transp = lg.glassTransparency.coerceIn(0.25f, 0.85f)
            val gloss = (lg.specularGlossIntensity * rimBoost).coerceIn(0.20f, 1.35f)
            val glint = (lg.opticalGlintIntensity * rimBoost).coerceIn(0f, 1.30f)

            val bodyBaseAlpha = ((0.58f - transp * 0.30f) + tintStrength * 0.22f).coerceIn(0.22f, 0.72f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(tintColor, Color.White, 0.20f).copy(alpha = (bodyBaseAlpha + 0.08f).coerceAtMost(0.78f)),
                        tintColor.copy(alpha = bodyBaseAlpha),
                        lerp(tintColor, Color(0xFF060B16), 0.28f).copy(alpha = (bodyBaseAlpha + 0.05f).coerceAtMost(0.78f))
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
                val poolAlpha = if (activeGlow) 0.26f else (0.06f * glint).coerceAtMost(0.10f)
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
            val rimAlpha = (0.28f * gloss).coerceIn(0.12f, 0.44f)
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.18f),
                        lg.resolvedAccent.copy(alpha = rimAlpha * 0.55f)
                    ),
                    start = Offset(w * (0.5f + lDirX * 0.48f), h * (0.5f + lDirY * 0.50f)),
                    end = Offset(w * (0.5f - lDirX * 0.48f), h * (0.5f - lDirY * 0.50f))
                ),
                topLeft = strokeTopLeft,
                size = strokeSize,
                cornerRadius = corner,
                style = Stroke(width = 0.80.dp.toPx())
            )

            if (!lg.isLightweight && glint > 0.10f) {
                val hotX = (w * 0.5f + lDirX * (w * 0.46f)).coerceIn(0f, w)
                val hotY = (h * 0.5f + lDirY * (h * 0.50f)).coerceIn(0f, h)
                val hotRadius = (minOf(w, h) * 0.88f).coerceIn(22.dp.toPx(), 105.dp.toPx())
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = (0.50f * glint).coerceAtMost(0.70f)),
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
    if (selected) {
        this.liquidGlassSurface(
            cornerRadius = cornerRadius,
            tintColor = lerp(effAccent, Color(0xFF101D34), 0.28f),
            tintStrength = 0.72f,
            rimBoost = 1.15f,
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
        val tx = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) else -0.18f
        val gloss = lg.specularGlossIntensity.coerceIn(0.25f, 1.40f)
        val crPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
        val corner = CornerRadius(crPx, crPx)
        val inset = 0.5.dp.toPx()

        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = (0.30f * gloss).coerceAtMost(0.46f)),
                0.08f to lg.resolvedAccent.copy(alpha = (0.14f * gloss).coerceAtMost(0.22f)),
                0.20f to Color.Transparent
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
                    0f to Color.White.copy(alpha = (0.54f * gloss).coerceAtMost(0.74f)),
                    0.45f to Color(0xFFD8F6FF).copy(alpha = 0.16f),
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

/**
 * Signature luminous crystal Play Orb used across PlaylistDetail, ArtistPage & NowPlaying in Liquid Glass mode.
 */
@Composable
fun LiquidGlassPlayOrb(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    iconSize: Dp = 32.dp,
    isBusy: Boolean = false
) {
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val secondary = lgSecondary()
    val onAccent = lgOnAccent()

    Box(
        modifier = modifier
            .size(size)
            .then(
                if (lg.isActive) {
                    Modifier
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    lerp(accent, Color.White, 0.26f),
                                    accent,
                                    secondary
                                )
                            )
                        )
                        .drawWithContent {
                            drawContent()
                            val r = this.size.minDimension / 2f
                            drawCircle(
                                brush = Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.45f),
                                    0.45f to Color.Transparent,
                                    1f to Color.Transparent
                                ),
                                radius = r
                            )
                            val orbTx = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) else -0.22f
                            val orbTy = if (lg.allElementsTiltActive) lg.tiltY.coerceIn(-1f, 1f) else -0.20f
                            drawCircle(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.76f),
                                        Color.White.copy(alpha = 0.14f),
                                        accent.copy(alpha = 0.48f)
                                    ),
                                    start = Offset(this.size.width * (0.5f + orbTx * 0.48f), this.size.height * (0.5f + orbTy * 0.48f - 0.35f)),
                                    end = Offset(this.size.width * (0.5f - orbTx * 0.48f), this.size.height * (0.5f - orbTy * 0.48f + 0.35f))
                                ),
                                radius = r - 0.75.dp.toPx(),
                                style = Stroke(width = 1.2.dp.toPx())
                            )
                        }
                        .lgPress(cornerRadius = 50.dp, pressedScale = 0.89f, onClick = onClick)
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(ClassicSpotifyGreen)
                        .spotifyPressClickable(pressedScale = 0.90f, onClick = onClick)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isBusy) {
            CircularProgressIndicator(color = onAccent, strokeWidth = 2.6.dp, modifier = Modifier.size(iconSize * 0.75f))
        } else {
            Icon(icon, contentDescription, tint = onAccent, modifier = Modifier.size(iconSize))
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
                        .lgPress(cornerRadius = 50.dp, pressedScale = 0.90f, onClick = onClick)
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
// 6. HIGH-CONTRAST FLUID SLIDING LIQUID GLASS SEGMENTED PILL BAR
//    (Crystal-clear active lens visible at frame 0, RTL & LTR safe!)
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
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }

    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)
    val targetBounds = itemBounds[selectedIndex]
    val hasBounds = targetBounds != null && targetBounds.second > 2f

    var hasSnappedInitial by remember { mutableStateOf(false) }
    LaunchedEffect(hasBounds) {
        if (hasBounds && !hasSnappedInitial) {
            hasSnappedInitial = true
        }
    }

    LaunchedEffect(selectedIndex, targetBounds, viewportWidthPx) {
        val (bx, bw) = targetBounds ?: return@LaunchedEffect
        if (viewportWidthPx > 0) {
            val desiredScroll = (bx + bw / 2f - viewportWidthPx / 2f)
                .roundToInt()
                .coerceIn(0, scrollState.maxValue)
            if (abs(scrollState.value - desiredScroll) > 10) {
                scrollState.animateScrollTo(desiredScroll, tween(250))
            }
        }
    }

    val animLeft by animateFloatAsState(
        targetValue = targetBounds?.first ?: 0f,
        animationSpec = if (!hasSnappedInitial) tween(0) else spring(dampingRatio = 0.74f, stiffness = 440f),
        label = "lg_seg_left"
    )
    val animWidth by animateFloatAsState(
        targetValue = targetBounds?.second ?: 0f,
        animationSpec = if (!hasSnappedInitial) tween(0) else spring(dampingRatio = 0.76f, stiffness = 440f),
        label = "lg_seg_width"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .drawWithContent {
                drawContent()
                val cr = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.22f),
                        1f to Color.White.copy(alpha = 0.06f)
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = 0.7.dp.toPx())
                )
            }
            .onSizeChanged { viewportWidthPx = it.width }
            .horizontalScroll(scrollState)
            .padding(3.dp)
    ) {
        Box(modifier = Modifier.wrapContentWidth()) {
            // Unmistakably luminous frosted-crystal active droplet behind the selected tab!
            if (hasBounds && animWidth > 4f) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val h = size.height
                    val w = animWidth.coerceIn(8f, size.width)
                    val left = animLeft.coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                    val cr = CornerRadius(h / 2f, h / 2f)
                    val tx = if (lg.allElementsTiltActive) lg.tiltX.coerceIn(-1f, 1f) else -0.22f
                    val accent = lg.resolvedAccent
                    val secondary = lg.resolvedSecondary

                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                lerp(accent, Color.White, 0.28f).copy(alpha = 0.56f),
                                accent.copy(alpha = 0.42f),
                                secondary.copy(alpha = 0.36f)
                            ),
                            start = Offset(left, 0f),
                            end = Offset(left + w, h)
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(w, h),
                        cornerRadius = cr
                    )
                    // Bright top inner specular reflection arc
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.28f),
                            0.48f to Color.Transparent,
                            1f to Color.Transparent
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(w, h),
                        cornerRadius = cr
                    )
                    // Razor-clean luminous Fresnel rim
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.80f),
                                accent.copy(alpha = 0.48f),
                                Color.White.copy(alpha = 0.22f)
                            ),
                            start = Offset(left + w * (0.5f + tx * 0.42f), 0f),
                            end = Offset(left + w * (0.5f - tx * 0.42f), h)
                        ),
                        topLeft = Offset(left + 0.5.dp.toPx(), 0.5.dp.toPx()),
                        size = Size((w - 1.dp.toPx()).coerceAtLeast(1f), (h - 1.dp.toPx()).coerceAtLeast(1f)),
                        cornerRadius = cr,
                        style = Stroke(width = 1.dp.toPx())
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
                            .padding(horizontal = 12.dp, vertical = 6.5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelFor(item),
                            color = textColor,
                            fontSize = 12.sp,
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
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        LiquidGlassDesignStore.ensureLoaded(context)
        LowEndDeviceTurboBooster.ensureLoaded(context)
        SonifySmartPrefsStore.ensureLoaded(context)
    }
    val allElementsTiltStatus = remember(lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassProcessorGuard.evaluateRuntime(context, lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }
    val bottomBarOrientStatus = remember(lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassOrientationGuard.evaluateBottomBarRuntime(context, lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }
    val bottomBarRefrTiltStatus = remember(lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassOrientationGuard.evaluateBottomBarRefractionTiltRuntime(context, lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }

    val isGlassOn = lgPrefs.designMode == AppDesignMode.LIQUID_GLASS
    val supportsAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val previewTabs = remember(isEn) {
        if (isEn) listOf("Aurora", "Motion", "Optics") else listOf("אורורה", "תנועה", "אופטיקה")
    }
    var selectedPreviewTab by remember { mutableStateOf(previewTabs.first()) }

    val previewState = remember { LiquidGlassRuntimeState() }
    SideEffect {
        previewState.isActive = true
        previewState.isLightweight = false
        previewState.allElementsTiltActive = allElementsTiltStatus.effectiveActive
        previewState.tiltX = if (allElementsTiltStatus.effectiveActive) lgRuntime.tiltX else 0f
        previewState.tiltY = if (allElementsTiltStatus.effectiveActive) lgRuntime.tiltY else 0f
        previewState.accentColor = Color(state.dynamicAccentColor)
        previewState.colorTheme = lgPrefs.colorTheme
        previewState.refractionIntensity = lgPrefs.refractionIntensity
        previewState.specularGlossIntensity = lgPrefs.specularGlossIntensity
        previewState.opticalGlintIntensity = lgPrefs.opticalGlintIntensity
        previewState.glassTransparency = lgPrefs.glassTransparency
        previewState.ambientAuraEnabled = lgPrefs.ambientAuraBackdropEnabled
    }
    val activeUiAccent = lgAccent()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Interactive Optical Preview
        CompositionLocalProvider(LocalLiquidGlass provides previewState) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(212.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .lgGlassEnter(0)
            ) {
                LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tx = if (previewState.allElementsTiltActive) previewState.tiltX else 0.12f
                    val accent = previewState.resolvedAccent
                    val sec = previewState.resolvedSecondary
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to accent.copy(alpha = 0.58f),
                            1f to Color.Transparent,
                            center = Offset(size.width * (0.24f + tx * 0.14f), size.height * 0.34f),
                            radius = size.height * 0.72f
                        ),
                        radius = size.height * 0.72f,
                        center = Offset(size.width * (0.24f + tx * 0.14f), size.height * 0.34f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to sec.copy(alpha = 0.48f),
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
                                cornerRadius = 20.dp,
                                tintColor = Color(0xFF132038),
                                tintStrength = 0.36f,
                                rimBoost = 1.08f,
                                activeGlow = true
                            )
                            .lgPress(cornerRadius = 20.dp) { }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(previewState.resolvedAccent, previewState.resolvedSecondary)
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
                                text = str.t("פלטת Aurora • זכוכית מרחפת • אנימציות נוזליות", "Aurora Palette • Floating Glass • Fluid Motion"),
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LiquidGlassPlayOrb(
                            icon = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            onClick = {},
                            size = 36.dp,
                            iconSize = 20.dp
                        )
                    }
                }
            }
        }

        // 2. Main Design Mode Selector Card (Classic vs Liquid Glass)
        val cardMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp).lgGlassEnter(1)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ClassicSpotifyDarkSurface)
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
                    "בחר בין העיצוב הרגיל לבין מצב הזכוכית הנוזלית — עם פלטת צבעים ייחודית, כרטיסי קריסטל ואנימציות מותאמות בכל מסך.",
                    "Switch between Classic mode and full Liquid Glass mode — bespoke Aurora palette, crystal frames & fluid physics everywhere."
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
                                    cornerRadius = 16.dp,
                                    tintColor = if (sel) activeUiAccent else Color.White,
                                    tintStrength = if (sel) 0.36f else 0.06f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) ClassicSpotifyHighlight else ClassicSpotifyCard)
                            }
                        )
                        .lgPress(cornerRadius = 16.dp) {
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
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp).lgGlassEnter(2)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ClassicSpotifyDarkSurface)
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
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) Color(0xFF1E3242) else ClassicSpotifyCard)
                            )
                            .lgPress(cornerRadius = 50.dp) {
                                LiquidGlassDesignStore.update(context) { it.copy(colorTheme = theme) }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(Color(theme.swatchHex), Color(theme.secondaryHex)))
                                )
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

        // 3B. Dedicated Hyper-Realistic Bottom Navigation Bar Studio (Live Preview + 14 Sliders)
        BottomNavLiquidGlassSlidersCard(state = state, vm = vm)

        // 4. One-Tap Glass Presets & Optical Engine Tuning
        val tuningMod = if (lgRuntime.isActive) {
            Modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp).lgGlassEnter(3)
        } else {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ClassicSpotifyDarkSurface)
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

            val dockOrientCanToggle = bottomBarOrientStatus.hardwareSupported &&
                bottomBarOrientStatus.runtimePausedReason(isEn) == null
            val dockOrientSubtitle = when {
                !bottomBarOrientStatus.hardwareSupported -> str.t(
                    "לא נתמך במכשיר זה • ${bottomBarOrientStatus.hw.sensorLabelHe}",
                    "Not supported on this device • ${bottomBarOrientStatus.hw.sensorLabelEn}"
                )
                bottomBarOrientStatus.runtimePausedReason(isEn) != null ->
                    bottomBarOrientStatus.runtimePausedReason(isEn).orEmpty()
                else -> str.t(
                    "כיוון ההשתקפות וההברקה בסרגל התחתון מותאם בזמן אמת לכיוון המכשיר • ${bottomBarOrientStatus.hw.sensorLabelHe}",
                    "Bottom bar reflection direction dynamically follows device orientation • ${bottomBarOrientStatus.hw.sensorLabelEn}"
                )
            }
            LiquidGlassToggleRow(
                title = str.t("התאמת כיוון ההשתקפות לפי כיוון המכשיר בסרגל התחתון (מכשירים תומכים)", "Bottom Bar Reflection Direction by Device Orientation (Supported Devices)"),
                subtitle = dockOrientSubtitle,
                checked = bottomBarOrientStatus.effectiveActive,
                enabled = dockOrientCanToggle,
                subtitleColor = if (!dockOrientCanToggle) Color(0xFFFFC107) else SpotifySubtle,
                accentColor = activeUiAccent
            ) { on ->
                if (bottomBarOrientStatus.hardwareSupported) {
                    LiquidGlassDesignStore.update(context) {
                        it.copy(dockOrientationReflectionEnabled = on, tiltReactivityEnabled = on)
                    }
                }
            }

            val dockRefrTiltCanToggle = bottomBarRefrTiltStatus.hardwareSupported &&
                bottomBarRefrTiltStatus.runtimePausedReason(isEn) == null
            val dockRefrTiltSubtitle = when {
                !bottomBarRefrTiltStatus.hardwareSupported -> str.t(
                    "לא נתמך במכשיר זה • ${bottomBarRefrTiltStatus.hw.sensorLabelHe}",
                    "Not supported on this device • ${bottomBarRefrTiltStatus.hw.sensorLabelEn}"
                )
                bottomBarRefrTiltStatus.runtimePausedReason(isEn) != null ->
                    bottomBarRefrTiltStatus.runtimePausedReason(isEn).orEmpty()
                else -> str.t(
                    "כיוון שבירת האור ועיוות הכתב שמתחת לסרגל התחתון נע לפי הטיית וכיוון המכשיר • ${bottomBarRefrTiltStatus.hw.sensorLabelHe}",
                    "Underlying text refraction & distortion under the bottom bar bends with device orientation • ${bottomBarRefrTiltStatus.hw.sensorLabelEn}"
                )
            }
            LiquidGlassToggleRow(
                title = str.t("התאמת כיוון עיוות הכתב שמתחת לפי כיוון המכשיר (מכשירים תומכים)", "Underlying Text Distortion Direction by Device Orientation (Supported Devices)"),
                subtitle = dockRefrTiltSubtitle,
                checked = bottomBarRefrTiltStatus.effectiveActive,
                enabled = dockRefrTiltCanToggle,
                subtitleColor = if (!dockRefrTiltCanToggle) Color(0xFFFFC107) else SpotifySubtle,
                accentColor = activeUiAccent
            ) { on ->
                if (bottomBarRefrTiltStatus.hardwareSupported) {
                    LiquidGlassDesignStore.update(context) {
                        it.copy(dockRefractionTiltDirectionEnabled = on)
                    }
                }
            }

            val allTiltCanToggle = allElementsTiltStatus.hardwareSupported &&
                lgPrefs.tiltReactivityEnabled &&
                allElementsTiltStatus.runtimePausedReason(isEn) == null
            val allTiltSubtitle = when {
                !allElementsTiltStatus.hardwareSupported -> allElementsTiltStatus.hw.reason(isEn)
                !lgPrefs.tiltReactivityEnabled -> str.t(
                    "הפעל קודם את חיישן התנועה למעלה • ${allElementsTiltStatus.hw.reasonHe}",
                    "Enable bottom bar motion sensor above first • ${allElementsTiltStatus.hw.reasonEn}"
                )
                allElementsTiltStatus.runtimePausedReason(isEn) != null ->
                    allElementsTiltStatus.runtimePausedReason(isEn).orEmpty()
                else -> str.t(
                    "כל הכרטיסים, הכפתורים והרקע מגיבים להטיית המסך • ${allElementsTiltStatus.hw.reasonHe}",
                    "All glass cards, pills & aura react to screen tilt • ${allElementsTiltStatus.hw.reasonEn}"
                )
            }
            LiquidGlassToggleRow(
                title = str.t("התאמת כל האלמנטים לכיוון המסך (מעבד תומך בלבד)", "All Elements React to Screen Tilt (Supported CPU Only)"),
                subtitle = allTiltSubtitle,
                checked = allElementsTiltStatus.effectiveActive,
                enabled = allTiltCanToggle,
                subtitleColor = when {
                    !allElementsTiltStatus.hardwareSupported -> Color(0xFFFFC107)
                    allElementsTiltStatus.runtimePausedReason(isEn) != null -> Color(0xFFFFC107)
                    else -> SpotifySubtle
                },
                accentColor = activeUiAccent
            ) { on ->
                if (allElementsTiltStatus.hardwareSupported) {
                    LiquidGlassDesignStore.update(context) { it.copy(allElementsTiltReactivityEnabled = on) }
                }
            }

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
    accentColor: Color = ClassicSpotifyGreen,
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
    enabled: Boolean = true,
    subtitleColor: Color = SpotifySubtle,
    accentColor: Color = ClassicSpotifyGreen,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                title,
                color = if (enabled) SpotifyWhite else SpotifyWhite.copy(alpha = 0.58f),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle.isNotBlank()) Text(subtitle, color = subtitleColor, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = accentColor)
        )
    }
}

/**
 * Complete Photorealistic Bottom Navigation Bar Optical Studio Card:
 * - Interactive 4-tab live mini-preview responding instantaneously to every slider
 * - 4 one-tap material presets (iOS 26 Crystal, Pure Water Drop, Frosted Sapphire, Prism Cinema)
 * - 14 dedicated sliders covering Blur, Refraction, Chromatic Dispersion, Droplet Zoom,
 *   Studio Reflections, Rim Sheen, Bevel Thickness, Clarity, Shadow/Caustics, Shimmer Speed,
 *   Tilt Sensitivity, Corner Roundness, Floating Side Margins & Droplet Elasticity.
 */
@Composable
fun BottomNavLiquidGlassSlidersCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val lgPrefs by LiquidGlassDesignStore.prefs.collectAsState()
    val lgRuntime = LocalLiquidGlass.current
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        LiquidGlassDesignStore.ensureLoaded(context)
        LowEndDeviceTurboBooster.ensureLoaded(context)
        SonifySmartPrefsStore.ensureLoaded(context)
    }
    val dockOrientStatus = remember(lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassOrientationGuard.evaluateBottomBarRuntime(
            context = context,
            prefs = lgPrefs,
            isLowEndTurboActive = turboPolicy.isLowEndActive,
            performanceMode = smartUx.performanceMode
        )
    }
    val dockRefrTiltStatus = remember(lgPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassOrientationGuard.evaluateBottomBarRefractionTiltRuntime(
            context = context,
            prefs = lgPrefs,
            isLowEndTurboActive = turboPolicy.isLowEndActive,
            performanceMode = smartUx.performanceMode
        )
    }
    val previewSensorActive = dockOrientStatus.effectiveActive || dockRefrTiltStatus.effectiveActive
    var previewOrientX by remember { mutableFloatStateOf(0f) }
    var previewOrientY by remember { mutableFloatStateOf(0f) }
    val latestPreviewSens by rememberUpdatedState(lgPrefs.dockTiltSensitivity.coerceIn(0.25f, 1.80f))
    DisposableEffect(context, previewSensorActive) {
        if (!previewSensorActive) {
            previewOrientX = 0f
            previewOrientY = 0f
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }
        val rotMat = FloatArray(9)
        val remapMat = FloatArray(9)
        val refMat = FloatArray(9)
        var hasRefMat = false
        var lastPreviewRot = -1
        var baseZ = Float.NaN
        fun reorthonormalizePreviewRef(m: FloatArray) {
            var c2x = m[2]; var c2y = m[5]; var c2z = m[8]
            val l2 = sqrt((c2x * c2x + c2y * c2y + c2z * c2z).toDouble()).toFloat().coerceAtLeast(1e-5f)
            c2x /= l2; c2y /= l2; c2z /= l2
            var c0x = m[0]; var c0y = m[3]; var c0z = m[6]
            val dot02 = c0x * c2x + c0y * c2y + c0z * c2z
            c0x -= dot02 * c2x; c0y -= dot02 * c2y; c0z -= dot02 * c2z
            val l0 = sqrt((c0x * c0x + c0y * c0y + c0z * c0z).toDouble()).toFloat().coerceAtLeast(1e-5f)
            c0x /= l0; c0y /= l0; c0z /= l0
            val c1x = c2y * c0z - c2z * c0y
            val c1y = c2z * c0x - c2x * c0z
            val c1z = c2x * c0y - c2y * c0x
            m[0] = c0x; m[3] = c0y; m[6] = c0z
            m[1] = c1x; m[4] = c1y; m[7] = c1z
            m[2] = c2x; m[5] = c2y; m[8] = c2z
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val vals = event.values
                if (vals.size < 3) return
                val sens = latestPreviewSens
                val rot = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display?.rotation ?: Surface.ROTATION_0
                    else @Suppress("DEPRECATION") (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                }.getOrDefault(Surface.ROTATION_0)
                val targetX: Float
                val targetY: Float
                if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR || event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(rotMat, vals)
                    val (axX, axY) = when (rot) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    SensorManager.remapCoordinateSystem(rotMat, axX, axY, remapMat)
                    if (!hasRefMat || rot != lastPreviewRot) {
                        remapMat.copyInto(refMat)
                        hasRefMat = true
                        lastPreviewRot = rot
                    }
                    val vx = remapMat[0] * refMat[2] + remapMat[3] * refMat[5] + remapMat[6] * refMat[8]
                    val vy = remapMat[1] * refMat[2] + remapMat[4] * refMat[5] + remapMat[7] * refMat[8]
                    val vz = remapMat[2] * refMat[2] + remapMat[5] * refMat[5] + remapMat[8] * refMat[8]
                    val angleX = atan2(vx.toDouble(), vz.coerceAtLeast(0.25f).toDouble()).toFloat()
                    val angleY = atan2((-vy).toDouble(), vz.coerceAtLeast(0.25f).toDouble()).toFloat()

                    val dR00 = refMat[0] * remapMat[0] + refMat[3] * remapMat[3] + refMat[6] * remapMat[6]
                    val dR11 = refMat[1] * remapMat[1] + refMat[4] * remapMat[4] + refMat[7] * remapMat[7]
                    val dR10 = refMat[1] * remapMat[0] + refMat[4] * remapMat[3] + refMat[7] * remapMat[6]
                    val dR01 = refMat[0] * remapMat[1] + refMat[3] * remapMat[4] + refMat[6] * remapMat[7]
                    val steerZ = atan2((dR10 - dR01).toDouble(), (dR00 + dR11).coerceAtLeast(0.05f).toDouble()).toFloat()
                    val uprightFactor = abs(remapMat[7]).coerceIn(0f, 1f)

                    for (idx in 0 until 9) {
                        refMat[idx] += (remapMat[idx] - refMat[idx]) * 0.014f
                    }
                    reorthonormalizePreviewRef(refMat)

                    targetX = ((angleX * 1.45f + steerZ * 0.55f * uprightFactor) * sens).coerceIn(-1f, 1f)
                    targetY = ((angleY * 1.45f) * sens).coerceIn(-1f, 1f)
                } else {
                    val orientedX = when (rot) {
                        Surface.ROTATION_90 -> -vals[1]
                        Surface.ROTATION_180 -> -vals[0]
                        Surface.ROTATION_270 -> vals[1]
                        else -> vals[0]
                    }
                    val gz = vals[2]
                    if (baseZ.isNaN()) baseZ = gz else baseZ = baseZ * 0.996f + gz * 0.004f
                    targetX = ((orientedX / 2.8f) * sens).coerceIn(-1f, 1f)
                    targetY = (((gz - baseZ) / 2.3f) * sens).coerceIn(-1f, 1f)
                }
                previewOrientX += (targetX - previewOrientX) * 0.24f
                previewOrientY += (targetY - previewOrientY) * 0.24f
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        runCatching { sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) }
        onDispose { runCatching { sm.unregisterListener(listener) } }
    }

    val activeUiAccent = lgAccent()
    val secondaryUiAccent = lgSecondary()

    var previewSelectedTab by remember { mutableIntStateOf(0) }
    var shimmerTick by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lgPrefs.dockShimmerSpeed) {
        if (lgPrefs.dockShimmerSpeed <= 0.01f) {
            shimmerTick = 0f
            return@LaunchedEffect
        }
        val periodSec = (7.2f / lgPrefs.dockShimmerSpeed.coerceIn(0.15f, 2.0f))
        var startNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (startNs == 0L) startNs = frameNs
                val elapsedSec = (frameNs - startNs) / 1_000_000_000f
                shimmerTick = (elapsedSec / periodSec) % 1f
            }
        }
    }

    val previewLensPos by animateFloatAsState(
        targetValue = previewSelectedTab.toFloat(),
        animationSpec = spring(
            dampingRatio = (0.76f - (lgPrefs.dockLensPhysicsBounce - 0.3f) * 0.22f).coerceIn(0.42f, 0.85f),
            stiffness = 360f
        ),
        label = "preview_dock_lens"
    )

    var showGeometryGroup by remember { mutableStateOf(true) }
    var showReflectionsGroup by remember { mutableStateOf(true) }
    var showOpticsGroup by remember { mutableStateOf(true) }

    val cardMod = if (lgRuntime.isActive) {
        modifier.fillMaxWidth().liquidGlassCard(cornerRadius = 20.dp).lgGlassEnter(2)
    } else {
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ClassicSpotifyDarkSurface)
    }

    Column(modifier = cardMod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Tune, null, tint = activeUiAccent, modifier = Modifier.size(20.dp))
                Column {
                    Text(
                        str.t("התאמת סרגל הניווט התחתון", "Bottom Navigation Glass Studio"),
                        color = activeUiAccent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Text(
                        str.t("14 מחוונים לריאליזם, טשטוש, השתקפויות, עובי ותנועה", "14 live controls for blur, refraction, reflections, thickness & motion"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Interactive Live Mini-Preview of the Floating Glass Dock over Colorful Album Backdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0A0D16))
        ) {
            // Vivid mock background cards so the user immediately sees clarity, blur, shadow & bevel refraction
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Color(0xFFD9178B) to Color(0xFF591447),
                    Color(0xFF0E74E8) to Color(0xFF0D2857),
                    Color(0xFF2FA9F5) to Color(0xFF0A0D1C),
                    Color(0xFFE67E22) to Color(0xFF4D2407)
                ).forEachIndexed { idx, (c1, c2) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(c1, c2)))
                    ) {
                        Column(
                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val mockBendShiftX = if (dockRefrTiltStatus.effectiveActive) (previewOrientX * 7.5f * lgPrefs.dockRefractionIntensity).coerceIn(-12f, 12f) else 0f
                            val mockBendShiftY = if (dockRefrTiltStatus.effectiveActive) (previewOrientY * 4.5f * lgPrefs.dockRefractionIntensity).coerceIn(-7f, 7f) else 0f
                            Box(
                                Modifier
                                    .width(34.dp)
                                    .height(5.dp)
                                    .graphicsLayer {
                                        translationX = mockBendShiftX
                                        translationY = mockBendShiftY
                                    }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.78f))
                            )
                            Box(
                                Modifier
                                    .width(22.dp)
                                    .height(4.dp)
                                    .graphicsLayer {
                                        translationX = mockBendShiftX * 0.75f
                                        translationY = mockBendShiftY * 0.75f
                                    }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.46f))
                            )
                        }
                    }
                }
            }

            // Live Floating Dock Preview synced with all 14 bottom-bar sliders
            val previewMargin = lgPrefs.dockHorizontalMarginDp.coerceIn(4f, 28f).dp
            val previewCornerPct = lgPrefs.dockCornerRoundness.coerceIn(0.45f, 1.0f)
            val previewIcons = remember(isEn) {
                listOf(
                    Icons.Rounded.Home to if (isEn) "Home" else "בית",
                    Icons.Rounded.Search to if (isEn) "Search" else "חיפוש",
                    Icons.Rounded.LibraryMusic to if (isEn) "Library" else "ספרייה",
                    Icons.Rounded.Add to if (isEn) "Create" else "יצירה"
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = previewMargin, vertical = 10.dp)
                    .height(54.dp)
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val cornerR = (h / 2f) * previewCornerPct
                    val cr = CornerRadius(cornerR, cornerR)
                    val phaseRad = shimmerTick * 2f * PI.toFloat()
                    val lx = (sin(phaseRad) * 0.28f + if (dockOrientStatus.effectiveActive) previewOrientX * 0.78f else 0f).coerceIn(-1f, 1f)
                    val ly = if (dockOrientStatus.effectiveActive) previewOrientY.coerceIn(-1f, 1f) else 0f
                    val shadowAmt = lgPrefs.dockElevationShadow.coerceIn(0f, 1.5f)
                    val refl = lgPrefs.dockReflectionIntensity.coerceIn(0f, 1.6f)
                    val rim = lgPrefs.dockRimBrightness.coerceIn(0.1f, 1.6f)
                    val chroma = lgPrefs.dockChromaticDispersion.coerceIn(0f, 1.6f)
                    val thick = lgPrefs.dockBevelThickness.coerceIn(0.45f, 1.6f)
                    val blur = lgPrefs.dockBlurStrength.coerceIn(0f, 1.4f)
                    val clarity = lgPrefs.dockTransparency.coerceIn(0.20f, 0.95f)

                    // Floating elevation contact shadow
                    if (shadowAmt > 0.02f) {
                        drawRoundRect(
                            color = Color.Black.copy(alpha = (0.34f * shadowAmt).coerceAtMost(0.65f)),
                            topLeft = Offset(0f, 4.dp.toPx()),
                            size = Size(w, h),
                            cornerRadius = cr
                        )
                    }

                    // Smoked / Frosted Glass Body (darker when low clarity or high blur)
                    val bodyAlpha = (0.28f + (1f - clarity) * 0.46f + blur * 0.14f).coerceIn(0.20f, 0.84f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color(0xFF28344B).copy(alpha = bodyAlpha * 0.92f),
                            0.55f to Color(0xFF121826).copy(alpha = bodyAlpha),
                            1f to Color(0xFF0B0F19).copy(alpha = (bodyAlpha * 1.08f).coerceAtMost(0.90f))
                        ),
                        size = size,
                        cornerRadius = cr
                    )

                    // Smooth Studio Reflection Dome across full height (no harsh seam!)
                    if (refl > 0.02f) {
                        val sheenX = w * (0.5f + lx * 0.45f)
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = (0.16f * refl).coerceAtMost(0.32f)),
                                0.55f to activeUiAccent.copy(alpha = (0.06f * refl).coerceAtMost(0.14f)),
                                1f to Color.Transparent,
                                center = Offset(sheenX, h * (0.12f + ly * 0.32f).coerceIn(0.02f, 0.92f)),
                                radius = w * 0.46f
                            ),
                            size = size,
                            cornerRadius = cr
                        )
                    }

                    // Active Droplet Lens Pill
                    val slotW = w / 4f
                    val pillW = (slotW - 6.dp.toPx()).coerceAtLeast(36.dp.toPx())
                    val pillH = h - 8.dp.toPx()
                    val cx = slotW * (previewLensPos + 0.5f)
                    val pLeft = (cx - pillW / 2f).coerceIn(3.dp.toPx(), (w - pillW - 3.dp.toPx()).coerceAtLeast(3.dp.toPx()))
                    val pTop = (h - pillH) / 2f
                    val pCorner = CornerRadius((pillH / 2f) * previewCornerPct, (pillH / 2f) * previewCornerPct)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = (0.20f + 0.08f * refl).coerceAtMost(0.36f)),
                            0.55f to Color.White.copy(alpha = 0.07f),
                            1f to activeUiAccent.copy(alpha = (0.12f * refl).coerceAtMost(0.24f)),
                            startY = pTop,
                            endY = pTop + pillH
                        ),
                        topLeft = Offset(pLeft, pTop),
                        size = Size(pillW, pillH),
                        cornerRadius = pCorner
                    )

                    // Droplet Tangential Rim & Chromatic Edge
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.68f * rim).coerceAtMost(0.98f)),
                                Color(0xFF7BE8FF).copy(alpha = (0.34f * chroma * rim).coerceAtMost(0.65f)),
                                Color(0xFFD6A8FF).copy(alpha = (0.32f * chroma * rim).coerceAtMost(0.60f))
                            ),
                            start = Offset(pLeft, pTop),
                            end = Offset(pLeft + pillW, pTop + pillH)
                        ),
                        topLeft = Offset(pLeft, pTop),
                        size = Size(pillW, pillH),
                        cornerRadius = pCorner,
                        style = Stroke(width = (1.1f * thick).coerceIn(0.8f, 2.0f).dp.toPx())
                    )

                    // 3-Band Outer Thick-Glass Rim (Outer Specular + Recessed Inner Wall)
                    val outerW = (1.0f * thick).coerceIn(0.75f, 1.9f).dp.toPx()
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.58f * rim).coerceAtMost(0.95f)),
                                activeUiAccent.copy(alpha = (0.24f * chroma * rim).coerceAtMost(0.50f)),
                                Color.White.copy(alpha = (0.14f * rim).coerceAtMost(0.28f)),
                                secondaryUiAccent.copy(alpha = (0.32f * chroma * rim).coerceAtMost(0.58f))
                            ),
                            start = Offset(w * (0.5f + lx * 0.5f), h * (0.5f + (ly - 0.5f) * 0.55f)),
                            end = Offset(w * (0.5f - lx * 0.5f), h * (0.5f - (ly - 0.5f) * 0.55f))
                        ),
                        topLeft = Offset(outerW / 2f, outerW / 2f),
                        size = Size((w - outerW).coerceAtLeast(1f), (h - outerW).coerceAtLeast(1f)),
                        cornerRadius = cr,
                        style = Stroke(width = outerW)
                    )

                    // Tangential Specular Arc hugging strictly along the top curved bevel (no cross spikes!)
                    val hotX = w * (0.5f + lx * 0.38f)
                    val hotY = if (ly <= 0.32f) outerW else (h - outerW)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.86f * rim).coerceAtMost(1f)),
                            0.35f to Color(0xFFE6FAFF).copy(alpha = (0.36f * rim).coerceAtMost(0.62f)),
                            1f to Color.Transparent,
                            center = Offset(hotX, hotY),
                            radius = w * 0.26f
                        ),
                        topLeft = Offset(outerW / 2f, outerW / 2f),
                        size = Size((w - outerW).coerceAtLeast(1f), (h - outerW).coerceAtLeast(1f)),
                        cornerRadius = cr,
                        style = Stroke(width = (1.4f * thick).coerceIn(1.0f, 2.4f).dp.toPx())
                    )
                }

                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    previewIcons.forEachIndexed { idx, (iconVec, lbl) ->
                        val sel = idx == previewSelectedTab
                        val iconZoom = if (sel) 1f + (0.04f + 0.08f * lgPrefs.dockLensMagnification.coerceIn(0f, 1.5f)) else 1f
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { previewSelectedTab = idx },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                iconVec,
                                contentDescription = lbl,
                                tint = if (sel) Color.White else Color.White.copy(alpha = 0.62f),
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconZoom
                                        scaleY = iconZoom
                                    }
                            )
                            Text(
                                lbl,
                                color = if (sel) Color.White else Color.White.copy(alpha = 0.62f),
                                fontSize = 9.5.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 1-Tap Bottom Bar Material Presets
        Text(
            str.t("סגנונות ריאליזם מוכנים לסרגל התחתון:", "1-Tap Bottom Bar Glass Presets:"),
            color = SpotifySubtle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(BottomNavGlassPreset.entries) { preset ->
                AssistChip(
                    onClick = {
                        LiquidGlassDesignStore.applyBottomNavPreset(context, preset)
                        SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS) }
                        vm.notifyStatus(str.t("סרגל תחתון: ${preset.labelHe}", "Bottom bar: ${preset.labelEn}"))
                    },
                    leadingIcon = { Icon(Icons.Rounded.WaterDrop, null, tint = activeUiAccent, modifier = Modifier.size(15.dp)) },
                    label = { Text(preset.label(isEn), fontSize = 12.sp) }
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        // GROUP 1: Optics, Blur & Refraction
        BottomNavSliderGroupHeader(
            title = str.t("אופטיקה, טשטוש ועיוות הכתב (6)", "Optics, Blur & Text Distortion (6)"),
            expanded = showOpticsGroup,
            accentColor = activeUiAccent,
            onToggle = { showOpticsGroup = !showOpticsGroup }
        )
        AnimatedVisibility(visible = showOpticsGroup) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val inlineRefrCanToggle = dockRefrTiltStatus.hardwareSupported &&
                    dockRefrTiltStatus.runtimePausedReason(isEn) == null
                val inlineRefrSub = when {
                    !dockRefrTiltStatus.hardwareSupported -> str.t(
                        "לא נתמך במכשיר זה • ${dockRefrTiltStatus.hw.sensorLabelHe}",
                        "Not supported on this device • ${dockRefrTiltStatus.hw.sensorLabelEn}"
                    )
                    dockRefrTiltStatus.runtimePausedReason(isEn) != null ->
                        dockRefrTiltStatus.runtimePausedReason(isEn).orEmpty()
                    else -> str.t(
                        "מטה את כיוון עיוות הכתב ושבירת האור שמתחת לסרגל לפי כיוון המכשיר • ${dockRefrTiltStatus.hw.sensorLabelHe}",
                        "Bends underlying text distortion direction with device orientation • ${dockRefrTiltStatus.hw.sensorLabelEn}"
                    )
                }
                LiquidGlassToggleRow(
                    title = str.t("התאמת כיוון עיוות הכתב שמתחת לפי כיוון המכשיר (מכשירים תומכים)", "Underlying Text Distortion Direction by Device Orientation (Supported Devices)"),
                    subtitle = inlineRefrSub,
                    checked = dockRefrTiltStatus.effectiveActive,
                    enabled = inlineRefrCanToggle,
                    subtitleColor = if (!inlineRefrCanToggle) Color(0xFFFFC107) else SpotifySubtle,
                    accentColor = activeUiAccent
                ) { on ->
                    if (dockRefrTiltStatus.hardwareSupported) {
                        LiquidGlassDesignStore.update(context) {
                            it.copy(dockRefractionTiltDirectionEnabled = on)
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                LiquidGlassSliderRow(
                    title = str.t("טשטוש אופטי של הרקע (Frosted Blur)", "Optical Background Blur"),
                    valueText = "${(lgPrefs.dockBlurStrength * 100f).roundToInt()}%",
                    value = lgPrefs.dockBlurStrength,
                    range = 0f..1.40f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockBlurStrength = v) } }

                LiquidGlassSliderRow(
                    title = str.t("שקיפות וצלילות גוף הסרגל", "Dock Glass Clarity (Smoked ↔ Crystal)"),
                    valueText = "${(lgPrefs.dockTransparency * 100f).roundToInt()}%",
                    value = lgPrefs.dockTransparency,
                    range = 0.20f..0.95f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockTransparency = v) } }

                LiquidGlassSliderRow(
                    title = str.t("עיוות ושבירת אור בשפת הזכוכית", "Snell Edge Refraction"),
                    valueText = "${(lgPrefs.dockRefractionIntensity * 100f).roundToInt()}%",
                    value = lgPrefs.dockRefractionIntensity,
                    range = 0.20f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockRefractionIntensity = v) } }

                LiquidGlassSliderRow(
                    title = str.t("פיזור פריזמטי צבעוני (RGB Dispersion)", "Prismatic RGB Dispersion"),
                    valueText = "${(lgPrefs.dockChromaticDispersion * 100f).roundToInt()}%",
                    value = lgPrefs.dockChromaticDispersion,
                    range = 0f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockChromaticDispersion = v) } }

                LiquidGlassSliderRow(
                    title = str.t("הגדלת עדשת הטיפה הפעילה", "Active Droplet Lens Magnification"),
                    valueText = "${(lgPrefs.dockLensMagnification * 100f).roundToInt()}%",
                    value = lgPrefs.dockLensMagnification,
                    range = 0f..1.50f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockLensMagnification = v) } }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        // GROUP 2: Reflections, Thickness & Glint
        BottomNavSliderGroupHeader(
            title = str.t("השתקפויות, כיוון מכשיר ונצנוץ (6)", "Reflections, Orientation & Shimmer (6)"),
            expanded = showReflectionsGroup,
            accentColor = activeUiAccent,
            onToggle = { showReflectionsGroup = !showReflectionsGroup }
        )
        AnimatedVisibility(visible = showReflectionsGroup) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val inlineOrientCanToggle = dockOrientStatus.hardwareSupported &&
                    dockOrientStatus.runtimePausedReason(isEn) == null
                val inlineOrientSub = when {
                    !dockOrientStatus.hardwareSupported -> str.t(
                        "לא נתמך במכשיר זה • ${dockOrientStatus.hw.sensorLabelHe}",
                        "Not supported on this device • ${dockOrientStatus.hw.sensorLabelEn}"
                    )
                    dockOrientStatus.runtimePausedReason(isEn) != null ->
                        dockOrientStatus.runtimePausedReason(isEn).orEmpty()
                    else -> str.t(
                        "מתאים את זווית ההשתקפות בסרגל לפי כיוון המכשיר • ${dockOrientStatus.hw.sensorLabelHe}",
                        "Adjusts bottom bar reflection angle by device orientation • ${dockOrientStatus.hw.sensorLabelEn}"
                    )
                }
                LiquidGlassToggleRow(
                    title = str.t("התאמת כיוון ההשתקפות לפי כיוון המכשיר (מכשירים תומכים)", "Reflection Direction by Device Orientation (Supported Devices)"),
                    subtitle = inlineOrientSub,
                    checked = dockOrientStatus.effectiveActive,
                    enabled = inlineOrientCanToggle,
                    subtitleColor = if (!inlineOrientCanToggle) Color(0xFFFFC107) else SpotifySubtle,
                    accentColor = activeUiAccent
                ) { on ->
                    if (dockOrientStatus.hardwareSupported) {
                        LiquidGlassDesignStore.update(context) {
                            it.copy(dockOrientationReflectionEnabled = on, tiltReactivityEnabled = on)
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                LiquidGlassSliderRow(
                    title = str.t("השתקפויות סביבה ו-Fresnel", "Studio Environment & Fresnel Reflections"),
                    valueText = "${(lgPrefs.dockReflectionIntensity * 100f).roundToInt()}%",
                    value = lgPrefs.dockReflectionIntensity,
                    range = 0f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockReflectionIntensity = v) } }

                LiquidGlassSliderRow(
                    title = str.t("עוצמת שפת הזכוכית וברק קצה", "Specular Rim Sheen & Edge Gleam"),
                    valueText = "${(lgPrefs.dockRimBrightness * 100f).roundToInt()}%",
                    value = lgPrefs.dockRimBrightness,
                    range = 0.10f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockRimBrightness = v) } }

                LiquidGlassSliderRow(
                    title = str.t("עובי ועומק שפת הזכוכית (3D Bevel)", "3D Glass Bevel Thickness"),
                    valueText = "${(lgPrefs.dockBevelThickness * 100f).roundToInt()}%",
                    value = lgPrefs.dockBevelThickness,
                    range = 0.45f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockBevelThickness = v) } }

                LiquidGlassSliderRow(
                    title = str.t("צל ריחוף ותאורה קאוסטית תחתונה", "Floating Shadow & Lower Caustics"),
                    valueText = "${(lgPrefs.dockElevationShadow * 100f).roundToInt()}%",
                    value = lgPrefs.dockElevationShadow,
                    range = 0f..1.50f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockElevationShadow = v) } }

                LiquidGlassSliderRow(
                    title = str.t("מהירות גלישת ההשתקפות החיה", "Live Light-Sweep Shimmer Speed"),
                    valueText = if (lgPrefs.dockShimmerSpeed <= 0.02f) str.t("כבוי", "Off") else "${(lgPrefs.dockShimmerSpeed * 100f).roundToInt()}%",
                    value = lgPrefs.dockShimmerSpeed,
                    range = 0f..1.60f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockShimmerSpeed = v) } }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        // GROUP 3: Shape, Dimensions, Sensor & Liquid Physics
        BottomNavSliderGroupHeader(
            title = str.t("צורה, מידות, חיישן ופיזיקה (4)", "Shape, Margins, Tilt & Physics (4)"),
            expanded = showGeometryGroup,
            accentColor = activeUiAccent,
            onToggle = { showGeometryGroup = !showGeometryGroup }
        )
        AnimatedVisibility(visible = showGeometryGroup) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LiquidGlassSliderRow(
                    title = str.t("רגישות חיישן ההטיה (ג׳יירו)", "Tilt Sensor Reactivity Sensitivity"),
                    valueText = "${(lgPrefs.dockTiltSensitivity * 100f).roundToInt()}%",
                    value = lgPrefs.dockTiltSensitivity,
                    range = 0.25f..1.80f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockTiltSensitivity = v) } }

                LiquidGlassSliderRow(
                    title = str.t("גמישות ונוזליות הטיפה במעבר", "Droplet Elasticity & Jelly Bounce"),
                    valueText = "${(lgPrefs.dockLensPhysicsBounce * 100f).roundToInt()}%",
                    value = lgPrefs.dockLensPhysicsBounce,
                    range = 0.30f..1.50f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockLensPhysicsBounce = v) } }

                LiquidGlassSliderRow(
                    title = str.t("עיגול פינות הסרגל התחתון", "Bottom Bar Corner Roundness"),
                    valueText = "${(lgPrefs.dockCornerRoundness * 100f).roundToInt()}%",
                    value = lgPrefs.dockCornerRoundness,
                    range = 0.45f..1.00f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockCornerRoundness = v) } }

                LiquidGlassSliderRow(
                    title = str.t("שוליים מהצדדים (ריחוף)", "Floating Side Margins"),
                    valueText = "${lgPrefs.dockHorizontalMarginDp.roundToInt()}dp",
                    value = lgPrefs.dockHorizontalMarginDp,
                    range = 4f..28f,
                    accentColor = activeUiAccent
                ) { v -> LiquidGlassDesignStore.update(context) { it.copy(dockHorizontalMarginDp = v) } }
            }
        }

        OutlinedButton(
            onClick = {
                LiquidGlassDesignStore.resetBottomNavDefaults(context)
                vm.notifyStatus(str.t("מחווני הסרגל התחתון אופסו ל-iOS 26 קריסטל", "Bottom bar sliders reset to iOS 26 Crystal"))
            },
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.RestartAlt, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(str.t("אפס מחווני סרגל תחתון לברירת מחדל", "Reset Bottom Bar Sliders to Defaults"), color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun BottomNavSliderGroupHeader(
    title: String,
    expanded: Boolean,
    accentColor: Color,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = accentColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = SpotifySubtle,
            modifier = Modifier.size(20.dp)
        )
    }
}
