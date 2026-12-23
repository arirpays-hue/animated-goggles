@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

enum class AcousticProfileSource(val labelHe: String, val labelEn: String) {
    AUTOEQ_ONLINE("מדידת מעבדה AutoEQ", "AutoEQ Lab Online"),
    AI_ACOUSTIC("ניתוח אקוסטי AI", "AI Acoustic Profile"),
    BUILTIN_DATABASE("מאגר אקוסטי מובנה", "Built-in Acoustic DB"),
    HARDWARE_HEURISTIC("סריקת חומרה ישירה", "Hardware Telemetry");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class ScannedHardwareCapabilities(
    val detectedType: DetectedAudioOutputType = DetectedAudioOutputType.PHONE_SPEAKER,
    val rawDeviceName: String = "",
    val displayDeviceName: String = "",
    val maxSampleRateHz: Int = 48000,
    val supportedRatesText: String = "48 kHz",
    val bitDepthLabel: String = "16-bit PCM",
    val channelsLabel: String = "Stereo 2ch",
    val supportsHiRes: Boolean = false,
    val supportsSpatialAudio: Boolean = false,
    val isBluetoothHighResLikely: Boolean = false,
    val recommendedQuality: AudioQuality = AudioQuality.HIGH
)

data class ScannedDeviceAcousticProfile(
    val deviceKey: String = "",
    val matchedModelName: String = "",
    val capabilities: ScannedHardwareCapabilities = ScannedHardwareCapabilities(),
    val source: AcousticProfileSource = AcousticProfileSource.HARDWARE_HEURISTIC,
    val soundSignatureHe: String = "",
    val soundSignatureEn: String = "",
    val optimizationNoteHe: String = "",
    val optimizationNoteEn: String = "",
    val bandCorrectionsDb: List<Int> = List(10) { 0 }, // ISO 10-band: 31..16000 Hz
    val preampCompensationDb: Float = 0f,
    val targetBassDepth: Float = 0.55f,
    val targetClarity: Float = 0.58f,
    val targetSpatialWidth: Float = 0.35f,
    val preferOpusHighBitrate: Boolean = true,
    val scannedAtMs: Long = System.currentTimeMillis()
) {
    fun signature(isEn: Boolean): String = if (isEn) soundSignatureEn else soundSignatureHe
    fun note(isEn: Boolean): String = if (isEn) optimizationNoteEn else optimizationNoteHe
}

data class DeviceAcousticScannerPrefs(
    val enabled: Boolean = false,                // OFF by default as requested
    val onlineLookupEnabled: Boolean = true,     // AutoEQ + AI lookup when online
    val optimizeStreamQuality: Boolean = true,   // Auto-optimize stream bitrate/codec for device
    val calibrationStrength: Float = 0.78f,      // 0.0 .. 1.0 scaling of 10-band correction
    val manualDeviceAliases: Map<String, String> = emptyMap()
)

data class DeviceAcousticScannerUiState(
    val prefs: DeviceAcousticScannerPrefs = DeviceAcousticScannerPrefs(),
    val isScanning: Boolean = false,
    val activeProfile: ScannedDeviceAcousticProfile? = null,
    val lastScanMessage: String = ""
)

/**
 * Persistent preferences & cached scanned acoustic profiles store.
 * Feature is strictly OFF by default (`enabled = false`) and performs zero background work while off.
 */
object DeviceAcousticScannerStore {
    private const val PREF_NAME = "sonify_device_acoustic_scanner_v1"
    private const val KEY_ENABLED = "scanner_enabled"
    private const val KEY_ONLINE = "scanner_online_lookup"
    private const val KEY_OPT_STREAM = "scanner_optimize_stream"
    private const val KEY_STRENGTH = "scanner_strength"
    private const val KEY_ALIASES = "scanner_manual_aliases"
    private const val KEY_PROFILES = "scanner_cached_profiles"

    @Volatile private var loaded = false
    private val _state = MutableStateFlow(DeviceAcousticScannerUiState())
    val state: StateFlow<DeviceAcousticScannerUiState> = _state.asStateFlow()

    fun ensureLoaded(context: Context): DeviceAcousticScannerPrefs {
        if (loaded) return _state.value.prefs
        synchronized(this) {
            if (loaded) return _state.value.prefs
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val aliasesMap = mutableMapOf<String, String>()
            runCatching {
                val obj = JSONObject(p.getString(KEY_ALIASES, "{}") ?: "{}")
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k).trim()
                    if (k.isNotBlank() && v.isNotBlank()) aliasesMap[k] = v
                }
            }
            val prefs = DeviceAcousticScannerPrefs(
                enabled = p.getBoolean(KEY_ENABLED, false),
                onlineLookupEnabled = p.getBoolean(KEY_ONLINE, true),
                optimizeStreamQuality = p.getBoolean(KEY_OPT_STREAM, true),
                calibrationStrength = p.getFloat(KEY_STRENGTH, 0.78f).coerceIn(0f, 1f),
                manualDeviceAliases = aliasesMap
            )
            _state.value = _state.value.copy(prefs = prefs)
            loaded = true
            return prefs
        }
    }

    fun updatePrefs(context: Context, transform: (DeviceAcousticScannerPrefs) -> DeviceAcousticScannerPrefs): DeviceAcousticScannerPrefs {
        val current = ensureLoaded(context)
        val updated = transform(current).let {
            it.copy(calibrationStrength = it.calibrationStrength.coerceIn(0f, 1f))
        }
        val aliasJson = JSONObject().apply {
            updated.manualDeviceAliases.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) }
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, updated.enabled)
            .putBoolean(KEY_ONLINE, updated.onlineLookupEnabled)
            .putBoolean(KEY_OPT_STREAM, updated.optimizeStreamQuality)
            .putFloat(KEY_STRENGTH, updated.calibrationStrength)
            .putString(KEY_ALIASES, aliasJson.toString())
            .apply()
        _state.value = _state.value.copy(prefs = updated)
        return updated
    }

    fun setScanning(scanning: Boolean, message: String = "") {
        _state.value = _state.value.copy(isScanning = scanning, lastScanMessage = message)
    }

    fun setActiveProfile(profile: ScannedDeviceAcousticProfile?, message: String = "") {
        _state.value = _state.value.copy(
            isScanning = false,
            activeProfile = profile,
            lastScanMessage = message
        )
    }

    fun getManualAlias(context: Context, type: DetectedAudioOutputType): String {
        return ensureLoaded(context).manualDeviceAliases[type.name].orEmpty()
    }

    fun setManualAlias(context: Context, type: DetectedAudioOutputType, modelName: String) {
        updatePrefs(context) { cur ->
            val next = cur.manualDeviceAliases.toMutableMap()
            val clean = modelName.trim()
            if (clean.isBlank()) next.remove(type.name) else next[type.name] = clean
            cur.copy(manualDeviceAliases = next)
        }
    }

    fun loadCachedProfile(context: Context, deviceKey: String): ScannedDeviceAcousticProfile? {
        if (deviceKey.isBlank()) return null
        val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return runCatching {
            val root = JSONObject(p.getString(KEY_PROFILES, "{}") ?: "{}")
            val o = root.optJSONObject(deviceKey) ?: return@runCatching null
            val bandsArr = o.optJSONArray("bands")
            val bands = if (bandsArr != null && bandsArr.length() == 10) {
                List(10) { idx -> bandsArr.optInt(idx, 0).coerceIn(-6, 6) }
            } else List(10) { 0 }
            val capObj = o.optJSONObject("cap")
            val caps = ScannedHardwareCapabilities(
                detectedType = runCatching { DetectedAudioOutputType.valueOf(capObj?.optString("type").orEmpty()) }
                    .getOrDefault(DetectedAudioOutputType.PHONE_SPEAKER),
                rawDeviceName = capObj?.optString("rawName").orEmpty(),
                displayDeviceName = capObj?.optString("dispName").orEmpty(),
                maxSampleRateHz = capObj?.optInt("maxRate", 48000) ?: 48000,
                supportedRatesText = capObj?.optString("ratesTxt", "48 kHz").orEmpty(),
                bitDepthLabel = capObj?.optString("bits", "16-bit PCM").orEmpty(),
                channelsLabel = capObj?.optString("ch", "Stereo 2ch").orEmpty(),
                supportsHiRes = capObj?.optBoolean("hiRes", false) ?: false,
                supportsSpatialAudio = capObj?.optBoolean("spatial", false) ?: false,
                isBluetoothHighResLikely = capObj?.optBoolean("btHi", false) ?: false,
                recommendedQuality = runCatching { AudioQuality.valueOf(capObj?.optString("recQ").orEmpty()) }
                    .getOrDefault(AudioQuality.HIGH)
            )
            ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = o.optString("model"),
                capabilities = caps,
                source = runCatching { AcousticProfileSource.valueOf(o.optString("src")) }
                    .getOrDefault(AcousticProfileSource.BUILTIN_DATABASE),
                soundSignatureHe = o.optString("sigHe"),
                soundSignatureEn = o.optString("sigEn"),
                optimizationNoteHe = o.optString("noteHe"),
                optimizationNoteEn = o.optString("noteEn"),
                bandCorrectionsDb = bands,
                preampCompensationDb = o.optDouble("preamp", 0.0).toFloat(),
                targetBassDepth = o.optDouble("bass", 0.55).toFloat().coerceIn(0.15f, 0.90f),
                targetClarity = o.optDouble("clarity", 0.58).toFloat().coerceIn(0.20f, 0.92f),
                targetSpatialWidth = o.optDouble("spatialW", 0.35).toFloat().coerceIn(0.05f, 0.85f),
                preferOpusHighBitrate = o.optBoolean("opus", true),
                scannedAtMs = o.optLong("ts", System.currentTimeMillis())
            )
        }.getOrNull()
    }

    fun saveCachedProfile(context: Context, profile: ScannedDeviceAcousticProfile) {
        if (profile.deviceKey.isBlank()) return
        runCatching {
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val root = runCatching { JSONObject(p.getString(KEY_PROFILES, "{}") ?: "{}") }.getOrDefault(JSONObject())
            if (root.length() > 36) {
                val oldestKey = root.keys().asSequence().firstOrNull { it != profile.deviceKey }
                if (oldestKey != null) root.remove(oldestKey)
            }
            val capObj = JSONObject().apply {
                put("type", profile.capabilities.detectedType.name)
                put("rawName", profile.capabilities.rawDeviceName)
                put("dispName", profile.capabilities.displayDeviceName)
                put("maxRate", profile.capabilities.maxSampleRateHz)
                put("ratesTxt", profile.capabilities.supportedRatesText)
                put("bits", profile.capabilities.bitDepthLabel)
                put("ch", profile.capabilities.channelsLabel)
                put("hiRes", profile.capabilities.supportsHiRes)
                put("spatial", profile.capabilities.supportsSpatialAudio)
                put("btHi", profile.capabilities.isBluetoothHighResLikely)
                put("recQ", profile.capabilities.recommendedQuality.name)
            }
            val bandsArr = JSONArray().apply { profile.bandCorrectionsDb.take(10).forEach { put(it) } }
            val o = JSONObject().apply {
                put("model", profile.matchedModelName)
                put("cap", capObj)
                put("src", profile.source.name)
                put("sigHe", profile.soundSignatureHe)
                put("sigEn", profile.soundSignatureEn)
                put("noteHe", profile.optimizationNoteHe)
                put("noteEn", profile.optimizationNoteEn)
                put("bands", bandsArr)
                put("preamp", profile.preampCompensationDb.toDouble())
                put("bass", profile.targetBassDepth.toDouble())
                put("clarity", profile.targetClarity.toDouble())
                put("spatialW", profile.targetSpatialWidth.toDouble())
                put("opus", profile.preferOpusHighBitrate)
                put("ts", profile.scannedAtMs)
            }
            root.put(profile.deviceKey, o)
            p.edit().putString(KEY_PROFILES, root.toString()).apply()
        }
    }
}

/**
 * Hardware Audio Capabilities Scanner + Online AutoEQ / AI Acoustic Profiler + Stream Optimizer.
 */
object DeviceAcousticScannerEngine {

    private val ISO_10_BAND_CENTERS = doubleArrayOf(
        31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0
    )

    val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(11, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile private var cachedAutoEqIndexLines: List<String>? = null

    /**
     * Scans the currently active audio output device directly from Android's AudioManager HAL.
     */
    fun scanHardwareCapabilities(context: Context, manualOverrideName: String = ""): ScannedHardwareCapabilities {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val devices: List<AudioDeviceInfo> = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.filterNotNull()
        }.getOrNull().orEmpty()

        val selectedPair: Pair<DetectedAudioOutputType, AudioDeviceInfo?> = selectPrimaryAudioDeviceInfo(devices)
        val type = selectedPair.first
        val info = selectedPair.second

        val nativeRate = runCatching {
            am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        }.getOrNull() ?: 48000

        val rawRates = info?.sampleRates?.filter { it > 0 }?.distinct()?.sorted().orEmpty()
        val effectiveRates = if (rawRates.isNotEmpty()) rawRates else listOf(nativeRate)
        val maxRate = maxOf(effectiveRates.maxOrNull() ?: 48000, nativeRate)

        val ratesSummary = effectiveRates
            .takeLast(3)
            .joinToString(" / ") { r ->
                if (r % 1000 == 0) "${r / 1000} kHz" else "${String.format("%.1f", r / 1000f)} kHz"
            }
            .ifBlank { "${maxRate / 1000} kHz" }

        val encodings = info?.encodings?.toSet().orEmpty()
        val hasFloat = AudioFormat.ENCODING_PCM_FLOAT in encodings
        val has32Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && AudioFormat.ENCODING_PCM_32BIT in encodings
        val has24Bit = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && AudioFormat.ENCODING_PCM_24BIT_PACKED in encodings
        val hasDolby = AudioFormat.ENCODING_E_AC3 in encodings || AudioFormat.ENCODING_AC3 in encodings ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && AudioFormat.ENCODING_E_AC3_JOC in encodings)

        val bitDepthLabel = when {
            hasFloat -> "32-bit Float Hi-Res"
            has32Bit -> "32-bit PCM Hi-Res"
            has24Bit -> "24-bit PCM Hi-Res"
            hasDolby -> "16-bit + Dolby"
            type == DetectedAudioOutputType.USB_DAC -> "24-bit USB DAC"
            else -> "16-bit PCM"
        }

        val maxCh = info?.channelCounts?.maxOrNull() ?: 2
        val channelsLabel = when {
            maxCh >= 6 -> "Surround ${maxCh}ch"
            maxCh >= 2 -> "Stereo 2ch"
            else -> "Mono 1ch"
        }

        val spatialAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { am.spatializer.isAvailable }.getOrDefault(false)
        } else false

        val phoneModelName = buildString {
            val m = Build.MANUFACTURER.orEmpty().trim()
            val mod = Build.MODEL.orEmpty().trim()
            if (m.isNotBlank() && !mod.startsWith(m, ignoreCase = true)) {
                append(m.replaceFirstChar { it.uppercase() }).append(' ')
            }
            append(mod)
        }.trim().ifBlank { "Android Device" }

        val rawProductName = when (type) {
            DetectedAudioOutputType.PHONE_SPEAKER -> phoneModelName
            else -> info?.productName?.toString()?.trim().orEmpty()
        }

        val savedAlias = manualOverrideName.trim().ifBlank { DeviceAcousticScannerStore.getManualAlias(appCtx, type) }
        val displayName = when {
            savedAlias.isNotBlank() -> savedAlias
            rawProductName.isNotBlank() -> rawProductName
            else -> type.labelEn
        }

        val lowerName = displayName.lowercase()
        val btHiResBrand = type == DetectedAudioOutputType.BLUETOOTH_HEADPHONES && (
            lowerName.contains("xm3") || lowerName.contains("xm4") || lowerName.contains("xm5") ||
                lowerName.contains("airpods") || lowerName.contains("bose") || lowerName.contains("sennheiser") ||
                lowerName.contains("momentum") || lowerName.contains("buds pro") || lowerName.contains("buds2 pro") ||
                lowerName.contains("buds3") || lowerName.contains("nothing ear") || lowerName.contains("technics") ||
                lowerName.contains("bowers") || lowerName.contains("focal") || lowerName.contains("shure") ||
                lowerName.contains("ldac") || lowerName.contains("aptx")
            )

        val hiRes = type == DetectedAudioOutputType.USB_DAC ||
            maxRate >= 96000 ||
            hasFloat || has24Bit || has32Bit || btHiResBrand

        val recQuality = when {
            type == DetectedAudioOutputType.USB_DAC -> AudioQuality.LOSSLESS
            type == DetectedAudioOutputType.WIRED_HEADPHONES -> if (hiRes) AudioQuality.LOSSLESS else AudioQuality.VERY_HIGH
            type == DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> AudioQuality.VERY_HIGH
            type == DetectedAudioOutputType.CAR_OR_EXTERNAL -> AudioQuality.VERY_HIGH
            else -> AudioQuality.HIGH
        }

        return ScannedHardwareCapabilities(
            detectedType = type,
            rawDeviceName = rawProductName,
            displayDeviceName = displayName,
            maxSampleRateHz = maxRate,
            supportedRatesText = ratesSummary,
            bitDepthLabel = bitDepthLabel,
            channelsLabel = channelsLabel,
            supportsHiRes = hiRes,
            supportsSpatialAudio = spatialAvailable && type != DetectedAudioOutputType.PHONE_SPEAKER,
            isBluetoothHighResLikely = btHiResBrand,
            recommendedQuality = recQuality
        )
    }

    private fun selectPrimaryAudioDeviceInfo(devices: List<AudioDeviceInfo>): Pair<DetectedAudioOutputType, AudioDeviceInfo?> {
        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }?.let { return DetectedAudioOutputType.USB_DAC to it }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
        }?.let { return DetectedAudioOutputType.WIRED_HEADPHONES to it }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && it.type == AudioDeviceInfo.TYPE_HEARING_AID)
        }?.let { d ->
            val lower = d.productName?.toString().orEmpty().lowercase()
            val isSpeakerOrCar = listOf(
                "jbl flip", "jbl charge", "jbl pulse", "jbl boombox", "jbl go", "jbl clip",
                "jbl xtreme", "jbl partybox", "jbl encore", "jbl authentics",
                "bose soundlink", "marshall", "harman", "soundbar", "boombox", "speaker", "car", "auto"
            ).any { lower.contains(it) }
            val t = if (isSpeakerOrCar) DetectedAudioOutputType.CAR_OR_EXTERNAL else DetectedAudioOutputType.BLUETOOTH_HEADPHONES
            return t to d
        }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_HDMI ||
                it.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                it.type == AudioDeviceInfo.TYPE_AUX_LINE ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }?.let { return DetectedAudioOutputType.CAR_OR_EXTERNAL to it }

        val speakerInfo = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        return DetectedAudioOutputType.PHONE_SPEAKER to speakerInfo
    }

    /**
     * Full Multi-Tier Acoustic Scan:
     * 1. Reads hardware capabilities from Android HAL
     * 2. Checks persistent disk cache (instant 0ms on reconnect)
     * 3. If onlineLookupEnabled & online: queries AutoEQ Lab Database -> AI Acoustic Profiler
     * 4. Falls back cleanly to Built-in Curated Acoustic Database & Hardware Heuristics
     */
    suspend fun scanAndProfileCurrentDevice(
        context: Context,
        settings: AppSettings,
        aiClient: AiApiClient,
        forceOnlineRefresh: Boolean = false,
        manualModelOverride: String = ""
    ): ScannedDeviceAcousticProfile = withContext(Dispatchers.IO) {
        val prefs = DeviceAcousticScannerStore.ensureLoaded(context)
        val caps = scanHardwareCapabilities(context, manualModelOverride)
        val deviceKey = buildDeviceCacheKey(caps.detectedType, caps.displayDeviceName)

        if (!forceOnlineRefresh) {
            val cached = DeviceAcousticScannerStore.loadCachedProfile(context, deviceKey)
            if (cached != null && (System.currentTimeMillis() - cached.scannedAtMs) < 30L * 24L * 3600L * 1000L) {
                return@withContext cached.copy(capabilities = caps)
            }
        }

        val canGoOnline = prefs.onlineLookupEnabled && !settings.offlineMode
        val queryModel = caps.displayDeviceName.trim()

        // Tier 1: AutoEQ Lab Database (for headphones / earbuds / IEMs / USB headsets with real model names)
        if (canGoOnline && isEligibleForAutoEqLookup(caps.detectedType, queryModel)) {
            val autoEq = runCatching { fetchAutoEqLabProfile(context, queryModel, caps, deviceKey) }.getOrNull()
            if (autoEq != null) {
                DeviceAcousticScannerStore.saveCachedProfile(context, autoEq)
                return@withContext autoEq
            }
        }

        // Tier 2: Configured AI API Acoustic Profiler (works for headphones, JBL/Bose speakers, phone speakers, car audio!)
        if (canGoOnline && aiClient.hasValidConfig(settings) && queryModel.length >= 3) {
            val aiProf = runCatching { fetchAiAcousticProfile(queryModel, caps, deviceKey, settings, aiClient) }.getOrNull()
            if (aiProf != null) {
                DeviceAcousticScannerStore.saveCachedProfile(context, aiProf)
                return@withContext aiProf
            }
        }

        // Tier 3: Built-in Verified Acoustic Knowledge Base + Hardware Heuristics
        val builtIn = buildLocalAcousticProfile(caps, deviceKey)
        DeviceAcousticScannerStore.saveCachedProfile(context, builtIn)
        builtIn
    }

    private fun buildDeviceCacheKey(type: DetectedAudioOutputType, displayName: String): String {
        val norm = displayName.lowercase().replace(Regex("[^a-z0-9א-ת]+"), "_").trim('_').take(48)
        return "${type.name}__${norm.ifBlank { "generic" }}"
    }

    private fun isEligibleForAutoEqLookup(type: DetectedAudioOutputType, name: String): Boolean {
        if (type == DetectedAudioOutputType.PHONE_SPEAKER) return false
        val l = name.lowercase().trim()
        if (l.length < 3) return false
        val genericNames = setOf(
            "wired headphones", "bluetooth audio", "bluetooth headphones",
            "usb dac", "external speaker", "phone speaker", "android device",
            "אוזניות חוטיות", "אוזניות bluetooth", "רמקול המכשיר", "רמקול חיצוני"
        )
        return l !in genericNames
    }

    // ---------- Tier 1: Online AutoEQ Lab Measurement Fetcher & Parser ----------
    private fun fetchAutoEqLabProfile(
        context: Context,
        queryModel: String,
        caps: ScannedHardwareCapabilities,
        deviceKey: String
    ): ScannedDeviceAcousticProfile? {
        val indexLines = loadAutoEqIndexLines(context)
        if (indexLines.isEmpty()) return null

        val matched = findBestAutoEqIndexMatch(queryModel, indexLines) ?: return null
        val (matchedName, relPathRaw) = matched
        val cleanRelPath = relPathRaw.removePrefix("./").trim('/')

        // Fetch FixedBandEQ.txt first (direct 10-band ISO measurement!), fallback to ParametricEQ.txt
        val fixedUrl = buildAutoEqRawUrl("$cleanRelPath/$matchedName FixedBandEQ.txt")
        val fixedTxt = downloadTextSmall(fixedUrl)
        val parsedFixed = if (!fixedTxt.isNullOrBlank()) parseAutoEqFixedBandEq(fixedTxt) else null

        val parsedResult = parsedFixed ?: run {
            val paramUrl = buildAutoEqRawUrl("$cleanRelPath/$matchedName ParametricEQ.txt")
            val paramTxt = downloadTextSmall(paramUrl)
            if (!paramTxt.isNullOrBlank()) parseAutoEqParametricEqTo10Bands(paramTxt) else null
        } ?: return null

        val (rawBands, preamp) = parsedResult
        val safeBands = normalizeAndClampAcousticBands(rawBands, maxAbsDb = 6)
        val signatureDesc = describeAcousticSignatureFromCorrection(safeBands)

        return ScannedDeviceAcousticProfile(
            deviceKey = deviceKey,
            matchedModelName = matchedName,
            capabilities = caps,
            source = AcousticProfileSource.AUTOEQ_ONLINE,
            soundSignatureHe = signatureDesc.first,
            soundSignatureEn = signatureDesc.second,
            optimizationNoteHe = "כויל לפי מדידת מעבדה AutoEQ עבור $matchedName (${caps.supportedRatesText} • ${caps.bitDepthLabel})",
            optimizationNoteEn = "Calibrated from AutoEQ lab target for $matchedName (${caps.supportedRatesText} • ${caps.bitDepthLabel})",
            bandCorrectionsDb = safeBands,
            preampCompensationDb = preamp.coerceIn(-6f, 0f),
            targetBassDepth = if (safeBands[0] + safeBands[1] >= 3) 0.62f else 0.50f,
            targetClarity = if (safeBands[6] + safeBands[7] >= 2) 0.66f else 0.56f,
            targetSpatialWidth = if (caps.supportsSpatialAudio) 0.44f else 0.34f,
            preferOpusHighBitrate = true,
            scannedAtMs = System.currentTimeMillis()
        )
    }

    private fun loadAutoEqIndexLines(context: Context): List<String> {
        cachedAutoEqIndexLines?.takeIf { it.isNotEmpty() }?.let { return it }

        val cacheFile = File(context.applicationContext.cacheDir, "autoeq_index_v1.txt")
        val maxAgeMs = 14L * 24L * 3600L * 1000L
        if (cacheFile.exists() && cacheFile.length() > 5_000L && (System.currentTimeMillis() - cacheFile.lastModified()) < maxAgeMs) {
            val lines = runCatching { cacheFile.readLines() }.getOrDefault(emptyList())
            if (lines.size > 100) {
                cachedAutoEqIndexLines = lines
                return lines
            }
        }

        val indexUrl = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/INDEX.md"
        val text = downloadTextSmall(indexUrl, maxBytes = 1_600_000) ?: return emptyList()
        val lines = text.lines().filter { it.startsWith("- [") && it.contains("](") }
        if (lines.size > 100) {
            runCatching { cacheFile.writeText(lines.joinToString("\n")) }
            cachedAutoEqIndexLines = lines
        }
        return lines
    }

    private fun findBestAutoEqIndexMatch(queryModel: String, indexLines: List<String>): Pair<String, String>? {
        val cleanedQuery = queryModel
            .replace(Regex("\\b(bt|bluetooth|hands-free|stereo|audio|headset|headphone|headphones|le)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[^a-zA-Z0-9\\s+-]"), " ")
            .trim()
        val qTokens = cleanedQuery.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }.distinct()
        if (qTokens.isEmpty()) return null

        val lineRegex = Regex("^- \\[([^\\]]+)\\]\\(([^)]+)\\)")
        var bestName: String? = null
        var bestPath: String? = null
        var bestScore = 0f

        for (line in indexLines) {
            val m = lineRegex.find(line) ?: continue
            val candName = m.groupValues[1].trim()
            val candPath = m.groupValues[2].trim()
            val candLower = candName.lowercase()
            val candTokens = candLower.replace(Regex("[^a-z0-9\\s+-]"), " ").split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

            val matchedCount = qTokens.count { qt ->
                qt in candTokens || (qt.length >= 3 && candLower.contains(qt))
            }
            if (matchedCount == 0) continue

            val queryCoverage = matchedCount.toFloat() / qTokens.size.toFloat()
            if (qTokens.size >= 2 && queryCoverage < 0.65f) continue
            if (qTokens.size == 1 && candTokens.size > 3) continue

            val exactBonus = if (candLower == cleanedQuery.lowercase()) 100f else 0f
            val lengthPenalty = abs(candTokens.size - qTokens.size) * 4.5f
            val sourcePriority = when {
                candPath.contains("oratory1990", true) -> 12f
                candPath.contains("crinacle", true) -> 10f
                candPath.contains("Rtings", true) -> 8f
                else -> 4f
            }
            val score = exactBonus + queryCoverage * 65f + sourcePriority - lengthPenalty
            if (score > bestScore) {
                bestScore = score
                bestName = candName
                bestPath = java.net.URLDecoder.decode(candPath, "UTF-8")
            }
        }

        return if (bestScore >= 46f && bestName != null && bestPath != null) bestName to bestPath else null
    }

    private fun buildAutoEqRawUrl(relativePath: String): String {
        val encodedSegments = relativePath.split("/").filter { it.isNotBlank() }.joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        return "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/$encodedSegments"
    }

    private fun downloadTextSmall(url: String, maxBytes: Int = 64_000): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniBeat-AudioScanner/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                val bytes = body.bytes()
                if (bytes.size > maxBytes) String(bytes, 0, maxBytes, Charsets.UTF_8)
                else String(bytes, Charsets.UTF_8)
            }
        }.getOrNull()
    }

    private fun parseAutoEqFixedBandEq(text: String): Pair<List<Double>, Float>? {
        var preamp = 0f
        val gains = DoubleArray(10)
        var parsedCount = 0
        val preampRegex = Regex("Preamp:\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*dB", RegexOption.IGNORE_CASE)
        val filterRegex = Regex("Fc\\s+(\\d+(?:\\.\\d+)?)\\s*Hz\\s+Gain\\s+([+-]?\\d+(?:\\.\\d+)?)\\s*dB", RegexOption.IGNORE_CASE)

        text.lines().forEach { line ->
            preampRegex.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { preamp = it }
            val fm = filterRegex.find(line)
            if (fm != null) {
                val fc = fm.groupValues[1].toDoubleOrNull() ?: return@forEach
                val gain = fm.groupValues[2].toDoubleOrNull() ?: return@forEach
                val bandIdx = nearestIsoBandIndex(fc)
                gains[bandIdx] = gain
                parsedCount++
            }
        }
        return if (parsedCount >= 6) gains.toList() to preamp else null
    }

    private fun parseAutoEqParametricEqTo10Bands(text: String): Pair<List<Double>, Float>? {
        var preamp = 0f
        val preampRegex = Regex("Preamp:\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*dB", RegexOption.IGNORE_CASE)
        val filterRegex = Regex(
            "Filter\\s+\\d+:\\s+ON\\s+(PK|LSC|HSC)\\s+Fc\\s+(\\d+(?:\\.\\d+)?)\\s*Hz\\s+Gain\\s+([+-]?\\d+(?:\\.\\d+)?)\\s*dB\\s+Q\\s+(\\d+(?:\\.\\d+)?)",
            RegexOption.IGNORE_CASE
        )

        val bandTotals = DoubleArray(10)
        var filtersFound = 0

        text.lines().forEach { line ->
            preampRegex.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { preamp = it }
            val m = filterRegex.find(line) ?: return@forEach
            val type = m.groupValues[1].uppercase()
            val fc = m.groupValues[2].toDoubleOrNull() ?: return@forEach
            val gain = m.groupValues[3].toDoubleOrNull() ?: return@forEach
            val q = (m.groupValues[4].toDoubleOrNull() ?: 1.0).coerceIn(0.25, 10.0)
            filtersFound++

            for (i in 0 until 10) {
                val f = ISO_10_BAND_CENTERS[i]
                val octDist = ln(f / fc) / ln(2.0)
                val contribution = when (type) {
                    "PK" -> {
                        val bw = 1.15 / q
                        gain / (1.0 + (octDist / bw).pow(2.0))
                    }
                    "LSC" -> {
                        val slope = 1.0 / (1.0 + (f / fc).pow(2.0 * q.coerceIn(0.5, 2.0)))
                        gain * slope
                    }
                    "HSC" -> {
                        val slope = 1.0 / (1.0 + (fc / f).pow(2.0 * q.coerceIn(0.5, 2.0)))
                        gain * slope
                    }
                    else -> 0.0
                }
                bandTotals[i] += contribution
            }
        }
        return if (filtersFound >= 3) bandTotals.toList() to preamp else null
    }

    private fun nearestIsoBandIndex(freqHz: Double): Int {
        var bestIdx = 0
        var bestDist = Double.MAX_VALUE
        for (i in ISO_10_BAND_CENTERS.indices) {
            val dist = abs(ln(freqHz.coerceAtLeast(10.0) / ISO_10_BAND_CENTERS[i]))
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
        return bestIdx
    }

    // ---------- Tier 2: Online AI Acoustic Profiler ----------
    private suspend fun fetchAiAcousticProfile(
        deviceModel: String,
        caps: ScannedHardwareCapabilities,
        deviceKey: String,
        settings: AppSettings,
        aiClient: AiApiClient
    ): ScannedDeviceAcousticProfile? {
        val prompt = """
            You are an acoustic audio engineer specializing in Harman Target headphone/speaker calibration.
            Analyze this audio output device:
            - Device Name: "$deviceModel"
            - Output Type: ${caps.detectedType.labelEn}
            - Hardware Specs: ${caps.supportedRatesText}, ${caps.bitDepthLabel}, ${caps.channelsLabel}, Hi-Res=${caps.supportsHiRes}
            
            Provide a safe, distortion-free 10-band corrective EQ curve at ISO centers [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000 Hz] (integers between -5 and +5 dB) to maximize audio clarity, natural balance, and fidelity for this specific device.
            Return ONLY JSON:
            {
              "signatureHe": "short Hebrew description of this device's sound profile (max 75 chars)",
              "signatureEn": "short English description of this device's sound profile (max 75 chars)",
              "noteHe": "short Hebrew note on what was optimized (max 85 chars)",
              "noteEn": "short English note on what was optimized (max 85 chars)",
              "bands10": [0, 0, 0, 0, 0, 0, 0, 0, 0, 0],
              "targetBass": 0.55,
              "targetClarity": 0.62,
              "targetSpatial": 0.35
            }
        """.trimIndent()

        val (raw, _) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 420)
        if (raw.isNullOrBlank()) return null

        return runCatching {
            val body = raw.substringAfter("{").substringBeforeLast("}")
            val j = JSONObject("{$body}")
            val arr = j.optJSONArray("bands10") ?: return@runCatching null
            if (arr.length() != 10) return@runCatching null
            val rawBands = List(10) { idx -> arr.optDouble(idx, 0.0) }
            val safeBands = normalizeAndClampAcousticBands(rawBands, maxAbsDb = 5)

            ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = deviceModel,
                capabilities = caps,
                source = AcousticProfileSource.AI_ACOUSTIC,
                soundSignatureHe = j.optString("signatureHe").ifBlank { "פרופיל אקוסטי מותאם אישית" },
                soundSignatureEn = j.optString("signatureEn").ifBlank { "Custom AI acoustic signature" },
                optimizationNoteHe = j.optString("noteHe").ifBlank { "כויל ע״י AI לאיזון אופטימלי ל-$deviceModel" },
                optimizationNoteEn = j.optString("noteEn").ifBlank { "AI-calibrated for optimal balance on $deviceModel" },
                bandCorrectionsDb = safeBands,
                preampCompensationDb = -(safeBands.maxOrNull()?.coerceAtLeast(0)?.toFloat() ?: 0f) * 0.5f,
                targetBassDepth = j.optDouble("targetBass", 0.55).toFloat().coerceIn(0.20f, 0.82f),
                targetClarity = j.optDouble("targetClarity", 0.60).toFloat().coerceIn(0.25f, 0.88f),
                targetSpatialWidth = j.optDouble("targetSpatial", 0.35).toFloat().coerceIn(0.05f, 0.72f),
                preferOpusHighBitrate = true,
                scannedAtMs = System.currentTimeMillis()
            )
        }.getOrNull()
    }

    // ---------- Tier 3: Built-in Verified Acoustic Knowledge Base + Hardware Heuristics ----------
    private fun buildLocalAcousticProfile(
        caps: ScannedHardwareCapabilities,
        deviceKey: String
    ): ScannedDeviceAcousticProfile {
        val lower = caps.displayDeviceName.lowercase()

        data class BuiltInCurve(
            val matchLabel: String,
            val sigHe: String,
            val sigEn: String,
            val noteHe: String,
            val noteEn: String,
            val bands: List<Int>,
            val bass: Float,
            val clarity: Float,
            val spatial: Float
        )

        val matchedBuiltIn: BuiltInCurve? = when {
            lower.contains("airpods pro") -> BuiltInCurve(
                "Apple AirPods Pro",
                "מאוזן-חם עם נטייה קלה ל-Mid-Bass וטרבל מעודן",
                "Warm-balanced with slight mid-bass warmth & smooth treble",
                "חידוד פרטי טרבל עליון (+2dB) והעמקת סאב-בס נקי",
                "Enhanced sub-bass extension & crisp upper-air detail",
                listOf(2, 1, -1, -1, 0, 1, 1, 2, 2, 1), 0.56f, 0.64f, 0.42f
            )
            lower.contains("airpods max") -> BuiltInCurve(
                "Apple AirPods Max",
                "סאב-בס עמוק עם טרבל חמים ודיפ קל ב-3-4kHz",
                "Deep sub-bass, warm upper mids & mild 3-4kHz dip",
                "פתיחת ווקאל ונוכחות ב-2-4kHz לשמירה על במת אולפן",
                "Lifted 2-4kHz vocal presence & airy studio separation",
                listOf(0, 0, -1, -1, 0, 1, 2, 3, 1, 1), 0.52f, 0.66f, 0.46f
            )
            lower.contains("airpods") -> BuiltInCurve(
                "Apple AirPods",
                "עיצוב פתוח עם דעיכת סאב-בס טבעית והדגשת מיד",
                "Open-fit design with natural sub-bass roll-off & forward mids",
                "פיצוי בס נמוך בטוח (+3dB) ואיזון מיד-היי צלול",
                "Compensated sub-bass roll-off with clear balanced highs",
                listOf(3, 3, 1, 0, -1, 0, 1, 1, 2, 2), 0.64f, 0.60f, 0.36f
            )
            lower.contains("wh-1000xm") || lower.contains("wf-1000xm") || lower.contains("sony") -> BuiltInCurve(
                caps.displayDeviceName,
                "סאונד חם עם בס מודגש (125-250Hz) וגבוהים רכים",
                "Warm consumer tuning with elevated mid-bass & relaxed highs",
                "ניקוי עמימות ב-125-250Hz ופתיחת שירה ופרטים גבוהים",
                "Cleaned 125-250Hz warmth bloom & opened vocal air",
                listOf(0, -2, -3, -2, 0, 1, 2, 3, 2, 2), 0.48f, 0.70f, 0.40f
            )
            lower.contains("buds") && (lower.contains("samsung") || lower.contains("galaxy")) -> BuiltInCurve(
                caps.displayDeviceName,
                "כוונון AKG/Harman חד עם הדגשת טרבל עליון",
                "Crisp Harman-style tuning with slight upper-treble emphasis",
                "ריכוך עדין של צרידות ב-6-8kHz והידוק בס",
                "Smoothed 6-8kHz sibilance with tight sub-bass",
                listOf(1, 1, 0, -1, 0, 0, 1, 0, -1, 1), 0.54f, 0.58f, 0.38f
            )
            lower.contains("jbl") && caps.detectedType == DetectedAudioOutputType.CAR_OR_EXTERNAL -> BuiltInCurve(
                caps.displayDeviceName,
                "רמקול נייד עם פאנץ' מיד-בס והדגשת נוכחות",
                "Portable speaker with punchy mid-bass & forward presence",
                "הגנת סאב-בס מוגזם, ניקוי מיד ושמירה על טרבל פתוח",
                "Protected sub-bass excursion with open crisp highs",
                listOf(-2, 0, 1, -1, 0, 1, 2, 2, 2, 1), 0.52f, 0.66f, 0.28f
            )
            lower.contains("jbl") -> BuiltInCurve(
                caps.displayDeviceName,
                "JBL Pure Bass — בס מודגש ושירה מעט אחורית",
                "JBL Pure Bass signature with strong lows & recessed mids",
                "איזון בס נקי והבלטת שירה וגיטרות ב-1-4kHz",
                "Tightened bass bloom & elevated 1-4kHz vocal clarity",
                listOf(-1, -2, -2, -1, 1, 2, 2, 2, 1, 1), 0.50f, 0.66f, 0.36f
            )
            lower.contains("bose") -> BuiltInCurve(
                caps.displayDeviceName,
                "סאונד רגוע ונוח לאורך זמן עם טרבל מרוכך",
                "Relaxed, fatigue-free sound with gentle upper treble",
                "החזרת ניצוץ ואוויר ב-4-16kHz ללא פגיעה בחמימות",
                "Restored 4-16kHz sparkle while keeping smooth warmth",
                listOf(1, 0, -1, -1, 0, 1, 1, 2, 3, 2), 0.54f, 0.65f, 0.40f
            )
            lower.contains("beats") -> BuiltInCurve(
                caps.displayDeviceName,
                "פרופיל V-Shape עם דגש חזק על בס תחתון",
                "V-shaped consumer profile with heavy low-end lift",
                "הפחתת עומס ב-62-250Hz להפרדת כלים ושירה צלולה",
                "Tamed 62-250Hz boom for cleaner vocals & separation",
                listOf(-2, -3, -3, -1, 1, 2, 2, 2, 1, 1), 0.44f, 0.68f, 0.38f
            )
            lower.contains("sennheiser") -> BuiltInCurve(
                caps.displayDeviceName,
                "מידים טבעיים ומפורטים עם סאב-בס עדין",
                "Natural, detailed midrange with polite sub-bass",
                "תוספת סאב-בס עמוק (+2dB) ושמירה על טבעיות אולפנית",
                "Gentle sub-bass extension preserving studio mids",
                listOf(2, 1, 0, 0, 0, 0, 0, 1, 1, 1), 0.56f, 0.58f, 0.42f
            )
            lower.contains("redmi") || lower.contains("xiaomi") || lower.contains("poco") -> {
                if (caps.detectedType == DetectedAudioOutputType.PHONE_SPEAKER) null
                else BuiltInCurve(
                    caps.displayDeviceName,
                    "אוזניות קומפקטיות עם בס קדמי וטרבל בינוני",
                    "Compact earbuds with warm lows & modest treble extension",
                    "ניקוי בוץ ב-125-250Hz ושיפור פירוט שירה וגבוהים",
                    "Cleared 125-250Hz mud & lifted crisp vocal highs",
                    listOf(1, -1, -2, -1, 0, 1, 2, 2, 2, 2), 0.52f, 0.66f, 0.36f
                )
            }
            else -> null
        }

        if (matchedBuiltIn != null) {
            return ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = matchedBuiltIn.matchLabel,
                capabilities = caps,
                source = AcousticProfileSource.BUILTIN_DATABASE,
                soundSignatureHe = matchedBuiltIn.sigHe,
                soundSignatureEn = matchedBuiltIn.sigEn,
                optimizationNoteHe = matchedBuiltIn.noteHe,
                optimizationNoteEn = matchedBuiltIn.noteEn,
                bandCorrectionsDb = matchedBuiltIn.bands,
                preampCompensationDb = -1.5f,
                targetBassDepth = matchedBuiltIn.bass,
                targetClarity = matchedBuiltIn.clarity,
                targetSpatialWidth = matchedBuiltIn.spatial,
                preferOpusHighBitrate = true,
                scannedAtMs = System.currentTimeMillis()
            )
        }

        return when (caps.detectedType) {
            DetectedAudioOutputType.USB_DAC -> ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = caps.displayDeviceName,
                capabilities = caps,
                source = AcousticProfileSource.HARDWARE_HEURISTIC,
                soundSignatureHe = "ממיר USB DAC דיגיטלי נקי (${caps.supportedRatesText} • ${caps.bitDepthLabel})",
                soundSignatureEn = "Clean USB DAC output (${caps.supportedRatesText} • ${caps.bitDepthLabel})",
                optimizationNoteHe = "נתיב אודיופילי שקוף עם הזרמה מקסימלית ומינימום התערבות",
                optimizationNoteEn = "Transparent audiophile path with highest bitrate streaming",
                bandCorrectionsDb = listOf(1, 0, 0, 0, 0, 0, 0, 1, 1, 1),
                preampCompensationDb = -0.5f,
                targetBassDepth = 0.48f,
                targetClarity = 0.56f,
                targetSpatialWidth = 0.38f,
                preferOpusHighBitrate = true
            )
            DetectedAudioOutputType.WIRED_HEADPHONES -> ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = caps.displayDeviceName,
                capabilities = caps,
                source = AcousticProfileSource.HARDWARE_HEURISTIC,
                soundSignatureHe = "חיבור חוטי ישיר ללא דחיסת Bluetooth (${caps.bitDepthLabel})",
                soundSignatureEn = "Direct wired analog path with zero Bluetooth compression",
                optimizationNoteHe = "פרופיל Harman מאוזן • הזן שם דגם לקבלת מדידת AutoEQ מדויקת",
                optimizationNoteEn = "Balanced Harman curve • enter model name for exact AutoEQ match",
                bandCorrectionsDb = listOf(2, 1, -1, 0, 0, 1, 1, 2, 1, 1),
                preampCompensationDb = -1.2f,
                targetBassDepth = 0.55f,
                targetClarity = 0.62f,
                targetSpatialWidth = 0.42f,
                preferOpusHighBitrate = true
            )
            DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = caps.displayDeviceName,
                capabilities = caps,
                source = AcousticProfileSource.HARDWARE_HEURISTIC,
                soundSignatureHe = "אוזניות Bluetooth (${caps.supportedRatesText}) — פיצוי דחיסת שידור",
                soundSignatureEn = "Bluetooth Headphones (${caps.supportedRatesText}) — codec compensation",
                optimizationNoteHe = "שחזור בהירות גבוהים, הידוק בס והזרמת Opus בקצב מרבי",
                optimizationNoteEn = "Restored upper sparkle, tight bass & top Opus stream bitrate",
                bandCorrectionsDb = listOf(1, 0, -2, -1, 0, 1, 2, 2, 2, 2),
                preampCompensationDb = -1.5f,
                targetBassDepth = 0.56f,
                targetClarity = 0.66f,
                targetSpatialWidth = 0.40f,
                preferOpusHighBitrate = true
            )
            DetectedAudioOutputType.CAR_OR_EXTERNAL -> ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = caps.displayDeviceName,
                capabilities = caps,
                source = AcousticProfileSource.HARDWARE_HEURISTIC,
                soundSignatureHe = "רמקול חיצוני / מערכת רכב — פיצוי אקוסטיקת חלל",
                soundSignatureEn = "External / Car Audio — room & cabin acoustics balance",
                optimizationNoteHe = "ניקוי תהודת בס ב-125-250Hz והבלטת שירה חדה",
                optimizationNoteEn = "Reduced 125-250Hz cabin resonance & lifted vocal presence",
                bandCorrectionsDb = listOf(-1, 1, -2, -2, 0, 1, 2, 2, 2, 1),
                preampCompensationDb = -1.5f,
                targetBassDepth = 0.54f,
                targetClarity = 0.68f,
                targetSpatialWidth = 0.30f,
                preferOpusHighBitrate = true
            )
            DetectedAudioOutputType.PHONE_SPEAKER -> ScannedDeviceAcousticProfile(
                deviceKey = deviceKey,
                matchedModelName = caps.displayDeviceName,
                capabilities = caps,
                source = AcousticProfileSource.HARDWARE_HEURISTIC,
                soundSignatureHe = "רמקול מובנה של ${caps.displayDeviceName} (${caps.channelsLabel})",
                soundSignatureEn = "Built-in speaker of ${caps.displayDeviceName} (${caps.channelsLabel})",
                optimizationNoteHe = "חיתוך סאב-בס שגורם לחרחור + הדגשת מיד-בס ושירה צלולה",
                optimizationNoteEn = "Sub-bass rattle protection + punchy mid-bass & crisp vocals",
                bandCorrectionsDb = listOf(-4, -2, 2, 1, 0, 1, 2, 3, 2, 0),
                preampCompensationDb = -1.0f,
                targetBassDepth = 0.34f,
                targetClarity = 0.72f,
                targetSpatialWidth = 0.16f,
                preferOpusHighBitrate = false
            )
        }
    }

    private fun normalizeAndClampAcousticBands(rawBands: List<Double>, maxAbsDb: Int): List<Int> {
        val avg = rawBands.average()
        val centered = rawBands.map { it - avg * 0.55 }
        return centered.map { it.roundToInt().coerceIn(-maxAbsDb, maxAbsDb) }
    }

    private fun describeAcousticSignatureFromCorrection(corrections: List<Int>): Pair<String, String> {
        val bassFix = (corrections[0] + corrections[1] + corrections[2]) / 3f
        val trebleFix = (corrections[7] + corrections[8] + corrections[9]) / 3f
        return when {
            bassFix <= -1.5f && trebleFix >= 1.5f ->
                "בס חם/מודגש וטרבל רך — אוזן לבהירות ואיזון אולפני" to "Warm bass-heavy signature — balanced for studio clarity"
            bassFix >= 1.5f && trebleFix <= -1.0f ->
                "צליל בהיר עם בס מתון — הועמק הבס ורוכך הטרבל" to "Bright lean-bass profile — extended sub-bass & smooth highs"
            bassFix >= 1.5f ->
                "בס תחתון עדין — נוספה העמקת סאב-בס מדויקת" to "Light sub-bass response — enhanced deep bass extension"
            trebleFix >= 1.5f ->
                "גבוהים מעודנים — נפתחו פרטים ואוויר בצליל" to "Relaxed treble — opened upper detail & air"
            else ->
                "צליל מאוזן — כוונון עדין ליעד Harman האופטימלי" to "Well-balanced response — fine-tuned to Harman Target"
        }
    }

    /**
     * Merges the scanned device acoustic calibration into the runtime DSP settings.
     * Strictly NO-OP when the feature is OFF (default).
     */
    fun applyCalibrationToSettings(
        effective: AppSettings,
        scannerState: DeviceAcousticScannerUiState
    ): AppSettings {
        if (!scannerState.prefs.enabled) return effective
        val profile = scannerState.activeProfile ?: return effective
        val strength = scannerState.prefs.calibrationStrength.coerceIn(0f, 1f)
        if (strength <= 0.02f) return effective

        val baseBands = if (effective.eqEnabled && effective.eqBands.size == 10) effective.eqBands else List(10) { 0 }
        val merged = IntArray(10) { i ->
            val corr = (profile.bandCorrectionsDb.getOrElse(i) { 0 } * strength).roundToInt()
            (baseBands[i] + corr).coerceIn(-10, 10)
        }

        // Maintain safe headroom so high EQ boosts never clip or blast Bluetooth
        val peakBoost = merged.maxOrNull() ?: 0
        if (peakBoost > 5) {
            val trim = ((peakBoost - 5) * 0.6f).roundToInt()
            for (i in 0 until 10) merged[i] = (merged[i] - trim).coerceIn(-10, 10)
        }

        val blend = strength * 0.45f
        val tunedBass = (effective.adaptiveBassDepth * (1f - blend) + profile.targetBassDepth * blend).coerceIn(0.10f, 0.90f)
        val tunedClarity = (effective.adaptiveClarity * (1f - blend) + profile.targetClarity * blend).coerceIn(0.15f, 0.95f)
        val tunedSpatial = (effective.adaptiveSpatialWidth * (1f - blend) + profile.targetSpatialWidth * blend).coerceIn(0.05f, 0.85f)

        return effective.copy(
            eqEnabled = true,
            eqBands = merged.toList(),
            adaptiveBassDepth = tunedBass,
            adaptiveClarity = tunedClarity,
            adaptiveSpatialWidth = tunedSpatial
        )
    }

    /**
     * Optimizes the streaming AudioQuality for the scanned device's hardware capabilities.
     * Respects Data Saver, weak network protection, and stream source caps.
     * Strictly NO-OP when OFF (default).
     */
    fun optimizeStreamQualityIfEnabled(
        context: Context,
        baseQuality: AudioQuality,
        settings: AppSettings,
        forDownload: Boolean,
        isOnWifi: Boolean,
        isWeakNetwork: Boolean
    ): AudioQuality {
        val st = DeviceAcousticScannerStore.state.value
        val prefs = DeviceAcousticScannerStore.ensureLoaded(context)
        if (!prefs.enabled || !prefs.optimizeStreamQuality) return baseQuality
        if (forDownload || settings.dataSaver || isWeakNetwork) return baseQuality

        val caps = st.activeProfile?.capabilities ?: scanHardwareCapabilities(context)
        val target = when {
            caps.detectedType == DetectedAudioOutputType.USB_DAC ->
                if (isOnWifi) AudioQuality.LOSSLESS else AudioQuality.VERY_HIGH
            caps.detectedType == DetectedAudioOutputType.WIRED_HEADPHONES ->
                if (caps.supportsHiRes && isOnWifi) AudioQuality.LOSSLESS else AudioQuality.VERY_HIGH
            caps.detectedType == DetectedAudioOutputType.BLUETOOTH_HEADPHONES ->
                AudioQuality.VERY_HIGH
            caps.detectedType == DetectedAudioOutputType.CAR_OR_EXTERNAL ->
                AudioQuality.VERY_HIGH
            else -> AudioQuality.HIGH
        }

        val clampedTarget = settings.streamSource.clampQuality(target)
        return if (clampedTarget.kbps > baseQuality.kbps) clampedTarget else baseQuality
    }
}

/**
 * Settings UI Card for "Device Acoustic Scanner & Optimal Quality Calibration" (OFF by default).
 */
@Composable
fun DeviceAcousticScannerSettingsCard(
    state: UiState,
    vm: AppViewModel,
    adaptiveAudioState: AdaptiveAudioState
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scannerState by DeviceAcousticScannerStore.state.collectAsState()
    val prefs = scannerState.prefs
    val profile = scannerState.activeProfile

    LaunchedEffect(Unit) {
        DeviceAcousticScannerStore.ensureLoaded(context)
    }

    var showManualModelDialog by remember { mutableStateOf(false) }
    var manualModelInput by remember(adaptiveAudioState.detectedType, prefs.manualDeviceAliases) {
        mutableStateOf(
            prefs.manualDeviceAliases[adaptiveAudioState.detectedType.name]
                ?: profile?.capabilities?.displayDeviceName.orEmpty()
        )
    }

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Radar, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    str.t("סורק אקוסטיקת מכשיר ומיטוב איכות מקסימלית", "Device Acoustic Scanner & Peak Fidelity"),
                    color = SpotifyGreen,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }
            Spacer(Modifier.height(8.dp))

            // Main Enable / Disable Switch (OFF by default!)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        str.t("סרוק את מכשיר השמע והזרם באיכות האופטימלית", "Scan Audio Hardware & Optimize Sound"),
                        color = SpotifyWhite,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        str.t(
                            "סורק את יכולות החומרה (kHz/Bit/Spatial), מזהה את צורת הסאונד באינטרנט (AutoEQ + AI) ומכייל 10 ערוצים + איכות הזרמה",
                            "Scans hardware specs (kHz/Bit/Spatial), fetches AutoEQ/AI acoustic profile online & optimizes 10-band EQ + stream quality"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = prefs.enabled,
                    onCheckedChange = { enabled -> vm.setDeviceAcousticScannerEnabled(enabled) },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }

            if (prefs.enabled) {
                Spacer(Modifier.height(10.dp))

                // Live Diagnostic Result Box
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassSurface(
                                cornerRadius = 14.dp,
                                tintColor = accent,
                                tintStrength = 0.24f,
                                activeGlow = true
                            ) else Modifier.clip(RoundedCornerShape(12.dp)).omniBeatGlassSafeBackground(Color(0xFF152922))
                        )
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile?.matchedModelName?.ifBlank { adaptiveAudioState.deviceName }
                                    ?: adaptiveAudioState.deviceName,
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (scannerState.isScanning) {
                                    str.t("סורק חומרה ובודק פרופיל אקוסטי...", "Scanning hardware & acoustic profile...")
                                } else {
                                    profile?.source?.label(isEn) ?: str.t("מוכן לסריקה", "Ready to scan")
                                },
                                color = SpotifyGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (scannerState.isScanning) {
                            CircularProgressIndicator(
                                color = SpotifyGreen,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            IconButton(
                                onClick = { vm.scanConnectedAudioDevice(forceOnline = true) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, "Rescan", tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                            }
                        }
                    }

                    if (profile != null) {
                        Spacer(Modifier.height(8.dp))
                        val caps = profile.capabilities
                        val chips = buildList {
                            add(caps.supportedRatesText)
                            add(caps.bitDepthLabel)
                            add(caps.channelsLabel)
                            if (caps.supportsHiRes) add("Hi-Res")
                            if (caps.supportsSpatialAudio) add("Spatial")
                            add(
                                str.t(
                                    "הזרמה: ${caps.recommendedQuality.kbps}kbps",
                                    "Stream: ${caps.recommendedQuality.kbps}kbps"
                                )
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(chips) { chip ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.35f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(chip, color = SpotifyWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (profile.signature(isEn).isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = profile.signature(isEn),
                                color = SpotifyWhite.copy(alpha = 0.92f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (profile.note(isEn).isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = profile.note(isEn),
                                color = SpotifySubtle,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }

                        // Compact 10-band live acoustic correction mini visualizer
                        Spacer(Modifier.height(10.dp))
                        Text(
                            str.t("עקומת כיול 10 ערוצים פעילה (dB):", "Active 10-Band Acoustic Calibration (dB):"),
                            color = SpotifySubtle,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                profile.bandCorrectionsDb.take(10).forEachIndexed { idx, rawDb ->
                                    val scaledDb = (rawDb * prefs.calibrationStrength).roundToInt()
                                    val normFrac = ((scaledDb + 6).coerceIn(0, 12) / 12f).coerceIn(0.12f, 1f)
                                    val barColor = when {
                                        scaledDb > 0 -> SpotifyGreen
                                        scaledDb < 0 -> Color(0xFF4FC3F7)
                                        else -> SpotifyMuted
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom
                                    ) {
                                        Text(
                                            text = if (scaledDb > 0) "+$scaledDb" else "$scaledDb",
                                            color = barColor,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(10.dp)
                                                .height((28f * normFrac).dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(barColor)
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = DeviceAcousticScannerEngine.BAND_LABELS.getOrElse(idx) { "" },
                                            color = SpotifySubtle,
                                            fontSize = 8.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Calibration Strength Slider
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עוצמת הכיול האקוסטי", "Acoustic Calibration Strength"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("${(prefs.calibrationStrength * 100).toInt()}%", color = SpotifyGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = prefs.calibrationStrength,
                        onValueChange = { v ->
                            vm.updateDeviceAcousticScannerPrefs { it.copy(calibrationStrength = v) }
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                    )
                }

                // Online AutoEQ + AI Lookup Sub-Toggle
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(str.t("חיפוש פרופיל אקוסטי באינטרנט (AutoEQ + AI)", "Online Acoustic Lookup (AutoEQ + AI)"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(str.t("שולף מדידות מעבדה לדגם האוזניות/רמקול ושומר לשימוש אופליין", "Fetches lab EQ target for your exact model and caches offline"), color = SpotifySubtle, fontSize = 11.sp)
                    }
                    Switch(
                        checked = prefs.onlineLookupEnabled,
                        onCheckedChange = { on ->
                            vm.updateDeviceAcousticScannerPrefs { it.copy(onlineLookupEnabled = on) }
                            if (on) vm.scanConnectedAudioDevice(forceOnline = true)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                    )
                }

                // Stream Quality Optimization Sub-Toggle
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(str.t("מיטוב איכות הזרמה ליכולות המכשיר", "Optimize Stream Quality for Hardware"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(str.t("מעדיף Opus/Lossless מרבי באוזניות ו-USB DAC תוך כיבוד חיסכון נתונים", "Prioritizes peak Opus/Lossless on Headphones & DAC (respects Data Saver)"), color = SpotifySubtle, fontSize = 11.sp)
                    }
                    Switch(
                        checked = prefs.optimizeStreamQuality,
                        onCheckedChange = { on ->
                            vm.updateDeviceAcousticScannerPrefs { it.copy(optimizeStreamQuality = on) }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showManualModelDialog = true },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Edit, null, tint = SpotifyWhite, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("הזן דגם ידנית", "Set Model"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Button(
                        onClick = { vm.scanConnectedAudioDevice(forceOnline = true) },
                        enabled = !scannerState.isScanning,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Rounded.Radar, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("סרוק מכשיר מחדש", "Rescan Device"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }

    if (showManualModelDialog) {
        AlertDialog(
            onDismissRequest = { showManualModelDialog = false },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    str.t("הזנת שם דגם האוזניות / רמקול", "Enter Headphones / Speaker Model"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        str.t(
                            "שימושי במיוחד לאוזניות חוטיות או חיבור AUX שלא מדווחות שם דגם למערכת. הדגם ייסרק אוטומטית ב-AutoEQ וב-AI.",
                            "Especially helpful for wired headphones or AUX devices that don't report a model name. Will scan AutoEQ & AI."
                        ),
                        color = SpotifySubtle,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = manualModelInput,
                        onValueChange = { manualModelInput = it },
                        label = { Text(str.t("למשל: Sony WH-1000XM5 / Sennheiser HD 600", "e.g. Sony WH-1000XM5 / AirPods Pro")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        DeviceAcousticScannerStore.setManualAlias(context, adaptiveAudioState.detectedType, manualModelInput)
                        showManualModelDialog = false
                        vm.scanConnectedAudioDevice(forceOnline = true, manualModelOverride = manualModelInput)
                    }
                ) {
                    Text(str.t("סרוק והחל", "Scan & Apply"), color = SpotifyGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        DeviceAcousticScannerStore.setManualAlias(context, adaptiveAudioState.detectedType, "")
                        showManualModelDialog = false
                        vm.scanConnectedAudioDevice(forceOnline = true)
                    }
                ) {
                    Text(str.t("זיהוי אוטומטי", "Auto Detect"), color = SpotifySubtle)
                }
            }
        )
    }
}
