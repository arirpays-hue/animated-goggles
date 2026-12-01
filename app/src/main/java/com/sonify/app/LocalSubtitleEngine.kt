@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

enum class SubtitleColorPreset(val labelHe: String, val labelEn: String, val colorHex: Long) {
    WHITE("לבן", "White", 0xFFFFFFFF),
    YELLOW("צהוב קולנוע", "Cinema Yellow", 0xFFFFEB3B),
    GREEN("ירוק", "Green", 0xFF1DB954),
    CYAN("תכלת", "Cyan", 0xFF4DD0E1);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class SubtitleDisplayConfig(
    val enabled: Boolean = true,
    val fontSizeSp: Float = 18f,
    val offsetMs: Long = 0L,
    val colorPreset: SubtitleColorPreset = SubtitleColorPreset.WHITE
)

object LocalSubtitleParser {
    private val timeRegex = Regex("""(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[.,](\d{1,3})""")
    private val htmlTagRegex = Regex("""<[^>]+>""")

    suspend fun loadFromUri(context: Context, uri: Uri): List<LocalSubtitleCue> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.applicationContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@withContext emptyList()
            parse(raw)
        }.getOrDefault(emptyList())
    }

    fun parse(rawText: String): List<LocalSubtitleCue> {
        val cleaned = rawText.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n")
        val blocks = cleaned.split(Regex("\n\\s*\n"))
        val cues = mutableListOf<LocalSubtitleCue>()

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue
            val m = timeRegex.find(lines[timeLineIdx]) ?: continue

            val startMs = toMillis(
                m.groupValues[1].toLongOrNull() ?: 0L,
                m.groupValues[2].toLongOrNull() ?: 0L,
                m.groupValues[3].toLongOrNull() ?: 0L,
                m.groupValues[4]
            )
            val endMs = toMillis(
                m.groupValues[5].toLongOrNull() ?: 0L,
                m.groupValues[6].toLongOrNull() ?: 0L,
                m.groupValues[7].toLongOrNull() ?: 0L,
                m.groupValues[8]
            )
            val textLines = lines.drop(timeLineIdx + 1)
                .map { it.replace(htmlTagRegex, "").trim() }
                .filter { it.isNotBlank() }
            if (textLines.isNotEmpty() && endMs > startMs) {
                cues.add(LocalSubtitleCue(startMs, endMs, textLines.joinToString("\n")))
            }
        }
        return cues.sortedBy { it.startMs }
    }

    fun findActiveCue(cues: List<LocalSubtitleCue>, positionMs: Long, offsetMs: Long): String? {
        if (cues.isEmpty()) return null
        val adjusted = positionMs + offsetMs
        return cues.firstOrNull { adjusted in it.startMs..it.endMs }?.text
    }

    private fun toMillis(h: Long, m: Long, s: Long, fracRaw: String): Long {
        val ms = when (fracRaw.length) {
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }
}

@Composable
fun CinemaSubtitleOverlay(
    text: String?,
    config: SubtitleDisplayConfig,
    modifier: Modifier = Modifier
) {
    if (!config.enabled || text.isNullOrBlank()) return
    val hasRtl = remember(text) { text.any { it in '\u0590'..'\u06FF' } }

    CompositionLocalProvider(LocalLayoutDirection provides if (hasRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.68f))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Text(
                text = text,
                color = Color(config.colorPreset.colorHex),
                fontSize = config.fontSizeSp.sp,
                lineHeight = (config.fontSizeSp * 1.32f).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun MovieSubtitleSettingsSheet(
    cuesCount: Int,
    loadedFileName: String,
    config: SubtitleDisplayConfig,
    str: AppStrings,
    onPickSubtitleFile: () -> Unit,
    onUpdateConfig: (SubtitleDisplayConfig) -> Unit,
    onClearSubtitles: () -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = str.isEn
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Subtitles, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("כתוביות לסרט (.srt / .vtt)", "Movie Subtitles (.srt / .vtt)"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                if (cuesCount > 0) {
                    TextButton(onClick = onClearSubtitles) {
                        Text(str.t("הסר", "Clear"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (cuesCount > 0) {
                Text(
                    "${loadedFileName.ifBlank { "SRT/VTT" }} • $cuesCount ${str.t("שורות כתוביות", "subtitle cues")}",
                    color = SpotifyGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                Text(
                    str.t("טען קובץ כתוביות (.srt או .vtt) מהמכשיר כדי להציג כתוביות מסונכרנות על הסרט.", "Load a local .srt or .vtt file to show synced subtitles over the video."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onPickSubtitleFile,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("טען קובץ כתוביות (.srt / .vtt)", "Load Subtitle File (.srt / .vtt)"), fontWeight = FontWeight.ExtraBold)
            }

            if (cuesCount > 0) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("הצג כתוביות", "Show Subtitles"), color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Switch(
                        checked = config.enabled,
                        onCheckedChange = { onUpdateConfig(config.copy(enabled = it)) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("גודל גופן", "Font Size"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${config.fontSizeSp.toInt()}sp", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = config.fontSizeSp,
                        onValueChange = { onUpdateConfig(config.copy(fontSizeSp = it)) },
                        valueRange = 13f..28f,
                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("צבע כתוביות:", "Subtitle Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SubtitleColorPreset.entries) { preset ->
                        FilterChip(
                            selected = config.colorPreset == preset,
                            onClick = { onUpdateConfig(config.copy(colorPreset = preset)) },
                            label = { Text(preset.label(isEn), fontSize = 12.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${str.t("סנכרון זמן:", "Time Sync:")} ${String.format("%.1f", config.offsetMs / 1000f)}s",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(offsetMs = config.offsetMs - 500L)) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("-0.5s", color = SpotifyWhite, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(offsetMs = 0L)) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("0s", color = SpotifyGreen, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { onUpdateConfig(config.copy(offsetMs = config.offsetMs + 500L)) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("+0.5s", color = SpotifyWhite, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
