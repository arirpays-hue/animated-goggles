@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

// =====================================================================
// 1. SONIFY PLUS EXPERIENCES PREFERENCES, SEALED BOTTLES & DATA STORE
// =====================================================================

enum class BottleContainerType(val labelHe: String, val labelEn: String, val icon: ImageVector, val accentHex: Long) {
    GLASS_BOTTLE("בקבוק זכוכית", "Glass Bottle", Icons.Rounded.LocalBar, 0xFF1DB954L),
    VINYL_CAPSULE("קפסולת ויניל", "Vinyl Capsule", Icons.Rounded.Album, 0xFF8D67ABL),
    CASSETTE("קלטת רטרו", "Retro Cassette", Icons.Rounded.Radio, 0xFFE8115BL),
    TIME_VAULT("כספת זמן", "Time Vault", Icons.Rounded.LockClock, 0xFF0D73ECL),
    SNOW_GLOBE("כדור שלג", "Snow Globe", Icons.Rounded.AcUnit, 0xFF00ACC1L);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class SealedPlaylistBottle(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val container: BottleContainerType = BottleContainerType.GLASS_BOTTLE,
    val createdAtMs: Long = System.currentTimeMillis(),
    val unlockAtMs: Long,
    val promptNotes: List<String> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val unlockedEarly: Boolean = false
) {
    fun isUnlocked(nowMs: Long = System.currentTimeMillis()): Boolean =
        unlockedEarly || nowMs >= unlockAtMs

    fun daysRemaining(nowMs: Long = System.currentTimeMillis()): Int {
        val rem = (unlockAtMs - nowMs).coerceAtLeast(0L)
        return ((rem + 86_399_999L) / 86_400_000L).toInt()
    }
}

data class SonifyPlusExperiencesPrefs(
    // Smart Offline Downloads (Auto-Sync on Wi-Fi)
    val smartDownloadsEnabled: Boolean = false,
    val smartDownloadsTrackCount: Int = 20,
    val smartDownloadsMaxStorageMb: Int = 1024,

    // Podcast Voice Boost & Per-Show Speed Memory
    val podcastVoiceBoostEnabled: Boolean = true,
    val perShowPodcastSpeedEnabled: Boolean = true,
    val perShowSpeedMap: Map<String, Float> = emptyMap(),

    // Safe Hearing Headphone Volume Limiter
    val safeHearingLimiterEnabled: Boolean = false,
    val safeHearingMaxVolumePct: Int = 85,

    // Individual Excluded Tracks from Taste Profile
    val excludedTrackIds: Set<String> = emptySet(),

    // Sealed Playlist in a Bottle Capsules
    val bottles: List<SealedPlaylistBottle> = emptyList(),

    // Eat This Playlist! High Score
    val eatPlaylistBestScore: Int = 0
)

object SonifyPlusExperiencesStore {
    private const val PREF_NAME = "sonify_plus_experiences_v1"

    private val _prefs = MutableStateFlow(SonifyPlusExperiencesPrefs())
    val prefs: StateFlow<SonifyPlusExperiencesPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifyPlusExperiencesPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val snap = SonifyPlusExperiencesPrefs(
                smartDownloadsEnabled = p.getBoolean("smart_dl_on", false),
                smartDownloadsTrackCount = p.getInt("smart_dl_count", 20).coerceIn(5, 80),
                smartDownloadsMaxStorageMb = p.getInt("smart_dl_max_mb", 1024).coerceIn(250, 8192),
                podcastVoiceBoostEnabled = p.getBoolean("pod_voice_boost", true),
                perShowPodcastSpeedEnabled = p.getBoolean("pod_show_speed_on", true),
                perShowSpeedMap = decodeShowSpeeds(p.getString("pod_show_speeds", "{}") ?: "{}"),
                safeHearingLimiterEnabled = p.getBoolean("safe_hear_on", false),
                safeHearingMaxVolumePct = p.getInt("safe_hear_max_pct", 85).coerceIn(60, 95),
                excludedTrackIds = p.getStringSet("excluded_track_ids", emptySet())?.toSet() ?: emptySet(),
                bottles = decodeBottles(p.getString("sealed_bottles", "[]") ?: "[]"),
                eatPlaylistBestScore = p.getInt("eat_pl_best", 0).coerceAtLeast(0)
            )
            _prefs.value = snap
            loaded = true
            return snap
        }
    }

    fun update(context: Context, transform: (SonifyPlusExperiencesPrefs) -> SonifyPlusExperiencesPrefs): SonifyPlusExperiencesPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        loaded = true
        persist(context, next)
        return next
    }

    private fun persist(context: Context, p: SonifyPlusExperiencesPrefs) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("smart_dl_on", p.smartDownloadsEnabled)
            .putInt("smart_dl_count", p.smartDownloadsTrackCount)
            .putInt("smart_dl_max_mb", p.smartDownloadsMaxStorageMb)
            .putBoolean("pod_voice_boost", p.podcastVoiceBoostEnabled)
            .putBoolean("pod_show_speed_on", p.perShowPodcastSpeedEnabled)
            .putString("pod_show_speeds", encodeShowSpeeds(p.perShowSpeedMap))
            .putBoolean("safe_hear_on", p.safeHearingLimiterEnabled)
            .putInt("safe_hear_max_pct", p.safeHearingMaxVolumePct)
            .putStringSet("excluded_track_ids", p.excludedTrackIds)
            .putString("sealed_bottles", encodeBottles(p.bottles))
            .putInt("eat_pl_best", p.eatPlaylistBestScore)
            .apply()
    }

    fun showKey(artistOrShow: String): String =
        artistOrShow.trim().lowercase().take(48)

    fun getSpeedForShow(context: Context, artistOrShow: String): Float? {
        val cfg = ensureLoaded(context)
        if (!cfg.perShowPodcastSpeedEnabled) return null
        val key = showKey(artistOrShow)
        if (key.isBlank()) return null
        return cfg.perShowSpeedMap[key]
    }

    fun saveSpeedForShow(context: Context, artistOrShow: String, speed: Float) {
        val key = showKey(artistOrShow)
        if (key.isBlank()) return
        val clamped = speed.coerceIn(0.75f, 3.0f)
        update(context) { cur ->
            val m = cur.perShowSpeedMap.toMutableMap()
            m[key] = clamped
            while (m.size > 40) {
                val firstKey = m.keys.firstOrNull { it != key } ?: break
                m.remove(firstKey)
            }
            cur.copy(perShowSpeedMap = m)
        }
    }

    fun toggleExcludedTrack(context: Context, trackId: String): Boolean {
        if (trackId.isBlank()) return false
        var nowExcluded = false
        update(context) { cur ->
            val updated = if (trackId in cur.excludedTrackIds) {
                nowExcluded = false
                cur.excludedTrackIds - trackId
            } else {
                nowExcluded = true
                cur.excludedTrackIds + trackId
            }
            cur.copy(excludedTrackIds = updated)
        }
        return nowExcluded
    }

    fun addBottle(context: Context, bottle: SealedPlaylistBottle) {
        update(context) { cur ->
            cur.copy(bottles = (listOf(bottle) + cur.bottles).take(12))
        }
    }

    fun unlockBottleEarly(context: Context, bottleId: String) {
        update(context) { cur ->
            cur.copy(bottles = cur.bottles.map { if (it.id == bottleId) it.copy(unlockedEarly = true) else it })
        }
    }

    fun deleteBottle(context: Context, bottleId: String) {
        update(context) { cur ->
            cur.copy(bottles = cur.bottles.filterNot { it.id == bottleId })
        }
    }

    fun recordEatPlaylistScore(context: Context, score: Int) {
        if (score <= ensureLoaded(context).eatPlaylistBestScore) return
        update(context) { it.copy(eatPlaylistBestScore = score) }
    }

    fun reloadFromDisk(context: Context) {
        synchronized(this) { loaded = false }
        ensureLoaded(context)
    }

    fun resetToDefaults(context: Context) {
        val cur = ensureLoaded(context)
        // Preserve user's sealed bottles, excluded tracks, per-show speeds & game high score!
        val fresh = SonifyPlusExperiencesPrefs(
            perShowSpeedMap = cur.perShowSpeedMap,
            excludedTrackIds = cur.excludedTrackIds,
            bottles = cur.bottles,
            eatPlaylistBestScore = cur.eatPlaylistBestScore
        )
        _prefs.value = fresh
        loaded = true
        persist(context, fresh)
    }

    private fun encodeShowSpeeds(map: Map<String, Float>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.toDouble()) }
        return obj.toString()
    }

    private fun decodeShowSpeeds(raw: String): Map<String, Float> {
        return runCatching {
            val obj = JSONObject(raw)
            val out = LinkedHashMap<String, Float>()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = obj.optDouble(k, 1.25).toFloat().coerceIn(0.75f, 3.0f)
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun encodeBottles(list: List<SealedPlaylistBottle>): String {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("name", b.name)
                    put("container", b.container.name)
                    put("createdAtMs", b.createdAtMs)
                    put("unlockAtMs", b.unlockAtMs)
                    put("unlockedEarly", b.unlockedEarly)
                    put("promptNotes", JSONArray().apply { b.promptNotes.forEach { put(it) } })
                    put("tracks", AppStatePersistence.encodeTracks(b.tracks))
                }
            )
        }
        return arr.toString()
    }

    private fun decodeBottles(raw: String): List<SealedPlaylistBottle> {
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    val cont = runCatching {
                        BottleContainerType.valueOf(o.optString("container", BottleContainerType.GLASS_BOTTLE.name))
                    }.getOrDefault(BottleContainerType.GLASS_BOTTLE)
                    val notesArr = o.optJSONArray("promptNotes")
                    val notes = buildList {
                        if (notesArr != null) {
                            for (j in 0 until notesArr.length()) {
                                notesArr.optString(j).takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                    }
                    add(
                        SealedPlaylistBottle(
                            id = id,
                            name = o.optString("name", "Time Bottle"),
                            container = cont,
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                            unlockAtMs = o.optLong("unlockAtMs", System.currentTimeMillis()),
                            promptNotes = notes,
                            tracks = AppStatePersistence.decodeTracks(o.optString("tracks", "[]")),
                            unlockedEarly = o.optBoolean("unlockedEarly", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

// =====================================================================
// 2. SONIFY PLUS NICHE MIXES STUDIO ("Mixes for Every Specific Vibe")
// =====================================================================

data class NicheMixBlueprint(
    val id: String,
    val titleHe: String,
    val titleEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val query: String,
    val accentHex: Long,
    val icon: ImageVector
) {
    fun title(isEn: Boolean): String = if (isEn) titleEn else titleHe
    fun subtitle(isEn: Boolean): String = if (isEn) subtitleEn else subtitleHe
}

object SonifyPlusNicheMixCatalog {
    val mixes: List<NicheMixBlueprint> = listOf(
        NicheMixBlueprint("rain_drive", "נסיעת לילה בגשם", "Late Night Rain Drive", "סינת', R&B ובלדות כביש מהיר", "Moody R&B, synth & highway vibes", "late night drive moody R&B The Weeknd Chase Atlantic", 0xFF1E3264L, Icons.Rounded.DirectionsCar),
        NicheMixBlueprint("gym_160", "אימון שיא 160 BPM", "Beast Mode 160 BPM", "קצב גבוה, פונק והיפ-הופ לאימון", "High-energy phonk, rap & workout anthems", "high energy gym workout rap phonk Imagine Dragons", 0xFF8E2424L, Icons.Rounded.FitnessCenter),
        NicheMixBlueprint("israeli_sunset", "שקיעה ישראלית אקוסטית", "Israeli Acoustic Sunset", "גיטרה, חוף וקלאסיקות רגועות", "Warm Israeli acoustic & indie chill", "שקיעה ישראלית אקוסטי ישי ריבו עידן רייכל טונה שקט", 0xFFD84000L, Icons.Rounded.WbTwilight),
        NicheMixBlueprint("pop_2000s", "נוסטלגיית פופ 2000–2015", "00s/10s Pop Nostalgia", "הלהיטים שגדלנו עליהם", "Throwback pop classics & anthems", "2010s pop nostalgia hits OneRepublic Bruno Mars Katy Perry Maroon 5", 0xFFE8115BL, Icons.Rounded.AutoAwesome),
        NicheMixBlueprint("coding_focus", "קוד, לימודים ופוקוס עמוק", "Deep Focus & Coding", "ללא מילים מסיחות • לו-פיי ואלקטרוני", "Flow-state lofi, synthwave & ambient", "coding deep focus instrumental lofi synthwave Tycho", 0xFF006450L, Icons.Rounded.Code),
        NicheMixBlueprint("morning_coffee", "קפה של בוקר שמח", "Happy Morning Coffee", "פופ קליל ואנרגיה טובה לפתיחת יום", "Feel-good acoustic & upbeat pop", "happy morning coffee upbeat feel good pop songs", 0xFFBC5900L, Icons.Rounded.LocalCafe),
        NicheMixBlueprint("heartbreak", "בלדות שובר לב", "Heartbreak Ballads", "שירה מרגשת ופסנתר", "Raw emotional ballads & vocals", "emotional heartbreak ballads Lewis Capaldi Adele Billie Eilish", 0xFF503750L, Icons.Rounded.FavoriteBorder),
        NicheMixBlueprint("gaming_ost", "גיימינג ואנימה אפי", "Epic Gaming & Anime", "פסקולים, Arcane, Cyberpunk ופונק", "Arcane, Cyberpunk & boss-battle energy", "Arcane Cyberpunk Edgerunners gaming soundtrack phonk hits", 0xFF6A1B9AL, Icons.Rounded.SportsEsports),
        NicheMixBlueprint("roadtrip_sing", "שירה בקולי קולות ברכב", "Road Trip Sing-Along", "שירים שכולם מכירים מילה במילה", "Crowd-favorite car sing-along classics", "road trip sing along classic hits Queen Coldplay Bon Jovi", 0xFF0D73ECL, Icons.Rounded.Mic),
        NicheMixBlueprint("shabbat_calm", "רוגע של שישי ושבת", "Calm Weekend Classics", "זמר עברי, פסנתר ונשמה", "Warm Hebrew classics & peaceful melodies", "זמר עברי שקט אריק איינשטיין שלמה ארצי יהודית רביץ", 0xFF00796BL, Icons.Rounded.Spa)
    )
}

@Composable
fun NicheMixesStudioSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var customNicheInput by remember { mutableStateOf("") }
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
                .padding(horizontal = 18.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("מיקסי נישה (Niche Mixes)", "Niche Mixes"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                str.t("בחר רגע או אווירה ספציפית, או הקלד כל נישה שבא לך — ונבנה לך מיקס מיידי", "Pick any specific moment or type your own niche — we'll build a tailored mix immediately"),
                color = SpotifySubtle,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(14.dp))

            // Custom Niche Creator
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = customNicheInput,
                    onValueChange = { customNicheInput = it },
                    placeholder = { Text(str.t("למשל: אימון בוקר ישראלי, ג'אז לבישול...", "e.g. Cooking Jazz, 90s Alt Rock..."), fontSize = 12.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val clean = customNicheInput.trim()
                        if (clean.isNotBlank()) {
                            onDismiss()
                            vm.createNicheMixPlaylist(
                                title = if (isEn) "$clean Mix" else "מיקס • $clean",
                                subtitle = str.t("מיקס נישה מותאם אישית", "Custom Niche Mix"),
                                query = clean,
                                accentHex = 0xFF1DB954L
                            )
                        }
                    },
                    enabled = customNicheInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp),
                    modifier = Modifier.height(52.dp)
                ) {
                    Text(str.t("צור", "Build"), fontWeight = FontWeight.ExtraBold)
                }
            }

            Spacer(Modifier.height(16.dp))
            SonifyPlusNicheMixCatalog.mixes.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { mix ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(112.dp)
                                .then(
                                    if (lg.isActive) {
                                        Modifier.liquidGlassCard(
                                            cornerRadius = 18.dp,
                                            tintColor = Color(mix.accentHex),
                                            tintStrength = 0.42f
                                        )
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                Brush.linearGradient(
                                                    listOf(Color(mix.accentHex), Color(0xFF141414))
                                                )
                                            )
                                    }
                                )
                                .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp) {
                                    onDismiss()
                                    vm.createNicheMixPlaylist(
                                        title = mix.title(isEn),
                                        subtitle = mix.subtitle(isEn),
                                        query = mix.query,
                                        accentHex = mix.accentHex
                                    )
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(mix.icon, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(22.dp))
                            Column {
                                Text(mix.title(isEn), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(mix.subtitle(isEn), color = Color.White.copy(alpha = 0.78f), fontSize = 10.5.sp, maxLines = 2, lineHeight = 13.sp, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// =====================================================================
// 3. "PLAYLIST IN A BOTTLE" (Interactive Time-Locked Capsule!)
// =====================================================================

@Composable
fun PlaylistInABottleSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val ultra by SonifyPlusExperiencesStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPlusExperiencesStore.ensureLoaded(context) }

    var creatingNew by remember { mutableStateOf(ultra.bottles.isEmpty()) }
    var bottleName by remember { mutableStateOf(if (isEn) "My 2027 Music Bottle" else "הבקבוק המוזיקלי שלי") }
    var selectedContainer by remember { mutableStateOf(BottleContainerType.GLASS_BOTTLE) }
    var unlockDays by remember { mutableIntStateOf(90) }
    var selectedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val prompts = remember(isEn) {
        if (isEn) listOf(
            "A song that makes you feel unstoppable",
            "Your current #1 obsession on repeat",
            "A song you want your future self to remember",
            "A song for a late-night drive"
        ) else listOf(
            "שיר שנותן לך תחושת כוח בלתי ניתנת לעצירה",
            "השיר שאתה הכי חורש עליו בתקופה הזו",
            "שיר שתרצה שהאני העתידי שלך יזכור",
            "שיר מושלם לנסיעה לילית"
        )
    }

    val candidatePool = remember(state.likedTracks, state.recentTracks, state.playlists) {
        (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks })
            .filterNot { it.isPodcastOrAudiobook }
            .distinctBy { it.id }
            .take(40)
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
                .padding(horizontal = 18.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("פלייליסט בבקבוק (Playlist in a Bottle)", "Playlist in a Bottle"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.5.sp
                    )
                    Text(
                        str.t("אטום שירים בקפסולה עתידית ופתח אותה בתאריך שתבחר", "Seal songs in a future time capsule and unlock them later"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
                if (ultra.bottles.isNotEmpty()) {
                    FilterChip(
                        selected = creatingNew,
                        onClick = { creatingNew = !creatingNew },
                        label = { Text(if (creatingNew) str.t("הבקבוקים שלי (${ultra.bottles.size})", "My Bottles (${ultra.bottles.size})") else str.t("+ בקבוק חדש", "+ New Bottle"), fontSize = 11.5.sp) }
                    )
                }
            }

            if (!creatingNew && ultra.bottles.isNotEmpty()) {
                ultra.bottles.forEach { bottle ->
                    val unlocked = bottle.isUnlocked()
                    val daysLeft = bottle.daysRemaining()
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                        shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Color(bottle.container.accentHex).copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(bottle.container.icon, null, tint = Color(bottle.container.accentHex), modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bottle.name, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (unlocked) {
                                            str.t("נפתח! • ${bottle.tracks.size} שירים מוכנים להשמעה", "Unlocked! • ${bottle.tracks.size} songs ready")
                                        } else {
                                            str.t("אטום • נפתחת בעוד $daysLeft ימים • ${bottle.tracks.size} שירים", "Sealed • Unlocks in $daysLeft days • ${bottle.tracks.size} songs")
                                        },
                                        color = if (unlocked) SpotifyGreen else SpotifySubtle,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(
                                    onClick = { SonifyPlusExperiencesStore.deleteBottle(context, bottle.id) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, null, tint = SpotifyMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                if (unlocked) {
                                    Button(
                                        onClick = {
                                            onDismiss()
                                            vm.openSealedBottleAsPlaylist(bottle)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(str.t("פתח כפלייליסט ונגן", "Open as Playlist"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            SonifyPlusExperiencesStore.unlockBottleEarly(context, bottle.id)
                                            vm.notifyStatus(str.t("הבקבוק \"${bottle.name}\" נפתח!", "Unlocked \"${bottle.name}\"!"))
                                        },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.LockOpen, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(str.t("פתח מוקדם עכשיו", "Unlock Early Now"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = bottleName,
                    onValueChange = { bottleName = it },
                    label = { Text(str.t("שם הקפסולה / הבקבוק", "Capsule / Bottle Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(str.t("1. בחר כלי קיבול:", "1. Pick your container:"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BottleContainerType.entries) { cont ->
                        FilterChip(
                            selected = selectedContainer == cont,
                            onClick = { selectedContainer = cont },
                            leadingIcon = { Icon(cont.icon, null, modifier = Modifier.size(16.dp)) },
                            label = { Text(cont.label(isEn), fontSize = 11.5.sp) }
                        )
                    }
                }

                Text(str.t("2. מתי הבקבוק ייפתח?", "2. When should it unlock?"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(30 to str.t("חודש", "1 Month"), 90 to str.t("3 חודשים", "3 Months"), 180 to str.t("חצי שנה", "6 Months"), 365 to str.t("שנה (2027)", "1 Year"))) { (days, lbl) ->
                        FilterChip(
                            selected = unlockDays == days,
                            onClick = { unlockDays = days },
                            label = { Text(lbl, fontSize = 12.sp) }
                        )
                    }
                }

                Text(
                    "${str.t("3. בחר שירים לאיטום (${selectedTrackIds.size} נבחרו):", "3. Pick songs to seal (${selectedTrackIds.size} selected):")}",
                    color = SpotifyGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                Text(
                    prompts.joinToString(" • "),
                    color = SpotifySubtle,
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp
                )

                if (candidatePool.isEmpty()) {
                    Text(str.t("אהוב או נגן כמה שירים תחילה כדי לבחור אותם לבקבוק", "Like or play some songs first to pick them"), color = SpotifySubtle, fontSize = 12.sp)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        candidatePool.take(16).forEach { trk ->
                            val picked = trk.id in selectedTrackIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (lg.isActive) {
                                            Modifier.liquidGlassCard(
                                                cornerRadius = 14.dp,
                                                tintColor = if (picked) lgAccent() else Color.White,
                                                tintStrength = if (picked) 0.28f else 0.08f,
                                                activeGlow = picked
                                            )
                                        } else {
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (picked) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyDarkSurface)
                                        }
                                    )
                                    .clickable {
                                        selectedTrackIds = if (picked) selectedTrackIds - trk.id else selectedTrackIds + trk.id
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(38.dp), trackId = trk.id, targetSizePx = 100)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(trk.artist, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(
                                    if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    null,
                                    tint = if (picked) SpotifyGreen else SpotifySubtle,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val chosen = candidatePool.filter { it.id in selectedTrackIds }
                        if (chosen.isEmpty()) {
                            vm.notifyStatus(str.t("בחר לפחות שיר אחד לבקבוק", "Pick at least 1 song for your bottle"))
                            return@Button
                        }
                        val unlockMs = System.currentTimeMillis() + unlockDays.toLong() * 86_400_000L
                        val newBottle = SealedPlaylistBottle(
                            name = bottleName.trim().ifBlank { str.t("הבקבוק שלי", "My Bottle") },
                            container = selectedContainer,
                            unlockAtMs = unlockMs,
                            promptNotes = prompts,
                            tracks = chosen
                        )
                        SonifyPlusExperiencesStore.addBottle(context, newBottle)
                        selectedTrackIds = emptySet()
                        creatingNew = false
                        vm.notifyStatus(str.t("הבקבוק נאטם עם ${chosen.size} שירים ל-$unlockDays ימים!", "Bottle sealed with ${chosen.size} songs for $unlockDays days!"))
                    },
                    enabled = selectedTrackIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("אטום את הבקבוק עכשיו!", "Seal Playlist Bottle!"), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
            }
        }
    }
}

// =====================================================================
// 4. "ONLY YOU" LISTENING PERSONALITY & AUDIO BIRTH CHART
// =====================================================================

private data class ListeningPersonalityResult(
    val code: String,
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String,
    val explorationPct: Int,
    val nightPct: Int,
    val loyaltyPct: Int
)

private fun computeListeningPersonality(
    state: UiState,
    extras: SpotifyPremiumExtrasPrefs
): ListeningPersonalityResult {
    val allTracks = (state.likedTracks + state.recentTracks).distinctBy { it.id }.filterNot { it.isPodcastOrAudiobook }
    val uniqueArtists = allTracks.map { it.artist.trim().lowercase() }.filter { it.isNotBlank() }.distinct().size
    val explorationPct = if (allTracks.isEmpty()) 55 else ((uniqueArtists * 100) / allTracks.size.coerceAtLeast(1)).coerceIn(15, 96)

    val totalClock = (extras.clockMorningMs + extras.clockAfternoonMs + extras.clockEveningMs + extras.clockNightMs).coerceAtLeast(1L)
    val nightPct = if (totalClock <= 1L) 35 else (((extras.clockEveningMs + extras.clockNightMs) * 100L) / totalClock).toInt().coerceIn(5, 98)

    val totalPlays = state.stats.trackPlayCounts.values.sum().coerceAtLeast(1)
    val topTrackPlays = state.stats.trackPlayCounts.values.maxOrNull() ?: 0
    val loyaltyPct = ((topTrackPlays * 100) / totalPlays + 35).coerceIn(20, 96)

    return when {
        nightPct >= 62 -> ListeningPersonalityResult(
            "NLVC",
            "ינשוף הלילה (The Night Owl)",
            "The Night Owl",
            "הקסם המוזיקלי שלך מתעורר בשעות המאוחרות עם אווירה עמוקה וצלילים שמרגיעים את הראש.",
            "Your listening peaks after dark with atmospheric tracks and late-night favorites.",
            explorationPct, nightPct, loyaltyPct
        )
        explorationPct >= 72 -> ListeningPersonalityResult(
            "ENVU",
            "הרפתקן הצלילים (The Voyager)",
            "The Voyager",
            "אתה לא מפסיק לגלות אמנים, ז'אנרים ושירים חדשים — הספרייה שלך מגוונת ורחבה במיוחד.",
            "You constantly explore new artists and scenes, keeping one of the most diverse libraries around.",
            explorationPct, nightPct, loyaltyPct
        )
        loyaltyPct >= 65 -> ListeningPersonalityResult(
            "FTCL",
            "הנאמן (The Devotee)",
            "The Devotee",
            "כשאתה מתאהב בשיר או באמן — אתה מכיר כל מילה וחורש עליו בלופ בלי להפסיק.",
            "When you love an artist or track, you know every lyric and keep it on heavy repeat.",
            explorationPct, nightPct, loyaltyPct
        )
        else -> ListeningPersonalityResult(
            "ETCU",
            "הנוסע בזמן (The Time Traveler)",
            "The Time Traveler",
            "אתה משלב בחכמה בין להיטים עכשוויים לקלאסיקות אהובות מכל התקופות.",
            "You effortlessly blend today's freshest hits with timeless favorites from every era.",
            explorationPct, nightPct, loyaltyPct
        )
    }
}

@Composable
fun OnlyYouPersonalitySheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val extras by SpotifyPremiumExtrasStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SpotifyPremiumExtrasStore.ensureLoaded(context) }

    val personality = remember(state.likedTracks, state.recentTracks, state.stats, extras) {
        computeListeningPersonality(state, extras)
    }
    val rankedArtists = remember(state.stats.artistPlayCounts, state.likedTracks, state.recentTracks) {
        val counts = linkedMapOf<String, Int>()
        state.stats.artistPlayCounts.forEach { (a, c) -> if (a.isNotBlank()) counts[a] = (counts[a] ?: 0) + c * 2 }
        state.likedTracks.forEach { t -> if (t.artist.isNotBlank()) counts[t.artist] = (counts[t.artist] ?: 0) + 3 }
        state.recentTracks.forEach { t -> if (t.artist.isNotBlank()) counts[t.artist] = (counts[t.artist] ?: 0) + 1 }
        counts.entries.sortedByDescending { it.value }.map { it.key }
    }
    val sunArtist = rankedArtists.firstOrNull() ?: str.t("עדיין נאסף", "Discovering...")
    val moonArtist = state.likedTracks.firstOrNull {
        LikedSongsMoodClassifier.matches(it, LikedMoodFilter.EMOTIONAL, state.offlineTrackIds) ||
            LikedSongsMoodClassifier.matches(it, LikedMoodFilter.LATE_NIGHT, state.offlineTrackIds)
    }?.artist ?: rankedArtists.getOrNull(1) ?: sunArtist
    val risingArtist = state.recentTracks.firstOrNull { it.artist != sunArtist && it.artist != moonArtist }?.artist
        ?: rankedArtists.getOrNull(2) ?: sunArtist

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
                .padding(horizontal = 18.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Personality Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp))
                    .background(
                        Brush.linearGradient(
                            if (lg.isActive) listOf(lgSecondary(), Color(0xFF8B3DFF), lgAccent())
                            else listOf(Color(0xFF6A1B9A), Color(0xFFE8115B), omniBeatGlassSafeColor(Color(0xFF1DB954)))
                        )
                    )
                    .then(if (lg.isActive) Modifier.liquidGlassTopBevel(22.dp) else Modifier)
                    .padding(18.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("ONLY YOU • PERSONALITY", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Black)
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(personality.code, color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(if (isEn) personality.titleEn else personality.titleHe, color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(if (isEn) personality.descEn else personality.descHe, color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, lineHeight = 18.sp)
                }
            }

            // Audio Birth Chart (Sun / Moon / Rising)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(str.t("המפה המוזיקלית שלך (Audio Birth Chart)", "Your Audio Birth Chart"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    BirthChartRow(Icons.Rounded.WbSunny, Color(0xFFFFB74D), str.t("שמש (האמן הכי מושמע שלך)", "Sun (Your Top Artist)"), sunArtist) {
                        onDismiss(); vm.openArtistPage(sunArtist, "")
                    }
                    BirthChartRow(Icons.Rounded.NightsStay, Color(0xFF90CAF9), str.t("ירח (האמן הרגשי / הלילי שלך)", "Moon (Emotional & Late-Night Artist)"), moonArtist) {
                        onDismiss(); vm.openArtistPage(moonArtist, "")
                    }
                    BirthChartRow(Icons.Rounded.TrendingUp, SpotifyGreen, str.t("אופק (התגלית החדשה שלך)", "Rising (Newest Artist Discovery)"), risingArtist) {
                        onDismiss(); vm.openArtistPage(risingArtist, "")
                    }
                }
            }

            // Trait Bars
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(str.t("מדדי הטעם שלך", "Your Taste Dimensions"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    PersonalityTraitBar(str.t("גיוון וחקר אמנים חדשים", "Artist Exploration"), personality.explorationPct)
                    PersonalityTraitBar(str.t("האזנת ערב ולילה", "Evening & Night Listening"), personality.nightPct)
                    PersonalityTraitBar(str.t("נאמנות לשירים אהובים", "Repeat Loyalty"), personality.loyaltyPct)
                }
            }
        }
    }
}

@Composable
private fun BirthChartRow(icon: ImageVector, tint: Color, role: String, artist: String, onClick: () -> Unit) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.14f).lgPress(cornerRadius = 14.dp, onClick = onClick)
                else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard).clickable(onClick = onClick)
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(role, color = SpotifySubtle, fontSize = 11.sp)
            Text(artist, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.PlayCircleOutline, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun PersonalityTraitBar(label: String, pct: Int) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Text("$pct%", color = SpotifyGreen, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { (pct / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
            color = SpotifyGreen,
            trackColor = SpotifyCard
        )
    }
}

// =====================================================================
// 5. "EAT THIS PLAYLIST!" SNAKE MINI-GAME!
// =====================================================================

private enum class SnakeDir(val dx: Int, val dy: Int) {
    UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0);
    fun isOpposite(other: SnakeDir): Boolean = dx == -other.dx && dy == -other.dy
}

@Composable
fun EatThisPlaylistGameDialog(
    playlistName: String,
    tracks: List<Track>,
    vm: AppViewModel,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val ultra by SonifyPlusExperiencesStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPlusExperiencesStore.ensureLoaded(context) }

    val gridSize = 14
    var snake by remember { mutableStateOf(listOf(7 to 7, 6 to 7, 5 to 7)) }
    var dir by remember { mutableStateOf(SnakeDir.RIGHT) }
    var nextDir by remember { mutableStateOf(SnakeDir.RIGHT) }
    var food by remember { mutableStateOf(10 to 7) }
    var score by remember { mutableIntStateOf(0) }
    var gameOver by remember { mutableStateOf(false) }
    var currentEatenTrack by remember { mutableStateOf(tracks.firstOrNull()) }

    fun spawnFood(body: List<Pair<Int, Int>>): Pair<Int, Int> {
        val occupied = body.toSet()
        val free = buildList {
            for (x in 0 until gridSize) for (y in 0 until gridSize) {
                if ((x to y) !in occupied) add(x to y)
            }
        }
        return if (free.isEmpty()) 0 to 0 else free[Random.nextInt(free.size)]
    }

    fun restartGame() {
        snake = listOf(7 to 7, 6 to 7, 5 to 7)
        dir = SnakeDir.RIGHT
        nextDir = SnakeDir.RIGHT
        food = spawnFood(snake)
        score = 0
        gameOver = false
    }

    LaunchedEffect(gameOver) {
        if (gameOver) return@LaunchedEffect
        while (!gameOver) {
            val tickMs = (175L - score * 4L).coerceAtLeast(85L)
            delay(tickMs)
            val activeDir = nextDir
            dir = activeDir
            val head = snake.first()
            val newHead = (head.first + activeDir.dx) to (head.second + activeDir.dy)
            val hitWall = newHead.first !in 0 until gridSize || newHead.second !in 0 until gridSize
            val hitSelf = newHead in snake.dropLast(1)
            if (hitWall || hitSelf) {
                gameOver = true
                SonifyPlusExperiencesStore.recordEatPlaylistScore(context, score)
            } else {
                val ate = newHead == food
                val nextSnake = if (ate) listOf(newHead) + snake else listOf(newHead) + snake.dropLast(1)
                snake = nextSnake
                if (ate) {
                    score++
                    SonifyPlusExperiencesStore.recordEatPlaylistScore(context, score)
                    food = spawnFood(nextSnake)
                    if (tracks.isNotEmpty()) {
                        val trk = tracks[(score - 1) % tracks.size]
                        currentEatenTrack = trk
                        vm.playTrack(trk, tracks, autoPlay = true)
                    }
                }
            }
        }
    }

    val lg = LocalLiquidGlass.current
    val snakeAccent = lgAccent()
    val snakeHeadColor = if (lg.isActive) Color.White else omniBeatGlassSafeColor(Color(0xFF2EFF7B))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintStrength = 0.24f) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 22.dp),
            color = if (lg.isActive) lgSheetBg() else Color(0xFF101513)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Eat This Playlist!" else "אכול את הפלייליסט!",
                            color = SpotifyGreen,
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp
                        )
                        Text(playlistName, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${if (isEn) "Score" else "ניקוד"}: $score", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            Text("${if (isEn) "Best" else "שיא"}: ${maxOf(score, ultra.eatPlaylistBestScore)}", color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Current Track Banner
                currentEatenTrack?.let { trk ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpotifyDarkSurface)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(34.dp), trackId = trk.id, targetSizePx = 96)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(trk.artist, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Rounded.MusicNote, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Interactive Swipeable Game Board
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (lg.isActive) Color(0xFF060B16) else Color(0xFF0A0E0C))
                        .border(1.5.dp, snakeAccent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            var dragX = 0f
                            var dragY = 0f
                            detectDragGestures(
                                onDragStart = { dragX = 0f; dragY = 0f },
                                onDrag = { _, dragAmount ->
                                    dragX += dragAmount.x
                                    dragY += dragAmount.y
                                    if (abs(dragX) > 26f || abs(dragY) > 26f) {
                                        val cand = if (abs(dragX) > abs(dragY)) {
                                            if (dragX > 0) SnakeDir.RIGHT else SnakeDir.LEFT
                                        } else {
                                            if (dragY > 0) SnakeDir.DOWN else SnakeDir.UP
                                        }
                                        if (!cand.isOpposite(dir)) nextDir = cand
                                        dragX = 0f
                                        dragY = 0f
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                        val cellW = size.width / gridSize
                        val cellH = size.height / gridSize
                        // Subtle grid dots
                        for (gx in 0 until gridSize) {
                            for (gy in 0 until gridSize) {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.04f),
                                    radius = 1.6f,
                                    center = Offset((gx + 0.5f) * cellW, (gy + 0.5f) * cellH)
                                )
                            }
                        }
                        // Glowing Food Orb (next song!)
                        val fx = (food.first + 0.5f) * cellW
                        val fy = (food.second + 0.5f) * cellH
                        drawCircle(color = Color(0xFFFF4081).copy(alpha = 0.30f), radius = cellW * 0.56f, center = Offset(fx, fy))
                        drawCircle(color = Color(0xFFFF4081), radius = cellW * 0.36f, center = Offset(fx, fy))

                        // Brand-Matched Snake
                        snake.forEachIndexed { i, (sx, sy) ->
                            val alpha = (1f - (i * 0.03f)).coerceIn(0.45f, 1f)
                            drawRoundRect(
                                color = if (i == 0) snakeHeadColor else snakeAccent.copy(alpha = alpha),
                                topLeft = Offset(sx * cellW + 2f, sy * cellH + 2f),
                                size = Size(cellW - 4f, cellH - 4f),
                                cornerRadius = CornerRadius(cellW * 0.3f, cellH * 0.3f)
                            )
                        }
                    }

                    if (gameOver) {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.85f))
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(if (isEn) "Game Over!" else "המשחק הסתיים!", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("${if (isEn) "Songs Eaten" else "שירים שנאכלו"}: $score", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { restartGame() },
                                colors = ButtonDefaults.buttonColors(containerColor = snakeAccent, contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(if (isEn) "Play Again" else "שחק שוב", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Crisp D-Pad controls (in addition to swipe!)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalIconButton(onClick = { if (!SnakeDir.UP.isOpposite(dir)) nextDir = SnakeDir.UP }) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Up", tint = SpotifyWhite)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(38.dp)) {
                        FilledTonalIconButton(onClick = { if (!SnakeDir.LEFT.isOpposite(dir)) nextDir = SnakeDir.LEFT }) {
                            Icon(Icons.Rounded.KeyboardArrowLeft, "Left", tint = SpotifyWhite)
                        }
                        FilledTonalIconButton(onClick = { if (!SnakeDir.RIGHT.isOpposite(dir)) nextDir = SnakeDir.RIGHT }) {
                            Icon(Icons.Rounded.KeyboardArrowRight, "Right", tint = SpotifyWhite)
                        }
                    }
                    FilledTonalIconButton(onClick = { if (!SnakeDir.DOWN.isOpposite(dir)) nextDir = SnakeDir.DOWN }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Down", tint = SpotifyWhite)
                    }
                }
            }
        }
    }
}

// =====================================================================
// 6. EXTRA SETTINGS CARDS FOR SONIFY PLUS PAGE
// =====================================================================

@Composable
fun SonifyPlusExperiencesSettingsExtension(
    state: UiState,
    vm: AppViewModel,
    onOpenNicheMixes: () -> Unit,
    onOpenBottle: () -> Unit,
    onOpenOnlyYou: () -> Unit,
    onOpenEatPlaylist: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val ultra by SonifyPlusExperiencesStore.prefs.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SonifyPlusExperiencesStore.ensureLoaded(context) }

    fun updateU(transform: (SonifyPlusExperiencesPrefs) -> SonifyPlusExperiencesPrefs) {
        SonifyPlusExperiencesStore.update(context, transform)
        vm.applyEffectiveAudioSettings()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // Sonify Plus Signature Experiences Hub
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str.t("חוויות OmniBeat Plus בלעדיות", "Exclusive OmniBeat Plus Experiences"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UltraActionPill(Icons.Rounded.AutoAwesome, str.t("מיקסי נישה", "Niche Mixes"), Modifier.weight(1f), onOpenNicheMixes)
                    UltraActionPill(Icons.Rounded.LocalBar, str.t("פלייליסט בבקבוק", "Bottle (${ultra.bottles.size})"), Modifier.weight(1f), onOpenBottle)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UltraActionPill(Icons.Rounded.Psychology, str.t("אישיות ומפה", "Only You"), Modifier.weight(1f), onOpenOnlyYou)
                    UltraActionPill(Icons.Rounded.SportsEsports, str.t("אכול פלייליסט!", "Eat Playlist!"), Modifier.weight(1f), onOpenEatPlaylist)
                }
            }
        }

        // Smart Offline Downloads & Storage Guard
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(str.t("הורדות חכמות אוטומטיות (Smart Downloads)", "Smart Offline Downloads (Auto-Sync)"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                UltraSwitchRow(
                    str.t("הורדה חכמה אוטומטית על Wi-Fi", "Auto-Download Top Songs on Wi-Fi"),
                    str.t("שומר אוטומטית את השירים המושמעים והאהובים ביותר להאזנה אופליין ללא חיבור", "Automatically keeps your most-played & liked tracks synced offline on Wi-Fi"),
                    ultra.smartDownloadsEnabled
                ) { on -> updateU { it.copy(smartDownloadsEnabled = on) } }

                if (ultra.smartDownloadsEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Text("${str.t("כמות שירים לסנכרון אוטומטי:", "Songs to auto-sync:")} ${ultra.smartDownloadsTrackCount}", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                        items(listOf(10, 20, 35, 50)) { cnt ->
                            FilterChip(
                                selected = ultra.smartDownloadsTrackCount == cnt,
                                onClick = { updateU { it.copy(smartDownloadsTrackCount = cnt) } },
                                label = { Text("$cnt", fontSize = 12.sp) }
                            )
                        }
                    }
                    Text("${str.t("תקרת אחסון להורדות חכמות:", "Storage cap:")} ${if (ultra.smartDownloadsMaxStorageMb >= 1024) "${ultra.smartDownloadsMaxStorageMb / 1024}GB" else "${ultra.smartDownloadsMaxStorageMb}MB"}", color = SpotifySubtle, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                        items(listOf(512 to "500MB", 1024 to "1GB", 2048 to "2GB", 5120 to "5GB")) { (mb, lbl) ->
                            FilterChip(
                                selected = ultra.smartDownloadsMaxStorageMb == mb,
                                onClick = { updateU { it.copy(smartDownloadsMaxStorageMb = mb) } },
                                label = { Text(lbl, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { vm.runSmartOfflineDownloadsNow() },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.DownloadForOffline, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("סנכרן הורדות חכמות עכשיו", "Sync Smart Downloads Now"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Podcast Voice Boost, Per-Show Speed & Safe Hearing Headphone Limiter
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(str.t("שמע חכם, הגנת שמיעה ופודקאסטים", "Smart Audio, Safe Hearing & Podcasts"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                UltraSwitchRow(
                    str.t("הגברת קול דוברים בפודקאסטים (Voice Boost)", "Podcast Voice Boost (Dialogue Clarity)"),
                    str.t("מנקה רעשי רקע נמוכים ומחדד את קול המגיש אוטומטית בפרקי פודקאסט וספרי שמע", "Cuts low rumble and lifts speech clarity automatically during podcasts & audiobooks"),
                    ultra.podcastVoiceBoostEnabled
                ) { on -> updateU { it.copy(podcastVoiceBoostEnabled = on) } }

                UltraSwitchRow(
                    str.t("זיכרון מהירות נפרד לכל תוכנית פודקאסט", "Per-Show Podcast Speed Memory"),
                    str.t("זוכר אוטומטית מהירות שונה לכל פודקאסט (שמורים כעת: ${ultra.perShowSpeedMap.size})", "Remembers a custom playback speed for each podcast show (${ultra.perShowSpeedMap.size} saved)"),
                    ultra.perShowPodcastSpeedEnabled
                ) { on -> updateU { it.copy(perShowPodcastSpeedEnabled = on) } }

                UltraSwitchRow(
                    str.t("הגנת שמיעה חכמה לאוזניות (Safe Hearing Limiter)", "Safe Hearing Headphone Volume Limiter"),
                    str.t("מגביל אוטומטית את עוצמת השמע באוזניות וב-Bluetooth כדי להגן על האוזניים", "Caps maximum headphone/Bluetooth volume automatically to protect your hearing"),
                    ultra.safeHearingLimiterEnabled
                ) { on -> updateU { it.copy(safeHearingLimiterEnabled = on) } }

                if (ultra.safeHearingLimiterEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Text("${str.t("תקרת ווליום בטוחה לאוזניות:", "Max safe headphone volume:")} ${ultra.safeHearingMaxVolumePct}%", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        items(listOf(70, 80, 85, 90)) { pct ->
                            FilterChip(
                                selected = ultra.safeHearingMaxVolumePct == pct,
                                onClick = { updateU { it.copy(safeHearingMaxVolumePct = pct) } },
                                label = { Text("$pct%", fontSize = 12.sp) }
                            )
                        }
                    }
                }

                if (ultra.excludedTrackIds.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            updateU { it.copy(excludedTrackIds = emptySet()) }
                            vm.notifyStatus(str.t("כל השירים שהוחרגו הוחזרו לפרופיל הטעם", "Restored all excluded tracks to taste profile"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            str.t("שחזר שירים בודדים שהוחרגו מטעם (${ultra.excludedTrackIds.size})", "Restore Excluded Single Tracks (${ultra.excludedTrackIds.size})"),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UltraActionPill(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = modifier
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.16f).lgPress(cornerRadius = 16.dp, onClick = onClick)
                else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard).clickable(onClick = onClick)
            )
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun UltraSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
