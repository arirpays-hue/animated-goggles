package com.sonify.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build

/**
 * Dynamic App-Icon Long-Press Shortcuts (Android 7.1+ / API 25+):
 * - Publishes 4 Spotify-style launcher shortcuts with crisp adaptive vector-drawn Bitmap icons
 *   (zero XML / strings.xml / drawable resource dependencies).
 * - Automatically adapts labels to Hebrew / English and Offline Mode.
 */
object SonifyAppShortcuts {
    const val SHORTCUT_SEARCH = "sonify_sc_search"
    const val SHORTCUT_LIKED = "sonify_sc_liked"
    const val SHORTCUT_OFFLINE = "sonify_sc_offline"
    const val SHORTCUT_AI_DJ = "sonify_sc_ai_dj"
    const val SHORTCUT_LOCAL = "sonify_sc_local"

    fun publishDynamicShortcuts(context: Context, state: UiState) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val appCtx = context.applicationContext
        val isEn = state.strings.isEn
        val isOffline = state.settings.offlineMode

        runCatching {
            val sm = appCtx.getSystemService(ShortcutManager::class.java) ?: return
            val shortcuts = buildList {
                // 1. Search
                add(
                    buildShortcut(
                        appCtx = appCtx,
                        id = SHORTCUT_SEARCH,
                        shortLabel = if (isEn) "Search" else "חיפוש",
                        longLabel = if (isEn) "Search Songs & Artists" else "חיפוש שירים ואמנים",
                        uri = SonifyAppNavigationRouter.URI_SHORTCUT_SEARCH,
                        extraAction = SonifyAppNavigationRouter.ACTION_SEARCH,
                        icon = createIcon(renderSearchIconBitmap()),
                        rank = 0
                    )
                )
                // 2. Liked Songs
                add(
                    buildShortcut(
                        appCtx = appCtx,
                        id = SHORTCUT_LIKED,
                        shortLabel = if (isEn) "Liked Songs" else "שירים שאהבתי",
                        longLabel = if (isEn) "Open Liked Songs" else "פתח השירים שאהבתי",
                        uri = SonifyAppNavigationRouter.URI_SHORTCUT_LIKED,
                        extraAction = SonifyAppNavigationRouter.ACTION_LIKED,
                        icon = createIcon(renderLikedIconBitmap()),
                        rank = 1
                    )
                )
                // 3. Offline Downloads
                add(
                    buildShortcut(
                        appCtx = appCtx,
                        id = SHORTCUT_OFFLINE,
                        shortLabel = if (isEn) "Downloads" else "הורדות אופליין",
                        longLabel = if (isEn) "Offline Downloads" else "פתח הורדות אופליין",
                        uri = SonifyAppNavigationRouter.URI_SHORTCUT_OFFLINE,
                        extraAction = SonifyAppNavigationRouter.ACTION_OFFLINE,
                        icon = createIcon(renderOfflineIconBitmap()),
                        rank = 2
                    )
                )
                // 4. AI DJ (or Device Audio when in Offline Mode)
                if (isOffline) {
                    add(
                        buildShortcut(
                            appCtx = appCtx,
                            id = SHORTCUT_LOCAL,
                            shortLabel = if (isEn) "Device Audio" else "קבצי המכשיר",
                            longLabel = if (isEn) "Local Device Audio" else "קבצי שמע במכשיר",
                            uri = SonifyAppNavigationRouter.URI_SHORTCUT_LOCAL,
                            extraAction = SonifyAppNavigationRouter.ACTION_LOCAL,
                            icon = createIcon(renderLocalAudioIconBitmap()),
                            rank = 3
                        )
                    )
                } else {
                    add(
                        buildShortcut(
                            appCtx = appCtx,
                            id = SHORTCUT_AI_DJ,
                            shortLabel = "AI DJ",
                            longLabel = if (isEn) "Launch AI DJ" else "הפעל AI DJ",
                            uri = SonifyAppNavigationRouter.URI_SHORTCUT_AI_DJ,
                            extraAction = SonifyAppNavigationRouter.ACTION_AI_DJ,
                            icon = createIcon(renderAiDjIconBitmap()),
                            rank = 3
                        )
                    )
                }
            }.take(sm.maxShortcutCountPerActivity.coerceAtLeast(4).coerceAtMost(4))

            sm.dynamicShortcuts = shortcuts
        }
    }

    private fun buildShortcut(
        appCtx: Context,
        id: String,
        shortLabel: String,
        longLabel: String,
        uri: String,
        extraAction: String,
        icon: Icon,
        rank: Int
    ): ShortcutInfo {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), appCtx, MainActivity::class.java).apply {
            putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, extraAction)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return ShortcutInfo.Builder(appCtx, id)
            .setShortLabel(shortLabel)
            .setLongLabel(longLabel)
            .setIcon(icon)
            .setIntent(intent)
            .setRank(rank)
            .build()
    }

    private fun createIcon(bitmap: Bitmap): Icon {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Icon.createWithAdaptiveBitmap(bitmap)
        } else {
            Icon.createWithBitmap(bitmap)
        }
    }

    private fun newGradientCanvas(colorStart: Int, colorEnd: Int): Pair<Bitmap, Canvas> {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colorStart, colorEnd, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)
        return bmp to canvas
    }

    private fun renderSearchIconBitmap(): Bitmap {
        val (bmp, c) = newGradientCanvas(0xFF1F1F1F.toInt(), 0xFF121212.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = omniBeatGlassSafeColorInt(0xFF1DB954.toInt())
            style = Paint.Style.STROKE
            strokeWidth = 11f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawCircle(86f, 86f, 27f, p)
        c.drawLine(106f, 106f, 130f, 130f, p)
        return bmp
    }

    private fun renderLikedIconBitmap(): Bitmap {
        val (bmp, c) = newGradientCanvas(0xFF450AF5.toInt(), 0xFF8E8EE5.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val path = Path().apply {
            moveTo(96f, 134f)
            cubicTo(96f, 134f, 52f, 105f, 52f, 77f)
            cubicTo(52f, 60f, 65f, 50f, 78f, 50f)
            cubicTo(86f, 50f, 93f, 55f, 96f, 62f)
            cubicTo(99f, 55f, 106f, 50f, 114f, 50f)
            cubicTo(127f, 50f, 140f, 60f, 140f, 77f)
            cubicTo(140f, 105f, 96f, 134f, 96f, 134f)
            close()
        }
        c.drawPath(path, p)
        return bmp
    }

    private fun renderOfflineIconBitmap(): Bitmap {
        val (bmp, c) = newGradientCanvas(omniBeatGlassSafeColorInt(0xFF007A5E.toInt()), omniBeatGlassSafeColorInt(0xFF004D40.toInt()))
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        c.drawCircle(96f, 96f, 40f, ring)
        c.drawLine(96f, 72f, 96f, 115f, ring)
        val chevron = Path().apply {
            moveTo(78f, 99f)
            lineTo(96f, 117f)
            lineTo(114f, 99f)
        }
        c.drawPath(chevron, ring)
        return bmp
    }

    private fun renderAiDjIconBitmap(): Bitmap {
        val (bmp, c) = newGradientCanvas(omniBeatGlassSafeColorInt(0xFF1DB954.toInt()), 0xFF0D47A1.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val star = Path().apply {
            moveTo(96f, 48f)
            quadTo(96f, 96f, 144f, 96f)
            quadTo(96f, 96f, 96f, 144f)
            quadTo(96f, 96f, 48f, 96f)
            quadTo(96f, 96f, 96f, 48f)
            close()
        }
        c.drawPath(star, p)
        return bmp
    }

    private fun renderLocalAudioIconBitmap(): Bitmap {
        val (bmp, c) = newGradientCanvas(0xFF1E3264.toInt(), 0xFF0F1B3D.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val stem = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeCap = Paint.Cap.ROUND
        }
        c.drawCircle(84f, 122f, 15f, p)
        c.drawLine(96f, 120f, 96f, 62f, stem)
        c.drawLine(96f, 62f, 124f, 70f, stem)
        return bmp
    }
}

/**
 * Widget PendingIntent Builder:
 * Every widget icon (logo, artwork/title, 4 quick tiles, purple Liked Songs heart) gets a unique
 * requestCode + URI + explicit extras so Android never merges PendingIntents or blocks launches.
 */
object SonifyWidgetIntents {
    private const val REQ_NOW_PLAYING = 7400
    private const val REQ_LIKED = 7401
    private const val REQ_HOME = 7402
    private const val REQ_LIBRARY = 7403
    private const val REQ_TILE_BASE = 7410

    fun buildHomePendingIntent(context: Context): PendingIntent {
        val appCtx = context.applicationContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SonifyAppNavigationRouter.URI_WIDGET_HOME), appCtx, MainActivity::class.java).apply {
            putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appCtx,
            REQ_HOME,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildLibraryPendingIntent(context: Context): PendingIntent {
        val appCtx = context.applicationContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SonifyAppNavigationRouter.URI_WIDGET_LIBRARY), appCtx, MainActivity::class.java).apply {
            putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_LIBRARY)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appCtx,
            REQ_LIBRARY,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildNowPlayingPendingIntent(context: Context): PendingIntent {
        val appCtx = context.applicationContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SonifyAppNavigationRouter.URI_WIDGET_NOW_PLAYING), appCtx, MainActivity::class.java).apply {
            putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_NOW_PLAYING)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appCtx,
            REQ_NOW_PLAYING,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildLikedPendingIntent(context: Context): PendingIntent {
        val appCtx = context.applicationContext
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SonifyAppNavigationRouter.URI_WIDGET_LIKED), appCtx, MainActivity::class.java).apply {
            putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_LIKED)
            putExtra(SonifyAppNavigationRouter.EXTRA_WIDGET_OPEN_LIKED, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appCtx,
            REQ_LIKED,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildTilePendingIntent(
        context: Context,
        playlistId: String?,
        trackId: String?,
        slotIndex: Int
    ): PendingIntent {
        val appCtx = context.applicationContext
        val cleanPl = playlistId?.trim().orEmpty()
        val cleanTr = trackId?.trim().orEmpty()
        val uri = when {
            cleanPl.isNotBlank() -> Uri.parse("sonify://widget/playlist/${Uri.encode(cleanPl)}")
            cleanTr.isNotBlank() -> Uri.parse("sonify://widget/track/${Uri.encode(cleanTr)}")
            else -> Uri.parse(SonifyAppNavigationRouter.URI_WIDGET_LIBRARY)
        }
        val intent = Intent(Intent.ACTION_VIEW, uri, appCtx, MainActivity::class.java).apply {
            if (cleanPl.isNotBlank()) {
                putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_OPEN_PLAYLIST)
                putExtra(SonifyAppNavigationRouter.EXTRA_PLAYLIST_ID, cleanPl)
            } else if (cleanTr.isNotBlank()) {
                putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_PLAY_TRACK)
                putExtra(SonifyAppNavigationRouter.EXTRA_TRACK_ID, cleanTr)
            } else {
                putExtra(SonifyAppNavigationRouter.EXTRA_NAV_ACTION, SonifyAppNavigationRouter.ACTION_LIBRARY)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appCtx,
            REQ_TILE_BASE + slotIndex.coerceIn(0, 20),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/**
 * Unified Router for both App-Icon Long-Press Shortcuts and Home-Screen Widget Tiles.
 */
object SonifyAppNavigationRouter {
    const val EXTRA_NAV_ACTION = "sonify_nav_action"
    const val EXTRA_PLAYLIST_ID = "sonify_widget_playlist_id"
    const val EXTRA_TRACK_ID = "sonify_widget_track_id"
    const val EXTRA_WIDGET_OPEN_LIKED = "sonify_widget_open_liked"

    const val ACTION_HOME = "home"
    const val ACTION_SEARCH = "search"
    const val ACTION_LIBRARY = "library"
    const val ACTION_LIKED = "liked"
    const val ACTION_OFFLINE = "offline"
    const val ACTION_LOCAL = "local"
    const val ACTION_AI_DJ = "ai_dj"
    const val ACTION_NOW_PLAYING = "now_playing"
    const val ACTION_OPEN_PLAYLIST = "open_playlist"
    const val ACTION_PLAY_TRACK = "play_track"

    const val URI_SHORTCUT_SEARCH = "sonify://shortcut/search"
    const val URI_SHORTCUT_LIKED = "sonify://shortcut/liked"
    const val URI_SHORTCUT_OFFLINE = "sonify://shortcut/offline"
    const val URI_SHORTCUT_LOCAL = "sonify://shortcut/local"
    const val URI_SHORTCUT_AI_DJ = "sonify://shortcut/ai_dj"
    const val URI_WIDGET_HOME = "sonify://widget/home"
    const val URI_WIDGET_LIBRARY = "sonify://widget/library"
    const val URI_WIDGET_LIKED = "sonify://widget/liked"
    const val URI_WIDGET_NOW_PLAYING = "sonify://widget/now_playing"

    private data class NavCommand(
        val action: String,
        val targetId: String = ""
    )

    @Volatile private var pendingCommand: NavCommand? = null

    fun isNavigationIntent(intent: Intent?): Boolean = parseIntent(intent) != null

    /**
     * Parses shortcut / widget navigation intents and executes them immediately on [vm].
     * Returns `true` if handled, `false` otherwise (so normal share deep links continue).
     */
    fun handleIntent(intent: Intent?, vm: AppViewModel?): Boolean {
        val cmd = parseIntent(intent) ?: return false
        clearConsumedIntent(intent)
        if (vm == null) {
            pendingCommand = cmd
            return true
        }
        executeCommand(cmd, vm)
        return true
    }

    fun consumePendingIfAny(vm: AppViewModel) {
        val cmd = pendingCommand ?: return
        pendingCommand = null
        executeCommand(cmd, vm)
    }

    fun openWidgetQuickTile(vm: AppViewModel, playlistId: String?, trackId: String?) {
        val cleanPl = playlistId?.trim().orEmpty()
        val cleanTr = trackId?.trim().orEmpty()
        when {
            cleanPl.isNotBlank() -> executeCommand(NavCommand(ACTION_OPEN_PLAYLIST, cleanPl), vm)
            cleanTr.isNotBlank() -> executeCommand(NavCommand(ACTION_PLAY_TRACK, cleanTr), vm)
            else -> executeCommand(NavCommand(ACTION_NOW_PLAYING), vm)
        }
    }

    private fun parseIntent(intent: Intent?): NavCommand? {
        if (intent == null) return null

        // 1. Explicit extras
        if (intent.getBooleanExtra(EXTRA_WIDGET_OPEN_LIKED, false) ||
            intent.getBooleanExtra("open_liked", false)
        ) {
            return NavCommand(ACTION_LIKED)
        }

        val explicitPl = intent.getStringExtra(EXTRA_PLAYLIST_ID)
            ?: intent.getStringExtra("widget_playlist_id")
            ?: intent.getStringExtra("playlist_id")
        if (!explicitPl.isNullOrBlank()) {
            return NavCommand(ACTION_OPEN_PLAYLIST, explicitPl.trim())
        }

        val explicitTr = intent.getStringExtra(EXTRA_TRACK_ID)
            ?: intent.getStringExtra("widget_track_id")
            ?: intent.getStringExtra("track_id")
        if (!explicitTr.isNullOrBlank()) {
            return NavCommand(ACTION_PLAY_TRACK, explicitTr.trim())
        }

        val explicitAction = intent.getStringExtra(EXTRA_NAV_ACTION)?.trim().orEmpty()
        if (explicitAction.isNotBlank()) {
            return NavCommand(explicitAction)
        }

        // 2. sonify://shortcut/..., sonify://widget/..., or legacy widget URIs (sonify://liked, sonify://home)
        val uri = intent.data ?: return null
        if (!uri.scheme.equals("sonify", ignoreCase = true)) return null
        val host = uri.host?.lowercase().orEmpty()
        val segments = uri.pathSegments.orEmpty()
        val first = segments.getOrNull(0)?.lowercase().orEmpty()
        val second = segments.getOrNull(1).orEmpty()

        return when (host) {
            "liked" -> NavCommand(ACTION_LIKED)
            "home" -> NavCommand(ACTION_HOME)
            "library" -> NavCommand(ACTION_LIBRARY)
            "shortcut" -> when (first) {
                "search" -> NavCommand(ACTION_SEARCH)
                "liked" -> NavCommand(ACTION_LIKED)
                "offline" -> NavCommand(ACTION_OFFLINE)
                "local" -> NavCommand(ACTION_LOCAL)
                "ai_dj", "dj" -> NavCommand(ACTION_AI_DJ)
                else -> null
            }
            "widget" -> when (first) {
                "home" -> NavCommand(ACTION_HOME)
                "library" -> NavCommand(ACTION_LIBRARY)
                "liked" -> NavCommand(ACTION_LIKED)
                "now_playing", "player" -> NavCommand(ACTION_NOW_PLAYING)
                "playlist" -> if (second.isNotBlank()) NavCommand(ACTION_OPEN_PLAYLIST, Uri.decode(second)) else null
                "track" -> if (second.isNotBlank()) NavCommand(ACTION_PLAY_TRACK, Uri.decode(second)) else null
                else -> null
            }
            else -> null
        }
    }

    private fun clearConsumedIntent(intent: Intent?) {
        if (intent == null) return
        runCatching {
            intent.removeExtra(EXTRA_NAV_ACTION)
            intent.removeExtra(EXTRA_PLAYLIST_ID)
            intent.removeExtra(EXTRA_TRACK_ID)
            intent.removeExtra(EXTRA_WIDGET_OPEN_LIKED)
            intent.removeExtra("widget_playlist_id")
            intent.removeExtra("widget_track_id")
            intent.removeExtra("playlist_id")
            intent.removeExtra("track_id")
            intent.removeExtra("open_liked")
            val scheme = intent.data?.scheme
            val host = intent.data?.host?.lowercase()
            if (scheme.equals("sonify", ignoreCase = true) &&
                (host == "shortcut" || host == "widget" || host == "liked" || host == "home" || host == "library")
            ) {
                intent.data = null
            }
        }
    }

    private fun executeCommand(cmd: NavCommand, vm: AppViewModel) {
        val st = vm.uiState.value
        when (cmd.action) {
            ACTION_HOME -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.selectTab(MainTab.HOME)
            }
            ACTION_SEARCH -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.selectTab(MainTab.SEARCH)
            }
            ACTION_LIBRARY -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.selectTab(MainTab.LIBRARY)
            }
            ACTION_LIKED -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.openLikedSongsPlaylist()
            }
            ACTION_OFFLINE -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.openOfflineDownloadsPlaylist()
            }
            ACTION_LOCAL -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.openLocalFilesPlaylist()
            }
            ACTION_AI_DJ -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                vm.startAiDj()
            }
            ACTION_NOW_PLAYING -> {
                vm.setShowSettings(false)
                if (st.currentTrack != null) {
                    vm.setShowNowPlaying(true)
                } else {
                    vm.selectTab(MainTab.HOME)
                }
            }
            ACTION_OPEN_PLAYLIST -> {
                vm.setShowNowPlaying(false)
                vm.setShowSettings(false)
                val targetId = cmd.targetId.removePrefix("pl_")
                when (targetId) {
                    "virtual_liked" -> vm.openLikedSongsPlaylist()
                    "virtual_offline", "offline_backup" -> vm.openOfflineDownloadsPlaylist()
                    "virtual_local" -> vm.openLocalFilesPlaylist()
                    else -> {
                        val foundPl = st.playlists.firstOrNull { it.id == targetId }
                            ?: st.homeMixPlaylists.firstOrNull { it.id == targetId }
                            ?: st.daylistPlaylist?.takeIf { it.id == targetId }
                        if (foundPl != null) {
                            vm.openPlaylist(foundPl)
                        } else {
                            val recentEntry = st.recentPlaylists.firstOrNull { it.playlistId == targetId }
                            if (recentEntry != null) {
                                vm.openRecentPlaylistEntry(recentEntry)
                            } else {
                                vm.selectTab(MainTab.LIBRARY)
                            }
                        }
                    }
                }
            }
            ACTION_PLAY_TRACK -> {
                vm.setShowSettings(false)
                val targetId = cmd.targetId.removePrefix("tr_")
                if (st.currentTrack?.id == targetId) {
                    if (!st.isPlaying) vm.togglePlayPause()
                    vm.setShowNowPlaying(true)
                    return
                }
                val matchedRecent = st.recentTracks.firstOrNull { it.id == targetId }
                val matchedLiked = if (matchedRecent == null) st.likedTracks.firstOrNull { it.id == targetId } else null
                val matchedFromPl = if (matchedRecent == null && matchedLiked == null) {
                    st.playlists.firstNotNullOfOrNull { pl -> pl.tracks.firstOrNull { it.id == targetId }?.let { it to pl } }
                } else null
                val matchedTrending = if (matchedRecent == null && matchedLiked == null && matchedFromPl == null) {
                    st.trendingSongs.firstOrNull { it.id == targetId }
                } else null
                val matchedLocal = if (matchedRecent == null && matchedLiked == null && matchedFromPl == null && matchedTrending == null) {
                    st.localAudioTracks.firstOrNull { it.id == targetId }
                } else null
                val matchedOffline = if (matchedRecent == null && matchedLiked == null && matchedFromPl == null && matchedTrending == null && matchedLocal == null) {
                    vm.offlineCatalog[targetId]
                } else null

                when {
                    matchedRecent != null -> {
                        vm.playTrack(matchedRecent, st.recentTracks)
                        vm.setShowNowPlaying(true)
                    }
                    matchedLiked != null -> {
                        vm.playTrack(matchedLiked, st.likedTracks)
                        vm.setShowNowPlaying(true)
                    }
                    matchedFromPl != null -> {
                        vm.playTrack(matchedFromPl.first, matchedFromPl.second.tracks, sourcePlaylist = matchedFromPl.second)
                        vm.setShowNowPlaying(true)
                    }
                    matchedTrending != null -> {
                        vm.playTrack(matchedTrending, st.trendingSongs)
                        vm.setShowNowPlaying(true)
                    }
                    matchedLocal != null -> {
                        vm.playTrack(matchedLocal, st.localAudioTracks)
                        vm.setShowNowPlaying(true)
                    }
                    matchedOffline != null -> {
                        vm.playTrack(matchedOffline, listOf(matchedOffline))
                        vm.setShowNowPlaying(true)
                    }
                    targetId.isNotBlank() -> {
                        vm.handleIncomingDeepLink("sonify://track/$targetId")
                    }
                    st.currentTrack != null -> {
                        vm.setShowNowPlaying(true)
                    }
                }
            }
        }
    }
}
