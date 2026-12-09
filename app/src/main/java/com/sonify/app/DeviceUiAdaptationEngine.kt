package com.sonify.app

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * OEM / OS Interface Skin classification so Sonify adapts seamlessly across:
 * - Stock Android / Pixel / AOSP Material You (as seen in Android 13-16 Quick Settings media card)
 * - Xiaomi HyperOS / MIUI (HyperIsland status pill & compact spacing)
 * - Samsung One UI (Now Bar & soft rounded squircle surfaces)
 * - OnePlus / Oppo OxygenOS / ColorOS
 * - Nothing OS (minimalist sharp contrast)
 */
enum class DeviceOsSkin(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    AUTO(
        "אוטומטי לפי המכשיר",
        "Auto-Detect Device",
        "מזהה אוטומטית את מערכת המכשיר (Pixel/AOSP, HyperOS, One UI ועוד)",
        "Automatically adapts to Pixel/AOSP, HyperOS, Samsung One UI & more"
    ),
    STOCK_MATERIAL_YOU(
        "אנדרואיד נקי / Pixel (Material You)",
        "Stock Android / Pixel (Material You)",
        "מותאם לנגן המדיה המובנה של Android (גל מונפש, כרטיסים עגולים ו-Material You)",
        "Tailored for Stock Android / Pixel Material You media controls & expressive cards"
    ),
    XIAOMI_HYPEROS(
        "Xiaomi HyperOS / MIUI",
        "Xiaomi HyperOS / MIUI",
        "מותאם ל-HyperIsland, כרטיסים קומפקטיים ושורת מצב מעוגלת",
        "Tailored for HyperIsland pill, compact density & HyperOS surfaces"
    ),
    SAMSUNG_ONEUI(
        "Samsung One UI",
        "Samsung One UI",
        "מותאם ל-Now Bar, כרטיסי One UI רחבים ונגישות ביד אחת",
        "Tailored for One UI Now Bar, squircle cards & one-handed reach"
    ),
    ONEPLUS_OXYGENOS(
        "OnePlus / Oppo (OxygenOS)",
        "OnePlus / Oppo (OxygenOS)",
        "מותאם לממשק OxygenOS / ColorOS עם פינות רכות וריווח מאוזן",
        "Tailored for OxygenOS / ColorOS fluid spacing"
    ),
    NOTHING_OS(
        "Nothing OS",
        "Nothing OS",
        "מראה מינימליסטי נקי עם קווי מתאר חדים וניגודיות גבוהה",
        "Minimalist clean contrast & crisp geometric corners"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

enum class DeviceScreenClass {
    COMPACT_PHONE,
    STANDARD_PHONE,
    LARGE_PHONE,
    FOLDABLE_OR_TABLET
}

data class DeviceUiAdaptationProfile(
    val detectedSkin: DeviceOsSkin,
    val activeSkin: DeviceOsSkin,
    val screenClass: DeviceScreenClass,
    val manufacturerLabel: String,
    val cardCornerDp: Dp,
    val buttonCornerDp: Dp,
    val horizontalPaddingDp: Dp,
    val gridColumns: Int,
    val compactDensity: Boolean,
    val useNativeMaterialMediaCardStyle: Boolean,
    val surfaceElevationTint: Color
)

data class DeviceUiPrefs(
    val selectedSkin: DeviceOsSkin = DeviceOsSkin.AUTO,
    val adaptiveScreenDensity: Boolean = true,
    val syncNativeMediaCardStyle: Boolean = true
)

object DeviceUiAdaptationStore {
    private const val PREF_NAME = "sonify_device_ui_adaptation_v1"

    private val _prefs = MutableStateFlow(DeviceUiPrefs())
    val prefs: StateFlow<DeviceUiPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): DeviceUiPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val skin = runCatching {
                DeviceOsSkin.valueOf(p.getString("selected_skin", DeviceOsSkin.AUTO.name)!!)
            }.getOrDefault(DeviceOsSkin.AUTO)
            val parsed = DeviceUiPrefs(
                selectedSkin = skin,
                adaptiveScreenDensity = p.getBoolean("adaptive_density", true),
                syncNativeMediaCardStyle = p.getBoolean("sync_native_media", true)
            )
            _prefs.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (DeviceUiPrefs) -> DeviceUiPrefs) {
        val updated = transform(ensureLoaded(context))
        _prefs.value = updated
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("selected_skin", updated.selectedSkin.name)
            .putBoolean("adaptive_density", updated.adaptiveScreenDensity)
            .putBoolean("sync_native_media", updated.syncNativeMediaCardStyle)
            .apply()
    }

    fun detectDeviceOsSkin(): DeviceOsSkin {
        val mfg = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val display = Build.DISPLAY.orEmpty().lowercase()
        val fingerprint = Build.FINGERPRINT.orEmpty().lowercase()
        return when {
            mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco") ||
                brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") ||
                display.contains("hyperos") || display.contains("miui") -> DeviceOsSkin.XIAOMI_HYPEROS
            mfg.contains("samsung") || brand.contains("samsung") -> DeviceOsSkin.SAMSUNG_ONEUI
            mfg.contains("oneplus") || mfg.contains("oppo") || mfg.contains("realme") ||
                brand.contains("oneplus") || brand.contains("oppo") || brand.contains("realme") -> DeviceOsSkin.ONEPLUS_OXYGENOS
            mfg.contains("nothing") || brand.contains("nothing") -> DeviceOsSkin.NOTHING_OS
            mfg.contains("google") || mfg.contains("motorola") || mfg.contains("sony") ||
                mfg.contains("nokia") || mfg.contains("hmd") || mfg.contains("asus") ||
                fingerprint.contains("aosp") || fingerprint.contains("lineage") ||
                fingerprint.contains("pixel") -> DeviceOsSkin.STOCK_MATERIAL_YOU
            else -> DeviceOsSkin.STOCK_MATERIAL_YOU
        }
    }

    fun buildProfile(screenWidthDp: Int, prefs: DeviceUiPrefs): DeviceUiAdaptationProfile {
        val detected = detectDeviceOsSkin()
        val active = if (prefs.selectedSkin == DeviceOsSkin.AUTO) detected else prefs.selectedSkin
        val screenClass = when {
            screenWidthDp >= 600 -> DeviceScreenClass.FOLDABLE_OR_TABLET
            screenWidthDp >= 412 -> DeviceScreenClass.LARGE_PHONE
            screenWidthDp <= 360 -> DeviceScreenClass.COMPACT_PHONE
            else -> DeviceScreenClass.STANDARD_PHONE
        }

        val gridCols = when {
            !prefs.adaptiveScreenDensity -> 2
            screenClass == DeviceScreenClass.FOLDABLE_OR_TABLET -> 4
            screenWidthDp >= 480 -> 3
            else -> 2
        }

        val hPad = when {
            !prefs.adaptiveScreenDensity -> 16.dp
            screenClass == DeviceScreenClass.COMPACT_PHONE -> 12.dp
            screenClass == DeviceScreenClass.FOLDABLE_OR_TABLET -> 24.dp
            else -> 16.dp
        }

        val cardCorner = when (active) {
            DeviceOsSkin.STOCK_MATERIAL_YOU -> 20.dp
            DeviceOsSkin.SAMSUNG_ONEUI -> 22.dp
            DeviceOsSkin.XIAOMI_HYPEROS -> 16.dp
            DeviceOsSkin.ONEPLUS_OXYGENOS -> 18.dp
            DeviceOsSkin.NOTHING_OS -> 12.dp
            DeviceOsSkin.AUTO -> 16.dp
        }

        val btnCorner = when (active) {
            DeviceOsSkin.NOTHING_OS -> 14.dp
            else -> 50.dp
        }

        val tint = if (LiquidGlassGlobalPalette.isActive) {
            LiquidGlassGlobalPalette.darkSurface
        } else {
            when (active) {
                DeviceOsSkin.STOCK_MATERIAL_YOU -> Color(0xFF1A2229)
                DeviceOsSkin.SAMSUNG_ONEUI -> Color(0xFF191A20)
                DeviceOsSkin.XIAOMI_HYPEROS -> Color(0xFF18181A)
                DeviceOsSkin.ONEPLUS_OXYGENOS -> Color(0xFF1A191C)
                DeviceOsSkin.NOTHING_OS -> Color(0xFF121212)
                DeviceOsSkin.AUTO -> SpotifyDarkSurface
            }
        }

        val niceBrand = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { !it.isNullOrBlank() }
            .distinct()
            .joinToString(" ")
            .replaceFirstChar { it.uppercase() }

        return DeviceUiAdaptationProfile(
            detectedSkin = detected,
            activeSkin = active,
            screenClass = screenClass,
            manufacturerLabel = niceBrand.ifBlank { "Android" },
            cardCornerDp = cardCorner,
            buttonCornerDp = btnCorner,
            horizontalPaddingDp = hPad,
            gridColumns = gridCols,
            compactDensity = prefs.adaptiveScreenDensity && screenClass == DeviceScreenClass.COMPACT_PHONE,
            useNativeMaterialMediaCardStyle = prefs.syncNativeMediaCardStyle && active == DeviceOsSkin.STOCK_MATERIAL_YOU,
            surfaceElevationTint = tint
        )
    }
}

@Composable
fun rememberDeviceUiProfile(): DeviceUiAdaptationProfile {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val prefs by DeviceUiAdaptationStore.prefs.collectAsState()
    val isGlassActive = LiquidGlassGlobalPalette.isActive
    val glassSurface = LiquidGlassGlobalPalette.darkSurface
    LaunchedEffect(Unit) { DeviceUiAdaptationStore.ensureLoaded(context) }
    return remember(config.screenWidthDp, prefs, isGlassActive, glassSurface) {
        DeviceUiAdaptationStore.buildProfile(config.screenWidthDp, prefs)
    }
}

// =====================================================================
// DEVICE-ADAPTED AUDIO SLIDER SPECS & PER-DEVICE MEMORY
// (Dynamically adapts labels, icons, hints & Finish Button text to the active playback device!)
// =====================================================================

data class SavedDeviceAudioTuning(
    val bassDepth: Float,
    val clarity: Float,
    val spatialWidth: Float
)

data class DeviceAudioSliderUiSpec(
    val deviceShortName: String,
    val openTuningButtonLabel: String,
    val finishButtonLabel: String,
    val savedToastLabel: String,
    val bassLabel: String,
    val clarityLabel: String,
    val spatialLabel: String,
    val acousticTip: String,
    val icon: ImageVector,
    val maxSafeBass: Float = 1.0f,
    val maxSafeSpatial: Float = 1.0f
)

object DeviceAudioTuningStore {
    private const val PREF_NAME = "sonify_per_device_audio_tuning_v1"

    fun buildUiSpec(
        detectedType: DetectedAudioOutputType,
        deviceName: String,
        isEn: Boolean
    ): DeviceAudioSliderUiSpec {
        val customDeviceName = deviceName.trim()
        val hasNamedBt = detectedType == DetectedAudioOutputType.BLUETOOTH_HEADPHONES &&
            customDeviceName.isNotBlank() &&
            !customDeviceName.contains("Bluetooth", ignoreCase = true) &&
            !customDeviceName.contains("אוזניות") &&
            customDeviceName.length <= 18

        return when (detectedType) {
            DetectedAudioOutputType.PHONE_SPEAKER -> DeviceAudioSliderUiSpec(
                deviceShortName = if (isEn) "Phone Speaker" else "רמקול המכשיר",
                openTuningButtonLabel = if (isEn) "Deep Phone Speaker Tuning" else "הגדרות מעמיקות לרמקול המכשיר",
                finishButtonLabel = if (isEn) "Finish Phone Speaker Settings" else "סיים הגדרות רמקול המכשיר",
                savedToastLabel = if (isEn) "Phone Speaker tuning saved" else "הגדרות רמקול המכשיר נשמרו",
                bassLabel = if (isEn) "Speaker Warmth & Fullness (Anti-Rattle)" else "חום ומלאות לרמקול (מונע חרחור)",
                clarityLabel = if (isEn) "Speaker Vocal Clarity & Presence" else "צלילות שירה ועוצמה ברמקול",
                spatialLabel = if (isEn) "Speaker Sound Dispersion" else "פיזור והרחבת צליל ברמקול",
                acousticTip = if (isEn) "Tailored for phone speakers: boosts warm mid-bass without harsh speaker rattle."
                else "מותאם לרמקול המכשיר: מחזק צליל מלא וחם תוך מניעת חרחור וצרידות בעוצמה גבוהה.",
                icon = Icons.Rounded.PhoneAndroid,
                maxSafeBass = 0.85f,
                maxSafeSpatial = 0.70f
            )

            DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> {
                val targetHe = if (hasNamedBt) customDeviceName else "אוזניות Bluetooth"
                val targetEn = if (hasNamedBt) customDeviceName else "Bluetooth Headphones"
                DeviceAudioSliderUiSpec(
                    deviceShortName = if (isEn) targetEn else targetHe,
                    openTuningButtonLabel = if (isEn) "Deep Tuning for $targetEn" else "הגדרות מעמיקות ל-$targetHe",
                    finishButtonLabel = if (isEn) "Finish $targetEn Settings" else "סיים הגדרות $targetHe",
                    savedToastLabel = if (isEn) "$targetEn tuning saved" else "הגדרות $targetHe נשמרו",
                    bassLabel = if (isEn) "Bluetooth Bass Depth & Punch" else "עומק בס לאוזניות Bluetooth",
                    clarityLabel = if (isEn) "Vocal Detail & High-End Air" else "בהירות, פירוט ושירה באוזניות",
                    spatialLabel = if (isEn) "Stereo Stage Width (Headphones)" else "רוחב במת סטריאו (אוזניות)",
                    acousticTip = if (isEn) "Optimized for Bluetooth codec compression (AAC/SBC/LDAC) with clean headroom."
                    else "מותאם לקידוד אוזניות Bluetooth — שומר על בס עמוק, במה רחבה ואפס צרידות.",
                    icon = Icons.Rounded.BluetoothAudio
                )
            }

            DetectedAudioOutputType.WIRED_HEADPHONES -> DeviceAudioSliderUiSpec(
                deviceShortName = if (isEn) "Wired Headphones" else "אוזניות חוטיות",
                openTuningButtonLabel = if (isEn) "Deep Wired Headphones Tuning" else "הגדרות מעמיקות לאוזניות חוטיות",
                finishButtonLabel = if (isEn) "Finish Wired Headphones Settings" else "סיים הגדרות אוזניות חוטיות",
                savedToastLabel = if (isEn) "Wired Headphones tuning saved" else "הגדרות אוזניות חוטיות נשמרו",
                bassLabel = if (isEn) "Sub-Bass & Punch (Wired)" else "עומק סאב-בס (אוזניות חוטיות)",
                clarityLabel = if (isEn) "Acoustic Clarity & Vocals" else "בהירות ופירוט שירה (חוטיות)",
                spatialLabel = if (isEn) "Headphone Soundstage Width" else "רוחב במת סטריאו (אוזניות חוטיות)",
                acousticTip = if (isEn) "Direct zero-compression analog tuning for wired earphones & studio headphones."
                else "כיוונון ישיר ללא דחיסה עבור אוזניות חוטיות ואוזניות אולפן.",
                icon = Icons.Rounded.Headphones
            )

            DetectedAudioOutputType.USB_DAC -> DeviceAudioSliderUiSpec(
                deviceShortName = if (isEn) "USB DAC" else "ממיר USB DAC",
                openTuningButtonLabel = if (isEn) "Deep USB DAC Audiophile Tuning" else "הגדרות מעמיקות לממיר USB DAC",
                finishButtonLabel = if (isEn) "Finish USB DAC Settings" else "סיים הגדרות ממיר USB DAC",
                savedToastLabel = if (isEn) "USB DAC profile saved" else "הגדרות ממיר USB DAC נשמרו",
                bassLabel = if (isEn) "Precision Sub-Bass Control (DAC)" else "שליטת סאב-בס מדויקת (DAC)",
                clarityLabel = if (isEn) "Micro-Detail & Transparency" else "פירוט אולפני ושקיפות (DAC)",
                spatialLabel = if (isEn) "Reference Soundstage Width" else "רוחב במת רפרנס (DAC)",
                acousticTip = if (isEn) "High-resolution transparent mastering tailored for external USB DACs."
                else "מאסטרינג אודיופילי שקוף ומדויק המותאם לממירי USB DAC חיצוניים.",
                icon = Icons.Rounded.Usb
            )

            DetectedAudioOutputType.CAR_OR_EXTERNAL -> DeviceAudioSliderUiSpec(
                deviceShortName = if (isEn) "External / Car Speaker" else "רמקול חיצוני / רכב",
                openTuningButtonLabel = if (isEn) "Deep External / Car Speaker Tuning" else "הגדרות מעמיקות לרמקול חיצוני / רכב",
                finishButtonLabel = if (isEn) "Finish External / Car Speaker Settings" else "סיים הגדרות רמקול חיצוני / רכב",
                savedToastLabel = if (isEn) "External / Car Speaker tuning saved" else "הגדרות רמקול חיצוני / רכב נשמרו",
                bassLabel = if (isEn) "Cabin / Room Bass Weight" else "עומק בס לחלל / מערכת רכב",
                clarityLabel = if (isEn) "Road-Noise Cut & Vocal Cut-Through" else "חיתוך רעשי סביבה ובהירות שירה",
                spatialLabel = if (isEn) "Surround Room / Cabin Expansion" else "פיזור סטריאו היקפי לרמקול חיצוני",
                acousticTip = if (isEn) "Cuts muddy cabin resonance and keeps vocals crisp over external speakers or car audio."
                else "מאזן את הצליל לרמקול חיצוני או רכב ושומר על שירה ברורה מעל רעשי סביבה.",
                icon = Icons.Rounded.Speaker
            )
        }
    }

    private fun namedKeyFor(type: DetectedAudioOutputType, deviceName: String): String? {
        val clean = deviceName.trim()
        if (clean.isBlank()) return null
        val low = clean.lowercase()
        // Ignore generic system labels so named headsets/cars/speakers get dedicated profiles
        if (low in setOf("phone speaker", "רמקול המכשיר", "bluetooth", "אוזניות bluetooth", "wired headphones", "אוזניות חוטיות")) {
            return null
        }
        val slug = low.replace(Regex("[^a-z0-9\u0590-\u05FF]+"), "_").trim('_').take(36)
        return if (slug.length >= 2) "tuning_named_${type.name}_$slug" else null
    }

    fun saveForDevice(context: Context, type: DetectedAudioOutputType, bass: Float, clarity: Float, spatial: Float) {
        saveForDevice(context, type, "", bass, clarity, spatial)
    }

    fun saveForDevice(
        context: Context,
        type: DetectedAudioOutputType,
        deviceName: String,
        bass: Float,
        clarity: Float,
        spatial: Float
    ) {
        val o = JSONObject().apply {
            put("b", bass.toDouble())
            put("c", clarity.toDouble())
            put("s", spatial.toDouble())
            if (deviceName.isNotBlank()) put("n", deviceName.trim())
            put("t", type.name)
        }
        val ed = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
        val namedKey = namedKeyFor(type, deviceName)
        if (namedKey != null) {
            ed.putString(namedKey, o.toString())
        }
        ed.putString("tuning_${type.name}", o.toString())
        ed.apply()
    }

    fun loadForDevice(context: Context, type: DetectedAudioOutputType): SavedDeviceAudioTuning? =
        loadForDevice(context, type, "")

    fun loadForDevice(context: Context, type: DetectedAudioOutputType, deviceName: String): SavedDeviceAudioTuning? {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val namedKey = namedKeyFor(type, deviceName)
        val raw = (if (namedKey != null) prefs.getString(namedKey, null) else null)
            ?: prefs.getString("tuning_${type.name}", null)
            ?: return null
        return runCatching {
            val o = JSONObject(raw)
            SavedDeviceAudioTuning(
                bassDepth = o.optDouble("b", 0.55).toFloat().coerceIn(0f, 1f),
                clarity = o.optDouble("c", 0.60).toFloat().coerceIn(0f, 1f),
                spatialWidth = o.optDouble("s", 0.45).toFloat().coerceIn(0f, 1f)
            )
        }.getOrNull()
    }

    fun listSavedNamedDeviceProfiles(context: Context): List<Pair<String, String>> {
        val all = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).all
        return all.entries
            .filter { it.key.startsWith("tuning_named_") && it.value is String }
            .mapNotNull { (k, v) ->
                runCatching {
                    val o = JSONObject(v as String)
                    val label = o.optString("n").ifBlank { k.removePrefix("tuning_named_") }
                    k to label
                }.getOrNull()
            }
            .sortedBy { it.second.lowercase() }
    }

    fun deleteSavedProfile(context: Context, key: String) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().remove(key).apply()
    }

    fun defaultPresetForDevice(type: DetectedAudioOutputType): SavedDeviceAudioTuning = when (type) {
        DetectedAudioOutputType.PHONE_SPEAKER -> SavedDeviceAudioTuning(bassDepth = 0.42f, clarity = 0.72f, spatialWidth = 0.28f)
        DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> SavedDeviceAudioTuning(bassDepth = 0.65f, clarity = 0.68f, spatialWidth = 0.58f)
        DetectedAudioOutputType.WIRED_HEADPHONES -> SavedDeviceAudioTuning(bassDepth = 0.58f, clarity = 0.64f, spatialWidth = 0.52f)
        DetectedAudioOutputType.USB_DAC -> SavedDeviceAudioTuning(bassDepth = 0.48f, clarity = 0.56f, spatialWidth = 0.46f)
        DetectedAudioOutputType.CAR_OR_EXTERNAL -> SavedDeviceAudioTuning(bassDepth = 0.62f, clarity = 0.76f, spatialWidth = 0.50f)
    }
}

/**
 * Settings Card for Device Interface Adaptation (Pixel/AOSP Material You, HyperOS, One UI, OxygenOS, Nothing OS).
 */
@Composable
fun DeviceInterfaceAdaptationSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by DeviceUiAdaptationStore.prefs.collectAsState()
    val profile = rememberDeviceUiProfile()
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val cardCorner = if (lg.isActive) 20.dp else profile.cardCornerDp

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = cardCorner) else Modifier),
        shape = RoundedCornerShape(cardCorner),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.DevicesOther, null, tint = accent, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("התאמת ממשק למכשיר ומערכת ההפעלה", "Device & OS Interface Adaptation"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        "${profile.manufacturerLabel} • ${profile.activeSkin.label(isEn)}",
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                str.t(
                    "מתאים אוטומטית פינות, ריווח, כרטיסי מדיה וצפיפות מסך למכשירי Android נקי (Material You / Pixel), HyperOS, Samsung One UI, OxygenOS וטאבלטים.",
                    "Automatically adapts corner shapes, spacing, media controls & density for Stock Android (Material You / Pixel), HyperOS, One UI, OxygenOS & tablets."
                ),
                color = SpotifySubtle,
                fontSize = 11.5.sp
            )

            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(DeviceOsSkin.entries) { skin ->
                    val sel = prefs.selectedSkin == skin
                    FilterChip(
                        selected = sel,
                        onClick = {
                            DeviceUiAdaptationStore.update(context) { it.copy(selectedSkin = skin) }
                            vm.notifyStatus("${str.t("ממשק מותאם:", "UI Profile:")} ${skin.label(isEn)}")
                        },
                        label = { Text(skin.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(str.t("התאמת צפיפות ורשת לפי גודל המסך", "Adaptive Screen Density & Grid"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        str.t("מגדיל עמודות בטאבלטים ומצופף בעדינות במסכים קומפקטיים (${profile.gridColumns} עמודות)", "Adapts columns & padding to your screen (${profile.gridColumns} cols)"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.adaptiveScreenDensity,
                    onCheckedChange = { v -> DeviceUiAdaptationStore.update(context) { it.copy(adaptiveScreenDensity = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(str.t("תאימות נגן התראות Material You (AOSP / Pixel)", "Native Material You Media Card Sync"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        str.t("מסתנכרן עם כרטיס הנגן המובנה של אנדרואיד (עם העטיפה וכפתורי השליטה)", "Optimizes artwork & controls for Android's native Material You media shade"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.syncNativeMediaCardStyle,
                    onCheckedChange = { v -> DeviceUiAdaptationStore.update(context) { it.copy(syncNativeMediaCardStyle = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }
        }
    }
}
