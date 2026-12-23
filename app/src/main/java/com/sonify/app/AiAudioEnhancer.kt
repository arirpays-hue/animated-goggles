package com.sonify.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

enum class AiSoundEnhanceMode(val labelHe: String, val labelEn: String) {
    AUTO_GENRE("אוטומטי לפי שיר", "Auto Per-Track"),
    STUDIO_MASTER("מאסטרינג אולפני", "Studio Master"),
    VOCAL_STAGE("במה ושירה צלולה", "Vocal Stage"),
    DEEP_BASS("בס עמוק נקי", "Clean Deep Bass"),
    NIGHT_WARMTH("לילה חם ורך", "Warm Night");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class AiTrackSoundProfile(
    val trackId: String,
    val genreLabelHe: String,
    val genreLabelEn: String,
    val bandOffsetsDb: List<Int>, // 10 bands: 31,62,125,250,500,1k,2k,4k,8k,16k (clamped safe)
    val targetBassDepth: Float,
    val targetClarity: Float,
    val targetSpatialWidth: Float,
    val poweredByCloudAi: Boolean = false,
    val moodLabelHe: String = "",
    val moodLabelEn: String = "",
    val learnedFromArtist: Boolean = false,
    val isPodcastOrBook: Boolean = false
) {
    fun label(isEn: Boolean): String = if (isEn) genreLabelEn else genreLabelHe
    fun moodLabel(isEn: Boolean): String = if (isEn) moodLabelEn else moodLabelHe
}

/**
 * AI Music Enhancement & Anti-Distortion Mastering Engine.
 * Integrates:
 * - Instant zero-latency local mastering + optional Cloud AI refinement (strictly gated by AiQuotaSaverStore + Disk Cache!)
 * - Cover Art & Mood Vision profiling
 * - Per-Artist learned sound preferences
 * - Auto Voice/Music switching for podcasts & audiobooks
 * - De-Harshing (4kHz-8kHz), Low-Mid Mud Cut (250Hz), Drive/Noisy Boost, Spectral Focus & Dynamic Loudness Headroom
 */
object AiAudioEnhancerEngine {

    private const val MAX_CACHE_ENTRIES = 200
    private val profileCache = ConcurrentHashMap<String, AiTrackSoundProfile>()

    fun clearCache() = profileCache.clear()

    fun getCachedProfile(trackId: String): AiTrackSoundProfile? =
        profileCache[trackId] ?: profileCache.values.firstOrNull { it.trackId == trackId }

    private fun putCachedProfile(cacheKey: String, profile: AiTrackSoundProfile) {
        if (profileCache.size >= MAX_CACHE_ENTRIES) {
            profileCache.keys.take(40).forEach { profileCache.remove(it) }
        }
        profileCache[cacheKey] = profile
    }

    suspend fun resolveProfileForTrack(
        track: Track,
        mode: AiSoundEnhanceMode,
        settings: AppSettings,
        aiClient: AiApiClient,
        dynamicAccentHex: Long = 0xFF1DB954L,
        labSettings: AiSoundLabSettings = AiSoundLabStore.state.value,
        learnedPref: LearnedArtistSoundPref? = null,
        context: Context? = null
    ): AiTrackSoundProfile = withContext(Dispatchers.IO) {
        val effectiveMode = if (labSettings.perArtistLearningEnabled && learnedPref != null && !track.isPodcastOrAudiobook) {
            learnedPref.mode
        } else mode

        // Stable cache key per track + mode (never re-queries Cloud AI when cover color updates!)
        val cacheKey = "${track.id}_${effectiveMode.name}_${learnedPref?.artistKey ?: "none"}"
        profileCache[cacheKey]?.let { cached ->
            if (labSettings.coverMoodVisionEnabled && !track.isPodcastOrAudiobook) {
                val mood = CoverMoodAnalyzer.analyze(track, dynamicAccentHex)
                return@withContext cached.copy(moodLabelHe = mood.moodTagHe, moodLabelEn = mood.moodTagEn)
            }
            return@withContext cached
        }

        val localProfile = buildInstantLocalProfile(
            track = track,
            mode = effectiveMode,
            dynamicAccentHex = dynamicAccentHex,
            labSettings = labSettings,
            learnedPref = learnedPref
        )

        if (effectiveMode != AiSoundEnhanceMode.AUTO_GENRE ||
            settings.offlineMode ||
            track.isPodcastOrAudiobook ||
            !aiClient.hasValidConfig(settings)
        ) {
            putCachedProfile(cacheKey, localProfile)
            return@withContext localProfile
        }

        val moodResult = if (labSettings.coverMoodVisionEnabled) {
            CoverMoodAnalyzer.analyze(track, dynamicAccentHex)
        } else null

        // Check persistent disk cache first (zero API calls for previously profiled songs!)
        val diskKey = "ai_eq_${track.id}_${effectiveMode.name}"
        val diskJson = context?.let { AiQuotaSaverStore.readDiskCache(it, diskKey, maxAgeHours = 720L) }
        if (!diskJson.isNullOrBlank()) {
            parseCloudProfileJson(diskJson, track, localProfile, moodResult, learnedPref, labSettings)?.let { restored ->
                putCachedProfile(cacheKey, restored)
                return@withContext restored
            }
        }

        // Respect API Quota Saver (ON by default): skip background per-track Cloud AI calls & use instant local mastering!
        val allowCloudCall = if (context != null) {
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.BACKGROUND_OPTIONAL, AiQuotaFeature.AUTO_SOUND_EQ)
        } else {
            !AiQuotaSaverStore.state.value.enabled
        }
        if (!allowCloudCall) {
            putCachedProfile(cacheKey, localProfile)
            return@withContext localProfile
        }

        val cloudProfile = try {
            val moodLine = if (moodResult != null) {
                "Cover artwork & visual mood cue: ${moodResult.promptHintEn}."
            } else ""
            val prompt = """
                You are a mastering audio engineer. Recommend a subtle, distortion-free 10-band EQ curve
                for "${track.title}" by "${track.artist}" (bands: 31,62,125,250,500,1k,2k,4k,8k,16k Hz).
                $moodLine
                Keep EVERY band strictly between -3 and +4 (integers) to guarantee zero clipping.
                Return ONLY JSON:
                {"genreEn":"Electronic","genreHe":"אלקטרוני","bands":[2,3,1,0,-1,0,1,2,2,1],"bass":0.64,"clarity":0.66,"spatial":0.44}
            """.trimIndent()
            val (raw, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 220)
            if (context != null) AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
            if (raw.isNullOrBlank()) {
                null
            } else {
                val parsed = parseCloudProfileJson(raw, track, localProfile, moodResult, learnedPref, labSettings)
                if (parsed != null && context != null) {
                    AiQuotaSaverStore.writeDiskCache(context, diskKey, raw)
                }
                parsed
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }

        val chosen = cloudProfile ?: localProfile
        putCachedProfile(cacheKey, chosen)
        chosen
    }

    private fun parseCloudProfileJson(
        raw: String,
        track: Track,
        localProfile: AiTrackSoundProfile,
        moodResult: ArtworkMoodResult?,
        learnedPref: LearnedArtistSoundPref?,
        labSettings: AiSoundLabSettings
    ): AiTrackSoundProfile? = runCatching {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return@runCatching null
        val json = JSONObject(raw.substring(start, end + 1))
        val arr = json.optJSONArray("bands") ?: return@runCatching null
        if (arr.length() != 10) return@runCatching null
        val bands = List(10) { i -> arr.optInt(i, 0).coerceIn(-4, 4) }
        AiTrackSoundProfile(
            trackId = track.id,
            genreLabelHe = json.optString("genreHe", localProfile.genreLabelHe).ifBlank { localProfile.genreLabelHe },
            genreLabelEn = json.optString("genreEn", localProfile.genreLabelEn).ifBlank { localProfile.genreLabelEn },
            bandOffsetsDb = bands,
            targetBassDepth = json.optDouble("bass", localProfile.targetBassDepth.toDouble()).toFloat().coerceIn(0.25f, 0.78f),
            targetClarity = json.optDouble("clarity", localProfile.targetClarity.toDouble()).toFloat().coerceIn(0.30f, 0.80f),
            targetSpatialWidth = json.optDouble("spatial", localProfile.targetSpatialWidth.toDouble()).toFloat().coerceIn(0.15f, 0.65f),
            poweredByCloudAi = true,
            moodLabelHe = moodResult?.moodTagHe.orEmpty(),
            moodLabelEn = moodResult?.moodTagEn.orEmpty(),
            learnedFromArtist = learnedPref != null && labSettings.perArtistLearningEnabled,
            isPodcastOrBook = track.isPodcastOrAudiobook
        )
    }.getOrNull()

    fun buildInstantLocalProfile(
        track: Track,
        mode: AiSoundEnhanceMode,
        dynamicAccentHex: Long = 0xFF1DB954L,
        labSettings: AiSoundLabSettings = AiSoundLabStore.state.value,
        learnedPref: LearnedArtistSoundPref? = null
    ): AiTrackSoundProfile {
        if (track.isPodcastOrAudiobook && labSettings.autoVoiceMusicSwitchEnabled) {
            return AiTrackSoundProfile(
                trackId = track.id,
                genreLabelHe = "דיבור צלול (אוטומציה קולית)",
                genreLabelEn = "Voice Clarity (Auto Voice)",
                bandOffsetsDb = listOf(-3, -2, -1, 0, 1, 2, 3, 2, 0, -1),
                targetBassDepth = 0.26f,
                targetClarity = 0.80f,
                targetSpatialWidth = 0.12f,
                moodLabelHe = "דיבור ממוקד",
                moodLabelEn = "Spoken Word",
                isPodcastOrBook = true
            )
        }

        val effectiveMode = if (labSettings.perArtistLearningEnabled && learnedPref != null && !track.isPodcastOrAudiobook) {
            learnedPref.mode
        } else mode
        val usedLearned = labSettings.perArtistLearningEnabled && learnedPref != null && !track.isPodcastOrAudiobook

        val baseProfile = if (effectiveMode != AiSoundEnhanceMode.AUTO_GENRE) {
            when (effectiveMode) {
                AiSoundEnhanceMode.STUDIO_MASTER -> AiTrackSoundProfile(
                    track.id, "מאסטרינג אולפני", "Studio Master",
                    listOf(1, 2, 1, 0, 0, 1, 1, 2, 2, 1), 0.56f, 0.66f, 0.36f
                )
                AiSoundEnhanceMode.VOCAL_STAGE -> AiTrackSoundProfile(
                    track.id, "במה ושירה צלולה", "Vocal Stage",
                    listOf(0, 1, 0, 0, 1, 2, 3, 2, 2, 1), 0.46f, 0.76f, 0.44f
                )
                AiSoundEnhanceMode.DEEP_BASS -> AiTrackSoundProfile(
                    track.id, "בס עמוק נקי", "Clean Deep Bass",
                    listOf(3, 4, 2, 0, -1, 0, 1, 1, 2, 1), 0.74f, 0.58f, 0.38f
                )
                AiSoundEnhanceMode.NIGHT_WARMTH -> AiTrackSoundProfile(
                    track.id, "לילה חם ורך", "Warm Night",
                    listOf(2, 2, 1, 1, 0, 0, 0, -1, -1, -2), 0.58f, 0.48f, 0.30f
                )
                AiSoundEnhanceMode.AUTO_GENRE -> AiTrackSoundProfile(
                    track.id, "מאסטרינג אולפני", "Studio Master",
                    listOf(1, 2, 1, 0, 0, 1, 1, 2, 2, 1), 0.56f, 0.66f, 0.36f
                )
            }
        } else {
            val sig = "${track.title} ${track.artist} ${track.album}".lowercase()
            when {
                sig.contains("alan walker") || sig.contains("edm") || sig.contains("phonk") ||
                    sig.contains("electronic") || sig.contains("dance") || sig.contains("cyberpunk") ||
                    sig.contains("dubstep") || sig.contains("club") -> AiTrackSoundProfile(
                    track.id, "אלקטרוני ודאנס", "Electronic & EDM",
                    listOf(3, 3, 1, -1, -1, 0, 1, 2, 3, 2), 0.70f, 0.68f, 0.48f
                )
                sig.contains("eminem") || sig.contains("kendrick") || sig.contains("travis") ||
                    sig.contains("drake") || sig.contains("rap") || sig.contains("hip hop") ||
                    sig.contains("טונה") || sig.contains("רביד") -> AiTrackSoundProfile(
                    track.id, "היפ-הופ ובס מדויק", "Hip-Hop Punch",
                    listOf(3, 4, 2, 0, -1, 1, 2, 2, 1, 1), 0.72f, 0.66f, 0.34f
                )
                sig.contains("imagine dragons") || sig.contains("linkin park") || sig.contains("rock") ||
                    sig.contains("metal") || sig.contains("queen") || sig.contains("nirvana") ||
                    sig.contains("היהודים") || sig.contains("משינה") -> AiTrackSoundProfile(
                    track.id, "רוק דינמי", "Dynamic Rock",
                    listOf(2, 2, 1, 0, 1, 1, 2, 3, 2, 1), 0.62f, 0.70f, 0.42f
                )
                sig.contains("acoustic") || sig.contains("piano") || sig.contains("chill") ||
                    sig.contains("lofi") || sig.contains("עידן רייכל") || sig.contains("ישי ריבו") ||
                    sig.contains("billie eilish") || sig.contains("adele") -> AiTrackSoundProfile(
                    track.id, "אקוסטי ושירה חמה", "Warm Acoustic",
                    listOf(1, 1, 1, 1, 1, 2, 2, 2, 1, 1), 0.50f, 0.72f, 0.38f
                )
                sig.contains("עומר אדם") || sig.contains("עדן חסון") || sig.contains("אושר כהן") ||
                    sig.contains("אייל גולן") || sig.contains("פאר טסי") || sig.contains("נועה קירל") -> AiTrackSoundProfile(
                    track.id, "ישראלי ופופ מודרני", "Israeli Modern Pop",
                    listOf(2, 3, 1, 0, 0, 2, 2, 2, 2, 1), 0.64f, 0.70f, 0.40f
                )
                else -> AiTrackSoundProfile(
                    track.id, "מאסטרינג AI מאוזן", "Balanced AI Master",
                    listOf(2, 2, 1, 0, 0, 1, 2, 2, 2, 1), 0.60f, 0.66f, 0.38f
                )
            }
        }

        val mood = if (labSettings.coverMoodVisionEnabled && !track.isPodcastOrAudiobook) {
            CoverMoodAnalyzer.analyze(track, dynamicAccentHex)
        } else null

        val coloredBands = if (mood != null) {
            List(10) { i ->
                (baseProfile.bandOffsetsDb[i] + mood.bandNudgesDb.getOrElse(i) { 0 }).coerceIn(-4, 4)
            }
        } else baseProfile.bandOffsetsDb

        val coloredSpatial = if (mood != null) {
            (baseProfile.targetSpatialWidth + mood.spatialDelta).coerceIn(0.12f, 0.64f)
        } else baseProfile.targetSpatialWidth

        return baseProfile.copy(
            bandOffsetsDb = coloredBands,
            targetSpatialWidth = coloredSpatial,
            moodLabelHe = mood?.moodTagHe.orEmpty(),
            moodLabelEn = mood?.moodTagEn.orEmpty(),
            learnedFromArtist = usedLearned,
            isPodcastOrBook = track.isPodcastOrAudiobook
        )
    }

    /**
     * Merges user's base settings, AI track profile, AND all active AI Sound Lab acoustic stages
     * while enforcing strict anti-clipping headroom so Bluetooth & speakers stay crisp and non-raspy.
     */
    fun buildEffectiveAudioSettings(
        base: AppSettings,
        aiEnabled: Boolean,
        strength: Float,
        profile: AiTrackSoundProfile?,
        labSettings: AiSoundLabSettings = AiSoundLabStore.state.value,
        isPodcastOrBook: Boolean = profile?.isPodcastOrBook == true,
        learnedPref: LearnedArtistSoundPref? = null
    ): AppSettings {
        val effectiveFocus = if (labSettings.perArtistLearningEnabled && learnedPref != null) {
            learnedPref.spectralFocus
        } else labSettings.spectralFocusMode
        val effectiveDeHarshing = if (labSettings.perArtistLearningEnabled && learnedPref != null) {
            learnedPref.deHarshing
        } else labSettings.deHarshingEnabled
        val effectiveMudCut = if (labSettings.perArtistLearningEnabled && learnedPref != null) {
            learnedPref.mudCut
        } else labSettings.lowMidMudCutEnabled
        val effectiveStrength = if (labSettings.perArtistLearningEnabled && learnedPref != null) {
            learnedPref.strength
        } else strength

        val autoVoiceOverride = isPodcastOrBook && labSettings.autoVoiceMusicSwitchEnabled
        val explicitLabStage = labSettings.driveNoisyBoostEnabled ||
            effectiveFocus != SpectralFocusMode.BALANCED ||
            autoVoiceOverride
        // Respect pure Direct/Flat mode when user explicitly disabled AI Enhance, Manual EQ & Adaptive Audio!
        val allowCorrectiveStages = aiEnabled || base.eqEnabled || base.adaptiveAudioEnabled || explicitLabStage

        if (!allowCorrectiveStages) {
            return enforceAntiClippingSafety(base, labSettings)
        }

        val hasAnyLabStage = explicitLabStage || effectiveDeHarshing || effectiveMudCut
        if (!aiEnabled && !hasAnyLabStage && !labSettings.dynamicLoudnessMatchEnabled) {
            return enforceAntiClippingSafety(base, labSettings)
        }

        val scale = effectiveStrength.coerceIn(0.2f, 1.0f)
        val userBands = if (base.eqEnabled && base.eqBands.size == 10) base.eqBands else List(10) { 0 }
        val bands = IntArray(10) { i -> userBands[i] }

        var bass = base.adaptiveBassDepth
        var clarity = base.adaptiveClarity
        var spatial = base.adaptiveSpatialWidth

        if (aiEnabled && profile != null) {
            for (i in 0 until 10) {
                bands[i] += (profile.bandOffsetsDb.getOrElse(i) { 0 } * scale).roundToInt()
            }
            bass = (bass * (1f - scale * 0.55f) + profile.targetBassDepth * (scale * 0.55f))
            clarity = (clarity * (1f - scale * 0.55f) + profile.targetClarity * (scale * 0.55f))
            spatial = (spatial * (1f - scale * 0.5f) + profile.targetSpatialWidth * (scale * 0.5f))
        } else if (autoVoiceOverride) {
            val voiceCurve = listOf(-2, -2, -1, 0, 1, 2, 3, 2, 0, -1)
            for (i in 0 until 10) bands[i] += voiceCurve[i]
            bass = bass.coerceAtMost(0.32f)
            clarity = clarity.coerceAtLeast(0.74f)
            spatial = spatial.coerceAtMost(0.18f)
        }

        if (!autoVoiceOverride) {
            when (effectiveFocus) {
                SpectralFocusMode.VOCAL_EMPHASIS -> {
                    bands[1] -= 1
                    bands[4] += 1
                    bands[5] += 2
                    bands[6] += 2
                    bands[7] += 1
                    clarity += 0.10f
                    spatial -= 0.06f
                }
                SpectralFocusMode.INSTRUMENTAL_STAGE -> {
                    bands[0] += 1
                    bands[1] += 1
                    bands[5] -= 1
                    bands[6] -= 1
                    bands[8] += 2
                    bands[9] += 2
                    spatial += 0.14f
                }
                SpectralFocusMode.BALANCED -> Unit
            }
        }

        if (effectiveMudCut && !autoVoiceOverride && (bands[0] >= 1 || bands[1] >= 1 || bass >= 0.48f)) {
            bands[3] -= 2
            if (bands[2] > 1) bands[2] -= 1
        }

        if (effectiveDeHarshing) {
            val cut4k = (labSettings.deHarshingLevel * 2.4f).roundToInt().coerceIn(1, 3)
            val cut8k = (labSettings.deHarshingLevel * 2.0f).roundToInt().coerceIn(1, 2)
            bands[7] -= cut4k
            bands[8] -= cut8k
        }

        if (labSettings.driveNoisyBoostEnabled || base.carModeOptimized) {
            bands[1] += 1
            bands[4] += 1
            bands[5] += 2
            bands[6] += 2
            clarity += 0.08f
        }

        val clamped = bands.map { it.coerceIn(-8, 6) }
        val peakCeiling = if (labSettings.dynamicLoudnessMatchEnabled) 4 else 5
        val peak = clamped.maxOrNull() ?: 0
        val safeBands = if (peak > peakCeiling) {
            val trim = peak - peakCeiling
            clamped.map { (it - trim).coerceIn(-9, peakCeiling) }
        } else clamped

        val anyNonZeroBand = safeBands.any { it != 0 }
        return base.copy(
            eqEnabled = base.eqEnabled || anyNonZeroBand,
            eqBands = safeBands,
            adaptiveAudioEnabled = base.adaptiveAudioEnabled || aiEnabled || autoVoiceOverride,
            adaptiveBassDepth = bass.coerceIn(0.20f, 0.76f),
            adaptiveClarity = clarity.coerceIn(0.25f, 0.80f),
            adaptiveSpatialWidth = spatial.coerceIn(0.10f, 0.62f),
            normalizeVolume = base.normalizeVolume || labSettings.dynamicLoudnessMatchEnabled || labSettings.driveNoisyBoostEnabled || aiEnabled
        )
    }

    fun enforceAntiClippingSafety(
        base: AppSettings,
        labSettings: AiSoundLabSettings = AiSoundLabStore.state.value
    ): AppSettings {
        if (!base.eqEnabled && !base.adaptiveAudioEnabled && !labSettings.dynamicLoudnessMatchEnabled) return base
        val bands = if (base.eqBands.size == 10) base.eqBands else List(10) { 0 }
        val ceiling = if (labSettings.dynamicLoudnessMatchEnabled) 5 else 6
        val peak = bands.maxOrNull() ?: 0
        val safeBands = if (base.eqEnabled && peak > ceiling) {
            val trim = peak - ceiling
            bands.map { (it - trim).coerceIn(-12, ceiling) }
        } else bands
        return base.copy(
            eqBands = safeBands,
            adaptiveBassDepth = base.adaptiveBassDepth.coerceAtMost(0.80f),
            adaptiveClarity = base.adaptiveClarity.coerceAtMost(0.82f),
            normalizeVolume = base.normalizeVolume || labSettings.dynamicLoudnessMatchEnabled
        )
    }
}

@Composable
fun AiMusicEnhanceSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val activeProfile = state.activeAiSoundProfile
    val lab by AiSoundLabStore.state.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { AiSoundLabStore.ensureLoaded(context) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (state.aiMusicEnhanceEnabled) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = if (state.aiMusicEnhanceEnabled) SpotifyGreen else SpotifySubtle,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = str.t("שיפור מוזיקה ב-AI (AI Sound Master)", "AI Music Enhancement"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = str.t(
                                "מאסטרינג חי לכל שיר + הגנת צרידות והתאמת תדרים",
                                "Live per-track mastering + anti-clipping protection"
                            ),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Switch(
                    checked = state.aiMusicEnhanceEnabled,
                    onCheckedChange = { vm.setAiMusicEnhanceEnabled(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            if (state.aiMusicEnhanceEnabled) {
                Spacer(Modifier.height(12.dp))

                if (activeProfile != null) {
                    val badges = buildList {
                        add(activeProfile.label(isEn))
                        val mood = activeProfile.moodLabel(isEn)
                        if (mood.isNotBlank() && lab.coverMoodVisionEnabled) add(mood)
                        if (activeProfile.learnedFromArtist) add(str.t("פרופיל אמן שמור", "Saved Artist"))
                        add(if (activeProfile.poweredByCloudAi) "Cloud AI" else "DSP")
                    }.joinToString(" • ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintColor = lgAccent(), tintStrength = 0.22f, activeGlow = true)
                                else Modifier.clip(RoundedCornerShape(10.dp)).omniBeatGlassSafeBackground(Color(0xFF172D23))
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${str.t("פעיל עכשיו:", "Active:")} $badges",
                            color = SpotifyGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Text(
                    text = str.t("סגנון שיפור ה-AI:", "AI Enhancement Mode:"),
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AiSoundEnhanceMode.entries) { mode ->
                        val sel = state.aiMusicEnhanceMode == mode
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                )
                                .clickable { vm.setAiMusicEnhanceMode(mode) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = mode.label(isEn),
                                color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עוצמת שיפור ה-AI", "AI Enhance Strength"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${(state.aiMusicEnhanceStrength * 100).toInt()}%", color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = state.aiMusicEnhanceStrength,
                        onValueChange = { vm.setAiMusicEnhanceStrength(it) },
                        valueRange = 0.25f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = SpotifyGreen,
                            activeTrackColor = SpotifyGreen,
                            inactiveTrackColor = SpotifyCard
                        )
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shield, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = str.t(
                            "מגביל Headroom מובנה פעיל — מונע צרידות ודיסטורשן באוזניות Bluetooth",
                            "Built-in headroom limiter active — prevents raspy distortion on Bluetooth"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
