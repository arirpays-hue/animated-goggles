package com.sonify.app

import android.content.Context
import android.graphics.Color as AndroidColor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class SpectralFocusMode(val labelHe: String, val labelEn: String) {
    BALANCED("מאוזן", "Balanced"),
    VOCAL_EMPHASIS("הבלטת שירה", "Vocal Focus"),
    INSTRUMENTAL_STAGE("הבלטת כלים ובמה", "Instruments & Stage");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class LearnedArtistSoundPref(
    val artistKey: String,
    val displayArtist: String,
    val mode: AiSoundEnhanceMode,
    val strength: Float,
    val spectralFocus: SpectralFocusMode,
    val deHarshing: Boolean,
    val mudCut: Boolean,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ArtworkMoodResult(
    val moodTagHe: String,
    val moodTagEn: String,
    val promptHintEn: String,
    val bandNudgesDb: List<Int>, // 10-band subtle coloration (-2..+2 dB)
    val spatialDelta: Float
) {
    fun label(isEn: Boolean): String = if (isEn) moodTagEn else moodTagHe
}

data class AiSoundLabSettings(
    // 1. Cover / Mood Vision Profiling
    val coverMoodVisionEnabled: Boolean = true,
    // 2. Dynamic Loudness & Headroom Matching
    val dynamicLoudnessMatchEnabled: Boolean = true,
    // 3. De-Harshing / Sibilance Control (4kHz–8kHz)
    val deHarshingEnabled: Boolean = true,
    val deHarshingLevel: Float = 0.55f, // 0.2..1.0
    // 4. Low-Mid Mud Cut (125Hz–250Hz)
    val lowMidMudCutEnabled: Boolean = true,
    // 5. Drive / Noisy Environment Dynamics Boost
    val driveNoisyBoostEnabled: Boolean = false,
    // 6. Vocal / Instrumental Spectral Emphasis
    val spectralFocusMode: SpectralFocusMode = SpectralFocusMode.BALANCED,
    // 7. Cleanest Dedicated Audio Stream Priority (pure audio/mp4 or audio/webm over muxed)
    val cleanestAudioStreamPriority: Boolean = true,
    // 8. Per-Artist Learned Sound Profiles
    val perArtistLearningEnabled: Boolean = true,
    val learnedArtistProfiles: Map<String, LearnedArtistSoundPref> = emptyMap(),
    // 9. Smart Auto Voice/Music Switch (Podcasts & Audiobooks -> Voice Clarity automatically)
    val autoVoiceMusicSwitchEnabled: Boolean = true,
    // 10. Official Music Video API Lookup Toggles
    val aiOfficialClipApiEnabled: Boolean = true,
    val itunesMusicVideoApiEnabled: Boolean = true
)

/**
 * Real-time Artwork Color Palette & Mood Analyzer.
 * Reads the dominant artwork accent color (HSV) and track context to infer acoustic mood
 * without adding extra image downloads or slowing down audio playback.
 */
object CoverMoodAnalyzer {

    fun analyze(track: Track, dynamicAccentHex: Long): ArtworkMoodResult {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(dynamicAccentHex.toInt(), hsv)
        val hue = hsv[0]         // 0..360
        val sat = hsv[1]         // 0..1
        val brightness = hsv[2]  // 0..1

        val sig = "${track.title} ${track.artist} ${track.album}".lowercase()

        return when {
            track.isPodcastOrAudiobook -> ArtworkMoodResult(
                moodTagHe = "דיבור ממוקד",
                moodTagEn = "Spoken Word",
                promptHintEn = "spoken word podcast/audiobook, crisp speech clarity",
                bandNudgesDb = listOf(-2, -1, 0, 0, 1, 2, 2, 1, 0, -1),
                spatialDelta = -0.15f
            )
            // Dark cinematic / intense palettes (Arcane, Cyberpunk, Darkside, Phonk, low brightness or deep blue/violet)
            (brightness < 0.26f && sat > 0.25f) || sig.contains("arcane") || sig.contains("cyberpunk") ||
                sig.contains("dark") || sig.contains("enemy") || sig.contains("night") -> ArtworkMoodResult(
                moodTagHe = "אפל וקולנועי",
                moodTagEn = "Dark Cinematic",
                promptHintEn = "dark cinematic artwork mood, deep sub-bass and wide atmospheric stage",
                bandNudgesDb = listOf(2, 2, 0, -1, 0, 0, 1, 1, 1, 1),
                spatialDelta = 0.08f
            )
            // Warm fiery / energetic reds & oranges (high energy, hip-hop, rock, workout)
            (hue < 45f || hue >= 330f) && sat >= 0.45f -> ArtworkMoodResult(
                moodTagHe = "אנרגטי וחם",
                moodTagEn = "High-Energy Warm",
                promptHintEn = "vibrant red/orange energetic cover art, punchy low end and forward energy",
                bandNudgesDb = listOf(1, 2, 1, 0, 0, 1, 1, 1, 1, 0),
                spatialDelta = 0.04f
            )
            // Neon cyan / magenta / electric purple (EDM, synthwave, dance)
            hue in 175f..325f && sat >= 0.48f -> ArtworkMoodResult(
                moodTagHe = "אלקטרוני ומרווח",
                moodTagEn = "Electric & Spatial",
                promptHintEn = "neon electric artwork palette, airy highs and wide stereo depth",
                bandNudgesDb = listOf(2, 1, 0, -1, 0, 0, 1, 2, 2, 1),
                spatialDelta = 0.10f
            )
            // Soft earthy / muted / monochrome covers (acoustic, indie, ballads)
            sat < 0.24f || hue in 45f..165f -> ArtworkMoodResult(
                moodTagHe = "טבעי ואינטימי",
                moodTagEn = "Warm Intimate",
                promptHintEn = "warm acoustic/intimate palette, natural midrange and smooth vocals",
                bandNudgesDb = listOf(0, 1, 1, 0, 1, 1, 1, 0, 0, 0),
                spatialDelta = 0.02f
            )
            else -> ArtworkMoodResult(
                moodTagHe = "מאוזן ודינמי",
                moodTagEn = "Balanced Dynamic",
                promptHintEn = "balanced modern studio production",
                bandNudgesDb = List(10) { 0 },
                spatialDelta = 0.0f
            )
        }
    }
}

/**
 * Persistent store for all AI Sound Lab settings & per-artist learned profiles.
 */
object AiSoundLabStore {
    private const val PREF_NAME = "sonify_ai_sound_lab_v1"

    private val _state = MutableStateFlow(AiSoundLabSettings())
    val state: StateFlow<AiSoundLabSettings> = _state.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): AiSoundLabSettings {
        if (loaded) return _state.value
        synchronized(this) {
            if (loaded) return _state.value
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val focus = runCatching {
                SpectralFocusMode.valueOf(prefs.getString("spectral_focus", SpectralFocusMode.BALANCED.name) ?: SpectralFocusMode.BALANCED.name)
            }.getOrDefault(SpectralFocusMode.BALANCED)

            val parsed = AiSoundLabSettings(
                coverMoodVisionEnabled = prefs.getBoolean("cover_mood_vision", true),
                dynamicLoudnessMatchEnabled = prefs.getBoolean("dynamic_loudness", true),
                deHarshingEnabled = prefs.getBoolean("de_harshing", true),
                deHarshingLevel = prefs.getFloat("de_harshing_level", 0.55f).coerceIn(0.2f, 1.0f),
                lowMidMudCutEnabled = prefs.getBoolean("low_mid_mud_cut", true),
                driveNoisyBoostEnabled = prefs.getBoolean("drive_noisy_boost", false),
                spectralFocusMode = focus,
                cleanestAudioStreamPriority = prefs.getBoolean("cleanest_stream_priority", true),
                perArtistLearningEnabled = prefs.getBoolean("per_artist_learning", true),
                learnedArtistProfiles = decodeLearnedProfiles(prefs.getString("learned_artists_json", "{}") ?: "{}"),
                autoVoiceMusicSwitchEnabled = prefs.getBoolean("auto_voice_music", true),
                aiOfficialClipApiEnabled = prefs.getBoolean("ai_official_clip_api", true),
                itunesMusicVideoApiEnabled = prefs.getBoolean("itunes_mv_api", true)
            )
            _state.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (AiSoundLabSettings) -> AiSoundLabSettings): AiSoundLabSettings {
        synchronized(this) {
            val current = ensureLoaded(context)
            val updated = transform(current)
            _state.value = updated
            persist(context, updated)
            return updated
        }
    }

    fun normalizeArtistKey(rawArtist: String): String =
        rawArtist.lowercase()
            .replace(" - topic", "")
            .replace("vevo", "")
            .replace(Regex("[^a-z0-9\\u0590-\\u05FF\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun saveArtistPreference(
        context: Context,
        artistName: String,
        mode: AiSoundEnhanceMode,
        strength: Float
    ): AiSoundLabSettings {
        val key = normalizeArtistKey(artistName)
        if (key.length < 2) return ensureLoaded(context)
        return update(context) { cur ->
            val pref = LearnedArtistSoundPref(
                artistKey = key,
                displayArtist = artistName.trim(),
                mode = mode,
                strength = strength.coerceIn(0.25f, 1.0f),
                spectralFocus = cur.spectralFocusMode,
                deHarshing = cur.deHarshingEnabled,
                mudCut = cur.lowMidMudCutEnabled,
                updatedAtMs = System.currentTimeMillis()
            )
            val nextMap = LinkedHashMap(cur.learnedArtistProfiles).apply {
                put(key, pref)
                while (size > 40) {
                    val oldest = entries.minByOrNull { it.value.updatedAtMs }?.key ?: break
                    remove(oldest)
                }
            }
            cur.copy(learnedArtistProfiles = nextMap)
        }
    }

    fun findLearnedForArtist(context: Context, artistName: String): LearnedArtistSoundPref? {
        val st = ensureLoaded(context)
        if (!st.perArtistLearningEnabled) return null
        val key = normalizeArtistKey(artistName)
        if (key.length < 2) return null
        st.learnedArtistProfiles[key]?.let { return it }
        // Whole-word token match (prevents short artist names like "Sia" or "Ed" from hijacking unrelated artists!)
        val keyTokens = key.split(" ").filter { it.isNotBlank() }.toSet()
        return st.learnedArtistProfiles.entries.firstOrNull { (k, _) ->
            val kTokens = k.split(" ").filter { it.isNotBlank() }.toSet()
            kTokens.isNotEmpty() && keyTokens.isNotEmpty() &&
                (keyTokens.containsAll(kTokens) || kTokens.containsAll(keyTokens))
        }?.value
    }

    fun removeLearnedArtist(context: Context, artistKey: String): AiSoundLabSettings =
        update(context) { cur ->
            cur.copy(learnedArtistProfiles = cur.learnedArtistProfiles - artistKey)
        }

    fun clearAllLearnedArtists(context: Context): AiSoundLabSettings =
        update(context) { cur ->
            cur.copy(learnedArtistProfiles = emptyMap())
        }

    private fun persist(context: Context, s: AiSoundLabSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("cover_mood_vision", s.coverMoodVisionEnabled)
            .putBoolean("dynamic_loudness", s.dynamicLoudnessMatchEnabled)
            .putBoolean("de_harshing", s.deHarshingEnabled)
            .putFloat("de_harshing_level", s.deHarshingLevel)
            .putBoolean("low_mid_mud_cut", s.lowMidMudCutEnabled)
            .putBoolean("drive_noisy_boost", s.driveNoisyBoostEnabled)
            .putString("spectral_focus", s.spectralFocusMode.name)
            .putBoolean("cleanest_stream_priority", s.cleanestAudioStreamPriority)
            .putBoolean("per_artist_learning", s.perArtistLearningEnabled)
            .putString("learned_artists_json", encodeLearnedProfiles(s.learnedArtistProfiles))
            .putBoolean("auto_voice_music", s.autoVoiceMusicSwitchEnabled)
            .putBoolean("ai_official_clip_api", s.aiOfficialClipApiEnabled)
            .putBoolean("itunes_mv_api", s.itunesMusicVideoApiEnabled)
            .apply()
    }

    private fun encodeLearnedProfiles(map: Map<String, LearnedArtistSoundPref>): String {
        val root = JSONObject()
        map.forEach { (k, v) ->
            root.put(k, JSONObject().apply {
                put("disp", v.displayArtist)
                put("mode", v.mode.name)
                put("str", v.strength.toDouble())
                put("foc", v.spectralFocus.name)
                put("dh", v.deHarshing)
                put("mc", v.mudCut)
                put("ts", v.updatedAtMs)
            })
        }
        return root.toString()
    }

    private fun decodeLearnedProfiles(raw: String): Map<String, LearnedArtistSoundPref> = runCatching {
        val root = JSONObject(raw)
        val out = LinkedHashMap<String, LearnedArtistSoundPref>()
        root.keys().forEach { k ->
            val o = root.optJSONObject(k) ?: return@forEach
            val mode = runCatching { AiSoundEnhanceMode.valueOf(o.optString("mode")) }
                .getOrDefault(AiSoundEnhanceMode.AUTO_GENRE)
            val foc = runCatching { SpectralFocusMode.valueOf(o.optString("foc")) }
                .getOrDefault(SpectralFocusMode.BALANCED)
            out[k] = LearnedArtistSoundPref(
                artistKey = k,
                displayArtist = o.optString("disp", k),
                mode = mode,
                strength = o.optDouble("str", 0.65).toFloat().coerceIn(0.25f, 1.0f),
                spectralFocus = foc,
                deHarshing = o.optBoolean("dh", true),
                mudCut = o.optBoolean("mc", true),
                updatedAtMs = o.optLong("ts", System.currentTimeMillis())
            )
        }
        out
    }.getOrDefault(emptyMap())
}
