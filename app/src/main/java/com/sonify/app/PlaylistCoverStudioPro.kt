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
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
    CLEAN_CUSTOM_PHOTO("תמונה מלאה נקייה", "Clean Full Photo"),
    SPOTIFY_RADIO_3_CIRCLES("רדיו 3 עיגולים", "OmniBeat 3-Circle Radio"),
    SPOTIFY_CLEAN_BAR("פס OmniBeat נקי", "OmniBeat Clean Bar"),
    VINYL_RECORD_SLEEVE("עטיפת ויניל", "Vinyl Record Sleeve"),
    CD_JEWEL_CASE("דיסק CD מבריק", "CD Jewel Case"),
    CASSETTE_RETRO_TAPE("קלטת רטרו 90s", "Retro Cassette 90s"),
    AURORA_MESH_GRADIENT("זוהר אורורה", "Aurora Mesh Glow"),
    VOGUE_MAGAZINE_COVER("שער מגזין", "Editorial Magazine"),
    DUOTONE_MAGAZINE("דו-טון מגזין", "Duotone Magazine"),
    NEON_CYBER_FRAME("מסגרת ניאון", "Neon Glow Frame"),
    SPLIT_DIAGONAL_DUO("חצוי אלכסוני", "Diagonal Split"),
    FILM_STRIP_CINEMA("סרט קולנוע 35mm", "35mm Cinema Film"),
    ARCH_PORTAL_LUXE("קשת יוקרתית", "Luxury Arch Portal"),
    KINETIC_TYPO_POSTER("טיפוגרפיה חוזרת", "Kinetic Typography"),
    STICKER_SCRAPBOOK("קולאז' מדבקות", "Scrapbook Collage"),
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
    SOUND_WAVES("קשתות סאונד", "Sound Arcs"),
    CONCENTRIC_RINGS("טבעות עיגולים", "Concentric Rings"),
    STARBURST_RAYS("קרני שמש", "Sunburst Rays"),
    ZIGZAG_WAVES("גלי זיגזג", "Zigzag Waves"),
    DIAMOND_MESH("רשת יהלומים", "Diamond Mesh");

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
    val customUploadedPhotoPath: String = "",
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
 * Persistent storage for Pro Studio rendered PNG covers, user-uploaded gallery photos & editable recipes.
 */
object PlaylistProCoverStore {
    private const val PREF_NAME = "sonify_pro_covers_v1"
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun coverFile(context: Context, playlistId: String): File {
        val dir = File(context.applicationContext.filesDir, "pro_playlist_covers").apply { if (!exists()) mkdirs() }
        val safeId = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(dir, "$safeId.png")
    }

    fun uploadsDir(context: Context): File =
        File(context.applicationContext.filesDir, "pro_playlist_uploads").apply { if (!exists()) mkdirs() }

    /**
     * Imports a user-selected photo URI from the device gallery into persistent app storage
     * (auto-rotates via Coil EXIF handling & caps to crisp 1280px so it never loses URI permission after restart).
     */
    suspend fun importGalleryPhotoToLocalFile(
        context: Context,
        playlistId: String,
        sourceUri: Uri
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val req = ImageRequest.Builder(appCtx)
                .data(sourceUri)
                .allowHardware(false)
                .size(1280)
                .build()
            val bmp = ((appCtx.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                ?: appCtx.contentResolver.openInputStream(sourceUri)?.use { input ->
                    BitmapFactory.decodeStream(input)
                }
                ?: return@runCatching null

            val safeId = playlistId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val dir = uploadsDir(appCtx)
            // Clean previous temporary uploads for this playlist so storage stays lean
            dir.listFiles()?.filter { it.name.startsWith("up_${safeId}_") }?.forEach { runCatching { it.delete() } }

            val target = File(dir, "up_${safeId}_${System.currentTimeMillis()}.png")
            val tmp = File(dir, "${target.name}.tmp")
            FileOutputStream(tmp).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 96, out)
                out.flush()
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return@runCatching null
            }
            target.absolutePath
        }.getOrNull()
    }

    fun hasSavedProCover(context: Context, playlistId: String): Boolean {
        val f = coverFile(context, playlistId)
        return f.exists() && f.length() > 1024L
    }

    fun saveRenderedCover(context: Context, playlistId: String, bitmap: Bitmap, recipe: ProCoverRecipe): File? {
        return runCatching {
            val f = coverFile(context, playlistId)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            if (f.exists()) f.delete()
            if (!tmp.renameTo(f)) tmp.delete()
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
            put("upPhoto", r.customUploadedPhotoPath)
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
            val savedUpload = j.optString("upPhoto", "").takeIf { it.isNotBlank() && File(it).exists() }.orEmpty()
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
                customUploadedPhotoPath = savedUpload,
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
 * High-Resolution (up to 1024x1024) Pro Cover Art Renderer supporting all 22 styles,
 * gallery-uploaded photos, exact artist background removal via PrecisionArtistCutoutEngine,
 * 10 patterns, 24 palettes, filters & typography.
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
        ProCoverPalette("יין בורדו", 0xFF9E1B3B, 0xFF1F060D, 0xFFFFCBD8),
        ProCoverPalette("אורורה ניאון", 0xFF00F5A0, 0xFF2B0F54, 0xFF00D9F5),
        ProCoverPalette("רטרו קלטת", 0xFFFF9F1C, 0xFF1A1423, 0xFFFFF3D6),
        ProCoverPalette("שמפניה ורוז", 0xFFF2D0C2, 0xFF3B1F2B, 0xFFFFF8F2),
        ProCoverPalette("כחול אוקיינוס", 0xFF0077B6, 0xFF03045E, 0xFF90E0EF),
        ProCoverPalette("ירוק אסיד", 0xFF39FF14, 0xFF0B120D, 0xFFE8FFE5),
        ProCoverPalette("שקיעת מדבר", 0xFFE07A5F, 0xFF2B1D2E, 0xFFF4F1DE),
        ProCoverPalette("סייברפאנק", 0xFFFF2A85, 0xFF0B0C2A, 0xFF00F0FF),
        ProCoverPalette("שחור-זהב", 0xFF161618, 0xFF08080A, 0xFFF5C542)
    )

    suspend fun loadBitmapFromUrl(context: Context, urlOrPath: String, sizePx: Int = 540): Bitmap? = withContext(Dispatchers.IO) {
        val clean = urlOrPath.trim()
        if (clean.isBlank()) return@withContext null
        runCatching {
            val dataObj: Any = when {
                clean.startsWith("/") -> File(clean)
                clean.startsWith("file://") || clean.startsWith("content://") -> Uri.parse(clean)
                else -> upgradeArtworkUrlGlobal(clean)
            }
            val req = ImageRequest.Builder(context.applicationContext)
                .data(dataObj)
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
        val photoPaint = buildAdjustedPhotoPaint(recipe.brightness, recipe.contrast)

        // Step 1: Draw Style-Specific Background & Imagery (22 distinct studio designs!)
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
                        sourceKey = recipe.customUploadedPhotoPath.ifBlank { recipe.selectedPhotoUrl.ifBlank { recipe.titleText } },
                        tuning = tuning
                    )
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
                    canvas.drawBitmap(cutout, null, dst, photoPaint)
                }
                drawBottomLegibilityScrim(canvas, sz, secondaryColor)
            }

            ProCoverStyle.CLEAN_CUSTOM_PHOTO -> {
                if (mainPhoto != null) {
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), photoPaint)
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                if (recipe.titleText.isNotBlank() || recipe.subtitleText.isNotBlank()) {
                    drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)
                }
            }

            ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES -> {
                drawGradientBg(canvas, sz, primaryColor, blendColor(primaryColor, secondaryColor, 0.25f))
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)

                val pLeft = photoBitmaps.getOrNull(1) ?: mainPhoto
                val pCenter = mainPhoto
                val pRight = photoBitmaps.getOrNull(2) ?: photoBitmaps.getOrNull(1) ?: mainPhoto
                val cy = sz * 0.46f
                val sideR = sz * 0.205f
                val centerR = sz * 0.255f

                pLeft?.let { drawCircularPhoto(canvas, it, sz * 0.16f, cy, sideR, photoPaint, primaryColor, sz * 0.008f) }
                pRight?.let { drawCircularPhoto(canvas, it, sz * 0.84f, cy, sideR, photoPaint, primaryColor, sz * 0.008f) }
                pCenter?.let { drawCircularPhoto(canvas, it, sz * 0.50f, cy, centerR, photoPaint, primaryColor, sz * 0.014f) }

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
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), photoPaint)
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)
                drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)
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

                val sleeveRect = RectF(sz * 0.08f, sz * 0.14f, sz * 0.72f, sz * 0.78f)
                val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 130) }
                canvas.drawRoundRect(RectF(sleeveRect.left + 10f, sleeveRect.top + 14f, sleeveRect.right + 10f, sleeveRect.bottom + 14f), sz * 0.03f, sz * 0.03f, shadowPaint)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, sleeveRect, sz * 0.03f, photoPaint)
                } else {
                    canvas.drawRoundRect(sleeveRect, sz * 0.03f, sz * 0.03f, labelPaint)
                }
            }

            ProCoverStyle.CD_JEWEL_CASE -> {
                drawGradientBg(canvas, sz, blendColor(secondaryColor, AndroidColor.BLACK, 0.4f), AndroidColor.rgb(14, 15, 22))
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)

                // Iridescent holographic CD disc peeking from right
                val dx = sz * 0.69f
                val dy = sz * 0.47f
                val dr = sz * 0.285f
                val cdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = SweepGradient(
                        dx, dy,
                        intArrayOf(
                            AndroidColor.rgb(215, 222, 232),
                            primaryColor,
                            AndroidColor.rgb(255, 190, 230),
                            AndroidColor.rgb(145, 235, 255),
                            AndroidColor.rgb(225, 230, 240)
                        ),
                        null
                    )
                }
                canvas.drawCircle(dx, dy, dr, cdPaint)
                canvas.drawCircle(dx, dy, dr * 0.98f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(AndroidColor.WHITE, 95); style = Paint.Style.STROKE; strokeWidth = sz * 0.005f
                })
                canvas.drawCircle(dx, dy, dr * 0.30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 140) })
                canvas.drawCircle(dx, dy, dr * 0.14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(18, 18, 24) })

                // Transparent Jewel Case + Ribbed Plastic Spine on left
                val caseRect = RectF(sz * 0.07f, sz * 0.13f, sz * 0.72f, sz * 0.78f)
                val spineRect = RectF(caseRect.left, caseRect.top, caseRect.left + sz * 0.068f, caseRect.bottom)
                val artRect = RectF(spineRect.right, caseRect.top, caseRect.right, caseRect.bottom)
                canvas.drawRoundRect(
                    RectF(caseRect.left + 8f, caseRect.top + 14f, caseRect.right + 10f, caseRect.bottom + 14f),
                    sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 140) }
                )
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, artRect, sz * 0.012f, photoPaint)
                } else {
                    canvas.drawRect(artRect, Paint().apply { color = primaryColor })
                }
                canvas.drawRect(spineRect, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 36) })
                val ribPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 55); strokeWidth = sz * 0.003f }
                var ry = spineRect.top + sz * 0.02f
                while (ry < spineRect.bottom - sz * 0.02f) {
                    canvas.drawLine(spineRect.left + sz * 0.01f, ry, spineRect.right - sz * 0.01f, ry, ribPaint)
                    ry += sz * 0.018f
                }
                // Diagonal plastic specular highlight
                val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(caseRect.left, caseRect.top, caseRect.right, caseRect.bottom,
                        intArrayOf(withAlpha(AndroidColor.WHITE, 68), AndroidColor.TRANSPARENT, withAlpha(AndroidColor.WHITE, 28)),
                        floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(caseRect, sz * 0.02f, sz * 0.02f, sheen)
                canvas.drawRoundRect(caseRect, sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(AndroidColor.WHITE, 110); style = Paint.Style.STROKE; strokeWidth = sz * 0.006f
                })
            }

            ProCoverStyle.CASSETTE_RETRO_TAPE -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)

                val shell = RectF(sz * 0.07f, sz * 0.16f, sz * 0.93f, sz * 0.72f)
                canvas.drawRoundRect(
                    RectF(shell.left + 8f, shell.top + 14f, shell.right + 8f, shell.bottom + 14f),
                    sz * 0.045f, sz * 0.045f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 120) }
                )
                canvas.drawRoundRect(shell, sz * 0.045f, sz * 0.045f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(26, 26, 30) })

                // Retro paper sticker label inside cassette
                val sticker = RectF(shell.left + sz * 0.045f, shell.top + sz * 0.045f, shell.right - sz * 0.045f, shell.bottom - sz * 0.125f)
                canvas.drawRoundRect(sticker, sz * 0.024f, sz * 0.024f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(248, 244, 232) })
                canvas.drawRoundRect(
                    RectF(sticker.left, sticker.top, sticker.right, sticker.top + sz * 0.07f),
                    sz * 0.024f, sz * 0.024f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
                )

                // Center tape window showing the user's photo behind the two reels
                val win = RectF(shell.left + sz * 0.14f, shell.top + sz * 0.17f, shell.right - sz * 0.14f, shell.top + sz * 0.34f)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, win, sz * 0.08f, photoPaint)
                    canvas.drawRoundRect(win, sz * 0.08f, sz * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 90) })
                } else {
                    canvas.drawRoundRect(win, sz * 0.08f, sz * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(18, 18, 22) })
                }

                // Dual cassette tape reels
                val reelY = win.centerY()
                val reelR = sz * 0.056f
                for (rx in listOf(win.left + sz * 0.11f, win.right - sz * 0.11f)) {
                    canvas.drawCircle(rx, reelY, reelR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
                    canvas.drawCircle(rx, reelY, reelR * 0.45f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(28, 28, 32) })
                }
                // Corner screws + bottom trapezoid deck lip
                val screwP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(110, 110, 118) }
                for ((sx, sy) in listOf(
                    shell.left + sz * 0.032f to shell.top + sz * 0.032f,
                    shell.right - sz * 0.032f to shell.top + sz * 0.032f,
                    shell.left + sz * 0.032f to shell.bottom - sz * 0.032f,
                    shell.right - sz * 0.032f to shell.bottom - sz * 0.032f
                )) canvas.drawCircle(sx, sy, sz * 0.011f, screwP)

                val badge = recipe.badgeText.ifBlank { "SIDE A • 90" }
                canvas.drawText(badge, sticker.centerX(), sticker.top + sz * 0.048f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = contrastInkFor(primaryColor)
                    textSize = sz * 0.033f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                })
            }

            ProCoverStyle.AURORA_MESH_GRADIENT -> {
                canvas.drawColor(blendColor(secondaryColor, AndroidColor.BLACK, 0.55f))
                val orbs = listOf(
                    Triple(0.18f, 0.20f, primaryColor),
                    Triple(0.84f, 0.28f, accentColor),
                    Triple(0.50f, 0.78f, blendColor(primaryColor, accentColor, 0.5f)),
                    Triple(0.16f, 0.84f, secondaryColor)
                )
                orbs.forEach { (ox, oy, col) ->
                    val op = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            sz * ox, sz * oy, sz * 0.62f,
                            withAlpha(col, 195),
                            AndroidColor.TRANSPARENT,
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawCircle(sz * ox, sz * oy, sz * 0.62f, op)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)

                val card = RectF(sz * 0.16f, sz * 0.12f, sz * 0.84f, sz * 0.72f)
                canvas.drawRoundRect(
                    RectF(card.left - sz * 0.016f, card.top - sz * 0.016f, card.right + sz * 0.016f, card.bottom + sz * 0.016f),
                    sz * 0.075f, sz * 0.075f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 52) }
                )
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, card, sz * 0.062f, photoPaint)
                }
            }

            ProCoverStyle.VOGUE_MAGAZINE_COVER -> {
                if (mainPhoto != null) {
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz.toFloat()), photoPaint)
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                // Top & bottom editorial scrims
                canvas.drawRect(0f, 0f, sz.toFloat(), sz * 0.34f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, sz * 0.34f, withAlpha(AndroidColor.BLACK, 185), AndroidColor.TRANSPARENT, Shader.TileMode.CLAMP)
                })
                drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)

                // Editorial Magazine Masthead at top
                val masthead = recipe.badgeText.ifBlank { "OMNIBEAT" }.uppercase()
                val mhPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    textSize = sz * 0.145f
                    typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                    letterSpacing = 0.12f
                }
                while (mhPaint.measureText(masthead) > sz * 0.88f && mhPaint.textSize > sz * 0.06f) {
                    mhPaint.textSize *= 0.92f
                }
                canvas.drawText(masthead, sz * 0.5f, sz * 0.185f, mhPaint)

                // Thin editorial magazine border & mini barcode on bottom-right
                canvas.drawRect(sz * 0.04f, sz * 0.04f, sz * 0.96f, sz * 0.96f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(accentColor, 170); style = Paint.Style.STROKE; strokeWidth = sz * 0.005f
                })
                val bcX = sz * 0.78f
                val bcY = sz * 0.875f
                val bcP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.WHITE, 210) }
                for (i in 0 until 12) {
                    val bw = if (i % 3 == 0) sz * 0.008f else sz * 0.004f
                    canvas.drawRect(bcX + i * sz * 0.011f, bcY, bcX + i * sz * 0.011f + bw, bcY + sz * 0.055f, bcP)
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
                    drawRoundedCropBitmap(canvas, mainPhoto, inner, sz * 0.04f, photoPaint)
                }
            }

            ProCoverStyle.SPLIT_DIAGONAL_DUO -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
                val diagClip = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(sz.toFloat(), 0f)
                    lineTo(sz.toFloat(), sz * 0.56f)
                    lineTo(0f, sz * 0.78f)
                    close()
                }
                val save = canvas.save()
                canvas.clipPath(diagClip)
                if (mainPhoto != null) {
                    drawCenterCropBitmap(canvas, mainPhoto, RectF(0f, 0f, sz.toFloat(), sz * 0.80f), photoPaint)
                } else {
                    drawGradientBg(canvas, sz, secondaryColor, primaryColor)
                }
                canvas.restoreToCount(save)
                // Razor diagonal accent slash
                canvas.drawLine(0f, sz * 0.78f, sz.toFloat(), sz * 0.56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor
                    strokeWidth = sz * 0.018f
                })
            }

            ProCoverStyle.FILM_STRIP_CINEMA -> {
                canvas.drawColor(AndroidColor.rgb(14, 14, 16))
                val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(34, 34, 40) }
                val holeW = sz * 0.052f
                val holeH = sz * 0.042f
                var hy = sz * 0.03f
                while (hy < sz) {
                    canvas.drawRoundRect(RectF(sz * 0.025f, hy, sz * 0.025f + holeW, hy + holeH), sz * 0.008f, sz * 0.008f, holePaint)
                    canvas.drawRoundRect(RectF(sz - sz * 0.025f - holeW, hy, sz - sz * 0.025f, hy + holeH), sz * 0.008f, sz * 0.008f, holePaint)
                    hy += sz * 0.095f
                }

                val topFrame = RectF(sz * 0.11f, sz * 0.06f, sz * 0.89f, sz * 0.50f)
                val botFrame = RectF(sz * 0.11f, sz * 0.54f, sz * 0.89f, sz * 0.78f)
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, topFrame, sz * 0.016f, photoPaint)
                    val secondPhoto = photoBitmaps.getOrNull(1) ?: mainPhoto
                    drawRoundedCropBitmap(canvas, secondPhoto, botFrame, sz * 0.016f, buildAdjustedPhotoPaint(recipe.brightness - 0.08f, recipe.contrast))
                } else {
                    canvas.drawRoundRect(topFrame, sz * 0.016f, sz * 0.016f, Paint().apply { color = primaryColor })
                    canvas.drawRoundRect(botFrame, sz * 0.016f, sz * 0.016f, Paint().apply { color = secondaryColor })
                }

                // Golden 35mm film timestamp code
                val codeText = recipe.badgeText.ifBlank { "35MM • 24FPS • 01" }
                canvas.drawText(codeText, sz * 0.87f, sz * 0.475f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.rgb(255, 196, 61)
                    textSize = sz * 0.026f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.RIGHT
                })
            }

            ProCoverStyle.ARCH_PORTAL_LUXE -> {
                drawGradientBg(canvas, sz, secondaryColor, blendColor(secondaryColor, AndroidColor.BLACK, 0.5f))
                drawBackdropPattern(canvas, sz, recipe.pattern, primaryColor)
                val archRect = RectF(sz * 0.15f, sz * 0.09f, sz * 0.85f, sz * 0.78f)
                val archPath = Path().apply {
                    val r = archRect.width() / 2f
                    moveTo(archRect.left, archRect.bottom)
                    lineTo(archRect.left, archRect.top + r)
                    arcTo(RectF(archRect.left, archRect.top, archRect.right, archRect.top + archRect.width()), 180f, 180f, false)
                    lineTo(archRect.right, archRect.bottom)
                    close()
                }
                val save = canvas.save()
                canvas.clipPath(archPath)
                if (mainPhoto != null) {
                    drawCenterCropBitmap(canvas, mainPhoto, archRect, photoPaint)
                } else {
                    drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                }
                canvas.restoreToCount(save)

                // Double metallic architectural arch rim
                val rimP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = primaryColor; style = Paint.Style.STROKE; strokeWidth = sz * 0.012f
                }
                canvas.drawPath(archPath, rimP)
                val outerArch = RectF(archRect.left - sz * 0.024f, archRect.top - sz * 0.024f, archRect.right + sz * 0.024f, archRect.bottom + sz * 0.024f)
                val outerPath = Path().apply {
                    val r = outerArch.width() / 2f
                    moveTo(outerArch.left, outerArch.bottom)
                    lineTo(outerArch.left, outerArch.top + r)
                    arcTo(RectF(outerArch.left, outerArch.top, outerArch.right, outerArch.top + outerArch.width()), 180f, 180f, false)
                    lineTo(outerArch.right, outerArch.bottom)
                    close()
                }
                canvas.drawPath(outerPath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(accentColor, 150); style = Paint.Style.STROKE; strokeWidth = sz * 0.004f
                })
            }

            ProCoverStyle.KINETIC_TYPO_POSTER -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                val word = recipe.titleText.ifBlank { "OMNIBEAT" }.uppercase()
                val bgTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = sz * 0.145f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                for (row in 0 until 7) {
                    val y = sz * (0.14f + row * 0.135f)
                    if (row % 2 == 0) {
                        bgTextPaint.style = Paint.Style.STROKE
                        bgTextPaint.strokeWidth = sz * 0.005f
                        bgTextPaint.color = withAlpha(accentColor, 115)
                    } else {
                        bgTextPaint.style = Paint.Style.FILL
                        bgTextPaint.color = withAlpha(AndroidColor.BLACK, 55)
                    }
                    canvas.drawText("$word  $word", sz * 0.5f, y, bgTextPaint)
                }
                val centerCard = RectF(sz * 0.18f, sz * 0.16f, sz * 0.82f, sz * 0.76f)
                canvas.drawRoundRect(
                    RectF(centerCard.left + 10f, centerCard.top + 14f, centerCard.right + 10f, centerCard.bottom + 14f),
                    sz * 0.03f, sz * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.BLACK, 130) }
                )
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, centerCard, sz * 0.03f, photoPaint)
                } else {
                    canvas.drawRoundRect(centerCard, sz * 0.03f, sz * 0.03f, Paint().apply { color = secondaryColor })
                }
                canvas.drawRoundRect(centerCard, sz * 0.03f, sz * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentColor; style = Paint.Style.STROKE; strokeWidth = sz * 0.008f
                })
                drawBottomLegibilityScrim(canvas, sz, secondaryColor)
            }

            ProCoverStyle.STICKER_SCRAPBOOK -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, AndroidColor.WHITE)

                val p2 = photoBitmaps.getOrNull(1) ?: mainPhoto
                val p3 = photoBitmaps.getOrNull(2) ?: p2
                // Back-left angled snapshot
                if (p2 != null) {
                    canvas.save()
                    canvas.rotate(-11f, sz * 0.30f, sz * 0.42f)
                    val r2 = RectF(sz * 0.08f, sz * 0.18f, sz * 0.56f, sz * 0.66f)
                    canvas.drawRoundRect(RectF(r2.left - 12f, r2.top - 12f, r2.right + 12f, r2.bottom + 12f), sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
                    drawRoundedCropBitmap(canvas, p2, r2, sz * 0.012f, photoPaint)
                    canvas.restore()
                }
                // Back-right angled snapshot
                if (p3 != null) {
                    canvas.save()
                    canvas.rotate(10f, sz * 0.70f, sz * 0.44f)
                    val r3 = RectF(sz * 0.44f, sz * 0.20f, sz * 0.92f, sz * 0.68f)
                    canvas.drawRoundRect(RectF(r3.left - 12f, r3.top - 12f, r3.right + 12f, r3.bottom + 12f), sz * 0.02f, sz * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
                    drawRoundedCropBitmap(canvas, p3, r3, sz * 0.012f, photoPaint)
                    canvas.restore()
                }
                // Center hero card with masking tape strips
                val r1 = RectF(sz * 0.22f, sz * 0.14f, sz * 0.78f, sz * 0.70f)
                canvas.save()
                canvas.rotate(-2.5f, r1.centerX(), r1.centerY())
                canvas.drawRoundRect(RectF(r1.left - 14f, r1.top - 14f, r1.right + 14f, r1.bottom + 14f), sz * 0.024f, sz * 0.024f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE })
                if (mainPhoto != null) {
                    drawRoundedCropBitmap(canvas, mainPhoto, r1, sz * 0.014f, photoPaint)
                }
                // Translucent masking tape at top
                canvas.drawRect(r1.centerX() - sz * 0.11f, r1.top - sz * 0.042f, r1.centerX() + sz * 0.11f, r1.top + sz * 0.018f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(AndroidColor.rgb(255, 240, 185), 210) })
                canvas.restore()
                drawBottomLegibilityScrim(canvas, sz, secondaryColor)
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
                    drawRoundedCropBitmap(canvas, mainPhoto, photoRect, sz * 0.01f, photoPaint)
                } else {
                    canvas.drawRect(photoRect, Paint().apply { color = secondaryColor })
                }
                canvas.restore()
            }

            ProCoverStyle.FOUR_TILE_MOSAIC -> {
                val half = sz / 2f
                val gap = sz * 0.014f
                drawGradientBg(canvas, sz, secondaryColor, AndroidColor.BLACK)
                val rects = listOf(
                    RectF(0f, 0f, half - gap / 2f, half - gap / 2f),
                    RectF(half + gap / 2f, 0f, sz.toFloat(), half - gap / 2f),
                    RectF(0f, half + gap / 2f, half - gap / 2f, sz.toFloat()),
                    RectF(half + gap / 2f, half + gap / 2f, sz.toFloat(), sz.toFloat())
                )
                rects.forEachIndexed { i, r ->
                    val b = photoBitmaps.getOrNull(i % photoBitmaps.size.coerceAtLeast(1))
                    if (b != null) drawCenterCropBitmap(canvas, b, r, photoPaint)
                    else canvas.drawRect(r, Paint().apply { color = if (i % 2 == 0) primaryColor else secondaryColor })
                }
                drawBottomLegibilityScrim(canvas, sz, AndroidColor.BLACK)
            }

            ProCoverStyle.MINIMAL_SWISS_GRID -> {
                drawGradientBg(canvas, sz, primaryColor, secondaryColor)
                drawBackdropPattern(canvas, sz, recipe.pattern, accentColor)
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
                    drawRoundedCropBitmap(canvas, mainPhoto, glassRect, sz * 0.045f, photoPaint)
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

        // Step 3: Color-Adapted OmniBeat Vector Emblem (matches cover palette & local brightness)
        if (recipe.showSonifyMark && recipe.style != ProCoverStyle.CLEAN_CUSTOM_PHOTO && recipe.style != ProCoverStyle.VOGUE_MAGAZINE_COVER) {
            drawOmniBeatCornerMark(canvas, out, sz, recipe.style, primaryColor, secondaryColor, accentColor)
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
            ProCoverPattern.CONCENTRIC_RINGS -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sz * 0.004f
                for (i in 1..9) {
                    canvas.drawCircle(sz * 0.5f, sz * 0.5f, sz * (0.08f * i), p)
                }
            }
            ProCoverPattern.STARBURST_RAYS -> {
                val cx = sz * 0.5f
                val cy = sz * 0.45f
                val radius = sz * 0.9f
                val rays = 16
                for (i in 0 until rays) {
                    val a1 = (i * 2.0 * Math.PI) / rays
                    val a2 = ((i + 0.45) * 2.0 * Math.PI) / rays
                    val path = Path().apply {
                        moveTo(cx, cy)
                        lineTo(cx + (cos(a1) * radius).toFloat(), cy + (sin(a1) * radius).toFloat())
                        lineTo(cx + (cos(a2) * radius).toFloat(), cy + (sin(a2) * radius).toFloat())
                        close()
                    }
                    canvas.drawPath(path, p)
                }
            }
            ProCoverPattern.ZIGZAG_WAVES -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sz * 0.006f
                val stepX = sz / 12f
                val amp = sz * 0.025f
                for (row in 0..9) {
                    val baseY = sz * (0.06f + row * 0.105f)
                    val path = Path().apply {
                        moveTo(0f, baseY)
                        for (c in 1..12) {
                            val py = if (c % 2 == 0) baseY else baseY + amp
                            lineTo(c * stepX, py)
                        }
                    }
                    canvas.drawPath(path, p)
                }
            }
            ProCoverPattern.DIAMOND_MESH -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = sz * 0.0035f
                val step = sz / 8f
                var offset = -sz.toFloat()
                while (offset <= sz * 2f) {
                    canvas.drawLine(offset, 0f, offset + sz, sz.toFloat(), p)
                    canvas.drawLine(offset, sz.toFloat(), offset + sz, 0f, p)
                    offset += step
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

    private fun sampleRegionLuminance(bmp: Bitmap, cx: Float, cy: Float, radius: Float, fallbackColor: Int): Double {
        return runCatching {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return@runCatching colorLuminance(fallbackColor)
            val offsets = floatArrayOf(-0.6f, 0f, 0.6f)
            var sum = 0.0
            var count = 0
            for (dy in offsets) {
                for (dx in offsets) {
                    val px = (cx + dx * radius).toInt().coerceIn(0, w - 1)
                    val py = (cy + dy * radius).toInt().coerceIn(0, h - 1)
                    sum += colorLuminance(bmp.getPixel(px, py))
                    count++
                }
            }
            if (count > 0) sum / count else colorLuminance(fallbackColor)
        }.getOrDefault(colorLuminance(fallbackColor))
    }

    private fun colorLuminance(color: Int): Double {
        return (0.299 * AndroidColor.red(color) + 0.587 * AndroidColor.green(color) + 0.114 * AndroidColor.blue(color)) / 255.0
    }

    private fun sampleCoverDominantColor(bmp: Bitmap, fallbackColor: Int): Int {
        return runCatching {
            val w = bmp.width
            val h = bmp.height
            if (w <= 4 || h <= 4) return@runCatching fallbackColor
            var bestColor = fallbackColor
            var bestScore = -1f
            val hsv = FloatArray(3)
            val steps = 7
            for (gy in 1..steps) {
                val py = (h * gy / (steps + 1)).coerceIn(0, h - 1)
                for (gx in 1..steps) {
                    val px = (w * gx / (steps + 1)).coerceIn(0, w - 1)
                    val c = bmp.getPixel(px, py)
                    AndroidColor.colorToHSV(c, hsv)
                    val score = hsv[1] * 0.72f + (if (hsv[2] in 0.25f..0.92f) 0.28f else 0.05f)
                    if (score > bestScore) {
                        bestScore = score
                        bestColor = c
                    }
                }
            }
            bestColor
        }.getOrDefault(fallbackColor)
    }

    private fun drawOmniBeatCornerMark(
        canvas: Canvas,
        renderedBitmap: Bitmap,
        sz: Int,
        coverStyle: ProCoverStyle,
        primaryColor: Int,
        secondaryColor: Int,
        accentColor: Int
    ) {
        // Adapt placement cleanly to each cover layout so frames, film holes & borders never overlap the mark
        val (cx, cy, r) = when (coverStyle) {
            ProCoverStyle.FILM_STRIP_CINEMA -> Triple(sz * 0.172f, sz * 0.125f, sz * 0.042f)
            ProCoverStyle.DUOTONE_MAGAZINE -> Triple(sz * 0.122f, sz * 0.122f, sz * 0.043f)
            ProCoverStyle.CD_JEWEL_CASE -> Triple(sz * 0.095f, sz * 0.072f, sz * 0.038f)
            ProCoverStyle.VINYL_RECORD_SLEEVE -> Triple(sz * 0.095f, sz * 0.074f, sz * 0.039f)
            ProCoverStyle.HALFTONE_POSTER -> Triple(sz * 0.155f, sz * 0.155f, sz * 0.044f)
            ProCoverStyle.MINIMAL_SWISS_GRID -> Triple(sz * 0.095f, sz * 0.215f, sz * 0.042f)
            else -> Triple(sz * 0.098f, sz * 0.098f, sz * 0.045f)
        }

        // Adapt vector finish to match each cover's visual aesthetic
        val monoStyle = when (coverStyle) {
            ProCoverStyle.VINYL_RECORD_SLEEVE,
            ProCoverStyle.CD_JEWEL_CASE,
            ProCoverStyle.AURORA_MESH_GRADIENT,
            ProCoverStyle.NEON_CYBER_FRAME,
            ProCoverStyle.ARCH_PORTAL_LUXE,
            ProCoverStyle.BLUR_GLASS_CARD,
            ProCoverStyle.FILM_STRIP_CINEMA,
            ProCoverStyle.WAVEFORM_AUDIO_ART -> OmniBeatMonoMarkStyle.GLASS_OUTLINE

            ProCoverStyle.CASSETTE_RETRO_TAPE,
            ProCoverStyle.POLAROID_GALLERY,
            ProCoverStyle.STICKER_SCRAPBOOK,
            ProCoverStyle.HALFTONE_POSTER -> OmniBeatMonoMarkStyle.RETRO_STAMP

            else -> OmniBeatMonoMarkStyle.SOLID_INVERTED
        }

        // For pure photo-mosaic / 35mm film covers, sample dominant tone from the actual photos so the logo matches them!
        val effectivePrimary = when (coverStyle) {
            ProCoverStyle.FOUR_TILE_MOSAIC,
            ProCoverStyle.FILM_STRIP_CINEMA -> sampleCoverDominantColor(renderedBitmap, primaryColor)
            else -> primaryColor
        }
        val effectiveAccent = when (coverStyle) {
            ProCoverStyle.FOUR_TILE_MOSAIC,
            ProCoverStyle.FILM_STRIP_CINEMA -> effectivePrimary
            else -> accentColor
        }

        // Sample actual pixels behind the emblem so contrast polarity always remains razor-sharp
        val localLum = sampleRegionLuminance(renderedBitmap, cx, cy, r * 1.15f, effectivePrimary)
        val isLightBg = localLum > 0.56

        drawOmniBeatVectorMarkMonochromeNative(
            canvas = canvas,
            cx = cx,
            cy = cy,
            radius = r,
            isLightBackground = isLightBg,
            style = monoStyle,
            primaryColorArgb = effectivePrimary,
            secondaryColorArgb = secondaryColor,
            accentColorArgb = effectiveAccent
        )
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
            ProCoverStyle.CLEAN_CUSTOM_PHOTO -> AndroidColor.WHITE
            else -> accentColor
        }

        val baseSize = when (recipe.style) {
            ProCoverStyle.SPOTIFY_CLEAN_BAR -> sz * 0.072f
            ProCoverStyle.POLAROID_GALLERY -> sz * 0.062f
            ProCoverStyle.VOGUE_MAGAZINE_COVER -> sz * 0.082f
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

        val maxTextW = if (recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR) sz * 0.78f else sz * 0.84f
        while (paint.measureText(title) > maxTextW && paint.textSize > sz * 0.042f) {
            paint.textSize *= 0.92f
        }

        val yTitle = when {
            recipe.style == ProCoverStyle.SPOTIFY_CLEAN_BAR -> sz * 0.855f
            recipe.style == ProCoverStyle.SPOTIFY_RADIO_3_CIRCLES -> sz * 0.895f
            recipe.style == ProCoverStyle.POLAROID_GALLERY -> sz * 0.79f
            recipe.style == ProCoverStyle.CASSETTE_RETRO_TAPE -> sz * 0.855f
            recipe.style == ProCoverStyle.FILM_STRIP_CINEMA -> sz * 0.885f
            recipe.style == ProCoverStyle.VOGUE_MAGAZINE_COVER -> sz * 0.845f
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
 * 22 Cover Styles + Upload Your Own Gallery Photo + 100% Precision Artist Cutout Controls +
 * 24 Studio Palettes + 10 Patterns + Typography + Image Filters + 1024px PNG Export.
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
    var editorTab by remember { mutableIntStateOf(0) } // 0=Style, 1=Colors/Pattern, 2=Photo/Upload/Cutout, 3=Text/FX
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var isImportingPhoto by remember { mutableStateOf(false) }
    var uploadedBitmap by remember(playlist.id) { mutableStateOf<Bitmap?>(null) }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { pickedUri ->
        if (pickedUri != null) {
            isImportingPhoto = true
            scope.launch {
                val savedPath = PlaylistProCoverStore.importGalleryPhotoToLocalFile(context, playlist.id, pickedUri)
                if (!savedPath.isNullOrBlank()) {
                    val decoded = ProCoverStudioRenderer.loadBitmapFromUrl(context, savedPath, sizePx = 720)
                    uploadedBitmap = decoded
                    recipe = recipe.copy(
                        customUploadedPhotoPath = savedPath,
                        selectedPhotoUrl = savedPath
                    )
                    vm.notifyStatus(str.t("התמונה הועלתה בהצלחה!", "Photo uploaded!"))
                } else {
                    vm.notifyStatus(str.t("לא ניתן היה לטעון את התמונה", "Could not load selected photo"))
                }
                isImportingPhoto = false
            }
        }
    }

    val availablePhotoUrls = remember(playlist.id, playlist.tracks) {
        buildList {
            if (playlist.coverUrl.isNotBlank()) add(playlist.coverUrl)
            playlist.tracks.forEach { if (it.artworkUrl.isNotBlank()) add(it.artworkUrl) }
        }.distinct().take(12)
    }

    var loadedBitmaps by remember(playlist.id) { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }

    LaunchedEffect(recipe.customUploadedPhotoPath) {
        val upPath = recipe.customUploadedPhotoPath
        if (upPath.isNotBlank() && File(upPath).exists()) {
            uploadedBitmap = ProCoverStudioRenderer.loadBitmapFromUrl(context, upPath, sizePx = 720)
        } else if (upPath.isBlank()) {
            uploadedBitmap = null
        }
    }

    LaunchedEffect(availablePhotoUrls) {
        val fetched = coroutineScope {
            availablePhotoUrls.take(6).map { url ->
                async { url to ProCoverStudioRenderer.loadBitmapFromUrl(context, url, sizePx = 540) }
            }.awaitAll().mapNotNull { (u, b) -> if (b != null) u to b else null }.toMap()
        }
        loadedBitmaps = fetched
    }

    // Live debounced high-speed preview re-render whenever recipe or photos change
    LaunchedEffect(recipe, loadedBitmaps, uploadedBitmap) {
        isRendering = true
        delay(110L)
        val orderedPhotos = buildList<Bitmap> {
            val customPath = recipe.customUploadedPhotoPath
            val upBmp = uploadedBitmap
            if (customPath.isNotBlank() && recipe.selectedPhotoUrl == customPath && upBmp != null) {
                add(upBmp)
            }
            loadedBitmaps[recipe.selectedPhotoUrl]?.let { if (it !in this) add(it) }
            if (customPath.isNotBlank() && upBmp != null && upBmp !in this) {
                add(upBmp)
            }
            availablePhotoUrls.forEach { u ->
                if (u != recipe.selectedPhotoUrl) loadedBitmaps[u]?.let { if (it !in this) add(it) }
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

    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.AutoFixHigh, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        str.t("סטודיו עטיפות Pro (${ProCoverStyle.entries.size} סגנונות)", "Cover Studio Pro (${ProCoverStyle.entries.size} Styles)"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val randStyle = ProCoverStyle.entries.random()
                            val randPal = ProCoverStudioRenderer.curatedPalettes.random()
                            val randPat = ProCoverPattern.entries.random()
                            recipe = recipe.copy(
                                style = randStyle,
                                primaryHex = randPal.primaryHex,
                                secondaryHex = randPal.secondaryHex,
                                accentHex = randPal.accentHex,
                                pattern = randPat
                            )
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Casino, str.t("אקראי", "Randomize"), tint = SpotifyGreen, modifier = Modifier.size(20.dp))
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
            }

            Spacer(Modifier.height(8.dp))

            // Live Square Cover Preview
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(214.dp)
                    .then(
                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintStrength = 0.16f)
                        else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyCard)
                    ),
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
                if (isRendering || isImportingPhoto) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.34f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Quick 1-Tap Upload My Own Photo Bar (always accessible from any tab!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        galleryPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isImportingPhoto,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.2.dp, SpotifyGreen.copy(alpha = 0.75f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (recipe.customUploadedPhotoPath.isNotBlank()) {
                            str.t("החלף תמונה מהגלריה", "Change Gallery Photo")
                        } else {
                            str.t("העלה תמונה משלי מהגלריה", "Upload My Own Photo")
                        },
                        color = SpotifyWhite,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (recipe.customUploadedPhotoPath.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            uploadedBitmap = null
                            recipe = recipe.copy(
                                customUploadedPhotoPath = "",
                                selectedPhotoUrl = availablePhotoUrls.firstOrNull().orEmpty()
                            )
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 4 Editor Section Tabs
            val tabs = listOf(
                str.t("עיצובים (${ProCoverStyle.entries.size})", "Styles (${ProCoverStyle.entries.size})"),
                str.t("צבע ורקע", "Colors"),
                str.t("תמונה וחיתוך", "Photo & Cutout"),
                str.t("טקסט ופילטרים", "Text & FX")
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tabs) { idx, lbl ->
                    val sel = editorTab == idx
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .clickable { editorTab = idx }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(lbl, color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            when (editorTab) {
                0 -> {
                    // All 22 Cover Art Styles Grid
                    ProCoverStyle.entries.chunked(3).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { st ->
                                val sel = recipe.style == st
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (lg.isActive) {
                                                Modifier.liquidGlassCard(
                                                    cornerRadius = 14.dp,
                                                    tintColor = if (sel) lgAccent() else Color.White,
                                                    tintStrength = if (sel) 0.32f else 0.10f,
                                                    activeGlow = sel
                                                )
                                            } else {
                                                Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (sel) SpotifyGreen else SpotifyCard)
                                            }
                                        )
                                        .clickable { recipe = recipe.copy(style = st) }
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = st.label(isEn),
                                        color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                                        fontSize = 10.8.sp,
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
                    // 24 Curated Palettes
                    Text(str.t("פלטת צבעים (${ProCoverStudioRenderer.curatedPalettes.size}):", "Color Palette (${ProCoverStudioRenderer.curatedPalettes.size}):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                    Text(str.t("תבנית רקע (${ProCoverPattern.entries.size}):", "Background Pattern (${ProCoverPattern.entries.size}):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                    // Photo Picker: Custom Uploaded Photo + Track Artwork
                    Text(str.t("בחר תמונה מהגלריה או משירי הפלייליסט:", "Choose Gallery Photo or Track Artwork:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "upload_tile") {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.18f))
                                    .border(1.5.dp, SpotifyGreen, RoundedCornerShape(10.dp))
                                    .clickable {
                                        galleryPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.AddPhotoAlternate, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                                    Text(str.t("העלה", "Upload"), color = SpotifyGreen, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                        if (recipe.customUploadedPhotoPath.isNotBlank() && uploadedBitmap != null) {
                            item(key = "custom_uploaded_preview") {
                                val sel = recipe.selectedPhotoUrl == recipe.customUploadedPhotoPath
                                Box(
                                    modifier = Modifier
                                        .size(62.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .then(if (sel) Modifier.border(2.5.dp, SpotifyGreen, RoundedCornerShape(10.dp)) else Modifier)
                                        .clickable { recipe = recipe.copy(selectedPhotoUrl = recipe.customUploadedPhotoPath) }
                                ) {
                                    uploadedBitmap?.let { bmp ->
                                        Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .padding(vertical = 1.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(str.t("שלי", "Mine"), color = SpotifyGreen, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        items(availablePhotoUrls) { url ->
                            val sel = recipe.selectedPhotoUrl == url
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(if (sel) Modifier.border(2.5.dp, SpotifyGreen, RoundedCornerShape(10.dp)) else Modifier)
                                    .clickable { recipe = recipe.copy(selectedPhotoUrl = url) }
                            ) {
                                ArtworkImage(url, null, Modifier.fillMaxSize(), targetSizePx = 140)
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f) else Modifier),
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                        shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ContentCut, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("כיוונון חיתוך דמות מרקע (Precision Cutout)", "Precision Subject Cutout Tuning"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
                                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(str.t("הסרת הילת צבע רקע (Anti-Halo)", "Halo Color Decontamination"), color = SpotifyWhite, fontSize = 12.5.sp)
                                Switch(
                                    checked = recipe.cutoutDecontaminateHalo,
                                    onCheckedChange = { recipe = recipe.copy(cutoutDecontaminateHalo = it, style = ProCoverStyle.ARTIST_CUTOUT_STUDIO) },
                                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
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
                        label = { Text(str.t("כותרת על העטיפה (השאר ריק לתמונה נקייה)", "Cover Title (blank for pure photo)")) },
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
                            label = { Text(str.t("תג / כותרת מגזין", "Badge / Masthead")) },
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(str.t("הצג סמל OmniBeat בפינה", "Show OmniBeat Corner Mark"), color = SpotifyWhite, fontSize = 12.5.sp)
                        Switch(
                            checked = recipe.showSonifyMark,
                            onCheckedChange = { recipe = recipe.copy(showSonifyMark = it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }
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
                        val orderedPhotos = buildList<Bitmap> {
                            val customPath = recipe.customUploadedPhotoPath
                            val upBmp = uploadedBitmap
                            if (customPath.isNotBlank() && recipe.selectedPhotoUrl == customPath) {
                                ProCoverStudioRenderer.loadBitmapFromUrl(context, customPath, sizePx = 1024)?.let { add(it) }
                            }
                            loadedBitmaps[recipe.selectedPhotoUrl]?.let { if (it !in this) add(it) }
                            if (customPath.isNotBlank() && upBmp != null && upBmp !in this) {
                                add(upBmp)
                            }
                            availablePhotoUrls.forEach { u ->
                                if (u != recipe.selectedPhotoUrl) loadedBitmaps[u]?.let { if (it !in this) add(it) }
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
                enabled = !isSaving && !isImportingPhoto,
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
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
