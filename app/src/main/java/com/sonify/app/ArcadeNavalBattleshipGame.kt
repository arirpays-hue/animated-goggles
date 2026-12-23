@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

// =====================================================================
// GAME 2: LIVING MARITIME WORLD NAVAL BATTLESHIP HD V11.1 — WEBP OPTIMIZED + SUNLIT SEABED CAUSTICS, 1-CELL GUNBOATS & PROGRESSION
// - 56 Photorealistic Nano Banana Pro 3 HD Models & Animations (assets/naval_hd/):
//     * 5 Intact Warships + 5 Dedicated Battle-Damaged Sunk Ship Wrecks
//     * 4-Frame Animated Jumping Dolphins + 6-Frame Animated Flapping Seagulls
//     * 6-Frame Volumetric Naval Oil Fire & Smoke Crossfading at 60 FPS
//     * 5 Distinct Projectiles (Cruise Missile, Salvo Rocket, Enemy Missile,
//       Underwater Torpedo, Aerial Bomb) + Twin Stealth Fighter Jets
//     * 6 Marine Wildlife Models (2-Frame Whale, 2-Frame Manta, Shark, Turtle)
//     * Patrol Helicopter (Body + 60 FPS Spinning Rotor), Rescue Lifeboat,
//       Charred Wreckage Debris, Corner Buoys, Sonar Beacon, Orbital Satellite
//     * 5 Biome-Specific Islands (Tropical, Arctic Iceberg, Volcano, Atoll, Cliff)
//       + Photorealistic Water Splash Miss Rings
// - Fair, Strategic & Challenging Enemy Naval AI (Zero Cheating!):
//     * Probability-Density Heatmap Hunt Mode + Axis-Lock Target Tracking
//     * Max 1 Bonus Follow-Up Shot per turn (prevents infinite stunlock!)
//     * Telegraphed Enemy Dual/Triple Artillery Barrages on Stages 2+
//     * Semi-Cloaked Risk-Reward Sea Mines + Expiring Supply Crates (+Repair!)
// - Permanently Fixed Non-Overlapping Bottom 5-Weapon Tactical Arsenal Dock!
// =====================================================================

private enum class WarshipClass { CARRIER, BATTLESHIP, DESTROYER, SUBMARINE, CORVETTE, GUNBOAT }

private val CAUSTICS_SCREEN_MODE = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
private val CAUSTICS_ADD_MODE = PorterDuffXfermode(PorterDuff.Mode.ADD)

private enum class NavalCameraAngle(val tilt: Float, val labelHe: String, val labelEn: String) {
    TACTICAL_TOP(0.0f, "מבט על", "Top View"),
    COMBAT_25D(0.18f, "מבט 2.5D", "2.5D View");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): NavalCameraAngle = entries[(ordinal + 1) % entries.size]
}

private enum class NavalSeaAtmosphere(
    val labelHe: String,
    val labelEn: String,
    val skyTop: Color,
    val skyBot: Color,
    val oceanOverlay: Color,
    val oceanOverlayAlpha: Float,
    val glintColor: Color,
    val waveAmp: Float,
    val tintR: Float,
    val tintG: Float,
    val tintB: Float,
    val rainAmt: Float = 0f,
    val snowAmt: Float = 0f,
    val fogAmt: Float = 0f,
    val auroraAmt: Float = 0f,
    val nightAmt: Float = 0f,
    val stormAmt: Float = 0f,
    val sunAmt: Float = 0f
) {
    DAYLIGHT("בהיר", "Clear", Color(0xFF041C2E), Color(0xFF02111D), Color(0xFF0A4D73), 0.13f, Color(0xFFE0F2FE), 1.0f, 1.00f, 1.00f, 1.00f, sunAmt = 1.0f),
    SUNSET("שקיעה", "Sunset", Color(0xFF281220), Color(0xFF0C0A16), Color(0xFF8C4246), 0.25f, Color(0xFFFDBA74), 1.08f, 1.00f, 0.85f, 0.72f, sunAmt = 0.48f),
    MIST("ערפל ים", "Sea Mist", Color(0xFF0E1F2A), Color(0xFF061018), Color(0xFF2C4858), 0.24f, Color(0xFFCBD5E1), 0.92f, 0.86f, 0.91f, 0.95f, fogAmt = 0.85f, sunAmt = 0.06f),
    STORM("סערה", "Storm", Color(0xFF08121B), Color(0xFF04080E), Color(0xFF0A1B27), 0.34f, Color(0xFF94A3B8), 1.55f, 0.72f, 0.79f, 0.86f, rainAmt = 1.0f, fogAmt = 0.30f, stormAmt = 1.0f),
    NIGHT_OPS("לילה", "Night", Color(0xFF020714), Color(0xFF01040B), Color(0xFF031022), 0.45f, Color(0xFF38BDF8), 0.90f, 0.50f, 0.62f, 0.76f, nightAmt = 1.0f),
    SNOW("שלג", "Snowfall", Color(0xFF0B1F30), Color(0xFF05111C), Color(0xFF1B3F59), 0.22f, Color(0xFFE0F2FE), 1.18f, 0.86f, 0.93f, 1.00f, snowAmt = 1.0f, fogAmt = 0.35f),
    AURORA("זוהר צפוני", "Aurora", Color(0xFF03111C), Color(0xFF010811), Color(0xFF06202C), 0.40f, omniBeatGlassSafeColor(Color(0xFF5EEAD4)), 0.88f, 0.56f, 0.76f, 0.82f, snowAmt = 0.28f, auroraAmt = 1.0f, nightAmt = 0.88f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class BiomeRegion {
    ARCTIC,
    ANTARCTIC,
    TROPICAL,
    MEDITERRANEAN,
    FJORD,
    DESERT,
    VOLCANIC,
    BIOLUMINESCENT,
    ATLANTIC,
    KELP_FOREST,
    MANGROVE_DELTA,
    JAPAN_ARCHIPELAGO,
    CARIBBEAN_PIRATE,
    GREAT_BARRIER_REEF,
    ANCIENT_ATLANTIS,
    NORTH_SEA_OILFIELD,
    MARIANA_TRENCH
}

private enum class IslandStyle { TROPICAL, ATOLL, ICEBERG, VOLCANO, CLIFF }

private data class NavalTheaterBiome(
    val nameHe: String,
    val nameEn: String,
    val region: BiomeRegion,
    val waterTint: Color,
    val islandShore: Color,
    val islandCore: Color,
    val islandStyle: IslandStyle = IslandStyle.TROPICAL,
    val isArcticIce: Boolean = false,
    val isVolcanic: Boolean = false,
    val isBioluminescent: Boolean = false,
    val weatherCycle: List<NavalSeaAtmosphere> = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST)
) {
    fun title(isEn: Boolean) = if (isEn) nameEn else nameHe
    val supportsDolphins: Boolean
        get() = region == BiomeRegion.TROPICAL ||
            region == BiomeRegion.MEDITERRANEAN ||
            region == BiomeRegion.DESERT ||
            region == BiomeRegion.ATLANTIC ||
            region == BiomeRegion.CARIBBEAN_PIRATE ||
            region == BiomeRegion.GREAT_BARRIER_REEF ||
            region == BiomeRegion.ANCIENT_ATLANTIS ||
            region == BiomeRegion.JAPAN_ARCHIPELAGO ||
            region == BiomeRegion.KELP_FOREST
}

private val NAVAL_THEATERS = listOf(
    // --- CORE 17 GLOBAL BIOME THEATERS ---
    NavalTheaterBiome("לגונה טרופית", "Tropical Lagoon", BiomeRegion.TROPICAL, Color(0xFF077280), Color(0xFFF4DFB0), omniBeatGlassSafeColor(Color(0xFF2E7D32)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("ים הפינגווינים האנטארקטי", "Antarctic Penguin Sea", BiomeRegion.ANTARCTIC, Color(0xFF0E4164), Color(0xFFD6F1FF), Color(0xFFF0F9FF), IslandStyle.ICEBERG, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("הים התיכון", "Mediterranean", BiomeRegion.MEDITERRANEAN, Color(0xFF0B5884), Color(0xFFE6C88C), omniBeatGlassSafeColor(Color(0xFF2D6A4F)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("פיורד האמרלד", "Emerald Fjord", BiomeRegion.FJORD, Color(0xFF0B4D4B), Color(0xFF78909C), omniBeatGlassSafeColor(Color(0xFF265344)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("ים סוף הזהוב", "Red Sea Coast", BiomeRegion.DESERT, Color(0xFF14596B), Color(0xFFD9A679), Color(0xFF8C4A32), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.SUNSET)),
    NavalTheaterBiome("שונית הגעש", "Magma Archipelago", BiomeRegion.VOLCANIC, Color(0xFF2B1C24), Color(0xFF475569), Color(0xFF1E293B), IslandStyle.VOLCANO, isVolcanic = true, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("מצולת הזוהר", "Bioluminescent Abyss", BiomeRegion.BIOLUMINESCENT, Color(0xFF04243D), Color(0xFF1E3A5F), Color(0xFF0F2540), IslandStyle.CLIFF, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("ארכיפלג האלמוגים", "Coral Atoll", BiomeRegion.TROPICAL, Color(0xFF086E7D), Color(0xFFF4DFB0), omniBeatGlassSafeColor(Color(0xFF388E3C)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("מצר הקרחונים", "Glacier Passage", BiomeRegion.ARCTIC, Color(0xFF0D4463), Color(0xFFCCF0FF), Color(0xFFE8F7FF), IslandStyle.ICEBERG, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.SNOW)),
    NavalTheaterBiome("מצר הסערה", "North Atlantic", BiomeRegion.ATLANTIC, Color(0xFF0C2E46), Color(0xFF64748B), Color(0xFF334155), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.DAYLIGHT)),
    NavalTheaterBiome("מפרץ התוכים", "Parrot Bay", BiomeRegion.TROPICAL, Color(0xFF076178), Color(0xFFEAD4A2), omniBeatGlassSafeColor(Color(0xFF2F7D4E)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("צוקי המדבר", "Crimson Desert Coast", BiomeRegion.DESERT, Color(0xFF294A5A), Color(0xFFD6A074), Color(0xFF6D4C41), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("הים הארקטי הצפוני", "Arctic Icefields", BiomeRegion.ARCTIC, Color(0xFF10466A), Color(0xFFD6F1FF), Color(0xFFF0F9FF), IslandStyle.ICEBERG, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("אי התוכים הטרופי", "Tropical Macaw Isles", BiomeRegion.TROPICAL, Color(0xFF07798A), Color(0xFFF4DFB0), omniBeatGlassSafeColor(Color(0xFF2E7D32)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("תעלת המדוזות", "Jellyfish Trench", BiomeRegion.BIOLUMINESCENT, Color(0xFF051C33), Color(0xFF334155), Color(0xFF1E293B), IslandStyle.CLIFF, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("פיורד הקרח", "Nordic Glacier Fjord", BiomeRegion.FJORD, Color(0xFF0D4456), Color(0xFF78909C), omniBeatGlassSafeColor(Color(0xFF265344)), IslandStyle.CLIFF, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.DAYLIGHT)),
    NavalTheaterBiome("מדף הקרח האנטארקטי", "Antarctic Ice Shelf", BiomeRegion.ANTARCTIC, Color(0xFF0C3E5E), Color(0xFFCCF0FF), Color(0xFFE8F7FF), IslandStyle.ICEBERG, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.MIST)),

    // --- V14 EXPANSION: 38 NEW UNIQUE WORLD LOCATIONS ACROSS 8 BRAND-NEW BIOMES (+ EXPANDED REGIONS)! ---
    // 1. GIANT KELP FORESTS (Pacific / Patagonian / Tasmanian)
    NavalTheaterBiome("יער האצות של מונטריי", "Monterey Kelp Bay", BiomeRegion.KELP_FOREST, Color(0xFF0B4E49), Color(0xFF8CA08A), omniBeatGlassSafeColor(Color(0xFF2A5E46)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("חוף ביג סור", "Big Sur Kelp Coast", BiomeRegion.KELP_FOREST, Color(0xFF0D5652), Color(0xFF94A396), omniBeatGlassSafeColor(Color(0xFF2F644B)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.SUNSET)),
    NavalTheaterBiome("ערוץ פטגוניה", "Patagonian Kelp Channel", BiomeRegion.KELP_FOREST, Color(0xFF0A4346), Color(0xFF7A8F99), omniBeatGlassSafeColor(Color(0xFF264D43)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("יער האצות של טסמניה", "Tasmanian Kelp Reef", BiomeRegion.KELP_FOREST, Color(0xFF0C524E), Color(0xFF839C8E), omniBeatGlassSafeColor(Color(0xFF2C6049)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("איי התעלה בקליפורניה", "Channel Islands Kelp", BiomeRegion.KELP_FOREST, Color(0xFF0E5C57), Color(0xFF9FB29E), omniBeatGlassSafeColor(Color(0xFF336B50)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.NIGHT_OPS)),

    // 2. TROPICAL MANGROVE DELTAS & ESTUARIES
    NavalTheaterBiome("דלתת האמזונס", "Amazon Mangrove Delta", BiomeRegion.MANGROVE_DELTA, omniBeatGlassSafeColor(Color(0xFF155347)), Color(0xFF9C9A6E), omniBeatGlassSafeColor(Color(0xFF265C32)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SUNSET)),
    NavalTheaterBiome("ביצות הסונדרבאנס", "Sundarbans Estuary", BiomeRegion.MANGROVE_DELTA, omniBeatGlassSafeColor(Color(0xFF17584A)), Color(0xFFA29E72), omniBeatGlassSafeColor(Color(0xFF2B6336)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("איי האברגליידס", "Everglades Mangrove Keys", BiomeRegion.MANGROVE_DELTA, omniBeatGlassSafeColor(Color(0xFF125A50)), Color(0xFFA8A67A), omniBeatGlassSafeColor(Color(0xFF2F693A)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("מפרץ פנג נגה", "Phang Nga Mangroves", BiomeRegion.MANGROVE_DELTA, Color(0xFF0F6056), Color(0xFFB4B084), omniBeatGlassSafeColor(Color(0xFF2E703E)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.NIGHT_OPS)),

    // 3. JAPANESE SAKURA COAST & ARCHIPELAGO
    NavalTheaterBiome("אי הסאקורה מיאג'ימה", "Miyajima Sakura Strait", BiomeRegion.JAPAN_ARCHIPELAGO, Color(0xFF0E4D6B), Color(0xFFCBB8B0), omniBeatGlassSafeColor(Color(0xFF3B6652)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("הים הפנימי סטו", "Seto Inland Sea", BiomeRegion.JAPAN_ARCHIPELAGO, Color(0xFF105474), Color(0xFFD2C0B8), omniBeatGlassSafeColor(Color(0xFF3E6C56)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("מצר אוקינאווה", "Okinawa Coral Strait", BiomeRegion.JAPAN_ARCHIPELAGO, Color(0xFF0C617D), Color(0xFFE0CFC2), omniBeatGlassSafeColor(Color(0xFF3B7358)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("חוף הוקאידו", "Hokkaido Northern Sea", BiomeRegion.JAPAN_ARCHIPELAGO, Color(0xFF0C425E), Color(0xFFB5B8BE), omniBeatGlassSafeColor(Color(0xFF32594C)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("מצר צושימה", "Tsushima Strait", BiomeRegion.JAPAN_ARCHIPELAGO, Color(0xFF0D4966), Color(0xFFBFC0C4), omniBeatGlassSafeColor(Color(0xFF365E50)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET)),

    // 4. CARIBBEAN PIRATE COVES & STAR-FORT CAYS
    NavalTheaterBiome("מפרץ טורטוגה", "Tortuga Pirate Cove", BiomeRegion.CARIBBEAN_PIRATE, Color(0xFF086D82), Color(0xFFF2DCAC), omniBeatGlassSafeColor(Color(0xFF317A38)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("שונית נסאו", "Nassau Bastion Reef", BiomeRegion.CARIBBEAN_PIRATE, Color(0xFF09758A), Color(0xFFF5E2B4), omniBeatGlassSafeColor(Color(0xFF35823C)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("משולש ברמודה", "Bermuda Shipwreck Sea", BiomeRegion.CARIBBEAN_PIRATE, Color(0xFF0A5470), Color(0xFFDDCAA0), omniBeatGlassSafeColor(Color(0xFF2B6746)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.SUNSET)),
    NavalTheaterBiome("מבצר פורט רויאל", "Port Royal Harbor", BiomeRegion.CARIBBEAN_PIRATE, Color(0xFF08697E), Color(0xFFF0D8A6), omniBeatGlassSafeColor(Color(0xFF2F7536)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("ארכיפלג קיימן", "Cayman Wreck Shoals", BiomeRegion.CARIBBEAN_PIRATE, Color(0xFF07788C), Color(0xFFF4E0B0), omniBeatGlassSafeColor(Color(0xFF347E3A)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),

    // 5. GREAT BARRIER REEF & SOUTH PACIFIC CORAL GARDENS
    NavalTheaterBiome("שונית המחסום הגדולה", "Great Barrier Reef", BiomeRegion.GREAT_BARRIER_REEF, Color(0xFF088094), Color(0xFFF6E7BD), omniBeatGlassSafeColor(Color(0xFF398C44)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("לגונת בורה בורה", "Bora Bora Lagoon", BiomeRegion.GREAT_BARRIER_REEF, Color(0xFF07899C), Color(0xFFF8EBC4), omniBeatGlassSafeColor(Color(0xFF3B9248)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("איי פיג'י", "Fiji Coral Gardens", BiomeRegion.GREAT_BARRIER_REEF, Color(0xFF097B8E), Color(0xFFF4E4B8), omniBeatGlassSafeColor(Color(0xFF378842)), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.DAYLIGHT)),
    NavalTheaterBiome("שמורת פלאו", "Palau Crystal Atolls", BiomeRegion.GREAT_BARRIER_REEF, Color(0xFF068496), Color(0xFFF5E6BC), omniBeatGlassSafeColor(Color(0xFF368E45)), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.DAYLIGHT)),

    // 6. SUNKEN ANCIENT ATLANTIS & AEGEAN TEMPLES
    NavalTheaterBiome("מקדש אטלנטיס השקוע", "Sunken Atlantis", BiomeRegion.ANCIENT_ATLANTIS, Color(0xFF0A5882), Color(0xFFD6D2C4), Color(0xFF3A6A72), IslandStyle.CLIFF, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("לוע סנטוריני השקוע", "Santorini Caldera", BiomeRegion.ANCIENT_ATLANTIS, Color(0xFF0C5F8C), Color(0xFFE0DAC8), Color(0xFF3E6F78), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("שערי פוסידון", "Poseidon's Pillars", BiomeRegion.ANCIENT_ATLANTIS, Color(0xFF084F78), Color(0xFFCCC9BC), Color(0xFF325E68), IslandStyle.CLIFF, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("עיר השיש הטבועה", "Sunken Marble City", BiomeRegion.ANCIENT_ATLANTIS, Color(0xFF0B5680), Color(0xFFDAD4C4), Color(0xFF386670), IslandStyle.TROPICAL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.NIGHT_OPS)),

    // 7. NORTH SEA WIND FARMS & OFFSHORE RIGS
    NavalTheaterBiome("שדה הים הצפוני", "North Sea Wind Farm", BiomeRegion.NORTH_SEA_OILFIELD, Color(0xFF0D354D), Color(0xFF6B7B8C), Color(0xFF334454), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("תעלת למאנש", "English Channel Rigs", BiomeRegion.NORTH_SEA_OILFIELD, Color(0xFF0E3A54), Color(0xFF728292), Color(0xFF384A5A), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("הים הבלטי", "Baltic Wind Corridor", BiomeRegion.NORTH_SEA_OILFIELD, Color(0xFF0C3850), Color(0xFF6F8090), Color(0xFF344858), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("שונית דוגר", "Dogger Bank Offshore", BiomeRegion.NORTH_SEA_OILFIELD, Color(0xFF0B3148), Color(0xFF667686), Color(0xFF2F4050), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.DAYLIGHT)),

    // 8. MARIANA TRENCH & ABYSSAL HYDROTHERMAL DEPTHS
    NavalTheaterBiome("שקע מריאנה", "Mariana Trench Abyss", BiomeRegion.MARIANA_TRENCH, Color(0xFF041428), Color(0xFF1F2B3D), Color(0xFF0F1826), IslandStyle.VOLCANO, isVolcanic = true, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("תהום צ'לנג'ר", "Challenger Deep", BiomeRegion.MARIANA_TRENCH, Color(0xFF031122), Color(0xFF1C2636), Color(0xFF0D1522), IslandStyle.CLIFF, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.STORM)),
    NavalTheaterBiome("שקע טונגה הלוהט", "Tonga Thermal Rift", BiomeRegion.MARIANA_TRENCH, Color(0xFF0B1424), Color(0xFF2A2632), Color(0xFF161824), IslandStyle.VOLCANO, isVolcanic = true, isBioluminescent = true, weatherCycle = listOf(NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.STORM, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.SUNSET)),

    // 9. EXPANDED ICONIC REAL-WORLD LOCATIONS FOR EXISTING BIOMES
    NavalTheaterBiome("מפרץ אילת", "Gulf of Eilat Reef", BiomeRegion.DESERT, Color(0xFF10647A), Color(0xFFE0AF80), Color(0xFF945036), IslandStyle.ATOLL, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("חוף אמלפי", "Amalfi Coast", BiomeRegion.MEDITERRANEAN, Color(0xFF0C608E), Color(0xFFEBD096), omniBeatGlassSafeColor(Color(0xFF307254)), IslandStyle.CLIFF, weatherCycle = listOf(NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.SUNSET, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.NIGHT_OPS)),
    NavalTheaterBiome("פיורד סוואלבארד", "Svalbard Arctic Fjord", BiomeRegion.ARCTIC, Color(0xFF0E4566), Color(0xFFD0F0FF), Color(0xFFEAF7FF), IslandStyle.ICEBERG, isArcticIce = true, weatherCycle = listOf(NavalSeaAtmosphere.SNOW, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.DAYLIGHT, NavalSeaAtmosphere.MIST)),
    NavalTheaterBiome("טבעת האש באיסלנד", "Icelandic Magma Sea", BiomeRegion.VOLCANIC, Color(0xFF231D28), Color(0xFF425062), Color(0xFF1B2434), IslandStyle.VOLCANO, isVolcanic = true, weatherCycle = listOf(NavalSeaAtmosphere.MIST, NavalSeaAtmosphere.NIGHT_OPS, NavalSeaAtmosphere.AURORA, NavalSeaAtmosphere.STORM))
)

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun lerpCol(a: Color, b: Color, t: Float): Color = Color(
    red = lerpF(a.red, b.red, t).coerceIn(0f, 1f),
    green = lerpF(a.green, b.green, t).coerceIn(0f, 1f),
    blue = lerpF(a.blue, b.blue, t).coerceIn(0f, 1f),
    alpha = lerpF(a.alpha, b.alpha, t).coerceIn(0f, 1f)
)

/**
 * Full 56-Asset Studio Naval HD Model & Animation Atlas (Loaded ONCE on IO thread).
 * Loads every Nano Banana Pro 3 PNG/JPG from assets/naval_hd/ with safe procedural fallbacks.
 */
private object NavalTextureAtlas {
    @Volatile var ready: Boolean = false
        private set

    lateinit var oceanDeepBmp: Bitmap
    lateinit var oceanSheenBmp: Bitmap
    lateinit var smokeCloudSprite: Bitmap
    lateinit var splashPlumeSprite: Bitmap
    lateinit var fireFrames: Array<Bitmap>
    lateinit var oceanDeepShader: BitmapShader
    lateinit var oceanSheenShader: BitmapShader

    // Full Nano Banana Pro 3 HD Sprite Collection (assets/naval_hd/)
    var fighterJetSprite: Bitmap? = null
    var seaMineSprite: Bitmap? = null
    var supplyCrateSprite: Bitmap? = null
    var explosionSprite: Bitmap? = null
    var explosionFrames: List<Bitmap> = emptyList()
    var splashFrames: List<Bitmap> = emptyList()
    var missRingSprite: Bitmap? = null
    var islandTropicalSprite: Bitmap? = null
    var islandAtollSprite: Bitmap? = null
    var islandIcebergSprite: Bitmap? = null
    var islandVolcanoSprite: Bitmap? = null
    var islandCliffSprite: Bitmap? = null

    var projCruiseMissile: Bitmap? = null
    var projSalvoRocket: Bitmap? = null
    var projEnemyMissile: Bitmap? = null
    var projTorpedo: Bitmap? = null
    var projAerialBomb: Bitmap? = null

    var heliBodySprite: Bitmap? = null
    var heliRotorSprite: Bitmap? = null
    var lifeboatSprite: Bitmap? = null
    var buoySprite: Bitmap? = null
    var sonarBuoySprite: Bitmap? = null
    var debrisSprite: Bitmap? = null
    var satelliteSprite: Bitmap? = null

    var dolphinFrames: List<Bitmap> = emptyList()
    var seagullFrames: List<Bitmap> = emptyList()
    var whaleFrames: List<Bitmap> = emptyList()
    var mantaFrames: List<Bitmap> = emptyList()
    var sharkFrames: List<Bitmap> = emptyList()
    var turtleFrames: List<Bitmap> = emptyList()

    // V4 Photorealism Nano Banana Pro 3 Details (assets/naval_hd/)
    var shipWakeSprite: Bitmap? = null
    var cloudSprites: List<Bitmap> = emptyList()
    var radarRigSprite: Bitmap? = null
    var lighthouseRockSprite: Bitmap? = null
    var reefShoalSprite: Bitmap? = null
    var fuelBargeSprite: Bitmap? = null
    var missVariants: List<Bitmap> = emptyList()
    var oilSlickSprite: Bitmap? = null
    var smokePlumeSprite: Bitmap? = null
    var torpedoWakeSprite: Bitmap? = null
    var searchlightSprite: Bitmap? = null
    var rhibPatrolSprite: Bitmap? = null
    var fishSchoolSprite: Bitmap? = null
    var kelpFlotsamSprite: Bitmap? = null
    var rescueFlareSprite: Bitmap? = null

    // V5 Global Biomes & Animated Wildlife Pack (assets/naval_hd/)
    var parrotFrames: List<Bitmap> = emptyList()
    var toucanFrames: List<Bitmap> = emptyList()
    var orcaFrames: List<Bitmap> = emptyList()
    var jellyFrames: List<Bitmap> = emptyList()
    var penguinFrames: List<Bitmap> = emptyList()
    var iceFloePenguinsSprite: Bitmap? = null
    var iceFloeBearSprite: Bitmap? = null
    var iceDriftSprites: List<Bitmap> = emptyList()
    var icebreakerSprite: Bitmap? = null
    var tropicalLagoonSprite: Bitmap? = null
    var palmSandbarSprite: Bitmap? = null
    var catamaranSprite: Bitmap? = null
    var tropicalFishSprite: Bitmap? = null
    var desertCliffSprite: Bitmap? = null
    var fjordPineRockSprite: Bitmap? = null
    var cargoTankerSprite: Bitmap? = null

    // V6 Hostile Crimson Armada Smart Weapon Sprites (assets/naval_hd/)
    var enemyJetSprite: Bitmap? = null
    var enemyTorpedoSprite: Bitmap? = null
    var enemySalvoRocketSprite: Bitmap? = null
    var enemyCruiseMissileSprite: Bitmap? = null
    var enemySatelliteSprite: Bitmap? = null
    var enemySonarBuoySprite: Bitmap? = null
    var enemyAerialBombSprite: Bitmap? = null
    var enemyFlareBeaconSprite: Bitmap? = null

    // V8 Transparent Ocean & Rich Animated Biome Seabed World (assets/naval_hd/)
    private val seabedShaders = HashMap<BiomeRegion, BitmapShader>()
    private val seabedTexSizes = HashMap<BiomeRegion, Float>()
    var seabedPropSeagrass: Bitmap? = null
    var seabedPropCoral: Bitmap? = null
    var seabedPropRuins: Bitmap? = null
    var seabedPropStarfish: Bitmap? = null
    var seabedPropVent: Bitmap? = null
    var seabedPropBiolum: Bitmap? = null
    var seabedPropArcticRock: Bitmap? = null
    var seabedPropAnchor: Bitmap? = null

    // V9 Rich Marine Wildlife (8 new 4-frame species + 3 fish schools + seabed crab) & Organic Water VFX (assets/naval_hd/)
    var dolphinSwimFrames: List<Bitmap> = emptyList()
    var swordfishFrames: List<Bitmap> = emptyList()
    var octopusFrames: List<Bitmap> = emptyList()
    var rayFrames: List<Bitmap> = emptyList()
    var hammerheadFrames: List<Bitmap> = emptyList()
    var sealFrames: List<Bitmap> = emptyList()
    var squidFrames: List<Bitmap> = emptyList()
    var belugaFrames: List<Bitmap> = emptyList()
    var narwhalFrames: List<Bitmap> = emptyList()
    var walrusFrames: List<Bitmap> = emptyList()
    var whalesharkFrames: List<Bitmap> = emptyList()
    var lionfishFrames: List<Bitmap> = emptyList()
    var morayFrames: List<Bitmap> = emptyList()
    var dugongFrames: List<Bitmap> = emptyList()
    var anglerfishFrames: List<Bitmap> = emptyList()
    var oarfishFrames: List<Bitmap> = emptyList()
    var albatrossFrames: List<Bitmap> = emptyList()
    var schoolTunaSprite: Bitmap? = null
    var schoolBarracudaSprite: Bitmap? = null
    var schoolReefSprite: Bitmap? = null
    var schoolClownfishSprite: Bitmap? = null
    var schoolHerringSprite: Bitmap? = null

    // V16 Multi-Species Multi-Angle Fish Pose Set (7 distinct species x 7 consistent angles!)
    class FishAngleSet(
        val straight: Bitmap,
        val swimLeft: Bitmap,
        val swimRight: Bitmap,
        val turnLeft: Bitmap,
        val turnRight: Bitmap,
        val flash: Bitmap,
        val dive: Bitmap
    )

    var fishSingleStraight: Bitmap? = null
    var fishSingleSprint: Bitmap? = null
    var fishSingleSwimLeft: Bitmap? = null
    var fishSingleSwimRight: Bitmap? = null
    var fishSingleTurnLeft: Bitmap? = null
    var fishSingleTurnRight: Bitmap? = null
    var fishSingleFlashLeft: Bitmap? = null
    var fishSingleFlashRight: Bitmap? = null
    var fishSingleDive: Bitmap? = null
    var fishSingleRise: Bitmap? = null

    var fishSetMackerel: FishAngleSet? = null
    var fishSetTuna: FishAngleSet? = null
    var fishSetBarracuda: FishAngleSet? = null
    var fishSetClownfish: FishAngleSet? = null
    var fishSetBlueTang: FishAngleSet? = null
    var fishSetAnthias: FishAngleSet? = null
    var fishSetLanternfish: FishAngleSet? = null

    val hasLiveMultiAngleFish: Boolean
        get() = ready && (fishSetMackerel != null || fishSetTuna != null || fishSingleStraight != null)

    // Pre-allocated zero-GC species color filters for biome-authentic living schools
    val fishTintTuna = PorterDuffColorFilter(0x220E4F8A.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintBarracuda = PorterDuffColorFilter(0x2E8ED8E6.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintReefAqua = PorterDuffColorFilter(0x5218E0FF.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintTropicalGold = PorterDuffColorFilter(0x58FFB82E.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintSardineSilver = PorterDuffColorFilter(0x36D8F3FF.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintClownOrange = PorterDuffColorFilter(0x64FF6A1A.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintTangBlue = PorterDuffColorFilter(0x561D6BFF.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishTintHerringArctic = PorterDuffColorFilter(0x34A8ECFF.toInt(), PorterDuff.Mode.SRC_ATOP)
    val fishShadowFilter = PorterDuffColorFilter(0xFF02111D.toInt(), PorterDuff.Mode.SRC_IN)
    var crabSprite: Bitmap? = null
    var lobsterSprite: Bitmap? = null
    var nautilusSprite: Bitmap? = null
    var sinkingFoamSprite: Bitmap? = null
    var whitecapFoamSprite: Bitmap? = null
    var sonarWaveSprite: Bitmap? = null
    var bubbleClusterSprite: Bitmap? = null

    // V11 Real-Life Sunlit Ocean Wave Caustics Lightmap projected onto the seabed!
    var seabedCausticsBmp: Bitmap? = null
    var seabedCausticsShader: BitmapShader? = null

    // V12 Photorealistic VFX Models (Zero flat circles, lines, or ovals!)
    var shockwaveRingSprite: Bitmap? = null
    var snowflakeSprites: List<Bitmap> = emptyList()
    var rainStreakSprite: Bitmap? = null
    var mistBankSprite: Bitmap? = null
    var emberSparkSprite: Bitmap? = null
    var lightningBoltSprite: Bitmap? = null
    var thrusterPlumeSprite: Bitmap? = null
    var jetContrailSprite: Bitmap? = null

    // V13 Frame-by-Frame Animated Missiles, Terminal Dive Pitch-Over, Mach-Diamond Flame, VLS Launch & Rocket Smoke!
    var cruiseMissileFrames: List<Bitmap> = emptyList()
    var cruiseMissileDiveFrames: List<Bitmap> = emptyList()
    var salvoRocketFrames: List<Bitmap> = emptyList()
    var salvoRocketDiveFrames: List<Bitmap> = emptyList()
    var enemyCruiseMissileFrames: List<Bitmap> = emptyList()
    var enemyCruiseMissileDiveFrames: List<Bitmap> = emptyList()
    var enemySalvoRocketFrames: List<Bitmap> = emptyList()
    var enemySalvoRocketDiveFrames: List<Bitmap> = emptyList()
    var missileFlameFrames: List<Bitmap> = emptyList()
    var missileLaunchFrames: List<Bitmap> = emptyList()
    var missileSmokeFrames: List<Bitmap> = emptyList()

    // V14 Global World Expansion Assets (55 Locations / 17 Biomes!)
    var mangroveIslandSprite: Bitmap? = null
    var japanSakuraIslandSprite: Bitmap? = null
    var windTurbineRigSprite: Bitmap? = null
    var caribbeanFortIslandSprite: Bitmap? = null
    var seabedPropGalleon: Bitmap? = null
    var seabedPropAtlantisTemple: Bitmap? = null
    var seabedPropKelpCanopy: Bitmap? = null
    var sailingSchoonerSprite: Bitmap? = null

    // V17/V19 Real-Life Animated Marine Predation (10 Species x 3-Frame Attack Sequences!) & Plunge-Diving Seabirds
    var sharkBiteSprite: Bitmap? = null
    var orcaBiteSprite: Bitmap? = null
    var hammerheadBiteSprite: Bitmap? = null
    var swordfishStrikeSprite: Bitmap? = null
    var dolphinStrikeSprite: Bitmap? = null
    var sharkAttackFrames: List<Bitmap> = emptyList()
    var orcaAttackFrames: List<Bitmap> = emptyList()
    var sealAttackFrames: List<Bitmap> = emptyList()
    var hammerheadAttackFrames: List<Bitmap> = emptyList()
    var swordfishAttackFrames: List<Bitmap> = emptyList()
    var dolphinAttackFrames: List<Bitmap> = emptyList()
    var morayAttackFrames: List<Bitmap> = emptyList()
    var lionfishAttackFrames: List<Bitmap> = emptyList()
    var squidAttackFrames: List<Bitmap> = emptyList()
    var anglerfishAttackFrames: List<Bitmap> = emptyList()
    var seagullDiveSprite: Bitmap? = null
    var seagullCatchSprite: Bitmap? = null
    var albatrossDiveSprite: Bitmap? = null
    var albatrossCatchSprite: Bitmap? = null
    var predationScalesSprite: Bitmap? = null
    var predationVortexSprite: Bitmap? = null

    fun seabedShaderFor(region: BiomeRegion): BitmapShader? = if (ready) seabedShaders[region] else null
    fun seabedSizeFor(region: BiomeRegion): Float = seabedTexSizes[region] ?: 512f

    fun seabedPropBitmap(kind: Int): Bitmap? = if (!ready) null else when (kind) {
        0 -> seabedPropSeagrass
        1 -> seabedPropCoral
        2 -> seabedPropRuins
        3 -> seabedPropStarfish
        4 -> seabedPropVent
        5 -> seabedPropBiolum
        6 -> seabedPropArcticRock
        8 -> seabedPropGalleon ?: seabedPropAnchor
        9 -> seabedPropAtlantisTemple ?: seabedPropRuins
        10 -> seabedPropKelpCanopy ?: seabedPropSeagrass
        else -> seabedPropAnchor
    }

    var usingHdOceanTex: Boolean = false

    private val shipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val sunkShipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val seabedShipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val enemyShipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val enemySunkShipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val enemySeabedShipBitmaps = HashMap<WarshipClass, Bitmap>()

    fun shipBitmap(cls: WarshipClass, sunk: Boolean = false, isEnemy: Boolean = false): Bitmap? {
        if (!ready) return null
        return if (isEnemy) {
            if (sunk) (enemySunkShipBitmaps[cls] ?: enemyShipBitmaps[cls] ?: sunkShipBitmaps[cls] ?: shipBitmaps[cls])
            else (enemyShipBitmaps[cls] ?: shipBitmaps[cls])
        } else {
            if (sunk) (sunkShipBitmaps[cls] ?: shipBitmaps[cls]) else shipBitmaps[cls]
        }
    }

    fun seabedShipBitmap(cls: WarshipClass, isEnemy: Boolean = false): Bitmap? {
        if (!ready) return null
        return if (isEnemy) {
            enemySeabedShipBitmaps[cls] ?: seabedShipBitmaps[cls] ?: enemySunkShipBitmaps[cls] ?: enemyShipBitmaps[cls]
        } else {
            seabedShipBitmaps[cls] ?: sunkShipBitmaps[cls] ?: shipBitmaps[cls]
        }
    }

    fun hasDedicatedSunkModel(cls: WarshipClass, isEnemy: Boolean = false): Boolean =
        ready && if (isEnemy) enemySunkShipBitmaps.containsKey(cls) else sunkShipBitmaps.containsKey(cls)

    fun islandFor(style: IslandStyle): Bitmap? = when (style) {
        IslandStyle.TROPICAL -> islandTropicalSprite
        IslandStyle.ATOLL -> islandAtollSprite ?: islandTropicalSprite
        IslandStyle.ICEBERG -> islandIcebergSprite
        IslandStyle.VOLCANO -> islandVolcanoSprite ?: islandTropicalSprite
        IslandStyle.CLIFF -> islandCliffSprite ?: islandTropicalSprite
    }

    private fun loadAssetBitmap(context: Context, assetPath: String, maxDim: Int): Bitmap? = runCatching {
        val webpPath = when {
            assetPath.endsWith(".png", ignoreCase = true) -> assetPath.dropLast(4) + ".webp"
            assetPath.endsWith(".jpg", ignoreCase = true) -> assetPath.dropLast(4) + ".webp"
            assetPath.endsWith(".jpeg", ignoreCase = true) -> assetPath.dropLast(5) + ".webp"
            else -> null
        }
        val raw = (if (webpPath != null) runCatching { context.assets.open(webpPath).use { BitmapFactory.decodeStream(it) } }.getOrNull() else null)
            ?: context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            ?: return null
        val largest = max(raw.width, raw.height)
        if (largest <= maxDim) return raw
        val scale = maxDim.toFloat() / largest.toFloat()
        val dstW = max(1, (raw.width * scale).toInt())
        val dstH = max(1, (raw.height * scale).toInt())
        Bitmap.createScaledBitmap(raw, dstW, dstH, true).also {
            if (it !== raw) raw.recycle()
        }
    }.getOrNull()

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or b.coerceIn(0, 255)

    private fun hash2(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0x7FFF) / 32767f
    }

    private fun tileNoise(x: Float, y: Float, period: Int): Float {
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val sx = fx * fx * (3f - 2f * fx); val sy = fy * fy * (3f - 2f * fy)
        val x0 = ((ix % period) + period) % period; val x1 = (x0 + 1) % period
        val y0 = ((iy % period) + period) % period; val y1 = (y0 + 1) % period
        val n00 = hash2(x0, y0); val n10 = hash2(x1, y0)
        val n01 = hash2(x0, y1); val n11 = hash2(x1, y1)
        val nx0 = n00 + (n10 - n00) * sx
        val nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    private fun fbmTile(fx: Float, fy: Float): Float {
        return tileNoise(fx * 4f, fy * 4f, 4) * 0.45f +
            tileNoise(fx * 8f, fy * 8f, 8) * 0.28f +
            tileNoise(fx * 16f, fy * 16f, 16) * 0.17f +
            tileNoise(fx * 32f, fy * 32f, 32) * 0.10f
    }

    fun ensureBuilt(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            val hdOcean = loadAssetBitmap(context, "naval_hd/tex_ocean_deep.jpg", 512)
            usingHdOceanTex = (hdOcean != null)
            oceanDeepBmp = hdOcean ?: buildOrganicOceanTexture(256)
            oceanSheenBmp = buildOceanSheenTexture(256)
            smokeCloudSprite = buildSoftSmokeSprite(96)
            splashPlumeSprite = loadAssetBitmap(context, "naval_hd/vfx_water_splash.png", 256) ?: buildFrothySplashSprite(96)

            // 8-Frame Seamless Looping Organic Fire (fallback to 3-frame procedural fire)
            val hdFires = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_fire_$i.png", 144) }
            fireFrames = if (hdFires.size >= 3) hdFires.toTypedArray() else Array(3) { idx -> buildOrganicFireFrame(96, idx * 4.7f) }

            fighterJetSprite = loadAssetBitmap(context, "naval_hd/vfx_fighter_jet.png", 220)
            seaMineSprite = loadAssetBitmap(context, "naval_hd/obj_sea_mine.png", 140)
            supplyCrateSprite = loadAssetBitmap(context, "naval_hd/obj_supply_crate.png", 140)
            explosionSprite = loadAssetBitmap(context, "naval_hd/vfx_explosion.png", 220)
            explosionFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_exp_$i.png", 160) }
            splashFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_splash_$i.png", 160) }
            missRingSprite = loadAssetBitmap(context, "naval_hd/vfx_miss_ring.png", 128)

            islandTropicalSprite = loadAssetBitmap(context, "naval_hd/obj_island.png", 200)
            islandAtollSprite = loadAssetBitmap(context, "naval_hd/obj_island_atoll.png", 200)
            islandIcebergSprite = loadAssetBitmap(context, "naval_hd/obj_iceberg.png", 200)
            islandVolcanoSprite = loadAssetBitmap(context, "naval_hd/obj_island_volcano.png", 200)
            islandCliffSprite = loadAssetBitmap(context, "naval_hd/obj_island_cliff.png", 200)

            projCruiseMissile = loadAssetBitmap(context, "naval_hd/proj_cruise_missile.png", 140)
            projSalvoRocket = loadAssetBitmap(context, "naval_hd/proj_salvo_rocket.png", 140)
            projEnemyMissile = loadAssetBitmap(context, "naval_hd/proj_enemy_missile.png", 140)
            projTorpedo = loadAssetBitmap(context, "naval_hd/proj_torpedo.png", 140)
            projAerialBomb = loadAssetBitmap(context, "naval_hd/proj_aerial_bomb.png", 112)

            heliBodySprite = loadAssetBitmap(context, "naval_hd/obj_heli_body.png", 140)
            heliRotorSprite = loadAssetBitmap(context, "naval_hd/obj_heli_rotor.png", 140)
            lifeboatSprite = loadAssetBitmap(context, "naval_hd/obj_lifeboat.png", 96)
            buoySprite = loadAssetBitmap(context, "naval_hd/obj_buoy.png", 88)
            sonarBuoySprite = loadAssetBitmap(context, "naval_hd/obj_sonar_buoy.png", 112)
            debrisSprite = loadAssetBitmap(context, "naval_hd/obj_debris.png", 120)
            satelliteSprite = loadAssetBitmap(context, "naval_hd/obj_satellite.png", 160)

            dolphinFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_dolphin_$i.png", 160) }
            seagullFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_seagull_$i.png", 128) }
            whaleFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_whale_$i.png", 160) }
            mantaFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_manta_$i.png", 144) }
            sharkFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_shark_$i.png", 144) }
                .ifEmpty { listOfNotNull(loadAssetBitmap(context, "naval_hd/wildlife_shark.png", 144)) }
            turtleFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_turtle_$i.png", 120) }
                .ifEmpty { listOfNotNull(loadAssetBitmap(context, "naval_hd/wildlife_turtle.png", 120)) }

            // Load V4 Photorealistic Nano Banana Pro 3 Details (gracefully optional)
            shipWakeSprite = loadAssetBitmap(context, "naval_hd/vfx_ship_wake.png", 360)
            cloudSprites = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/env_cloud_$i.png", 320) }
            radarRigSprite = loadAssetBitmap(context, "naval_hd/obj_radar_rig.png", 240)
            lighthouseRockSprite = loadAssetBitmap(context, "naval_hd/obj_lighthouse_rock.png", 240)
            reefShoalSprite = loadAssetBitmap(context, "naval_hd/obj_reef_shoal.png", 260)
            fuelBargeSprite = loadAssetBitmap(context, "naval_hd/obj_fuel_barge.png", 240)
            missVariants = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_miss_$i.png", 140) }
            oilSlickSprite = loadAssetBitmap(context, "naval_hd/vfx_oil_slick.png", 260)
            smokePlumeSprite = loadAssetBitmap(context, "naval_hd/vfx_smoke_plume.png", 160)
            torpedoWakeSprite = loadAssetBitmap(context, "naval_hd/vfx_torpedo_wake.png", 240)
            searchlightSprite = loadAssetBitmap(context, "naval_hd/vfx_searchlight.png", 240)
            rhibPatrolSprite = loadAssetBitmap(context, "naval_hd/obj_rhib_patrol.png", 140)
            fishSchoolSprite = loadAssetBitmap(context, "naval_hd/wildlife_fish_school.png", 180)
            kelpFlotsamSprite = loadAssetBitmap(context, "naval_hd/obj_kelp_flotsam.png", 140)
            rescueFlareSprite = loadAssetBitmap(context, "naval_hd/obj_rescue_flare.png", 110)

            // Load V5 Global Biome & Animated Wildlife Models (gracefully optional)
            parrotFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_parrot_$i.png", 128) }
            toucanFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_toucan_$i.png", 128) }
            orcaFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_orca_$i.png", 160) }
            jellyFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_jelly_$i.png", 120) }
            penguinFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_penguin_$i.png", 104) }
            iceFloePenguinsSprite = loadAssetBitmap(context, "naval_hd/env_ice_floe_penguins.png", 260)
            iceFloeBearSprite = loadAssetBitmap(context, "naval_hd/env_ice_floe_bear.png", 260)
            iceDriftSprites = (0 until 2).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/env_ice_drift_$i.png", 180) }
            icebreakerSprite = loadAssetBitmap(context, "naval_hd/obj_arctic_icebreaker.png", 190)
            tropicalLagoonSprite = loadAssetBitmap(context, "naval_hd/env_tropical_lagoon.png", 260)
            palmSandbarSprite = loadAssetBitmap(context, "naval_hd/env_palm_sandbar.png", 250)
            catamaranSprite = loadAssetBitmap(context, "naval_hd/obj_tropical_catamaran.png", 170)
            tropicalFishSprite = loadAssetBitmap(context, "naval_hd/wildlife_tropical_fish.png", 180)
            desertCliffSprite = loadAssetBitmap(context, "naval_hd/env_desert_cliff.png", 260)
            fjordPineRockSprite = loadAssetBitmap(context, "naval_hd/env_fjord_pine_rock.png", 260)
            cargoTankerSprite = loadAssetBitmap(context, "naval_hd/obj_cargo_tanker.png", 210)

            // Load V6 Hostile Crimson Armada Smart Weapons (gracefully optional)
            enemyJetSprite = loadAssetBitmap(context, "naval_hd/enemy_jet.png", 220)
            enemyTorpedoSprite = loadAssetBitmap(context, "naval_hd/enemy_torpedo.png", 140)
            enemySalvoRocketSprite = loadAssetBitmap(context, "naval_hd/enemy_salvo_rocket.png", 140)
            enemyCruiseMissileSprite = loadAssetBitmap(context, "naval_hd/enemy_cruise_missile.png", 140)
            enemySatelliteSprite = loadAssetBitmap(context, "naval_hd/enemy_satellite.png", 160)
            enemySonarBuoySprite = loadAssetBitmap(context, "naval_hd/enemy_sonar_buoy.png", 112)
            enemyAerialBombSprite = loadAssetBitmap(context, "naval_hd/enemy_aerial_bomb.png", 112)
            enemyFlareBeaconSprite = loadAssetBitmap(context, "naval_hd/enemy_flare_beacon.png", 112)

            // Load V8 Biome Seabed Textures & Animated Underwater Floor Props (gracefully optional)
            val seabedPaths = mapOf(
                BiomeRegion.TROPICAL to "naval_hd/seabed_tropical.jpg",
                BiomeRegion.MEDITERRANEAN to "naval_hd/seabed_mediterranean.jpg",
                BiomeRegion.DESERT to "naval_hd/seabed_desert.jpg",
                BiomeRegion.ARCTIC to "naval_hd/seabed_arctic.jpg",
                BiomeRegion.ANTARCTIC to "naval_hd/seabed_arctic.jpg",
                BiomeRegion.FJORD to "naval_hd/seabed_fjord.jpg",
                BiomeRegion.ATLANTIC to "naval_hd/seabed_atlantic.jpg",
                BiomeRegion.BIOLUMINESCENT to "naval_hd/seabed_biolum.jpg",
                BiomeRegion.VOLCANIC to "naval_hd/seabed_volcanic.jpg",
                BiomeRegion.KELP_FOREST to "naval_hd/seabed_kelp.jpg",
                BiomeRegion.MANGROVE_DELTA to "naval_hd/seabed_mangrove.jpg",
                BiomeRegion.JAPAN_ARCHIPELAGO to "naval_hd/seabed_japan.jpg",
                BiomeRegion.CARIBBEAN_PIRATE to "naval_hd/seabed_barrier_reef.jpg",
                BiomeRegion.GREAT_BARRIER_REEF to "naval_hd/seabed_barrier_reef.jpg",
                BiomeRegion.ANCIENT_ATLANTIS to "naval_hd/seabed_atlantis.jpg",
                BiomeRegion.NORTH_SEA_OILFIELD to "naval_hd/seabed_north_sea.jpg",
                BiomeRegion.MARIANA_TRENCH to "naval_hd/seabed_mariana.jpg"
            )
            for ((reg, path) in seabedPaths) {
                loadAssetBitmap(context, path, 512)?.let { bmp ->
                    seabedShaders[reg] = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    seabedTexSizes[reg] = bmp.width.toFloat().coerceAtLeast(128f)
                }
            }
            seabedPropSeagrass = loadAssetBitmap(context, "naval_hd/seabed_prop_seagrass.png", 160)
            seabedPropCoral = loadAssetBitmap(context, "naval_hd/seabed_prop_coral.png", 160)
            seabedPropRuins = loadAssetBitmap(context, "naval_hd/seabed_prop_ruins.png", 180)
            seabedPropStarfish = loadAssetBitmap(context, "naval_hd/seabed_prop_starfish.png", 150)
            seabedPropVent = loadAssetBitmap(context, "naval_hd/seabed_prop_vent.png", 180)
            seabedPropBiolum = loadAssetBitmap(context, "naval_hd/seabed_prop_biolum.png", 160)
            seabedPropArcticRock = loadAssetBitmap(context, "naval_hd/seabed_prop_arctic_rock.png", 170)
            seabedPropAnchor = loadAssetBitmap(context, "naval_hd/seabed_prop_anchor.png", 160)

            // Load V9 Underwater Dolphins, 7 New Animated Marine Species, 3 Fish Schools, Crab & Organic Water VFX
            dolphinSwimFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_dolphin_swim_$i.png", 152) }
            swordfishFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_swordfish_$i.png", 148) }
            octopusFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_octopus_$i.png", 140) }
            rayFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_ray_$i.png", 148) }
            hammerheadFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_hammerhead_$i.png", 152) }
            sealFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_seal_$i.png", 140) }
            squidFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_squid_$i.png", 148) }
            belugaFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_beluga_$i.png", 160) }
            // Load V10 Biome-Authentic Expanded Wildlife (8 New Animated Species + Wandering Albatross + 2 Schools + Lobster + Nautilus)
            narwhalFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_narwhal_$i.png", 160) }
            walrusFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_walrus_$i.png", 148) }
            whalesharkFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_whaleshark_$i.png", 168) }
            lionfishFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_lionfish_$i.png", 136) }
            morayFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_moray_$i.png", 152) }
            dugongFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_dugong_$i.png", 152) }
            anglerfishFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_anglerfish_$i.png", 148) }
            oarfishFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_oarfish_$i.png", 164) }
            albatrossFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_albatross_$i.png", 136) }
            schoolTunaSprite = loadAssetBitmap(context, "naval_hd/wildlife_school_tuna.png", 200)
            schoolBarracudaSprite = loadAssetBitmap(context, "naval_hd/wildlife_school_barracuda.png", 200)
            schoolReefSprite = loadAssetBitmap(context, "naval_hd/wildlife_school_reef.png", 190)
            schoolClownfishSprite = loadAssetBitmap(context, "naval_hd/wildlife_school_clownfish.png", 200)
            schoolHerringSprite = loadAssetBitmap(context, "naval_hd/wildlife_school_herring.png", 200)
            // Load V15/V16 Multi-Species Multi-Angle Fish Sprites (7 species x 7-10 consistent angles!)
            fishSingleStraight = loadAssetBitmap(context, "naval_hd/fish_single_straight.png", 160)
            fishSingleSprint = loadAssetBitmap(context, "naval_hd/fish_single_sprint.png", 160)
            fishSingleSwimLeft = loadAssetBitmap(context, "naval_hd/fish_single_swim_left.png", 160)
            fishSingleSwimRight = loadAssetBitmap(context, "naval_hd/fish_single_swim_right.png", 160)
            fishSingleTurnLeft = loadAssetBitmap(context, "naval_hd/fish_single_turn_left.png", 160)
            fishSingleTurnRight = loadAssetBitmap(context, "naval_hd/fish_single_turn_right.png", 160)
            fishSingleFlashLeft = loadAssetBitmap(context, "naval_hd/fish_single_flash_left.png", 160)
            fishSingleFlashRight = loadAssetBitmap(context, "naval_hd/fish_single_flash_right.png", 160)
            fishSingleDive = loadAssetBitmap(context, "naval_hd/fish_single_dive.png", 160)
            fishSingleRise = loadAssetBitmap(context, "naval_hd/fish_single_rise.png", 160)

            fishSingleStraight?.let { st ->
                fishSetMackerel = FishAngleSet(
                    straight = st,
                    swimLeft = fishSingleSwimLeft ?: st,
                    swimRight = fishSingleSwimRight ?: st,
                    turnLeft = fishSingleTurnLeft ?: fishSingleSwimLeft ?: st,
                    turnRight = fishSingleTurnRight ?: fishSingleSwimRight ?: st,
                    flash = fishSingleFlashRight ?: st,
                    dive = fishSingleDive ?: st
                )
            }
            fun loadFishSpeciesSet(prefix: String): FishAngleSet? {
                val st = loadAssetBitmap(context, "naval_hd/${prefix}_straight.png", 160) ?: return null
                val swL = loadAssetBitmap(context, "naval_hd/${prefix}_swim_left.png", 160) ?: st
                val swR = loadAssetBitmap(context, "naval_hd/${prefix}_swim_right.png", 160) ?: st
                val tnL = loadAssetBitmap(context, "naval_hd/${prefix}_turn_left.png", 160) ?: swL
                val tnR = loadAssetBitmap(context, "naval_hd/${prefix}_turn_right.png", 160) ?: swR
                val fl = loadAssetBitmap(context, "naval_hd/${prefix}_flash.png", 160) ?: st
                val dv = loadAssetBitmap(context, "naval_hd/${prefix}_dive.png", 160) ?: st
                return FishAngleSet(st, swL, swR, tnL, tnR, fl, dv)
            }
            fishSetTuna = loadFishSpeciesSet("fish_tuna")
            fishSetBarracuda = loadFishSpeciesSet("fish_barracuda")
            fishSetClownfish = loadFishSpeciesSet("fish_clownfish")
            fishSetBlueTang = loadFishSpeciesSet("fish_bluetang")
            fishSetAnthias = loadFishSpeciesSet("fish_anthias")
            fishSetLanternfish = loadFishSpeciesSet("fish_lanternfish")
            crabSprite = loadAssetBitmap(context, "naval_hd/wildlife_crab.png", 112)
            lobsterSprite = loadAssetBitmap(context, "naval_hd/wildlife_lobster.png", 128)
            nautilusSprite = loadAssetBitmap(context, "naval_hd/wildlife_nautilus.png", 124)
            sinkingFoamSprite = loadAssetBitmap(context, "naval_hd/vfx_sinking_foam.png", 260)
            whitecapFoamSprite = loadAssetBitmap(context, "naval_hd/vfx_whitecap_foam.png", 180)
            sonarWaveSprite = loadAssetBitmap(context, "naval_hd/vfx_sonar_wave.png", 240)
            bubbleClusterSprite = loadAssetBitmap(context, "naval_hd/vfx_bubble_cluster.png", 120)
            val causticsBmp = loadAssetBitmap(context, "naval_hd/vfx_seabed_caustics.jpg", 512)
                ?: buildProceduralCausticsTexture(256)
            seabedCausticsBmp = causticsBmp
            seabedCausticsShader = BitmapShader(causticsBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

            // Load V12 Photorealistic VFX Models (auto-resolves .webp before .png!)
            shockwaveRingSprite = loadAssetBitmap(context, "naval_hd/vfx_shockwave_ring.png", 256)
            snowflakeSprites = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_snowflake_$i.png", 96) }
            rainStreakSprite = loadAssetBitmap(context, "naval_hd/vfx_rain_streak.png", 192)
            mistBankSprite = loadAssetBitmap(context, "naval_hd/vfx_mist_bank.png", 360)
            emberSparkSprite = loadAssetBitmap(context, "naval_hd/vfx_ember_spark.png", 220)
            lightningBoltSprite = loadAssetBitmap(context, "naval_hd/vfx_lightning_bolt.png", 420)
            thrusterPlumeSprite = loadAssetBitmap(context, "naval_hd/vfx_thruster_plume.png", 320)
            jetContrailSprite = loadAssetBitmap(context, "naval_hd/vfx_jet_contrail.png", 300)

            // Load V13 Frame-by-Frame Animated Missiles + 3D Perspective Terminal Dive + Afterburner + VLS Launch + Rocket Smoke
            cruiseMissileFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/proj_cruise_missile_$i.png", 184) }
            cruiseMissileDiveFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/proj_cruise_missile_dive_$i.png", 184) }
            salvoRocketFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/proj_salvo_rocket_$i.png", 176) }
            salvoRocketDiveFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/proj_salvo_rocket_dive_$i.png", 176) }
            enemyCruiseMissileFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/enemy_cruise_missile_$i.png", 184) }
            enemyCruiseMissileDiveFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/enemy_cruise_missile_dive_$i.png", 184) }
            enemySalvoRocketFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/enemy_salvo_rocket_$i.png", 176) }
            enemySalvoRocketDiveFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/enemy_salvo_rocket_dive_$i.png", 176) }
            missileFlameFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_missile_flame_$i.png", 260) }
            missileLaunchFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_missile_launch_$i.png", 220) }
            missileSmokeFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_missile_smoke_$i.png", 128) }

            // Load V14 Global World Expansion Landmarks, Seabed Props & Sailing Schooner
            mangroveIslandSprite = loadAssetBitmap(context, "naval_hd/env_mangrove_island.png", 300)
            japanSakuraIslandSprite = loadAssetBitmap(context, "naval_hd/env_japan_sakura_island.png", 300)
            windTurbineRigSprite = loadAssetBitmap(context, "naval_hd/obj_wind_turbine_rig.png", 280)
            caribbeanFortIslandSprite = loadAssetBitmap(context, "naval_hd/env_caribbean_fort_island.png", 300)
            seabedPropGalleon = loadAssetBitmap(context, "naval_hd/seabed_prop_galleon.png", 240)
            seabedPropAtlantisTemple = loadAssetBitmap(context, "naval_hd/seabed_prop_atlantis_temple.png", 240)
            seabedPropKelpCanopy = loadAssetBitmap(context, "naval_hd/seabed_prop_kelp_canopy.png", 220)
            sailingSchoonerSprite = loadAssetBitmap(context, "naval_hd/obj_sailing_schooner.png", 240)

            // Load V17/V19 Real-Life Animated Marine Predation (10 Species x 3-Frame Sequences!) & Plunge-Diving Seabirds
            sharkBiteSprite = loadAssetBitmap(context, "naval_hd/wildlife_shark_bite.png", 176)
            orcaBiteSprite = loadAssetBitmap(context, "naval_hd/wildlife_orca_bite.png", 176)
            hammerheadBiteSprite = loadAssetBitmap(context, "naval_hd/wildlife_hammerhead_bite.png", 176)
            swordfishStrikeSprite = loadAssetBitmap(context, "naval_hd/wildlife_swordfish_strike.png", 176)
            dolphinStrikeSprite = loadAssetBitmap(context, "naval_hd/wildlife_dolphin_strike.png", 176)
            sharkAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_shark_attack_$i.png", 184) }
            orcaAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_orca_attack_$i.png", 184) }
            sealAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_seal_attack_$i.png", 176) }
            hammerheadAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_hammerhead_attack_$i.png", 184) }
            swordfishAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_swordfish_attack_$i.png", 184) }
            dolphinAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_dolphin_attack_$i.png", 176) }
            morayAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_moray_attack_$i.png", 176) }
            lionfishAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_lionfish_attack_$i.png", 168) }
            squidAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_squid_attack_$i.png", 184) }
            anglerfishAttackFrames = (0 until 3).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_anglerfish_attack_$i.png", 176) }
            seagullDiveSprite = loadAssetBitmap(context, "naval_hd/bird_seagull_dive.png", 148)
            seagullCatchSprite = loadAssetBitmap(context, "naval_hd/bird_seagull_catch.png", 148)
            albatrossDiveSprite = loadAssetBitmap(context, "naval_hd/bird_albatross_dive.png", 148)
            albatrossCatchSprite = loadAssetBitmap(context, "naval_hd/bird_albatross_catch.png", 148)
            predationScalesSprite = loadAssetBitmap(context, "naval_hd/vfx_predation_scales.png", 180)
            predationVortexSprite = loadAssetBitmap(context, "naval_hd/vfx_predation_vortex.png", 180)

            oceanDeepShader = BitmapShader(oceanDeepBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            oceanSheenShader = BitmapShader(oceanSheenBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

            val shipAssetMap = mapOf(
                WarshipClass.CARRIER to Triple("naval_hd/ship_carrier.png", "naval_hd/ship_carrier_sunk.png", 640),
                WarshipClass.BATTLESHIP to Triple("naval_hd/ship_battleship.png", "naval_hd/ship_battleship_sunk.png", 580),
                WarshipClass.DESTROYER to Triple("naval_hd/ship_destroyer.png", "naval_hd/ship_destroyer_sunk.png", 460),
                WarshipClass.SUBMARINE to Triple("naval_hd/ship_submarine.png", "naval_hd/ship_submarine_sunk.png", 460),
                WarshipClass.CORVETTE to Triple("naval_hd/ship_corvette.png", "naval_hd/ship_corvette_sunk.png", 350),
                WarshipClass.GUNBOAT to Triple("naval_hd/ship_gunboat.png", "naval_hd/ship_gunboat_sunk.png", 260)
            )
            val enemyShipAssetMap = mapOf(
                WarshipClass.CARRIER to Triple("naval_hd/enemy_ship_carrier.png", "naval_hd/enemy_ship_carrier_sunk.png", 640),
                WarshipClass.BATTLESHIP to Triple("naval_hd/enemy_ship_battleship.png", "naval_hd/enemy_ship_battleship_sunk.png", 580),
                WarshipClass.DESTROYER to Triple("naval_hd/enemy_ship_destroyer.png", "naval_hd/enemy_ship_destroyer_sunk.png", 460),
                WarshipClass.SUBMARINE to Triple("naval_hd/enemy_ship_submarine.png", "naval_hd/enemy_ship_submarine_sunk.png", 460),
                WarshipClass.CORVETTE to Triple("naval_hd/enemy_ship_corvette.png", "naval_hd/enemy_ship_corvette_sunk.png", 350),
                WarshipClass.GUNBOAT to Triple("naval_hd/enemy_ship_gunboat.png", "naval_hd/enemy_ship_gunboat_sunk.png", 260)
            )
            for (cls in WarshipClass.entries) {
                val (intactPath, sunkPath, maxW) = shipAssetMap.getValue(cls)
                shipBitmaps[cls] = loadAssetBitmap(context, intactPath, maxW) ?: buildStudioWarshipSprite(cls)
                loadAssetBitmap(context, sunkPath, maxW)?.let { sunkShipBitmaps[cls] = it }

                val seabedPath = sunkPath.replace("_sunk.png", "_seabed.png")
                loadAssetBitmap(context, seabedPath, maxW)?.let { seabedShipBitmaps[cls] = it }

                val (eIntactPath, eSunkPath, eMaxW) = enemyShipAssetMap.getValue(cls)
                loadAssetBitmap(context, eIntactPath, eMaxW)?.let { enemyShipBitmaps[cls] = it }
                loadAssetBitmap(context, eSunkPath, eMaxW)?.let { enemySunkShipBitmaps[cls] = it }
                val eSeabedPath = eSunkPath.replace("_sunk.png", "_seabed.png")
                loadAssetBitmap(context, eSeabedPath, eMaxW)?.let { enemySeabedShipBitmaps[cls] = it }
            }
            ready = true
        }
    }

    private fun buildOrganicOceanTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val heights = FloatArray(sz * sz)
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val warpX = fx + (tileNoise(fx * 4f, fy * 4f, 4) - 0.5f) * 0.16f
                val warpY = fy + (tileNoise(fx * 4f + 1.7f, fy * 4f + 2.3f, 4) - 0.5f) * 0.16f
                heights[y * sz + x] = fbmTile(warpX, warpY)
            }
        }
        val lx = -0.50f; val ly = -0.60f; val lz = 0.62f
        for (y in 0 until sz) {
            val yU = (y - 1 + sz) % sz; val yD = (y + 1) % sz
            for (x in 0 until sz) {
                val xL = (x - 1 + sz) % sz; val xR = (x + 1) % sz
                val dx = (heights[y * sz + xR] - heights[y * sz + xL]) * 6.5f
                val dy = (heights[yD * sz + x] - heights[yU * sz + x]) * 6.5f
                val invLen = 1f / kotlin.math.sqrt(dx * dx + dy * dy + 1f)
                val nx = -dx * invLen; val ny = -dy * invLen; val nz = invLen
                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val spec = diff.pow(14f)
                val hVal = heights[y * sz + x]
                val r = (6f + diff * 20f + hVal * 14f + spec * 145f).roundToInt()
                val g = (30f + diff * 50f + hVal * 30f + spec * 180f).roundToInt()
                val b = (56f + diff * 72f + hVal * 42f + spec * 200f).roundToInt()
                px[y * sz + x] = packArgb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildOceanSheenTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val n1 = tileNoise(fx * 6f, fy * 12f, 12)
                val n2 = tileNoise(fx * 12f + 0.5f, fy * 6f + 0.3f, 12)
                val v = ((n1 * n2 - 0.30f) * 2.6f).coerceIn(0f, 1f)
                val alpha = (v.pow(2.4f) * 82f).roundToInt().coerceIn(0, 100)
                px[y * sz + x] = packArgb(alpha, 195, 238, 255)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildOrganicFireFrame(sz: Int, phaseOff: Float): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) {
            val ny = (y - sz * 0.64f) / (sz * 0.56f)
            for (x in 0 until sz) {
                val nx = (x - half) / (sz * 0.38f)
                val riseFactor = (-ny).coerceIn(0f, 1.2f)
                val taperX = nx / (1.05f - riseFactor * 0.42f).coerceAtLeast(0.28f)
                val turb = tileNoise(x * 0.12f + phaseOff, y * 0.14f + phaseOff * 1.3f, 16) * 0.52f +
                    tileNoise(x * 0.24f - phaseOff, y * 0.24f, 24) * 0.26f
                val dist = hypot(taperX, ny * 0.92f) - turb * 0.58f
                if (dist >= 0.88f) { px[y * sz + x] = 0; continue }
                val heat = (1f - (dist.coerceAtLeast(0f) / 0.88f)).coerceIn(0f, 1f)
                val alpha = (heat.pow(1.1f) * 255f).roundToInt().coerceIn(0, 255)
                val (r, g, b) = when {
                    heat > 0.72f -> Triple(255, 248, (180 + (heat - 0.72f) * 260f).roundToInt())
                    heat > 0.42f -> Triple(255, (125 + (heat - 0.42f) / 0.30f * 120f).roundToInt(), (18 + (heat - 0.42f) / 0.30f * 130f).roundToInt())
                    else -> Triple((210 + heat / 0.42f * 45f).roundToInt(), (28 + heat / 0.42f * 95f).roundToInt(), 6)
                }
                px[y * sz + x] = packArgb(alpha, r, g, b)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildSoftSmokeSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx, dy)
            val puff = tileNoise(x * 0.10f, y * 0.10f, 12) * 0.36f + tileNoise(x * 0.22f, y * 0.22f, 24) * 0.16f
            val d = (dist - puff * 0.42f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val density = (1f - d / 0.95f).pow(1.65f)
            val shade = (36f + ((-dx * 0.4f - dy * 0.6f + 0.5f).coerceIn(0f, 1f)) * 50f).roundToInt()
            px[y * sz + x] = packArgb((density * 180f).roundToInt(), shade, shade + 4, shade + 10)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildFrothySplashSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx * 1.12f, dy)
            val spray = tileNoise(x * 0.16f, y * 0.16f, 16) * 0.40f + hash2(x / 2, y / 2) * 0.20f
            val d = (dist - spray * 0.48f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val dens = (1f - d / 0.95f).pow(1.45f)
            val froth = (spray * 55f).roundToInt()
            px[y * sz + x] = packArgb((dens * 235f).roundToInt(), 212 + froth, 240 + froth / 2, 255)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildProceduralCausticsTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val w1 = abs(sin((fx * 5f + fy * 3f + tileNoise(fx * 4f, fy * 4f, 4) * 1.4f) * PI.toFloat()))
                val w2 = abs(sin((fx * 3f - fy * 6f + tileNoise(fx * 5f + 2f, fy * 5f + 1f, 5) * 1.3f) * PI.toFloat()))
                val ridge = ((1f - w1).pow(6f) + (1f - w2).pow(6f)).coerceIn(0f, 1.35f)
                val v = (ridge * 225f).roundToInt().coerceIn(0, 255)
                px[y * sz + x] = packArgb(255, (v * 0.88f).roundToInt(), (v * 0.97f).roundToInt(), v)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildStudioWarshipSprite(cls: WarshipClass): Bitmap {
        val bw = when (cls) {
            WarshipClass.CARRIER -> 560
            WarshipClass.BATTLESHIP -> 500
            WarshipClass.DESTROYER -> 420
            WarshipClass.SUBMARINE -> 400
            WarshipClass.CORVETTE -> 300
            WarshipClass.GUNBOAT -> 220
        }
        val bh = 164
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = AndroidCanvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        val w = bw.toFloat(); val h = bh.toFloat(); val cy = h * 0.50f
        val padX = 16f; val left = padX; val right = w - padX; val len = right - left
        val halfBeam = if (cls == WarshipClass.CARRIER) h * 0.39f else h * 0.30f

        fun makeHullPath(inset: Float = 0f, offX: Float = 0f, offY: Float = 0f): AndroidPath {
            val l = left + inset + offX; val r = right - inset + offX
            val hb = (halfBeam - inset).coerceAtLeast(6f)
            val ln = (r - l).coerceAtLeast(10f)
            val y0 = cy + offY
            return AndroidPath().apply {
                when (cls) {
                    WarshipClass.CARRIER -> {
                        moveTo(l, y0 - hb * 0.62f); lineTo(l + ln * 0.14f, y0 - hb * 0.96f); lineTo(r - ln * 0.08f, y0 - hb * 0.90f)
                        lineTo(r, y0 - hb * 0.56f); lineTo(r, y0 + hb * 0.56f); lineTo(r - ln * 0.08f, y0 + hb * 0.92f)
                        lineTo(l + ln * 0.18f, y0 + hb); lineTo(l, y0 + hb * 0.62f); close()
                    }
                    WarshipClass.SUBMARINE -> {
                        moveTo(l, y0)
                        cubicTo(l + ln * 0.04f, y0 - hb * 0.92f, l + ln * 0.26f, y0 - hb, l + ln * 0.45f, y0 - hb * 0.95f)
                        lineTo(r - ln * 0.22f, y0 - hb * 0.68f); quadTo(r - ln * 0.03f, y0 - hb * 0.36f, r, y0)
                        quadTo(r - ln * 0.03f, y0 + hb * 0.36f, r - ln * 0.22f, y0 + hb * 0.68f)
                        lineTo(l + ln * 0.45f, y0 + hb * 0.95f)
                        cubicTo(l + ln * 0.26f, y0 + hb, l + ln * 0.04f, y0 + hb * 0.92f, l, y0); close()
                    }
                    else -> {
                        moveTo(l, y0)
                        cubicTo(l + ln * 0.09f, y0 - hb * 0.72f, l + ln * 0.24f, y0 - hb, l + ln * 0.42f, y0 - hb)
                        lineTo(r - ln * 0.10f, y0 - hb * 0.88f); quadTo(r, y0 - hb * 0.66f, r, y0 - hb * 0.35f)
                        lineTo(r, y0 + hb * 0.35f); quadTo(r, y0 + hb * 0.66f, r - ln * 0.10f, y0 + hb * 0.88f)
                        lineTo(l + ln * 0.42f, y0 + hb)
                        cubicTo(l + ln * 0.24f, y0 + hb, l + ln * 0.09f, y0 + hb * 0.72f, l, y0); close()
                    }
                }
            }
        }
        p.shader = null; p.color = 0x82000A14.toInt()
        cv.drawPath(makeHullPath(inset = -3f, offX = 6f, offY = 10f), p)
        val outerHull = makeHullPath(0f)
        p.shader = LinearGradient(0f, cy - halfBeam, 0f, cy + halfBeam, intArrayOf(0xFFF1F5F9.toInt(), 0xFFCBD5E1.toInt(), 0xFF64748B.toInt(), 0xFF334155.toInt()), floatArrayOf(0f, 0.32f, 0.72f, 1f), Shader.TileMode.CLAMP)
        cv.drawPath(outerHull, p)
        strokeP.color = 0x99FFFFFF.toInt(); strokeP.strokeWidth = 2.0f
        cv.drawPath(outerHull, strokeP)
        return bmp
    }
}

private data class NavalShip(
    val id: Int,
    val shipClass: WarshipClass,
    val nameHe: String,
    val nameEn: String,
    val length: Int,
    val cells: List<Pair<Int, Int>>,
    val horizontal: Boolean
)

private data class GridSeaFeature(
    val col: Int,
    val row: Int,
    val kind: Int, // 0 = Semi-Cloaked Sea Mine (3x3 blast + enemy counter-ping!), 1 = Supply Drop Crate (+weapon or +hull repair!)
    var triggered: Boolean = false,
    var revealedBySonar: Boolean = false,
    var turnsLeft: Int = 8
)

private class IncomingMissile3D(
    val startGx: Float,
    val startGy: Float,
    val targetGx: Float,
    val targetGy: Float,
    val targetC: Int,
    val targetR: Int,
    val peakZ: Float,
    val isEnemyShell: Boolean,
    val isSalvo: Boolean,
    var progress: Float = 0f,
    val durationSec: Float = 0.72f,
    var animPhase: Float = 0f,
    var smokeAccum: Float = 0f
)

private class MissileLaunchBurst3D(
    val gx: Float,
    val gy: Float,
    val isEnemy: Boolean,
    val rotDeg: Float = Random.nextFloat() * 360f,
    var progress: Float = 0f
)

private class UnderwaterTorpedo(
    val col: Int,
    var currentGy: Float,
    val stopRow: Int,
    val hitTarget: Boolean,
    val isEnemy: Boolean = false
)

private class FighterJetSquadron3D(
    val rowIndex: Int,
    val pendingCols: MutableList<Int>,
    var progress: Float = 0f,
    val isEnemy: Boolean = false
)

private class SatelliteSweepBeam(
    var progress: Float = 0f,
    var revealedDone: Boolean = false,
    val isEnemy: Boolean = false
)

private class WaterGeyser3D(
    val gx: Float,
    val gy: Float,
    var progress: Float = 0f,
    val maxHeightZ: Float = 1.45f
)

private class ExplosionBurst3D(
    val gx: Float,
    val gy: Float,
    val gz: Float,
    val scale: Float,
    var progress: Float = 0f
)

private class SmokePuff3D(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var sizePx: Float,
    var rotationDeg: Float,
    val rotSpeed: Float,
    var life: Float = 1f,
    val isRocketSmoke: Boolean = false,
    val variant: Int = 0
)

private class SonarPulse3D(
    val centerGx: Float,
    val centerGy: Float,
    var progress: Float = 0f,
    val isEnemy: Boolean = false
)

private class CombatCallout3D(
    val gx: Float,
    val gy: Float,
    val text: String,
    val color: Color,
    var progress: Float = 0f
)

private class StormRainDrop(
    var xNorm: Float,
    var yNorm: Float,
    val speed: Float,
    val lenPx: Float
)

private enum class PredatorHuntState {
    CRUISING,      // Calm patrol while hunger builds
    STALKING,      // Closing in on matched-diet prey school or target
    CHASING,       // Full-speed sprint targeting an edge/straggler fish
    LUNGING_BITE,  // Active open-jaw bite/strike animation frame
    DIGESTING      // Satiated calm recovery before next hunt
}

private enum class BirdHuntState {
    SOARING,            // Thermal gliding / scanning surface waters for shallow fish
    CIRCLING_LOCK,      // Tightening turn directly over a shallow prey fish
    PLUNGE_DIVING,      // Wings tucked back into sleek aerodynamic dart plunge
    CLIMBING_WITH_FISH  // Rising back up with gleaming silver fish held in beak!
}

private class AmbientPredationVfx(
    val xNorm: Float,
    val yNorm: Float,
    val sizeScale: Float,
    var progress: Float = 0f,
    val rotDeg: Float = 0f,
    val isScales: Boolean = true
)

private class AmbientSeaBird(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var turnTimerSec: Float,
    var wingPhase: Float,
    var flapBurstSec: Float, // > 0 = active wingbeats; <= 0 = graceful thermal glide!
    var glideTimerSec: Float,
    var altitude: Float, // 0.06 (water strike) .. 1.25 (high soar) — drives scale & shadow offset
    val scale: Float,
    var birdKind: Int = 0, // 0=Seagull, 1=Scarlet Macaw Parrot, 2=Tropical Toucan, 3=Wandering Albatross
    var hunger: Float = 0.15f,
    var digestCooldownSec: Float = 12f,
    var huntState: BirdHuntState = BirdHuntState.SOARING,
    var targetSchoolIdx: Int = -1,
    var targetX: Float = xNorm,
    var targetY: Float = yNorm,
    var stateTimerSec: Float = 0f,
    var hasCaughtFish: Boolean = false
)

private class AmbientJumpingDolphin(
    var xNorm: Float,
    var yNorm: Float,
    var baseYNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var steerTimerSec: Float,
    var swimAnimPhase: Float,
    var jumpTimer: Float, // < 0f = cruising continuously underwater; 0f..1f = breaching above surface!
    var cooldownSec: Float,
    var exitSplashed: Boolean = false,
    var entrySplashed: Boolean = false,
    val scale: Float,
    var hunger: Float = 0.25f,
    var huntState: PredatorHuntState = PredatorHuntState.CRUISING,
    var targetSchoolIdx: Int = -1,
    var lungeTimerSec: Float = 0f,
    var digestTimerSec: Float = 0f,
    var fleeTimerSec: Float = 0f,
    var strikeWindup: Boolean = false
)

private enum class FishSchoolFormation {
    STREAM,      // Flowing elongated river/ribbon formation
    BAIT_BALL,   // Dense swirling defensive vortex
    TORUS,       // Rotating hollow donut/ring school
    WEDGE,       // Synchronized V-shaped cruising formation
    FORAGING     // Relaxed loose drifting reef cloud
}

private class LiveSchoolFish(
    var xNorm: Float,
    var yNorm: Float,
    var vx: Float,
    var vy: Float,
    var headingRad: Float,
    var angularVel: Float = 0f,
    var swimPhase: Float = 0f,
    var zDepth: Float = 0.45f,    // 0.12 = shallow sunlit water, 0.88 = deep near seabed
    var zVel: Float = 0f,
    var flashTimer: Float = 0f,   // > 0 triggers bright sunlit silver-flank banking sprite!
    var splitBranch: Int = 0,     // 0 = primary group, 1 = split sub-school
    var scatterTimer: Float = 0f, // > 0 = high-speed predator/explosion escape burst
    val sizeScale: Float = 1f,
    val phaseOffset: Float = 0f,
    val colorVariant: Int = 0,
    var spawnAlpha: Float = 1f
)

private class AmbientFishSchool(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var steerTimerSec: Float,
    var kind: Int, // 0=Yellowfin Tuna, 1=Great Barracuda, 2=Royal Blue Tang, 3=Lyretail Anthias, 4=Silver Mackerel/Sardines, 5=Clownfish & Blue Tang, 6=Bioluminescent Lanternfish, 7=Arctic Herring
    val scale: Float,
    val phase: Float,
    var formation: FishSchoolFormation = FishSchoolFormation.STREAM,
    var formationTimerSec: Float = 8f,
    var swirlDir: Float = 1f,
    var isSplit: Boolean = false,
    var splitTimerSec: Float = 12f,
    var splitAnchorX: Float = xNorm,
    var splitAnchorY: Float = yNorm,
    var splitHeadingRad: Float = headingRad,
    var splitTurnRate: Float = 0f,
    var splitTargetTurnRate: Float = 0f,
    var splitSteerTimerSec: Float = 2.4f,
    var targetMemberCount: Int = 18,
    var underAttackTimerSec: Float = 0f,
    var replenishTimerSec: Float = 0f,
    var panicWaveOriginX: Float = xNorm,
    var panicWaveOriginY: Float = yNorm,
    var panicWaveRadius: Float = 0f,
    var panicWaveActive: Boolean = false,
    var schoolHunger: Float = 0.22f,
    var schoolDigestSec: Float = 10f,
    val members: MutableList<LiveSchoolFish> = mutableListOf()
) {
    fun populateMembers(count: Int, seedOffset: Int) {
        targetMemberCount = count
        members.clear()
        val rng = Random(seedOffset * 7919 + 1337)
        for (i in 0 until count) {
            val angle = rng.nextFloat() * (2f * PI.toFloat())
            val rad = 0.012f + rng.nextFloat() * 0.036f
            val fx = (xNorm + cos(angle) * rad).coerceIn(0.05f, 0.95f)
            val fy = (yNorm + sin(angle) * rad * 0.70f).coerceIn(0.05f, 0.95f)
            val h = headingRad + (rng.nextFloat() - 0.5f) * 0.45f
            val sp = speed * (0.9f + rng.nextFloat() * 0.25f)
            members.add(
                LiveSchoolFish(
                    xNorm = fx,
                    yNorm = fy,
                    vx = cos(h) * sp,
                    vy = sin(h) * sp * 0.65f,
                    headingRad = h,
                    swimPhase = rng.nextFloat() * (2f * PI.toFloat()),
                    zDepth = 0.24f + rng.nextFloat() * 0.50f,
                    sizeScale = 0.78f + rng.nextFloat() * 0.42f,
                    phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                    colorVariant = i % 2
                )
            )
        }
    }
}

private class AmbientSeabedCrab(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var moveTimerSec: Float,
    var pauseTimerSec: Float,
    val scale: Float,
    val phase: Float,
    var kind: Int = 0, // -1=None, 0=Giant Crab, 1=Spiny Rock Lobster, 2=Chambered Nautilus
    var respawnTimerSec: Float = 0f
)

private class AmbientSurfaceSplash(
    val xNorm: Float,
    val yNorm: Float,
    val sizeDp: Float,
    var progress: Float = 0f,
    val speed: Float = 1.05f,
    val rotDeg: Float = 0f
)

private class AmbientMarineCreature(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var baseSpeed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var steerTimerSec: Float,
    var depth: Float, // 0.15 = near surface (clearer), 0.85 = deep water (fainter)
    var targetDepth: Float,
    var swimAnimPhase: Float,
    var species: Int, // 0=Whale, 1=Manta Ray, 2=Shark, 3=Sea Turtle, 4=Orca, 5=Jellyfish, 6=Penguin, 7=Swordfish, 8=Octopus, 9=EagleRay, 10=Hammerhead, 11=Seal, 12=GiantSquid, 13=Beluga, 14=Narwhal, 15=Walrus, 16=WhaleShark, 17=Lionfish, 18=MorayEel, 19=Dugong, 20=Anglerfish, 21=Oarfish
    var scale: Float,
    val phase: Float,
    var hunger: Float = 0.35f,
    var huntState: PredatorHuntState = PredatorHuntState.CRUISING,
    var targetSchoolIdx: Int = -1,
    var targetCreatureIdx: Int = -1,
    var targetCrabIdx: Int = -1,
    var lungeTimerSec: Float = 0f,
    var digestTimerSec: Float = 0f,
    var killsThisMeal: Int = 0,
    var fleeTimerSec: Float = 0f,
    var respawnTimerSec: Float = 0f,
    var strikeWindup: Boolean = false
)

// =====================================================================
// V18 REAL-LIFE MULTI-TIER MARINE FOOD CHAIN (TROPHIC PYRAMID L1 -> L5!)
// =====================================================================
// Trophic Level 1: Crabs, Lobsters, Nautilus, Jellyfish, Forage Schools (Sardines, Herring, Anthias, Clownfish, Blue Tang, Lanternfish)
// Trophic Level 2: Peaceful Herbivores & Filter Feeders (Dugong, Whale, Whale Shark, Manta Ray — NEVER hunt fish/animals!)
// Trophic Level 3: Secondary Predators (Turtle->Jellyfish; Octopus/Ray/Walrus->Crabs/Lobsters; Penguin->Herring; Lionfish/Moray->Reef Fish; Anglerfish/Oarfish->Lanternfish; Tuna/Barracuda->Forage Fish; Seagulls/Albatross->Shallow Forage Fish)
// Trophic Level 4: Large Predators (Leopard/Spotted Seal->Penguins/Herring/Octopus; Beluga/Narwhal->Herring/Squid; Dolphins->Sardines/Herring; Swordfish->Mackerel/Tuna/Squid; Hammerhead->Eagle Rays/Octopus/Barracuda; Giant Squid->Lanternfish/Anglerfish)
// Trophic Level 5: Apex Predators (Shark->Seals/Turtles/Rays/Tuna/Barracuda/Swordfish; Orca->Seals/Penguins/Narwhals/Belugas/Walrus/Rays/Herring/Sharks)
private fun predatorEatsSchoolKind(species: Int, schoolKind: Int): Boolean = when (species) {
    2 -> schoolKind == 0 || schoolKind == 1 || schoolKind == 4 || schoolKind == 7 // Shark: Tuna, Barracuda, Mackerel/Sardines, Herring
    10 -> schoolKind == 1 || schoolKind == 2 || schoolKind == 4 || schoolKind == 7 // Hammerhead: Barracuda, Blue Tang, Mackerel, Herring
    4 -> schoolKind == 0 || schoolKind == 4 || schoolKind == 7 // Orca: Herring, Tuna, Mackerel
    7 -> schoolKind == 0 || schoolKind == 4 || schoolKind == 7 // Swordfish: Mackerel, Herring, Tuna
    17, 18 -> schoolKind == 2 || schoolKind == 3 || schoolKind == 5 // Lionfish & Moray Eel: Reef Anthias, Clownfish, Blue Tang
    12, 20, 21 -> schoolKind == 6 // Giant Squid, Abyssal Anglerfish & Oarfish: Deep-Sea Bioluminescent Lanternfish
    6, 11 -> schoolKind == 4 || schoolKind == 7 // Penguin & Seal: Cold-Water Herring & Sardines
    13, 14 -> schoolKind == 7 || schoolKind == 4 // Beluga & Narwhal: Arctic Herring & Mackerel
    else -> false // Whales, Whale Sharks, Mantas (filter feeders), Dugongs (herbivore), Turtles (jellyfish), Crabs/Octopus/Walrus (benthic) NEVER chase fish schools!
}

private fun schoolEatsSchoolKind(predSchoolKind: Int, preySchoolKind: Int): Boolean = when (predSchoolKind) {
    0 -> preySchoolKind == 4 || preySchoolKind == 7 // Yellowfin Tuna schools hunt Sardines, Mackerel & Herring!
    1 -> preySchoolKind == 4 || preySchoolKind == 3 || preySchoolKind == 2 || preySchoolKind == 5 // Great Barracuda packs hunt Sardines & smaller reef fish!
    else -> false
}

private fun predatorEatsMarineSpecies(predSpecies: Int, preySpecies: Int): Boolean = when (predSpecies) {
    4 -> preySpecies == 11 || preySpecies == 6 || preySpecies == 14 || preySpecies == 13 || preySpecies == 15 || preySpecies == 9 || preySpecies == 2 // Orca (L5 Apex): Seals, Penguins, Narwhals, Belugas, Walruses, Eagle Rays & even Sharks!
    2 -> preySpecies == 11 || preySpecies == 3 || preySpecies == 9 || preySpecies == 8 || preySpecies == 18 || preySpecies == 17 || preySpecies == 7 || preySpecies == 12 // Shark (L5): Seals, Sea Turtles, Eagle Rays, Octopus, Morays, Lionfish, Swordfish & Squid!
    10 -> preySpecies == 9 || preySpecies == 8 || preySpecies == 18 || preySpecies == 17 // Hammerhead (L4-5): Eagle Rays (favorite!), Octopus, Morays & Lionfish!
    11 -> preySpecies == 6 || preySpecies == 8 // Leopard / Spotted Seal (L4): Emperor Penguins (classic Antarctic food chain!) & Octopus!
    7 -> preySpecies == 12 // Swordfish (L4): Squid!
    13, 14 -> preySpecies == 12 || preySpecies == 8 // Beluga & Narwhal (L4): Squid & Octopus!
    18 -> preySpecies == 8 || preySpecies == 17 // Moray Eel (L3): Reef Octopus & Lionfish!
    12 -> preySpecies == 20 // Giant Squid (L4): Abyssal Anglerfish!
    3 -> preySpecies == 5 // Sea Turtle (L3): Jellyfish!
    else -> false
}

private fun marinePreyPreferenceBonus(predSpecies: Int, preySpecies: Int): Float = when {
    predSpecies == 11 && preySpecies == 6 -> -0.14f // Leopard Seals actively prioritize Penguins in Antarctic waters!
    predSpecies == 4 && (preySpecies == 11 || preySpecies == 6) -> -0.14f // Orcas prioritize Seals & Penguins!
    predSpecies == 10 && preySpecies == 9 -> -0.15f // Hammerhead Sharks famously specialize in Spotted Eagle Rays!
    predSpecies == 2 && (preySpecies == 11 || preySpecies == 3) -> -0.12f // Great/Reef Sharks favor Seals & Sea Turtles!
    predSpecies == 3 && preySpecies == 5 -> -0.16f // Sea Turtles actively seek Jellyfish!
    predSpecies == 18 && preySpecies == 8 -> -0.10f // Moray Eels actively ambush Reef Octopus!
    predSpecies == 12 && preySpecies == 20 -> -0.10f // Giant Squid hunts Anglerfish in the deep!
    else -> -0.04f
}

private fun predatorEatsCrab(species: Int, crabKind: Int): Boolean = when (species) {
    8, 9, 15, 18 -> crabKind == 0 || crabKind == 1 // Octopus, Eagle Rays, Walruses & Moray Eels eat seabed Crabs & Lobsters!
    else -> false
}

private fun dolphinEatsSchoolKind(schoolKind: Int): Boolean =
    schoolKind == 4 || schoolKind == 7 // Bottlenose Dolphins herd & hunt Sardines, Mackerel & Herring!

private fun birdEatsSchoolKind(birdKind: Int, schoolKind: Int): Boolean = when (birdKind) {
    0 -> schoolKind == 4 || schoolKind == 7 || schoolKind == 3 // Seagulls snatch shallow Sardines, Herring & small surface Anthias (NEVER giant Tuna/Barracuda!)
    3 -> schoolKind == 4 || schoolKind == 7 || schoolKind == 0 // Wandering Albatrosses skim Herring, Mackerel & juvenile surface Tuna
    else -> false // Scarlet Macaws (1) & Toucans (2) are fruit-eaters — NEVER dive for fish!
}

private fun isPredatorThreatToSchool(species: Int, schoolKind: Int): Boolean =
    predatorEatsSchoolKind(species, schoolKind)

private class AmbientWhitecap(
    var xNorm: Float,
    var yNorm: Float,
    var life: Float,
    val maxLife: Float,
    val widthDp: Float,
    val driftSpeed: Float
)

private class AmbientCloud(
    var xNorm: Float,
    var yNorm: Float,
    val speedX: Float,
    val speedY: Float,
    val radiusFrac: Float,
    val variantIdx: Int = 0
)

private class AmbientPatrolBoat(
    var xNorm: Float = 0.14f,
    var yNorm: Float = 0.86f,
    var headingRad: Float = 0.0f,
    var wpIndex: Int = 0
)

private class AmbientDriftingKelp(
    var xNorm: Float,
    var yNorm: Float,
    var rotDeg: Float,
    val scale: Float,
    var variant: Int = 0
)

private class AmbientSnowFlake(
    var xNorm: Float,
    var yNorm: Float,
    val fallSpeed: Float,
    val driftPhase: Float,
    val radiusDp: Float
)

private class AmbientEmberMote(
    var xNorm: Float,
    var yNorm: Float,
    val riseSpeed: Float,
    val phase: Float,
    val sizeDp: Float
)

private class AmbientMistBank(
    var xNorm: Float,
    var yNorm: Float,
    val speedX: Float,
    val widthFrac: Float,
    val alphaScale: Float
)

private class AmbientSeabedProp(
    val xNorm: Float,
    val yNorm: Float,
    val kind: Int, // 0=Seagrass, 1=Coral, 2=Ruins, 3=Starfish/Clam, 4=MagmaVent, 5=BiolumCoral, 6=ArcticRock, 7=Anchor
    val sizeDp: Float,
    val baseRotDeg: Float,
    val phase: Float,
    val swayAmp: Float
)

private class AmbientSeabedBubble(
    var xNorm: Float,
    var yNorm: Float,
    val riseSpeed: Float,
    val radiusDp: Float,
    val phase: Float,
    val warmTint: Boolean
)

private fun buildBiomeSeabedProps(region: BiomeRegion, seed: Long): List<AmbientSeabedProp> {
    val rng = Random(seed xor 0x61C88647L)
    val pool: IntArray = when (region) {
        BiomeRegion.TROPICAL -> intArrayOf(1, 1, 1, 0, 0, 3, 3, 7)
        BiomeRegion.MEDITERRANEAN -> intArrayOf(0, 0, 0, 2, 2, 3, 7)
        BiomeRegion.DESERT -> intArrayOf(1, 1, 3, 3, 0, 7)
        BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> intArrayOf(6, 6, 6, 6, 7)
        BiomeRegion.FJORD -> intArrayOf(0, 0, 6, 6, 6, 7)
        BiomeRegion.VOLCANIC -> intArrayOf(4, 4, 4, 6, 6, 7)
        BiomeRegion.BIOLUMINESCENT -> intArrayOf(5, 5, 5, 5, 4, 7)
        BiomeRegion.ATLANTIC -> intArrayOf(6, 6, 0, 0, 8, 7, 7)
        BiomeRegion.KELP_FOREST -> intArrayOf(10, 10, 10, 10, 0, 6, 6, 3)
        BiomeRegion.MANGROVE_DELTA -> intArrayOf(0, 0, 10, 10, 3, 6, 7)
        BiomeRegion.JAPAN_ARCHIPELAGO -> intArrayOf(6, 6, 10, 1, 3, 7)
        BiomeRegion.CARIBBEAN_PIRATE -> intArrayOf(8, 1, 1, 0, 3, 7, 7)
        BiomeRegion.GREAT_BARRIER_REEF -> intArrayOf(1, 1, 1, 1, 0, 3, 3)
        BiomeRegion.ANCIENT_ATLANTIS -> intArrayOf(9, 2, 2, 5, 0, 3)
        BiomeRegion.NORTH_SEA_OILFIELD -> intArrayOf(6, 6, 6, 8, 7, 7)
        BiomeRegion.MARIANA_TRENCH -> intArrayOf(4, 4, 5, 5, 5, 6)
    }
    val out = ArrayList<AmbientSeabedProp>(28)
    var heroCount = 0 // Cap large hero props (sunken galleons / Atlantis temples) to max 2 per seabed so they feel iconic!
    // Stratified 7x4 placement with natural jitter so seabed looks richly populated without clumping
    for (gy in 0 until 7) {
        for (gx in 0 until 4) {
            if (rng.nextFloat() < 0.14f) continue
            var kind = pool[rng.nextInt(pool.size)]
            if (kind == 8 || kind == 9) {
                if (heroCount >= 2) kind = if (kind == 9) 2 else 7
                else heroCount++
            }
            val xN = ((gx + 0.18f + rng.nextFloat() * 0.64f) / 4f).coerceIn(0.05f, 0.95f)
            val yN = ((gy + 0.18f + rng.nextFloat() * 0.64f) / 7f).coerceIn(0.05f, 0.95f)
            val baseSz = when (kind) {
                8, 9 -> 44f + rng.nextFloat() * 14f // Sunken pirate galleon / Atlantis circular temple
                10 -> 36f + rng.nextFloat() * 18f // Giant kelp forest canopy
                2 -> 42f + rng.nextFloat() * 18f // Ancient marble ruins
                4 -> 38f + rng.nextFloat() * 18f // Hydrothermal magma vent
                6 -> 34f + rng.nextFloat() * 18f // Arctic/Atlantic rocky outcrop
                7 -> 30f + rng.nextFloat() * 12f // Sunken naval anchor
                3 -> 24f + rng.nextFloat() * 12f // Starfish + clam
                else -> 28f + rng.nextFloat() * 18f // Swaying seagrass / coral / biolum
            }
            val sway = when (kind) {
                0, 10 -> 1.0f // Seagrass & giant kelp canopies sway visibly in underwater currents
                1, 5 -> 0.42f // Coral/anemones breathe & ripple gently
                else -> 0.08f // Heavy stone/ruins/wrecks/anchors stay anchored with tiny water-refraction shimmer
            }
            out.add(
                AmbientSeabedProp(
                    xNorm = xN,
                    yNorm = yN,
                    kind = kind,
                    sizeDp = baseSz,
                    baseRotDeg = rng.nextFloat() * 360f,
                    phase = rng.nextFloat() * 6.283f,
                    swayAmp = sway
                )
            )
        }
    }
    return out
}

private fun buildBiomeSeabedBubbles(region: BiomeRegion, seed: Long): List<AmbientSeabedBubble> {
    val rng = Random(seed xor 0x3D1F9A21L)
    val warm = (region == BiomeRegion.VOLCANIC || region == BiomeRegion.MARIANA_TRENCH)
    return List(24) {
        AmbientSeabedBubble(
            xNorm = 0.06f + rng.nextFloat() * 0.88f,
            yNorm = rng.nextFloat(),
            riseSpeed = 0.024f + rng.nextFloat() * 0.032f,
            radiusDp = 1.2f + rng.nextFloat() * 2.1f,
            phase = rng.nextFloat() * 6.283f,
            warmTint = warm
        )
    }
}

private fun DrawScope.drawCrossfadedBitmapFrames(
    nc: AndroidCanvas,
    frames: List<Bitmap>,
    phase: Float,
    loop: Boolean,
    rect: RectF,
    baseAlpha: Int,
    paint: Paint
) {
    val sz = frames.size
    if (sz == 0) return
    if (sz == 1) {
        paint.alpha = baseAlpha.coerceIn(0, 255)
        nc.drawBitmap(frames[0], null, rect, paint)
        return
    }
    val clamped = if (loop) ((phase % sz) + sz) % sz else phase.coerceIn(0f, (sz - 1).toFloat())
    val idxA = kotlin.math.floor(clamped).toInt().coerceIn(0, sz - 1)
    val idxB = if (loop) (idxA + 1) % sz else (idxA + 1).coerceAtMost(sz - 1)
    val blend = (clamped - kotlin.math.floor(clamped)).coerceIn(0f, 1f)
    val aA = ((1f - blend) * baseAlpha).roundToInt().coerceIn(0, 255)
    val aB = (blend * baseAlpha).roundToInt().coerceIn(0, 255)
    if (aA > 2) {
        paint.alpha = aA
        nc.drawBitmap(frames[idxA], null, rect, paint)
    }
    if (aB > 2 && idxB != idxA) {
        paint.alpha = aB
        nc.drawBitmap(frames[idxB], null, rect, paint)
    }
}

/**
 * Top-level non-@Composable Crystal-Clear Transparent Water + Animated Biome Seabed Renderer!
 * Moving this out of the @Composable Canvas lambda both unlocks multi-layer underwater depth
 * AND dramatically cuts Kotlin Compose IR compiler heap usage!
 */
private fun DrawScope.drawTransparentSeabedAndOcean(
    nc: AndroidCanvas,
    w: Float,
    h: Float,
    cellPx: Float,
    sim: NavalSim60Fps,
    theater: NavalTheaterBiome,
    envProfile: StageEnvProfile,
    seabedProps: List<AmbientSeabedProp>,
    seabedBubbles: List<AmbientSeabedBubble>,
    seabedCrabs: List<AmbientSeabedCrab>,
    fishSchools: List<AmbientFishSchool>,
    marineLife: List<AmbientMarineCreature>,
    jumpingDolphins: List<AmbientJumpingDolphin>,
    predationFx: List<AmbientPredationVfx>,
    whitecaps: List<AmbientWhitecap>,
    kelpPatches: List<AmbientDriftingKelp>,
    texPaint: Paint,
    spritePaint: Paint,
    oceanMatA: AndroidMatrix,
    oceanMatB: AndroidMatrix,
    spriteRect: RectF,
    atmoFilter: PorterDuffColorFilter?,
    midDepthFilter: PorterDuffColorFilter,
    deepDepthFilter: PorterDuffColorFilter
) {
    // 1. LAYER 0: ANCHORED PHOTOREALISTIC BIOME SEABED FLOOR (with subtle water-refraction shimmer!)
    val seabedShader = if (NavalTextureAtlas.ready) NavalTextureAtlas.seabedShaderFor(theater.region) else null
    if (seabedShader != null) {
        val sbPeriod = NavalTextureAtlas.seabedSizeFor(theater.region)
        val refractX = sin(sim.timeSec * 0.95f) * 3.0f * sim.waveAmp
        val refractY = cos(sim.timeSec * 0.80f) * 2.4f * sim.waveAmp
        val sbScale = max(w, h) / (sbPeriod * 1.45f)
        oceanMatA.reset()
        oceanMatA.setScale(sbScale, sbScale)
        oceanMatA.postTranslate(refractX, refractY)
        seabedShader.setLocalMatrix(oceanMatA)
        texPaint.shader = seabedShader
        texPaint.colorFilter = atmoFilter
        texPaint.alpha = 255
        nc.drawRect(-24f, -24f, w + 24f, h + 24f, texPaint)
        texPaint.shader = null
        texPaint.colorFilter = null
    } else {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0A3D5C), Color(0xFF03192B))))
    }

    // 2. LAYER 1: SOLID ANIMATED BIOME SEABED PROPS (Swaying Seagrass, Breathing Corals, Ancient Ruins, Magma Vents, Glowing Anemones, Anchors!)
    spritePaint.colorFilter = atmoFilter
    if (NavalTextureAtlas.ready) {
        for (prop in seabedProps) {
            val bmp = NavalTextureAtlas.seabedPropBitmap(prop.kind) ?: continue
            val px = prop.xNorm * w
            val py = prop.yNorm * h
            // True real-world seabed scale anchored to warship cellPx (starfish/anchors are realistically small!)
            val relJitter = (prop.sizeDp / 36f).coerceIn(0.65f, 1.35f)
            val sz = cellPx * when (prop.kind) {
                8 -> 1.18f // Ancient sunken wooden pirate galleon (~45m wreck on seabed)
                9 -> 1.12f // Sunken Atlantis circular marble temple plaza
                10 -> 0.72f // Lush giant kelp forest canopy cluster
                2 -> 0.74f // Ancient sunken marble ruins
                4 -> 0.68f // Hydrothermal magma vent
                6 -> 0.64f // Arctic / Atlantic seabed rock outcrop
                1 -> 0.56f // Coral reef cluster
                5 -> 0.48f // Bioluminescent anemone cluster
                0 -> 0.50f // Swaying seagrass patch
                7 -> 0.28f // Sunken naval anchor (real proportion vs warships!)
                else -> 0.17f // Starfish + clam (tiny realistic scale!)
            } * relJitter
            val curWave = sin(sim.timeSec * 1.85f + prop.phase) * sim.waveAmp
            val swayRot = prop.baseRotDeg + curWave * (prop.swayAmp * 9.5f)
            val pulseScale = when (prop.kind) {
                0, 10 -> 1f + sin(sim.timeSec * 2.2f + prop.phase) * 0.048f
                1, 5 -> 1f + sin(sim.timeSec * 1.6f + prop.phase) * 0.040f
                4 -> 1f + sin(sim.timeSec * 2.6f + prop.phase) * 0.025f
                else -> 1f
            }
            val refOffX = curWave * (1.2f + prop.swayAmp * 1.8f).dp.toPx()
            val refOffY = cos(sim.timeSec * 1.45f + prop.phase) * 1.0.dp.toPx()

            if (prop.kind == 4) {
                val gPulse = 0.58f + 0.42f * sin(sim.timeSec * 2.8f + prop.phase)
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFFF6D00).copy(alpha = 0.34f * gPulse), Color(0xFFFF3D00).copy(alpha = 0.14f * gPulse), Color.Transparent),
                        Offset(px, py), sz * 0.92f
                    ),
                    sz * 0.92f, Offset(px, py)
                )
            } else if (prop.kind == 5 || prop.kind == 9) {
                val bPulse = 0.55f + 0.45f * sin(sim.timeSec * 2.1f + prop.phase)
                val gAlpha = if (prop.kind == 9) 0.22f else 0.30f
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFF00E5FF).copy(alpha = gAlpha * bPulse), Color(0xFF8B5CF6).copy(alpha = (gAlpha * 0.46f) * bPulse), Color.Transparent),
                        Offset(px, py), sz * 0.95f
                    ),
                    sz * 0.95f, Offset(px, py)
                )
            }

            val drawW = sz * pulseScale
            val drawH = drawW * (bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f))
            nc.save()
            nc.rotate(swayRot, px + refOffX, py + refOffY)
            if (prop.kind == 4 || prop.kind == 5 || prop.kind == 9) spritePaint.colorFilter = null
            spritePaint.alpha = 248
            spriteRect.set(px + refOffX - drawW * 0.5f, py + refOffY - drawH * 0.5f, px + refOffX + drawW * 0.5f, py + refOffY + drawH * 0.5f)
            nc.drawBitmap(bmp, null, spriteRect, spritePaint)
            if (prop.kind == 4 || prop.kind == 5 || prop.kind == 9) spritePaint.colorFilter = atmoFilter
            nc.restore()
        }

        // LAYER 1B: REAL-LIFE SUNLIT WAVE CAUSTICS PROJECTED DIRECTLY ONTO THE SEABED (Sunny weather only!)
        val causticsShader = NavalTextureAtlas.seabedCausticsShader
        val sunnyStrength = (sim.sunAmt *
            (1f - sim.stormAmt * 1.15f) *
            (1f - sim.rainAmt * 1.05f) *
            (1f - sim.snowAmt * 0.95f) *
            (1f - sim.fogAmt * 0.90f)).coerceIn(0f, 1f)
        if (causticsShader != null && sunnyStrength > 0.02f) {
            val cPeriod = (NavalTextureAtlas.seabedCausticsBmp?.width ?: 512).toFloat().coerceAtLeast(128f)
            val biomeClarity = when (theater.region) {
                BiomeRegion.GREAT_BARRIER_REEF -> 1.05f
                BiomeRegion.TROPICAL, BiomeRegion.CARIBBEAN_PIRATE -> 1.00f
                BiomeRegion.DESERT, BiomeRegion.ANCIENT_ATLANTIS -> 0.96f
                BiomeRegion.MEDITERRANEAN -> 0.92f
                BiomeRegion.JAPAN_ARCHIPELAGO -> 0.84f
                BiomeRegion.KELP_FOREST, BiomeRegion.MANGROVE_DELTA -> 0.78f
                BiomeRegion.ATLANTIC, BiomeRegion.NORTH_SEA_OILFIELD -> 0.70f
                BiomeRegion.FJORD -> 0.68f
                BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> 0.62f
                BiomeRegion.VOLCANIC -> 0.54f
                BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> 0.48f
            }
            val cStrength = sunnyStrength * biomeClarity

            // Pass A: Primary wave-refracted sunlight web dancing across the seabed (SCREEN blend — pure light, zero haze!)
            val waveScaleA = (max(w, h) / (cPeriod * 1.24f)) * (1f + 0.036f * sin(sim.timeSec * 1.22f) * sim.waveAmp)
            val waveScaleAY = waveScaleA * (1f + 0.032f * cos(sim.timeSec * 1.04f) * sim.waveAmp)
            oceanMatA.reset()
            oceanMatA.setScale(waveScaleA, waveScaleAY)
            oceanMatA.postSkew(0.045f * sin(sim.timeSec * 0.92f), 0.035f * cos(sim.timeSec * 0.84f))
            oceanMatA.postTranslate(
                (sim.timeSec * 19.5f + sin(sim.timeSec * 0.88f) * 10f) % cPeriod,
                (sim.timeSec * 13.0f + cos(sim.timeSec * 0.74f) * 8f) % cPeriod
            )
            causticsShader.setLocalMatrix(oceanMatA)
            texPaint.shader = causticsShader
            texPaint.xfermode = CAUSTICS_SCREEN_MODE
            texPaint.colorFilter = atmoFilter
            texPaint.alpha = (cStrength * 192f).roundToInt().coerceIn(0, 208)
            nc.drawRect(-24f, -24f, w + 24f, h + 24f, texPaint)

            // Pass B: Cross-wave interference caustic layer creating real-life shimmering focal sunlight nodes!
            val waveScaleB = (max(w, h) / (cPeriod * 0.92f)) * (1f + 0.030f * cos(sim.timeSec * 1.48f) * sim.waveAmp)
            val waveScaleBY = waveScaleB * (1f + 0.028f * sin(sim.timeSec * 1.32f) * sim.waveAmp)
            oceanMatB.reset()
            oceanMatB.setScale(waveScaleB, waveScaleBY)
            oceanMatB.postRotate(34f + sin(sim.timeSec * 0.42f) * 3.5f)
            oceanMatB.postTranslate(
                (-sim.timeSec * 14.5f + cos(sim.timeSec * 1.06f) * 9f) % cPeriod,
                (sim.timeSec * 17.5f + sin(sim.timeSec * 0.92f) * 7f) % cPeriod
            )
            causticsShader.setLocalMatrix(oceanMatB)
            texPaint.xfermode = CAUSTICS_ADD_MODE
            texPaint.alpha = (cStrength * 84f * (0.86f + 0.14f * sin(sim.timeSec * 2.1f))).roundToInt().coerceIn(0, 104)
            nc.drawRect(-24f, -24f, w + 24f, h + 24f, texPaint)

            texPaint.xfermode = null
            texPaint.shader = null
            texPaint.colorFilter = null
            texPaint.alpha = 255
        }

        // Biome-Authentic Seabed Crawlers (Reef Crabs, Spiny Rock Lobsters & Glowing Deep-Sea Chambered Nautiluses!)
        for (cr in seabedCrabs) {
            if (cr.kind < 0 || cr.respawnTimerSec > 0f) continue
            val cBmp = when (cr.kind) {
                1 -> NavalTextureAtlas.lobsterSprite ?: NavalTextureAtlas.crabSprite
                2 -> NavalTextureAtlas.nautilusSprite ?: NavalTextureAtlas.crabSprite
                else -> NavalTextureAtlas.crabSprite
            } ?: continue
            val cx = cr.xNorm * w; val cy = cr.yNorm * h
            val basePx = cellPx * when (cr.kind) { 1 -> 0.15f; 2 -> 0.14f; else -> 0.12f }
            val cSz = basePx * cr.scale
            val cH = cSz * (cBmp.height.toFloat() / cBmp.width.toFloat().coerceAtLeast(1f))
            val wobble = when {
                cr.kind == 2 -> sin(sim.timeSec * 4.5f + cr.phase) * 4.5f // Smooth nautilus jet-glide
                cr.pauseTimerSec <= 0f -> sin(sim.timeSec * (if (cr.kind == 1) 10f else 14f) + cr.phase) * 6.5f
                else -> 0f
            }
            val deg = (cr.headingRad * 180.0 / PI).toFloat() + wobble
            nc.save()
            nc.rotate(deg, cx, cy)
            spritePaint.colorFilter = if (cr.kind == 2) null else midDepthFilter
            spritePaint.alpha = 252
            spriteRect.set(cx - cSz * 0.5f, cy - cH * 0.5f, cx + cSz * 0.5f, cy + cH * 0.5f)
            nc.drawBitmap(cBmp, null, spriteRect, spritePaint)
            spritePaint.colorFilter = atmoFilter
            nc.restore()
        }
    }

    // 3. LAYER 2: LIVING MULTI-SPECIES BOIDS FISH SCHOOLS (V16 — 7 Distinct Species x Multi-Angle Poses!)
    // kind: 0=Yellowfin Tuna, 1=Great Barracuda, 2=Royal Blue Tang, 3=Lyretail Anthias, 4=Silver Mackerel/Sardines, 5=Clownfish & Blue Tang, 6=Bioluminescent Lanternfish, 7=Arctic Herring
    if (NavalTextureAtlas.ready) {
        val useLiveBoids = NavalTextureAtlas.hasLiveMultiAngleFish
        val fallbackSet = NavalTextureAtlas.fishSetMackerel

        for (fs in fishSchools) {
            val primarySet = when (fs.kind) {
                0 -> NavalTextureAtlas.fishSetTuna ?: fallbackSet
                1 -> NavalTextureAtlas.fishSetBarracuda ?: fallbackSet
                2 -> NavalTextureAtlas.fishSetBlueTang ?: fallbackSet
                3 -> NavalTextureAtlas.fishSetAnthias ?: fallbackSet
                5 -> NavalTextureAtlas.fishSetClownfish ?: fallbackSet
                6 -> NavalTextureAtlas.fishSetLanternfish ?: fallbackSet
                else -> fallbackSet
            }
            val secondarySet = if (fs.kind == 5) (NavalTextureAtlas.fishSetBlueTang ?: primarySet) else primarySet

            if (useLiveBoids && fs.members.isNotEmpty() && primarySet != null) {
                // Species-calibrated biological individual fish size
                val baseFishLen = cellPx * when (fs.kind) {
                    0 -> 0.148f // Pelagic Yellowfin Tuna (muscular, larger)
                    1 -> 0.172f // Sleek Great Barracuda
                    2 -> 0.104f // Royal Blue Tang
                    3 -> 0.106f // Lyretail Anthias
                    4 -> 0.098f // Silver Mackerel / Sardine shoal
                    5 -> 0.100f // Clownfish & Blue Tang mixed reef school
                    6 -> 0.104f // Deep-Sea Bioluminescent Lanternfish
                    7 -> 0.112f // Cold-Water Arctic Herring
                    else -> 0.110f
                } * fs.scale

                val atlasFade = sim.atlasFadeAlpha.coerceIn(0f, 1f)
                for (fish in fs.members) {
                    val sAlpha = fish.spawnAlpha.coerceIn(0f, 1f) * atlasFade
                    if (sAlpha <= 0.02f) continue
                    val edgeMargin = min(min(fish.xNorm, 1f - fish.xNorm), min(fish.yNorm, 1f - fish.yNorm))
                    val edgeFade = ((edgeMargin - 0.015f) / 0.060f).coerceIn(0f, 1f)
                    val visFade = sAlpha * edgeFade
                    if (visFade <= 0.02f) continue
                    val activeSet = if (fs.kind == 5 && fish.colorVariant == 1 && secondarySet != null) secondarySet else primarySet
                    val fx = fish.xNorm * w
                    val fy = fish.yNorm * h
                    val depthScale = lerpF(1.12f, 0.78f, fish.zDepth.coerceIn(0f, 1f)) * lerpF(0.76f, 1.0f, fish.spawnAlpha.coerceIn(0f, 1f))
                    val fishDrawSz = baseFishLen * fish.sizeScale * depthScale

                    // Physics-driven multi-angle sprite selection for each species!
                    val isFlashing = fish.flashTimer > 0.02f || abs(fish.angularVel) > 2.55f
                    val fishBmp = when {
                        isFlashing -> activeSet.flash
                        fish.angularVel < -1.05f -> activeSet.turnLeft
                        fish.angularVel > 1.05f -> activeSet.turnRight
                        fish.zVel > 0.24f -> activeSet.dive
                        else -> {
                            val stroke = sin(fish.swimPhase)
                            when {
                                stroke < -0.34f -> activeSet.swimLeft
                                stroke > 0.34f -> activeSet.swimRight
                                else -> activeSet.straight
                            }
                        }
                    }

                    val headDeg = (fish.headingRad * 180.0 / PI).toFloat()
                    val isBiolumSchool = (fs.kind == 6)

                    // 1) Soft underwater seabed shadow (omitted for glowing deep-sea lanternfish)
                    if (!isBiolumSchool) {
                        val shOff = cellPx * lerpF(0.062f, 0.020f, fish.zDepth.coerceIn(0f, 1f))
                        nc.save()
                        nc.rotate(headDeg, fx + shOff, fy + shOff * 1.15f)
                        spritePaint.colorFilter = NavalTextureAtlas.fishShadowFilter
                        spritePaint.alpha = (lerpF(50f, 82f, fish.zDepth) * visFade).roundToInt().coerceIn(0, 90)
                        spriteRect.set(
                            fx + shOff - fishDrawSz * 0.50f,
                            fy + shOff * 1.15f - fishDrawSz * 0.50f,
                            fx + shOff + fishDrawSz * 0.50f,
                            fy + shOff * 1.15f + fishDrawSz * 0.50f
                        )
                        nc.drawBitmap(fishBmp, null, spriteRect, spritePaint)
                        nc.restore()
                    }

                    // 2) Live individual fish body — dedicated species sprites render with their true natural colors!
                    val speciesFilter = when {
                        isBiolumSchool || isFlashing -> null // Glowing cyan lanternfish & sunlit specular flashes stay pure!
                        fs.kind == 4 -> NavalTextureAtlas.fishTintSardineSilver
                        fs.kind == 7 -> NavalTextureAtlas.fishTintHerringArctic
                        else -> midDepthFilter // Subtle underwater depth integration preserving true species colors!
                    }
                    nc.save()
                    nc.rotate(headDeg, fx, fy)
                    spritePaint.colorFilter = speciesFilter
                    val baseFishAlpha = if (isFlashing || isBiolumSchool) 255f else lerpF(252f, 210f, fish.zDepth)
                    spritePaint.alpha = (baseFishAlpha * visFade).roundToInt().coerceIn(0, 255)
                    spriteRect.set(
                        fx - fishDrawSz * 0.50f,
                        fy - fishDrawSz * 0.50f,
                        fx + fishDrawSz * 0.50f,
                        fy + fishDrawSz * 0.50f
                    )
                    nc.drawBitmap(fishBmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
                spritePaint.colorFilter = atmoFilter
            } else {
                // Graceful fallback if single-fish sprites were not bundled
                val bmp = when (fs.kind) {
                    0 -> NavalTextureAtlas.schoolTunaSprite ?: NavalTextureAtlas.fishSchoolSprite
                    1 -> NavalTextureAtlas.schoolBarracudaSprite ?: NavalTextureAtlas.fishSchoolSprite
                    2 -> NavalTextureAtlas.schoolReefSprite ?: NavalTextureAtlas.tropicalFishSprite ?: NavalTextureAtlas.fishSchoolSprite
                    3 -> NavalTextureAtlas.tropicalFishSprite ?: NavalTextureAtlas.schoolReefSprite ?: NavalTextureAtlas.fishSchoolSprite
                    5 -> NavalTextureAtlas.schoolClownfishSprite ?: NavalTextureAtlas.schoolReefSprite ?: NavalTextureAtlas.tropicalFishSprite
                    6 -> NavalTextureAtlas.schoolHerringSprite ?: NavalTextureAtlas.fishSchoolSprite ?: NavalTextureAtlas.schoolTunaSprite
                    else -> NavalTextureAtlas.fishSchoolSprite ?: NavalTextureAtlas.schoolTunaSprite
                } ?: continue
                val fx = fs.xNorm * w; val fy = fs.yNorm * h
                val fw = cellPx * (when (fs.kind) { 0 -> 0.38f; 1 -> 0.40f; 2, 5 -> 0.33f; 6 -> 0.38f; else -> 0.34f }) * fs.scale
                val fh = fw * (bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f))
                val swimWobble = sin(sim.timeSec * 5.2f + fs.phase) * 2.5f
                nc.save()
                nc.rotate((fs.headingRad * 180.0 / PI).toFloat() + swimWobble, fx, fy)
                spritePaint.colorFilter = midDepthFilter
                spritePaint.alpha = 252
                spriteRect.set(fx - fw * 0.5f, fy - fh * 0.5f, fx + fw * 0.5f, fy + fh * 0.5f)
                nc.drawBitmap(bmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
                nc.restore()
            }
        }
    }

    // V17 Underwater Predation VFX (Hydrodynamic Lunge Vortex & Gleaming Silver Fish Scales Burst!)
    if (NavalTextureAtlas.ready && predationFx.isNotEmpty()) {
        val scalesBmp = NavalTextureAtlas.predationScalesSprite
        val vortexBmp = NavalTextureAtlas.predationVortexSprite
        for (fx in predationFx) {
            val p = fx.progress.coerceIn(0f, 1f)
            val bmp = if (fx.isScales) (scalesBmp ?: vortexBmp) else (vortexBmp ?: scalesBmp)
            if (bmp != null) {
                val px = fx.xNorm * w; val py = fx.yNorm * h
                val rad = cellPx * (if (fx.isScales) (0.20f + 0.30f * p) else (0.18f + 0.34f * p)) * fx.sizeScale
                val alpha = (sin((1f - p * 0.72f) * PI * 0.5).toFloat().coerceIn(0f, 1f) * (1f - p * p) * (if (fx.isScales) 245f else 205f)).roundToInt().coerceIn(0, 250)
                if (alpha > 6) {
                    nc.save()
                    nc.rotate(fx.rotDeg + p * (if (fx.isScales) 32f else 68f), px, py)
                    spritePaint.colorFilter = null
                    spritePaint.alpha = alpha
                    spriteRect.set(px - rad, py - rad, px + rad, py + rad)
                    nc.drawBitmap(bmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
            }
        }
        spritePaint.colorFilter = atmoFilter
    }

    for (ml in marineLife) {
        if (ml.respawnTimerSec > 0f) continue
        val mx = ml.xNorm * w; val my = ml.yNorm * h
        val angDeg = (ml.headingRad * 180.0 / PI).toFloat()
        val frames = if (NavalTextureAtlas.ready) {
            when (ml.species) {
                0 -> NavalTextureAtlas.whaleFrames
                1 -> NavalTextureAtlas.mantaFrames
                2 -> NavalTextureAtlas.sharkFrames
                3 -> NavalTextureAtlas.turtleFrames
                4 -> NavalTextureAtlas.orcaFrames.ifEmpty { NavalTextureAtlas.whaleFrames }
                5 -> NavalTextureAtlas.jellyFrames.ifEmpty { NavalTextureAtlas.mantaFrames }
                6 -> NavalTextureAtlas.penguinFrames.ifEmpty { NavalTextureAtlas.turtleFrames }
                7 -> NavalTextureAtlas.swordfishFrames.ifEmpty { NavalTextureAtlas.sharkFrames }
                8 -> NavalTextureAtlas.octopusFrames.ifEmpty { NavalTextureAtlas.mantaFrames }
                9 -> NavalTextureAtlas.rayFrames.ifEmpty { NavalTextureAtlas.mantaFrames }
                10 -> NavalTextureAtlas.hammerheadFrames.ifEmpty { NavalTextureAtlas.sharkFrames }
                11 -> NavalTextureAtlas.sealFrames.ifEmpty { NavalTextureAtlas.penguinFrames }
                12 -> NavalTextureAtlas.squidFrames.ifEmpty { NavalTextureAtlas.jellyFrames }
                13 -> NavalTextureAtlas.belugaFrames.ifEmpty { NavalTextureAtlas.whaleFrames }
                14 -> NavalTextureAtlas.narwhalFrames.ifEmpty { NavalTextureAtlas.belugaFrames.ifEmpty { NavalTextureAtlas.whaleFrames } }
                15 -> NavalTextureAtlas.walrusFrames.ifEmpty { NavalTextureAtlas.sealFrames }
                16 -> NavalTextureAtlas.whalesharkFrames.ifEmpty { NavalTextureAtlas.whaleFrames }
                17 -> NavalTextureAtlas.lionfishFrames.ifEmpty { NavalTextureAtlas.rayFrames }
                18 -> NavalTextureAtlas.morayFrames.ifEmpty { NavalTextureAtlas.swordfishFrames }
                19 -> NavalTextureAtlas.dugongFrames.ifEmpty { NavalTextureAtlas.sealFrames }
                20 -> NavalTextureAtlas.anglerfishFrames.ifEmpty { NavalTextureAtlas.squidFrames }
                else -> NavalTextureAtlas.oarfishFrames.ifEmpty { NavalTextureAtlas.swordfishFrames }
            }
        } else emptyList()
        if (frames.isNotEmpty()) {
            val depthScale = 1.04f - ml.depth * 0.16f
            val isBiolum = (ml.species == 5 || ml.species == 12 || ml.species == 20)
            // SOLID OPAQUE BODIES (250..255) — only delicate jellyfish stay softly translucent (225)
            val solidAlpha = if (ml.species == 5) 225 else 255
            // True biological scale relative to warship cellPx (~45m): even a Blue Whale is smaller than a 1-cell Gunboat (~35m) / 2-cell Corvette (~85m)!
            val boxSz = cellPx * (when (ml.species) {
                0 -> 0.62f // Blue / Humpback Whale (~25m) — largest creature in the sea
                16 -> 0.42f // Tropical Whale Shark (~12m)
                4 -> 0.34f // Arctic Orca (~8.5m)
                21 -> 0.33f // Deep-Sea Giant Oarfish (~8m)
                14 -> 0.29f // Arctic Narwhal (~5.5m + tusk)
                12 -> 0.28f // Biolum Giant Squid (~5.5m)
                13 -> 0.27f // Arctic Beluga Whale (~5m)
                1 -> 0.26f // Giant Manta Ray (~5m wingspan)
                10 -> 0.25f // Hammerhead Shark (~4.5m)
                2 -> 0.23f // Shark (~4m)
                15 -> 0.22f // Arctic Walrus (~3.4m)
                19 -> 0.21f // Red Sea Dugong (~3.2m)
                7 -> 0.21f // Atlantic Swordfish (~3.2m)
                9 -> 0.20f // Spotted Eagle Ray (~3m)
                18 -> 0.19f // Giant Green Moray Eel (~2.4m)
                11 -> 0.18f // Spotted / Leopard Seal (~2.2m)
                8 -> 0.15f // Reef Octopus (~1.6m)
                3 -> 0.14f // Sea Turtle (~1.3m)
                20 -> 0.13f // Biolum Abyssal Anglerfish (~1m)
                5 -> 0.13f // Biolum Jellyfish (~0.9m)
                17 -> 0.12f // Red Sea Lionfish (~0.7m)
                6 -> 0.12f // Swimming Antarctic Penguin (~0.8m)
                else -> 0.22f
            }) * ml.scale.coerceIn(0.82f, 1.16f) * depthScale

            // Ultra-soft radial contact shadow on the seabed floor (NO hard geometric oval!)
            if (!isBiolum) {
                val shDist = (1.0f - ml.depth) * 9.dp.toPx()
                val shX = mx + shDist * 0.65f; val shY = my + shDist
                val shRad = boxSz * 0.42f
                drawCircle(
                    Brush.radialGradient(listOf(Color(0x28010B14), Color.Transparent), Offset(shX, shY), shRad),
                    shRad, Offset(shX, shY)
                )
            }

            val isBiting = (ml.huntState == PredatorHuntState.LUNGING_BITE && ml.lungeTimerSec > 0f)
            val isWindup = (!isBiting && ml.strikeWindup && ml.huntState == PredatorHuntState.CHASING)
            val attackFrames: List<Bitmap> = if ((isBiting || isWindup) && NavalTextureAtlas.ready) {
                when (ml.species) {
                    2 -> NavalTextureAtlas.sharkAttackFrames
                    4 -> NavalTextureAtlas.orcaAttackFrames
                    11 -> NavalTextureAtlas.sealAttackFrames
                    10 -> NavalTextureAtlas.hammerheadAttackFrames
                    7 -> NavalTextureAtlas.swordfishAttackFrames
                    18 -> NavalTextureAtlas.morayAttackFrames
                    17 -> NavalTextureAtlas.lionfishAttackFrames
                    12 -> NavalTextureAtlas.squidAttackFrames
                    20 -> NavalTextureAtlas.anglerfishAttackFrames
                    else -> emptyList()
                }
            } else emptyList()
            val fallbackBiteSprite: Bitmap? = if (isBiting && attackFrames.isEmpty() && NavalTextureAtlas.ready) {
                when (ml.species) {
                    2 -> NavalTextureAtlas.sharkBiteSprite
                    4 -> NavalTextureAtlas.orcaBiteSprite
                    10 -> NavalTextureAtlas.hammerheadBiteSprite
                    7 -> NavalTextureAtlas.swordfishStrikeSprite
                    else -> null
                }
            } else null

            // V19 3-Phase Cinematic Attack Timeline: 0.0..0.24 Wind-up Coil -> 0.24..0.58 Open-Jaw/Strike Peak -> 0.58..1.00 Clamp & Thrash!
            val atkProg = if (isBiting) (1f - (ml.lungeTimerSec / 0.72f).coerceIn(0f, 1f)) else 0f
            val lungeStretchX = when {
                isBiting -> 1.0f + 0.14f * sin(atkProg * PI).toFloat()
                isWindup -> 0.96f
                else -> 1.0f
            }
            val lungeStretchY = if (isBiting) (1.0f + 0.05f * sin(atkProg * PI).toFloat()) else 1.0f
            val lungeSnapDeg = if (isBiting) {
                if (atkProg < 0.55f) sin(atkProg * PI * 1.8).toFloat() * 4.0f
                else sin((atkProg - 0.55f) * PI * 3.8).toFloat() * 9.0f
            } else 0f
            val atkBoxSz = if (ml.species == 12 && isBiting && atkProg in 0.18f..0.68f) boxSz * 1.18f else boxSz

            nc.save()
            nc.translate(mx, my)
            nc.rotate((if (ml.species == 5) (sim.timeSec * 12f + ml.phase * 40f) else angDeg) + lungeSnapDeg)
            if (isBiting || isWindup) nc.scale(lungeStretchX, lungeStretchY)
            spritePaint.colorFilter = when {
                isBiolum -> null
                ml.depth > 0.56f -> deepDepthFilter
                ml.depth > 0.28f -> midDepthFilter
                else -> atmoFilter
            }
            spriteRect.set(-atkBoxSz * 0.5f, -atkBoxSz * 0.5f, atkBoxSz * 0.5f, atkBoxSz * 0.5f)
            if (attackFrames.size >= 2) {
                val framePhase = if (isWindup) {
                    0f
                } else {
                    // Spend extra visual clarity on the dramatic open-jaw/tentacle peak (frame 1) and clamp follow-through (frame 2)!
                    val maxIdx = (attackFrames.size - 1).toFloat()
                    when {
                        atkProg < 0.22f -> (atkProg / 0.22f) * 1.0f
                        atkProg < 0.56f -> 1.0f + ((atkProg - 0.22f) / 0.34f) * 0.18f
                        else -> 1.18f + ((atkProg - 0.56f) / 0.44f) * (maxIdx - 1.18f)
                    }.coerceIn(0f, maxIdx)
                }
                drawCrossfadedBitmapFrames(nc, attackFrames, framePhase, loop = false, rect = spriteRect, baseAlpha = solidAlpha, paint = spritePaint)
            } else if (fallbackBiteSprite != null) {
                spritePaint.alpha = solidAlpha
                nc.drawBitmap(fallbackBiteSprite, null, spriteRect, spritePaint)
            } else {
                drawCrossfadedBitmapFrames(nc, frames, ml.swimAnimPhase, loop = true, rect = spriteRect, baseAlpha = solidAlpha, paint = spritePaint)
            }
            spritePaint.colorFilter = atmoFilter
            nc.restore()
        }
    }

    // CONTINUOUS UNDERWATER SWIMMING DOLPHINS (Before leaping & after plunging back beneath the transparent surface!)
    val dSwimFrames = if (NavalTextureAtlas.ready && theater.supportsDolphins) NavalTextureAtlas.dolphinSwimFrames else emptyList()
    if (dSwimFrames.isNotEmpty()) {
        for (dp in jumpingDolphins) {
            if (dp.jumpTimer >= 0f) continue // Currently leaping ABOVE the water surface (drawn in drawSurfaceAndLandmarks)
            val dx = dp.xNorm * w; val dy = dp.baseYNorm * h
            val approachingSurface = (dp.cooldownSec < 0.70f)
            val dScale = if (approachingSurface) (1.0f + (0.70f - dp.cooldownSec).coerceIn(0f, 0.70f) * 0.14f) else 0.96f
            val dBox = cellPx * 0.21f * dp.scale.coerceIn(0.85f, 1.15f) * dScale
            val dDeg = (dp.headingRad * 180.0 / PI).toFloat()
            val shRad = dBox * 0.38f
            drawCircle(
                Brush.radialGradient(listOf(Color(0x24010B14), Color.Transparent), Offset(dx + 6.dp.toPx(), dy + 8.dp.toPx()), shRad),
                shRad, Offset(dx + 6.dp.toPx(), dy + 8.dp.toPx())
            )
            val dIsBiting = (dp.huntState == PredatorHuntState.LUNGING_BITE && dp.lungeTimerSec > 0f)
            val dIsWindup = (!dIsBiting && dp.strikeWindup && dp.huntState == PredatorHuntState.CHASING)
            val dAtkFrames = if ((dIsBiting || dIsWindup) && NavalTextureAtlas.ready) NavalTextureAtlas.dolphinAttackFrames else emptyList()
            val dStrikeFallback = if (dIsBiting && dAtkFrames.isEmpty() && NavalTextureAtlas.ready) NavalTextureAtlas.dolphinStrikeSprite else null
            val dAtkProg = if (dIsBiting) (1f - (dp.lungeTimerSec / 0.68f).coerceIn(0f, 1f)) else 0f
            val dLungeStretch = if (dIsBiting) (1.0f + 0.12f * sin(dAtkProg * PI).toFloat()) else 1.0f
            nc.save()
            nc.translate(dx, dy)
            nc.rotate(dDeg)
            if (dIsBiting) nc.scale(dLungeStretch, 1.03f)
            spritePaint.colorFilter = if (approachingSurface || dIsBiting || dIsWindup) atmoFilter else midDepthFilter
            spriteRect.set(-dBox * 0.5f, -dBox * 0.5f, dBox * 0.5f, dBox * 0.5f)
            if (dAtkFrames.size >= 2) {
                val maxIdx = (dAtkFrames.size - 1).toFloat()
                val dPhase = if (dIsWindup) 0f else (dAtkProg * maxIdx).coerceIn(0f, maxIdx)
                drawCrossfadedBitmapFrames(nc, dAtkFrames, dPhase, loop = false, rect = spriteRect, baseAlpha = 255, paint = spritePaint)
            } else if (dStrikeFallback != null) {
                spritePaint.alpha = 255
                nc.drawBitmap(dStrikeFallback, null, spriteRect, spritePaint)
            } else {
                drawCrossfadedBitmapFrames(nc, dSwimFrames, dp.swimAnimPhase, loop = true, rect = spriteRect, baseAlpha = 254, paint = spritePaint)
            }
            spritePaint.colorFilter = atmoFilter
            nc.restore()
        }
    }

    // Organic Photorealistic Rising Bubble Clusters drifting up from the seabed (`vfx_bubble_cluster.png` — ZERO flat circles!)
    val bubBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.bubbleClusterSprite else null
    if (bubBmp != null) {
        spritePaint.colorFilter = null
        for (bb in seabedBubbles) {
            val bx = (bb.xNorm * w) + sin(sim.timeSec * 2.2f + bb.phase) * 5.dp.toPx()
            val by = bb.yNorm * h
            val fade = sin((1f - bb.yNorm).coerceIn(0f, 1f) * PI).toFloat().coerceIn(0f, 1f)
            val bAlpha = (fade * lerpF(158f, 92f, sim.nightAmt)).roundToInt().coerceIn(0, 185)
            if (bAlpha > 8) {
                val bSz = cellPx * (0.14f + (bb.radiusDp / 3.5f) * 0.14f) * (0.75f + 0.35f * (1f - bb.yNorm))
                nc.save()
                nc.rotate((bb.phase * 57f + sim.timeSec * 14f) % 360f, bx, by)
                spritePaint.alpha = bAlpha
                spriteRect.set(bx - bSz * 0.5f, by - bSz * 0.5f, bx + bSz * 0.5f, by + bSz * 0.5f)
                nc.drawBitmap(bubBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
        }
        spritePaint.colorFilter = atmoFilter
    }

    // 4. LAYER 3: CRYSTAL-CLEAR TRANSPARENT LIVING WATER SURFACE + SUNLIGHT CAUSTIC WEB!
    if (NavalTextureAtlas.ready) {
        val texPeriod = NavalTextureAtlas.oceanDeepBmp.width.toFloat().coerceAtLeast(128f)
        val swellX = 1f + 0.018f * sin(sim.timeSec * 0.85f) * sim.waveAmp
        val swellY = 1f + 0.016f * cos(sim.timeSec * 0.72f) * sim.waveAmp
        val baseScale = if (NavalTextureAtlas.usingHdOceanTex) 0.92f else 1.65f
        oceanMatA.reset()
        oceanMatA.setScale(baseScale * swellX, baseScale * swellY)
        oceanMatA.postTranslate(
            (sim.timeSec * 14.5f + sin(sim.timeSec * 0.55f) * 8f) % texPeriod,
            (sim.timeSec * 9.2f + cos(sim.timeSec * 0.48f) * 5f) % texPeriod
        )
        NavalTextureAtlas.oceanDeepShader.setLocalMatrix(oceanMatA)
        texPaint.shader = NavalTextureAtlas.oceanDeepShader
        // Calibrated crystal-clear surface translucency so solid creatures & seabed shine clearly underneath!
        val surfaceAlpha = if (seabedShader != null) {
            when (theater.region) {
                BiomeRegion.GREAT_BARRIER_REEF -> 64
                BiomeRegion.TROPICAL, BiomeRegion.CARIBBEAN_PIRATE -> 72
                BiomeRegion.DESERT, BiomeRegion.ANCIENT_ATLANTIS -> 78
                BiomeRegion.MEDITERRANEAN, BiomeRegion.JAPAN_ARCHIPELAGO -> 84
                BiomeRegion.MANGROVE_DELTA, BiomeRegion.KELP_FOREST -> 88
                BiomeRegion.VOLCANIC -> 92
                BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> 90
                BiomeRegion.FJORD -> 98
                BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> 102
                BiomeRegion.ATLANTIC, BiomeRegion.NORTH_SEA_OILFIELD -> 108
            }
        } else 255
        texPaint.alpha = (surfaceAlpha + (sim.stormAmt * 22f).roundToInt()).coerceIn(68, 255)
        nc.drawRect(-24f, -24f, w + 24f, h + 24f, texPaint)

        // Subtle water-surface specular shimmer complementing the crisp sunlit seabed wave caustics below
        oceanMatB.reset()
        oceanMatB.setScale(1.42f, 1.36f)
        oceanMatB.postRotate(18f)
        oceanMatB.postTranslate(
            (-sim.timeSec * 11.5f + sin(sim.timeSec * 0.9f) * 6f) % 256f,
            (sim.timeSec * 16.5f) % 256f
        )
        NavalTextureAtlas.oceanSheenShader.setLocalMatrix(oceanMatB)
        texPaint.shader = NavalTextureAtlas.oceanSheenShader
        val causticPulse = 0.82f + 0.18f * sin(sim.timeSec * 1.4f)
        val sheenBase = if (NavalTextureAtlas.seabedCausticsShader != null) lerpF(46f, 22f, sim.nightAmt) else lerpF(98f, 38f, sim.nightAmt)
        texPaint.alpha = (sheenBase * causticPulse).roundToInt()
        nc.drawRect(0f, 0f, w, h, texPaint)
        texPaint.shader = null
        texPaint.alpha = 255
    }

    // Translucent biome water color grading & gradual weather overlay
    val tintAlpha = when (theater.region) {
        BiomeRegion.GREAT_BARRIER_REEF, BiomeRegion.TROPICAL, BiomeRegion.CARIBBEAN_PIRATE, BiomeRegion.DESERT -> 0.13f
        BiomeRegion.MEDITERRANEAN, BiomeRegion.ANCIENT_ATLANTIS, BiomeRegion.JAPAN_ARCHIPELAGO -> 0.15f
        else -> 0.18f
    }
    drawRect(theater.waterTint.copy(alpha = tintAlpha))
    drawRect(sim.oceanOverlay.copy(alpha = (sim.oceanOverlayAlpha * 0.72f).coerceIn(0.06f, 0.44f)))
    drawRect(
        Brush.radialGradient(
            0f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color(0x88010812),
            center = Offset(w * 0.5f, h * 0.50f), radius = max(w, h) * 0.72f
        )
    )

    // Drifting Surface Props (Arctic Sea Ice Floes OR Coastal Kelp & Driftwood riding on top of the water surface!)
    val iceDrifts = if (NavalTextureAtlas.ready) NavalTextureAtlas.iceDriftSprites else emptyList()
    val kelpBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.kelpFlotsamSprite else null
    val drifterCount = envProfile.activeDrifters.coerceAtMost(kelpPatches.size)
    for (di in 0 until drifterCount) {
        val kp = kelpPatches[di]
        val drBmp = if (theater.isArcticIce && iceDrifts.isNotEmpty()) iceDrifts[kp.variant % iceDrifts.size] else kelpBmp
        if (drBmp != null) {
            val kx = kp.xNorm * w; val ky = kp.yNorm * h
            val kw = cellPx * (if (theater.isArcticIce) 0.56f else 0.34f) * kp.scale
            val kh = kw * (drBmp.height.toFloat() / drBmp.width.toFloat().coerceAtLeast(1f))
            nc.save()
            nc.rotate(kp.rotDeg, kx, ky)
            spritePaint.alpha = if (theater.isArcticIce) 235 else 192
            spriteRect.set(kx - kw * 0.5f, ky - kh * 0.5f, kx + kw * 0.5f, ky + kh * 0.5f)
            nc.drawBitmap(drBmp, null, spriteRect, spritePaint)
            nc.restore()
        }
    }

    // Soft Aurora Borealis Northern Lights reflection on polar/abyssal waters!
    if (sim.auroraAmt > 0.04f) {
        for (band in 0..2) {
            val ay = h * (0.14f + band * 0.24f) + sin(sim.timeSec * 0.45f + band * 1.7f) * 28.dp.toPx()
            val ax = w * (0.25f + band * 0.26f) + cos(sim.timeSec * 0.32f + band) * 42.dp.toPx()
            val rad = w * (0.42f + band * 0.08f)
            val colA = if (band % 2 == 0) omniBeatGlassSafeColor(Color(0xFF2EE6A6)) else Color(0xFF38BDF8)
            val colB = if (band == 1) Color(0xFFA855F7) else Color(0xFF2DD4BF)
            drawOval(
                Brush.radialGradient(
                    listOf(colA.copy(alpha = 0.14f * sim.auroraAmt), colB.copy(alpha = 0.07f * sim.auroraAmt), Color.Transparent),
                    Offset(ax, ay), rad
                ),
                Offset(ax - rad, ay - rad * 0.38f),
                Size(rad * 2f, rad * 0.76f)
            )
        }
    }

    // Organic Photorealistic Windblown Ocean Whitecap Foam Wisps (`vfx_whitecap_foam.png` — ZERO straight vector lines!)
    val wcBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.whitecapFoamSprite else null
    if (wcBmp != null) {
        val windDeg = (envProfile.windAngleRad * 180.0 / PI).toFloat()
        for (wc in whitecaps) {
            val u = (wc.life / wc.maxLife).coerceIn(0f, 1f)
            val wAlpha = (sin(u * PI).toFloat() * lerpF(112f, 196f, sim.stormAmt)).roundToInt().coerceIn(0, 215)
            if (wAlpha > 8) {
                val wx = wc.xNorm * w; val wy = wc.yNorm * h
                val ww = (wc.widthDp * 1.65f).dp.toPx() * (0.72f + 0.36f * sin(u * PI).toFloat())
                val wh = ww * (wcBmp.height.toFloat() / wcBmp.width.toFloat().coerceAtLeast(1f))
                nc.save()
                nc.rotate(windDeg + sin(wc.driftSpeed * 100f) * 14f, wx, wy)
                spritePaint.alpha = wAlpha
                spriteRect.set(wx - ww * 0.5f, wy - wh * 0.5f, wx + ww * 0.5f, wy + wh * 0.5f)
                nc.drawBitmap(wcBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
        }
    }

    // Soft Glowing Bioluminescent Plankton Halo Motes (feathered radial glow, never flat vector dots!)
    if (theater.isBioluminescent) {
        for (bio in 0..22) {
            val bx = ((bio * 0.137f + sin(sim.timeSec * 0.42f + bio * 0.8f) * 0.045f + sim.timeSec * 0.008f) % 1f) * w
            val by = ((bio * 0.213f + cos(sim.timeSec * 0.36f + bio) * 0.03f + sim.timeSec * 0.012f) % 1f) * h
            val ba = (0.18f + 0.30f * max(0f, sin(sim.timeSec * 2.8f + bio * 1.3f))) * (0.65f + 0.35f * sim.nightAmt)
            val bCol = if (bio % 3 == 0) Color(0xFF7C3AED) else Color(0xFF00E5FF)
            val bRad = (4.5f + (bio % 3) * 2.2f).dp.toPx()
            drawCircle(Brush.radialGradient(listOf(bCol.copy(alpha = ba), Color.Transparent), Offset(bx, by), bRad), bRad, Offset(bx, by))
        }
    }
}

/**
 * Top-level non-@Composable Ambient World Physics Stepper (extracted from LaunchedEffect to minimize Compose IR RAM!).
 */
private fun stepNavalAmbientEcosystem(
    dt: Float,
    sim: NavalSim60Fps,
    theater: NavalTheaterBiome,
    envProfile: StageEnvProfile,
    boardW: Float,
    boardH: Float,
    rhibBoat: AmbientPatrolBoat,
    kelpPatches: List<AmbientDriftingKelp>,
    seabedBubbles: List<AmbientSeabedBubble>,
    seabedCrabs: List<AmbientSeabedCrab>,
    fishSchools: List<AmbientFishSchool>,
    snowFlakes: List<AmbientSnowFlake>,
    emberMotes: List<AmbientEmberMote>,
    mistBanks: List<AmbientMistBank>,
    seaBirds: List<AmbientSeaBird>,
    jumpingDolphins: List<AmbientJumpingDolphin>,
    surfaceSplashes: MutableList<AmbientSurfaceSplash>,
    predationFx: MutableList<AmbientPredationVfx>,
    marineLife: List<AmbientMarineCreature>,
    heliState: HeliPatrolState,
    whitecaps: List<AmbientWhitecap>,
    clouds: List<AmbientCloud>,
    smokePuffs: MutableList<SmokePuff3D>,
    torpedoes: List<UnderwaterTorpedo> = emptyList(),
    explosions: List<ExplosionBurst3D> = emptyList(),
    gridSizeN: Int = 10
) {
    // Update perimeter naval/civilian vessel
    val rhibWps = arrayOf(0.18f to 0.90f, 0.78f to 0.90f, 0.93f to 0.52f, 0.78f to 0.10f, 0.22f to 0.10f, 0.07f to 0.48f)
    val (rWx, rWy) = rhibWps[rhibBoat.wpIndex % rhibWps.size]
    val rDx = rWx - rhibBoat.xNorm; val rDy = rWy - rhibBoat.yNorm
    if (hypot(rDx, rDy) < 0.05f) rhibBoat.wpIndex = (rhibBoat.wpIndex + 1) % rhibWps.size
    val rDes = atan2((rDy * 1.45f).toDouble(), rDx.toDouble()).toFloat()
    var rDiff = (rDes - rhibBoat.headingRad) % (2f * PI.toFloat())
    if (rDiff > PI.toFloat()) rDiff -= 2f * PI.toFloat()
    if (rDiff < -PI.toFloat()) rDiff += 2f * PI.toFloat()
    rhibBoat.headingRad += rDiff.coerceIn(-1.1f, 1.1f) * dt
    rhibBoat.xNorm = (rhibBoat.xNorm + cos(rhibBoat.headingRad) * 0.028f * dt).coerceIn(0.04f, 0.96f)
    rhibBoat.yNorm = (rhibBoat.yNorm + sin(rhibBoat.headingRad) * 0.028f * 0.62f * dt).coerceIn(0.04f, 0.96f)

    // Drifting surface kelp/ice & rising seabed bubble clusters
    val windDx = cos(envProfile.windAngleRad) * 0.0034f * sim.waveAmp
    val windDy = sin(envProfile.windAngleRad) * 0.0024f * sim.waveAmp
    for (kp in kelpPatches) {
        kp.xNorm = (kp.xNorm + windDx * dt + 1.0f) % 1.0f
        kp.yNorm = (kp.yNorm + windDy * dt + 1.0f) % 1.0f
        kp.rotDeg = (kp.rotDeg + (if (theater.isArcticIce) 1.4f else 2.6f) * dt) % 360f
    }
    for (bb in seabedBubbles) {
        bb.yNorm -= bb.riseSpeed * dt
        bb.xNorm = (bb.xNorm + windDx * 0.4f * dt + 1.0f) % 1.0f
        if (bb.yNorm < 0.02f) {
            bb.yNorm = 0.96f
            bb.xNorm = 0.06f + Random.nextFloat() * 0.88f
        }
    }
    if (sim.snowAmt > 0.02f) {
        for (sf in snowFlakes) {
            sf.yNorm += sf.fallSpeed * (0.75f + sim.snowAmt * 0.55f) * dt
            sf.xNorm += (sin(sim.timeSec * 1.6f + sf.driftPhase) * 0.028f + 0.020f * sim.waveAmp) * dt
            if (sf.yNorm > 1.04f) { sf.yNorm = -0.04f; sf.xNorm = Random.nextFloat() }
            if (sf.xNorm > 1.04f) sf.xNorm = -0.04f
            if (sf.xNorm < -0.04f) sf.xNorm = 1.04f
        }
    }
    if (sim.emberAmt > 0.02f) {
        for (em in emberMotes) {
            em.yNorm -= em.riseSpeed * dt
            em.xNorm += (sin(sim.timeSec * 2.1f + em.phase) * 0.024f + 0.016f) * dt
            if (em.yNorm < -0.04f) { em.yNorm = 1.04f; em.xNorm = Random.nextFloat() }
            if (em.xNorm > 1.04f) em.xNorm = -0.04f
        }
    }
    if (sim.fogAmt > 0.02f) {
        for (mb in mistBanks) {
            mb.xNorm += mb.speedX * envProfile.windSpeedMult * dt
            if (mb.xNorm > 1.38f) mb.xNorm = -0.38f
        }
    }

    val twoPi = 2f * PI.toFloat()
    val piF = PI.toFloat()
    val invGridN = 1f / gridSizeN.coerceAtLeast(1).toFloat()
    val islandCenters = arrayOf(0.08f to 0.07f, 0.91f to 0.08f, 0.11f to 0.92f, 0.89f to 0.91f)

    // Step underwater predation VFX (scales burst & vortex rings)
    val pfxIt = predationFx.iterator()
    while (pfxIt.hasNext()) {
        val fx = pfxIt.next()
        fx.progress += dt * (if (fx.isScales) 0.92f else 1.25f)
        if (fx.progress >= 1f) pfxIt.remove()
    }
    if (predationFx.size > 26) predationFx.subList(0, predationFx.size - 26).clear()

    fun spawnPredationBurst(xN: Float, yN: Float, sizeScale: Float = 1.0f, withScales: Boolean = true) {
        predationFx.add(AmbientPredationVfx(xN, yN, sizeScale = sizeScale, progress = 0f, rotDeg = Random.nextFloat() * 360f, isScales = false))
        if (withScales) {
            predationFx.add(AmbientPredationVfx(xN, yN, sizeScale = sizeScale * 1.05f, progress = 0f, rotDeg = Random.nextFloat() * 360f, isScales = true))
        }
    }

    fun triggerSchoolPanicAt(fs: AmbientFishSchool, px: Float, py: Float, forceBaitBall: Boolean = false, diveDeeper: Boolean = false) {
        fs.underAttackTimerSec = max(fs.underAttackTimerSec, 5.2f)
        fs.panicWaveOriginX = px
        fs.panicWaveOriginY = py
        fs.panicWaveRadius = 0.01f
        fs.panicWaveActive = true
        if (forceBaitBall && (fs.kind == 4 || fs.kind == 7 || fs.kind == 3)) {
            fs.formation = FishSchoolFormation.BAIT_BALL
            fs.formationTimerSec = 5.5f + Random.nextFloat() * 3.5f
        }
        // Flash-expansion wave on nearby schoolmates
        for (m in fs.members) {
            val mdx = m.xNorm - px; val mdy = m.yNorm - py
            val md = hypot(mdx, mdy)
            if (md < 0.13f && md > 0.0005f) {
                val panic = ((0.13f - md) / 0.13f)
                m.vx += (mdx / md) * panic * 0.055f
                m.vy += (mdy / md) * panic * 0.042f
                m.scatterTimer = max(m.scatterTimer, 1.1f + panic * 1.1f)
                m.flashTimer = max(m.flashTimer, 0.18f + panic * 0.22f)
                if (diveDeeper) {
                    m.zVel += 0.36f * panic
                } else {
                    // Underwater predators drive bait-ball prey shallower toward the sunlit surface — attracting plunging Seagulls!
                    m.zVel -= 0.24f * panic
                }
            }
        }
    }

    // 1) V18 CALIBRATED SEABIRDS — Realistic Hunger & Satiation Cooldowns (Glide peacefully most of the time; dive ONLY when genuinely hungry!)
    val activeBirdLimit = envProfile.activeBirds.coerceAtMost(seaBirds.size)
    var activeDivingBirds = 0
    for ((bi, birdObj) in seaBirds.withIndex()) {
        if (bi < activeBirdLimit && (birdObj.huntState == BirdHuntState.CIRCLING_LOCK || birdObj.huntState == BirdHuntState.PLUNGE_DIVING)) {
            activeDivingBirds++
        }
    }
    val anyBaitBallFrenzy = fishSchools.any { it.underAttackTimerSec > 0.5f && it.formation == FishSchoolFormation.BAIT_BALL && it.members.size >= 5 }
    val maxConcurrentDivers = if (anyBaitBallFrenzy) 2 else 1

    for ((bIdx, b) in seaBirds.withIndex()) {
        val canDiveHunt = (bIdx < activeBirdLimit) && (b.birdKind == 0 || b.birdKind == 3)
        if (b.digestCooldownSec > 0f) b.digestCooldownSec = (b.digestCooldownSec - dt).coerceAtLeast(0f)
        if (canDiveHunt && b.huntState == BirdHuntState.SOARING && b.digestCooldownSec <= 0f) {
            // Sharp, realistic metabolism: ~60-85s of calm gliding between full meals (faster only if watching an active bait ball!)
            val rate = if (anyBaitBallFrenzy) 0.022f else 0.013f
            b.hunger = (b.hunger + dt * rate).coerceAtMost(1f)
        }

        when (b.huntState) {
            BirdHuntState.SOARING -> {
                val hungerThreshold = if (anyBaitBallFrenzy) 0.62f else 0.82f
                if (canDiveHunt && b.digestCooldownSec <= 0f && b.hunger > hungerThreshold && b.altitude > 0.78f && activeDivingBirds < maxConcurrentDivers) {
                    var bestSchool = -1
                    var bestX = 0f; var bestY = 0f
                    var bestScore = 999f
                    for ((sIdx, fs) in fishSchools.withIndex()) {
                        if (!birdEatsSchoolKind(b.birdKind, fs.kind) || fs.members.size < 4) continue
                        val dSchool = hypot(fs.xNorm - b.xNorm, fs.yNorm - b.yNorm)
                        if (dSchool > 0.30f) continue
                        for (fish in fs.members) {
                            // Only truly shallow fish near the water surface can be seen & snatched by a gull!
                            if (fish.zDepth > 0.36f && fs.underAttackTimerSec <= 0f) continue
                            if (fish.xNorm !in 0.16f..0.84f || fish.yNorm !in 0.16f..0.84f) continue
                            val df = hypot(fish.xNorm - b.xNorm, fish.yNorm - b.yNorm)
                            val surfaceBonus = if (fs.underAttackTimerSec > 0f || fs.formation == FishSchoolFormation.BAIT_BALL) -0.09f else 0f
                            val sc = df + fish.zDepth * 0.16f + surfaceBonus
                            if (df in 0.08f..0.26f && sc < bestScore) {
                                bestScore = sc; bestSchool = sIdx; bestX = fish.xNorm; bestY = fish.yNorm
                            }
                        }
                    }
                    if (bestSchool >= 0) {
                        b.huntState = BirdHuntState.CIRCLING_LOCK
                        b.targetSchoolIdx = bestSchool
                        b.targetX = bestX; b.targetY = bestY
                        b.stateTimerSec = 2.4f
                        b.flapBurstSec = 1.4f
                        activeDivingBirds++
                    }
                }
                b.turnTimerSec -= dt
                if (b.turnTimerSec <= 0f) {
                    b.turnTimerSec = 2.0f + Random.nextFloat() * 3.0f
                    b.targetTurnRate = (Random.nextFloat() - 0.5f) * 0.90f
                }
                if (b.xNorm < 0.08f || b.xNorm > 0.92f || b.yNorm < 0.07f || b.yNorm > 0.93f) {
                    val toCenter = atan2((0.50f - b.yNorm).toDouble(), (0.50f - b.xNorm).toDouble()).toFloat()
                    var diff = (toCenter - b.headingRad) % twoPi
                    if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                    b.targetTurnRate = diff.coerceIn(-1.1f, 1.1f)
                }
                b.turnRate += (b.targetTurnRate - b.turnRate) * (dt * 2.2f).coerceAtMost(1f)
                b.headingRad += b.turnRate * dt
                if (b.flapBurstSec > 0f) {
                    b.flapBurstSec -= dt
                    b.wingPhase = (b.wingPhase + dt * 11.2f) % 8f
                    b.speed += (0.074f - b.speed) * (dt * 2.5f).coerceAtMost(1f)
                    b.altitude = (b.altitude + dt * 0.08f).coerceAtMost(1.20f)
                    if (b.flapBurstSec <= 0f) b.glideTimerSec = 2.2f + Random.nextFloat() * 3.0f
                } else {
                    b.glideTimerSec -= dt
                    val distToZero = if (b.wingPhase > 4f) (8f - b.wingPhase) else -b.wingPhase
                    b.wingPhase = (b.wingPhase + distToZero * (dt * 7.5f).coerceAtMost(1f) + 8f) % 8f
                    b.speed += (0.052f - b.speed) * (dt * 1.4f).coerceAtMost(1f)
                    b.altitude = (b.altitude - dt * 0.035f).coerceAtLeast(0.84f)
                    if (b.glideTimerSec <= 0f) b.flapBurstSec = 1.2f + Random.nextFloat() * 1.4f
                }
                b.xNorm += cos(b.headingRad) * b.speed * dt
                b.yNorm += sin(b.headingRad) * b.speed * 0.62f * dt
            }
            BirdHuntState.CIRCLING_LOCK -> {
                b.stateTimerSec -= dt
                val fs = fishSchools.getOrNull(b.targetSchoolIdx)
                if (fs == null || fs.members.isEmpty() || b.stateTimerSec <= 0f) {
                    b.huntState = BirdHuntState.SOARING; b.targetSchoolIdx = -1
                    b.digestCooldownSec = 6f + Random.nextFloat() * 5f
                } else {
                    var bestFish: LiveSchoolFish? = null
                    var bestD = 999f
                    for (fish in fs.members) {
                        val d = hypot(fish.xNorm - b.xNorm, fish.yNorm - b.yNorm)
                        if (d < bestD && fish.zDepth < 0.52f) { bestD = d; bestFish = fish }
                    }
                    if (bestFish == null) {
                        // Fish dove too deep — abort dive naturally!
                        b.huntState = BirdHuntState.SOARING; b.targetSchoolIdx = -1
                        b.digestCooldownSec = 7f + Random.nextFloat() * 5f
                    } else {
                        b.targetX = bestFish.xNorm; b.targetY = bestFish.yNorm
                        val dx = b.targetX - b.xNorm; val dy = b.targetY - b.yNorm
                        val dist = hypot(dx, dy)
                        val wantH = atan2((dy * 1.45f).toDouble(), dx.toDouble()).toFloat()
                        var diff = (wantH - b.headingRad) % twoPi
                        if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                        b.turnRate += (diff.coerceIn(-2.8f, 2.8f) - b.turnRate) * (dt * 5.5f).coerceAtMost(1f)
                        b.headingRad += b.turnRate * dt
                        b.wingPhase = (b.wingPhase + dt * 14.5f) % 8f
                        b.speed += (0.092f - b.speed) * (dt * 3.5f).coerceAtMost(1f)
                        b.altitude = (b.altitude + dt * 0.14f).coerceAtMost(1.24f)
                        b.xNorm = (b.xNorm + cos(b.headingRad) * b.speed * dt).coerceIn(0.05f, 0.95f)
                        b.yNorm = (b.yNorm + sin(b.headingRad) * b.speed * 0.62f * dt).coerceIn(0.05f, 0.95f)

                        if (dist < 0.14f && abs(diff) < 0.52f) {
                            b.huntState = BirdHuntState.PLUNGE_DIVING
                            b.stateTimerSec = 1.60f
                        }
                    }
                }
            }
            BirdHuntState.PLUNGE_DIVING -> {
                b.stateTimerSec -= dt
                val fs = fishSchools.getOrNull(b.targetSchoolIdx)
                if (fs != null && fs.members.isNotEmpty()) {
                    var nearFish: LiveSchoolFish? = null
                    var nearD = 999f
                    for (fish in fs.members) {
                        val d = hypot(fish.xNorm - b.xNorm, fish.yNorm - b.yNorm)
                        if (d < nearD) { nearD = d; nearFish = fish }
                    }
                    if (nearFish != null) {
                        b.targetX = nearFish.xNorm; b.targetY = nearFish.yNorm
                    }
                }
                val dx = b.targetX - b.xNorm; val dy = b.targetY - b.yNorm
                val dist = hypot(dx, dy)
                val wantH = atan2((dy * 1.45f).toDouble(), dx.toDouble()).toFloat()
                var diff = (wantH - b.headingRad) % twoPi
                if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                b.headingRad += diff.coerceIn(-4.2f, 4.2f) * dt
                val diveSpd = if (b.birdKind == 3) 0.155f else 0.175f
                b.speed += (diveSpd - b.speed) * (dt * 6.5f).coerceAtMost(1f)
                b.xNorm = (b.xNorm + cos(b.headingRad) * b.speed * dt).coerceIn(0.04f, 0.96f)
                b.yNorm = (b.yNorm + sin(b.headingRad) * b.speed * 0.62f * dt).coerceIn(0.04f, 0.96f)
                b.altitude = (b.altitude - dt * 1.38f).coerceAtLeast(0.05f)

                if (b.altitude <= 0.08f || dist < 0.022f || b.stateTimerSec <= 0f) {
                    // WATER STRIKE! Splash + attempt genuine snatch from fish school!
                    surfaceSplashes.add(AmbientSurfaceSplash(b.xNorm, b.yNorm, sizeDp = 34f * b.scale, progress = 0f, speed = 1.25f, rotDeg = Random.nextFloat() * 360f))
                    var caught = false
                    if (fs != null && fs.members.isNotEmpty()) {
                        var victimIdx = -1
                        var bestDist = 0.052f
                        for (mi in 0 until fs.members.size) {
                            val m = fs.members[mi]
                            val d = hypot(m.xNorm - b.xNorm, m.yNorm - b.yNorm)
                            if (d < bestDist && m.zDepth < 0.54f) {
                                bestDist = d; victimIdx = mi
                            }
                        }
                        if (victimIdx >= 0 && Random.nextFloat() < 0.80f) {
                            val eaten = fs.members.removeAt(victimIdx)
                            caught = true
                            spawnPredationBurst(eaten.xNorm, eaten.yNorm, sizeScale = 0.78f, withScales = true)
                        }
                        triggerSchoolPanicAt(fs, b.xNorm, b.yNorm, forceBaitBall = false, diveDeeper = true)
                    }
                    b.hasCaughtFish = caught
                    if (caught) {
                        b.hunger = 0.0f
                        b.digestCooldownSec = 30f + Random.nextFloat() * 24f // Full & satiated for 30-54s!
                    } else {
                        b.hunger = (b.hunger - 0.16f).coerceAtLeast(0.32f)
                        b.digestCooldownSec = 11f + Random.nextFloat() * 8f // Regains altitude & patience before retrying
                    }
                    b.huntState = BirdHuntState.CLIMBING_WITH_FISH
                    b.stateTimerSec = if (caught) (4.8f + Random.nextFloat() * 2.8f) else 2.2f
                    b.targetSchoolIdx = -1
                }
            }
            BirdHuntState.CLIMBING_WITH_FISH -> {
                b.stateTimerSec -= dt
                b.wingPhase = (b.wingPhase + dt * (if (b.altitude < 0.84f) 13.5f else 8.0f)) % 8f
                b.altitude = (b.altitude + dt * 0.42f).coerceAtMost(1.12f)
                b.speed += (0.070f - b.speed) * (dt * 2.4f).coerceAtMost(1f)
                if (b.xNorm < 0.10f || b.xNorm > 0.90f || b.yNorm < 0.10f || b.yNorm > 0.90f) {
                    val toCenter = atan2((0.50f - b.yNorm).toDouble(), (0.50f - b.xNorm).toDouble()).toFloat()
                    var diff = (toCenter - b.headingRad) % twoPi
                    if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                    b.headingRad += diff.coerceIn(-1.2f, 1.2f) * dt
                } else {
                    b.headingRad += sin(sim.timeSec * 0.9f + bIdx) * 0.22f * dt
                }
                b.xNorm = (b.xNorm + cos(b.headingRad) * b.speed * dt).coerceIn(0.04f, 0.96f)
                b.yNorm = (b.yNorm + sin(b.headingRad) * b.speed * 0.62f * dt).coerceIn(0.04f, 0.96f)
                if (b.stateTimerSec <= 0f) {
                    b.hasCaughtFish = false
                    b.huntState = BirdHuntState.SOARING
                    b.glideTimerSec = 2.6f + Random.nextFloat() * 2.4f
                    b.flapBurstSec = 0f
                }
            }
        }
    }

    // 2) Continuous Underwater-to-Surface Playful & Hunting Dolphins (Herd & hunt Sardines/Herring; flee from Apex Sharks & Orcas!)
    if (theater.supportsDolphins) for (dp in jumpingDolphins) {
        if (dp.jumpTimer < 0f) {
            if (dp.fleeTimerSec > 0f) dp.fleeTimerSec = (dp.fleeTimerSec - dt).coerceAtLeast(0f)
            var dFleeX = -1f; var dFleeY = -1f
            for (pred in marineLife) {
                if (pred.respawnTimerSec > 0f) continue
                if ((pred.species == 4 || pred.species == 2) && (pred.huntState == PredatorHuntState.CHASING || pred.huntState == PredatorHuntState.LUNGING_BITE)) {
                    val d = hypot(pred.xNorm - dp.xNorm, pred.yNorm - dp.baseYNorm)
                    if (d < 0.14f) { dFleeX = pred.xNorm; dFleeY = pred.yNorm; dp.fleeTimerSec = 1.6f; break }
                }
            }

            if (dp.huntState == PredatorHuntState.DIGESTING) {
                dp.digestTimerSec -= dt
                if (dp.digestTimerSec <= 0f) dp.huntState = PredatorHuntState.CRUISING
            } else if (dp.huntState == PredatorHuntState.LUNGING_BITE) {
                dp.lungeTimerSec -= dt
                if (dp.lungeTimerSec <= 0f) {
                    dp.huntState = if (dp.hunger < 0.30f) PredatorHuntState.DIGESTING else PredatorHuntState.CHASING
                    if (dp.huntState == PredatorHuntState.DIGESTING) dp.digestTimerSec = 24f + Random.nextFloat() * 14f
                }
            } else {
                dp.hunger = (dp.hunger + dt * 0.019f).coerceAtMost(1f)
            }

            if (dp.huntState == PredatorHuntState.CRUISING && dp.fleeTimerSec <= 0f && dp.hunger > 0.74f) {
                var bestS = -1; var bestD = 0.36f
                for ((sIdx, fs) in fishSchools.withIndex()) {
                    if (!dolphinEatsSchoolKind(fs.kind) || fs.members.size < 4) continue
                    val d = hypot(fs.xNorm - dp.xNorm, fs.yNorm - dp.baseYNorm)
                    if (d < bestD) { bestD = d; bestS = sIdx }
                }
                if (bestS >= 0) {
                    dp.targetSchoolIdx = bestS
                    dp.huntState = PredatorHuntState.CHASING
                }
            }

            var huntingSteer = false
            dp.strikeWindup = false
            if (dp.fleeTimerSec > 0f && dFleeX >= 0f) {
                dp.huntState = PredatorHuntState.CRUISING; dp.targetSchoolIdx = -1
                val fleeH = atan2(((dp.baseYNorm - dFleeY) * 1.45f).toDouble(), (dp.xNorm - dFleeX).toDouble()).toFloat()
                var diff = (fleeH - dp.headingRad) % twoPi
                if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                dp.targetTurnRate = diff.coerceIn(-2.8f, 2.8f)
                huntingSteer = true
            } else if (dp.huntState == PredatorHuntState.CHASING || dp.huntState == PredatorHuntState.LUNGING_BITE) {
                val fs = fishSchools.getOrNull(dp.targetSchoolIdx)
                if (fs == null || fs.members.isEmpty() || !dolphinEatsSchoolKind(fs.kind)) {
                    dp.huntState = PredatorHuntState.CRUISING; dp.targetSchoolIdx = -1
                } else {
                    var victimIdx = -1; var bestD = 999f
                    for (mi in 0 until fs.members.size) {
                        val m = fs.members[mi]
                        val d = hypot(m.xNorm - dp.xNorm, m.yNorm - dp.baseYNorm)
                        if (d < bestD) { bestD = d; victimIdx = mi }
                    }
                    if (victimIdx >= 0 && bestD < 0.45f) {
                        val prey = fs.members[victimIdx]
                        val wantH = atan2(((prey.yNorm - dp.baseYNorm) * 1.45f).toDouble(), (prey.xNorm - dp.xNorm).toDouble()).toFloat()
                        var diff = (wantH - dp.headingRad) % twoPi
                        if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                        dp.targetTurnRate = diff.coerceIn(-2.8f, 2.8f)
                        huntingSteer = true
                        if (bestD < 0.085f) {
                            fs.underAttackTimerSec = max(fs.underAttackTimerSec, 4.2f)
                            if (fs.formation != FishSchoolFormation.BAIT_BALL) {
                                fs.formation = FishSchoolFormation.BAIT_BALL
                                fs.formationTimerSec = 6.5f
                            }
                        }
                        dp.strikeWindup = (bestD < 0.072f && dp.huntState == PredatorHuntState.CHASING)
                        if (bestD < 0.028f && dp.huntState == PredatorHuntState.CHASING) {
                            val eaten = fs.members.removeAt(victimIdx)
                            dp.huntState = PredatorHuntState.LUNGING_BITE
                            dp.lungeTimerSec = 0.68f
                            dp.hunger = (dp.hunger - 0.52f).coerceAtLeast(0f)
                            spawnPredationBurst(eaten.xNorm, eaten.yNorm, sizeScale = 0.92f, withScales = true)
                            triggerSchoolPanicAt(fs, eaten.xNorm, eaten.yNorm, forceBaitBall = true, diveDeeper = false)
                        }
                    } else {
                        dp.huntState = PredatorHuntState.CRUISING; dp.targetSchoolIdx = -1
                    }
                }
            }

            if (!huntingSteer) {
                dp.steerTimerSec -= dt
                if (dp.steerTimerSec <= 0f) {
                    dp.steerTimerSec = 1.6f + Random.nextFloat() * 2.4f
                    dp.targetTurnRate = (Random.nextFloat() - 0.5f) * 1.05f
                }
            }
            var avoidX = 0f; var avoidY = 0f
            if (dp.xNorm < 0.12f) avoidX += (0.12f - dp.xNorm) * 4.2f
            if (dp.xNorm > 0.88f) avoidX -= (dp.xNorm - 0.88f) * 4.2f
            if (dp.baseYNorm < 0.11f) avoidY += (0.11f - dp.baseYNorm) * 4.2f
            if (dp.baseYNorm > 0.89f) avoidY -= (dp.baseYNorm - 0.89f) * 4.2f
            for ((ix, iy) in islandCenters) {
                val dx = dp.xNorm - ix; val dy = dp.baseYNorm - iy
                val dist = hypot(dx, dy)
                if (dist < 0.17f && dist > 0.001f) {
                    val push = (0.17f - dist) / 0.17f
                    avoidX += (dx / dist) * push * 2.8f
                    avoidY += (dy / dist) * push * 2.8f
                }
            }
            if (avoidX != 0f || avoidY != 0f) {
                val wantH = atan2(avoidY.toDouble(), avoidX.toDouble()).toFloat()
                var diff = (wantH - dp.headingRad) % twoPi
                if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                dp.targetTurnRate = diff.coerceIn(-1.45f, 1.45f)
            }
            dp.turnRate += (dp.targetTurnRate - dp.turnRate) * (dt * (if (huntingSteer) 4.8f else 2.4f)).coerceAtMost(1f)
            dp.headingRad += dp.turnRate * dt

            dp.cooldownSec -= dt
            val accel = when {
                dp.fleeTimerSec > 0f -> 1.78f
                dp.huntState == PredatorHuntState.LUNGING_BITE -> 1.85f
                dp.huntState == PredatorHuntState.CHASING -> 1.55f
                else -> if (dp.cooldownSec < 0.65f) 1.32f else 1.0f
            }
            val curSpd = dp.speed * accel
            dp.swimAnimPhase = (dp.swimAnimPhase + dt * (5.2f * accel)) % 4f
            dp.xNorm = (dp.xNorm + cos(dp.headingRad) * curSpd * dt).coerceIn(0.05f, 0.95f)
            dp.baseYNorm = (dp.baseYNorm + sin(dp.headingRad) * curSpd * 0.62f * dt).coerceIn(0.05f, 0.95f)
            dp.yNorm = dp.baseYNorm

            if (dp.cooldownSec <= 0f && dp.fleeTimerSec <= 0f && dp.huntState != PredatorHuntState.CHASING && dp.huntState != PredatorHuntState.LUNGING_BITE && dp.xNorm in 0.16f..0.84f && dp.baseYNorm in 0.14f..0.86f) {
                dp.jumpTimer = 0.001f
                dp.exitSplashed = true
                dp.entrySplashed = false
                surfaceSplashes.add(AmbientSurfaceSplash(dp.xNorm, dp.baseYNorm, sizeDp = 42f * dp.scale, progress = 0f, speed = 1.15f, rotDeg = Random.nextFloat() * 360f))
            }
        } else {
            val apexHang = 1f - 0.24f * sin(dp.jumpTimer * PI).toFloat()
            dp.jumpTimer += dt * 0.68f * apexHang
            val leapSpd = dp.speed * 1.48f
            dp.xNorm = (dp.xNorm + cos(dp.headingRad) * leapSpd * dt).coerceIn(0.05f, 0.95f)
            dp.baseYNorm = (dp.baseYNorm + sin(dp.headingRad) * leapSpd * 0.62f * dt).coerceIn(0.05f, 0.95f)
            dp.yNorm = dp.baseYNorm
            if (dp.jumpTimer >= 0.82f && !dp.entrySplashed) {
                dp.entrySplashed = true
                surfaceSplashes.add(AmbientSurfaceSplash(dp.xNorm + cos(dp.headingRad) * 0.015f, dp.baseYNorm + sin(dp.headingRad) * 0.010f, sizeDp = 48f * dp.scale, progress = 0f, speed = 1.05f, rotDeg = Random.nextFloat() * 360f))
            }
            if (dp.jumpTimer >= 1f) {
                dp.jumpTimer = -1f
                dp.cooldownSec = 3.8f + Random.nextFloat() * 5.2f
            }
        }
    }
    val ssIt = surfaceSplashes.iterator()
    while (ssIt.hasNext()) {
        val ss = ssIt.next()
        ss.progress += dt * ss.speed
        if (ss.progress >= 1f) ssIt.remove()
    }
    if (surfaceSplashes.size > 18) surfaceSplashes.subList(0, surfaceSplashes.size - 18).clear()

    // 2B) V18 LIVING BOIDS FISH SCHOOLS — Predatory Tuna/Barracuda Schools Hunt Smaller Forage Schools + Full Natural Evasion!
    for ((fsIdx, fs) in fishSchools.withIndex()) {
        if (fs.underAttackTimerSec > 0f) fs.underAttackTimerSec = (fs.underAttackTimerSec - dt).coerceAtLeast(0f)
        if (fs.schoolDigestSec > 0f) fs.schoolDigestSec = (fs.schoolDigestSec - dt).coerceAtLeast(0f)
        val isPredatorySchool = (fs.kind == 0 || fs.kind == 1)
        if (isPredatorySchool && fs.schoolDigestSec <= 0f) {
            fs.schoolHunger = (fs.schoolHunger + dt * 0.016f).coerceAtMost(1f)
        }

        if (fs.panicWaveActive) {
            fs.panicWaveRadius += dt * 0.34f
            if (fs.panicWaveRadius > 0.28f) fs.panicWaveActive = false
        }

        if (fs.members.size < fs.targetMemberCount && fs.underAttackTimerSec <= 0f) {
            fs.replenishTimerSec -= dt
            if (fs.replenishTimerSec <= 0f) {
                fs.replenishTimerSec = if (fs.members.size < 6) 2.2f else 5.2f
                val ang = Random.nextFloat() * twoPi
                val edgeX = (fs.xNorm - cos(fs.headingRad) * 0.055f + cos(ang) * 0.025f).coerceIn(0.03f, 0.97f)
                val edgeY = (fs.yNorm - sin(fs.headingRad) * 0.040f + sin(ang) * 0.020f).coerceIn(0.03f, 0.97f)
                fs.members.add(
                    LiveSchoolFish(
                        xNorm = edgeX,
                        yNorm = edgeY,
                        vx = cos(fs.headingRad) * fs.speed,
                        vy = sin(fs.headingRad) * fs.speed * 0.65f,
                        headingRad = fs.headingRad,
                        swimPhase = Random.nextFloat() * twoPi,
                        zDepth = 0.88f,
                        zVel = -0.20f,
                        sizeScale = 0.80f + Random.nextFloat() * 0.38f,
                        phaseOffset = Random.nextFloat() * twoPi,
                        colorVariant = fs.members.size % 2,
                        spawnAlpha = 0f
                    )
                )
            }
        }

        fs.formationTimerSec -= dt
        if (fs.formationTimerSec <= 0f && fs.underAttackTimerSec <= 0f) {
            fs.formationTimerSec = 6.5f + Random.nextFloat() * 7.0f
            val forms = FishSchoolFormation.entries
            var nextForm = forms[Random.nextInt(forms.size)]
            if (nextForm == fs.formation) nextForm = forms[(fs.formation.ordinal + 1 + Random.nextInt(forms.size - 1)) % forms.size]
            fs.formation = nextForm
            if (Random.nextFloat() < 0.45f) fs.swirlDir = -fs.swirlDir
            for (m in fs.members) {
                if (Random.nextFloat() < 0.35f) m.flashTimer = max(m.flashTimer, 0.14f + Random.nextFloat() * 0.18f)
            }
        }

        fs.splitTimerSec -= dt
        if (!fs.isSplit && fs.splitTimerSec <= 0f && fs.members.size >= 10) {
            fs.isSplit = true
            fs.splitTimerSec = 5.5f + Random.nextFloat() * 5.0f
            val peel = 0.62f + Random.nextFloat() * 0.42f
            fs.splitAnchorX = fs.xNorm; fs.splitAnchorY = fs.yNorm
            fs.splitHeadingRad = fs.headingRad + peel
            fs.headingRad -= peel * 0.72f
            fs.splitTurnRate = 0.25f
            fs.splitTargetTurnRate = 0.15f + Random.nextFloat() * 0.35f
            fs.targetTurnRate = -(0.15f + Random.nextFloat() * 0.35f)
            val perpX = -sin(fs.headingRad); val perpY = cos(fs.headingRad)
            for ((idx, m) in fs.members.withIndex()) {
                val side = (m.xNorm - fs.xNorm) * perpX + (m.yNorm - fs.yNorm) * perpY
                m.splitBranch = if (side >= 0f || (abs(side) < 0.002f && idx % 2 == 1)) 1 else 0
                m.flashTimer = max(m.flashTimer, 0.18f + Random.nextFloat() * 0.20f)
                m.scatterTimer = max(m.scatterTimer, 0.85f)
            }
        } else if (fs.isSplit && fs.splitTimerSec <= 0f) {
            val mdx = fs.xNorm - fs.splitAnchorX; val mdy = fs.yNorm - fs.splitAnchorY
            val sepDist = hypot(mdx, mdy)
            if (sepDist < 0.095f) {
                fs.isSplit = false
                fs.splitTimerSec = 10.5f + Random.nextFloat() * 9.5f
                for (m in fs.members) {
                    m.splitBranch = 0
                    if (Random.nextFloat() < 0.4f) m.flashTimer = max(m.flashTimer, 0.16f)
                }
            } else {
                val mergeH = atan2((mdy * 1.45f).toDouble(), mdx.toDouble()).toFloat()
                var md = (mergeH - fs.splitHeadingRad) % twoPi
                if (md > piF) md -= twoPi; if (md < -piF) md += twoPi
                fs.splitTargetTurnRate = md.coerceIn(-1.65f, 1.65f)
            }
        }

        // ---- (c) Detect TRUE Biological Threats ONLY (including predatory Tuna/Barracuda schools hunting smaller forage schools!) ----
        var threatX = -1f; var threatY = -1f
        var minThreatDist = 0.165f
        var threatIsActiveHunter = false
        for (ml in marineLife) {
            if (ml.respawnTimerSec > 0f) continue
            if (!isPredatorThreatToSchool(ml.species, fs.kind)) continue
            val d = hypot(ml.xNorm - fs.xNorm, ml.yNorm - fs.yNorm)
            val senseRange = if (ml.huntState == PredatorHuntState.CHASING || ml.huntState == PredatorHuntState.LUNGING_BITE) 0.19f else 0.13f
            if (d < senseRange && d < minThreatDist) {
                minThreatDist = d; threatX = ml.xNorm; threatY = ml.yNorm
                threatIsActiveHunter = (ml.huntState == PredatorHuntState.CHASING || ml.huntState == PredatorHuntState.LUNGING_BITE)
            }
        }
        // Smaller forage schools also fear hungry Tuna/Barracuda schools!
        for ((otherIdx, otherFs) in fishSchools.withIndex()) {
            if (otherIdx == fsIdx || otherFs.members.isEmpty()) continue
            if (!schoolEatsSchoolKind(otherFs.kind, fs.kind)) continue
            val d = hypot(otherFs.xNorm - fs.xNorm, otherFs.yNorm - fs.yNorm)
            if (d < 0.15f && d < minThreatDist) {
                minThreatDist = d; threatX = otherFs.xNorm; threatY = otherFs.yNorm
                threatIsActiveHunter = (otherFs.schoolHunger > 0.68f)
            }
        }
        if (theater.supportsDolphins && dolphinEatsSchoolKind(fs.kind)) {
            for (dp in jumpingDolphins) {
                val d = hypot(dp.xNorm - fs.xNorm, dp.baseYNorm - fs.yNorm)
                if (d < minThreatDist) {
                    minThreatDist = d; threatX = dp.xNorm; threatY = dp.baseYNorm
                    threatIsActiveHunter = (dp.huntState == PredatorHuntState.CHASING || dp.huntState == PredatorHuntState.LUNGING_BITE)
                }
            }
        }
        for ((bi, b) in seaBirds.withIndex()) {
            if (bi >= activeBirdLimit) break
            if (b.huntState == BirdHuntState.PLUNGE_DIVING && b.altitude < 0.55f && birdEatsSchoolKind(b.birdKind, fs.kind)) {
                val d = hypot(b.xNorm - fs.xNorm, b.yNorm - fs.yNorm)
                if (d < minThreatDist) {
                    minThreatDist = d; threatX = b.xNorm; threatY = b.yNorm; threatIsActiveHunter = true
                }
            }
        }
        for (tp in torpedoes) {
            val tx = (tp.col + 0.5f) * invGridN; val ty = (tp.currentGy + 0.5f) * invGridN
            val d = hypot(tx - fs.xNorm, ty - fs.yNorm)
            if (d < 0.16f && d < minThreatDist + 0.04f) { minThreatDist = d; threatX = tx; threatY = ty; threatIsActiveHunter = true }
        }
        for (ex in explosions) {
            if (ex.progress < 0.55f) {
                val exX = (ex.gx + 0.5f) * invGridN; val exY = (ex.gy + 0.5f) * invGridN
                val d = hypot(exX - fs.xNorm, exY - fs.yNorm)
                if (d < 0.20f) { minThreatDist = d; threatX = exX; threatY = exY; threatIsActiveHunter = true }
            }
        }

        // ---- (c2) Predatory Fish Schools (Tuna & Barracuda) hunt smaller forage schools when hungry & safe! ----
        var huntingPreySchool = false
        if (isPredatorySchool && !threatIsActiveHunter && fs.schoolDigestSec <= 0f && fs.schoolHunger > 0.72f) {
            var bestPreyFs: AmbientFishSchool? = null
            var bestPreyDist = 0.28f
            for ((pIdx, pFs) in fishSchools.withIndex()) {
                if (pIdx == fsIdx || pFs.members.size < 4 || !schoolEatsSchoolKind(fs.kind, pFs.kind)) continue
                val d = hypot(pFs.xNorm - fs.xNorm, pFs.yNorm - fs.yNorm)
                if (d < bestPreyDist) { bestPreyDist = d; bestPreyFs = pFs }
            }
            if (bestPreyFs != null) {
                val chaseH = atan2(((bestPreyFs.yNorm - fs.yNorm) * 1.40f).toDouble(), (bestPreyFs.xNorm - fs.xNorm).toDouble()).toFloat()
                var cDiff = (chaseH - fs.headingRad) % twoPi
                if (cDiff > piF) cDiff -= twoPi; if (cDiff < -piF) cDiff += twoPi
                fs.targetTurnRate = cDiff.coerceIn(-2.0f, 2.0f)
                fs.formation = FishSchoolFormation.WEDGE
                huntingPreySchool = true
                // Check if lead Tuna/Barracuda catches an edge forage fish!
                if (bestPreyDist < 0.062f && bestPreyFs.members.isNotEmpty()) {
                    var vIdx = -1; var vDist = 0.042f
                    for (mi in 0 until bestPreyFs.members.size) {
                        val pf = bestPreyFs.members[mi]
                        val d = hypot(pf.xNorm - fs.xNorm, pf.yNorm - fs.yNorm)
                        if (d < vDist) { vDist = d; vIdx = mi }
                    }
                    if (vIdx >= 0) {
                        val eaten = bestPreyFs.members.removeAt(vIdx)
                        spawnPredationBurst(eaten.xNorm, eaten.yNorm, sizeScale = 0.80f, withScales = true)
                        triggerSchoolPanicAt(bestPreyFs, eaten.xNorm, eaten.yNorm, forceBaitBall = true, diveDeeper = false)
                        fs.schoolHunger = 0.0f
                        fs.schoolDigestSec = 22f + Random.nextFloat() * 14f
                        for (m in fs.members) m.flashTimer = max(m.flashTimer, 0.20f)
                    }
                }
            }
        }

        // ---- (d) Steer Primary School Anchor ----
        fs.steerTimerSec -= dt
        if (threatX >= 0f && threatIsActiveHunter) {
            fs.underAttackTimerSec = max(fs.underAttackTimerSec, 2.5f)
            val fleeAng = atan2(((fs.yNorm - threatY) * 1.35f).toDouble(), (fs.xNorm - threatX).toDouble()).toFloat()
            var fDiff = (fleeAng - fs.headingRad) % twoPi
            if (fDiff > piF) fDiff -= twoPi; if (fDiff < -piF) fDiff += twoPi
            fs.targetTurnRate = fDiff.coerceIn(-2.2f, 2.2f)
        } else if (!huntingPreySchool && fs.steerTimerSec <= 0f) {
            fs.steerTimerSec = 1.6f + Random.nextFloat() * 2.6f
            fs.targetTurnRate = (Random.nextFloat() - 0.5f) * 1.15f
        }
        var avoidX = 0f; var avoidY = 0f
        if (fs.xNorm < 0.10f) avoidX += (0.10f - fs.xNorm) * 4.5f
        if (fs.xNorm > 0.90f) avoidX -= (fs.xNorm - 0.90f) * 4.5f
        if (fs.yNorm < 0.10f) avoidY += (0.10f - fs.yNorm) * 4.5f
        if (fs.yNorm > 0.90f) avoidY -= (fs.yNorm - 0.90f) * 4.5f
        if (avoidX != 0f || avoidY != 0f) {
            val wantH = atan2(avoidY.toDouble(), avoidX.toDouble()).toFloat()
            var diff = (wantH - fs.headingRad) % twoPi
            if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
            fs.targetTurnRate = diff.coerceIn(-1.55f, 1.55f)
        }
        fs.turnRate += (fs.targetTurnRate - fs.turnRate) * (dt * (if (threatIsActiveHunter || huntingPreySchool) 4.0f else 2.2f)).coerceAtMost(1f)
        fs.headingRad += fs.turnRate * dt
        val anchorSpeedFactor = when {
            threatIsActiveHunter && fs.formation != FishSchoolFormation.BAIT_BALL -> 1.48f
            huntingPreySchool -> 1.34f
            fs.formation == FishSchoolFormation.BAIT_BALL || fs.formation == FishSchoolFormation.TORUS -> 0.42f
            fs.formation == FishSchoolFormation.FORAGING -> 0.58f
            fs.formation == FishSchoolFormation.WEDGE -> 1.12f
            else -> 1.0f
        }
        val burst = (0.86f + 0.24f * sin(sim.timeSec * 1.5f + fs.phase)) * anchorSpeedFactor
        fs.xNorm = (fs.xNorm + cos(fs.headingRad) * fs.speed * burst * dt).coerceIn(0.04f, 0.96f)
        fs.yNorm = (fs.yNorm + sin(fs.headingRad) * fs.speed * burst * 0.64f * dt).coerceIn(0.04f, 0.96f)

        // ---- (e) Steer Secondary Split Anchor (when split) ----
        if (fs.isSplit) {
            if (fs.splitTimerSec > 0f) {
                fs.splitSteerTimerSec -= dt
                if (fs.splitSteerTimerSec <= 0f) {
                    fs.splitSteerTimerSec = 1.5f + Random.nextFloat() * 2.2f
                    fs.splitTargetTurnRate = (Random.nextFloat() - 0.5f) * 1.25f
                }
                var sAvX = 0f; var sAvY = 0f
                if (fs.splitAnchorX < 0.10f) sAvX += (0.10f - fs.splitAnchorX) * 4.5f
                if (fs.splitAnchorX > 0.90f) sAvX -= (fs.splitAnchorX - 0.90f) * 4.5f
                if (fs.splitAnchorY < 0.10f) sAvY += (0.10f - fs.splitAnchorY) * 4.5f
                if (fs.splitAnchorY > 0.90f) sAvY -= (fs.splitAnchorY - 0.90f) * 4.5f
                if (sAvX != 0f || sAvY != 0f) {
                    val wantSH = atan2(sAvY.toDouble(), sAvX.toDouble()).toFloat()
                    var sDiff = (wantSH - fs.splitHeadingRad) % twoPi
                    if (sDiff > piF) sDiff -= twoPi; if (sDiff < -piF) sDiff += twoPi
                    fs.splitTargetTurnRate = sDiff.coerceIn(-1.4f, 1.4f)
                }
            }
            fs.splitTurnRate += (fs.splitTargetTurnRate - fs.splitTurnRate) * (dt * 2.4f).coerceAtMost(1f)
            fs.splitHeadingRad += fs.splitTurnRate * dt
            val splitSpd = fs.speed * (if (fs.splitTimerSec <= 0f) 1.32f else 1.05f)
            fs.splitAnchorX = (fs.splitAnchorX + cos(fs.splitHeadingRad) * splitSpd * dt).coerceIn(0.04f, 0.96f)
            fs.splitAnchorY = (fs.splitAnchorY + sin(fs.splitHeadingRad) * splitSpd * 0.64f * dt).coerceIn(0.04f, 0.96f)
        } else {
            fs.splitAnchorX = fs.xNorm; fs.splitAnchorY = fs.yNorm; fs.splitHeadingRad = fs.headingRad
        }

        if (threatX >= 0f && threatIsActiveHunter && !fs.isSplit && minThreatDist < 0.095f && fs.members.size >= 10) {
            fs.isSplit = true
            fs.splitTimerSec = 3.8f + Random.nextFloat() * 2.8f
            val awayAng = atan2((fs.yNorm - threatY).toDouble(), (fs.xNorm - threatX).toDouble()).toFloat()
            fs.headingRad = awayAng - 0.92f
            fs.splitHeadingRad = awayAng + 0.92f
            fs.splitAnchorX = (fs.xNorm + cos(fs.splitHeadingRad) * 0.036f).coerceIn(0.06f, 0.94f)
            fs.splitAnchorY = (fs.yNorm + sin(fs.splitHeadingRad) * 0.026f).coerceIn(0.06f, 0.94f)
            val txPerpX = -sin(awayAng); val txPerpY = cos(awayAng)
            for (m in fs.members) {
                val side = (m.xNorm - threatX) * txPerpX + (m.yNorm - threatY) * txPerpY
                m.splitBranch = if (side >= 0f) 1 else 0
                m.scatterTimer = max(m.scatterTimer, 1.5f + Random.nextFloat() * 0.8f)
                m.flashTimer = max(m.flashTimer, 0.22f + Random.nextFloat() * 0.22f)
            }
        }

        // ---- (f) Individual Boids Simulation ----
        val members = fs.members
        val mCount = members.size
        val sepRadius = if (fs.kind == 4 || fs.formation == FishSchoolFormation.BAIT_BALL) 0.014f else 0.019f
        val sepRadiusSq = sepRadius * sepRadius
        val alignRadiusSq = 0.056f * 0.056f
        val baseSpd = fs.speed * 1.18f

        for (i in 0 until mCount) {
            val fish = members[i]
            val isBranch1 = fs.isSplit && fish.splitBranch == 1
            val aX = if (isBranch1) fs.splitAnchorX else fs.xNorm
            val aY = if (isBranch1) fs.splitAnchorY else fs.yNorm
            val aHead = if (isBranch1) fs.splitHeadingRad else fs.headingRad

            val slotFrac = if (mCount > 1) i.toFloat() / (mCount - 1).toFloat() else 0.5f
            val fwdX = cos(aHead); val fwdY = sin(aHead)
            val latX = -fwdY; val latY = fwdX

            var targetX = aX; var targetY = aY
            var swirlFx = 0f; var swirlFy = 0f

            when (fs.formation) {
                FishSchoolFormation.STREAM -> {
                    val along = (0.5f - slotFrac) * 0.095f
                    val wave = sin(sim.timeSec * 2.6f + slotFrac * 6.5f + fs.phase) * 0.016f
                    val lat = ((i % 3) - 1) * 0.011f + wave
                    targetX = aX + fwdX * along + latX * lat
                    targetY = aY + (fwdY * along + latY * lat) * 0.68f
                }
                FishSchoolFormation.BAIT_BALL -> {
                    val tight = if (fs.underAttackTimerSec > 0f) 0.80f else 1.0f
                    val rAngle = sim.timeSec * (if (fs.underAttackTimerSec > 0f) 2.25f else 1.65f) * fs.swirlDir + slotFrac * twoPi + fish.phaseOffset * 0.3f
                    val rDist = (0.012f + (i % 4) * 0.0075f) * tight
                    targetX = aX + cos(rAngle) * rDist
                    targetY = aY + sin(rAngle) * rDist * 0.72f
                    swirlFx = -sin(rAngle) * fs.swirlDir * baseSpd * 1.25f
                    swirlFy = cos(rAngle) * fs.swirlDir * baseSpd * 0.88f
                }
                FishSchoolFormation.TORUS -> {
                    val rAngle = sim.timeSec * 1.35f * fs.swirlDir + slotFrac * twoPi
                    val ringR = 0.036f + ((i % 3) - 1) * 0.006f
                    targetX = aX + cos(rAngle) * ringR
                    targetY = aY + sin(rAngle) * ringR * 0.72f
                    swirlFx = -sin(rAngle) * fs.swirlDir * baseSpd * 1.25f
                    swirlFy = cos(rAngle) * fs.swirlDir * baseSpd * 0.88f
                }
                FishSchoolFormation.WEDGE -> {
                    val rank = (i + 1) / 2
                    val sideSign = if (i % 2 == 0) 1f else -1f
                    val back = -rank * 0.011f
                    val spread = sideSign * rank * 0.010f
                    targetX = aX + fwdX * back + latX * spread
                    targetY = aY + (fwdY * back + latY * spread) * 0.68f
                }
                FishSchoolFormation.FORAGING -> {
                    val driftA = fish.phaseOffset + sim.timeSec * 0.45f
                    val driftR = 0.022f + (i % 5) * 0.010f
                    targetX = aX + cos(driftA) * driftR
                    targetY = aY + sin(driftA) * driftR * 0.72f
                }
            }

            if (fs.panicWaveActive) {
                val wd = hypot(fish.xNorm - fs.panicWaveOriginX, fish.yNorm - fs.panicWaveOriginY)
                if (abs(wd - fs.panicWaveRadius) < 0.016f) {
                    fish.flashTimer = max(fish.flashTimer, 0.16f)
                    fish.scatterTimer = max(fish.scatterTimer, 0.55f)
                }
            }

            var sepX = 0f; var sepY = 0f
            var aliX = 0f; var aliY = 0f; var aliN = 0
            for (j in 0 until mCount) {
                if (i == j) continue
                val other = members[j]
                if (fs.isSplit && other.splitBranch != fish.splitBranch) continue
                val dx = fish.xNorm - other.xNorm
                val dy = fish.yNorm - other.yNorm
                val dSq = dx * dx + dy * dy
                if (dSq > 1e-7f && dSq < sepRadiusSq) {
                    val inv = 1f / sqrt(dSq)
                    val push = (sepRadius - sqrt(dSq)) / sepRadius
                    sepX += dx * inv * push
                    sepY += dy * inv * push
                }
                if (dSq < alignRadiusSq) {
                    aliX += other.vx; aliY += other.vy; aliN++
                }
            }
            if (aliN > 0) { aliX /= aliN.toFloat(); aliY /= aliN.toFloat() }

            var steerX = (targetX - fish.xNorm) * 2.45f + sepX * 0.145f + aliX * 0.55f + swirlFx
            var steerY = (targetY - fish.yNorm) * 2.45f + sepY * 0.120f + aliY * 0.55f + swirlFy

            if (fs.formation == FishSchoolFormation.STREAM || fs.formation == FishSchoolFormation.WEDGE) {
                steerX += fwdX * baseSpd * 0.85f
                steerY += fwdY * baseSpd * 0.58f
            }

            if (threatX >= 0f) {
                val tdx = fish.xNorm - threatX; val tdy = fish.yNorm - threatY
                val td = hypot(tdx, tdy)
                if (td in 0.0005f..0.125f) {
                    val panic = ((0.125f - td) / 0.125f)
                    steerX += (tdx / td) * panic * (if (threatIsActiveHunter) 0.30f else 0.22f)
                    steerY += (tdy / td) * panic * (if (threatIsActiveHunter) 0.22f else 0.16f)
                    fish.scatterTimer = max(fish.scatterTimer, 0.90f + panic * 0.90f)
                    if (panic > 0.42f) fish.flashTimer = max(fish.flashTimer, 0.22f)
                }
            }

            if (fish.xNorm < 0.04f) steerX += (0.04f - fish.xNorm) * 2.5f
            if (fish.xNorm > 0.96f) steerX -= (fish.xNorm - 0.96f) * 2.5f
            if (fish.yNorm < 0.04f) steerY += (0.04f - fish.yNorm) * 2.5f
            if (fish.yNorm > 0.96f) steerY -= (fish.yNorm - 0.96f) * 2.5f

            val accelBlend = (dt * (if (fish.scatterTimer > 0f) 6.8f else 3.8f)).coerceAtMost(1f)
            fish.vx += (steerX - fish.vx) * accelBlend
            fish.vy += (steerY - fish.vy) * accelBlend

            val minSpd = baseSpd * 0.55f
            val maxSpd = baseSpd * (if (fish.scatterTimer > 0f) 2.35f else 1.45f)
            val curSpd = hypot(fish.vx, fish.vy).coerceAtLeast(0.0001f)
            val clampedSpd = curSpd.coerceIn(minSpd, maxSpd)
            fish.vx = (fish.vx / curSpd) * clampedSpd
            fish.vy = (fish.vy / curSpd) * clampedSpd

            fish.xNorm = (fish.xNorm + fish.vx * dt).coerceIn(0.02f, 0.98f)
            fish.yNorm = (fish.yNorm + fish.vy * dt).coerceIn(0.02f, 0.98f)

            val desiredHead = atan2(fish.vy.toDouble(), fish.vx.toDouble()).toFloat()
            var hDiff = (desiredHead - fish.headingRad) % twoPi
            if (hDiff > piF) hDiff -= twoPi; if (hDiff < -piF) hDiff += twoPi
            val maxTurnStep = (if (fish.scatterTimer > 0f) 9.8f else 5.8f) * dt
            val actualTurn = hDiff.coerceIn(-maxTurnStep, maxTurnStep)
            fish.headingRad += actualTurn
            val instantAngVel = if (dt > 0.0005f) actualTurn / dt else 0f
            fish.angularVel += (instantAngVel - fish.angularVel) * (dt * 9f).coerceAtMost(1f)

            val tailFreq = 7.5f + (clampedSpd / baseSpd.coerceAtLeast(0.005f)) * 5.2f + (if (fish.scatterTimer > 0f) 6.8f else 0f)
            fish.swimPhase = (fish.swimPhase + dt * tailFreq) % twoPi

            val surfacePush = if (fs.underAttackTimerSec > 0f && fs.formation == FishSchoolFormation.BAIT_BALL) -0.22f else 0f
            val desiredZ = (0.44f + surfacePush + 0.22f * sin(sim.timeSec * 0.75f + fish.phaseOffset + fs.phase)).coerceIn(0.12f, 0.86f)
            val zAccel = (desiredZ - fish.zDepth) * 1.9f
            fish.zVel += (zAccel - fish.zVel) * (dt * 3.0f).coerceAtMost(1f)
            fish.zDepth = (fish.zDepth + fish.zVel * dt).coerceIn(0.12f, 0.88f)

            if (fish.spawnAlpha < 1f) fish.spawnAlpha = (fish.spawnAlpha + dt * 0.72f).coerceAtMost(1f)
            if (fish.flashTimer > 0f) fish.flashTimer = (fish.flashTimer - dt).coerceAtLeast(0f)
            if (fish.scatterTimer > 0f) fish.scatterTimer = (fish.scatterTimer - dt).coerceAtLeast(0f)
        }
    }

    // 2C) 10 Biome Seabed Crawlers (Reef Crabs, Spiny Rock Lobsters & Nautiluses — flee benthic hunters & respawn naturally!)
    for (cr in seabedCrabs) {
        if (cr.kind < 0) continue
        if (cr.respawnTimerSec > 0f) {
            cr.respawnTimerSec -= dt
            if (cr.respawnTimerSec <= 0f) {
                val edgeSide = Random.nextInt(4)
                cr.xNorm = when (edgeSide) { 0 -> 0.08f; 1 -> 0.92f; else -> 0.15f + Random.nextFloat() * 0.70f }
                cr.yNorm = when (edgeSide) { 2 -> 0.08f; 3 -> 0.92f; else -> 0.15f + Random.nextFloat() * 0.70f }
                cr.headingRad = atan2((0.50f - cr.yNorm).toDouble(), (0.50f - cr.xNorm).toDouble()).toFloat()
            }
            continue
        }
        // Scurry away quickly if an Octopus, Eagle Ray, Walrus or Moray Eel closes in!
        var crabFlee = false
        for (pred in marineLife) {
            if (pred.respawnTimerSec > 0f || !predatorEatsCrab(pred.species, cr.kind)) continue
            if (pred.huntState == PredatorHuntState.CHASING && hypot(pred.xNorm - cr.xNorm, pred.yNorm - cr.yNorm) < 0.14f) {
                cr.headingRad = atan2((cr.yNorm - pred.yNorm).toDouble(), (cr.xNorm - pred.xNorm).toDouble()).toFloat()
                cr.pauseTimerSec = 0f
                crabFlee = true
                break
            }
        }
        val fleeBoost = if (crabFlee) 2.1f else 1.0f
        if (cr.kind == 2) {
            cr.moveTimerSec -= dt
            if (cr.moveTimerSec <= 0f) {
                cr.moveTimerSec = 2.2f + Random.nextFloat() * 2.8f
                cr.headingRad += (Random.nextFloat() - 0.5f) * 1.4f
            }
            cr.xNorm = (cr.xNorm + cos(cr.headingRad) * cr.speed * 1.35f * dt).coerceIn(0.08f, 0.92f)
            cr.yNorm = (cr.yNorm + sin(cr.headingRad) * cr.speed * 1.35f * 0.62f * dt).coerceIn(0.08f, 0.92f)
            if (cr.xNorm <= 0.09f || cr.xNorm >= 0.91f || cr.yNorm <= 0.09f || cr.yNorm >= 0.91f) cr.headingRad += piF * 0.85f
        } else if (cr.pauseTimerSec > 0f) {
            cr.pauseTimerSec -= dt
            if (cr.pauseTimerSec <= 0f) {
                cr.moveTimerSec = 1.6f + Random.nextFloat() * 2.8f
                cr.headingRad = Random.nextFloat() * twoPi
            }
        } else {
            cr.moveTimerSec -= dt
            cr.xNorm = (cr.xNorm + cos(cr.headingRad) * cr.speed * fleeBoost * dt).coerceIn(0.08f, 0.92f)
            cr.yNorm = (cr.yNorm + sin(cr.headingRad) * cr.speed * fleeBoost * 0.62f * dt).coerceIn(0.08f, 0.92f)
            if (cr.xNorm <= 0.09f || cr.xNorm >= 0.91f || cr.yNorm <= 0.09f || cr.yNorm >= 0.91f) cr.headingRad += piF * 0.8f
            if (cr.moveTimerSec <= 0f && !crabFlee) cr.pauseTimerSec = 1.2f + Random.nextFloat() * 2.5f
        }
    }

    // 3) V18 COMPLETE MULTI-TIER MARINE FOOD CHAIN (34 Creatures x 22 Species — Calibrated Hunger, True Trophic Pyramid & Evasion!)
    for ((mIdx, m) in marineLife.withIndex()) {
        if (m.respawnTimerSec > 0f) {
            m.respawnTimerSec -= dt
            if (m.respawnTimerSec <= 0f) {
                val side = Random.nextInt(4)
                m.xNorm = when (side) { 0 -> 0.04f; 1 -> 0.96f; else -> 0.14f + Random.nextFloat() * 0.72f }
                m.yNorm = when (side) { 2 -> 0.04f; 3 -> 0.96f; else -> 0.14f + Random.nextFloat() * 0.72f }
                m.headingRad = atan2((0.50f - m.yNorm).toDouble(), (0.50f - m.xNorm).toDouble()).toFloat()
                m.huntState = PredatorHuntState.CRUISING
                m.hunger = 0.12f
                m.digestTimerSec = 10f
                m.fleeTimerSec = 0f
            }
            continue
        }
        if (m.fleeTimerSec > 0f) m.fleeTimerSec = (m.fleeTimerSec - dt).coerceAtLeast(0f)

        // (a) UNIVERSAL TROPHIC EVASION: ANY creature hunted by a higher-tier predator aborts its own hunt and flees!
        //     e.g., Penguin flees Leopard Seal/Orca; Seal flees Orca/Shark; Ray flees Hammerhead; Shark flees Orca; Octopus flees Moray/Hammerhead!
        var fleeFromX = -1f; var fleeFromY = -1f
        if (m.species != 5) { // Jellyfish drift passively and cannot sprint-flee Turtles
            var closestPredDist = 0.21f
            for (pred in marineLife) {
                if (pred === m || pred.respawnTimerSec > 0f) continue
                if (!predatorEatsMarineSpecies(pred.species, m.species)) continue
                val d = hypot(pred.xNorm - m.xNorm, pred.yNorm - m.yNorm)
                val isHuntingMe = (pred.huntState == PredatorHuntState.CHASING || pred.huntState == PredatorHuntState.LUNGING_BITE)
                val dangerRad = if (isHuntingMe) 0.21f else 0.105f
                if (d < dangerRad && d < closestPredDist) {
                    closestPredDist = d
                    fleeFromX = pred.xNorm; fleeFromY = pred.yNorm
                    m.fleeTimerSec = if (isHuntingMe) 1.6f else 0.75f
                    // Mid-tier predator drops its own hunt immediately to survive!
                    if (m.huntState == PredatorHuntState.STALKING || m.huntState == PredatorHuntState.CHASING) {
                        m.huntState = PredatorHuntState.CRUISING
                        m.targetSchoolIdx = -1; m.targetCreatureIdx = -1; m.targetCrabIdx = -1
                    }
                }
            }
        }

        // (b) Sharp, Realistic Predator Hunger & Digestion State Machine
        val canHuntSchools = when (m.species) { 2, 4, 6, 7, 10, 11, 12, 13, 14, 17, 18, 20, 21 -> true; else -> false }
        val canHuntCreatures = when (m.species) { 2, 3, 4, 7, 10, 11, 12, 13, 14, 18 -> true; else -> false }
        val canHuntCrabs = when (m.species) { 8, 9, 15, 18 -> true; else -> false }

        if (m.huntState == PredatorHuntState.DIGESTING) {
            m.digestTimerSec -= dt
            if (m.digestTimerSec <= 0f) {
                m.huntState = PredatorHuntState.CRUISING
                m.killsThisMeal = 0
            }
        } else if (m.huntState == PredatorHuntState.LUNGING_BITE) {
            m.lungeTimerSec -= dt
            if (m.lungeTimerSec <= 0f) {
                val maxKills = when (m.species) { 2, 4, 7, 10 -> 2; else -> 1 }
                if (m.hunger < 0.25f || m.killsThisMeal >= maxKills) {
                    m.huntState = PredatorHuntState.DIGESTING
                    m.digestTimerSec = 24f + Random.nextFloat() * 18f
                    m.targetSchoolIdx = -1; m.targetCreatureIdx = -1; m.targetCrabIdx = -1
                } else {
                    m.huntState = PredatorHuntState.CHASING
                }
            }
        } else if (canHuntSchools || canHuntCreatures || canHuntCrabs) {
            if (m.digestTimerSec > 0f) {
                m.digestTimerSec = (m.digestTimerSec - dt).coerceAtLeast(0f)
            } else {
                // Calibrated realistic hunger rates (~35-55s between hunts so the sea feels natural, not frantic!)
                val hungerRate = when (m.species) {
                    2, 4, 7, 10 -> 0.022f
                    6, 11, 13, 14 -> 0.020f
                    17, 18, 20, 21, 12 -> 0.017f
                    else -> 0.015f
                }
                m.hunger = (m.hunger + dt * hungerRate).coerceAtMost(1f)
            }
        }

        // (c) UNIFIED BEST-PREY SELECTION across BOTH Marine Prey Species & Fish Schools (enables Seal->Penguin, Orca->Seal, Hammerhead->Ray, Shark->Seal!)
        if (m.huntState == PredatorHuntState.CRUISING && m.fleeTimerSec <= 0f && m.digestTimerSec <= 0f && m.hunger > 0.74f) {
            var bestKind = 0 // 1=School, 2=Creature, 3=Crab
            var bestIdx = -1
            var bestScore = 999f
            var bestRawDist = 999f

            if (canHuntSchools) {
                val senseRange = when (m.species) { 2, 4, 7, 10 -> 0.40f; 17, 18 -> 0.22f; else -> 0.32f }
                for ((sIdx, fs) in fishSchools.withIndex()) {
                    if (!predatorEatsSchoolKind(m.species, fs.kind) || fs.members.size < 3) continue
                    val d = hypot(fs.xNorm - m.xNorm, fs.yNorm - m.yNorm)
                    if (d < senseRange && d < bestScore) {
                        bestScore = d; bestRawDist = d; bestKind = 1; bestIdx = sIdx
                    }
                }
            }
            if (canHuntCreatures) {
                val senseRange = when (m.species) { 4, 2, 10, 11 -> 0.40f; else -> 0.32f }
                for ((cIdx, prey) in marineLife.withIndex()) {
                    if (cIdx == mIdx || prey.respawnTimerSec > 0f) continue
                    if (!predatorEatsMarineSpecies(m.species, prey.species)) continue
                    val d = hypot(prey.xNorm - m.xNorm, prey.yNorm - m.yNorm)
                    val sc = d + marinePreyPreferenceBonus(m.species, prey.species)
                    if (d < senseRange && sc < bestScore) {
                        bestScore = sc; bestRawDist = d; bestKind = 2; bestIdx = cIdx
                    }
                }
            }
            if (canHuntCrabs) {
                for ((crIdx, cr) in seabedCrabs.withIndex()) {
                    if (cr.kind < 0 || cr.respawnTimerSec > 0f || !predatorEatsCrab(m.species, cr.kind)) continue
                    val d = hypot(cr.xNorm - m.xNorm, cr.yNorm - m.yNorm)
                    val sc = d - 0.05f
                    if (d < 0.30f && sc < bestScore) {
                        bestScore = sc; bestRawDist = d; bestKind = 3; bestIdx = crIdx
                    }
                }
            }

            when (bestKind) {
                1 -> {
                    m.targetSchoolIdx = bestIdx; m.targetCreatureIdx = -1; m.targetCrabIdx = -1
                    m.huntState = if (bestRawDist < 0.22f) PredatorHuntState.CHASING else PredatorHuntState.STALKING
                }
                2 -> {
                    m.targetCreatureIdx = bestIdx; m.targetSchoolIdx = -1; m.targetCrabIdx = -1
                    m.huntState = if (bestRawDist < 0.26f) PredatorHuntState.CHASING else PredatorHuntState.STALKING
                }
                3 -> {
                    m.targetCrabIdx = bestIdx; m.targetSchoolIdx = -1; m.targetCreatureIdx = -1
                    m.huntState = PredatorHuntState.CHASING
                }
            }
        }

        // (d) Execute Pursuit, Edge-Targeting, Bite Strike & REAL Prey Consumption!
        var activePursuit = false
        m.strikeWindup = false
        if (m.fleeTimerSec > 0f && fleeFromX >= 0f) {
            val fleeH = atan2(((m.yNorm - fleeFromY) * 1.45f).toDouble(), (m.xNorm - fleeFromX).toDouble()).toFloat()
            var diff = (fleeH - m.headingRad) % twoPi
            if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
            m.targetTurnRate = diff.coerceIn(-2.9f, 2.9f)
        } else if (m.huntState == PredatorHuntState.STALKING || m.huntState == PredatorHuntState.CHASING) {
            if (m.targetSchoolIdx >= 0) {
                val fs = fishSchools.getOrNull(m.targetSchoolIdx)
                if (fs == null || fs.members.isEmpty() || !predatorEatsSchoolKind(m.species, fs.kind)) {
                    m.huntState = PredatorHuntState.CRUISING; m.targetSchoolIdx = -1
                } else {
                    var victimIdx = -1; var bestScore = 999f; var victimDist = 999f
                    for (mi in 0 until fs.members.size) {
                        val fish = fs.members[mi]
                        val d = hypot(fish.xNorm - m.xNorm, fish.yNorm - m.yNorm)
                        val edgeDist = hypot(fish.xNorm - fs.xNorm, fish.yNorm - fs.yNorm)
                        val sc = d - edgeDist * 0.35f
                        if (sc < bestScore) { bestScore = sc; victimIdx = mi; victimDist = d }
                    }
                    if (victimIdx >= 0 && victimDist < 0.48f) {
                        val prey = fs.members[victimIdx]
                        if (victimDist < 0.22f) m.huntState = PredatorHuntState.CHASING
                        val wantH = atan2(((prey.yNorm - m.yNorm) * 1.45f).toDouble(), (prey.xNorm - m.xNorm).toDouble()).toFloat()
                        var diff = (wantH - m.headingRad) % twoPi
                        if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                        m.targetTurnRate = diff.coerceIn(-2.9f, 2.9f)
                        m.targetDepth = prey.zDepth.coerceIn(0.14f, 0.78f)
                        activePursuit = true

                        val biteRange = when (m.species) { 4 -> 0.036f; 2, 10, 7, 12 -> 0.032f; else -> 0.025f }
                        m.strikeWindup = (victimDist < biteRange * 2.5f && abs(diff) < 0.95f)
                        if (victimDist < biteRange && abs(diff) < 0.85f) {
                            val eaten = fs.members.removeAt(victimIdx)
                            m.huntState = PredatorHuntState.LUNGING_BITE
                            m.lungeTimerSec = 0.72f
                            m.killsThisMeal++
                            m.hunger = (m.hunger - 0.55f).coerceAtLeast(0f)
                            val fxScale = when (m.species) { 4 -> 1.25f; 2, 10, 7 -> 1.05f; else -> 0.82f }
                            spawnPredationBurst(eaten.xNorm, eaten.yNorm, sizeScale = fxScale, withScales = true)
                            triggerSchoolPanicAt(fs, eaten.xNorm, eaten.yNorm, forceBaitBall = (m.species == 2 || m.species == 4 || m.species == 7 || m.species == 10), diveDeeper = false)
                        }
                    } else {
                        m.huntState = PredatorHuntState.CRUISING; m.targetSchoolIdx = -1
                    }
                }
            } else if (m.targetCreatureIdx >= 0) {
                val prey = marineLife.getOrNull(m.targetCreatureIdx)
                if (prey == null || prey.respawnTimerSec > 0f || !predatorEatsMarineSpecies(m.species, prey.species)) {
                    m.huntState = PredatorHuntState.CRUISING; m.targetCreatureIdx = -1
                } else {
                    val d = hypot(prey.xNorm - m.xNorm, prey.yNorm - m.yNorm)
                    if (d < 0.46f) {
                        if (d < 0.25f) m.huntState = PredatorHuntState.CHASING
                        val wantH = atan2(((prey.yNorm - m.yNorm) * 1.45f).toDouble(), (prey.xNorm - m.xNorm).toDouble()).toFloat()
                        var diff = (wantH - m.headingRad) % twoPi
                        if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                        m.targetTurnRate = diff.coerceIn(-2.8f, 2.8f)
                        m.targetDepth = prey.depth
                        activePursuit = true
                        val strikeRange = when (m.species) { 4 -> 0.040f; 2, 10, 12 -> 0.036f; 11 -> 0.034f; else -> 0.030f }
                        m.strikeWindup = (d < strikeRange * 2.4f && abs(diff) < 0.95f)
                        if (d < strikeRange && abs(diff) < 0.92f) {
                            // REAL FOOD-CHAIN CONSUMPTION (e.g. Leopard Seal eats Penguin, Orca eats Seal, Hammerhead eats Ray, Turtle eats Jellyfish!)
                            val burstScale = if (m.species == 4 || m.species == 2) 1.25f else 1.02f
                            spawnPredationBurst(prey.xNorm, prey.yNorm, sizeScale = burstScale, withScales = (prey.species != 5 && prey.species != 8 && prey.species != 6 && prey.species != 11))
                            if (prey.depth < 0.35f) {
                                surfaceSplashes.add(AmbientSurfaceSplash(prey.xNorm, prey.yNorm, sizeDp = 36f * m.scale, progress = 0f, speed = 1.15f, rotDeg = Random.nextFloat() * 360f))
                            }
                            prey.respawnTimerSec = 24f + Random.nextFloat() * 14f
                            prey.huntState = PredatorHuntState.CRUISING
                            prey.targetSchoolIdx = -1; prey.targetCreatureIdx = -1; prey.targetCrabIdx = -1
                            m.huntState = PredatorHuntState.LUNGING_BITE
                            m.lungeTimerSec = 0.72f
                            m.killsThisMeal += 2
                            m.hunger = 0f
                            m.targetCreatureIdx = -1
                        }
                    } else {
                        m.huntState = PredatorHuntState.CRUISING; m.targetCreatureIdx = -1
                    }
                }
            } else if (m.targetCrabIdx >= 0) {
                val cr = seabedCrabs.getOrNull(m.targetCrabIdx)
                if (cr == null || cr.kind < 0 || cr.respawnTimerSec > 0f || !predatorEatsCrab(m.species, cr.kind)) {
                    m.huntState = PredatorHuntState.CRUISING; m.targetCrabIdx = -1
                } else {
                    val d = hypot(cr.xNorm - m.xNorm, cr.yNorm - m.yNorm)
                    if (d < 0.38f) {
                        val wantH = atan2(((cr.yNorm - m.yNorm) * 1.45f).toDouble(), (cr.xNorm - m.xNorm).toDouble()).toFloat()
                        var diff = (wantH - m.headingRad) % twoPi
                        if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
                        m.targetTurnRate = diff.coerceIn(-2.2f, 2.2f)
                        m.targetDepth = 0.72f
                        activePursuit = true
                        m.strikeWindup = (d < 0.068f)
                        if (d < 0.028f) {
                            spawnPredationBurst(cr.xNorm, cr.yNorm, sizeScale = 0.78f, withScales = false)
                            cr.respawnTimerSec = 22f + Random.nextFloat() * 12f
                            m.huntState = PredatorHuntState.LUNGING_BITE
                            m.lungeTimerSec = 0.72f
                            m.killsThisMeal += 2
                            m.hunger = 0f
                            m.targetCrabIdx = -1
                        }
                    } else {
                        m.huntState = PredatorHuntState.CRUISING; m.targetCrabIdx = -1
                    }
                }
            }
        }

        if (!activePursuit && m.fleeTimerSec <= 0f) {
            m.steerTimerSec -= dt
            if (m.steerTimerSec <= 0f) {
                m.steerTimerSec = 2.0f + Random.nextFloat() * 3.0f
                val maxTurn = when (m.species) { 0, 13, 14, 16 -> 0.24f; 1, 9, 15, 19 -> 0.42f; 2, 7, 10 -> 0.58f; 8, 12, 17, 18, 20, 21 -> 0.62f; else -> 0.42f }
                m.targetTurnRate = (Random.nextFloat() - 0.5f) * maxTurn * 2f
                m.targetDepth = 0.14f + Random.nextFloat() * 0.58f
            }
        }
        var avoidX = 0f; var avoidY = 0f
        if (m.xNorm < 0.09f) avoidX += (0.09f - m.xNorm) * 4f
        if (m.xNorm > 0.91f) avoidX -= (m.xNorm - 0.91f) * 4f
        if (m.yNorm < 0.08f) avoidY += (0.08f - m.yNorm) * 4f
        if (m.yNorm > 0.92f) avoidY -= (m.yNorm - 0.92f) * 4f
        for ((ix, iy) in islandCenters) {
            val dx = m.xNorm - ix; val dy = m.yNorm - iy
            val dist = hypot(dx, dy)
            if (dist < 0.16f && dist > 0.001f) {
                val push = (0.16f - dist) / 0.16f
                avoidX += (dx / dist) * push * 2.4f
                avoidY += (dy / dist) * push * 2.4f
            }
        }
        if (avoidX != 0f || avoidY != 0f) {
            val wantH = atan2(avoidY.toDouble(), avoidX.toDouble()).toFloat()
            var diff = (wantH - m.headingRad) % twoPi
            if (diff > piF) diff -= twoPi; if (diff < -piF) diff += twoPi
            m.targetTurnRate = diff.coerceIn(-1.45f, 1.45f)
        }
        m.turnRate += (m.targetTurnRate - m.turnRate) * (dt * (if (activePursuit || m.fleeTimerSec > 0f) 4.6f else 1.9f)).coerceAtMost(1f)
        m.headingRad += m.turnRate * dt
        m.depth += (m.targetDepth - m.depth) * (dt * 0.65f).coerceAtMost(1f)

        val huntSpeedMult = when {
            m.huntState == PredatorHuntState.LUNGING_BITE -> 2.15f
            m.huntState == PredatorHuntState.CHASING -> if (m.species == 11 || m.species == 4 || m.species == 2) 1.84f else 1.72f
            m.huntState == PredatorHuntState.STALKING -> 1.24f
            m.fleeTimerSec > 0f -> 1.62f
            else -> 1.0f
        }
        val surge = when (m.species) {
            3, 8, 12, 17 -> 0.60f + 0.62f * max(0f, sin(m.swimAnimPhase * piF * 0.5f))
            2, 7, 10, 18, 21 -> 0.88f + 0.32f * sin(sim.timeSec * 1.3f + m.phase)
            else -> 0.92f + 0.14f * sin(sim.timeSec * 0.9f + m.phase)
        }
        m.speed = m.baseSpeed * surge * huntSpeedMult
        val animRate = when (m.species) {
            0, 13, 14, 16, 19 -> 2.1f
            1, 9, 15, 20 -> 2.8f
            2, 7, 10 -> 4.8f * surge
            18, 21 -> 4.2f * surge
            8, 12, 17 -> 3.3f
            6, 11 -> 4.2f
            else -> 3.0f
        } * (if (huntSpeedMult > 1.2f) 1.65f else 1.0f)
        m.swimAnimPhase = (m.swimAnimPhase + dt * animRate) % 4f
        m.xNorm = (m.xNorm + cos(m.headingRad) * m.speed * dt).coerceIn(0.03f, 0.97f)
        m.yNorm = (m.yNorm + sin(m.headingRad) * m.speed * 0.60f * dt).coerceIn(0.03f, 0.97f)
    }

    // 4) Patrolling Recon Helicopter
    val heliWaypoints = arrayOf(
        0.82f to 0.18f, 0.22f to 0.16f, 0.14f to 0.50f,
        0.24f to 0.84f, 0.78f to 0.83f, 0.88f to 0.50f
    )
    val (wpX, wpY) = heliWaypoints[heliState.wpIndex % heliWaypoints.size]
    val hDx = wpX - heliState.xNorm; val hDy = wpY - heliState.yNorm
    val hDist = hypot(hDx, hDy)
    if (heliState.loiterSec > 0f) {
        heliState.loiterSec -= dt
        heliState.speed += (0.012f - heliState.speed) * (dt * 2.5f).coerceAtMost(1f)
        heliState.headingRad += 0.35f * dt
        heliState.altitude += (0.86f - heliState.altitude) * (dt * 1.5f).coerceAtMost(1f)
    } else {
        if (hDist < 0.06f) {
            heliState.wpIndex = (heliState.wpIndex + 1) % heliWaypoints.size
            if (heliState.wpIndex % 3 == 0) heliState.loiterSec = 1.6f
        }
        val desiredH = atan2((hDy * 1.45f).toDouble(), hDx.toDouble()).toFloat()
        var hDiff = (desiredH - heliState.headingRad) % (2f * PI.toFloat())
        if (hDiff > PI.toFloat()) hDiff -= 2f * PI.toFloat()
        if (hDiff < -PI.toFloat()) hDiff += 2f * PI.toFloat()
        heliState.headingRad += hDiff.coerceIn(-1.45f, 1.45f) * dt
        val targetSpd = if (abs(hDiff) > 0.65f) 0.055f else 0.105f
        heliState.speed += (targetSpd - heliState.speed) * (dt * 2.2f).coerceAtMost(1f)
        heliState.altitude += (1.06f - heliState.altitude) * (dt * 1.2f).coerceAtMost(1f)
    }
    heliState.xNorm = (heliState.xNorm + cos(heliState.headingRad) * heliState.speed * dt).coerceIn(0.05f, 0.95f)
    heliState.yNorm = (heliState.yNorm + sin(heliState.headingRad) * heliState.speed * 0.62f * dt).coerceIn(0.05f, 0.95f)

    // 5) Whitecaps, Clouds & Volcanic Caldera Smoke
    for (wc in whitecaps) {
        wc.life += dt
        wc.xNorm += wc.driftSpeed * sim.waveAmp * dt
        wc.yNorm += wc.driftSpeed * 0.62f * sim.waveAmp * dt
        if (wc.life >= wc.maxLife || wc.xNorm > 1.05f || wc.yNorm > 1.05f) {
            wc.life = 0f; wc.xNorm = Random.nextFloat(); wc.yNorm = Random.nextFloat()
        }
    }
    for (cl in clouds) {
        cl.xNorm += cl.speedX * dt
        cl.yNorm += cl.speedY * dt
        if (cl.xNorm > 1.32f) cl.xNorm = -0.32f
        if (cl.yNorm > 1.25f) cl.yNorm = -0.25f
    }
    if (theater.isVolcanic && Random.nextFloat() < 0.14f && boardW > 50f) {
        val vSpot = (boardW * 0.09f) to (boardH * 0.07f)
        smokePuffs.add(
            SmokePuff3D(
                x = vSpot.first + (Random.nextFloat() - 0.5f) * 10f,
                y = vSpot.second + (Random.nextFloat() - 0.5f) * 10f,
                vx = 18f + Random.nextFloat() * 14f,
                vy = -(16f + Random.nextFloat() * 14f),
                sizePx = 18f + Random.nextFloat() * 16f,
                rotationDeg = Random.nextFloat() * 360f,
                rotSpeed = (Random.nextFloat() - 0.5f) * 28f,
                life = 0.78f
            )
        )
    }
}

private data class StageEnvProfile(
    val windAngleRad: Float,
    val windSpeedMult: Float,
    val weatherStartOffset: Float,
    val weatherCycleSpeed: Float,
    val landmarkCornerOrder: Int,
    val landmarkAngleSeed: Float,
    val vesselKind: Int, // 0=RHIB, 1=Icebreaker, 2=Catamaran, 3=Cargo Freighter
    val fishPodCount: Int,
    val activeDrifters: Int,
    val activeBirds: Int
)

private fun buildStageEnvProfile(stage: Int, theater: NavalTheaterBiome, seed: Long = stage.toLong() * 2654435761L + 9187L): StageEnvProfile {
    val rng = Random(seed)
    val vessel = when (theater.region) {
        BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> if (rng.nextFloat() < 0.78f) 1 else 0
        BiomeRegion.CARIBBEAN_PIRATE, BiomeRegion.ANCIENT_ATLANTIS -> if (rng.nextFloat() < 0.84f) 4 else 2 // Classic Wooden Tall-Ship Schooner!
        BiomeRegion.TROPICAL, BiomeRegion.GREAT_BARRIER_REEF, BiomeRegion.MANGROVE_DELTA -> if (rng.nextFloat() < 0.76f) 2 else 4
        BiomeRegion.MEDITERRANEAN -> if (rng.nextFloat() < 0.55f) 4 else 2
        BiomeRegion.JAPAN_ARCHIPELAGO -> if (rng.nextFloat() < 0.52f) 4 else 3
        BiomeRegion.NORTH_SEA_OILFIELD -> if (rng.nextFloat() < 0.72f) 3 else 0
        BiomeRegion.FJORD, BiomeRegion.ATLANTIC, BiomeRegion.KELP_FOREST -> if (rng.nextFloat() < 0.68f) 3 else 0
        else -> if (rng.nextFloat() < 0.50f) 3 else 0
    }
    return StageEnvProfile(
        windAngleRad = rng.nextFloat() * 0.85f + 0.15f,
        windSpeedMult = 0.78f + rng.nextFloat() * 0.58f,
        weatherStartOffset = (stage % 4) * 0.25f + rng.nextFloat() * 0.18f,
        weatherCycleSpeed = 0.032f + rng.nextFloat() * 0.016f, // Gradual transition every ~22–31s!
        landmarkCornerOrder = rng.nextInt(4),
        landmarkAngleSeed = rng.nextFloat() * 360f,
        vesselKind = vessel,
        fishPodCount = if (theater.region == BiomeRegion.ARCTIC || theater.region == BiomeRegion.ANTARCTIC) 1 else (1 + rng.nextInt(2)),
        activeDrifters = when (theater.region) {
            BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> 5 + rng.nextInt(3)
            BiomeRegion.KELP_FOREST, BiomeRegion.MANGROVE_DELTA -> 5 + rng.nextInt(2)
            BiomeRegion.FJORD -> 4 + rng.nextInt(2)
            else -> 3 + rng.nextInt(2)
        },
        activeBirds = when (theater.region) {
            BiomeRegion.TROPICAL, BiomeRegion.MANGROVE_DELTA, BiomeRegion.CARIBBEAN_PIRATE, BiomeRegion.GREAT_BARRIER_REEF -> 5
            BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> 2
            BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> 3 + rng.nextInt(2)
            else -> 4 + rng.nextInt(2)
        }
    )
}

private class HeliPatrolState(
    var xNorm: Float = 0.84f,
    var yNorm: Float = 0.24f,
    var headingRad: Float = 2.2f,
    var speed: Float = 0.095f,
    var wpIndex: Int = 0,
    var loiterSec: Float = 0f,
    var downwashAccum: Float = 0f,
    var altitude: Float = 1.0f
)

private class FractalLightningBolt(
    val segments: List<Pair<Offset, Offset>>,
    val widths: List<Float>,
    var life: Float = 1.0f
)

private class NavalWakeRing(
    val gx: Float,
    val gy: Float,
    var progress: Float = 0f,
    val maxRadCells: Float = 0.62f
)

private class NavalCellLockAnim(
    val c: Int,
    val r: Int,
    val color: Color,
    var progress: Float = 0f
)

private class NavalSim60Fps(initialTilt: Float) {
    var timeSec: Float = 0f
    var smoothTilt: Float = initialTilt
    var radarSweepDeg: Float = 0f
    var wakeSpawnAccum: Float = 0f
    var blastLightFlash: Float = 0f
    var blastLightGx: Float = 3.5f
    var blastLightGy: Float = 3.5f
    var enemyTracerFlash: Float = 0f
    var lightningFlash: Float = 0f
    var nextLightningSec: Float = 3.8f
    var activeLightning: FractalLightningBolt? = null
    var satelliteSweep: SatelliteSweepBeam? = null
    var camShakeMag: Float = 0f
    var camShakeX: Float = 0f
    var camShakeY: Float = 0f
    var camZoomPunch: Float = 0f
    var cannonRecoilSec: Float = 0f
    var reticleFade: Float = 0f
    var fishXNorm: Float = 0.72f
    var fishYNorm: Float = 0.22f
    var fishHeadingRad: Float = 2.6f
    var fish2XNorm: Float = 0.24f
    var fish2YNorm: Float = 0.78f
    var fish2HeadingRad: Float = 0.4f

    // Smooth Gradual Dynamic Weather State (interpolated 60 FPS — never snaps!)
    var weatherPhase: Float = 0f
    var skyTop: Color = NavalSeaAtmosphere.DAYLIGHT.skyTop
    var skyBot: Color = NavalSeaAtmosphere.DAYLIGHT.skyBot
    var oceanOverlay: Color = NavalSeaAtmosphere.DAYLIGHT.oceanOverlay
    var oceanOverlayAlpha: Float = NavalSeaAtmosphere.DAYLIGHT.oceanOverlayAlpha
    var glintColor: Color = NavalSeaAtmosphere.DAYLIGHT.glintColor
    var waveAmp: Float = 1.0f
    var rainAmt: Float = 0f
    var snowAmt: Float = 0f
    var fogAmt: Float = 0f
    var auroraAmt: Float = 0f
    var nightAmt: Float = 0f
    var stormAmt: Float = 0f
    var sunAmt: Float = 1.0f
    var emberAmt: Float = 0f
    var lastTintKey: Int = -1
    var cachedAtmoFilter: PorterDuffColorFilter? = null
    var atlasFadeAlpha: Float = 0f
}

/**
 * Aspect-Perfect Symmetrical Naval Projection — centered cleanly inside the dedicated Ocean Canvas
 * (now that the Bottom Tactical Dock sits in its own non-overlapping Column slot below!).
 */
private object Battleship3DProjection {
    fun gridSpan(boardW: Float, boardH: Float): Float =
        min(boardW * 0.88f, boardH * 0.80f).coerceAtLeast(100f)

    fun project(
        gx: Float,
        gy: Float,
        gz: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float
    ): Offset {
        val nf = n.coerceAtLeast(1).toFloat()
        val u = (gx / nf) - 0.5f
        val v = (gy / nf) - 0.5f
        val span = gridSpan(boardW, boardH)
        val persp = (1.0f + v * tilt).coerceAtLeast(0.55f)
        val cx = boardW * 0.50f
        val cy = boardH * 0.50f
        val sx = cx + u * span * persp
        val sy = cy + v * span * (1.0f - tilt * 0.22f) - gz * (span * 0.16f) * persp
        return Offset(sx, sy)
    }

    fun unprojectToGrid(
        sx: Float,
        sy: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float
    ): Pair<Float, Float> {
        val span = gridSpan(boardW, boardH)
        val cx = boardW * 0.50f
        val cy = boardH * 0.50f
        val v = (sy - cy) / (span * (1.0f - tilt * 0.22f)).coerceAtLeast(1f)
        val persp = (1.0f + v * tilt).coerceAtLeast(0.55f)
        val u = (sx - cx) / (span * persp).coerceAtLeast(1f)
        val nf = n.toFloat()
        return ((u + 0.5f) * nf) to ((v + 0.5f) * nf)
    }
}

private object BattleshipGenerator {
    fun gridSizeForStage(stage: Int): Int = when {
        stage <= 4 -> 7
        stage <= 14 -> 8
        else -> 9
    }

    private data class Spec(val cls: WarshipClass, val he: String, val en: String, val len: Int)

    private fun fleetSpecForStage(stage: Int): List<Spec> = when {
        stage <= 4 -> listOf(
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 4),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.CORVETTE, "ספינת סיור", "Patrol Boat", 2)
        )
        stage <= 9 -> listOf(
            Spec(WarshipClass.CARRIER, "נושאת מטוסים", "Carrier", 4),
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 3),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.CORVETTE, "ספינת סיור", "Patrol Boat", 2)
        )
        stage <= 14 -> listOf(
            Spec(WarshipClass.CARRIER, "נושאת מטוסים", "Carrier", 4),
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 3),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.GUNBOAT, "סירת תקיפה", "Gunboat", 1),
            Spec(WarshipClass.GUNBOAT, "סירת יירוט", "Interceptor", 1)
        )
        else -> listOf(
            Spec(WarshipClass.CARRIER, "נושאת מטוסים", "Carrier", 5),
            Spec(WarshipClass.BATTLESHIP, "אוניית קרב", "Battleship", 4),
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 3),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.GUNBOAT, "סירת תקיפה", "Gunboat", 1),
            Spec(WarshipClass.GUNBOAT, "סירת יירוט", "Interceptor", 1)
        )
    }

    fun placeFleet(stage: Int, seed: Long): List<NavalShip> {
        val gridSize = gridSizeForStage(stage)
        val specs = fleetSpecForStage(stage)
        val rng = Random(seed)

        for (restart in 0 until 20) {
            val occupied = Array(gridSize) { BooleanArray(gridSize) }
            val ships = mutableListOf<NavalShip>()
            var allPlaced = true

            for ((idx, spec) in specs.withIndex()) {
                var placed = false
                for (attempt in 0 until 180) {
                    val horiz = rng.nextBoolean()
                    val c0 = rng.nextInt(if (horiz) gridSize - spec.len + 1 else gridSize)
                    val r0 = rng.nextInt(if (horiz) gridSize else gridSize - spec.len + 1)
                    val cells = List(spec.len) { k -> if (horiz) (c0 + k) to r0 else c0 to (r0 + k) }
                    var ok = true
                    for ((c, r) in cells) {
                        for (dr in -1..1) for (dc in -1..1) {
                            val nr = r + dr; val nc = c + dc
                            if (nr in 0 until gridSize && nc in 0 until gridSize && occupied[nr][nc]) { ok = false; break }
                        }
                        if (!ok) break
                    }
                    if (ok) {
                        for ((c, r) in cells) occupied[r][c] = true
                        ships.add(NavalShip(idx, spec.cls, spec.he, spec.en, spec.len, cells, horiz))
                        placed = true
                        break
                    }
                }
                if (!placed) { allPlaced = false; break }
            }
            if (allPlaced) return ships
        }
        val fallback = mutableListOf<NavalShip>()
        specs.forEachIndexed { idx, spec ->
            val r = (idx * 2).coerceAtMost(gridSize - 1)
            fallback.add(NavalShip(idx, spec.cls, spec.he, spec.en, spec.len, List(spec.len) { k -> k to r }, true))
        }
        return fallback
    }

    fun placeSeaFeatures(stage: Int, gridSize: Int, enemyShips: List<NavalShip>, seed: Long): List<GridSeaFeature> {
        val rng = Random(seed)
        val occupied = Array(gridSize) { BooleanArray(gridSize) }
        for (s in enemyShips) for ((c, r) in s.cells) occupied[r][c] = true

        val free = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until gridSize) for (c in 0 until gridSize) if (!occupied[r][c]) free.add(c to r)
        free.shuffle(rng)

        val out = mutableListOf<GridSeaFeature>()
        val mineCount = if (stage >= 30) (2 + (stage % 2)).coerceAtMost(free.size) else 0
        val crateCount = if (stage >= 55) 1.coerceAtMost((free.size - mineCount).coerceAtLeast(0)) else 0
        var idx = 0
        repeat(mineCount) {
            val (c, r) = free[idx++]
            out.add(GridSeaFeature(c, r, kind = 0, revealedBySonar = false, turnsLeft = 99))
        }
        repeat(crateCount) {
            val (c, r) = free[idx++]
            out.add(GridSeaFeature(c, r, kind = 1, revealedBySonar = true, turnsLeft = 7))
        }
        return out
    }

    data class EnemyTacticalDecision(
        val weapon: String, // "CANNON", "SONAR", "TORPEDO", "SALVO", "JETS", "SATELLITE"
        val targets: List<Pair<Int, Int>>,
        val focusCol: Int = 0,
        val focusRow: Int = 0
    )

    /**
     * 100% FAIR ADVANCED ADMIRAL NAVAL AI (ZERO CHEATING!):
     * Never peeks at hidden playerShips! Uses ONLY observable combat intel:
     * 1. `playerHits` (0=unknown, 1=miss/cleared, 2=hit, 3=locked by Enemy Sonar/Satellite)
     * 2. Sunk ship cells + their 8-way exclusion halo (ships legally cannot touch!)
     * 3. Exact Conditional Bayesian Probability Heatmap over all legal placements of remaining unsunk ships
     * 4. Parallel-ship disambiguation + adaptive shortest-ship parity + tactical smart-weapon commander!
     */
    fun planAdvancedEnemyTurn(
        gridSize: Int,
        playerHits: Array<IntArray>,
        sunkShipCells: Set<Pair<Int, Int>>,
        remainingShipLengths: List<Int>,
        stage: Int,
        turnIndex: Int,
        baseShotCount: Int,
        sonarLeft: Int,
        torpedoLeft: Int,
        salvoLeft: Int,
        jetsLeft: Int,
        satLeft: Int,
        specialReady: Boolean
    ): EnemyTacticalDecision {
        // Fair rule deduction: ships never touch orthogonally or diagonally, so the 8-way halo around every sunk ship is guaranteed empty water!
        val forbidden = HashSet<Pair<Int, Int>>()
        for (r in 0 until gridSize) for (c in 0 until gridSize) {
            if (playerHits[r][c] == 1) forbidden.add(c to r)
        }
        for ((sc, sr) in sunkShipCells) {
            for (dr in -1..1) for (dc in -1..1) {
                val nc = sc + dc; val nr = sr + dr
                if (nc in 0 until gridSize && nr in 0 until gridSize) forbidden.add(nc to nr)
            }
        }

        val activeHits = mutableListOf<Pair<Int, Int>>()
        val lockedIntel = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until gridSize) for (c in 0 until gridSize) {
            if (playerHits[r][c] == 2 && !sunkShipCells.contains(c to r)) activeHits.add(c to r)
            else if (playerHits[r][c] == 3) lockedIntel.add(c to r)
        }

        fun isTargetable(c: Int, r: Int, excluded: Set<Pair<Int, Int>> = emptySet()): Boolean {
            if (c !in 0 until gridSize || r !in 0 until gridSize) return false
            val st = playerHits[r][c]
            return (st == 0 || st == 3) && !excluded.contains(c to r)
        }

        // Exact Conditional Bayesian Heatmap (weighs placements intersecting active unsunk hits & sonar locks heavily!)
        val heat = Array(gridSize) { IntArray(gridSize) }
        val lengths = remainingShipLengths.ifEmpty { listOf(1) }
        val minRemainingLen = lengths.minOrNull()?.coerceAtLeast(1) ?: 1

        for (len in lengths) {
            // Horizontal legal placements (for 1-cell Gunboats, count once without vertical double-count!)
            for (r in 0 until gridSize) for (c0 in 0..(gridSize - len)) {
                var valid = true
                var hitOverlap = 0
                var lockOverlap = 0
                for (k in 0 until len) {
                    val cell = (c0 + k) to r
                    if (forbidden.contains(cell)) { valid = false; break }
                    val st = playerHits[r][c0 + k]
                    if (st == 2) hitOverlap++
                    else if (st == 3) lockOverlap++
                }
                if (valid) {
                    val weight = 1 + hitOverlap * 18 + lockOverlap * 24
                    for (k in 0 until len) {
                        val c = c0 + k
                        if (isTargetable(c, r)) heat[r][c] += weight
                    }
                }
            }
            if (len <= 1) continue
            // Vertical legal placements
            for (c in 0 until gridSize) for (r0 in 0..(gridSize - len)) {
                var valid = true
                var hitOverlap = 0
                var lockOverlap = 0
                for (k in 0 until len) {
                    val cell = c to (r0 + k)
                    if (forbidden.contains(cell)) { valid = false; break }
                    val st = playerHits[r0 + k][c]
                    if (st == 2) hitOverlap++
                    else if (st == 3) lockOverlap++
                }
                if (valid) {
                    val weight = 1 + hitOverlap * 18 + lockOverlap * 24
                    for (k in 0 until len) {
                        val r = r0 + k
                        if (isTargetable(c, r)) heat[r][c] += weight
                    }
                }
            }
        }

        // Add adaptive parity & locked-intel priority
        for (r in 0 until gridSize) for (c in 0 until gridSize) {
            if (!isTargetable(c, r)) continue
            if (forbidden.contains(c to r)) {
                heat[r][c] = 0
            } else {
                if (playerHits[r][c] == 3) heat[r][c] += 220
                if (activeHits.isEmpty() && minRemainingLen >= 2 && (c + r) % minRemainingLen == 0) heat[r][c] += 4
            }
        }

        // TACTICAL SMART WEAPON SELECTION (Unlocks gradually for Enemy starting at Stage 60+!)
        if (specialReady && stage >= 60 && turnIndex >= 2) {
            val weaponChance = (0.36f + min(0.32f, (stage - 60) * 0.025f)).coerceIn(0.36f, 0.68f)
            if (Random.nextFloat() < weaponChance) {
                // 1. Orbital Satellite (Hunt mode recon — locks 1-2 cells for next turns!)
                if (satLeft > 0 && activeHits.isEmpty() && lockedIntel.isEmpty() && turnIndex >= 3) {
                    return EnemyTacticalDecision("SATELLITE", emptyList())
                }
                // 2. Enemy Sonar 3x3 (Hunt mode recon on highest-density unexplored 3x3 sector!)
                if (sonarLeft > 0 && activeHits.isEmpty() && lockedIntel.isEmpty()) {
                    var bestC = gridSize / 2; var bestR = gridSize / 2; var bestSum = -1
                    for (r in 1 until gridSize - 1) for (c in 1 until gridSize - 1) {
                        var sum = 0; var unknowns = 0
                        for (dr in -1..1) for (dc in -1..1) {
                            if (playerHits[r + dr][c + dc] == 0 && !forbidden.contains((c + dc) to (r + dr))) {
                                sum += heat[r + dr][c + dc] + 1
                                unknowns++
                            }
                        }
                        if (unknowns >= 4 && sum > bestSum) { bestSum = sum; bestC = c; bestR = r }
                    }
                    if (bestSum > 0) return EnemyTacticalDecision("SONAR", listOf(bestC to bestR), bestC, bestR)
                }
                // 3. Enemy Twin Fighter Jets (4-cell airstrike along highest-value row or horizontal active hit!)
                if (jetsLeft > 0) {
                    val hasHorizHit = activeHits.any { (hc, hr) -> activeHits.any { (oc, or) -> or == hr && abs(oc - hc) == 1 } }
                    var bestRow = -1; var bestRowScore = 0
                    for (r in 0 until gridSize) {
                        val rowTargets = (0 until gridSize).filter { c -> isTargetable(c, r) && !forbidden.contains(c to r) }
                        if (rowTargets.size >= 2) {
                            val sc = rowTargets.sumOf { c -> heat[r][c] } + (if (hasHorizHit && activeHits.any { it.second == r }) 80 else 0)
                            if (sc > bestRowScore) { bestRowScore = sc; bestRow = r }
                        }
                    }
                    if (bestRow >= 0) {
                        val dropCols = (0 until gridSize)
                            .filter { c -> isTargetable(c, bestRow) && !forbidden.contains(c to bestRow) }
                            .sortedByDescending { c -> heat[bestRow][c] }
                            .take(4)
                            .sortedDescending() // Right-to-left drop order for enemy jets!
                        if (dropCols.size >= 2) {
                            return EnemyTacticalDecision("JETS", dropCols.map { it to bestRow }, dropCols.first(), bestRow)
                        }
                    }
                }
                // 4. Enemy Salvo (5-rocket cross centered on active hit cluster or peak hotspot!)
                if (salvoLeft > 0) {
                    var bestC = -1; var bestR = -1; var bestCross = 0
                    for (r in 0 until gridSize) for (c in 0 until gridSize) {
                        val cross = listOf(c to r, (c - 1) to r, (c + 1) to r, c to (r - 1), c to (r + 1))
                            .filter { (tc, tr) -> isTargetable(tc, tr) && !forbidden.contains(tc to tr) }
                        if (cross.size >= 3) {
                            val sc = cross.sumOf { (tc, tr) -> heat[tr][tc] } + (if (activeHits.contains(c to r)) 90 else 0)
                            if (sc > bestCross) { bestCross = sc; bestC = c; bestR = r }
                        }
                    }
                    if (bestC >= 0) {
                        val targets = listOf(bestC to bestR, (bestC - 1) to bestR, (bestC + 1) to bestR, bestC to (bestR - 1), bestC to (bestR + 1))
                            .filter { (tc, tr) -> isTargetable(tc, tr) && !forbidden.contains(tc to tr) }
                        if (targets.size >= 3) {
                            return EnemyTacticalDecision("SALVO", targets, bestC, bestR)
                        }
                    }
                }
                // 5. Enemy Underwater Torpedo (launches down the highest-density column or vertical hit column!)
                if (torpedoLeft > 0) {
                    val hasVertHit = activeHits.any { (hc, hr) -> activeHits.any { (oc, or) -> oc == hc && abs(or - hr) == 1 } }
                    var bestCol = -1; var bestColScore = 0
                    for (c in 0 until gridSize) {
                        val colOpen = (0 until gridSize).filter { r -> isTargetable(c, r) && !forbidden.contains(c to r) }
                        if (colOpen.size >= 2) {
                            val sc = colOpen.sumOf { r -> heat[r][c] } + (if (hasVertHit && activeHits.any { it.first == c }) 80 else 0)
                            if (sc > bestColScore) { bestColScore = sc; bestCol = c }
                        }
                    }
                    if (bestCol >= 0) {
                        return EnemyTacticalDecision("TORPEDO", emptyList(), bestCol, 0)
                    }
                }
            }
        }

        // STANDARD / PRECISION ARTILLERY TARGET SELECTION
        val chosen = mutableListOf<Pair<Int, Int>>()
        val pickedSet = HashSet<Pair<Int, Int>>()
        val optimalProb = (0.72f + min(0.26f, (stage - 1) * 0.032f)).coerceIn(0.72f, 0.98f)

        repeat(baseShotCount) {
            var nextTarget: Pair<Int, Int>? = null

            // Priority 1: Enemy Sonar / Satellite Locked Intel Cells!
            val availLocked = lockedIntel.filter { !pickedSet.contains(it) }
            if (availLocked.isNotEmpty()) {
                nextTarget = availLocked.maxByOrNull { (c, r) -> heat[r][c] }
            }

            // Priority 2: Axis-Lock Target Mode + Parallel-Ship Disambiguation!
            if (nextTarget == null && activeHits.isNotEmpty() && Random.nextFloat() < optimalProb) {
                val axisTargets = mutableListOf<Pair<Int, Int>>()
                val orthoTargets = mutableListOf<Pair<Int, Int>>()
                for ((hc, hr) in activeHits) {
                    val hasH = activeHits.any { (oc, or) -> or == hr && abs(oc - hc) == 1 }
                    val hasV = activeHits.any { (oc, or) -> oc == hc && abs(or - hr) == 1 }
                    if (hasH) {
                        if (isTargetable(hc - 1, hr, pickedSet) && !forbidden.contains((hc - 1) to hr)) axisTargets.add((hc - 1) to hr)
                        if (isTargetable(hc + 1, hr, pickedSet) && !forbidden.contains((hc + 1) to hr)) axisTargets.add((hc + 1) to hr)
                    }
                    if (hasV) {
                        if (isTargetable(hc, hr - 1, pickedSet) && !forbidden.contains(hc to (hr - 1))) axisTargets.add(hc to (hr - 1))
                        if (isTargetable(hc, hr + 1, pickedSet) && !forbidden.contains(hc to (hr + 1))) axisTargets.add(hc to (hr + 1))
                    }
                    for ((dc, dr) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                        val nc = hc + dc; val nr = hr + dr
                        if (isTargetable(nc, nr, pickedSet) && !forbidden.contains(nc to nr)) orthoTargets.add(nc to nr)
                    }
                }
                val pool = if (axisTargets.isNotEmpty()) axisTargets else orthoTargets
                if (pool.isNotEmpty()) {
                    nextTarget = pool.maxByOrNull { (c, r) -> heat[r][c] }
                }
            }

            // Priority 3: Exact Bayesian Probability Heatmap Peak!
            if (nextTarget == null) {
                val candidates = mutableListOf<Triple<Int, Int, Int>>()
                var maxScore = -1
                for (r in 0 until gridSize) for (c in 0 until gridSize) {
                    if (isTargetable(c, r, pickedSet)) {
                        val sc = heat[r][c]
                        if (sc > maxScore) maxScore = sc
                        candidates.add(Triple(c, r, sc))
                    }
                }
                if (candidates.isNotEmpty()) {
                    val useSmart = (Random.nextFloat() < optimalProb)
                    val threshold = if (stage >= 6) (maxScore * 0.94f).toInt() else (maxScore * 0.85f).toInt()
                    val bestBand = if (useSmart && maxScore > 0) {
                        candidates.filter { it.third >= threshold }.ifEmpty { candidates }
                    } else {
                        candidates.filter { !forbidden.contains(it.first to it.second) }.ifEmpty { candidates }
                    }
                    val pick = bestBand[Random.nextInt(bestBand.size)]
                    nextTarget = pick.first to pick.second
                }
            }

            if (nextTarget != null) {
                pickedSet.add(nextTarget)
                chosen.add(nextTarget)
            }
        }
        return EnemyTacticalDecision("CANNON", chosen)
    }

    fun tryRotateShip(ships: List<NavalShip>, shipId: Int, gridSize: Int): List<NavalShip>? {
        val target = ships.firstOrNull { it.id == shipId } ?: return null
        if (target.length <= 1) {
            return ships.map { if (it.id == shipId) it.copy(horizontal = !it.horizontal) else it }
        }
        val others = ships.filter { it.id != shipId }
        val occupied = Array(gridSize) { BooleanArray(gridSize) }
        for (s in others) for ((c, r) in s.cells) occupied[r][c] = true

        val newHoriz = !target.horizontal
        val anchorC = target.cells.first().first
        val anchorR = target.cells.first().second
        val offsets = listOf(0 to 0, -1 to 0, 0 to -1, 1 to 0, 0 to 1, -2 to 0, 0 to -2)
        for ((oc, or) in offsets) {
            val c0 = (anchorC + oc).coerceIn(0, if (newHoriz) gridSize - target.length else gridSize - 1)
            val r0 = (anchorR + or).coerceIn(0, if (newHoriz) gridSize - 1 else gridSize - target.length)
            val newCells = List(target.length) { k -> if (newHoriz) (c0 + k) to r0 else c0 to (r0 + k) }
            var ok = true
            for ((c, r) in newCells) {
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = r + dr; val nc = c + dc
                    if (nr in 0 until gridSize && nc in 0 until gridSize && occupied[nr][nc]) { ok = false; break }
                }
                if (!ok) break
            }
            if (ok) return ships.map { if (it.id == shipId) it.copy(cells = newCells, horizontal = newHoriz) else it }
        }
        return null
    }
}

private fun generateFractalLightning(w: Float, h: Float): FractalLightningBolt {
    val segs = mutableListOf<Pair<Offset, Offset>>()
    val widths = mutableListOf<Float>()
    var curX = w * (0.18f + Random.nextFloat() * 0.64f)
    var curY = 0f
    val steps = 8
    val endY = h * (0.42f + Random.nextFloat() * 0.25f)
    for (i in 1..steps) {
        val nxtX = (curX + (Random.nextFloat() - 0.5f) * w * 0.14f).coerceIn(w * 0.08f, w * 0.92f)
        val nxtY = endY * (i.toFloat() / steps)
        segs.add(Offset(curX, curY) to Offset(nxtX, nxtY))
        widths.add(3.6f - i * 0.24f)
        if (i in 2..6 && Random.nextFloat() < 0.68f) {
            var bx = nxtX; var by = nxtY
            val dir = if (Random.nextBoolean()) 1f else -1f
            repeat(3) { bStep ->
                val nbx = bx + dir * (14f + Random.nextFloat() * 28f)
                val nby = by + (18f + Random.nextFloat() * 34f)
                segs.add(Offset(bx, by) to Offset(nbx, nby))
                widths.add((1.9f - bStep * 0.45f).coerceAtLeast(0.7f))
                bx = nbx; by = nby
            }
        }
        curX = nxtX; curY = nxtY
    }
    return FractalLightningBolt(segs, widths, life = 1.0f)
}

/**
 * Non-@Composable State Holder & 60 FPS Game Engine for Naval Battleship HD.
 * Extracting ALL combat logic, enemy AI, simulation stepping, and Canvas rendering out of
 * @Composable cuts Compose Compiler IR memory usage by ~90% and eliminates OOM builds!
 */
private enum class NavalRadioCategory {
    HIT_STANDARD,
    HIT_STREAK,
    TARGET_SUNK,
    LAUNCH_CANNON,
    WEAPON_TORPEDO,
    WEAPON_JETS,
    WEAPON_SALVO,
    WEAPON_RECON,
    MISS_SPLASH,
    ENEMY_ALERT,
    PLAYER_SHIP_HIT,
    PLAYER_SHIP_SUNK,
    SPECIAL_MINE,
    SPECIAL_CRATE,
    BATTLE_START,
    AMBIENT_CHATTER
}

/**
 * V28 Raw Human & Panicked Battlefield Naval Radio Conversations Engine (76 Distinct Clips!)
 * - Authentic human dialogue: stutters, slang, natural interruptions, frantic shouting under fire
 * - True multi-track overlap mixer (negative gapMs = speakers cutting over each other on VHF!)
 * - Scene-matched live background chaos INSIDE the radio mic:
 *     0 = Bridge/Sea wind | 1 = Fighter Jet Cockpit | 2 = Sonar Room | 3 = Wailing Panic Alarm + Fire + Blasts | 4 = Sinking Ship Chaos
 * - Dedicated Male + Female crew casting + adrenaline vocal stress (hard carbon-mic shout overdrive,
 *   shouting formant boost, vocal tremor, mid-word static cutoffs & RF dropouts)
 * - 7 seamless looping biome/weather ambience beds + 38 layered wildlife, ocean & warship SFX!
 */
private class NavalAudioAtmosphereEngine(private val appCtx: Context) {
    @Volatile private var prepared = false
    @Volatile private var released = false
    @Volatile private var enabled = true

    private var soundPool: SoundPool? = null
    private val sfxIds = ConcurrentHashMap<String, Int>()
    private val pendingLoads = ConcurrentHashMap<Int, String>()
    private var oceanPlayer: MediaPlayer? = null
    private var weatherPlayer: MediaPlayer? = null
    private var activeWeatherAsset: String = ""
    private var lastOceanVol = -1f
    private var lastWeatherVol = -1f

    // Dedicated Half-Duplex VHF Radio Channel
    private var radioPlayer: MediaPlayer? = null
    private val radioPlayExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var radioBusy = false
    @Volatile private var radioCurrentPriority = 0
    @Volatile private var radioStartedMs = 0L

    private var tts: TextToSpeech? = null
    private val dspExecutor = Executors.newSingleThreadExecutor()
    private val radioCacheDir: File by lazy {
        runCatching { File(appCtx.cacheDir, "naval_radio_v23").deleteRecursively() }
        runCatching { File(appCtx.cacheDir, "naval_radio_v24").deleteRecursively() }
        runCatching { File(appCtx.cacheDir, "naval_radio_v25").deleteRecursively() }
        runCatching { File(appCtx.cacheDir, "naval_radio_v26").deleteRecursively() }
        runCatching { File(appCtx.cacheDir, "naval_radio_v27").deleteRecursively() }
        File(appCtx.cacheDir, "naval_radio_v28").apply { mkdirs() }
    }

    private val readyAssetMp3s = ConcurrentHashMap<String, String>()
    private val readyCachedWavs = ConcurrentHashMap<String, File>()
    private val recentHistory = ConcurrentHashMap<NavalRadioCategory, ArrayDeque<String>>()

    private var lastRadioMs = 0L
    private var lastEnvMs = 0L
    private var lastAtmoMs = 0L
    private var lastSplashMs = 0L
    private val recentEnvClips = ArrayDeque<String>()

    private data class RadioTurn(
        val isMale: Boolean,
        val roleSlot: Int,        // Male: 0=Commander, 1=Weapons, 2=Pilot, 3=Bridge; Female: 0=CIC, 1=Sonar
        val speechRate: Float,
        val panicLevel: Float,    // 0.10 (calm banter) .. 1.00 (raw Mayday screaming!)
        val gapMs: Int,           // < 0 = real overlapping talk-over / interruption!
        val cutoffAbrupt: Boolean,
        val spokenText: String
    )

    private data class RadioConversationSpec(
        val clipId: String,
        val category: NavalRadioCategory,
        val synthPriority: Int,
        val sceneBg: Int = 0, // 0=Bridge, 1=Cockpit, 2=Sonar, 3=PanicAlarm, 4=SinkingChaos
        val withRogerBeep: Boolean = true,
        val turns: List<RadioTurn>
    )

    // All 75 V28 raw human & panicked conversations (1:1 synced with scripts/build_naval_radio_voices.py!)
    private val conversationSpecs = listOf(
        RadioConversationSpec("radio_hit_01", NavalRadioCategory.HIT_STANDARD, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.16f, 0.35f, 0, false, "Oh! Direct hit! Yeah, right in their side— smoke's pouring out!"),
            RadioTurn(false, 0, 1.14f, 0.25f, -80, false, "Nice! Hold that bearing, hit 'em again before they turn!")
        )),
        RadioConversationSpec("radio_hit_02", NavalRadioCategory.HIT_STANDARD, 1, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.18f, 0.40f, 0, false, "Whoa, boom! Right through the deck— got secondary blasts down there!"),
            RadioTurn(true, 0, 1.1f, 0.20f, -40, false, "Haha, good shot! Reload, keep pouring it on!")
        )),
        RadioConversationSpec("radio_hit_03", NavalRadioCategory.HIT_STANDARD, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.15f, 0.30f, 0, false, "Got 'em! Solid hit— their whole bridge is lighting up!")
        )),
        RadioConversationSpec("radio_hit_04", NavalRadioCategory.HIT_STANDARD, 3, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 0, 1.13f, 0.25f, 0, false, "Yeah, radar confirms hull breach on that grid— they're definitely hurting!"),
            RadioTurn(true, 1, 1.15f, 0.25f, -60, false, "Copy that, next round's already loaded!")
        )),
        RadioConversationSpec("radio_hit_05", NavalRadioCategory.HIT_STANDARD, 4, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.12f, 0.20f, 0, false, "Right on the money! Stay locked right there, don't lose 'em!")
        )),
        RadioConversationSpec("radio_hit_06", NavalRadioCategory.HIT_STANDARD, 5, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.11f, 0.25f, 0, false, "Uh, Commander— I've got fire and debris off their port bow!"),
            RadioTurn(true, 0, 1.12f, 0.25f, -50, false, "Good! Don't give 'em a second to breathe!")
        )),
        RadioConversationSpec("radio_hit_07", NavalRadioCategory.HIT_STANDARD, 6, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.16f, 0.35f, 0, false, "Target nailed! Sparks and black smoke all across their deck!")
        )),
        RadioConversationSpec("radio_streak_01", NavalRadioCategory.HIT_STREAK, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.18f, 0.45f, 0, false, "Yes! Another direct hit— we're chewing right through their armor!"),
            RadioTurn(true, 0, 1.14f, 0.35f, -90, false, "That's what I'm talking about! Keep the pressure on, don't let up!")
        )),
        RadioConversationSpec("radio_streak_02", NavalRadioCategory.HIT_STREAK, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 0, 1.16f, 0.35f, 0, false, "Back-to-back hits! Their damage control can't keep up—"),
            RadioTurn(true, 1, 1.18f, 0.40f, -100, false, "Walking fire right down their keel, watch this!")
        )),
        RadioConversationSpec("radio_streak_03", NavalRadioCategory.HIT_STREAK, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.14f, 0.35f, 0, false, "Three in a row, sir! Their whole midsection's an inferno!"),
            RadioTurn(true, 0, 1.15f, 0.40f, -70, false, "Finish her! All batteries stay hot!")
        )),
        RadioConversationSpec("radio_streak_04", NavalRadioCategory.HIT_STREAK, 3, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.18f, 0.45f, 0, false, "Dead center again! Nowhere to run now, boys!")
        )),
        RadioConversationSpec("radio_streak_05", NavalRadioCategory.HIT_STREAK, 4, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.17f, 0.40f, 0, false, "Man, unbelievable shooting down there! Every shell's finding steel!"),
            RadioTurn(false, 0, 1.12f, 0.25f, 30, false, "Heh, copy that Spotter— locking the next grid now!")
        )),
        RadioConversationSpec("radio_streak_06", NavalRadioCategory.HIT_STREAK, 5, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.15f, 0.35f, 0, false, "Hammering 'em nonstop! Push the advantage, finish that fleet!")
        )),
        RadioConversationSpec("radio_sunk_01", NavalRadioCategory.TARGET_SUNK, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.18f, 0.45f, 0, false, "Whoa— she's breaking in half! Enemy warship's going under!"),
            RadioTurn(false, 0, 1.14f, 0.30f, -80, false, "Confirmed! Contact just vanished off surface radar— target destroyed!"),
            RadioTurn(true, 0, 1.12f, 0.25f, -40, false, "Scratch one hostile! Shift fire, find the next bogey!")
        )),
        RadioConversationSpec("radio_sunk_02", NavalRadioCategory.TARGET_SUNK, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.15f, 0.40f, 0, false, "Huge magazine blast! She just rolled over and went under!"),
            RadioTurn(true, 0, 1.1f, 0.25f, 30, false, "Roger, mark her sunk. Stay sharp on the horizon!")
        )),
        RadioConversationSpec("radio_sunk_03", NavalRadioCategory.TARGET_SUNK, 2, sceneBg = 2, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 1, 1.14f, 0.35f, 0, false, "Wait— got a loud hull collapse on hydrophones! Yeah, enemy sub's gone!"),
            RadioTurn(true, 0, 1.12f, 0.25f, -50, false, "Awesome work, Sonar! Clear that sector!")
        )),
        RadioConversationSpec("radio_sunk_04", NavalRadioCategory.TARGET_SUNK, 3, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.19f, 0.45f, 0, false, "Capital ship's going down! Oil slick and wreckage everywhere down here!"),
            RadioTurn(true, 1, 1.15f, 0.35f, -90, false, "Yeah! That's gonna leave a dent in their fleet!")
        )),
        RadioConversationSpec("radio_sunk_05", NavalRadioCategory.TARGET_SUNK, 4, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.14f, 0.35f, 0, false, "Target eliminated! Send the rest of 'em to the bottom!")
        )),
        RadioConversationSpec("radio_sunk_06", NavalRadioCategory.TARGET_SUNK, 5, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.18f, 0.45f, 0, false, "Kill shot! Look at her tilt— she's sinking fast!"),
            RadioTurn(false, 0, 1.12f, 0.25f, -50, false, "Copy, updating the plot— one less threat out there!")
        )),
        RadioConversationSpec("radio_sunk_07", NavalRadioCategory.TARGET_SUNK, 6, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.1f, 0.25f, 0, false, "Nothing left but foam out there, Commander. She's history."),
            RadioTurn(true, 0, 1.1f, 0.20f, 80, false, "Good. Don't relax yet, they still have hulls out there.")
        )),
        RadioConversationSpec("radio_launch_01", NavalRadioCategory.LAUNCH_CANNON, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.12f, 0.20f, 0, false, "Weapons, solution's good— let 'em have it!"),
            RadioTurn(true, 1, 1.14f, 0.25f, -40, false, "Copy, bird away!")
        )),
        RadioConversationSpec("radio_launch_02", NavalRadioCategory.LAUNCH_CANNON, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.13f, 0.25f, 0, false, "Shot out! Missile's up and tracking!")
        )),
        RadioConversationSpec("radio_launch_03", NavalRadioCategory.LAUNCH_CANNON, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 0, 1.11f, 0.20f, 0, false, "Grid locked— you're cleared hot, Weapons."),
            RadioTurn(true, 1, 1.14f, 0.25f, 20, false, "Roger that, firing now!")
        )),
        RadioConversationSpec("radio_launch_04", NavalRadioCategory.LAUNCH_CANNON, 3, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.12f, 0.25f, 0, false, "Main battery, fire! Splash in three... two...")
        )),
        RadioConversationSpec("radio_launch_05", NavalRadioCategory.LAUNCH_CANNON, 4, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.14f, 0.25f, 0, false, "V L S hot! Cruise missile away!")
        )),
        RadioConversationSpec("radio_torp_01", NavalRadioCategory.WEAPON_TORPEDO, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.13f, 0.25f, 0, false, "Flood tube one and shoot— sweep that whole lane!"),
            RadioTurn(true, 1, 1.15f, 0.30f, -50, false, "Torpedo in the water! Running hot and straight!")
        )),
        RadioConversationSpec("radio_torp_02", NavalRadioCategory.WEAPON_TORPEDO, 1, sceneBg = 2, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.13f, 0.25f, 0, false, "Fish away, seeker's live!"),
            RadioTurn(false, 1, 1.1f, 0.20f, 40, false, "Got her on hydrophones— fast and clean, Commander.")
        )),
        RadioConversationSpec("radio_torp_03", NavalRadioCategory.WEAPON_TORPEDO, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.12f, 0.25f, 0, false, "Heavy torpedo out! Heading straight for their keel!")
        )),
        RadioConversationSpec("radio_jets_01", NavalRadioCategory.WEAPON_JETS, 0, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.2f, 0.45f, 0, false, "Viper flight rolling in! Coming in low and fast— bombs away!"),
            RadioTurn(true, 0, 1.12f, 0.25f, -60, false, "Copy Viper, light up that whole row!")
        )),
        RadioConversationSpec("radio_jets_02", NavalRadioCategory.WEAPON_JETS, 1, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 1, 1.13f, 0.25f, 0, false, "Viper flight, you are cleared hot for bombing run!"),
            RadioTurn(true, 2, 1.19f, 0.45f, -70, false, "Roger that! Burners lit, diving in now— hold onto your hats!")
        )),
        RadioConversationSpec("radio_jets_03", NavalRadioCategory.WEAPON_JETS, 2, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.2f, 0.50f, 0, false, "Twin jets screaming right over the deck! Dropping ordnance now!")
        )),
        RadioConversationSpec("radio_salvo_01", NavalRadioCategory.WEAPON_SALVO, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.15f, 0.35f, 0, false, "Open every launch cell! Hammer that grid with a full salvo!"),
            RadioTurn(true, 1, 1.18f, 0.45f, -70, false, "Five birds out! Watch the sky light up!")
        )),
        RadioConversationSpec("radio_salvo_02", NavalRadioCategory.WEAPON_SALVO, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.17f, 0.40f, 0, false, "Unleashing full barrage! Rain hell on 'em!")
        )),
        RadioConversationSpec("radio_salvo_03", NavalRadioCategory.WEAPON_SALVO, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 0, 1.13f, 0.25f, 0, false, "Five-rocket cross pattern programmed— cleared to fire!"),
            RadioTurn(true, 1, 1.16f, 0.35f, -50, false, "Copy! Salvo away!")
        )),
        RadioConversationSpec("radio_recon_01", NavalRadioCategory.WEAPON_RECON, 0, sceneBg = 2, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 1, 1.11f, 0.25f, 0, false, "Hold on— active ping's back! Got metallic hull echoes right below us!"),
            RadioTurn(true, 0, 1.11f, 0.20f, -30, false, "Good catch! Put 'em on the chart right now!")
        )),
        RadioConversationSpec("radio_recon_02", NavalRadioCategory.WEAPON_RECON, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.1f, 0.20f, 0, false, "Spy sat's passing overhead— give me a thermal sweep!"),
            RadioTurn(false, 0, 1.12f, 0.20f, 50, false, "On it, sir. Pulling enemy heat signatures now.")
        )),
        RadioConversationSpec("radio_recon_03", NavalRadioCategory.WEAPON_RECON, 2, sceneBg = 2, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.1f, 0.20f, 0, false, "Sonar pulse out— keep an eye out for mines and hidden hulls.")
        )),
        RadioConversationSpec("radio_recon_04", NavalRadioCategory.WEAPON_RECON, 3, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.14f, 0.30f, 0, false, "Recon feed's live! Yeah, we've got eyes on their formation!"),
            RadioTurn(true, 0, 1.11f, 0.20f, -40, false, "Roger, weapons ready to engage!")
        )),
        RadioConversationSpec("radio_miss_01", NavalRadioCategory.MISS_SPLASH, 0, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.1f, 0.20f, 0, false, "Ah, splash— nothing there, just open water."),
            RadioTurn(true, 1, 1.1f, 0.20f, -30, false, "Damn... alright, shifting fire for the next shot.")
        )),
        RadioConversationSpec("radio_miss_02", NavalRadioCategory.MISS_SPLASH, 1, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.08f, 0.15f, 0, false, "Clean water... missed 'em. Let's try another sector.")
        )),
        RadioConversationSpec("radio_miss_03", NavalRadioCategory.MISS_SPLASH, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 0, 1.1f, 0.15f, 0, false, "Uh, negative impact— just ocean spray."),
            RadioTurn(true, 0, 1.08f, 0.15f, 90, false, "Alright, stay calm. Narrow down the grid.")
        )),
        RadioConversationSpec("radio_miss_04", NavalRadioCategory.MISS_SPLASH, 3, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.11f, 0.20f, 0, false, "Missed 'em! Hang on, recalibrating range...")
        )),
        RadioConversationSpec("radio_alert_01", NavalRadioCategory.ENEMY_ALERT, 0, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 0, 1.24f, 0.85f, 0, false, "Wait— INCOMING! Multiple bogeys just launched on radar!"),
            RadioTurn(true, 0, 1.22f, 0.80f, -110, false, "BRACE! All hands, brace for impact! Hard to port!")
        )),
        RadioConversationSpec("radio_alert_02", NavalRadioCategory.ENEMY_ALERT, 1, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.24f, 0.85f, 0, false, "Incoming fire! Heads down— shells coming right at us!"),
            RadioTurn(true, 0, 1.2f, 0.78f, -90, false, "Hold on! Damage control stand by!")
        )),
        RadioConversationSpec("radio_alert_03", NavalRadioCategory.ENEMY_ALERT, 2, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.25f, 0.88f, 0, false, "Oh crap— enemy salvo in the air! Right over our sector!"),
            RadioTurn(true, 0, 1.2f, 0.80f, -100, false, "Everybody take cover! Brace!")
        )),
        RadioConversationSpec("radio_alert_04", NavalRadioCategory.ENEMY_ALERT, 3, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.24f, 0.88f, 0, false, "Heads up! Crimson Armada smart weapon— it's locked onto us!")
        )),
        RadioConversationSpec("radio_alert_05", NavalRadioCategory.ENEMY_ALERT, 4, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 0, 1.23f, 0.82f, 0, false, "Enemy aircraft inbound! Radar's going crazy—"),
            RadioTurn(true, 3, 1.22f, 0.82f, -120, false, "Get the flak up! Brace on deck!")
        )),
        RadioConversationSpec("radio_panic_hit_01", NavalRadioCategory.PLAYER_SHIP_HIT, 0, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.27f, 0.96f, 0, false, "WAIT— NO! WE'RE HIT! WE'RE HIT!"),
            RadioTurn(true, 1, 1.23f, 0.92f, 45, false, "Deck two's on fire— ah, it's spreading fast!"),
            RadioTurn(false, 0, 1.22f, 0.88f, -130, false, "Seal the bulkhead! SEAL IT NOW! Get fire teams down there!")
        )),
        RadioConversationSpec("radio_panic_hit_02", NavalRadioCategory.PLAYER_SHIP_HIT, 1, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.26f, 0.95f, 0, false, "Starboard hit! Ah— water's pouring into the engine room!"),
            RadioTurn(true, 0, 1.23f, 0.90f, -110, false, "Shut the hatches! Shut 'em! Every pump on max, MOVE!")
        )),
        RadioConversationSpec("radio_panic_hit_03", NavalRadioCategory.PLAYER_SHIP_HIT, 2, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 0, 1.25f, 0.94f, 0, false, "BRACE! That missile went right through the hull— we're losing power!"),
            RadioTurn(true, 3, 1.24f, 0.92f, -120, false, "Switching to backup— hang on, hang on, we're tilting hard to port!")
        )),
        RadioConversationSpec("radio_panic_hit_04", NavalRadioCategory.PLAYER_SHIP_HIT, 3, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.28f, 0.98f, 0, true, "Hey! HEY! Smoke's everywhere down here, I can't breathe, I can't see the—"),
            RadioTurn(false, 0, 1.24f, 0.90f, -30, false, "Weapons?! Say again, Weapons! Get out of there, rescue team's coming!")
        )),
        RadioConversationSpec("radio_panic_hit_05", NavalRadioCategory.PLAYER_SHIP_HIT, 4, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 2, 1.26f, 0.96f, 0, false, "Flight deck's burning! Fuel line just blew— GET THE CREWS BACK!"),
            RadioTurn(true, 0, 1.22f, 0.88f, -100, false, "Foam on that deck RIGHT NOW! Don't let it hit the hangar!")
        )),
        RadioConversationSpec("radio_panic_hit_06", NavalRadioCategory.PLAYER_SHIP_HIT, 5, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 1, 1.26f, 0.95f, 0, false, "Hull breach in compartment three! Pressure's dropping— we're taking water fast!"),
            RadioTurn(true, 0, 1.23f, 0.90f, -110, false, "Blow emergency ballast! Blow it now, keep her up!")
        )),
        RadioConversationSpec("radio_panic_hit_07", NavalRadioCategory.PLAYER_SHIP_HIT, 6, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.25f, 0.92f, 0, false, "They've got our range! One more like that and we're done!"),
            RadioTurn(true, 1, 1.26f, 0.92f, -100, false, "I'm trying, I'm trying! Rerouting power to the guns!")
        )),
        RadioConversationSpec("radio_panic_hit_08", NavalRadioCategory.PLAYER_SHIP_HIT, 7, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.28f, 0.98f, 0, false, "Ah! Turret two just blew! Men down— MEDICS! NEED MEDICS UP HERE!"),
            RadioTurn(false, 0, 1.22f, 0.88f, -110, false, "Medics are on the way! Hang in there, keep fighting!")
        )),
        RadioConversationSpec("radio_panic_hit_09", NavalRadioCategory.PLAYER_SHIP_HIT, 8, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 0, 1.24f, 0.90f, 0, false, "We're getting hammered out here! Fire teams, talk to me!"),
            RadioTurn(true, 3, 1.26f, 0.95f, -90, false, "Two decks burning, Captain! Alarms won't stop— hull's barely holding!")
        )),
        RadioConversationSpec("radio_panic_hit_10", NavalRadioCategory.PLAYER_SHIP_HIT, 9, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 0, 1.27f, 0.96f, 0, false, "Emergency! Rudder's jammed and fire's heading straight for the ammo!"),
            RadioTurn(true, 0, 1.24f, 0.92f, -120, false, "Flood the forward magazine! DO IT NOW! Save the ship!")
        )),
        RadioConversationSpec("radio_panic_hit_11", NavalRadioCategory.PLAYER_SHIP_HIT, 10, sceneBg = 1, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 2, 1.25f, 0.92f, 0, false, "Whoa— our ship down there just took a massive hit! Black smoke everywhere!")
        )),
        RadioConversationSpec("radio_panic_hit_12", NavalRadioCategory.PLAYER_SHIP_HIT, 11, sceneBg = 3, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.28f, 0.98f, 0, false, "Hit amidships! Everything's shaking— every alarm's screaming up here!"),
            RadioTurn(true, 0, 1.23f, 0.90f, -110, false, "Counter-flood starboard! Hold on— stay on your feet and shoot back!")
        )),
        RadioConversationSpec("radio_panic_sunk_01", NavalRadioCategory.PLAYER_SHIP_SUNK, 0, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.28f, 1.00f, 0, false, "Mayday! MAYDAY! She's breaking apart— ABANDON SHIP!"),
            RadioTurn(true, 1, 1.27f, 1.00f, -150, true, "GET OUT! Water's coming over the deck, get to the—"),
            RadioTurn(false, 0, 1.18f, 0.85f, 160, false, "Captain... we just lost her. She's gone..."),
            RadioTurn(true, 0, 1.18f, 0.85f, -60, false, "Damn it! Choppers over those rafts! Everyone else, make 'em pay!")
        )),
        RadioConversationSpec("radio_panic_sunk_02", NavalRadioCategory.PLAYER_SHIP_SUNK, 1, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.28f, 1.00f, 0, true, "The magazine just blew! WE'RE GOING DOWN! Get to the rafts, MOVE—"),
            RadioTurn(true, 0, 1.2f, 0.88f, 60, false, "We lost a ship! Keep your heads— do NOT let 'em sink another!")
        )),
        RadioConversationSpec("radio_panic_sunk_03", NavalRadioCategory.PLAYER_SHIP_SUNK, 2, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 1, 1.25f, 0.96f, 0, false, "No— NO! Our sub's hull just collapsed! I lost all contact! She's gone!"),
            RadioTurn(true, 0, 1.18f, 0.86f, -80, false, "Mark that enemy bearing and tear 'em apart!")
        )),
        RadioConversationSpec("radio_panic_sunk_04", NavalRadioCategory.PLAYER_SHIP_SUNK, 3, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 2, 1.27f, 0.98f, 0, false, "The carrier's flipping! She's capsizing— LAUNCH EVERY LIFEBOAT!"),
            RadioTurn(false, 0, 1.24f, 0.94f, -130, false, "All escorts, scramble rescue boats NOW! We're losing the flagship!")
        )),
        RadioConversationSpec("radio_panic_sunk_05", NavalRadioCategory.PLAYER_SHIP_SUNK, 4, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.28f, 1.00f, 0, true, "Water's over the bridge! We can't hold her— JUMP! EVERYBODY OUT—")
        )),
        RadioConversationSpec("radio_panic_sunk_06", NavalRadioCategory.PLAYER_SHIP_SUNK, 5, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(false, 0, 1.26f, 0.96f, 0, false, "S O S! Our destroyer just split in two! Sailors in the water!"),
            RadioTurn(true, 0, 1.2f, 0.88f, -90, false, "Pop rescue flares! All surviving hulls, open fire NOW!")
        )),
        RadioConversationSpec("radio_panic_sunk_07", NavalRadioCategory.PLAYER_SHIP_SUNK, 6, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 1, 1.27f, 0.98f, 0, false, "Bulkheads failed! She's dragging us under— GET OFF THE DECK!"),
            RadioTurn(true, 3, 1.25f, 0.96f, -130, true, "Abandon ship! Go, go, GO—")
        )),
        RadioConversationSpec("radio_panic_sunk_08", NavalRadioCategory.PLAYER_SHIP_SUNK, 7, sceneBg = 4, withRogerBeep = false, turns = listOf(
            RadioTurn(true, 3, 1.27f, 0.98f, 0, true, "Mayday! Mayday! Going beneath the waves, we're losing—"),
            RadioTurn(true, 0, 1.19f, 0.86f, 90, false, "Hold the line, fleet! Make 'em pay for every ship we lost!")
        )),
        RadioConversationSpec("radio_mine_01", NavalRadioCategory.SPECIAL_MINE, 0, sceneBg = 3, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.2f, 0.65f, 0, false, "Whoa! We just clipped a sea mine! Whole sector's blowing up!"),
            RadioTurn(true, 0, 1.17f, 0.60f, -80, false, "Brace up! They definitely heard that blast— incoming any second!")
        )),
        RadioConversationSpec("radio_crate_01", NavalRadioCategory.SPECIAL_CRATE, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.11f, 0.20f, 0, false, "Hey, supply crate's aboard! Got repair kits and extra rounds!"),
            RadioTurn(true, 0, 1.1f, 0.18f, 40, false, "Awesome! Patch the hull and load those tubes!")
        )),
        RadioConversationSpec("radio_start_01", NavalRadioCategory.BATTLE_START, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.14f, 0.30f, 0, false, "Alright people, battle stations! Enemy armada's right over the horizon!"),
            RadioTurn(false, 0, 1.12f, 0.25f, -40, false, "Copy, Captain! Radar's hot and launchers are armed— ready when you are!")
        )),
        RadioConversationSpec("radio_chatter_01", NavalRadioCategory.AMBIENT_CHATTER, 0, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 3, 1.03f, 0.10f, 0, false, "Uh, Bridge to C I C... how's the surface picture looking?"),
            RadioTurn(false, 0, 1.05f, 0.10f, 240, false, "Pretty quiet so far, Bridge. All stations green, holding sweep steady.")
        )),
        RadioConversationSpec("radio_chatter_02", NavalRadioCategory.AMBIENT_CHATTER, 1, sceneBg = 1, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 2, 1.07f, 0.20f, 0, false, "Hey Bridge, chopper one— wind's kicking up out here, kinda bumpy."),
            RadioTurn(true, 3, 1.03f, 0.12f, 190, false, "Yeah, copy that. Keep an eye on their flank and yell if anything moves.")
        )),
        RadioConversationSpec("radio_chatter_03", NavalRadioCategory.AMBIENT_CHATTER, 2, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 1, 1.06f, 0.15f, 0, false, "Weapons to Commander, magazines are topped off and tubes are pressurized."),
            RadioTurn(true, 0, 1.03f, 0.12f, 210, false, "Got it, Weapons. Stand by for coordinates.")
        )),
        RadioConversationSpec("radio_chatter_04", NavalRadioCategory.AMBIENT_CHATTER, 3, sceneBg = 2, withRogerBeep = true, turns = listOf(
            RadioTurn(false, 1, 1.04f, 0.10f, 0, false, "Sonar watch... uh, just whale pods down deep. No enemy props yet."),
            RadioTurn(true, 3, 1.03f, 0.12f, 230, false, "Copy, Sonar. Keep listening, they're out there somewhere.")
        )),
        RadioConversationSpec("radio_chatter_05", NavalRadioCategory.AMBIENT_CHATTER, 4, sceneBg = 0, withRogerBeep = true, turns = listOf(
            RadioTurn(true, 0, 1.03f, 0.12f, 0, false, "Helm, keep her nose into the swell."),
            RadioTurn(true, 3, 1.05f, 0.12f, 160, false, "Aye, Captain. Holding steady at twelve knots.")
        ))
    )

    private val clipsByCategory: Map<NavalRadioCategory, List<String>> by lazy {
        val m = HashMap<NavalRadioCategory, MutableList<String>>()
        for (cat in NavalRadioCategory.entries) m[cat] = mutableListOf()
        m[NavalRadioCategory.HIT_STANDARD]?.add("comms_hit_target")
        m[NavalRadioCategory.WEAPON_RECON]?.add("comms_hit_target")
        for (spec in conversationSpecs) {
            m[spec.category]?.add(spec.clipId)
        }
        m
    }

    private val envSfxAssets = listOf(
        "comms_morse_bridge.wav",
        "env_seagull_call.wav",
        "env_seagull_flock.wav",
        "env_albatross_wind_swoop.wav",
        "env_parrot_tropical_call.wav",
        "env_whale_song.wav",
        "env_whale_deep_moan.wav",
        "env_orca_call.wav",
        "env_seal_bark_distant.wav",
        "env_dolphin_clicks.wav",
        "env_dolphin_breach_splash.wav",
        "env_predation_splash.wav",
        "env_ship_foghorn.wav",
        "env_ship_bell_double.wav",
        "env_hull_creak_groan.wav",
        "env_radar_console_hum.wav",
        "env_engine_turbine_pass.wav",
        "env_anchor_chain_rattle.wav",
        "env_buoy_bell_distant.wav",
        "env_bosun_whistle.wav",
        "env_deck_radio_static_burst.wav",
        "env_distant_artillery_rumble.wav",
        "env_sinking_hull_groan.wav",
        "env_wave_crash_heavy.wav",
        "env_wave_lap_gentle.wav",
        "env_thunder_distant_roll.wav",
        "env_wind_gust_howl.wav",
        "env_ice_glacier_crack.wav",
        "env_volcano_lava_hiss.wav",
        "env_underwater_bubbles_rise.wav",
        "env_abyss_hydrothermal_pulse.wav",
        "env_rain_squall_swell.wav",
        "env_fire_crackle_hull.wav",
        "env_underwater_sonar_echo.wav",
        "env_distant_jet_flyover.wav",
        "env_heli_blades.wav",
        "env_victory_fanfare.wav",
        "env_defeat_horn.wav"
    )

    fun warmUp(initialEnabled: Boolean) {
        enabled = initialEnabled
        if (prepared || released) return
        synchronized(this) {
            if (prepared || released) return
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder()
                .setMaxStreams(10)
                .setAudioAttributes(attrs)
                .build()
            sp.setOnLoadCompleteListener { _, sampleId, status ->
                val name = pendingLoads.remove(sampleId)
                if (status == 0 && name != null && !released) {
                    sfxIds[name] = sampleId
                }
            }
            for (name in envSfxAssets) {
                runCatching {
                    appCtx.assets.openFd("naval_audio/$name").use { afd ->
                        val sid = sp.load(afd, 1)
                        pendingLoads[sid] = name
                        sfxIds[name] = sid
                    }
                }
            }
            soundPool = sp

            val assetList = runCatching { appCtx.assets.list("naval_audio")?.toSet().orEmpty() }.getOrDefault(emptySet())
            if ("comms_hit_target.mp3" in assetList) {
                readyAssetMp3s["comms_hit_target"] = "naval_audio/comms_hit_target.mp3"
            }

            val missingSpecs = mutableListOf<RadioConversationSpec>()
            for (spec in conversationSpecs) {
                val mp3Name = "${spec.clipId}.mp3"
                if (mp3Name in assetList) {
                    readyAssetMp3s[spec.clipId] = "naval_audio/$mp3Name"
                    continue
                }
                val cachedWav = File(radioCacheDir, "${spec.clipId}.wav")
                if (cachedWav.exists() && cachedWav.length() > 12_000L) {
                    readyCachedWavs[spec.clipId] = cachedWav
                } else {
                    missingSpecs.add(spec)
                }
            }

            oceanPlayer = createLoopPlayer("amb_ocean_calm.wav", if (enabled) 0.24f else 0f)
            prepared = true

            if (missingSpecs.isNotEmpty() && !released) {
                startMultiCrewRadioSynthesis(missingSpecs.sortedBy { it.synthPriority })
            }
        }
    }

    private fun isVerifiedMaleVoiceName(nameLower: String): Boolean {
        if (nameLower.contains("female") || nameLower.contains("woman")) return false
        val maleTokens = arrayOf(
            "iom", "iol", "tpd", "rjs", "gbb", "gbd", "aub", "aud", "ahp", "ene",
            "male", "andrew", "brian", "christopher", "roger", "davis", "david",
            "john", "edward", "james", "daniel", "guy", "m0", "m1", "m2"
        )
        return maleTokens.any { nameLower.contains(it) }
    }

    private fun isVerifiedFemaleVoiceName(nameLower: String): Boolean {
        val femaleTokens = arrayOf(
            "female", "woman", "sfg", "iob", "iog", "tpc", "tpf", "gba", "gbc", "gbg",
            "aua", "auc", "ava", "jenny", "aria", "sara", "emma", "f0", "f1"
        )
        return femaleTokens.any { nameLower.contains(it) }
    }

    private fun startMultiCrewRadioSynthesis(specs: List<RadioConversationSpec>) {
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            if (released) return@post
            runCatching {
                data class TurnJob(
                    val spec: RadioConversationSpec,
                    val turnIdx: Int,
                    val turn: RadioTurn,
                    val utterId: String
                )

                val jobs = ArrayDeque<TurnJob>()
                for (spec in specs) {
                    for ((ti, turn) in spec.turns.withIndex()) {
                        jobs.add(TurnJob(spec, ti, turn, "${spec.clipId}__t$ti"))
                    }
                }
                val jobById = ConcurrentHashMap<String, TurnJob>()
                val rawTurnFiles = ConcurrentHashMap<String, MutableMap<Int, File>>()

                var engineRef: TextToSpeech? = null
                engineRef = TextToSpeech(appCtx) { status ->
                    if (status != TextToSpeech.SUCCESS || released) {
                        runCatching { engineRef?.shutdown() }
                        return@TextToSpeech
                    }
                    val t = engineRef ?: return@TextToSpeech
                    runCatching {
                        val langRes = t.setLanguage(Locale.US)
                        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            t.setLanguage(Locale.ENGLISH)
                        }

                        val allLocalEn = runCatching { t.voices }.getOrNull().orEmpty()
                            .filter { v ->
                                !v.isNetworkConnectionRequired &&
                                    v.locale != null &&
                                    v.locale.language.equals("en", ignoreCase = true)
                            }

                        fun scoreVoice(v: android.speech.tts.Voice): Int {
                            var sc = v.quality
                            if (v.locale.country.equals("US", ignoreCase = true)) sc += 180
                            else if (v.locale.country.equals("GB", ignoreCase = true) || v.locale.country.equals("AU", ignoreCase = true)) sc += 90
                            if (v.name.lowercase(Locale.US).contains("local")) sc += 40
                            return sc
                        }

                        val maleVoices = allLocalEn
                            .filter { isVerifiedMaleVoiceName(it.name.lowercase(Locale.US)) }
                            .sortedByDescending { scoreVoice(it) }
                            .take(4)

                        val femaleVoices = allLocalEn
                            .filter { isVerifiedFemaleVoiceName(it.name.lowercase(Locale.US)) }
                            .sortedByDescending { scoreVoice(it) }
                            .take(2)

                        val fallbackVoice = allLocalEn.maxByOrNull { scoreVoice(it) }
                        val hasTrueMaleVoice = maleVoices.isNotEmpty()

                        fun enqueueNextTurn() {
                            if (released) {
                                runCatching { tts?.shutdown() }
                                tts = null
                                return
                            }
                            val job = jobs.pollFirst()
                            if (job == null) {
                                runCatching { tts?.shutdown() }
                                tts = null
                                return
                            }
                            runCatching {
                                val turn = job.turn
                                val chosenVoice = if (turn.isMale) {
                                    if (maleVoices.isNotEmpty()) maleVoices[turn.roleSlot % maleVoices.size]
                                    else fallbackVoice
                                } else {
                                    if (femaleVoices.isNotEmpty()) femaleVoices[turn.roleSlot % femaleVoices.size]
                                    else fallbackVoice
                                }
                                if (chosenVoice != null) t.voice = chosenVoice

                                // Real human adrenaline raises pitch noticeably when panicked/shouting!
                                val adrenalinePitchLift = (turn.panicLevel * 0.16f).coerceIn(0f, 0.17f)
                                val basePitch = if (turn.isMale) {
                                    if (hasTrueMaleVoice) {
                                        when (turn.roleSlot) {
                                            3 -> 0.90f
                                            0 -> 0.95f
                                            1 -> 0.98f
                                            else -> 1.01f
                                        }
                                    } else {
                                        when (turn.roleSlot) {
                                            3 -> 0.69f
                                            0 -> 0.72f
                                            1 -> 0.75f
                                            else -> 0.78f
                                        }
                                    }
                                } else {
                                    if (turn.roleSlot == 0) 1.02f else 1.06f
                                }
                                t.setPitch((basePitch + adrenalinePitchLift).coerceIn(0.65f, 1.32f))
                                t.setSpeechRate((turn.speechRate + turn.panicLevel * 0.12f).coerceIn(0.95f, 1.44f))

                                val rawF = File(radioCacheDir, "raw_${job.utterId}.wav")
                                jobById[job.utterId] = job
                                val mapForClip = rawTurnFiles.computeIfAbsent(job.spec.clipId) { ConcurrentHashMap() }
                                mapForClip[job.turnIdx] = rawF

                                val res = t.synthesizeToFile(turn.spokenText, Bundle(), rawF, job.utterId)
                                if (res != TextToSpeech.SUCCESS) {
                                    jobById.remove(job.utterId)
                                    rawF.delete()
                                    mainHandler.post { enqueueNextTurn() }
                                }
                            }.onFailure {
                                mainHandler.post { enqueueNextTurn() }
                            }
                        }

                        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) {
                                val uid = utteranceId ?: return
                                val job = jobById.remove(uid)
                                if (job != null && !released) {
                                    val isLastTurnOfClip = (job.turnIdx == job.spec.turns.size - 1)
                                    if (isLastTurnOfClip) {
                                        val filesMap = rawTurnFiles.remove(job.spec.clipId)
                                        if (filesMap != null) {
                                            dspExecutor.execute {
                                                val orderedFiles = (0 until job.spec.turns.size).mapNotNull { filesMap[it] }
                                                if (!released && orderedFiles.size == job.spec.turns.size) {
                                                    val finalF = File(radioCacheDir, "${job.spec.clipId}.wav")
                                                    val ok = runCatching {
                                                        mixConversationTurnsToWav(
                                                            turnFiles = orderedFiles,
                                                            spec = job.spec,
                                                            outWav = finalF,
                                                            boostMaleChestFormant = !hasTrueMaleVoice
                                                        )
                                                    }.getOrDefault(false)
                                                    if (ok && !released) {
                                                        readyCachedWavs[job.spec.clipId] = finalF
                                                    }
                                                }
                                                for (rf in orderedFiles) rf.delete()
                                            }
                                        }
                                    }
                                }
                                mainHandler.post { enqueueNextTurn() }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                val job = utteranceId?.let { jobById.remove(it) }
                                if (job != null) {
                                    rawTurnFiles[job.spec.clipId]?.remove(job.turnIdx)?.delete()
                                }
                                mainHandler.post { enqueueNextTurn() }
                            }
                        })

                        enqueueNextTurn()
                    }
                }
                tts = engineRef
            }
        }
    }

    private fun readAndProcessTurnWav(
        rawWav: File,
        targetSampleRateOut: IntArray,
        seed: Long,
        panicLvl: Float,
        isMale: Boolean,
        cutoffAbrupt: Boolean,
        boostMaleChestFormant: Boolean
    ): FloatArray? {
        if (!rawWav.exists() || rawWav.length() < 44L) return null
        val bytes = rawWav.readBytes()
        if (bytes.size < 44) return null
        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() || bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()) return null

        fun u16(off: Int): Int = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8)
        fun s16(off: Int): Int = (bytes[off].toInt() and 0xFF) or (bytes[off + 1].toInt() shl 8)
        fun i32(off: Int): Int = (bytes[off].toInt() and 0xFF) or ((bytes[off + 1].toInt() and 0xFF) shl 8) or ((bytes[off + 2].toInt() and 0xFF) shl 16) or ((bytes[off + 3].toInt() and 0xFF) shl 24)

        var pos = 12
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0
        while (pos + 8 <= bytes.size) {
            val cid = String(bytes, pos, 4, Charsets.US_ASCII)
            val csz = i32(pos + 4).coerceAtLeast(0)
            if (cid == "fmt " && pos + 24 <= bytes.size) {
                if (u16(pos + 8) != 1) return null
                channels = u16(pos + 10).coerceIn(1, 2)
                sampleRate = i32(pos + 12).coerceIn(8000, 48000)
                bitsPerSample = u16(pos + 22)
            } else if (cid == "data") {
                dataOffset = pos + 8
                dataSize = min(csz, bytes.size - dataOffset)
                break
            }
            pos += 8 + csz + (csz and 1)
        }
        if (dataOffset < 0 || bitsPerSample != 16 || dataSize < 64) return null
        targetSampleRateOut[0] = sampleRate

        val frameBytes = channels * 2
        val totalFrames = dataSize / frameBytes
        val rawFloat = FloatArray(totalFrames)
        for (i in 0 until totalFrames) {
            val base = dataOffset + i * frameBytes
            rawFloat[i] = if (channels == 1) (s16(base) / 32768f) else ((s16(base) + s16(base + 2)) / 65536f)
        }

        var firstIdx = 0
        while (firstIdx < totalFrames && abs(rawFloat[firstIdx]) < 0.015f) firstIdx++
        var lastIdx = totalFrames - 1
        while (lastIdx > firstIdx && abs(rawFloat[lastIdx]) < 0.015f) lastIdx--
        if (lastIdx - firstIdx < (sampleRate * 0.08f).toInt()) return null
        firstIdx = (firstIdx - (sampleRate * 0.014f).toInt()).coerceAtLeast(0)
        lastIdx = (lastIdx + (sampleRate * 0.020f).toInt()).coerceAtMost(totalFrames - 1)
        if (cutoffAbrupt && (lastIdx - firstIdx) > (sampleRate * 0.25f).toInt()) {
            lastIdx -= (sampleRate * 0.075f).toInt()
        }

        val speech = rawFloat.copyOfRange(firstIdx, lastIdx + 1)
        var rawPeak = 0.001f
        for (v in speech) { val a = abs(v); if (a > rawPeak) rawPeak = a }
        for (i in speech.indices) speech[i] = (speech[i] / rawPeak) * 0.84f

        // 1. Steel CIC / Cockpit micro-box reflections
        val dryCopy = speech.copyOf()
        val refDelays = intArrayOf((sampleRate * 0.0065f).toInt(), (sampleRate * 0.0145f).toInt(), (sampleRate * 0.025f).toInt())
        val refGains = floatArrayOf(0.17f, 0.11f, 0.07f)
        for (r in refDelays.indices) {
            val d = refDelays[r]; val g = refGains[r]
            if (d in 1 until speech.size) {
                for (i in d until speech.size) speech[i] += dryCopy[i - d] * g
            }
        }

        // 2. Steep 4th-order Military VHF Bandpass (tighter/harsher when shouting under fire!)
        val hpFreq = (if (isMale) 420f else 490f) + panicLvl * 65f
        val lpFreq = 2580f - panicLvl * 180f
        applyBiquadInPlace(speech, sampleRate, freq = hpFreq, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(speech, sampleRate, freq = hpFreq, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(speech, sampleRate, freq = lpFreq, q = 0.707f, type = 1, gainDb = 0f)
        applyBiquadInPlace(speech, sampleRate, freq = lpFreq, q = 0.707f, type = 1, gainDb = 0f)

        // 3. Handset Horn & Shouting Vocal-Stress Formants
        if (isMale) {
            val chestGain = if (boostMaleChestFormant) 4.2f else 2.0f
            applyBiquadInPlace(speech, sampleRate, freq = 520f, q = 1.05f, type = 2, gainDb = chestGain)
            if (boostMaleChestFormant) {
                applyBiquadInPlace(speech, sampleRate, freq = 1650f, q = 1.2f, type = 2, gainDb = -2.0f)
            }
        }
        applyBiquadInPlace(speech, sampleRate, freq = 1280f, q = 1.35f, type = 2, gainDb = 4.8f + panicLvl * 2.4f)
        applyBiquadInPlace(speech, sampleRate, freq = 2320f, q = 1.55f, type = 2, gainDb = 4.0f + panicLvl * 3.4f)

        // 4. Heavy Radio AGC Compressor
        val att = exp(-1.0 / (sampleRate * 0.003)).toFloat()
        val rel = exp(-1.0 / (sampleRate * 0.055)).toFloat()
        val targetRms = 0.31f + panicLvl * 0.05f
        val maxGain = 4.4f + panicLvl * 1.2f
        var env = 0.08f
        for (i in speech.indices) {
            val a = abs(speech[i])
            env = if (a > env) (att * env + (1f - att) * a) else (rel * env + (1f - rel) * a)
            speech[i] *= min(maxGain, targetRms / max(env, 0.040f))
        }

        // 5. Asymmetric Carbon-Mic Shout Overdrive + Voice-Coupled VHF Fuzz
        var peakVal = 0.001f
        for (v in speech) { val a = abs(v); if (a > peakVal) peakVal = a }
        val drive = 2.45f + panicLvl * 2.25f
        val invTanhDrive = 1f / tanh(drive)

        var rngState = 0x51A7F321L xor seed
        fun nextNoise(): Float {
            rngState = rngState * 6364136223846793005L + 1442695040888963407L
            return (((rngState ushr 33).toInt() and 0xFFFF) / 32767.5f) - 1f
        }

        val fuzzNoise = FloatArray(speech.size) { nextNoise() }
        applyBiquadInPlace(fuzzNoise, sampleRate, freq = 800f, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(fuzzNoise, sampleRate, freq = 2950f, q = 0.707f, type = 1, gainDb = 0f)

        val driven = FloatArray(speech.size)
        for (i in speech.indices) {
            val nrm = (speech[i] / peakVal) * 0.94f
            val drv = tanh(nrm * drive + (0.16f + panicLvl * 0.14f) * nrm * nrm) * invTanhDrive
            driven[i] = drv + fuzzNoise[i] * abs(drv) * (0.11f + panicLvl * 0.11f)
        }

        // 6. Tactical Radio Codec Sample-Hold Crunch
        val holdStep = max(2, (sampleRate / (9600f - panicLvl * 1200f)).roundToInt())
        val crunched = FloatArray(driven.size)
        var held = 0f
        for (i in driven.indices) {
            if (i % holdStep == 0) held = driven[i]
            crunched[i] = held
        }
        applyBiquadInPlace(crunched, sampleRate, freq = lpFreq, q = 0.707f, type = 1, gainDb = 0f)

        // 7. Adrenaline Vocal Tremor + High-Panic RF Signal Breakup Dropouts
        val tremFreq = 6.8f + ((seed.toInt() and 0x3) * 1.1f)
        val dryMix = 0.76f - panicLvl * 0.10f
        val crunchMix = 0.24f + panicLvl * 0.10f
        for (i in speech.indices) {
            val t = i.toFloat() / sampleRate
            val trem = 1f - (0.08f + panicLvl * 0.16f) * (0.5f + 0.5f * sin(2.0 * PI * tremFreq * t + 0.4).toFloat())
            speech[i] = (driven[i] * dryMix + crunched[i] * crunchMix) * trem
        }
        if (panicLvl > 0.70f && speech.size > (sampleRate * 0.35f).toInt()) {
            val drops = 1 + ((seed.toInt() and 1))
            for (dIdx in 0 until drops) {
                val g0 = ((0.22f + dIdx * 0.38f) * speech.size).toInt().coerceIn(0, speech.size - 1)
                val gn = min((sampleRate * 0.024f).toInt(), speech.size - g0)
                for (k in 0 until gn) {
                    speech[g0 + k] = speech[g0 + k] * 0.18f + fuzzNoise[g0 + k] * 0.30f
                }
            }
        }
        return speech
    }

    /**
     * V28 True Multi-Track VHF Radio Mixer:
     * - Supports real overlapping talk-overs / frantic interruptions (gapMs < 0)
     * - Mixes live scene-matched compartment background chaos (wailing panic siren + fire + hull blasts,
     *   jet cockpit whine, sonar pings, or bridge wind) directly inside the VHF channel!
     */
    private fun mixConversationTurnsToWav(
        turnFiles: List<File>,
        spec: RadioConversationSpec,
        outWav: File,
        boostMaleChestFormant: Boolean
    ): Boolean {
        val srHolder = intArrayOf(22050)
        val processedTurns = ArrayList<FloatArray>(turnFiles.size)
        for (i in turnFiles.indices) {
            val turn = spec.turns[i]
            val arr = readAndProcessTurnWav(
                rawWav = turnFiles[i],
                targetSampleRateOut = srHolder,
                seed = spec.clipId.hashCode().toLong() * 31L + i * 97L,
                panicLvl = turn.panicLevel,
                isMale = turn.isMale,
                cutoffAbrupt = turn.cutoffAbrupt,
                boostMaleChestFormant = boostMaleChestFormant
            ) ?: return false
            processedTurns.add(arr)
        }
        val sr = srHolder[0]
        val isPanicScene = (spec.sceneBg == 3 || spec.sceneBg == 4)

        var rngState = 0x72A1C9E3L xor spec.clipId.hashCode().toLong()
        fun nextNoise(): Float {
            rngState = rngState * 6364136223846793005L + 1442695040888963407L
            return (((rngState ushr 33).toInt() and 0xFFFF) / 32767.5f) - 1f
        }

        fun makePttOpen(urgent: Boolean): FloatArray {
            val sqLen = (sr * (if (urgent) 0.048f else 0.038f)).toInt()
            val sq = FloatArray(sqLen) { nextNoise() }
            applyBiquadInPlace(sq, sr, freq = 950f, q = 0.707f, type = 0, gainDb = 0f)
            applyBiquadInPlace(sq, sr, freq = 3400f, q = 0.707f, type = 1, gainDb = 0f)
            for (i in 0 until sqLen) sq[i] *= sin(PI * i / sqLen.coerceAtLeast(1)).toFloat() * (if (urgent) 0.54f else 0.42f)
            val clkLen = (sr * 0.014f).toInt()
            val clk = FloatArray(clkLen) { i ->
                val t = i.toFloat() / sr
                val c = (sin(2.0 * PI * 1760.0 * t).toFloat() + 0.55f * sin(2.0 * PI * 920.0 * t).toFloat()) * exp(-t / 0.0032f) * 0.36f
                val bump = if (urgent) sin(2.0 * PI * 140.0 * t).toFloat() * exp(-t / 0.005f) * 0.42f else 0f
                c + bump
            }
            return FloatArray(sqLen + clkLen).also {
                sq.copyInto(it, 0)
                clk.copyInto(it, sqLen)
            }
        }

        fun makePttClose(withRoger: Boolean, harshCutoff: Boolean): FloatArray {
            if (harshCutoff) {
                val crLen = (sr * 0.095f).toInt()
                val cr = FloatArray(crLen) { nextNoise() }
                applyBiquadInPlace(cr, sr, freq = 700f, q = 0.707f, type = 0, gainDb = 0f)
                applyBiquadInPlace(cr, sr, freq = 3400f, q = 0.707f, type = 1, gainDb = 0f)
                for (i in 0 until crLen) cr[i] *= exp(-2.2f * i / crLen.coerceAtLeast(1)) * 0.72f
                return cr
            }
            val rbLen = if (withRoger) (sr * 0.048f).toInt() else 0
            val rb = FloatArray(rbLen) { i ->
                val t = i.toFloat() / sr
                sin(2.0 * PI * 1340.0 * t).toFloat() * sin(PI * i / rbLen.coerceAtLeast(1)).toFloat() * 0.25f
            }
            val sqLen = (sr * 0.042f).toInt()
            val sq = FloatArray(sqLen) { nextNoise() }
            applyBiquadInPlace(sq, sr, freq = 950f, q = 0.707f, type = 0, gainDb = 0f)
            applyBiquadInPlace(sq, sr, freq = 3400f, q = 0.707f, type = 1, gainDb = 0f)
            for (i in 0 until sqLen) sq[i] *= sin(PI * i / sqLen.coerceAtLeast(1)).toFloat() * 0.40f
            return FloatArray(rbLen + sqLen).also {
                if (rbLen > 0) rb.copyInto(it, 0)
                sq.copyInto(it, rbLen)
            }
        }

        // Timeline event placement supporting TRUE negative-gap overlaps!
        val events = ArrayList<Pair<Int, FloatArray>>()
        val ptt0 = makePttOpen(isPanicScene)
        events.add(0 to ptt0)
        var cursor = ptt0.size

        for (i in processedTurns.indices) {
            val arr = processedTurns[i]
            val turn = spec.turns[i]
            if (i > 0) {
                val gapSamples = (sr * (turn.gapMs / 1000f)).toInt()
                if (gapSamples < 0) {
                    val startPos = max(ptt0.size, cursor + gapSamples)
                    val pttCut = makePttOpen(turn.panicLevel > 0.55f)
                    events.add(max(0, startPos - pttCut.size / 2) to pttCut)
                    events.add(startPos to arr)
                    cursor = max(cursor, startPos + arr.size)
                } else {
                    val prevCutoff = spec.turns[i - 1].cutoffAbrupt
                    val pttRel = makePttClose(withRoger = false, harshCutoff = prevCutoff)
                    events.add(cursor to pttRel)
                    cursor += pttRel.size + gapSamples
                    val pttIn = makePttOpen(turn.panicLevel > 0.55f)
                    events.add(cursor to pttIn)
                    cursor += pttIn.size
                    events.add(cursor to arr)
                    cursor += arr.size
                }
            } else {
                events.add(cursor to arr)
                cursor += arr.size
            }
        }

        val lastCutoff = spec.turns.last().cutoffAbrupt
        val pttEnd = makePttClose(withRoger = (spec.withRogerBeep && !lastCutoff), harshCutoff = lastCutoff)
        events.add(cursor to pttEnd)
        val totalLen = cursor + pttEnd.size

        val mix = FloatArray(totalLen)
        for ((st, seg) in events) {
            val end = min(totalLen, st + seg.size)
            for (k in st until end) mix[k] += seg[k - st]
        }

        // Build scene-matched in-compartment live chaos bed UNDER the voices!
        val sceneBg = FloatArray(totalLen)
        when (spec.sceneBg) {
            3, 4 -> { // PANIC_ALARM or SINKING_CHAOS: continuous wailing klaxon + fire roar + muffled hull impact thuds!
                val isSinking = (spec.sceneBg == 4)
                val period = if (isSinking) 0.52f else 0.68f
                val baseHz = if (isSinking) 680.0 else 590.0
                val fireBed = FloatArray(totalLen) { nextNoise() }
                applyBiquadInPlace(fireBed, sr, freq = 450f, q = 0.707f, type = 0, gainDb = 0f)
                applyBiquadInPlace(fireBed, sr, freq = 2400f, q = 0.707f, type = 1, gainDb = 0f)
                var ph = 0.0
                var gPh = 0.0
                val totSec = max(0.5f, totalLen.toFloat() / sr)
                for (i in 0 until totalLen) {
                    val t = i.toFloat() / sr
                    val cyc = (t % period) / period
                    val on = if (cyc < 0.58f) 1f else 0f
                    val fS = baseHz + 75.0 * sin(2.0 * PI * cyc)
                    ph += 2.0 * PI * fS / sr
                    val siren = (sin(ph) + 0.62 * sin(2.0 * ph) + 0.28 * sin(3.0 * ph)).toFloat() * on * (if (isSinking) 0.13f else 0.10f)
                    val fire = fireBed[i] * 0.075f * (0.7f + 0.3f * sin(2.0 * PI * 3.1 * t).toFloat())
                    var groan = 0f
                    if (isSinking) {
                        gPh += 2.0 * PI * (430.0 - 70.0 * (t / totSec)) / sr
                        groan = (sin(gPh) + 0.5 * sin(1.87 * gPh)).toFloat() * 0.042f * (0.5f + 0.5f * sin(2.0 * PI * 0.9 * t).toFloat())
                    }
                    sceneBg[i] = siren + fire + groan
                }
                // Add muffled nearby shell/bulkhead impact thuds!
                for (thT in floatArrayOf(0.22f, 1.45f, 2.85f)) {
                    if (thT < totSec - 0.15f) {
                        val i0 = (thT * sr).toInt()
                        val ln = min((0.42f * sr).toInt(), totalLen - i0)
                        val th = FloatArray(ln) { nextNoise() }
                        applyBiquadInPlace(th, sr, freq = 180f, q = 0.707f, type = 0, gainDb = 0f)
                        applyBiquadInPlace(th, sr, freq = 900f, q = 0.707f, type = 1, gainDb = 0f)
                        for (k in 0 until ln) sceneBg[i0 + k] += th[k] * exp(-7.5f * k / sr) * 0.28f
                    }
                }
            }
            1 -> { // COCKPIT_JET: jet turbine whine + rushing air hiss
                val air = FloatArray(totalLen) { nextNoise() }
                applyBiquadInPlace(air, sr, freq = 900f, q = 0.707f, type = 0, gainDb = 0f)
                applyBiquadInPlace(air, sr, freq = 2700f, q = 0.707f, type = 1, gainDb = 0f)
                for (i in 0 until totalLen) {
                    val t = i.toFloat() / sr
                    sceneBg[i] = air[i] * 0.055f + sin(2.0 * PI * (1480.0 + 90.0 * sin(2.0 * PI * 0.45 * t)) * t).toFloat() * 0.022f
                }
            }
            2 -> { // SONAR_ROOM: faint muted sonar pings
                for (pT in floatArrayOf(0.45f, 2.05f)) {
                    val i0 = (pT * sr).toInt()
                    if (i0 < totalLen - 64) {
                        val ln = min((0.35f * sr).toInt(), totalLen - i0)
                        for (k in 0 until ln) {
                            val t = k.toFloat() / sr
                            sceneBg[i0 + k] += sin(2.0 * PI * 1280.0 * t).toFloat() * exp(-9.0f * t) * 0.052f
                        }
                    }
                }
            }
            else -> { // BRIDGE_SEA: subtle ocean wind
                val wind = FloatArray(totalLen) { nextNoise() }
                applyBiquadInPlace(wind, sr, freq = 450f, q = 0.707f, type = 0, gainDb = 0f)
                applyBiquadInPlace(wind, sr, freq = 1800f, q = 0.707f, type = 1, gainDb = 0f)
                for (i in 0 until totalLen) sceneBg[i] = wind[i] * 0.025f
            }
        }

        // Add VHF carrier static + organic crackles and fuse through cohesive final VHF radio speaker band-limit!
        val staticBed = FloatArray(totalLen) { nextNoise() }
        applyBiquadInPlace(staticBed, sr, freq = 650f, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(staticBed, sr, freq = 3200f, q = 0.707f, type = 1, gainDb = 0f)
        val staticGain = if (isPanicScene) 0.095f else 0.058f
        val crackleThresh = if (isPanicScene) (1f - 0.0022f) else (1f - 0.0011f)
        val crackle = FloatArray(totalLen) {
            val r = nextNoise()
            if (abs(r) > crackleThresh) (if (r > 0f) 0.55f else -0.55f) else 0f
        }
        applyBiquadInPlace(crackle, sr, freq = 850f, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(crackle, sr, freq = 3200f, q = 0.707f, type = 1, gainDb = 0f)

        for (i in 0 until totalLen) {
            mix[i] = mix[i] * 0.86f + sceneBg[i] + staticBed[i] * staticGain + crackle[i] * 0.45f
        }
        applyBiquadInPlace(mix, sr, freq = 390f, q = 0.707f, type = 0, gainDb = 0f)
        applyBiquadInPlace(mix, sr, freq = 2880f, q = 0.707f, type = 1, gainDb = 0f)

        var finPeak = 0.001f
        for (v in mix) { val a = abs(v); if (a > finPeak) finPeak = a }
        val invTanhFin = 1f / tanh(1.45f)

        val outBuf = ByteArray(44 + totalLen * 2)
        fun putAscii(off: Int, s: String) { for (k in s.indices) outBuf[off + k] = s[k].code.toByte() }
        fun put16(off: Int, v: Int) { outBuf[off] = (v and 0xFF).toByte(); outBuf[off + 1] = ((v ushr 8) and 0xFF).toByte() }
        fun put32(off: Int, v: Int) {
            outBuf[off] = (v and 0xFF).toByte(); outBuf[off + 1] = ((v ushr 8) and 0xFF).toByte()
            outBuf[off + 2] = ((v ushr 16) and 0xFF).toByte(); outBuf[off + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        val pcmBytes = totalLen * 2
        putAscii(0, "RIFF"); put32(4, 36 + pcmBytes); putAscii(8, "WAVE")
        putAscii(12, "fmt "); put32(16, 16); put16(20, 1); put16(22, 1)
        put32(24, sr); put32(28, sr * 2); put16(32, 2); put16(34, 16)
        putAscii(36, "data"); put32(40, pcmBytes)

        var wOff = 44
        for (v in mix) {
            val lim = (tanh((v / finPeak) * 1.45f) * invTanhFin * 0.91f).coerceIn(-0.98f, 0.98f)
            val iv = (lim * 32767f).roundToInt().coerceIn(-32768, 32767)
            outBuf[wOff++] = (iv and 0xFF).toByte()
            outBuf[wOff++] = ((iv shr 8) and 0xFF).toByte()
        }

        val tmpOut = File(outWav.parentFile, "${outWav.name}.tmp")
        FileOutputStream(tmpOut).use { it.write(outBuf) }
        if (outWav.exists()) outWav.delete()
        return tmpOut.renameTo(outWav)
    }

    // RBJ Biquad Filter: type 0 = High-Pass, 1 = Low-Pass, 2 = Peaking EQ
    private fun applyBiquadInPlace(samples: FloatArray, sr: Int, freq: Float, q: Float, type: Int, gainDb: Float) {
        val w0 = (2.0 * PI * freq.coerceIn(40f, sr * 0.45f) / sr.toDouble())
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q.coerceAtLeast(0.2f))
        val aGain = 10.0.pow(gainDb / 40.0)
        val b0: Double; val b1: Double; val b2: Double
        val a0: Double; val a1: Double; val a2: Double
        when (type) {
            0 -> {
                b0 = (1.0 + cosW0) * 0.5; b1 = -(1.0 + cosW0); b2 = (1.0 + cosW0) * 0.5
                a0 = 1.0 + alpha; a1 = -2.0 * cosW0; a2 = 1.0 - alpha
            }
            1 -> {
                b0 = (1.0 - cosW0) * 0.5; b1 = 1.0 - cosW0; b2 = (1.0 - cosW0) * 0.5
                a0 = 1.0 + alpha; a1 = -2.0 * cosW0; a2 = 1.0 - alpha
            }
            else -> {
                b0 = 1.0 + alpha * aGain; b1 = -2.0 * cosW0; b2 = 1.0 - alpha * aGain
                a0 = 1.0 + alpha / aGain; a1 = -2.0 * cosW0; a2 = 1.0 - alpha / aGain
            }
        }
        val nb0 = (b0 / a0).toFloat(); val nb1 = (b1 / a0).toFloat(); val nb2 = (b2 / a0).toFloat()
        val na1 = (a1 / a0).toFloat(); val na2 = (a2 / a0).toFloat()
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
        for (i in samples.indices) {
            val x0 = samples[i]
            val y0 = nb0 * x0 + nb1 * x1 + nb2 * x2 - na1 * y1 - na2 * y2
            x2 = x1; x1 = x0; y2 = y1; y1 = y0
            samples[i] = y0
        }
    }

    private fun createLoopPlayer(assetName: String, initVol: Float): MediaPlayer? = runCatching {
        val mp = MediaPlayer()
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        appCtx.assets.openFd("naval_audio/$assetName").use { afd ->
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        }
        mp.isLooping = true
        mp.setVolume(initVol, initVol)
        mp.prepare()
        if (enabled && !released) mp.start()
        mp
    }.getOrNull()

    fun setEnabled(on: Boolean) {
        enabled = on
        runCatching {
            if (!on) {
                oceanPlayer?.let { if (it.isPlaying) it.pause() }
                weatherPlayer?.let { if (it.isPlaying) it.pause() }
                soundPool?.autoPause()
                radioPlayExecutor.execute {
                    runCatching { radioPlayer?.stop(); radioPlayer?.reset() }
                    radioBusy = false
                    radioCurrentPriority = 0
                }
            } else if (!released) {
                oceanPlayer?.let { if (!it.isPlaying) it.start() }
                weatherPlayer?.let { if (!it.isPlaying) it.start() }
                soundPool?.autoResume()
            }
        }
    }

    fun updateAmbience(theater: NavalTheaterBiome, sim: NavalSim60Fps) {
        if (!prepared || released || !enabled) return
        val desiredWeatherAsset = when {
            sim.rainAmt > 0.25f || sim.stormAmt > 0.35f -> "amb_storm_rain.wav"
            theater.isArcticIce || sim.snowAmt > 0.25f -> "amb_arctic_wind.wav"
            theater.isVolcanic -> "amb_volcanic_rumble.wav"
            theater.isBioluminescent || theater.region == BiomeRegion.MARIANA_TRENCH -> "amb_abyss_deep.wav"
            sim.nightAmt > 0.55f -> "amb_night_sea.wav"
            theater.region == BiomeRegion.TROPICAL || theater.region == BiomeRegion.GREAT_BARRIER_REEF ||
                theater.region == BiomeRegion.CARIBBEAN_PIRATE || theater.region == BiomeRegion.MANGROVE_DELTA ||
                theater.region == BiomeRegion.MEDITERRANEAN || theater.region == BiomeRegion.DESERT -> "amb_tropical_breeze.wav"
            else -> "amb_night_sea.wav"
        }
        if (desiredWeatherAsset != activeWeatherAsset) {
            activeWeatherAsset = desiredWeatherAsset
            runCatching { weatherPlayer?.stop(); weatherPlayer?.release() }
            weatherPlayer = if (desiredWeatherAsset.isNotEmpty()) createLoopPlayer(desiredWeatherAsset, 0.02f) else null
            lastWeatherVol = -1f
        }
        val targetOcean = when {
            theater.isBioluminescent -> 0.15f
            theater.isArcticIce -> 0.18f
            else -> (0.21f + (sim.waveAmp - 0.85f).coerceIn(0f, 0.6f) * 0.12f).coerceIn(0.17f, 0.32f)
        }
        val targetWeather = when (desiredWeatherAsset) {
            "amb_storm_rain.wav" -> (0.15f + max(sim.rainAmt, sim.stormAmt) * 0.24f).coerceIn(0.13f, 0.38f)
            "amb_arctic_wind.wav" -> (0.17f + sim.snowAmt * 0.14f).coerceIn(0.15f, 0.31f)
            "amb_volcanic_rumble.wav" -> 0.23f
            "amb_abyss_deep.wav" -> 0.25f
            "amb_tropical_breeze.wav" -> 0.21f
            "amb_night_sea.wav" -> 0.19f
            else -> 0f
        }
        if (abs(targetOcean - lastOceanVol) > 0.025f) {
            lastOceanVol = targetOcean
            runCatching { oceanPlayer?.setVolume(targetOcean, targetOcean) }
        }
        if (weatherPlayer != null && abs(targetWeather - lastWeatherVol) > 0.025f) {
            lastWeatherVol = targetWeather
            runCatching { weatherPlayer?.setVolume(targetWeather, targetWeather) }
        }
    }

    private fun isClipReady(clipId: String): Boolean =
        readyAssetMp3s.containsKey(clipId) || readyCachedWavs.containsKey(clipId)

    fun playRadioCategory(
        category: NavalRadioCategory,
        volume: Float = 0.72f,
        priority: Int = 2,
        minGapMs: Long = 1800L,
        preferredClipId: String? = null
    ) {
        if (!prepared || released || !enabled) return
        val now = System.currentTimeMillis()
        if (radioBusy && (now - radioStartedMs > 13000L)) {
            radioBusy = false
            radioCurrentPriority = 0
        }
        if (radioBusy && priority <= radioCurrentPriority) return
        if (!radioBusy && (now - lastRadioMs < minGapMs)) return

        val allInCat = clipsByCategory[category].orEmpty()
        val readyPool = allInCat.filter { isClipReady(it) }
        if (readyPool.isEmpty()) return

        val hist = recentHistory.computeIfAbsent(category) { ArrayDeque() }
        val chosenId = when {
            preferredClipId != null && preferredClipId in readyPool && !hist.contains(preferredClipId) -> preferredClipId
            else -> {
                val fresh = readyPool.filter { !hist.contains(it) }.ifEmpty { readyPool }
                fresh[Random.nextInt(fresh.size)]
            }
        }
        hist.addLast(chosenId)
        val maxRemember = (readyPool.size - 1).coerceIn(1, 3)
        while (hist.size > maxRemember) hist.pollFirst()

        lastRadioMs = now
        radioBusy = true
        radioCurrentPriority = priority
        radioStartedMs = now

        val assetPath = readyAssetMp3s[chosenId]
        val cachedFile = if (assetPath == null) readyCachedWavs[chosenId] else null
        val vol = volume.coerceIn(0.08f, 1.0f)

        radioPlayExecutor.execute {
            if (released || !enabled) {
                radioBusy = false
                radioCurrentPriority = 0
                return@execute
            }
            val started = runCatching {
                val mp = radioPlayer ?: MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setOnCompletionListener {
                        radioBusy = false
                        radioCurrentPriority = 0
                    }
                    setOnErrorListener { _, _, _ ->
                        radioBusy = false
                        radioCurrentPriority = 0
                        true
                    }
                }.also { radioPlayer = it }

                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                if (assetPath != null) {
                    appCtx.assets.openFd(assetPath).use { afd ->
                        mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                } else if (cachedFile != null && cachedFile.exists()) {
                    mp.setDataSource(cachedFile.absolutePath)
                } else {
                    return@runCatching false
                }
                mp.setVolume(vol, vol)
                mp.prepare()
                if (!released && enabled) {
                    mp.start()
                    true
                } else false
            }.getOrDefault(false)

            if (!started) {
                radioBusy = false
                radioCurrentPriority = 0
            }
        }
    }

    fun playClip(assetName: String, volume: Float = 0.65f, rate: Float = 1.0f, priority: Int = 1) {
        if (!prepared || released || !enabled) return
        val id = sfxIds[assetName] ?: return
        runCatching {
            val v = volume.coerceIn(0.05f, 1.0f)
            soundPool?.play(id, v, v, priority, 0, rate.coerceIn(0.85f, 1.15f))
        }
    }

    fun playPredationSplash(volume: Float = 0.28f) {
        val now = System.currentTimeMillis()
        if (now - lastSplashMs < 2400L) return
        lastSplashMs = now
        playClip("env_predation_splash.wav", volume = volume, rate = 0.92f + Random.nextFloat() * 0.16f, priority = 1)
    }

    fun playEnvCall(assetName: String, volume: Float = 0.30f, minGapMs: Long = 5200L) {
        val now = System.currentTimeMillis()
        if (now - lastEnvMs < minGapMs) return
        lastEnvMs = now
        playClip(assetName, volume = volume, rate = 0.94f + Random.nextFloat() * 0.12f, priority = 1)
    }

    fun playAtmoCue(candidates: List<Pair<String, Float>>, minGapMs: Long = 5800L) {
        if (!prepared || released || !enabled || candidates.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastAtmoMs < minGapMs) return
        val fresh = candidates.filter { !recentEnvClips.contains(it.first) }.ifEmpty { candidates }
        val (clip, vol) = fresh[Random.nextInt(fresh.size)]
        recentEnvClips.addLast(clip)
        while (recentEnvClips.size > 6) recentEnvClips.pollFirst()
        lastAtmoMs = now
        playClip(clip, volume = vol, rate = 0.94f + Random.nextFloat() * 0.12f, priority = 1)
    }

    fun release() {
        if (released) return
        released = true
        radioBusy = false
        Handler(Looper.getMainLooper()).post {
            runCatching { tts?.stop(); tts?.shutdown() }
            tts = null
        }
        runCatching { dspExecutor.shutdownNow() }
        runCatching {
            radioPlayExecutor.execute {
                runCatching { radioPlayer?.stop(); radioPlayer?.release() }
                radioPlayer = null
            }
            radioPlayExecutor.shutdown()
        }
        runCatching { oceanPlayer?.stop(); oceanPlayer?.release() }
        runCatching { weatherPlayer?.stop(); weatherPlayer?.release() }
        runCatching { soundPool?.release() }
        oceanPlayer = null
        weatherPlayer = null
        soundPool = null
        sfxIds.clear()
        pendingLoads.clear()
    }
}

private class NavalBattleController(
    val ctx: Context,
    val scope: CoroutineScope,
    val onHaptic: (HapticFeedbackType) -> Unit,
    val onShake: (Float) -> Unit,
    var isEn: Boolean
) {
    var stage by mutableIntStateOf(1)
    private val sessionTheaterOrder: List<Int> = NAVAL_THEATERS.indices.shuffled()
    var battleSeed by mutableLongStateOf(System.nanoTime() xor Random.nextLong())
    var sfxOn by mutableStateOf(ArcadeOfflineSoundBank.enabled)
    val audioEngine = NavalAudioAtmosphereEngine(ctx.applicationContext)
    private var nextRadioChatterSec: Float = 11f
    private var nextWildlifeAudioSec: Float = 6.5f
    private var nextAtmosphereAudioSec: Float = 4.5f
    private var nextFireCrackleSec: Float = 5.0f
    private var lastAmbUpdateSec: Float = 0f
    var cameraAngle by mutableStateOf(NavalCameraAngle.TACTICAL_TOP)

    fun biomeForBattle(st: Int): NavalTheaterBiome =
        NAVAL_THEATERS[sessionTheaterOrder[(st - 1).coerceAtLeast(0) % sessionTheaterOrder.size]]

    var theater: NavalTheaterBiome = biomeForBattle(1)
    var envProfile: StageEnvProfile = buildStageEnvProfile(1, theater, battleSeed)
    var seabedProps: List<AmbientSeabedProp> = buildBiomeSeabedProps(theater.region, battleSeed)
    var seabedBubbles: List<AmbientSeabedBubble> = buildBiomeSeabedBubbles(theater.region, battleSeed)

    var liveWeatherLabel by mutableStateOf(theater.weatherCycle.first().label(isEn))
    var hudSkyTop by mutableStateOf(NavalSeaAtmosphere.DAYLIGHT.skyTop)
    var hudSkyBot by mutableStateOf(NavalSeaAtmosphere.DAYLIGHT.skyBot)

    val sim = NavalSim60Fps(cameraAngle.tilt)
    var enemyAlertBanner by mutableStateOf(false)
    var myFleetUnderFire by mutableStateOf(false)

    var gridSize by mutableIntStateOf(BattleshipGenerator.gridSizeForStage(1))
    var enemyShips by mutableStateOf<List<NavalShip>>(emptyList())
    var playerShips by mutableStateOf<List<NavalShip>>(emptyList())
    var seaFeatures by mutableStateOf<List<GridSeaFeature>>(emptyList())

    var enemyFog by mutableStateOf(Array(9) { IntArray(9) })
    var playerHits by mutableStateOf(Array(9) { IntArray(9) })
    var showPlayerBoard by mutableStateOf(false)

    var sonarCharges by mutableIntStateOf(1)
    var torpedoCharges by mutableIntStateOf(1)
    var salvoCharges by mutableIntStateOf(0)
    var airstrikeCharges by mutableIntStateOf(0)
    var satelliteCharges by mutableIntStateOf(0)
    var activeWeapon by mutableStateOf("CANNON")

    var enemySonarCharges by mutableIntStateOf(0)
    var enemyTorpedoCharges by mutableIntStateOf(0)
    var enemySalvoCharges by mutableIntStateOf(0)
    var enemyJetsCharges by mutableIntStateOf(0)
    var enemySatCharges by mutableIntStateOf(0)
    var enemySpecialCooldown by mutableIntStateOf(0)
    var autoReturnToEnemyBoard by mutableStateOf(false)

    var hitStreak by mutableIntStateOf(0)
    var turnHitsInRow by mutableIntStateOf(0)
    var enemyTurnCounter by mutableIntStateOf(0)
    var shotsFired by mutableIntStateOf(0)
    var totalHits by mutableIntStateOf(0)
    var battleScore by mutableIntStateOf(0)
    var playerTurn by mutableStateOf(true)
    var battleStatus by mutableStateOf("PLAYING")
    var bannerMsg by mutableStateOf("")
    var targetReticleCell by mutableStateOf<Pair<Int, Int>?>(null)
    var lastWeaponTapMs by mutableLongStateOf(0L)

    val enemySinkAnims = HashMap<Int, Float>()
    val playerSinkAnims = HashMap<Int, Float>()

    val missiles = mutableListOf<IncomingMissile3D>()
    val launchBursts = mutableListOf<MissileLaunchBurst3D>()
    val torpedoes = mutableListOf<UnderwaterTorpedo>()
    val jetSquadrons = mutableListOf<FighterJetSquadron3D>()
    val geysers = mutableListOf<WaterGeyser3D>()
    val explosions = mutableListOf<ExplosionBurst3D>()
    val smokePuffs = mutableListOf<SmokePuff3D>()
    val sonarPulses = mutableListOf<SonarPulse3D>()
    val callouts = mutableListOf<CombatCallout3D>()
    val sparks = mutableListOf<ArcadeSpark>()
    val ripples = mutableListOf<ArcadeRipple>()
    val wakeRings = mutableListOf<NavalWakeRing>()
    val cellLocks = mutableListOf<NavalCellLockAnim>()

    val rainDrops = List(60) { StormRainDrop(Random.nextFloat(), Random.nextFloat(), 1.35f + Random.nextFloat() * 1.0f, 14f + Random.nextFloat() * 14f) }
    val snowFlakes = List(46) { AmbientSnowFlake(Random.nextFloat(), Random.nextFloat(), 0.085f + Random.nextFloat() * 0.09f, Random.nextFloat() * 6.28f, 1.3f + Random.nextFloat() * 1.9f) }
    val emberMotes = List(26) { AmbientEmberMote(Random.nextFloat(), Random.nextFloat(), 0.045f + Random.nextFloat() * 0.055f, Random.nextFloat() * 6.28f, 1.4f + Random.nextFloat() * 1.8f) }
    val mistBanks = List(5) { i -> AmbientMistBank(i * 0.24f, 0.14f + i * 0.18f, 0.006f + (i % 3) * 0.003f, 0.34f + (i % 2) * 0.12f, 0.72f + (i % 2) * 0.22f) }
    val seaBirds = List(5) { i ->
        AmbientSeaBird(
            xNorm = (0.12f + i * 0.20f) % 0.92f,
            yNorm = (0.14f + i * 0.19f) % 0.88f,
            headingRad = if (i % 2 == 0) (0.28f + i * 0.45f) else (2.82f - i * 0.35f),
            speed = 0.048f + (i % 2) * 0.015f,
            turnRate = (if (i % 2 == 0) 0.18f else -0.18f),
            targetTurnRate = (if (i % 2 == 0) 0.20f else -0.20f),
            turnTimerSec = 1.6f + i * 0.9f,
            wingPhase = i * 2.1f,
            flapBurstSec = 1.4f + (i % 2) * 0.6f,
            glideTimerSec = 0f,
            altitude = 0.84f + (i % 3) * 0.12f,
            scale = 0.86f + (i % 2) * 0.14f,
            birdKind = 0
        )
    }
    val jumpingDolphins = List(4) { i ->
        val y0 = when (i) { 0 -> 0.18f; 1 -> 0.82f; 2 -> 0.34f; else -> 0.68f }
        AmbientJumpingDolphin(
            xNorm = (0.18f + i * 0.21f) % 0.86f,
            yNorm = y0,
            baseYNorm = y0,
            headingRad = if (i % 2 == 0) (0.20f + i * 0.35f) else (2.95f - i * 0.30f),
            speed = 0.044f + (i % 2) * 0.008f,
            turnRate = 0f,
            targetTurnRate = if (i % 2 == 0) 0.22f else -0.22f,
            steerTimerSec = 1.4f + i * 0.7f,
            swimAnimPhase = i * 1.0f,
            jumpTimer = -1f,
            cooldownSec = 1.6f + i * 2.8f,
            scale = 0.92f + (i % 2) * 0.12f
        )
    }
    val surfaceSplashes = mutableListOf<AmbientSurfaceSplash>()
    val predationFx = mutableListOf<AmbientPredationVfx>()
    val fishSchools = List(8) { i ->
        val forms = FishSchoolFormation.entries
        AmbientFishSchool(
            xNorm = (0.14f + i * 0.13f) % 0.84f,
            yNorm = (0.16f + i * 0.15f) % 0.82f,
            headingRad = (i * 0.92f) % (2f * PI.toFloat()),
            speed = 0.024f + (i % 3) * 0.005f,
            turnRate = 0f,
            targetTurnRate = if (i % 2 == 0) 0.18f else -0.18f,
            steerTimerSec = 1.6f + i * 0.55f,
            kind = i % 7,
            scale = 0.88f + (i % 3) * 0.12f,
            phase = i * 1.3f,
            formation = forms[i % forms.size],
            formationTimerSec = 5.0f + i * 1.8f,
            swirlDir = if (i % 2 == 0) 1f else -1f,
            splitTimerSec = 7.5f + i * 2.4f
        ).apply {
            val fishCount = 15 + (i % 4) * 3 // 15..24 individual living fish per school
            populateMembers(fishCount, seedOffset = i + 1)
        }
    }
    val seabedCrabs = List(10) { i ->
        AmbientSeabedCrab(
            xNorm = (0.16f + i * 0.17f) % 0.86f,
            yNorm = (0.22f + i * 0.16f) % 0.82f,
            headingRad = (i * 1.25f) % (2f * PI.toFloat()),
            speed = 0.009f + (i % 2) * 0.004f,
            moveTimerSec = 1.8f + i * 0.5f,
            pauseTimerSec = (i % 2) * 1.4f,
            scale = 0.84f + (i % 3) * 0.14f,
            phase = i * 1.9f
        )
    }
    val marineLife = List(34) { i ->
        val spd = 0.018f + (i % 5) * 0.0045f
        AmbientMarineCreature(
            xNorm = (0.08f + i * 0.173f) % 0.84f + 0.06f,
            yNorm = (0.07f + i * 0.211f) % 0.84f + 0.06f,
            headingRad = (i * 0.91f) % (2f * PI.toFloat()),
            speed = spd,
            baseSpeed = spd,
            turnRate = 0f,
            targetTurnRate = if (i % 2 == 0) 0.16f else -0.16f,
            steerTimerSec = 1.5f + (i % 5) * 0.7f,
            depth = 0.14f + (i % 4) * 0.17f,
            targetDepth = 0.14f + ((i + 2) % 4) * 0.17f,
            swimAnimPhase = (i * 0.73f) % 4f,
            species = i % 22,
            scale = 0.82f + (i % 3) * 0.13f,
            phase = i * 1.43f
        )
    }
    val whitecaps = List(16) {
        AmbientWhitecap(
            xNorm = Random.nextFloat(),
            yNorm = Random.nextFloat(),
            life = Random.nextFloat() * 3.2f,
            maxLife = 2.6f + Random.nextFloat() * 2.2f,
            widthDp = 10f + Random.nextFloat() * 16f,
            driftSpeed = 0.014f + Random.nextFloat() * 0.014f
        )
    }
    val clouds = List(4) { i -> AmbientCloud(i * 0.28f, 0.12f + i * 0.22f, 0.009f + i * 0.0025f, 0.003f + (i % 2) * 0.0015f, 0.24f + (i % 2) * 0.08f, variantIdx = i) }
    val heliState = HeliPatrolState()
    val rhibBoat = AmbientPatrolBoat()
    val kelpPatches = List(7) { i ->
        AmbientDriftingKelp(
            xNorm = (0.12f + i * 0.14f) % 0.92f,
            yNorm = (0.09f + i * 0.15f) % 0.90f,
            rotDeg = (i * 53f) % 360f,
            scale = 0.78f + (i % 3) * 0.18f,
            variant = i % 2
        )
    }

    var frameTick by mutableLongStateOf(0L)
    var boardW: Float = 1f
    var boardH: Float = 1f

    val chartPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val calloutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    val texPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val shipPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val sunkShipFilter = PorterDuffColorFilter(0xFFB89898.toInt(), PorterDuff.Mode.MULTIPLY)
    val seabedSubmergedFilter = PorterDuffColorFilter(0xFF6BA6BE.toInt(), PorterDuff.Mode.MULTIPLY)
    val midDepthFilter = PorterDuffColorFilter(0x1E084664.toInt(), PorterDuff.Mode.SRC_ATOP)
    val deepDepthFilter = PorterDuffColorFilter(0x38053048.toInt(), PorterDuff.Mode.SRC_ATOP)
    val enemySonarTintFilter = PorterDuffColorFilter(0xFFFF5268.toInt(), PorterDuff.Mode.MULTIPLY)
    val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val oceanMatA = AndroidMatrix()
    val oceanMatB = AndroidMatrix()
    val spriteRect = RectF()

    val accuracyPct: Int
        get() = if (shotsFired > 0) ((totalHits.toFloat() / shotsFired.toFloat()) * 100f).roundToInt().coerceIn(0, 100) else 100

    // Gradual Player Special Weapon Unlock Milestones (starting at Stage 50!)
    val hasSonarUnlocked: Boolean get() = stage >= 50
    val hasTorpedoUnlocked: Boolean get() = stage >= 54
    val hasSalvoUnlocked: Boolean get() = stage >= 58
    val hasJetsUnlocked: Boolean get() = stage >= 62
    val hasSatelliteUnlocked: Boolean get() = stage >= 66

    /**
     * Spawns a V13 animated missile with distance-calibrated flight time and a 4-frame VLS Launch Blast!
     */
    fun spawnAnimatedMissile(
        startGx: Float,
        startGy: Float,
        targetC: Int,
        targetR: Int,
        peakZ: Float,
        isEnemyShell: Boolean,
        isSalvo: Boolean
    ) {
        val tx = targetC + 0.5f
        val ty = targetR + 0.5f
        val dist = hypot(tx - startGx, ty - startGy)
        val dur = (0.56f + dist * 0.042f).coerceIn(0.62f, 0.90f)
        missiles.add(
            IncomingMissile3D(
                startGx = startGx,
                startGy = startGy,
                targetGx = tx,
                targetGy = ty,
                targetC = targetC,
                targetR = targetR,
                peakZ = peakZ,
                isEnemyShell = isEnemyShell,
                isSalvo = isSalvo,
                progress = 0f,
                durationSec = dur,
                animPhase = Random.nextFloat() * 4f,
                smokeAccum = 0f
            )
        )
        launchBursts.add(
            MissileLaunchBurst3D(
                gx = startGx,
                gy = startGy,
                isEnemy = isEnemyShell
            )
        )
    }

    /**
     * Computes realistic 3-Phase Ballistic Launch -> Cruise -> Steep Terminal Dive coordinates:
     * Returns (gx, gy, gz, divePhase[0..1]).
     */
    private fun evalMissileTrajectory(m: IncomingMissile3D, rawP: Float): FloatArray {
        val p = rawP.coerceIn(0f, 1f)
        // Booster acceleration out of VLS + steady supersonic cruise + gravity-accelerated terminal plunge!
        val u = (p * 0.72f + p * p * 0.28f).coerceIn(0f, 1f)
        val mgx = m.startGx + (m.targetGx - m.startGx) * u
        val mgy = m.startGy + (m.targetGy - m.startGy) * u
        val mgz = when {
            p < 0.20f -> {
                val t = (p / 0.20f).coerceIn(0f, 1f)
                m.peakZ * sin(t * PI * 0.5).toFloat()
            }
            p < 0.56f -> {
                val t = ((p - 0.20f) / 0.36f).coerceIn(0f, 1f)
                m.peakZ * (1.0f - 0.06f * t)
            }
            else -> {
                val d = ((p - 0.56f) / 0.44f).coerceIn(0f, 1f)
                m.peakZ * 0.94f * cos(d * PI * 0.5).toFloat().coerceAtLeast(0f).pow(1.48f)
            }
        }
        val divePhase = ((p - 0.54f) / 0.46f).coerceIn(0f, 1f)
        return floatArrayOf(mgx, mgy, mgz, divePhase)
    }

    fun isShipSunk(ship: NavalShip, board: Array<IntArray>): Boolean =
        ship.cells.all { (c, r) -> board[r][c] == 2 }

    // 3-Stage Sinking Lifecycle: 1.0f while burning afloat or freshly sunk -> smoothly fades to 0.0f as the hull plunges onto the ocean floor!
    fun cellFireIntensity(c: Int, r: Int, onPlayerBoard: Boolean): Float {
        val ships = if (onPlayerBoard) playerShips else enemyShips
        val board = if (onPlayerBoard) playerHits else enemyFog
        val sinkMap = if (onPlayerBoard) playerSinkAnims else enemySinkAnims
        val owner = ships.firstOrNull { s -> s.cells.any { it.first == c && it.second == r } } ?: return 1f
        if (!isShipSunk(owner, board)) return 1f
        val sp = (sinkMap[owner.id] ?: 1f).coerceIn(0f, 1f)
        return ((0.76f - sp) / 0.28f).coerceIn(0f, 1f)
    }

    fun spawnSeaFx3D(c: Int, r: Int, isHit: Boolean, isSink: Boolean) {
        val pt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, if (isHit) 0.08f else 0.01f, gridSize, boardW, boardH, sim.smoothTilt)
        val px = pt.x; val py = pt.y
        val cellPx = Battleship3DProjection.gridSpan(boardW, boardH) / gridSize.toFloat()
        if (isHit) {
            sim.blastLightFlash = if (isSink) 1.0f else 0.72f
            sim.camShakeMag = max(sim.camShakeMag, if (isSink) 13f else 7.5f)
            sim.camZoomPunch = max(sim.camZoomPunch, if (isSink) 0.036f else 0.018f)
            sim.blastLightGx = c + 0.5f; sim.blastLightGy = r + 0.5f
            explosions.add(ExplosionBurst3D(c + 0.5f, r + 0.5f, 0.14f, scale = if (isSink) 1.55f else 1.05f, progress = 0f))

            val fireCnt = if (isSink) 36 else 20
            for (i in 0 until fireCnt) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * (if (isSink) 340f else 220f) + 55f
                val col = when (i % 3) { 0 -> Color(0xFFFFFDE7); 1 -> Color(0xFFFF9100); else -> Color(0xFFFF3D00) }
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 95f, 1f, Random.nextFloat() * 3.8f + 1.6f, col))
            }
            for (i in 0 until (if (isSink) 9 else 5)) {
                smokePuffs.add(
                    SmokePuff3D(
                        x = px + (Random.nextFloat() - 0.5f) * cellPx * 0.48f,
                        y = py + (Random.nextFloat() - 0.5f) * cellPx * 0.25f,
                        vx = 12f + (Random.nextFloat() - 0.35f) * 30f,
                        vy = -(45f + Random.nextFloat() * 52f),
                        sizePx = cellPx * (0.50f + Random.nextFloat() * 0.34f),
                        rotationDeg = Random.nextFloat() * 360f,
                        rotSpeed = (Random.nextFloat() - 0.5f) * 44f,
                        life = 1f
                    )
                )
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * (if (isSink) 3.2f else 1.9f), Color(0xFFFF9100)))
        } else {
            geysers.add(WaterGeyser3D(c + 0.5f, r + 0.5f, progress = 0f, maxHeightZ = 1.40f))
            for (i in 0 until 15) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * 140f + 35f
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 110f, 0.85f, Random.nextFloat() * 3.0f + 1.4f, Color(0xFFE0F2FE)))
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * 1.40f, Color(0xFFE0F2FE)))
            ripples.add(ArcadeRipple(px, py, 0.24f, cellPx * 1.95f, Color(0xFF7DD3FC)))
        }
        if (sparks.size > 220) sparks.subList(0, sparks.size - 220).clear()
        if (smokePuffs.size > 80) smokePuffs.subList(0, smokePuffs.size - 80).clear()
    }

    fun triggerShipSinkingSequence(ship: NavalShip, isEnemy: Boolean) {
        val map = if (isEnemy) enemySinkAnims else playerSinkAnims
        if (!map.containsKey(ship.id)) {
            map[ship.id] = 0.01f
            audioEngine.playClip("env_sinking_hull_groan.wav", volume = 0.56f, rate = 0.94f + Random.nextFloat() * 0.12f, priority = 2)
        }
        scope.launch {
            for ((idx, cellPt) in ship.cells.withIndex()) {
                if (idx > 0) delay(165L)
                if ((isEnemy && !showPlayerBoard) || (!isEnemy && showPlayerBoard)) {
                    spawnSeaFx3D(cellPt.first, cellPt.second, isHit = true, isSink = true)
                }
            }
        }
    }

    fun configureBiomeEcosystem(st: Int, seed: Long) {
        val th = biomeForBattle(st)
        val prof = buildStageEnvProfile(st, th, seed)
        sim.weatherPhase = prof.weatherStartOffset * th.weatherCycle.size.toFloat()
        sim.lastTintKey = -1

        // Assign strictly region-authentic aerial bird species:
        // 0=Coastal Seagull, 1=Scarlet Macaw Parrot (Tropical only!), 2=Keel-Billed Toucan (Tropical only!), 3=Wandering Albatross (Polar/Oceanic/Volcanic!)
        for ((idx, b) in seaBirds.withIndex()) {
            b.huntState = BirdHuntState.SOARING
            b.hasCaughtFish = false
            b.targetSchoolIdx = -1
            b.hunger = 0.12f + (idx % 4) * 0.14f
            b.digestCooldownSec = 7f + idx * 10f
            b.birdKind = when (th.region) {
                BiomeRegion.TROPICAL, BiomeRegion.MANGROVE_DELTA, BiomeRegion.CARIBBEAN_PIRATE, BiomeRegion.GREAT_BARRIER_REEF -> if (idx % 2 == 0) 1 else 2 // Scarlet Macaws & Toucans in tropical/mangrove/Caribbean skies!
                BiomeRegion.ANTARCTIC, BiomeRegion.VOLCANIC, BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> 3 // Wandering Albatross
                BiomeRegion.ARCTIC, BiomeRegion.FJORD, BiomeRegion.ATLANTIC, BiomeRegion.KELP_FOREST, BiomeRegion.NORTH_SEA_OILFIELD, BiomeRegion.JAPAN_ARCHIPELAGO -> if (idx % 2 == 0) 3 else 0 // Albatross + Coastal Seagulls
                BiomeRegion.MEDITERRANEAN, BiomeRegion.DESERT, BiomeRegion.ANCIENT_ATLANTIS -> 0 // Coastal Seagulls ONLY!
            }
        }
        // Assign strictly geographic biome-authentic marine ecosystem across 34 animated creatures (22 species!):
        // 0=Whale, 1=Manta, 2=Shark, 3=Turtle, 4=Orca, 5=BiolumJelly, 6=AntarcticPenguin, 7=Swordfish,
        // 8=Octopus, 9=EagleRay, 10=Hammerhead, 11=Seal, 12=BiolumSquid, 13=ArcticBeluga,
        // 14=ArcticNarwhal, 15=ArcticWalrus, 16=WhaleShark, 17=Lionfish, 18=MorayEel, 19=Dugong, 20=Anglerfish, 21=GiantOarfish
        val speciesPool: IntArray = when (th.region) {
            BiomeRegion.ARCTIC -> intArrayOf(
                14, 15, 13, 11, 4, 0, 14, 15, 11, 13, 4, 14, 15, 11, 13, 0, 4,
                14, 15, 11, 13, 4, 14, 15, 11, 13, 0, 4, 14, 15, 11, 13, 4, 14
            ) // Strictly North Pole: Narwhals, Walruses, Belugas, Orcas, Spotted Seals, Bowhead Whales
            BiomeRegion.ANTARCTIC -> intArrayOf(
                6, 6, 4, 11, 0, 6, 6, 11, 4, 6, 0, 6, 11, 6, 4, 6, 11,
                6, 4, 6, 0, 11, 6, 6, 4, 11, 6, 6, 4, 0, 6, 11, 6, 6
            ) // Strictly South Pole: Emperor Penguins, Orcas, Leopard Seals, Humpback Whales
            BiomeRegion.TROPICAL -> intArrayOf(
                16, 17, 18, 3, 1, 9, 17, 8, 19, 10, 3, 17, 18, 9, 1, 2, 16,
                17, 3, 8, 18, 9, 17, 19, 1, 3, 10, 18, 17, 8, 9, 3, 16, 17
            )
            BiomeRegion.DESERT -> intArrayOf(
                19, 17, 16, 18, 9, 3, 17, 10, 8, 19, 1, 17, 18, 3, 9, 2, 16,
                17, 19, 8, 18, 3, 17, 9, 10, 19, 1, 17, 18, 3, 8, 9, 16, 17
            )
            BiomeRegion.MEDITERRANEAN -> intArrayOf(
                8, 3, 7, 18, 9, 2, 8, 3, 0, 7, 18, 9, 8, 3, 7, 2, 18,
                8, 3, 7, 9, 18, 0, 8, 3, 7, 2, 18, 9, 8, 3, 7, 18, 8
            )
            BiomeRegion.FJORD -> intArrayOf(
                4, 11, 14, 0, 11, 4, 2, 14, 11, 4, 0, 11, 14, 4, 11, 2, 0,
                4, 11, 14, 4, 11, 0, 14, 11, 4, 2, 11, 14, 4, 0, 11, 14, 4
            )
            BiomeRegion.VOLCANIC -> intArrayOf(
                20, 21, 12, 18, 10, 5, 8, 2, 20, 21, 12, 18, 10, 5, 20, 8, 12,
                21, 18, 10, 5, 20, 2, 12, 21, 18, 8, 5, 20, 10, 12, 21, 18, 20
            )
            BiomeRegion.BIOLUMINESCENT -> intArrayOf(
                20, 12, 21, 5, 20, 12, 5, 21, 20, 12, 5, 21, 1, 20, 12, 5, 21,
                20, 12, 5, 21, 0, 20, 12, 5, 21, 20, 12, 5, 21, 20, 12, 5, 21
            )
            BiomeRegion.ATLANTIC -> intArrayOf(
                7, 0, 21, 2, 10, 9, 7, 1, 8, 0, 7, 2, 21, 10, 9, 7, 8,
                0, 7, 2, 10, 21, 1, 7, 9, 8, 0, 7, 2, 10, 21, 7, 9, 8
            )
            BiomeRegion.KELP_FOREST -> intArrayOf(
                11, 11, 4, 2, 9, 8, 0, 11, 8, 9, 2, 11, 4, 8, 9, 11, 2,
                11, 8, 4, 9, 0, 11, 8, 2, 11, 9, 8, 4, 11, 2, 8, 9, 11
            ) // Pacific Kelp Forest: Harbor Seals, Orcas, Leopard/White Sharks, Giant Octopus, Bat/Eagle Rays, Gray Whales
            BiomeRegion.MANGROVE_DELTA -> intArrayOf(
                19, 19, 3, 9, 18, 8, 1, 19, 3, 18, 9, 19, 3, 17, 18, 8, 19,
                3, 9, 19, 18, 1, 3, 19, 8, 9, 18, 19, 3, 17, 9, 18, 19, 3
            ) // Mangrove Estuary: Manatees/Dugongs, Green Sea Turtles, Spotted Rays, Moray Eels, Mantas, Reef Octopus
            BiomeRegion.JAPAN_ARCHIPELAGO -> intArrayOf(
                7, 21, 8, 0, 1, 2, 7, 8, 21, 9, 3, 7, 8, 10, 21, 0, 8,
                7, 21, 8, 9, 2, 7, 8, 3, 21, 1, 8, 7, 10, 21, 8, 0, 7
            ) // Japanese Sea: Swordfish, Giant Oarfish, Giant Pacific Octopus, Fin Whales, Hammerheads, Mantas, Turtles
            BiomeRegion.CARIBBEAN_PIRATE -> intArrayOf(
                10, 3, 16, 9, 1, 18, 2, 10, 3, 8, 9, 16, 3, 10, 18, 1, 3,
                10, 9, 2, 3, 16, 8, 10, 18, 3, 9, 1, 10, 3, 2, 8, 16, 3
            ) // Caribbean: Hammerhead Sharks, Sea Turtles, Whale Sharks, Eagle Rays, Mantas, Moray Eels, Reef Sharks
            BiomeRegion.GREAT_BARRIER_REEF -> intArrayOf(
                16, 17, 3, 1, 19, 9, 18, 17, 8, 3, 16, 17, 1, 9, 19, 3, 17,
                18, 8, 16, 17, 3, 1, 9, 17, 19, 18, 3, 8, 16, 17, 9, 1, 3
            ) // Great Barrier Reef: Whale Sharks, Lionfish, Sea Turtles, Giant Mantas, Dugongs, Moray Eels, Eagle Rays
            BiomeRegion.ANCIENT_ATLANTIS -> intArrayOf(
                8, 7, 3, 0, 1, 9, 12, 8, 3, 7, 18, 8, 0, 9, 3, 12, 7,
                8, 1, 3, 7, 18, 8, 9, 0, 3, 12, 8, 7, 1, 3, 18, 8, 7
            ) // Sunken Atlantis: Ancient Octopus, Swordfish, Sea Turtles, Whales, Mantas, Glowing Deep Squid, Morays
            BiomeRegion.NORTH_SEA_OILFIELD -> intArrayOf(
                4, 11, 0, 2, 7, 11, 4, 8, 11, 2, 0, 4, 11, 7, 11, 4, 2,
                11, 0, 4, 8, 11, 2, 7, 4, 11, 0, 11, 4, 2, 8, 11, 4, 11
            ) // North Sea: Orcas, Grey/Harbor Seals, Fin/Blue Whales, North Sea Sharks, Swordfish, Deep Octopus
            BiomeRegion.MARIANA_TRENCH -> intArrayOf(
                20, 20, 12, 21, 5, 20, 12, 21, 5, 20, 12, 5, 21, 20, 12, 5, 21,
                20, 12, 21, 5, 20, 12, 5, 21, 20, 12, 21, 5, 20, 12, 5, 21, 20
            ) // Mariana Trench: Abyssal Anglerfish, Biolum Giant Squid, Giant Oarfish, Deep Luminous Jellyfish
        }
        for ((idx, m) in marineLife.withIndex()) {
            val sp = speciesPool[idx % speciesPool.size]
            m.species = sp
            m.huntState = PredatorHuntState.CRUISING
            m.hunger = 0.10f + (idx % 6) * 0.11f
            m.targetSchoolIdx = -1; m.targetCreatureIdx = -1; m.targetCrabIdx = -1
            m.lungeTimerSec = 0f; m.digestTimerSec = if (idx % 2 == 1) (8f + (idx % 5) * 5f) else 0f
            m.killsThisMeal = 0; m.fleeTimerSec = 0f; m.respawnTimerSec = 0f; m.strikeWindup = false
            m.baseSpeed = when (sp) {
                0, 13, 14, 16, 19 -> 0.015f + (idx % 2) * 0.003f
                15 -> 0.018f + (idx % 2) * 0.003f
                7, 10 -> 0.034f + (idx % 3) * 0.005f
                2, 4 -> 0.029f + (idx % 3) * 0.004f
                6, 11 -> 0.028f + (idx % 2) * 0.005f
                18, 21 -> 0.024f + (idx % 3) * 0.004f
                8, 12, 17, 20 -> 0.017f + (idx % 3) * 0.003f
                5 -> 0.011f + (idx % 2) * 0.003f
                else -> 0.023f + (idx % 3) * 0.004f
            }
            m.speed = m.baseSpeed
            m.scale = when (sp) {
                3, 6, 17 -> 0.84f + (idx % 3) * 0.10f
                5, 20 -> 0.80f + (idx % 3) * 0.14f
                0, 4, 13, 14, 16 -> 0.88f + (idx % 2) * 0.14f
                else -> 0.84f + (idx % 3) * 0.12f
            }
        }
        // Strictly biome-matched Living Fish Schools across 7 distinct multi-angle species!
        // 0=Yellowfin Tuna, 1=Great Barracuda, 2=Royal Blue Tang, 3=Lyretail Anthias, 4=Silver Mackerel/Sardines, 5=Clownfish & Blue Tang, 6=Bioluminescent Lanternfish, 7=Arctic Herring
        val schoolPool: IntArray = when (th.region) {
            BiomeRegion.TROPICAL, BiomeRegion.GREAT_BARRIER_REEF -> intArrayOf(5, 2, 3, 1, 5, 3, 2, 0)
            BiomeRegion.CARIBBEAN_PIRATE -> intArrayOf(5, 1, 2, 3, 1, 5, 2, 4)
            BiomeRegion.MANGROVE_DELTA -> intArrayOf(3, 5, 4, 2, 3, 4, 5, 1)
            BiomeRegion.DESERT -> intArrayOf(3, 2, 5, 1, 3, 2, 0, 5)
            BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> intArrayOf(7, 4, 7, 7, 4, 7, 4, 7)
            BiomeRegion.FJORD, BiomeRegion.NORTH_SEA_OILFIELD -> intArrayOf(7, 4, 0, 7, 4, 0, 7, 4)
            BiomeRegion.KELP_FOREST -> intArrayOf(7, 4, 2, 0, 7, 4, 3, 0)
            BiomeRegion.JAPAN_ARCHIPELAGO -> intArrayOf(0, 3, 4, 2, 0, 7, 3, 4)
            BiomeRegion.MEDITERRANEAN, BiomeRegion.ANCIENT_ATLANTIS -> intArrayOf(0, 4, 1, 3, 0, 4, 1, 2)
            BiomeRegion.ATLANTIC -> intArrayOf(0, 4, 7, 1, 0, 4, 7, 0)
            BiomeRegion.VOLCANIC -> intArrayOf(1, 6, 0, 4, 1, 6, 0, 4)
            BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> intArrayOf(6, 6, 4, 6, 6, 7, 6, 6)
        }
        for ((idx, fs) in fishSchools.withIndex()) {
            fs.kind = schoolPool[idx % schoolPool.size]
            fs.speed = when (fs.kind) { 1 -> 0.035f; 0, 7 -> 0.030f; 4 -> 0.031f; 6 -> 0.025f; 5 -> 0.021f; else -> 0.024f } + (idx % 3) * 0.003f
            val targetCount = when (fs.kind) {
                4 -> 24 // Dense shimmering silver mackerel/sardine shoal
                0, 7 -> 20 // Pelagic yellowfin tuna / herring school
                6 -> 18 // Bioluminescent lanternfish constellation
                1 -> 14 // Sleek great barracuda pack
                else -> 18 // Clownfish / Royal Blue Tang / Lyretail Anthias reef school
            }
            if (fs.members.size != targetCount) {
                fs.populateMembers(targetCount, seedOffset = idx * 31 + fs.kind + 7)
            }
            fs.isSplit = false
            fs.splitTimerSec = 7.0f + idx * 2.3f
            fs.schoolHunger = 0.18f + (idx % 4) * 0.14f
            fs.schoolDigestSec = 8f + idx * 4f
        }
        // Strictly biome-matched Seabed Crawlers (10 creatures: -1=None, 0=Giant Crab, 1=Spiny Rock Lobster, 2=Chambered Nautilus)
        val crawlerPool: IntArray = when (th.region) {
            BiomeRegion.ARCTIC, BiomeRegion.ANTARCTIC -> intArrayOf(-1) // Icy polar floors: no warm-water reef crabs
            BiomeRegion.TROPICAL, BiomeRegion.DESERT, BiomeRegion.GREAT_BARRIER_REEF, BiomeRegion.CARIBBEAN_PIRATE -> intArrayOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0)
            BiomeRegion.MANGROVE_DELTA -> intArrayOf(0, 0, 0, 1, 0, 0, 0, 1, 0, 0) // Mangrove Mud Crabs
            BiomeRegion.MEDITERRANEAN, BiomeRegion.ATLANTIC, BiomeRegion.JAPAN_ARCHIPELAGO -> intArrayOf(1, 0, 1, 1, 0, 1, 0, 1, 1, 0)
            BiomeRegion.FJORD, BiomeRegion.KELP_FOREST, BiomeRegion.NORTH_SEA_OILFIELD -> intArrayOf(1, 1, 1, 0, 1, 1, 1, 0, 1, 1) // Cold-water spiny lobsters & kelp crabs
            BiomeRegion.ANCIENT_ATLANTIS -> intArrayOf(2, 1, 2, 0, 2, 1, 2, 0, 2, 1) // Ancient Nautiluses + Mediterranean Lobsters
            BiomeRegion.VOLCANIC -> intArrayOf(0, 2, 0, 2, 0, 2, 0, 2, 0, 2) // Vent Crabs + Deep Nautiluses
            BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> intArrayOf(2, 2, 2, 2, 2, 2, 2, 2, 2, 2) // Glowing Chambered Nautiluses!
        }
        for ((idx, cr) in seabedCrabs.withIndex()) {
            cr.kind = crawlerPool[idx % crawlerPool.size]
            cr.respawnTimerSec = 0f
            cr.speed = when (cr.kind) { 2 -> 0.014f; 1 -> 0.010f; else -> 0.009f } + (idx % 2) * 0.003f
        }
    }

    fun initCampaign(newStage: Int, fleetSeedOffset: Long = 0L) {
        stage = newStage.coerceIn(1, max(ARCADE_MAX_STAGES, 100))
        val freshSeed = (System.nanoTime() xor Random.nextLong()) + fleetSeedOffset
        battleSeed = freshSeed
        val th = biomeForBattle(stage)
        theater = th
        envProfile = buildStageEnvProfile(stage, th, freshSeed)
        seabedProps = buildBiomeSeabedProps(th.region, freshSeed)
        seabedBubbles = buildBiomeSeabedBubbles(th.region, freshSeed)
        liveWeatherLabel = th.weatherCycle.first().label(isEn)
        configureBiomeEcosystem(stage, freshSeed)
        val n = BattleshipGenerator.gridSizeForStage(stage)
        gridSize = n
        val eShips = BattleshipGenerator.placeFleet(stage, freshSeed xor 0x5A17F321L)
        enemyShips = eShips
        playerShips = BattleshipGenerator.placeFleet(stage, freshSeed xor 0x3C91B445L)
        seaFeatures = BattleshipGenerator.placeSeaFeatures(stage, n, eShips, freshSeed xor 0x77119933L)
        enemyFog = Array(n) { IntArray(n) }
        playerHits = Array(n) { IntArray(n) }
        enemySinkAnims.clear(); playerSinkAnims.clear()
        missiles.clear(); launchBursts.clear(); torpedoes.clear(); jetSquadrons.clear(); sim.satelliteSweep = null
        geysers.clear(); explosions.clear(); smokePuffs.clear(); sonarPulses.clear(); callouts.clear(); sparks.clear(); ripples.clear(); wakeRings.clear(); cellLocks.clear(); surfaceSplashes.clear(); predationFx.clear()
        enemyAlertBanner = false; myFleetUnderFire = false; autoReturnToEnemyBoard = false

        // Player Special Weapons unlock gradually starting at Stage 50!
        // 50+ Sonar | 54+ Torpedo | 58+ Salvo | 62+ Fighter Jets | 66+ Orbital Satellite
        sonarCharges = if (stage >= 50) 1 else 0
        torpedoCharges = if (stage >= 54) 1 else 0
        salvoCharges = if (stage >= 58) 1 else 0
        airstrikeCharges = if (stage >= 62) 1 else 0
        satelliteCharges = if (stage >= 66) 1 else 0
        activeWeapon = "CANNON"

        // Enemy Smart Weapons unlock gradually starting at Stage 60!
        // 60+ Sonar | 64+ Torpedo | 68+ Salvo | 72+ Stealth Jets | 76+ Spy Satellite
        enemySonarCharges = when { stage >= 76 -> 2; stage >= 60 -> 1; else -> 0 }
        enemyTorpedoCharges = when { stage >= 80 -> 2; stage >= 64 -> 1; else -> 0 }
        enemySalvoCharges = when { stage >= 84 -> 2; stage >= 68 -> 1; else -> 0 }
        enemyJetsCharges = when { stage >= 88 -> 2; stage >= 72 -> 1; else -> 0 }
        enemySatCharges = if (stage >= 76) 1 else 0
        enemySpecialCooldown = 1

        hitStreak = 0; turnHitsInRow = 0; enemyTurnCounter = 0; shotsFired = 0; totalHits = 0; battleScore = 0
        targetReticleCell = null; sim.blastLightFlash = 0f; sim.enemyTracerFlash = 0f
        playerTurn = true; showPlayerBoard = false; battleStatus = "PLAYING"
        bannerMsg = when (stage) {
            10 -> if (isEn) "NEW CLASS: Fast 1-cell Attack Gunboats deployed!" else "סוג ספינה חדש: סירות תקיפה מהירות (משבצת אחת) הצטרפו לקרב!"
            30 -> if (isEn) "CAUTION: Hidden Underwater Sea Mines active from this sector!" else "זהירות: מוקשים ימיים נסתרים פוזרו החל משלב זה!"
            50 -> if (isEn) "SPECIAL GEAR UNLOCKED: Tactical Sonar 3×3 online!" else "כלי מיוחד נפתח: סונאר תת-ימי 3×3 זמין!"
            54 -> if (isEn) "SPECIAL GEAR UNLOCKED: Underwater Torpedo online!" else "כלי מיוחד נפתח: טורפדו תת-ימי זמין!"
            55 -> if (isEn) "SUPPLY DROPS ACTIVE: Hit floating crates for repair & gear!" else "חבילות אספקה פעילות: פגע בארגזים צפים לתיקון וחימוש!"
            58 -> if (isEn) "SPECIAL GEAR UNLOCKED: 5-Missile Salvo online!" else "כלי מיוחד נפתח: מטח 5 טילים זמין!"
            60 -> if (isEn) "WARNING: Enemy Armada has unlocked Smart Weapons!" else "אזהרה: צבא האויב הפעיל נשקים מיוחדים!"
            62 -> if (isEn) "SPECIAL GEAR UNLOCKED: Twin Fighter Jets online!" else "כלי מיוחד נפתח: גיחת מטוסי קרב זמינה!"
            66 -> if (isEn) "SPECIAL GEAR UNLOCKED: Orbital Spy Satellite online!" else "כלי מיוחד נפתח: לוויין ריגול מסלולי זמין!"
            else -> if (isEn) "Crimson Armada deployed — strike smart!" else "ארמדת האויב ערוכה בים — תורך לתקוף!"
        }
    }


    fun finishEnemyTurnSmoothly(delayMs: Long = 720L) {
        turnHitsInRow = 0
        if (autoReturnToEnemyBoard) {
            scope.launch {
                delay(delayMs)
                if (battleStatus == "PLAYING") {
                    showPlayerBoard = false
                }
                autoReturnToEnemyBoard = false
                playerTurn = true
            }
        } else {
            playerTurn = true
        }
    }

    fun resolveEnemyImpacts(
        targets: List<Pair<Int, Int>>,
        suppressMissSplashes: Boolean = false,
        endTurnNow: Boolean = true,
        weaponNameHe: String? = null,
        weaponNameEn: String? = null
    ) {
        val n = gridSize
        sim.enemyTracerFlash = 1.0f
        val nextBoard = Array(n) { r -> playerHits[r].clone() }
        var anyEnemyHit = false
        var hitPlayerShip: NavalShip? = null
        var sunkPlayerShip: NavalShip? = null
        var lastCoordStr = ""

        for ((tc, tr) in targets) {
            if (tc !in 0 until n || tr !in 0 until n) continue
            lastCoordStr = "${'A' + tc}${tr + 1}"
            val hitShip = playerShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            if (hitShip != null) {
                nextBoard[tr][tc] = 2
                anyEnemyHit = true
                hitPlayerShip = hitShip
                val sunk = isShipSunk(hitShip, nextBoard)
                if (sunk) sunkPlayerShip = hitShip
                if (showPlayerBoard) {
                    spawnSeaFx3D(tc, tr, isHit = true, isSink = sunk)
                    callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK!" else "טובעה!") else (if (isEn) "HIT!" else "פגיעה!"), Color(0xFFFF5252)))
                }
                if (sunk) triggerShipSinkingSequence(hitShip, isEnemy = false)
            } else {
                if (nextBoard[tr][tc] == 0 || nextBoard[tr][tc] == 3) nextBoard[tr][tc] = 1
                if (showPlayerBoard && !suppressMissSplashes) spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            }
        }
        playerHits = nextBoard

        if (anyEnemyHit) {
            myFleetUnderFire = true
            ArcadeOfflineSoundBank.play(ctx, if (sunkPlayerShip != null) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.88f)
            if (sunkPlayerShip != null) {
                val prefPanicSunk = when (sunkPlayerShip.shipClass) {
                    WarshipClass.SUBMARINE -> "radio_panic_sunk_03"
                    WarshipClass.CARRIER, WarshipClass.BATTLESHIP -> "radio_panic_sunk_04"
                    WarshipClass.DESTROYER -> if (Random.nextBoolean()) "radio_panic_sunk_06" else null
                    else -> null
                }
                audioEngine.playRadioCategory(NavalRadioCategory.PLAYER_SHIP_SUNK, volume = 0.94f, priority = 4, minGapMs = 1000L, preferredClipId = prefPanicSunk)
            } else {
                val prefPanicHit = when (hitPlayerShip?.shipClass) {
                    WarshipClass.CARRIER -> if (Random.nextFloat() < 0.45f) "radio_panic_hit_05" else null
                    WarshipClass.SUBMARINE -> if (Random.nextFloat() < 0.45f) "radio_panic_hit_06" else null
                    else -> null
                }
                audioEngine.playRadioCategory(NavalRadioCategory.PLAYER_SHIP_HIT, volume = 0.88f, priority = 3, minGapMs = 1400L, preferredClipId = prefPanicHit)
            }
            onHaptic(HapticFeedbackType.LongPress)
            onShake(12f)
            val pAlive = playerShips.count { !isShipSunk(it, nextBoard) }
            val wLabel = if (isEn) weaponNameEn else weaponNameHe
            bannerMsg = when {
                sunkPlayerShip != null -> if (isEn) "ALERT! Enemy sunk your ${sunkPlayerShip.nameEn} ($lastCoordStr)! ($pAlive left)" else "אזהרה! האויב הטביע את ה${sunkPlayerShip.nameHe} ב-$lastCoordStr! ($pAlive נותרו)"
                wLabel != null -> if (isEn) "ENEMY $wLabel HIT YOUR FLEET ($lastCoordStr)!" else "$wLabel של האויב פגע בצי שלך ($lastCoordStr)!"
                targets.size > 1 -> if (isEn) "ENEMY BARRAGE HIT YOUR FLEET at $lastCoordStr!" else "מטח האויב פגע בצי שלך ב-$lastCoordStr!"
                else -> if (isEn) "Enemy hit your fleet at $lastCoordStr!" else "האויב פגע בספינה שלך ב-$lastCoordStr!"
            }
            if (playerShips.all { isShipSunk(it, nextBoard) }) {
                battleStatus = "DEFEAT"
                audioEngine.playClip("env_defeat_horn.wav", volume = 0.72f, priority = 3)
            }
        } else {
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.65f)
            val wLabel = if (isEn) weaponNameEn else weaponNameHe
            bannerMsg = when {
                wLabel != null -> if (isEn) "Enemy $wLabel missed! Your turn!" else "$wLabel של האויב החטיא! תורך!"
                targets.size > 1 -> if (isEn) "Enemy ${targets.size}-shell barrage missed! Your turn!" else "מטח האויב (${targets.size} פגזים) החטיא! תורך!"
                else -> if (isEn) "Enemy missed at $lastCoordStr! Your turn!" else "האויב החטיא ב-$lastCoordStr! תורך לירות!"
            }
        }
        if (endTurnNow) finishEnemyTurnSmoothly(if (anyEnemyHit) 850L else 620L)
    }

    fun runEnemyCounterStrike(extraWarning: String? = null) {
        playerTurn = false
        scope.launch {
            delay(440L)
            if (battleStatus != "PLAYING") return@launch
            val n = gridSize
            enemyTurnCounter++
            if (enemySpecialCooldown > 0) enemySpecialCooldown--

            val shotCount = when {
                stage >= 10 && enemyTurnCounter % 5 == 0 -> 3
                stage >= 7 && enemyTurnCounter % 2 == 0 -> 2
                stage >= 3 && enemyTurnCounter % 3 == 0 -> 2
                else -> 1
            }

            val sunkCells = HashSet<Pair<Int, Int>>()
            val remainingLengths = mutableListOf<Int>()
            for (s in playerShips) {
                if (isShipSunk(s, playerHits)) sunkCells.addAll(s.cells) else remainingLengths.add(s.length)
            }

            val plan = BattleshipGenerator.planAdvancedEnemyTurn(
                gridSize = n,
                playerHits = playerHits,
                sunkShipCells = sunkCells,
                remainingShipLengths = remainingLengths,
                stage = stage,
                turnIndex = enemyTurnCounter,
                baseShotCount = shotCount,
                sonarLeft = enemySonarCharges,
                torpedoLeft = enemyTorpedoCharges,
                salvoLeft = enemySalvoCharges,
                jetsLeft = enemyJetsCharges,
                satLeft = enemySatCharges,
                specialReady = (enemySpecialCooldown <= 0)
            )

            // Briefly switch to My Fleet whenever the enemy deploys a Smart Weapon so the player sees the full Crimson Armada strike!
            if (plan.weapon != "CANNON") {
                enemySpecialCooldown = 2
                audioEngine.playRadioCategory(NavalRadioCategory.ENEMY_ALERT, volume = 0.74f, priority = 3, minGapMs = 1600L, preferredClipId = if (Random.nextBoolean()) "radio_alert_01" else "radio_alert_04")
                if (!showPlayerBoard) {
                    autoReturnToEnemyBoard = true
                    showPlayerBoard = true
                }
                sim.enemyTracerFlash = 1.0f
                delay(240L)
                if (battleStatus != "PLAYING") return@launch
            }

            when (plan.weapon) {
                "SONAR" -> {
                    enemySonarCharges = (enemySonarCharges - 1).coerceAtLeast(0)
                    val sc = plan.focusCol; val sr = plan.focusRow
                    sonarPulses.add(SonarPulse3D(sc + 0.5f, sr + 0.5f, 0f, isEnemy = true))
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SONAR, volume = 0.85f, rate = 0.86f)
                    onHaptic(HapticFeedbackType.LongPress)
                    val nextP = Array(n) { r -> playerHits[r].clone() }
                    var found = 0
                    for (dr in -1..1) for (dc in -1..1) {
                        val nc = sc + dc; val nr = sr + dr
                        if (nc in 0 until n && nr in 0 until n && nextP[nr][nc] == 0) {
                            val hasShip = playerShips.any { s -> s.cells.any { it.first == nc && it.second == nr } }
                            if (hasShip) {
                                nextP[nr][nc] = 3; found++
                                callouts.add(CombatCallout3D(nc + 0.5f, nr + 0.5f, if (isEn) "DETECTED!" else "נחשפת!", Color(0xFFFF5252)))
                            } else {
                                nextP[nr][nc] = 1
                            }
                        }
                    }
                    playerHits = nextP
                    bannerMsg = if (found > 0) {
                        if (isEn) "ALERT! Enemy Sonar locked onto $found of your hull sections!" else "אזהרה! סונאר האויב זיהה $found נקודות בצי שלך!"
                    } else {
                        if (isEn) "Enemy Sonar swept empty sea! Your turn!" else "סונאר האויב סרק מים ריקים! תורך!"
                    }
                    finishEnemyTurnSmoothly(950L)
                    return@launch
                }
                "SATELLITE" -> {
                    enemySatCharges = (enemySatCharges - 1).coerceAtLeast(0)
                    sim.satelliteSweep = SatelliteSweepBeam(progress = 0f, revealedDone = false, isEnemy = true)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SATELLITE, volume = 0.88f, rate = 0.88f)
                    onHaptic(HapticFeedbackType.LongPress)
                    bannerMsg = if (isEn) "WARNING! Enemy Orbital Satellite scanning your fleet!" else "אזהרה! לוויין ריגול של האויב סורק את הצי שלך!"
                    return@launch
                }
                "TORPEDO" -> {
                    enemyTorpedoCharges = (enemyTorpedoCharges - 1).coerceAtLeast(0)
                    val col = plan.focusCol
                    var hitRow = -1
                    for (row in 0 until n) {
                        val hasUnhit = playerHits[row][col] != 2 && playerShips.any { s -> s.cells.any { it.first == col && it.second == row } }
                        if (hasUnhit) { hitRow = row; break }
                    }
                    torpedoes.add(UnderwaterTorpedo(col = col, currentGy = -0.25f, stopRow = if (hitRow >= 0) hitRow else (n - 1), hitTarget = (hitRow >= 0), isEnemy = true))
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_TORPEDO, volume = 0.88f, rate = 0.90f)
                    onHaptic(HapticFeedbackType.LongPress)
                    bannerMsg = if (isEn) "ALERT! Enemy Torpedo inbound in column ${'A' + col}!" else "אזהרה! טורפדו אויב דוהר בטור ${'A' + col}!"
                    return@launch
                }
                "JETS" -> {
                    enemyJetsCharges = (enemyJetsCharges - 1).coerceAtLeast(0)
                    val cols = plan.targets.map { it.first }.toMutableList()
                    jetSquadrons.add(FighterJetSquadron3D(rowIndex = plan.focusRow, pendingCols = cols, progress = 0f, isEnemy = true))
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_JET_FLYBY, volume = 0.92f, rate = 0.92f)
                    onHaptic(HapticFeedbackType.LongPress)
                    bannerMsg = if (isEn) "AIR RAID! Enemy Stealth Jets bombing row ${plan.focusRow + 1}!" else "תקיפה אווירית! מטוסי קרב של האויב מפציצים שורה ${plan.focusRow + 1}!"
                    return@launch
                }
                "SALVO" -> {
                    enemySalvoCharges = (enemySalvoCharges - 1).coerceAtLeast(0)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.82f, rate = 0.90f)
                    onHaptic(HapticFeedbackType.LongPress)
                    bannerMsg = if (isEn) "INCOMING! Enemy 5-Rocket Cross Salvo!" else "אזהרה! האויב משגר מטח צלב של 5 רקטות!"
                    for ((idx, pt) in plan.targets.withIndex()) {
                        spawnAnimatedMissile(n * (0.18f + idx * 0.16f), -0.58f, pt.first, pt.second, 2.05f, isEnemyShell = true, isSalvo = true)
                    }
                    return@launch
                }
            }

            // Standard / Multi-Shell Artillery Barrage
            val picks = plan.targets
            if (picks.isEmpty()) { playerTurn = true; return@launch }
            if (picks.size > 1) {
                bannerMsg = extraWarning ?: (if (isEn) "WARNING! Enemy launching ${picks.size}-missile barrage!" else "אזהרה! האויב משגר מטח של ${picks.size} טילים!")
                delay(240L)
            }
            if (showPlayerBoard) {
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.72f)
                for ((idx, pt) in picks.withIndex()) {
                    spawnAnimatedMissile(n * (0.30f + idx * 0.22f), -0.55f, pt.first, pt.second, 1.80f, isEnemyShell = true, isSalvo = (picks.size > 1))
                }
            } else {
                resolveEnemyImpacts(picks)
            }
        }
    }

    fun resolvePlayerMissileImpact(targets: List<Pair<Int, Int>>, fromSpecial: Boolean = false, suppressMissSplashes: Boolean = false) {
        val n = gridSize
        val nextFog = Array(n) { row -> enemyFog[row].clone() }
        val expandedTargets = ArrayDeque<Pair<Int, Int>>()
        targets.forEach { expandedTargets.add(it) }
        val visited = HashSet<Pair<Int, Int>>()

        var anyHit = false
        var anyCrate = false
        var anyMine = false
        var repairedHull = false
        var sunkShip: NavalShip? = null

        // Tick expiring supply crates on enemy board
        for (f in seaFeatures) {
            if (!f.triggered && f.kind == 1) {
                f.turnsLeft--
                if (f.turnsLeft <= 0) f.triggered = true
            }
        }

        while (expandedTargets.isNotEmpty()) {
            val cellPt = expandedTargets.removeFirst()
            if (!visited.add(cellPt)) continue
            val (tc, tr) = cellPt
            if (tc !in 0 until n || tr !in 0 until n) continue

            val feat = seaFeatures.firstOrNull { !it.triggered && it.col == tc && it.row == tr }
            if (feat != null) {
                feat.triggered = true
                if (feat.kind == 0) {
                    // SEA MINE 3x3 CHAIN-REACTION DETONATION (High Risk-Reward: triggers enemy counter-ping!)
                    anyMine = true
                    spawnSeaFx3D(tc, tr, isHit = true, isSink = true)
                    callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "MINE BLAST!" else "פיצוץ מוקש!", Color(0xFFFF5286)))
                    for (dr in -1..1) for (dc in -1..1) {
                        val nc = tc + dc; val nr = tr + dr
                        if (nc in 0 until n && nr in 0 until n && (nc != tc || nr != tr)) expandedTargets.add(nc to nr)
                    }
                } else {
                    // SUPPLY DROP CRATE LOOT: Hull Repair if damaged OR bonus weapon!
                    anyCrate = true
                    battleScore += 300
                    val damagedCell = playerShips.filter { !isShipSunk(it, playerHits) }
                        .flatMap { it.cells }.firstOrNull { (pc, pr) -> playerHits[pr][pc] == 2 }
                    if (damagedCell != null && Random.nextFloat() < 0.50f) {
                        val nextP = Array(n) { r -> playerHits[r].clone() }
                        nextP[damagedCell.second][damagedCell.first] = 0
                        playerHits = nextP
                        repairedHull = true
                        callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 HULL REPAIR!" else "תיקון ספינה!", omniBeatGlassSafeColor(Color(0xFF2EE6A6))))
                    } else {
                        val unlockedLoot = buildList {
                            if (hasSonarUnlocked) add("SONAR")
                            if (hasTorpedoUnlocked) add("TORPEDO")
                            if (hasSalvoUnlocked) add("SALVO")
                            if (hasJetsUnlocked) add("JETS")
                            if (hasSatelliteUnlocked) add("SATELLITE")
                        }
                        when (unlockedLoot.randomOrNull()) {
                            "SONAR" -> { sonarCharges = (sonarCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 SONAR!" else "+1 סונאר!", omniBeatGlassSafeColor(Color(0xFF2EE6A6)))) }
                            "TORPEDO" -> { torpedoCharges = (torpedoCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 TORPEDO!" else "+1 טורפדו!", Color(0xFF38BDF8))) }
                            "SALVO" -> { salvoCharges = (salvoCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 SALVO!" else "+1 מטח!", Color(0xFFFF80AB))) }
                            "JETS" -> { airstrikeCharges = (airstrikeCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 JETS!" else "+1 מטוסים!", Color(0xFFFFD54F))) }
                            "SATELLITE" -> { satelliteCharges = (satelliteCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 SATELLITE!" else "+1 לוויין!", Color(0xFFC084FC))) }
                            else -> { callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, "+300", Color(0xFFFFD54F))) }
                        }
                    }
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_UNLOCK_CHIME, volume = 0.85f)
                }
            }

            val hitShip = enemyShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            if (hitShip != null) {
                if (nextFog[tr][tc] != 2) totalHits++
                nextFog[tr][tc] = 2
                anyHit = true
                val sunk = isShipSunk(hitShip, nextFog)
                if (sunk) sunkShip = hitShip
                spawnSeaFx3D(tc, tr, isHit = true, isSink = sunk)
                val pts = (if (sunk) 250 else 100) * (1 + min(hitStreak, 3))
                battleScore += pts
                callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK! +$pts" else "טובעה! +$pts") else "+$pts", if (sunk) Color(0xFFFFD54F) else Color(0xFFFF9100)))
            } else {
                if (nextFog[tr][tc] != 2) nextFog[tr][tc] = 1
                if (!suppressMissSplashes) spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            }
        }
        enemyFog = nextFog

        if (enemyShips.all { isShipSunk(it, nextFog) }) {
            sunkShip?.let { triggerShipSinkingSequence(it, isEnemy = true) }
            val finalScore = max(battleScore, 300) + stage * 30
            ArcadeProgressStore.updateBestScore(ctx, "battleship", finalScore)
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
            audioEngine.playClip("env_victory_fanfare.wav", volume = 0.76f, priority = 3)
            scope.launch {
                delay(1500L)
                battleStatus = "VICTORY"
            }
            return
        }

        if (anyHit || anyCrate || anyMine) {
            if (anyHit) {
                hitStreak++
                turnHitsInRow++
                sunkShip?.let { triggerShipSinkingSequence(it, isEnemy = true) }
                // Gradual tactical streak rewards (ONLY awards special weapons already unlocked at current stage!)
                if (hitStreak == 4 && hasSalvoUnlocked) {
                    salvoCharges = (salvoCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "4-HIT STREAK! SALVO ARMED!" else "רצף 4 פגיעות! מטח טילים מוכן!"
                } else if ((hitStreak == 5 || (sunkShip != null && sunkShip.length >= 4)) && hasJetsUnlocked) {
                    airstrikeCharges = (airstrikeCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "CAPITAL SHIP SUNK — FIGHTER JETS READY!" else "תקיפת מטוסי קרב מוכנה לשיגור!"
                } else if (hitStreak >= 6 && hitStreak % 2 == 0 && hasSatelliteUnlocked) {
                    satelliteCharges = (satelliteCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "6-HIT STREAK! ORBITAL SATELLITE ONLINE!" else "רצף 6! לוויין ריגול זמין!"
                } else if (sunkShip != null) {
                    if (hasTorpedoUnlocked) {
                        torpedoCharges = (torpedoCharges + 1).coerceAtMost(2)
                        bannerMsg = if (isEn) "SUNK ${sunkShip.nameEn.uppercase()}! (+1 Torpedo)" else "הטבעת ${sunkShip.nameHe}! (+1 טורפדו)"
                    } else {
                        bannerMsg = if (isEn) "SUNK ${sunkShip.nameEn.uppercase()}!" else "הטבעת ${sunkShip.nameHe}!"
                    }
                } else if (hitStreak % 3 == 0 && hasSonarUnlocked) {
                    sonarCharges = (sonarCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "3-HIT STREAK! (+1 Sonar)" else "רצף 3 פגיעות! (+1 סונאר)"
                }
            }
            if (anyHit || anyMine) {
                ArcadeOfflineSoundBank.play(ctx, if (sunkShip != null || anyMine) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.92f)
                when {
                    anyMine -> audioEngine.playRadioCategory(NavalRadioCategory.SPECIAL_MINE, volume = 0.76f, priority = 3, minGapMs = 1400L)
                    sunkShip != null -> {
                        val prefSink = when (sunkShip.shipClass) {
                            WarshipClass.SUBMARINE -> "radio_sunk_03"
                            WarshipClass.CARRIER, WarshipClass.BATTLESHIP -> "radio_sunk_04"
                            else -> null
                        }
                        audioEngine.playRadioCategory(NavalRadioCategory.TARGET_SUNK, volume = 0.78f, priority = 3, minGapMs = 1200L, preferredClipId = prefSink)
                    }
                    anyHit && hitStreak >= 2 -> {
                        audioEngine.playRadioCategory(NavalRadioCategory.HIT_STREAK, volume = 0.76f, priority = 2, minGapMs = 1500L)
                    }
                    anyHit -> {
                        val prefHit = if (Random.nextFloat() < 0.24f) "comms_hit_target" else null
                        audioEngine.playRadioCategory(NavalRadioCategory.HIT_STANDARD, volume = 0.76f, priority = 2, minGapMs = 1500L, preferredClipId = prefHit)
                    }
                }
                onHaptic(HapticFeedbackType.LongPress)
                onShake(14f)
            } else if (anyCrate) {
                audioEngine.playRadioCategory(NavalRadioCategory.SPECIAL_CRATE, volume = 0.72f, priority = 2, minGapMs = 1800L)
            }

            // FAIR TURN PACING:
            // - Detonating a Sea Mine reveals your firing signature -> immediate enemy return fire!
            // - Special weapons (Torpedo/Salvo/Jets) end your turn so the enemy gets a fair response!
            // - Standard direct hit grants MAX 1 bonus shot per turn; after 2 hits in one turn, enemy fires back!
            if (anyMine) {
                val warn = if (isEn) "MINE DETONATED 3×3! Enemy locked onto shockwave!" else "מוקש התפוצץ 3×3! האויב זיהה את ההדף ומשיב אש!"
                bannerMsg = warn
                runEnemyCounterStrike(extraWarning = warn)
            } else if (fromSpecial) {
                if (anyCrate) bannerMsg = if (repairedHull) (if (isEn) "CRATE: Hull Repaired! Enemy returning fire..." else "ארגז אספקה: תוקנה ספינה! האויב משיב אש...") else (if (isEn) "SUPPLY CRATE CAPTURED! Enemy returning fire..." else "אספת ארגז אספקה! האויב משיב אש...")
                runEnemyCounterStrike()
            } else if (anyHit && turnHitsInRow < 2) {
                if (sunkShip == null && hitStreak < 4) {
                    bannerMsg = if (isEn) "DIRECT HIT! 1 Bonus shot (Streak ×$hitStreak)!" else "פגיעה ישירה! יריית בונוס אחת (רצף ×$hitStreak)!"
                }
            } else {
                // Used bonus shot (2 hits in row) or crate-only -> fair enemy counter-strike!
                if (anyCrate && !anyHit) {
                    bannerMsg = if (repairedHull) (if (isEn) "HULL REPAIRED! Enemy returning fire..." else "ספינה תוקנה! האויב משיב אש...") else (if (isEn) "SUPPLY CRATE CAPTURED! Enemy returning fire..." else "אספת ארגז אספקה! האויב משיב אש...")
                } else if (anyHit) {
                    bannerMsg = if (isEn) "Double Hit! Enemy returning fire..." else "פגיעה כפולה! האויב משיב אש..."
                }
                runEnemyCounterStrike()
            }
        } else {
            hitStreak = 0
            turnHitsInRow = 0
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.80f)
            if (Random.nextFloat() < 0.44f) audioEngine.playRadioCategory(NavalRadioCategory.MISS_SPLASH, volume = 0.62f, priority = 2, minGapMs = 4500L)
            onHaptic(HapticFeedbackType.TextHandleMove)
            bannerMsg = if (isEn) "Splash! Enemy returning fire..." else "החטאה במים! האויב משיב אש..."
            runEnemyCounterStrike()
        }
    }


    fun stepFrame(dt: Float, nowNs: Long) {
        sim.timeSec += dt
        sim.radarSweepDeg = (sim.radarSweepDeg + dt * 52f) % 360f
        if (NavalTextureAtlas.ready && sim.atlasFadeAlpha < 1f) {
            sim.atlasFadeAlpha = (sim.atlasFadeAlpha + dt * 1.15f).coerceAtMost(1f)
        }

        // GRADUAL STAGE-DRIVEN WEATHER INTERPOLATION (Smoothly shifts over time per biome — never snaps!)
        val wCycle = theater.weatherCycle
        val wCount = wCycle.size.coerceAtLeast(1)
        sim.weatherPhase = (sim.weatherPhase + dt * envProfile.weatherCycleSpeed) % wCount.toFloat()
        val idxA = kotlin.math.floor(sim.weatherPhase).toInt().coerceIn(0, wCount - 1)
        val idxB = (idxA + 1) % wCount
        val rawFrac = (sim.weatherPhase - kotlin.math.floor(sim.weatherPhase)).coerceIn(0f, 1f)
        // Hold each weather state steadily for 62% of its window, then glide smoothly over the final 38%
        val tBlend = if (rawFrac < 0.62f) 0f else {
            val u = ((rawFrac - 0.62f) / 0.38f).coerceIn(0f, 1f)
            u * u * (3f - 2f * u)
        }
        val wA = wCycle[idxA]; val wB = wCycle[idxB]
        sim.skyTop = lerpCol(wA.skyTop, wB.skyTop, tBlend)
        sim.skyBot = lerpCol(wA.skyBot, wB.skyBot, tBlend)
        sim.oceanOverlay = lerpCol(wA.oceanOverlay, wB.oceanOverlay, tBlend)
        sim.oceanOverlayAlpha = lerpF(wA.oceanOverlayAlpha, wB.oceanOverlayAlpha, tBlend)
        sim.glintColor = lerpCol(wA.glintColor, wB.glintColor, tBlend)
        sim.waveAmp = lerpF(wA.waveAmp, wB.waveAmp, tBlend) * envProfile.windSpeedMult.coerceIn(0.82f, 1.25f)
        sim.rainAmt = lerpF(wA.rainAmt, wB.rainAmt, tBlend)
        sim.snowAmt = lerpF(wA.snowAmt, wB.snowAmt, tBlend)
        sim.fogAmt = lerpF(wA.fogAmt, wB.fogAmt, tBlend)
        sim.auroraAmt = lerpF(wA.auroraAmt, wB.auroraAmt, tBlend)
        sim.nightAmt = lerpF(wA.nightAmt, wB.nightAmt, tBlend)
        sim.stormAmt = lerpF(wA.stormAmt, wB.stormAmt, tBlend)
        sim.sunAmt = lerpF(wA.sunAmt, wB.sunAmt, tBlend)
        sim.emberAmt = if (theater.isVolcanic) (0.55f + 0.45f * sim.nightAmt) else 0f

        // Quantized ColorFilter update (zero per-frame GC allocation!)
        val tr = (lerpF(wA.tintR, wB.tintR, tBlend) * 255f).roundToInt().coerceIn(80, 255)
        val tg = (lerpF(wA.tintG, wB.tintG, tBlend) * 255f).roundToInt().coerceIn(80, 255)
        val tb = (lerpF(wA.tintB, wB.tintB, tBlend) * 255f).roundToInt().coerceIn(80, 255)
        val qKey = ((tr shr 2) shl 12) or ((tg shr 2) shl 6) or (tb shr 2)
        if (qKey != sim.lastTintKey) {
            sim.lastTintKey = qKey
            sim.cachedAtmoFilter = if (tr >= 250 && tg >= 250 && tb >= 250) null
            else PorterDuffColorFilter((0xFF shl 24) or (tr shl 16) or (tg shl 8) or tb, PorterDuff.Mode.MULTIPLY)
            hudSkyTop = sim.skyTop
            hudSkyBot = sim.skyBot
        }
        val activeW = if (tBlend > 0.5f) wB else wA
        val lblNow = activeW.label(isEn)
        if (lblNow != liveWeatherLabel) liveWeatherLabel = lblNow

        sim.smoothTilt += (cameraAngle.tilt - sim.smoothTilt) * (dt * 9.0f).coerceAtMost(1f)
        if (sim.blastLightFlash > 0f) sim.blastLightFlash = (sim.blastLightFlash - dt * 2.4f).coerceAtLeast(0f)
        if (sim.enemyTracerFlash > 0f) sim.enemyTracerFlash = (sim.enemyTracerFlash - dt * 1.8f).coerceAtLeast(0f)
        val alertNow = sim.enemyTracerFlash > 0.18f
        if (alertNow != enemyAlertBanner) enemyAlertBanner = alertNow
        if (sim.cannonRecoilSec > 0f) sim.cannonRecoilSec = (sim.cannonRecoilSec - dt).coerceAtLeast(0f)

        if (sim.camShakeMag > 0.1f) {
            sim.camShakeMag *= exp(-dt * 11.5f)
            sim.camShakeX = sin(sim.timeSec * 62f) * sim.camShakeMag
            sim.camShakeY = cos(sim.timeSec * 53f) * sim.camShakeMag * 0.72f
        } else { sim.camShakeMag = 0f; sim.camShakeX = 0f; sim.camShakeY = 0f }
        if (sim.camZoomPunch > 0.0008f) sim.camZoomPunch *= exp(-dt * 9.0f) else sim.camZoomPunch = 0f

        // Smooth target reticle fade-out once missiles finish flying
        if (missiles.isEmpty() && torpedoes.isEmpty() && jetSquadrons.isEmpty()) {
            if (sim.reticleFade > 0f) sim.reticleFade = (sim.reticleFade - dt * 0.85f).coerceAtLeast(0f)
        }
        // Step full living maritime ecosystem (vessels, wildlife, birds, dolphins, seabed bubbles, snow, embers, mist, clouds)
        stepNavalAmbientEcosystem(
            dt = dt,
            sim = sim,
            theater = theater,
            envProfile = envProfile,
            boardW = boardW,
            boardH = boardH,
            rhibBoat = rhibBoat,
            kelpPatches = kelpPatches,
            seabedBubbles = seabedBubbles,
            seabedCrabs = seabedCrabs,
            fishSchools = fishSchools,
            snowFlakes = snowFlakes,
            emberMotes = emberMotes,
            mistBanks = mistBanks,
            seaBirds = seaBirds,
            jumpingDolphins = jumpingDolphins,
            surfaceSplashes = surfaceSplashes,
            predationFx = predationFx,
            marineLife = marineLife,
            heliState = heliState,
            whitecaps = whitecaps,
            clouds = clouds,
            smokePuffs = smokePuffs,
            torpedoes = torpedoes,
            explosions = explosions,
            gridSizeN = gridSize
        )
        wakeRings.clear()
        val clIt = cellLocks.iterator(); while (clIt.hasNext()) { val cl = clIt.next(); cl.progress += dt * 2.4f; if (cl.progress >= 1f) clIt.remove() }

        for (key in enemySinkAnims.keys.toList()) {
            val cur = enemySinkAnims[key] ?: 0f
            if (cur < 1f) enemySinkAnims[key] = (cur + dt * 0.16f).coerceAtMost(1f)
        }
        for (key in playerSinkAnims.keys.toList()) {
            val cur = playerSinkAnims[key] ?: 0f
            if (cur < 1f) playerSinkAnims[key] = (cur + dt * 0.16f).coerceAtMost(1f)
        }

        // Gradual storm rain & branching fractal lightning (ramps naturally with sim.rainAmt / sim.stormAmt!)
        if (sim.rainAmt > 0.04f) {
            for (rd in rainDrops) {
                rd.yNorm += rd.speed * dt; rd.xNorm -= rd.speed * 0.26f * dt
                if (rd.yNorm > 1.05f) { rd.yNorm = -0.05f; rd.xNorm = Random.nextFloat() * 1.25f }
            }
        }
        if (sim.stormAmt > 0.45f) {
            if (sim.lightningFlash > 0f) sim.lightningFlash = (sim.lightningFlash - dt * 3.4f).coerceAtLeast(0f)
            sim.activeLightning?.let { bolt ->
                bolt.life -= dt * 3.6f
                if (bolt.life <= 0f) sim.activeLightning = null
            }
            sim.nextLightningSec -= dt
            if (sim.nextLightningSec <= 0f) {
                sim.lightningFlash = 1.0f * sim.stormAmt
                sim.activeLightning = generateFractalLightning(boardW.coerceAtLeast(300f), boardH.coerceAtLeast(300f))
                sim.nextLightningSec = 4.2f + Random.nextFloat() * 5.2f
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_THUNDER, volume = 0.36f * sim.stormAmt)
                audioEngine.playClip("env_thunder_distant_roll.wav", volume = (0.48f * sim.stormAmt).coerceIn(0.22f, 0.58f), rate = 0.92f + Random.nextFloat() * 0.16f, priority = 1)
            }
        } else {
            sim.lightningFlash = (sim.lightningFlash - dt * 3.4f).coerceAtLeast(0f)
            if (sim.lightningFlash <= 0f) sim.activeLightning = null
        }

        // Rising smoke & embers ONLY while fire is active; quenched sinking hulls release underwater air bubbles instead!
        val activeGrid = if (showPlayerBoard) playerHits else enemyFog
        val cellPx = Battleship3DProjection.gridSpan(boardW, boardH) / gridSize.toFloat()
        if (Random.nextFloat() < 0.42f) {
            for (r in 0 until gridSize) for (c in 0 until gridSize) {
                if (activeGrid[r][c] == 2) {
                    val fireInt = cellFireIntensity(c, r, showPlayerBoard)
                    if (fireInt > 0.06f && Random.nextFloat() < 0.16f * fireInt) {
                        val spPt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, 0.12f, gridSize, boardW, boardH, sim.smoothTilt)
                        smokePuffs.add(
                            SmokePuff3D(
                                x = spPt.x + (Random.nextFloat() - 0.5f) * 8f,
                                y = spPt.y - cellPx * 0.20f,
                                vx = 14f + (Random.nextFloat() - 0.3f) * 18f,
                                vy = -(36f + Random.nextFloat() * 32f),
                                sizePx = cellPx * (0.36f + Random.nextFloat() * 0.24f) * (0.6f + 0.4f * fireInt),
                                rotationDeg = Random.nextFloat() * 360f,
                                rotSpeed = (Random.nextFloat() - 0.5f) * 35f,
                                life = 0.90f * fireInt
                            )
                        )
                        if (fireInt > 0.35f && Random.nextFloat() < 0.35f * fireInt) {
                            sparks.add(ArcadeSpark(spPt.x, spPt.y - 6f, (Random.nextFloat() - 0.3f) * 32f, -(65f + Random.nextFloat() * 50f), 0.7f, 2.2f, Color(0xFFFFD54F)))
                        }
                    } else if (fireInt <= 0.06f && Random.nextFloat() < 0.025f) {
                        // Occasional subtle underwater air bubble ring rising from the sunken seabed wreck
                        val bPt = Battleship3DProjection.project(c + 0.5f + (Random.nextFloat() - 0.5f) * 0.45f, r + 0.5f + (Random.nextFloat() - 0.5f) * 0.45f, 0f, gridSize, boardW, boardH, sim.smoothTilt)
                        ripples.add(ArcadeRipple(bPt.x, bPt.y, 0f, cellPx * (0.28f + Random.nextFloat() * 0.20f), Color(0x66BAE6FD)))
                    }
                }
            }
        }

        // Step VLS Launch Ignition Bursts (4-frame animated white smoke & fire ring at launch origin!)
        val lbIt = launchBursts.iterator()
        while (lbIt.hasNext()) {
            val lb = lbIt.next()
            lb.progress += dt * 2.15f
            if (lb.progress >= 1f) lbIt.remove()
        }

        // Update Cruise Missiles, Salvo Rockets & Enemy Barrage Shells (V13 3-Phase Launch -> Cruise -> Dive Physics!)
        val mIt = missiles.iterator()
        val playerLanded = mutableListOf<Pair<Int, Int>>()
        val playerWasSalvo = missiles.any { !it.isEnemyShell && it.isSalvo }
        val enemyLanded = mutableListOf<Pair<Int, Int>>()
        val enemyWasSalvo = missiles.any { it.isEnemyShell && it.isSalvo }
        while (mIt.hasNext()) {
            val m = mIt.next()
            m.progress += dt / m.durationSec.coerceAtLeast(0.45f)
            m.animPhase += dt * 26f
            val p = m.progress.coerceIn(0f, 1f)
            if (m.isEnemyShell == showPlayerBoard && p < 0.98f) {
                m.smokeAccum += dt
                val spawnInterval = 0.020f
                while (m.smokeAccum >= spawnInterval) {
                    m.smokeAccum -= spawnInterval
                    val curSt = evalMissileTrajectory(m, p)
                    val nxtSt = evalMissileTrajectory(m, (p + 0.025f).coerceAtMost(1f))
                    val airPt = Battleship3DProjection.project(curSt[0], curSt[1], curSt[2], gridSize, boardW, boardH, sim.smoothTilt)
                    val nxtPt = Battleship3DProjection.project(nxtSt[0], nxtSt[1], nxtSt[2], gridSize, boardW, boardH, sim.smoothTilt)
                    val dx = nxtPt.x - airPt.x; val dy = nxtPt.y - airPt.y
                    val dLen = hypot(dx, dy).coerceAtLeast(1f)
                    val dirX = dx / dLen; val dirY = dy / dLen
                    val diveP = curSt[3]
                    val nozzleBack = cellPx * (0.28f * (1f - diveP * 0.42f))
                    val nozX = airPt.x - dirX * nozzleBack
                    val nozY = airPt.y - dirY * nozzleBack
                    val puffSize = cellPx * (0.20f + 0.08f * (1f - diveP) + Random.nextFloat() * 0.06f)
                    smokePuffs.add(
                        SmokePuff3D(
                            x = nozX + (Random.nextFloat() - 0.5f) * 2.5f,
                            y = nozY + (Random.nextFloat() - 0.5f) * 2.5f,
                            vx = -dirX * 16f + (Random.nextFloat() - 0.5f) * 10f,
                            vy = -dirY * 16f - 6f + (Random.nextFloat() - 0.5f) * 10f,
                            sizePx = puffSize,
                            rotationDeg = Random.nextFloat() * 360f,
                            rotSpeed = (Random.nextFloat() - 0.5f) * 32f,
                            life = 0.72f,
                            isRocketSmoke = true,
                            variant = Random.nextInt(4)
                        )
                    )
                    // Subtle glowing booster embers during launch & steep terminal dive!
                    if ((p < 0.22f || diveP > 0.35f) && Random.nextFloat() < 0.38f) {
                        sparks.add(
                            ArcadeSpark(
                                x = nozX,
                                y = nozY,
                                vx = -dirX * (45f + Random.nextFloat() * 40f) + (Random.nextFloat() - 0.5f) * 24f,
                                vy = -dirY * (45f + Random.nextFloat() * 40f) + (Random.nextFloat() - 0.5f) * 24f,
                                life = 0.36f,
                                radius = 1.9f,
                                color = Color(0xFFFFD54F)
                            )
                        )
                    }
                }
            }
            if (m.progress >= 1f) {
                if (m.isEnemyShell) enemyLanded.add(m.targetC to m.targetR)
                else playerLanded.add(m.targetC to m.targetR)
                mIt.remove()
            }
        }
        if (playerLanded.isNotEmpty()) resolvePlayerMissileImpact(playerLanded, fromSpecial = playerWasSalvo)
        if (enemyLanded.isNotEmpty()) {
            val moreEnemyFlying = missiles.any { it.isEnemyShell }
            resolveEnemyImpacts(
                targets = enemyLanded,
                endTurnNow = !moreEnemyFlying,
                weaponNameHe = if (enemyWasSalvo) "מטח רקטות" else null,
                weaponNameEn = if (enemyWasSalvo) "SALVO" else null
            )
        }

        // Update Underwater Torpedoes (Player travels UP; Enemy Crimson Torpedo travels DOWN!)
        val tIt = torpedoes.iterator()
        while (tIt.hasNext()) {
            val tp = tIt.next()
            if (tp.isEnemy) tp.currentGy += dt * 7.6f else tp.currentGy -= dt * 7.8f
            if (tp.isEnemy == showPlayerBoard) {
                val pt = Battleship3DProjection.project(tp.col + 0.5f, tp.currentGy, 0.01f, gridSize, boardW, boardH, sim.smoothTilt)
                if (Random.nextFloat() < 0.80f) {
                    sparks.add(ArcadeSpark(pt.x + (Random.nextFloat() - 0.5f) * 8f, pt.y, (Random.nextFloat() - 0.5f) * 18f, if (tp.isEnemy) -20f else 20f, 0.55f, 3.2f, Color(0xFFE0F2FE)))
                }
            }
            val arrived = if (tp.isEnemy) (tp.currentGy >= tp.stopRow + 0.5f) else (tp.currentGy <= tp.stopRow + 0.5f)
            if (arrived) {
                tIt.remove()
                if (tp.isEnemy) {
                    if (tp.hitTarget) {
                        resolveEnemyImpacts(listOf(tp.col to tp.stopRow), endTurnNow = true, weaponNameHe = "טורפדו", weaponNameEn = "TORPEDO")
                    } else {
                        val colMisses = (0 until gridSize).filter { r -> playerHits[r][tp.col] == 0 }.map { r -> tp.col to r }
                        if (colMisses.isNotEmpty()) {
                            if (showPlayerBoard) spawnSeaFx3D(tp.col, gridSize - 1, isHit = false, isSink = false)
                            resolveEnemyImpacts(colMisses, suppressMissSplashes = true, endTurnNow = true, weaponNameHe = "טורפדו", weaponNameEn = "TORPEDO")
                        } else {
                            finishEnemyTurnSmoothly(450L)
                        }
                    }
                } else {
                    if (tp.hitTarget) {
                        resolvePlayerMissileImpact(listOf(tp.col to tp.stopRow), fromSpecial = true)
                    } else {
                        val colMisses = (0 until gridSize).filter { r -> enemyFog[r][tp.col] == 0 }.map { r -> tp.col to r }
                        if (colMisses.isNotEmpty()) {
                            spawnSeaFx3D(tp.col, 0, isHit = false, isSink = false)
                            resolvePlayerMissileImpact(colMisses, fromSpecial = true, suppressMissSplashes = true)
                        }
                    }
                }
            }
        }

        // Update Twin Fighter Jets Airstrike (Player flies L->R; Enemy Crimson Stealth Jets fly R->L!)
        val jetIt = jetSquadrons.iterator()
        while (jetIt.hasNext()) {
            val sq = jetIt.next()
            sq.progress += dt * 1.32f
            val jetGx = if (sq.isEnemy) (gridSize + 1.5f) - sq.progress * (gridSize + 3.0f) else -1.5f + sq.progress * (gridSize + 3.0f)
            val dropIter = sq.pendingCols.iterator()
            while (dropIter.hasNext()) {
                val colToHit = dropIter.next()
                val passed = if (sq.isEnemy) (jetGx <= colToHit + 0.5f) else (jetGx >= colToHit + 0.5f)
                if (passed) {
                    dropIter.remove()
                    val isLastBomb = sq.pendingCols.isEmpty()
                    if (sq.isEnemy) {
                        resolveEnemyImpacts(
                            targets = listOf(colToHit to sq.rowIndex),
                            endTurnNow = isLastBomb,
                            weaponNameHe = "מטוסי קרב",
                            weaponNameEn = "AIRSTRIKE"
                        )
                    } else {
                        resolvePlayerMissileImpact(listOf(colToHit to sq.rowIndex), fromSpecial = isLastBomb)
                    }
                }
            }
            if (sq.progress >= 1.15f) jetIt.remove()
        }

        // Update Orbital Satellite Scan Beam (Allied Cyan OR Hostile Crimson!)
        sim.satelliteSweep?.let { sat ->
            sat.progress += dt * 1.05f
            if (!sat.revealedDone && sat.progress >= 0.55f) {
                sat.revealedDone = true
                if (sat.isEnemy) {
                    val lockCount = if (stage >= 10) 2 else 1
                    val hiddenPlayerCells = playerShips.flatMap { it.cells }.filter { (c, r) -> playerHits[r][c] == 0 }.shuffled().take(lockCount)
                    if (hiddenPlayerCells.isNotEmpty()) {
                        val nextP = Array(gridSize) { r -> playerHits[r].clone() }
                        for ((hc, hr) in hiddenPlayerCells) {
                            nextP[hr][hc] = 3
                            if (showPlayerBoard) callouts.add(CombatCallout3D(hc + 0.5f, hr + 0.5f, if (isEn) "TARGETED!" else "ננעלת!", Color(0xFFFF5252)))
                        }
                        playerHits = nextP
                        bannerMsg = if (isEn) "ALERT! Enemy Satellite locked onto ${hiddenPlayerCells.size} of your ships!" else "אזהרה! לוויין האויב ננעל על ${hiddenPlayerCells.size} נקודות בצי שלך!"
                    }
                } else {
                    val hiddenShipCells = enemyShips.flatMap { it.cells }.filter { (c, r) -> enemyFog[r][c] == 0 }.shuffled().take(2)
                    if (hiddenShipCells.isNotEmpty()) {
                        val nextFog = Array(gridSize) { r -> enemyFog[r].clone() }
                        for ((hc, hr) in hiddenShipCells) {
                            nextFog[hr][hc] = 3
                            callouts.add(CombatCallout3D(hc + 0.5f, hr + 0.5f, if (isEn) "LOCKED!" else "זוהה!", Color(0xFF38BDF8)))
                        }
                        enemyFog = nextFog
                        bannerMsg = if (isEn) "Satellite locked onto ${hiddenShipCells.size} enemy hull targets!" else "הלוויין ננעל על ${hiddenShipCells.size} מטרות אויב!"
                    }
                }
            }
            if (sat.progress >= 1.15f) {
                val wasEnemySat = sat.isEnemy
                sim.satelliteSweep = null
                if (wasEnemySat) finishEnemyTurnSmoothly(550L)
            }
        }

        val exIt = explosions.iterator(); while (exIt.hasNext()) { val e = exIt.next(); e.progress += dt * 1.48f; if (e.progress >= 1f) exIt.remove() }
        val smIt = smokePuffs.iterator()
        while (smIt.hasNext()) {
            val sm = smIt.next()
            sm.x += sm.vx * dt; sm.y += sm.vy * dt
            if (sm.isRocketSmoke) {
                sm.vx *= (1f - dt * 2.2f).coerceIn(0f, 1f)
                sm.vy *= (1f - dt * 2.2f).coerceIn(0f, 1f)
                sm.sizePx += dt * 22f
                sm.rotationDeg += sm.rotSpeed * dt
                sm.life -= dt * 1.15f
            } else {
                sm.sizePx += dt * 24f; sm.rotationDeg += sm.rotSpeed * dt; sm.life -= dt * 0.80f
            }
            if (sm.life <= 0f) smIt.remove()
        }
        val gIt = geysers.iterator(); while (gIt.hasNext()) { val g = gIt.next(); g.progress += dt * 1.32f; if (g.progress >= 1f) gIt.remove() }
        val soIt = sonarPulses.iterator(); while (soIt.hasNext()) { val so = soIt.next(); so.progress += dt * 1.4f; if (so.progress >= 1f) soIt.remove() }
        val cIt = callouts.iterator(); while (cIt.hasNext()) { val co = cIt.next(); co.progress += dt * 1.15f; if (co.progress >= 1f) cIt.remove() }
        val sIt = sparks.iterator()
        while (sIt.hasNext()) {
            val p = sIt.next()
            p.x += p.vx * dt; p.y += p.vy * dt; p.vy += 290f * dt; p.life -= dt * 2.0f
            if (p.life <= 0f) sIt.remove()
        }
        val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 2.0f; if (r.progress >= 1f) rIt.remove() }

        // V20 Living Ocean Ambience, Bridge Radio Chatter & Ecosystem Audio Scheduler
        if (sim.timeSec - lastAmbUpdateSec >= 0.45f) {
            lastAmbUpdateSec = sim.timeSec
            audioEngine.updateAmbience(theater, sim)
        }
        // Play subtle splash when a bird plunge-dives or a predator strikes near the surface
        if (surfaceSplashes.any { it.progress < 0.08f }) {
            audioEngine.playPredationSplash(volume = 0.26f)
        }
        nextRadioChatterSec -= dt
        if (nextRadioChatterSec <= 0f && battleStatus == "PLAYING") {
            nextRadioChatterSec = 18f + Random.nextFloat() * 14f
            if (Random.nextFloat() < 0.22f) {
                audioEngine.playClip("comms_morse_bridge.wav", volume = 0.22f, rate = 1.0f, priority = 1)
            } else {
                val cat = if (shotsFired == 0) NavalRadioCategory.BATTLE_START else NavalRadioCategory.AMBIENT_CHATTER
                audioEngine.playRadioCategory(cat, volume = 0.56f, priority = 1, minGapMs = 6000L)
            }
        }
        // V27 Ultra-Rich Multi-Layer Living Wildlife, Ocean, Weather & Warship Soundscape!
        nextWildlifeAudioSec -= dt
        if (nextWildlifeAudioSec <= 0f) {
            nextWildlifeAudioSec = 7.0f + Random.nextFloat() * 6.5f
            val activeBirdsNow = seaBirds.take(envProfile.activeBirds.coerceAtMost(seaBirds.size))
            val hasSeagulls = activeBirdsNow.any { it.birdKind == 0 }
            val hasAlbatross = activeBirdsNow.any { it.birdKind == 3 }
            val hasParrots = activeBirdsNow.any { it.birdKind == 1 || it.birdKind == 2 }
            val hasOrca = marineLife.any { it.respawnTimerSec <= 0f && it.species == 4 }
            val hasWhale = marineLife.any { it.respawnTimerSec <= 0f && (it.species == 0 || it.species == 13 || it.species == 14) }
            val hasPolarColony = theater.isArcticIce || theater.region == BiomeRegion.ANTARCTIC || theater.region == BiomeRegion.ARCTIC

            val wildlifePool = ArrayList<Pair<String, Float>>(12)
            if (theater.supportsDolphins && jumpingDolphins.any { it.jumpTimer >= 0f }) {
                wildlifePool.add("env_dolphin_breach_splash.wav" to 0.34f)
                wildlifePool.add("env_dolphin_clicks.wav" to 0.30f)
            } else if (theater.supportsDolphins) {
                wildlifePool.add("env_dolphin_clicks.wav" to 0.26f)
            }
            if (hasSeagulls) {
                wildlifePool.add("env_seagull_call.wav" to 0.28f)
                wildlifePool.add("env_seagull_flock.wav" to 0.26f)
            }
            if (hasAlbatross) wildlifePool.add("env_albatross_wind_swoop.wav" to 0.28f)
            if (hasParrots) wildlifePool.add("env_parrot_tropical_call.wav" to 0.28f)
            if (hasOrca) wildlifePool.add("env_orca_call.wav" to 0.30f)
            if (hasWhale) {
                wildlifePool.add("env_whale_song.wav" to 0.28f)
                wildlifePool.add("env_whale_deep_moan.wav" to 0.30f)
            }
            if (hasPolarColony) wildlifePool.add("env_seal_bark_distant.wav" to 0.26f)
            if (theater.isBioluminescent || theater.region == BiomeRegion.MARIANA_TRENCH) {
                wildlifePool.add("env_abyss_hydrothermal_pulse.wav" to 0.32f)
            }
            wildlifePool.add("env_underwater_bubbles_rise.wav" to 0.26f)

            if (wildlifePool.isNotEmpty()) {
                val (clip, vol) = wildlifePool[Random.nextInt(wildlifePool.size)]
                audioEngine.playEnvCall(clip, volume = vol, minGapMs = 5000L)
            }
        }

        // Layer 2: Warship Life, Bridge Deck, Maritime & Dynamic Weather Atmosphere Scheduler!
        nextAtmosphereAudioSec -= dt
        if (nextAtmosphereAudioSec <= 0f) {
            nextAtmosphereAudioSec = 6.5f + Random.nextFloat() * 7.5f
            val atmoPool = ArrayList<Pair<String, Float>>(16)
            val heliNearCenter = hypot(heliState.xNorm - 0.5f, heliState.yNorm - 0.5f) < 0.42f

            // Always-present living warship & sea ambience
            atmoPool.add("env_wave_crash_heavy.wav" to (0.26f + sim.stormAmt * 0.14f))
            atmoPool.add("env_wave_lap_gentle.wav" to 0.24f)
            atmoPool.add("env_hull_creak_groan.wav" to (0.24f + sim.stormAmt * 0.10f))
            atmoPool.add("env_ship_bell_double.wav" to 0.24f)
            atmoPool.add("env_radar_console_hum.wav" to 0.22f)
            atmoPool.add("env_engine_turbine_pass.wav" to 0.24f)
            atmoPool.add("env_anchor_chain_rattle.wav" to 0.22f)
            atmoPool.add("env_bosun_whistle.wav" to 0.22f)
            atmoPool.add("env_deck_radio_static_burst.wav" to 0.20f)
            atmoPool.add("env_underwater_sonar_echo.wav" to 0.22f)
            atmoPool.add("env_distant_artillery_rumble.wav" to 0.28f)
            atmoPool.add("env_distant_jet_flyover.wav" to 0.24f)

            if (heliNearCenter) atmoPool.add("env_heli_blades.wav" to 0.28f)
            if (sim.fogAmt > 0.25f || sim.nightAmt > 0.45f || theater.region == BiomeRegion.FJORD || theater.region == BiomeRegion.NORTH_SEA_OILFIELD) {
                atmoPool.add("env_ship_foghorn.wav" to 0.30f)
                atmoPool.add("env_buoy_bell_distant.wav" to 0.28f)
            }
            if (sim.stormAmt > 0.25f || sim.rainAmt > 0.25f) {
                atmoPool.add("env_rain_squall_swell.wav" to 0.30f)
                atmoPool.add("env_wind_gust_howl.wav" to 0.30f)
                atmoPool.add("env_thunder_distant_roll.wav" to 0.34f)
            } else if (sim.waveAmp > 1.05f || theater.isArcticIce) {
                atmoPool.add("env_wind_gust_howl.wav" to 0.26f)
            }
            if (theater.isArcticIce) {
                atmoPool.add("env_ice_glacier_crack.wav" to 0.32f)
            }
            if (theater.isVolcanic) {
                atmoPool.add("env_volcano_lava_hiss.wav" to 0.30f)
            }
            audioEngine.playAtmoCue(atmoPool, minGapMs = 5400L)
        }

        // Layer 3: Reactive Burning Hull Fire Crackle when active fires are burning on the board!
        nextFireCrackleSec -= dt
        if (nextFireCrackleSec <= 0f) {
            nextFireCrackleSec = 4.8f + Random.nextFloat() * 4.5f
            var burningCells = 0
            for (r in 0 until gridSize) for (c in 0 until gridSize) {
                if (activeGrid[r][c] == 2 && cellFireIntensity(c, r, showPlayerBoard) > 0.20f) burningCells++
            }
            if (burningCells > 0) {
                val fireVol = (0.18f + min(burningCells, 5) * 0.04f).coerceIn(0.18f, 0.38f)
                audioEngine.playClip("env_fire_crackle_hull.wav", volume = fireVol, rate = 0.92f + Random.nextFloat() * 0.16f, priority = 1)
            }
        }
        frameTick = nowNs
    }

    fun launchSatelliteScan() {
        val now = System.currentTimeMillis()
        if (now - lastWeaponTapMs < 180L) return
        lastWeaponTapMs = now
        if (battleStatus != "PLAYING" || satelliteCharges <= 0 || sim.satelliteSweep != null) return
        satelliteCharges--
        activeWeapon = "CANNON"
        showPlayerBoard = false
        sim.satelliteSweep = SatelliteSweepBeam(progress = 0f)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SATELLITE, volume = 0.90f)
        audioEngine.playRadioCategory(NavalRadioCategory.WEAPON_RECON, volume = 0.72f, priority = 2, minGapMs = 1500L, preferredClipId = "radio_recon_02")
        onHaptic(HapticFeedbackType.LongPress)
        bannerMsg = if (isEn) "ORBITAL SATELLITE SCANNING OCEAN..." else "לוויין צבאי סורק את האוקיינוס..."
    }

    fun toggleWeapon(key: String, promptHe: String, promptEn: String) {
        val now = System.currentTimeMillis()
        if (now - lastWeaponTapMs < 180L) return
        lastWeaponTapMs = now
        val newActive = if (activeWeapon == key) "CANNON" else key
        activeWeapon = newActive
        showPlayerBoard = false
        onHaptic(HapticFeedbackType.TextHandleMove)
        bannerMsg = if (newActive == "CANNON") {
            if (isEn) "Standard Naval Cannon ready." else "תותח ימי רגיל מוכן לירי."
        } else {
            if (isEn) promptEn else promptHe
        }
    }

    fun handleSeaTap(c: Int, r: Int) {
        val n = gridSize
        if (c !in 0 until n || r !in 0 until n) return

        if (showPlayerBoard) {
            if (shotsFired == 0 && battleStatus == "PLAYING") {
                val tappedShip = playerShips.firstOrNull { s -> s.cells.any { it.first == c && it.second == r } }
                if (tappedShip != null) {
                    val rotated = BattleshipGenerator.tryRotateShip(playerShips, tappedShip.id, n)
                    if (rotated != null) {
                        playerShips = rotated
                        onHaptic(HapticFeedbackType.TextHandleMove)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, volume = 0.65f)
                        bannerMsg = if (isEn) "Rotated ${tappedShip.nameEn}!" else "סובבת את ה${tappedShip.nameHe}!"
                    }
                }
            }
            return
        }

        if (battleStatus != "PLAYING" || !playerTurn || missiles.isNotEmpty() || torpedoes.isNotEmpty() || jetSquadrons.isNotEmpty()) return
        targetReticleCell = c to r
        sim.reticleFade = 1.0f
        val lockCol = when (activeWeapon) {
            "TORPEDO" -> Color(0xFF38BDF8)
            "JETS" -> Color(0xFFFFAB40)
            "SALVO" -> Color(0xFFFF5286)
            "SONAR" -> omniBeatGlassSafeColor(Color(0xFF2EE6A6))
            else -> Color(0xFF7DD3FC)
        }
        cellLocks.add(NavalCellLockAnim(c, r, lockCol, 0f))
        sim.cannonRecoilSec = 0.24f

        when (activeWeapon) {
            "SONAR" -> if (sonarCharges > 0) {
                sonarCharges--; activeWeapon = "CANNON"
                sonarPulses.add(SonarPulse3D(c + 0.5f, r + 0.5f, 0f))
                val nextFog = Array(n) { row -> enemyFog[row].clone() }
                var detectedCount = 0
                for (dr in -1..1) for (dc in -1..1) {
                    val nc = c + dc; val nr = r + dr
                    if (nc in 0 until n && nr in 0 until n) {
                        seaFeatures.firstOrNull { !it.triggered && it.col == nc && it.row == nr }?.let { it.revealedBySonar = true }
                        if (nextFog[nr][nc] == 0) {
                            val hasShip = enemyShips.any { s -> s.cells.any { it.first == nc && it.second == nr } }
                            if (hasShip) { nextFog[nr][nc] = 3; detectedCount++ } else nextFog[nr][nc] = 1
                        }
                    }
                }
                enemyFog = nextFog
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SONAR, volume = 0.90f)
                audioEngine.playRadioCategory(NavalRadioCategory.WEAPON_RECON, volume = 0.74f, priority = 2, minGapMs = 1500L, preferredClipId = if (detectedCount > 0 && Random.nextBoolean()) "comms_hit_target" else "radio_recon_01")
                onHaptic(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "Sonar scan: $detectedCount hull contacts & mines revealed!" else "סונאר פעיל: זוהו $detectedCount מטרות ונחשפו מוקשים!"
                return
            }
            "TORPEDO" -> if (torpedoCharges > 0) {
                torpedoCharges--; activeWeapon = "CANNON"; shotsFired++
                var hitRow = -1
                for (row in (n - 1) downTo 0) {
                    val hasUnhitShip = enemyFog[row][c] != 2 && enemyShips.any { s -> s.cells.any { it.first == c && it.second == row } }
                    if (hasUnhitShip) { hitRow = row; break }
                }
                torpedoes.add(UnderwaterTorpedo(col = c, currentGy = n.toFloat(), stopRow = if (hitRow >= 0) hitRow else 0, hitTarget = (hitRow >= 0)))
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_TORPEDO, volume = 0.88f)
                audioEngine.playRadioCategory(NavalRadioCategory.WEAPON_TORPEDO, volume = 0.74f, priority = 2, minGapMs = 1500L)
                onHaptic(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "TORPEDO AWAY IN COLUMN ${'A' + c}!" else "טורפדו שוגר בטור ${'A' + c}!"
                return
            }
            "JETS" -> if (airstrikeCharges > 0) {
                val rowUnknowns = (0 until n).filter { col -> enemyFog[r][col] == 0 || enemyFog[r][col] == 3 }.take(4).toMutableList()
                if (rowUnknowns.isEmpty()) return
                airstrikeCharges--; activeWeapon = "CANNON"; shotsFired++
                jetSquadrons.add(FighterJetSquadron3D(rowIndex = r, pendingCols = rowUnknowns, progress = 0f))
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_JET_FLYBY, volume = 0.92f)
                audioEngine.playRadioCategory(NavalRadioCategory.WEAPON_JETS, volume = 0.76f, priority = 2, minGapMs = 1500L)
                onHaptic(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "FIGHTER JETS INBOUND ON ROW ${r + 1}!" else "מטוסי קרב תוקפים את שורה ${r + 1}!"
                return
            }
            "SALVO" -> if (salvoCharges > 0) {
                val targets = listOf(c to r, (c - 1) to r, (c + 1) to r, c to (r - 1), c to (r + 1))
                    .filter { (tc, tr) -> tc in 0 until n && tr in 0 until n && (enemyFog[tr][tc] == 0 || enemyFog[tr][tc] == 3) }
                if (targets.isEmpty()) return
                salvoCharges--; activeWeapon = "CANNON"; shotsFired++
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.78f)
                audioEngine.playRadioCategory(NavalRadioCategory.WEAPON_SALVO, volume = 0.76f, priority = 2, minGapMs = 1500L)
                for ((idx, pt) in targets.withIndex()) {
                    spawnAnimatedMissile(n * (0.22f + idx * 0.14f), n + 0.58f, pt.first, pt.second, 2.05f, isEnemyShell = false, isSalvo = true)
                }
                return
            }
        }

        if (enemyFog[r][c] == 1 || enemyFog[r][c] == 2) return
        shotsFired++
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.72f)
        if (Random.nextFloat() < 0.38f) audioEngine.playRadioCategory(NavalRadioCategory.LAUNCH_CANNON, volume = 0.60f, priority = 1, minGapMs = 4200L)
        spawnAnimatedMissile(n * 0.50f, n + 0.56f, c, r, 1.75f, isEnemyShell = false, isSalvo = false)
    }


    private fun proj(w: Float, h: Float, gx: Float, gy: Float, gz: Float = 0f): Offset =
        Battleship3DProjection.project(gx, gy, gz, gridSize, w, h, sim.smoothTilt)

    private fun DrawScope.drawCrossfaded(nc: AndroidCanvas, frames: List<Bitmap>, phase: Float, loop: Boolean, rect: RectF, baseAlpha: Int) =
        drawCrossfadedBitmapFrames(nc, frames, phase, loop, rect, baseAlpha, spritePaint)

    fun DrawScope.drawBattlefieldFrame() {
        @Suppress("UNUSED_VARIABLE") val tick = frameTick
        val n = gridSize
        val w = size.width; val h = size.height
        val tilt = sim.smoothTilt
        val radarCol = if (showPlayerBoard) Color(0xFF40C4FF) else omniBeatGlassSafeColor(Color(0xFF2EE6A6))
        val nc = drawContext.canvas.nativeCanvas
        val span = Battleship3DProjection.gridSpan(w, h)
        val cellPx = span / n.toFloat()
        val atmoFilter: PorterDuffColorFilter? = sim.cachedAtmoFilter

        withTransform({
            val zoom = 1f + sim.camZoomPunch
            if (zoom > 1.0005f) scale(zoom, zoom, Offset(w * 0.5f, h * 0.50f))
            if (sim.camShakeX != 0f || sim.camShakeY != 0f) translate(sim.camShakeX, sim.camShakeY)
        }) {
            drawTransparentSeabedAndOcean(
                nc = nc, w = w, h = h, cellPx = cellPx, sim = sim, theater = theater, envProfile = envProfile,
                seabedProps = seabedProps, seabedBubbles = seabedBubbles, seabedCrabs = seabedCrabs,
                fishSchools = fishSchools, marineLife = marineLife, jumpingDolphins = jumpingDolphins,
                predationFx = predationFx,
                whitecaps = whitecaps, kelpPatches = kelpPatches, texPaint = texPaint,
                spritePaint = spritePaint, oceanMatA = oceanMatA, oceanMatB = oceanMatB,
                spriteRect = spriteRect, atmoFilter = atmoFilter,
                midDepthFilter = midDepthFilter, deepDepthFilter = deepDepthFilter
            )
            spritePaint.colorFilter = atmoFilter
            drawSurfaceAndLandmarks(nc, w, h, cellPx, atmoFilter)
            drawGridAndFeatures(nc, n, w, h, tilt, span, cellPx, radarCol)
            drawWarshipsAndMarks(nc, n, w, h, cellPx, atmoFilter)
            drawCombatEffectsAndProjectiles(nc, n, w, h, cellPx, atmoFilter)
            drawSkyAndWeather(nc, w, h, cellPx)
        }
    }

    private fun DrawScope.drawSurfaceAndLandmarks(
        nc: AndroidCanvas,
        w: Float,
        h: Float,
        cellPx: Float,
        atmoFilter: PorterDuffColorFilter?
    ) {
        // 2A. STATIONARY ORGANIC SURFACE SPLASHES (Fixed at exact Dolphin Exit/Entry & Heli Downwash points!)
        val ambSplashFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.splashFrames else emptyList()
        for (ss in surfaceSplashes) {
            val p = ss.progress.coerceIn(0f, 0.999f)
            val sx = ss.xNorm * w; val sy = ss.yNorm * h
            val rad = cellPx * (ss.sizeDp / 42f).coerceIn(0.16f, 0.44f) * (0.55f + 0.55f * p)
            if (ambSplashFrames.isNotEmpty()) {
                nc.save()
                nc.rotate(ss.rotDeg, sx, sy)
                spriteRect.set(sx - rad, sy - rad, sx + rad, sy + rad)
                drawCrossfaded(nc, ambSplashFrames, p * (ambSplashFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = ((1f - p * p) * 195f).roundToInt().coerceIn(0, 220))
                nc.restore()
            } else {
                drawCircle(Color(0xFFBAE6FD).copy(alpha = (1f - p) * 0.35f), rad * 0.7f, Offset(sx, sy), style = Stroke(1.3.dp.toPx()))
            }
        }

        // 2B. TRUE 90-DEGREE OVERHEAD BREACHING DOLPHINS (Underwater swim is drawn continuously under the transparent surface!)
        val dFrames = if (NavalTextureAtlas.ready && theater.supportsDolphins) NavalTextureAtlas.dolphinFrames else emptyList()
        if (dFrames.isNotEmpty()) {
            for (dp in jumpingDolphins) {
                if (dp.jumpTimer < 0f) continue
                val dx = dp.xNorm * w
                val dy = dp.baseYNorm * h
                val p = dp.jumpTimer.coerceIn(0f, 0.999f)
                val crest = 4f * p * (1f - p)
                val surfScale = 0.96f + crest * 0.14f
                val dBox = cellPx * 0.24f * dp.scale.coerceIn(0.85f, 1.15f)
                val dHeading = (dp.headingRad * 180.0 / PI).toFloat()
                nc.save()
                nc.translate(dx, dy)
                nc.rotate(dHeading)
                nc.scale(surfScale, surfScale)
                val alphaNow = (sin(p * PI).toFloat().pow(0.18f) * 255f).roundToInt().coerceIn(110, 255)
                spriteRect.set(-dBox * 0.5f, -dBox * 0.5f, dBox * 0.5f, dBox * 0.5f)
                drawCrossfaded(nc, dFrames, p * (dFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = alphaNow)
                nc.restore()
            }
        }

        // 3. BIOME-AUTHENTIC ASYMMETRIC LANDMARKS (Arctic Penguins & Polar Bear Floes, Tropical Palm Lagoons, Desert Cliffs, Nordic Fjords!)
        val primaryIslBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.islandFor(theater.islandStyle) else null
        val rigBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.radarRigSprite else null
        val lhBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.lighthouseRockSprite else null
        val reefBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.reefShoalSprite else null
        val bargeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.fuelBargeSprite else null
        val searchBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.searchlightSprite else null
        val pengFloeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.iceFloePenguinsSprite else null
        val bearFloeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.iceFloeBearSprite else null
        val tropLagBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.tropicalLagoonSprite else null
        val sandbarBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.palmSandbarSprite else null
        val desertBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.desertCliffSprite else null
        val fjordBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.fjordPineRockSprite else null
        val mangroveBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.mangroveIslandSprite else null
        val sakuraBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.japanSakuraIslandSprite else null
        val windRigBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.windTurbineRigSprite else null
        val caribFortBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.caribbeanFortIslandSprite else null

        val allCorners = listOf(w * 0.10f to h * 0.07f, w * 0.89f to h * 0.08f, w * 0.89f to h * 0.92f, w * 0.11f to h * 0.92f)
        val rotOrder = envProfile.landmarkCornerOrder
        val c0 = allCorners[rotOrder % 4]
        val c1 = allCorners[(rotOrder + 1) % 4]
        val c2 = allCorners[(rotOrder + 2) % 4]

        val lmBitmaps: List<Bitmap?> = when (theater.region) {
            BiomeRegion.ARCTIC -> listOf(
                bearFloeBmp ?: primaryIslBmp,
                primaryIslBmp ?: rigBmp,
                bearFloeBmp ?: lhBmp
            )
            BiomeRegion.ANTARCTIC -> listOf(
                pengFloeBmp ?: primaryIslBmp,
                primaryIslBmp ?: pengFloeBmp,
                pengFloeBmp ?: rigBmp
            )
            BiomeRegion.TROPICAL -> listOf(
                tropLagBmp ?: primaryIslBmp,
                sandbarBmp ?: reefBmp,
                reefBmp ?: lhBmp
            )
            BiomeRegion.GREAT_BARRIER_REEF -> listOf(
                reefBmp ?: tropLagBmp,
                sandbarBmp ?: primaryIslBmp,
                tropLagBmp ?: reefBmp
            )
            BiomeRegion.CARIBBEAN_PIRATE -> listOf(
                caribFortBmp ?: tropLagBmp,
                sandbarBmp ?: reefBmp,
                lhBmp ?: tropLagBmp
            )
            BiomeRegion.MANGROVE_DELTA -> listOf(
                mangroveBmp ?: tropLagBmp,
                mangroveBmp ?: sandbarBmp,
                bargeBmp ?: reefBmp
            )
            BiomeRegion.JAPAN_ARCHIPELAGO -> listOf(
                sakuraBmp ?: fjordBmp,
                lhBmp ?: sakuraBmp,
                sakuraBmp ?: reefBmp
            )
            BiomeRegion.KELP_FOREST -> listOf(
                fjordBmp ?: primaryIslBmp,
                lhBmp ?: reefBmp,
                reefBmp ?: bargeBmp
            )
            BiomeRegion.ANCIENT_ATLANTIS -> listOf(
                fjordBmp ?: primaryIslBmp,
                lhBmp ?: reefBmp,
                caribFortBmp ?: reefBmp
            )
            BiomeRegion.NORTH_SEA_OILFIELD -> listOf(
                windRigBmp ?: rigBmp,
                rigBmp ?: windRigBmp,
                windRigBmp ?: bargeBmp
            )
            BiomeRegion.DESERT -> listOf(
                desertBmp ?: primaryIslBmp,
                reefBmp ?: sandbarBmp,
                lhBmp ?: bargeBmp
            )
            BiomeRegion.FJORD -> listOf(
                fjordBmp ?: primaryIslBmp,
                lhBmp ?: rigBmp,
                bargeBmp ?: rigBmp
            )
            BiomeRegion.VOLCANIC -> listOf(
                primaryIslBmp,
                rigBmp ?: lhBmp,
                bargeBmp ?: reefBmp
            )
            BiomeRegion.BIOLUMINESCENT, BiomeRegion.MARIANA_TRENCH -> listOf(
                if (theater.isVolcanic) primaryIslBmp else (fjordBmp ?: primaryIslBmp),
                reefBmp ?: lhBmp,
                rigBmp ?: bargeBmp
            )
            else -> listOf(
                primaryIslBmp,
                if (stage % 2 == 0) (lhBmp ?: rigBmp) else (rigBmp ?: lhBmp),
                if (stage % 3 == 0) (bargeBmp ?: reefBmp) else (reefBmp ?: bargeBmp)
            )
        }
        val lmSet = listOf(Triple(c0.first, c0.second, lmBitmaps[0]), Triple(c1.first, c1.second, lmBitmaps[1]), Triple(c2.first, c2.second, lmBitmaps[2]))
        for ((idx, lm) in lmSet.withIndex()) {
            val (ix, iy, bmp) = lm
            if (bmp == null) continue
            val isPrimaryVolcano = (idx == 0 && theater.isVolcanic)
            val isFloatingIce = (bmp === pengFloeBmp || bmp === bearFloeBmp || (theater.isArcticIce && bmp === primaryIslBmp))
            val isLighthouse = (bmp === lhBmp)
            val isReef = (bmp === reefBmp || bmp === sandbarBmp)
            val bobX = if (isFloatingIce || bmp === bargeBmp) cos(sim.timeSec * 0.85f + idx * 1.4f) * 1.5.dp.toPx() * sim.waveAmp else 0f
            val bobY = if (isFloatingIce || bmp === bargeBmp) sin(sim.timeSec * 1.05f + idx * 1.4f) * 1.5.dp.toPx() * sim.waveAmp else 0f
            val rotDeg = when {
                isFloatingIce -> sin(sim.timeSec * 0.45f + idx) * 2.2f
                bmp === bargeBmp -> 14f + sin(sim.timeSec * 0.7f) * 1.2f
                bmp === rigBmp || bmp === windRigBmp || bmp === pengFloeBmp || bmp === bearFloeBmp -> 0f
                else -> (envProfile.landmarkAngleSeed + idx * 64f) % 360f
            }
            val halfW = cellPx * when {
                bmp === pengFloeBmp || bmp === bearFloeBmp -> 1.04f
                bmp === tropLagBmp || bmp === desertBmp || bmp === fjordBmp || bmp === mangroveBmp || bmp === sakuraBmp || bmp === caribFortBmp -> 1.04f
                bmp === windRigBmp -> 0.96f
                isReef -> 1.00f
                bmp === rigBmp -> 0.88f
                bmp === bargeBmp -> 0.72f
                else -> 0.88f
            }
            val halfH = halfW * (bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f))
            spritePaint.alpha = if (bmp === reefBmp) 208 else 248
            spriteRect.set(ix + bobX - halfW, iy + bobY - halfH, ix + bobX + halfW, iy + bobY + halfH)
            nc.save()
            nc.rotate(rotDeg, ix + bobX, iy + bobY)
            nc.drawBitmap(bmp, null, spriteRect, spritePaint)
            nc.restore()

            if (isPrimaryVolcano) {
                val magmaPulse = 0.55f + 0.45f * sin(sim.timeSec * 2.4f)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFF6D00).copy(alpha = 0.28f * magmaPulse), Color.Transparent), Offset(ix, iy), 26.dp.toPx()), 26.dp.toPx(), Offset(ix, iy))
            } else if (isLighthouse && searchBmp != null) {
                val beamDeg = (sim.timeSec * 28f) % 360f
                val bLen = 108.dp.toPx(); val bWid = 46.dp.toPx()
                nc.save()
                nc.rotate(beamDeg, ix, iy)
                spritePaint.colorFilter = null
                spritePaint.alpha = lerpF(55f, 148f, sim.nightAmt).roundToInt()
                spriteRect.set(ix, iy - bWid * 0.5f, ix + bLen, iy + bWid * 0.5f)
                nc.drawBitmap(searchBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
                nc.restore()
            }
        }

        // Biome-Authentic Outer-Sea Vessel (Icebreaker / Catamaran / Cargo Freighter / Classic Wooden Schooner / Military RHIB!)
        val vesselBmp = if (NavalTextureAtlas.ready) {
            when (envProfile.vesselKind) {
                1 -> NavalTextureAtlas.icebreakerSprite ?: NavalTextureAtlas.rhibPatrolSprite
                2 -> NavalTextureAtlas.catamaranSprite ?: NavalTextureAtlas.rhibPatrolSprite
                3 -> NavalTextureAtlas.cargoTankerSprite ?: NavalTextureAtlas.rhibPatrolSprite
                4 -> NavalTextureAtlas.sailingSchoonerSprite ?: NavalTextureAtlas.catamaranSprite ?: NavalTextureAtlas.rhibPatrolSprite
                else -> NavalTextureAtlas.rhibPatrolSprite
            }
        } else null
        val wakeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.shipWakeSprite else null
        if (vesselBmp != null) {
            val rx = rhibBoat.xNorm * w; val ry = rhibBoat.yNorm * h
            val rDeg = (rhibBoat.headingRad * 180.0 / PI).toFloat()
            // Real-world vessel scale vs warships: Cargo Tanker & Icebreaker are large ships; Schooner ~42m; RHIB is a nimble boat!
            val rLen = cellPx * when (envProfile.vesselKind) {
                1 -> 1.38f // Polar Icebreaker (~115m)
                2 -> 0.56f // Luxury Sailing Catamaran (~22m)
                3 -> 1.78f // Deep-sea Container Freighter (~160m)
                4 -> 0.94f // Classic Wooden Tall-Ship Schooner (~42m)
                else -> 0.38f // Patrol RHIB (~14m)
            }
            val rWid = rLen * (vesselBmp.height.toFloat() / vesselBmp.width.toFloat().coerceAtLeast(1f))
            nc.save()
            nc.rotate(rDeg, rx, ry)
            if (wakeBmp != null) {
                spritePaint.alpha = lerpF(142f, 92f, sim.nightAmt).roundToInt()
                spriteRect.set(rx - rLen * 1.85f, ry - rWid * 0.85f, rx - rLen * 0.25f, ry + rWid * 0.85f)
                nc.drawBitmap(wakeBmp, null, spriteRect, spritePaint)
            }
            spritePaint.alpha = 244
            spriteRect.set(rx - rLen * 0.5f, ry - rWid * 0.5f, rx + rLen * 0.5f, ry + rWid * 0.5f)
            nc.drawBitmap(vesselBmp, null, spriteRect, spritePaint)
            nc.restore()
        }

        if (sim.blastLightFlash > 0.02f) {
            val bCenter = proj(w, h, sim.blastLightGx, sim.blastLightGy, 0.01f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.54f * sim.blastLightFlash), Color(0xFFFF5722).copy(alpha = 0.26f * sim.blastLightFlash), Color.Transparent), bCenter, cellPx * 3.0f), cellPx * 3.0f, bCenter)
        }

    }

    private fun DrawScope.drawGridAndFeatures(
        nc: AndroidCanvas,
        n: Int,
        w: Float,
        h: Float,
        tilt: Float,
        span: Float,
        cellPx: Float,
        radarCol: Color
    ) {
        // 4. Subtle Maritime Chart Grid (Clean satellite look — zero loud neon rings!)
        val nf = n.toFloat()
        val cNW = proj(w, h, 0f, 0f, 0f); val cNE = proj(w, h, nf, 0f, 0f)
        val cSE = proj(w, h, nf, nf, 0f); val cSW = proj(w, h, 0f, nf, 0f)
        val gridPath = Path().apply { moveTo(cNW.x, cNW.y); lineTo(cNE.x, cNE.y); lineTo(cSE.x, cSE.y); lineTo(cSW.x, cSW.y); close() }

        chartPaint.textSize = (cellPx * 0.25f).coerceIn(12f, 19f)
        chartPaint.color = sim.glintColor.copy(alpha = 0.65f).toArgb()
        for (i in 0..n) {
            val fi = i.toFloat()
            drawLine(Color.White.copy(alpha = 0.10f), proj(w, h, fi, 0f, 0f), proj(w, h, fi, nf, 0f), 0.85.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.10f), proj(w, h, 0f, fi, 0f), proj(w, h, nf, fi, 0f), 0.85.dp.toPx())
            if (i < n) {
                val colLbl = proj(w, h, fi + 0.5f, -0.24f, 0f); val rowLbl = proj(w, h, -0.27f, fi + 0.58f, 0f)
                nc.drawText(('A' + i).toString(), colLbl.x, colLbl.y, chartPaint)
                nc.drawText((i + 1).toString(), rowLbl.x, rowLbl.y, chartPaint)
            }
        }
        drawPath(gridPath, radarCol.copy(alpha = 0.24f), style = Stroke(1.1.dp.toPx()))

        if (!showPlayerBoard && battleStatus == "PLAYING") {
            val gridCenter = proj(w, h, nf * 0.5f, nf * 0.5f, 0f)
            val radarRad = span * 0.50f
            drawArc(
                brush = Brush.radialGradient(listOf(omniBeatGlassGradientStop(Color(0x142EE6A6), isEnd = false), Color(0x052EE6A6), Color.Transparent), gridCenter, radarRad),
                startAngle = sim.radarSweepDeg - 36f,
                sweepAngle = 36f,
                useCenter = true,
                topLeft = Offset(gridCenter.x - radarRad, gridCenter.y - radarRad),
                size = Size(radarRad * 2f, radarRad * 2f)
            )
        }
        val lockRingBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.shockwaveRingSprite else null
        for (cl in cellLocks) {
            val cp = cl.progress.coerceIn(0f, 1f)
            val lpt = proj(w, h, cl.c + 0.5f, cl.r + 0.5f, 0f)
            val lr = cellPx * (0.58f - cp * 0.22f)
            if (lockRingBmp != null) {
                nc.save()
                nc.rotate(cp * 40f, lpt.x, lpt.y)
                spritePaint.colorFilter = null
                spritePaint.alpha = ((1f - cp) * 180f).roundToInt().coerceIn(0, 190)
                spriteRect.set(lpt.x - lr, lpt.y - lr, lpt.x + lr, lpt.y + lr)
                nc.drawBitmap(lockRingBmp, null, spriteRect, spritePaint)
                nc.restore()
            } else {
                drawCircle(cl.color.copy(alpha = (1f - cp) * 0.55f), lr, lpt, style = Stroke(1.4.dp.toPx()))
            }
        }

        // Subtle Photorealistic Corner Navigation Buoys (no glowing neon rings!)
        val buoyBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.buoySprite else null
        val buoyCorners = listOf(cNW, cNE, cSE, cSW)
        for ((bIdx, corner) in buoyCorners.withIndex()) {
            val bPhase = sim.timeSec * 1.9f + bIdx * 1.45f
            val bx = corner.x + cos(bPhase) * 1.2.dp.toPx() * sim.waveAmp
            val by = corner.y + sin(bPhase * 1.1f) * 1.2.dp.toPx() * sim.waveAmp
            val bTilt = sin(bPhase + 0.8f) * 7f * sim.waveAmp
            if (buoyBmp != null) {
                val br = cellPx * 0.14f
                nc.save()
                nc.rotate(bTilt, bx, by)
                spritePaint.alpha = 225
                spriteRect.set(bx - br, by - br, bx + br, by + br)
                nc.drawBitmap(buoyBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
        }

        // 5. Interactive On-Grid Sea Mines (100% INVISIBLE until revealed by Sonar!) & Supply Drop Crates!
        if (!showPlayerBoard) {
            val mineBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.seaMineSprite else null
            val crateBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.supplyCrateSprite else null
            for (feat in seaFeatures) {
                if (feat.triggered || enemyFog[feat.row][feat.col] == 1 || enemyFog[feat.row][feat.col] == 2) continue
                if (feat.kind == 0 && !feat.revealedBySonar && battleStatus == "PLAYING") continue
                val fpt = proj(w, h, feat.col + 0.5f, feat.row + 0.5f, 0f)
                val wPh = sim.timeSec * 2.2f + feat.col * 0.9f + feat.row * 1.1f
                val bobX = cos(wPh) * 1.6.dp.toPx() * sim.waveAmp
                val bobY = sin(wPh * 1.12f) * 2.0.dp.toPx() * sim.waveAmp
                val swayDeg = sin(wPh * 0.85f) * 8.5f * sim.waveAmp
                val fx = fpt.x + bobX; val fy = fpt.y + bobY
                if (feat.kind == 0) {
                    // Completely hidden underwater until revealed by Sonar (or end of battle)!
                    val mR = cellPx * 0.28f
                    if (mineBmp != null) {
                        nc.save()
                        nc.rotate(swayDeg + feat.col * 25f, fx, fy)
                        spritePaint.alpha = 248
                        spriteRect.set(fx - mR, fy - mR, fx + mR, fy + mR)
                        nc.drawBitmap(mineBmp, null, spriteRect, spritePaint)
                        nc.restore()
                        val mGlow = (0.35f + 0.45f * sin(sim.timeSec * 7f + feat.col)).coerceIn(0.05f, 0.85f)
                        drawCircle(Brush.radialGradient(listOf(Color(0xFFFF1744).copy(alpha = mGlow), Color.Transparent), Offset(fx, fy), mR * 0.48f), mR * 0.48f, Offset(fx, fy))
                    }
                } else {
                    val cw = cellPx * 0.44f
                    drawCircle(Brush.radialGradient(listOf(Color(0x30010812), Color.Transparent), Offset(fx + 2.dp.toPx(), fy + 3.dp.toPx()), cw * 0.55f), cw * 0.55f, Offset(fx + 2.dp.toPx(), fy + 3.dp.toPx()))
                    if (crateBmp != null) {
                        val ch = cw * (crateBmp.height.toFloat() / crateBmp.width.toFloat().coerceAtLeast(1f))
                        nc.save()
                        nc.rotate(swayDeg * 1.2f + feat.row * 18f, fx, fy)
                        spritePaint.alpha = 252
                        spriteRect.set(fx - cw * 0.5f, fy - ch * 0.5f, fx + cw * 0.5f, fy + ch * 0.5f)
                        nc.drawBitmap(crateBmp, null, spriteRect, spritePaint)
                        nc.restore()
                    }
                }
            }
        }

        // 6. Organic Hydro-Acoustic Sonar Wave Domes (`vfx_sonar_wave.png` — ZERO flat geometric ovals!)
        val sonarWaveBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.sonarWaveSprite else null
        for (so in sonarPulses) {
            if (so.isEnemy != showPlayerBoard) continue
            val p = so.progress.coerceIn(0f, 1f)
            val sc = proj(w, h, so.centerGx, so.centerGy, 0.01f)
            val sEdge = proj(w, h, so.centerGx + 0.35f + p * 2.15f, so.centerGy, 0.01f)
            val rx = abs(sEdge.x - sc.x).coerceAtLeast(10f); val ry = rx * (1f - tilt * 0.45f)
            if (sonarWaveBmp != null) {
                nc.save()
                nc.rotate(p * 42f, sc.x, sc.y)
                spritePaint.colorFilter = if (so.isEnemy) enemySonarTintFilter else null
                spritePaint.alpha = ((1f - p * p) * 230f).roundToInt().coerceIn(0, 235)
                spriteRect.set(sc.x - rx, sc.y - ry, sc.x + rx, sc.y + ry)
                nc.drawBitmap(sonarWaveBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = null
                nc.restore()
            }
        }

    }

    private fun DrawScope.drawWarshipsAndMarks(
        nc: AndroidCanvas,
        n: Int,
        w: Float,
        h: Float,
        cellPx: Float,
        atmoFilter: PorterDuffColorFilter?
    ) {
        val wakeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.shipWakeSprite else null
        val searchBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.searchlightSprite else null
        // 7. INTACT & DEDICATED BATTLE-DAMAGED SUNK WARSHIP MODELS + HD LIFEBOAT & WRECKAGE DEBRIS!
        val sinkMap = if (showPlayerBoard) playerSinkAnims else enemySinkAnims
        val shipsToDraw = if (showPlayerBoard) playerShips else enemyShips.filter { isShipSunk(it, enemyFog) || battleStatus != "PLAYING" }
        val lbBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.lifeboatSprite else null
        val debBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.debrisSprite else null

        for (ship in shipsToDraw) {
            val sunk = isShipSunk(ship, if (showPlayerBoard) playerHits else enemyFog)
            val sp = if (sunk) (sinkMap[ship.id] ?: 1f).coerceIn(0f, 1f) else 0f

            val minC = ship.cells.minOf { it.first }.toFloat()
            val minR = ship.cells.minOf { it.second }.toFloat()
            val shipCxG = minC + (if (ship.horizontal) ship.length * 0.5f else 0.5f)
            val shipCyG = minR + (if (ship.horizontal) 0.5f else ship.length * 0.5f)

            val centerPt = proj(w, h, shipCxG, shipCyG, if (sunk) -0.04f * sp else 0f)
            val rightPt = proj(w, h, shipCxG + 1f, shipCyG, 0f)
            val localCell = abs(rightPt.x - centerPt.x).coerceAtLeast(cellPx * 0.65f)
            val bob = if (sunk) 0f else sin(sim.timeSec * 2.6f + ship.id * 1.4f) * 1.6.dp.toPx()

            val isGunboat = (ship.shipClass == WarshipClass.GUNBOAT)
            val drawLen = localCell * (if (isGunboat) 0.94f else (ship.length * 0.96f)) * (1f - sp * 0.04f)
            val drawWid = localCell * (when (ship.shipClass) { WarshipClass.CARRIER -> 1.06f; WarshipClass.GUNBOAT -> 0.56f; else -> 0.98f }) * (1f - sp * 0.06f)
            val baseAngle = if (ship.horizontal) 0f else 90f
            val waveRollDeg = if (sunk) (sin(sp * PI).toFloat() * 7f) else (sin(sim.timeSec * 2.1f + ship.id * 1.9f) * 1.45f * sim.waveAmp)

            // Photorealistic HD Kelvin Wake OR Iridescent Oil Slick + Rescue Lifeboat, Flare Ring & Charred Debris!
            val oilBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.oilSlickSprite else null
            val flareBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.rescueFlareSprite else null
            val cyS = centerPt.y + bob
            val xR = centerPt.x + drawLen * 0.5f
            val xL = centerPt.x - drawLen * 0.5f

            if (!sunk) {
                // Photorealistic turbulent propeller foam wake PNG trailing cleanly behind the stern
                if (wakeBmp != null) {
                    val wPulse = 0.96f + 0.06f * sin(sim.timeSec * 3.8f + ship.id)
                    val wakeLen = localCell * (if (isGunboat) 0.72f else 1.25f) * wPulse
                    val wakeWid = drawWid * 0.82f * wPulse
                    nc.save()
                    nc.rotate(baseAngle + waveRollDeg, centerPt.x, cyS)
                    spritePaint.alpha = lerpF(168f, 114f, sim.nightAmt).roundToInt()
                    spriteRect.set(xR - localCell * 0.25f, cyS - wakeWid * 0.5f, xR + wakeLen, cyS + wakeWid * 0.5f)
                    nc.drawBitmap(wakeBmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
            } else {
                nc.save()
                nc.rotate(baseAngle + waveRollDeg, centerPt.x, cyS)
                if (oilBmp != null) {
                    spritePaint.alpha = lerpF(182f, 96f, ((sp - 0.50f) / 0.50f).coerceIn(0f, 1f)).roundToInt()
                    spriteRect.set(centerPt.x - drawLen * 0.62f, cyS - drawWid * 0.78f, centerPt.x + drawLen * 0.62f, cyS + drawWid * 0.78f)
                    nc.drawBitmap(oilBmp, null, spriteRect, spritePaint)
                }
                val drift = sp * 13.dp.toPx()
                val lbPhase = sim.timeSec * 1.9f + ship.id * 2.3f
                val lbBobX = cos(lbPhase) * 2.0.dp.toPx() * sim.waveAmp
                val lbBobY = sin(lbPhase * 1.18f) * 1.8.dp.toPx() * sim.waveAmp
                val lbYaw = sin(lbPhase * 0.72f) * 10f * sim.waveAmp
                if (lbBmp != null) {
                    val lbCx = centerPt.x + lbBobX
                    val lbCy = cyS + drawWid * 0.48f + drift + lbBobY
                    val lbW = cellPx * 0.26f; val lbH = lbW * (lbBmp.height.toFloat() / lbBmp.width.toFloat().coerceAtLeast(1f))
                    nc.save()
                    nc.rotate(lbYaw, lbCx, lbCy)
                    spritePaint.alpha = 242
                    spriteRect.set(lbCx - lbW * 0.5f, lbCy - lbH * 0.5f, lbCx + lbW * 0.5f, lbCy + lbH * 0.5f)
                    nc.drawBitmap(lbBmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
                if (debBmp != null) {
                    val debCx = centerPt.x + 10f - lbBobX * 0.85f
                    val debCy = cyS - drawWid * 0.52f - drift * 0.6f - lbBobY * 0.85f
                    val dSz = cellPx * 0.34f
                    nc.save()
                    nc.rotate(-lbYaw * 1.3f + ship.id * 37f, debCx, debCy)
                    spritePaint.alpha = 220
                    spriteRect.set(debCx - dSz * 0.5f, debCy - dSz * 0.5f, debCx + dSz * 0.5f, debCy + dSz * 0.5f)
                    nc.drawBitmap(debBmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
                if (flareBmp != null) {
                    val flCx = centerPt.x - drawLen * 0.24f + lbBobX * 0.7f
                    val flCy = cyS - drawWid * 0.44f - drift * 0.4f
                    val fSz = cellPx * 0.20f
                    nc.save()
                    nc.rotate(lbYaw * 0.8f, flCx, flCy)
                    spritePaint.colorFilter = null
                    spritePaint.alpha = 235
                    spriteRect.set(flCx - fSz * 0.5f, flCy - fSz * 0.5f, flCx + fSz * 0.5f, flCy + fSz * 0.5f)
                    nc.drawBitmap(flareBmp, null, spriteRect, spritePaint)
                    spritePaint.colorFilter = atmoFilter
                    nc.restore()
                }
                nc.restore()
            }

            // Dedicated 3-Stage Faction Warship Sprite: Intact -> Burning Wreck (`*_sunk`) -> Broken Submerged Seabed Wreck (`*_seabed`)!
            val isEnemyShip = !showPlayerBoard
            val seabedBlend = if (sunk) ((sp - 0.50f) / 0.42f).coerceIn(0f, 1f) else 0f
            val surfaceBmp = NavalTextureAtlas.shipBitmap(ship.shipClass, sunk = sunk, isEnemy = isEnemyShip)
            val seabedBmp = if (sunk && seabedBlend > 0.01f) NavalTextureAtlas.seabedShipBitmap(ship.shipClass, isEnemy = isEnemyShip) else null

            // 1) Submerged broken-apart seabed wreck resting deep on the ocean floor
            if (seabedBmp != null && seabedBlend > 0.01f) {
                val subScale = 1f - seabedBlend * 0.06f
                val sLen = drawLen * subScale
                val sNatWid = sLen * (seabedBmp.height.toFloat() / seabedBmp.width.toFloat().coerceAtLeast(1f))
                val sFinalWid = if (isGunboat) sNatWid.coerceIn(localCell * 0.28f, localCell * 0.54f) else sNatWid.coerceIn(localCell * 0.62f, localCell * 1.24f)
                nc.save()
                nc.rotate(baseAngle + waveRollDeg * (1f - seabedBlend * 0.72f), centerPt.x, cyS)
                shipPaint.colorFilter = seabedSubmergedFilter
                shipPaint.alpha = (seabedBlend * lerpF(186f, 134f, sim.nightAmt)).roundToInt().coerceIn(0, 195)
                spriteRect.set(centerPt.x - sLen * 0.50f, cyS - sFinalWid * 0.50f, centerPt.x + sLen * 0.50f, cyS + sFinalWid * 0.50f)
                nc.drawBitmap(seabedBmp, null, spriteRect, shipPaint)
                shipPaint.colorFilter = null; shipPaint.alpha = 255
                nc.restore()
            }

            // 2) Surface hull (intact OR burning wreck fading away as it sinks down to the seabed!)
            val surfaceAlpha = if (sunk) ((1f - seabedBlend) * 246f).roundToInt().coerceIn(0, 246) else 255
            if (surfaceBmp != null && surfaceAlpha > 2) {
                val naturalWid = drawLen * (surfaceBmp.height.toFloat() / surfaceBmp.width.toFloat().coerceAtLeast(1f))
                val finalWid = if (isGunboat) naturalWid.coerceIn(localCell * 0.26f, localCell * 0.50f) else naturalWid.coerceIn(localCell * 0.58f, localCell * 1.18f)
                // Soft feathered seabed hull shadow projected onto the ocean floor below floating ships
                val shAlpha = if (sunk) ((1f - seabedBlend) * 0.26f) else 0.26f
                if (shAlpha > 0.02f) {
                    val shX = centerPt.x + 7.dp.toPx(); val shY = cyS + 11.dp.toPx()
                    rotate(degrees = baseAngle + waveRollDeg, pivot = Offset(shX, shY)) {
                        drawOval(
                            Brush.radialGradient(listOf(Color(0xFF010A14).copy(alpha = shAlpha), Color.Transparent), Offset(shX, shY), drawLen * 0.50f),
                            Offset(shX - drawLen * 0.50f, shY - finalWid * 0.46f),
                            Size(drawLen, finalWid * 0.92f)
                        )
                    }
                }
                nc.save()
                nc.rotate(baseAngle + waveRollDeg, centerPt.x, cyS)
                shipPaint.colorFilter = when {
                    sunk && !NavalTextureAtlas.hasDedicatedSunkModel(ship.shipClass, isEnemy = isEnemyShip) -> sunkShipFilter
                    else -> atmoFilter
                }
                shipPaint.alpha = surfaceAlpha
                spriteRect.set(centerPt.x - drawLen * 0.50f, cyS - finalWid * 0.50f, centerPt.x + drawLen * 0.50f, cyS + finalWid * 0.50f)
                nc.drawBitmap(surfaceBmp, null, spriteRect, shipPaint)
                shipPaint.colorFilter = null; shipPaint.alpha = 255
                nc.restore()
            }

            // Organic boiling white sea-foam cloud while ship plunges beneath the waves (`vfx_sinking_foam.png` — ZERO white oval!)
            if (sunk && sp in 0.44f..0.92f) {
                val sinkFoamBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.sinkingFoamSprite else null
                if (sinkFoamBmp != null) {
                    val qProg = ((sp - 0.44f) / 0.48f).coerceIn(0f, 1f)
                    val qAlpha = (sin(qProg * PI).toFloat() * 228f).roundToInt().coerceIn(0, 235)
                    val fLen = drawLen * (1.02f + qProg * 0.22f)
                    val fWid = drawWid * (0.98f + qProg * 0.34f)
                    nc.save()
                    nc.rotate(baseAngle + waveRollDeg * 0.4f, centerPt.x, cyS)
                    spritePaint.alpha = qAlpha
                    spriteRect.set(centerPt.x - fLen * 0.5f, cyS - fWid * 0.5f, centerPt.x + fLen * 0.5f, cyS + fWid * 0.5f)
                    nc.drawBitmap(sinkFoamBmp, null, spriteRect, spritePaint)
                    nc.restore()
                }
            }

            // Soft Hazy Volumetric Searchlight Beam fades in gradually on Surface Warships as night falls (NEVER on Submarines!)
            if (!sunk && sim.nightAmt > 0.25f && ship.shipClass != WarshipClass.SUBMARINE && searchBmp != null) {
                val sweepOff = sin(sim.timeSec * 0.85f + ship.id * 2.1f) * 18f
                val beamLen = localCell * 1.55f
                val beamWid = localCell * 0.62f
                nc.save()
                nc.rotate(baseAngle + waveRollDeg, centerPt.x, cyS)
                nc.rotate(180f + sweepOff, xL + drawLen * 0.24f, cyS)
                spritePaint.colorFilter = null
                spritePaint.alpha = (((sim.nightAmt - 0.25f) / 0.75f).coerceIn(0f, 1f) * 116f).roundToInt()
                spriteRect.set(xL + drawLen * 0.24f, cyS - beamWid * 0.5f, xL + drawLen * 0.24f + beamLen, cyS + beamWid * 0.5f)
                nc.drawBitmap(searchBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
                nc.restore()
            }
        }

        // 8. 6-FRAME VOLUMETRIC FIRE & SMOKE (`vfx_fire_0..5`) + HD MISS RING (`vfx_miss_ring`) + HD SONAR BEACON (`obj_sonar_buoy`)!
        val activeGrid = if (showPlayerBoard) playerHits else enemyFog
        val missBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.missRingSprite else null
        val sonarBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.sonarBuoySprite else null
        for (r in 0 until n) for (c in 0 until n) {
            val st = activeGrid[r][c]
            if (st == 0) continue
            val cpt = proj(w, h, c + 0.5f, r + 0.5f, 0f)
            when (st) {
                1 -> {
                    // Subtle multi-variant feathered ocean foam patch (zero repetitive white donuts!)
                    val mVars = if (NavalTextureAtlas.ready) NavalTextureAtlas.missVariants else emptyList()
                    val chosenMissBmp = if (mVars.isNotEmpty()) mVars[(c * 3 + r * 5) % mVars.size] else missBmp
                    val mPhase = sim.timeSec * 1.5f + c * 1.9f + r * 2.7f
                    val mOffX = cos(mPhase) * 1.0.dp.toPx() * sim.waveAmp
                    val mOffY = sin(mPhase * 0.9f) * 1.0.dp.toPx() * sim.waveAmp
                    val pulseR = cellPx * (0.31f + 0.025f * sin(mPhase * 1.2f))
                    val mRot = ((c * 73 + r * 137) % 360) + sin(sim.timeSec * 0.55f + c + r) * 10f
                    if (chosenMissBmp != null) {
                        nc.save()
                        nc.rotate(mRot, cpt.x + mOffX, cpt.y + mOffY)
                        spritePaint.alpha = if (mVars.isNotEmpty()) (148 + (sin(mPhase) * 16f).roundToInt()).coerceIn(124, 168) else 96
                        spriteRect.set(cpt.x + mOffX - pulseR, cpt.y + mOffY - pulseR, cpt.x + mOffX + pulseR, cpt.y + mOffY + pulseR)
                        nc.drawBitmap(chosenMissBmp, null, spriteRect, spritePaint)
                        nc.restore()
                    } else {
                        drawCircle(Color(0x28BAE6FD), pulseR * 0.55f, Offset(cpt.x + mOffX, cpt.y + mOffY))
                    }
                }
                2 -> {
                    // 8-Frame Organic Flame — burns brightly while ship is afloat or sinking, then extinguishes cleanly on seabed!
                    val fireInt = cellFireIntensity(c, r, showPlayerBoard)
                    if (fireInt > 0.02f) {
                        val seed = c * 13 + r * 7
                        val fScale = (0.92f + 0.12f * sin(sim.timeSec * 9.5f + seed)) * (0.45f + 0.55f * fireInt)
                        val sway = sin(sim.timeSec * 6.2f + seed) * cellPx * 0.04f
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color(0x82FF6D00).copy(alpha = 0.51f * fireInt), Color(0x30FF1744).copy(alpha = 0.19f * fireInt), Color.Transparent),
                                cpt, cellPx * 0.62f * fScale
                            ),
                            cellPx * 0.62f * fScale, cpt
                        )
                        if (NavalTextureAtlas.ready && NavalTextureAtlas.fireFrames.isNotEmpty()) {
                            val fRad = cellPx * 0.48f * fScale
                            nc.save()
                            nc.rotate(((seed * 47f) + sin(sim.timeSec * 2.5f + seed) * 14f) % 360f, cpt.x + sway, cpt.y)
                            spritePaint.colorFilter = null
                            spriteRect.set(cpt.x + sway - fRad, cpt.y - fRad, cpt.x + sway + fRad, cpt.y + fRad)
                            drawCrossfaded(nc, NavalTextureAtlas.fireFrames.toList(), sim.timeSec * 12.5f + seed, loop = true, rect = spriteRect, baseAlpha = (248f * fireInt).roundToInt().coerceIn(0, 248))
                            spritePaint.colorFilter = atmoFilter
                            nc.restore()
                        }
                    }
                }
                3 -> {
                    val bp = 0.76f + 0.24f * sin(sim.timeSec * 7f)
                    val lockBmp = if (showPlayerBoard) {
                        (if (NavalTextureAtlas.ready) (NavalTextureAtlas.enemySonarBuoySprite ?: NavalTextureAtlas.enemyFlareBeaconSprite) else null) ?: sonarBmp
                    } else {
                        sonarBmp
                    }
                    if (showPlayerBoard) {
                        drawCircle(Brush.radialGradient(listOf(Color(0x48FF1744).copy(alpha = 0.34f * bp), Color.Transparent), cpt, cellPx * 0.50f), cellPx * 0.50f, cpt)
                    }
                    if (lockBmp != null) {
                        val sr = cellPx * 0.38f * bp
                        spritePaint.colorFilter = null
                        spritePaint.alpha = 245
                        spriteRect.set(cpt.x - sr, cpt.y - sr, cpt.x + sr, cpt.y + sr)
                        nc.drawBitmap(lockBmp, null, spriteRect, spritePaint)
                        spritePaint.colorFilter = atmoFilter
                    } else {
                        val col = if (showPlayerBoard) Color(0xFFFF5252) else Color(0xFFFACC15)
                        drawCircle(col.copy(alpha = 0.28f * bp), cellPx * 0.40f, cpt)
                        drawCircle(col, cellPx * 0.22f, cpt, style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }

    }

    private fun DrawScope.drawCombatEffectsAndProjectiles(
        nc: AndroidCanvas,
        n: Int,
        w: Float,
        h: Float,
        cellPx: Float,
        atmoFilter: PorterDuffColorFilter?
    ) {
        val nf = n.toFloat()
        val cNW = proj(w, h, 0f, 0f, 0f)
        val cNE = proj(w, h, nf, 0f, 0f)
        val cSW = proj(w, h, 0f, nf, 0f)
        // 9. Photorealistic Ocean Water Splash Crowns + Shockwave Foam Rings + Volumetric Naval Explosions (V12!)
        val spFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.splashFrames else emptyList()
        val shockBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.shockwaveRingSprite else null
        val emberBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.emberSparkSprite else null
        for (g in geysers) {
            val p = g.progress.coerceIn(0f, 0.999f)
            val basePt = proj(w, h, g.gx, g.gy, 0.01f)
            if (shockBmp != null) {
                val swRad = cellPx * (0.38f + 0.68f * p)
                nc.save()
                nc.rotate((g.gx * 57f + g.gy * 31f + p * 28f) % 360f, basePt.x, basePt.y)
                spritePaint.alpha = ((1f - p) * 205f).roundToInt().coerceIn(0, 215)
                spriteRect.set(basePt.x - swRad, basePt.y - swRad, basePt.x + swRad, basePt.y + swRad)
                nc.drawBitmap(shockBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
            if (spFrames.isNotEmpty()) {
                val spRad = cellPx * (0.58f + 0.32f * p)
                spriteRect.set(basePt.x - spRad, basePt.y - spRad, basePt.x + spRad, basePt.y + spRad)
                drawCrossfaded(nc, spFrames, p * (spFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = ((1f - p * p * 0.55f) * 255f).roundToInt().coerceIn(0, 255))
            } else if (NavalTextureAtlas.ready) {
                val baseW = cellPx * (0.45f + 0.36f * p)
                spritePaint.alpha = ((1f - p * p) * 235f).roundToInt().coerceIn(0, 255)
                spriteRect.set(basePt.x - baseW, basePt.y - baseW * 0.65f, basePt.x + baseW, basePt.y + baseW * 0.45f)
                nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
            }
        }
        val expFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.explosionFrames else emptyList()
        val expBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.explosionSprite else null
        for (ex in explosions) {
            val p = ex.progress.coerceIn(0f, 0.999f)
            val seaPt = proj(w, h, ex.gx, ex.gy, 0.01f)
            val ePt = proj(w, h, ex.gx, ex.gy, ex.gz + p * 0.14f)
            // Expanding ocean blast shockwave foam ring on the water surface beneath detonation
            if (shockBmp != null) {
                val swRad = cellPx * ex.scale * (0.48f + 0.96f * p)
                nc.save()
                nc.rotate((ex.gx * 41f + ex.gy * 73f + p * 35f) % 360f, seaPt.x, seaPt.y)
                spritePaint.alpha = ((1f - p) * 225f).roundToInt().coerceIn(0, 230)
                spriteRect.set(seaPt.x - swRad, seaPt.y - swRad, seaPt.x + swRad, seaPt.y + swRad)
                nc.drawBitmap(shockBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
            if (expFrames.isNotEmpty()) {
                val eRad = cellPx * ex.scale * (0.76f + 0.40f * sin(p * PI * 0.72f).toFloat())
                val a = ((1f - p * p * 0.45f) * 255f).roundToInt().coerceIn(0, 255)
                spritePaint.colorFilter = null
                spriteRect.set(ePt.x - eRad, ePt.y - eRad, ePt.x + eRad, ePt.y + eRad)
                drawCrossfaded(nc, expFrames, p * (expFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = a)
                spritePaint.colorFilter = atmoFilter
            } else if (expBmp != null) {
                val eRad = cellPx * ex.scale * (0.42f + 0.95f * sin(p * PI * 0.65f).toFloat())
                val a = (1f - p * p).coerceIn(0f, 1f)
                spritePaint.colorFilter = null
                spritePaint.alpha = (a * 255f).roundToInt().coerceIn(0, 255)
                spriteRect.set(ePt.x - eRad, ePt.y - eRad, ePt.x + eRad, ePt.y + eRad)
                nc.drawBitmap(expBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
            }
            // Incandescent molten spark & shrapnel burst radiating outward during early detonation
            if (emberBmp != null && p < 0.72f) {
                val spProg = (p / 0.72f).coerceIn(0f, 1f)
                val spRad = cellPx * ex.scale * (0.45f + 0.88f * spProg)
                nc.save()
                nc.rotate((ex.gx * 83f + ex.gy * 29f + spProg * 22f) % 360f, ePt.x, ePt.y)
                spritePaint.colorFilter = null
                spritePaint.alpha = ((1f - spProg * spProg) * 240f).roundToInt().coerceIn(0, 245)
                spriteRect.set(ePt.x - spRad, ePt.y - spRad, ePt.x + spRad, ePt.y + spRad)
                nc.drawBitmap(emberBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
                nc.restore()
            }
        }

        // 10. Subtle Fading Tactical Target Lock-On Crosshair (vanishes cleanly after impact!)
        targetReticleCell?.let { (tc, tr) ->
            if (!showPlayerBoard && battleStatus == "PLAYING" && sim.reticleFade > 0.03f) {
                val rf = sim.reticleFade.coerceIn(0f, 1f)
                val rPt = proj(w, h, tc + 0.5f, tr + 0.5f, 0f)
                val retCol = when (activeWeapon) {
                    "TORPEDO" -> Color(0xFF38BDF8)
                    "JETS" -> Color(0xFFFFAB40)
                    "SALVO" -> Color(0xFFFF5286)
                    "SONAR" -> omniBeatGlassSafeColor(Color(0xFF2EE6A6))
                    else -> Color(0xFF7DD3FC)
                }
                val retR = cellPx * (0.38f + 0.04f * sin(sim.timeSec * 8f))
                rotate(degrees = (sim.timeSec * 55f) % 360f, pivot = rPt) {
                    drawCircle(retCol.copy(alpha = 0.52f * rf), retR, rPt, style = Stroke(1.3.dp.toPx()))
                    for (k in 0..3) {
                        val a = (k * PI / 2.0).toFloat()
                        drawLine(retCol.copy(alpha = 0.72f * rf), Offset(rPt.x + cos(a) * retR * 0.68f, rPt.y + sin(a) * retR * 0.68f), Offset(rPt.x + cos(a) * retR * 1.14f, rPt.y + sin(a) * retR * 1.14f), 1.4.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }

        // 11. Underwater Torpedoes (Allied `proj_torpedo` UP vs Crimson Armada `enemy_torpedo` DOWN!)
        val torpWakeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.torpedoWakeSprite else null
        for (tp in torpedoes) {
            if (tp.isEnemy != showPlayerBoard) continue
            val torpBmp = if (NavalTextureAtlas.ready) {
                if (tp.isEnemy) (NavalTextureAtlas.enemyTorpedoSprite ?: NavalTextureAtlas.projTorpedo) else NavalTextureAtlas.projTorpedo
            } else null
            val tPt = proj(w, h, tp.col + 0.5f, tp.currentGy, 0.01f)
            val tailGy = if (tp.isEnemy) (tp.currentGy - 1.9f).coerceAtLeast(0f) else (tp.currentGy + 1.9f).coerceAtMost(n.toFloat())
            val tailPt = proj(w, h, tp.col + 0.5f, tailGy, 0.01f)
            if (torpWakeBmp != null) {
                val wLen = abs(tailPt.y - tPt.y).coerceAtLeast(cellPx * 0.7f)
                val wWid = cellPx * 0.34f
                val midY = (tPt.y + tailPt.y) * 0.5f
                nc.save()
                nc.rotate(if (tp.isEnemy) -90f else 90f, tPt.x, midY)
                spritePaint.alpha = 200
                spriteRect.set(tPt.x - wLen * 0.5f, midY - wWid * 0.5f, tPt.x + wLen * 0.5f, midY + wWid * 0.5f)
                nc.drawBitmap(torpWakeBmp, null, spriteRect, spritePaint)
                nc.restore()
            } else {
                drawLine(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.65f), Color(0xFF7DD3FC).copy(alpha = 0.25f), Color.Transparent), min(tPt.y, tailPt.y), max(tPt.y, tailPt.y)), tPt, tailPt, 4.5.dp.toPx(), StrokeCap.Round)
            }
            if (torpBmp != null) {
                val tLen = cellPx * 0.44f
                val tWid = tLen * (torpBmp.height.toFloat() / torpBmp.width.toFloat().coerceAtLeast(1f))
                nc.save()
                nc.rotate(if (tp.isEnemy) 90f else -90f, tPt.x, tPt.y)
                spritePaint.alpha = 255
                spriteRect.set(tPt.x - tLen * 0.5f, tPt.y - tWid * 0.5f, tPt.x + tLen * 0.5f, tPt.y + tWid * 0.5f)
                nc.drawBitmap(torpBmp, null, spriteRect, spritePaint)
                nc.restore()
            } else {
                drawRoundRect(if (tp.isEnemy) Color(0xFFFF5252) else Color(0xFFE2E8F0), Offset(tPt.x - 3.dp.toPx(), tPt.y - 8.dp.toPx()), Size(6.dp.toPx(), 16.dp.toPx()), CornerRadius(4f, 4f))
            }
        }

        // 12A. Continuous Volumetric White Rocket Exhaust Trail (drawn cleanly UNDER flying missiles!)
        if (NavalTextureAtlas.ready) {
            val rSmokeFrames = NavalTextureAtlas.missileSmokeFrames
            val fallbackSmoke = NavalTextureAtlas.smokePlumeSprite ?: NavalTextureAtlas.smokeCloudSprite
            for (sm in smokePuffs) {
                if (!sm.isRocketSmoke) continue
                val lf = sm.life.coerceIn(0f, 1f)
                val halfS = sm.sizePx * 0.5f
                val bmp = if (rSmokeFrames.isNotEmpty()) rSmokeFrames[sm.variant % rSmokeFrames.size] else fallbackSmoke
                nc.save()
                nc.rotate(sm.rotationDeg, sm.x, sm.y)
                spritePaint.colorFilter = atmoFilter
                spritePaint.alpha = (lf * lf * 172f).roundToInt().coerceIn(0, 180)
                spriteRect.set(sm.x - halfS, sm.y - halfS, sm.x + halfS, sm.y + halfS)
                nc.drawBitmap(bmp, null, spriteRect, spritePaint)
                nc.restore()
            }
        }

        // 12B. 4-Frame Animated VLS Launch Ignition Blasts (`vfx_missile_launch_0..3.webp`)!
        val launchFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.missileLaunchFrames else emptyList()
        for (lb in launchBursts) {
            if (lb.isEnemy != showPlayerBoard) continue
            if (launchFrames.isEmpty()) continue
            val lp = lb.progress.coerceIn(0f, 0.999f)
            val lPt = proj(w, h, lb.gx, lb.gy, 0.04f)
            val lRad = cellPx * (0.40f + 0.52f * sin(lp * PI * 0.65).toFloat())
            nc.save()
            nc.rotate((lb.rotDeg + lp * 24f) % 360f, lPt.x, lPt.y)
            spritePaint.colorFilter = null
            spriteRect.set(lPt.x - lRad, lPt.y - lRad, lPt.x + lRad, lPt.y + lRad)
            drawCrossfaded(nc, launchFrames, lp * (launchFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = ((1f - lp * lp * 0.62f) * 245f).roundToInt().coerceIn(0, 245))
            spritePaint.colorFilter = atmoFilter
            nc.restore()
        }

        // 12C. V13 Frame-by-Frame Animated Cruise Missiles & Salvo Rockets + 4-Frame Perspective Terminal Dive Plunge!
        val flameFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.missileFlameFrames else emptyList()
        for (m in missiles) {
            if (m.isEnemyShell != showPlayerBoard) continue
            val p = m.progress.coerceIn(0f, 1f)
            val curSt = evalMissileTrajectory(m, p)
            val nxtSt = evalMissileTrajectory(m, (p + 0.025f).coerceAtMost(1f))
            val mgx = curSt[0]; val mgy = curSt[1]; val mgz = curSt[2]; val divePhase = curSt[3]
            val groundPt = proj(w, h, mgx, mgy, 0f)
            val airPt = proj(w, h, mgx, mgy, mgz)
            val nextAir = proj(w, h, nxtSt[0], nxtSt[1], nxtSt[2])
            val angDeg = (atan2((nextAir.y - airPt.y).toDouble(), (nextAir.x - airPt.x).toDouble()) * 180.0 / PI).toFloat()

            // Realistic Altitude-Reactive Feathered Ocean Shadow (rushes toward missile & sharpens during terminal dive!)
            val altNorm = (mgz / m.peakZ.coerceAtLeast(0.5f)).coerceIn(0f, 1f)
            val shAlpha = lerpF(0.42f, 0.14f, altNorm)
            val shLen = cellPx * lerpF(0.32f, 0.56f, altNorm) * (1f - divePhase * 0.35f)
            val shWid = cellPx * lerpF(0.14f, 0.28f, altNorm)
            rotate(degrees = angDeg, pivot = groundPt) {
                drawOval(
                    Brush.radialGradient(listOf(Color(0xFF010812).copy(alpha = shAlpha), Color.Transparent), groundPt, shLen * 0.55f),
                    Offset(groundPt.x - shLen * 0.5f, groundPt.y - shWid * 0.5f),
                    Size(shLen, shWid)
                )
            }

            // Subtle converging air-pressure ripple on the water surface during final terminal dive!
            if (divePhase > 0.28f && shockBmp != null) {
                val dpNorm = ((divePhase - 0.28f) / 0.72f).coerceIn(0f, 1f)
                val tgtPt = proj(w, h, m.targetGx, m.targetGy, 0f)
                val dRad = cellPx * (0.48f - dpNorm * 0.24f)
                nc.save()
                nc.rotate(dpNorm * 65f, tgtPt.x, tgtPt.y)
                spritePaint.colorFilter = if (m.isEnemyShell) enemySonarTintFilter else null
                spritePaint.alpha = (sin(dpNorm * PI).toFloat() * 140f).roundToInt().coerceIn(0, 145)
                spriteRect.set(tgtPt.x - dRad, tgtPt.y - dRad, tgtPt.x + dRad, tgtPt.y + dRad)
                nc.drawBitmap(shockBmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
                nc.restore()
            }

            val cruiseFrames = if (NavalTextureAtlas.ready) {
                when {
                    m.isEnemyShell && m.isSalvo -> NavalTextureAtlas.enemySalvoRocketFrames
                    m.isEnemyShell -> NavalTextureAtlas.enemyCruiseMissileFrames
                    m.isSalvo -> NavalTextureAtlas.salvoRocketFrames
                    else -> NavalTextureAtlas.cruiseMissileFrames
                }
            } else emptyList()
            val diveFrames = if (NavalTextureAtlas.ready) {
                when {
                    m.isEnemyShell && m.isSalvo -> NavalTextureAtlas.enemySalvoRocketDiveFrames
                    m.isEnemyShell -> NavalTextureAtlas.enemyCruiseMissileDiveFrames
                    m.isSalvo -> NavalTextureAtlas.salvoRocketDiveFrames
                    else -> NavalTextureAtlas.cruiseMissileDiveFrames
                }
            } else emptyList()
            val fallbackBmp = if (NavalTextureAtlas.ready) {
                when {
                    m.isEnemyShell && m.isSalvo -> NavalTextureAtlas.enemySalvoRocketSprite ?: NavalTextureAtlas.projEnemyMissile
                    m.isEnemyShell -> NavalTextureAtlas.enemyCruiseMissileSprite ?: NavalTextureAtlas.projEnemyMissile
                    m.isSalvo -> NavalTextureAtlas.projSalvoRocket
                    else -> NavalTextureAtlas.projCruiseMissile
                }
            } else null

            val isDiving = (divePhase > 0.02f && diveFrames.isNotEmpty())
            val activeFrames = if (isDiving) diveFrames else cruiseFrames
            val refBmp = activeFrames.firstOrNull() ?: fallbackBmp

            if (refBmp != null) {
                // Altitude depth perspective scale (slightly larger high in air, plunging down into target!)
                val altScale = (0.94f + altNorm * 0.24f)
                val baseLen = cellPx * (if (m.isSalvo) 0.56f else 0.62f) * altScale
                // Foreshorten smoothly during steep terminal dive so the plunge feels 100% 3D!
                val mLen = baseLen * (1f - divePhase * 0.28f)
                val refAspect = refBmp.height.toFloat() / refBmp.width.toFloat().coerceAtLeast(1f)
                val mWid = (mLen * refAspect).coerceIn(cellPx * 0.16f, cellPx * 0.46f)
                val bankWobbleDeg = if (!isDiving) sin(m.animPhase * 0.35f) * 1.6f else 0f

                nc.save()
                nc.rotate(angDeg + bankWobbleDeg, airPt.x, airPt.y)

                // 1) 4-Frame Animated Supersonic Mach-Diamond Afterburner Flame (tightly fitted to rear nozzle!)
                if (flameFrames.isNotEmpty()) {
                    val pulse = 0.90f + 0.16f * sin(m.animPhase * 1.4f)
                    val diveFlameFactor = (1f - divePhase * 0.34f)
                    val flLen = baseLen * 0.88f * pulse * diveFlameFactor
                    val flWid = (baseLen * 0.24f * (0.94f + 0.10f * cos(m.animPhase * 1.7f))).coerceIn(6.dp.toPx(), cellPx * 0.24f)
                    val nozzleX = airPt.x - mLen * 0.46f
                    spritePaint.colorFilter = null
                    spriteRect.set(nozzleX - flLen, airPt.y - flWid * 0.5f, nozzleX + mLen * 0.05f, airPt.y + flWid * 0.5f)
                    drawCrossfaded(nc, flameFrames, m.animPhase * 1.15f, loop = true, rect = spriteRect, baseAlpha = 246)
                }

                // 2) Animated Missile Body (4-Frame Cruise OR 4-Frame Perspective Pitch-Down Dive!)
                spritePaint.colorFilter = atmoFilter
                spriteRect.set(airPt.x - mLen * 0.52f, airPt.y - mWid * 0.5f, airPt.x + mLen * 0.48f, airPt.y + mWid * 0.5f)
                if (isDiving) {
                    val diveFramePos = (divePhase * (diveFrames.size - 1)).coerceIn(0f, (diveFrames.size - 1).toFloat())
                    drawCrossfaded(nc, diveFrames, diveFramePos, loop = false, rect = spriteRect, baseAlpha = 255)
                } else if (cruiseFrames.isNotEmpty()) {
                    drawCrossfaded(nc, cruiseFrames, m.animPhase * 0.45f, loop = true, rect = spriteRect, baseAlpha = 255)
                } else {
                    spritePaint.alpha = 255
                    nc.drawBitmap(refBmp, null, spriteRect, spritePaint)
                }

                // 3) Subtle glowing hot-nozzle core highlight visible on upturned tail during steep dive!
                if (divePhase > 0.25f) {
                    val tailX = airPt.x - mLen * 0.44f
                    val glowR = cellPx * (0.07f + divePhase * 0.06f)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color(0xFFFFFDE7).copy(alpha = 0.72f * divePhase), Color(0xFFFF9100).copy(alpha = 0.42f * divePhase), Color.Transparent),
                            Offset(tailX, airPt.y), glowR
                        ),
                        glowR, Offset(tailX, airPt.y)
                    )
                }
                nc.restore()
            } else {
                rotate(degrees = angDeg, pivot = airPt) {
                    drawOval(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFFF6E40), Color(0xFFFEF08A)), airPt.x - 30.dp.toPx(), airPt.x), Offset(airPt.x - 30.dp.toPx(), airPt.y - 3.dp.toPx()), Size(30.dp.toPx(), 6.dp.toPx()))
                    drawRoundRect(Color(0xFFF8FAFC), Offset(airPt.x - 8.dp.toPx(), airPt.y - 2.5.dp.toPx()), Size(16.dp.toPx(), 5.dp.toPx()), CornerRadius(3f, 3f))
                }
            }
        }

        // 13. Twin Stealth Fighter Jets Airstrike (Allied L->R vs Crimson Armada R->L!) + Orbital Satellite!
        for (sq in jetSquadrons) {
            if (sq.isEnemy != showPlayerBoard) continue
            val jetBmp = if (NavalTextureAtlas.ready) {
                if (sq.isEnemy) (NavalTextureAtlas.enemyJetSprite ?: NavalTextureAtlas.fighterJetSprite) else NavalTextureAtlas.fighterJetSprite
            } else null
            val bombBmp = if (NavalTextureAtlas.ready) {
                if (sq.isEnemy) (NavalTextureAtlas.enemyAerialBombSprite ?: NavalTextureAtlas.projAerialBomb) else NavalTextureAtlas.projAerialBomb
            } else null
            val jetGx = if (sq.isEnemy) (n + 1.5f) - sq.progress * (n + 3.0f) else -1.5f + sq.progress * (n + 3.0f)
            val dirSign = if (sq.isEnemy) -1f else 1f
            if (bombBmp != null) {
                for (colDrop in sq.pendingCols) {
                    val distAhead = if (sq.isEnemy) (jetGx - (colDrop + 0.5f)) else ((colDrop + 0.5f) - jetGx)
                    if (distAhead in 0.0f..1.4f) {
                        val bFrac = (1f - distAhead / 1.4f).coerceIn(0f, 1f)
                        val bPt = proj(w, h, colDrop + 0.5f - dirSign * (1f - bFrac) * 0.45f, sq.rowIndex + 0.5f, (1f - bFrac) * 1.0f)
                        val bLen = cellPx * 0.28f
                        val bWid = bLen * (bombBmp.height.toFloat() / bombBmp.width.toFloat().coerceAtLeast(1f))
                        nc.save()
                        nc.rotate(if (sq.isEnemy) 135f else 45f, bPt.x, bPt.y)
                        spritePaint.alpha = 250
                        spriteRect.set(bPt.x - bLen * 0.5f, bPt.y - bWid * 0.5f, bPt.x + bLen * 0.5f, bPt.y + bWid * 0.5f)
                        nc.drawBitmap(bombBmp, null, spriteRect, spritePaint)
                        nc.restore()
                    }
                }
            }
            val contrailBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.jetContrailSprite else null
            val jetPlumeBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.thrusterPlumeSprite else null
            for (wingOffset in floatArrayOf(-0.36f, 0.36f)) {
                val jgy = sq.rowIndex + 0.5f + wingOffset
                val jShadow = proj(w, h, jetGx, jgy, 0f); val jAir = proj(w, h, jetGx, jgy, 1.1f)
                val jw = cellPx * 0.78f
                val jh = if (jetBmp != null) jw * (jetBmp.height.toFloat() / jetBmp.width.toFloat().coerceAtLeast(1f)) else jw * 0.72f
                drawCircle(Brush.radialGradient(listOf(Color(0x2C010812), Color.Transparent), jShadow, jw * 0.42f), jw * 0.42f, jShadow)
                nc.save()
                if (sq.isEnemy) nc.rotate(180f, jAir.x, jAir.y)
                if (contrailBmp != null) {
                    val cLen = jw * 2.4f
                    val cWid = jh * 0.36f
                    spritePaint.colorFilter = null
                    spritePaint.alpha = 148
                    spriteRect.set(jAir.x - jw * 0.45f - cLen, jAir.y - jh * 0.30f - cWid * 0.5f, jAir.x - jw * 0.35f, jAir.y - jh * 0.30f + cWid * 0.5f)
                    nc.drawBitmap(contrailBmp, null, spriteRect, spritePaint)
                    spriteRect.set(jAir.x - jw * 0.45f - cLen, jAir.y + jh * 0.30f - cWid * 0.5f, jAir.x - jw * 0.35f, jAir.y + jh * 0.30f + cWid * 0.5f)
                    nc.drawBitmap(contrailBmp, null, spriteRect, spritePaint)
                }
                if (flameFrames.isNotEmpty()) {
                    val pLen = jw * (0.72f + 0.12f * sin(sim.timeSec * 36f))
                    val pWid = jh * 0.24f
                    spritePaint.colorFilter = null
                    spriteRect.set(jAir.x - jw * 0.46f - pLen, jAir.y - pWid * 0.5f, jAir.x - jw * 0.38f, jAir.y + pWid * 0.5f)
                    drawCrossfaded(nc, flameFrames, sim.timeSec * 28f, loop = true, rect = spriteRect, baseAlpha = 225)
                } else if (jetPlumeBmp != null) {
                    val pLen = jw * 0.72f
                    val pWid = jh * 0.24f
                    spritePaint.colorFilter = null
                    spritePaint.alpha = 210
                    spriteRect.set(jAir.x - jw * 0.45f - pLen, jAir.y - pWid * 0.5f, jAir.x - jw * 0.36f, jAir.y + pWid * 0.5f)
                    nc.drawBitmap(jetPlumeBmp, null, spriteRect, spritePaint)
                }
                if (jetBmp != null) {
                    spritePaint.colorFilter = atmoFilter
                    spritePaint.alpha = 255
                    spriteRect.set(jAir.x - jw * 0.55f, jAir.y - jh * 0.50f, jAir.x + jw * 0.45f, jAir.y + jh * 0.50f)
                    nc.drawBitmap(jetBmp, null, spriteRect, spritePaint)
                }
                nc.restore()
            }
        }

        sim.satelliteSweep?.let { sat ->
            if (sat.isEnemy == showPlayerBoard) {
                val spProg = sat.progress.coerceIn(0f, 1f)
                val scanY = cNW.y + (cSW.y - cNW.y) * spProg
                val beamOuter = if (sat.isEnemy) Color(0x55FF1744) else Color(0x5538BDF8)
                val beamCore = if (sat.isEnemy) Color(0xCCFF5252) else Color(0xCC7DD3FC)
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, beamOuter, beamCore, Color.Transparent), scanY - 24.dp.toPx(), scanY + 24.dp.toPx()), Offset(cNW.x, scanY - 24.dp.toPx()), Size(cNE.x - cNW.x, 48.dp.toPx()))
                drawLine(if (sat.isEnemy) Color(0xFFFFCDD2) else Color.White, Offset(cNW.x, scanY), Offset(cNE.x, scanY), 2.2.dp.toPx())
                val satBmp = if (NavalTextureAtlas.ready) {
                    if (sat.isEnemy) (NavalTextureAtlas.enemySatelliteSprite ?: NavalTextureAtlas.satelliteSprite) else NavalTextureAtlas.satelliteSprite
                } else null
                if (satBmp != null) {
                    val sw = 78.dp.toPx()
                    val sh = sw * (satBmp.height.toFloat() / satBmp.width.toFloat().coerceAtLeast(1f))
                    val sx = w * 0.5f + sin(spProg * PI).toFloat() * 18.dp.toPx()
                    spritePaint.colorFilter = null
                    spritePaint.alpha = 250
                    spriteRect.set(sx - sw * 0.5f, scanY - sh * 0.5f, sx + sw * 0.5f, scanY + sh * 0.5f)
                    nc.drawBitmap(satBmp, null, spriteRect, spritePaint)
                    spritePaint.colorFilter = atmoFilter
                }
            }
        }

        // 14. Soft Rising Smoke Clouds, Photorealistic Ocean Foam Ripples & Glowing Ember Sparks (V12!)
        val ripWaveBmp = if (NavalTextureAtlas.ready) (NavalTextureAtlas.shockwaveRingSprite ?: NavalTextureAtlas.sonarWaveSprite) else null
        val ripBubBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.bubbleClusterSprite else null
        for (rp in ripples) {
            val p = rp.progress.coerceIn(0f, 1f)
            val rad = (rp.maxRadius * (0.28f + 0.72f * p)).coerceAtLeast(4f)
            val bmp = if (rp.maxRadius < cellPx * 0.52f) (ripBubBmp ?: ripWaveBmp) else ripWaveBmp
            if (bmp != null) {
                spritePaint.colorFilter = null
                spritePaint.alpha = ((1f - p) * 170f).roundToInt().coerceIn(0, 185)
                spriteRect.set(rp.x - rad, rp.y - rad, rp.x + rad, rp.y + rad)
                nc.drawBitmap(bmp, null, spriteRect, spritePaint)
                spritePaint.colorFilter = atmoFilter
            }
        }
        if (NavalTextureAtlas.ready) {
            val smokeBmp = NavalTextureAtlas.smokePlumeSprite ?: NavalTextureAtlas.smokeCloudSprite
            for (sm in smokePuffs) {
                if (sm.isRocketSmoke) continue
                val lf = sm.life.coerceIn(0f, 1f); val halfS = sm.sizePx * 0.5f
                spritePaint.alpha = (lf * 145f).roundToInt().coerceIn(0, 255)
                nc.save(); nc.rotate(sm.rotationDeg, sm.x, sm.y)
                spriteRect.set(sm.x - halfS, sm.y - halfS, sm.x + halfS, sm.y + halfS)
                nc.drawBitmap(smokeBmp, null, spriteRect, spritePaint)
                nc.restore()
            }
        }
        for (sp in sparks) {
            val lf = sp.life.coerceIn(0f, 1f)
            if (emberBmp != null) {
                val sRad = (sp.radius * 3.4f * (0.4f + 0.6f * lf)).coerceIn(4f, cellPx * 0.24f)
                spritePaint.colorFilter = null
                spritePaint.alpha = (lf * 245f).roundToInt().coerceIn(0, 250)
                spriteRect.set(sp.x - sRad, sp.y - sRad, sp.x + sRad, sp.y + sRad)
                nc.drawBitmap(emberBmp, null, spriteRect, spritePaint)
            } else {
                drawCircle(sp.color.copy(alpha = lf), sp.radius * (0.3f + 0.7f * lf), Offset(sp.x, sp.y))
            }
        }
        spritePaint.colorFilter = atmoFilter

    }

    private fun DrawScope.drawSkyAndWeather(
        nc: AndroidCanvas,
        w: Float,
        h: Float,
        cellPx: Float
    ) {
        // 15. Overhead Living World: Photorealistic Drifting Sea Clouds, Patrolling Seahawk Heli & Realistic-Scale Seagulls!
        val cloudBmps = if (NavalTextureAtlas.ready) NavalTextureAtlas.cloudSprites else emptyList()
        for (cl in clouds) {
            val cx = cl.xNorm * w; val cy = cl.yNorm * h; val cr = w * cl.radiusFrac
            if (cloudBmps.isNotEmpty()) {
                val cb = cloudBmps[cl.variantIdx % cloudBmps.size]
                val cw = cr * 1.45f
                val ch = cw * (cb.height.toFloat() / cb.width.toFloat().coerceAtLeast(1f))
                spritePaint.alpha = (lerpF(68f, 38f, sim.nightAmt) + sim.stormAmt * 22f + sim.fogAmt * 24f).roundToInt().coerceIn(32, 118)
                spriteRect.set(cx - cw * 0.5f, cy - ch * 0.5f, cx + cw * 0.5f, cy + ch * 0.5f)
                nc.drawBitmap(cb, null, spriteRect, spritePaint)
            } else {
                drawOval(Brush.radialGradient(listOf(Color(0x10010812), Color.Transparent), Offset(cx, cy), cr), Offset(cx - cr, cy - cr * 0.55f), Size(cr * 2f, cr * 1.1f))
            }
        }

        // Photorealistic Volumetric Coastal Sea Mist Banks (`vfx_mist_bank.webp` — ZERO flat ovals!)
        val mistBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.mistBankSprite else null
        if (sim.fogAmt > 0.04f) {
            for (mb in mistBanks) {
                val mx = mb.xNorm * w; val my = mb.yNorm * h; val mr = w * mb.widthFrac
                if (mistBmp != null) {
                    val mw = mr * 2.1f
                    val mh = mw * (mistBmp.height.toFloat() / mistBmp.width.toFloat().coerceAtLeast(1f))
                    spritePaint.alpha = (sim.fogAmt * mb.alphaScale * 135f).roundToInt().coerceIn(0, 145)
                    spriteRect.set(mx - mw * 0.5f, my - mh * 0.5f, mx + mw * 0.5f, my + mh * 0.5f)
                    nc.drawBitmap(mistBmp, null, spriteRect, spritePaint)
                } else {
                    drawOval(
                        Brush.radialGradient(listOf(Color(0xFFE2E8F0).copy(alpha = 0.12f * sim.fogAmt * mb.alphaScale), Color.Transparent), Offset(mx, my), mr),
                        Offset(mx - mr, my - mr * 0.42f), Size(mr * 2f, mr * 0.84f)
                    )
                }
            }
        }

        // Patrolling Recon Seahawk Helicopter (True real-world proportion vs Carrier/Destroyer!)
        val hX = heliState.xNorm * w
        val hY = heliState.yNorm * h
        val heliHeadRad = heliState.headingRad.toDouble()
        val heliHeadDeg = (heliHeadRad * 180.0 / PI).toFloat()
        val hBody = if (NavalTextureAtlas.ready) NavalTextureAtlas.heliBodySprite else null
        val hRotor = if (NavalTextureAtlas.ready) NavalTextureAtlas.heliRotorSprite else null
        val hw = cellPx * 0.52f * heliState.altitude
        val shOffX = cellPx * 0.24f * heliState.altitude
        val shOffY = cellPx * 0.30f * heliState.altitude
        drawCircle(Brush.radialGradient(listOf(Color(0x24010812), Color.Transparent), Offset(hX + shOffX, hY + shOffY), hw * 0.44f), hw * 0.44f, Offset(hX + shOffX, hY + shOffY))
        if (hBody != null) {
            val hh = hw * (hBody.height.toFloat() / hBody.width.toFloat().coerceAtLeast(1f))
            nc.save()
            nc.rotate(heliHeadDeg, hX, hY)
            spritePaint.alpha = 250
            spriteRect.set(hX - hw * 0.5f, hY - hh * 0.5f, hX + hw * 0.5f, hY + hh * 0.5f)
            nc.drawBitmap(hBody, null, spriteRect, spritePaint)
            nc.restore()
        }
        if (hRotor != null) {
            val hubX = hX + (cos(heliHeadRad) * hw * 0.12).toFloat()
            val hubY = hY + (sin(heliHeadRad) * hw * 0.12).toFloat()
            val rr = cellPx * 0.27f * heliState.altitude
            nc.save()
            nc.rotate((sim.timeSec * 920f) % 360f, hubX, hubY)
            spritePaint.alpha = 185
            spriteRect.set(hubX - rr, hubY - rr, hubX + rr, hubY + rr)
            nc.drawBitmap(hRotor, null, spriteRect, spritePaint)
            nc.restore()
        }
        if (sim.nightAmt > 0.35f) {
            val strobeCycle = sim.timeSec % 1.6f
            if (strobeCycle < 0.06f) {
                val tailX = hX - (cos(heliHeadRad) * hw * 0.44).toFloat()
                val tailY = hY - (sin(heliHeadRad) * hw * 0.44).toFloat()
                drawCircle(Color(0x55FFFFFF).copy(alpha = 0.35f * sim.nightAmt), 2.4.dp.toPx(), Offset(tailX, tailY))
                drawCircle(Color.White.copy(alpha = sim.nightAmt), 1.0.dp.toPx(), Offset(tailX, tailY))
            }
        }

        // Biome-Matched Seabirds (Macaws & Toucans in Tropical; Wandering Albatross in Polar/Oceanic/Volcanic; Coastal Seagulls!)
        val gullFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.seagullFrames else emptyList()
        val parrotFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.parrotFrames else emptyList()
        val toucanFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.toucanFrames else emptyList()
        val albatrossFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.albatrossFrames else emptyList()
        val birdLimit = envProfile.activeBirds.coerceAtMost(seaBirds.size)
        for (bi in 0 until birdLimit) {
            val bird = seaBirds[bi]
            val bx = bird.xNorm * w; val by = bird.yNorm * h
            val bAngle = (bird.headingRad * 180.0 / PI).toFloat()
            val frames = when (bird.birdKind) {
                1 -> parrotFrames.ifEmpty { gullFrames }
                2 -> toucanFrames.ifEmpty { parrotFrames.ifEmpty { gullFrames } }
                3 -> albatrossFrames.ifEmpty { gullFrames }
                else -> gullFrames
            }
            if (frames.isNotEmpty()) {
                // Realistic overhead bird proportions relative to warships (no giant jet-sized seagulls!)
                val basePx = cellPx * when (bird.birdKind) {
                    3 -> 0.22f // Wandering Albatross (~3.2m wingspan)
                    0 -> 0.15f // Coastal Seagull (~1.3m wingspan)
                    else -> 0.16f // Tropical Macaw & Toucan
                }
                val altVis = bird.altitude.coerceIn(0.05f, 1.25f)
                val altScale = lerpF(0.68f, 1.16f, (altVis / 1.25f).coerceIn(0f, 1f))
                val gBox = basePx * bird.scale.coerceIn(0.85f, 1.15f) * altScale
                val bankSquash = if (bird.huntState == BirdHuntState.PLUNGE_DIVING) 1.0f else (1f - (abs(bird.turnRate) * 0.24f).coerceAtMost(0.22f))
                // Shadow converges tightly under the bird as it plunges down toward the ocean surface!
                val shX = bx + cellPx * 0.18f * altVis
                val shY = by + cellPx * 0.24f * altVis
                val shAlpha = lerpF(0.32f, 0.12f, (altVis / 1.25f).coerceIn(0f, 1f))
                drawCircle(Brush.radialGradient(listOf(Color(0xFF010812).copy(alpha = shAlpha), Color.Transparent), Offset(shX, shY), gBox * 0.38f), gBox * 0.38f, Offset(shX, shY))

                val specialBirdBmp: Bitmap? = if (NavalTextureAtlas.ready) {
                    when {
                        bird.huntState == BirdHuntState.PLUNGE_DIVING && bird.birdKind == 0 -> NavalTextureAtlas.seagullDiveSprite
                        bird.huntState == BirdHuntState.PLUNGE_DIVING && bird.birdKind == 3 -> NavalTextureAtlas.albatrossDiveSprite
                        bird.hasCaughtFish && bird.birdKind == 0 -> NavalTextureAtlas.seagullCatchSprite
                        bird.hasCaughtFish && bird.birdKind == 3 -> NavalTextureAtlas.albatrossCatchSprite
                        else -> null
                    }
                } else null

                nc.save()
                nc.translate(bx, by)
                nc.rotate(bAngle)
                nc.scale(1f, bankSquash)
                spriteRect.set(-gBox * 0.5f, -gBox * 0.5f, gBox * 0.5f, gBox * 0.5f)
                val birdAlpha = lerpF(244f, 182f, sim.nightAmt).roundToInt()
                if (specialBirdBmp != null) {
                    spritePaint.alpha = birdAlpha
                    nc.drawBitmap(specialBirdBmp, null, spriteRect, spritePaint)
                } else {
                    val animPhase = if (frames.size == 4) (bird.wingPhase * 0.5f) else bird.wingPhase
                    drawCrossfaded(nc, frames, animPhase, loop = true, rect = spriteRect, baseAlpha = birdAlpha)
                }
                nc.restore()
            }
        }
        spritePaint.colorFilter = null

        // 16. Floating Combat Callouts
        calloutPaint.textSize = 15.sp.toPx()
        for (co in callouts) {
            val p = co.progress.coerceIn(0f, 1f)
            val pt = proj(w, h, co.gx, co.gy, 0.25f + p * 0.70f)
            calloutPaint.color = co.color.copy(alpha = (1f - p).coerceIn(0f, 1f)).toArgb()
            nc.drawText(co.text, pt.x, pt.y, calloutPaint)
        }

        // 17. Photorealistic V12 Atmospheric Precipitation: Crystalline Snowflakes, Molten Volcanic Embers, Natural Rain Streaks & Forked Lightning!
        val snowBmps = if (NavalTextureAtlas.ready) NavalTextureAtlas.snowflakeSprites else emptyList()
        if (sim.snowAmt > 0.03f) {
            val flakeCount = (snowFlakes.size * sim.snowAmt.coerceIn(0.2f, 1f)).roundToInt().coerceIn(8, snowFlakes.size)
            for (si in 0 until flakeCount) {
                val sf = snowFlakes[si]
                val sx = sf.xNorm * w; val sy = sf.yNorm * h
                val sAlpha = (0.45f + 0.35f * sin(sim.timeSec * 2f + sf.driftPhase)) * sim.snowAmt
                if (snowBmps.isNotEmpty()) {
                    val sb = snowBmps[si % snowBmps.size]
                    val fRad = (sf.radiusDp * 2.15f).dp.toPx().coerceIn(3.5.dp.toPx(), 8.5.dp.toPx())
                    val rotDeg = (sim.timeSec * (18f + (si % 4) * 9f) + sf.driftPhase * 57f) % 360f
                    nc.save()
                    nc.rotate(rotDeg, sx, sy)
                    spritePaint.alpha = (sAlpha * 230f).roundToInt().coerceIn(0, 235)
                    spriteRect.set(sx - fRad, sy - fRad, sx + fRad, sy + fRad)
                    nc.drawBitmap(sb, null, spriteRect, spritePaint)
                    nc.restore()
                } else {
                    drawCircle(Color(0xFFEFF6FF).copy(alpha = sAlpha.coerceIn(0f, 0.72f)), sf.radiusDp.dp.toPx(), Offset(sx, sy))
                }
            }
        }
        val emberVfxBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.emberSparkSprite else null
        if (sim.emberAmt > 0.04f) {
            for ((ei, em) in emberMotes.withIndex()) {
                val ex = em.xNorm * w; val ey = em.yNorm * h
                val eGlow = (0.38f + 0.55f * max(0f, sin(sim.timeSec * 4.5f + em.phase))) * sim.emberAmt
                if (emberVfxBmp != null) {
                    val eRad = (em.sizeDp * 3.8f).dp.toPx().coerceIn(5.dp.toPx(), 13.dp.toPx())
                    nc.save()
                    nc.rotate((sim.timeSec * 28f + ei * 47f) % 360f, ex, ey)
                    spritePaint.alpha = (eGlow * 235f).roundToInt().coerceIn(0, 240)
                    spriteRect.set(ex - eRad, ey - eRad, ex + eRad, ey + eRad)
                    nc.drawBitmap(emberVfxBmp, null, spriteRect, spritePaint)
                    nc.restore()
                } else {
                    drawCircle(Color(0xFFFF6D00).copy(alpha = eGlow * 0.45f), (em.sizeDp * 2.1f).dp.toPx(), Offset(ex, ey))
                    drawCircle(Color(0xFFFFD54F).copy(alpha = eGlow), em.sizeDp.dp.toPx(), Offset(ex, ey))
                }
            }
        }
        val rainBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.rainStreakSprite else null
        if (sim.rainAmt > 0.04f) {
            val dropCount = (rainDrops.size * sim.rainAmt).roundToInt().coerceIn(8, rainDrops.size)
            for (ri in 0 until dropCount) {
                val rd = rainDrops[ri]
                val rx = rd.xNorm * w; val ry = rd.yNorm * h
                if (rainBmp != null) {
                    val rH = (rd.lenPx * 1.45f).coerceIn(16.dp.toPx(), 38.dp.toPx())
                    val rW = rH * (rainBmp.width.toFloat() / rainBmp.height.toFloat().coerceAtLeast(1f))
                    nc.save()
                    nc.rotate(32f, rx, ry)
                    spritePaint.alpha = (sim.rainAmt * (128f + (ri % 3) * 28f)).roundToInt().coerceIn(0, 205)
                    spriteRect.set(rx - rW * 0.5f, ry - rH * 0.25f, rx + rW * 0.5f, ry + rH * 0.75f)
                    nc.drawBitmap(rainBmp, null, spriteRect, spritePaint)
                    nc.restore()
                } else {
                    drawLine(Color(0xFFCBD5E1).copy(alpha = 0.28f * sim.rainAmt), Offset(rx, ry), Offset(rx - rd.lenPx * 0.30f, ry + rd.lenPx), 1.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        if (sim.lightningFlash > 0.05f) {
            drawRect(Color(0xFFE0F2FE).copy(alpha = sim.lightningFlash * 0.22f))
        }
        val boltBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.lightningBoltSprite else null
        sim.activeLightning?.let { bolt ->
            val lf = bolt.life.coerceIn(0f, 1f)
            if (boltBmp != null && bolt.segments.isNotEmpty()) {
                val topPt = bolt.segments.first().first
                val botPt = bolt.segments.last().second
                val boltH = (botPt.y - topPt.y).coerceAtLeast(h * 0.42f)
                val boltW = boltH * (boltBmp.width.toFloat() / boltBmp.height.toFloat().coerceAtLeast(1f)) * 1.15f
                val flipX = if (topPt.x > w * 0.5f) -1f else 1f
                nc.save()
                nc.translate(topPt.x, topPt.y)
                nc.scale(flipX, 1f)
                spritePaint.alpha = (lf * 255f).roundToInt().coerceIn(0, 255)
                spriteRect.set(-boltW * 0.5f, -12.dp.toPx(), boltW * 0.5f, boltH)
                nc.drawBitmap(boltBmp, null, spriteRect, spritePaint)
                nc.restore()
            } else {
                for (i in bolt.segments.indices) {
                    val (s0, s1) = bolt.segments[i]
                    val bw = bolt.widths[i]
                    drawLine(Color(0xFF38BDF8).copy(alpha = lf * 0.55f), s0, s1, (bw * 2.8f).dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = lf), s0, s1, bw.dp.toPx(), StrokeCap.Round)
                }
            }
        }

        if (sim.enemyTracerFlash > 0.05f) {
            drawRect(Brush.verticalGradient(listOf(Color(0x55FF1744).copy(alpha = sim.enemyTracerFlash * 0.38f), Color.Transparent), 0f, h * 0.24f), Offset.Zero, Size(w, h * 0.24f))
        }
    }
}

@Composable
private fun RowScope.NavalWeaponChip(
    armed: Boolean,
    ready: Boolean,
    label: String,
    count: Int,
    accent: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .height(52.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    armed -> accent
                    ready -> accent.copy(alpha = 0.20f)
                    else -> Color.White.copy(alpha = 0.05f)
                }
            )
            .border(
                width = if (armed) 1.8.dp else 1.dp,
                color = when {
                    armed -> Color.White
                    ready -> accent.copy(alpha = 0.65f)
                    else -> Color.White.copy(alpha = 0.12f)
                },
                shape = RoundedCornerShape(13.dp)
            )
            .clickable(enabled = ready) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(icon, null, tint = if (armed) Color(0xFF041016) else if (ready) accent else Color.White.copy(alpha = 0.28f), modifier = Modifier.size(18.dp))
            Text(
                text = "$label($count)",
                color = if (armed) Color(0xFF041016) else if (ready) Color.White else Color.White.copy(alpha = 0.34f),
                fontSize = 9.8.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
        }
    }
}

@Composable
fun NavalBattleshipGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shakeX = remember { Animatable(0f) }

    val ctrl = remember {
        NavalBattleController(
            ctx = ctx,
            scope = scope,
            onHaptic = { haptic.performHapticFeedback(it) },
            onShake = { mag ->
                scope.launch {
                    shakeX.snapTo(-mag)
                    shakeX.animateTo(mag, tween(45))
                    shakeX.animateTo(0f, spring(0.5f, 460f))
                }
            },
            isEn = isEn
        )
    }
    SideEffect { ctrl.isEn = isEn }

    LaunchedEffect(Unit) {
        ArcadeOfflineSoundBank.warmUp(ctx)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            NavalTextureAtlas.ensureBuilt(ctx.applicationContext)
            ctrl.audioEngine.warmUp(ctrl.sfxOn)
        }
    }
    DisposableEffect(ctrl) {
        onDispose { ctrl.audioEngine.release() }
    }

    LaunchedEffect(Unit) { ctrl.initCampaign(1) }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                ctrl.stepFrame(dt, nowNs)
            }
        }
    }

    val accuracyPct = ctrl.accuracyPct

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(ctrl.hudSkyTop, ctrl.hudSkyBot)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // 1. TOP COMMAND HUD BAR (Clean tactical header — no stage number or location name!)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF0E2A3D).copy(alpha = 0.72f)).border(1.dp, Color(0xFF7DD3FC).copy(alpha = 0.35f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text(ctrl.liveWeatherLabel, color = Color(0xFFBAE6FD), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF38C6FF).copy(alpha = 0.20f)).border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f), RoundedCornerShape(50)).clickable { ctrl.cameraAngle = ctrl.cameraAngle.next(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }.padding(horizontal = 9.dp, vertical = 5.dp)
                    ) { Text(ctrl.cameraAngle.label(isEn), color = Color(0xFF7CE8FF), fontSize = 10.sp, fontWeight = FontWeight.Black) }
                    IconButton(onClick = { ctrl.sfxOn = !ctrl.sfxOn; ArcadeOfflineSoundBank.enabled = ctrl.sfxOn; ctrl.audioEngine.setEnabled(ctrl.sfxOn) }, modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                        Icon(if (ctrl.sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (ctrl.sfxOn) omniBeatGlassSafeColor(Color(0xFF2EE6A6)) else SpotifySubtle, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Enemy Sea vs My Fleet Tabs
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val enemyAlive = ctrl.enemyShips.count { !ctrl.isShipSunk(it, ctrl.enemyFog) }
                val playerAlive = ctrl.playerShips.count { !ctrl.isShipSunk(it, ctrl.playerHits) }
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (!ctrl.showPlayerBoard) omniBeatGlassSafeColor(Color(0xFF2EE6A6)) else Color.White.copy(alpha = 0.08f)).clickable { ctrl.showPlayerBoard = false }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "ENEMY SEA ($enemyAlive left)" else "ים האויב ($enemyAlive נותרו)", color = if (!ctrl.showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                ctrl.showPlayerBoard -> Color(0xFF38C6FF)
                                ctrl.myFleetUnderFire -> Color(0x55FF1744)
                                else -> Color.White.copy(alpha = 0.08f)
                            }
                        )
                        .border(if (ctrl.myFleetUnderFire && !ctrl.showPlayerBoard) 1.2.dp else 0.dp, if (ctrl.myFleetUnderFire && !ctrl.showPlayerBoard) Color(0xFFFF5252) else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { ctrl.showPlayerBoard = true; ctrl.myFleetUnderFire = false }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "MY FLEET ($playerAlive intact)" else "הצי שלי ($playerAlive שלמות)", color = if (ctrl.showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
            }

            // Score + Accuracy + Streak + Fleet Hull Pills
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(13.dp))
                    Text("${ctrl.battleScore} • $accuracyPct%${if (ctrl.hitStreak >= 2) " • ×${ctrl.hitStreak}" else ""}", color = Color(0xFFFFE082), fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ctrl.enemyShips.forEach { ship ->
                        val sunk = ctrl.isShipSunk(ship, ctrl.enemyFog)
                        Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sunk) Color(0x66FF1744) else Color.White.copy(alpha = 0.09f)).border(1.dp, if (sunk) Color(0xFFFF5252) else omniBeatGlassSafeColor(Color(0xFF2EE6A6)).copy(alpha = 0.40f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("${ship.length}", color = if (sunk) Color(0xFFFF8A80) else omniBeatGlassSafeColor(Color(0xFF2EE6A6)), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            Text(text = ctrl.bannerMsg, color = if (ctrl.enemyAlertBanner) Color(0xFFFF8A80) else Color(0xFF9BF6FF), fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 1.dp))

            // 2. DEDICATED OCEAN BATTLEFIELD FRAME (1-line Canvas lambda -> ZERO Compose IR bloat!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { ctrl.boardW = it.width.toFloat().coerceAtLeast(1f); ctrl.boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(ctrl) {
                                detectTapGestures { offset ->
                                    val (gx, gy) = Battleship3DProjection.unprojectToGrid(offset.x, offset.y, ctrl.gridSize, ctrl.boardW, ctrl.boardH, ctrl.sim.smoothTilt)
                                    val c = gx.toInt(); val r = gy.toInt()
                                    if (gx >= 0f && gy >= 0f && c in 0 until ctrl.gridSize && r in 0 until ctrl.gridSize) ctrl.handleSeaTap(c, r)
                                }
                            }
                    ) {
                        ctrl.run { drawBattlefieldFrame() }
                    }
                }

                if (ctrl.battleStatus != "PLAYING") {
                    Card(modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, omniBeatGlassSafeColor(Color(0xFF2EE6A6)), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE071724))) {
                        Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(if (ctrl.battleStatus == "VICTORY") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber, null, tint = if (ctrl.battleStatus == "VICTORY") Color(0xFFFFD54F) else Color(0xFFFF5252), modifier = Modifier.size(44.dp))
                            Text(if (ctrl.battleStatus == "VICTORY") (if (isEn) "FLEET DESTROYED!" else "ניצחון ימי מוחץ!") else (if (isEn) "FLEET LOST!" else "הצי שלך טובע!"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(if (isEn) "Score: ${ctrl.battleScore} • Accuracy $accuracyPct%" else "ניקוד: ${ctrl.battleScore} • דיוק $accuracyPct%", color = omniBeatGlassSafeColor(Color(0xFF2EE6A6)), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { if (ctrl.battleStatus == "VICTORY") ctrl.initCampaign((ctrl.stage + 1).coerceAtMost(max(ARCADE_MAX_STAGES, 100))) else ctrl.initCampaign(ctrl.stage, fleetSeedOffset = System.nanoTime()) },
                                colors = ButtonDefaults.buttonColors(containerColor = omniBeatGlassSafeColor(Color(0xFF2EE6A6)), contentColor = Color(0xFF041016)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) { Text(if (ctrl.battleStatus == "VICTORY") (if (isEn) "Next Battle" else "לקרב הבא") else (if (isEn) "Retry Battle" else "נסה שוב"), fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }

            // 3. DEDICATED NON-OVERLAPPING BOTTOM TACTICAL ARSENAL DOCK (Unlocks gradually from Stage 50+!)
            val canFire = ctrl.battleStatus == "PLAYING" && ctrl.playerTurn
            if (ctrl.hasSonarUnlocked || ctrl.shotsFired == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xEE051422))
                        .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.40f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (ctrl.hasSonarUnlocked) {
                        NavalWeaponChip(ctrl.activeWeapon == "SONAR", canFire && ctrl.sonarCharges > 0, if (isEn) "Sonar" else "סונאר", ctrl.sonarCharges, omniBeatGlassSafeColor(Color(0xFF2EE6A6)), Icons.Rounded.MyLocation) {
                            ctrl.toggleWeapon("SONAR", "סונאר חמוש — בחר משבצת לסריקת 3×3!", "Sonar armed — tap grid to scan 3×3!")
                        }
                    }
                    if (ctrl.hasTorpedoUnlocked) {
                        NavalWeaponChip(ctrl.activeWeapon == "TORPEDO", canFire && ctrl.torpedoCharges > 0, if (isEn) "Torp" else "טורפדו", ctrl.torpedoCharges, Color(0xFF38BDF8), Icons.Rounded.Send) {
                            ctrl.toggleWeapon("TORPEDO", "טורפדו חמוש — בחר טור לשיגור תת-ימי!", "Torpedo armed — tap column to launch!")
                        }
                    }
                    if (ctrl.hasSalvoUnlocked) {
                        NavalWeaponChip(ctrl.activeWeapon == "SALVO", canFire && ctrl.salvoCharges > 0, if (isEn) "Salvo" else "מטח", ctrl.salvoCharges, Color(0xFFFF5286), Icons.Rounded.Bolt) {
                            ctrl.toggleWeapon("SALVO", "מטח 5 טילים חמוש — בחר מוקד תקיפה!", "5-Missile Salvo armed — tap target center!")
                        }
                    }
                    if (ctrl.hasJetsUnlocked) {
                        NavalWeaponChip(ctrl.activeWeapon == "JETS", canFire && ctrl.airstrikeCharges > 0, if (isEn) "Jets" else "מטוסים", ctrl.airstrikeCharges, Color(0xFFFFAB40), Icons.Rounded.AutoAwesome) {
                            ctrl.toggleWeapon("JETS", "מטוסי קרב חמושים — בחר שורה להפצצה!", "Fighter Jets armed — tap row to bomb!")
                        }
                    }
                    if (ctrl.hasSatelliteUnlocked) {
                        NavalWeaponChip(ctrl.activeWeapon == "SATELLITE", canFire && ctrl.satelliteCharges > 0, if (isEn) "Sat" else "לוויין", ctrl.satelliteCharges, Color(0xFFC084FC), Icons.Rounded.Public) {
                            ctrl.launchSatelliteScan()
                        }
                    }
                    if (ctrl.shotsFired == 0) {
                        Box(
                            modifier = Modifier
                                .then(if (ctrl.hasSonarUnlocked) Modifier.size(46.dp, 52.dp) else Modifier.weight(1f).height(44.dp))
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0xFF38C6FF).copy(alpha = 0.20f))
                                .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.60f), RoundedCornerShape(13.dp))
                                .clickable { ctrl.initCampaign(ctrl.stage, fleetSeedOffset = System.nanoTime()) },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Shuffle, null, tint = Color(0xFF7CE8FF), modifier = Modifier.size(19.dp))
                                if (!ctrl.hasSonarUnlocked) {
                                    Text(if (isEn) "Shuffle Fleet Layout" else "ערבב סידור צי", color = Color(0xFF7CE8FF), fontSize = 12.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
