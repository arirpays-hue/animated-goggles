package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.net.Uri
import android.util.Base64
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class SpotifyCoverStyle(
    val id: String,
    val labelHe: String,
    val labelEn: String
) {
    SPOTIFY_CLEAN("SPOTIFY_CLEAN", "ספוטיפיי מיקס (תמונה + פס)", "Spotify Mix Photo"),
    CUTOUT_MIX("CUTOUT_MIX", "חיתוך אמן + באנר", "Artist Cutout Mix"),
    DIAGONAL_STRIPES("DIAGONAL_STRIPES", "נישה גיאומטרי (Niche Mix)", "Niche Geometric"),
    DUOTONE_POP("DUOTONE_POP", "דואו-טון ספוטיפיי", "Duotone Pop"),
    EDITORIAL_HALO("EDITORIAL_HALO", "פוסטר עם הילה", "Editorial Halo"),
    CLEAN_PHOTO("CLEAN_PHOTO", "תמונה מלאה נקייה", "Clean Full Photo"),
    VINYL_CLASSIC("VINYL_CLASSIC", "עטיפת ויניל", "Vinyl Sleeve"),
    AURORA_GLOW("AURORA_GLOW", "זוהר אורורה", "Aurora Mesh Glow"),
    NEON_POSTER("NEON_POSTER", "מסגרת ניאון", "Neon Glow Frame"),
    MINIMAL_TYPE("MINIMAL_TYPE", "טיפוגרפיה נקייה", "Minimal Type"),
    AI_API("AI_API", "יצירת עטיפה ב-AI", "AI API Artwork");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe

    companion object {
        fun fromId(id: String?): SpotifyCoverStyle =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SPOTIFY_CLEAN
    }
}

/**
 * On-Device Artist Subject Cutout Engine (used when user chooses Artist Cutout mode/style).
 * Protects face/shoulders/clothing with YCbCr skin anchors, Sobel edge boundaries & hole filling.
 */
object ArtistCutoutProcessor {

    fun extractArtistCutout(source: Bitmap): Bitmap {
        val workSize = 360
        val scaled = scaleCenterCrop(source, workSize, workSize)
        val w = scaled.width
        val h = scaled.height
        val total = w * h
        val pixels = IntArray(total)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = FloatArray(total)
        for (i in 0 until total) {
            val c = pixels[i]
            luma[i] = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)
        }
        val grad = FloatArray(total)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val gx = -luma[row - w + x - 1] + luma[row - w + x + 1] -
                    2f * luma[row + x - 1] + 2f * luma[row + x + 1] -
                    luma[row + w + x - 1] + luma[row + w + x + 1]
                val gy = -luma[row - w + x - 1] - 2f * luma[row - w + x] - luma[row - w + x + 1] +
                    luma[row + w + x - 1] + 2f * luma[row + w + x] + luma[row + w + x + 1]
                grad[row + x] = (abs(gx) + abs(gy)) * 0.25f
            }
        }

        val borderSamples = mutableListOf<Int>()
        for (x in 0 until w step 3) {
            borderSamples.add(pixels[x])
            borderSamples.add(pixels[min(3, h - 1) * w + x])
        }
        for (y in 0 until (h * 0.65f).toInt() step 3) {
            borderSamples.add(pixels[y * w])
            borderSamples.add(pixels[y * w + (w - 1)])
        }

        val buckets = HashMap<Int, MutableList<Int>>()
        for (c in borderSamples) {
            val key = ((Color.red(c) shr 4) shl 8) or ((Color.green(c) shr 4) shl 4) or (Color.blue(c) shr 4)
            buckets.getOrPut(key) { mutableListOf() }.add(c)
        }
        val sortedBuckets = buckets.values.sortedByDescending { it.size }
        val topBorderCoverage = sortedBuckets.take(3).sumOf { it.size }.toFloat() / borderSamples.size.coerceAtLeast(1).toFloat()
        val bgCenters = sortedBuckets.take(4).map { list ->
            var rSum = 0; var gSum = 0; var bSum = 0
            for (c in list) { rSum += Color.red(c); gSum += Color.green(c); bSum += Color.blue(c) }
            Color.rgb(rSum / list.size, gSum / list.size, bSum / list.size)
        }
        val borderIsVeryDark = bgCenters.firstOrNull()?.let {
            (0.299f * Color.red(it) + 0.587f * Color.green(it) + 0.114f * Color.blue(it)) < 48f
        } ?: false

        val protectedBody = BooleanArray(total)
        val colTopSkinY = IntArray(w) { h }
        var skinCount = 0
        val skinMinYBound = (h * 0.05f).toInt()
        val skinMaxYBound = (h * 0.72f).toInt()
        val skinMinXBound = (w * 0.08f).toInt()
        val skinMaxXBound = (w * 0.92f).toInt()

        for (y in skinMinYBound until skinMaxYBound) {
            val row = y * w
            for (x in skinMinXBound until skinMaxXBound) {
                val c = pixels[row + x]
                val r = Color.red(c).toFloat()
                val g = Color.green(c).toFloat()
                val b = Color.blue(c).toFloat()
                val yv = 0.299f * r + 0.587f * g + 0.114f * b
                val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
                val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
                if (yv > 48f && cb in 77f..127f && cr in 133f..176f) {
                    skinCount++
                    if (y < colTopSkinY[x]) colTopSkinY[x] = y
                }
            }
        }

        if (skinCount > 90) {
            for (x in skinMinXBound until skinMaxXBound) {
                val topY = colTopSkinY[x]
                if (topY < h) {
                    val hairTop = (topY - (h * 0.09f).toInt()).coerceAtLeast((h * 0.04f).toInt())
                    for (y in hairTop until h) {
                        val dy = (y - topY).coerceAtLeast(0)
                        val halfSpread = ((w * 0.055f) + (dy * 0.24f)).toInt().coerceAtMost((w * 0.14f).toInt())
                        val lx = (x - halfSpread).coerceAtLeast((w * 0.06f).toInt())
                        val rx = (x + halfSpread).coerceAtMost((w * 0.94f).toInt())
                        val row = y * w
                        for (px in lx..rx) protectedBody[row + px] = true
                    }
                }
            }
        } else {
            val cx = w * 0.5f
            val cy = h * 0.62f
            val rx = w * 0.30f
            val ry = h * 0.40f
            for (y in (h * 0.20f).toInt() until h) {
                val row = y * w
                for (x in (w * 0.18f).toInt() until (w * 0.82f).toInt()) {
                    val dx = (x - cx) / rx
                    val dy = (y - cy) / ry
                    if (dx * dx + dy * dy <= 1.0f) protectedBody[row + x] = true
                }
            }
        }

        val isBg = BooleanArray(total)
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun enqueueSeed(idx: Int) {
            if (!visited[idx] && !protectedBody[idx]) {
                visited[idx] = true
                isBg[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until w) enqueueSeed(x)
        for (y in 0 until (h * 0.78f).toInt()) {
            enqueueSeed(y * w)
            enqueueSeed(y * w + (w - 1))
        }

        val maxNeighborStep = if (borderIsVeryDark) 13f else 20f
        val maxBorderDiff = if (borderIsVeryDark) 26f else 42f
        val edgeStopThreshold = if (borderIsVeryDark) 24f else 36f

        while (head < tail) {
            val cur = queue[head++]
            val x = cur % w
            val y = cur / w
            val curColor = pixels[cur]

            val neighbors = intArrayOf(
                if (x > 0) cur - 1 else -1,
                if (x < w - 1) cur + 1 else -1,
                if (y > 0) cur - w else -1,
                if (y < h - 1) cur + w else -1
            )

            for (n in neighbors) {
                if (n < 0 || visited[n] || protectedBody[n]) continue
                if (grad[n] >= edgeStopThreshold) continue

                val nColor = pixels[n]
                if (weightedColorDistance(curColor, nColor) > maxNeighborStep) continue

                val minDiffToBorder = bgCenters.minOfOrNull { weightedColorDistance(nColor, it) } ?: 999f
                if (minDiffToBorder <= maxBorderDiff) {
                    visited[n] = true
                    isBg[n] = true
                    queue[tail++] = n
                }
            }
        }

        for (y in (h * 0.22f).toInt() until h) {
            val row = y * w
            var firstFg = -1
            var lastFg = -1
            for (x in 0 until w) {
                if (!isBg[row + x]) {
                    if (firstFg == -1) firstFg = x
                    lastFg = x
                }
            }
            if (firstFg in 0 until lastFg) {
                var x = firstFg
                while (x < lastFg) {
                    if (isBg[row + x]) {
                        val gapStart = x
                        while (x < lastFg && isBg[row + x]) x++
                        val gapLen = x - gapStart
                        val maxBridge = if (y > h * 0.45f) (w * 0.28f).toInt() else (w * 0.10f).toInt()
                        if (gapLen <= maxBridge) {
                            for (fillX in gapStart until x) isBg[row + fillX] = false
                        }
                    } else x++
                }
            }
        }

        val closedFg = BooleanArray(total) { !isBg[it] }
        val dilated = BooleanArray(total)
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                val idx = row + x
                dilated[idx] = closedFg[idx] || closedFg[idx - 1] || closedFg[idx + 1] ||
                    closedFg[idx - w] || closedFg[idx + w] ||
                    closedFg[idx - 2] || closedFg[idx + 2] || closedFg[idx - 2 * w] || closedFg[idx + 2 * w]
            }
        }
        val eroded = BooleanArray(total)
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                val idx = row + x
                eroded[idx] = dilated[idx] && dilated[idx - 1] && dilated[idx + 1] && dilated[idx - w] && dilated[idx + w]
            }
        }
        for (i in 0 until total) isBg[i] = !eroded[i] && !protectedBody[i]

        var fgCount = 0
        for (i in 0 until total) if (!isBg[i]) fgCount++
        val fgRatio = fgCount.toFloat() / total.toFloat()

        val alphaMap = FloatArray(total)
        val useSoftStudioPortrait = topBorderCoverage < 0.36f || fgRatio < 0.25f || fgRatio > 0.91f
        if (useSoftStudioPortrait) {
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val nx = (x - w * 0.5f) / (w * 0.48f)
                    val ny = (y - h * 0.58f) / (h * 0.54f)
                    val d = sqrt(nx * nx + ny * ny)
                    alphaMap[row + x] = when {
                        d <= 0.78f -> 1f
                        d >= 1.02f -> 0f
                        else -> 1f - ((d - 0.78f) / 0.24f)
                    }
                }
            }
        } else {
            for (i in 0 until total) alphaMap[i] = if (isBg[i]) 0f else 1f
            val smoothed = FloatArray(total)
            repeat(2) {
                for (y in 1 until h - 1) {
                    val row = y * w
                    for (x in 1 until w - 1) {
                        val idx = row + x
                        smoothed[idx] = (
                            alphaMap[idx - w - 1] + alphaMap[idx - w] + alphaMap[idx - w + 1] +
                            alphaMap[idx - 1] + alphaMap[idx] * 2f + alphaMap[idx + 1] +
                            alphaMap[idx + w - 1] + alphaMap[idx + w] + alphaMap[idx + w + 1]
                        ) / 10f
                    }
                }
                System.arraycopy(smoothed, 0, alphaMap, 0, total)
            }
        }

        val outPixels = IntArray(total)
        for (y in 0 until h) {
            val row = y * w
            val bottomFade = if (y > h * 0.88f) (1f - ((y - h * 0.88f) / (h * 0.12f))).coerceIn(0f, 1f) else 1f
            for (x in 0 until w) {
                val idx = row + x
                val a = (alphaMap[idx] * bottomFade * 255f).toInt().coerceIn(0, 255)
                val c = pixels[idx]
                outPixels[idx] = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))
            }
        }

        val cutout = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        cutout.setPixels(outPixels, 0, w, 0, 0, w, h)
        if (scaled !== source) scaled.recycle()
        return cutout
    }

    private fun weightedColorDistance(c1: Int, c2: Int): Float {
        val dr = (Color.red(c1) - Color.red(c2)).toFloat()
        val dg = (Color.green(c1) - Color.green(c2)).toFloat()
        val db = (Color.blue(c1) - Color.blue(c2)).toFloat()
        return sqrt(0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db)
    }

    fun scaleCenterCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val scale = max(targetW.toFloat() / src.width, targetH.toFloat() / src.height)
        val scaledW = (src.width * scale).toInt().coerceAtLeast(1)
        val scaledH = (src.height * scale).toInt().coerceAtLeast(1)
        val resized = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        val x = ((scaledW - targetW) / 2).coerceAtLeast(0)
        val y = ((scaledH - targetH) / 3).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(
            resized,
            x,
            y,
            min(targetW, resized.width - x),
            min(targetH, resized.height - y)
        )
        if (resized !== src && resized !== cropped) resized.recycle()
        return cropped
    }
}

/**
 * Renders crisp 720x720 pixel-accurate Spotify Playlist Covers:
 * - Spotify Lower-Bar Mix (Artist/Mood/Genre Mixes: crisp photo + solid pastel bottom label bar + side strip)
 * - Spotify Daily Mix 01 / 02 / 03 (Neon badge + bold number block)
 * - Spotify Discover Weekly (Vibrant mosaic blocks + stacked bold white typography)
 * - Spotify Release Radar (Crisp photo + angled blue Release / Radar ribbons)
 * - Spotify Niche Mix (Bold diagonal geometric shapes on deep color + white title)
 */
object SpotifyCoverRenderer {

    private const val SIZE = 720

    fun renderCover(
        playlistName: String,
        artistSourceBitmap: Bitmap?,
        style: SpotifyCoverStyle,
        accentColorHex: Long,
        sticker: String = ""
    ): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val accentColor = (0xFF000000L or (accentColorHex and 0x00FFFFFFL)).toInt()
        val darkerAccent = shiftBrightness(accentColor, 0.42f)
        val lighterAccent = shiftBrightness(accentColor, 1.38f)

        val lowerName = playlistName.lowercase()

        // Exact iconic Spotify layouts for Daily Mix / Discover Weekly / Release Radar
        if (style == SpotifyCoverStyle.SPOTIFY_CLEAN) {
            when {
                lowerName.contains("discover weekly") -> {
                    drawDiscoverWeeklyCover(canvas)
                    drawCornerSonifyMark(canvas, Color.WHITE)
                    return out
                }
                lowerName.contains("release radar") -> {
                    drawReleaseRadarCover(canvas, artistSourceBitmap)
                    drawCornerSonifyMark(canvas, Color.WHITE)
                    return out
                }
                lowerName.startsWith("daily mix") -> {
                    val numMatch = Regex("\\d+").find(playlistName)?.value?.toIntOrNull() ?: 1
                    val badgeNum = "%02d".format(numMatch)
                    val neonColor = when (numMatch) {
                        1 -> Color.rgb(40, 224, 212)   // Cyan
                        2 -> Color.rgb(244, 228, 52)   // Yellow
                        3 -> Color.rgb(255, 82, 82)    // Coral Red
                        else -> Color.rgb(255, 102, 178)
                    }
                    drawDailyMixCover(canvas, artistSourceBitmap, badgeNum, neonColor)
                    drawCornerSonifyMark(canvas, neonColor)
                    return out
                }
            }
        }

        val needsCutout = style == SpotifyCoverStyle.CUTOUT_MIX ||
            style == SpotifyCoverStyle.DUOTONE_POP ||
            style == SpotifyCoverStyle.EDITORIAL_HALO

        val cutout = if (artistSourceBitmap != null && needsCutout) {
            runCatching { ArtistCutoutProcessor.extractArtistCutout(artistSourceBitmap) }.getOrNull()
        } else null

        var cornerTint = accentColor

        when (style) {
            SpotifyCoverStyle.SPOTIFY_CLEAN -> {
                val pastelBar = makeSpotifyMixPastel(accentColor)
                cornerTint = pastelBar
                drawSpotifyCleanCover(canvas, playlistName, artistSourceBitmap, pastelBar, darkerAccent, sticker)
            }
            SpotifyCoverStyle.CUTOUT_MIX -> {
                drawCutoutMixCover(canvas, playlistName, cutout, accentColor, darkerAccent, lighterAccent, sticker)
            }
            SpotifyCoverStyle.DIAGONAL_STRIPES -> {
                cornerTint = Color.WHITE
                drawDiagonalStripesCover(canvas, playlistName, accentColor, darkerAccent, lighterAccent, sticker)
            }
            SpotifyCoverStyle.DUOTONE_POP -> {
                drawDuotonePopCover(canvas, playlistName, cutout, accentColor, darkerAccent, lighterAccent, sticker)
            }
            SpotifyCoverStyle.EDITORIAL_HALO -> {
                drawEditorialHaloCover(canvas, playlistName, cutout, accentColor, darkerAccent, lighterAccent, sticker)
            }
            SpotifyCoverStyle.CLEAN_PHOTO -> {
                cornerTint = Color.WHITE
                drawCleanFullPhotoCover(canvas, playlistName, artistSourceBitmap, accentColor, darkerAccent, sticker)
            }
            SpotifyCoverStyle.VINYL_CLASSIC -> {
                cornerTint = Color.WHITE
                drawVinylClassicCover(canvas, playlistName, artistSourceBitmap, accentColor, darkerAccent)
            }
            SpotifyCoverStyle.AURORA_GLOW -> {
                cornerTint = Color.WHITE
                drawAuroraGlowCover(canvas, playlistName, artistSourceBitmap, accentColor, darkerAccent, lighterAccent)
            }
            SpotifyCoverStyle.NEON_POSTER -> {
                cornerTint = lighterAccent
                drawNeonPosterCover(canvas, playlistName, artistSourceBitmap, accentColor, darkerAccent, lighterAccent)
            }
            SpotifyCoverStyle.MINIMAL_TYPE, SpotifyCoverStyle.AI_API -> {
                cornerTint = Color.WHITE
                drawMinimalTypeCover(canvas, playlistName, accentColor, darkerAccent, lighterAccent, sticker)
            }
        }

        if (style != SpotifyCoverStyle.CLEAN_PHOTO) drawCornerSonifyMark(canvas, cornerTint)

        cutout?.recycle()
        return out
    }

    /**
     * Exact Spotify Artist/Mood/Genre Mix Cover (matches screenshots 10189, 10191, 10196):
     * Full crisp unchewed photo + subtle top/bottom depth + solid pastel/vibrant label bar near the bottom
     * with bold dark text + separated matching side vertical strip + thin matching bottom border.
     */
    private fun drawSpotifyCleanCover(
        canvas: Canvas,
        title: String,
        sourceBitmap: Bitmap?,
        barColor: Int,
        dark: Int,
        sticker: String
    ) {
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, SIZE, SIZE)
            canvas.drawBitmap(cropped, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), barColor, dark, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)
            if (sticker.isNotBlank()) drawCenterSticker(canvas, sticker)
        }

        // Subtle top vignette for the corner emblem + bottom contrast depth
        val topVig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE * 0.25f, Color.argb(110, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE * 0.25f, topVig)

        val bottomVig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, SIZE * 0.66f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(170, 0, 0, 0), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, SIZE * 0.66f, SIZE.toFloat(), SIZE.toFloat(), bottomVig)

        // Exact Spotify Mix lower bar geometry: [Side strip] [gap] [Main label bar]
        val barTop = SIZE * 0.775f
        val barBottom = SIZE * 0.905f
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
        val isHeb = title.any { it in '\u0590'..'\u05FF' }
        val textColor = if (isLightColor(barColor)) Color.rgb(16, 16, 16) else Color.WHITE

        if (isHeb) {
            // RTL layout: matching vertical strip on the right edge, main bar extending left
            canvas.drawRect(SIZE - 30f, barTop, SIZE.toFloat(), barBottom, barPaint)
            val mainLeft = 46f
            val mainRight = SIZE - 52f
            canvas.drawRect(mainLeft, barTop, mainRight, barBottom, barPaint)
            drawBannerText(
                canvas = canvas,
                text = title,
                left = mainLeft + 22f,
                right = mainRight - 22f,
                centerY = (barTop + barBottom) / 2f,
                textColor = textColor,
                maxSpPx = 56f,
                alignRight = true
            )
        } else {
            // LTR layout: matching vertical strip on the left edge, main bar extending right
            canvas.drawRect(0f, barTop, 30f, barBottom, barPaint)
            val mainLeft = 52f
            val mainRight = SIZE - 46f
            canvas.drawRect(mainLeft, barTop, mainRight, barBottom, barPaint)
            drawBannerText(
                canvas = canvas,
                text = title,
                left = mainLeft + 22f,
                right = mainRight - 22f,
                centerY = (barTop + barBottom) / 2f,
                textColor = textColor,
                maxSpPx = 56f,
                alignRight = false
            )
        }

        // Signature thin matching bottom trim line
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), barPaint)
    }

    private fun drawDailyMixCover(
        canvas: Canvas,
        sourceBitmap: Bitmap?,
        badgeNumber: String,
        neonColor: Int
    ) {
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, SIZE, SIZE)
            canvas.drawBitmap(cropped, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            canvas.drawColor(Color.rgb(24, 24, 28))
        }

        val bottomVig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, SIZE * 0.56f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(195, 0, 0, 0), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, SIZE * 0.56f, SIZE.toFloat(), SIZE.toFloat(), bottomVig)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = neonColor }

        // Left "Daily Mix" neon rectangle
        val leftRect = RectF(34f, SIZE * 0.785f, SIZE * 0.52f, SIZE * 0.905f)
        canvas.drawRect(leftRect, badgePaint)
        val dmTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val dmFm = dmTextPaint.fontMetrics
        canvas.drawText("Daily Mix", leftRect.centerX(), leftRect.centerY() - (dmFm.ascent + dmFm.descent) / 2f, dmTextPaint)

        // Right big "01" / "02" / "03" neon square block
        val rightRect = RectF(SIZE * 0.70f, SIZE * 0.745f, SIZE - 34f, SIZE * 0.905f)
        canvas.drawRect(rightRect, badgePaint)
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 86f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val numFm = numPaint.fontMetrics
        canvas.drawText(badgeNumber, rightRect.centerX(), rightRect.centerY() - (numFm.ascent + numFm.descent) / 2f, numPaint)

        // Thin matching bottom neon trim
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), badgePaint)
    }

    private fun drawDiscoverWeeklyCover(canvas: Canvas) {
        val f = SIZE.toFloat()
        canvas.drawColor(Color.rgb(26, 16, 43))

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(139, 61, 255)
        canvas.drawRect(0f, 0f, f * 0.46f, f * 0.50f, p)
        p.color = Color.rgb(255, 59, 107)
        canvas.drawRect(f * 0.46f, 0f, f, f * 0.38f, p)
        p.color = Color.rgb(255, 106, 61)
        canvas.drawRect(f * 0.52f, f * 0.34f, f, f * 0.70f, p)
        p.color = Color.rgb(233, 30, 99)
        canvas.drawRect(0f, f * 0.48f, f * 0.42f, f, p)
        p.color = Color.rgb(92, 36, 255)
        canvas.drawRect(f * 0.38f, f * 0.66f, f, f, p)

        // Dark diagonal contrast band
        val band = Path().apply {
            moveTo(0f, f * 0.18f)
            lineTo(f, f * 0.28f)
            lineTo(f, f * 0.82f)
            lineTo(0f, f * 0.72f)
            close()
        }
        canvas.drawPath(band, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(208, 18, 11, 31) })

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 116f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = -0.04f
        }
        canvas.drawText("DISCOVER", f * 0.5f, f * 0.48f, tp)
        tp.textSize = 122f
        canvas.drawText("WEEKLY", f * 0.5f, f * 0.64f, tp)
    }

    private fun drawReleaseRadarCover(canvas: Canvas, sourceBitmap: Bitmap?) {
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, SIZE, SIZE)
            canvas.drawBitmap(cropped, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            canvas.drawColor(Color.rgb(20, 26, 48))
        }

        val bottomVig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, SIZE * 0.54f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(205, 0, 0, 0), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, SIZE * 0.54f, SIZE.toFloat(), SIZE.toFloat(), bottomVig)

        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(25, 66, 216) }

        val r1 = RectF(36f, SIZE * 0.70f, SIZE * 0.48f, SIZE * 0.785f)
        canvas.drawRect(r1, bluePaint)
        val t1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 48f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
            textAlign = Paint.Align.CENTER
        }
        val fm1 = t1.fontMetrics
        canvas.drawText("Release", r1.centerX(), r1.centerY() - (fm1.ascent + fm1.descent) / 2f, t1)

        val r2 = RectF(SIZE * 0.28f, SIZE * 0.795f, SIZE - 36f, SIZE * 0.92f)
        canvas.drawRect(r2, bluePaint)
        val t2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 88f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
            textAlign = Paint.Align.CENTER
        }
        val fm2 = t2.fontMetrics
        canvas.drawText("Radar", r2.centerX(), r2.centerY() - (fm2.ascent + fm2.descent) / 2f, t2)
    }

    private fun drawCutoutMixCover(
        canvas: Canvas,
        title: String,
        cutout: Bitmap?,
        accent: Int,
        dark: Int,
        light: Int,
        sticker: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), light, dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)

        val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
        }
        canvas.drawCircle(SIZE * 0.84f, SIZE * 0.20f, SIZE * 0.30f, decoPaint)
        decoPaint.color = Color.argb(56, 0, 0, 0)
        canvas.drawCircle(SIZE * 0.14f, SIZE * 0.72f, SIZE * 0.28f, decoPaint)

        if (cutout != null) {
            drawCutoutWithDropShadow(canvas, cutout, RectF(SIZE * 0.05f, SIZE * 0.06f, SIZE * 0.95f, SIZE * 0.90f))
        } else if (sticker.isNotBlank()) {
            drawCenterSticker(canvas, sticker)
        }

        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, SIZE * 0.56f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(215, 10, 10, 10), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, SIZE * 0.56f, SIZE.toFloat(), SIZE.toFloat(), scrim)

        val stripBg = Color.argb(242, Color.red(light), Color.green(light), Color.blue(light))
        val textOnStrip = if (isLightColor(stripBg)) Color.rgb(18, 18, 18) else Color.WHITE
        val barRect = RectF(SIZE * 0.05f, SIZE * 0.73f, SIZE * 0.95f, SIZE * 0.895f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stripBg }
        canvas.drawRoundRect(barRect, 14f, 14f, barPaint)

        val accentEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dark }
        val isHeb = title.any { it in '\u0590'..'\u05FF' }
        if (isHeb) {
            canvas.drawRoundRect(RectF(barRect.right - 22f, barRect.top, barRect.right, barRect.bottom), 8f, 8f, accentEdge)
        } else {
            canvas.drawRoundRect(RectF(barRect.left, barRect.top, barRect.left + 22f, barRect.bottom), 8f, 8f, accentEdge)
        }

        drawBannerText(
            canvas = canvas,
            text = title,
            left = barRect.left + (if (isHeb) 24f else 36f),
            right = barRect.right - (if (isHeb) 36f else 24f),
            centerY = barRect.centerY(),
            textColor = textOnStrip,
            maxSpPx = 54f,
            alignRight = isHeb
        )

        val bottomRule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), bottomRule)
    }

    /**
     * Exact Spotify "Your Niche Mixes" Bold Geometric Cover (matches 2000s Pop Mix & Soft Indie Mix in 10191.jpg)
     */
    private fun drawDiagonalStripesCover(
        canvas: Canvas,
        title: String,
        accent: Int,
        dark: Int,
        light: Int,
        sticker: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dark }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)

        val geoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = SIZE * 0.092f
        }
        val f = SIZE.toFloat()
        canvas.save()
        canvas.rotate(45f, f * 0.78f, f * 0.22f)
        canvas.drawRect(f * 0.42f, -f * 0.14f, f * 0.76f, f * 0.20f, geoPaint)
        canvas.drawRect(f * 0.86f, -f * 0.08f, f * 1.14f, f * 0.20f, geoPaint)
        canvas.drawRect(f * 0.56f, f * 0.28f, f * 0.86f, f * 0.58f, geoPaint)
        geoPaint.strokeWidth = SIZE * 0.068f
        canvas.drawLine(f * 0.18f, -f * 0.12f, f * 0.38f, f * 0.08f, geoPaint)
        canvas.drawLine(f * 0.26f, f * 0.02f, f * 0.46f, f * 0.22f, geoPaint)
        canvas.restore()

        if (sticker.isNotBlank()) drawCenterSticker(canvas, sticker, alpha = 210)

        val isHeb = title.any { it in '\u0590'..'\u05FF' }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = light }
        val pillX = if (isHeb) SIZE - 44f else 28f
        canvas.drawRoundRect(RectF(pillX, SIZE * 0.77f, pillX + 16f, SIZE * 0.895f), 6f, 6f, pillPaint)

        drawBannerText(
            canvas = canvas,
            text = title,
            left = if (isHeb) 36f else 62f,
            right = if (isHeb) SIZE - 62f else SIZE - 36f,
            centerY = SIZE * 0.835f,
            textColor = Color.WHITE,
            maxSpPx = 56f,
            alignRight = isHeb
        )

        val bottomRule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), bottomRule)
    }

    private fun drawDuotonePopCover(
        canvas: Canvas,
        title: String,
        cutout: Bitmap?,
        accent: Int,
        dark: Int,
        light: Int,
        sticker: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(SIZE * 0.5f, SIZE * 0.42f, SIZE * 0.72f, light, dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(48, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 22f
        }
        canvas.drawCircle(SIZE * 0.5f, SIZE * 0.44f, SIZE * 0.34f, ringPaint)

        if (cutout != null) {
            val duoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val cm = ColorMatrix().apply { setSaturation(0.14f) }
                colorFilter = ColorMatrixColorFilter(cm)
            }
            val dst = RectF(SIZE * 0.06f, SIZE * 0.07f, SIZE * 0.94f, SIZE * 0.91f)
            drawCutoutWithDropShadow(canvas, cutout, dst, paintOverride = duoPaint)
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = PorterDuffColorFilter(Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent)), PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawBitmap(cutout, null, dst, tintPaint)
        } else if (sticker.isNotBlank()) {
            drawCenterSticker(canvas, sticker)
        }

        val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, SIZE * 0.60f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(232, 8, 8, 8), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, SIZE * 0.60f, SIZE.toFloat(), SIZE.toFloat(), scrim)

        drawBannerText(
            canvas = canvas,
            text = title,
            left = 40f,
            right = SIZE - 40f,
            centerY = SIZE * 0.83f,
            textColor = Color.WHITE,
            maxSpPx = 58f
        )
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), Paint().apply { color = light })
    }

    private fun drawEditorialHaloCover(
        canvas: Canvas,
        title: String,
        cutout: Bitmap?,
        accent: Int,
        dark: Int,
        light: Int,
        sticker: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), Color.rgb(22, 22, 26), dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)

        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(SIZE * 0.5f, SIZE * 0.44f, SIZE * 0.36f, light, accent, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(SIZE * 0.5f, SIZE * 0.44f, SIZE * 0.31f, haloPaint)

        if (cutout != null) {
            drawCutoutWithDropShadow(canvas, cutout, RectF(SIZE * 0.08f, SIZE * 0.08f, SIZE * 0.92f, SIZE * 0.90f))
        } else if (sticker.isNotBlank()) {
            drawCenterSticker(canvas, sticker)
        }

        val pillRect = RectF(SIZE * 0.06f, SIZE * 0.74f, SIZE * 0.94f, SIZE * 0.91f)
        val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 14, 14, 16) }
        canvas.drawRoundRect(pillRect, 20f, 20f, glassPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, Color.red(light), Color.green(light), Color.blue(light))
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(pillRect, 20f, 20f, borderPaint)

        drawBannerText(
            canvas = canvas,
            text = title,
            left = pillRect.left + 26f,
            right = pillRect.right - 26f,
            centerY = pillRect.centerY(),
            textColor = Color.WHITE,
            maxSpPx = 54f
        )
    }

    private fun drawMinimalTypeCover(
        canvas: Canvas,
        title: String,
        accent: Int,
        dark: Int,
        light: Int,
        sticker: String
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), accent, dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bgPaint)

        val wave = Path().apply {
            moveTo(0f, SIZE * 0.65f)
            cubicTo(SIZE * 0.30f, SIZE * 0.48f, SIZE * 0.68f, SIZE * 0.82f, SIZE.toFloat(), SIZE * 0.56f)
            lineTo(SIZE.toFloat(), SIZE.toFloat())
            lineTo(0f, SIZE.toFloat())
            close()
        }
        canvas.drawPath(wave, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(64, 0, 0, 0) })

        if (sticker.isNotBlank()) {
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 110f
                textAlign = Paint.Align.CENTER
                color = Color.WHITE
            }
            canvas.drawText(sticker, SIZE * 0.5f, SIZE * 0.36f, sp)
        }

        drawBannerText(
            canvas = canvas,
            text = title,
            left = 48f,
            right = SIZE - 48f,
            centerY = if (sticker.isNotBlank()) SIZE * 0.64f else SIZE * 0.52f,
            textColor = Color.WHITE,
            maxSpPx = 72f,
            centered = true
        )
        canvas.drawRect(0f, SIZE - 16f, SIZE.toFloat(), SIZE.toFloat(), Paint().apply { color = light })
    }

    private fun drawCleanFullPhotoCover(
        canvas: Canvas,
        title: String,
        sourceBitmap: Bitmap?,
        accent: Int,
        dark: Int,
        sticker: String
    ) {
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, SIZE, SIZE)
            canvas.drawBitmap(cropped, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), accent, dark, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bg)
        }
        val cleanTitle = title.trim()
        if (cleanTitle.isNotBlank()) {
            val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, SIZE * 0.64f, 0f, SIZE.toFloat(), Color.TRANSPARENT, Color.argb(190, 0, 0, 0), Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, SIZE * 0.64f, SIZE.toFloat(), SIZE.toFloat(), scrim)
            drawBannerText(canvas, cleanTitle, 44f, SIZE - 44f, SIZE * 0.875f, Color.WHITE, 56f, centered = true)
        }
        if (sticker.isNotBlank()) drawCenterSticker(canvas, sticker, alpha = 230)
    }

    private fun drawVinylClassicCover(
        canvas: Canvas,
        title: String,
        sourceBitmap: Bitmap?,
        accent: Int,
        dark: Int
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), dark, Color.rgb(12, 12, 16), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bg)

        val vx = SIZE * 0.69f
        val vy = SIZE * 0.46f
        val vr = SIZE * 0.30f
        canvas.drawCircle(vx, vy, vr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(18, 18, 22) })
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(30, 255, 255, 255); style = Paint.Style.STROKE; strokeWidth = 3f }
        for (f in listOf(0.88f, 0.75f, 0.62f, 0.50f)) canvas.drawCircle(vx, vy, vr * f, gp)
        canvas.drawCircle(vx, vy, vr * 0.32f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        canvas.drawCircle(vx, vy, vr * 0.06f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })

        val sleeve = RectF(SIZE * 0.07f, SIZE * 0.13f, SIZE * 0.71f, SIZE * 0.77f)
        canvas.drawRoundRect(RectF(sleeve.left + 10f, sleeve.top + 14f, sleeve.right + 10f, sleeve.bottom + 14f), 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 0, 0, 0) })
        val save = canvas.save()
        val clip = Path().apply { addRoundRect(sleeve, 20f, 20f, Path.Direction.CW) }
        canvas.clipPath(clip)
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, sleeve.width().toInt(), sleeve.height().toInt())
            canvas.drawBitmap(cropped, sleeve.left, sleeve.top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            canvas.drawRect(sleeve, Paint().apply { color = accent })
        }
        canvas.restoreToCount(save)
        drawBannerText(canvas, title, 40f, SIZE - 40f, SIZE * 0.885f, Color.WHITE, 54f, centered = true)
    }

    private fun drawAuroraGlowCover(
        canvas: Canvas,
        title: String,
        sourceBitmap: Bitmap?,
        accent: Int,
        dark: Int,
        light: Int
    ) {
        canvas.drawColor(Color.rgb(10, 11, 20))
        val orbs = listOf(
            Triple(0.20f, 0.22f, accent),
            Triple(0.82f, 0.28f, light),
            Triple(0.50f, 0.78f, dark)
        )
        orbs.forEach { (ox, oy, c) ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(SIZE * ox, SIZE * oy, SIZE * 0.62f, Color.argb(190, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            canvas.drawCircle(SIZE * ox, SIZE * oy, SIZE * 0.62f, p)
        }
        val card = RectF(SIZE * 0.16f, SIZE * 0.12f, SIZE * 0.84f, SIZE * 0.72f)
        canvas.drawRoundRect(RectF(card.left - 12f, card.top - 12f, card.right + 12f, card.bottom + 12f), 46f, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(56, 255, 255, 255) })
        val save = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(card, 38f, 38f, Path.Direction.CW) })
        if (sourceBitmap != null) {
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, card.width().toInt(), card.height().toInt())
            canvas.drawBitmap(cropped, card.left, card.top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
        } else {
            canvas.drawRect(card, Paint().apply { color = accent })
        }
        canvas.restoreToCount(save)
        drawBannerText(canvas, title, 40f, SIZE - 40f, SIZE * 0.86f, Color.WHITE, 56f, centered = true)
    }

    private fun drawNeonPosterCover(
        canvas: Canvas,
        title: String,
        sourceBitmap: Bitmap?,
        accent: Int,
        dark: Int,
        light: Int
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), Color.rgb(9, 10, 18), dark, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bg)
        val inner = RectF(SIZE * 0.12f, SIZE * 0.12f, SIZE * 0.88f, SIZE * 0.74f)
        for ((sw, a) in listOf(26f to 45, 16f to 95, 8f to 235)) {
            val np = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(inner.left, inner.top, inner.right, inner.bottom, accent, light, Shader.TileMode.CLAMP)
                style = Paint.Style.STROKE
                strokeWidth = sw
                alpha = a
            }
            canvas.drawRoundRect(inner, 32f, 32f, np)
        }
        if (sourceBitmap != null) {
            val save = canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(inner, 28f, 28f, Path.Direction.CW) })
            val cropped = ArtistCutoutProcessor.scaleCenterCrop(sourceBitmap, inner.width().toInt(), inner.height().toInt())
            canvas.drawBitmap(cropped, inner.left, inner.top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (cropped !== sourceBitmap) cropped.recycle()
            canvas.restoreToCount(save)
        }
        drawBannerText(canvas, title, 40f, SIZE - 40f, SIZE * 0.865f, Color.WHITE, 56f, centered = true)
    }

    private fun drawCutoutWithDropShadow(
        canvas: Canvas,
        cutout: Bitmap,
        dst: RectF,
        paintOverride: Paint? = null
    ) {
        val shadowAlpha = cutout.extractAlpha()
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 0, 0, 0)
            maskFilter = BlurMaskFilter(18f, BlurMaskFilter.Blur.NORMAL)
        }
        val shadowRect = RectF(dst.left, dst.top + 12f, dst.right, dst.bottom + 12f)
        canvas.drawBitmap(shadowAlpha, null, shadowRect, shadowPaint)
        shadowAlpha.recycle()

        canvas.drawBitmap(cutout, null, dst, paintOverride ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawCenterSticker(canvas: Canvas, sticker: String, alpha: Int = 255) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 160f
            textAlign = Paint.Align.CENTER
            color = Color.argb(alpha, 255, 255, 255)
        }
        canvas.drawText(sticker, SIZE * 0.5f, SIZE * 0.48f, p)
    }

    private fun drawCornerSonifyMark(canvas: Canvas, circleTint: Int = Color.rgb(29, 185, 84)) {
        val cx = 48f
        val cy = 48f
        val r = 24f
        canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = circleTint })
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 16, 18)
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4.2f
            style = Paint.Style.STROKE
        }
        canvas.drawArc(RectF(cx - 13f, cy - 10f, cx + 13f, cy + 4f), 205f, 130f, false, barPaint)
        canvas.drawArc(RectF(cx - 10f, cy - 2f, cx + 10f, cy + 10f), 205f, 130f, false, barPaint)
        barPaint.strokeWidth = 3.4f
        canvas.drawArc(RectF(cx - 6f, cy + 5f, cx + 6f, cy + 15f), 205f, 130f, false, barPaint)
    }

    private fun drawBannerText(
        canvas: Canvas,
        text: String,
        left: Float,
        right: Float,
        centerY: Float,
        textColor: Int,
        maxSpPx: Float,
        centered: Boolean = false,
        alignRight: Boolean = false
    ) {
        val clean = text.trim().ifBlank { "OmniBeat Mix" }
        val maxW = (right - left).toInt().coerceAtLeast(100)
        var sizePx = maxSpPx
        var layout: StaticLayout
        val alignment = when {
            centered -> Layout.Alignment.ALIGN_CENTER
            alignRight -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }

        while (true) {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textColor
                textSize = sizePx
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            layout = StaticLayout.Builder.obtain(clean, 0, clean.length, tp, maxW)
                .setAlignment(alignment)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setIncludePad(false)
                .build()
            if (layout.getLineWidth(0) <= maxW || sizePx <= 28f) break
            sizePx -= 4f
        }

        val drawTop = centerY - layout.height / 2f
        canvas.save()
        canvas.translate(left, drawTop)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun makeSpotifyMixPastel(color: Int): Int {
        val r = (Color.red(color) * 0.45f + 255f * 0.55f).toInt().coerceIn(135, 245)
        val g = (Color.green(color) * 0.45f + 255f * 0.55f).toInt().coerceIn(135, 245)
        val b = (Color.blue(color) * 0.45f + 255f * 0.55f).toInt().coerceIn(135, 245)
        return Color.rgb(r, g, b)
    }

    private fun shiftBrightness(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun isLightColor(color: Int): Boolean {
        val luma = 0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)
        return luma > 145f
    }
}

/**
 * Generates real Playlist Cover Art via the user's configured AI API (Gemini / OpenAI / OpenRouter / Custom),
 * AND renders cached Spotify Mix / Cutout / Geometric Covers automatically across the app.
 */
object SpotifyCoverEngine {

    private val renderSemaphore = Semaphore(3)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun coversDir(context: Context): File =
        File(context.applicationContext.filesDir, "sonify_covers").apply { if (!exists()) mkdirs() }

    fun autoCoversDir(context: Context): File =
        File(context.applicationContext.cacheDir, "spotify_auto_covers").apply { if (!exists()) mkdirs() }

    fun coverFileFor(context: Context, playlistId: String): File {
        val safe = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(coversDir(context), "cover_$safe.png")
    }

    fun deleteSavedCover(context: Context, playlistId: String) {
        runCatching { coverFileFor(context, playlistId).delete() }
    }

    fun pickAutoStyleAndAccent(
        playlist: Playlist,
        styleMode: PlaylistCoverStyleMode = PlaylistCoverStyleMode.SPOTIFY_CLEAN
    ): Pair<SpotifyCoverStyle, Long> {
        val id = playlist.id.lowercase()
        val explicitAccent = playlist.customCoverBgHex
        val palette = listOf(
            0xFFE6C8F4L, 0xFFE5B887L, 0xFF9DB5D8L, 0xFFEF6C57L,
            0xFFC5B4E3L, 0xFFB8E2DCL, 0xFFF2D04EL, 0xFFF4B9C8L
        )
        val pickedAccent = explicitAccent ?: when {
            id == "offline_backup" || id == "virtual_offline" -> 0xFF007A5EL
            id == "on_repeat" -> 0xFFE8115BL
            id == "repeat_rewind" -> 0xFF2D46B9L
            id == "virtual_liked" -> 0xFF503750L
            id == "virtual_local" -> 0xFF1E3264L
            id.startsWith("home_daylist") -> 0xFFBC5900L
            id == "home_daily_1" -> 0xFF28E0D4L
            id == "home_daily_2" -> 0xFFF4E434L
            id == "home_daily_3" -> 0xFFFF5252L
            id == "home_discover" -> 0xFF8B3DFFL
            id == "home_radar" -> 0xFF1942D8L
            playlist.isBlend -> 0xFF9C27B0L
            else -> palette[abs((playlist.id + playlist.name).hashCode()) % palette.size]
        }

        if (id == "offline_backup" || id == "virtual_offline" || id == "virtual_local" || playlist.isBlend) {
            return SpotifyCoverStyle.DIAGONAL_STRIPES to pickedAccent
        }
        if (id == "virtual_liked") {
            return SpotifyCoverStyle.MINIMAL_TYPE to pickedAccent
        }

        if (styleMode != PlaylistCoverStyleMode.ARTIST_CUTOUT) {
            return SpotifyCoverStyle.SPOTIFY_CLEAN to pickedAccent
        }

        val cutoutStyles = listOf(
            SpotifyCoverStyle.CUTOUT_MIX,
            SpotifyCoverStyle.EDITORIAL_HALO,
            SpotifyCoverStyle.DIAGONAL_STRIPES
        )
        val style = cutoutStyles[abs((playlist.id + playlist.name).hashCode()) % cutoutStyles.size]
        return style to pickedAccent
    }

    suspend fun getOrRenderAutoCoverFile(
        context: Context,
        playlist: Playlist,
        settings: AppSettings? = null
    ): File? = withContext(Dispatchers.IO) {
        val styleMode = settings?.playlistCoverStyle ?: PlaylistCoverStyleMode.SPOTIFY_CLEAN
        val (style, accentHex) = pickAutoStyleAndAccent(playlist, styleMode)
        val sourceArtUrl = when {
            playlist.artistCoverUrl.isNotBlank() -> playlist.artistCoverUrl
            playlist.coverUrl.isNotBlank() -> playlist.coverUrl
            else -> playlist.tracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl.orEmpty()
        }
        val displayTitle = playlist.customCoverText.ifBlank { playlist.name }
        val legacyNet = NetworkUsageModeStore.isLegacyEnabled(context)
        val onWifi = isOnWifi(context)
        val dataSaver = settings?.dataSaver == true
        // In Smart Data-Saving mode, never silently burn cellular / data-saver bandwidth on background AI image generation!
        val useAiForAuto = settings != null &&
            settings.aiGenerateCoversApi &&
            settings.geminiApiKey.isNotBlank() &&
            !settings.offlineMode &&
            (legacyNet || (!dataSaver && onWifi)) &&
            (playlist.id.startsWith("ai_inf_") || !playlist.isRemote)

        val keyRaw = "v5|${playlist.id}|$displayTitle|${style.id}|${styleMode.name}|$accentHex|$sourceArtUrl|${playlist.customCoverSticker}|$useAiForAuto"
        val hash = shortMd5(keyRaw)
        val target = File(autoCoversDir(context), "auto_$hash.webp")
        val legacyPng = File(autoCoversDir(context), "auto_$hash.png")
        if (target.exists() && target.length() > 1024L) return@withContext target
        if (legacyPng.exists() && legacyPng.length() > 1024L) return@withContext legacyPng

        renderSemaphore.withPermit {
            if (target.exists() && target.length() > 1024L) return@withPermit target
            if (legacyPng.exists() && legacyPng.length() > 1024L) return@withPermit legacyPng

            runCatching {
                if (useAiForAuto && settings != null) {
                    val aiBmp = fetchAiBitmapForSettings(
                        playlistTitle = displayTitle,
                        description = playlist.description.ifBlank { playlist.aiSeedPrompt },
                        artistHint = playlist.tracks.firstOrNull()?.artist.orEmpty(),
                        settings = settings
                    )
                    if (aiBmp != null) {
                        val aiDim = if (legacyNet) 720 else 512
                        val sq = ArtistCutoutProcessor.scaleCenterCrop(aiBmp, aiDim, aiDim)
                        if (sq !== aiBmp) aiBmp.recycle()
                        writeCompressedCoverAtomic(target, sq)
                        sq.recycle()
                        return@withPermit target
                    }
                }

                val artistBmp = if (sourceArtUrl.isNotBlank() && style != SpotifyCoverStyle.DIAGONAL_STRIPES && style != SpotifyCoverStyle.MINIMAL_TYPE) {
                    val fetchPx = when {
                        legacyNet -> 720
                        dataSaver || !onWifi -> 320
                        else -> 440
                    }
                    loadBitmapFromUrl(context, sourceArtUrl, maxSizePx = fetchPx, preferCompactUrl = !legacyNet)
                } else null

                val rendered = SpotifyCoverRenderer.renderCover(
                    playlistName = displayTitle,
                    artistSourceBitmap = artistBmp,
                    style = style,
                    accentColorHex = accentHex,
                    sticker = playlist.customCoverSticker
                )
                writeCompressedCoverAtomic(target, rendered)
                rendered.recycle()
                trimAutoCoversCache(context)
                target
            }.getOrNull()
        }
    }

    private fun isOnWifi(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)

    private fun compactCoverUrl(url: String): String {
        var u = url
        if (u.contains("i.ytimg.com/vi/")) {
            u = u.replace("/maxresdefault.jpg", "/hqdefault.jpg")
                .replace("/sddefault.jpg", "/hqdefault.jpg")
        }
        if (u.contains("lh3.googleusercontent.com")) {
            u = u.replace(Regex("=w\\d+-h\\d+[^&?\\s]*"), "=w400-h400-l85-rj")
                .replace(Regex("=s\\d+[^&?\\s]*"), "=s400-rj")
        }
        return u
    }

    suspend fun loadBitmapFromUrl(
        context: Context,
        url: String,
        maxSizePx: Int = 512,
        preferCompactUrl: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (clean.isBlank()) return@withContext null
        runCatching {
            val dataObj: Any = when {
                clean.startsWith("/") -> File(clean)
                clean.startsWith("file://") || clean.startsWith("content://") -> Uri.parse(clean)
                preferCompactUrl -> compactCoverUrl(clean)
                else -> upgradeArtworkUrlGlobal(clean)
            }
            val req = ImageRequest.Builder(context.applicationContext)
                .data(dataObj)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .allowHardware(false)
                .size(maxSizePx)
                .build()
            ((context.applicationContext.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
    }

    suspend fun renderAndSaveSpotifyCover(
        context: Context,
        playlistId: String,
        playlistTitle: String,
        artistImageUrl: String,
        style: SpotifyCoverStyle,
        accentColorHex: Long,
        sticker: String = ""
    ): File? = withContext(Dispatchers.IO) {
        runCatching {
            val artistBmp = if (artistImageUrl.isNotBlank()) loadBitmapFromUrl(context, artistImageUrl) else null
            val rendered = SpotifyCoverRenderer.renderCover(
                playlistName = playlistTitle,
                artistSourceBitmap = artistBmp,
                style = style,
                accentColorHex = accentColorHex,
                sticker = sticker
            )
            saveBitmapPng(context, playlistId, rendered).also { rendered.recycle() }
        }.getOrNull()
    }

    suspend fun generateCoverViaAiApi(
        context: Context,
        playlistId: String,
        playlistTitle: String,
        description: String,
        artistHint: String,
        artistImageUrl: String,
        settings: AppSettings
    ): Pair<File?, String?> = withContext(Dispatchers.IO) {
        val apiKey = settings.geminiApiKey.trim()
        val isEn = settings.language == AppLanguage.ENGLISH
        if (apiKey.isBlank()) {
            return@withContext null to if (isEn) "Add your AI API key in Settings -> AI" else "הזן מפתח AI API בהגדרות ← בינה מלאכותית"
        }

        val rawBmp = fetchAiBitmapForSettings(playlistTitle, description, artistHint, settings)
        if (rawBmp != null) {
            val square = ArtistCutoutProcessor.scaleCenterCrop(rawBmp, 720, 720)
            if (square !== rawBmp) rawBmp.recycle()
            val saved = saveBitmapPng(context, playlistId, square)
            square.recycle()
            return@withContext saved to null
        }

        val palettePool = listOf(0xFFE6C8F4L, 0xFFE5B887L, 0xFF9DB5D8L, 0xFFEF6C57L, 0xFFB8E2DCL, 0xFFF2D04EL)
        val pickedAccent = palettePool[abs(playlistTitle.hashCode()) % palettePool.size]
        val renderedFile = renderAndSaveSpotifyCover(
            context = context,
            playlistId = playlistId,
            playlistTitle = playlistTitle,
            artistImageUrl = artistImageUrl,
            style = if (artistImageUrl.isNotBlank()) SpotifyCoverStyle.SPOTIFY_CLEAN else SpotifyCoverStyle.DIAGONAL_STRIPES,
            accentColorHex = pickedAccent
        )
        val note = if (isEn) {
            "Image model unavailable on this API tier — created Spotify Mix cover instead"
        } else {
            "מודל התמונות לא זמין במפתח זה — נוצרה עטיפת ספוטיפיי מיקס"
        }
        renderedFile to note
    }

    private fun fetchAiBitmapForSettings(
        playlistTitle: String,
        description: String,
        artistHint: String,
        settings: AppSettings
    ): Bitmap? {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isBlank()) return null

        val prompt = buildString {
            append("Modern square Spotify editorial playlist cover artwork for a music playlist titled '")
            append(playlistTitle.take(40))
            append("'. ")
            if (artistHint.isNotBlank()) append("Musical vibe inspired by $artistHint. ")
            if (description.isNotBlank()) append("Mood: ${description.take(120)}. ")
            append("Vibrant studio graphic design, clean composition, rich colors, high contrast, no watermarks, no messy small text.")
        }

        val provName = settings.aiProvider.name.uppercase()
        return when {
            provName.contains("GEMINI") -> fetchGeminiImageBitmap(apiKey, prompt, settings.aiImageModelId)
            provName.contains("OPENAI") -> fetchOpenAiImageBitmap(apiKey, "https://api.openai.com/v1/images/generations", prompt, settings.aiImageModelId.ifBlank { "gpt-image-1" })
            provName.contains("OPENROUTER") -> fetchOpenRouterImageBitmap(apiKey, prompt, settings.aiImageModelId)
            provName.contains("CUSTOM") -> {
                val base = settings.aiCustomEndpoint.trim().substringBefore("/chat/completions").trimEnd('/')
                if (base.isNotBlank()) fetchOpenAiImageBitmap(apiKey, "$base/images/generations", prompt, settings.aiImageModelId.ifBlank { "dall-e-3" })
                else null
            }
            else -> null
        }
    }

    private fun fetchGeminiImageBitmap(apiKey: String, prompt: String, customModel: String): Bitmap? {
        val flashModels = listOfNotNull(
            customModel.trim().takeIf { it.isNotBlank() && !it.contains("imagen", true) },
            "gemini-2.0-flash-exp-image-generation",
            "gemini-2.5-flash-image-preview"
        ).distinct()

        for (model in flashModels) {
            val bmp = runCatching {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                val body = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().apply { put("text", prompt) }))
                    }))
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                    })
                }
                val req = Request.Builder()
                    .url(url)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = JSONObject(resp.body?.string() ?: return@use null)
                    val parts = root.optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts") ?: return@use null
                    for (i in 0 until parts.length()) {
                        val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
                            ?: parts.optJSONObject(i)?.optJSONObject("inline_data")
                        val b64 = inline?.optString("data").orEmpty()
                        if (b64.length > 200) {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            return@use BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }
                    }
                    null
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }

        val imagenModel = customModel.trim().takeIf { it.contains("imagen", true) } ?: "imagen-3.0-generate-002"
        return runCatching {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$imagenModel:predict?key=$apiKey"
            val body = JSONObject().apply {
                put("instances", JSONArray().put(JSONObject().apply { put("prompt", prompt) }))
                put("parameters", JSONObject().apply { put("sampleCount", 1); put("aspectRatio", "1:1") })
            }
            val req = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string() ?: return@use null)
                val b64 = root.optJSONArray("predictions")?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
                if (b64.length > 200) {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } else null
            }
        }.getOrNull()
    }

    private fun fetchOpenAiImageBitmap(apiKey: String, endpoint: String, prompt: String, model: String): Bitmap? {
        val candidates = listOf(model, "dall-e-3").distinct()
        for (m in candidates) {
            val bmp = runCatching {
                val body = JSONObject().apply {
                    put("model", m)
                    put("prompt", prompt)
                    put("n", 1)
                    put("size", "1024x1024")
                }
                val req = Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $apiKey")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val item = JSONObject(resp.body?.string() ?: return@use null)
                        .optJSONArray("data")?.optJSONObject(0) ?: return@use null
                    val b64 = item.optString("b64_json")
                    if (b64.length > 200) {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        return@use BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    val imgUrl = item.optString("url")
                    if (imgUrl.startsWith("http")) downloadRawBitmap(imgUrl) else null
                }
            }.getOrNull()
            if (bmp != null) return bmp
        }
        return null
    }

    private fun fetchOpenRouterImageBitmap(apiKey: String, prompt: String, customModel: String): Bitmap? {
        val model = customModel.trim().ifBlank { "google/gemini-2.5-flash-image-preview" }
        return runCatching {
            val body = JSONObject().apply {
                put("model", model)
                put("modalities", JSONArray().put("image").put("text"))
                put("messages", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }))
            }
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val msg = JSONObject(resp.body?.string() ?: return@use null)
                    .optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return@use null
                val imgUrl = msg.optJSONArray("images")?.optJSONObject(0)
                    ?.optJSONObject("image_url")?.optString("url").orEmpty()
                when {
                    imgUrl.startsWith("data:image", true) -> {
                        val b64 = imgUrl.substringAfter("base64,", "")
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    imgUrl.startsWith("http") -> downloadRawBitmap(imgUrl)
                    else -> null
                }
            }
        }.getOrNull()
    }

    private fun downloadRawBitmap(url: String): Bitmap? = runCatching {
        httpClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val bytes = r.body?.bytes() ?: return@use null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()

    private fun saveBitmapPng(context: Context, playlistId: String, bitmap: Bitmap): File {
        val target = coverFileFor(context, playlistId)
        writePngAtomic(target, bitmap)
        return target
    }

    private fun writeCompressedCoverAtomic(target: File, bitmap: Bitmap) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        FileOutputStream(tmp).use { fos ->
            bitmap.compress(fmt, 84, fos)
            fos.flush()
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun writePngAtomic(target: File, bitmap: Bitmap) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, fos)
            fos.flush()
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun trimAutoCoversCache(context: Context) {
        runCatching {
            val files = autoCoversDir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
            if (files.size > 140) files.drop(140).forEach { it.delete() }
        }
    }

    private fun shortMd5(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
