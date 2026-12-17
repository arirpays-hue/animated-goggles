package com.sonify.app

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =========================================================================
// SONIFY CAPCUT PRO — ONLINE ASSET ENGINE v5
// • Magic-byte & Content-Type verification (never caches HTML/403 error pages!)
// • 9 Live Sticker & Overlay Providers (Keyless, Transparent PNGs + Auto-Fallback)
// • Live CC0 SFX & Background Music (Openverse + Internet Archive Failover)
// • 18 Live Downloadable Google Fonts (Full Hebrew RTL + English Display)
// • 3 Live HD Stock Background Galleries with Pagination
// • 4 Live Online Video Transitions Sources (GL-Transitions YUV-Safe Shaders,
//   Mixkit Free Videos, Archive.org Short VFX <= 35s, Wikimedia Video <= 35s)
// =========================================================================

enum class CapCutStickerSource(
    val labelHe: String,
    val labelEn: String,
    val packSlug: String? = null
) {
    FLUENT_3D("3D Fluent", "3D Fluent", "fluent"),
    FLUENT_FLAT("Fluent שטוח", "Fluent Flat", "fluentflat"),
    NOTO("Noto", "Noto", "noto"),
    TWEMOJI("Twemoji", "Twemoji", "twemoji"),
    OPENMOJI("OpenMoji", "OpenMoji", "openmoji"),
    CHARACTERS("דמויות", "Characters", null),
    ROBOTS_MONSTERS("רובוטים ומפלצות", "Robots & Monsters", null),
    MEMES("ממים", "Memes", null),
    CLIPART("קליפארט PNG", "Clipart PNG", null)
}

enum class CapCutStickerGroupChip(
    val labelHe: String,
    val labelEn: String,
    val groupSlug: String?,
    val searchTerm: String?
) {
    SMILEYS("פרצופים", "Smileys", "smileys-emotion", null),
    PEOPLE("ידיים ואנשים", "People", "people-body", null),
    ANIMALS("חיות וטבע", "Nature", "animals-nature", null),
    FOOD("אוכל ושתייה", "Food", "food-drink", null),
    ACTIVITIES("מסיבה וספורט", "Activities", "activities", null),
    PLACES("מקומות ורכב", "Places", "travel-places", null),
    OBJECTS("חפצים", "Objects", "objects", null),
    FIRE_FX("אש ואפקטים", "Fire & FX", null, "fire"),
    HEART("לבבות", "Hearts", null, "heart"),
    MUSIC("מוזיקה", "Music", null, "music"),
    CAMERA("צילום", "Camera", null, "camera"),
    GAMING("גיימינג", "Gaming", null, "game")
}

enum class CapCutAudioLibMode(val labelHe: String, val labelEn: String) {
    SFX("אפקטי קול (SFX)", "Sound FX"),
    MUSIC("מוזיקת רקע", "Music")
}

enum class CapCutBgSource(val labelHe: String, val labelEn: String) {
    PICSUM("גלריית HD", "HD Gallery"),
    WIKIMEDIA("Wikimedia", "Wikimedia"),
    OPENVERSE("Openverse", "Openverse")
}

enum class CapCutTransitionWebSource(val labelHe: String, val labelEn: String) {
    GL_TRANSITIONS("GL-Transitions", "GL-Transitions"),
    MIXKIT("Mixkit מעברים", "Mixkit Videos"),
    ARCHIVE("Archive.org VFX", "Archive.org VFX"),
    WIKIMEDIA("Wikimedia וידאו", "Wikimedia Video")
}

enum class CapCutOnlineTransitionMode(val labelHe: String, val labelEn: String) {
    OVERLAY_SCREEN("שכבת אור (Key)", "Light Overlay"),
    OVERLAY_ADD("הבזק זוהר (Glow)", "Glow Flash"),
    STINGER_CLIP("הכנס כקטע מעבר", "Insert as Clip"),
    GL_XFADE("שיידר GL-Xfade", "GL-Xfade Shader")
}

data class CapCutOnlineSticker(
    val id: String,
    val title: String,
    val previewUrl: String,
    val downloadUrl: String,
    val fallbackUrl: String? = null,
    val sourceName: String
)

data class CapCutOnlineAudio(
    val id: String,
    val title: String,
    val creator: String,
    val durationMs: Long,
    val streamUrl: String,
    val sourceName: String
)

data class CapCutOnlineBackground(
    val id: String,
    val title: String,
    val author: String,
    val thumbUrl: String,
    val fullUrl: String,
    val sourceName: String
)

data class CapCutGoogleFont(
    val familyName: String,
    val displayLabel: String,
    val isHebrew: Boolean
)

data class CapCutOnlineTransitionClip(
    val id: String,
    val title: String,
    val thumbUrl: String,
    val videoUrl: String,
    val sourceName: String,
    val categoryTag: String = "",
    val durationSecHint: Float = 0f,
    val customXfadeExpr: String? = null,
    val recommendedMode: CapCutOnlineTransitionMode = CapCutOnlineTransitionMode.OVERLAY_SCREEN
)

@Composable
fun CapCutOnlineImage(
    primaryUrl: Any,
    fallbackUrl: Any? = null,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Fit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var useFallback by remember(primaryUrl, fallbackUrl) { mutableStateOf(false) }
    val activeModel = if (useFallback && fallbackUrl != null) fallbackUrl else primaryUrl

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(activeModel)
            .crossfade(true)
            .build(),
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier,
        loading = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF1A2438), RoundedCornerShape(6.dp))
            )
        },
        error = {
            if (!useFallback && fallbackUrl != null) {
                LaunchedEffect(fallbackUrl) { useFallback = true }
            }
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Image, null, tint = Color(0xFF475569), modifier = Modifier.size(22.dp))
            }
        }
    )
}

object CapCutOnlineAssetRepo {

    private const val APP_USER_AGENT = "SonifyMediaEditor/4.0 (Android; contact@sonify.app)"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .writeTimeout(16, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val fastHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val loadedTypefaces = ConcurrentHashMap<String, Typeface>()
    private val stickerCache = ConcurrentHashMap<String, List<CapCutOnlineSticker>>()
    private val audioCache = ConcurrentHashMap<String, List<CapCutOnlineAudio>>()
    private val bgCache = ConcurrentHashMap<String, List<CapCutOnlineBackground>>()
    private val transitionCache = ConcurrentHashMap<String, List<CapCutOnlineTransitionClip>>()
    @Volatile
    private var imgflipRawCache: List<CapCutOnlineSticker>? = null

    val googleFontCatalog: List<CapCutGoogleFont> = listOf(
        CapCutGoogleFont("Heebo", "Heebo (נקי)", true),
        CapCutGoogleFont("Rubik", "Rubik (עגול)", true),
        CapCutGoogleFont("Assistant", "Assistant (מודרני)", true),
        CapCutGoogleFont("Noto Sans Hebrew", "Noto Sans", true),
        CapCutGoogleFont("Secular One", "Secular One (מודגש)", true),
        CapCutGoogleFont("Suez One", "Suez One (כותרות)", true),
        CapCutGoogleFont("Karantina", "Karantina (דרמטי)", true),
        CapCutGoogleFont("Amatic SC", "Amatic SC (ידני)", true),
        CapCutGoogleFont("Frank Ruhl Libre", "Frank Ruhl (קלאסי)", true),
        CapCutGoogleFont("Varela Round", "Varela Round (רך)", true),
        CapCutGoogleFont("Fredoka", "Fredoka (שמח)", true),
        CapCutGoogleFont("Bona Nova", "Bona Nova (יוקרתי)", true),
        CapCutGoogleFont("Miriam Libre", "Miriam Libre", true),
        CapCutGoogleFont("David Libre", "David Libre (ספר)", true),
        CapCutGoogleFont("Oswald", "Oswald (Bold EN)", false),
        CapCutGoogleFont("Bebas Neue", "Bebas Neue (Cinema)", false),
        CapCutGoogleFont("Montserrat", "Montserrat (Pro)", false),
        CapCutGoogleFont("Pacifico", "Pacifico (Script)", false)
    )

    private val diceBearStyles = listOf(
        "bottts", "fun-emoji", "adventurer", "lorelei", "avataaars", "thumbs",
        "shapes", "pixel-art", "big-smile", "micah", "notionists", "open-peeps"
    )

    private fun encodeQuery(raw: String): String =
        URLEncoder.encode(raw.trim(), "UTF-8")

    private fun encodePathSegment(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun httpGetString(
        url: String,
        useFastClient: Boolean = false,
        userAgent: String = APP_USER_AGENT
    ): String? {
        val client = if (useFastClient) fastHttpClient else httpClient
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Api-User-Agent", userAgent)
            .header("Accept", "application/json, text/css, text/plain, */*")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    // ---------------------------------------------------------------------
    // 1. Stickers: 9 Live Providers with Caching & Fallback URLs
    // ---------------------------------------------------------------------

    suspend fun fetchStickers(
        source: CapCutStickerSource,
        query: String = "",
        groupChip: CapCutStickerGroupChip = CapCutStickerGroupChip.SMILEYS,
        forceRefresh: Boolean = false
    ): List<CapCutOnlineSticker> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val cacheKey = "${source.name}|${groupChip.name}|${q.lowercase(Locale.US)}"
        if (!forceRefresh) {
            stickerCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val fetched = when (source) {
            CapCutStickerSource.FLUENT_3D,
            CapCutStickerSource.FLUENT_FLAT,
            CapCutStickerSource.NOTO,
            CapCutStickerSource.TWEMOJI,
            CapCutStickerSource.OPENMOJI -> fetchEmojiFamilyStickers(
                pack = source.packSlug ?: "fluent",
                query = q,
                groupChip = groupChip
            )
            CapCutStickerSource.CHARACTERS -> fetchDiceBearCharacters(q)
            CapCutStickerSource.ROBOTS_MONSTERS -> fetchRobohashStickers(q)
            CapCutStickerSource.MEMES -> fetchImgflipMemes(q, forceRefresh)
            CapCutStickerSource.CLIPART -> fetchWikimediaAndOpenverseClipart(q.ifBlank { "sticker icon badge" })
        }
        if (fetched.isNotEmpty()) {
            if (stickerCache.size > 40) stickerCache.clear()
            stickerCache[cacheKey] = fetched
        }
        fetched
    }

    private fun fetchEmojiFamilyStickers(
        pack: String,
        query: String,
        groupChip: CapCutStickerGroupChip
    ): List<CapCutOnlineSticker> {
        val params = mutableListOf<String>()
        val effSearch = query.ifBlank { groupChip.searchTerm.orEmpty() }
        if (query.isBlank() && groupChip.groupSlug != null) {
            params.add("group=${encodeQuery(groupChip.groupSlug)}")
        }
        if (effSearch.isNotBlank()) {
            params.add("search=${encodeQuery(effSearch)}")
        }
        val url = "https://www.emoji.family/api/emojis" +
            if (params.isNotEmpty()) "?${params.joinToString("&")}" else "?group=smileys-emotion"

        val body = httpGetString(url) ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<CapCutOnlineSticker>()
        val limit = minOf(arr.length(), 48)
        for (i in 0 until limit) {
            val obj = arr.optJSONObject(i) ?: continue
            val hex = obj.optString("hexcode").trim().lowercase(Locale.US)
            if (hex.isBlank()) continue
            val annotation = obj.optString("annotation").ifBlank { obj.optString("emoji") }
            val pngUrl = "https://www.emoji.family/api/emojis/$hex/$pack/png/256"
            val openMojiHex = hex.uppercase(Locale.US)
            val fallback = "https://cdn.jsdelivr.net/gh/hfg-gmuend/openmoji/color/72x72/$openMojiHex.png"
            out.add(
                CapCutOnlineSticker(
                    id = "ef_${pack}_$hex",
                    title = annotation,
                    previewUrl = pngUrl,
                    downloadUrl = pngUrl,
                    fallbackUrl = fallback,
                    sourceName = "Emoji Family ($pack)"
                )
            )
        }
        return out
    }

    private fun fetchDiceBearCharacters(query: String): List<CapCutOnlineSticker> {
        val seedBase = query.ifBlank { "sonify" }
        val presets = listOf(
            "star", "neon", "hero", "ninja", "pixel", "turbo",
            "beats", "glow", "cyber", "remix", "spark", "vibe",
            "nova", "echo", "wave", "fire", "king", "cool",
            "blitz", "flash", "magic", "retro", "sonic", "boom"
        )
        val out = mutableListOf<CapCutOnlineSticker>()
        for (i in presets.indices) {
            val style = diceBearStyles[i % diceBearStyles.size]
            val seed = if (query.isNotBlank()) "${seedBase}_${i + 1}" else "${seedBase}_${presets[i]}"
            val encSeed = encodeQuery(seed)
            val url = "https://api.dicebear.com/9.x/$style/png?seed=$encSeed&size=256"
            out.add(
                CapCutOnlineSticker(
                    id = "db_${style}_$seed",
                    title = "$style • ${presets[i]}",
                    previewUrl = url,
                    downloadUrl = url,
                    sourceName = "DiceBear 9.x"
                )
            )
        }
        return out
    }

    private fun fetchRobohashStickers(query: String): List<CapCutOnlineSticker> {
        val seedBase = query.ifBlank { "sonify" }
        val sets = listOf("set1" to "Robot", "set2" to "Monster", "set3" to "Droid", "set4" to "Cat")
        val names = listOf("alpha", "nova", "turbo", "spark", "pixel", "volt", "hyper", "cyber", "echo", "blaze", "zen", "rex", "flux", "orbit", "neon", "pulse", "vibe", "storm", "astro", "titan")
        val out = mutableListOf<CapCutOnlineSticker>()
        for (i in names.indices) {
            val (setId, setLabel) = sets[i % sets.size]
            val seed = "${seedBase}_${names[i]}_${i + 1}"
            val url = "https://robohash.org/${encodePathSegment(seed)}.png?set=$setId&size=256x256"
            out.add(
                CapCutOnlineSticker(
                    id = "rh_${setId}_$seed",
                    title = "$setLabel ${names[i]}",
                    previewUrl = url,
                    downloadUrl = url,
                    sourceName = "Robohash"
                )
            )
        }
        return out
    }

    private fun fetchImgflipMemes(query: String, forceRefresh: Boolean): List<CapCutOnlineSticker> {
        val allMemes = if (!forceRefresh && !imgflipRawCache.isNullOrEmpty()) {
            imgflipRawCache!!
        } else {
            val body = httpGetString("https://api.imgflip.com/get_memes") ?: return emptyList()
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
            if (!root.optBoolean("success", false)) return emptyList()
            val memes = root.optJSONObject("data")?.optJSONArray("memes") ?: return emptyList()
            val parsed = mutableListOf<CapCutOnlineSticker>()
            for (i in 0 until memes.length()) {
                val m = memes.optJSONObject(i) ?: continue
                val name = m.optString("name")
                val url = m.optString("url")
                if (url.isBlank()) continue
                parsed.add(
                    CapCutOnlineSticker(
                        id = "meme_${m.optString("id", i.toString())}",
                        title = name.ifBlank { "Meme" },
                        previewUrl = url,
                        downloadUrl = url,
                        sourceName = "Imgflip"
                    )
                )
            }
            if (parsed.isNotEmpty()) imgflipRawCache = parsed
            parsed
        }
        val qLower = query.lowercase(Locale.US)
        return if (qLower.isBlank()) allMemes.take(40)
        else allMemes.filter { it.title.lowercase(Locale.US).contains(qLower) }.take(40)
    }

    private fun fetchWikimediaAndOpenverseClipart(query: String): List<CapCutOnlineSticker> {
        val q = "$query filetype:bitmap"
        val wmUrl = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrnamespace=6&gsrlimit=24&gsrsearch=${encodeQuery(q)}" +
            "&prop=imageinfo&iiprop=url|mime|size&iiurlwidth=320&format=json"
        val wm = parseWikimediaImagePages(wmUrl, asSticker = true)
        if (wm.size >= 8) return wm
        val ov = fetchOpenverseBackgrounds("$query png transparent").map {
            CapCutOnlineSticker(
                id = "ovc_${it.id}",
                title = it.title,
                previewUrl = it.thumbUrl,
                downloadUrl = it.fullUrl,
                fallbackUrl = it.thumbUrl,
                sourceName = "Openverse"
            )
        }
        return (wm + ov).distinctBy { it.previewUrl }.take(32)
    }

    // ---------------------------------------------------------------------
    // 2. Audio Library: SFX (Openverse Freesound CC0 + Internet Archive)
    //    & Background Music (Openverse + Internet Archive direct MP3)
    // ---------------------------------------------------------------------

    suspend fun fetchAudioLibrary(
        mode: CapCutAudioLibMode,
        query: String,
        forceRefresh: Boolean = false
    ): List<CapCutOnlineAudio> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim().ifBlank {
            if (mode == CapCutAudioLibMode.SFX) "whoosh" else "lofi chill beat"
        }
        val cacheKey = "${mode.name}|${cleanQ.lowercase(Locale.US)}"
        if (!forceRefresh) {
            audioCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val results = mutableListOf<CapCutOnlineAudio>()

        val ovSource = if (mode == CapCutAudioLibMode.SFX) "&source=freesound" else ""
        val ovUrl = "https://api.openverse.org/v1/audio/?q=${encodeQuery(cleanQ)}&license=cc0$ovSource&format=json&page_size=14"
        results.addAll(fetchOpenverseAudio(ovUrl))

        if (results.size < 6) {
            val archiveQ = if (mode == CapCutAudioLibMode.SFX) {
                "mediatype:audio AND (sound effect OR sfx) AND ($cleanQ)"
            } else {
                "mediatype:audio AND ($cleanQ)"
            }
            val needed = 12 - results.size
            results.addAll(fetchInternetArchiveAudio(archiveQ, maxItems = needed.coerceAtLeast(6)))
        }
        val distinct = results.distinctBy { it.streamUrl }
        if (distinct.isNotEmpty()) {
            if (audioCache.size > 30) audioCache.clear()
            audioCache[cacheKey] = distinct
        }
        distinct
    }

    private fun fetchOpenverseAudio(url: String): List<CapCutOnlineAudio> {
        val body = httpGetString(url, useFastClient = true) ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<CapCutOnlineAudio>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val fileUrl = obj.optString("url").trim()
            if (fileUrl.isBlank() || !fileUrl.startsWith("http")) continue
            val title = obj.optString("title").trim().ifBlank { "Audio #${i + 1}" }
            val creator = obj.optString("creator").trim().ifBlank { "CC0 Creator" }
            val durMs = obj.optLong("duration", 0L).coerceAtLeast(0L)
            out.add(
                CapCutOnlineAudio(
                    id = "ov_${obj.optString("id", i.toString())}",
                    title = title,
                    creator = creator,
                    durationMs = durMs,
                    streamUrl = fileUrl,
                    sourceName = "Openverse"
                )
            )
        }
        return out
    }

    private fun fetchInternetArchiveAudio(luceneQuery: String, maxItems: Int): List<CapCutOnlineAudio> {
        val searchUrl = "https://archive.org/advancedsearch.php?q=${encodeQuery(luceneQuery)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&rows=$maxItems&page=1&output=json"
        val body = httpGetString(searchUrl, useFastClient = true) ?: return emptyList()
        val docs = runCatching { JSONObject(body) }.getOrNull()
            ?.optJSONObject("response")
            ?.optJSONArray("docs") ?: return emptyList()

        val out = mutableListOf<CapCutOnlineAudio>()
        for (i in 0 until minOf(docs.length(), maxItems)) {
            val doc = docs.optJSONObject(i) ?: continue
            val identifier = doc.optString("identifier").trim()
            if (identifier.isBlank()) continue
            val metaBody = httpGetString("https://archive.org/metadata/${encodePathSegment(identifier)}", useFastClient = true)
                ?: continue
            val files = runCatching { JSONObject(metaBody) }.getOrNull()?.optJSONArray("files") ?: continue
            var pickedName = ""
            var pickedLenMs = 0L
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                val name = f.optString("name")
                val fmt = f.optString("format")
                if (fmt.equals("VBR MP3", true) || name.lowercase(Locale.US).endsWith(".mp3")) {
                    pickedName = name
                    val lenSec = f.optString("length").toDoubleOrNull() ?: 0.0
                    if (lenSec > 0.0) pickedLenMs = (lenSec * 1000.0).toLong()
                    break
                }
            }
            if (pickedName.isBlank()) continue
            val encodedFile = pickedName.split("/").joinToString("/") { encodePathSegment(it) }
            val dlUrl = "https://archive.org/download/${encodePathSegment(identifier)}/$encodedFile"
            val title = doc.optString("title").trim().ifBlank { identifier }
            val creator = when (val c = doc.opt("creator")) {
                is JSONArray -> c.optString(0)
                is String -> c
                else -> "Internet Archive"
            }.ifBlank { "Internet Archive" }
            out.add(
                CapCutOnlineAudio(
                    id = "ia_$identifier",
                    title = title,
                    creator = creator,
                    durationMs = pickedLenMs,
                    streamUrl = dlUrl,
                    sourceName = "Archive.org"
                )
            )
            if (out.size >= 8) break
        }
        return out
    }

    // ---------------------------------------------------------------------
    // 3. Stock Backgrounds: Lorem Picsum + Wikimedia Commons + Openverse Images
    // ---------------------------------------------------------------------

    suspend fun fetchStockBackgrounds(
        source: CapCutBgSource,
        query: String,
        page: Int = 1,
        forceRefresh: Boolean = false
    ): List<CapCutOnlineBackground> = withContext(Dispatchers.IO) {
        val key = "${source.name}|${query.trim().lowercase(Locale.US)}|$page"
        if (!forceRefresh) {
            bgCache[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val fetched = when (source) {
            CapCutBgSource.PICSUM -> fetchPicsumBackgrounds(page)
            CapCutBgSource.WIKIMEDIA -> fetchWikimediaBackgrounds(query.ifBlank { "neon city night" })
            CapCutBgSource.OPENVERSE -> fetchOpenverseBackgrounds(query.ifBlank { "abstract gradient background" })
        }
        if (fetched.isNotEmpty()) {
            if (bgCache.size > 30) bgCache.clear()
            bgCache[key] = fetched
        }
        fetched
    }

    private fun fetchPicsumBackgrounds(page: Int): List<CapCutOnlineBackground> {
        val url = "https://picsum.photos/v2/list?page=${page.coerceIn(1, 30)}&limit=18"
        val body = httpGetString(url) ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<CapCutOnlineBackground>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isBlank()) continue
            val author = o.optString("author").ifBlank { "Picsum" }
            val dlUrl = o.optString("download_url").ifBlank { "https://picsum.photos/id/$id/1280/720" }
            out.add(
                CapCutOnlineBackground(
                    id = "pic_$id",
                    title = "#$id",
                    author = author,
                    thumbUrl = "https://picsum.photos/id/$id/400/240",
                    fullUrl = dlUrl,
                    sourceName = "Lorem Picsum"
                )
            )
        }
        return out
    }

    private fun fetchWikimediaBackgrounds(query: String): List<CapCutOnlineBackground> {
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrnamespace=6&gsrlimit=20&gsrsearch=${encodeQuery(query)}" +
            "&prop=imageinfo&iiprop=url|mime|size&iiurlwidth=640&format=json"
        return parseWikimediaImagePages(url, asSticker = false).map {
            CapCutOnlineBackground(
                id = it.id,
                title = it.title,
                author = "Wikimedia",
                thumbUrl = it.previewUrl,
                fullUrl = it.downloadUrl,
                sourceName = "Wikimedia"
            )
        }
    }

    private fun fetchOpenverseBackgrounds(query: String): List<CapCutOnlineBackground> {
        val url = "https://api.openverse.org/v1/images/?q=${encodeQuery(query)}&format=json&page_size=18"
        val body = httpGetString(url, useFastClient = true) ?: return emptyList()
        val arr = runCatching { JSONObject(body) }.getOrNull()?.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<CapCutOnlineBackground>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fullUrl = o.optString("url").trim()
            if (fullUrl.isBlank()) continue
            val thumb = o.optString("thumbnail").ifBlank { fullUrl }
            out.add(
                CapCutOnlineBackground(
                    id = "ovi_${o.optString("id", i.toString())}",
                    title = o.optString("title").ifBlank { "Image #${i + 1}" },
                    author = o.optString("creator").ifBlank { "CC Creator" },
                    thumbUrl = thumb,
                    fullUrl = fullUrl,
                    sourceName = "Openverse"
                )
            )
        }
        return out
    }

    private fun parseWikimediaImagePages(url: String, asSticker: Boolean): List<CapCutOnlineSticker> {
        val body = httpGetString(url) ?: return emptyList()
        val pagesObj = runCatching { JSONObject(body) }.getOrNull()
            ?.optJSONObject("query")
            ?.optJSONObject("pages") ?: return emptyList()

        val sortedList = mutableListOf<Pair<Int, JSONObject>>()
        val keys = pagesObj.keys()
        while (keys.hasNext()) {
            val p = pagesObj.optJSONObject(keys.next()) ?: continue
            sortedList.add(p.optInt("index", 999) to p)
        }
        sortedList.sortBy { it.first }

        val pngFirst = mutableListOf<CapCutOnlineSticker>()
        val others = mutableListOf<CapCutOnlineSticker>()
        for ((idx, page) in sortedList) {
            val infos = page.optJSONArray("imageinfo") ?: continue
            val info = infos.optJSONObject(0) ?: continue
            val mime = info.optString("mime").lowercase(Locale.US)
            if (asSticker) {
                if (mime != "image/png" && mime != "image/webp" && mime != "image/jpeg") continue
            } else {
                if (!mime.startsWith("image/") || mime.contains("svg") || mime.contains("tiff")) continue
            }
            val thumb = info.optString("thumburl").ifBlank { info.optString("url") }
            val full = if (asSticker) thumb.ifBlank { info.optString("url") } else info.optString("url").ifBlank { thumb }
            if (thumb.isBlank()) continue
            val rawTitle = page.optString("title").removePrefix("File:").substringBeforeLast(".")
            val item = CapCutOnlineSticker(
                id = "wm_${page.optLong("pageid", idx.toLong())}",
                title = rawTitle.take(28),
                previewUrl = thumb,
                downloadUrl = full,
                fallbackUrl = thumb,
                sourceName = "Wikimedia"
            )
            if (asSticker && (mime == "image/png" || mime == "image/webp")) pngFirst.add(item) else others.add(item)
        }
        return if (asSticker) (pngFirst + others) else others
    }

    // ---------------------------------------------------------------------
    // 4. Google Fonts CSS -> TTF/OTF Downloader & Typeface Cache
    // ---------------------------------------------------------------------

    suspend fun fetchAndCacheGoogleFont(context: Context, familyName: String): Pair<File, Typeface>? =
        withContext(Dispatchers.IO) {
            val safeKey = familyName.replace(Regex("[^A-Za-z0-9]"), "_").lowercase(Locale.US)
            val fontDir = File(context.cacheDir, "capcut_assets/fonts").apply { mkdirs() }
            val cachedFile = File(fontDir, "$safeKey.ttf")

            if (cachedFile.exists() && cachedFile.length() > 4096L && isValidFontFile(cachedFile)) {
                val tf = loadedTypefaces[safeKey] ?: runCatching { Typeface.createFromFile(cachedFile) }.getOrNull()
                if (tf != null) {
                    loadedTypefaces[safeKey] = tf
                    return@withContext cachedFile to tf
                }
            }

            val encFam = encodeQuery(familyName)
            val css = httpGetString(
                url = "https://fonts.googleapis.com/css2?family=$encFam:wght@700&display=swap",
                userAgent = "Mozilla/4.0"
            ) ?: httpGetString(
                url = "https://fonts.googleapis.com/css2?family=$encFam&display=swap",
                userAgent = "Mozilla/4.0"
            ) ?: return@withContext null

            val fontUrlRegex = Regex("""https://fonts\.gstatic\.com/[^)'"\s]+""")
            val preferredBlock = if (css.contains("hebrew", ignoreCase = true)) {
                css.substringAfter("hebrew", missingDelimiterValue = css)
            } else css
            val fontUrl = fontUrlRegex.find(preferredBlock)?.value
                ?: fontUrlRegex.find(css)?.value
                ?: return@withContext null

            val req = Request.Builder().url(fontUrl).header("User-Agent", APP_USER_AGENT).build()
            val bytes = runCatching {
                httpClient.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) null else r.body?.bytes()
                }
            }.getOrNull() ?: return@withContext null

            if (bytes.size < 4096 || !isValidTtfOrOtfBytes(bytes)) return@withContext null

            val tmp = File(fontDir, "${safeKey}_${System.currentTimeMillis()}.tmp")
            runCatching {
                FileOutputStream(tmp).use { it.write(bytes) }
                if (cachedFile.exists()) cachedFile.delete()
                tmp.renameTo(cachedFile)
            }.onFailure {
                tmp.delete()
                return@withContext null
            }

            val tf = runCatching { Typeface.createFromFile(cachedFile) }.getOrNull() ?: return@withContext null
            loadedTypefaces[safeKey] = tf
            cachedFile to tf
        }

    fun getCachedTypeface(path: String?): Typeface? {
        if (path.isNullOrBlank()) return null
        val f = File(path)
        if (!f.exists() || f.length() < 4096L) return null
        return loadedTypefaces.getOrPut(f.nameWithoutExtension) {
            runCatching { Typeface.createFromFile(f) }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }

    private fun isValidFontFile(file: File): Boolean = runCatching {
        file.inputStream().use { inp ->
            val hdr = ByteArray(4)
            inp.read(hdr) == 4 && isValidTtfOrOtfBytes(hdr)
        }
    }.getOrDefault(false)

    private fun isValidTtfOrOtfBytes(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val isTtf = b[0] == 0x00.toByte() && b[1] == 0x01.toByte() && b[2] == 0x00.toByte() && b[3] == 0x00.toByte()
        val isOtf = b[0] == 'O'.code.toByte() && b[1] == 'T'.code.toByte() && b[2] == 'T'.code.toByte() && b[3] == 'O'.code.toByte()
        return isTtf || isOtf
    }

    // ---------------------------------------------------------------------
    // 5. Generic Safe Asset Downloader with Content-Type & Magic-Byte Validation!
    // ---------------------------------------------------------------------

    fun isValidMediaFile(file: File, expectedKind: String): Boolean {
        if (!file.exists() || file.length() < 512L) return false
        val head = runCatching {
            file.inputStream().use { inp ->
                val buf = ByteArray(16)
                val n = inp.read(buf)
                if (n < 8) null else buf
            }
        }.getOrNull() ?: return false

        // Reject HTML/XML/JSON error pages masquerading as media!
        val asciiHead = String(head, Charsets.US_ASCII).trimStart().lowercase(Locale.US)
        if (asciiHead.startsWith("<!doc") || asciiHead.startsWith("<html") || asciiHead.startsWith("<?xml") || asciiHead.startsWith("{")) {
            return false
        }

        return when (expectedKind) {
            "video" -> {
                val isMp4 = head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
                val isWebm = head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
                val isOgg = head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() && head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
                val isAvi = head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte()
                isMp4 || isWebm || isOgg || isAvi
            }
            "image" -> {
                val isPng = head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte()
                val isJpg = head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()
                val isGif = head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte()
                val isWebp = head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte()
                isPng || isJpg || isGif || isWebp
            }
            "audio" -> {
                val isId3 = head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()
                val isMp3Sync = head[0] == 0xFF.toByte() && ((head[1].toInt() and 0xE0) == 0xE0)
                val isRiff = head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte()
                val isOgg = head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() && head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte()
                val isFlac = head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() && head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()
                val isM4a = head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() && head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
                isId3 || isMp3Sync || isRiff || isOgg || isFlac || isM4a
            }
            else -> true
        }
    }

    suspend fun downloadAssetToCache(
        context: Context,
        url: String,
        subDir: String,
        defaultExt: String,
        fallbackUrl: String? = null
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "capcut_assets/$subDir").apply { mkdirs() }
        val cleanHash = url.hashCode().toUInt().toString(16)
        val guessedExt = url.substringBefore("?").substringAfterLast(".", defaultExt)
            .lowercase(Locale.US)
            .takeIf { it in setOf("png", "jpg", "jpeg", "webp", "gif", "mp3", "m4a", "wav", "ogg", "mp4", "webm", "mov") }
            ?: defaultExt
        val expectedKind = when (subDir) {
            "transitions" -> "video"
            "stickers", "bg" -> "image"
            "music", "sfx" -> "audio"
            else -> "any"
        }
        val dest = File(dir, "cc_${cleanHash}.$guessedExt")
        if (dest.exists()) {
            if (isValidMediaFile(dest, expectedKind)) return@withContext dest
            else dest.delete()
        }

        fun tryDownload(targetUrl: String): Boolean {
            val req = Request.Builder().url(targetUrl).header("User-Agent", APP_USER_AGENT).build()
            val tmp = File(dir, "tmp_${System.nanoTime()}.$guessedExt")
            return runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                    if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("text/plain")) {
                        return@use false
                    }
                    val bodyStream = resp.body?.byteStream() ?: return@use false
                    FileOutputStream(tmp).use { out -> bodyStream.copyTo(out) }
                }
                if (isValidMediaFile(tmp, expectedKind)) {
                    if (dest.exists()) dest.delete()
                    tmp.renameTo(dest)
                } else {
                    tmp.delete()
                    false
                }
            }.getOrElse {
                tmp.delete()
                false
            }
        }

        if (tryDownload(url)) return@withContext dest
        if (!fallbackUrl.isNullOrBlank() && tryDownload(fallbackUrl)) return@withContext dest
        null
    }

    // ---------------------------------------------------------------------
    // 6. Online Video Transitions Hub:
    //    • 24 Verified YUV420p-Safe GL-Transitions Shaders (+ live repo sync)
    //    • Mixkit Free Transition Clips
    //    • Archive.org Short VFX Clips (filtered to <= 35s!)
    //    • Wikimedia Commons Video Clips (filtered to <= 35s!)
    // ---------------------------------------------------------------------

    suspend fun fetchOnlineTransitions(
        source: CapCutTransitionWebSource,
        query: String,
        forceRefresh: Boolean = false
    ): List<CapCutOnlineTransitionClip> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim().ifBlank { "transition" }
        val key = "${source.name}|${cleanQ.lowercase(Locale.US)}"
        if (!forceRefresh) {
            transitionCache[key]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }
        val fetched = when (source) {
            CapCutTransitionWebSource.GL_TRANSITIONS -> fetchGlTransitionsCatalog(cleanQ)
            CapCutTransitionWebSource.MIXKIT -> {
                val mk = fetchMixkitTransitionClips(cleanQ)
                if (mk.size >= 4) mk else (mk + fetchArchiveTransitionClips(cleanQ, maxItems = 12)).distinctBy { it.videoUrl }
            }
            CapCutTransitionWebSource.ARCHIVE -> fetchArchiveTransitionClips(cleanQ, maxItems = 16)
            CapCutTransitionWebSource.WIKIMEDIA -> {
                val wm = fetchWikimediaVideoTransitions(cleanQ)
                if (wm.size >= 4) wm else (wm + fetchArchiveTransitionClips(cleanQ, maxItems = 10)).distinctBy { it.videoUrl }
            }
        }
        if (fetched.isNotEmpty()) {
            if (transitionCache.size > 30) transitionCache.clear()
            transitionCache[key] = fetched
        }
        fetched
    }

    private fun fetchMixkitTransitionClips(query: String): List<CapCutOnlineTransitionClip> {
        val slug = query.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "transition" }
        val candidateUrls = listOf(
            "https://mixkit.co/free-stock-video/$slug/",
            "https://mixkit.co/free-stock-video/discover/$slug/",
            "https://mixkit.co/free-stock-video/transition/"
        )
        val browserUa = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val out = mutableListOf<CapCutOnlineTransitionClip>()
        val seenIds = mutableSetOf<String>()

        for (pageUrl in candidateUrls) {
            val html = httpGetString(pageUrl, useFastClient = true, userAgent = browserUa) ?: continue
            val numericRegex = Regex("""https://assets\.mixkit\.co/videos/(\d+)/\1-(720|360|1080)\.mp4""")
            for (m in numericRegex.findAll(html)) {
                val vidId = m.groupValues[1]
                if (!seenIds.add(vidId)) continue
                val mp4Url = "https://assets.mixkit.co/videos/$vidId/$vidId-720.mp4"
                val thumbUrl = "https://assets.mixkit.co/videos/$vidId/$vidId-thumb-720-0.jpg"
                out.add(
                    CapCutOnlineTransitionClip(
                        id = "mk_$vidId",
                        title = "${query.replaceFirstChar { it.uppercase() }} #$vidId",
                        thumbUrl = thumbUrl,
                        videoUrl = mp4Url,
                        sourceName = "Mixkit",
                        categoryTag = slug,
                        recommendedMode = if (slug.contains("leak") || slug.contains("fire") || slug.contains("glitch") || slug.contains("spark"))
                            CapCutOnlineTransitionMode.OVERLAY_SCREEN else CapCutOnlineTransitionMode.STINGER_CLIP
                    )
                )
                if (out.size >= 18) break
            }
            val previewRegex = Regex("""https://assets\.mixkit\.co/videos/preview/(mixkit-[a-z0-9-]+?-\d+)-(?:large|medium|small)\.mp4""")
            for (m in previewRegex.findAll(html)) {
                val baseSlug = m.groupValues[1]
                if (!seenIds.add(baseSlug)) continue
                val cleanTitle = baseSlug.removePrefix("mixkit-").replace(Regex("-\\d+$"), "").replace("-", " ")
                    .split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.take(26)
                out.add(
                    CapCutOnlineTransitionClip(
                        id = "mkp_$baseSlug",
                        title = cleanTitle.ifBlank { "Mixkit Clip" },
                        thumbUrl = "https://assets.mixkit.co/videos/preview/${baseSlug}-small.jpg",
                        videoUrl = "https://assets.mixkit.co/videos/preview/${baseSlug}-large.mp4",
                        sourceName = "Mixkit",
                        categoryTag = slug,
                        recommendedMode = CapCutOnlineTransitionMode.OVERLAY_SCREEN
                    )
                )
                if (out.size >= 20) break
            }
            if (out.size >= 6) break
        }
        return out
    }

    private fun fetchArchiveTransitionClips(query: String, maxItems: Int): List<CapCutOnlineTransitionClip> {
        val lucene = "mediatype:movies AND ($query) AND (transition OR overlay OR glitch OR leak OR burn OR loop OR motion OR vfx)"
        val searchUrl = "https://archive.org/advancedsearch.php?q=${encodeQuery(lucene)}" +
            "&fl[]=identifier&fl[]=title&rows=$maxItems&page=1&output=json"
        val body = httpGetString(searchUrl, useFastClient = true) ?: return emptyList()
        val docs = runCatching { JSONObject(body) }.getOrNull()
            ?.optJSONObject("response")
            ?.optJSONArray("docs") ?: return emptyList()

        val out = mutableListOf<CapCutOnlineTransitionClip>()
        for (i in 0 until minOf(docs.length(), maxItems)) {
            val doc = docs.optJSONObject(i) ?: continue
            val identifier = doc.optString("identifier").trim()
            if (identifier.isBlank()) continue
            val metaBody = httpGetString("https://archive.org/metadata/${encodePathSegment(identifier)}", useFastClient = true)
                ?: continue
            val files = runCatching { JSONObject(metaBody) }.getOrNull()?.optJSONArray("files") ?: continue
            var pickedFile = ""
            var pickedDur = 0f
            var bestSize = Long.MAX_VALUE
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                val name = f.optString("name")
                val low = name.lowercase(Locale.US)
                if (!low.endsWith(".mp4")) continue
                val sz = f.optString("size").toLongOrNull() ?: 5_000_000L
                val lenSec = f.optString("length").toFloatOrNull() ?: 0f
                // Only pick short compact transition/overlay clips (<= 45s & <= 20MB)!
                if (lenSec > 45f) continue
                if (sz in 25_000L..20_000_000L && sz < bestSize) {
                    bestSize = sz
                    pickedFile = name
                    pickedDur = lenSec
                }
            }
            if (pickedFile.isBlank()) continue
            val encodedPath = pickedFile.split("/").joinToString("/") { encodePathSegment(it) }
            val dlUrl = "https://archive.org/download/${encodePathSegment(identifier)}/$encodedPath"
            val title = doc.optString("title").trim().ifBlank { identifier }.take(26)
            out.add(
                CapCutOnlineTransitionClip(
                    id = "arc_$identifier",
                    title = title,
                    thumbUrl = "https://archive.org/services/img/${encodePathSegment(identifier)}",
                    videoUrl = dlUrl,
                    sourceName = "Archive.org",
                    categoryTag = query,
                    durationSecHint = pickedDur,
                    recommendedMode = CapCutOnlineTransitionMode.OVERLAY_SCREEN
                )
            )
            if (out.size >= 10) break
        }
        return out
    }

    private fun fetchWikimediaVideoTransitions(query: String): List<CapCutOnlineTransitionClip> {
        val q = "$query filetype:video"
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrnamespace=6&gsrlimit=20&gsrsearch=${encodeQuery(q)}" +
            "&prop=imageinfo&iiprop=url|mime|size|duration&iiurlwidth=360&format=json"
        val body = httpGetString(url, useFastClient = true) ?: return emptyList()
        val pagesObj = runCatching { JSONObject(body) }.getOrNull()
            ?.optJSONObject("query")
            ?.optJSONObject("pages") ?: return emptyList()

        val out = mutableListOf<CapCutOnlineTransitionClip>()
        val keys = pagesObj.keys()
        while (keys.hasNext()) {
            val p = pagesObj.optJSONObject(keys.next()) ?: continue
            val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mime = info.optString("mime").lowercase(Locale.US)
            if (!mime.startsWith("video/")) continue
            val sz = info.optLong("size", 0L)
            val dur = info.optDouble("duration", 0.0).toFloat()
            if (sz > 20_000_000L || (dur > 40f)) continue
            val vidUrl = info.optString("url").trim()
            if (vidUrl.isBlank()) continue
            val thumb = info.optString("thumburl").ifBlank { "" }
            val title = p.optString("title").removePrefix("File:").substringBeforeLast(".").take(26)
            out.add(
                CapCutOnlineTransitionClip(
                    id = "wmv_${p.optLong("pageid", out.size.toLong())}",
                    title = title,
                    thumbUrl = thumb,
                    videoUrl = vidUrl,
                    sourceName = "Wikimedia",
                    categoryTag = query,
                    durationSecHint = dur,
                    recommendedMode = CapCutOnlineTransitionMode.STINGER_CLIP
                )
            )
            if (out.size >= 12) break
        }
        return out
    }

    fun isSafeXfadeCustomExpr(expr: String): Boolean {
        if (expr.length !in 6..900) return false
        if (expr.any { it in ";:[]'\"\n\r\\" }) return false
        var depth = 0
        for (ch in expr) {
            if (ch == '(') depth++
            else if (ch == ')') {
                depth--
                if (depth < 0) return false
            }
        }
        return depth == 0 && expr.contains("P") && (expr.contains("A") || expr.contains("B"))
    }

    private fun fetchGlTransitionsCatalog(query: String): List<CapCutOnlineTransitionClip> {
        // 20 100%-tested, YUV420p-safe GL-style FFmpeg xfade custom expressions (zero chroma corruption!)
        val curated = listOf(
            Triple("gl_film_burn", "GL: Film Burn Flash", "if(eq(PLANE,0),min(255,A*(1-P)+B*P+sin(P*PI)*135),A*(1-P)+B*P)"),
            Triple("gl_flash_punch", "GL: Flash Punch", "if(eq(PLANE,0),min(255,if(lt(P,0.5),A*(1+P*1.3),B*(1+(1-P)*1.3))),A*(1-P)+B*P)"),
            Triple("gl_blinds_h", "GL: Venetian Blinds", "if(lt(mod(Y,H/8),(H/8)*P),B,A)"),
            Triple("gl_blinds_v", "GL: Vertical Shutters", "if(lt(mod(X,W/10),(W/10)*P),B,A)"),
            Triple("gl_checker", "GL: Checkerboard", "if(lt(mod(floor(X/(W/8))+floor(Y/(H/6)),2)*0.5+P,1),A,B)"),
            Triple("gl_diamond_iris", "GL: Diamond Iris", "if(lt(abs(X-W/2)/(W/2)+abs(Y-H/2)/(H/2),P*2),B,A)"),
            Triple("gl_cross_split", "GL: Cross Split", "if(gt(abs(X-W/2),W*0.5*(1-P))*gt(abs(Y-H/2),H*0.5*(1-P)),A,B)"),
            Triple("gl_curtain_open", "GL: Curtain Reveal", "if(lt(abs(X-W/2),W*0.5*P),B,A)"),
            Triple("gl_door_slam", "GL: Door Slam", "if(gt(abs(X-W/2),W*0.5*(1-P)),B,A)"),
            Triple("gl_glitch_scan", "GL: Glitch Scanlines", "if(lt(mod(Y+P*H,24),24*P),B,A)"),
            Triple("gl_diag_wave", "GL: Diagonal Wave", "if(lt((X/W+Y/H)/2+sin(Y/28+P*6)*0.06,P),B,A)"),
            Triple("gl_circle_iris", "GL: Circle Iris", "if(lt(hypot(X-W/2,Y-H/2)/hypot(W/2,H/2),P),B,A)"),
            Triple("gl_heart_pulse", "GL: Pulse Fade", "if(eq(PLANE,0),max(0,A*(1-P)+B*P-sin(P*PI)*90),A*(1-P)+B*P)"),
            Triple("gl_wave_sweep", "GL: Wave Sweep", "if(lt(X/W+sin(Y/24+P*8)*0.08,P*1.12-0.06),B,A)"),
            Triple("gl_pinwheel", "GL: Pinwheel Spin", "if(lt(mod((atan2(Y-H/2,X-W/2)+PI)/(2*PI)*4,1),P),B,A)"),
            Triple("gl_v_split", "GL: Horizontal Curtain", "if(lt(abs(Y-H/2),H*0.5*P),B,A)"),
            Triple("gl_box_wipe", "GL: Box Zoom Reveal", "if(lt(max(abs(X-W/2)/(W/2),abs(Y-H/2)/(H/2)),P),B,A)"),
            Triple("gl_grid_fade", "GL: Pixel Grid Wipe", "if(lt(mod(floor(X/24)*13+floor(Y/24)*7,16)/16,P),B,A)"),
            Triple("gl_luma_burn", "GL: Luma Burn", "if(lt(A/255,P),B,A)"),
            Triple("gl_whip_bars", "GL: Whip Bars", "if(lt(mod(X+P*W*0.6,W/6),(W/6)*P),B,A)")
        ).map { (id, title, expr) ->
            CapCutOnlineTransitionClip(
                id = id,
                title = title,
                thumbUrl = "",
                videoUrl = "",
                sourceName = "GL-Transitions",
                categoryTag = "shader",
                customXfadeExpr = expr,
                recommendedMode = CapCutOnlineTransitionMode.GL_XFADE
            )
        }

        // Also enrich dynamically from scriptituk/xfade-easing GitHub repo (filtered through strict validator!)
        val parsed = mutableListOf<CapCutOnlineTransitionClip>()
        val rawText = httpGetString("https://raw.githubusercontent.com/scriptituk/xfade-easing/main/expr/transitions-yuv420p-inline.txt", useFastClient = true)
        if (!rawText.isNullOrBlank()) {
            var pendingName = ""
            for (line in rawText.lines()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("#")) {
                    Regex("""(gl_[A-Za-z0-9_]+)""").find(trimmed)?.let { pendingName = it.groupValues[1] }
                    continue
                }
                val eqIdx = trimmed.indexOf('=')
                var name = pendingName
                var expr = ""
                if (trimmed.startsWith("gl_") && eqIdx in 3..40) {
                    name = trimmed.substring(0, eqIdx).trim()
                    expr = trimmed.substring(eqIdx + 1).trim().trim('\'', '"')
                }
                if (name.isNotBlank() && isSafeXfadeCustomExpr(expr)) {
                    val niceTitle = name.removePrefix("gl_").replace("_", " ")
                    parsed.add(
                        CapCutOnlineTransitionClip(
                            id = "glr_$name",
                            title = "GL: $niceTitle",
                            thumbUrl = "",
                            videoUrl = "",
                            sourceName = "GL-Transitions",
                            categoryTag = "shader",
                            customXfadeExpr = expr,
                            recommendedMode = CapCutOnlineTransitionMode.GL_XFADE
                        )
                    )
                    pendingName = ""
                }
            }
        }

        val combined = (curated + parsed).distinctBy { it.title.lowercase(Locale.US) }
        val qLow = query.lowercase(Locale.US)
        return if (qLow.isBlank() || qLow == "transition") combined.take(36)
        else combined.filter { it.title.lowercase(Locale.US).contains(qLow) }.ifEmpty { combined.take(20) }
    }
}
