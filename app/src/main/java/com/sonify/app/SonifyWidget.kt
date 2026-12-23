package com.sonify.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import androidx.palette.graphics.Palette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

object WidgetActionBridge {
    private const val PREF_NAME = "sonify_widget_state_v1"

    var onPrev: (() -> Unit)? = null
    var onPlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onLike: (() -> Unit)? = null

    private val artCache = LruCache<String, Bitmap>(12)
    @Volatile private var prefsLoaded: Boolean = false
    @Volatile private var lastTitle: String = "OmniBeat"
    @Volatile private var lastArtist: String = "לחץ להפעלה"
    @Volatile private var lastArtworkUrl: String = ""
    @Volatile private var lastPlaying: Boolean = false
    @Volatile private var lastLiked: Boolean = false
    @Volatile private var lastAccentColor: Int = Color.parseColor("#6E655B")
    private data class PersistedWidgetTile(
        val artworkUrl: String,
        val playlistId: String?,
        val trackId: String?
    )

    @Volatile private var quickTiles: List<WidgetQuickTile> = emptyList()
    @Volatile private var persistedTiles: List<PersistedWidgetTile> = emptyList()
    @Volatile private var lastRenderedSignature: String = ""
    @Volatile private var lastToggleBroadcastMs: Long = 0L

    private fun ensureStateLoaded(context: Context) {
        if (prefsLoaded) return
        synchronized(this) {
            if (prefsLoaded) return
            runCatching {
                val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                lastTitle = p.getString("title", "OmniBeat")?.ifBlank { "OmniBeat" } ?: "OmniBeat"
                lastArtist = p.getString("artist", "לחץ להפעלה")?.ifBlank { "לחץ להפעלה" } ?: "לחץ להפעלה"
                lastAccentColor = p.getInt("accent", Color.parseColor("#6E655B"))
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
        val arr = JSONArray()
        tiles.take(4).forEachIndexed { idx, t ->
            val obj = JSONObject().apply {
                put("artworkUrl", t.artworkUrl)
                put("playlistId", t.playlistId.orEmpty())
                put("trackId", t.trackId.orEmpty())
            }
            arr.put(obj)
            val bmp = t.artworkUrl.takeIf { it.isNotBlank() }?.let { artCache.get(it) }?.takeIf { !it.isRecycled }
            if (bmp != null) {
                runCatching {
                    val dir = File(appCtx.cacheDir, "widget_tiles").apply { if (!exists()) mkdirs() }
                    FileOutputStream(File(dir, "tile_$idx.png")).use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
                    }
                }
            }
        }
        runCatching {
            appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("quick_tiles_json", arr.toString())
                .apply()
        }
    }

    private fun loadDiskTileBitmap(context: Context, index: Int): Bitmap? {
        return runCatching {
            val f = File(File(context.applicationContext.cacheDir, "widget_tiles"), "tile_$index.png")
            if (f.exists() && f.length() > 100L) BitmapFactory.decodeFile(f.absolutePath) else null
        }.getOrNull()
    }

    private fun persistLightweightState(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("title", lastTitle)
                .putString("artist", lastArtist)
                .putInt("accent", lastAccentColor)
                .apply()
        }
    }

    fun setArtworkBitmap(url: String, bitmap: Bitmap) {
        if (url.isBlank() || bitmap.isRecycled) return
        artCache.put(url, bitmap)
        runCatching {
            val palette = Palette.from(bitmap).generate()
            val rawColor = palette.getMutedColor(
                palette.getDarkMutedColor(
                    palette.getDarkVibrantColor(Color.parseColor("#5E564E"))
                )
            )
            // Soft warm Spotify-style widget surface tone
            lastAccentColor = blendColors(rawColor, Color.parseColor("#2A2622"), 0.24f)
            // Force next updateWidget to pick up newly loaded artwork & extracted accent color
            lastRenderedSignature = ""
        }
    }

    fun setTileBitmap(url: String, bitmap: Bitmap) {
        if (url.isNotBlank() && !bitmap.isRecycled) artCache.put(url, bitmap)
    }

    fun updateQuickTiles(context: Context, tiles: List<WidgetQuickTile>) {
        val trimmed = tiles.take(4)
        quickTiles = trimmed
        persistedTiles = trimmed.map { PersistedWidgetTile(it.artworkUrl, it.playlistId, it.trackId) }
        persistQuickTiles(context, trimmed)
        refreshAllWidgets(context)
    }

    fun updateWidget(
        context: Context,
        title: String,
        artist: String,
        artworkUrl: String,
        isPlaying: Boolean,
        isLiked: Boolean,
        @Suppress("UNUSED_PARAMETER") permille: Int
    ) {
        val nextTitle = title.ifBlank { "OmniBeat" }
        val nextArtist = artist.ifBlank { "OmniBeat" }
        val hasArt = artworkUrl.isNotBlank() && (artCache.get(artworkUrl)?.isRecycled == false)
        val sig = "$nextTitle|$nextArtist|$artworkUrl|$isPlaying|$isLiked|$lastAccentColor|$hasArt"
        if (sig == lastRenderedSignature) return

        lastTitle = nextTitle
        lastArtist = nextArtist
        lastArtworkUrl = artworkUrl
        lastPlaying = isPlaying
        lastLiked = isLiked
        lastRenderedSignature = sig
        prefsLoaded = true
        persistLightweightState(context)
        refreshAllWidgets(context)
    }

    internal fun shouldAllowToggleBroadcast(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToggleBroadcastMs < 250L) return false
        lastToggleBroadcastMs = now
        return true
    }

    fun refreshAllWidgets(context: Context) {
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

    internal fun updateSingleWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        options: Bundle
    ) {
        ensureStateLoaded(context)
        val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
        val isExpanded = minHeightDp >= 122

        val views = RemoteViews(context.packageName, R.layout.sonify_widget)

        // 1. Dynamic Spotify-style rounded card background (sized safely to stay well below Binder IPC limit!)
        val bgBmp = renderWidgetCardBackground(
            baseColor = lastAccentColor,
            widthPx = 480,
            heightPx = if (isExpanded) 230 else 110,
            cornerPx = 28f,
            withBottomShelf = isExpanded
        )
        views.setImageViewBitmap(R.id.widget_bg_image, bgBmp)

        // 2. Text
        views.setTextViewText(R.id.widget_title, lastTitle)
        views.setTextViewText(R.id.widget_artist, lastArtist)

        // 3. Toggle Compact vs Expanded Controls & 5-Tile Shelf
        views.setViewVisibility(R.id.widget_compact_controls, if (isExpanded) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_expanded_controls, if (isExpanded) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_shelf, if (isExpanded) View.VISIBLE else View.GONE)

        // 4. Crisp Vector-Rendered Controls (Big white circular Play/Pause, Prev, Next, Logo)
        val logoBmp = renderWavesLogo(sizePx = 64, circleColor = Color.WHITE, waveColor = lastAccentColor)
        val playCircleBmp = renderPlayPauseCircle(sizePx = 112, isPlaying = lastPlaying, iconColor = lastAccentColor)
        val prevBmp = renderSkipIcon(sizePx = 84, isNext = false, tint = Color.parseColor("#E6FFFFFF"))
        val nextBmp = renderSkipIcon(sizePx = 84, isNext = true, tint = Color.WHITE)

        views.setImageViewBitmap(R.id.widget_logo_btn, logoBmp)
        views.setImageViewBitmap(R.id.widget_play_compact, playCircleBmp)
        views.setImageViewBitmap(R.id.widget_next_compact, nextBmp)
        views.setImageViewBitmap(R.id.widget_prev_expanded, prevBmp)
        views.setImageViewBitmap(R.id.widget_play_expanded, playCircleBmp)
        views.setImageViewBitmap(R.id.widget_next_expanded, nextBmp)

        // 5. Rounded Album Artwork (guarded against recycled Bitmaps!)
        val artRaw = lastArtworkUrl.takeIf { it.isNotBlank() }?.let { artCache.get(it) }?.takeIf { !it.isRecycled }
        val artBmp = if (artRaw != null) {
            renderRoundedSquareBitmap(artRaw, sizePx = 160, cornerPx = 22f)
        } else {
            renderPlaceholderTile(sizePx = 160, cornerPx = 22f, bgStart = omniBeatGlassSafeParseColor("#1DB954"), bgEnd = omniBeatGlassSafeParseColor("#0D5C2B"), isHeart = false)
        }
        views.setImageViewBitmap(R.id.widget_artwork, artBmp)

        // 6. Click Actions (Each icon leads directly to what it represents!)
        val openNowPlayingPi = SonifyWidgetIntents.buildNowPlayingPendingIntent(context)
        val openHomePi = SonifyWidgetIntents.buildHomePendingIntent(context)
        views.setOnClickPendingIntent(R.id.widget_text_box, openNowPlayingPi)
        views.setOnClickPendingIntent(R.id.widget_artwork, openNowPlayingPi)
        views.setOnClickPendingIntent(R.id.widget_logo_btn, openHomePi)

        val playPi = broadcastPi(context, 11, SonifyWidget.ACTION_PLAY_PAUSE)
        val nextPi = broadcastPi(context, 12, SonifyWidget.ACTION_NEXT)
        val prevPi = broadcastPi(context, 13, SonifyWidget.ACTION_PREV)

        views.setOnClickPendingIntent(R.id.widget_play_compact, playPi)
        views.setOnClickPendingIntent(R.id.widget_next_compact, nextPi)
        views.setOnClickPendingIntent(R.id.widget_play_expanded, playPi)
        views.setOnClickPendingIntent(R.id.widget_next_expanded, nextPi)
        views.setOnClickPendingIntent(R.id.widget_prev_expanded, prevPi)

        // 7. Bottom 5 Quick-Access Tiles (Expanded 4x2 mode)
        if (isExpanded) {
            val tileViewIds = listOf(R.id.widget_tile_0, R.id.widget_tile_1, R.id.widget_tile_2, R.id.widget_tile_3, R.id.widget_tile_4)
            val liveTiles = quickTiles
            val savedTiles = persistedTiles
            for (i in 0 until 5) {
                val viewId = tileViewIds[i]
                // Rightmost tile (index 4) is always Liked Songs purple gradient with white heart!
                if (i == 4) {
                    val likedTileBmp = renderPlaceholderTile(
                        sizePx = 120,
                        cornerPx = 18f,
                        bgStart = Color.parseColor("#4F33F5"),
                        bgEnd = Color.parseColor("#9DA8F8"),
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

                    val tileRaw = artUrl.takeIf { it.isNotBlank() }?.let { artCache.get(it) }?.takeIf { !it.isRecycled }
                        ?: if (!targetPlId.isNullOrBlank() || !targetTrId.isNullOrBlank()) loadDiskTileBitmap(context, i) else null

                    val tileBmp = when {
                        tileRaw != null -> renderRoundedSquareBitmap(tileRaw, 120, 18f)
                        i == 1 -> renderWavesTile(120, 18f)
                        else -> renderPlaceholderTile(
                            sizePx = 120,
                            cornerPx = 18f,
                            bgStart = omniBeatGlassSafeParseColor(listOf("#1E3264", "#1DB954", "#8D67AB", "#B02897")[i % 4]),
                            bgEnd = Color.parseColor("#181818"),
                            isHeart = false
                        )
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

        runCatching { manager.updateAppWidget(widgetId, views) }
    }

    private fun broadcastPi(context: Context, reqCode: Int, action: String): PendingIntent {
        val intent = Intent(context, SonifyWidget::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun renderWidgetCardBackground(baseColor: Int, widthPx: Int, heightPx: Int, cornerPx: Float, withBottomShelf: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        val clipPath = Path().apply { addRoundRect(rect, cornerPx, cornerPx, Path.Direction.CW) }
        canvas.clipPath(clipPath)

        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, widthPx.toFloat(), heightPx.toFloat(),
                blendColors(baseColor, Color.WHITE, 0.08f),
                blendColors(baseColor, Color.BLACK, 0.14f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, topPaint)

        if (withBottomShelf) {
            val shelfTop = heightPx * 0.63f
            val shelfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(66, 0, 0, 0)
            }
            canvas.drawRect(0f, shelfTop, widthPx.toFloat(), heightPx.toFloat(), shelfPaint)
        }
        return bmp
    }

    private fun renderRoundedSquareBitmap(src: Bitmap, sizePx: Int, cornerPx: Float): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val path = Path().apply { addRoundRect(rect, cornerPx, cornerPx, Path.Direction.CW) }
        canvas.clipPath(path)

        val minSide = minOf(src.width, src.height)
        val left = (src.width - minSide) / 2
        val top = (src.height - minSide) / 2
        canvas.drawBitmap(src, Rect(left, top, left + minSide, top + minSide), rect, paint)
        return out
    }

    private fun renderPlayPauseCircle(sizePx: Int, isPlaying: Boolean, iconColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val r = sizePx / 2f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5F5F5") }
        canvas.drawCircle(r, r, r - 2f, bgPaint)

        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = blendColors(iconColor, Color.BLACK, 0.35f)
            style = Paint.Style.FILL
        }
        if (isPlaying) {
            val barW = sizePx * 0.12f
            val barH = sizePx * 0.38f
            val gap = sizePx * 0.08f
            val top = (sizePx - barH) / 2f
            canvas.drawRoundRect(RectF(r - gap - barW, top, r - gap, top + barH), 6f, 6f, fgPaint)
            canvas.drawRoundRect(RectF(r + gap, top, r + gap + barW, top + barH), 6f, 6f, fgPaint)
        } else {
            val path = Path().apply {
                moveTo(sizePx * 0.41f, sizePx * 0.31f)
                lineTo(sizePx * 0.72f, sizePx * 0.50f)
                lineTo(sizePx * 0.41f, sizePx * 0.69f)
                close()
            }
            canvas.drawPath(path, fgPaint)
        }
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

    private fun renderWavesLogo(sizePx: Int, @Suppress("UNUSED_PARAMETER") circleColor: Int, @Suppress("UNUSED_PARAMETER") waveColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val r = (sizePx / 2f) - 1.5f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // 1. OmniBeat 3D Liquid-Glass Orb (Pink -> Violet -> Cyan-Blue)
        fill.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(0xFFFF4D9E.toInt(), 0xFF9B51E0.toInt(), 0xFF2FA9F5.toInt(), 0xFF56E2FF.toInt()),
            floatArrayOf(0f, 0.48f, 0.82f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fill)
        fill.shader = null

        // 2. Deep translucent inner glass core
        fill.color = 0x54120C24
        canvas.drawCircle(cx, cy, r * 0.86f, fill)

        // 3. Concentric etched glass soundwave rings
        stroke.color = 0x62FFFFFF
        stroke.strokeWidth = (r * 0.032f).coerceAtLeast(1f)
        for (frac in floatArrayOf(0.82f, 0.67f, 0.52f)) {
            canvas.drawCircle(cx, cy, r * frac, stroke)
        }

        // 4. Sculpted Liquid-Glass Play Triangle
        val tri = Path().apply {
            moveTo(cx - r * 0.24f, cy - r * 0.35f)
            lineTo(cx + r * 0.39f, cy)
            lineTo(cx - r * 0.24f, cy + r * 0.35f)
            close()
        }
        fill.shader = LinearGradient(
            cx - r * 0.25f, cy - r * 0.35f, cx + r * 0.39f, cy + r * 0.35f,
            intArrayOf(0xF0FFE3F2.toInt(), 0xE2E3C8FF.toInt(), 0xF0B8EEFF.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(tri, fill)
        fill.shader = null

        stroke.color = 0xF2FFFFFF.toInt()
        stroke.strokeWidth = (r * 0.06f).coerceAtLeast(1.3f)
        canvas.drawPath(tri, stroke)

        // 5. Crisp Fresnel glass outer rim
        stroke.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(0xF0FFD6EC.toInt(), 0xCCFF4D9E.toInt(), 0xCC56E2FF.toInt(), 0xF0E0F8FF.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        stroke.strokeWidth = (r * 0.055f).coerceAtLeast(1.2f)
        canvas.drawCircle(cx, cy, r - r * 0.03f, stroke)
        stroke.shader = null
        return bmp
    }

    private fun renderWavesTile(sizePx: Int, cornerPx: Float): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                intArrayOf(0xFF2B1238.toInt(), 0xFF151028.toInt(), 0xFF0E2340.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)
        val logoSize = (sizePx * 0.76f).toInt().coerceAtLeast(24)
        val logoBmp = renderWavesLogo(logoSize, Color.WHITE, Color.BLACK)
        val offset = (sizePx - logoSize) / 2f
        canvas.drawBitmap(logoBmp, offset, offset, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return bmp
    }

    private fun renderPlaceholderTile(sizePx: Int, cornerPx: Float, bgStart: Int, bgEnd: Int, isHeart: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), bgStart, bgEnd, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(rect, cornerPx, cornerPx, bgPaint)

        val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        if (isHeart) {
            val w = sizePx.toFloat()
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

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            val opts = appWidgetManager.getAppWidgetOptions(id)
            WidgetActionBridge.updateSingleWidget(context, appWidgetManager, id, opts)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        WidgetActionBridge.updateSingleWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    private fun wakeAppIfDead(context: Context) {
        runCatching {
            val openIntent = Intent(context.applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.applicationContext.startActivity(openIntent)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PREV -> WidgetActionBridge.onPrev?.invoke() ?: wakeAppIfDead(context)
            ACTION_PLAY_PAUSE -> {
                if (WidgetActionBridge.shouldAllowToggleBroadcast()) {
                    WidgetActionBridge.onPlayPause?.invoke() ?: wakeAppIfDead(context)
                }
            }
            ACTION_NEXT -> WidgetActionBridge.onNext?.invoke() ?: wakeAppIfDead(context)
            ACTION_LIKE -> WidgetActionBridge.onLike?.invoke() ?: wakeAppIfDead(context)
        }
    }
} 
