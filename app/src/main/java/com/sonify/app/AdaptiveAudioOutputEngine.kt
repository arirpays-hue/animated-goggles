package com.sonify.app

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
 * Solves "flat / lifeless sound" and device mismatch by:
 * 1. Listening live to Android's AudioDeviceCallback whenever Bluetooth, Wired, USB DAC, or Speaker changes.
 * 2. Running a unified 10-band PreEQ + 3-band Multi-Band Compressor (MBC) + Safe Peak Limiter
 *    via Android DynamicsProcessing (API 28+), with clean fallback to Equalizer + BassBoost + Virtualizer.
 * 3. Merging the user's manual 10-band EQ on top of the active device acoustic curve without double-effect conflicts.
 */
class AdaptiveAudioOutputEngine(private val context: Context) {

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(AdaptiveAudioState())
    val state: StateFlow<AdaptiveAudioState> = _state.asStateFlow()

    @Volatile private var currentSessionId: Int = 0
    @Volatile private var currentSettings: AppSettings = AppSettings()

    private var dynamicsProcessing: DynamicsProcessing? = null
    private var legacyEqualizer: Equalizer? = null
    private var legacyBassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private val bandCutoffsHz = floatArrayOf(
        31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    )

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDetectedDeviceAndApply()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDetectedDeviceAndApply()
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
        if (audioSessionId <= 0) return
        if (audioSessionId != currentSessionId) {
            releaseEffectsOnly()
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

        var usingDp = false
        if (currentSessionId > 0) {
            usingDp = applyDspChain(currentSessionId, settings, type, resolvedProfile)
        }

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
            usingDynamicsProcessing = usingDp,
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

        // Priority: USB DAC -> Wired Headphones -> Bluetooth A2DP/BLE -> Car/HDMI/Line -> Built-in Speaker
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
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }?.let { d ->
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() }
                ?: if (isEn) "Bluetooth Audio" else "אוזניות Bluetooth"
            val lower = name.lowercase()
            val isCarOrSpeaker = lower.contains("car") || lower.contains("auto") ||
                lower.contains("jbl") || lower.contains("bose soundlink") ||
                lower.contains("speaker") || lower.contains("marshall") ||
                lower.contains("harman") || lower.contains("boom")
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

    private fun baseAcousticCurveDb(profile: AudioOutputProfileMode): FloatArray = when (profile) {
        // Compensates for Bluetooth compression roll-off -> deep punchy sub-bass, clear vocals, crisp air
        AudioOutputProfileMode.BLUETOOTH_RICH -> floatArrayOf(
            3.6f, 4.0f, 2.4f, 0.5f, -0.6f, 0.7f, 2.1f, 3.1f, 3.4f, 2.6f
        )
        // Warm natural Hi-Fi headphones curve with rich presence
        AudioOutputProfileMode.WIRED_HIFI -> floatArrayOf(
            2.4f, 2.8f, 1.6f, 0.3f, 0.0f, 0.5f, 1.5f, 2.2f, 2.4f, 1.8f
        )
        // Transparent audiophile warmth for external USB DACs
        AudioOutputProfileMode.USB_AUDIOPHILE -> floatArrayOf(
            1.2f, 1.5f, 0.8f, 0.0f, 0.0f, 0.2f, 0.8f, 1.1f, 1.3f, 0.9f
        )
        // Phone speaker: removes muddy sub-bass rattle, boosts punchy mid-bass & crisp vocals
        AudioOutputProfileMode.SPEAKER_BOOST -> floatArrayOf(
            -2.5f, 1.2f, 3.4f, 2.4f, 1.4f, 2.2f, 3.2f, 3.4f, 2.4f, 1.4f
        )
        // Car / external speaker: punchy rhythm & vocal projection over ambient noise
        AudioOutputProfileMode.CAR_DYNAMIC -> floatArrayOf(
            3.8f, 3.4f, 1.6f, -0.6f, 0.6f, 1.6f, 2.6f, 3.0f, 2.5f, 1.8f
        )
        AudioOutputProfileMode.STUDIO_FLAT, AudioOutputProfileMode.AUTO -> FloatArray(10) { 0f }
    }

    private fun buildCombined10BandGainsDb(
        settings: AppSettings,
        profile: AudioOutputProfileMode
    ): FloatArray {
        val base = if (settings.adaptiveAudioEnabled) baseAcousticCurveDb(profile) else FloatArray(10) { 0f }
        val bassTrim = ((settings.adaptiveBassDepth - 0.5f) * 6.0f).coerceIn(-3.0f, 3.5f)
        val clarityTrim = ((settings.adaptiveClarity - 0.5f) * 5.0f).coerceIn(-2.5f, 3.0f)

        val out = FloatArray(10)
        for (i in 0 until 10) {
            var g = base[i]
            if (settings.adaptiveAudioEnabled && profile != AudioOutputProfileMode.STUDIO_FLAT) {
                if (i <= 2) g += bassTrim * (if (profile == AudioOutputProfileMode.SPEAKER_BOOST && i == 0) 0.2f else 1f)
                if (i in 6..9) g += clarityTrim
            }
            if (settings.eqEnabled) {
                g += settings.eqBands.getOrElse(i) { 0 }.toFloat()
            }
            out[i] = g.coerceIn(-12f, 12f)
        }
        return out
    }

    private fun applyDspChain(
        sessionId: Int,
        settings: AppSettings,
        detectedType: DetectedAudioOutputType,
        profile: AudioOutputProfileMode
    ): Boolean {
        val gainsDb = buildCombined10BandGainsDb(settings, profile)
        val anyProcessingActive = (settings.adaptiveAudioEnabled && profile != AudioOutputProfileMode.STUDIO_FLAT) ||
            settings.eqEnabled ||
            settings.normalizeVolume

        // 1. Modern Mastering Pipeline (API 28+): DynamicsProcessing (10-band PreEQ + 3-band MBC + Safe Limiter)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = runCatching {
                if (dynamicsProcessing == null) {
                    val cfg = DynamicsProcessing.Config.Builder(
                        /* variant = */ DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        /* channelCount = */ 2,
                        /* preEqInUse = */ true,
                        /* preEqBandCount = */ 10,
                        /* mbcInUse = */ true,
                        /* mbcBandCount = */ 3,
                        /* postEqInUse = */ false,
                        /* postEqBandCount = */ 0,
                        /* limiterInUse = */ true
                    )
                        .setPreferredFrameDuration(10.0f)
                        .build()
                    dynamicsProcessing = DynamicsProcessing(0, sessionId, cfg)
                }

                val dp = dynamicsProcessing ?: return@runCatching false
                dp.enabled = anyProcessingActive

                if (anyProcessingActive) {
                    // 10-Band PreEQ combining device acoustic profile + user EQ
                    for (i in 0 until 10) {
                        dp.setPreEqBandAllChannelsTo(
                            i,
                            DynamicsProcessing.EqBand(true, bandCutoffsHz[i], gainsDb[i])
                        )
                    }

                    // 3-Band Multi-Band Compressor (adds warmth, punch & presence so audio is never flat)
                    val adaptiveOn = settings.adaptiveAudioEnabled && profile != AudioOutputProfileMode.STUDIO_FLAT
                    val bassPunch = if (adaptiveOn) (1.0f + settings.adaptiveBassDepth * 2.2f) else 0f
                    val midPresence = if (adaptiveOn && profile == AudioOutputProfileMode.SPEAKER_BOOST) 1.6f else if (adaptiveOn) 0.7f else 0f
                    val airGain = if (adaptiveOn) (0.6f + settings.adaptiveClarity * 1.8f) else 0f

                    dp.setMbcBandAllChannelsTo(
                        0,
                        DynamicsProcessing.MbcBand(
                            /* enabled = */ adaptiveOn,
                            /* cutoffFrequency = */ 220f,
                            /* attackTime = */ 12f,
                            /* releaseTime = */ 140f,
                            /* ratio = */ if (profile == AudioOutputProfileMode.SPEAKER_BOOST) 2.2f else 1.6f,
                            /* threshold = */ -22f,
                            /* kneeWidth = */ 6f,
                            /* noiseGateThreshold = */ -90f,
                            /* expanderRatio = */ 1.0f,
                            /* preGain = */ 0f,
                            /* postGain = */ if (profile == AudioOutputProfileMode.SPEAKER_BOOST) 0.4f else bassPunch
                        )
                    )
                    dp.setMbcBandAllChannelsTo(
                        1,
                        DynamicsProcessing.MbcBand(
                            /* enabled = */ adaptiveOn,
                            /* cutoffFrequency = */ 2800f,
                            /* attackTime = */ 10f,
                            /* releaseTime = */ 120f,
                            /* ratio = */ 1.4f,
                            /* threshold = */ -20f,
                            /* kneeWidth = */ 6f,
                            /* noiseGateThreshold = */ -90f,
                            /* expanderRatio = */ 1.0f,
                            /* preGain = */ 0f,
                            /* postGain = */ midPresence
                        )
                    )
                    dp.setMbcBandAllChannelsTo(
                        2,
                        DynamicsProcessing.MbcBand(
                            /* enabled = */ adaptiveOn,
                            /* cutoffFrequency = */ 18000f,
                            /* attackTime = */ 8f,
                            /* releaseTime = */ 100f,
                            /* ratio = */ 1.5f,
                            /* threshold = */ -22f,
                            /* kneeWidth = */ 6f,
                            /* noiseGateThreshold = */ -90f,
                            /* expanderRatio = */ 1.0f,
                            /* preGain = */ 0f,
                            /* postGain = */ airGain
                        )
                    )

                    // Safe Mastering Limiter + Normalization Gain (prevents clipping/distortion)
                    val normDb = if (settings.normalizeVolume) {
                        when (settings.normalizationLevel) {
                            NormalizationLevel.QUIET -> -1.0f
                            NormalizationLevel.NORMAL -> 1.8f
                            NormalizationLevel.LOUD -> 4.2f
                        }
                    } else 0f
                    val speakerHeadroomBoost = if (adaptiveOn && profile == AudioOutputProfileMode.SPEAKER_BOOST) 1.5f else 0f

                    dp.setLimiterAllChannelsTo(
                        DynamicsProcessing.Limiter(
                            /* inUse = */ true,
                            /* enabled = */ true,
                            /* linkGroup = */ 0,
                            /* attackTime = */ 2.0f,
                            /* releaseTime = */ 65.0f,
                            /* ratio = */ 8.0f,
                            /* threshold = */ -1.2f,
                            /* postGain = */ (normDb + speakerHeadroomBoost).coerceIn(-4f, 6f)
                        )
                    )
                }
                true
            }.getOrDefault(false)

            if (ok) {
                applySpatialVirtualizer(sessionId, settings, detectedType, profile)
                return true
            }
        }

        // 2. Clean Fallback Pipeline (API < 28 or OEMs blocking DynamicsProcessing)
        applyLegacyAudioEffects(sessionId, settings, detectedType, profile, gainsDb)
        return false
    }

    private fun applySpatialVirtualizer(
        sessionId: Int,
        settings: AppSettings,
        detectedType: DetectedAudioOutputType,
        profile: AudioOutputProfileMode
    ) {
        val isHeadphoneOutput = detectedType == DetectedAudioOutputType.BLUETOOTH_HEADPHONES ||
            detectedType == DetectedAudioOutputType.WIRED_HEADPHONES ||
            detectedType == DetectedAudioOutputType.USB_DAC

        val enableSpatial = settings.adaptiveAudioEnabled &&
            !settings.monoAudio &&
            profile != AudioOutputProfileMode.STUDIO_FLAT &&
            profile != AudioOutputProfileMode.SPEAKER_BOOST &&
            isHeadphoneOutput &&
            settings.adaptiveSpatialWidth > 0.05f

        runCatching {
            if (virtualizer == null && enableSpatial) {
                @Suppress("DEPRECATION")
                virtualizer = Virtualizer(0, sessionId)
            }
            virtualizer?.let { v ->
                v.enabled = enableSpatial
                if (enableSpatial && v.strengthSupported) {
                    val strength = (settings.adaptiveSpatialWidth.coerceIn(0f, 1f) * 650f).toInt().coerceIn(0, 650).toShort()
                    v.setStrength(strength)
                }
            }
        }
    }

    private fun applyLegacyAudioEffects(
        sessionId: Int,
        settings: AppSettings,
        detectedType: DetectedAudioOutputType,
        profile: AudioOutputProfileMode,
        gainsDb: FloatArray
    ) {
        val adaptiveOn = settings.adaptiveAudioEnabled && profile != AudioOutputProfileMode.STUDIO_FLAT

        runCatching {
            if (loudnessEnhancer == null) loudnessEnhancer = LoudnessEnhancer(sessionId)
            loudnessEnhancer?.apply {
                val extraSpeakerGain = if (adaptiveOn && profile == AudioOutputProfileMode.SPEAKER_BOOST) 200 else 0
                val normGain = if (settings.normalizeVolume) settings.normalizationLevel.gainMb else 0
                val totalGain = (normGain + extraSpeakerGain).coerceIn(0, 700)
                enabled = totalGain > 0
                setTargetGain(totalGain)
            }
        }

        runCatching {
            if (legacyEqualizer == null) legacyEqualizer = Equalizer(0, sessionId)
            legacyEqualizer?.apply {
                val eqActive = adaptiveOn || settings.eqEnabled
                enabled = eqActive
                if (eqActive) {
                    val bands = numberOfBands.toInt()
                    val minLvl = bandLevelRange[0].toInt()
                    val maxLvl = bandLevelRange[1].toInt()
                    for (b in 0 until bands) {
                        val mappedIdx = ((b * gainsDb.size) / bands.coerceAtLeast(1)).coerceIn(0, gainsDb.lastIndex)
                        val targetMb = (gainsDb[mappedIdx] * 100f).toInt().coerceIn(minLvl, maxLvl).toShort()
                        setBandLevel(b.toShort(), targetMb)
                    }
                }
            }
        }

        runCatching {
            val useBassBoost = adaptiveOn &&
                profile != AudioOutputProfileMode.SPEAKER_BOOST &&
                settings.adaptiveBassDepth > 0.1f
            if (legacyBassBoost == null && useBassBoost) {
                legacyBassBoost = BassBoost(0, sessionId)
            }
            legacyBassBoost?.let { bb ->
                bb.enabled = useBassBoost
                if (useBassBoost && bb.strengthSupported) {
                    val strength = (settings.adaptiveBassDepth.coerceIn(0f, 1f) * 520f).toInt().coerceIn(0, 520).toShort()
                    bb.setStrength(strength)
                }
            }
        }

        applySpatialVirtualizer(sessionId, settings, detectedType, profile)
    }

    private fun releaseEffectsOnly() {
        runCatching { dynamicsProcessing?.release() }; dynamicsProcessing = null
        runCatching { legacyEqualizer?.release() }; legacyEqualizer = null
        runCatching { legacyBassBoost?.release() }; legacyBassBoost = null
        runCatching { virtualizer?.release() }; virtualizer = null
        runCatching { loudnessEnhancer?.release() }; loudnessEnhancer = null
    }

    fun release() {
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        releaseEffectsOnly()
        currentSessionId = 0
    }
}
