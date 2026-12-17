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
// SONIFY CAPCUT PRO — ONLINE ASSET ENGINE v2
// • 9 Live Sticker & Overlay Providers (Keyless, Transparent PNGs + Auto-Fallback)
// • Live CC0 SFX & Background Music (Openverse + Internet Archive Failover)
// • 18 Live Downloadable Google Fonts (Full Hebrew RTL + English Display)
// • 3 Live HD Stock Background Galleries with Pagination
// • In-Memory Caching + Resilient Auto-Fallback Image Composable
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

    private const val APP_USER_AGENT = "SonifyMediaEditor/3.0 (Android; contact@sonify.app)"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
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
        "bottts",
        "fun-emoji",
        "adventurer",
        "lorelei",
        "avataaars",
        "thumbs",
        "shapes",
        "pixel-art",
        "big-smile",
        "micah",
        "notionists",
        "open-peeps"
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
            .header("Accept", "application/json, text/css, */*")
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
    // 5. Generic Safe Asset Downloader with Disk Cache
    // ---------------------------------------------------------------------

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
            .takeIf { it in setOf("png", "jpg", "jpeg", "webp", "mp3", "m4a", "wav", "ogg") }
            ?: defaultExt
        val dest = File(dir, "cc_${cleanHash}.$guessedExt")
        if (dest.exists() && dest.length() > 256L) return@withContext dest

        fun tryDownload(targetUrl: String): Boolean {
            val req = Request.Builder().url(targetUrl).header("User-Agent", APP_USER_AGENT).build()
            val tmp = File(dir, "tmp_${System.nanoTime()}.$guessedExt")
            return runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val bodyStream = resp.body?.byteStream() ?: return@use false
                    FileOutputStream(tmp).use { out -> bodyStream.copyTo(out) }
                }
                if (tmp.exists() && tmp.length() > 256L) {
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
}
