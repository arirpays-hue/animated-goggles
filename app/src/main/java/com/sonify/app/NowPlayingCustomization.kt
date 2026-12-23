package com.sonify.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User checklist controlling which non-essential buttons & cards appear on the Now Playing screen.
 * Essential core controls (Play/Pause, Skip, Seek Bar, Like, Shuffle/Repeat, Devices, Queue, Back, 3-dots)
 * ALWAYS remain visible.
 */
data class NowPlayingVisibilityPrefs(
    // Top bar & artwork overlays
    val showSpeedButton: Boolean = true,
    val showSleepTimerButton: Boolean = true,
    val showVideoSwitchChip: Boolean = true,
    val showDownloadButton: Boolean = true,

    // Bottom utility toolbar icons
    val showQrButton: Boolean = true,
    val showShareButton: Boolean = true,
    val showAbLoopButton: Boolean = true,
    val showAmbientButton: Boolean = true,
    val showBookmarksButton: Boolean = true,
    val showKaraokeStudioButton: Boolean = true,
    val showSongNotesButton: Boolean = true,
    val showAutomixQuickButton: Boolean = false,
    val showWorkoutCommuteDeckButton: Boolean = true,

    // Cards below the player controls
    val showLyricsCard: Boolean = true,
    val showExploreArtistCard: Boolean = true,
    val showAboutArtistCard: Boolean = true,
    val showLiveEventsCard: Boolean = true,
    val showCreditsCard: Boolean = true,
    val showMoreAboutArtistCard: Boolean = true
) {
    fun enabledCount(): Int = listOf(
        showSpeedButton, showSleepTimerButton, showVideoSwitchChip, showDownloadButton,
        showQrButton, showShareButton, showAbLoopButton, showAmbientButton,
        showBookmarksButton, showKaraokeStudioButton, showSongNotesButton, showAutomixQuickButton,
        showWorkoutCommuteDeckButton,
        showLyricsCard, showExploreArtistCard, showAboutArtistCard,
        showLiveEventsCard, showCreditsCard, showMoreAboutArtistCard
    ).count { it }

    companion object {
        const val TOTAL_OPTIONS = 19

        fun minimalPreset() = NowPlayingVisibilityPrefs(
            showSpeedButton = false,
            showSleepTimerButton = true,
            showVideoSwitchChip = true,
            showDownloadButton = true,
            showQrButton = false,
            showShareButton = true,
            showAbLoopButton = false,
            showAmbientButton = false,
            showBookmarksButton = false,
            showKaraokeStudioButton = false,
            showSongNotesButton = false,
            showAutomixQuickButton = false,
            showWorkoutCommuteDeckButton = false,
            showLyricsCard = true,
            showExploreArtistCard = false,
            showAboutArtistCard = true,
            showLiveEventsCard = false,
            showCreditsCard = false,
            showMoreAboutArtistCard = false
        )

        fun allEnabledPreset() = NowPlayingVisibilityPrefs(
            showSpeedButton = true,
            showSleepTimerButton = true,
            showVideoSwitchChip = true,
            showDownloadButton = true,
            showQrButton = true,
            showShareButton = true,
            showAbLoopButton = true,
            showAmbientButton = true,
            showBookmarksButton = true,
            showKaraokeStudioButton = true,
            showSongNotesButton = true,
            showAutomixQuickButton = true,
            showWorkoutCommuteDeckButton = true,
            showLyricsCard = true,
            showExploreArtistCard = true,
            showAboutArtistCard = true,
            showLiveEventsCard = true,
            showCreditsCard = true,
            showMoreAboutArtistCard = true
        )
    }
}

object NowPlayingVisibilityStore {
    private const val PREF_NAME = "sonify_now_playing_visibility_v1"

    private val _prefs = MutableStateFlow(NowPlayingVisibilityPrefs())
    val prefs: StateFlow<NowPlayingVisibilityPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): NowPlayingVisibilityPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val parsed = NowPlayingVisibilityPrefs(
                showSpeedButton = p.getBoolean("speed_btn", true),
                showSleepTimerButton = p.getBoolean("sleep_btn", true),
                showVideoSwitchChip = p.getBoolean("video_chip", true),
                showDownloadButton = p.getBoolean("dl_btn", true),
                showQrButton = p.getBoolean("qr_btn", true),
                showShareButton = p.getBoolean("share_btn", true),
                showAbLoopButton = p.getBoolean("ab_loop_btn", true),
                showAmbientButton = p.getBoolean("ambient_btn", true),
                showBookmarksButton = p.getBoolean("bookmarks_btn", true),
                showKaraokeStudioButton = p.getBoolean("karaoke_btn", true),
                showSongNotesButton = p.getBoolean("notes_btn", true),
                showAutomixQuickButton = p.getBoolean("automix_btn", false),
                showWorkoutCommuteDeckButton = p.getBoolean("workout_deck_btn", true),
                showLyricsCard = p.getBoolean("lyrics_card", true),
                showExploreArtistCard = p.getBoolean("explore_card", true),
                showAboutArtistCard = p.getBoolean("about_card", true),
                showLiveEventsCard = p.getBoolean("events_card", true),
                showCreditsCard = p.getBoolean("credits_card", true),
                showMoreAboutArtistCard = p.getBoolean("more_card", true)
            )
            _prefs.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (NowPlayingVisibilityPrefs) -> NowPlayingVisibilityPrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
    }

    fun replace(context: Context, next: NowPlayingVisibilityPrefs) {
        _prefs.value = next
        loaded = true
        persist(context, next)
    }

    private fun persist(context: Context, s: NowPlayingVisibilityPrefs) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("speed_btn", s.showSpeedButton)
            .putBoolean("sleep_btn", s.showSleepTimerButton)
            .putBoolean("video_chip", s.showVideoSwitchChip)
            .putBoolean("dl_btn", s.showDownloadButton)
            .putBoolean("qr_btn", s.showQrButton)
            .putBoolean("share_btn", s.showShareButton)
            .putBoolean("ab_loop_btn", s.showAbLoopButton)
            .putBoolean("ambient_btn", s.showAmbientButton)
            .putBoolean("bookmarks_btn", s.showBookmarksButton)
            .putBoolean("karaoke_btn", s.showKaraokeStudioButton)
            .putBoolean("notes_btn", s.showSongNotesButton)
            .putBoolean("automix_btn", s.showAutomixQuickButton)
            .putBoolean("workout_deck_btn", s.showWorkoutCommuteDeckButton)
            .putBoolean("lyrics_card", s.showLyricsCard)
            .putBoolean("explore_card", s.showExploreArtistCard)
            .putBoolean("about_card", s.showAboutArtistCard)
            .putBoolean("events_card", s.showLiveEventsCard)
            .putBoolean("credits_card", s.showCreditsCard)
            .putBoolean("more_card", s.showMoreAboutArtistCard)
            .apply()
    }
}

private data class NowPlayingChecklistItem(
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String,
    val icon: ImageVector,
    val isChecked: (NowPlayingVisibilityPrefs) -> Boolean,
    val onToggle: (NowPlayingVisibilityPrefs, Boolean) -> NowPlayingVisibilityPrefs
)

/**
 * Interactive Checklist Card inside Settings -> UI & Interface allowing the user
 * to pick exactly which non-essential controls and cards appear on the Now Playing screen.
 */
@Composable
fun NowPlayingVisibilityChecklistCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by NowPlayingVisibilityStore.prefs.collectAsState()
    LaunchedEffect(Unit) { NowPlayingVisibilityStore.ensureLoaded(context) }

    var expanded by remember { mutableStateOf(false) }

    val toolbarItems = remember {
        listOf(
            NowPlayingChecklistItem(
                "צלילי רקע לשינה וריכוז", "Ambient Sleep & Focus Soundscapes",
                "כפתור העלה (גשם, רעש ורוד/חום, גלי ים) בסרגל התחתון", "Leaf button for offline rain/noise/ocean sounds",
                Icons.Rounded.Spa, { it.showAmbientButton }, { p, v -> p.copy(showAmbientButton = v) }
            ),
            NowPlayingChecklistItem(
                "לופ A-B ותרגול קטע בשיר", "A-B Loop & Practice Studio",
                "כפתור קביעת נקודות A ו-B לחזרה על קטע בשיר", "Set custom A-B loop section inside any song",
                Icons.Rounded.RepeatOn, { it.showAbLoopButton }, { p, v -> p.copy(showAbLoopButton = v) }
            ),
            NowPlayingChecklistItem(
                "סימניות רגעים בשיר", "Moment Bookmarks",
                "שמירת חותמות זמן אהובות וקפיצה ישירה אליהן", "Save favorite timestamps & jump back anytime",
                Icons.Rounded.BookmarkAdd, { it.showBookmarksButton }, { p, v -> p.copy(showBookmarksButton = v) }
            ),
            NowPlayingChecklistItem(
                "קריוקי ומיקסר שירה (Sing-Along)", "Sing-Along / Karaoke Vocal Mixer",
                "הנמכת או הבלטת קול הזמר בסגנון Spotify Karaoke", "Spotify-style vocal boost or karaoke vocal cut",
                Icons.Rounded.Mic, { it.showKaraokeStudioButton }, { p, v -> p.copy(showKaraokeStudioButton = v) }
            ),
            NowPlayingChecklistItem(
                "דירוג כוכבים והערה אישית לשיר", "5-Star Rating & Personal Song Notes",
                "דירוג 1–5 כוכבים, תגיות אווירה והערה פרטית לשיר", "Rate songs 1–5 stars with mood tags & notes",
                Icons.Rounded.Star, { it.showSongNotesButton }, { p, v -> p.copy(showSongNotesButton = v) }
            ),
            NowPlayingChecklistItem(
                "סטודיו Automix ומעברים מהיר", "Quick Automix & Crossfade Studio",
                "גישה מהירה ל-Crossfade, נרמול וטיימר שינה מהנגן", "Fast access to Crossfade, Automix & Sleep Timer",
                Icons.Rounded.Tune, { it.showAutomixQuickButton }, { p, v -> p.copy(showAutomixQuickButton = v) }
            ),
            NowPlayingChecklistItem(
                "מצב נהיגה ואימון מהיר (Quick-Deck)", "Workout & Commute Quick-Deck",
                "מסך צף עם כפתורים מוגדלים, דילוג ±15s/±30s ונעילת כיס", "Oversized controls, ±15s/±30s skip & pocket touch lock",
                Icons.Rounded.DirectionsCar, { it.showWorkoutCommuteDeckButton }, { p, v -> p.copy(showWorkoutCommuteDeckButton = v) }
            ),
            NowPlayingChecklistItem(
                "כפתור קוד QR לשיר", "Song QR Code Button",
                "יצירה ושיתוף קוד QR ישיר לשיר", "Show QR code icon in the bottom toolbar",
                Icons.Rounded.QrCode2, { it.showQrButton }, { p, v -> p.copy(showQrButton = v) }
            ),
            NowPlayingChecklistItem(
                "כפתור שיתוף", "Share Button",
                "כפתור שיתוף קישור לשיר בסרגל התחתון", "Show share icon in the bottom toolbar",
                Icons.Rounded.Share, { it.showShareButton }, { p, v -> p.copy(showShareButton = v) }
            ),
            NowPlayingChecklistItem(
                "מהירות ניגון (1.0x) בסרגל העליון", "Playback Speed (1.0x) in Top Bar",
                "קיצור דרך לשינוי מהירות השיר בראש המסך", "Quick speed button in the top bar",
                Icons.Rounded.Speed, { it.showSpeedButton }, { p, v -> p.copy(showSpeedButton = v) }
            ),
            NowPlayingChecklistItem(
                "טיימר שינה (ירח) בסרגל העליון", "Sleep Timer (Moon) in Top Bar",
                "קיצור דרך לטיימר שינה בראש מסך השיר", "Quick sleep timer button in top bar",
                Icons.Rounded.Bedtime, { it.showSleepTimerButton }, { p, v -> p.copy(showSleepTimerButton = v) }
            ),
            NowPlayingChecklistItem(
                "כפתור מעבר לקליפ על העטיפה", "Switch to Video Chip on Artwork",
                "הכפתור הצף על תמונת השיר למעבר לווידאו", "Floating 'Switch to Video' pill on artwork",
                Icons.Rounded.OndemandVideo, { it.showVideoSwitchChip }, { p, v -> p.copy(showVideoSwitchChip = v) }
            ),
            NowPlayingChecklistItem(
                "כפתור הורדה לאופליין ליד השיר", "Offline Download Button by Title",
                "טבעת ההורדה ליד שם השיר וכפתור הלייק", "Download ring next to song title & Like",
                Icons.Rounded.DownloadForOffline, { it.showDownloadButton }, { p, v -> p.copy(showDownloadButton = v) }
            )
        )
    }

    val cardItems = remember {
        listOf(
            NowPlayingChecklistItem(
                "כרטיס מילים מסונכרנות", "Synced Lyrics Card",
                "תצוגת המילים המסונכרנות ותרגום מתחת לנגן", "Synced lyrics & translation card below player",
                Icons.Rounded.Lyrics, { it.showLyricsCard }, { p, v -> p.copy(showLyricsCard = v) }
            ),
            NowPlayingChecklistItem(
                "כרטיס מידע נוסף ודגימות שיר", "Explore Artist & Samples Card",
                "3 כרטיסי דגימות (שירים של האמן, דומה לאמן/שיר)", "3 quick sample discovery cards below lyrics",
                Icons.Rounded.Explore, { it.showExploreArtistCard }, { p, v -> p.copy(showExploreArtistCard = v) }
            ),
            NowPlayingChecklistItem(
                "כרטיס מידע על האמן", "About the Artist Card",
                "תמונת אמן, ביוגרפיה, מעקב ורדיו אמן", "Artist bio, photo, follow & artist radio card",
                Icons.Rounded.Person, { it.showAboutArtistCard }, { p, v -> p.copy(showAboutArtistCard = v) }
            ),
            NowPlayingChecklistItem(
                "כרטיס אירועים חיים והופעות", "Live Events & Concerts Card",
                "כרטיס הופעות וכרטיסים קרובים של האמן", "Upcoming concerts & ticket finder card",
                Icons.Rounded.Event, { it.showLiveEventsCard }, { p, v -> p.copy(showLiveEventsCard = v) }
            ),
            NowPlayingChecklistItem(
                "כרטיס קרדיטים ופרופיל שמע", "Credits & Audio Engine Card",
                "כותבים, מפיקים, איכות שמע וכיוונון מכשיר", "Songwriters, producers, bitrate & device badge",
                Icons.Rounded.Info, { it.showCreditsCard }, { p, v -> p.copy(showCreditsCard = v) }
            ),
            NowPlayingChecklistItem(
                "כרטיס עוד מידע (ראיונות ופרקים)", "More About Artist (Episodes) Card",
                "ראיונות ופרקי פודקאסט קשורים לאמן", "Related interviews & podcast episodes card",
                Icons.Rounded.Podcasts, { it.showMoreAboutArtistCard }, { p, v -> p.copy(showMoreAboutArtistCard = v) }
            )
        )
    }

    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Checklist, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("רשימת סימון למסך השיר (התאמה אישית)", "Now Playing Screen Checklist"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            str.t(
                                "${prefs.enabledCount()} מתוך ${NowPlayingVisibilityPrefs.TOTAL_OPTIONS} אפשרויות לא חיוניות מוצגות",
                                "${prefs.enabledCount()} of ${NowPlayingVisibilityPrefs.TOTAL_OPTIONS} optional items shown"
                            ),
                            color = SpotifyGreen,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Expand",
                    tint = SpotifyWhite
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(
                        str.t(
                            "סמן בדיוק אילו כפתורים וכרטיסים לא חיוניים יופיעו במסך הנגן (שליטת הניגון הבסיסית, הלייק, המכשירים והתור תמיד נשארים):",
                            "Check which optional buttons & cards appear on the Now Playing screen (core playback, like, devices & queue always stay):"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )

                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            OutlinedButton(
                                onClick = {
                                    NowPlayingVisibilityStore.replace(context, NowPlayingVisibilityPrefs.minimalPreset())
                                    vm.notifyStatus(str.t("הוחל מצב מסך שיר מינימליסטי נקי", "Minimal Now Playing preset applied"))
                                },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(str.t("מינימליסטי נקי", "Minimal Clean"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    NowPlayingVisibilityStore.replace(context, NowPlayingVisibilityPrefs())
                                    vm.notifyStatus(str.t("הוחל מצב ברירת מחדל מאוזן", "Default balanced preset applied"))
                                },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyCard),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(str.t("ברירת מחדל", "Default"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    NowPlayingVisibilityStore.replace(context, NowPlayingVisibilityPrefs.allEnabledPreset())
                                    vm.notifyStatus(str.t("כל האפשרויות הופעלו במסך השיר", "All Now Playing options enabled"))
                                },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyCard),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(str.t("סמן הכל", "Select All"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(str.t("כפתורים בסרגל ובנגן:", "Player & Toolbar Buttons:"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    Spacer(Modifier.height(6.dp))
                    toolbarItems.forEach { item ->
                        val checked = item.isChecked(prefs)
                        ChecklistOptionRow(
                            icon = item.icon,
                            title = if (isEn) item.titleEn else item.titleHe,
                            subtitle = if (isEn) item.descEn else item.descHe,
                            checked = checked,
                            onCheckedChange = { v ->
                                NowPlayingVisibilityStore.update(context) { cur -> item.onToggle(cur, v) }
                            }
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(str.t("כרטיסים מתחת לנגן:", "Cards Below Player:"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    Spacer(Modifier.height(6.dp))
                    cardItems.forEach { item ->
                        val checked = item.isChecked(prefs)
                        ChecklistOptionRow(
                            icon = item.icon,
                            title = if (isEn) item.titleEn else item.titleHe,
                            subtitle = if (isEn) item.descEn else item.descHe,
                            checked = checked,
                            onCheckedChange = { v ->
                                NowPlayingVisibilityStore.update(context) { cur -> item.onToggle(cur, v) }
                            }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { expanded = false },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("סיום בחירת אפשרויות מסך השיר", "Finish Now Playing Checklist"), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChecklistOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .then(
                if (lg.isActive) {
                    Modifier.liquidGlassCard(
                        cornerRadius = 14.dp,
                        tintColor = if (checked) lgAccent() else Color.White,
                        tintStrength = if (checked) 0.22f else 0.08f
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (checked) omniBeatGlassSafeColor(Color(0xFF172B22)) else SpotifyCard)
                }
            )
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = lgAccent(),
                checkmarkColor = lgOnAccent(),
                uncheckedColor = SpotifySubtle
            )
        )
        Spacer(Modifier.width(4.dp))
        Icon(icon, null, tint = if (checked) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 10.5.sp, lineHeight = 14.sp)
        }
    }
}
