package com.sonify.app

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

enum class DetectedAudioOutputType(
    val labelHe: String,
    val labelEn: String
) {
    BLUETOOTH_HEADPHONES("אוזניות Bluetooth", "Bluetooth Headphones"),
    WIRED_HEADPHONES("אוזניות חוטיות", "Wired Headphones"),
    USB_DAC("USB DAC / אודיו דיגיטלי", "USB DAC / Digital Audio"),
    CAR_OR_EXTERNAL("מערכת חיצונית / רמקול", "External / Car Audio"),
    PHONE_SPEAKER("רמקול המכשיר", "Phone Speaker");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class AudioOutputProfileMode(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String
) {
    AUTO(
        "אוטומטי לפי המכשיר (מומלץ)",
        "Auto by Connected Device (Recommended)",
        "מזהה אוזניות, Bluetooth, USB DAC או רמקול ומתאים את הבס, הבהירות והבמה בזמן אמת",
        "Auto-detects Bluetooth, Wired, USB DAC or Speaker and tunes bass, clarity & stage live"
    ),
    BLUETOOTH_RICH(
        "אוזניות Bluetooth • עשיר ועמוק",
        "Bluetooth • Rich & Punchy",
        "מפצה על דחיסת Bluetooth עם בס עמוק, ווקאל חד והרחבת סטריאו עדינה",
        "Compensates for Bluetooth compression with deep bass, crisp vocals & gentle stage width"
    ),
    WIRED_HIFI(
        "אוזניות חוטיות • Hi-Fi מאוזן",
        "Wired Headphones • Balanced Hi-Fi",
        "חמימות טבעית, הפרדת כלים רחבה ושמירה על טווח דינמי מלא",
        "Natural warmth, wide instrument separation & full dynamic headroom"
    ),
    USB_AUDIOPHILE(
        "USB DAC • אודיופילי נקי",
        "USB DAC • Clean Audiophile",
        "עיבוד מינימלי ומדויק לשמירה על איכות המקור המקסימלית",
        "Minimal precision tuning preserving native source transparency"
    ),
    SPEAKER_BOOST(
        "רמקול מכשיר • צלול וחזק",
        "Phone Speaker • Clear & Full",
        "מסנן תדרים נמוכים מדי שגורמים לחרחור ומדגיש שירה ונוכחות",
        "Filters sub-bass rattle while boosting vocal clarity and loudness"
    ),
    CAR_DYNAMIC(
        "רכב / רמקול חיצוני • דינמי",
        "Car / External • Dynamic Punch",
        "חותך רעשי רקע נמוכים ומחזק קצב, בס ושירה ברורה בנסיעה",
        "Cuts road-noise mud and enhances punch & vocal clarity while driving"
    ),
    STUDIO_FLAT(
        "שטוח (ללא התאמת מכשיר)",
        "Studio Flat (No Device Tuning)",
        "מעביר את השמע ללא פרופיל מכשיר (משאיר רק אקולייזר ידני אם מופעל)",
        "Bypasses device acoustic tuning (keeps manual EQ only if enabled)"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

data class AdaptiveAudioState(
    val deviceName: String = "מכשיר זה",
    val detectedType: DetectedAudioOutputType = DetectedAudioOutputType.PHONE_SPEAKER,
    val effectiveProfile: AudioOutputProfileMode = AudioOutputProfileMode.SPEAKER_BOOST,
    val isEnabled: Boolean = true,
    val usingDynamicsProcessing: Boolean = false,
    val outputBadgeHe: String = "רמקול המכשיר • צלול וחזק",
    val outputBadgeEn: String = "Phone Speaker • Clear & Full"
) {
    fun badge(isEn: Boolean) = if (isEn) outputBadgeEn else outputBadgeHe
}

/**
 * Real-time Device-Aware Audio Mastering & Output Adaptation Engine.
 *
 * Uses `SonifyRealTimeDspProcessor` (64-bit PCM DSP directly inside ExoPlayer) instead of
 * Android platform audiofx (LoudnessEnhancer / DynamicsProcessing) to guarantee:
 * 1. Instant real-time response on every 10-band EQ, Bass, Clarity & Stereo Width slider drag.
 * 2. Zero Bluetooth 20%-volume blasts (unity-gain headroom compensation).
 * 3. 100% compatibility on Xiaomi HyperOS and all Android Bluetooth HALs.
 */
class AdaptiveAudioOutputEngine(
    private val context: Context,
    private val dspProcessor: SonifyRealTimeDspProcessor? = null
) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(AdaptiveAudioState())
    val state: StateFlow<AdaptiveAudioState> = _state.asStateFlow()

    @Volatile private var currentSessionId: Int = 0
    @Volatile private var currentSettings: AppSettings = AppSettings()

    // Debounces rapid multi-profile Bluetooth A2DP/HFP/BLE add-remove bursts (~180ms)
    // so transient BT re-enumeration NEVER causes fake speaker->BT flip-flops or unwanted auto-resume!
    private val debouncedRefresh = Runnable { refreshDetectedDeviceAndApply() }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            mainHandler.removeCallbacks(debouncedRefresh)
            mainHandler.postDelayed(debouncedRefresh, 180L)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            mainHandler.removeCallbacks(debouncedRefresh)
            mainHandler.postDelayed(debouncedRefresh, 180L)
        }
    }

    init {
        runCatching {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        }
        refreshDetectedDeviceAndApply()
    }

    fun attachToSession(audioSessionId: Int, settings: AppSettings) {
        currentSettings = settings
        if (audioSessionId > 0) {
            currentSessionId = audioSessionId
        }
        refreshDetectedDeviceAndApply()
    }

    fun updateSettings(settings: AppSettings) {
        currentSettings = settings
        refreshDetectedDeviceAndApply()
    }

    fun refreshDetectedDeviceAndApply() {
        val (type, name) = detectPrimaryOutputDevice()
        val settings = currentSettings
        val resolvedProfile = resolveEffectiveProfile(settings, type)

        // Feed live parameters straight into our 64-bit PCM DSP engine inside ExoPlayer
        dspProcessor?.updateParameters(settings, type)
        val dspActive = dspProcessor != null && (
            (settings.adaptiveAudioEnabled && resolvedProfile != AudioOutputProfileMode.STUDIO_FLAT) ||
                settings.eqEnabled ||
                settings.monoAudio ||
                abs(settings.audioBalance) > 0.02f
            )

        val activeLabelHe = if (!settings.adaptiveAudioEnabled || resolvedProfile == AudioOutputProfileMode.STUDIO_FLAT) {
            if (settings.eqEnabled) "$name • אקולייזר ידני" else "$name • שמע טבעי"
        } else {
            "$name • ${shortTuningTag(resolvedProfile, isEn = false)}"
        }
        val activeLabelEn = if (!settings.adaptiveAudioEnabled || resolvedProfile == AudioOutputProfileMode.STUDIO_FLAT) {
            if (settings.eqEnabled) "$name • Manual EQ" else "$name • Direct Audio"
        } else {
            "$name • ${shortTuningTag(resolvedProfile, isEn = true)}"
        }

        _state.value = AdaptiveAudioState(
            deviceName = name,
            detectedType = type,
            effectiveProfile = resolvedProfile,
            isEnabled = settings.adaptiveAudioEnabled,
            usingDynamicsProcessing = dspActive,
            outputBadgeHe = activeLabelHe,
            outputBadgeEn = activeLabelEn
        )
    }

    private fun shortTuningTag(profile: AudioOutputProfileMode, isEn: Boolean): String = when (profile) {
        AudioOutputProfileMode.BLUETOOTH_RICH -> if (isEn) "Rich BT Mastering" else "מאסטרינג Bluetooth עשיר"
        AudioOutputProfileMode.WIRED_HIFI -> if (isEn) "Hi-Fi Headphone Curve" else "פרופיל Hi-Fi לאוזניות"
        AudioOutputProfileMode.USB_AUDIOPHILE -> if (isEn) "Audiophile DAC" else "DAC נקי וצלול"
        AudioOutputProfileMode.SPEAKER_BOOST -> if (isEn) "Clear Speaker Boost" else "צליל מלא לרמקול"
        AudioOutputProfileMode.CAR_DYNAMIC -> if (isEn) "Dynamic Car Sound" else "סאונד דינמי לרכב"
        AudioOutputProfileMode.STUDIO_FLAT, AudioOutputProfileMode.AUTO -> if (isEn) "Studio Flat" else "שטוח"
    }

    private fun detectPrimaryOutputDevice(): Pair<DetectedAudioOutputType, String> {
        val isEn = currentSettings.language == AppLanguage.ENGLISH
        val devices = runCatching { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()

        // Priority: USB DAC -> Wired Headphones -> Bluetooth A2DP/BLE/HearingAid -> Car/HDMI/Line -> Built-in Speaker
        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }?.let { d ->
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB DAC"
            return DetectedAudioOutputType.USB_DAC to name
        }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
        }?.let { d ->
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: if (isEn) "Wired Headphones" else "אוזניות חוטיות"
            return DetectedAudioOutputType.WIRED_HEADPHONES to name
        }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && it.type == AudioDeviceInfo.TYPE_HEARING_AID)
        }?.let { d ->
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: if (isEn) "Bluetooth Audio" else "אוזניות Bluetooth"
            val lower = name.lowercase()
            val isJblSpeaker = lower.contains("jbl flip") || lower.contains("jbl charge") ||
                lower.contains("jbl pulse") || lower.contains("jbl boombox") ||
                lower.contains("jbl go") || lower.contains("jbl clip") ||
                lower.contains("jbl xtreme") || lower.contains("jbl partybox") ||
                lower.contains("jbl encore") || lower.contains("jbl authentics")
            val isCarOrSpeaker = isJblSpeaker ||
                lower.contains("car") || lower.contains("auto") ||
                lower.contains("bose soundlink") || lower.contains("speaker") ||
                lower.contains("marshall") || lower.contains("harman") ||
                lower.contains("boombox") || lower.contains("soundbar")
            val type = if (isCarOrSpeaker) DetectedAudioOutputType.CAR_OR_EXTERNAL else DetectedAudioOutputType.BLUETOOTH_HEADPHONES
            return type to name
        }

        devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_HDMI ||
                it.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                it.type == AudioDeviceInfo.TYPE_AUX_LINE ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }?.let { d ->
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: if (isEn) "External Speaker" else "רמקול חיצוני"
            return DetectedAudioOutputType.CAR_OR_EXTERNAL to name
        }

        return DetectedAudioOutputType.PHONE_SPEAKER to if (isEn) "Phone Speaker" else "רמקול המכשיר"
    }

    private fun resolveEffectiveProfile(
        settings: AppSettings,
        detected: DetectedAudioOutputType
    ): AudioOutputProfileMode {
        if (!settings.adaptiveAudioEnabled) return AudioOutputProfileMode.STUDIO_FLAT
        if (settings.audioOutputProfile != AudioOutputProfileMode.AUTO) return settings.audioOutputProfile
        return when (detected) {
            DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> AudioOutputProfileMode.BLUETOOTH_RICH
            DetectedAudioOutputType.WIRED_HEADPHONES -> AudioOutputProfileMode.WIRED_HIFI
            DetectedAudioOutputType.USB_DAC -> AudioOutputProfileMode.USB_AUDIOPHILE
            DetectedAudioOutputType.CAR_OR_EXTERNAL -> AudioOutputProfileMode.CAR_DYNAMIC
            DetectedAudioOutputType.PHONE_SPEAKER -> AudioOutputProfileMode.SPEAKER_BOOST
        }
    }

    fun release() {
        mainHandler.removeCallbacks(debouncedRefresh)
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        currentSessionId = 0
    }
}
