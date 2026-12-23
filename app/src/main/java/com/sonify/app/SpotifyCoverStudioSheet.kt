@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.graphics.Bitmap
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun isTrackPlayableNow(track: Track, state: UiState): Boolean {
    if (!state.settings.offlineMode) return true
    return track.source == StreamSource.LOCAL || track.id in state.offlineTrackIds
}

fun filterTracksForOfflineSetting(tracks: List<Track>, state: UiState): List<Track> {
    if (!state.settings.offlineMode || state.settings.showUnplayableSongs) return tracks
    return tracks.filter { isTrackPlayableNow(it, state) }
}

/**
 * Unified Playlist Cover Component supporting all 4 Settings modes:
 * - CLASSIC: Restores the original classic app cover engine (`AiPlaylistCoverArt`)
 * - SPOTIFY_CLEAN: Full intact artist/album photo with clean Spotify bottom accent
 * - ARTIST_CUTOUT: Artist subject cutout on graphic studio background
 * - ORIGINAL_ART: Clean raw artwork only, zero overlays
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
    val styleMode = settings?.playlistCoverStyle ?: if (useAutoSpotifyCovers) PlaylistCoverStyleMode.SPOTIFY_CLEAN else PlaylistCoverStyleMode.ORIGINAL_ART

    // 1. User-saved or AI-API rendered PNG cover always takes top priority
    if (playlist.hasRenderedCoverFile) {
        Box(
            modifier = modifier.clip(RoundedCornerShape(if (isCompactTile) 6.dp else 10.dp)),
            contentAlignment = Alignment.Center
        ) {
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
        }
        return
    }

    // 2. Compact Home/Library Tiles (56dp) -> crisp icons/photos, zero squished text
    if (isCompactTile) {
        Box(
            modifier = modifier.clip(RoundedCornerShape(6.dp)).background(SpotifyCard),
            contentAlignment = Alignment.Center
        ) {
            when (playlist.id) {
                "virtual_liked" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFFC4EFD9)))
                        ),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Favorite, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp)) }
                    return@Box
                }
                "virtual_offline", "offline_backup" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(omniBeatGlassGradientStop(Color(0xFF006450), isEnd = false), omniBeatGlassGradientStop(Color(0xFF1DB954), isEnd = true)))
                        ),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.DownloadDone, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp)) }
                    return@Box
                }
                "virtual_local" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFF1E3264), Color(0xFF0D73EC)))
                        ),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.FolderOpen, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp)) }
                    return@Box
                }
                "on_repeat" -> {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.linearGradient(listOf(Color(0xFFE8115B), Color(0xFF6A0572)))
                        ),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Repeat, playlist.name, tint = SpotifyWhite, modifier = Modifier.size(24.dp)) }
                    return@Box
                }
            }
            val img = playlist.effectiveCoverUri
            if (img.isNotBlank()) {
                ArtworkImage(img, playlist.name, Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.MusicNote, playlist.name, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
            }
        }
        return
    }

    // 3. Classic (Old) Style selected in Settings -> original AiPlaylistCoverArt engine!
    if (styleMode == PlaylistCoverStyleMode.CLASSIC) {
        AiPlaylistCoverArt(playlist = playlist, useAiCovers = true, modifier = modifier)
        return
    }

    // 4. Plain Original Artwork Only mode
    if (styleMode == PlaylistCoverStyleMode.ORIGINAL_ART) {
        val artUri = playlist.effectiveCoverUri
        if (artUri.isNotBlank()) {
            ArtworkImage(artUri, playlist.name, modifier)
        } else {
            AiPlaylistCoverArt(playlist = playlist, useAiCovers = false, modifier = modifier)
        }
        return
    }

    // 5. Spotify Clean or Artist Cutout Automatic Cover Rendering
    val (_, autoAccentHex) = remember(playlist.id, playlist.name, playlist.customCoverBgHex, styleMode) {
        SpotifyCoverEngine.pickAutoStyleAndAccent(playlist, styleMode)
    }
    val baseColor = Color(0xFF000000L or (autoAccentHex and 0x00FFFFFFL))

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(baseColor, Color(0xFF121214)))),
        contentAlignment = Alignment.Center
    ) {
        val renderKey = "${playlist.id}|${playlist.name}|${playlist.coverUrl}|${playlist.artistCoverUrl}|${playlist.customCoverBgHex}|${playlist.customCoverText}|${playlist.customCoverSticker}|${styleMode.name}|${settings?.aiGenerateCoversApi}|$coverRefreshKey"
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

        // Instant clean placeholder while rendering (~60ms)
        val artUri = playlist.effectiveCoverUri
        if (artUri.isNotBlank()) {
            ArtworkImage(artUri, playlist.name, Modifier.fillMaxSize())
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
 * Upgraded Spotify-Style Playlist Cover Studio with Live Preview.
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
    var customUploadedPath by remember(playlist.id) {
        mutableStateOf("")
    }
    var isImportingPhoto by remember { mutableStateOf(false) }
    val studioScope = rememberCoroutineScope()

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { pickedUri ->
        if (pickedUri != null) {
            isImportingPhoto = true
            studioScope.launch {
                val savedPath = PlaylistProCoverStore.importGalleryPhotoToLocalFile(context, playlist.id, pickedUri)
                if (!savedPath.isNullOrBlank()) {
                    customUploadedPath = savedPath
                    if (selectedStyle == SpotifyCoverStyle.DIAGONAL_STRIPES || selectedStyle == SpotifyCoverStyle.MINIMAL_TYPE || selectedStyle == SpotifyCoverStyle.AI_API) {
                        selectedStyle = SpotifyCoverStyle.CLEAN_PHOTO
                    }
                    vm.notifyStatus(str.t("התמונה הועלתה בהצלחה!", "Photo uploaded!"))
                } else {
                    vm.notifyStatus(str.t("לא ניתן היה לטעון את התמונה", "Could not load photo"))
                }
                isImportingPhoto = false
            }
        }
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

    val usesArtistPhoto = selectedStyle == SpotifyCoverStyle.SPOTIFY_CLEAN ||
        selectedStyle == SpotifyCoverStyle.CUTOUT_MIX ||
        selectedStyle == SpotifyCoverStyle.DUOTONE_POP ||
        selectedStyle == SpotifyCoverStyle.EDITORIAL_HALO ||
        selectedStyle == SpotifyCoverStyle.CLEAN_PHOTO ||
        selectedStyle == SpotifyCoverStyle.VINYL_CLASSIC ||
        selectedStyle == SpotifyCoverStyle.AURORA_GLOW ||
        selectedStyle == SpotifyCoverStyle.NEON_POSTER

    val previewSourceUrl = remember(playlist.artistCoverUrl, playlist.coverUrl, playlist.tracks, artistQuery, customUploadedPath) {
        if (customUploadedPath.isNotBlank()) return@remember customUploadedPath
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
        delay(140)
        value = withContext(Dispatchers.IO) {
            runCatching {
                val src = if (usesArtistPhoto && previewSourceUrl.isNotBlank()) {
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

    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = { if (!state.isGeneratingCover) onDismiss() },
        containerColor = lgSheetBg(),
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
                        str.t("ספוטיפיי נקי, חיתוך אמן, רקעים גרפיים או AI API", "Spotify Clean, artist cutout, graphic styles or AI API"),
                        color = SpotifySubtle,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = { if (!state.isGeneratingCover) onDismiss() }) {
                    Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle)
                }
            }

            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .size(204.dp)
                    .align(Alignment.CenterHorizontally)
                    .then(
                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintStrength = 0.16f)
                        else Modifier.clip(RoundedCornerShape(14.dp)).border(1.5.dp, SpotifyCard, RoundedCornerShape(14.dp))
                    ),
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

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isImportingPhoto && !state.isGeneratingCover,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.2.dp, SpotifyGreen.copy(alpha = 0.75f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (customUploadedPath.isNotBlank()) {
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
                if (customUploadedPath.isNotBlank()) {
                    OutlinedButton(
                        onClick = { customUploadedPath = "" },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(str.t("בחר סגנון עטיפה:", "Cover Style:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SpotifyCoverStyle.entries) { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { selectedStyle = style },
                        leadingIcon = when (style) {
                            SpotifyCoverStyle.AI_API -> ({ Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp)) })
                            SpotifyCoverStyle.CUTOUT_MIX -> ({ Icon(Icons.Rounded.ContentCut, null, modifier = Modifier.size(15.dp)) })
                            SpotifyCoverStyle.SPOTIFY_CLEAN -> ({ Icon(Icons.Rounded.Photo, null, modifier = Modifier.size(15.dp)) })
                            else -> null
                        },
                        label = { Text(style.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (selectedStyle == SpotifyCoverStyle.AI_API) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                    shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp),
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f) else Modifier)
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
                                str.t("לא הוזן מפתח API — לחץ להגדרת מפתח או שתיבנה עטיפת ספוטיפיי נקייה.", "No API key set — tap to configure or fallback to Spotify Clean cover.")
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
                if (usesArtistPhoto) {
                    Text(
                        str.t("תמונת האמן לעטיפה:", "Artist Photo for Cover:"),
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
                        label = { Text(str.t("שם אמן לתמונה (או השאר אוטומטי)", "Artist name (or leave auto)")) },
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

                Text(str.t("צבע רקע ובאנר:", "Background & Accent Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                            artistNameQuery = artistQuery,
                            customLocalPhotoPath = customUploadedPath
                        )
                    }
                },
                enabled = !state.isGeneratingCover,
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(
                    if (selectedStyle == SpotifyCoverStyle.AI_API) Icons.Rounded.AutoAwesome else Icons.Rounded.Check,
                    null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (selectedStyle == SpotifyCoverStyle.AI_API) {
                        str.t("משוך עטיפת AI מה-API", "Generate Cover from AI API")
                    } else {
                        str.t("שמור עטיפה מעוצבת", "Save Designed Cover")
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
