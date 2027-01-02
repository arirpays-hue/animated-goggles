package com.sonify.app

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.palette.graphics.Palette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

object WidgetActionBridge {
    private const val PREF_NAME = "sonify_widget_state_v1"
    private const val SHELF_HEIGHT_DP = 62f

    // Cohesive OmniBeat Default Liquid-Glass Palette (Pink -> Violet -> Cyan-Blue)
    private const val DEFAULT_CARD_START = 0xFF2B133D.toInt()
    private const val DEFAULT_CARD_MID = 0xFF171333.toInt()
    private const val DEFAULT_CARD_END = 0xFF0E2647.toInt()
    private const val DEFAULT_ORB_START = 0xFFFF4D9E.toInt()
    private const val DEFAULT_ORB_MID = 0xFF9B51E0.toInt()
    private const val DEFAULT_ORB_END = 0xFF2FA9F5.toInt()
    private const val LEGACY_DEFAULT_ACCENT = 0xFF6E655B.toInt()

    var onPrev: (() -> Unit)? = null
    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onLike: (() -> Unit)? = null

    private data class SongWidgetColors(
        val cardStart: Int,
        val cardMid: Int,
        val cardEnd: Int,
        val orbStart: Int,
        val orbMid: Int,
        val orbEnd: Int
    )

    private val defaultColors = SongWidgetColors(
        cardStart = DEFAULT_CARD_START,
        cardMid = DEFAULT_CARD_MID,
        cardEnd = DEFAULT_CARD_END,
        orbStart = DEFAULT_ORB_START,
        orbMid = DEFAULT_ORB_MID,
        orbEnd = DEFAULT_ORB_END
    )

    private val artCache = LruCache<String, Bitmap>(16)
    private val songPaletteCache = LruCache<String, SongWidgetColors>(20)
    private val widgetExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var prefsLoaded: Boolean = false
    @Volatile private var lastTitle: String = "OmniBeat"
    @Volatile private var lastArtist: String = "לחץ להפעלה"
    @Volatile private var lastArtworkUrl: String = ""
    @Volatile private var lastTrackId: String = ""
    @Volatile private var lastPlaying: Boolean = false
    @Volatile private var lastLiked: Boolean = false
    private val stateLock = Any()
    @Volatile private var hasSongPalette: Boolean = false
    @Volatile private var paletteArtworkUrl: String = ""
    @Volatile private var lastCardStartColor: Int = DEFAULT_CARD_START
    @Volatile private var lastCardMidColor: Int = DEFAULT_CARD_MID
    @Volatile private var lastCardEndColor: Int = DEFAULT_CARD_END
    @Volatile private var lastOrbStartColor: Int = DEFAULT_ORB_START
    @Volatile private var lastOrbMidColor: Int = DEFAULT_ORB_MID
    @Volatile private var lastOrbEndColor: Int = DEFAULT_ORB_END

    private data class PersistedWidgetTile(
        val artworkUrl: String,
        val playlistId: String?,
        val trackId: String?
    )

    @Volatile private var quickTiles: List<WidgetQuickTile> = emptyList()
    @Volatile private var persistedTiles: List<PersistedWidgetTile> = emptyList()
    @Volatile private var lastRenderedSignature: String = ""
    @Volatile private var lastToggleBroadcastMs: Long = 0L

    private fun applyPalette(colors: SongWidgetColors, isFromSong: Boolean) {
        hasSongPalette = isFromSong
        lastCardStartColor = colors.cardStart
        lastCardMidColor = colors.cardMid
        lastCardEndColor = colors.cardEnd
        lastOrbStartColor = colors.orbStart
        lastOrbMidColor = colors.orbMid
        lastOrbEndColor = colors.orbEnd
    }

    private fun ensureStateLoaded(context: Context) {
        if (prefsLoaded) return
        synchronized(this) {
            if (prefsLoaded) return
            runCatching {
                val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                lastTitle = p.getString("title", "OmniBeat")?.ifBlank { "OmniBeat" } ?: "OmniBeat"
                lastArtist = p.getString("artist", "לחץ להפעלה")?.ifBlank { "לחץ להפעלה" } ?: "לחץ להפעלה"
                lastArtworkUrl = p.getString("artwork_url", "")?.orEmpty().orEmpty()
                lastTrackId = p.getString("track_id", "")?.orEmpty().orEmpty()
                lastLiked = p.getBoolean("is_liked", false)
                val savedHasPalette = p.getBoolean("has_song_palette_v2", false)
                val savedLegacyAccent = p.getInt("accent", LEGACY_DEFAULT_ACCENT)
                if (savedHasPalette && savedLegacyAccent != LEGACY_DEFAULT_ACCENT) {
                    applyPalette(
                        SongWidgetColors(
                            cardStart = p.getInt("card_start", DEFAULT_CARD_START),
                            cardMid = p.getInt("card_mid", DEFAULT_CARD_MID),
                            cardEnd = p.getInt("card_end", DEFAULT_CARD_END),
                            orbStart = p.getInt("orb_start", DEFAULT_ORB_START),
                            orbMid = p.getInt("orb_mid", DEFAULT_ORB_MID),
                            orbEnd = p.getInt("orb_end", DEFAULT_ORB_END)
                        ),
                        isFromSong = true
                    )
                    paletteArtworkUrl = lastArtworkUrl
                } else {
                    applyPalette(defaultColors, isFromSong = false)
                    paletteArtworkUrl = ""
                }
                val rawTiles = p.getString("quick_tiles_json", "[]").orEmpty()
                val arr = JSONArray(rawTiles)
                persistedTiles = buildList {
                    for (i in 0 until arr.length().coerceAtMost(4)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val pl = obj.optString("playlistId").takeIf { it.isNotBlank() }
                        val tr = obj.optString("trackId").takeIf { it.isNotBlank() }
                        val art = obj.optString("artworkUrl")
                        add(PersistedWidgetTile(artworkUrl = art, playlistId = pl, trackId = tr))
                    }
                }
            }
            prefsLoaded = true
        }
    }

    private fun persistQuickTiles(context: Context, tiles: List<WidgetQuickTile>) {
        val appCtx = context.applicationContext
        val dir = File(appCtx.cacheDir, "widget_tiles").apply { if (!exists()) mkdirs() }
        val prefsEditor = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
        val arr = JSONArray()
        val trimmed = tiles.take(4)
        for (idx in 0 until 4) {
            val t = trimmed.getOrNull(idx)
            val tileFile = File(dir, "tile_$idx.png")
            if (t == null) {
                runCatching { if (tileFile.exists()) tileFile.delete() }
                prefsEditor.remove("tile_art_url_$idx")
                continue
            }
            val obj = JSONObject().apply {
                put("artworkUrl", t.artworkUrl)
                put("playlistId", t.playlistId.orEmpty())
                put("trackId", t.trackId.orEmpty())
            }
            arr.put(obj)
            val bmp = t.artworkUrl.takeIf { it.isNotBlank() }?.let {
                synchronized(stateLock) { artCache.get(it)?.takeIf { b -> !b.isRecycled } }
            }
            if (bmp != null) {
                val savedOk = runCatching {
                    FileOutputStream(tileFile).use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 86, out)
                    }
                    true
                }.getOrDefault(false)
                if (savedOk) prefsEditor.putString("tile_art_url_$idx", t.artworkUrl)
            } else {
                val prevDiskUrl = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .getString("tile_art_url_$idx", "").orEmpty()
                if (prevDiskUrl != t.artworkUrl) {
                    runCatching { if (tileFile.exists()) tileFile.delete() }
                    prefsEditor.remove("tile_art_url_$idx")
                }
            }
        }
        runCatching {
            prefsEditor
                .putString("quick_tiles_json", arr.toString())
                .apply()
        }
    }

    private fun loadDiskTileBitmap(context: Context, index: Int, expectedUrl: String): Bitmap? {
        return runCatching {
            val appCtx = context.applicationContext
            if (expectedUrl.isNotBlank()) {
                val savedUrl = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .getString("tile_art_url_$index", "").orEmpty()
                if (savedUrl.isNotBlank() && savedUrl != expectedUrl) return@runCatching null
            }
            val f = File(File(appCtx.cacheDir, "widget_tiles"), "tile_$index.png")
            if (f.exists() && f.length() > 100L) BitmapFactory.decodeFile(f.absolutePath) else null
        }.getOrNull()
    }

    fun persistLastTrackSnapshot(context: Context, track: Track) {
        runCatching {
            val encoded = AppStatePersistence.encodeTracks(listOf(track))
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("last_track_json", encoded)
                .putString("title", track.title.ifBlank { "OmniBeat" })
                .putString("artist", track.artist.ifBlank { "OmniBeat" })
                .putString("artwork_url", track.artworkUrl)
                .putString("track_id", track.id)
                .apply()
        }
    }

    fun loadLastTrackSnapshot(context: Context): Track? {
        return runCatching {
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("last_track_json", null)
                ?.takeIf { it.isNotBlank() } ?: return@runCatching null
            AppStatePersistence.decodeTracks(raw).firstOrNull()
        }.getOrNull()
    }

    private fun persistLightweightState(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("title", lastTitle)
                .putString("artist", lastArtist)
                .putString("artwork_url", lastArtworkUrl)
                .putString("track_id", lastTrackId)
                .putBoolean("is_liked", lastLiked)
                .putBoolean("has_song_palette_v2", hasSongPalette)
                .putInt("accent", lastCardMidColor)
                .putInt("card_start", lastCardStartColor)
                .putInt("card_mid", lastCardMidColor)
                .putInt("card_end", lastCardEndColor)
                .putInt("orb_start", lastOrbStartColor)
                .putInt("orb_mid", lastOrbMidColor)
                .putInt("orb_end", lastOrbEndColor)
                .apply()
        }
    }

    private fun colorDistance(c1: Int, c2: Int): Int {
        return abs(Color.red(c1) - Color.red(c2)) +
            abs(Color.green(c1) - Color.green(c2)) +
            abs(Color.blue(c1) - Color.blue(c2))
    }

    private fun shiftAndTuneOrbColor(color: Int, hueDelta: Float, minSat: Float, maxSat: Float, minVal: Float, maxVal: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        val isMonochrome = hsv[1] < 0.08f
        if (isMonochrome) {
            hsv[1] = 0.06f
            hsv[2] = hsv[2].coerceIn(minVal * 0.88f, maxVal)
        } else {
            hsv[0] = ((hsv[0] + hueDelta) % 360f + 360f) % 360f
            hsv[1] = hsv[1].coerceIn(minSat, maxSat)
            hsv[2] = hsv[2].coerceIn(minVal, maxVal)
        }
        return Color.HSVToColor(255, hsv)
    }

    private fun extractSongColors(bitmap: Bitmap): SongWidgetColors {
        val palette = Palette.from(bitmap).generate()
        val rawCard = palette.getMutedColor(
            palette.getDarkMutedColor(
                palette.getDarkVibrantColor(DEFAULT_CARD_MID)
            )
        )

        val candidates = listOfNotNull(
            palette.vibrantSwatch?.rgb,
            palette.lightVibrantSwatch?.rgb,
            palette.dominantSwatch?.rgb,
            palette.darkVibrantSwatch?.rgb,
            palette.lightMutedSwatch?.rgb,
            palette.mutedSwatch?.rgb
        )

        val primaryRaw = candidates.firstOrNull() ?: rawCard
        val secondaryRaw = candidates.drop(1).firstOrNull { colorDistance(it, primaryRaw) > 75 }
            ?: shiftAndTuneOrbColor(primaryRaw, hueDelta = 42f, minSat = 0.45f, maxSat = 0.92f, minVal = 0.72f, maxVal = 0.98f)
        val midRaw = candidates.drop(1).firstOrNull {
            colorDistance(it, primaryRaw) > 45 && colorDistance(it, secondaryRaw) > 45
        } ?: blendColors(primaryRaw, secondaryRaw, 0.50f)

        val orbStart = shiftAndTuneOrbColor(primaryRaw, hueDelta = 0f, minSat = 0.48f, maxSat = 0.94f, minVal = 0.80f, maxVal = 1.00f)
        val orbMid = shiftAndTuneOrbColor(midRaw, hueDelta = 0f, minSat = 0.44f, maxSat = 0.88f, minVal = 0.56f, maxVal = 0.82f)
        val orbEnd = shiftAndTuneOrbColor(secondaryRaw, hueDelta = 0f, minSat = 0.50f, maxSat = 0.95f, minVal = 0.74f, maxVal = 0.98f)

        // Cohesive dark glass card gradient matched directly to the song's orb tones
        val cardStart = blendColors(orbStart, 0xFF120E1D.toInt(), 0.72f)
        val cardMid = blendColors(rawCard, 0xFF100E1B.toInt(), 0.62f)
        val cardEnd = blendColors(orbEnd, 0xFF0A1224.toInt(), 0.74f)

        return SongWidgetColors(
            cardStart = cardStart,
            cardMid = cardMid,
            cardEnd = cardEnd,
            orbStart = orbStart,
            orbMid = orbMid,
            orbEnd = orbEnd
        )
    }

    private fun persistCurrentArtworkToDisk(context: Context, url: String, bitmap: Bitmap) {
        if (url.isBlank() || bitmap.isRecycled) return
        runCatching {
            val appCtx = context.applicationContext
            val dir = File(appCtx.cacheDir, "widget_tiles").apply { if (!exists()) mkdirs() }
            FileOutputStream(File(dir, "current_art.png")).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 88, out)
            }
            appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("current_art_disk_url", url)
                .apply()
        }
    }

    private fun loadCurrentArtworkFromDisk(context: Context, expectedUrl: String): Bitmap? {
        if (expectedUrl.isBlank()) return null
        return runCatching {
            val appCtx = context.applicationContext
            val savedUrl = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("current_art_disk_url", "")
            if (savedUrl != expectedUrl) return@runCatching null
            val f = File(File(appCtx.cacheDir, "widget_tiles"), "current_art.png")
            if (f.exists() && f.length() > 100L) BitmapFactory.decodeFile(f.absolutePath) else null
        }.getOrNull()
    }

    fun currentTitleAndArtist(context: Context): Pair<String, String> {
        ensureStateLoaded(context)
        return lastTitle.ifBlank { "OmniBeat" } to lastArtist.ifBlank { "OmniBeat" }
    }

    fun resetPlayingStateIfProcessDead(context: Context) {
        if (!OmniBeatProcessAppHolder.isInitialized()) {
            synchronized(stateLock) {
                if (lastPlaying) {
                    lastPlaying = false
                    lastRenderedSignature = ""
                }
            }
            ensureStateLoaded(context)
        }
    }

    private fun decodeLocalPathIfPresent(rawUrl: String): Bitmap? {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return null
        val path = when {
            clean.startsWith("file://") -> clean.removePrefix("file://")
            clean.startsWith("/") -> clean
            else -> return null
        }
        return runCatching {
            val f = File(path)
            if (f.exists() && f.length() > 100L) BitmapFactory.decodeFile(f.absolutePath)?.takeIf { !it.isRecycled } else null
        }.getOrNull()
    }

    private fun artCacheKey(url: String, trackId: String): String =
        url.trim().ifBlank { if (trackId.isNotBlank()) "track:$trackId" else "" }

    fun getCachedArtworkBitmap(context: Context, url: String, trackId: String = ""): Bitmap? {
        val effectiveId = trackId.ifBlank { lastTrackId }
        val cacheKey = artCacheKey(url, effectiveId)
        if (cacheKey.isNotBlank()) {
            synchronized(stateLock) { artCache.get(cacheKey)?.takeIf { !it.isRecycled } }?.let { return it }
            loadCurrentArtworkFromDisk(context, cacheKey)?.takeIf { !it.isRecycled }?.let { bmp ->
                synchronized(stateLock) { artCache.put(cacheKey, bmp) }
                return bmp
            }
        }
        decodeLocalPathIfPresent(url)?.let { bmp ->
            if (cacheKey.isNotBlank()) synchronized(stateLock) { artCache.put(cacheKey, bmp) }
            return bmp
        }
        if (effectiveId.isNotBlank()) {
            OfflineArtworkStore.getLocalArtworkFile(context, effectiveId)?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                    ?.takeIf { !it.isRecycled }
                    ?.let { bmp ->
                        if (cacheKey.isNotBlank()) synchronized(stateLock) { artCache.put(cacheKey, bmp) }
                        return bmp
                    }
            }
        }
        return null
    }

    fun setArtworkBitmap(url: String, bitmap: Bitmap, context: Context? = null, trackId: String = "") {
        if (bitmap.isRecycled) return
        if (context != null) ensureStateLoaded(context)
        val effectiveId = trackId.ifBlank { lastTrackId }
        val cacheKey = artCacheKey(url, effectiveId)
        if (cacheKey.isBlank()) return
        val colors = runCatching { extractSongColors(bitmap) }.getOrNull()
        synchronized(stateLock) {
            if (trackId.isNotBlank()) lastTrackId = trackId
            artCache.put(cacheKey, bitmap)
            if (colors != null) {
                songPaletteCache.put(cacheKey, colors)
                val curKey = artCacheKey(lastArtworkUrl, lastTrackId)
                if (curKey.isBlank() || curKey == cacheKey) {
                    applyPalette(colors, isFromSong = true)
                    paletteArtworkUrl = cacheKey
                }
            }
            // Force next updateWidget to pick up newly loaded artwork & extracted song palette
            lastRenderedSignature = ""
        }
        if (context != null) {
            val appCtx = context.applicationContext
            widgetExecutor.execute { persistCurrentArtworkToDisk(appCtx, cacheKey, bitmap) }
        }
    }

    fun setTileBitmap(url: String, bitmap: Bitmap) {
        if (url.isNotBlank() && !bitmap.isRecycled) {
            synchronized(stateLock) { artCache.put(url, bitmap) }
        }
    }

    fun updateQuickTiles(context: Context, tiles: List<WidgetQuickTile>) {
        val trimmed = tiles.take(4)
        synchronized(stateLock) {
            quickTiles = trimmed
            persistedTiles = trimmed.map { PersistedWidgetTile(it.artworkUrl, it.playlistId, it.trackId) }
            lastRenderedSignature = ""
        }
        val appCtx = context.applicationContext
        widgetExecutor.execute {
            persistQuickTiles(appCtx, trimmed)
            refreshAllWidgetsSync(appCtx)
        }
    }

    fun updateWidget(
        context: Context,
        title: String,
        artist: String,
        artworkUrl: String,
        isPlaying: Boolean,
        isLiked: Boolean,
        @Suppress("UNUSED_PARAMETER") permille: Int,
        trackId: String = "",
        forceRender: Boolean = false
    ) {
        val appCtx = context.applicationContext
        val nextTitle = title.ifBlank { "OmniBeat" }
        val nextArtist = artist.ifBlank { "OmniBeat" }
        val effectiveTrackId = trackId.ifBlank { lastTrackId }
        val cacheKey = artCacheKey(artworkUrl, effectiveTrackId)
        val cachedArt = getCachedArtworkBitmap(appCtx, artworkUrl, effectiveTrackId)
        val hasArt = cachedArt != null

        val extractedIfNeeded = if (cacheKey.isNotBlank() && cachedArt != null) {
            val hit = synchronized(stateLock) { songPaletteCache.get(cacheKey) }
            hit ?: runCatching { extractSongColors(cachedArt) }.getOrNull()?.also { col ->
                synchronized(stateLock) { songPaletteCache.put(cacheKey, col) }
            }
        } else if (cacheKey.isNotBlank()) {
            synchronized(stateLock) { songPaletteCache.get(cacheKey) }
        } else null

        val shouldRender: Boolean
        synchronized(stateLock) {
            if (cacheKey.isNotBlank()) {
                if (extractedIfNeeded != null) {
                    applyPalette(extractedIfNeeded, isFromSong = true)
                    paletteArtworkUrl = cacheKey
                } else if (paletteArtworkUrl != cacheKey) {
                    applyPalette(defaultColors, isFromSong = false)
                    paletteArtworkUrl = ""
                }
            } else {
                applyPalette(defaultColors, isFromSong = false)
                paletteArtworkUrl = ""
            }

            lastPlaying = isPlaying
            val sig = "$nextTitle|$nextArtist|$cacheKey|$isPlaying|$isLiked|$hasSongPalette|$lastCardStartColor|$lastCardMidColor|$lastCardEndColor|$lastOrbStartColor|$lastOrbEndColor|$hasArt"
            if (!forceRender && sig == lastRenderedSignature) {
                shouldRender = false
            } else {
                lastTitle = nextTitle
                lastArtist = nextArtist
                lastArtworkUrl = artworkUrl
                if (effectiveTrackId.isNotBlank()) lastTrackId = effectiveTrackId
                lastLiked = isLiked
                lastRenderedSignature = sig
                prefsLoaded = true
                shouldRender = true
            }
        }

        OmniBeatDynamicAppIcon.syncPlaybackState(appCtx, isPlaying)

        if (!shouldRender) return
        widgetExecutor.execute {
            if (cachedArt != null && cacheKey.isNotBlank()) {
                persistCurrentArtworkToDisk(appCtx, cacheKey, cachedArt)
            }
            persistLightweightState(appCtx)
            refreshAllWidgetsSync(appCtx)
        }
    }

    fun isMusicPlayingNow(): Boolean = lastPlaying

    internal fun markMusicPausedForCinema(context: Context? = null) {
        val changed: Boolean
        synchronized(stateLock) {
            changed = lastPlaying
            lastPlaying = false
            if (changed) lastRenderedSignature = ""
        }
        if (changed && context != null) {
            refreshAllWidgets(context)
        }
    }

    internal fun shouldAllowToggleBroadcast(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToggleBroadcastMs < 250L) return false
        lastToggleBroadcastMs = now
        return true
    }

    fun invalidateRenderedSignature() {
        synchronized(stateLock) { lastRenderedSignature = "" }
    }

    internal fun refreshAllWidgetsSync(context: Context) {
        runCatching {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, SonifyWidget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { id ->
                val opts = manager.getAppWidgetOptions(id)
                updateSingleWidget(appCtx, manager, id, opts)
            }
        }
    }

    fun refreshAllWidgets(context: Context) {
        val appCtx = context.applicationContext
        widgetExecutor.execute { refreshAllWidgetsSync(appCtx) }
    }

    private fun resolveWidgetSizeDp(context: Context, options: Bundle): Pair<Float, Float> {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            if (!sizes.isNullOrEmpty()) {
                val chosen = if (sizes.size == 1) {
                    sizes[0]
                } else if (isLandscape) {
                    sizes.maxByOrNull { it.width } ?: sizes[0]
                } else {
                    sizes.minByOrNull { it.width } ?: sizes[0]
                }
                if (chosen.width > 0f && chosen.height > 0f) {
                    return chosen.width.coerceIn(110f, 700f) to chosen.height.coerceIn(56f, 700f)
                }
            }
        }

        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

        val wDp = if (isLandscape) {
            (if (maxW > 0) maxW else minW).takeIf { it > 0 } ?: 320
        } else {
            (if (minW > 0) minW else maxW).takeIf { it > 0 } ?: 320
        }
        val hDp = if (isLandscape) {
            (if (minH > 0) minH else maxH).takeIf { it > 0 } ?: 110
        } else {
            (if (maxH > 0) maxH else minH).takeIf { it > 0 } ?: 110
        }
        return wDp.toFloat().coerceIn(110f, 700f) to hDp.toFloat().coerceIn(56f, 700f)
    }

    private fun resolveWidgetCornerRadiusDp(context: Context): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sysDp = runCatching {
                val resId = context.resources.getIdentifier("system_app_widget_background_radius", "dimen", "android")
                if (resId != 0) {
                    context.resources.getDimension(resId) / context.resources.displayMetrics.density
                } else 0f
            }.getOrDefault(0f)
            if (sysDp > 0f) return sysDp.coerceIn(16f, 28f)
        }
        return 22f
    }

    private data class WidgetRenderSnapshot(
        val title: String,
        val artist: String,
        val artworkUrl: String,
        val trackId: String,
        val isPlaying: Boolean,
        val hasPalette: Boolean,
        val colors: SongWidgetColors
    )

    internal fun updateSingleWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        options: Bundle
    ) {
        ensureStateLoaded(context)
        val (widthDp, heightDp) = resolveWidgetSizeDp(context, options)
        val isExpanded = heightDp >= 122f

        val snap = synchronized(stateLock) {
            WidgetRenderSnapshot(
                title = lastTitle,
                artist = lastArtist,
                artworkUrl = lastArtworkUrl,
                trackId = lastTrackId,
                isPlaying = lastPlaying,
                hasPalette = hasSongPalette,
                colors = SongWidgetColors(
                    cardStart = lastCardStartColor,
                    cardMid = lastCardMidColor,
                    cardEnd = lastCardEndColor,
                    orbStart = lastOrbStartColor,
                    orbMid = lastOrbMidColor,
                    orbEnd = lastOrbEndColor
                )
            )
        }

        val artRaw = getCachedArtworkBitmap(context, snap.artworkUrl, snap.trackId)
        val activeColors = if (artRaw != null || snap.hasPalette) snap.colors else defaultColors

        fun buildRemoteViews(compactBudget: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.sonify_widget)

            // 1. Binder-safe Liquid-Glass rounded card background (total RemoteViews payload strictly < 700KB,
            //    never exceeding Android's 1MB Binder IPC transaction limit even in 4x2 expanded mode!)
            val maxAreaPx = when {
                compactBudget -> 48_000f
                isExpanded -> 88_000f
                else -> 110_000f
            }
            val maxSidePx = if (compactBudget) 320f else 440f
            val baseScale = if (compactBudget) 1.25f else 1.75f
            val maxSideScale = maxSidePx / maxOf(widthDp, heightDp)
            val maxAreaScale = sqrt(maxAreaPx / (widthDp * heightDp))
            val pxPerDp = minOf(baseScale, maxSideScale, maxAreaScale).coerceAtLeast(0.85f)

            val bgWidthPx = (widthDp * pxPerDp).toInt().coerceAtLeast(110)
            val bgHeightPx = (heightDp * pxPerDp).toInt().coerceAtLeast(56)
            val cornerDp = resolveWidgetCornerRadiusDp(context)
            val maxSafeCornerPx = minOf(bgWidthPx, bgHeightPx) * 0.32f
            val cornerPx = (cornerDp * pxPerDp).coerceIn(8f, maxSafeCornerPx.coerceAtLeast(8f))
            val shelfHeightPx = if (isExpanded) (SHELF_HEIGHT_DP * pxPerDp) else 0f
            val rimStrokePx = (1.35f * pxPerDp).coerceIn(1.25f, 2.6f)

            val bgBmp = renderWidgetCardBackground(
                colors = activeColors,
                widthPx = bgWidthPx,
                heightPx = bgHeightPx,
                cornerPx = cornerPx,
                shelfHeightPx = shelfHeightPx,
                rimStrokePx = rimStrokePx
            )
            views.setImageViewBitmap(R.id.widget_bg_image, bgBmp)

            // 2. Text
            views.setTextViewText(R.id.widget_title, snap.title)
            views.setTextViewText(R.id.widget_artist, snap.artist)

            // 3. Layout mode
            views.setViewVisibility(R.id.widget_logo_btn, View.GONE)
            views.setViewVisibility(R.id.widget_compact_controls, if (isExpanded) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widget_expanded_controls, if (isExpanded) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.widget_shelf, if (isExpanded) View.VISIBLE else View.GONE)

            // 4. Dynamic 3D Liquid-Glass Play/Pause Orb + Harmonized Prev/Next Controls
            val prevTint = withAlpha(blendColors(Color.WHITE, activeColors.orbStart, 0.16f), 236)
            val nextTint = withAlpha(blendColors(Color.WHITE, activeColors.orbEnd, 0.16f), 248)
            val skipPx = if (compactBudget) 52 else 68
            val prevBmp = renderSkipIcon(sizePx = skipPx, isNext = false, tint = prevTint)
            val nextBmp = renderSkipIcon(sizePx = skipPx, isNext = true, tint = nextTint)

            if (isExpanded) {
                val playOrbExpandedBmp = renderDynamicPlayPauseOrb(
                    sizePx = if (compactBudget) 84 else 112,
                    isPlaying = snap.isPlaying,
                    startColor = activeColors.orbStart,
                    midColor = activeColors.orbMid,
                    endColor = activeColors.orbEnd
                )
                views.setImageViewBitmap(R.id.widget_prev_expanded, prevBmp)
                views.setImageViewBitmap(R.id.widget_play_expanded, playOrbExpandedBmp)
                views.setImageViewBitmap(R.id.widget_next_expanded, nextBmp)
            } else {
                val playOrbCompactBmp = renderDynamicPlayPauseOrb(
                    sizePx = if (compactBudget) 76 else 96,
                    isPlaying = snap.isPlaying,
                    startColor = activeColors.orbStart,
                    midColor = activeColors.orbMid,
                    endColor = activeColors.orbEnd
                )
                views.setImageViewBitmap(R.id.widget_prev_compact, prevBmp)
                views.setImageViewBitmap(R.id.widget_play_compact, playOrbCompactBmp)
                views.setImageViewBitmap(R.id.widget_next_compact, nextBmp)
            }

            // 5. Rounded Album Artwork
            val artPx = if (compactBudget) 96 else 128
            val artCorner = if (compactBudget) 14f else 18f
            val artBmp = if (artRaw != null) {
                renderRoundedSquareBitmap(artRaw, sizePx = artPx, cornerPx = artCorner)
            } else {
                renderPlaceholderTile(
                    sizePx = artPx,
                    cornerPx = artCorner,
                    bgStart = activeColors.orbStart,
                    bgMid = activeColors.orbMid,
                    bgEnd = activeColors.orbEnd,
                    isHeart = false
                )
            }
            views.setImageViewBitmap(R.id.widget_artwork, artBmp)

            // 6. Click Actions
            val openNowPlayingPi = SonifyWidgetIntents.buildNowPlayingPendingIntent(context)
            val openHomePi = SonifyWidgetIntents.buildHomePendingIntent(context)
            views.setOnClickPendingIntent(R.id.widget_bg_image, openHomePi)
            views.setOnClickPendingIntent(R.id.widget_text_box, openNowPlayingPi)
            views.setOnClickPendingIntent(R.id.widget_artwork, openNowPlayingPi)

            val playPi = broadcastPi(context, 11, SonifyWidget.ACTION_PLAY_PAUSE)
            val nextPi = broadcastPi(context, 12, SonifyWidget.ACTION_NEXT)
            val prevPi = broadcastPi(context, 13, SonifyWidget.ACTION_PREV)

            views.setOnClickPendingIntent(R.id.widget_prev_compact, prevPi)
            views.setOnClickPendingIntent(R.id.widget_play_compact, playPi)
            views.setOnClickPendingIntent(R.id.widget_next_compact, nextPi)
            views.setOnClickPendingIntent(R.id.widget_play_expanded, playPi)
            views.setOnClickPendingIntent(R.id.widget_next_expanded, nextPi)
            views.setOnClickPendingIntent(R.id.widget_prev_expanded, prevPi)

            // 7. Bottom 5 Quick-Access Tiles (Expanded 4x2 mode — URL-verified disk cache & IPC-safe sizing)
            if (isExpanded) {
                val tileViewIds = listOf(R.id.widget_tile_0, R.id.widget_tile_1, R.id.widget_tile_2, R.id.widget_tile_3, R.id.widget_tile_4)
                val (liveTiles, savedTiles) = synchronized(stateLock) { quickTiles to persistedTiles }
                val tilePx = if (compactBudget) 72 else 96
                val tileCorner = if (compactBudget) 12f else 15f
                for (i in 0 until 5) {
                    val viewId = tileViewIds[i]
                    if (i == 4) {
                        val likedTileBmp = renderPlaceholderTile(
                            sizePx = tilePx,
                            cornerPx = tileCorner,
                            bgStart = blendColors(0xFF5D38F5.toInt(), activeColors.orbStart, 0.25f),
                            bgMid = blendColors(0xFF8B5CF6.toInt(), activeColors.orbMid, 0.30f),
                            bgEnd = blendColors(0xFFD964E8.toInt(), activeColors.orbEnd, 0.22f),
                            isHeart = true
                        )
                        views.setImageViewBitmap(viewId, likedTileBmp)
                        views.setOnClickPendingIntent(viewId, SonifyWidgetIntents.buildLikedPendingIntent(context))
                    } else {
                        val liveTile = liveTiles.getOrNull(i)
                        val fallbackTile = savedTiles.getOrNull(i)
                        val artUrl = liveTile?.artworkUrl ?: fallbackTile?.artworkUrl.orEmpty()
                        val targetPlId = liveTile?.playlistId ?: fallbackTile?.playlistId
                        val targetTrId = liveTile?.trackId ?: fallbackTile?.trackId

                        val tileRaw = artUrl.takeIf { it.isNotBlank() }?.let { u ->
                            synchronized(stateLock) { artCache.get(u)?.takeIf { !it.isRecycled } }
                                ?: decodeLocalPathIfPresent(u)?.also { bmp -> synchronized(stateLock) { artCache.put(u, bmp) } }
                        } ?: if (!targetPlId.isNullOrBlank() || !targetTrId.isNullOrBlank()) {
                            loadDiskTileBitmap(context, i, artUrl)
                                ?: targetTrId?.takeIf { it.isNotBlank() }?.let { trId ->
                                    OfflineArtworkStore.getLocalArtworkFile(context, trId)?.let { f ->
                                        runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()?.takeIf { !it.isRecycled }
                                    }
                                }
                        } else null

                        val tileBmp = when {
                            tileRaw != null -> renderRoundedSquareBitmap(tileRaw, tilePx, tileCorner)
                            i == 1 -> renderWavesTile(tilePx, tileCorner, activeColors)
                            else -> {
                                val (tStart, tMid, tEnd) = when (i % 4) {
                                    0 -> Triple(activeColors.orbEnd, blendColors(activeColors.orbEnd, activeColors.cardEnd, 0.45f), activeColors.cardEnd)
                                    2 -> Triple(activeColors.orbMid, blendColors(activeColors.orbMid, activeColors.cardMid, 0.45f), activeColors.cardMid)
                                    else -> Triple(activeColors.orbStart, blendColors(activeColors.orbStart, activeColors.cardStart, 0.45f), activeColors.cardStart)
                                }
                                renderPlaceholderTile(
                                    sizePx = tilePx,
                                    cornerPx = tileCorner,
                                    bgStart = tStart,
                                    bgMid = tMid,
                                    bgEnd = tEnd,
                                    isHeart = false
                                )
                            }
                        }
                        views.setImageViewBitmap(viewId, tileBmp)

                        val tilePi = when {
                            !targetPlId.isNullOrBlank() || !targetTrId.isNullOrBlank() ->
                                SonifyWidgetIntents.buildTilePendingIntent(context, targetPlId, targetTrId, i)
                            i == 1 -> openHomePi
                            else -> SonifyWidgetIntents.buildLibraryPendingIntent(context)
                        }
                        views.setOnClickPendingIntent(viewId, tilePi)
                    }
                }
            }
            return views
        }

        val ok = runCatching {
            manager.updateAppWidget(widgetId, buildRemoteViews(compactBudget = false))
            true
        }.getOrDefault(false)
        if (!ok) {
            // Binder IPC safety fallback for ultra-constrained OEM launchers
            runCatching { manager.updateAppWidget(widgetId, buildRemoteViews(compactBudget = true)) }
        }
    }

    private fun broadcastPi(context: Context, reqCode: Int, action: String): PendingIntent {
        val intent = Intent(context, SonifyWidgetPlaybackService::class.java).apply {
            this.action = action
            setPackage(context.packageName)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, reqCode, intent, flags)
        } else {
            PendingIntent.getService(context, reqCode, intent, flags)
        }
    }

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)
    }

    private fun renderWidgetCardBackground(
        colors: SongWidgetColors,
        widthPx: Int,
        heightPx: Int,
        cornerPx: Float,
        shelfHeightPx: Float,
        rimStrokePx: Float
    ): Bitmap {
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()
        val rect = RectF(0f, 0f, w, h)
        val glowRadius = maxOf(w, h) * 0.55f

        // Render card fills into a temporary bitmap, then draw via BitmapShader inside drawRoundRect
        // so pixels outside the rounded corners remain 100% transparent with smooth anti-aliasing.
        val contentBmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val contentCanvas = Canvas(contentBmp)

        // 1. Rich 3-stop diagonal base gradient matching the active palette
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(colors.cardStart, colors.cardMid, colors.cardEnd),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        contentCanvas.drawRect(rect, basePaint)

        // 2. Soft ambient dual-corner Liquid-Glass glow pools (start top-left, end bottom-right)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        glowPaint.shader = RadialGradient(
            w * 0.14f, h * 0.14f, glowRadius,
            intArrayOf(withAlpha(colors.orbStart, 72), withAlpha(colors.orbStart, 18), 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        contentCanvas.drawRect(rect, glowPaint)

        glowPaint.shader = RadialGradient(
            w * 0.88f, h * 0.78f, glowRadius,
            intArrayOf(withAlpha(colors.orbEnd, 68), withAlpha(colors.orbEnd, 16), 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        contentCanvas.drawRect(rect, glowPaint)

        // 3. Harmonized translucent bottom quick-shortcuts shelf aligned exactly to widget_shelf height
        if (shelfHeightPx > 0f) {
            val shelfTop = (h - shelfHeightPx).coerceIn(h * 0.42f, (h - 8f).coerceAtLeast(h * 0.42f))
            val shelfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(blendColors(colors.cardMid, Color.BLACK, 0.72f), 112)
            }
            contentCanvas.drawRect(0f, shelfTop, w, h, shelfPaint)

            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, shelfTop, w, shelfTop,
                    intArrayOf(withAlpha(colors.orbStart, 70), 0x33FFFFFF, withAlpha(colors.orbEnd, 70)),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
                strokeWidth = (rimStrokePx * 0.8f).coerceAtLeast(1.2f)
            }
            contentCanvas.drawLine(0f, shelfTop, w, shelfTop, dividerPaint)
        }

        // Composite into final transparent bitmap with clean anti-aliased rounded corners (zero dark corner triangles)
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val roundedPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(contentBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, roundedPaint)
        contentBmp.recycle()

        // 4. Subtle Liquid-Glass outer bevel rim drawn cleanly inside bounds (never clipped at edges or corners)
        val rimInset = rimStrokePx / 2f + 0.5f
        val rimRect = RectF(rimInset, rimInset, w - rimInset, h - rimInset)
        val rimCorner = (cornerPx - rimInset).coerceAtLeast(0f)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = rimStrokePx
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    withAlpha(blendColors(colors.orbStart, Color.WHITE, 0.55f), 110),
                    0x2AFFFFFF,
                    withAlpha(blendColors(colors.orbEnd, Color.WHITE, 0.55f), 110)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rimRect, rimCorner, rimCorner, rimPaint)
        return bmp
    }

    private fun renderRoundedSquareBitmap(src: Bitmap, sizePx: Int, cornerPx: Float): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        if (src.width <= 0 || src.height <= 0) return out

        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val minSide = minOf(src.width, src.height)
        val left = (src.width - minSide) / 2f
        val top = (src.height - minSide) / 2f
        val scale = sizePx.toFloat() / minSide.toFloat()

        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val matrix = Matrix().apply {
            setTranslate(-left, -top)
            postScale(scale, scale)
        }
        shader.setLocalMatrix(matrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, paint)
        return out
    }

    /**
     * Renders OmniBeat's 3D Liquid-Glass Orb as an interactive Play / Pause button
     * whose entire gradient palette dynamically adapts to the current song's artwork
     * (or OmniBeat's cohesive Pink -> Violet -> Blue default palette).
     */
    private fun renderDynamicPlayPauseOrb(
        sizePx: Int,
        isPlaying: Boolean,
        startColor: Int,
        midColor: Int,
        endColor: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val r = (sizePx / 2f) * 0.85f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val brightStart = blendColors(startColor, Color.WHITE, 0.42f)
        val brightEnd = blendColors(endColor, Color.WHITE, 0.42f)
        val deepCore = blendColors(midColor, Color.BLACK, 0.72f)

        // 0. Subtle ambient elevation shadow beneath orb
        fill.shader = RadialGradient(
            cx, cy + r * 0.04f, r * 1.06f,
            intArrayOf(0x55000000, 0x22000000, 0x00000000),
            floatArrayOf(0.75f, 0.90f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy + r * 0.04f, r * 1.04f, fill)
        fill.shader = null

        // 1. Dynamic 3D Liquid-Glass Sphere Base (Start -> Mid -> End)
        fill.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(startColor, midColor, endColor, brightEnd),
            floatArrayOf(0f, 0.46f, 0.84f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fill)
        fill.shader = null

        // 2. Deep translucent inner glass core for 3D depth & high icon contrast
        fill.color = withAlpha(deepCore, 108)
        canvas.drawCircle(cx, cy, r * 0.86f, fill)

        // 3. Signature concentric etched glass soundwave rings
        stroke.color = 0x5AFFFFFF
        stroke.strokeWidth = (r * 0.026f).coerceAtLeast(1f)
        for (frac in floatArrayOf(0.82f, 0.67f, 0.52f)) {
            canvas.drawCircle(cx, cy, r * frac, stroke)
        }

        // 4. Upper glossy glass dome reflection
        val dome = RectF(cx - r * 0.72f, cy - r * 0.88f, cx + r * 0.72f, cy - r * 0.08f)
        fill.shader = LinearGradient(
            0f, dome.top, 0f, dome.bottom,
            intArrayOf(0x66FFFFFF, 0x16FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(dome, fill)
        fill.shader = null

        // 5. Dynamic Sculpted 3D Liquid-Glass Play Triangle OR Pause Bars
        val glyphFillStart = blendColors(startColor, Color.WHITE, 0.80f)
        val glyphFillEnd = blendColors(endColor, Color.WHITE, 0.80f)
        val shadowDx = r * 0.04f
        val shadowDy = r * 0.055f

        if (isPlaying) {
            val barW = r * 0.24f
            val barH = r * 0.66f
            val gap = r * 0.12f
            val top = cy - barH / 2f
            val corner = barW * 0.36f
            val leftBar = RectF(cx - gap - barW, top, cx - gap, top + barH)
            val rightBar = RectF(cx + gap, top, cx + gap + barW, top + barH)

            fill.color = 0x58060412
            canvas.drawRoundRect(
                RectF(leftBar.left + shadowDx, leftBar.top + shadowDy, leftBar.right + shadowDx, leftBar.bottom + shadowDy),
                corner, corner, fill
            )
            canvas.drawRoundRect(
                RectF(rightBar.left + shadowDx, rightBar.top + shadowDy, rightBar.right + shadowDx, rightBar.bottom + shadowDy),
                corner, corner, fill
            )

            fill.shader = LinearGradient(
                leftBar.left, top, rightBar.right, top + barH,
                intArrayOf(withAlpha(glyphFillStart, 242), 0xF0FFFFFF.toInt(), withAlpha(glyphFillEnd, 242)),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(leftBar, corner, corner, fill)
            canvas.drawRoundRect(rightBar, corner, corner, fill)
            fill.shader = null

            stroke.shader = null
            stroke.color = 0xF5FFFFFF.toInt()
            stroke.strokeWidth = (r * 0.045f).coerceAtLeast(1.3f)
            canvas.drawRoundRect(leftBar, corner, corner, stroke)
            canvas.drawRoundRect(rightBar, corner, corner, stroke)
        } else {
            val tri = Path().apply {
                moveTo(cx - r * 0.23f, cy - r * 0.36f)
                lineTo(cx + r * 0.40f, cy)
                lineTo(cx - r * 0.23f, cy + r * 0.36f)
                close()
            }
            canvas.save()
            canvas.translate(shadowDx, shadowDy)
            fill.color = 0x58060412
            canvas.drawPath(tri, fill)
            canvas.restore()

            fill.shader = LinearGradient(
                cx - r * 0.24f, cy - r * 0.36f, cx + r * 0.40f, cy + r * 0.36f,
                intArrayOf(withAlpha(glyphFillStart, 242), 0xF0FFFFFF.toInt(), withAlpha(glyphFillEnd, 242)),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(tri, fill)
            fill.shader = null

            stroke.shader = null
            stroke.color = 0xF5FFFFFF.toInt()
            stroke.strokeWidth = (r * 0.055f).coerceAtLeast(1.4f)
            canvas.drawPath(tri, stroke)
        }

        // 6. Outer 3D Fresnel Liquid-Glass Rim matched to the active palette
        stroke.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(
                withAlpha(brightStart, 242),
                withAlpha(startColor, 215),
                withAlpha(endColor, 215),
                withAlpha(brightEnd, 242)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        stroke.strokeWidth = (r * 0.055f).coerceAtLeast(1.4f)
        canvas.drawCircle(cx, cy, r - r * 0.028f, stroke)
        stroke.shader = null

        return bmp
    }

    private fun renderSkipIcon(sizePx: Int, isNext: Boolean, tint: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; style = Paint.Style.FILL }
        if (isNext) {
            val tri = Path().apply {
                moveTo(sizePx * 0.24f, sizePx * 0.22f)
                lineTo(sizePx * 0.64f, sizePx * 0.50f)
                lineTo(sizePx * 0.24f, sizePx * 0.78f)
                close()
            }
            canvas.drawPath(tri, p)
            canvas.drawRoundRect(RectF(sizePx * 0.68f, sizePx * 0.22f, sizePx * 0.78f, sizePx * 0.78f), 4f, 4f, p)
        } else {
            canvas.drawRoundRect(RectF(sizePx * 0.22f, sizePx * 0.22f, sizePx * 0.32f, sizePx * 0.78f), 4f, 4f, p)
            val tri = Path().apply {
                moveTo(sizePx * 0.76f, sizePx * 0.22f)
                lineTo(sizePx * 0.36f, sizePx * 0.50f)
                lineTo(sizePx * 0.76f, sizePx * 0.78f)
                close()
            }
            canvas.drawPath(tri, p)
        }
        return bmp
    }

    private fun renderWavesTile(sizePx: Int, cornerPx: Float, colors: SongWidgetColors): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                intArrayOf(colors.cardStart, colors.cardMid, colors.cardEnd),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)
        val orbSize = (sizePx * 0.78f).toInt().coerceAtLeast(24)
        val orbBmp = renderDynamicPlayPauseOrb(orbSize, isPlaying = false, colors.orbStart, colors.orbMid, colors.orbEnd)
        val offset = (sizePx - orbSize) / 2f
        canvas.drawBitmap(orbBmp, offset, offset, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        orbBmp.recycle()
        return bmp
    }

    private fun renderPlaceholderTile(
        sizePx: Int,
        cornerPx: Float,
        bgStart: Int,
        bgMid: Int,
        bgEnd: Int,
        isHeart: Boolean
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val w = sizePx.toFloat()
        val rect = RectF(0f, 0f, w, w)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w, w,
                intArrayOf(bgStart, bgMid, bgEnd),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)

        // Subtle glass rim on placeholder tiles so they match the card & orb
        val tileStroke = (sizePx * 0.018f).coerceAtLeast(1.2f)
        val tileInset = tileStroke / 2f + 0.5f
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = tileStroke
            color = 0x3DFFFFFF
        }
        canvas.drawRoundRect(
            RectF(tileInset, tileInset, w - tileInset, w - tileInset),
            (cornerPx - tileInset).coerceAtLeast(0f),
            (cornerPx - tileInset).coerceAtLeast(0f),
            rimPaint
        )

        val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        if (isHeart) {
            val heart = Path().apply {
                moveTo(w * 0.50f, w * 0.72f)
                cubicTo(w * 0.20f, w * 0.52f, w * 0.22f, w * 0.28f, w * 0.38f, w * 0.28f)
                cubicTo(w * 0.45f, w * 0.28f, w * 0.49f, w * 0.34f, w * 0.50f, w * 0.38f)
                cubicTo(w * 0.51f, w * 0.34f, w * 0.55f, w * 0.28f, w * 0.62f, w * 0.28f)
                cubicTo(w * 0.78f, w * 0.28f, w * 0.80f, w * 0.52f, w * 0.50f, w * 0.72f)
                close()
            }
            canvas.drawPath(heart, fg)
        } else {
            canvas.drawCircle(sizePx * 0.42f, sizePx * 0.64f, sizePx * 0.10f, fg)
            canvas.drawRoundRect(RectF(sizePx * 0.48f, sizePx * 0.28f, sizePx * 0.55f, sizePx * 0.65f), 4f, 4f, fg)
            canvas.drawRoundRect(RectF(sizePx * 0.48f, sizePx * 0.28f, sizePx * 0.68f, sizePx * 0.36f), 4f, 4f, fg)
        }
        return bmp
    }
}

class SonifyWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_PREV = "com.sonify.app.WIDGET_PREV"
        const val ACTION_PLAY_PAUSE = "com.sonify.app.WIDGET_PLAY_PAUSE"
        const val ACTION_NEXT = "com.sonify.app.WIDGET_NEXT"
        const val ACTION_LIKE = "com.sonify.app.WIDGET_LIKE"
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetActionBridge.invalidateRenderedSignature()
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetActionBridge.invalidateRenderedSignature()
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val appCtx = context.applicationContext
        WidgetActionBridge.resetPlayingStateIfProcessDead(appCtx)
        if (OmniBeatProcessAppHolder.isInitialized()) {
            val app = appCtx as? Application
            val liveVm = app?.let { runCatching { OmniBeatProcessAppHolder.getOrCreateViewModel(it) }.getOrNull() }
            val liveSt = liveVm?.uiState?.value
            val liveTrack = liveSt?.currentTrack
            if (liveTrack != null && liveVm != null) {
                val livePlaying = liveVm.audioEngine.isCurrentlyPlaying() || liveSt.isResolvingStream
                val liveLiked = liveSt.likedTracks.any { it.id == liveTrack.id }
                WidgetActionBridge.updateWidget(
                    context = appCtx,
                    title = liveTrack.title,
                    artist = liveTrack.artist,
                    artworkUrl = liveTrack.artworkUrl,
                    isPlaying = livePlaying,
                    isLiked = liveLiked,
                    permille = 0,
                    trackId = liveTrack.id,
                    forceRender = true
                )
                return
            }
        }
        val pending = runCatching { goAsync() }.getOrNull()
        val idsCopy = appWidgetIds.copyOf()
        Thread {
            try {
                idsCopy.forEach { id ->
                    val opts = appWidgetManager.getAppWidgetOptions(id)
                    WidgetActionBridge.updateSingleWidget(appCtx, appWidgetManager, id, opts)
                }
            } finally {
                runCatching { pending?.finish() }
            }
        }.start()
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val appCtx = context.applicationContext
        val pending = runCatching { goAsync() }.getOrNull()
        val optsCopy = Bundle(newOptions)
        Thread {
            try {
                WidgetActionBridge.updateSingleWidget(appCtx, appWidgetManager, appWidgetId, optsCopy)
            } finally {
                runCatching { pending?.finish() }
            }
        }.start()
    }

    private fun dispatchWidgetAction(context: Context, action: String) {
        val appCtx = context.applicationContext

        // If the app process is ALREADY alive (foreground OR background), run directly on the live ViewModel!
        // Zero extra ForegroundService starts, zero duplicate notifications, zero HyperIsland glitches!
        if (OmniBeatProcessAppHolder.isInitialized()) {
            val handled = when (action) {
                ACTION_PREV -> WidgetActionBridge.onPrev?.let { it(); true } ?: false
                ACTION_PLAY_PAUSE -> WidgetActionBridge.onPlayPause?.let { it(); true } ?: false
                ACTION_NEXT -> WidgetActionBridge.onNext?.let { it(); true } ?: false
                ACTION_LIKE -> WidgetActionBridge.onLike?.let { it(); true } ?: false
                else -> false
            }
            if (handled) return
        }

        // Complete Cold-Start fallback for legacy broadcast PendingIntents:
        val svcIntent = Intent(appCtx, SonifyWidgetPlaybackService::class.java).apply {
            this.action = action
            putExtra(SonifyWidgetPlaybackService.EXTRA_ALREADY_DEBOUNCED, true)
        }
        val startedFgs = runCatching {
            ContextCompat.startForegroundService(appCtx, svcIntent)
            true
        }.getOrDefault(false)

        if (!startedFgs) {
            val app = appCtx as? Application ?: return
            val pending = runCatching { goAsync() }.getOrNull()
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    val wasCold = !OmniBeatProcessAppHolder.isInitialized()
                    if (wasCold) OmniBeatProcessAppHolder.pendingColdStartWidgetAction = action
                    val vm = OmniBeatProcessAppHolder.getOrCreateViewModel(app)
                    OmniBeatProcessAppHolder.pendingColdStartWidgetAction = null
                    vm.handleWidgetCommand(action, isColdStart = wasCold)
                }
                if (pending != null) {
                    Handler(Looper.getMainLooper()).postDelayed({ runCatching { pending.finish() } }, 6_000L)
                }
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PREV -> {
                OmniBeatDynamicAppIcon.onExternalWidgetMusicAction()
                dispatchWidgetAction(context, ACTION_PREV)
            }
            ACTION_PLAY_PAUSE -> {
                if (WidgetActionBridge.shouldAllowToggleBroadcast()) {
                    OmniBeatDynamicAppIcon.onExternalWidgetMusicAction()
                    dispatchWidgetAction(context, ACTION_PLAY_PAUSE)
                }
            }
            ACTION_NEXT -> {
                OmniBeatDynamicAppIcon.onExternalWidgetMusicAction()
                dispatchWidgetAction(context, ACTION_NEXT)
            }
            ACTION_LIKE -> {
                dispatchWidgetAction(context, ACTION_LIKE)
            }
        }
    }
}

/**
 * Clean, Zero-Conflict Widget Cold-Start & Fallback Playback Service (mediaPlayback).
 * - Triggered directly via PendingIntent.getForegroundService() so Android 12–15 & Xiaomi HyperOS
 *   ALWAYS allow cold-start music playback from the Home-Screen Widget when the app is closed!
 * - Executes commands immediately on Main Thread and hands off cleanly to MediaPillService within ~900ms
 *   (or stops immediately on Pause) so TWO mediaPlayback services NEVER fight over HyperIsland!
 * - When the user disabled Top Media Pill (enableTopMediaPill == false), stays alive silently
 *   as the sole background anchor so closing the app from Recents never kills the music.
 */
class SonifyWidgetPlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "sonify_bg_playback_anchor_v2"
        private const val NOTIF_ID = 44019
        const val ACTION_KEEP_ALIVE_PLAYBACK = "com.sonify.app.ACTION_KEEP_ALIVE_PLAYBACK"
        const val ACTION_STOP_KEEP_ALIVE = "com.sonify.app.ACTION_STOP_KEEP_ALIVE"
        const val EXTRA_ALREADY_DEBOUNCED = "extra_already_debounced"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_ARTIST = "extra_artist"

        @Volatile private var serviceRunning: Boolean = false
        @Volatile private var taskRemovedGuardUntilElapsedMs: Long = 0L

        fun markTaskRemovedProtectionWindow(durationMs: Long = 1_500L) {
            taskRemovedGuardUntilElapsedMs = SystemClock.elapsedRealtime() + durationMs
        }

        fun isWithinTaskRemovedProtectionWindow(): Boolean {
            return SystemClock.elapsedRealtime() < taskRemovedGuardUntilElapsedMs
        }

        fun ensureKeepAliveStarted(context: Context, title: String = "OmniBeat", artist: String = "") {
            val appCtx = context.applicationContext
            val i = Intent(appCtx, SonifyWidgetPlaybackService::class.java).apply {
                action = ACTION_KEEP_ALIVE_PLAYBACK
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_ARTIST, artist)
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, i)
            }
        }

        fun stopKeepAliveIfForegrounded(context: Context) {
            if (!serviceRunning) return
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, SonifyWidgetPlaybackService::class.java))
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var monitorRunnable: Runnable? = null
    private var lastCommandElapsedMs: Long = 0L
    private var lastIdleSinceElapsedMs: Long = 0L
    private var lastNotifSig: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "OmniBeat Background Playback",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        ensureChannel()
        val openPi = SonifyWidgetIntents.buildNowPlayingPendingIntent(applicationContext)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title.ifBlank { "OmniBeat" })
            .setContentText(subtitle.ifBlank { "OmniBeat" })
            .setContentIntent(openPi)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun enterForegroundNow(title: String, subtitle: String) {
        serviceRunning = true
        val cleanTitle = title.ifBlank { "OmniBeat" }
        val cleanSub = subtitle.ifBlank { "OmniBeat" }
        lastNotifSig = "$cleanTitle|$cleanSub"
        val notif = buildNotification(cleanTitle, cleanSub)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.onFailure {
            runCatching { startForeground(NOTIF_ID, notif) }
        }
    }

    private fun refreshNotificationIfChanged(title: String, subtitle: String) {
        val cleanTitle = title.ifBlank { "OmniBeat" }
        val cleanSub = subtitle.ifBlank { "OmniBeat" }
        val sig = "$cleanTitle|$cleanSub"
        if (sig == lastNotifSig) return
        lastNotifSig = sig
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(cleanTitle, cleanSub))
        }
    }

    private fun stopServiceCleanly() {
        serviceRunning = false
        monitorRunnable?.let { mainHandler.removeCallbacks(it) }
        monitorRunnable = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun scheduleLifecycleHandoff(vm: AppViewModel, initialAction: String) {
        monitorRunnable?.let { mainHandler.removeCallbacks(it) }
        lastCommandElapsedMs = SystemClock.elapsedRealtime()
        lastIdleSinceElapsedMs = 0L

        val checker = object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastCommandElapsedMs
                val st = vm.uiState.value
                val realPlaying = vm.audioEngine.isActuallyPlaying()
                val resolving = st.isResolvingStream || st.isFindingVideoClip || st.isPlayerBuffering
                val playbackWanted = realPlaying || resolving || vm.audioEngine.isPlaybackDesired()

                // Action was Like or user explicitly paused -> release this helper service promptly (zero lingering notification!)
                if (initialAction == SonifyWidget.ACTION_LIKE || (!playbackWanted && !resolving)) {
                    val minGrace = 250L
                    if (elapsed >= minGrace && !isWithinTaskRemovedProtectionWindow()) {
                        stopServiceCleanly()
                        return
                    }
                    mainHandler.postDelayed(this, 250L)
                    return
                }

                val inFg = OmniBeatDynamicAppIcon.isAppCurrentlyInForeground()
                // When user is inside the foreground app AND Top Media Pill is active, release helper promptly
                if (inFg && st.settings.enableTopMediaPill && elapsed >= 350L) {
                    stopServiceCleanly()
                    return
                }

                // While playing in background (including cold-start from Widget or after swiping Recents),
                // keep this silent IMPORTANCE_MIN mediaPlayback anchor alive across mid-song rebuffering & retries
                // so Android/HyperOS NEVER revokes background network access mid-track!
                st.currentTrack?.let { trk ->
                    refreshNotificationIfChanged(trk.title, trk.artist)
                }
                if (!realPlaying && !resolving) {
                    if (lastIdleSinceElapsedMs == 0L) lastIdleSinceElapsedMs = now
                    // Keep anchor alive up to 15s while playback is still desired (covers retry backoff & cellular wake)
                    val idleCutOffMs = if (vm.audioEngine.isPlaybackDesired() || elapsed < 4_000L) 15_000L else 3_000L
                    if (now - lastIdleSinceElapsedMs >= idleCutOffMs) {
                        stopServiceCleanly()
                        return
                    }
                } else {
                    lastIdleSinceElapsedMs = 0L
                }
                mainHandler.postDelayed(this, 1_500L)
            }
        }
        monitorRunnable = checker
        mainHandler.postDelayed(checker, 350L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val (savedTitle, savedArtist) = WidgetActionBridge.currentTitleAndArtist(applicationContext)
        val initTitle = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { savedTitle }
        val initArtist = intent?.getStringExtra(EXTRA_ARTIST).orEmpty().ifBlank { savedArtist }
        // Android 8+ contract: enter foreground synchronously on every startForegroundService call!
        enterForegroundNow(initTitle, initArtist)

        val action = intent?.action.orEmpty()
        if (action.isBlank() || action == ACTION_STOP_KEEP_ALIVE) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val alreadyDebounced = intent?.getBooleanExtra(EXTRA_ALREADY_DEBOUNCED, false) == true
        if (!alreadyDebounced && action == SonifyWidget.ACTION_PLAY_PAUSE && !WidgetActionBridge.shouldAllowToggleBroadcast()) {
            // Avoid double-toggle AND never leak a stuck ForegroundService notification!
            val liveVm = if (OmniBeatProcessAppHolder.isInitialized()) {
                runCatching { OmniBeatProcessAppHolder.getOrCreateViewModel(application) }.getOrNull()
            } else null
            if (liveVm != null && (liveVm.audioEngine.isCurrentlyPlaying() || liveVm.audioEngine.isPlaybackDesired())) {
                scheduleLifecycleHandoff(liveVm, ACTION_KEEP_ALIVE_PLAYBACK)
            } else {
                mainHandler.postDelayed({ stopServiceCleanly() }, 200L)
            }
            return START_NOT_STICKY
        }

        if (action == SonifyWidget.ACTION_PLAY_PAUSE || action == SonifyWidget.ACTION_NEXT || action == SonifyWidget.ACTION_PREV) {
            OmniBeatDynamicAppIcon.onExternalWidgetMusicAction()
        }

        // Execute directly on Main Thread (onStartCommand already runs on Main!) for 0ms latency!
        val app = application
        val wasColdStart = !OmniBeatProcessAppHolder.isInitialized()
        if (wasColdStart && action != ACTION_KEEP_ALIVE_PLAYBACK) {
            OmniBeatProcessAppHolder.pendingColdStartWidgetAction = action
        }
        val vm = runCatching { OmniBeatProcessAppHolder.getOrCreateViewModel(app) }.getOrNull()
        OmniBeatProcessAppHolder.pendingColdStartWidgetAction = null
        if (vm == null) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }
        if (action != ACTION_KEEP_ALIVE_PLAYBACK) {
            runCatching { vm.handleWidgetCommand(action, isColdStart = wasColdStart) }
        }
        val stNow = vm.uiState.value
        stNow.currentTrack?.let { trk ->
            refreshNotificationIfChanged(trk.title, trk.artist)
            val isLikedNow = stNow.likedTracks.any { it.id == trk.id }
            val activePlay = stNow.isPlaying || vm.audioEngine.isPlaybackDesired() || stNow.isResolvingStream
            WidgetActionBridge.updateWidget(
                context = applicationContext,
                title = trk.title,
                artist = trk.artist,
                artworkUrl = trk.artworkUrl,
                isPlaying = activePlay,
                isLiked = isLikedNow,
                permille = if (stNow.durationMs > 0L) ((stNow.positionMs * 1000L) / stNow.durationMs).toInt() else 0,
                trackId = trk.id
            )
        }
        scheduleLifecycleHandoff(vm, action)
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // NEVER kill music when the user swipes OmniBeat away from Recents!
        val app = application
        if (!OmniBeatProcessAppHolder.isInitialized()) {
            stopServiceCleanly()
            return
        }
        val vm = runCatching { OmniBeatProcessAppHolder.getOrCreateViewModel(app) }.getOrNull()
        if (vm == null) {
            stopServiceCleanly()
            return
        }
        vm.savePlaybackStateForWidgetColdStart()
        val st = vm.uiState.value
        val wasPlaying = vm.audioEngine.isActuallyPlaying() ||
            st.isResolvingStream ||
            vm.audioEngine.isPlaybackDesired()
        if (wasPlaying && st.currentTrack != null && st.samplesFeed == null) {
            markTaskRemovedProtectionWindow(2_200L)
            enterForegroundNow(st.currentTrack.title, st.currentTrack.artist)
            vm.ensurePlaybackSurvivesAppClose()
            scheduleLifecycleHandoff(vm, ACTION_KEEP_ALIVE_PLAYBACK)
        } else {
            stopServiceCleanly()
        }
    }

    override fun onDestroy() {
        serviceRunning = false
        monitorRunnable?.let { mainHandler.removeCallbacks(it) }
        monitorRunnable = null
        super.onDestroy()
    }
}

/**
 * Crash-safe 3-State Dynamic Home-Screen App Icon Manager (Play <-> Pause <-> Cinema Video):
 * - NEVER toggles launcher aliases while OmniBeat is in the foreground (zero foreground kill/crash!).
 * - PLAY (LauncherPlayAlias): Idle state (no music playing, no movie/series streaming).
 * - PAUSE (LauncherPauseAlias): Music actively playing (from app or Home-Screen Widget).
 * - CINEMA (LauncherCinemaAlias): Movie/Series Cinema player active/streaming (video camera icon).
 * - Tapping Play/Next/Prev on the Home-Screen Widget overrides Cinema mode so background music
 *   immediately switches the icon to PAUSE (||). Returning to an open movie re-arms CINEMA mode.
 * - Executes PackageManager calls serially on a background thread and always enables the target
 *   alias BEFORE disabling the previous aliases (with DONT_KILL_APP) to keep shortcuts intact.
 */
object OmniBeatDynamicAppIcon {
    enum class AppIconMode { PLAY, PAUSE, CINEMA }

    private const val PLAY_ALIAS_CLASS = "com.sonify.app.LauncherPlayAlias"
    private const val PAUSE_ALIAS_CLASS = "com.sonify.app.LauncherPauseAlias"
    private const val CINEMA_ALIAS_CLASS = "com.sonify.app.LauncherCinemaAlias"
    private const val BG_ON_STOP_DELAY_MS = 220L
    private const val PLAY_DEBOUNCE_MS = 450L
    private const val PAUSE_DEBOUNCE_MS = 2000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pmExecutor = Executors.newSingleThreadExecutor()
    private val pmLock = Any()

    private var pendingRunnable: Runnable? = null
    private var pendingTargetMode: AppIconMode? = null
    @Volatile private var lifecycleRegistered: Boolean = false
    @Volatile private var appInForeground: Boolean = false

    fun isAppCurrentlyInForeground(): Boolean = appInForeground
    @Volatile private var desiredMode: AppIconMode = AppIconMode.PLAY
    @Volatile private var lastAppliedMode: AppIconMode? = null
    @Volatile private var cinemaPlayerMounted: Boolean = false
    @Volatile private var cinemaModeActive: Boolean = false

    private fun ensureLifecycleRegistered(context: Context) {
        if (lifecycleRegistered) return
        val app = context.applicationContext as? Application ?: return
        synchronized(this) {
            if (lifecycleRegistered) return
            lifecycleRegistered = true
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    if (activity.javaClass.simpleName == "OmniBeatLauncherEntryActivity") return
                    onAppForegroundChanged(activity, inForeground = true)
                }

                override fun onActivityStopped(activity: Activity) {
                    if (activity.javaClass.simpleName == "OmniBeatLauncherEntryActivity") return
                    if (activity.isChangingConfigurations) return
                    onAppForegroundChanged(activity, inForeground = false)
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }
    }

    private fun isBlockedFromSwitchingTo(targetMode: AppIconMode): Boolean {
        // Never disrupt an active background movie download with PackageManager alias toggles.
        if (OmniBeatMovieDownloadManager.hasActiveDownloads()) return true
        // While Cinema mode is active (movie/series player open and widget hasn't started music),
        // prevent spurious/stale music ticks from flipping the icon to PAUSE (||).
        if (targetMode == AppIconMode.PAUSE && cinemaModeActive) return true
        return false
    }

    fun onCinemaPlayerEntered(context: Context) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            cinemaPlayerMounted = true
            cinemaModeActive = true
            WidgetActionBridge.markMusicPausedForCinema(appCtx)
            desiredMode = AppIconMode.CINEMA
            pendingRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingRunnable = null
            pendingTargetMode = null
            if (!appInForeground && !isBlockedFromSwitchingTo(AppIconMode.CINEMA)) {
                scheduleApplyLocked(appCtx, AppIconMode.CINEMA, BG_ON_STOP_DELAY_MS)
            }
        }
    }

    fun onCinemaPlayerResumed(context: Context) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            appInForeground = true
            cinemaPlayerMounted = true
            cinemaModeActive = true
            WidgetActionBridge.markMusicPausedForCinema(appCtx)
            desiredMode = AppIconMode.CINEMA
            pendingRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingRunnable = null
            pendingTargetMode = null
        }
    }

    fun onCinemaPlayerBackgrounded(context: Context) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            cinemaModeActive = true
            WidgetActionBridge.markMusicPausedForCinema(appCtx)
            desiredMode = AppIconMode.CINEMA
            if (!appInForeground && !isBlockedFromSwitchingTo(AppIconMode.CINEMA)) {
                if (pendingRunnable != null && pendingTargetMode == AppIconMode.CINEMA) return
                scheduleApplyLocked(appCtx, AppIconMode.CINEMA, BG_ON_STOP_DELAY_MS)
            }
        }
    }

    fun onCinemaPlayerStopped(context: Context) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            appInForeground = false
            cinemaPlayerMounted = true
            cinemaModeActive = true
            WidgetActionBridge.markMusicPausedForCinema(appCtx)
            desiredMode = AppIconMode.CINEMA
            if (!isBlockedFromSwitchingTo(AppIconMode.CINEMA)) {
                if (pendingRunnable != null && pendingTargetMode == AppIconMode.CINEMA) return
                scheduleApplyLocked(appCtx, AppIconMode.CINEMA, BG_ON_STOP_DELAY_MS)
            }
        }
    }

    fun onCinemaPlayerClosed(context: Context? = null) {
        val appCtx = context?.applicationContext
        if (appCtx != null) ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            cinemaPlayerMounted = false
            cinemaModeActive = false
            val nextMode = if (WidgetActionBridge.isMusicPlayingNow()) AppIconMode.PAUSE else AppIconMode.PLAY
            desiredMode = nextMode
            pendingRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingRunnable = null
            pendingTargetMode = null
            if (appCtx != null && !appInForeground && !isBlockedFromSwitchingTo(nextMode)) {
                scheduleApplyLocked(appCtx, nextMode, BG_ON_STOP_DELAY_MS)
            }
        }
    }

    fun onExternalWidgetMusicAction() {
        synchronized(this) {
            // User explicitly tapped Play/Prev/Next on the Home-Screen Widget:
            // release Cinema mode so background music playback updates the launcher icon (|| / ▶)!
            cinemaModeActive = false
            lastAppliedMode = null
        }
    }

    private fun scheduleApplyLocked(appCtx: Context, targetMode: AppIconMode, delayMs: Long) {
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            val curTarget: AppIconMode
            synchronized(this@OmniBeatDynamicAppIcon) {
                pendingRunnable = null
                pendingTargetMode = null
                curTarget = desiredMode
            }
            if (!appInForeground && !isBlockedFromSwitchingTo(curTarget)) {
                pmExecutor.execute { applyIconState(appCtx, targetMode = curTarget) }
            }
        }
        pendingRunnable = runnable
        pendingTargetMode = targetMode
        mainHandler.postDelayed(runnable, delayMs)
    }

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            appInForeground = inForeground
            if (inForeground) {
                pendingRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingRunnable = null
                pendingTargetMode = null
                return
            }

            val targetMode = if (cinemaModeActive) AppIconMode.CINEMA else desiredMode
            desiredMode = targetMode
            if (pendingRunnable != null && pendingTargetMode == targetMode) return
            if (!isBlockedFromSwitchingTo(targetMode)) {
                scheduleApplyLocked(appCtx, targetMode, BG_ON_STOP_DELAY_MS)
            }
        }
    }

    fun flushPendingIfBackground(context: Context) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            if (appInForeground) return
            val targetMode = if (cinemaModeActive) AppIconMode.CINEMA else desiredMode
            if (isBlockedFromSwitchingTo(targetMode)) return
            scheduleApplyLocked(appCtx, targetMode, BG_ON_STOP_DELAY_MS)
        }
    }

    fun syncPlaybackState(context: Context, isPlaying: Boolean) {
        val appCtx = context.applicationContext
        ensureLifecycleRegistered(appCtx)
        synchronized(this) {
            // While Cinema mode is active (movie/series open & user hasn't pressed Play on the widget),
            // keep the Cinema video icon instead of letting music/widget heartbeats overwrite it!
            if (cinemaModeActive) return
            val nextMode = if (isPlaying) AppIconMode.PAUSE else AppIconMode.PLAY
            desiredMode = nextMode

            // CRITICAL: Never swap launcher <activity-alias> while the user is inside the app!
            if (appInForeground) {
                pendingRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingRunnable = null
                pendingTargetMode = null
                return
            }

            // Avoid starving an already-scheduled debounce timer when widget progress ticks fire every ~300ms
            if (pendingRunnable != null && pendingTargetMode == nextMode) return

            pendingRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingRunnable = null
            pendingTargetMode = null

            if (lastAppliedMode == nextMode && nextMode == AppIconMode.PAUSE) return
            if (isBlockedFromSwitchingTo(nextMode)) return

            val delayMs = if (isPlaying) PLAY_DEBOUNCE_MS else PAUSE_DEBOUNCE_MS
            scheduleApplyLocked(appCtx, nextMode, delayMs)
        }
    }

    private fun componentExists(pm: PackageManager, comp: ComponentName): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getActivityInfo(
                    comp,
                    PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getActivityInfo(comp, PackageManager.MATCH_DISABLED_COMPONENTS)
            }
            true
        }.getOrDefault(false)
    }

    private fun isAliasEnabled(state: Int, defaultEnabled: Boolean): Boolean {
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (defaultEnabled && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    }

    private fun isAliasDisabled(state: Int, defaultEnabled: Boolean): Boolean {
        return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            (!defaultEnabled && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    }

    private fun applyIconState(appCtx: Context, targetMode: AppIconMode) {
        synchronized(pmLock) {
            if (appInForeground) return
            if (isBlockedFromSwitchingTo(targetMode)) return
            runCatching {
                val pm = appCtx.packageManager
                val playComponent = ComponentName(appCtx.packageName, PLAY_ALIAS_CLASS)
                val pauseComponent = ComponentName(appCtx.packageName, PAUSE_ALIAS_CLASS)
                val cinemaComponent = ComponentName(appCtx.packageName, CINEMA_ALIAS_CLASS)

                if (!componentExists(pm, playComponent) || !componentExists(pm, pauseComponent)) return
                val hasCinemaAlias = componentExists(pm, cinemaComponent)

                // Safe fallback to PLAY if AndroidManifest hasn't registered LauncherCinemaAlias yet
                val effectiveMode = if (targetMode == AppIconMode.CINEMA && !hasCinemaAlias) {
                    AppIconMode.PLAY
                } else {
                    targetMode
                }

                val allAliases = buildList {
                    add(Triple(AppIconMode.PLAY, playComponent, true))
                    add(Triple(AppIconMode.PAUSE, pauseComponent, false))
                    if (hasCinemaAlias) add(Triple(AppIconMode.CINEMA, cinemaComponent, false))
                }

                val targetEntry = allAliases.first { it.first == effectiveMode }
                val otherEntries = allAliases.filter { it.first != effectiveMode }

                val targetAlreadyEnabled = isAliasEnabled(
                    pm.getComponentEnabledSetting(targetEntry.second),
                    defaultEnabled = targetEntry.third
                )
                val othersAlreadyDisabled = otherEntries.all { (_, comp, defEnabled) ->
                    isAliasDisabled(pm.getComponentEnabledSetting(comp), defaultEnabled = defEnabled)
                }

                if (targetAlreadyEnabled && othersAlreadyDisabled) {
                    lastAppliedMode = effectiveMode
                    return
                }

                // Enable new alias FIRST, then disable old aliases (with DONT_KILL_APP) so shortcut stays intact
                pm.setComponentEnabledSetting(
                    targetEntry.second,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
                otherEntries.forEach { (_, comp, defEnabled) ->
                    if (!isAliasDisabled(pm.getComponentEnabledSetting(comp), defaultEnabled = defEnabled)) {
                        pm.setComponentEnabledSetting(
                            comp,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                }
                lastAppliedMode = effectiveMode
            }
        }
    }
}
