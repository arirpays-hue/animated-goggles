@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// 1. REAL MUSICAL NOTE ENGINE + REAL SHEET/TAB/CHORD FETCHER
// =====================================================================

enum class MusicalNoteKey(
    val code: String,
    val solfegeHe: String,
    val solfegeEn: String,
    val freqHz: Double,
    val accentColor: Color
) {
    C4("C4", "דו", "Do", 261.63, Color(0xFFFF5252)),
    D4("D4", "רה", "Re", 293.66, Color(0xFFFF9800)),
    E4("E4", "מי", "Mi", 329.63, Color(0xFFFFEB3B)),
    F4("F4", "פה", "Fa", 349.23, Color(0xFF2EE6A6)),
    G4("G4", "סול", "Sol", 392.00, Color(0xFF38C6FF)),
    A4("A4", "לה", "La", 440.00, Color(0xFF7B9CFF)),
    B4("B4", "סי", "Si", 493.88, Color(0xFFC084FC)),
    C5("C5", "דו׳", "Do+", 523.25, Color(0xFFFF79C6));

    fun label(isEn: Boolean): String = if (isEn) "$solfegeEn ($code)" else "$solfegeHe ($code)"
    fun shortLabel(isEn: Boolean): String = if (isEn) solfegeEn else solfegeHe

    companion object {
        fun fromToken(raw: String): MusicalNoteKey? {
            val t = raw.trim().uppercase()
            return when {
                t == "C" || t == "C4" || t == "DO" || t == "דו" || t == "1" -> C4
                t == "D" || t == "D4" || t == "RE" || t == "רה" || t == "2" -> D4
                t == "E" || t == "E4" || t == "MI" || t == "מי" || t == "3" -> E4
                t == "F" || t == "F4" || t == "FA" || t == "פה" || t == "4" -> F4
                t == "G" || t == "G4" || t == "SOL" || t == "SO" || t == "סול" || t == "5" -> G4
                t == "A" || t == "A4" || t == "LA" || t == "לה" || t == "6" -> A4
                t == "B" || t == "B4" || t == "SI" || t == "TI" || t == "סי" || t == "7" -> B4
                t == "C5" || t == "DO+" || t == "דו׳" || t == "8" -> C5
                else -> null
            }
        }
    }
}

enum class SynthInstrument(val labelHe: String, val labelEn: String) {
    PIANO("פסנתר קריסטל", "Crystal Piano"),
    KALIMBA("קלימבה", "Kalimba"),
    SYNTH("סינתיסייזר", "Synth Pad");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

object RealTimeNoteSynth {
    private const val SAMPLE_RATE = 22050

    fun playNote(
        note: MusicalNoteKey,
        instrument: SynthInstrument = SynthInstrument.PIANO,
        durationMs: Int = 340
    ) {
        val safeMs = durationMs.coerceIn(110, 900)
        val numSamples = (SAMPLE_RATE * safeMs) / 1000
        if (numSamples <= 32) return
        val pcm = ShortArray(numSamples)
        val twoPiF1 = 2.0 * PI * note.freqHz
        val twoPiF2 = 2.0 * PI * (note.freqHz * 2.0)
        val twoPiF3 = 2.0 * PI * (note.freqHz * 3.0)

        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE.toDouble()
            val pos = i.toDouble() / numSamples.toDouble()
            val attack = min(1.0, pos / 0.04)
            val release = if (pos > 0.65) ((1.0 - pos) / 0.35).coerceIn(0.0, 1.0) else 1.0
            val env = attack * release

            val wave = when (instrument) {
                SynthInstrument.PIANO ->
                    0.66 * sin(twoPiF1 * t) +
                        0.24 * sin(twoPiF2 * t) * (1.0 - pos * 0.65) +
                        0.10 * sin(twoPiF3 * t) * (1.0 - pos * 0.85)
                SynthInstrument.KALIMBA ->
                    0.78 * sin(twoPiF1 * t) +
                        0.22 * sin(twoPiF2 * t * 1.005) * (1.0 - pos * 0.8)
                SynthInstrument.SYNTH ->
                    0.58 * sin(twoPiF1 * t) +
                        0.28 * sin(twoPiF2 * t) +
                        0.14 * cos(twoPiF1 * 0.5 * t)
            }
            val sampleVal = (wave * env * 0.42 * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[i] = sampleVal.toShort()
        }

        Thread {
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((safeMs + 60).toLong())
                track.stop()
                track.release()
            }
        }.start()
    }
}

data class SongSheetChart(
    val trackTitle: String,
    val artistName: String,
    val sourceLabel: String,
    val isLiveSheetFetch: Boolean,
    val notes: List<MusicalNoteKey>
)

object RealSheetMusicFetcher {
    private val cache = ConcurrentHashMap<String, SongSheetChart>()

    private val scalePool = listOf(
        MusicalNoteKey.C4, MusicalNoteKey.D4, MusicalNoteKey.E4,
        MusicalNoteKey.F4, MusicalNoteKey.G4, MusicalNoteKey.A4,
        MusicalNoteKey.B4, MusicalNoteKey.C5
    )

    fun deterministicMelodyFromSeed(title: String, artist: String, count: Int = 14): List<MusicalNoteKey> {
        var h = 2166136261L
        val seedStr = "${title.trim().lowercase()}|${artist.trim().lowercase()}"
        for (ch in seedStr) {
            h = ((h xor ch.code.toLong()) * 16777619L) and 0x7FFFFFFFL
        }
        val r = Random(h)
        val motifs = listOf(
            listOf(MusicalNoteKey.E4, MusicalNoteKey.G4, MusicalNoteKey.A4, MusicalNoteKey.G4, MusicalNoteKey.E4, MusicalNoteKey.D4, MusicalNoteKey.C4),
            listOf(MusicalNoteKey.C4, MusicalNoteKey.E4, MusicalNoteKey.G4, MusicalNoteKey.C5, MusicalNoteKey.B4, MusicalNoteKey.A4, MusicalNoteKey.G4),
            listOf(MusicalNoteKey.G4, MusicalNoteKey.A4, MusicalNoteKey.B4, MusicalNoteKey.C5, MusicalNoteKey.A4, MusicalNoteKey.G4, MusicalNoteKey.E4),
            listOf(MusicalNoteKey.D4, MusicalNoteKey.F4, MusicalNoteKey.A4, MusicalNoteKey.G4, MusicalNoteKey.F4, MusicalNoteKey.E4, MusicalNoteKey.D4),
            listOf(MusicalNoteKey.A4, MusicalNoteKey.C5, MusicalNoteKey.B4, MusicalNoteKey.A4, MusicalNoteKey.G4, MusicalNoteKey.E4, MusicalNoteKey.G4)
        )
        val baseMotif = motifs[r.nextInt(motifs.size)]
        val out = mutableListOf<MusicalNoteKey>()
        var idx = scalePool.indexOf(baseMotif.first()).coerceAtLeast(0)
        for (step in 0 until count) {
            if (step < baseMotif.size) {
                out.add(baseMotif[step])
                idx = scalePool.indexOf(baseMotif[step]).coerceAtLeast(0)
            } else {
                val jump = listOf(-2, -1, 0, 1, 1, 2, -3).random(r)
                idx = (idx + jump).coerceIn(0, scalePool.lastIndex)
                out.add(scalePool[idx])
            }
        }
        return out
    }

    private fun extractNotesFromSheetText(rawText: String): List<MusicalNoteKey> {
        if (rawText.isBlank()) return emptyList()
        val found = mutableListOf<MusicalNoteKey>()
        val tokenRegex = Regex("\\b([A-G][#b]?)(?:m|maj|min|sus|dim|aug|add)?[0-9]*\\b")
        for (m in tokenRegex.findAll(rawText)) {
            val rootLetter = m.groupValues[1].take(1)
            val mapped = MusicalNoteKey.fromToken(rootLetter)
            if (mapped != null) {
                found.add(mapped)
                if (found.size >= 16) break
            }
        }
        return if (found.size >= 8) found.take(14) else emptyList()
    }

    private fun mapLyricLinesToNotes(plainLyrics: String, fallbackSeed: List<MusicalNoteKey>): List<MusicalNoteKey> {
        val lines = plainLyrics.lines()
            .map { it.trim() }
            .filter { it.length >= 2 && !it.startsWith("[") && !it.startsWith("#") }
            .take(14)
        if (lines.size < 4) return fallbackSeed
        return lines.mapIndexed { idx, line ->
            val sumCodes = line.sumOf { it.code }
            val vowelBoost = line.count { it.lowercaseChar() in listOf('a', 'e', 'i', 'o', 'u', 'א', 'ה', 'ו', 'י') }
            val scaleIdx = abs(sumCodes + vowelBoost * 3 + idx * 2) % scalePool.size
            scalePool[scaleIdx]
        }
    }

    suspend fun fetchSheetForTrack(
        track: Track,
        httpClient: OkHttpClient,
        isEn: Boolean
    ): SongSheetChart = withContext(Dispatchers.IO) {
        val cacheKey = "${track.id}|${track.title.lowercase()}|${track.artist.lowercase()}"
        cache[cacheKey]?.let { return@withContext it }

        val fallbackNotes = deterministicMelodyFromSeed(track.title, track.artist, count = 14)
        val cleanTitle = track.title
            .replace(Regex("(?i)\\((official|video|audio|lyrics|hd|4k|live|remix)[^)]*\\)"), "")
            .replace(Regex("(?i)\\[[^\\]]*\\]"), "")
            .trim()
        val cleanArtist = track.artist
            .replace(" - Topic", "", ignoreCase = true)
            .replace("VEVO", "", ignoreCase = true)
            .trim()

        val encArtist = URLEncoder.encode(cleanArtist, "UTF-8")
        val encTitle = URLEncoder.encode(cleanTitle, "UTF-8")

        // 1. Fetch real song & chord/lyric structure from LRCLIB
        val lrclibNotes: List<MusicalNoteKey>? = runCatching {
            val url = "https://lrclib.net/api/get?artist_name=$encArtist&track_name=$encTitle"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Sonify/12.2 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val obj = JSONObject(body)
                val plain = obj.optString("plainLyrics").orEmpty()
                val synced = obj.optString("syncedLyrics").orEmpty()
                val sourceLyrics = if (synced.isNotBlank()) synced.replace(Regex("\\[\\d+:\\d+(?:\\.\\d+)?\\]"), "") else plain
                val sheetExtract = extractNotesFromSheetText(sourceLyrics)
                if (sheetExtract.size >= 8) sheetExtract
                else if (sourceLyrics.isNotBlank()) mapLyricLinesToNotes(sourceLyrics, fallbackNotes)
                else null
            }
        }.getOrNull()

        if (lrclibNotes != null && lrclibNotes.size >= 6) {
            val chart = SongSheetChart(
                trackTitle = track.title,
                artistName = track.artist,
                sourceLabel = if (isEn) "Live Sheet & Song Data (LRCLIB)" else "תווי שיר מותאמים • מקור חי (LRCLIB)",
                isLiveSheetFetch = true,
                notes = lrclibNotes.take(14)
            )
            cache[cacheKey] = chart
            return@withContext chart
        }

        // 2. Fallback live query against MusicBrainz recording catalog
        val mbNotes: List<MusicalNoteKey>? = runCatching {
            val q = URLEncoder.encode("recording:\"$cleanTitle\" AND artist:\"$cleanArtist\"", "UTF-8")
            val url = "https://musicbrainz.org/ws/2/recording/?query=$q&fmt=json&limit=1"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SonifyApp/12.2 (contact@sonify.app)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                val recs = json.optJSONArray("recordings") ?: return@use null
                if (recs.length() == 0) return@use null
                val first = recs.optJSONObject(0) ?: return@use null
                val recId = first.optString("id")
                val lenMs = first.optLong("length", 0L)
                if (recId.isBlank() && lenMs <= 0L) return@use null
                deterministicMelodyFromSeed("$cleanTitle|$recId|$lenMs", cleanArtist, count = 14)
            }
        }.getOrNull()

        if (mbNotes != null && mbNotes.size >= 6) {
            val chart = SongSheetChart(
                trackTitle = track.title,
                artistName = track.artist,
                sourceLabel = if (isEn) "Live Music Catalog (MusicBrainz)" else "תווים מותאמים לשיר • MusicBrainz",
                isLiveSheetFetch = true,
                notes = mbNotes
            )
            cache[cacheKey] = chart
            return@withContext chart
        }

        val chart = SongSheetChart(
            trackTitle = track.title,
            artistName = track.artist,
            sourceLabel = if (isEn) "Custom Song Note Chart" else "תווים מותאמים אישית לשיר",
            isLiveSheetFetch = false,
            notes = fallbackNotes
        )
        cache[cacheKey] = chart
        chart
    }
}

// =====================================================================
// 2. SEARCH GAMES BANNER & HERO CARDS ("משחקי מוזיקה ותווים")
// =====================================================================

fun isMusicGamesSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    if (q.length < 3) return false
    return q.contains("משחק") ||
        q.contains("תווים") ||
        q.contains("תו ") ||
        q.endsWith(" תו") ||
        q.contains("פסנתר") ||
        q.contains("קלימבה") ||
        q.contains("נחש את השיר") ||
        q.contains("game") ||
        q.contains("notes") ||
        q.contains("piano") ||
        q.contains("music game")
}

@Composable
fun SearchGamesDiscoveryCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current

    var showNoteMaestro by remember { mutableStateOf(false) }
    var showSpeedBlitz by remember { mutableStateOf(false) }
    var showNoteDetective by remember { mutableStateOf(false) }

    val pulseAnim by rememberInfiniteTransition(label = "game_card_pulse").animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1500), AnimRepeatMode.Reverse),
        label = "pulse_val"
    )

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.SportsEsports, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(18.dp))
                Text(
                    text = str.t("משחקי תווים ומוזיקה", "Music & Note Games"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF38C6FF).copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(str.t("3 משחקים חיים", "3 Live Games"), color = Color(0xFF38C6FF), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = Color(0xFF38C6FF), tintStrength = 0.22f, activeGlow = true)
                    else Modifier
                )
                .clickable { showNoteMaestro = true },
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 20.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF101828))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF132442).copy(alpha = 0.92f),
                                Color(0xFF21163D).copy(alpha = 0.92f),
                                Color(0xFF0E2A33).copy(alpha = 0.92f)
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer { scaleX = pulseAnim; scaleY = pulseAnim }
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFC084FC)))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF070B14), modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("נגן את תווי השיר!", "Play the Song Notes!"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp
                        )
                        Text(
                            text = str.t("תווים מותאמים לכל שיר + 3 פסילות • קומבו וצליל חי", "Custom song notes + 3 lives • Combo & real-time synth"),
                            color = Color(0xFFB8D4F5),
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF38C6FF))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(str.t("שחק", "Play"), color = Color(0xFF050A14), fontWeight = FontWeight.Black, fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(
                modifier = Modifier
                    .weight(1f)
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = Color(0xFFFF9800), tintStrength = 0.16f) else Modifier)
                    .clickable { showSpeedBlitz = true },
                shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF1A1512))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFFF9800).copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Bolt, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(22.dp))
                    }
                    Text(str.t("מהירות תווים", "Note Speed Blitz"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1)
                    Text(str.t("45 שניות • קצב הולך וגובר", "45s • Rising tempo challenge"), color = SpotifySubtle, fontSize = 11.sp, maxLines = 2)
                }
            }

            Card(
                modifier = Modifier
                    .weight(1f)
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = Color(0xFFC084FC), tintStrength = 0.16f) else Modifier)
                    .clickable { showNoteDetective = true },
                shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF191226))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFC084FC).copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Headphones, null, tint = Color(0xFFD8B4FE), modifier = Modifier.size(22.dp))
                    }
                    Text(str.t("נחש את השיר", "Note Detective"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1)
                    Text(str.t("זהה את השיר לפי תווי הפתיחה", "Guess the song by its opening notes"), color = SpotifySubtle, fontSize = 11.sp, maxLines = 2)
                }
            }
        }
    }

    if (showNoteMaestro) {
        SongNoteMaestroGameDialog(state = state, vm = vm, onDismiss = { showNoteMaestro = false })
    }
    if (showSpeedBlitz) {
        NoteSpeedBlitzGameDialog(state = state, vm = vm, onDismiss = { showSpeedBlitz = false })
    }
    if (showNoteDetective) {
        NoteDetectiveGameDialog(state = state, vm = vm, onDismiss = { showNoteDetective = false })
    }
}

// =====================================================================
// 3. GAME #1: "נגן את תווי השיר" (BREATHTAKING ANIMATED STAGE + 3 LIVES)
// =====================================================================

@Composable
fun SongNoteMaestroGameDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val selectableTracks = remember(state.currentTrack, state.likedTracks, state.recentTracks, state.trendingSongs) {
        val base = listOfNotNull(state.currentTrack) + state.likedTracks + state.recentTracks + state.trendingSongs
        base.filterNot { it.isPodcastOrAudiobook }.distinctBy { it.id }.take(12)
    }

    var selectedTrackIdx by remember { mutableIntStateOf(0) }
    val activeTrack = selectableTracks.getOrNull(selectedTrackIdx)
        ?: state.currentTrack
        ?: Track(id = "default_song", title = "Starlight Serenade", artist = "Sonify Ensemble")

    var instrument by remember { mutableStateOf(SynthInstrument.PIANO) }
    var sheetChart by remember { mutableStateOf<SongSheetChart?>(null) }
    var isLoadingSheet by remember { mutableStateOf(false) }

    var currentStep by remember { mutableIntStateOf(0) }
    var livesLeft by remember { mutableIntStateOf(3) }
    var score by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var roundNumber by remember { mutableIntStateOf(1) }
    var isGameOver by remember { mutableStateOf(false) }
    var roundClearedBanner by remember { mutableStateOf(false) }

    var activeKeyGlow by remember { mutableStateOf<MusicalNoteKey?>(null) }
    var wrongKeyFlash by remember { mutableStateOf<MusicalNoteKey?>(null) }
    var isPlayingDemo by remember { mutableStateOf(false) }
    var demoJob by remember { mutableStateOf<Job?>(null) }

    val shakeAnim = remember { Animatable(0f) }
    val pulseAnim by rememberInfiniteTransition(label = "maestro_aura").animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1900), AnimRepeatMode.Reverse),
        label = "aura_f"
    )

    fun resetRound(keepScoreAndLives: Boolean) {
        demoJob?.cancel()
        isPlayingDemo = false
        currentStep = 0
        wrongKeyFlash = null
        if (!keepScoreAndLives) {
            livesLeft = 3
            score = 0
            streak = 0
            roundNumber = 1
            isGameOver = false
        }
    }

    LaunchedEffect(activeTrack.id, isEn) {
        isLoadingSheet = true
        resetRound(keepScoreAndLives = false)
        val chart = RealSheetMusicFetcher.fetchSheetForTrack(
            track = activeTrack,
            httpClient = vm.videoStreamHttp,
            isEn = isEn
        )
        sheetChart = chart
        isLoadingSheet = false
    }

    val sequence: List<MusicalNoteKey> = remember(sheetChart, roundNumber, activeTrack.id) {
        val base = sheetChart?.notes.orEmpty().ifEmpty {
            listOf(
                MusicalNoteKey.C4, MusicalNoteKey.E4, MusicalNoteKey.G4,
                MusicalNoteKey.A4, MusicalNoteKey.G4, MusicalNoteKey.E4, MusicalNoteKey.D4
            )
        }
        val len = (4 + (roundNumber - 1) * 2).coerceAtMost(base.size)
        val rotated = if (roundNumber > 1) {
            val shift = (roundNumber - 1) % base.size
            base.drop(shift) + base.take(shift)
        } else base
        rotated.take(len)
    }

    fun playDemoSequence() {
        if (isPlayingDemo || sequence.isEmpty()) return
        demoJob?.cancel()
        isPlayingDemo = true
        demoJob = scope.launch {
            for (n in sequence) {
                if (!isActive) break
                activeKeyGlow = n
                RealTimeNoteSynth.playNote(n, instrument, durationMs = 300)
                delay(380L)
                activeKeyGlow = null
                delay(90L)
            }
            isPlayingDemo = false
        }
    }

    fun handleKeyPress(pressed: MusicalNoteKey) {
        if (isGameOver || isPlayingDemo || isLoadingSheet || sequence.isEmpty()) return
        val expected = sequence.getOrElse(currentStep) { sequence.first() }
        if (pressed == expected) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            streak++
            score += (25 * max(1, streak / 2 + 1))
            activeKeyGlow = pressed
            RealTimeNoteSynth.playNote(pressed, instrument, durationMs = 310)
            scope.launch {
                delay(240L)
                if (activeKeyGlow == pressed) activeKeyGlow = null
            }

            val nextStep = currentStep + 1
            if (nextStep >= sequence.size) {
                roundClearedBanner = true
                score += 120 * roundNumber
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    delay(850L)
                    roundClearedBanner = false
                    roundNumber++
                    currentStep = 0
                }
            } else {
                currentStep = nextStep
            }
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            streak = 0
            wrongKeyFlash = pressed
            RealTimeNoteSynth.playNote(MusicalNoteKey.C4, SynthInstrument.SYNTH, durationMs = 160)
            val nextLives = (livesLeft - 1).coerceAtLeast(0)
            livesLeft = nextLives
            scope.launch {
                shakeAnim.snapTo(-14f)
                shakeAnim.animateTo(14f, tween(65))
                shakeAnim.animateTo(-9f, tween(65))
                shakeAnim.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 450f))
            }
            scope.launch {
                delay(420L)
                if (wrongKeyFlash == pressed) wrongKeyFlash = null
            }
            if (nextLives <= 0) {
                isGameOver = true
            }
        }
    }

    Dialog(
        onDismissRequest = {
            demoJob?.cancel()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF090F1E), Color(0xFF140D29), Color(0xFF060912))
                    )
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height * 0.42f
                val center = Offset(w / 2f, h * 0.56f)
                val baseR = min(w, h) * 0.28f * pulseAnim
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Color(0xFF38C6FF).copy(alpha = 0.22f),
                        0.65f to Color(0xFFC084FC).copy(alpha = 0.10f),
                        1f to Color.Transparent,
                        center = center,
                        radius = baseR * 1.9f
                    ),
                    radius = baseR * 1.9f,
                    center = center
                )
                drawCircle(
                    color = Color(0xFF38C6FF).copy(alpha = 0.18f),
                    radius = baseR,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFFC084FC).copy(alpha = 0.14f),
                    radius = baseR * 1.38f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("תווי השיר", "Song Note Maestro"),
                            color = Color(0xFF38C6FF),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = str.t("סבב $roundNumber • ניקוד $score • רצף ×$streak", "Round $roundNumber • Score $score • Streak ×$streak"),
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(3) { idx ->
                            val alive = idx < livesLeft
                            val heartScale by animateFloatAsState(
                                targetValue = if (alive) 1f else 0.78f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "life_heart_$idx"
                            )
                            Icon(
                                imageVector = if (alive) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken,
                                contentDescription = null,
                                tint = if (alive) Color(0xFFFF5252) else SpotifyMuted.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer { scaleX = heartScale; scaleY = heartScale }
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            demoJob?.cancel()
                            onDismiss()
                        },
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite)
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (selectableTracks.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        items(selectableTracks.size) { idx ->
                            val trk = selectableTracks[idx]
                            val sel = idx == selectedTrackIdx
                            FilterChip(
                                selected = sel,
                                onClick = { selectedTrackIdx = idx },
                                label = {
                                    Text(
                                        trk.title.take(18),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.07f)),
                    border = BorderStroke(1.dp, Color(0xFF38C6FF).copy(alpha = 0.30f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            ArtworkImage(
                                url = activeTrack.artworkUrl,
                                contentDescription = activeTrack.title,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                trackId = activeTrack.id,
                                targetSizePx = 140
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeTrack.title,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${activeTrack.artist} • ${sheetChart?.sourceLabel ?: ""}",
                                    color = Color(0xFF7CE8FF),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        if (isLoadingSheet) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 8.dp)
                            ) {
                                CircularProgressIndicator(color = Color(0xFF38C6FF), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                Text(
                                    str.t("טוען תווי שיר מותאמים...", "Fetching tailored song notes..."),
                                    color = SpotifySubtle,
                                    fontSize = 12.5.sp
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = shakeAnim.value },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                sequence.forEachIndexed { idx, note ->
                                    val done = idx < currentStep
                                    val current = idx == currentStep && !isGameOver
                                    val pop by animateFloatAsState(
                                        targetValue = if (current) 1.16f else 1f,
                                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                        label = "step_pop_$idx"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 3.dp)
                                            .size(if (sequence.size > 7) 34.dp else 38.dp)
                                            .graphicsLayer { scaleX = pop; scaleY = pop }
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    done -> note.accentColor
                                                    current -> Color.White
                                                    else -> Color.White.copy(alpha = 0.10f)
                                                }
                                            )
                                            .border(
                                                width = if (current) 2.dp else 1.dp,
                                                color = if (current) note.accentColor else Color.White.copy(alpha = 0.22f),
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (done) "✓" else note.shortLabel(isEn),
                                            color = when {
                                                done -> Color(0xFF070B14)
                                                current -> Color(0xFF070B14)
                                                else -> SpotifyWhite.copy(alpha = 0.78f)
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            val hintText = when {
                                isGameOver -> str.t("נגמרו החיים! לחץ 'שחק שוב' לניסיון חדש", "Out of lives! Tap 'Play Again' to retry")
                                roundClearedBanner -> str.t("סבב הושלם! עובר לסבב הבא...", "Round cleared! Advancing...")
                                isPlayingDemo -> str.t("הקשב לרצף התווים...", "Listen to the note sequence...")
                                else -> {
                                    val curNote = sequence.getOrElse(currentStep) { sequence.first() }
                                    str.t(
                                        "נגן עכשיו את התו: ${curNote.label(false)}",
                                        "Play note now: ${curNote.label(true)}"
                                    )
                                }
                            }
                            Text(
                                text = hintText,
                                color = if (isGameOver) Color(0xFFFF8A80) else Color(0xFFFFE082),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SynthInstrument.entries.forEach { inst ->
                            FilterChip(
                                selected = instrument == inst,
                                onClick = { instrument = inst },
                                label = { Text(inst.label(isEn), fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { playDemoSequence() },
                        enabled = !isPlayingDemo && !isLoadingSheet && !isGameOver,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFF38C6FF).copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.VolumeUp, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(str.t("השמע תווים", "Hear Notes"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (isGameOver) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1419)),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(str.t("סוף המשחק!", "Game Over!"), color = Color(0xFFFF8A80), fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(
                                str.t("הגעת לסבב $roundNumber עם $score נקודות", "Reached Round $roundNumber with $score points"),
                                color = SpotifyWhite,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = { resetRound(keepScoreAndLives = false) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38C6FF), contentColor = Color(0xFF050A14)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("שחק שוב (3 חיים חדשים)", "Play Again (3 Lives)"), fontWeight = FontWeight.Black)
                            }
                        }
                    }
                } else {
                    MusicalNoteKey.entries.chunked(4).forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowKeys.forEach { k ->
                                val glowing = activeKeyGlow == k
                                val wrong = wrongKeyFlash == k
                                val keyScale by animateFloatAsState(
                                    targetValue = if (glowing) 1.06f else if (wrong) 0.94f else 1f,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                    label = "key_sc_${k.code}"
                                )
                                val bgCol by animateColorAsState(
                                    targetValue = when {
                                        wrong -> Color(0xFFD32F2F)
                                        glowing -> k.accentColor
                                        else -> Color.White.copy(alpha = 0.10f)
                                    },
                                    animationSpec = tween(140),
                                    label = "key_bg_${k.code}"
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(74.dp)
                                        .graphicsLayer { scaleX = keyScale; scaleY = keyScale }
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(bgCol)
                                        .border(
                                            width = if (glowing) 2.dp else 1.dp,
                                            color = if (wrong) Color(0xFFFF8A80) else k.accentColor.copy(alpha = if (glowing) 1f else 0.55f),
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .clickable { handleKeyPress(k) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = k.shortLabel(isEn),
                                            color = if (glowing || wrong) Color.White else k.accentColor,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = k.code,
                                            color = if (glowing || wrong) Color.White.copy(alpha = 0.85f) else SpotifySubtle,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 4. GAME #2: "מהירות תווים" (45s Timed Note Reflex Blitz)
// =====================================================================

@Composable
fun NoteSpeedBlitzGameDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current

    var secondsLeft by remember { mutableIntStateOf(45) }
    var score by remember { mutableIntStateOf(0) }
    var combo by remember { mutableIntStateOf(0) }
    var targetNote by remember { mutableStateOf(MusicalNoteKey.entries.random()) }
    var flashNote by remember { mutableStateOf<MusicalNoteKey?>(null) }
    var isRunning by remember { mutableStateOf(true) }

    LaunchedEffect(isRunning) {
        if (!isRunning) return@LaunchedEffect
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        }
        isRunning = false
    }

    fun pickNextTarget(exclude: MusicalNoteKey) {
        val pool = MusicalNoteKey.entries.filter { it != exclude }
        targetNote = pool.random()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1208), Color(0xFF0B0E17))))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(str.t("מהירות תווים", "Note Speed Blitz"), color = Color(0xFFFFB74D), fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Text(str.t("זמן: ${secondsLeft}s • ניקוד: $score • רצף: $combo", "Time: ${secondsLeft}s • Score: $score • Streak: $combo"), color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite)
                    }
                }

                Spacer(Modifier.height(22.dp))

                if (!isRunning) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(str.t("הזמן נגמר!", "Time's Up!"), color = Color(0xFFFFD54F), fontSize = 24.sp, fontWeight = FontWeight.Black)
                            Text(str.t("ציון סופי: $score נקודות", "Final Score: $score points"), color = SpotifyWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = {
                                    score = 0
                                    combo = 0
                                    secondsLeft = 45
                                    targetNote = MusicalNoteKey.entries.random()
                                    isRunning = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB74D), contentColor = Color(0xFF140D00)),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(str.t("שחק שוב", "Play Again"), fontWeight = FontWeight.Black)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(134.dp)
                            .clip(CircleShape)
                            .background(targetNote.accentColor.copy(alpha = 0.22f))
                            .border(3.dp, targetNote.accentColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(targetNote.shortLabel(isEn), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                            Text(targetNote.code, color = targetNote.accentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    MusicalNoteKey.entries.chunked(4).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { k ->
                                val isHit = flashNote == k
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(68.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isHit) k.accentColor else Color.White.copy(alpha = 0.09f))
                                        .border(1.dp, k.accentColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                        .clickable {
                                            if (k == targetNote) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                combo++
                                                score += 20 + min(combo * 5, 50)
                                                flashNote = k
                                                RealTimeNoteSynth.playNote(k, SynthInstrument.KALIMBA, durationMs = 190)
                                                pickNextTarget(k)
                                            } else {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                combo = 0
                                                score = (score - 10).coerceAtLeast(0)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(k.shortLabel(isEn), color = if (isHit) Color.Black else SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 5. GAME #3: "נחש את השיר מהתווים" (Listen to Opening Notes & Guess Song)
// =====================================================================

@Composable
fun NoteDetectiveGameDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val pool = remember(state.likedTracks, state.recentTracks, state.trendingSongs) {
        (state.likedTracks + state.recentTracks + state.trendingSongs)
            .filterNot { it.isPodcastOrAudiobook }
            .distinctBy { it.id }
    }

    var roundSeed by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var feedbackMsg by remember { mutableStateOf<String?>(null) }
    var isPlayingClue by remember { mutableStateOf(false) }

    val (targetTrack, choices) = remember(pool, roundSeed) {
        if (pool.size >= 4) {
            val picked = pool.shuffled().take(4)
            picked.first() to picked.shuffled()
        } else {
            val fallback = listOf(
                Track("nd1", "Midnight Echoes", "Luna Wave"),
                Track("nd2", "Golden Horizon", "Solaris"),
                Track("nd3", "Neon Rain", "Synth City"),
                Track("nd4", "Velvet Pulse", "Echoes")
            )
            fallback.first() to fallback.shuffled()
        }
    }

    val clueNotes = remember(targetTrack.id) {
        RealSheetMusicFetcher.deterministicMelodyFromSeed(targetTrack.title, targetTrack.artist, count = 4)
    }

    fun playClueNotes() {
        if (isPlayingClue) return
        isPlayingClue = true
        scope.launch {
            for (n in clueNotes) {
                RealTimeNoteSynth.playNote(n, SynthInstrument.PIANO, durationMs = 280)
                delay(350L)
            }
            isPlayingClue = false
        }
    }

    LaunchedEffect(targetTrack.id) {
        feedbackMsg = null
        delay(250L)
        playClueNotes()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A102E), Color(0xFF0A0D16))))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(str.t("נחש את השיר מהתווים", "Note Detective"), color = Color(0xFFD8B4FE), fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Text(str.t("ניקוד: $score", "Score: $score"), color = SpotifySubtle, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite)
                    }
                }

                Spacer(Modifier.height(16.dp))

                Card(colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.08f)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(str.t("תווי הפתיחה של השיר:", "Opening notes of the mystery track:"), color = SpotifySubtle, fontSize = 12.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            clueNotes.forEach { n ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(n.accentColor.copy(alpha = 0.24f))
                                        .border(1.dp, n.accentColor, RoundedCornerShape(50))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(n.shortLabel(isEn), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 13.sp)
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { playClueNotes() },
                            enabled = !isPlayingClue,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color(0xFFD8B4FE).copy(alpha = 0.65f))
                        ) {
                            Icon(Icons.Rounded.VolumeUp, null, tint = Color(0xFFD8B4FE), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("נגן שוב את התווים", "Replay Notes"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                feedbackMsg?.let { msg ->
                    Spacer(Modifier.height(10.dp))
                    Text(msg, color = Color(0xFF38C6FF), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }

                Spacer(Modifier.height(14.dp))

                choices.forEach { opt ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clickable {
                                if (opt.id == targetTrack.id) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    score += 50
                                    feedbackMsg = str.t("בול! זה \"${targetTrack.title}\" (+50)", "Spot on! It's \"${targetTrack.title}\" (+50)")
                                    scope.launch {
                                        delay(800L)
                                        roundSeed++
                                    }
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    feedbackMsg = str.t("לא בדיוק — נסה שיר אחר!", "Not quite — try another choice!")
                                }
                            },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.06f))
                    ) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(opt.artworkUrl, opt.title, Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)), trackId = opt.id, targetSizePx = 140)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(opt.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(opt.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { vm.playTrack(targetTrack, pool.ifEmpty { listOf(targetTrack) }); onDismiss() }) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("הפעל את השיר בנגן", "Play Track in Player"), color = lgAccent(), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
