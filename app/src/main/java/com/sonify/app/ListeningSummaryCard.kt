@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class ListeningSummaryTheme(
    val labelHe: String,
    val labelEn: String,
    val topHex: Long,
    val bottomHex: Long,
    val accentHex: Long
) {
    SONIFY_EMERALD("ירוק אולפן", "Studio Emerald", 0xFF1DB954, 0xFF0A1612, 0xFF1DB954),
    AURORA_VIOLET("סגול אורורה", "Aurora Violet", 0xFF8B3DFF, 0xFF120B24, 0xFFB388FF),
    OCEAN_CYAN("אוקיינוס סייבר", "Ocean Cyan", 0xFF00B4D8, 0xFF071624, 0xFF48CAE4),
    SUNSET_AMBER("שקיעה חמה", "Warm Amber", 0xFFFF6B35, 0xFF1F0E0A, 0xFFFF9E6D),
    GRAPHITE_MONO("גרפיט נקי", "Clean Graphite", 0xFF3A3E47, 0xFF101114, 0xFFFFFFFF);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class ListeningSummarySnapshot(
    val userName: String,
    val totalMinutes: Long,
    val totalTracksPlayed: Int,
    val topArtists: List<Pair<String, Int>>,
    val topTracks: List<Pair<String, Int>>,
    val playlistCount: Int,
    val likedCount: Int,
    val offlineCount: Int
)

/**
 * Renders a crisp, emoji-free, smooth-gradient Listening Summary Card PNG (1080x1350)
 * and saves it to internal cache + Android Pictures/Sonify for sharing or viewing.
 */
object ListeningSummaryCardEngine {

    fun buildSnapshot(state: UiState): ListeningSummarySnapshot {
        val isEn = state.strings.isEn
        val totalMin = (state.stats.totalListeningMs / 60_000L).coerceAtLeast(0L)
        val totalPlayed = state.stats.trackPlayCounts.values.sum().coerceAtLeast(state.recentTracks.size)

        val artistCounts = linkedMapOf<String, Int>()
        state.stats.artistPlayCounts.entries
            .sortedByDescending { it.value }
            .filter { it.key.isNotBlank() && !it.key.equals("YouTube", true) && !it.key.contains("unknown", true) }
            .take(5)
            .forEach { (k, v) -> artistCounts[k] = v }

        if (artistCounts.isEmpty()) {
            (state.recentTracks + state.likedTracks)
                .map { it.artist.trim() }
                .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.contains("unknown", true) }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(5)
                .forEach { (k, v) -> artistCounts[k] = v }
        }

        val trackById = (state.recentTracks + state.likedTracks + state.playlists.flatMap { it.tracks })
            .associateBy { it.id }

        val topTracksList = if (state.stats.trackPlayCounts.isNotEmpty()) {
            state.stats.trackPlayCounts.entries
                .sortedByDescending { it.value }
                .take(5)
                .mapNotNull { (id, cnt) ->
                    val t = trackById[id]
                    if (t != null) "${t.title} — ${t.artist}" to cnt else null
                }
        } else {
            state.recentTracks.take(5).map { "${it.title} — ${it.artist}" to 1 }
        }

        val fallbackName = if (isEn) "Listener" else "מאזין"
        return ListeningSummarySnapshot(
            userName = state.settings.jamUserDisplayName.trim().ifBlank { fallbackName },
            totalMinutes = totalMin,
            totalTracksPlayed = totalPlayed,
            topArtists = artistCounts.entries.map { it.key to it.value },
            topTracks = topTracksList,
            playlistCount = state.playlists.size,
            likedCount = state.likedTracks.size,
            offlineCount = state.offlineTrackIds.size
        )
    }

    fun renderCardBitmap(
        snapshot: ListeningSummarySnapshot,
        theme: ListeningSummaryTheme,
        isEn: Boolean
    ): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val topCol = theme.topHex.toInt()
        val botCol = theme.bottomHex.toInt()
        val accCol = theme.accentHex.toInt()

        // Smooth multi-stop background gradient (zero harsh banding)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    blend(topCol, botCol, 0.35f),
                    blend(topCol, botCol, 0.78f),
                    botCol
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Soft ambient radial glow in upper corner
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.82f, h * 0.16f, w * 0.65f,
                AndroidColor.argb(95, AndroidColor.red(accCol), AndroidColor.green(accCol), AndroidColor.blue(accCol)),
                AndroidColor.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        c.drawCircle(w * 0.82f, h * 0.16f, w * 0.65f, glowPaint)

        // Clean minimalist vector emblem (3 smooth arcs — no emojis)
        val markCx = 112f
        val markCy = 118f
        c.drawCircle(markCx, markCy, 34f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accCol })
        val waveP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(14, 15, 18)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 5f
        }
        c.drawArc(RectF(markCx - 18f, markCy - 14f, markCx + 18f, markCy + 6f), 205f, 130f, false, waveP)
        c.drawArc(RectF(markCx - 13f, markCy - 3f, markCx + 13f, markCy + 14f), 205f, 130f, false, waveP)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        c.drawText("OMNIBEAT", 162f, 130f, brandPaint)

        // Main title & user name
        val titleStr = if (isEn) "LISTENING SUMMARY" else "סיכום האזנה אישי"
        c.drawText(
            titleStr,
            72f,
            235f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accCol
                textSize = 30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                letterSpacing = 0.06f
            }
        )

        c.drawText(
            snapshot.userName.take(28),
            72f,
            312f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textSize = 68f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        )

        // Two clean KPI metric cards (Minutes & Tracks)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(135, 22, 24, 30)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(65, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val leftKpi = RectF(72f, 355f, 522f, 515f)
        val rightKpi = RectF(558f, 355f, 1008f, 515f)
        c.drawRoundRect(leftKpi, 28f, 28f, cardPaint)
        c.drawRoundRect(leftKpi, 28f, 28f, borderPaint)
        c.drawRoundRect(rightKpi, 28f, 28f, cardPaint)
        c.drawRoundRect(rightKpi, 28f, 28f, borderPaint)

        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accCol
            textSize = 54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(215, 220, 224, 232)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val hoursStr = if (snapshot.totalMinutes >= 60L) {
            val hVal = snapshot.totalMinutes / 60L
            val mVal = snapshot.totalMinutes % 60L
            "${hVal}h ${mVal}m"
        } else "${snapshot.totalMinutes}m"

        c.drawText(hoursStr, leftKpi.left + 32f, leftKpi.top + 74f, numPaint)
        c.drawText(
            if (isEn) "Total Listening Time" else "זמן האזנה מצטבר",
            leftKpi.left + 32f,
            leftKpi.top + 122f,
            lblPaint
        )

        c.drawText("${snapshot.totalTracksPlayed}", rightKpi.left + 32f, rightKpi.top + 74f, numPaint)
        c.drawText(
            if (isEn) "Tracks Played" else "השמעות שירים",
            rightKpi.left + 32f,
            rightKpi.top + 122f,
            lblPaint
        )

        // Top Artists list section
        val secPanel = RectF(72f, 550f, 1008f, 895f)
        c.drawRoundRect(secPanel, 28f, 28f, cardPaint)
        c.drawRoundRect(secPanel, 28f, 28f, borderPaint)

        c.drawText(
            if (isEn) "TOP ARTISTS" else "אמנים מובילים",
            secPanel.left + 32f,
            secPanel.top + 56f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accCol
                textSize = 26f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        )

        val rowNameP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rowCountP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(190, 200, 205, 215)
            textSize = 26f
            textAlign = Paint.Align.RIGHT
        }

        if (snapshot.topArtists.isEmpty()) {
            c.drawText(
                if (isEn) "Start listening to build your top artists" else "התחל להאזין כדי לבנות את האמנים המובילים שלך",
                secPanel.left + 32f,
                secPanel.top + 135f,
                lblPaint
            )
        } else {
            snapshot.topArtists.take(4).forEachIndexed { i, (artist, cnt) ->
                val yPos = secPanel.top + 115f + i * 64f
                c.drawText("#${i + 1}  ${artist.take(32)}", secPanel.left + 32f, yPos, rowNameP)
                c.drawText(
                    if (isEn) "$cnt plays" else "$cnt השמעות",
                    secPanel.right - 32f,
                    yPos,
                    rowCountP
                )
            }
        }

        // Top Tracks / Library summary footer card
        val tracksPanel = RectF(72f, 925f, 1008f, 1215f)
        c.drawRoundRect(tracksPanel, 28f, 28f, cardPaint)
        c.drawRoundRect(tracksPanel, 28f, 28f, borderPaint)

        c.drawText(
            if (isEn) "MOST PLAYED TRACKS" else "שירים מושמעים ביותר",
            tracksPanel.left + 32f,
            tracksPanel.top + 54f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accCol
                textSize = 26f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        )

        if (snapshot.topTracks.isEmpty()) {
            c.drawText(
                if (isEn) "Your favorite tracks will appear here" else "השירים המושמעים שלך יופיעו כאן",
                tracksPanel.left + 32f,
                tracksPanel.top + 125f,
                lblPaint
            )
        } else {
            snapshot.topTracks.take(3).forEachIndexed { i, (tLabel, cnt) ->
                val yPos = tracksPanel.top + 112f + i * 58f
                c.drawText("${i + 1}. ${tLabel.take(38)}", tracksPanel.left + 32f, yPos, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.WHITE
                    textSize = 28f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                c.drawText("${cnt}x", tracksPanel.right - 32f, yPos, rowCountP)
            }
        }

        // Footer library stats line
        val libSummary = if (isEn) {
            "Playlists: ${snapshot.playlistCount}  •  Liked: ${snapshot.likedCount}  •  Offline: ${snapshot.offlineCount}"
        } else {
            "פלייליסטים: ${snapshot.playlistCount}  •  אהובים: ${snapshot.likedCount}  •  אופליין: ${snapshot.offlineCount}"
        }
        c.drawText(
            libSummary,
            w * 0.5f,
            1285f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(185, 220, 224, 232)
                textSize = 24f
                textAlign = Paint.Align.CENTER
            }
        )

        return bmp
    }

    suspend fun saveCardToCacheAndGallery(
        context: Context,
        bitmap: Bitmap,
        saveToGallery: Boolean = false
    ): Pair<File?, Uri?> = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "listening_cards").apply { if (!exists()) mkdirs() }
        val file = File(cacheDir, "sonify_summary_card.png")
        val tmp = File(cacheDir, "sonify_summary_card.tmp")
        val ok = runCatching {
            FileOutputStream(tmp).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 96, fos)
                fos.flush()
            }
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        }.getOrDefault(false)
        if (!ok || !file.exists()) return@withContext null to null

        var galleryUri: Uri? = null
        if (saveToGallery) {
            galleryUri = runCatching {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Sonify_Listening_Card_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OmniBeat")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (itemUri != null) {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        file.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(itemUri, values, null, null)
                    }
                }
                itemUri
            }.getOrNull()
        }

        file to galleryUri
    }

    fun shareCardFile(context: Context, file: File, isEn: Boolean): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(
                intent,
                if (isEn) "Share Listening Summary Card" else "שתף כרטיס נתוני האזנה"
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun blend(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return AndroidColor.rgb(
            (AndroidColor.red(c1) * inv + AndroidColor.red(c2) * ratio).toInt(),
            (AndroidColor.green(c1) * inv + AndroidColor.green(c2) * ratio).toInt(),
            (AndroidColor.blue(c1) * inv + AndroidColor.blue(c2) * ratio).toInt()
        )
    }
}

@Composable
fun ListeningSummaryCardSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    var selectedTheme by remember { mutableStateOf(ListeningSummaryTheme.SONIFY_EMERALD) }
    val snapshot = remember(state.stats, state.recentTracks, state.likedTracks, state.playlists, state.offlineTrackIds, state.settings.jamUserDisplayName, isEn) {
        ListeningSummaryCardEngine.buildSnapshot(state)
    }
    val cardBitmap by produceState<Bitmap?>(initialValue = null, key1 = selectedTheme, key2 = snapshot) {
        value = withContext(Dispatchers.Default) {
            ListeningSummaryCardEngine.renderCardBitmap(snapshot, selectedTheme, isEn)
        }
    }

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                str.t("כרטיס נתוני האזנה", "Listening Summary Card"),
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 19.sp
            )
            Text(
                str.t("עיצוב נקי עם גרדיאנט חלק וללא אימוג'ים", "Clean gradient card with crisp typography"),
                color = SpotifySubtle,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .width(240.dp)
                    .height(300.dp)
                    .then(
                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp).liquidGlassTopBevel(20.dp)
                        else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifyCard)
                    ),
                contentAlignment = Alignment.Center
            ) {
                val bmp = cardBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                }
            }

            Spacer(Modifier.height(14.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(ListeningSummaryTheme.entries) { th ->
                    val sel = selectedTheme == th
                    Row(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .clickable { selectedTheme = th }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(th.topHex))
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            th.label(isEn),
                            color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val bmp = cardBitmap ?: return@OutlinedButton
                        scope.launch {
                            val (_, uri) = ListeningSummaryCardEngine.saveCardToCacheAndGallery(context, bmp, saveToGallery = true)
                            vm.notifyStatus(
                                if (uri != null) str.t("הכרטיס נשמר לתמונות (OmniBeat)", "Saved to Pictures/OmniBeat")
                                else str.t("נשמר במטמון האפליקציה", "Saved to app cache")
                            )
                        }
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שמור תמונה", "Save PNG"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }

                Button(
                    onClick = {
                        val bmp = cardBitmap ?: return@Button
                        scope.launch {
                            val (file, _) = ListeningSummaryCardEngine.saveCardToCacheAndGallery(context, bmp, saveToGallery = false)
                            if (file != null) {
                                val shared = ListeningSummaryCardEngine.shareCardFile(context, file, isEn)
                                if (!shared) vm.notifyStatus(str.t("לא ניתן היה לפתוח שיתוף", "Could not open share sheet"))
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שתף כרטיס", "Share Card"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
            }
        }
    }
} 
