package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.webkit.WebResourceResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

// =====================================================================
// OMNIBEAT GAMES CLOUD ENGINE — BRIDGE, MODELS, CATALOG, STREAM & OFFLINE ZIP
// =====================================================================

object OmniBeatGamesBridge {
    private val _showGamesHub = MutableStateFlow(false)
    val showGamesHub: StateFlow<Boolean> = _showGamesHub.asStateFlow()

    fun open() {
        _showGamesHub.value = true
    }

    fun close() {
        _showGamesHub.value = false
    }
}

enum class GameOrientationPref(val wireKey: String) {
    PORTRAIT("portrait"),
    LANDSCAPE("landscape"),
    AUTO("auto");

    companion object {
        fun fromWire(raw: String?): GameOrientationPref = when (raw?.trim()?.lowercase()) {
            "landscape" -> LANDSCAPE
            "auto" -> AUTO
            else -> PORTRAIT
        }
    }
}

data class GameSourceSite(
    val id: String,
    val name: String,
    val catalogUrl: String,
    val isBuiltIn: Boolean = false
)

data class CloudGameItem(
    val id: String,
    val title: String,
    val titleEn: String = "",
    val description: String = "",
    val descriptionEn: String = "",
    val category: String = "ארקייד",
    val version: String = "1.0.0",
    val sizeMb: Double = 0.0,
    val orientation: GameOrientationPref = GameOrientationPref.PORTRAIT,
    val coverUrl: String = "",
    val playUrl: String = "",
    val offlineZipUrl: String = "",
    val featured: Boolean = false,
    val sourceId: String = "",
    val isBuiltInNative: Boolean = false,
    val nativeTarget: SearchSecretTarget? = null,
    val accentHex: Long = 0xFF38E8FFL
) {
    fun displayTitle(isEn: Boolean): String = if (isEn && titleEn.isNotBlank()) titleEn else title
    fun displayDesc(isEn: Boolean): String = if (isEn && descriptionEn.isNotBlank()) descriptionEn else description
    val sizeLabel: String
        get() = when {
            isBuiltInNative -> "מובנה"
            sizeMb >= 1.0 -> String.format(Locale.US, "%.1f MB", sizeMb)
            sizeMb > 0.0 -> String.format(Locale.US, "%.0f KB", sizeMb * 1024.0)
            else -> ""
        }
}

data class OfflineGameRecord(
    val game: CloudGameItem,
    val localDirPath: String,
    val entryRelPath: String = "index.html",
    val installedVersion: String = "1.0.0",
    val sizeBytes: Long = 0L,
    val downloadedAtMs: Long = System.currentTimeMillis()
) {
    val sizeLabel: String
        get() {
            val mb = sizeBytes / (1024.0 * 1024.0)
            return if (mb >= 1.0) String.format(Locale.US, "%.1f MB", mb)
            else String.format(Locale.US, "%.0f KB", (sizeBytes / 1024.0).coerceAtLeast(1.0))
        }
}

data class GameDownloadProgress(
    val gameId: String,
    val title: String,
    val progressPct: Int,
    val statusLabel: String
)

// =====================================================================
// PERSISTENT STORE (Sources, Offline Games, Favorites, Scores, Cache)
// =====================================================================
object OmniBeatGamesStore {
    private const val PREF_NAME = "omnibeat_games_cloud_v1"
    private const val KEY_SOURCES = "sources_json"
    private const val KEY_ACTIVE_SOURCE = "active_source_id"
    private const val KEY_OFFLINE_GAMES = "offline_games_json"
    private const val KEY_LIKED_IDS = "liked_game_ids"
    private const val KEY_RECENT_IDS = "recent_game_ids"
    private const val KEY_BEST_SCORES = "best_scores_json"
    private const val KEY_CACHED_CATALOG = "cached_catalog_json"

    // Replace with your GitHub Pages URL once deployed (or add it directly inside the app's Sources dialog!)
    const val DEFAULT_GAMES_CATALOG_URL = "https://arirpays-hue.github.io/verbose-rotary-phone/catalog.json"

    @Volatile
    private var loaded = false

    val builtInNativeGames: List<CloudGameItem> = listOf(
        CloudGameItem(
            id = "native_chess_3d",
            title = "שחמט 3D מלכותי",
            titleEn = "3D Royal Chess",
            description = "כלי שיש תלת-ממדיים, לוח פרספקטיבה, מנוע AI רב-דרגות ומשחק ל-2 שחקנים.",
            descriptionEn = "Sculpted 3D marble pieces, tabletop perspective board, Grandmaster AI & 2-Player.",
            category = "לוח 3D",
            version = "3.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.CHESS,
            accentHex = 0xFFE5BE72L
        ),
        CloudGameItem(
            id = "native_checkers_3d",
            title = "דמקה 3D",
            titleEn = "3D Royal Checkers",
            description = "דמקה תלת-ממדית עם הכתרת מלכה, אכילות שרשרת, AI חכם ו-2 שחקנים.",
            descriptionEn = "3D marble checkers with crowned kings, multi-jumps, smart AI & 2-Player.",
            category = "לוח 3D",
            version = "3.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.CHECKERS,
            accentHex = 0xFFD97706L
        ),
        CloudGameItem(
            id = "native_backgammon_3d",
            title = "שש-בש 3D",
            titleEn = "3D Royal Backgammon",
            description = "לוח עץ אגוז, אנימציית קוביות תלת-ממדית, חוקי מארס, AI חכם ו-2 שחקנים.",
            descriptionEn = "Walnut & marble 3D backgammon with tumbling dice physics, Mars rules & AI.",
            category = "לוח 3D",
            version = "3.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.BACKGAMMON,
            accentHex = 0xFFB45309L
        ),
        CloudGameItem(
            id = "native_connect4_3d",
            title = "4 בשורה 3D",
            titleEn = "3D Connect Four",
            description = "לוח כחול תלת-ממדי עם דיסקיות בפיזיקת נפילה אמיתית, AI או 2 שחקנים.",
            descriptionEn = "3D board with glossy red & yellow discs, bounce physics, smart AI & 2-Player.",
            category = "לוח 3D",
            version = "3.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.CONNECT4,
            accentHex = 0xFF3B82F6L
        ),
        CloudGameItem(
            id = "native_pacman_3d",
            title = "פקמן 3D • 5,000 שלבים",
            titleEn = "Pac-Man 3D • 5,000 Stages",
            description = "10 סוגי רוחות רפאים, קרבות בוס כל 5 שלבים, טורבו פאזה וקומבו.",
            descriptionEn = "10 ghost classes, boss battles every 5 stages, phase dash & combos.",
            category = "ארקייד",
            version = "5.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.PACMAN,
            accentHex = 0xFFFFD54FL
        ),
        CloudGameItem(
            id = "native_battleship_hd",
            title = "הטבעת ספינות HD",
            titleEn = "Naval Warfare HD",
            description = "12 זירות ים, טילים, מוקשים ימיים, מטוסים, לוויין ו-5,000 קרבות.",
            descriptionEn = "12 ocean theaters, cruise missiles, torpedoes, jets & 5,000 naval battles.",
            category = "אקשן",
            version = "5.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.BATTLESHIP,
            accentHex = 0xFF00B8D4L
        ),
        CloudGameItem(
            id = "native_minesweeper",
            title = "שולה מוקשים קוונטי",
            titleEn = "Quantum Minesweeper",
            description = "לוח זכוכית תלת-ממדי, פתיחה בטוחה תמיד, סורק לייזר ו-5,000 לוחות.",
            descriptionEn = "3D obsidian-glass grids, safe first tap, quantum scanner & 5,000 levels.",
            category = "פאזל",
            version = "5.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.MINESWEEPER,
            accentHex = 0xFFFF5286L
        ),
        CloudGameItem(
            id = "native_brick_breaker",
            title = "שובר לבנים ניאון",
            titleEn = "Neon Brick Breaker",
            description = "כדורי אש, ריבוי כדורים, לבנים מתפוצצות ו-5,000 מבנים.",
            descriptionEn = "Fireballs, multi-ball frenzy, plasma bricks & 5,000 formations.",
            category = "ארקייד",
            version = "5.0",
            isBuiltInNative = true,
            nativeTarget = SearchSecretTarget.BRICK_BREAKER,
            accentHex = 0xFFC084FCL
        )
    )

    private val _sources = MutableStateFlow<List<GameSourceSite>>(emptyList())
    val sources: StateFlow<List<GameSourceSite>> = _sources.asStateFlow()

    private val _activeSourceId = MutableStateFlow("")
    val activeSourceId: StateFlow<String> = _activeSourceId.asStateFlow()

    private val _cloudGames = MutableStateFlow<List<CloudGameItem>>(emptyList())
    val cloudGames: StateFlow<List<CloudGameItem>> = _cloudGames.asStateFlow()

    private val _offlineGames = MutableStateFlow<List<OfflineGameRecord>>(emptyList())
    val offlineGames: StateFlow<List<OfflineGameRecord>> = _offlineGames.asStateFlow()

    private val _likedGameIds = MutableStateFlow<Set<String>>(emptySet())
    val likedGameIds: StateFlow<Set<String>> = _likedGameIds.asStateFlow()

    private val _bestScores = MutableStateFlow<Map<String, Int>>(emptyMap())
    val bestScores: StateFlow<Map<String, Int>> = _bestScores.asStateFlow()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            val savedSources = parseSources(p.getString(KEY_SOURCES, null))
            val defaultUrl = normalizeCatalogUrl(DEFAULT_GAMES_CATALOG_URL)
            val defaultSite = if (defaultUrl.isNotBlank()) {
                GameSourceSite("default_cloud", "OmniBeat Games Cloud", defaultUrl, isBuiltIn = true)
            } else null
            val finalSources = when {
                defaultSite == null -> savedSources
                savedSources.isEmpty() -> listOf(defaultSite)
                savedSources.none { it.catalogUrl.equals(defaultUrl, ignoreCase = true) } -> listOf(defaultSite) + savedSources
                else -> savedSources
            }
            _sources.value = finalSources
            val savedActive = p.getString(KEY_ACTIVE_SOURCE, "").orEmpty()
            _activeSourceId.value = if (finalSources.any { it.id == savedActive }) savedActive else finalSources.firstOrNull()?.id.orEmpty()

            // Prune missing offline folders cleanly
            val parsedOffline = parseOfflineRecords(p.getString(KEY_OFFLINE_GAMES, null))
                .filter { rec -> File(rec.localDirPath, rec.entryRelPath).exists() }
            _offlineGames.value = parsedOffline

            _likedGameIds.value = p.getStringSet(KEY_LIKED_IDS, emptySet()).orEmpty().toSet()
            _bestScores.value = parseScores(p.getString(KEY_BEST_SCORES, null))

            val cachedCat = p.getString(KEY_CACHED_CATALOG, null)
            if (!cachedCat.isNullOrBlank()) {
                val activeSrc = finalSources.firstOrNull { it.id == _activeSourceId.value }
                if (activeSrc != null) {
                    _cloudGames.value = OmniBeatGamesRepository.parseCatalogJson(cachedCat, activeSrc)
                }
            }
            loaded = true
        }
    }

    fun normalizeCatalogUrl(rawInput: String): String {
        var u = rawInput.trim()
        if (u.isBlank()) return ""
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
            u = "https://$u"
        }
        val cleanNoQuery = u.substringBefore('?').substringBefore('#')
        return when {
            cleanNoQuery.endsWith(".json", ignoreCase = true) -> u
            cleanNoQuery.endsWith("/index.html", ignoreCase = true) -> cleanNoQuery.removeSuffix("index.html") + "catalog.json"
            cleanNoQuery.endsWith("/admin.html", ignoreCase = true) -> cleanNoQuery.removeSuffix("admin.html") + "catalog.json"
            else -> cleanNoQuery.trimEnd('/') + "/catalog.json"
        }
    }

    fun addOrUpdateSource(context: Context, nameInput: String, rawUrl: String): GameSourceSite? {
        ensureLoaded(context)
        val normalized = normalizeCatalogUrl(rawUrl)
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(normalized)) return null
        val host = runCatching { Uri.parse(normalized).host.orEmpty().removePrefix("www.") }.getOrDefault("Games Cloud")
        val finalName = nameInput.trim().ifBlank { host }
        val existing = _sources.value.firstOrNull { it.catalogUrl.equals(normalized, ignoreCase = true) }
        val item = existing?.copy(name = finalName) ?: GameSourceSite(
            id = "src_${System.currentTimeMillis()}",
            name = finalName,
            catalogUrl = normalized,
            isBuiltIn = false
        )
        val next = listOf(item) + _sources.value.filterNot { it.id == item.id }
        _sources.value = next
        _activeSourceId.value = item.id
        persistSources(context, next, item.id)
        return item
    }

    fun selectSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        if (_sources.value.any { it.id == sourceId }) {
            _activeSourceId.value = sourceId
            prefs(context).edit().putString(KEY_ACTIVE_SOURCE, sourceId).apply()
        }
    }

    fun removeSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        val next = _sources.value.filterNot { it.id == sourceId }
        _sources.value = next
        val nextActive = if (_activeSourceId.value == sourceId) next.firstOrNull()?.id.orEmpty() else _activeSourceId.value
        _activeSourceId.value = nextActive
        persistSources(context, next, nextActive)
        if (next.isEmpty()) {
            _cloudGames.value = emptyList()
        }
    }

    fun updateCachedCatalog(context: Context, rawJson: String, games: List<CloudGameItem>) {
        _cloudGames.value = games
        prefs(context).edit().putString(KEY_CACHED_CATALOG, rawJson).apply()
    }

    fun saveOfflineRecord(context: Context, record: OfflineGameRecord) {
        ensureLoaded(context)
        val next = listOf(record) + _offlineGames.value.filterNot { it.game.id == record.game.id }
        _offlineGames.value = next
        persistOfflineRecords(context, next)
    }

    fun deleteOfflineGame(context: Context, gameId: String) {
        ensureLoaded(context)
        val target = _offlineGames.value.firstOrNull { it.game.id == gameId }
        if (target != null) {
            runCatching { File(target.localDirPath).deleteRecursively() }
        }
        val next = _offlineGames.value.filterNot { it.game.id == gameId }
        _offlineGames.value = next
        persistOfflineRecords(context, next)
    }

    fun getOfflineRecord(gameId: String): OfflineGameRecord? =
        _offlineGames.value.firstOrNull { it.game.id == gameId }

    fun toggleLike(context: Context, gameId: String) {
        ensureLoaded(context)
        val cur = _likedGameIds.value
        val next = if (gameId in cur) cur - gameId else cur + gameId
        _likedGameIds.value = next
        prefs(context).edit().putStringSet(KEY_LIKED_IDS, next).apply()
    }

    fun recordBestScore(context: Context, gameId: String, score: Int) {
        ensureLoaded(context)
        if (score <= 0) return
        val cur = _bestScores.value[gameId] ?: 0
        if (score > cur) {
            val next = _bestScores.value + (gameId to score)
            _bestScores.value = next
            val obj = JSONObject()
            next.forEach { (k, v) -> obj.put(k, v) }
            prefs(context).edit().putString(KEY_BEST_SCORES, obj.toString()).apply()
        }
    }

    private fun persistSources(context: Context, list: List<GameSourceSite>, activeId: String) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("catalogUrl", s.catalogUrl)
                put("isBuiltIn", s.isBuiltIn)
            })
        }
        prefs(context).edit()
            .putString(KEY_SOURCES, arr.toString())
            .putString(KEY_ACTIVE_SOURCE, activeId)
            .apply()
    }

    private fun parseSources(raw: String?): List<GameSourceSite> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("catalogUrl").trim()
                    if (u.isBlank()) continue
                    add(
                        GameSourceSite(
                            id = o.optString("id").ifBlank { "src_$i" },
                            name = o.optString("name").ifBlank { "Games Cloud" },
                            catalogUrl = u,
                            isBuiltIn = o.optBoolean("isBuiltIn", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistOfflineRecords(context: Context, list: List<OfflineGameRecord>) {
        val arr = JSONArray()
        list.forEach { rec ->
            arr.put(JSONObject().apply {
                put("localDirPath", rec.localDirPath)
                put("entryRelPath", rec.entryRelPath)
                put("installedVersion", rec.installedVersion)
                put("sizeBytes", rec.sizeBytes)
                put("downloadedAtMs", rec.downloadedAtMs)
                put("game", gameToJson(rec.game))
            })
        }
        prefs(context).edit().putString(KEY_OFFLINE_GAMES, arr.toString()).apply()
    }

    private fun parseOfflineRecords(raw: String?): List<OfflineGameRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val gObj = o.optJSONObject("game") ?: continue
                    val dir = o.optString("localDirPath").trim()
                    if (dir.isBlank()) continue
                    add(
                        OfflineGameRecord(
                            game = jsonToGame(gObj),
                            localDirPath = dir,
                            entryRelPath = o.optString("entryRelPath", "index.html").ifBlank { "index.html" },
                            installedVersion = o.optString("installedVersion", "1.0.0"),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            downloadedAtMs = o.optLong("downloadedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseScores(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            val map = mutableMapOf<String, Int>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = o.optInt(k, 0)
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun gameToJson(g: CloudGameItem): JSONObject = JSONObject().apply {
        put("id", g.id)
        put("title", g.title)
        put("titleEn", g.titleEn)
        put("description", g.description)
        put("descriptionEn", g.descriptionEn)
        put("category", g.category)
        put("version", g.version)
        put("sizeMb", g.sizeMb)
        put("orientation", g.orientation.wireKey)
        put("coverUrl", g.coverUrl)
        put("playUrl", g.playUrl)
        put("offlineZipUrl", g.offlineZipUrl)
        put("featured", g.featured)
        put("sourceId", g.sourceId)
    }

    private fun jsonToGame(o: JSONObject): CloudGameItem = CloudGameItem(
        id = o.optString("id"),
        title = o.optString("title"),
        titleEn = o.optString("titleEn"),
        description = o.optString("description"),
        descriptionEn = o.optString("descriptionEn"),
        category = o.optString("category", "ארקייד"),
        version = o.optString("version", "1.0.0"),
        sizeMb = o.optDouble("sizeMb", 0.0),
        orientation = GameOrientationPref.fromWire(o.optString("orientation")),
        coverUrl = o.optString("coverUrl"),
        playUrl = o.optString("playUrl"),
        offlineZipUrl = o.optString("offlineZipUrl"),
        featured = o.optBoolean("featured", false),
        sourceId = o.optString("sourceId")
    )
}

// =====================================================================
// CATALOG FETCHER & COVER BITMAP CACHE
// =====================================================================
object OmniBeatGamesRepository {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val coverMemCache = object : LruCache<String, Bitmap>(24) {}

    suspend fun fetchCatalog(context: Context, source: GameSourceSite): Result<List<CloudGameItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sep = if (source.catalogUrl.contains("?")) "&" else "?"
                val req = Request.Builder()
                    .url("${source.catalogUrl}${sep}t=${System.currentTimeMillis()}")
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val games = parseCatalogJson(body, source)
                    OmniBeatGamesStore.updateCachedCatalog(context, body, games)
                    games
                }
            }
        }

    fun parseCatalogJson(rawJson: String, source: GameSourceSite): List<CloudGameItem> {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("games") ?: return emptyList()
        val baseUri = runCatching { URI(source.catalogUrl) }.getOrNull()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isBlank() || title.isBlank()) continue
                add(
                    CloudGameItem(
                        id = id,
                        title = title,
                        titleEn = o.optString("titleEn").trim(),
                        description = o.optString("description").trim(),
                        descriptionEn = o.optString("descriptionEn").trim(),
                        category = o.optString("category", "ארקייד").trim().ifBlank { "ארקייד" },
                        version = o.optString("version", "1.0.0").trim().ifBlank { "1.0.0" },
                        sizeMb = o.optDouble("sizeMb", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                        orientation = GameOrientationPref.fromWire(o.optString("orientation")),
                        coverUrl = resolveUrl(baseUri, o.optString("coverUrl")),
                        playUrl = resolveUrl(baseUri, o.optString("playUrl")),
                        offlineZipUrl = resolveUrl(baseUri, o.optString("offlineZipUrl")),
                        featured = o.optBoolean("featured", false),
                        sourceId = source.id,
                        isBuiltInNative = false
                    )
                )
            }
        }
    }

    private fun resolveUrl(base: URI?, raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return ""
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) return clean
        return runCatching { base?.resolve(clean)?.toString().orEmpty() }.getOrDefault(clean)
    }

    suspend fun loadCoverBitmap(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (clean.isBlank() || clean.endsWith(".svg", true)) return@withContext null
        coverMemCache.get(clean)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val cacheDir = File(context.applicationContext.cacheDir, "omnibeat_game_covers").apply { mkdirs() }
        val diskFile = File(cacheDir, "${clean.hashCode().toUInt().toString(16)}.img")
        if (diskFile.exists() && diskFile.length() > 100L) {
            runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()?.let { bmp ->
                coverMemCache.put(clean, bmp)
                return@withContext bmp
            }
        }

        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean)) return@withContext null
        runCatching {
            val req = Request.Builder().url(clean).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val sample = calculateSampleSize(opts.outWidth, opts.outHeight, 640, 440)
                val bmp = BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                ) ?: return@use null
                runCatching { diskFile.writeBytes(bytes) }
                coverMemCache.put(clean, bmp)
                bmp
            }
        }.getOrNull()
    }

    private fun calculateSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var inSample = 1
        if (h > reqH || w > reqW) {
            val halfH = h / 2
            val halfW = w / 2
            while ((halfH / inSample) >= reqH && (halfW / inSample) >= reqW) {
                inSample *= 2
            }
        }
        return inSample.coerceAtLeast(1)
    }
}

// =====================================================================
// OFFLINE GAME DOWNLOADER, ZIP EXTRACTOR & VIRTUAL HTTPS ASSET SERVER
// =====================================================================
object OmniBeatGameDownloadManager {
    const val OFFLINE_VIRTUAL_HOST = "omnibeat-offline.local"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val dlClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _activeDownloads = MutableStateFlow<Map<String, GameDownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, GameDownloadProgress>> = _activeDownloads.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    fun clearNotice() {
        _lastNotice.value = null
    }

    fun cancelDownload(gameId: String) {
        jobs.remove(gameId)?.cancel()
        _activeDownloads.update { it - gameId }
    }

    fun startOfflineDownload(context: Context, game: CloudGameItem, isEn: Boolean = false) {
        if (game.isBuiltInNative) return
        val downloadUrl = game.offlineZipUrl.ifBlank { game.playUrl }.trim()
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(downloadUrl)) {
            _lastNotice.value = if (isEn) "Invalid download URL for ${game.title}" else "קישור ההורדה של ${game.title} אינו תקין"
            return
        }
        jobs.remove(game.id)?.cancel()

        val appCtx = context.applicationContext
        val isZipBundle = game.offlineZipUrl.isNotBlank() || downloadUrl.substringBefore('?').endsWith(".zip", true)
        val safeFolder = game.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "game_${game.id.hashCode()}" }

        val job = scope.launch {
            try {
                updateProgress(game.id, game.displayTitle(isEn), 5, if (isEn) "Connecting..." else "מתחבר לשרת...")
                val baseRoot = File(appCtx.filesDir, "omnibeat_offline_games").apply { mkdirs() }
                val stagingDir = File(baseRoot, "${safeFolder}_staging_${System.currentTimeMillis()}").apply { mkdirs() }
                val finalDir = File(baseRoot, safeFolder)
                val tempArchive = File(appCtx.cacheDir, "${safeFolder}_dl.tmp")

                val req = Request.Builder().url(downloadUrl).build()
                dlClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty response")
                    val totalBytes = body.contentLength()
                    var downloaded = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(tempArchive).use { out ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                val pct = if (totalBytes > 0L) {
                                    ((downloaded * 80L) / totalBytes).toInt().coerceIn(5, 85)
                                } else -1
                                updateProgress(
                                    game.id,
                                    game.displayTitle(isEn),
                                    pct,
                                    if (isEn) "Downloading game files..." else "מוריד קבצי משחק..."
                                )
                            }
                        }
                    }
                }

                updateProgress(game.id, game.displayTitle(isEn), 90, if (isEn) "Installing offline..." else "פורס ומתקין לאופליין...")
                val entryRelPath = if (isZipBundle) {
                    extractZipSafely(tempArchive, stagingDir)
                } else {
                    tempArchive.copyTo(File(stagingDir, "index.html"), overwrite = true)
                    "index.html"
                }
                runCatching { tempArchive.delete() }

                // Download any streamed external SFX listed in sounds.json so offline play has 100% real audio!
                downloadExternalSoundsIfManifestExists(stagingDir, game, isEn)

                // Atomic swap into final folder
                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!stagingDir.renameTo(finalDir)) {
                    stagingDir.copyRecursively(finalDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }

                val installedSize = computeDirSize(finalDir)
                val record = OfflineGameRecord(
                    game = game,
                    localDirPath = finalDir.absolutePath,
                    entryRelPath = entryRelPath,
                    installedVersion = game.version,
                    sizeBytes = installedSize,
                    downloadedAtMs = System.currentTimeMillis()
                )
                OmniBeatGamesStore.saveOfflineRecord(appCtx, record)
                _lastNotice.value = if (isEn) {
                    "${game.displayTitle(true)} is ready to play offline!"
                } else {
                    "${game.title} הורד ומוכן למשחק ללא אינטרנט!"
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _lastNotice.value = if (isEn) {
                    "Download failed: ${t.message.orEmpty()}"
                } else {
                    "ההורדה נכשלה: ${t.message.orEmpty()}"
                }
            } finally {
                jobs.remove(game.id)
                _activeDownloads.update { it - game.id }
            }
        }
        jobs[game.id] = job
    }

    private fun updateProgress(id: String, title: String, pct: Int, status: String) {
        _activeDownloads.update { it + (id to GameDownloadProgress(id, title, pct, status)) }
    }

    private fun extractZipSafely(zipFile: File, destDir: File): String {
        val canonicalDest = destDir.canonicalPath + File.separator
        var foundEntry = ""
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                val rawName = entry.name.replace('\\', '/').trimStart('/')
                if (rawName.isBlank() || rawName.startsWith("__MACOSX/") || rawName.contains("..")) {
                    zis.closeEntry()
                    continue
                }
                val outFile = File(destDir, rawName)
                val canonicalOut = outFile.canonicalPath
                if (!canonicalOut.startsWith(canonicalDest)) {
                    zis.closeEntry()
                    continue
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val r = zis.read(buf)
                            if (r <= 0) break
                            fos.write(buf, 0, r)
                        }
                    }
                    if (rawName.equals("index.html", true)) {
                        foundEntry = rawName
                    } else if (foundEntry.isBlank() && rawName.endsWith("/index.html", true)) {
                        foundEntry = rawName
                    } else if (foundEntry.isBlank() && rawName.endsWith(".html", true)) {
                        foundEntry = rawName
                    }
                }
                zis.closeEntry()
            }
        }
        return foundEntry.ifBlank { "index.html" }
    }

    private fun downloadExternalSoundsIfManifestExists(
        stagingDir: File,
        game: CloudGameItem,
        isEn: Boolean
    ) {
        val manifestFile = File(stagingDir, "sounds.json")
        if (!manifestFile.exists()) return
        val root = runCatching { JSONObject(manifestFile.readText(Charsets.UTF_8)) }.getOrNull() ?: return
        val keys = root.keys().asSequence().toList()
        if (keys.isEmpty()) return
        val canonicalBase = runCatching { stagingDir.canonicalPath + File.separator }.getOrNull() ?: return

        keys.forEachIndexed { idx, key ->
            val obj = root.optJSONObject(key) ?: return@forEachIndexed
            val localRel = obj.optString("local").trim().trimStart('/')
            val urlsArr = obj.optJSONArray("urls") ?: return@forEachIndexed
            if (localRel.isBlank() || localRel.contains("..")) return@forEachIndexed

            val outFile = File(stagingDir, localRel)
            val canonicalOut = runCatching { outFile.canonicalPath }.getOrNull() ?: return@forEachIndexed
            if (!canonicalOut.startsWith(canonicalBase)) return@forEachIndexed

            updateProgress(
                game.id,
                game.displayTitle(isEn),
                91 + ((idx + 1) * 8 / keys.size.coerceAtLeast(1)),
                if (isEn) "Downloading real audio (${idx + 1}/${keys.size})..."
                else "מוריד צלילים אמיתיים לאופליין (${idx + 1}/${keys.size})..."
            )

            outFile.parentFile?.mkdirs()
            for (uIdx in 0 until urlsArr.length()) {
                val url = urlsArr.optString(uIdx).trim()
                if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(url)) continue
                val ok = runCatching {
                    val req = Request.Builder().url(url).build()
                    dlClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val bytes = resp.body?.bytes() ?: return@use false
                        if (bytes.size < 256) return@use false
                        outFile.writeBytes(bytes)
                        true
                    }
                }.getOrDefault(false)
                if (ok) break
            }
        }
    }

    private fun computeDirSize(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { f -> if (f.isFile) total += f.length() }
        return total
    }

    fun buildOfflineLaunchUrl(record: OfflineGameRecord): String {
        val cleanEntry = record.entryRelPath.trimStart('/')
        return "https://$OFFLINE_VIRTUAL_HOST/$cleanEntry"
    }

    /**
     * Serves local unzipped offline game files over a virtual HTTPS origin so ES modules,
     * WebGL textures, fetch(), and Web Audio work cleanly without file:// CORS restrictions.
     */
    fun interceptOfflineRequest(record: OfflineGameRecord, requestUrl: String): WebResourceResponse? {
        val uri = runCatching { Uri.parse(requestUrl) }.getOrNull() ?: return null
        if (!uri.host.equals(OFFLINE_VIRTUAL_HOST, ignoreCase = true)) return null
        val relPath = (uri.path.orEmpty().trimStart('/').ifBlank { record.entryRelPath })
        val baseDir = File(record.localDirPath)
        val targetFile = File(baseDir, relPath)
        val canonicalBase = runCatching { baseDir.canonicalPath + File.separator }.getOrNull() ?: return null
        val canonicalTarget = runCatching { targetFile.canonicalPath }.getOrNull() ?: return null
        if (!canonicalTarget.startsWith(canonicalBase) || !targetFile.exists() || !targetFile.isFile) {
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        }
        val mime = guessMimeType(targetFile.name)
        val encoding = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") || mime.contains("svg")) "utf-8" else null
        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-cache"
        )
        return WebResourceResponse(mime, encoding, 200, "OK", headers, FileInputStream(targetFile))
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "wasm" -> "application/wasm"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            "glb" -> "model/gltf-binary"
            "gltf" -> "model/gltf+json"
            else -> "application/octet-stream"
        }
    }
}
