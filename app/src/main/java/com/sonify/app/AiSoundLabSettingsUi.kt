package com.sonify.app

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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dedicated Settings Panel for the Complete AI Sound Lab & Official Clip API Controls.
 * Exposes every advanced sound-improvement method as its own working switch/control.
 */
@Composable
fun AiSoundLabAdvancedSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val lab by AiSoundLabStore.state.collectAsState()
    LaunchedEffect(Unit) { AiSoundLabStore.ensureLoaded(context) }

    var showLearnedArtists by remember { mutableStateOf(false) }
    val lg = LocalLiquidGlass.current

    fun updateLab(transform: (AiSoundLabSettings) -> AiSoundLabSettings) {
        AiSoundLabStore.update(context, transform)
        vm.onAiSoundLabSettingsChanged()
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str.t("מעבדת שיפור סאונד מתקדמת (AI Sound Lab)", "Advanced AI Sound Lab"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = str.t("כל שיטות עיבוד האודיו המתקדמות בשליטה מלאה", "Full control over every real-time mastering stage"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 1. Cover & Mood Vision Analysis
            LabToggleRow(
                icon = Icons.Rounded.Palette,
                title = str.t("ניתוח אווירה ועטיפת האלבום (Mood Vision)", "Cover Art & Mood Profiling"),
                subtitle = str.t("מזהה אווירה אפלה/אנרגטית/אינטימית מצבעי העטיפה והשיר ומתאים את גוון הצליל", "Reads artwork palette & mood to sculpt tone and stage"),
                checked = lab.coverMoodVisionEnabled
            ) { v -> updateLab { it.copy(coverMoodVisionEnabled = v) } }

            // 2. Dynamic Loudness & Headroom Matching
            LabToggleRow(
                icon = Icons.Rounded.GraphicEq,
                title = str.t("איזון דינמי לפי עוצמת כניסה (Loudness Match)", "Dynamic Loudness & Headroom Match"),
                subtitle = str.t("מרים שירים חלשים ושומר מרווח בטיחות לשירים חזקים למניעת צרידות", "Balances quiet/loud YouTube streams cleanly without clipping"),
                checked = lab.dynamicLoudnessMatchEnabled
            ) { v -> updateLab { it.copy(dynamicLoudnessMatchEnabled = v) } }

            // 3. De-Harshing / Sibilance Control (4kHz–8kHz)
            LabToggleRow(
                icon = Icons.Rounded.Hearing,
                title = str.t("ריכוך חדות בתדרים גבוהים (De-Harshing 4–8kHz)", "High-Frequency De-Harshing (4–8kHz)"),
                subtitle = str.t("מרכך צלילים צורמים ושריקות באוזניות בקבצים מוזרמים", "Tames harsh sibilance on earbuds and compressed audio"),
                checked = lab.deHarshingEnabled
            ) { v -> updateLab { it.copy(deHarshingEnabled = v) } }

            if (lab.deHarshingEnabled) {
                Row(Modifier.fillMaxWidth().padding(start = 34.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עוצמת ריכוך גבוהים", "De-Harshing Amount"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text("${(lab.deHarshingLevel * 100).toInt()}%", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = lab.deHarshingLevel,
                        onValueChange = { v -> updateLab { it.copy(deHarshingLevel = v) } },
                        valueRange = 0.2f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen, inactiveTrackColor = SpotifyCard),
                        modifier = Modifier.padding(start = 28.dp)
                    )
                }
            }

            // 4. Low-Mid Mud Cut (125Hz–250Hz)
            LabToggleRow(
                icon = Icons.Rounded.AutoFixHigh,
                title = str.t("מניעת \"בוץ\" בתדרים נמוכים (Low-Mid Mud Cut)", "Low-Mid Mud Cut (250Hz Cleanup)"),
                subtitle = str.t("מנקה עומס ב-250Hz כשהבס מוגבר כדי שהשירה והכלים יישמעו נקיים", "Carves 250Hz mud during bass boost so vocals stay crisp"),
                checked = lab.lowMidMudCutEnabled
            ) { v -> updateLab { it.copy(lowMidMudCutEnabled = v) } }

            // 5. Drive / Noisy Environment Boost
            LabToggleRow(
                icon = Icons.Rounded.DirectionsCar,
                title = str.t("מצב נסיעה וסביבה רועשת (Dynamics Boost)", "Drive & Noisy Environment Boost"),
                subtitle = str.t("מדגיש פרטים שקטים ושירה בנסיעה באוטובוס, רכב או רחוב רועש", "Lifts quiet musical details & vocals in noisy environments"),
                checked = lab.driveNoisyBoostEnabled
            ) { v -> updateLab { it.copy(driveNoisyBoostEnabled = v) } }

            // 6. Auto Voice / Music Switching
            LabToggleRow(
                icon = Icons.Rounded.RecordVoiceOver,
                title = str.t("אוטומציית קול / מוזיקה (פודקאסטים וספרים)", "Auto Voice / Music Switch"),
                subtitle = str.t("עובר אוטומטית לפרופיל דיבור צלול בפודקאסטים וספרי אודיו וחוזר למוזיקה בשירים", "Automatically uses Voice Clarity for podcasts/books & Music Master for songs"),
                checked = lab.autoVoiceMusicSwitchEnabled
            ) { v -> updateLab { it.copy(autoVoiceMusicSwitchEnabled = v) } }

            // 7. Cleanest Audio Stream Priority
            LabToggleRow(
                icon = Icons.Rounded.HighQuality,
                title = str.t("בחירת זרם האודיו הנקי ביותר מראש", "Cleanest Pure-Audio Stream Priority"),
                subtitle = str.t("מעדיף זרמי AAC/Opus ייעודיים ונקיים על פני זרמי וידאו דחוסים", "Strictly prefers high-bitrate audio/mp4 & audio/webm over muxed streams"),
                checked = lab.cleanestAudioStreamPriority
            ) { v -> updateLab { it.copy(cleanestAudioStreamPriority = v) } }

            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 10.dp))

            // 8. Vocal / Instrumental Spectral Emphasis Selector
            Text(
                text = str.t("הבלטה ספקטרלית (שירה / כלי נגינה):", "Spectral Emphasis (Vocals / Instruments):"),
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(SpectralFocusMode.entries) { focus ->
                    val sel = lab.spectralFocusMode == focus
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .clickable { updateLab { it.copy(spectralFocusMode = focus) } }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = focus.label(isEn),
                            color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 10.dp))

            // 9. Per-Artist Learned Profiles
            LabToggleRow(
                icon = Icons.Rounded.BookmarkAdded,
                title = str.t("למידה ושמירת פרופיל סאונד לפי אמן", "Per-Artist Learned Sound Profiles"),
                subtitle = str.t(
                    "זוכר ומחיל אוטומטית את כיוונון הסאונד המועדף לכל אמן (${lab.learnedArtistProfiles.size} שמורים)",
                    "Remembers & auto-applies your preferred sound per artist (${lab.learnedArtistProfiles.size} saved)"
                ),
                checked = lab.perArtistLearningEnabled
            ) { v -> updateLab { it.copy(perArtistLearningEnabled = v) } }

            val currentArtist = state.currentTrack?.artist
                ?.takeIf { it.isNotBlank() && !it.contains("unknown", true) && it != "אמן לא ידוע" }
            if (lab.perArtistLearningEnabled) {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (currentArtist != null) {
                        Button(
                            onClick = { vm.saveCurrentSoundLabProfileForArtist(currentArtist) },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BookmarkAdded, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                str.t("שמור ל-$currentArtist", "Save for $currentArtist"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (lab.learnedArtistProfiles.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showLearnedArtists = !showLearnedArtists },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyCard),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = if (currentArtist == null) Modifier.fillMaxWidth() else Modifier.weight(0.85f)
                        ) {
                            Text(
                                str.t("נהל אמנים (${lab.learnedArtistProfiles.size})", "Manage (${lab.learnedArtistProfiles.size})"),
                                color = SpotifyWhite,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (showLearnedArtists && lab.learnedArtistProfiles.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f)
                                else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard)
                            )
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        lab.learnedArtistProfiles.values.sortedByDescending { it.updatedAtMs }.forEach { pref ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(pref.displayArtist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${pref.mode.label(isEn)} • ${(pref.strength * 100).toInt()}% • ${pref.spectralFocus.label(isEn)}",
                                        color = SpotifySubtle,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        AiSoundLabStore.removeLearnedArtist(context, pref.artistKey)
                                        vm.onAiSoundLabSettingsChanged()
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        TextButton(
                            onClick = {
                                AiSoundLabStore.clearAllLearnedArtists(context)
                                vm.onAiSoundLabSettingsChanged()
                                showLearnedArtists = false
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(str.t("נקה את כל פרופילי האמנים", "Clear All Artist Profiles"), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Settings Card for API-Powered Official Music Video Matching.
 */
@Composable
fun OfficialClipApiSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val lab by AiSoundLabStore.state.collectAsState()
    LaunchedEffect(Unit) { AiSoundLabStore.ensureLoaded(context) }

    val lg = LocalLiquidGlass.current

    fun updateLab(transform: (AiSoundLabSettings) -> AiSoundLabSettings) {
        AiSoundLabStore.update(context, transform)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.OndemandVideo, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str.t("איתור חכם של קליפים רשמיים דרך API", "API-Powered Official Music Video Finder"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        text = str.t("מושך את שם הקליפ והערוץ הרשמי מה-API גם כשהשם שונה מהשיר", "Resolves exact official clip title & channel via API even for soundtrack/alternate titles"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LabToggleRow(
                icon = Icons.Rounded.AutoAwesome,
                title = str.t("איתור שם הקליפ הרשמי דרך ה-AI API", "Resolve Official Clip Title via AI API"),
                subtitle = str.t("שואל את מודל ה-AI שהגדרת מהו השם והערוץ המדויק של הקליפ הרשמי ביוטיוב", "Uses your configured AI API to identify the exact official YouTube clip title & uploader"),
                checked = lab.aiOfficialClipApiEnabled
            ) { v -> updateLab { it.copy(aiOfficialClipApiEnabled = v) } }

            LabToggleRow(
                icon = Icons.Rounded.MovieFilter,
                title = str.t("איתור מקטלוג הקליפים הרשמי (Apple Music Video API)", "Apple Music Video Official Catalog API"),
                subtitle = str.t("עובד אוטומטית בחינם ללא מפתח API ומאמת קליפים רשמיים ואורך מדויק", "Free zero-key API lookup verifying official music video titles & durations"),
                checked = lab.itunesMusicVideoApiEnabled
            ) { v -> updateLab { it.copy(itunesMusicVideoApiEnabled = v) } }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.clearOfficialVideoLookupCache() },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifyCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.RestartAlt, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("נקה מטמון זיהוי קליפים רשמיים", "Clear Official Clip Lookup Cache"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LabToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Icon(icon, null, tint = if (checked) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.5.sp)
                }
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
