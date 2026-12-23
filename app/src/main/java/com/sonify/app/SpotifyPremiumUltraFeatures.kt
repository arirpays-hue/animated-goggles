@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

// =====================================================================
// PREMIUM FEATURE A: SPOTIFY SING-ALONG / KARAOKE VOCAL MIXER
// =====================================================================
enum class SingAlongPreset(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String,
    val bands: List<Int>,
    val clarity: Float,
    val spatial: Float
) {
    OFF(
        "כבוי (מקורי)", "Off (Original)",
        "מחזיר את הסאונד להגדרות המקוריות שלך", "Restores your original EQ & clarity",
        listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 0.60f, 0.45f
    ),
    KARAOKE_CUT(
        "קריוקי (הנמכת שירה)", "Karaoke (Vocal Cut)",
        "מנחית תדרי שירה (1kHz–4kHz) ומדגיש ליווי ובס לשירה משותפת", "Reduces lead vocal band (1kHz–4kHz) for sing-along backing",
        listOf(3, 3, 2, 1, -3, -6, -6, -4, 2, 3), 0.30f, 0.72f
    ),
    SING_ALONG_BOOST(
        "הבלטת שירה (Sing-Along)", "Vocal Boost (Sing-Along)",
        "מביא את קול הזמר לקדמה לצלילות מקסימלית עם המילים", "Brings vocals front-and-center alongside synced lyrics",
        listOf(-1, -1, 0, 1, 2, 4, 5, 4, 2, 1), 0.85f, 0.35f
    ),
    CONCERT_HALL(
        "אווירת הופעה חיה", "Live Concert Stage",
        "במה רחבה, בס עמוק ונוכחות קהל ואולם", "Wide stereo stage with live punch and brilliance",
        listOf(4, 3, 1, 0, -1, 1, 2, 3, 4, 3), 0.68f, 0.90f
    ),
    ACOUSTIC_UNPLUGGED(
        "אקוסטי נקי (Unplugged)", "Clean Acoustic",
        "חמימות לכלי נגינה ושירה אינטימית נקייה", "Warm acoustic instruments and intimate vocals",
        listOf(0, 1, 1, 1, 2, 3, 3, 2, 2, 1), 0.74f, 0.50f
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

object SingAlongKaraokeStateHolder {
    private val _activePreset = MutableStateFlow(SingAlongPreset.OFF)
    val activePreset: StateFlow<SingAlongPreset> = _activePreset.asStateFlow()

    private val _vocalBalance = MutableStateFlow(0f) // -1f (Karaoke Cut) .. 0f .. +1f (Vocal Boost)
    val vocalBalance: StateFlow<Float> = _vocalBalance.asStateFlow()

    private var savedBaseEqEnabled: Boolean? = null
    private var savedBaseEqBands: List<Int>? = null
    private var savedBaseClarity: Float? = null
    private var savedBaseSpatial: Float? = null

    fun applyPreset(preset: SingAlongPreset, vm: AppViewModel) {
        val curSettings = vm.uiState.value.settings
        if (preset == SingAlongPreset.OFF) {
            val restored = curSettings.copy(
                eqEnabled = savedBaseEqEnabled ?: false,
                eqBands = savedBaseEqBands ?: List(10) { 0 },
                adaptiveClarity = savedBaseClarity ?: curSettings.adaptiveClarity,
                adaptiveSpatialWidth = savedBaseSpatial ?: curSettings.adaptiveSpatialWidth
            )
            savedBaseEqEnabled = null
            savedBaseEqBands = null
            savedBaseClarity = null
            savedBaseSpatial = null
            _activePreset.value = SingAlongPreset.OFF
            _vocalBalance.value = 0f
            vm.updateSettings(restored)
            return
        }

        if (savedBaseEqBands == null) {
            savedBaseEqEnabled = curSettings.eqEnabled
            savedBaseEqBands = curSettings.eqBands
            savedBaseClarity = curSettings.adaptiveClarity
            savedBaseSpatial = curSettings.adaptiveSpatialWidth
        }

        _activePreset.value = preset
        _vocalBalance.value = when (preset) {
            SingAlongPreset.KARAOKE_CUT -> -0.75f
            SingAlongPreset.SING_ALONG_BOOST -> 0.75f
            else -> 0f
        }
        vm.updateSettings(
            curSettings.copy(
                eqEnabled = true,
                eqPresetIndex = -1,
                eqBands = preset.bands,
                adaptiveClarity = preset.clarity,
                adaptiveSpatialWidth = preset.spatial
            )
        )
    }

    fun applyCustomVocalBalance(balance: Float, vm: AppViewModel) {
        val clamped = balance.coerceIn(-1f, 1f)
        val curSettings = vm.uiState.value.settings
        if (savedBaseEqBands == null) {
            savedBaseEqEnabled = curSettings.eqEnabled
            savedBaseEqBands = curSettings.eqBands
            savedBaseClarity = curSettings.adaptiveClarity
            savedBaseSpatial = curSettings.adaptiveSpatialWidth
        }
        _vocalBalance.value = clamped
        _activePreset.value = when {
            clamped < -0.15f -> SingAlongPreset.KARAOKE_CUT
            clamped > 0.15f -> SingAlongPreset.SING_ALONG_BOOST
            else -> SingAlongPreset.ACOUSTIC_UNPLUGGED
        }
        // Shape 500Hz, 1kHz, 2kHz, 4kHz vocal band smoothly
        val vMid = (clamped * 6f).roundToInt().coerceIn(-7, 6)
        val vEdge = (clamped * 3.5f).roundToInt().coerceIn(-4, 4)
        val backingLift = if (clamped < 0f) (-clamped * 3f).roundToInt() else 0
        val bands = listOf(backingLift, backingLift, backingLift / 2, vEdge / 2, vEdge, vMid, vMid, vEdge, backingLift, backingLift)
        vm.updateSettings(
            curSettings.copy(
                eqEnabled = true,
                eqPresetIndex = -1,
                eqBands = bands,
                adaptiveClarity = (0.55f + clamped * 0.30f).coerceIn(0.20f, 0.90f),
                adaptiveSpatialWidth = (0.50f - clamped * 0.22f).coerceIn(0.25f, 0.85f)
            )
        )
    }
}

@Composable
fun SingAlongKaraokeSheet(
    track: Track,
    str: AppStrings,
    vm: AppViewModel,
    onOpenFullLyrics: () -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = str.isEn
    val activePreset by SingAlongKaraokeStateHolder.activePreset.collectAsState()
    val vocalBal by SingAlongKaraokeStateHolder.vocalBalance.collectAsState()
    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Mic, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("מיקסר שירה וקריוקי (Sing-Along)", "Sing-Along & Karaoke Mixer"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                if (activePreset != SingAlongPreset.OFF) {
                    TextButton(onClick = { SingAlongKaraokeStateHolder.applyPreset(SingAlongPreset.OFF, vm) }) {
                        Text(str.t("איפוס", "Reset"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(track.title, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Spacer(Modifier.height(14.dp))
            Card(
                modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(str.t("איזון קול הזמר (קריוקי ⇄ שירה מודגשת)", "Vocal Prominence (Karaoke ⇄ Vocal Boost)"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("${(vocalBal * 100).toInt()}%", color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Slider(
                            value = vocalBal,
                            onValueChange = { SingAlongKaraokeStateHolder.applyCustomVocalBalance(it, vm) },
                            valueRange = -1f..1f,
                            colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen, inactiveTrackColor = SpotifyDarkSurface)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(str.t("הנמכת שירה (קריוקי)", "Vocal Cut"), color = SpotifySubtle, fontSize = 10.5.sp)
                        Text(str.t("מאוזן", "Neutral"), color = SpotifySubtle, fontSize = 10.5.sp)
                        Text(str.t("הבלטת שירה", "Vocal Boost"), color = SpotifySubtle, fontSize = 10.5.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SingAlongPreset.entries.forEach { preset ->
                val sel = activePreset == preset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .then(
                            if (lg.isActive) {
                                Modifier.liquidGlassCard(
                                    cornerRadius = 16.dp,
                                    tintColor = if (sel) lgAccent() else Color.White,
                                    tintStrength = if (sel) 0.26f else 0.10f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyCard)
                            }
                        )
                        .clickable {
                            SingAlongKaraokeStateHolder.applyPreset(preset, vm)
                            vm.notifyStatus(preset.label(isEn))
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = sel,
                        onClick = { SingAlongKaraokeStateHolder.applyPreset(preset, vm) },
                        colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(preset.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Text(preset.desc(isEn), color = SpotifySubtle, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { onDismiss(); onOpenFullLyrics() },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.Lyrics, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("פתח מילים מסונכרנות למסך מלא", "Open Full-Screen Synced Lyrics"), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
            }
        }
    }
}

// =====================================================================
// PREMIUM FEATURE B: 5-STAR SONG RATINGS, MOOD TAGS & PERSONAL NOTES
// =====================================================================
data class TrackNoteRating(
    val trackId: String,
    val rating: Int = 0, // 0..5
    val note: String = "",
    val tags: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

object SongNotesAndRatingStore {
    private const val PREF_NAME = "sonify_song_notes_ratings_v1"

    private val _all = MutableStateFlow<Map<String, TrackNoteRating>>(emptyMap())
    val all: StateFlow<Map<String, TrackNoteRating>> = _all.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Map<String, TrackNoteRating> {
        if (loaded) return _all.value
        synchronized(this) {
            if (loaded) return _all.value
            val raw = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("notes_json", "{}") ?: "{}"
            val parsed = decode(raw)
            _all.value = parsed
            loaded = true
            return parsed
        }
    }

    fun getForTrack(context: Context, trackId: String): TrackNoteRating =
        ensureLoaded(context)[trackId] ?: TrackNoteRating(trackId)

    fun save(context: Context, entry: TrackNoteRating) {
        val map = ensureLoaded(context).toMutableMap()
        if (entry.rating == 0 && entry.note.isBlank() && entry.tags.isEmpty()) {
            map.remove(entry.trackId)
        } else {
            map[entry.trackId] = entry.copy(updatedAtMs = System.currentTimeMillis())
        }
        _all.value = map
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("notes_json", encode(map)).apply()
    }

    fun topRatedTrackIds(context: Context, minStars: Int = 4): Set<String> =
        ensureLoaded(context).values.filter { it.rating >= minStars }.map { it.trackId }.toSet()

    private fun encode(map: Map<String, TrackNoteRating>): String {
        val root = JSONObject()
        map.forEach { (id, v) ->
            root.put(id, JSONObject().apply {
                put("r", v.rating)
                put("n", v.note)
                put("t", JSONArray(v.tags))
                put("ts", v.updatedAtMs)
            })
        }
        return root.toString()
    }

    private fun decode(raw: String): Map<String, TrackNoteRating> = runCatching {
        val root = JSONObject(raw)
        val out = LinkedHashMap<String, TrackNoteRating>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val o = root.optJSONObject(id) ?: continue
            val tArr = o.optJSONArray("t")
            val tags = buildList {
                if (tArr != null) {
                    for (i in 0 until tArr.length()) tArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            out[id] = TrackNoteRating(id, o.optInt("r", 0).coerceIn(0, 5), o.optString("n"), tags, o.optLong("ts", 0L))
        }
        out
    }.getOrDefault(emptyMap())
}

@Composable
fun SongNotesAndRatingSheet(
    track: Track,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val allNotes by SongNotesAndRatingStore.all.collectAsState()
    LaunchedEffect(Unit) { SongNotesAndRatingStore.ensureLoaded(context) }

    val existing = remember(allNotes, track.id) { SongNotesAndRatingStore.getForTrack(context, track.id) }
    var rating by remember(track.id, existing.rating) { mutableIntStateOf(existing.rating) }
    var noteInput by remember(track.id, existing.note) { mutableStateOf(existing.note) }
    var selectedTags by remember(track.id, existing.tags) { mutableStateOf(existing.tags.toSet()) }

    val moodTags = remember(isEn) {
        if (isEn) listOf("Workout", "Night Drive", "Focus", "Chill", "Energy", "Classic", "Throwback", "Favorites")
        else listOf("אימון", "נסיעת לילה", "פוקוס", "רגוע", "אנרגיה", "קלאסיקה", "נוסטלגיה", "שבת")
    }

    val topRatedPool = remember(allNotes, state.likedTracks, state.recentTracks, state.playlists) {
        val ids = SongNotesAndRatingStore.topRatedTrackIds(context, minStars = 4)
        (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks })
            .distinctBy { it.id }
            .filter { it.id in ids }
    }

    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .imePadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("דירוג אישי, תגיות והערה לשיר", "Song Rating, Mood Tags & Notes"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Text("${track.title} • ${track.artist}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                        else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyCard)
                    )
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (star in 1..5) {
                    IconButton(onClick = { rating = if (rating == star) 0 else star }) {
                        Icon(
                            imageVector = if (star <= rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = "$star",
                            tint = if (star <= rating) Color(0xFFFFC107) else SpotifySubtle,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("תגיות אווירה לשיר:", "Personal Mood Tags:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(moodTags) { tag ->
                    val sel = tag in selectedTags
                    FilterChip(
                        selected = sel,
                        onClick = { selectedTags = if (sel) selectedTags - tag else selectedTags + tag },
                        label = { Text(tag, fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = noteInput,
                onValueChange = { noteInput = it },
                label = { Text(str.t("הערה אישית לשיר (זיכרון, אימון, קישור...)", "Personal note for this track...")) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    SongNotesAndRatingStore.save(context, TrackNoteRating(track.id, rating, noteInput.trim(), selectedTags.toList()))
                    vm.notifyStatus(str.t("הדירוג וההערה נשמרו!", "Rating & note saved!"))
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("שמור דירוג והערה", "Save Rating & Note"), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            }

            if (topRatedPool.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        vm.playTrack(topRatedPool.first(), topRatedPool)
                        vm.notifyStatus(str.t("מנגן את שירי 4–5 הכוכבים שלך (${topRatedPool.size})", "Playing your Top Rated Mix (${topRatedPool.size})"))
                        onDismiss()
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color(0xFFFFC107).copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFFFFC107), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("נגן מיקס 4–5 כוכבים שלי (${topRatedPool.size})", "Play My Top Rated Mix (${topRatedPool.size})"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

// =====================================================================
// PREMIUM FEATURE C: QUICK AUTOMIX, CROSSFADE & SMART SLEEP STUDIO
// =====================================================================
@Composable
fun AutomixTransitionStudioSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("סטודיו Automix, מעברים ועוצמה", "Automix, Crossfade & Loudness Studio"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Spacer(Modifier.height(12.dp))

            Card(
                modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Crossfade", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(if (s.crossfadeSeconds == 0) str.t("כבוי", "Off") else "${s.crossfadeSeconds}s", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Slider(
                            value = s.crossfadeSeconds.toFloat(),
                            onValueChange = { vm.updateSettings(s.copy(crossfadeSeconds = it.toInt())) },
                            valueRange = 0f..12f,
                            colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen, inactiveTrackColor = SpotifyDarkSurface)
                        )
                    }

                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str.t("ניגון ללא הפסקות (Gapless)", "Gapless Playback"), color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(str.t("מעבר רציף באלבומים והופעות חיות", "Zero silence between consecutive tracks"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(checked = s.gaplessPlayback, onCheckedChange = { vm.updateSettings(s.copy(gaplessPlayback = it)) }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }

                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Automix", color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(str.t("מעברים חלקים בין שירים בפלייליסט", "Smooth Spotify-style transitions"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(checked = s.automixEnabled, onCheckedChange = { vm.updateSettings(s.copy(automixEnabled = it)) }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }

                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str.t("נרמול עוצמת קול", "Normalize Volume"), color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(str.t("שומר על עוצמה אחידה בין כל השירים", "Keeps consistent loudness across all tracks"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(checked = s.normalizeVolume, onCheckedChange = { vm.updateSettings(s.copy(normalizeVolume = it)) }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }

                    if (s.normalizeVolume) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(NormalizationLevel.entries) { lvl ->
                                FilterChip(
                                    selected = s.normalizationLevel == lvl,
                                    onClick = { vm.updateSettings(s.copy(normalizationLevel = lvl)) },
                                    label = { Text(lvl.label(isEn), fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(str.t("טיימר שינה מהיר (עם Fade-Out):", "Quick Sleep Timer (with Fade-Out):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(5, 10, 15, 30, 45, 60)) { mins ->
                    FilterChip(
                        selected = state.sleepMinutesLeft == mins,
                        onClick = { vm.setSleepTimer(mins) },
                        label = { Text("$mins ${str.t("דק׳", "m")}", fontSize = 12.sp) }
                    )
                }
                item {
                    FilterChip(
                        selected = state.sleepEndOfTrack,
                        onClick = { vm.setSleepEndOfTrack() },
                        label = { Text(str.t("סוף השיר", "End of Track"), fontSize = 12.sp) }
                    )
                }
                if (state.sleepMinutesLeft != null || state.sleepEndOfTrack) {
                    item {
                        FilterChip(
                            selected = false,
                            onClick = { vm.setSleepTimer(0) },
                            label = { Text(str.t("כבה", "Off"), color = Color(0xFFFF8A80), fontSize = 12.sp) }
                        )
                    }
                }
            }
        }
    }
}
