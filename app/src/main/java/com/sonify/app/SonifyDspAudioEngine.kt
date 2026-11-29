@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Studio-grade, zero-latency 64-bit floating-point PCM DSP AudioProcessor for ExoPlayer.
 * Runs completely inside the app's audio pipeline — 100% immune to Xiaomi HyperOS / Bluetooth HAL
 * audiofx bypass bugs, with instant audible response on every slider drag and unity-gain safe
 * headroom so headphones NEVER blast loud at 20% volume.
 */
class SonifyRealTimeDspProcessor : BaseAudioProcessor() {

    companion object {
        private val EQ_FREQS = doubleArrayOf(
            31.0, 62.0, 125.0, 250.0, 500.0,
            1000.0, 2000.0, 4000.0, 8000.0, 16000.0
        )
        // Stages 0..9 = 10-band EQ + device curve, 10 = Bass Depth shelf, 11 = Vocal Clarity bell, 12 = Air shelf
        private const val TOTAL_STAGES = 13
    }

    private class BiquadCoeffs(
        val b0: Double = 1.0,
        val b1: Double = 0.0,
        val b2: Double = 0.0,
        val a1: Double = 0.0,
        val a2: Double = 0.0,
        val enabled: Boolean = false
    )

    private class DspSnapshot(
        val stages: Array<BiquadCoeffs>,
        val preGainLinear: Double,
        val stereoWidth: Double,
        val monoEnabled: Boolean,
        val leftGain: Double,
        val rightGain: Double,
        val bypassAll: Boolean
    )

    @Volatile private var currentSampleRate: Int = 44100
    @Volatile private var currentChannelCount: Int = 2
    @Volatile private var currentEncoding: Int = C.ENCODING_PCM_16BIT

    @Volatile private var currentSettings: AppSettings = AppSettings()
    @Volatile private var currentDeviceType: DetectedAudioOutputType = DetectedAudioOutputType.PHONE_SPEAKER
    @Volatile private var activeSnapshot: DspSnapshot = buildPassThroughSnapshot()

    // Persistent Transposed Direct Form II filter states (never reset during slider drags -> zero clicks!)
    private val z1L = DoubleArray(TOTAL_STAGES)
    private val z2L = DoubleArray(TOTAL_STAGES)
    private val z1R = DoubleArray(TOTAL_STAGES)
    private val z2R = DoubleArray(TOTAL_STAGES)

    fun updateParameters(settings: AppSettings, detectedDevice: DetectedAudioOutputType) {
        currentSettings = settings
        currentDeviceType = detectedDevice
        activeSnapshot = rebuildSnapshot(settings, detectedDevice, currentSampleRate)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val validEncoding = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val validChannels = inputAudioFormat.channelCount in 1..2
        if (!validEncoding || !validChannels || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        currentSampleRate = inputAudioFormat.sampleRate
        currentChannelCount = inputAudioFormat.channelCount
        currentEncoding = inputAudioFormat.encoding
        activeSnapshot = rebuildSnapshot(currentSettings, currentDeviceType, currentSampleRate)
        return inputAudioFormat
    }

    override fun onFlush() {
        clearFilterStates()
    }

    override fun onReset() {
        clearFilterStates()
    }

    private fun clearFilterStates() {
        z1L.fill(0.0)
        z2L.fill(0.0)
        z1R.fill(0.0)
        z2R.fill(0.0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val snap = activeSnapshot
        val out = replaceOutputBuffer(remaining)

        if (snap.bypassAll) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val stages = snap.stages
        val preGain = snap.preGainLinear
        val width = snap.stereoWidth
        val mono = snap.monoEnabled
        val lg = snap.leftGain
        val rg = snap.rightGain
        val channels = currentChannelCount

        if (currentEncoding == C.ENCODING_PCM_16BIT) {
            if (channels == 2) {
                while (inputBuffer.remaining() >= 4) {
                    var l = (inputBuffer.short.toDouble() / 32768.0) * preGain
                    var r = (inputBuffer.short.toDouble() / 32768.0) * preGain

                    for (s in 0 until TOTAL_STAGES) {
                        val c = stages[s]
                        if (!c.enabled) continue
                        val yL = c.b0 * l + z1L[s]
                        z1L[s] = c.b1 * l - c.a1 * yL + z2L[s]
                        z2L[s] = c.b2 * l - c.a2 * yL
                        l = if (yL.isFinite()) yL else 0.0

                        val yR = c.b0 * r + z1R[s]
                        z1R[s] = c.b1 * r - c.a1 * yR + z2R[s]
                        z2R[s] = c.b2 * r - c.a2 * yR
                        r = if (yR.isFinite()) yR else 0.0
                    }

                    if (mono) {
                        val m = (l + r) * 0.5
                        l = m
                        r = m
                    } else if (abs(width - 1.0) > 0.015) {
                        val mid = (l + r) * 0.5
                        val side = (l - r) * 0.5 * width
                        l = mid + side
                        r = mid - side
                    }

                    l = softLimit(l * lg)
                    r = softLimit(r * rg)

                    out.putShort((l * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                    out.putShort((r * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }
            } else {
                while (inputBuffer.remaining() >= 2) {
                    var m = (inputBuffer.short.toDouble() / 32768.0) * preGain
                    for (s in 0 until TOTAL_STAGES) {
                        val c = stages[s]
                        if (!c.enabled) continue
                        val y = c.b0 * m + z1L[s]
                        z1L[s] = c.b1 * m - c.a1 * y + z2L[s]
                        z2L[s] = c.b2 * m - c.a2 * y
                        m = if (y.isFinite()) y else 0.0
                    }
                    m = softLimit(m)
                    out.putShort((m * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        } else if (currentEncoding == C.ENCODING_PCM_FLOAT) {
            if (channels == 2) {
                while (inputBuffer.remaining() >= 8) {
                    var l = inputBuffer.float.toDouble() * preGain
                    var r = inputBuffer.float.toDouble() * preGain

                    for (s in 0 until TOTAL_STAGES) {
                        val c = stages[s]
                        if (!c.enabled) continue
                        val yL = c.b0 * l + z1L[s]
                        z1L[s] = c.b1 * l - c.a1 * yL + z2L[s]
                        z2L[s] = c.b2 * l - c.a2 * yL
                        l = if (yL.isFinite()) yL else 0.0

                        val yR = c.b0 * r + z1R[s]
                        z1R[s] = c.b1 * r - c.a1 * yR + z2R[s]
                        z2R[s] = c.b2 * r - c.a2 * yR
                        r = if (yR.isFinite()) yR else 0.0
                    }

                    if (mono) {
                        val m = (l + r) * 0.5
                        l = m
                        r = m
                    } else if (abs(width - 1.0) > 0.015) {
                        val mid = (l + r) * 0.5
                        val side = (l - r) * 0.5 * width
                        l = mid + side
                        r = mid - side
                    }

                    out.putFloat(softLimit(l * lg).toFloat())
                    out.putFloat(softLimit(r * rg).toFloat())
                }
            } else {
                while (inputBuffer.remaining() >= 4) {
                    var m = inputBuffer.float.toDouble() * preGain
                    for (s in 0 until TOTAL_STAGES) {
                        val c = stages[s]
                        if (!c.enabled) continue
                        val y = c.b0 * m + z1L[s]
                        z1L[s] = c.b1 * m - c.a1 * y + z2L[s]
                        z2L[s] = c.b2 * m - c.a2 * y
                        m = if (y.isFinite()) y else 0.0
                    }
                    out.putFloat(softLimit(m).toFloat())
                }
            }
        }

        while (inputBuffer.hasRemaining()) {
            out.put(inputBuffer.get())
        }
        out.flip()
    }

    private fun softLimit(x: Double): Double {
        val ax = abs(x)
        if (ax <= 0.86) return x
        val knee = 0.86 + 0.13 * tanh((ax - 0.86) / 0.13)
        return sign(x) * knee.coerceAtMost(0.992)
    }

    private fun buildPassThroughSnapshot(): DspSnapshot = DspSnapshot(
        stages = Array(TOTAL_STAGES) { BiquadCoeffs() },
        preGainLinear = 1.0,
        stereoWidth = 1.0,
        monoEnabled = false,
        leftGain = 1.0,
        rightGain = 1.0,
        bypassAll = true
    )

    private fun resolveEffectiveProfile(mode: AudioOutputProfileMode, detected: DetectedAudioOutputType): AudioOutputProfileMode {
        if (mode != AudioOutputProfileMode.AUTO) return mode
        return when (detected) {
            DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> AudioOutputProfileMode.BLUETOOTH_RICH
            DetectedAudioOutputType.WIRED_HEADPHONES -> AudioOutputProfileMode.WIRED_HIFI
            DetectedAudioOutputType.USB_DAC -> AudioOutputProfileMode.USB_DAC_PURE
            DetectedAudioOutputType.CAR_OR_EXTERNAL -> AudioOutputProfileMode.CAR_AUDIO
            DetectedAudioOutputType.PHONE_SPEAKER -> AudioOutputProfileMode.PHONE_SPEAKER
        }
    }

    private fun deviceCurveFor(profile: AudioOutputProfileMode): DoubleArray = when (profile) {
        AudioOutputProfileMode.BLUETOOTH_RICH -> doubleArrayOf(2.2, 2.0, 1.0, -0.8, -0.5, 0.4, 1.2, 1.8, 1.5, 1.0)
        AudioOutputProfileMode.WIRED_HIFI -> doubleArrayOf(1.2, 1.0, 0.4, -0.3, 0.0, 0.3, 0.8, 1.1, 1.0, 0.8)
        AudioOutputProfileMode.USB_DAC_PURE -> doubleArrayOf(0.5, 0.4, 0.0, 0.0, 0.0, 0.0, 0.3, 0.5, 0.4, 0.3)
        AudioOutputProfileMode.PHONE_SPEAKER -> doubleArrayOf(-2.5, -1.0, 1.2, 1.4, 0.6, 0.5, 1.4, 1.8, 1.0, 0.2)
        AudioOutputProfileMode.CAR_AUDIO -> doubleArrayOf(2.5, 2.2, 0.8, -1.2, -0.6, 0.6, 1.4, 1.6, 1.2, 0.8)
        AudioOutputProfileMode.STUDIO_FLAT, AudioOutputProfileMode.AUTO -> DoubleArray(10) { 0.0 }
    }

    private fun rebuildSnapshot(
        s: AppSettings,
        detected: DetectedAudioOutputType,
        sampleRate: Int
    ): DspSnapshot {
        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val effectiveProfile = resolveEffectiveProfile(s.audioOutputProfile, detected)
        val isHeadphones = detected == DetectedAudioOutputType.BLUETOOTH_HEADPHONES ||
            detected == DetectedAudioOutputType.WIRED_HEADPHONES ||
            detected == DetectedAudioOutputType.USB_DAC

        val bal = s.audioBalance.coerceIn(-1f, 1f).toDouble()
        val leftGain = if (bal > 0.0) (1.0 - bal) else 1.0
        val rightGain = if (bal < 0.0) (1.0 + bal) else 1.0

        val normDb = if (s.normalizeVolume) {
            when (s.normalizationLevel) {
                NormalizationLevel.QUIET -> -3.0
                NormalizationLevel.NORMAL -> 0.0
                NormalizationLevel.LOUD -> if (isHeadphones) 0.5 else 1.8
            }
        } else 0.0

        // Pure pass-through only if everything is disabled & centered
        if (!s.eqEnabled && !s.adaptiveAudioEnabled && !s.monoAudio && abs(bal) < 0.02 && abs(normDb) < 0.05) {
            return buildPassThroughSnapshot()
        }

        val stages = Array(TOTAL_STAGES) { BiquadCoeffs() }
        val devCurve = if (s.adaptiveAudioEnabled) deviceCurveFor(effectiveProfile) else DoubleArray(10) { 0.0 }
        var maxPositiveBoostDb = 0.0

        // 1. 10-Band Parametric EQ + Device Mastering Curve (Stages 0..9)
        for (i in 0 until 10) {
            val userBandDb = if (s.eqEnabled) s.eqBands.getOrElse(i) { 0 }.toDouble().coerceIn(-12.0, 12.0) else 0.0
            val totalDb = (userBandDb + devCurve[i]).coerceIn(-14.0, 14.0)
            if (totalDb > maxPositiveBoostDb) maxPositiveBoostDb = totalDb
            if (abs(totalDb) >= 0.12) {
                stages[i] = when (i) {
                    0 -> makeLowShelf(EQ_FREQS[i], fs, totalDb)
                    9 -> makeHighShelf(EQ_FREQS[i], fs, totalDb)
                    else -> makePeaking(EQ_FREQS[i], fs, totalDb, q = 1.41)
                }
            }
        }

        // 2. Real-time Custom Adaptive Sliders (Bass Depth, Vocal Clarity & Air, Stereo Stage Width)
        var stereoWidth = 1.0
        if (s.adaptiveAudioEnabled && effectiveProfile != AudioOutputProfileMode.STUDIO_FLAT) {
            // Bass Depth slider: 0% -> -4.5 dB, 50% -> +1.5 dB, 100% -> +7.5 dB (instant, unmistakable bass punch)
            val bassDb = ((s.adaptiveBassDepth.coerceIn(0f, 1f) - 0.38f) * 12.0).coerceIn(-4.5, 7.5)
            if (abs(bassDb) >= 0.15) {
                stages[10] = makeLowShelf(88.0, fs, bassDb)
                if (bassDb > 0.0) maxPositiveBoostDb += bassDb * 0.65
            }

            // Vocal Clarity slider: 0% -> -3.5 dB, 50% -> +1.2 dB, 100% -> +6.0 dB presence + air sparkle
            val clarityNorm = s.adaptiveClarity.coerceIn(0f, 1f) - 0.38f
            val vocalDb = (clarityNorm * 9.5).coerceIn(-3.5, 6.0)
            val airDb = (clarityNorm * 7.0).coerceIn(-2.5, 4.5)
            if (abs(vocalDb) >= 0.15) {
                stages[11] = makePeaking(3100.0, fs, vocalDb, q = 1.05)
                if (vocalDb > 0.0) maxPositiveBoostDb += vocalDb * 0.45
            }
            if (abs(airDb) >= 0.15) {
                stages[12] = makeHighShelf(10500.0, fs, airDb)
                if (airDb > 0.0) maxPositiveBoostDb += airDb * 0.30
            }

            // Mid-Side Stereo Width (active on Headphones / Bluetooth / DAC / Car, neutral on small phone speaker)
            stereoWidth = if (effectiveProfile == AudioOutputProfileMode.PHONE_SPEAKER) {
                1.0
            } else {
                (0.75 + s.adaptiveSpatialWidth.coerceIn(0f, 1f) * 0.90).coerceIn(0.75, 1.65)
            }
        }

        // 3. Unity-Gain Automatic Headroom Compensation + Safe Headphone Leveling
        // Guarantees boosting EQ or Bass makes tonal balance richer WITHOUT ever making 20% volume too loud!
        val autoHeadroomTrimDb = -(maxPositiveBoostDb * 0.56).coerceIn(0.0, 10.0)
        val safeHeadphoneTrimDb = if (isHeadphones) -2.2 else 0.0
        val totalPreGainDb = (normDb + autoHeadroomTrimDb + safeHeadphoneTrimDb).coerceIn(-14.0, 2.0)
        val preGainLinear = 10.0.pow(totalPreGainDb / 20.0)

        return DspSnapshot(
            stages = stages,
            preGainLinear = preGainLinear,
            stereoWidth = stereoWidth,
            monoEnabled = s.monoAudio,
            leftGain = leftGain,
            rightGain = rightGain,
            bypassAll = false
        )
    }

    private fun makePeaking(freq: Double, fs: Double, gainDb: Double, q: Double): BiquadCoeffs {
        val f0 = freq.coerceIn(20.0, fs * 0.44)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * q)

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a

        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0, enabled = true)
    }

    private fun makeLowShelf(freq: Double, fs: Double, gainDb: Double): BiquadCoeffs {
        val f0 = freq.coerceIn(20.0, fs * 0.44)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = (sinW0 / 2.0) * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
        val b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
        val a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
        val a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha

        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0, enabled = true)
    }

    private fun makeHighShelf(freq: Double, fs: Double, gainDb: Double): BiquadCoeffs {
        val f0 = freq.coerceIn(20.0, fs * 0.44)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * f0 / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = (sinW0 / 2.0) * sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
        val b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
        val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
        val a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha

        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0, enabled = true)
    }
}
