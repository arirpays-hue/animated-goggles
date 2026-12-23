package com.sonify.app

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CarBrowseLayoutStyle(val labelHe: String, val labelEn: String) {
    GRID("רשת אריחים (מומלץ לרכב)", "Grid Tiles (Best for Car)"),
    LIST("רשימה קומפקטית", "Compact List");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class CarAudioAcousticProfile(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String,
    val eqOffsetsDb: List<Int>
) {
    BALANCED(
        "מאוזן טבעי",
        "Natural Balanced",
        "שומר על האיזון המקורי של האפליקציה",
        "Preserves your app audio tuning as-is",
        listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    ),
    ROAD_NOISE_BOOST(
        "פיצוי רעשי כביש (מומלץ)",
        "Road Noise Compensation",
        "מחזק שירה, באס נמוך וחדות מעל רעש הצמיגים והמזגן",
        "Lifts vocals, low bass & clarity over road/AC noise",
        listOf(3, 3, 1, 0, 2, 3, 2, 1, 1, 0)
    ),
    CAR_SUBWOOFER(
        "באס עמוק לרכב",
        "Car Deep Bass",
        "באס עגול ומלא לרמקולי דלתות וסאב-וופר",
        "Rich low-end punch tuned for car door speakers & sub",
        listOf(5, 4, 2, 0, -1, 1, 2, 2, 1, 1)
    ),
    PODCAST_VOICE(
        "קול צלול לפודקאסטים וחדשות",
        "Clear Podcast Voice",
        "מנקה הדהוד נמוך ומבליט דיבור ברור בנהיגה",
        "Cuts cabin boom and maximizes spoken clarity",
        listOf(-3, -2, -1, 1, 4, 5, 4, 2, 0, -1)
    ),
    GENTLE_NIGHT(
        "נהיגת לילה רגועה",
        "Calm Night Drive",
        "מרכך תדרים צורמים לנסיעה שקטה ונעימה",
        "Softens harsh highs for relaxed night driving",
        listOf(2, 1, 0, 0, 0, 0, -1, -2, -3, -3)
    );

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

enum class NavVoiceDuckMode(val labelHe: String, val labelEn: String) {
    DUCK_SMOOTH("הנמך ווליום בעדינות (מומלץ)", "Smooth Volume Ducking"),
    PAUSE_PODCASTS_ONLY("השהה בפודקאסטים • הנמך במוזיקה", "Pause Podcasts • Duck Music"),
    PAUSE_ALL("השהה הכל בזמן הנחיית ניווט", "Pause Everything on Nav Prompt");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class CarCustomPlayerAction(
    val actionId: String,
    val labelHe: String,
    val labelEn: String
) {
    LIKE("com.sonify.app.CAR_ACTION_LIKE", "לייק / הסר לייק", "Like / Unlike"),
    SHUFFLE("com.sonify.app.CAR_ACTION_SHUFFLE", "ערבוב (Shuffle)", "Shuffle"),
    REPEAT("com.sonify.app.CAR_ACTION_REPEAT", "חזרה (Repeat)", "Repeat"),
    REWIND_15("com.sonify.app.CAR_ACTION_REWIND_15", "אחורה 15 שנ׳", "Rewind 15s"),
    FORWARD_30("com.sonify.app.CAR_ACTION_FORWARD_30", "קדימה 30 שנ׳", "Forward 30s"),
    START_RADIO("com.sonify.app.CAR_ACTION_RADIO", "רדיו לשיר זה", "Start Song Radio"),
    CYCLE_CAR_EQ("com.sonify.app.CAR_ACTION_CAR_EQ", "החלף סאונד לרכב", "Cycle Car Sound"),
    NONE("com.sonify.app.CAR_ACTION_NONE", "ללא", "None");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class AndroidAutoPrefs(
    val enabled: Boolean = true,
    val carBrowseLayout: CarBrowseLayoutStyle = CarBrowseLayoutStyle.GRID,
    val showHomeTab: Boolean = true,
    val showLibraryTab: Boolean = true,
    val showOfflineTab: Boolean = true,
    val showCarSettingsTab: Boolean = true,
    val maxItemsPerCarShelf: Int = 24,
    val autoStartOnCarConnect: Boolean = true,
    val carAudioProfile: CarAudioAcousticProfile = CarAudioAcousticProfile.ROAD_NOISE_BOOST,
    val carAutoShuffleDefault: Boolean = false,
    val preferOfflineInCar: Boolean = true,
    val filterExplicitInCar: Boolean = false,
    val enableVoiceSearch: Boolean = true,
    val showQueueInCar: Boolean = true,
    val announceTracksInCar: Boolean = false,
    val resetMusicSpeedInCar: Boolean = true,
    val navVoiceDuckMode: NavVoiceDuckMode = NavVoiceDuckMode.DUCK_SMOOTH,
    val enableCustomActionsInPlayer: Boolean = true,
    val customActionSlot1: CarCustomPlayerAction = CarCustomPlayerAction.LIKE,
    val customActionSlot2: CarCustomPlayerAction = CarCustomPlayerAction.SHUFFLE,
    val customActionSlot3: CarCustomPlayerAction = CarCustomPlayerAction.FORWARD_30,

    // Companion App Integrations
    val wazeIntegrationEnabled: Boolean = true,
    val googleMapsIntegrationEnabled: Boolean = true,
    val googleAssistantEnabled: Boolean = true,
    val bluetoothAvrcpEnhanced: Boolean = true,
    val wearOsWatchControl: Boolean = true,
    val scrobbleBroadcastEnabled: Boolean = true,
    val externalEqBroadcastEnabled: Boolean = true,
    val taskerAutomationEnabled: Boolean = true
)

object SonifyAndroidAutoStore {
    private const val PREF_NAME = "sonify_android_auto_prefs_v1"

    private val _prefs = MutableStateFlow(AndroidAutoPrefs())
    val prefs: StateFlow<AndroidAutoPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): AndroidAutoPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val layout = runCatching {
                CarBrowseLayoutStyle.valueOf(p.getString("car_layout", CarBrowseLayoutStyle.GRID.name) ?: CarBrowseLayoutStyle.GRID.name)
            }.getOrDefault(CarBrowseLayoutStyle.GRID)
            val acoustic = runCatching {
                CarAudioAcousticProfile.valueOf(p.getString("car_acoustic", CarAudioAcousticProfile.ROAD_NOISE_BOOST.name) ?: CarAudioAcousticProfile.ROAD_NOISE_BOOST.name)
            }.getOrDefault(CarAudioAcousticProfile.ROAD_NOISE_BOOST)
            val duck = runCatching {
                NavVoiceDuckMode.valueOf(p.getString("nav_duck", NavVoiceDuckMode.DUCK_SMOOTH.name) ?: NavVoiceDuckMode.DUCK_SMOOTH.name)
            }.getOrDefault(NavVoiceDuckMode.DUCK_SMOOTH)
            val a1 = runCatching {
                CarCustomPlayerAction.valueOf(p.getString("slot1", CarCustomPlayerAction.LIKE.name) ?: CarCustomPlayerAction.LIKE.name)
            }.getOrDefault(CarCustomPlayerAction.LIKE)
            val a2 = runCatching {
                CarCustomPlayerAction.valueOf(p.getString("slot2", CarCustomPlayerAction.SHUFFLE.name) ?: CarCustomPlayerAction.SHUFFLE.name)
            }.getOrDefault(CarCustomPlayerAction.SHUFFLE)
            val a3 = runCatching {
                CarCustomPlayerAction.valueOf(p.getString("slot3", CarCustomPlayerAction.FORWARD_30.name) ?: CarCustomPlayerAction.FORWARD_30.name)
            }.getOrDefault(CarCustomPlayerAction.FORWARD_30)

            val snap = AndroidAutoPrefs(
                enabled = p.getBoolean("enabled", true),
                carBrowseLayout = layout,
                showHomeTab = p.getBoolean("tab_home", true),
                showLibraryTab = p.getBoolean("tab_library", true),
                showOfflineTab = p.getBoolean("tab_offline", true),
                showCarSettingsTab = p.getBoolean("tab_settings", true),
                maxItemsPerCarShelf = p.getInt("max_items", 24).coerceIn(10, 60),
                autoStartOnCarConnect = p.getBoolean("auto_start", true),
                carAudioProfile = acoustic,
                carAutoShuffleDefault = p.getBoolean("auto_shuffle", false),
                preferOfflineInCar = p.getBoolean("prefer_offline", true),
                filterExplicitInCar = p.getBoolean("filter_explicit", false),
                enableVoiceSearch = p.getBoolean("voice_search", true),
                showQueueInCar = p.getBoolean("show_queue", true),
                announceTracksInCar = p.getBoolean("announce_tracks", false),
                resetMusicSpeedInCar = p.getBoolean("reset_speed", true),
                navVoiceDuckMode = duck,
                enableCustomActionsInPlayer = p.getBoolean("custom_actions", true),
                customActionSlot1 = a1,
                customActionSlot2 = a2,
                customActionSlot3 = a3,
                wazeIntegrationEnabled = p.getBoolean("int_waze", true),
                googleMapsIntegrationEnabled = p.getBoolean("int_gmaps", true),
                googleAssistantEnabled = p.getBoolean("int_assistant", true),
                bluetoothAvrcpEnhanced = p.getBoolean("int_bt_avrcp", true),
                wearOsWatchControl = p.getBoolean("int_wearos", true),
                scrobbleBroadcastEnabled = p.getBoolean("int_scrobble", true),
                externalEqBroadcastEnabled = p.getBoolean("int_ext_eq", true),
                taskerAutomationEnabled = p.getBoolean("int_tasker", true)
            )
            _prefs.value = snap
            loaded = true
            return snap
        }
    }

    fun update(context: Context, transform: (AndroidAutoPrefs) -> AndroidAutoPrefs): AndroidAutoPrefs {
        val next = transform(ensureLoaded(context)).let {
            it.copy(maxItemsPerCarShelf = it.maxItemsPerCarShelf.coerceIn(10, 60))
        }
        _prefs.value = next
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", next.enabled)
            .putString("car_layout", next.carBrowseLayout.name)
            .putBoolean("tab_home", next.showHomeTab)
            .putBoolean("tab_library", next.showLibraryTab)
            .putBoolean("tab_offline", next.showOfflineTab)
            .putBoolean("tab_settings", next.showCarSettingsTab)
            .putInt("max_items", next.maxItemsPerCarShelf)
            .putBoolean("auto_start", next.autoStartOnCarConnect)
            .putString("car_acoustic", next.carAudioProfile.name)
            .putBoolean("auto_shuffle", next.carAutoShuffleDefault)
            .putBoolean("prefer_offline", next.preferOfflineInCar)
            .putBoolean("filter_explicit", next.filterExplicitInCar)
            .putBoolean("voice_search", next.enableVoiceSearch)
            .putBoolean("show_queue", next.showQueueInCar)
            .putBoolean("announce_tracks", next.announceTracksInCar)
            .putBoolean("reset_speed", next.resetMusicSpeedInCar)
            .putString("nav_duck", next.navVoiceDuckMode.name)
            .putBoolean("custom_actions", next.enableCustomActionsInPlayer)
            .putString("slot1", next.customActionSlot1.name)
            .putString("slot2", next.customActionSlot2.name)
            .putString("slot3", next.customActionSlot3.name)
            .putBoolean("int_waze", next.wazeIntegrationEnabled)
            .putBoolean("int_gmaps", next.googleMapsIntegrationEnabled)
            .putBoolean("int_assistant", next.googleAssistantEnabled)
            .putBoolean("int_bt_avrcp", next.bluetoothAvrcpEnhanced)
            .putBoolean("int_wearos", next.wearOsWatchControl)
            .putBoolean("int_scrobble", next.scrobbleBroadcastEnabled)
            .putBoolean("int_ext_eq", next.externalEqBroadcastEnabled)
            .putBoolean("int_tasker", next.taskerAutomationEnabled)
            .apply()
        SonifyCarRuntimeBridge.notifyCarMenusChanged()
        return next
    }

    fun reloadFromDisk(context: Context) {
        synchronized(this) {
            loaded = false
        }
        ensureLoaded(context)
    }

    fun resetToDefaults(context: Context) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        synchronized(this) {
            loaded = false
        }
        ensureLoaded(context)
        SonifyCarRuntimeBridge.notifyCarMenusChanged()
    }
}

data class CompanionAppStatus(
    val id: String,
    val nameHe: String,
    val nameEn: String,
    val packageNames: List<String>,
    val isInstalled: Boolean,
    val installedPackage: String?
) {
    fun name(isEn: Boolean): String = if (isEn) nameEn else nameHe
}

/**
 * Companion Apps Integration Bridge:
 * - Detects installed navigation, car, assistant, scrobbler & EQ companion apps (Waze, Google Maps,
 *   Android Auto, Google Assistant, Last.fm / Pano Scrobbler, Shazam, Wavelet / Poweramp EQ).
 * - Launches companion apps cleanly with deep links.
 * - Emits standard Android media metadata broadcasts for Scrobblers, KWGT/KLWP, Tasker & MacroDroid.
 */
object CompanionAppsBridge {

    fun isCarPackage(packageName: String): Boolean {
        val low = packageName.lowercase()
        return low == "com.google.android.projection.gearhead" ||
            low.contains("android.car") ||
            low.contains("automotive")
    }

    fun isTrueAndroidAutoConnected(context: Context): Boolean {
        val hasCarClient = SonifyCarRuntimeBridge.activeConnectedCarClients.value.any { isCarPackage(it) }
        if (hasCarClient) return true
        return runCatching {
            val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            uiMode?.currentModeType == Configuration.UI_MODE_TYPE_CAR
        }.getOrDefault(false)
    }

    fun isCarModeActive(context: Context): Boolean = isTrueAndroidAutoConnected(context)

    fun findInstalledPackage(context: Context, packages: List<String>): String? {
        val pm = context.packageManager
        for (pkg in packages) {
            val found = runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (found) return pkg
        }
        return null
    }

    fun detectAllCompanionApps(context: Context): List<CompanionAppStatus> {
        val specs = listOf(
            Triple("android_auto", "Android Auto", "Android Auto") to listOf("com.google.android.projection.gearhead"),
            Triple("waze", "Waze (וויז)", "Waze Navigation") to listOf("com.waze"),
            Triple("google_maps", "Google Maps", "Google Maps") to listOf("com.google.android.apps.maps"),
            Triple("google_assistant", "Google Assistant", "Google Assistant") to listOf("com.google.android.apps.googleassistant", "com.google.android.googlequicksearchbox"),
            Triple("scrobbler", "Pano Scrobbler / Last.fm", "Pano Scrobbler / Last.fm") to listOf("com.arn.scrobble", "fm.last.android"),
            Triple("shazam", "Shazam", "Shazam") to listOf("com.shazam.android"),
            Triple("ext_eq", "Wavelet / Poweramp EQ", "Wavelet / Poweramp EQ") to listOf("com.pittvandewitt.wavelet", "com.maxmpz.equalizer")
        )
        return specs.map { (meta, pkgs) ->
            val inst = findInstalledPackage(context, pkgs)
            CompanionAppStatus(
                id = meta.first,
                nameHe = meta.second,
                nameEn = meta.third,
                packageNames = pkgs,
                isInstalled = inst != null,
                installedPackage = inst
            )
        }
    }

    fun launchWaze(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("waze://")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            launchPackage(context, listOf("com.waze"))
        }
    }

    fun launchGoogleMaps(context: Context): Boolean {
        return launchPackage(context, listOf("com.google.android.apps.maps"))
    }

    fun launchAndroidAutoSettings(context: Context): Boolean {
        return runCatching {
            val i = Intent("com.google.android.projection.gearhead.SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(i)
            true
        }.getOrElse {
            launchPackage(context, listOf("com.google.android.projection.gearhead"))
        }
    }

    fun launchPackage(context: Context, packages: List<String>): Boolean {
        val pkg = findInstalledPackage(context, packages) ?: return false
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return@runCatching false
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    /**
     * Emits standard Android media metadata & playstate broadcasts consumed by Last.fm,
     * Pano Scrobbler, KWGT/KLWP widgets, Tasker, MacroDroid, and companion car overlays.
     */
    fun emitExternalAppBroadcasts(
        context: Context,
        track: Track,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long
    ) {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(context)
        if (!prefs.scrobbleBroadcastEnabled && !prefs.taskerAutomationEnabled) return
        val appCtx = context.applicationContext
        val actions = listOf("com.android.music.metachanged", "com.android.music.playstatechanged")
        actions.forEach { act ->
            runCatching {
                val i = Intent(act).apply {
                    putExtra("id", track.id)
                    putExtra("artist", track.artist)
                    putExtra("album", track.album.ifBlank { "OmniBeat" })
                    putExtra("track", track.title)
                    putExtra("playing", isPlaying)
                    putExtra("duration", durationMs.coerceAtLeast(track.durationMs))
                    putExtra("position", positionMs.coerceAtLeast(0L))
                    putExtra("scrobbling_source", appCtx.packageName)
                }
                appCtx.sendBroadcast(i)
            }
        }
    }
}
