@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class ProCoverStyle(val labelHe: String, val labelEn: String) {
    ARTIST_CUTOUT_STUDIO("חיתוך אמן (100%)", "Artist Cutout Studio"),
    SPOTIFY_RADIO_3_CIRCLES("רדיו 3 עיגולים", "Spotify 3-Circle Radio"),
    SPOTIFY_CLEAN_BAR("פס ספוטיפיי נקי", "Spotify Clean Bar"),
    VINYL_RECORD_SLEEVE("עטיפת ויניל", "Vinyl Record Sleeve"),
    DUOTONE_MAGAZINE("דו-טון מגזין", "Duotone Magazine"),
    NEON_CYBER_FRAME("מסגרת ניאון", "Neon Glow Frame"),
    POLAROID_GALLERY("פולארויד", "Polaroid Gallery"),
    FOUR_TILE_MOSAIC("קולאז' 4 תמונות", "4-Tile Mosaic"),
    MINIMAL_SWISS_GRID("מינימליסטי", "Swiss Minimal Grid"),
    BLUR_GLASS_CARD("זכוכית מטושטשת", "Frosted Blur Glass"),
    WAVEFORM_AUDIO_ART("גלי קול אולפן", "Studio Waveform"),
    HALFTONE_POSTER("פוסטר הופעה", "Concert Poster");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class ProCoverPattern(val labelHe: String, val labelEn: String) {
    NONE("ללא", "None"),
    RADIAL_GLOW("הילה רכה", "Radial Glow"),
    DIAGONAL_STRIPES("פסים אלכסוניים", "Diagonal Stripes"),
    GEOMETRIC_GRID("רשת גיאומטרית", "Geometric Grid"),
    HALFTONE_DOTS("נקודות פוסטר", "Halftone Dots"),
    SOUND_WAVES("קשתות סאונד", "Sound Arcs");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class ProCoverFontStyle(val labelHe: String, val labelEn: String) {
    BOLD_SANS("מודרני עבה", "Bold Sans"),
    SERIF_EDITORIAL("קלאסי מגזין", "Editorial Serif"),
    CONDENSED_TECH("הייטק חד", "Tech Condensed"),
    MONO_MINIMAL("מינימל מונו", "Minimal Mono");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class ProCoverTextPos(val labelHe: String, val labelEn: String) {
    BOTTOM("למטה", "Bottom"),
    CENTER("מרכז", "Center"),
    TOP("למעלה", "Top");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class ProCoverPalette(
    val nameHe: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val accentHex: Long
)

data class ProCoverRecipe(
    val style: ProCoverStyle = ProCoverStyle.ARTIST_CUTOUT_STUDIO,
    val titleText: String = "",
    val subtitleText: String = "",
    val badgeText: String = "",
    val primaryHex: Long = 0xFF1DB954,
    val secondaryHex: Long = 0xFF121826,
    val accentHex: Long = 0xFFFFFFFF,
    val pattern: ProCoverPattern = ProCoverPattern.RADIAL_GLOW,
    val fontStyle: ProCoverFontStyle = ProCoverFontStyle.BOLD_SANS,
    val textPos: ProCoverTextPos = ProCoverTextPos.BOTTOM,
    val textScale: Float = 1.0f,
    val selectedPhotoUrl: String = "",
    val brightness: Float = 0f,      // -0.35 .. +0.35
    val contrast: Float = 1.05f,     // 0.70 .. 1.45
    val vignette: Float = 0.35f,     // 0.0 .. 0.85
    val grain: Float = 0.12f,        // 0.0 .. 0.50
    val cutoutSensitivity: Float = 0.56f,
    val cutoutFeatherPx: Float = 1.8f,
    val cutoutRemoveHoles: Boolean = true,
    val cutoutDecontaminateHalo: Boolean = true,
    val showSonifyMark: Boolean = true
)

/**
 * Persistent storage for Pro Studio rendered PNG covers & editable recipes.
 */
object PlaylistProCoverStore {
    private const val PREF_NAME = "sonify_pro_covers_v1"
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun coverFile(context: Context, playlistId: String): File {
        val dir = File(context.filesDir, "pro_playlist_covers").apply { if (!exists()) mkdirs() }
        val safeId = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(dir, "$safeId.png")
    }

    fun hasSavedProCover(context: Context, playlistId: String): Boolean {
        val f = coverFile(context, playlistId)
        return f.exists() && f.length() > 1024L
    }

    fun saveRenderedCover(context: Context, playlistId: String, bitmap: Bitmap, recipe: ProCoverRecipe): File? {
        return runCatching {
            val f = coverFile(context, playlistId)
            FileOutputStream(f).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            saveRecipe(context, playlistId, recipe)
            _version.value = _version.value + 1
            f
        }.getOrNull()
    }

    fun deleteSavedProCover(context: Context, playlistId: String) {
        runCatching { coverFile(context, playlistId).delete() }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().remove("recipe_$playlistId").apply()
        _version.value = _version.value + 1
    }

    fun saveRecipe(context: Context, playlistId: String, r: ProCoverRecipe) {
        val json = JSONObject().apply {
            put("style", r.style.name)
            put("title", r.titleText)
            put("sub", r.subtitleText)
            put("badge", r.badgeText)
            put("pHex", r.primaryHex)
            put("sHex", r.secondaryHex)
            put("aHex", r.accentHex)
            put("pat", r.pattern.name)
            put("font", r.fontStyle.name)
            put("pos", r.textPos.name)
            put("tScale", r.textScale.toDouble())
            put("photo", r.selectedPhotoUrl)
            put("bri", r.brightness.toDouble())
            put("con", r.contrast.toDouble())
            put("vig", r.vignette.toDouble())
            put("grn", r.grain.toDouble())
            put("cSens", r.cutoutSensitivity.toDouble())
            put("cFth", r.cutoutFeatherPx.toDouble())
            put("cHol", r.cutoutRemoveHoles)
            put("cDec", r.cutoutDecontaminateHalo)
            put("mark", r.showSonifyMark)
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("recipe_$playlistId", json.toString()).apply()
    }

    fun loadRecipe(context: Context, playlist: Playlist): ProCoverRecipe {
        val raw = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString("recipe_${playlist.id}", null)
        if (raw.isNullOrBlank()) {
            return ProCoverRecipe(
                titleText = playlist.customCoverText.ifBlank { playlist.name },
                subtitleText = playlist.creator,
                primaryHex = playlist.customCoverBgHex ?: 0xFF1DB954,
                selectedPhotoUrl = playlist.coverUrl.ifBlank { playlist.tracks.firstOrNull()?.artworkUrl.orEmpty() }
            )
        }
        return runCatching {
            val j = JSONObject(raw)
            ProCoverRecipe(
                style = runCatching { ProCoverStyle.valueOf(j.optString("style")) }.getOrDefault(ProCoverStyle.ARTIST_CUTOUT_STUDIO),
                titleText = j.optString("title", playlist.name),
                subtitleText = j.optString("sub", ""),
                badgeText = j.optString("badge", ""),
                primaryHex = j.optLong("pHex", 0xFF1DB954),
                secondaryHex = j.optLong("sHex", 0xFF121826),
                accentHex = j.optLong("aHex", 0xFFFFFFFF),
                pattern = runCatching { ProCoverPattern.valueOf(j.optString("pat")) }.getOrDefault(ProCoverPattern.RADIAL_GLOW),
                fontStyle = runCatching { ProCoverFontStyle.valueOf(j.optString("font")) }.getOrDefault(ProCoverFontStyle.BOLD_SANS),
                textPos = runCatching { ProCoverTextPos.valueOf(j.optString("pos")) }.getOrDefault(ProCoverTextPos.BOTTOM),
                textScale = j.optDouble("tScale", 1.0).toFloat().coerceIn(0.75f, 1.35f),
                selectedPhotoUrl = j.optString("photo", playlist.coverUrl),
                brightness = j.optDouble("bri", 0.0).toFloat().coerceIn(-0.35f, 0.35f),
                contrast = j.optDouble("con", 1.05).toFloat().coerceIn(0.70f, 1.45f),
                vignette = j.optDouble("vig", 0.35).toFloat().coerceIn(0f, 0.85f),
                grain = j.optDouble("grn", 0.12).toFloat().coerceIn(0f, 0.50f),
                cutoutSensitivity = j.optDouble("cSens", 0.56).toFloat().coerceIn(0.20f, 0.90f),
                cutoutFeatherPx = j.optDouble("cFth", 1.8).toFloat().coerceIn(0.5f, 3.5f),
                cutoutRemoveHoles = j.optBoolean("cHol", true),
                cutoutDecontaminateHalo = j.optBoolean("cDec", true),
                showSonifyMark = j.optBoolean("mark", true)
            )
        }.getOrDefault(ProCoverRecipe(titleText = playlist.name))
    }
}

/**
 * High-Resolution (up to 1024x1024) Pro Cover Art Renderer supporting all 12 styles,
 * exact artist background removal via PrecisionArtistCutoutEngine, filters, patterns & typography.
 */
object ProCoverStudioRenderer {

    val curatedPalettes: List<ProCoverPalette> = listOf(
        ProCoverPalette("ספוטיפיי ירוק", 0xFF1DB954, 0xFF0E2B1C, 0xFFFFFFFF),
        ProCoverPalette("רדיו ורוד", 0xFFF7A8D4, 0xFFE886BE, 0xFF111111),
        ProCoverPalette("כחול רויאל", 0xFF2855F2, 0xFF111D5E, 0xFFFFFFFF),
        ProCoverPalette("סגול ארקיין", 0xFF8B3DFF, 0xFF1B0E38, 0xFFE6D4FF),
        ProCoverPalette("אדום אנרגיה", 0xFFE8115B, 0xFF2E0715, 0xFFFFFFFF),
        ProCoverPalette("כתום שקיעה", 0xFFFF6A3D, 0xFF38160B, 0xFFFFE5B8),
        ProCoverPalette("מנטה צלול", 0xFF64E6B8, 0xFF0D332B, 0xFF111111),
        ProCoverPalette("זהב יוקרתי", 0xFFE8B948, 0xFF241B08, 0xFF141108),
        ProCoverPalette("טורקיז סייבר", 0xFF00D4FF, 0xFF071E30, 0xFFFFFFFF),
        ProCoverPalette("אפרסק חם", 0xFFFFA585, 0xFF421C14, 0xFF181111),
        ProCoverPalette("יער עמוק", 0xFF0F7A5E, 0xFF071F1A, 0xFFB8FFE8),
        ProCoverPalette("כסף מונוכרום", 0xFFD9DEE8, 0xFF1C2029, 0xFF121418),
        ProCoverPalette("לילה כהה", 0xFF2B2F42, 0xFF0D0F17, 0xFF1DB954),
        ProCoverPalette("לילך פסטל", 0xFFC5A8F7, 0xFF3E296B, 0xFF140E21),
        ProCoverPalette("ליים גיימינג", 0xFFC6FF00, 0xFF172105, 0xFF101405),
        ProCoverPalette("יין בורדו", 0xFF9E1B3B, 0xFF1F060D, 0xFFFFCBD8)
    )

    suspend fun loadBitmapFromUrl(context: Context, url: String, sizePx: Int = 512): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        runCatching {
            val req = ImageRequest.Builder(context.applicationContext)
                .data(upgradeArtworkUrlGlobal(url))
                .allowHardware(false)
                .size(sizePx)
                .build()
            val drawable = (context.applicationContext.imageLoader.execute(req) as? SuccessResult)?.drawable
            (drawable as? BitmapDrawable)?.bitmap
        }.getOrNull()
    }

    suspend fun renderCoverBitmap(
        context: Context,
        recipe: ProCoverRecipe,
        photoBitmaps: List<Bitmap>,
        outputSize: Int = 720
    ): Bitmap = withContext(Dispatchers.Default) {
        val sz = outputSize.coerceIn(320, 1024)
        val out = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val primaryColor = recipe.primaryHex.toInt()
        val secondaryColor = recipe.secondaryHex.toInt()
        val accentColor = recipe.accentHex.toInt()
        val mainPhoto = photoBitmaps.firstOrNull()

        // Step 1: Draw Style-Specific Background & Imagery
        when (recipe.style) {
            ProCoverStyle.ARTIST_CUTOUT_STUDIO -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                if (mainPhoto != null) {
                    val tuning = CutoutTuning(
                        sensitivity = recipe.cutoutSensitivity,
                        edgeFeatherPx = recipe.cutoutFeatherPx,
                        removeInteriorHoles = recipe.cutoutRemoveHoles,
                        decontaminateHalo = recipe.cutoutDecontaminateHalo,
                        autoFramePortrait = true
                    )
                    val cutout = PrecisionArtistCutoutEngine.extractArtistCutout(
                        context = context,
                        sourceBitmap = mainPhoto,
                        sourceKey = recipe.selectedPhotoUrl.ifBlank { recipe.titleText },
                        tuning = tuning
                    )
                    // Subtle studio rim glow behind the extracted artist
                    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            sz * 0.5f, sz * 0.54f, sz * 0.48f,
                            withAlpha(accentColor, 115),
                            AndroidColor.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawCircle(sz * 0.5f, sz * 0.54f, sz * 0.48f, glowPaint)

                    val dst = RectF(sz * 0.04f, sz * 0.07f, sz * 0.96f, sz * 1.0f)
                    val bmpPaint = buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast)
                    canvas.drawBitmap(cutout, null, dst, bmpPaint)
                }
                drawBottomLegibilityScrim(canvas, sz, secondaryColor)
            }

            ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES -> {
                // Exact Spotify Radio style (as in screenshot 10787.jpg): soft pastel backdrop + 3 overlapping circular portraits
                drawGradientBg(canvas, sz, primaryColor, blendColor(primaryColor, secondaryColor, 0.25f))
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)

                val pLeft = photoBitmaps.getOrNull(1) ?: mainPhoto
                val pCenter = mainPhoto
                val pRight = photoBitmaps.getOrNull(2) ?: photoBitmaps.getOrNull(1) ?: mainPhoto
                val cy = sz * 0.46f
                val sideR = sz * 0.205f
                val centerR = sz * 0.255f
                val bmpPaint = buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast)

                pLeft?.let { drawCircularPhoto(canvas, it, sz * 0.16f, cy, sideR, bmpPaint, primaryColor, sz * 0.008f) }
                pRight?.let { drawCircularPhoto(canvas, it, sz * 0.84f, cy, sideR, bmpPaint, primaryColor, sz * 0.008f) }
                pCenter?.let { drawCircularPhoto(canvas, it, sz * 0.50f, cy, centerR, bmpPaint, primaryColor, sz * 0.014f) }

                // Top-end "רדיו" / custom badge pill
                val badge = recipe.badgeText.ifBlank { "רדיו" }
                val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = contrastInkFor(primaryColor)
                    textSize = sz * 0.052f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(badge, sz * 0.92f, sz * 0.105f, badgePaint)
            }

            ProCoverStyle.SPOTIFY_CLEAN_BAR -> {
                if (mainPhoto != null) {
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast))
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)
                drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)
                // Spotify Mix vertical side bar + bottom solid label ribbon + bottom color trim
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
                val barTop = sz * 0.76f
                val barBot = sz * 0.895f
                canvas.drawRect(0f, barTop, sz * 0.042f, barBot, barPaint)
                canvas.drawRect(sz * 0.068f, barTop, sz * 0.92f, barBot, barPaint)
                canvas.drawRect(0f, sz * 0.965f, sz.toFloat(), sz.toFloat(), barPaint)
            }

            ProCoverStyle.VINYL_RECORD_SLEEVE -> {
                drawGradientBg(canvas, sz, secondaryColor, AndroidColor.rgb(12, 12, 16))
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)

                // Realistic grooved vinyl peeking out on the right
                val vx = sz * 0.68f
                val vy = sz * 0.47f
                val vr = sz * 0.30f
                val vinylPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(18, 18, 22) }
                canvas.drawCircle(vx, vy, vr, vinylPaint)
                val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(AndroidColor.WHITE, 26)
                    style = Paint.Style.STROKE
                    strokeWidth = sz * 0.004f
                }
                for (f in listOf(0.88f, 0.76f, 0.64f, 0.52f)) canvas.drawCircle(vx, vy, vr * f, groovePaint)
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
                canvas.drawCircle(vx, vy, vr * 0.32f, labelPaint)
                canvas.drawCircle(vx, vy, vr * 0.06f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK })

                // Square album jacket on the left
                val sleeveRect = RectF(sz * 0.08f, sz * 0.14f, sz * 0.72f, sz * 0.78f)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 130) }
                canvas.drawRoundRect(RectF(sleeveRect.left + 10f, sleeveRect.top + 14f, sleeveRect.right + 10f, sleeveRect.bottom + 14f), sz * 0.03f, sz * 0.03f, shadowPaint)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, sleeveRect, sz * 0.03f, buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast))
                } else {
                    canvas.drawRoundRect(sleeveRect, sz * 0.03f, sz * 0.03f, labelPaint)
                }
            }

            ProCoverStyle.DUOTONE_MAGAZINE -> {
                if (mainPhoto != null) {
                    val duotonePaint = buildDuotonePaint(primaryColor, secondaryColor, recipe.contrast)
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), duotonePaint)
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                // Editorial corner frame lines
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(accentColor, 185)
                    style = Paint.Style.STROKE
                    strokeWidth = sz * 0.007f
                }
                canvas.drawRect(sz * 0.055f, sz * 0.055f, sz * 0.945f, sz * 0.945f, framePaint)
                drawBottomLegibilityScrim(canvas, sz, secondaryColor)
            }

            ProCoverStyle.NEON_CYBER_FRAME -> {
                drawGradientBg(canvas, sz, AndroidColor.rgb(9, 10, 18), secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)
                val inner = RectF(sz * 0.12f, sz * 0.12f, sz * 0.88f, sz * 0.74f)
                // Multi-pass neon outer bloom
                for (pass in listOf(0.036f to 42, 0.022f to 85, 0.011f to 220)) {
                    val np = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(inner.left, inner.top, inner.right, inner.bottom, primaryColor, accentColor, Shader.TileMode.CLAMP)
                        style = Paint.Style.STROKE
                        strokeWidth = sz * pass.first
                        alpha = pass.second
                    }
                    canvas.drawRoundRect(inner, sz * 0.045f, sz * 0.045f, np)
                }
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, inner, sz * 0.04f, buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast))
                }
            }

            ProCoverStyle.POLAROID_GALLERY -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)
                canvas.save()
                canvas.rotate(-5.5f, sz * 0.5f, sz * 0.46f)
                val cardRect = RectF(sz * 0.14f, sz * 0.09f, sz * 0.86f, sz * 0.84f)
                canvas.drawRoundRect(
                    RectF(cardRect.left + 12f, cardRect.top + 16f, cardRect.right + 12f, cardRect.bottom + 16f),
                    sz * 0.02f, sz * 0.02f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 100) }
                )
                canvas.drawRoundRect(cardRect, sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(248, 247, 242) })
                val photoRect = RectF(cardRect.left + sz * 0.045f, cardRect.top + sz * 0.045f, cardRect.right - sz * 0.045f, cardRect.bottom - sz * 0.16f)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, photoRect, sz * 0.01f, buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast))
                } else {
                    canvas.drawRect(photoRect, Paint().apply { color = secondaryColor })
                }
                canvas.restore()
            }

            ProCoverStyle.FOUR_TILE_MOSAIC -> {
                val half = sz / 2f
                val gap = sz * 0.014f
                drawGradientBg(canvas, sz, secondaryColor, AndroidColor.BLACK)
                val bmpPaint = buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast)
                val rects = listOf(
                    RectF(0f, 0f, half - gap / 2f, half - gap / 2f),
                    RectF(half + gap / 2f, 0f, sz.toFloat(), half - gap / 2f),
                    RectF(0f, half + gap / 2f, half - gap / 2f, sz.toFloat()),
                    RectF(half + gap / 2f, half + gap / 2f, sz.toFloat(), sz.toFloat())
                )
                rects.forEachIndexed { i, r ->
                    val b = photoBitmaps.getOrNull(i % photoBitmaps.size.coerceAtLeast(1))
                    if (b != null) drawCenterCropBitmap(canvas, b, r, bmpPaint)
                    else canvas.drawRect(r, Paint().apply { color = if (i % 2 == 0) primaryColor else secondaryColor })
                }
                drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)
            }

            ProCoverStyle.MINIMAL_SWISS_GRID -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                // Clean Swiss diagonal geometric accent blocks
                val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(accentColor, 46) }
                canvas.drawCircle(sz * 0.78f, sz * 0.26f, sz * 0.24f, shapePaint)
                canvas.drawRoundRect(RectF(sz * 0.08f, sz * 0.12f, sz * 0.42f, sz * 0.155f), sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor })
            }

            ProCoverStyle.BLUR_GLASS_CARD -> {
                if (mainPhoto != null) {
                    val blurred = fastBlurDownscale(mainPhoto, 26)
                    drawCenterCropBitmap(canvas, blurred, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    canvas.drawRect(0f, 0f, sz.toFloat(), sz.toFloat(), Paint().apply { color = withAlpha(secondaryColor, 115) })
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                val glassRect = RectF(sz * 0.15f, sz * 0.11f, sz * 0.85f, sz * 0.73f)
                canvas.drawRoundRect(
                    RectF(glassRect.left - sz * 0.025f, glassRect.top - sz * 0.025f, glassRect.right + sz * 0.025f, glassRect.bottom + sz * 0.025f),
                    sz * 0.06f, sz * 0.06f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 42) }
                )
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, glassRect, sz * 0.045f, buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast))
                }
            }

            ProCoverStyle.WAVEFORM_AUDIO_ART -> {
                drawGradientBg(canvas, sz, secondaryColor, AndroidColor.rgb(8, 10, 16))
                if (mainPhoto != null) {
                    val softBg = buildAdjustedPhotoPaint(recipe.brightness - 0.15f, recipe.contrast).apply { alpha = 105 }
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), softBg)
                }
                val bars = 28
                val barW = sz * 0.020f
                val gap = (sz * 0.84f - bars * barW) / (bars - 1)
                val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, sz * 0.25f, sz.toFloat(), sz * 0.75f, primaryColor, accentColor, Shader.TileMode.CLAMP)
                }
                val rng = Random(recipe.titleText.hashCode())
                for (i in 0 until bars) {
                    val env = sin((i.toFloat() / (bars - 1)) * Math.PI).toFloat().coerceAtLeast(0.15f)
                    val hFrac = (0.10f + rng.nextFloat() * 0.44f) * env
                    val x = sz * 0.08f + i * (barW + gap)
                    val cy = sz * 0.46f
                    val halfH = sz * hFrac * 0.5f
                    canvas.drawRoundRect(RectF(x, cy - halfH, x + barW, cy + halfH), barW / 2f, barW / 2f, wavePaint)
                }
            }

            ProCoverStyle.HALFTONE_POSTER -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, ProCoverPattern.HALFTONE_DOTS, AndroidColor.BLACK)
                val frame = RectF(sz * 0.09f, sz * 0.09f, sz * 0.91f, sz * 0.69f)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, frame, sz * 0.02f, buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast + 0.15f))
                }
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    style = Paint.Style.STROKE
                    strokeWidth = sz * 0.012f
                }
                canvas.drawRoundRect(frame, sz * 0.02f, sz * 0.02f, border)
            }
        }

        // Step 2: Optional Vignette & Subtle Film Grain Texture
        if (recipe.vignette > 0.02f) {
            val vig = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    sz * 0.5f, sz * 0.5f, sz * 0.72f,
                    intArrayOf(AndroidColor.TRANSPARENT, withAlpha(AndroidColor.BLACK, (recipe.vignette * 210f).toInt().coerceIn(0, 220))),
                    floatArrayOf(0.45f, 1.0f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, sz.toFloat(), sz.toFloat(), vig)
        }
        if (recipe.grain > 0.02f) {
            drawFilmGrain(canvas, sz, recipe.grain)
        }

        // Step 3: Crisp Brand Emblem (Top-Start)
        if (recipe.showSonifyMark) {
            drawSonifyBrandDot(canvas, sz, recipe.style, primaryColor)
        }

        // Step 4: Crisp Typography Overlay (Title + Subtitle)
        drawStudioTypography(canvas, sz, recipe, primaryColor, accentColor)

        out
    }

    private fun drawGradientBg(canvas: Canvas, sz: Int, c1: Int, c2: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, sz.toFloat(), sz.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, sz.toFloat(), sz.toFloat(), p)
    }

    private fun drawBottomLegibilityScrim(canvas: Canvas, sz: Int, tint: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, sz * 0.52f, 0f, sz.toFloat(),
                AndroidColor.TRANSPARENT,
                withAlpha(blendColor(tint, AndroidColor.BLACK, 0.75f), 215),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, sz * 0.52f, sz.toFloat(), sz.toFloat(), p)
    }

    private fun drawBackdropPattern(canvas: Canvas, sz: Int, pattern: ProCoverPattern, color: Int) {
        if (pattern == ProCoverPattern.NONE) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = withAlpha(color, 38)
        }
        when (pattern) {
            ProCoverPattern.RADIAL_GLOW -> {
                p.shader = RadialGradient(sz * 0.5f, sz * 0.42f, sz * 0.58f, withAlpha(color, 90), AndroidColor.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, sz.toFloat(), sz.toFloat(), p)
            }
            ProCoverPattern.DIAGONAL_STRIPES -> {
                canvas.save()
                canvas.rotate(-28f, sz * 0.5f, sz * 0.5f)
                val step = sz * 0.085f
                var y = -sz * 0.5f
                while (y < sz * 1.5f) {
                    canvas.drawRect(-sz * 0.5f, y, sz * 1.5f, y + sz * 0.026f, p)
                    y += step
                }
                canvas.restore()
            }
            ProCoverPattern.GEOMETRIC_GRID -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sz * 0.003f
                val step = sz / 10f
                for (i in 1 until 10) {
                    canvas.drawLine(i * step, 0f, i * step, sz.toFloat(), p)
                    canvas.drawLine(0f, i * step, sz.toFloat(), i * step, p)
                }
            }
            ProCoverPattern.HALFTONE_DOTS -> {
                val step = sz / 18f
                var y = step * 0.5f
                while (y < sz) {
                    var x = step * 0.5f
                    while (x < sz) {
                        val r = step * (0.14f + 0.14f * (y / sz))
                        canvas.drawCircle(x, y, r, p)
                        x += step
                    }
                    y += step
                }
            }
            ProCoverPattern.SOUND_WAVES -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sz * 0.008f
                for (r in listOf(0.24f, 0.38f, 0.52f, 0.66f)) {
                    canvas.drawCircle(sz * 0.5f, sz * 0.48f, sz * r, p)
                }
            }
            ProCoverPattern.NONE -> Unit
        }
    }

    private fun drawCircularPhoto(
        canvas: Canvas,
        bmp: Bitmap,
        cx: Float,
        cy: Float,
        radius: Float,
        paint: Paint,
        ringColor: Int,
        ringWidth: Float
    ) {
        val dst = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        val save = canvas.save()
        val clipPath = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
        canvas.clipPath(clipPath)
        drawCenterCropBitmap(canvas, bmp, dst, paint)
        canvas.restoreToCount(save)

        if (ringWidth > 0f) {
            val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ringColor
                style = Paint.Style.STROKE
                strokeWidth = ringWidth
            }
            canvas.drawCircle(cx, cy, radius, rp)
        }
    }

    private fun drawRoundedCropBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF, radius: Float, paint: Paint) {
        val save = canvas.save()
        val clip = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clip)
        drawCenterCropBitmap(canvas, bmp, dst, paint)
        canvas.restoreToCount(save)
    }

    private fun drawCenterCropBitmap(canvas: Canvas, bmp: Bitmap, dst: RectF, paint: Paint) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val srcRatio = bw / bh
        val srcRect = if (srcRatio > dstRatio) {
            val newW = bh * dstRatio
            val left = ((bw - newW) / 2f).toInt()
            Rect(left, 0, (left + newW).toInt(), bmp.height)
        } else {
            val newH = bw / dstRatio
            val top = ((bh - newH) / 2f).toInt()
            Rect(0, top, bmp.width, (top + newH).toInt())
        }
        canvas.drawBitmap(bmp, srcRect, dst, paint)
    }

    private fun drawSonifyBrandDot(canvas: Canvas, sz: Int, coverStyle: ProCoverStyle, primaryColor: Int) {
        val cx = sz * 0.09f
        val cy = sz * 0.09f
        val r = sz * 0.036f
        val dotColor = if (coverStyle == ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES) contrastInkFor(primaryColor) else AndroidColor.WHITE
        val waveColor = if (dotColor == AndroidColor.WHITE) AndroidColor.rgb(16, 16, 18) else primaryColor
        canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor })
        val wp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = waveColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = r * 0.16f
        }
        for (i in -1..1) {
            val y = cy + i * r * 0.34f
            val hw = r * (0.54f - (i + 1) * 0.07f)
            val path = Path().apply {
                moveTo(cx - hw, y + r * 0.08f)
                quadTo(cx, y - r * 0.14f, cx + hw, y + r * 0.08f)
            }
            canvas.drawPath(path, wp)
        }
    }

    private fun drawStudioTypography(
        canvas: Canvas,
        sz: Int,
        recipe: ProCoverRecipe,
        primaryColor: Int,
        accentColor: Int
    ) {
        val title = recipe.titleText.trim()
        if (title.isBlank()) return

        val tf = when (recipe.fontStyle) {
            ProCoverFontStyle.BOLD_SANS -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            ProCoverFontStyle.SERIF_EDITORIAL -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            ProCoverFontStyle.CONDENSED_TECH -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            ProCoverFontStyle.MONO_MINIMAL -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val textColor = when (recipe.style) {
            ProCoverStyle.SPOTIFY_CLEAN_BAR -> contrastInkFor(primaryColor)
            ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES -> contrastInkFor(primaryColor)
            ProCoverStyle.POLAROID_GALLERY -> AndroidColor.rgb(24, 24, 28)
            else -> accentColor
        }

        val baseSize = when (recipe.style) {
            ProCoverStyle.SPOTIFY_CLEAN_BAR -> sz * 0.072f
            ProCoverStyle.POLAROID_GALLERY -> sz * 0.062f
            else -> sz * 0.095f
        } * recipe.textScale.coerceIn(0.75f, 1.35f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            typeface = tf
            textSize = baseSize
            textAlign = if (recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR) Paint.Align.LEFT else Paint.Align.CENTER
            if (recipe.style != ProCoverStyle.SPOTIFY_CLEAN_BAR && recipe.style != ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES && recipe.style != ProCoverStyle.POLAROID_GALLERY) {
                setShadowLayer(sz * 0.018f, 0f, sz * 0.008f, withAlpha(AndroidColor.BLACK, 165))
            }
        }

        // Auto-fit text width cleanly inside margins
        val maxTextW = if (recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR) sz * 0.78f else sz * 0.84f
        while (paint.measureText(title) > maxTextW && paint.textSize > sz * 0.042f) {
            paint.textSize *= 0.92f
        }

        val yTitle = when {
            recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR -> sz * 0.855f
            recipe.style == ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES -> sz * 0.895f
            recipe.style == ProCoverStyle.POLAROID_GALLERY -> sz * 0.79f
            recipe.textPos == ProCoverTextPos.TOP -> sz * 0.22f
            recipe.textPos == ProCoverTextPos.CENTER -> sz * 0.54f
            else -> sz * 0.86f
        }
        val xTitle = if (recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR) sz * 0.105f else sz * 0.50f
        canvas.drawText(title, xTitle, yTitle, paint)

        val sub = recipe.subtitleText.trim()
        if (sub.isNotBlank() && recipe.style != ProCoverStyle.SPOTIFY_CLEAN_BAR && recipe.style != ProCoverStyle.POLAROID_GALLERY) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(textColor, 200)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textSize = (sz * 0.036f * recipe.textScale).coerceIn(sz * 0.024f, sz * 0.052f)
                textAlign = Paint.Align.CENTER
            }
            val subY = (yTitle + subPaint.textSize * 1.45f).coerceAtMost(sz * 0.955f)
            canvas.drawText(sub.take(36), sz * 0.50f, subY, subPaint)
        }
    }

    private fun drawFilmGrain(canvas: Canvas, sz: Int, amount: Float) {
        val count = (amount * 2600f).toInt().coerceIn(80, 1400)
        val rng = Random(42)
        val p = Paint()
        for (i in 0 until count) {
            val bright = rng.nextBoolean()
            p.color = withAlpha(if (bright) AndroidColor.WHITE else AndroidColor.BLACK, (amount * 55f).toInt().coerceIn(8, 35))
            val x = rng.nextFloat() * sz
            val y = rng.nextFloat() * sz
            canvas.drawRect(x, y, x + 2.2f, y + 2.2f, p)
        }
    }

    private fun buildAdjustedPhotoPaint(brightness: Float, contrast: Float): Paint {
        val c = contrast.coerceIn(0.65f, 1.50f)
        val b = brightness.coerceIn(-0.35f, 0.35f) * 255f
        val t = (1f - c) * 128f + b
        val cm = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }

    private fun buildDuotonePaint(lightCol: Int, darkCol: Int, contrast: Float): Paint {
        val lr = AndroidColor.red(lightCol) / 255f
        val lg = AndroidColor.green(lightCol) / 255f
        val lb = AndroidColor.blue(lightCol) / 255f
        val dr = AndroidColor.red(darkCol) / 255f
        val dg = AndroidColor.green(darkCol) / 255f
        val db = AndroidColor.blue(darkCol) / 255f

        val gray = ColorMatrix().apply { setSaturation(0f) }
        val map = ColorMatrix(
            floatArrayOf(
                (lr - dr) * contrast, 0f, 0f, 0f, dr * 255f,
                0f, (lg - dg) * contrast, 0f, 0f, dg * 255f,
                0f, 0f, (lb - db) * contrast, 0f, db * 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        gray.postConcat(map)
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(gray)
        }
    }

    private fun fastBlurDownscale(src: Bitmap, radius: Int): Bitmap {
        val small = Bitmap.createScaledBitmap(src, max(16, src.width / 10), max(16, src.height / 10), true)
        return Bitmap.createScaledBitmap(small, max(radius * 8, 220), max(radius * 8, 220), true)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        AndroidColor.argb(alpha.coerceIn(0, 255), AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return AndroidColor.rgb(
            (AndroidColor.red(c1) * inv + AndroidColor.red(c2) * ratio).toInt(),
            (AndroidColor.green(c1) * inv + AndroidColor.green(c2) * ratio).toInt(),
            (AndroidColor.blue(c1) * inv + AndroidColor.blue(c2) * ratio).toInt()
        )
    }

    private fun contrastInkFor(bgColor: Int): Int {
        val lum = (0.299 * AndroidColor.red(bgColor) + 0.587 * AndroidColor.green(bgColor) + 0.114 * AndroidColor.blue(bgColor)) / 255.0
        return if (lum > 0.60) AndroidColor.rgb(16, 16, 18) else AndroidColor.WHITE
    }
}

/**
 * Drop-in Composable helper: if the user created a Pro Studio cover PNG for this playlist,
 * renders it crisply and returns true; otherwise returns false so the existing cover renders untouched.
 */
@Composable
fun ProSavedPlaylistCoverImage(
    playlistId: String,
    modifier: Modifier = Modifier,
    cornerRadiusDp: Int = 10
): Boolean {
    val context = LocalContext.current
    val ver by PlaylistProCoverStore.version.collectAsState()
    val file = remember(playlistId, ver) { PlaylistProCoverStore.coverFile(context, playlistId) }
    val bmp = remember(playlistId, ver, file.lastModified()) {
        if (file.exists() && file.length() > 1024L) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        } else null
    }
    if (bmp == null) return false
    Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(cornerRadiusDp.dp))
    )
    return true
}

/**
 * Full Interactive Playlist Cover Studio Pro Editor Sheet:
 * 12 Cover Styles + 100% Precision Artist Cutout Controls + 16 Studio Palettes +
 * Photo Picker + Patterns + Typography + Image Filters + 1024px PNG Export.
 */
@Composable
fun PlaylistCoverStudioProSheet(
    playlist: Playlist,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    var recipe by remember(playlist.id) { mutableStateOf(PlaylistProCoverStore.loadRecipe(context, playlist)) }
    var editorTab by remember { mutableIntStateOf(0) } // 0=Style, 1=Colors/Pattern, 2=Photo/Cutout, 3=Text/FX
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }

    val availablePhotoUrls = remember(playlist.id, playlist.tracks) {
        buildList {
            if (playlist.coverUrl.isNotBlank()) add(playlist.coverUrl)
            playlist.tracks.forEach { if (it.artworkUrl.isNotBlank()) add(it.artworkUrl) }
        }.distinct().take(12)
    }

    var loadedBitmaps by remember(playlist.id) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }

    LaunchedEffect(availablePhotoUrls) {
        val fetched = coroutineScope {
            availablePhotoUrls.take(6).map { url ->
                async { url to ProCoverStudioRenderer.loadBitmapFromUrl(context, url, sizePx = 540) }
            }.awaitAll().mapNotNull { (u, b) -> if (b != null) u to b else null }.toMap()
        }
        loadedBitmaps = fetched
    }

    // Live debounced high-speed preview re-render whenever recipe or photos change
    LaunchedEffect(recipe, loadedBitmaps) {
        isRendering = true
        delay(120L)
        val orderedPhotos = buildList {
            loadedBitmaps[recipe.selectedPhotoUrl]?.let { add(it) }
            availablePhotoUrls.forEach { u ->
                if (u != recipe.selectedPhotoUrl) loadedBitmaps[u]?.let { add(it) }
            }
        }
        previewBitmap = ProCoverStudioRenderer.renderCoverBitmap(
            context = context,
            recipe = recipe,
            photoBitmaps = orderedPhotos,
            outputSize = 540
        )
        isRendering = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp)
                .imePadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoFixHigh, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("סטודיו עטיפות Pro (12 סגנונות)", "Cover Studio Pro (12 Styles)"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                TextButton(
                    onClick = {
                        PlaylistProCoverStore.deleteSavedProCover(context, playlist.id)
                        vm.notifyStatus(str.t("העטיפה אופסה לברירת המחדל", "Cover reset to default"))
                        onDismiss()
                    }
                ) {
                    Text(str.t("איפוס", "Reset"), color = Color(0xFFFF8A80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Live Square Cover Preview
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(218.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard),
                contentAlignment = Alignment.Center
            ) {
                previewBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (isRendering) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 4 Editor Section Tabs
            val tabs = listOf(
                str.t("סגנון (12)", "Style (12)"),
                str.t("צבע ורקע", "Colors"),
                str.t("תמונה וחיתוך", "Photo & Cutout"),
                str.t("טקסט ופילטרים", "Text & FX")
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tabs) { idx, lbl ->
                    val sel = editorTab == idx
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) SpotifyGreen else SpotifyCard)
                            .clickable { editorTab = idx }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(lbl, color = if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            when (editorTab) {
                0 -> {
                    // 12 Cover Art Styles Grid
                    ProCoverStyle.entries.chunked(3).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { st ->
                                val sel = recipe.style == st
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) SpotifyGreen else SpotifyCard)
                                        .clickable { recipe = recipe.copy(style = st) }
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = st.label(isEn),
                                        color = if (sel) Color.Black else SpotifyWhite,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }

                1 -> {
                    // 16 Curated Palettes
                    Text(str.t("פלטת צבעים:", "Color Palette:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(ProCoverStudioRenderer.curatedPalettes) { pal ->
                            val sel = recipe.primaryHex == pal.primaryHex && recipe.secondaryHex == pal.secondaryHex
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                                recipe = recipe.copy(primaryHex = pal.primaryHex, secondaryHex = pal.secondaryHex, accentHex = pal.accentHex)
                            }) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(pal.primaryHex))
                                        .then(if (sel) Modifier.border(2.5.dp, SpotifyWhite, CircleShape) else Modifier)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(pal.nameHe, color = if (sel) SpotifyGreen else SpotifySubtle, fontSize = 9.5.sp, maxLines = 1)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(str.t("תבנית רקע:", "Background Pattern:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProCoverPattern.entries) { pat ->
                            FilterChip(
                                selected = recipe.pattern == pat,
                                onClick = { recipe = recipe.copy(pattern = pat) },
                                label = { Text(pat.label(isEn), fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                2 -> {
                    // Photo Picker from Playlist Tracks
                    Text(str.t("בחר תמונת אמן / שיר מהפלייליסט:", "Choose Track / Artist Photo:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (availablePhotoUrls.isEmpty()) {
                        Text(str.t("הוסף שירים לפלייליסט כדי לבחור תמונה.", "Add tracks to the playlist to select artwork."), color = SpotifyMuted, fontSize = 12.sp)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(availablePhotoUrls) { url ->
                                val sel = recipe.selectedPhotoUrl == url
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .then(if (sel) Modifier.border(2.5.dp, SpotifyGreen, RoundedCornerShape(10.dp)) else Modifier)
                                        .clickable { recipe = recipe.copy(selectedPhotoUrl = url) }
                                ) {
                                    ArtworkImage(url, null, Modifier.fillMaxSize(), targetSizePx = 140)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ContentCut, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("כיוונון חיתוך אמן מרקע (Precision Cutout)", "Precision Artist Cutout Tuning"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(str.t("רגישות הסרת רקע", "Background Removal Sensitivity"), color = SpotifySubtle, fontSize = 11.5.sp)
                                Text("${(recipe.cutoutSensitivity * 100).toInt()}%", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Slider(
                                    value = recipe.cutoutSensitivity,
                                    onValueChange = { recipe = recipe.copy(cutoutSensitivity = it, style = ProCoverStyle.ARTIST_CUTOUT_STUDIO) },
                                    valueRange = 0.22f..0.88f,
                                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(str.t("ריכוך שולי שיער וקצוות", "Edge & Hair Feathering"), color = SpotifySubtle, fontSize = 11.5.sp)
                                Text("${String.format("%.1f", recipe.cutoutFeatherPx)}px", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Slider(
                                    value = recipe.cutoutFeatherPx,
                                    onValueChange = { recipe = recipe.copy(cutoutFeatherPx = it, style = ProCoverStyle.ARTIST_CUTOUT_STUDIO) },
                                    valueRange = 0.5f..3.5f,
                                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(str.t("ניקוי חורי רקע פנימיים (ידיים/שיער)", "Remove Interior Holes"), color = SpotifyWhite, fontSize = 12.5.sp)
                                Switch(
                                    checked = recipe.cutoutRemoveHoles,
                                    onCheckedChange = { recipe = recipe.copy(cutoutRemoveHoles = it, style = ProCoverStyle.ARTIST_CUTOUT_STUDIO) },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(str.t("הסרת הילת צבע רקע (Anti-Halo)", "Halo Color Decontamination"), color = SpotifyWhite, fontSize = 12.5.sp)
                                Switch(
                                    checked = recipe.cutoutDecontaminateHalo,
                                    onCheckedChange = { recipe = recipe.copy(cutoutDecontaminateHalo = it, style = ProCoverStyle.ARTIST_CUTOUT_STUDIO) },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                                )
                            }
                        }
                    }
                }

                3 -> {
                    // Text, Typography & Visual FX Filters
                    OutlinedTextField(
                        value = recipe.titleText,
                        onValueChange = { recipe = recipe.copy(titleText = it) },
                        label = { Text(str.t("כותרת על העטיפה", "Cover Title")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = recipe.subtitleText,
                            onValueChange = { recipe = recipe.copy(subtitleText = it) },
                            label = { Text(str.t("תת-כותרת", "Subtitle")) },
                            singleLine = true,
                            modifier = Modifier.weight(1.3f)
                        )
                        OutlinedTextField(
                            value = recipe.badgeText,
                            onValueChange = { recipe = recipe.copy(badgeText = it) },
                            label = { Text(str.t("תג (למשל רדיו)", "Badge")) },
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProCoverFontStyle.entries) { f ->
                            FilterChip(selected = recipe.fontStyle == f, onClick = { recipe = recipe.copy(fontStyle = f) }, label = { Text(f.label(isEn), fontSize = 11.5.sp) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProCoverTextPos.entries) { p ->
                            FilterChip(selected = recipe.textPos == p, onClick = { recipe = recipe.copy(textPos = p) }, label = { Text(p.label(isEn), fontSize = 11.5.sp) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    StudioSliderRow(str.t("גודל טקסט", "Text Size"), recipe.textScale, 0.75f..1.35f) { recipe = recipe.copy(textScale = it) }
                    StudioSliderRow(str.t("בהירות", "Brightness"), recipe.brightness, -0.30f..0.30f) { recipe = recipe.copy(brightness = it) }
                    StudioSliderRow(str.t("ניגודיות", "Contrast"), recipe.contrast, 0.75f..1.40f) { recipe = recipe.copy(contrast = it) }
                    StudioSliderRow(str.t("וינייט (הצללת קצוות)", "Vignette"), recipe.vignette, 0f..0.80f) { recipe = recipe.copy(vignette = it) }
                    StudioSliderRow(str.t("מרקם פילם (Grain)", "Film Grain"), recipe.grain, 0f..0.45f) { recipe = recipe.copy(grain = it) }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    if (isSaving) return@Button
                    isSaving = true
                    scope.launch {
                        val orderedPhotos = buildList {
                            loadedBitmaps[recipe.selectedPhotoUrl]?.let { add(it) }
                            availablePhotoUrls.forEach { u ->
                                if (u != recipe.selectedPhotoUrl) loadedBitmaps[u]?.let { add(it) }
                            }
                        }
                        val hdBitmap = ProCoverStudioRenderer.renderCoverBitmap(
                            context = context,
                            recipe = recipe,
                            photoBitmaps = orderedPhotos,
                            outputSize = 1024
                        )
                        PlaylistProCoverStore.saveRenderedCover(context, playlist.id, hdBitmap, recipe)
                        isSaving = false
                        vm.notifyStatus(str.t("עטיפת HD נשמרה לפלייליסט!", "HD Cover Saved!"))
                        onDismiss()
                    }
                },
                enabled = !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("מעבד ושומר עטיפת 1024px...", "Rendering 1024px Cover..."), fontWeight = FontWeight.ExtraBold)
                } else {
                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("שמור עטיפה לפלייליסט", "Save Cover to Playlist"), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun StudioSliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = SpotifySubtle, fontSize = 11.5.sp)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen, inactiveTrackColor = SpotifyCard)
            )
        }
    }
}
