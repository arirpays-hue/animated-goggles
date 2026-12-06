package com.sonify.app

import android.content.Context
import android.content.Intent
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Runtime Bridge connecting Android Auto / Waze / Google Maps / Google Assistant / Wear OS
 * directly to the live AppViewModel & AudioEngine (with cold-start SharedPreferences fallback).
 */
object SonifyCarRuntimeBridge {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var vmRef: WeakReference<AppViewModel>? = null
    @Volatile private var serviceRef: WeakReference<SonifyCarMediaBrowserService>? = null

    private val _activeConnectedCarClients = MutableStateFlow<Set<String>>(emptySet())
    val activeConnectedCarClients: StateFlow<Set<String>> = _activeConnectedCarClients.asStateFlow()

    fun attach(vm: AppViewModel) {
        vmRef = WeakReference(vm)
        val token = vm.audioEngine.getMediaSessionToken()
        val svc = serviceRef?.get()
        if (svc != null && token != null) {
            svc.bindLiveSessionToken(token)
        }
        notifyCarMenusChanged()
    }

    fun detach(vm: AppViewModel) {
        if (vmRef?.get() === vm) {
            vmRef = null
        }
    }

    fun registerService(service: SonifyCarMediaBrowserService) {
        serviceRef = WeakReference(service)
        val token = vmRef?.get()?.audioEngine?.getMediaSessionToken()
        if (token != null) {
            service.bindLiveSessionToken(token)
        }
    }

    fun unregisterService(service: SonifyCarMediaBrowserService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
        _activeConnectedCarClients.value = emptySet()
    }

    fun recordConnectedClient(packageName: String) {
        if (packageName.isBlank()) return
        val updated = _activeConnectedCarClients.value + packageName
        _activeConnectedCarClients.value = updated
        // Re-apply audio profile so Car Acoustic Mastering engages automatically
        mainHandler.post {
            val vm = vmRef?.get() ?: return@post
            vm.applyEffectiveAudioSettings()
            val prefs = SonifyAndroidAutoStore.ensureLoaded(vm.getApplication())
            if (prefs.resetMusicSpeedInCar && vm.uiState.value.currentTrack?.isPodcastOrAudiobook != true &&
                vm.uiState.value.settings.playbackSpeed != 1.0f
            ) {
                vm.updateSettings(vm.uiState.value.settings.copy(playbackSpeed = 1.0f))
            }
            if (prefs.autoStartOnCarConnect && vm.uiState.value.currentTrack != null && !vm.uiState.value.isPlaying) {
                vm.setPlayingExplicit(true)
            }
        }
    }

    fun getLiveViewModel(): AppViewModel? = vmRef?.get()

    fun notifyCarMenusChanged() {
        val svc = serviceRef?.get() ?: return
        mainHandler.post {
            runCatching {
                svc.notifyChildrenChanged(SonifyCarMediaBrowserService.ROOT_ID)
                svc.notifyChildrenChanged(SonifyCarMediaBrowserService.TAB_HOME)
                svc.notifyChildrenChanged(SonifyCarMediaBrowserService.TAB_LIBRARY)
                svc.notifyChildrenChanged(SonifyCarMediaBrowserService.TAB_OFFLINE)
                svc.notifyChildrenChanged(SonifyCarMediaBrowserService.TAB_SETTINGS)
            }
        }
    }

    fun handleCustomAction(context: Context, actionId: String) {
        val vm = vmRef?.get()
        val appCtx = context.applicationContext
        val prefs = SonifyAndroidAutoStore.ensureLoaded(appCtx)
        mainHandler.post {
            when (actionId) {
                CarCustomPlayerAction.LIKE.actionId -> {
                    vm?.uiState?.value?.currentTrack?.let { vm.toggleLike(it) }
                }
                CarCustomPlayerAction.SHUFFLE.actionId -> {
                    vm?.cycleShuffleMode()
                }
                CarCustomPlayerAction.REPEAT.actionId -> {
                    vm?.cycleRepeatMode()
                }
                CarCustomPlayerAction.REWIND_15.actionId -> {
                    vm?.skipByDelta(-15_000L)
                }
                CarCustomPlayerAction.FORWARD_30.actionId -> {
                    vm?.skipByDelta(30_000L)
                }
                CarCustomPlayerAction.START_RADIO.actionId -> {
                    vm?.uiState?.value?.currentTrack?.let { vm.startSongOrArtistRadio(it) }
                }
                CarCustomPlayerAction.CYCLE_CAR_EQ.actionId -> {
                    val values = CarAudioAcousticProfile.entries
                    val next = values[(prefs.carAudioProfile.ordinal + 1) % values.size]
                    SonifyAndroidAutoStore.update(appCtx) { it.copy(carAudioProfile = next) }
                    vm?.applyEffectiveAudioSettings()
                    vm?.notifyStatus(
                        if (vm.uiState.value.strings.isEn) "Car Sound: ${next.labelEn}"
                        else "סאונד לרכב: ${next.labelHe}"
                    )
                }
            }
            vm?.audioEngine?.forceRefreshMediaSessionState()
            notifyCarMenusChanged()
        }
    }

    fun handlePlayFromMediaId(context: Context, mediaId: String) {
        val appCtx = context.applicationContext
        val vm = vmRef?.get()
        val prefs = SonifyAndroidAutoStore.ensureLoaded(appCtx)

        // 1. Interactive On-Car-Screen Settings Toggles (Work directly on Android Auto & Waze!)
        if (mediaId.startsWith(SonifyCarMediaBrowserService.PREFIX_CAR_SETTING)) {
            handleCarSettingTap(appCtx, vm, mediaId)
            return
        }

        // If phone UI hasn't started yet, wake MainActivity cleanly so AudioEngine initializes
        if (vm == null) {
            runCatching {
                val wake = Intent(appCtx, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                appCtx.startActivity(wake)
            }
            return
        }

        mainHandler.post {
            val st = vm.uiState.value
            val useShuffle = prefs.carAutoShuffleDefault

            fun playListPrepared(rawTracks: List<Track>, startIndex: Int = 0, sourcePl: Playlist? = null) {
                val safeList = filterForCarSafety(rawTracks, st, prefs)
                if (safeList.isEmpty()) return
                val target = safeList.getOrElse(startIndex) { safeList.first() }
                val queueList = if (useShuffle && startIndex == 0 && safeList.size > 1) safeList.shuffled() else safeList
                val first = if (useShuffle && startIndex == 0) queueList.first() else target
                vm.playTrack(first, queueList, sourcePlaylist = sourcePl, autoPlay = true)
            }

            when {
                mediaId == SonifyCarMediaBrowserService.ITEM_ACTION_AI_DJ_DRIVE -> {
                    val isEn = st.strings.isEn
                    vm.launchAiDj(
                        AiDjConfig(
                            styleName = if (isEn) "Drive Mix" else "סט נסיעה",
                            customPrompt = "",
                            speakAtStart = prefs.announceTracksInCar,
                            speakBetweenTracks = prefs.announceTracksInCar
                        )
                    )
                }
                mediaId == SonifyCarMediaBrowserService.ITEM_ACTION_SONG_RADIO -> {
                    val seed = st.currentTrack ?: st.likedTracks.firstOrNull() ?: st.recentTracks.firstOrNull()
                    if (seed != null) vm.startSongOrArtistRadio(seed)
                }
                mediaId == SonifyCarMediaBrowserService.ITEM_PLAY_ALL_LIKED -> {
                    playListPrepared(st.likedTracks)
                }
                mediaId == SonifyCarMediaBrowserService.ITEM_PLAY_ALL_OFFLINE -> {
                    val off = (vm.collectAllOfflineTracks(st) + st.localAudioTracks).distinctBy { it.id }
                    playListPrepared(off)
                }
                mediaId == SonifyCarMediaBrowserService.ITEM_PLAY_ALL_RECENT -> {
                    playListPrepared(st.recentTracks)
                }
                mediaId == SonifyCarMediaBrowserService.ITEM_PLAY_COMMUNITY_TASTE -> {
                    playListPrepared(st.communityTasteTracks.ifEmpty { st.trendingSongs })
                }
                mediaId.startsWith(SonifyCarMediaBrowserService.PREFIX_PLAY_PLAYLIST) -> {
                    val plId = mediaId.removePrefix(SonifyCarMediaBrowserService.PREFIX_PLAY_PLAYLIST)
                    val pl = findPlaylistById(st, plId)
                    if (pl != null && pl.tracks.isNotEmpty()) {
                        playListPrepared(pl.tracks, sourcePl = pl)
                    }
                }
                mediaId.startsWith(SonifyCarMediaBrowserService.PREFIX_TRACK_IN_LIST) -> {
                    val payload = mediaId.removePrefix(SonifyCarMediaBrowserService.PREFIX_TRACK_IN_LIST)
                    val listTag = payload.substringBefore("::")
                    val trackId = payload.substringAfter("::", "")
                    val pool = resolveTrackPool(vm, st, listTag)
                    val idx = pool.indexOfFirst { it.id == trackId }.coerceAtLeast(0)
                    val srcPl = if (listTag.startsWith("pl_")) findPlaylistById(st, listTag.removePrefix("pl_")) else null
                    playListPrepared(pool, startIndex = idx, sourcePl = srcPl)
                }
            }
        }
    }

    private fun handleCarSettingTap(context: Context, vm: AppViewModel?, mediaId: String) {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(context)
        val isEn = vm?.uiState?.value?.strings?.isEn ?: false
        mainHandler.post {
            var toastMsg = ""
            when (mediaId) {
                SonifyCarMediaBrowserService.SETTING_TOGGLE_SHUFFLE -> {
                    vm?.cycleShuffleMode()
                }
                SonifyCarMediaBrowserService.SETTING_CYCLE_REPEAT -> {
                    vm?.cycleRepeatMode()
                }
                SonifyCarMediaBrowserService.SETTING_CYCLE_CAR_EQ -> {
                    val all = CarAudioAcousticProfile.entries
                    val next = all[(prefs.carAudioProfile.ordinal + 1) % all.size]
                    SonifyAndroidAutoStore.update(context) { it.copy(carAudioProfile = next) }
                    vm?.applyEffectiveAudioSettings()
                    toastMsg = if (isEn) "Car Sound: ${next.labelEn}" else "סאונד לרכב: ${next.labelHe}"
                }
                SonifyCarMediaBrowserService.SETTING_TOGGLE_AI_SOUND -> {
                    if (vm != null) {
                        vm.setAiMusicEnhanceEnabled(!vm.uiState.value.aiMusicEnhanceEnabled)
                    }
                }
                SonifyCarMediaBrowserService.SETTING_TOGGLE_EXPLICIT_CAR -> {
                    val next = !prefs.filterExplicitInCar
                    SonifyAndroidAutoStore.update(context) { it.copy(filterExplicitInCar = next) }
                    toastMsg = if (isEn) {
                        if (next) "Car Family Safe Mode ON" else "Car Family Safe Mode OFF"
                    } else {
                        if (next) "מצב משפחה ברכב הופעל (ללא תוכן בוטה)" else "מצב משפחה ברכב כובה"
                    }
                }
                SonifyCarMediaBrowserService.SETTING_TOGGLE_OFFLINE_FIRST -> {
                    val next = !prefs.preferOfflineInCar
                    SonifyAndroidAutoStore.update(context) { it.copy(preferOfflineInCar = next) }
                    toastMsg = if (isEn) {
                        if (next) "Offline-First in Car ON" else "Offline-First in Car OFF"
                    } else {
                        if (next) "העדפת הורדות אופליין ברכב הופעלה" else "העדפת הורדות אופליין ברכב כובתה"
                    }
                }
                SonifyCarMediaBrowserService.SETTING_CYCLE_NAV_DUCK -> {
                    val all = NavVoiceDuckMode.entries
                    val next = all[(prefs.navVoiceDuckMode.ordinal + 1) % all.size]
                    SonifyAndroidAutoStore.update(context) { it.copy(navVoiceDuckMode = next) }
                    toastMsg = if (isEn) "Navigation Audio: ${next.labelEn}" else "הנחיות Waze/Maps: ${next.labelHe}"
                }
                SonifyCarMediaBrowserService.SETTING_TOGGLE_AUTO_PLAY -> {
                    val next = !prefs.autoStartOnCarConnect
                    SonifyAndroidAutoStore.update(context) { it.copy(autoStartOnCarConnect = next) }
                    toastMsg = if (isEn) {
                        if (next) "Auto-Resume in Car ON" else "Auto-Resume in Car OFF"
                    } else {
                        if (next) "המשך ניגון אוטומטי ברכב הופעל" else "המשך ניגון אוטומטי ברכב כובה"
                    }
                }
                SonifyCarMediaBrowserService.SETTING_TOGGLE_CAR_LAYOUT -> {
                    val next = if (prefs.carBrowseLayout == CarBrowseLayoutStyle.GRID) CarBrowseLayoutStyle.LIST else CarBrowseLayoutStyle.GRID
                    SonifyAndroidAutoStore.update(context) { it.copy(carBrowseLayout = next) }
                    toastMsg = if (isEn) "Car Menu Layout: ${next.labelEn}" else "תצוגת רכב: ${next.labelHe}"
                }
            }
            if (toastMsg.isNotBlank()) vm?.notifyStatus(toastMsg)
            notifyCarMenusChanged()
        }
    }

    fun handlePlayFromSearch(context: Context, query: String?) {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(context)
        if (!prefs.enableVoiceSearch && !prefs.googleAssistantEnabled) return
        val vm = vmRef?.get() ?: return
        val clean = query?.trim().orEmpty()
        mainHandler.post {
            vm.handlePlayFromSearchQuery(clean)
        }
    }

    fun handleSkipToQueueItem(queueId: Long) {
        val vm = vmRef?.get() ?: return
        mainHandler.post {
            val st = vm.uiState.value
            val idx = queueId.toInt()
            if (idx in st.queue.indices) {
                vm.playTrack(st.queue[idx], st.queue, autoPlay = true)
            }
        }
    }

    internal fun filterForCarSafety(tracks: List<Track>, state: UiState, prefs: AndroidAutoPrefs): List<Track> {
        val filtered = tracks.filterNot { trk ->
            (prefs.filterExplicitInCar && trk.isExplicit) ||
                (!state.settings.allowExplicit && trk.isExplicit) ||
                trk.id in state.hiddenTrackIds
        }
        if (!prefs.preferOfflineInCar || state.offlineTrackIds.isEmpty()) return filtered
        val (offlineFirst, onlineRest) = filtered.partition { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
        return offlineFirst + onlineRest
    }

    internal fun findPlaylistById(state: UiState, plId: String): Playlist? {
        return state.playlists.firstOrNull { it.id == plId }
            ?: state.homeMixPlaylists.firstOrNull { it.id == plId }
            ?: state.daylistPlaylist?.takeIf { it.id == plId }
            ?: state.infiniteSections.flatMap { it.playlists }.firstOrNull { it.id == plId }
    }

    internal fun resolveTrackPool(vm: AppViewModel, state: UiState, listTag: String): List<Track> {
        return when {
            listTag == "liked" -> state.likedTracks
            listTag == "recent" -> state.recentTracks
            listTag == "offline" -> (vm.collectAllOfflineTracks(state) + state.localAudioTracks).distinctBy { it.id }
            listTag == "local" -> state.localAudioTracks
            listTag == "community" -> state.communityTasteTracks.ifEmpty { state.trendingSongs }
            listTag == "trending" -> state.trendingSongs
            listTag == "podcasts" -> (state.likedTracks + state.recentTracks).distinctBy { it.id }.filter { it.isPodcastOrAudiobook }
            listTag.startsWith("pl_") -> findPlaylistById(state, listTag.removePrefix("pl_"))?.tracks.orEmpty()
            else -> state.recentTracks.ifEmpty { state.likedTracks }
        }
    }

    fun searchTracksForCar(context: Context, query: String, onResults: (List<Track>) -> Unit) {
        val vm = vmRef?.get()
        if (vm == null || query.isBlank()) {
            onResults(emptyList())
            return
        }
        val st = vm.uiState.value
        val prefs = SonifyAndroidAutoStore.ensureLoaded(context)
        bgScope.launch {
            val localPool = (st.likedTracks + st.recentTracks + vm.collectAllOfflineTracks(st) + st.localAudioTracks).distinctBy { it.id }
            val results = if (st.settings.offlineMode) {
                OfflineSmartSearchEngine.searchOfflineTracksSmart(query, localPool, st.strings.isEn).results
            } else {
                val remote = runCatching { vm.repo.searchTracks(query, st.settings, maxResults = 16) }.getOrDefault(emptyList())
                if (remote.isNotEmpty()) remote
                else OfflineSmartSearchEngine.searchOfflineTracksSmart(query, localPool, st.strings.isEn).results
            }
            val safe = filterForCarSafety(results, st, prefs).take(prefs.maxItemsPerCarShelf)
            mainHandler.post { onResults(safe) }
        }
    }
}

/**
 * Full-Featured Android Auto, Waze Audio Player, Google Maps Media Controls,
 * Google Assistant & Wear OS MediaBrowserService.
 * Uses pure Android Framework APIs (API 21+) — zero extra Gradle dependencies!
 */
class SonifyCarMediaBrowserService : MediaBrowserService() {

    companion object {
        const val ROOT_ID = "sonify_car_root"
        const val TAB_HOME = "sonify_car_tab_home"
        const val TAB_LIBRARY = "sonify_car_tab_library"
        const val TAB_OFFLINE = "sonify_car_tab_offline"
        const val TAB_SETTINGS = "sonify_car_tab_settings"

        const val FOLDER_LIKED = "sonify_car_folder_liked"
        const val FOLDER_RECENT = "sonify_car_folder_recent"
        const val FOLDER_COMMUNITY = "sonify_car_folder_community"
        const val FOLDER_PODCASTS = "sonify_car_folder_podcasts"
        const val FOLDER_LOCAL = "sonify_car_folder_local"
        const val PREFIX_FOLDER_PLAYLIST = "sonify_car_fpl::"
        const val PREFIX_PLAY_PLAYLIST = "sonify_car_ppl::"
        const val PREFIX_TRACK_IN_LIST = "sonify_car_trk::"
        const val PREFIX_CAR_SETTING = "sonify_car_set::"

        const val ITEM_ACTION_AI_DJ_DRIVE = "sonify_car_act::ai_dj_drive"
        const val ITEM_ACTION_SONG_RADIO = "sonify_car_act::song_radio"
        const val ITEM_PLAY_ALL_LIKED = "sonify_car_act::play_liked"
        const val ITEM_PLAY_ALL_OFFLINE = "sonify_car_act::play_offline"
        const val ITEM_PLAY_ALL_RECENT = "sonify_car_act::play_recent"
        const val ITEM_PLAY_COMMUNITY_TASTE = "sonify_car_act::play_community"

        // Interactive On-Car-Screen Settings IDs
        const val SETTING_TOGGLE_SHUFFLE = "${PREFIX_CAR_SETTING}shuffle"
        const val SETTING_CYCLE_REPEAT = "${PREFIX_CAR_SETTING}repeat"
        const val SETTING_CYCLE_CAR_EQ = "${PREFIX_CAR_SETTING}car_eq"
        const val SETTING_TOGGLE_AI_SOUND = "${PREFIX_CAR_SETTING}ai_sound"
        const val SETTING_TOGGLE_EXPLICIT_CAR = "${PREFIX_CAR_SETTING}explicit_car"
        const val SETTING_TOGGLE_OFFLINE_FIRST = "${PREFIX_CAR_SETTING}offline_first"
        const val SETTING_CYCLE_NAV_DUCK = "${PREFIX_CAR_SETTING}nav_duck"
        const val SETTING_TOGGLE_AUTO_PLAY = "${PREFIX_CAR_SETTING}auto_play"
        const val SETTING_TOGGLE_CAR_LAYOUT = "${PREFIX_CAR_SETTING}car_layout"

        // Official Android Auto Content Style Keys
        private const val EXTRA_CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val EXTRA_CONTENT_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val EXTRA_CONTENT_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val EXTRA_CONTENT_STYLE_GROUP_TITLE = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
        private const val EXTRA_SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2
    }

    private var fallbackSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val liveToken = SonifyCarRuntimeBridge.getLiveViewModel()?.audioEngine?.getMediaSessionToken()
            ?: MediaPillBridge.mediaSessionToken
        if (liveToken != null) {
            sessionToken = liveToken
        } else {
            val s = MediaSession(applicationContext, "SonifyCarFallbackSession").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() {
                        SonifyCarRuntimeBridge.handlePlayFromMediaId(applicationContext, ITEM_PLAY_ALL_RECENT)
                    }
                    override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                        if (!mediaId.isNullOrBlank()) {
                            SonifyCarRuntimeBridge.handlePlayFromMediaId(applicationContext, mediaId)
                        }
                    }
                    override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                        SonifyCarRuntimeBridge.handlePlayFromSearch(applicationContext, query)
                    }
                    override fun onCustomAction(action: String, extras: Bundle?) {
                        SonifyCarRuntimeBridge.handleCustomAction(applicationContext, action)
                    }
                    override fun onSkipToQueueItem(id: Long) {
                        SonifyCarRuntimeBridge.handleSkipToQueueItem(id)
                    }
                })
                setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(
                            PlaybackState.ACTION_PLAY or
                                PlaybackState.ACTION_PAUSE or
                                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
                                PlaybackState.ACTION_PLAY_FROM_SEARCH
                        )
                        .setState(PlaybackState.STATE_PAUSED, 0L, 0f)
                        .build()
                )
                isActive = true
            }
            fallbackSession = s
            sessionToken = s.sessionToken
        }
        SonifyCarRuntimeBridge.registerService(this)
    }

    fun bindLiveSessionToken(token: MediaSession.Token) {
        if (sessionToken != token) {
            runCatching {
                fallbackSession?.isActive = false
                fallbackSession?.release()
                fallbackSession = null
            }
            runCatching { sessionToken = token }
        }
    }

    override fun onDestroy() {
        SonifyCarRuntimeBridge.unregisterService(this)
        runCatching {
            fallbackSession?.isActive = false
            fallbackSession?.release()
            fallbackSession = null
        }
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(applicationContext)
        val pkgLow = clientPackageName.lowercase()

        val isWaze = pkgLow == "com.waze"
        val isMaps = pkgLow == "com.google.android.apps.maps"
        val isAuto = pkgLow.contains("gearhead") || pkgLow.contains("car") || pkgLow.contains("automotive")
        val isAssistant = pkgLow.contains("googlequicksearchbox") || pkgLow.contains("assistant")
        val isWear = pkgLow.contains("wearable")

        if (isAuto && !prefs.enabled) return null
        if (isWaze && !prefs.wazeIntegrationEnabled) return null
        if (isMaps && !prefs.googleMapsIntegrationEnabled) return null
        if (isAssistant && !prefs.googleAssistantEnabled) return null
        if (isWear && !prefs.wearOsWatchControl) return null

        SonifyCarRuntimeBridge.recordConnectedClient(clientPackageName)

        val browseStyle = if (prefs.carBrowseLayout == CarBrowseLayoutStyle.GRID) STYLE_GRID else STYLE_LIST
        val extras = Bundle().apply {
            putBoolean(EXTRA_CONTENT_STYLE_SUPPORTED, true)
            putInt(EXTRA_CONTENT_STYLE_BROWSABLE, browseStyle)
            putInt(EXTRA_CONTENT_STYLE_PLAYABLE, STYLE_LIST)
            putBoolean(EXTRA_SEARCH_SUPPORTED, prefs.enableVoiceSearch || prefs.googleAssistantEnabled)
        }
        return BrowserRoot(ROOT_ID, extras)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(applicationContext)
        val vm = SonifyCarRuntimeBridge.getLiveViewModel()
        val state = vm?.uiState?.value
        val isEn = state?.strings?.isEn ?: false
        val maxItems = prefs.maxItemsPerCarShelf

        val items = mutableListOf<MediaBrowser.MediaItem>()

        when {
            parentId == ROOT_ID -> {
                if (prefs.showHomeTab) {
                    items.add(browsableTab(TAB_HOME, if (isEn) "Home" else "בית ונסיעה", if (isEn) "Mixes, AI DJ & Recent" else "מיקסים, AI DJ ואחרונים"))
                }
                if (prefs.showLibraryTab) {
                    items.add(browsableTab(TAB_LIBRARY, if (isEn) "Library" else "הספרייה שלך", if (isEn) "Liked & Playlists" else "שירים שאהבת ופלייליסטים"))
                }
                if (prefs.showOfflineTab) {
                    items.add(browsableTab(TAB_OFFLINE, if (isEn) "Offline" else "אופליין", if (isEn) "Downloads & Device Audio" else "הורדות וקבצי מכשיר"))
                }
                if (prefs.showCarSettingsTab) {
                    items.add(browsableTab(TAB_SETTINGS, if (isEn) "Car Settings" else "הגדרות רכב", if (isEn) "Sound, Shuffle & Safety" else "סאונד, ערבוב ובטיחות"))
                }
                if (items.isEmpty()) {
                    items.add(browsableTab(TAB_HOME, if (isEn) "Home" else "בית", ""))
                }
            }

            parentId == TAB_HOME -> {
                val groupQuick = if (isEn) "Quick Drive Actions" else "הפעלה מהירה לנסיעה"
                items.add(playableAction(ITEM_ACTION_AI_DJ_DRIVE, if (isEn) "AI DJ • Drive Set" else "AI DJ • סט נסיעה", if (isEn) "Smart mix tailored to your drive" else "מיקס חכם מותאם לנסיעה שלך", groupQuick))
                items.add(playableAction(ITEM_PLAY_ALL_LIKED, if (isEn) "Play Liked Songs" else "נגן שירים שאהבת", "${readLikedTracks(state).size} ${if (isEn) "songs" else "שירים"}", groupQuick))
                items.add(playableAction(ITEM_PLAY_COMMUNITY_TASTE, if (isEn) "For Your Taste" else "מותאם לטעם שלך", if (isEn) "Community AI recommendations" else "המלצות חכמות לטעם שלך", groupQuick))
                items.add(playableAction(ITEM_ACTION_SONG_RADIO, if (isEn) "Start Radio" else "רדיו לשיר הנוכחי", if (isEn) "Similar vibe nonstop" else "שירים דומים ברצף", groupQuick))

                val groupMixes = if (isEn) "Made For You" else "במיוחד בשבילך"
                val mixes = state?.homeMixPlaylists.orEmpty()
                mixes.take(8).forEach { pl ->
                    items.add(
                        browsableItem(
                            id = "$PREFIX_FOLDER_PLAYLIST${pl.id}",
                            title = pl.name,
                            subtitle = "${pl.tracks.size} ${if (isEn) "tracks" else "שירים"}",
                            artworkUrl = pl.coverUrl,
                            groupTitle = groupMixes
                        )
                    )
                }

                val recent = readRecentTracks(state)
                if (recent.isNotEmpty()) {
                    val groupRec = if (isEn) "Recently Played" else "הושמעו לאחרונה"
                    recent.take(maxItems.coerceAtMost(14)).forEach { t ->
                        items.add(playableTrack(t, listTag = "recent", groupTitle = groupRec))
                    }
                }
            }

            parentId == TAB_LIBRARY -> {
                val likedCount = readLikedTracks(state).size
                val groupCore = if (isEn) "Your Collection" else "האוסף שלך"
                items.add(browsableItem(FOLDER_LIKED, if (isEn) "Liked Songs" else "שירים שאהבת", "$likedCount ${if (isEn) "songs" else "שירים"}", readLikedTracks(state).firstOrNull()?.artworkUrl.orEmpty(), groupCore))
                items.add(browsableItem(FOLDER_RECENT, if (isEn) "Recently Played" else "היסטוריית השמעה", "", readRecentTracks(state).firstOrNull()?.artworkUrl.orEmpty(), groupCore))
                items.add(browsableItem(FOLDER_PODCASTS, if (isEn) "Podcasts & Audiobooks" else "פודקאסטים וספרי שמע", "", "", groupCore))

                val groupPls = if (isEn) "Your Playlists" else "הפלייליסטים שלך"
                readUserPlaylists(state).take(maxItems).forEach { pl ->
                    items.add(
                        browsableItem(
                            id = "$PREFIX_FOLDER_PLAYLIST${pl.id}",
                            title = pl.name,
                            subtitle = "${pl.tracks.size} ${if (isEn) "songs" else "שירים"}",
                            artworkUrl = pl.coverUrl,
                            groupTitle = groupPls
                        )
                    )
                }
            }

            parentId == TAB_OFFLINE -> {
                val offlineTracks = readOfflineTracks(vm, state)
                val localTracks = state?.localAudioTracks.orEmpty()
                val groupTop = if (isEn) "Zero-Signal Driving" else "נסיעה ללא אינטרנט"
                items.add(
                    playableAction(
                        ITEM_PLAY_ALL_OFFLINE,
                        if (isEn) "Play All Offline Audio" else "נגן את כל הורדות האופליין",
                        "${offlineTracks.size} ${if (isEn) "tracks ready" else "שירים זמינים"}",
                        groupTop
                    )
                )
                if (localTracks.isNotEmpty()) {
                    items.add(browsableItem(FOLDER_LOCAL, if (isEn) "Device Audio Files" else "קבצי שמע במכשיר", "${localTracks.size} ${if (isEn) "files" else "קבצים"}", "", groupTop))
                }
                val groupSongs = if (isEn) "Downloaded Tracks" else "שירים שהורדו"
                offlineTracks.take(maxItems).forEach { t ->
                    items.add(playableTrack(t, listTag = "offline", groupTitle = groupSongs))
                }
            }

            parentId == TAB_SETTINGS -> {
                buildCarSettingsMenuItems(items, state, prefs, isEn)
            }

            parentId == FOLDER_LIKED -> {
                val tracks = readLikedTracks(state)
                if (tracks.isNotEmpty()) {
                    items.add(playableAction(ITEM_PLAY_ALL_LIKED, if (isEn) "Play All Liked" else "נגן הכל", "${tracks.size} ${if (isEn) "songs" else "שירים"}"))
                }
                tracks.take(maxItems).forEach { t -> items.add(playableTrack(t, "liked")) }
            }

            parentId == FOLDER_RECENT -> {
                val tracks = readRecentTracks(state)
                if (tracks.isNotEmpty()) {
                    items.add(playableAction(ITEM_PLAY_ALL_RECENT, if (isEn) "Play Recent" else "נגן אחרונים", "${tracks.size} ${if (isEn) "songs" else "שירים"}"))
                }
                tracks.take(maxItems).forEach { t -> items.add(playableTrack(t, "recent")) }
            }

            parentId == FOLDER_COMMUNITY -> {
                val tracks = state?.communityTasteTracks.orEmpty().ifEmpty { state?.trendingSongs.orEmpty() }
                tracks.take(maxItems).forEach { t -> items.add(playableTrack(t, "community")) }
            }

            parentId == FOLDER_PODCASTS -> {
                val pods = (readLikedTracks(state) + readRecentTracks(state)).distinctBy { it.id }.filter { it.isPodcastOrAudiobook }
                pods.take(maxItems).forEach { t -> items.add(playableTrack(t, "podcasts")) }
            }

            parentId == FOLDER_LOCAL -> {
                state?.localAudioTracks.orEmpty().take(maxItems).forEach { t -> items.add(playableTrack(t, "local")) }
            }

            parentId.startsWith(PREFIX_FOLDER_PLAYLIST) -> {
                val plId = parentId.removePrefix(PREFIX_FOLDER_PLAYLIST)
                val pl = if (state != null) SonifyCarRuntimeBridge.findPlaylistById(state, plId)
                else readUserPlaylists(null).firstOrNull { it.id == plId }
                if (pl != null) {
                    if (pl.tracks.isNotEmpty()) {
                        items.add(
                            playableAction(
                                "$PREFIX_PLAY_PLAYLIST${pl.id}",
                                if (isEn) "Play ${pl.name}" else "נגן את ${pl.name}",
                                "${pl.tracks.size} ${if (isEn) "songs" else "שירים"}"
                            )
                        )
                    }
                    pl.tracks.take(maxItems).forEach { t ->
                        items.add(playableTrack(t, "pl_${pl.id}"))
                    }
                }
            }
        }

        result.sendResult(items)
    }

    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(applicationContext)
        if (!prefs.enableVoiceSearch && !prefs.googleAssistantEnabled) {
            result.sendResult(mutableListOf())
            return
        }
        result.detach()
        SonifyCarRuntimeBridge.searchTracksForCar(applicationContext, query) { tracks ->
            val out = tracks.map { t -> playableTrack(t, "recent") }.toMutableList()
            result.sendResult(out)
        }
    }

    private fun buildCarSettingsMenuItems(
        out: MutableList<MediaBrowser.MediaItem>,
        state: UiState?,
        prefs: AndroidAutoPrefs,
        isEn: Boolean
    ) {
        val onTxt = if (isEn) "ON" else "פעיל"
        val offTxt = if (isEn) "OFF" else "כבוי"

        val groupPlayback = if (isEn) "Car Playback Controls" else "שליטה בניגון ברכב"
        val shuffleOn = state?.shuffleEnabled == true
        out.add(
            playableAction(
                SETTING_TOGGLE_SHUFFLE,
                if (isEn) "Shuffle: ${if (shuffleOn) onTxt else offTxt}" else "ערבוב (Shuffle): ${if (shuffleOn) onTxt else offTxt}",
                if (isEn) "Tap to toggle shuffle mode" else "לחץ להפעלה או כיבוי",
                groupPlayback
            )
        )
        val repLbl = when (state?.repeatMode ?: RepeatMode.OFF) {
            RepeatMode.OFF -> if (isEn) "OFF" else "כבוי"
            RepeatMode.ALL -> if (isEn) "All" else "הכל"
            RepeatMode.ONE -> if (isEn) "One Song" else "שיר אחד"
        }
        out.add(
            playableAction(
                SETTING_CYCLE_REPEAT,
                if (isEn) "Repeat: $repLbl" else "חזרה (Repeat): $repLbl",
                if (isEn) "Tap to cycle repeat mode" else "לחץ להחלפת מצב חזרה",
                groupPlayback
            )
        )

        val groupAudio = if (isEn) "Car Sound & Navigation" else "סאונד לרכב וניווט"
        out.add(
            playableAction(
                SETTING_CYCLE_CAR_EQ,
                if (isEn) "Car Sound: ${prefs.carAudioProfile.labelEn}" else "סאונד לרכב: ${prefs.carAudioProfile.labelHe}",
                prefs.carAudioProfile.desc(isEn),
                groupAudio
            )
        )
        val aiOn = state?.aiMusicEnhanceEnabled == true
        out.add(
            playableAction(
                SETTING_TOGGLE_AI_SOUND,
                if (isEn) "AI Sound Master: ${if (aiOn) onTxt else offTxt}" else "שיפור סאונד AI: ${if (aiOn) onTxt else offTxt}",
                if (isEn) "Real-time vocal & bass mastering" else "מאסטרינג חי לרכב והגנת צרידות",
                groupAudio
            )
        )
        out.add(
            playableAction(
                SETTING_CYCLE_NAV_DUCK,
                if (isEn) "Waze/Maps Prompts: ${prefs.navVoiceDuckMode.labelEn}" else "הנחיות Waze/Maps: ${prefs.navVoiceDuckMode.labelHe}",
                if (isEn) "Tap to switch navigation ducking" else "לחץ לבחירת התנהגות בזמן הנחיית ניווט",
                groupAudio
            )
        )

        val groupSafety = if (isEn) "Safety & Driving Preferences" else "בטיחות והעדפות נהיגה"
        out.add(
            playableAction(
                SETTING_TOGGLE_EXPLICIT_CAR,
                if (isEn) "Family Safe (Hide Explicit): ${if (prefs.filterExplicitInCar) onTxt else offTxt}" else "מצב משפחה (ללא בוטה): ${if (prefs.filterExplicitInCar) onTxt else offTxt}",
                if (isEn) "Blocks explicit songs on car screen" else "מסנן שירים בוטים בנסיעה משפחתית",
                groupSafety
            )
        )
        out.add(
            playableAction(
                SETTING_TOGGLE_OFFLINE_FIRST,
                if (isEn) "Prefer Offline Tracks: ${if (prefs.preferOfflineInCar) onTxt else offTxt}" else "העדף אופליין במנהרות: ${if (prefs.preferOfflineInCar) onTxt else offTxt}",
                if (isEn) "Prioritizes downloaded songs first" else "מציג ומנגן הורדות אופליין ראשונות",
                groupSafety
            )
        )
        out.add(
            playableAction(
                SETTING_TOGGLE_AUTO_PLAY,
                if (isEn) "Auto-Resume in Car: ${if (prefs.autoStartOnCarConnect) onTxt else offTxt}" else "המשך ניגון אוטומטי: ${if (prefs.autoStartOnCarConnect) onTxt else offTxt}",
                if (isEn) "Resume playback on car connect" else "ממשיך אוטומטית בחיבור לרכב",
                groupSafety
            )
        )
        out.add(
            playableAction(
                SETTING_TOGGLE_CAR_LAYOUT,
                if (isEn) "Car Menu View: ${prefs.carBrowseLayout.labelEn}" else "תצוגת תפריט: ${prefs.carBrowseLayout.labelHe}",
                if (isEn) "Switch between Grid and List" else "החלפה בין רשת אריחים לרשימה",
                groupSafety
            )
        )
    }

    private fun browsableTab(id: String, title: String, subtitle: String): MediaBrowser.MediaItem {
        val desc = MediaDescription.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .build()
        return MediaBrowser.MediaItem(desc, MediaBrowser.MediaItem.FLAG_BROWSABLE)
    }

    private fun browsableItem(
        id: String,
        title: String,
        subtitle: String,
        artworkUrl: String = "",
        groupTitle: String? = null
    ): MediaBrowser.MediaItem {
        val extras = Bundle().apply {
            if (!groupTitle.isNullOrBlank()) putString(EXTRA_CONTENT_STYLE_GROUP_TITLE, groupTitle)
        }
        val b = MediaDescription.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setExtras(extras)
        if (artworkUrl.startsWith("http")) {
            b.setIconUri(Uri.parse(artworkUrl))
        }
        return MediaBrowser.MediaItem(b.build(), MediaBrowser.MediaItem.FLAG_BROWSABLE)
    }

    private fun playableAction(
        id: String,
        title: String,
        subtitle: String,
        groupTitle: String? = null
    ): MediaBrowser.MediaItem {
        val extras = Bundle().apply {
            if (!groupTitle.isNullOrBlank()) putString(EXTRA_CONTENT_STYLE_GROUP_TITLE, groupTitle)
        }
        val desc = MediaDescription.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setExtras(extras)
            .build()
        return MediaBrowser.MediaItem(desc, MediaBrowser.MediaItem.FLAG_PLAYABLE)
    }

    private fun playableTrack(
        track: Track,
        listTag: String,
        groupTitle: String? = null
    ): MediaBrowser.MediaItem {
        val extras = Bundle().apply {
            if (!groupTitle.isNullOrBlank()) putString(EXTRA_CONTENT_STYLE_GROUP_TITLE, groupTitle)
        }
        val b = MediaDescription.Builder()
            .setMediaId("$PREFIX_TRACK_IN_LIST$listTag::${track.id}")
            .setTitle(track.title)
            .setSubtitle(track.artist)
            .setExtras(extras)
        if (track.artworkUrl.startsWith("http")) {
            b.setIconUri(Uri.parse(track.artworkUrl))
        }
        return MediaBrowser.MediaItem(b.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE)
    }

    // Cold-start fallback readers so Android Auto & Waze show your real library even before MainActivity opens!
    private fun readLikedTracks(state: UiState?): List<Track> {
        if (state != null) return state.likedTracks
        val p = applicationContext.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
        return AppStatePersistence.decodeTracks(p.getString("liked_tracks", "[]") ?: "[]")
    }

    private fun readRecentTracks(state: UiState?): List<Track> {
        if (state != null) return state.recentTracks
        val p = applicationContext.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
        return AppStatePersistence.decodeTracks(p.getString("recent_tracks", "[]") ?: "[]")
    }

    private fun readUserPlaylists(state: UiState?): List<Playlist> {
        if (state != null) return state.playlists
        val p = applicationContext.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
        return AppStatePersistence.decodePlaylists(p.getString("playlists", "[]") ?: "[]")
    }

    private fun readOfflineTracks(vm: AppViewModel?, state: UiState?): List<Track> {
        if (vm != null && state != null) {
            return (vm.collectAllOfflineTracks(state) + state.localAudioTracks).distinctBy { it.id }
        }
        val p = applicationContext.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
        return AppStatePersistence.decodeTracks(p.getString("offline_tracks_catalog", "[]") ?: "[]")
    }
}
