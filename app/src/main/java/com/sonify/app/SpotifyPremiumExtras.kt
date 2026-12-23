@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Tracks repeated rebuffer stalls in a sliding window so ExoPlayer can auto-recover
 * from throttled YouTube streams before the user hears choppy/stuttering audio.
 */
class StreamStutterGuard {
    private val stallTimestamps = ArrayDeque<Long>()
    @Volatile private var lastRecoveryMs: Long = 0L

    @Synchronized
    fun reset() {
        stallTimestamps.clear()
    }

    @Synchronized
    fun recordBufferStallAndShouldRecover(nowMs: Long = System.currentTimeMillis()): Boolean {
        while (stallTimestamps.isNotEmpty() && nowMs - stallTimestamps.first() > 22_000L) {
            stallTimestamps.removeFirst()
        }
        stallTimestamps.addLast(nowMs)
        if (stallTimestamps.size >= 3 && (nowMs - lastRecoveryMs) > 25_000L) {
            lastRecoveryMs = nowMs
            stallTimestamps.clear()
            return true
        }
        return false
    }
}

/**
 * Spotify Premium 30-Day Song Snooze Manager.
 */
object SnoozeTrackHelper {
    const val SNOOZE_DURATION_MS: Long = 30L * 24L * 60L * 60L * 1000L

    fun pruneExpired(map: Map<String, Long>, nowMs: Long = System.currentTimeMillis()): Map<String, Long> =
        map.filterValues { expiry -> expiry > nowMs }

    fun isSnoozed(trackId: String, map: Map<String, Long>, nowMs: Long = System.currentTimeMillis()): Boolean =
        (map[trackId] ?: 0L) > nowMs

    fun remainingDays(trackId: String, map: Map<String, Long>, nowMs: Long = System.currentTimeMillis()): Int {
        val rem = (map[trackId] ?: 0L) - nowMs
        if (rem <= 0L) return 0
        return TimeUnit.MILLISECONDS.toDays(rem).toInt().coerceAtLeast(1)
    }

    fun encode(map: Map<String, Long>): String {
        val obj = JSONObject()
        pruneExpired(map).forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    fun decode(raw: String): Map<String, Long> = runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, Long>()
        val now = System.currentTimeMillis()
        obj.keys().forEach { k ->
            val v = obj.optLong(k, 0L)
            if (v > now) out[k] = v
        }
        out
    }.getOrDefault(emptyMap())
}

/**
 * Spotify Premium Style Lyrics Quote Card PNG Renderer & Sharer.
 * Uses MediaStore on Android 10+ (zero permissions, zero FileProvider crashes) with clean text fallback.
 */
object LyricsQuoteCardExporter {

    suspend fun renderAndShareCard(
        context: Context,
        track: Track,
        selectedLines: List<String>,
        bgStartHex: Int,
        bgEndHex: Int,
        isEn: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanLines = selectedLines.map { it.trim() }.filter { it.isNotBlank() }.take(4)
        if (cleanLines.isEmpty()) return@withContext false

        val bmp = renderCardBitmap(track, cleanLines, bgStartHex, bgEndHex)
        val sharedImage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "sonify_lyrics_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OmniBeat")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 96, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, "\"${cleanLines.joinToString(" / ")}\"\n— ${track.title} • ${track.artist}")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(Intent.createChooser(intent, if (isEn) "Share Lyrics Card" else "שתף כרטיס מילים"))
                }
                true
            }.getOrDefault(false)
        } else false

        if (!sharedImage) {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "\"${cleanLines.joinToString("\n")}\"\n\n${track.title} - ${track.artist}\n${SonifyShareLinks.trackUrl(track)}"
                )
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(fallback, if (isEn) "Share Lyrics" else "שתף מילים"))
            }
        }
        bmp.recycle()
        true
    }

    private fun renderCardBitmap(track: Track, lines: List<String>, startHex: Int, endHex: Int): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), startHex, endHex, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 48f, 48f, bgPaint)

        // Subtle glass overlay frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x22000000
        }
        canvas.drawRoundRect(RectF(56f, 56f, w - 56f, h - 56f), 44f, 44f, framePaint)

        // Header: Track Title & Artist
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(track.title.take(34), 104f, 168f, titlePaint)
        canvas.drawText(track.artist.take(38), 104f, 222f, artistPaint)

        // Quote Lines (Auto RTL/LTR via StaticLayout)
        val quoteText = lines.joinToString("\n\n")
        val hasRtl = quoteText.any { it in '\u0590'..'\u06FF' }
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = if (quoteText.length > 130) 54f else 66f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val layoutWidth = w - 208
        val alignment = if (hasRtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
        val staticLayout = StaticLayout.Builder.obtain(quoteText, 0, quoteText.length, quotePaint, layoutWidth)
            .setAlignment(alignment)
            .setLineSpacing(12f, 1.08f)
            .setMaxLines(10)
            .build()

        canvas.save()
        val quoteTop = (340f + ((h - 560f - staticLayout.height) / 2f).coerceAtLeast(0f))
        canvas.translate(104f, quoteTop)
        staticLayout.draw(canvas)
        canvas.restore()

        // Footer Sonify Brand Pill
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = omniBeatGlassSafeColorInt(0xFF1DB954.toInt()) }
        canvas.drawCircle(124f, h - 134f, 18f, pillPaint)
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("OmniBeat", 158f, h - 122f, brandPaint)

        return bmp
    }
}

/**
 * Interactive Spotify-Style Lyrics Quote Card Share Sheet.
 */
@Composable
fun LyricsQuoteCardShareSheet(
    track: Track,
    lyrics: List<LyricLine>,
    accentHex: Long,
    str: AppStrings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themes = remember(accentHex) {
        listOf(
            accentHex.toInt() to omniBeatGlassSafeColorInt(0xFF101816.toInt()),
            omniBeatGlassSafeColorInt(0xFF1DB954.toInt()) to omniBeatGlassSafeColorInt(0xFF0A3D24.toInt()),
            0xFFE8115B.toInt() to 0xFF4A0A26.toInt(),
            0xFF450AF5.toInt() to 0xFF15103B.toInt(),
            0xFFD84000.toInt() to 0xFF3E1405.toInt()
        )
    }
    var selectedThemeIdx by remember { mutableIntStateOf(0) }
    var selectedIndices by remember(track.id) { mutableStateOf(setOf(0, 1).filter { it < lyrics.size }.toSet()) }
    var isExporting by remember { mutableStateOf(false) }
    val lg = LocalLiquidGlass.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Text(str.t("שתף כרטיס מילים (OmniBeat)", "Share Lyrics Card"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text(str.t("בחר עד 4 שורות לשיתוף כתמונה מעוצבת", "Pick up to 4 lines to share as an HD card"), color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))

            // Color Theme Picker
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(themes) { idx, (startC, endC) ->
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(startC), Color(endC))))
                            .then(if (selectedThemeIdx == idx) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
                            .clickable { selectedThemeIdx = idx }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Live Card Preview
            val (startC, endC) = themes[selectedThemeIdx]
            val pickedLines = selectedIndices.sorted().mapNotNull { lyrics.getOrNull(it)?.text }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(startC), Color(endC))))
                    .padding(16.dp)
            ) {
                Column {
                    Text(track.title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (pickedLines.isEmpty()) str.t("בחר שורות למטה...", "Select lines below...") else pickedLines.joinToString("\n"),
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                        lineHeight = 22.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("● OmniBeat", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Selectable Lyric Lines
            LazyColumn(modifier = Modifier.heightIn(max = 210.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(lyrics.take(60)) { idx, line ->
                    val chosen = idx in selectedIndices
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) {
                                    Modifier.liquidGlassCard(
                                        cornerRadius = 12.dp,
                                        tintColor = if (chosen) lgAccent() else Color.White,
                                        tintStrength = if (chosen) 0.26f else 0.08f,
                                        activeGlow = chosen
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (chosen) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                                }
                            )
                            .clickable {
                                selectedIndices = when {
                                    chosen -> selectedIndices - idx
                                    selectedIndices.size < 4 -> selectedIndices + idx
                                    else -> (selectedIndices.drop(1) + idx).toSet()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(line.text, color = if (chosen) SpotifyGreen else SpotifyWhite, fontSize = 13.sp, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        if (chosen) Icon(Icons.Rounded.CheckCircle, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (pickedLines.isEmpty() || isExporting) return@Button
                    isExporting = true
                    scope.launch {
                        LyricsQuoteCardExporter.renderAndShareCard(context, track, pickedLines, startC, endC, str.isEn)
                        isExporting = false
                        onDismiss()
                    }
                },
                enabled = pickedLines.isNotEmpty() && !isExporting,
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                if (isExporting) CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                else {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("שתף כרטיס מילים כתמונה", "Share Quote Card Image"), fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * Spotify Premium "Sound Capsule" / Listening Insights Card for Stats & Profile.
 */
@Composable
fun SoundCapsuleSummaryCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val totalMin = (state.stats.totalListeningMs / 60_000L).coerceAtLeast(0L)
    val topArtists = remember(state.stats.artistPlayCounts) {
        state.stats.artistPlayCounts.entries
            .filter { !it.key.contains("unknown", true) && it.key != "אמן לא ידוע" }
            .sortedByDescending { it.value }
            .take(5)
    }
    val persona = remember(totalMin, topArtists.size, state.likedTracks.size) {
        when {
            topArtists.size >= 5 && state.likedTracks.size >= 25 -> str.t("חוקר סאונד מתקדם", "Sound Explorer")
            totalMin >= 120 -> str.t("מאזין מסור", "Dedicated Listener")
            else -> str.t("בונה פסקול אישי", "Soundtrack Builder")
        }
    }

    val lg = LocalLiquidGlass.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = lgAccent(), tintStrength = 0.24f, activeGlow = true)
                else Modifier
            ),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier
                    else Modifier.background(Brush.linearGradient(listOf(omniBeatGlassGradientStop(Color(0xFF1D4D35), isEnd = false), Color(0xFF15192B))))
                )
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SOUND CAPSULE", color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(persona, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = str.t("$totalMin דקות האזנה • ${state.likedTracks.size} שירים שאהבת", "$totalMin min listened • ${state.likedTracks.size} liked tracks"),
                color = SpotifyWhite,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${str.t("האמנים המובילים שלך:", "Your top artists:")} ${topArtists.take(3).joinToString(" • ") { it.key }}",
                    color = SpotifyWhite.copy(alpha = 0.82f),
                    fontSize = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.snoozedTracks.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = str.t("${state.snoozedTracks.size} שירים מושהים ל-30 יום", "${state.snoozedTracks.size} tracks snoozed for 30 days"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp
                )
            }
            if (state.queue.size >= 2) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { vm.saveCurrentQueueAsPlaylist() },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("שמור את תור ההשמעה כפלייליסט", "Save Current Queue as Playlist"), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }
        }
    }
}
