@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AndroidAutoAndIntegrationsSettingsContent(
    state: UiState,
    vm: AppViewModel,
    onOpenQuickDriveDeck: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn

    val prefs by SonifyAndroidAutoStore.prefs.collectAsState()
    val connectedClients by SonifyCarRuntimeBridge.activeConnectedCarClients.collectAsState()
    var companionRefreshTick by remember { mutableIntStateOf(0) }
    val companionApps = remember(companionRefreshTick) {
        CompanionAppsBridge.detectAllCompanionApps(context)
    }
    val isCarActive = remember(connectedClients) {
        CompanionAppsBridge.isCarModeActive(context)
    }

    LaunchedEffect(Unit) {
        SonifyAndroidAutoStore.ensureLoaded(context)
    }

    fun updateAa(transform: (AndroidAutoPrefs) -> AndroidAutoPrefs) {
        SonifyAndroidAutoStore.update(context, transform)
        vm.applyEffectiveAudioSettings()
        vm.audioEngine.forceRefreshMediaSessionState()
    }

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val secondary = lgSecondary()
    val onAccent = lgOnAccent()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // 1. Live Android Auto & Car Dashboard Status Banner + Visual Preview
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        if (lg.isActive) listOf(accent, secondary) else listOf(SpotifyGreen, Color(0xFF0D73EC))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.DirectionsCar, null, tint = onAccent, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = str.t("מערכת Android Auto", "Android Auto System"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = when {
                                    isCarActive -> str.t("מחובר לרכב / לקוח מדיה פעיל (${connectedClients.size})", "Connected to Car / Active Media Client (${connectedClients.size})")
                                    prefs.enabled -> str.t("מוכן לחיבור לרכב • כולל תפריט הגדרות במסך הרכב", "Ready for Car • Includes On-Car Settings Menu")
                                    else -> str.t("מערכת Android Auto מושבתת", "Android Auto Disabled")
                                },
                                color = if (isCarActive) SpotifyGreen else SpotifySubtle,
                                fontSize = 11.5.sp,
                                maxLines = 2
                            )
                        }
                    }
                    Switch(
                        checked = prefs.enabled,
                        onCheckedChange = { enabled -> updateAa { it.copy(enabled = enabled) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Interactive Mini Car Head-Unit Preview showing active tabs & custom buttons
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassSurface(
                                cornerRadius = 14.dp,
                                tintColor = Color(0xFF0B1426),
                                tintStrength = 0.45f
                            ) else Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0E1418))
                                .border(1.dp, SpotifyGreen.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        )
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            str.t("תצוגת מסך הרכב (Android Auto):", "Car Dashboard Layout Preview:"),
                            color = SpotifyGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            prefs.carBrowseLayout.label(isEn).substringBefore(" ("),
                            color = SpotifySubtle,
                            fontSize = 10.5.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val previewTabs = buildList {
                            if (prefs.showHomeTab) add(str.t("בית", "Home") to Icons.Rounded.Home)
                            if (prefs.showLibraryTab) add(str.t("ספרייה", "Library") to Icons.Rounded.LibraryMusic)
                            if (prefs.showOfflineTab) add(str.t("אופליין", "Offline") to Icons.Rounded.DownloadDone)
                            if (prefs.showCarSettingsTab) add(str.t("הגדרות רכב", "Car Setup") to Icons.Rounded.Tune)
                        }
                        previewTabs.forEach { (lbl, ic) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SpotifyCard)
                                    .padding(vertical = 7.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(ic, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.height(3.dp))
                                Text(lbl, color = SpotifyWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (prefs.enableCustomActionsInPlayer) {
                        Spacer(Modifier.height(8.dp))
                        val activeSlots = listOf(prefs.customActionSlot1, prefs.customActionSlot2, prefs.customActionSlot3)
                            .filter { it != CarCustomPlayerAction.NONE }
                        if (activeSlots.isNotEmpty()) {
                            Text(
                                "${str.t("כפתורי נגן ברכב:", "Car Player Buttons:")} ${activeSlots.joinToString(" • ") { it.label(isEn) }}",
                                color = SpotifySubtle,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenQuickDriveDeck,
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("פתח מסך נהיגה", "Open Drive Mode"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            if (!CompanionAppsBridge.launchAndroidAutoSettings(context)) {
                                vm.notifyStatus(str.t("Android Auto לא נמצא במכשיר — עדיין עובד דרך Bluetooth ו-Waze", "Android Auto app not installed — Bluetooth & Waze still active"))
                            }
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Settings, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("הגדרות Android Auto", "Android Auto App"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1)
                    }
                }
            }
        }

        // 2. Car Screen Menu & Tabs Customization
        AaSectionCard(str.t("תפריט מסך הרכב והתאמה אישית", "Car Screen Menu & Layout Customization")) {
            Text(str.t("סגנון תצוגת קטגוריות ופלייליסטים ברכב:", "Car Browse Layout Style:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarBrowseLayoutStyle.entries.forEach { style ->
                    FilterChip(
                        selected = prefs.carBrowseLayout == style,
                        onClick = { updateAa { it.copy(carBrowseLayout = style) } },
                        label = { Text(style.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(str.t("לשוניות שיופיעו בתפריט הראשי של Android Auto (עד 4):", "Top-Level Tabs on Android Auto Screen (up to 4):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            AaSwitchRow(str.t("לשונית בית ונסיעה (AI DJ, מיקסים ואחרונים)", "Home & Drive Tab (AI DJ, Mixes & Recent)"), "", prefs.showHomeTab) { on -> updateAa { it.copy(showHomeTab = on) } }
            AaSwitchRow(str.t("לשונית הספרייה שלך (אהובים, פלייליסטים ופודקאסטים)", "Your Library Tab (Liked, Playlists & Podcasts)"), "", prefs.showLibraryTab) { on -> updateAa { it.copy(showLibraryTab = on) } }
            AaSwitchRow(str.t("לשונית אופליין (הורדות וקבצי מכשיר ללא קליטה)", "Offline Tab (Downloads & Local Audio)"), "", prefs.showOfflineTab) { on -> updateAa { it.copy(showOfflineTab = on) } }
            AaSwitchRow(
                str.t("לשונית הגדרות רכב במסך ה-Android Auto", "On-Car Settings Tab Inside Android Auto"),
                str.t("מאפשרת לשנות סאונד רכב, ערבוב, מצב משפחה, אופליין והנחיות Waze ישירות ממסך הרכב!", "Change Car EQ, Shuffle, Family Safe Mode, Offline-First & Waze ducking right from the car screen!"),
                prefs.showCarSettingsTab
            ) { on -> updateAa { it.copy(showCarSettingsTab = on) } }

            Spacer(Modifier.height(6.dp))
            Text(
                "${str.t("מקסימום פריטים בכל רשימה ברכב (בטיחות נהיגה):", "Max items per car list (driver safety):")} ${prefs.maxItemsPerCarShelf}",
                color = SpotifyWhite,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = prefs.maxItemsPerCarShelf.toFloat(),
                onValueChange = { nv -> updateAa { it.copy(maxItemsPerCarShelf = nv.toInt()) } },
                valueRange = 12f..60f,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
            )

            AaSwitchRow(str.t("הצג תור השמעה (Up Next) במסך הרכב", "Show Up-Next Queue in Car"), str.t("מאפשר לדלג ישירות לשירים הבאים ממסך הנגן ברכב", "Lets you tap upcoming tracks directly on the car screen"), prefs.showQueueInCar) { on -> updateAa { it.copy(showQueueInCar = on) } }
            AaSwitchRow(str.t("חיפוש קולי ופקודות קוליות ברכב", "In-Car Voice Search & Commands"), str.t("תומך בכפתור המיקרופון ברכב וב-\"היי גוגל, נגן... ב-OmniBeat\"", "Supports car steering wheel mic & 'Hey Google, play... on OmniBeat'"), prefs.enableVoiceSearch) { on -> updateAa { it.copy(enableVoiceSearch = on) } }
        }

        // 3. Customizable Car Now-Playing Buttons (3 Slots)
        AaSectionCard(str.t("כפתורים מותאמים אישית בנגן מסך הרכב", "Custom Car Now-Playing Screen Buttons")) {
            AaSwitchRow(
                str.t("הצג כפתורי פעולה נוספים בנגן הרכב", "Enable Custom Actions on Car Player"),
                str.t("בחר עד 3 כפתורים שיופיעו לצד כפתורי הניגון ב-Android Auto ובשעון", "Pick up to 3 extra buttons shown on Android Auto & Wear OS"),
                prefs.enableCustomActionsInPlayer
            ) { on -> updateAa { it.copy(enableCustomActionsInPlayer = on) } }

            if (prefs.enableCustomActionsInPlayer) {
                Spacer(Modifier.height(8.dp))
                CarActionSlotPicker(str.t("כפתור 1:", "Button Slot 1:"), prefs.customActionSlot1, isEn) { act -> updateAa { it.copy(customActionSlot1 = act) } }
                Spacer(Modifier.height(8.dp))
                CarActionSlotPicker(str.t("כפתור 2:", "Button Slot 2:"), prefs.customActionSlot2, isEn) { act -> updateAa { it.copy(customActionSlot2 = act) } }
                Spacer(Modifier.height(8.dp))
                CarActionSlotPicker(str.t("כפתור 3:", "Button Slot 3:"), prefs.customActionSlot3, isEn) { act -> updateAa { it.copy(customActionSlot3 = act) } }
            }
        }

        // 4. Car Sound Mastering, Navigation Audio & Driving Safety
        AaSectionCard(str.t("סאונד לרכב, בטיחות וניווט", "Car Acoustic Mastering, Safety & Navigation")) {
            Text(str.t("פרופיל אקוסטי אוטומטי בחיבור לרכב:", "Automatic Car Sound Profile:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            CarAudioAcousticProfile.entries.forEach { prof ->
                val sel = prefs.carAudioProfile == prof
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) {
                                Modifier.liquidGlassCard(
                                    cornerRadius = 14.dp,
                                    tintColor = if (sel) accent else Color.White,
                                    tintStrength = if (sel) 0.34f else 0.06f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyCard)
                            }
                        )
                        .clickable { updateAa { it.copy(carAudioProfile = prof) } }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = sel,
                        onClick = { updateAa { it.copy(carAudioProfile = prof) } },
                        colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(prof.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(prof.desc(isEn), color = SpotifySubtle, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(5.dp))
            }

            Spacer(Modifier.height(8.dp))
            Text(str.t("התנהגות בזמן הנחיות קוליות (Waze / Google Maps):", "During Navigation Voice Prompts (Waze / Maps):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(NavVoiceDuckMode.entries) { mode ->
                    FilterChip(
                        selected = prefs.navVoiceDuckMode == mode,
                        onClick = { updateAa { it.copy(navVoiceDuckMode = mode) } },
                        label = { Text(mode.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            AaSwitchRow(str.t("המשך ניגון אוטומטי בחיבור לרכב", "Auto-Resume on Car Connect"), str.t("ממשיך לנגן מיד כש-Android Auto או מערכת הרכב מתחברים", "Automatically resumes playback when Android Auto connects"), prefs.autoStartOnCarConnect) { on -> updateAa { it.copy(autoStartOnCarConnect = on) } }
            AaSwitchRow(str.t("העדף שירים באופליין ברכב (מנהרות וכבישים מהירים)", "Prefer Offline Tracks in Car (Tunnels & Highways)"), str.t("ממקם הורדות אופליין בראש הרשימות למניעת ניתוקים", "Places downloaded tracks first for uninterrupted highway listening"), prefs.preferOfflineInCar) { on -> updateAa { it.copy(preferOfflineInCar = on) } }
            AaSwitchRow(str.t("מצב משפחה ברכב (סנן שירים בוטים / Explicit)", "Car Family Safe Mode (Hide Explicit Tracks)"), str.t("מסתיר שירים עם תווית Explicit רק בתפריט הרכב", "Filters explicit songs automatically on the car dashboard"), prefs.filterExplicitInCar) { on -> updateAa { it.copy(filterExplicitInCar = on) } }
            AaSwitchRow(str.t("הפעל ערבוב (Shuffle) אוטומטית מפלייליסט ברכב", "Default Shuffle for Car Playlists"), "", prefs.carAutoShuffleDefault) { on -> updateAa { it.copy(carAutoShuffleDefault = on) } }
            AaSwitchRow(str.t("אפס מהירות ניגון מוזיקה ל-1.0x ברכב", "Reset Music Speed to 1.0x in Car"), str.t("שומר על מהירות פודקאסטים אך מאפס שירים למהירות רגילה", "Keeps podcast speed while restoring songs to 1.0x"), prefs.resetMusicSpeedInCar) { on -> updateAa { it.copy(resetMusicSpeedInCar = on) } }
            AaSwitchRow(str.t("קריינות AI DJ בנסיעה", "AI DJ Voice Announcements in Car"), str.t("מכריז על הסט ומעברי שירים ברמקולי הרכב", "Announces drive set & transitions over car speakers"), prefs.announceTracksInCar) { on -> updateAa { it.copy(announceTracksInCar = on) } }
        }

        // 5. Companion App Integrations Hub (Waze, Google Maps, Google Assistant, Wear OS, Scrobbler, EQ, Tasker)
        AaSectionCard(str.t("אינטגרציות לאפליקציות תומכות (Waze, Maps ועוד)", "Supported App Integrations (Waze, Maps & More)")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    str.t("סטטוס אפליקציות מותקנות במכשיר:", "Detected Companion Apps on Device:"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { companionRefreshTick++ },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("רענן", "Refresh"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Waze Dedicated Integration Card
            val wazeApp = companionApps.firstOrNull { it.id == "waze" }
            IntegrationAppTile(
                icon = Icons.Rounded.Navigation,
                title = "Waze (וויז) — Audio Player",
                subtitle = str.t(
                    "תמיכת MediaBrowserService, הנמכת ווליום בהנחיות ופיצול מסך ב-Android Auto. (הערה: כפתור המוזיקה ב-Waze הרשמי מציג רק שותפים מרשימת השרת של Waze)",
                    "MediaBrowserService, voice prompt ducking & Android Auto split-screen. (Note: Stock Waze's built-in music list only displays Waze's server-side partners)"
                ),
                isInstalled = wazeApp?.isInstalled == true,
                enabled = prefs.wazeIntegrationEnabled,
                isEn = isEn,
                actionLabel = str.t("פתח Waze", "Open Waze"),
                onToggle = { on -> updateAa { it.copy(wazeIntegrationEnabled = on) } },
                onActionClick = {
                    if (!CompanionAppsBridge.launchWaze(context)) {
                        vm.notifyStatus(str.t("אפליקציית Waze לא מותקנת במכשיר", "Waze app is not installed"))
                    }
                }
            )

            Spacer(Modifier.height(8.dp))

            // Google Maps Integration Card
            val gmapsApp = companionApps.firstOrNull { it.id == "google_maps" }
            IntegrationAppTile(
                icon = Icons.Rounded.Map,
                title = "Google Maps — Navigation Media",
                subtitle = str.t(
                    "הצגת נגן OmniBeat וכפתורי מעבר שירים בתחתית מסך הניווט של Google Maps",
                    "Shows OmniBeat mini-controls directly inside Google Maps driving navigation"
                ),
                isInstalled = gmapsApp?.isInstalled == true,
                enabled = prefs.googleMapsIntegrationEnabled,
                isEn = isEn,
                actionLabel = str.t("פתח Maps", "Open Maps"),
                onToggle = { on -> updateAa { it.copy(googleMapsIntegrationEnabled = on) } },
                onActionClick = {
                    if (!CompanionAppsBridge.launchGoogleMaps(context)) {
                        vm.notifyStatus(str.t("Google Maps לא מותקן במכשיר", "Google Maps is not installed"))
                    }
                }
            )

            Spacer(Modifier.height(8.dp))

            // Google Assistant Voice Integration
            val assistantApp = companionApps.firstOrNull { it.id == "google_assistant" }
            IntegrationAppTile(
                icon = Icons.Rounded.Mic,
                title = str.t("Google Assistant / Gemini קולי", "Google Assistant / Voice Play"),
                subtitle = str.t(
                    "פקודות קוליות כמו \"היי גוגל, נגן עומר אדם ב-OmniBeat\" — מחפש ומנגן אוטומטית",
                    "Voice commands like 'Hey Google, play The Weeknd on OmniBeat' — searches & plays directly"
                ),
                isInstalled = assistantApp?.isInstalled == true,
                enabled = prefs.googleAssistantEnabled,
                isEn = isEn,
                actionLabel = str.t("בדוק חיפוש קולי", "Test Voice Play"),
                onToggle = { on -> updateAa { it.copy(googleAssistantEnabled = on) } },
                onActionClick = {
                    val sampleQ = state.likedTracks.firstOrNull()?.artist ?: "להיטים ישראליים"
                    vm.handlePlayFromSearchQuery(sampleQ)
                }
            )

            Spacer(Modifier.height(8.dp))

            // Additional Companion App Toggles (Bluetooth AVRCP, Wear OS, Scrobbler, External EQ, Tasker)
            AaSwitchRow(
                str.t("Bluetooth AVRCP 1.6 מתקדם למסך הרכב", "Enhanced Car Bluetooth AVRCP 1.6"),
                str.t("משדר שם שיר, אמן, אלבום, זמן ותור השמעה למערכות מולטימדיה ברכב ללא כבל", "Streams full track, artist, album, duration & queue to car Bluetooth displays"),
                prefs.bluetoothAvrcpEnhanced
            ) { on -> updateAa { it.copy(bluetoothAvrcpEnhanced = on) } }

            AaSwitchRow(
                str.t("שליטה משעון חכם (Wear OS / Galaxy Watch)", "Smartwatch Control (Wear OS / Galaxy Watch)"),
                str.t("שליטה מלאה מהשעון כולל כפתורי לייק, ערבוב ודילוג", "Full media & custom Like/Shuffle controls from your watch"),
                prefs.wearOsWatchControl
            ) { on -> updateAa { it.copy(wearOsWatchControl = on) } }

            val scrobblerInstalled = companionApps.firstOrNull { it.id == "scrobbler" }?.isInstalled == true
            AaSwitchRow(
                str.t("Last.fm / Pano Scrobbler / KWGT ווידג'טים", "Last.fm / Pano Scrobbler / KWGT Widgets"),
                if (scrobblerInstalled) str.t("זוהה Scrobbler מותקן • משדר עדכוני השמעה בזמן אמת", "Scrobbler detected • Broadcasting live track metadata")
                else str.t("שידור מטא-דאטה תקני לאפליקציות סקרובלינג וווידג'טים חיצוניים", "Broadcasts standard Android metadata for scrobblers & custom widgets"),
                prefs.scrobbleBroadcastEnabled
            ) { on -> updateAa { it.copy(scrobbleBroadcastEnabled = on) } }

            val extEqInstalled = companionApps.firstOrNull { it.id == "ext_eq" }?.isInstalled == true
            AaSwitchRow(
                str.t("תאימות לאקולייזרים חיצוניים (Wavelet / Poweramp EQ)", "External Equalizer Support (Wavelet / Poweramp EQ)"),
                if (extEqInstalled) str.t("זוהה אקולייזר חיצוני מותקן • מזהה אודיו משותף פעיל", "External EQ detected • Audio session broadcast active")
                else str.t("מאפשר לאפליקציות סאונד חיצוניות להתחבר לסשן השמע של OmniBeat", "Allows external DSP apps to hook into OmniBeat's audio session"),
                prefs.externalEqBroadcastEnabled
            ) { on -> updateAa { it.copy(externalEqBroadcastEnabled = on) } }

            AaSwitchRow(
                str.t("אוטומציות חיצוניות (Tasker / MacroDroid / Bixby Routines)", "External Automations (Tasker / MacroDroid / Routines)"),
                str.t("מאפשר פקודות הפעלה/השהיה ואירועי שיר אוטומטיים בחיבור לרכב", "Enables automated triggers & playback metadata for automation apps"),
                prefs.taskerAutomationEnabled
            ) { on -> updateAa { it.copy(taskerAutomationEnabled = on) } }
        }
    }
}

@Composable
private fun CarActionSlotPicker(
    title: String,
    current: CarCustomPlayerAction,
    isEn: Boolean,
    onSelect: (CarCustomPlayerAction) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(title, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CarCustomPlayerAction.entries, key = { "${title}_${it.name}" }) { act ->
                FilterChip(
                    selected = current == act,
                    onClick = { onSelect(act) },
                    label = { Text(act.label(isEn), fontSize = 11.sp) }
                )
            }
        }
    }
}

@Composable
private fun IntegrationAppTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isInstalled: Boolean,
    enabled: Boolean,
    isEn: Boolean,
    actionLabel: String,
    onToggle: (Boolean) -> Unit,
    onActionClick: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp)
                else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard)
            )
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (enabled) SpotifyGreen.copy(alpha = 0.18f) else SpotifyDarkSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = if (enabled) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        text = if (isInstalled) {
                            if (isEn) "Installed • Ready" else "מותקן במכשיר • מוכן"
                        } else {
                            if (isEn) "Not detected on device" else "לא זוהה במכשיר"
                        },
                        color = if (isInstalled) SpotifyGreen else SpotifyMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp, lineHeight = 15.5.sp)
        if (enabled) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onActionClick,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(actionLabel, color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AaSectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val lg = LocalLiquidGlass.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun AaSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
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
