@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Completes the `showUnplayableSongs` setting in Offline Mode:
 * - Returns whether a track can be played right now (online, local device file, or downloaded offline).
 * - Filters tracks cleanly if the user turned off "Show Unplayable Songs".
 */
fun isTrackPlayableNow(track: Track, state: UiState): Boolean {
    if (!state.settings.offlineMode) return true
    return track.source == StreamSource.LOCAL || track.id in state.offlineTrackIds
}

fun filterTracksForOfflineSetting(tracks: List<Track>, state: UiState): List<Track> {
    if (!state.settings.offlineMode || state.settings.showUnplayableSongs) return tracks
    return tracks.filter { isTrackPlayableNow(it, state) }
}

/**
 * Unified Spotify-Grade Playlist Cover Component:
 * 1. Displays saved Spotify Cutout / AI API PNG covers with instant cache-busting on edits.
 * 2. When `isCompactTile = true` (56dp Home quick tiles), renders crisp iconic/photo artwork
 *    with ZERO squished or truncated text overlays.
 * 3. When `useAutoSpotifyCovers = true`, automatically renders and disk-caches a Spotify Artist Cutout
 *    / Graphic / AI cover for every playlist across Home, Library & Detail screens!
 */
@Composable
fun SmartPlaylistArtwork(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    isCompactTile: Boolean = false,
    coverRefreshKey: Int = 0,
    useAutoSpotifyCovers: Boolean = true,
    settings: AppSettings? = null
) {
    val context = LocalContext.current
    val (_, autoAccentHex) = remember(playlist.id, playlist.name, playlist.customCoverBgHex) {
        SpotifyCoverEngine.pickAutoStyleAndAccent(playlist)
    }
    val baseColor = Color(0xFF000000L or (autoAccentHex and 0x00FFFFFFL))

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (isCompactTile) 6.dp else 10.dp))
            .background(Brush.linearGradient(listOf(baseColor, Color(0xFF121214)))),
        contentAlignment = Alignment.Center
    ) {
        // 1. User-saved or AI-API rendered PNG cover
        if (playlist.hasRenderedCoverFile) {
            val file = remember(playlist.renderedCoverPath, coverRefreshKey) { File(playlist.renderedCoverPath) }
            val req = remember(playlist.renderedCoverPath, coverRefreshKey, file.lastModified()) {
                ImageRequest.Builder(context)
                    .data(file)
                    .memoryCacheKey("pl_cov_${playlist.id}_${file.lastModified()}_$coverRefreshKey")
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = playlist.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            return@Box
        }

        // 2. Compact Home/Library Tiles (56dp) -> crisp icons/photos, zero text clutter
        if (isCompactTile) {
            when (playlist.id) {
                "virtual_liked" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFFC4EFD9)))
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Favorite, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp))
                    }
                    return@Box
                }
                "virtual_offline", "offline_backup" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFF006450), Color(0xFF1DB954)))
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.DownloadDone, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp))
                    }
                    return@Box
                }
                "virtual_local" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFF1E3264), Color(0xFF0D73EC)))
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.FolderOpen, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp))
                    }
                    return@Box
                }
                "on_repeat" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFFE8115B), Color(0xFF6A0572)))
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Repeat, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp))
                    }
                    return@Box
                }
            }

            val img = playlist.effectiveCoverUri
            if (img.isNotBlank()) {
                ArtworkImage(img, playlist.name, Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.MusicNote, playlist.name, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
            }
            return@Box
        }

        // 3. Automatic Spotify Cutout / Graphic / AI Cover Rendering (replaces old tilted-square design)
        if (useAutoSpotifyCovers) {
            val renderKey = "${playlist.id}|${playlist.name}|${playlist.coverUrl}|${playlist.artistCoverUrl}|${playlist.customCoverBgHex}|${playlist.customCoverText}|${playlist.customCoverSticker}|${settings?.aiGenerateCoversApi}|$coverRefreshKey"
            val autoCoverFile by produceState<File?>(initialValue = null, key1 = renderKey) {
                value = SpotifyCoverEngine.getOrRenderAutoCoverFile(context, playlist, settings)
            }
            val readyFile = autoCoverFile
            if (readyFile != null && readyFile.exists()) {
                val req = remember(readyFile.absolutePath, readyFile.lastModified()) {
                    ImageRequest.Builder(context)
                        .data(readyFile)
                        .memoryCacheKey("auto_cov_${readyFile.name}_${readyFile.lastModified()}")
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = playlist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                return@Box
            }
        }

        // 4. Instant placeholder while auto-cover renders (~80ms) or if unique covers toggle is OFF
        val artUri = playlist.effectiveCoverUri
        if (artUri.isNotBlank()) {
            ArtworkImage(artUri, playlist.name, Modifier.fillMaxSize())
            Box(
                modifier = Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Black.copy(alpha = 0.25f),
                        1f to Color.Black.copy(alpha = 0.85f)
                    )
                )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(baseColor)
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
                if (playlist.customCoverSticker.isNotBlank()) {
                    Text(playlist.customCoverSticker, fontSize = 30.sp)
                    Spacer(Modifier.height(4.dp))
                } else {
                    Icon(Icons.Rounded.LibraryMusic, null, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    text = playlist.customCoverText.ifBlank { playlist.name },
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Upgraded Spotify-Style Playlist Cover Studio with Live Cutout Preview:
 * - Cuts out the artist figure with clothing protection & renders a live preview right in the sheet
 * - Supports 5 Spotify graphic styles + direct AI API image generation (Gemini Image / OpenAI / OpenRouter)
 */
@Composable
fun SpotifyCoverStudioSheet(
    playlist: Playlist,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current

    var selectedStyle by remember(playlist.id) {
        mutableStateOf(SpotifyCoverStyle.fromId(playlist.coverStyleId))
    }
    var selectedBgHex by remember(playlist.id) {
        mutableLongStateOf(playlist.customCoverBgHex ?: SpotifyCoverEngine.pickAutoStyleAndAccent(playlist).second)
    }
    var titleText by remember(playlist.id) {
        mutableStateOf(playlist.customCoverText.ifBlank { playlist.name })
    }
    var sticker by remember(playlist.id) {
        mutableStateOf(playlist.customCoverSticker)
    }
    var artistQuery by remember(playlist.id) {
        mutableStateOf(playlist.tracks.firstOrNull()?.artist.orEmpty())
    }
    var aiExtraPrompt by remember(playlist.id) {
        mutableStateOf("")
    }

    val paletteColors = remember {
        listOf(
            0xFFE8115BL,
            0xFF1DB954L,
            0xFF0D73ECL,
            0xFF8D67ABL,
            0xFFBC5900L,
            0xFF007A5EL,
            0xFFE91429L,
            0xFF503750L,
            0xFF2D46B9L,
            0xFF1F1F24L
        )
    }

    val stickers = remember { listOf("", "🔥", "⚡", "🌙", "🎧", "♥", "🎸", "✨", "🌊", "🎤") }

    val playlistArtists = remember(playlist.tracks) {
        playlist.tracks
            .map { it.artist.trim() }
            .filter { it.length >= 2 && !it.equals("YouTube", true) }
            .distinct()
            .take(8)
    }

    val needsArtistCutout = selectedStyle == SpotifyCoverStyle.CUTOUT_MIX ||
        selectedStyle == SpotifyCoverStyle.DUOTONE_POP ||
        selectedStyle == SpotifyCoverStyle.EDITORIAL_HALO

    // Live debounced cutout preview bitmap inside the studio
    val previewSourceUrl = remember(playlist.artistCoverUrl, playlist.coverUrl, playlist.tracks, artistQuery) {
        val matchingTrackArt = playlist.tracks.firstOrNull {
            artistQuery.isNotBlank() && it.artist.contains(artistQuery.trim(), ignoreCase = true) && it.artworkUrl.isNotBlank()
        }?.artworkUrl.orEmpty()
        when {
            matchingTrackArt.isNotBlank() && !artistQuery.equals(playlist.tracks.firstOrNull()?.artist, true) -> matchingTrackArt
            playlist.artistCoverUrl.isNotBlank() -> playlist.artistCoverUrl
            playlist.coverUrl.isNotBlank() -> playlist.coverUrl
            else -> playlist.tracks.firstOrNull()?.artworkUrl.orEmpty()
        }
    }

    val livePreviewBmp by produceState<Bitmap?>(
        initialValue = null,
        key1 = selectedStyle,
        key2 = selectedBgHex,
        key3 = "$titleText|$sticker|$previewSourceUrl"
    ) {
        if (selectedStyle == SpotifyCoverStyle.AI_API) {
            value = null
            return@produceState
        }
        delay(160)
        value = withContext(Dispatchers.IO) {
            runCatching {
                val src = if (needsArtistCutout && previewSourceUrl.isNotBlank()) {
                    SpotifyCoverEngine.loadBitmapFromUrl(context, previewSourceUrl)
                } else null
                SpotifyCoverRenderer.renderCover(
                    playlistName = titleText.ifBlank { playlist.name },
                    artistSourceBitmap = src,
                    style = selectedStyle,
                    accentColorHex = selectedBgHex,
                    sticker = sticker
                )
            }.getOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!state.isGeneratingCover) onDismiss() },
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .imePadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("סטודיו עטיפות בסגנון ספוטיפיי", "Spotify Cover Studio"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp
                    )
                    Text(
                        str.t("חיתוך דמות אמן מוגן-בגדים, רקעים מעוצבים או AI API", "Protected artist cutout, graphic styles, or AI API"),
                        color = SpotifySubtle,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = { if (!state.isGeneratingCover) onDismiss() }) {
                    Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle)
                }
            }

            Spacer(Modifier.height(14.dp))

            // Live Cover Preview Box
            Box(
                modifier = Modifier
                    .size(204.dp)
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.5.dp, SpotifyCard, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = livePreviewBmp
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = titleText,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val previewPlaylist = playlist.copy(
                        customCoverBgHex = selectedBgHex,
                        customCoverText = titleText,
                        customCoverSticker = sticker
                    )
                    SmartPlaylistArtwork(
                        playlist = previewPlaylist,
                        modifier = Modifier.fillMaxSize(),
                        isCompactTile = false,
                        coverRefreshKey = state.coverRefreshKey,
                        useAutoSpotifyCovers = true,
                        settings = state.settings
                    )
                }
                if (state.isGeneratingCover) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.68f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 3.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                str.t("מעבד עטיפה...", "Designing cover..."),
                                color = SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Style Selector Chips
            Text(str.t("בחר סגנון עטיפה:", "Cover Style:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SpotifyCoverStyle.entries) { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { selectedStyle = style },
                        leadingIcon = if (style == SpotifyCoverStyle.AI_API) {
                            { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp)) }
                        } else if (style == SpotifyCoverStyle.CUTOUT_MIX) {
                            { Icon(Icons.Rounded.ContentCut, null, modifier = Modifier.size(15.dp)) }
                        } else null,
                        label = { Text(style.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (selectedStyle == SpotifyCoverStyle.AI_API) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SpotifyCard),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            str.t("יצירת עטיפה ישירות מה-AI API שלך", "Generate Artwork via Your AI API"),
                            color = SpotifyGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (state.settings.geminiApiKey.isNotBlank()) {
                                str.t("ספק פעיל: ${state.settings.aiProvider.label(isEn)}", "Active provider: ${state.settings.aiProvider.label(isEn)}")
                            } else {
                                str.t("לא הוזן מפתח API — לחץ להגדרת מפתח או שייווצר חיתוך אמן אוטומטי.", "No API key set — tap to configure or fallback to Artist Cutout.")
                            },
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                        if (state.settings.geminiApiKey.isBlank()) {
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = { onDismiss(); vm.openAiApiSettings() }) {
                                Text(str.t("פתח הגדרות AI API", "Open AI API Settings"), color = SpotifyGreen, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = aiExtraPrompt,
                    onValueChange = { aiExtraPrompt = it },
                    label = { Text(str.t("תיאור אווירה לעטיפה (אופציונלי)", "Artwork mood / prompt (Optional)")) },
                    placeholder = { Text(str.t("למשל: אורות ניאון בלילה, מינימליסטי, רטרו שנות ה-80...", "e.g. neon night lights, minimalist vinyl, 80s retro...")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                if (needsArtistCutout) {
                    Text(
                        str.t("דמות האמן לחיתוך מהתמונה:", "Artist Figure to Cut Out:"),
                        color = SpotifySubtle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (playlistArtists.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(playlistArtists) { art ->
                                FilterChip(
                                    selected = artistQuery.equals(art, ignoreCase = true),
                                    onClick = { artistQuery = art },
                                    label = { Text(art, fontSize = 11.5.sp, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = artistQuery,
                        onValueChange = { artistQuery = it },
                        label = { Text(str.t("שם אמן לחיתוך (או השאר אוטומטי)", "Artist name for cutout (or leave auto)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                }

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(str.t("טקסט מעוצב על העטיפה", "Styled Title on Cover")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                Text(str.t("צבע רקע ובאנר:", "Background & Banner Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(paletteColors) { hex ->
                        val isSel = selectedBgHex == hex
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF000000L or (hex and 0x00FFFFFFL)))
                                .border(
                                    width = if (isSel) 3.dp else 1.dp,
                                    color = if (isSel) SpotifyWhite else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { selectedBgHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSel) Icon(Icons.Rounded.Check, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(str.t("אייקון / סטיקר אופציונלי:", "Optional Sticker:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(stickers) { stk ->
                        FilterChip(
                            selected = sticker == stk,
                            onClick = { sticker = stk },
                            label = { Text(if (stk.isBlank()) str.t("ללא", "None") else stk, fontSize = 13.sp) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = {
                    if (selectedStyle == SpotifyCoverStyle.AI_API) {
                        vm.generateAiCoverForPlaylist(playlist.id, customPromptHint = aiExtraPrompt)
                    } else {
                        vm.renderSpotifyPlaylistCover(
                            playlistId = playlist.id,
                            style = selectedStyle,
                            bgHex = selectedBgHex,
                            titleText = titleText,
                            sticker = sticker,
                            artistNameQuery = artistQuery
                        )
                    }
                },
                enabled = !state.isGeneratingCover,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(
                    if (selectedStyle == SpotifyCoverStyle.AI_API) Icons.Rounded.AutoAwesome else Icons.Rounded.ContentCut,
                    null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (selectedStyle == SpotifyCoverStyle.AI_API) {
                        str.t("משוך עטיפת AI מה-API", "Generate Cover from AI API")
                    } else {
                        str.t("חתוך אמן ועצב עטיפה עכשיו", "Cut Out Artist & Save Cover")
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = { vm.resetPlaylistCoverToAuto(playlist.id) },
                enabled = !state.isGeneratingCover,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifyCard),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.RestartAlt, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("אפס עטיפה לברירת מחדל", "Reset Cover to Default"), color = SpotifySubtle, fontSize = 13.sp)
            }
        }
    }
}
