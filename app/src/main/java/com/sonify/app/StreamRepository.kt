package com.sonify.app

import android.content.ContentUris
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

data class ArtistRelease(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val isSingle: Boolean = false,
    val year: Int = 0
)

data class SimilarArtist(
    val name: String,
    val browseId: String = "",
    val artworkUrl: String = "",
    val subscribers: String = ""
)

data class ArtistProfileDetails(
    val artistName: String,
    val browseId: String = "",
    val bannerUrl: String = "",
    val avatarUrl: String = "",
    val subscribersLabel: String = "",
    val bio: String = "",
    val topTracks: List<Track> = emptyList(),
    val latestRelease: ArtistRelease? = null,
    val albums: List<ArtistRelease> = emptyList(),
    val singles: List<ArtistRelease> = emptyList(),
    val featuredPlaylists: List<RemotePlaylist> = emptyList(),
    val similarArtists: List<SimilarArtist> = emptyList()
)

data class AiPlaylistBuildResult(
    val title: String,
    val subtitle: String,
    val styleTag: String,
    val tracks: List<Track>,
    val poweredByAi: Boolean = false,
    val fallbackNote: String? = null
)

enum class PreferredAudioCodec(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String
) {
    AUTO(
        labelHe = "אוטומטי (מומלץ)",
        labelEn = "Auto (Recommended)",
        descHe = "בוחר את הקודק הטוב ביותר לפי איכות ורשת",
        descEn = "Automatically picks the best codec for your quality & network"
    ),
    OPUS(
        labelHe = "Opus (איכות מקסימלית)",
        labelEn = "Opus (Highest Quality)",
        descHe = "איכות שמע חדה יותר ב-YouTube (~135–160kbps Opus)",
        descEn = "Richer audio detail on YouTube (~135–160kbps Opus)"
    ),
    AAC_M4A(
        labelHe = "AAC / M4A (פתיחה מהירה ותאימות)",
        labelEn = "AAC / M4A (Fast Start & Bluetooth)",
        descHe = "טעינה ראשונית מהירה יותר ותאימות מלאה לרכב ו-Bluetooth",
        descEn = "Faster instant start & broad car / Bluetooth compatibility"
    );

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class VerifiedStreamingServersPrefs(
    val enable320KbpsServers: Boolean = true,
    val enableJioSaavn320: Boolean = true,
    val enableAudius320: Boolean = true,
    val enableCobalt320: Boolean = true,
    val enableBackupProxyMirrors: Boolean = true,
    val enableLiveRegistryRefresh: Boolean = true,
    val enableOpenMusicFallback: Boolean = true,
    val preferredAudioCodec: PreferredAudioCodec = PreferredAudioCodec.AUTO,
    val wifiOnlyStreaming: Boolean = false,
    val enablePoToken320KbProbe: Boolean = true,
    val allowWebViewAutoFallback: Boolean = true,
    val timeout320Ms: Int = 2800,
    val durationTolerance320Sec: Int = 22,
    val enableSponsorBlockAdShield: Boolean = true,
    val showStreamSourceBadgeInPlayer: Boolean = true,
    val friendlyWebViewLabel: Boolean = true,
    val youtubeStreamOnly: Boolean = true,
    val enableLosslessServers: Boolean = false,
    val preferHiRes24BitLossless: Boolean = false,
    val enableHiFiApiLossless: Boolean = true,
    val enableQobuzProxyLossless: Boolean = true,
    val enableArchiveFlacLossless: Boolean = false,
    val losslessWifiOnly: Boolean = true,
    val timeoutLosslessMs: Int = 3000,
    val customLosslessServerUrl: String = ""
)

data class BackupServersLiveStatus(
    val pipedCount: Int,
    val invidiousCount: Int,
    val cobaltCount: Int,
    val jiosaavnMirrorCount: Int,
    val cooledDownCount: Int,
    val lastRegistryRefreshMs: Long
)

data class LosslessServersLiveStatus(
    val hifiApiCount: Int,
    val qobuzProxyCount: Int,
    val hasCustomServer: Boolean,
    val cooledDownCount: Int,
    val lastRegistryRefreshMs: Long
)

object VerifiedStreamingServersStore {
    private const val PREF_NAME = "sonify_verified_stream_servers_v1"

    private val _prefs = MutableStateFlow(VerifiedStreamingServersPrefs())
    val prefs: StateFlow<VerifiedStreamingServersPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): VerifiedStreamingServersPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val codecName = p.getString("preferred_audio_codec", PreferredAudioCodec.AUTO.name)
            val codec = runCatching { PreferredAudioCodec.valueOf(codecName ?: PreferredAudioCodec.AUTO.name) }
                .getOrDefault(PreferredAudioCodec.AUTO)
            val cfg = VerifiedStreamingServersPrefs(
                enable320KbpsServers = p.getBoolean("enable_320_servers", true),
                enableJioSaavn320 = p.getBoolean("enable_jiosaavn_320", true),
                enableAudius320 = p.getBoolean("enable_audius_320", true),
                enableCobalt320 = p.getBoolean("enable_cobalt_320", true),
                enableBackupProxyMirrors = p.getBoolean("enable_backup_proxies", true),
                enableLiveRegistryRefresh = p.getBoolean("enable_live_registry", true),
                enableOpenMusicFallback = p.getBoolean("enable_open_music_fallback", true),
                preferredAudioCodec = codec,
                wifiOnlyStreaming = p.getBoolean("wifi_only_streaming", false),
                enablePoToken320KbProbe = p.getBoolean("enable_po_token_320kb_probe", true),
                allowWebViewAutoFallback = p.getBoolean("allow_webview_auto_fallback", true),
                timeout320Ms = p.getInt("timeout_320_ms", 2800).coerceIn(2000, 8000),
                durationTolerance320Sec = p.getInt("duration_tolerance_320_sec", 22).coerceIn(10, 60),
                enableSponsorBlockAdShield = p.getBoolean("enable_sponsorblock_ad_shield", true),
                showStreamSourceBadgeInPlayer = p.getBoolean("show_stream_source_badge_player", true),
                friendlyWebViewLabel = p.getBoolean("friendly_webview_label", true),
                youtubeStreamOnly = p.getBoolean("youtube_stream_only_v2", true),
                enableLosslessServers = p.getBoolean("enable_lossless_servers", false),
                preferHiRes24BitLossless = p.getBoolean("prefer_hires_24bit_lossless", false),
                enableHiFiApiLossless = p.getBoolean("enable_hifi_api_lossless", true),
                enableQobuzProxyLossless = p.getBoolean("enable_qobuz_proxy_lossless", true),
                enableArchiveFlacLossless = p.getBoolean("enable_archive_flac_lossless_v2", false),
                losslessWifiOnly = p.getBoolean("lossless_wifi_only", true),
                timeoutLosslessMs = p.getInt("timeout_lossless_ms_v2", 3000).coerceIn(2000, 8000),
                customLosslessServerUrl = p.getString("custom_lossless_server_url", "")?.trim().orEmpty()
            )
            _prefs.value = cfg
            loaded = true
            return cfg
        }
    }

    fun update(
        context: Context,
        transform: (VerifiedStreamingServersPrefs) -> VerifiedStreamingServersPrefs
    ): VerifiedStreamingServersPrefs {
        val rawNext = transform(ensureLoaded(context))
        val next = rawNext.copy(
            timeout320Ms = rawNext.timeout320Ms.coerceIn(2000, 8000),
            durationTolerance320Sec = rawNext.durationTolerance320Sec.coerceIn(10, 60),
            timeoutLosslessMs = rawNext.timeoutLosslessMs.coerceIn(3000, 10000),
            customLosslessServerUrl = rawNext.customLosslessServerUrl.trim().trimEnd('/')
        )
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enable_320_servers", next.enable320KbpsServers)
            .putBoolean("enable_jiosaavn_320", next.enableJioSaavn320)
            .putBoolean("enable_audius_320", next.enableAudius320)
            .putBoolean("enable_cobalt_320", next.enableCobalt320)
            .putBoolean("enable_backup_proxies", next.enableBackupProxyMirrors)
            .putBoolean("enable_live_registry", next.enableLiveRegistryRefresh)
            .putBoolean("enable_open_music_fallback", next.enableOpenMusicFallback)
            .putString("preferred_audio_codec", next.preferredAudioCodec.name)
            .putBoolean("wifi_only_streaming", next.wifiOnlyStreaming)
            .putBoolean("enable_po_token_320kb_probe", next.enablePoToken320KbProbe)
            .putBoolean("allow_webview_auto_fallback", next.allowWebViewAutoFallback)
            .putInt("timeout_320_ms", next.timeout320Ms)
            .putInt("duration_tolerance_320_sec", next.durationTolerance320Sec)
            .putBoolean("enable_sponsorblock_ad_shield", next.enableSponsorBlockAdShield)
            .putBoolean("show_stream_source_badge_player", next.showStreamSourceBadgeInPlayer)
            .putBoolean("friendly_webview_label", next.friendlyWebViewLabel)
            .putBoolean("youtube_stream_only_v2", next.youtubeStreamOnly)
            .putBoolean("enable_lossless_servers", next.enableLosslessServers)
            .putBoolean("prefer_hires_24bit_lossless", next.preferHiRes24BitLossless)
            .putBoolean("enable_hifi_api_lossless", next.enableHiFiApiLossless)
            .putBoolean("enable_qobuz_proxy_lossless", next.enableQobuzProxyLossless)
            .putBoolean("enable_archive_flac_lossless_v2", next.enableArchiveFlacLossless)
            .putBoolean("lossless_wifi_only", next.losslessWifiOnly)
            .putInt("timeout_lossless_ms_v2", next.timeoutLosslessMs)
            .putString("custom_lossless_server_url", next.customLosslessServerUrl)
            .apply()
        return next
    }

    fun resetDefaults(context: Context): VerifiedStreamingServersPrefs =
        update(context) { VerifiedStreamingServersPrefs() }
}

class StreamRepository(private val context: Context) {

    val downloadEngine: OfflineDownloadEngine = OfflineDownloadCoordinator.getEngine(context)
    val aiClient = AiApiClient()
    val lyricsEngine = LyricsEngine(context)

    private val raceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val artistPhotoCache = ConcurrentHashMap<String, String>()
    private val artistPhotoPrefs by lazy {
        context.applicationContext.getSharedPreferences("sonify_artist_portraits_v1", Context.MODE_PRIVATE)
    }
    @Volatile private var artistPhotoPrefsLoaded = false

    fun normalizeArtistPhotoKey(artistName: String): String {
        val clean = lyricsEngine.cleanArtist(artistName).ifBlank { artistName.trim() }
        return clean.lowercase().trim()
    }

    private fun ensureArtistPhotoCacheLoaded() {
        if (artistPhotoPrefsLoaded) return
        synchronized(artistPhotoCache) {
            if (artistPhotoPrefsLoaded) return
            runCatching {
                artistPhotoPrefs.all.forEach { (k, v) ->
                    val url = (v as? String)?.trim().orEmpty()
                    if (k.isNotBlank() && url.startsWith("http") && !isLikelyVideoOrSongCoverUrl(url)) {
                        artistPhotoCache[k] = url
                    }
                }
            }
            artistPhotoPrefsLoaded = true
        }
    }

    fun getAllCachedArtistPhotos(): Map<String, String> {
        ensureArtistPhotoCacheLoaded()
        return HashMap(artistPhotoCache)
    }

    fun getCachedArtistPhotoUrl(artistName: String): String {
        ensureArtistPhotoCacheLoaded()
        val key = normalizeArtistPhotoKey(artistName)
        return if (key.isNotBlank()) artistPhotoCache[key].orEmpty() else ""
    }

    private fun rememberArtistPhoto(artistName: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || isLikelyVideoOrSongCoverUrl(cleanUrl)) return
        val key = normalizeArtistPhotoKey(artistName)
        if (key.isBlank()) return
        artistPhotoCache[key] = cleanUrl
        val rawKey = artistName.trim().lowercase()
        if (rawKey.isNotBlank() && rawKey != key) artistPhotoCache[rawKey] = cleanUrl
        runCatching {
            val all = artistPhotoPrefs.all
            val ed = artistPhotoPrefs.edit()
            if (all.size > 260) {
                all.keys.take(50).forEach { ed.remove(it) }
            }
            ed.putString(key, cleanUrl).apply()
        }
    }
    private val artistInfoCache = ConcurrentHashMap<String, SimilarArtist>()
    private val artistProfileCache = ConcurrentHashMap<String, Pair<ArtistProfileDetails, Long>>()
    private val searchTracksCache = ConcurrentHashMap<String, Pair<List<Track>, Long>>()
    private val searchPlaylistsCache = ConcurrentHashMap<String, Pair<List<RemotePlaylist>, Long>>()
    private val searchArtistsCache = ConcurrentHashMap<String, Pair<List<SearchArtistResult>, Long>>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .callTimeout(22, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    private val searchClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(4200, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    private val fastProxyClient = OkHttpClient.Builder()
        .connectTimeout(2800, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(6000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .callTimeout(3500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    // Curated strictly from official TeamPiped public instances documentation (non-malicious HTTPS only)
    private val defaultPipedInstances = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi-libre.kavin.rocks",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://api.piped.yt",
        "https://pipedapi.drgns.space",
        "https://pipedapi.ducks.party",
        "https://piped-api.garudalinux.org",
        "https://pipedapi.ngn.tf",
        "https://piped-api.privacy.com.de",
        "https://pipedapi.owo.si",
        "https://piped-api.codespace.cz",
        "https://pipedapi.reallyaweso.me",
        "https://pipedapi.darkness.services",
        "https://pipedapi.orangenet.cc"
    )

    // Curated strictly from official Invidious public instances directory (docs.invidious.io/instances/)
    private val defaultInvidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://invidious.tiekoetter.com",
        "https://yt.chocolatemoo53.com",
        "https://yewtu.be",
        "https://inv.tux.pizza",
        "https://invidious.perennialte.ch",
        "https://invidious.privacyredirect.com",
        "https://yt.artemislena.eu",
        "https://iv.datura.network",
        "https://inv.perditum.com",
        "https://invidious.f5.si"
    )

    // Curated vetted open-source Cobalt API instances (HTTPS only, supports audioBitrate=320)
    private val cobaltInstances = listOf(
        "https://api.cobalt.tools",
        "https://cobalt-api.kwiatekmiki.com",
        "https://cobalt.canine.tools",
        "https://api.cobalt.best",
        "https://cobalt-backend.canine.tools",
        "https://cobalt-api.ayo.tf"
    )

    // Curated non-malicious 320kbps open-source JioSaavn API mirrors (returns official aac.saavncdn.com 320kbps AAC)
    private val jiosaavn320ApiMirrors = listOf(
        "https://saavn.dev",
        "https://saavn.sumit.co",
        "https://jiosaavn-api-privatecvc2.vercel.app"
    )

    // Curated open-source HiFi-API (Tidal FLAC 16-bit & 24-bit Hi-Res) mirrors — also auto-refreshed from live uptime trackers
    private val defaultHiFiApiInstances = listOf(
        "https://triton.squid.wtf",
        "https://wolf.qqdl.site",
        "https://maus.qqdl.site",
        "https://hund.qqdl.site",
        "https://katze.qqdl.site",
        "https://api.monochrome.tf",
        "https://hifi.geeked.wtf"
    )

    // Curated open-source Qobuz Lossless FLAC proxy instances (16-bit/44.1kHz & 24-bit Hi-Res FLAC)
    private val defaultQobuzProxyInstances = listOf(
        "https://qobuz.squid.wtf",
        "https://dab.yeet.su"
    )

    // Live JSON uptime registries for healthy public HiFi-API endpoints
    private val hifiUptimeTrackers = listOf(
        "https://tidal-uptime.jiffy-puffs-1j.workers.dev",
        "https://tidal-uptime.props-76styles.workers.dev"
    )

    // Live thread-safe instance pools (seeded with vetted defaults + refreshed safely from official registries)
    private val pipedInstances = CopyOnWriteArrayList(defaultPipedInstances)
    private val invidiousInstances = CopyOnWriteArrayList(defaultInvidiousInstances)
    private val hifiApiInstances = CopyOnWriteArrayList(defaultHiFiApiInstances)
    private val qobuzProxyInstances = CopyOnWriteArrayList(defaultQobuzProxyInstances)
    private val registryRefreshStarted = AtomicBoolean(false)

    // Real-time proxy server health & latency tracker (skips dead mirrors for 3 min, prioritizes fastest!)
    private val proxyServerCooldownUntil = ConcurrentHashMap<String, Long>()
    private val proxyServerLatencyMs = ConcurrentHashMap<String, Long>()

    private fun isSafePublicHttpsHost(rawUrl: String, maxUrlLength: Int = 90): Boolean {
        val u = rawUrl.trim().trimEnd('/')
        if (!u.startsWith("https://", ignoreCase = true)) return false
        if (u.contains("@") || u.contains(" ") || u.length > maxUrlLength) return false
        val host = u.removePrefix("https://").substringBefore("/").substringBefore(":").lowercase()
        if (host.length < 4 || !host.contains(".")) return false
        if (host.endsWith(".onion") || host.endsWith(".i2p") || host.endsWith(".local") || host.endsWith(".lan")) return false
        if (host.endsWith(".ru") || host.endsWith(".su") || host.endsWith(".tk") || host.endsWith(".ml") || host.endsWith(".ga") || host.endsWith(".cf") || host.endsWith(".gq")) return false
        if (host == "localhost" || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("172.")) return false
        // Reject raw IPv4 / IPv6 literals — only allow proper domain names
        if (host.all { it.isDigit() || it == '.' || it == ':' || it == '[' || it == ']' }) return false
        return host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }
    }

    /**
     * Lazily refreshes healthy backup servers from ONLY the two official open-source registries:
     * - Official TeamPiped registry: https://piped-instances.kavin.rocks/
     * - Official Invidious registry: https://api.invidious.io/instances.json?sort_by=health
     * Strict HTTPS-only, uptime >= 85%, non-malicious host validation. Cached for 12 hours.
     */
    fun getBackupServersStatus(): BackupServersLiveStatus {
        val now = System.currentTimeMillis()
        val cooled = proxyServerCooldownUntil.values.count { it > now }
        val lastFetch = runCatching {
            context.applicationContext
                .getSharedPreferences("sonify_backup_registries_v1", Context.MODE_PRIVATE)
                .getLong("last_fetch_ms", 0L)
        }.getOrDefault(0L)
        return BackupServersLiveStatus(
            pipedCount = pipedInstances.size,
            invidiousCount = invidiousInstances.size,
            cobaltCount = cobaltInstances.size,
            jiosaavnMirrorCount = jiosaavn320ApiMirrors.size + 1,
            cooledDownCount = cooled,
            lastRegistryRefreshMs = lastFetch
        )
    }

    fun getLosslessServersStatus(): LosslessServersLiveStatus {
        val now = System.currentTimeMillis()
        val cfg = VerifiedStreamingServersStore.ensureLoaded(context)
        val losslessHosts = (hifiApiInstances + qobuzProxyInstances).toSet()
        val cooled = losslessHosts.count { (proxyServerCooldownUntil[it] ?: 0L) > now }
        val lastFetch = runCatching {
            context.applicationContext
                .getSharedPreferences("sonify_backup_registries_v1", Context.MODE_PRIVATE)
                .getLong("last_lossless_fetch_ms", 0L)
        }.getOrDefault(0L)
        return LosslessServersLiveStatus(
            hifiApiCount = hifiApiInstances.size,
            qobuzProxyCount = qobuzProxyInstances.size,
            hasCustomServer = isSafePublicHttpsHost(cfg.customLosslessServerUrl),
            cooledDownCount = cooled,
            lastRegistryRefreshMs = lastFetch
        )
    }

    fun forceRefreshLosslessServersNow(onFinished: (LosslessServersLiveStatus) -> Unit = {}) {
        raceScope.launch {
            runCatching { refreshLosslessHiFiRegistryBlocking(forceNow = true) }
            val statusNow = getLosslessServersStatus()
            withContext(Dispatchers.Main) { onFinished(statusNow) }
        }
    }

    private fun refreshLosslessHiFiRegistryBlocking(forceNow: Boolean) {
        val p = context.applicationContext.getSharedPreferences("sonify_backup_registries_v1", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        runCatching {
            val saved = JSONArray(p.getString("hifi_api_json", "[]") ?: "[]")
            for (i in 0 until saved.length()) {
                val u = saved.optString(i).trim().trimEnd('/')
                if (isSafePublicHttpsHost(u) && !hifiApiInstances.contains(u)) hifiApiInstances.add(u)
            }
        }
        val lastFetch = p.getLong("last_lossless_fetch_ms", 0L)
        if (!forceNow && (now - lastFetch) < 12L * 3_600_000L) return

        val discovered = mutableListOf<String>()
        for (trackerUrl in hifiUptimeTrackers) {
            runCatching {
                val req = Request.Builder()
                    .url(trackerUrl)
                    .header("User-Agent", "OmniBeat/12.6 (Android)")
                    .header("Accept", "application/json")
                    .build()
                fastProxyClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string()?.trim().orEmpty()
                    if (body.isBlank()) return@use
                    fun collectUrls(node: Any?) {
                        when (node) {
                            is JSONObject -> {
                                val status = node.optString("status").lowercase()
                                val ok = status.isBlank() || status == "up" || status == "ok" || status == "online" || node.optBoolean("up", true)
                                val urlCand = node.optString("url")
                                    .ifBlank { node.optString("api") }
                                    .ifBlank { node.optString("endpoint") }
                                    .trim().trimEnd('/')
                                if (ok && isSafePublicHttpsHost(urlCand)) {
                                    discovered.add(urlCand)
                                }
                                val keys = node.keys()
                                while (keys.hasNext()) {
                                    val v = node.opt(keys.next())
                                    if (v is JSONObject || v is JSONArray) collectUrls(v)
                                }
                            }
                            is JSONArray -> {
                                for (i in 0 until node.length()) {
                                    val el = node.opt(i)
                                    if (el is String) {
                                        val clean = el.trim().trimEnd('/')
                                        if (isSafePublicHttpsHost(clean)) discovered.add(clean)
                                    } else {
                                        collectUrls(el)
                                    }
                                }
                            }
                        }
                    }
                    if (body.startsWith("{")) collectUrls(JSONObject(body))
                    else if (body.startsWith("[")) collectUrls(JSONArray(body))
                }
            }
            if (discovered.size >= 4) break
        }
        discovered.distinct().take(16).forEach { u ->
            if (!hifiApiInstances.contains(u)) hifiApiInstances.add(u)
        }
        p.edit()
            .putLong("last_lossless_fetch_ms", now)
            .putString("hifi_api_json", JSONArray(discovered.distinct().take(16)).toString())
            .apply()
    }

    fun clearBackupServerCooldowns() {
        proxyServerCooldownUntil.clear()
        proxyServerLatencyMs.clear()
    }

    fun refreshVerifiedBackupServersAsync() {
        if (!registryRefreshStarted.compareAndSet(false, true)) return
        refreshVerifiedBackupServersInternal(forceNow = false, onFinished = null)
    }

    fun forceRefreshVerifiedBackupServersNow(onFinished: (BackupServersLiveStatus) -> Unit = {}) {
        refreshVerifiedBackupServersInternal(forceNow = true, onFinished = onFinished)
    }

    private fun refreshVerifiedBackupServersInternal(
        forceNow: Boolean,
        onFinished: ((BackupServersLiveStatus) -> Unit)?
    ) {
        val cfg = VerifiedStreamingServersStore.ensureLoaded(context)
        if (!forceNow && !cfg.enableLiveRegistryRefresh) return
        raceScope.launch {
            runCatching {
                val p = context.applicationContext.getSharedPreferences("sonify_backup_registries_v1", Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val lastFetch = p.getLong("last_fetch_ms", 0L)
                runCatching {
                    val savedPiped = JSONArray(p.getString("piped_json", "[]") ?: "[]")
                    for (i in 0 until savedPiped.length()) {
                        val u = savedPiped.optString(i).trim().trimEnd('/')
                        if (isSafePublicHttpsHost(u) && !pipedInstances.contains(u)) pipedInstances.add(u)
                    }
                    val savedInv = JSONArray(p.getString("inv_json", "[]") ?: "[]")
                    for (i in 0 until savedInv.length()) {
                        val u = savedInv.optString(i).trim().trimEnd('/')
                        if (isSafePublicHttpsHost(u) && !invidiousInstances.contains(u)) invidiousInstances.add(u)
                    }
                }
                if (!forceNow && (now - lastFetch) < 12L * 3_600_000L) return@runCatching

                val discoveredPiped = mutableListOf<String>()
                runCatching {
                    val req = Request.Builder()
                        .url("https://piped-instances.kavin.rocks/")
                        .header("User-Agent", "OmniBeat/12.5 (Android)")
                        .build()
                    fastProxyClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val arr = JSONArray(resp.body?.string() ?: return@use)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val apiUrl = obj.optString("api_url").trim().trimEnd('/')
                            val upToDate = obj.optBoolean("up_to_date", true)
                            val uptime = obj.optDouble("uptime_24h", 0.0)
                            if (upToDate && uptime >= 85.0 && isSafePublicHttpsHost(apiUrl)) {
                                discoveredPiped.add(apiUrl)
                            }
                        }
                    }
                }

                val discoveredInv = mutableListOf<String>()
                runCatching {
                    val req = Request.Builder()
                        .url("https://api.invidious.io/instances.json?sort_by=health")
                        .header("User-Agent", "OmniBeat/12.5 (Android)")
                        .build()
                    fastProxyClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val arr = JSONArray(resp.body?.string() ?: return@use)
                        for (i in 0 until arr.length()) {
                            val pair = arr.optJSONArray(i) ?: continue
                            val meta = pair.optJSONObject(1) ?: continue
                            val type = meta.optString("type").lowercase()
                            val apiEnabled = meta.optBoolean("api", false)
                            val uri = meta.optString("uri").trim().trimEnd('/')
                            val monitor = meta.optJSONObject("monitor")
                            val uptime = monitor?.optString("30dRatio")?.toDoubleOrNull()
                                ?: monitor?.optJSONObject("30dRatio")?.optString("ratio")?.toDoubleOrNull()
                                ?: 95.0
                            if (type == "https" && apiEnabled && uptime >= 85.0 && isSafePublicHttpsHost(uri)) {
                                discoveredInv.add(uri)
                            }
                        }
                    }
                }

                discoveredPiped.distinct().take(20).forEach { u ->
                    if (!pipedInstances.contains(u)) pipedInstances.add(u)
                }
                discoveredInv.distinct().take(18).forEach { u ->
                    if (!invidiousInstances.contains(u)) invidiousInstances.add(u)
                }

                p.edit()
                    .putLong("last_fetch_ms", now)
                    .putString("piped_json", JSONArray(discoveredPiped.distinct().take(20)).toString())
                    .putString("inv_json", JSONArray(discoveredInv.distinct().take(18)).toString())
                    .apply()
                runCatching { refreshLosslessHiFiRegistryBlocking(forceNow = forceNow) }
            }
            if (onFinished != null) {
                val statusNow = getBackupServersStatus()
                withContext(Dispatchers.Main) { onFinished(statusNow) }
            }
        }
    }

    private fun healthiestServers(servers: List<String>, maxCount: Int): List<String> {
        val now = System.currentTimeMillis()
        return servers
            .sortedWith(
                compareBy<String> { s -> if ((proxyServerCooldownUntil[s] ?: 0L) > now) 1 else 0 }
                    .thenBy { s -> proxyServerLatencyMs[s] ?: 600L }
            )
            .take(maxCount)
    }

    private fun markProxySuccess(baseUrl: String, latencyMs: Long) {
        proxyServerCooldownUntil.remove(baseUrl)
        val prev = proxyServerLatencyMs[baseUrl]
        proxyServerLatencyMs[baseUrl] = if (prev == null) latencyMs else ((prev * 7L + latencyMs * 3L) / 10L)
    }

    private fun markProxyFailure(baseUrl: String) {
        proxyServerCooldownUntil[baseUrl] = System.currentTimeMillis() + 3L * 60_000L
    }

    // ---------- Delegated Offline & Network Utilities ----------
    suspend fun prewarmYtDlp() = downloadEngine.prewarmYtDlp()
    fun isOnWifi(): Boolean = downloadEngine.isOnWifi()

    fun isWeakNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return true
        val caps = cm.getNetworkCapabilities(net) ?: return true
        val downKbps = caps.linkDownstreamBandwidthKbps
        if (downKbps in 1..1500) return true
        return !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && downKbps in 1..2500
    }

    fun effectiveQuality(settings: AppSettings, forDownload: Boolean = false): AudioQuality {
        val raw = when {
            forDownload -> settings.downloadQuality
            settings.dataSaver -> AudioQuality.LOW
            isOnWifi() -> settings.wifiQuality
            else -> settings.cellularQuality
        }
        val clamped = settings.streamSource.clampQuality(raw)
        if (!forDownload && settings.autoAdjustQuality) {
            if (isWeakNetwork()) {
                return if (clamped == AudioQuality.LOW) AudioQuality.LOW else AudioQuality.NORMAL
            }
            if (!isOnWifi() && clamped == AudioQuality.LOSSLESS) {
                return AudioQuality.HIGH
            }
        }
        return DeviceAcousticScannerEngine.optimizeStreamQualityIfEnabled(
            context = context,
            baseQuality = clamped,
            settings = settings,
            forDownload = forDownload,
            isOnWifi = isOnWifi(),
            isWeakNetwork = isWeakNetwork()
        )
    }

    /**
     * True when Lossless FLAC streaming/downloading is enabled, Data Saver is OFF,
     * YouTube Stream Only is not overriding playback, and Wi-Fi-only guard is satisfied.
     */
    fun isLosslessRequested(settings: AppSettings, forDownload: Boolean = false): Boolean {
        if (settings.dataSaver) return false
        val srv = VerifiedStreamingServersStore.ensureLoaded(context)
        if (!forDownload && srv.youtubeStreamOnly) return false
        val raw = when {
            forDownload -> settings.downloadQuality
            isOnWifi() -> settings.wifiQuality
            else -> settings.cellularQuality
        }
        val explicitlyLosslessQuality = raw == AudioQuality.LOSSLESS
        if (!srv.enableLosslessServers && !explicitlyLosslessQuality) return false
        if (!forDownload && srv.losslessWifiOnly && !isOnWifi()) return false
        return true
    }

    /**
     * True when the user explicitly selected 320kbps / Lossless (VERY_HIGH / LOSSLESS) in Settings
     * and Data Saver is OFF.
     */
    fun is320KbpsRequested(settings: AppSettings, forDownload: Boolean = false): Boolean {
        if (settings.dataSaver) return false
        val srv = VerifiedStreamingServersStore.ensureLoaded(context)
        if (!forDownload && srv.youtubeStreamOnly) return false
        if (!srv.enable320KbpsServers) return false
        val raw = when {
            forDownload -> settings.downloadQuality
            isOnWifi() -> settings.wifiQuality
            else -> settings.cellularQuality
        }
        val eff = effectiveQuality(settings, forDownload)
        return raw == AudioQuality.VERY_HIGH ||
            raw == AudioQuality.LOSSLESS ||
            raw.kbps >= 256 ||
            eff == AudioQuality.VERY_HIGH ||
            eff == AudioQuality.LOSSLESS ||
            eff.kbps >= 256
    }

    fun getOfflineFile(trackId: String): File = downloadEngine.getOfflineFile(trackId)
    fun getPrecachedAudioFile(trackId: String): File = downloadEngine.getPrecachedAudioFile(trackId)
    fun getOfflineTrackIds(): Set<String> = downloadEngine.getOfflineTrackIds()
    fun getOfflineFileSizeMb(trackId: String): Float = downloadEngine.getOfflineFileSizeMb(trackId)
    fun getOfflineSizeMb(): Float = downloadEngine.getTotalOfflineSizeMb() + OfflineArtworkStore.getTotalArtworkSizeMb(context)
    fun deleteAllOfflineTracks() {
        downloadEngine.deleteAllOfflineTracks()
        OfflineArtworkStore.deleteAllArtwork(context)
    }
    fun deleteOfflineTrack(trackId: String) {
        downloadEngine.deleteOfflineTrack(trackId)
        OfflineArtworkStore.deleteArtwork(context, trackId)
    }

    suspend fun precacheTrackAudio(track: Track, settings: AppSettings): Boolean {
        if (settings.offlineMode || settings.dataSaver || track.source != StreamSource.YOUTUBE || SonifyEducationalHub.isDirectEducationalTrack(track) || SonifyWorkoutHub.isDirectWorkoutTrack(track) || SonifyComedyHub.isDirectComedyTrack(track)) return false
        if (getOfflineFile(track.id).let { it.exists() && it.length() > 4096L }) return true
        val targetFile = getPrecachedAudioFile(track.id)
        if (targetFile.exists() && targetFile.length() > 48_000L) {
            targetFile.setLastModified(System.currentTimeMillis())
            return true
        }
        val turboCfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        if (turboCfg.turboParallelDownloads) {
            val q = effectiveQuality(settings, forDownload = false)
            val resolved = runCatching {
                InnerTubeTurboStreamEngine.resolveTrackFast(
                    context = context,
                    videoId = track.id,
                    preferredKbps = q.kbps.coerceIn(48, 320),
                    needVideo = false,
                    isBackground = true,
                    forDownload = true
                )
            }.getOrNull()
            if (resolved != null && !resolved.audioUrl.contains(".m3u8", true)) {
                val ok = InnerTubeTurboStreamEngine.downloadFileTurbo(
                    context = context,
                    streamUrl = resolved.audioUrl,
                    targetFile = targetFile,
                    expectedSizeBytes = resolved.contentLengthBytes,
                    userAgent = resolved.sourceClient.userAgent,
                    isBackground = true
                )
                if (ok && targetFile.exists() && targetFile.length() > 48_000L) {
                    return true
                }
            }
        }
        return downloadEngine.precacheAudioTrack(track, effectiveQuality(settings, forDownload = false))
    }

    suspend fun downloadTrackOffline(
        track: Track,
        settings: AppSettings,
        capturedStreams: List<CapturedMediaStream> = emptyList(),
        maxThreadsOverride: Int = 0,
        onProgress: (Int) -> Unit = {}
    ): Pair<Boolean, String> = coroutineScope {
        val nonYt: (suspend () -> ResolvedStreams?)? = if (track.source != StreamSource.YOUTUBE) {
            { resolveStreams(track, settings, forDownload = true) }
        } else null

        fun launchArtworkNonBlocking() {
            raceScope.launch {
                runCatching { OfflineArtworkStore.downloadArtworkForTrack(context, track) }
            }
        }

        // Zero-Wait Path: if this track is already precached on disk, promote it directly in ~20ms!
        val targetFile = getOfflineFile(track.id)
        val precachedFile = getPrecachedAudioFile(track.id)
        if (track.source == StreamSource.YOUTUBE && precachedFile.exists() && precachedFile.length() > 48_000L) {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    targetFile.parentFile?.mkdirs()
                    val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
                    precachedFile.copyTo(tmp, overwrite = true)
                    if (targetFile.exists()) targetFile.delete()
                    tmp.renameTo(targetFile)
                }.getOrDefault(false)
            }
            if (copied && targetFile.exists() && targetFile.length() > 48_000L) {
                InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id)
                onProgress(100)
                launchArtworkNonBlocking()
                DownloadTelemetryStore.record(
                    context = context,
                    trackTitle = track.title,
                    sourceEngine = "Instant Disk Cache",
                    sizeMb = targetFile.length() / (1024f * 1024f),
                    speedMbps = 0f,
                    success = true
                )
                return@coroutineScope true to "Instant Disk Cache"
            }
        }

        // Direct Educational Stream Path (RSS Podcasts, Archive.org University Lectures, LibriVox MP3)
        if (SonifyEducationalHub.isDirectEducationalTrack(track)) {
            val eduDl = SonifyEducationalHub.downloadDirectEducationalAudio(track, targetFile, onProgress)
            if (eduDl.first) launchArtworkNonBlocking()
            return@coroutineScope eduDl
        }
        if (SonifyWorkoutHub.isDirectWorkoutTrack(track)) {
            val wrkDl = SonifyWorkoutHub.downloadDirectWorkoutAudio(track, targetFile, onProgress)
            if (wrkDl.first) launchArtworkNonBlocking()
            return@coroutineScope wrkDl
        }
        if (SonifyComedyHub.isDirectComedyTrack(track)) {
            val cmdDl = SonifyComedyHub.downloadDirectComedyAudio(track, targetFile, onProgress)
            if (cmdDl.first) launchArtworkNonBlocking()
            return@coroutineScope cmdDl
        }

        // Lossless FLAC Verified Download Path (when Lossless servers are enabled in Settings!)
        if (track.source == StreamSource.YOUTUBE && !track.isPodcastOrAudiobook && isLosslessRequested(settings, forDownload = true)) {
            val flacStream = runCatching { resolveLosslessVerifiedStream(track, forDownload = true) }.getOrNull()
            if (flacStream != null && !flacStream.audioUrl.contains(".m3u8", true)) {
                var lastSpeedMbps = 0f
                val okFlac = InnerTubeTurboStreamEngine.downloadFileTurbo(
                    context = context,
                    streamUrl = flacStream.audioUrl,
                    targetFile = targetFile,
                    expectedSizeBytes = -1L,
                    userAgent = flacStream.userAgent,
                    maxThreadsOverride = maxThreadsOverride
                ) { pct, speed ->
                    lastSpeedMbps = speed
                    onProgress(pct)
                }
                if (okFlac && targetFile.exists() && targetFile.length() > 65_536L) {
                    launchArtworkNonBlocking()
                    DownloadTelemetryStore.record(
                        context = context,
                        trackTitle = track.title,
                        sourceEngine = flacStream.codecLabel,
                        sizeMb = targetFile.length() / (1024f * 1024f),
                        speedMbps = lastSpeedMbps,
                        success = true
                    )
                    val spdTxt = if (lastSpeedMbps >= 0.2f) " • ${String.format("%.1f", lastSpeedMbps)} MB/s" else ""
                    return@coroutineScope true to "${flacStream.codecLabel}$spdTxt"
                }
            }
        }

        // 320kbps Verified High-Bitrate Download Path (only when user explicitly chose 320kbps / Lossless in Settings!)
        if (track.source == StreamSource.YOUTUBE && !track.isPodcastOrAudiobook && is320KbpsRequested(settings, forDownload = true)) {
            val hq320 = runCatching { resolve320KbpsVerifiedStream(track, forDownload = true) }.getOrNull()
            if (hq320 != null && !hq320.audioUrl.contains(".m3u8", true)) {
                var lastSpeedMbps = 0f
                val ok320 = InnerTubeTurboStreamEngine.downloadFileTurbo(
                    context = context,
                    streamUrl = hq320.audioUrl,
                    targetFile = targetFile,
                    expectedSizeBytes = -1L,
                    userAgent = hq320.userAgent,
                    maxThreadsOverride = maxThreadsOverride
                ) { pct, speed ->
                    lastSpeedMbps = speed
                    onProgress(pct)
                }
                if (ok320 && targetFile.exists() && targetFile.length() > 32_768L) {
                    launchArtworkNonBlocking()
                    DownloadTelemetryStore.record(
                        context = context,
                        trackTitle = track.title,
                        sourceEngine = hq320.codecLabel,
                        sizeMb = targetFile.length() / (1024f * 1024f),
                        speedMbps = lastSpeedMbps,
                        success = true
                    )
                    val spdTxt = if (lastSpeedMbps >= 0.2f) " • ${String.format("%.1f", lastSpeedMbps)} MB/s" else ""
                    return@coroutineScope true to "${hq320.codecLabel}$spdTxt"
                }
            }
        }

        // Fast Path: InnerTube Turbo Multi-Range Parallel Downloader (with 2nd-client retry before ever touching yt-dlp!)
        var turboTriedDirect = false
        val turboCfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        if (track.source == StreamSource.YOUTUBE && track.id.length == 11 && turboCfg.turboParallelDownloads) {
            InnerTubeTurboStreamEngine.beginForegroundOperation()
            try {
                InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
                onProgress(1)

                val dlQuality = effectiveQuality(settings, forDownload = true)
                val targetKbps = dlQuality.kbps.coerceIn(48, 320)

                for (dlAttempt in 0..1) {
                    val turboResolved = runCatching {
                        InnerTubeTurboStreamEngine.resolveTrackFast(
                            context = context,
                            videoId = track.id,
                            preferredKbps = targetKbps,
                            needVideo = false,
                            forceRefresh = dlAttempt > 0,
                            forDownload = true
                        )
                    }.getOrNull() ?: break

                    if (!turboResolved.audioUrl.contains(".m3u8", true)) {
                        turboTriedDirect = true
                        var lastSpeedMbps = 0f
                        val ok = InnerTubeTurboStreamEngine.downloadFileTurbo(
                            context = context,
                            streamUrl = turboResolved.audioUrl,
                            targetFile = targetFile,
                            expectedSizeBytes = turboResolved.contentLengthBytes,
                            userAgent = turboResolved.sourceClient.userAgent,
                            maxThreadsOverride = maxThreadsOverride
                        ) { pct, speed ->
                            lastSpeedMbps = speed
                            onProgress(pct)
                        }
                        if (ok && targetFile.exists() && targetFile.length() > 16_384L) {
                            InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id)
                            // Download artwork asynchronously AFTER audio finishes so cover CDN NEVER slows or blocks audio!
                            launchArtworkNonBlocking()
                            DownloadTelemetryStore.record(
                                context = context,
                                trackTitle = track.title,
                                sourceEngine = "Turbo ${turboResolved.sourceClient.displayName}",
                                sizeMb = targetFile.length() / (1024f * 1024f),
                                speedMbps = lastSpeedMbps,
                                success = true
                            )
                            val spdTxt = if (lastSpeedMbps >= 0.2f) " • ${String.format("%.1f", lastSpeedMbps)} MB/s" else ""
                            return@coroutineScope true to "Turbo ${turboResolved.sourceClient.displayName}$spdTxt"
                        }
                        // First URL failed (e.g. expired cache or 403) -> cool down that client and retry once fresh!
                        InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, turboResolved.codecLabel)
                    } else {
                        InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, turboResolved.codecLabel)
                    }
                }
            } finally {
                InnerTubeTurboStreamEngine.endForegroundOperation()
            }
        }

        // Seamless fallback to existing multi-method download engine (skips repeating failed direct client!)
        val audioResult = downloadEngine.downloadAudioTrack(
            track = track,
            settings = settings,
            nonYouTubeResolver = nonYt,
            capturedStreams = capturedStreams,
            onProgress = onProgress,
            skipFastDirectSteps = turboTriedDirect
        )
        DownloadTelemetryStore.record(
            context = context,
            trackTitle = track.title,
            sourceEngine = if (audioResult.first) "Fallback Engine (${settings.downloadMethod.name})" else audioResult.second.take(36),
            sizeMb = if (targetFile.exists()) targetFile.length() / (1024f * 1024f) else 0f,
            speedMbps = 0f,
            success = audioResult.first
        )
        if (audioResult.first) {
            InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id)
            launchArtworkNonBlocking()
        }
        audioResult
    }

    fun getCacheSizeMb(): Float {
        fun dirSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirSize(it) } ?: 0L else f.length()
        return dirSize(context.cacheDir) / (1024f * 1024f)
    }

    fun clearCache() {
        runCatching {
            InnerTubeTurboStreamEngine.clearCache()
            PlaybackDiskManager.clearPlaybackDisk(context)
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.name != "exo_stream_cache" && f.name != "stream_precache") f.deleteRecursively()
            }
        }
    }

    fun clearLyricsCache() = lyricsEngine.clearCache()

    suspend fun testAiConnection(settings: AppSettings): Pair<Boolean, String> {
        val res = aiClient.testConnection(settings)
        if (res.first) AiQuotaSaverStore.clearCooldown(context)
        else AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, res.second)
        return res
    }

    // ---------- Verified Real Live Events ----------
    suspend fun fetchRealLiveEvents(
        selectedCity: String,
        favoriteArtists: List<String>
    ): List<LiveEventItem> = RealLiveEventsFetcher.fetchRealEvents(
        selectedCity = selectedCity,
        favoriteArtists = favoriteArtists,
        resolveArtistPhoto = { name -> fetchArtistPhotoUrl(name) }
    )

    private fun hasHebrewChars(text: String): Boolean = text.any { it in '\u0590'..'\u05FF' }

    private fun isAdJsonKey(key: String): Boolean {
        val k = key.lowercase()
        return k.contains("adslot") ||
            k.contains("promoted") ||
            k.contains("adlayout") ||
            k.contains("displayad") ||
            k.contains("bannerpromo") ||
            k.contains("mealbarpromo") ||
            k.contains("statementbanner") ||
            k.contains("adplacement") ||
            k == "playerads" ||
            k == "adslots" ||
            k.contains("mastheadad") ||
            k.contains("sparkle")
    }

    private fun isSponsoredOrAdRenderer(obj: JSONObject?): Boolean {
        if (obj == null) return false
        if (obj.has("adSlotRenderer") || obj.has("promotedSparklesWebRenderer") || obj.has("inFeedAdLayoutRenderer")) return true
        val badgesStr = obj.optJSONArray("badges")?.toString().orEmpty()
        if (badgesStr.contains("BADGE_STYLE_TYPE_AD", true) ||
            badgesStr.contains("\"AD\"", true) ||
            badgesStr.contains("SPONSORED", true) ||
            badgesStr.contains("מודעה") ||
            badgesStr.contains("ממומן")
        ) return true
        val ownerBadgesStr = obj.optJSONArray("ownerBadges")?.toString().orEmpty()
        if (ownerBadgesStr.contains("BADGE_STYLE_TYPE_AD", true)) return true
        return false
    }

    private fun isAdStreamUrl(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("doubleclick.net") ||
            u.contains("googlesyndication.com") ||
            u.contains("googleadservices.com") ||
            u.contains("dai.google.com") ||
            u.contains("/pagead/") ||
            u.contains("adformat=") ||
            u.contains("&oad=") ||
            u.contains("?oad=") ||
            u.contains("ctier=l")
    }

    private fun normalizeThumbUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val withProto = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") -> trimmed.replaceFirst("http://", "https://")
            else -> trimmed
        }
        val low = withProto.lowercase()
        // Signed YouTube playlist / album collage URLs (sqp=, rs=, i9.ytimg.com/s_p/, yt3.ggpht.com)
        // MUST keep their exact signature query/parameters or Google returns HTTP 404/403!
        if (low.contains("sqp=") || low.contains("&rs=") || low.contains("?rs=") ||
            low.contains("i9.ytimg.com") || low.contains("/s_p/") ||
            low.contains("yt3.ggpht.com") || low.contains("yt3.googleusercontent.com")
        ) {
            return withProto
        }
        // Safe crisp square upgrade for unsigned lh3.googleusercontent.com playlist & album covers
        if (low.contains("lh3.googleusercontent.com")) {
            return when {
                Regex("=w\\d+-h\\d+").containsMatchIn(withProto) ->
                    withProto.replace(Regex("=w\\d+-h\\d+[^\\s&?]*"), "=w544-h544-l90-rj")
                Regex("=s\\d+").containsMatchIn(withProto) ->
                    withProto.replace(Regex("=s\\d+[^\\s&?]*"), "=s544-c-k-c0x00ffffff-no-rj")
                else -> withProto
            }
        }
        return upgradeArtworkUrlGlobal(withProto)
    }

    /**
     * Deeply extracts the highest-resolution thumbnail URL from BOTH legacy YouTube/YTM renderers
     * (`thumbnails`) AND modern 2025-2026 ViewModels (`lockupViewModel`, `contentImage`,
     * `collectionThumbnailViewModel`, `thumbnailViewModel`, `image.sources`).
     */
    private fun extractBestThumbnailUrl(node: Any?): String {
        var bestUrl = ""
        var bestWidth = -1

        fun ingestUrlArray(arr: JSONArray?) {
            if (arr == null || arr.length() == 0) return
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val u = t.optString("url").trim()
                val w = t.optInt("width", i * 100)
                if (u.isNotBlank() && (u.startsWith("http") || u.startsWith("//"))) {
                    if (w >= bestWidth || bestUrl.isBlank()) {
                        bestWidth = w
                        bestUrl = u
                    }
                }
            }
        }

        fun scan(cur: Any?, depth: Int) {
            if (cur == null || depth > 9) return
            when (cur) {
                is JSONObject -> {
                    ingestUrlArray(cur.optJSONArray("thumbnails"))
                    ingestUrlArray(cur.optJSONArray("sources"))
                    val priorityKeys = listOf(
                        "thumbnail", "thumbnailRenderer", "musicThumbnailRenderer",
                        "musicAnimatedThumbnailRenderer", "croppedSquareThumbnailRenderer",
                        "foregroundThumbnail", "contentImage", "collectionThumbnailViewModel",
                        "primaryThumbnail", "thumbnailViewModel", "image", "thumbnailStack",
                        "decoratedAvatarViewModel", "avatar", "avatarViewModel",
                        "background", "thumbnails", "sources"
                    )
                    for (k in priorityKeys) {
                        if (cur.has(k)) scan(cur.opt(k), depth + 1)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until cur.length().coerceAtMost(5)) {
                        scan(cur.opt(i), depth + 1)
                    }
                }
            }
        }

        scan(node, 0)
        return normalizeThumbUrl(bestUrl)
    }

    // ---------- 1. Search Songs, Artists, Podcasts & Audiobooks ----------
    suspend fun searchTracks(
        query: String,
        settings: AppSettings,
        podcastsOnly: Boolean = false,
        audiobooksOnly: Boolean = false,
        maxResults: Int = 30
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode && settings.streamSource != StreamSource.LOCAL) return@withContext emptyList()

        val isHebrewUi = settings.language == AppLanguage.HEBREW
        val cleanQuery = when {
            audiobooksOnly && isHebrewUi && !query.contains("ספר שמע") && !query.contains("ספר מוקלט") -> "$query ספר שמע בעברית"
            audiobooksOnly && !isHebrewUi && !query.contains("audiobook", true) && !query.contains("ספר שמע") -> "$query full audiobook"
            podcastsOnly && isHebrewUi && !query.contains("פודקאסט") -> "$query פודקאסט בעברית"
            podcastsOnly && !isHebrewUi && !query.contains("podcast", true) && !query.contains("פודקאסט") -> "$query podcast"
            else -> query
        }

        val searchCacheKey = "${settings.streamSource.name}|$podcastsOnly|$audiobooksOnly|$maxResults|${cleanQuery.trim().lowercase()}"
        val nowMs = System.currentTimeMillis()
        val cachedTracks = searchTracksCache[searchCacheKey]?.takeIf { (nowMs - it.second) < 3L * 60_000L }?.first
        val rawList = cachedTracks ?: when (settings.streamSource) {
            StreamSource.YOUTUBE -> searchYouTubeStrict(cleanQuery, podcastsOnly, audiobooksOnly, maxResults)
            StreamSource.OPENSUBSONIC -> searchSubsonic(cleanQuery, settings)
            StreamSource.LOCAL -> searchLocalAudio(cleanQuery)
        }.also { res ->
            if (res.isNotEmpty()) {
                if (searchTracksCache.size > 100) searchTracksCache.clear()
                searchTracksCache[searchCacheKey] = res to nowMs
            }
        }

        // Strict Hebrew filter for both Podcasts and Audiobooks when UI is in Hebrew
        val langFiltered = if ((podcastsOnly || audiobooksOnly) && isHebrewUi && settings.streamSource == StreamSource.YOUTUBE) {
            val hebrewOnly = rawList.filter { hasHebrewChars(it.title) || hasHebrewChars(it.artist) }
            if (hebrewOnly.isNotEmpty()) hebrewOnly else rawList
        } else {
            rawList
        }

        val bookFiltered = if (audiobooksOnly && settings.streamSource == StreamSource.YOUTUBE) {
            val strictBooks = langFiltered
                .filter { RealAudiobooksFilter.isGenuineAudiobook(it, requireHebrew = isHebrewUi) }
                .map { it.copy(isAudiobook = true) }
            if (strictBooks.isNotEmpty()) strictBooks else langFiltered.map { it.copy(isAudiobook = true) }
        } else {
            langFiltered
        }

        if (!settings.allowExplicit) bookFiltered.filterNot { it.isExplicit } else bookFiltered
    }

    suspend fun searchArtists(query: String, maxResults: Int = 8): List<SearchArtistResult> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val nowMs = System.currentTimeMillis()
        searchArtistsCache[clean.lowercase()]?.let { (cached, ts) ->
            if (cached.isNotEmpty() && (nowMs - ts) < 3L * 60_000L) return@withContext cached.take(maxResults)
        }
        runCatching {
            val bodyJson = JSONObject().apply {
                put("query", clean)
                put("params", "EgWKAQIgAWoKEAkQBRAKEAMQBA==")
                put("context", ytMusicContext())
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", "1.20260401.01.00")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .build()
            searchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val out = mutableListOf<SimilarArtist>()
                extractYtMusicArtists(JSONObject(resp.body?.string() ?: return@use emptyList()), out)
                out.distinctBy { it.browseId.ifBlank { it.name.lowercase() } }
                    .take(maxResults)
                    .map { a ->
                        if (a.artworkUrl.isNotBlank()) artistPhotoCache[a.name.lowercase()] = a.artworkUrl
                        SearchArtistResult(a.name, a.browseId, a.artworkUrl, a.subscribers)
                    }.also { res ->
                        if (res.isNotEmpty()) {
                            if (searchArtistsCache.size > 80) searchArtistsCache.clear()
                            searchArtistsCache[clean.lowercase()] = res to nowMs
                        }
                    }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun searchArtistTracks(artistName: String, settings: AppSettings): List<Track> = withContext(Dispatchers.IO) {
        coroutineScope {
            val j1 = async {
                withTimeoutOrNull(6_000L) {
                    runCatching { searchTracks(artistName, settings, maxResults = 25) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val j2 = async {
                withTimeoutOrNull(6_000L) {
                    runCatching { searchTracks("$artistName top hits", settings, maxResults = 20) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            (j1.await() + j2.await()).distinctBy { it.id }.take(35)
        }
    }

    // ---------- 1A. Vertical Song Samples Feed ("דומה ל..." / "שירים של..." / "#תגיות") ----------
    suspend fun fetchSamplesForCard(
        mode: String,
        track: Track,
        settings: AppSettings
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext emptyList()
        val mainArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val cleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }

        val queries = when (mode) {
            "ARTIST_SONGS" -> listOf("$mainArtist best songs", "$mainArtist popular hits")
            "SIMILAR_ARTIST" -> listOf("$mainArtist similar artists hits", "artists like $mainArtist songs")
            else -> listOf("$cleanTitle $mainArtist similar songs", "$cleanTitle vibe songs")
        }

        val (radioHits, searchHits) = coroutineScope {
            val rJob = async {
                if (mode != "ARTIST_SONGS" && track.source == StreamSource.YOUTUBE && track.id.length == 11) {
                    runCatching { fetchYtMusicRadioTracks(track.id, limit = 14) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val sJob = async {
                queries.map { q ->
                    async { runCatching { searchTracks(q, settings, maxResults = 16) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            rJob.await() to sJob.await()
        }

        (radioHits + searchHits)
            .filter { it.id != track.id && !it.isPodcastOrAudiobook && isLikelySingleSong(it) }
            .distinctBy { it.id }
            .let { list ->
                if (mode == "SIMILAR_ARTIST") {
                    val nonSelf = list.filterNot { it.artist.contains(mainArtist, true) }
                    if (nonSelf.size >= 5) nonSelf else list
                } else list
            }
            .take(18)
    }

    suspend fun fetchSamplesForQuery(query: String, settings: AppSettings): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext emptyList()
        searchTracks(query, settings, maxResults = 20)
            .filter { !it.isPodcastOrAudiobook && isLikelySingleSong(it, query) }
            .distinctBy { it.id }
            .take(18)
    }

    suspend fun fetchRelatedPodcastEpisodes(track: Track, settings: AppSettings): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext emptyList()
        val isHebrewUi = settings.language == AppLanguage.HEBREW
        val showName = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val topicHint = lyricsEngine.cleanTitle(track.title).take(32)
        val (sameShow, relatedTopic) = coroutineScope {
            val q1 = if (isHebrewUi) "$showName פרק פודקאסט" else "$showName episode podcast"
            val q2 = if (isHebrewUi) "$topicHint פודקאסט בעברית" else "$topicHint podcast"
            val j1 = async { runCatching { searchYouTubeWeb(q1, isPodcast = true, isAudiobook = false, maxLimit = 10) }.getOrDefault(emptyList()) }
            val j2 = async { runCatching { searchYouTubeWeb(q2, isPodcast = true, isAudiobook = false, maxLimit = 8) }.getOrDefault(emptyList()) }
            j1.await() to j2.await()
        }
        val combined = (sameShow + relatedTopic).filter { it.id != track.id }.distinctBy { it.id }
        val filtered = if (isHebrewUi) {
            val heOnly = combined.filter { hasHebrewChars(it.title) || hasHebrewChars(it.artist) }
            if (heOnly.isNotEmpty()) heOnly else combined
        } else combined
        filtered.take(10)
    }

    // ---------- 1B. Dedicated Spotify-Style Category Hub Content Loader ----------
    suspend fun loadCategoryHubContent(
        category: BrowseCategory,
        subFilterIndex: Int,
        settings: AppSettings
    ): CategoryHubState = withContext(Dispatchers.IO) {
        val spec = CategoryHubBlueprints.specFor(category)
        if (SonifyEducationalHub.isEducationalCategory(category)) {
            return@withContext SonifyEducationalHub.loadEducationalHub(
                category = category,
                subFilterIndex = subFilterIndex,
                settings = settings,
                ytSearchFallback = { q, lim -> searchYouTubeWeb(q, isPodcast = true, isAudiobook = false, maxLimit = lim) }
            )
        }
        if (SonifyWorkoutHub.isWorkoutCategory(category)) {
            return@withContext SonifyWorkoutHub.loadWorkoutHub(
                category = category,
                subFilterIndex = subFilterIndex,
                settings = settings,
                ytSearchPlaylists = { q -> searchPlaylists(q) },
                ytSearchSongs = { q, lim -> searchTracks(q, settings, podcastsOnly = false, audiobooksOnly = false, maxResults = lim) }
            )
        }
        val isEn = settings.language == AppLanguage.ENGLISH
        val chosenSub = spec.subFilters.getOrNull(subFilterIndex)

        if (settings.offlineMode) {
            return@withContext CategoryHubState(
                category = category,
                layout = spec.layout,
                subFilters = spec.subFilters,
                selectedSubFilterIndex = subFilterIndex,
                isLoading = false
            )
        }

        val isPod = category.searchMode == SearchMode.PODCASTS || spec.shelves.any { it.podcastsOnly }
        val isBook = category.searchMode == SearchMode.AUDIOBOOKS || spec.shelves.any { it.audiobooksOnly }

        val activeShelvesSpec = if (chosenSub != null) {
            val subQuery = when {
                isPod && !isEn && !chosenSub.query.contains("פודקאסט") -> "${chosenSub.labelHe} פודקאסט ישראלי"
                isBook && !isEn && !chosenSub.query.contains("ספר שמע") && !chosenSub.query.contains("ספר מוקלט") -> "${chosenSub.labelHe} ספר שמע בעברית"
                else -> chosenSub.query
            }
            listOf(
                CategoryShelfSpec(
                    titleHe = chosenSub.labelHe,
                    titleEn = chosenSub.labelEn,
                    query = subQuery,
                    playlistsMode = true,
                    podcastsOnly = isPod,
                    audiobooksOnly = isBook
                ),
                CategoryShelfSpec(
                    titleHe = "מובילים ב${chosenSub.labelHe}",
                    titleEn = "Top in ${chosenSub.labelEn}",
                    query = subQuery.replace("playlist", "", true).trim(),
                    playlistsMode = false,
                    podcastsOnly = isPod,
                    audiobooksOnly = isBook
                )
            )
        } else {
            spec.shelves
        }

        val loadedShelves = mutableListOf<CategoryHubShelfData>()
        var gridShows = emptyList<RemotePlaylist>()
        var topTracks = emptyList<Track>()

        coroutineScope {
            val shelfJobs = activeShelvesSpec.mapIndexed { idx, sSpec ->
                async {
                    val effectiveQuery = when {
                        sSpec.podcastsOnly && !isEn && !sSpec.query.contains("פודקאסט") -> "${sSpec.titleHe} פודקאסט ישראלי"
                        sSpec.audiobooksOnly && !isEn && !sSpec.query.contains("ספר שמע") && !sSpec.query.contains("ספר מוקלט") -> "${sSpec.titleHe} ספר שמע בעברית"
                        else -> sSpec.query
                    }

                    if (sSpec.playlistsMode) {
                        val rawPls = runCatching { searchPlaylists(effectiveQuery).take(16) }.getOrDefault(emptyList())
                        val langPls = if ((sSpec.podcastsOnly || sSpec.audiobooksOnly) && !isEn) {
                            rawPls.filter { hasHebrewChars(it.title) || hasHebrewChars(it.subtitle) }
                        } else rawPls

                        // Prefer playlists with real non-empty covers so zero gray squares appear
                        val withArt = langPls.filter { it.artworkUrl.isNotBlank() }
                        val pls = if (withArt.size >= 4) withArt else langPls

                        val fallbackShows = if (pls.size < 4 && (sSpec.podcastsOnly || sSpec.audiobooksOnly)) {
                            runCatching {
                                searchTracks(effectiveQuery, settings, podcastsOnly = sSpec.podcastsOnly, audiobooksOnly = sSpec.audiobooksOnly, maxResults = 15)
                                    .distinctBy { it.artist.lowercase().trim() }
                                    .map { t ->
                                        RemotePlaylist("VL_${t.id}", t.title, t.artist, t.artworkUrl)
                                    }
                            }.getOrDefault(emptyList())
                        } else emptyList()
                        val finalPls = (pls + fallbackShows).distinctBy { it.id }.take(14)
                        Triple(idx, sSpec, finalPls to emptyList<Track>())
                    } else {
                        val trks = runCatching {
                            searchTracks(
                                query = effectiveQuery,
                                settings = settings,
                                podcastsOnly = sSpec.podcastsOnly,
                                audiobooksOnly = sSpec.audiobooksOnly,
                                maxResults = 18
                            )
                        }.getOrDefault(emptyList())
                        Triple(idx, sSpec, emptyList<RemotePlaylist>() to trks)
                    }
                }
            }

            val results = shelfJobs.awaitAll().sortedBy { it.first }
            for ((idx, sSpec, pair) in results) {
                val (pls, trks) = pair
                if (spec.layout == CategoryHubLayout.GRID_SHOWS && pls.isNotEmpty() && gridShows.isEmpty()) {
                    gridShows = pls.take(12)
                } else if (pls.isNotEmpty()) {
                    loadedShelves.add(
                        CategoryHubShelfData(
                            id = "hub_${category.titleEn}_${subFilterIndex}_$idx",
                            title = sSpec.title(isEn),
                            remotePlaylists = pls
                        )
                    )
                }
                if (trks.isNotEmpty()) {
                    topTracks = (topTracks + trks).distinctBy { it.id }.take(20)
                }
            }
        }

        val heroArt = loadedShelves.firstOrNull()?.remotePlaylists?.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: gridShows.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: topTracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: ""

        CategoryHubState(
            category = category,
            layout = spec.layout,
            subFilters = spec.subFilters,
            selectedSubFilterIndex = subFilterIndex,
            heroArtworkUrl = heroArt,
            shelves = loadedShelves,
            gridShows = gridShows,
            topTracks = topTracks,
            isLoading = false
        )
    }

    // ---------- 1C. Upgraded Hybrid Taste & Recommendation Engine (Spot-On With OR Without AI!) ----------
    internal fun canonicalTrackSignature(track: Track): String {
        val t = lyricsEngine.cleanTitle(track.title)
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
            .take(24)
        val a = lyricsEngine.cleanArtist(track.artist)
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
            .take(16)
        return if (t.isNotBlank()) "${a}_$t" else track.id
    }

    internal fun computeUserHebrewRatio(likedTracks: List<Track>, recentTracks: List<Track>): Float {
        val sample = (likedTracks.take(40) + recentTracks.take(25))
            .filterNot { it.isPodcastOrAudiobook }
            .distinctBy { it.id }
        if (sample.isEmpty()) return 0.5f
        val heCount = sample.count { hasHebrewChars(it.title) || hasHebrewChars(it.artist) }
        return heCount.toFloat() / sample.size.toFloat()
    }

    /**
     * Prevents consecutive tracks by the same artist while preserving high-confidence ranking order.
     */
    internal fun interleaveTracksByArtist(
        tracks: List<Track>,
        maxPerArtist: Int = 2,
        topWindowSinglePerArtist: Int = 8
    ): List<Track> {
        if (tracks.size <= 2) return tracks
        val remaining = tracks.toMutableList()
        val result = ArrayList<Track>(tracks.size)
        val artistCounts = HashMap<String, Int>()
        val seenSigs = HashSet<String>()

        while (remaining.isNotEmpty()) {
            val prevArtist = result.lastOrNull()?.let { lyricsEngine.cleanArtist(it.artist).lowercase() }.orEmpty()
            val strictCap = if (result.size < topWindowSinglePerArtist) 1 else maxPerArtist

            var pickedIdx = -1
            for (i in remaining.indices) {
                val cand = remaining[i]
                val aKey = lyricsEngine.cleanArtist(cand.artist).lowercase().ifBlank { cand.artist.lowercase() }
                val count = artistCounts.getOrDefault(aKey, 0)
                if (count < strictCap && (aKey.isBlank() || aKey != prevArtist)) {
                    pickedIdx = i
                    break
                }
            }
            if (pickedIdx < 0) {
                for (i in remaining.indices) {
                    val cand = remaining[i]
                    val aKey = lyricsEngine.cleanArtist(cand.artist).lowercase().ifBlank { cand.artist.lowercase() }
                    if (artistCounts.getOrDefault(aKey, 0) < maxPerArtist) {
                        pickedIdx = i
                        break
                    }
                }
            }
            if (pickedIdx < 0) break

            val chosen = remaining.removeAt(pickedIdx)
            val sig = canonicalTrackSignature(chosen)
            if (!seenSigs.add(sig)) continue
            val aKey = lyricsEngine.cleanArtist(chosen.artist).lowercase().ifBlank { chosen.artist.lowercase() }
            artistCounts[aKey] = artistCounts.getOrDefault(aKey, 0) + 1
            result.add(chosen)
        }
        return result
    }

    /**
     * Queries Deezer's free collaborative Related-Artists graph (no API key / no AI needed!)
     * to discover genuinely related artists & their top tracks for both Israeli and international scenes.
     */
    private fun fetchDeezerRelatedArtists(artistName: String, maxRelated: Int = 5): List<Pair<String, Long>> {
        val clean = lyricsEngine.cleanArtist(artistName).ifBlank { artistName.trim() }
        if (clean.length < 2) return emptyList()
        return runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val searchReq = Request.Builder()
                .url("https://api.deezer.com/search/artist?q=$enc&limit=3")
                .header("User-Agent", "OmniBeat/12.3 (Android)")
                .build()
            val artistId = fastProxyClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use 0L
                val data = JSONObject(resp.body?.string() ?: return@use 0L).optJSONArray("data") ?: return@use 0L
                data.optJSONObject(0)?.optLong("id", 0L) ?: 0L
            }
            if (artistId <= 0L) return@runCatching emptyList()

            val relReq = Request.Builder()
                .url("https://api.deezer.com/artist/$artistId/related?limit=${maxRelated.coerceIn(2, 10)}")
                .header("User-Agent", "OmniBeat/12.3 (Android)")
                .build()
            fastProxyClient.newCall(relReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val data = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("data") ?: return@use emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val o = data.optJSONObject(i) ?: continue
                        val name = o.optString("name").trim()
                        val id = o.optLong("id", 0L)
                        if (name.length >= 2 && id > 0L) add(name to id)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchDeezerArtistTopSongQueries(artistName: String, artistId: Long, limit: Int = 3): List<String> {
        if (artistId <= 0L) return emptyList()
        return runCatching {
            val req = Request.Builder()
                .url("https://api.deezer.com/artist/$artistId/top?limit=${limit.coerceIn(1, 6)}")
                .header("User-Agent", "OmniBeat/12.3 (Android)")
                .build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val data = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("data") ?: return@use emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val o = data.optJSONObject(i) ?: continue
                        val t = o.optString("title_short").ifBlank { o.optString("title") }.trim()
                        if (t.length >= 2) add("$artistName $t")
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Builds a real Artist Radio / Daily Mix blending the seed artist + YouTube Music RDAMVM radio
     * + Deezer related artists so Daily Mixes and Radio cards feel curated even with AI completely OFF!
     */
    suspend fun fetchArtistRadioMixTracks(
        artistName: String,
        seedTrackId: String?,
        settings: AppSettings,
        excludedArtists: Set<String> = emptySet(),
        hiddenTrackIds: Set<String> = emptySet(),
        maxResults: Int = 22
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode || settings.streamSource != StreamSource.YOUTUBE) return@withContext emptyList()
        val cleanArtist = lyricsEngine.cleanArtist(artistName).ifBlank { artistName.trim() }
        if (cleanArtist.isBlank()) return@withContext emptyList()
        val demoted = PersonalTasteAiEngine.getDemotedArtistsToAvoid(context)

        val (artistHits, relatedNames) = coroutineScope {
            val aJob = async { runCatching { searchTracks("$cleanArtist hits", settings, maxResults = 14) }.getOrDefault(emptyList()) }
            val rJob = async { runCatching { fetchDeezerRelatedArtists(cleanArtist, maxRelated = 4) }.getOrDefault(emptyList()) }
            aJob.await() to rJob.await()
        }

        val resolvedSeedId = seedTrackId?.takeIf { it.length == 11 }
            ?: artistHits.firstOrNull { it.id.length == 11 }?.id

        val (radioTracks, relatedTracks) = coroutineScope {
            val radJob = async {
                if (!resolvedSeedId.isNullOrBlank()) {
                    runCatching { fetchYtMusicRadioTracks(resolvedSeedId, limit = 18) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val relJob = async {
                relatedNames.take(3).map { (relName, _) ->
                    async { runCatching { searchTracks("$relName top songs", settings, maxResults = 6) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            radJob.await() to relJob.await()
        }

        // Balance: ~35% anchor artist + ~65% related artists & RDAMVM radio
        val merged = (artistHits.take(6) + radioTracks + relatedTracks + artistHits.drop(6))
            .filter { t ->
                t.id !in hiddenTrackIds &&
                    !t.isPodcastOrAudiobook &&
                    isLikelySingleSong(t) &&
                    excludedArtists.none { ex -> t.artist.contains(ex, true) } &&
                    demoted.none { da -> t.artist.contains(da, true) } &&
                    (settings.allowExplicit || !t.isExplicit)
            }
            .distinctBy { it.id }

        interleaveTracksByArtist(merged, maxPerArtist = 3, topWindowSinglePerArtist = 4).take(maxResults)
    }

    /**
     * Context-aware Smart Recommendations for an existing playlist (Smart Shuffle & "Add Similar Songs"):
     * Seeds real YouTube Music RDAMVM radios from 3 tracks inside the playlist + Deezer related artists,
     * preserves the playlist's Hebrew/English balance, and avoids any duplicate/skipped tracks.
     */
    suspend fun fetchPlaylistSmartRecommendations(
        playlist: Playlist,
        settings: AppSettings,
        excludedArtists: Set<String> = emptySet(),
        hiddenTrackIds: Set<String> = emptySet(),
        maxResults: Int = 12
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode || settings.streamSource != StreamSource.YOUTUBE) return@withContext emptyList()
        val baseTracks = playlist.tracks.filterNot { it.isSmartInjected || it.isPodcastOrAudiobook }
        if (baseTracks.isEmpty()) return@withContext emptyList()

        val existingIds = playlist.tracks.map { it.id }.toSet()
        val existingSigs = playlist.tracks.map { canonicalTrackSignature(it) }.toSet()
        val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(context, existingIds)
        val demoted = PersonalTasteAiEngine.getDemotedArtistsToAvoid(context)

        val plHeRatio = baseTracks.count { hasHebrewChars(it.title) || hasHebrewChars(it.artist) }.toFloat() / baseTracks.size.toFloat()
        val seedTracks = baseTracks
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
            .distinctBy { lyricsEngine.cleanArtist(it.artist).lowercase() }
            .shuffled()
            .take(3)
        val seedArtists = baseTracks
            .map { lyricsEngine.cleanArtist(it.artist) }
            .filter { it.length >= 2 }
            .distinct()
            .shuffled()
            .take(2)

        val buckets = coroutineScope {
            val radioJobs = seedTracks.map { seed ->
                async { runCatching { fetchYtMusicRadioTracks(seed.id, limit = 16) }.getOrDefault(emptyList()) }
            }
            val deezerJob = async {
                val rel = seedArtists.firstOrNull()?.let { fetchDeezerRelatedArtists(it, maxRelated = 3) }.orEmpty()
                rel.take(2).map { (name, _) ->
                    async { runCatching { searchTracks("$name top hits", settings, maxResults = 6) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            radioJobs.awaitAll() + listOf(deezerJob.await())
        }

        val scoreMap = LinkedHashMap<String, Float>()
        val trackMap = LinkedHashMap<String, Track>()
        val plArtistSet = baseTracks.map { lyricsEngine.cleanArtist(it.artist).lowercase() }.toSet()

        buckets.forEachIndexed { bIdx, bucket ->
            val seenInBucket = HashSet<String>()
            bucket.forEachIndexed { idx, t ->
                if (t.id in existingIds || t.id in hiddenTrackIds || t.id in skippedIds) return@forEachIndexed
                if (!isLikelySingleSong(t) || t.isPodcastOrAudiobook) return@forEachIndexed
                if (!settings.allowExplicit && t.isExplicit) return@forEachIndexed
                if (excludedArtists.any { ex -> t.artist.contains(ex, true) }) return@forEachIndexed
                if (demoted.any { da -> t.artist.contains(da, true) }) return@forEachIndexed
                val sig = canonicalTrackSignature(t)
                if (sig in existingSigs || !seenInBucket.add(sig)) return@forEachIndexed

                val prev = scoreMap[sig] ?: 0f
                val coOccur = if (prev > 0f) 28f else 12f
                val rankScore = (15 - idx).coerceAtLeast(1).toFloat()
                val isHe = hasHebrewChars(t.title) || hasHebrewChars(t.artist)
                val langFit = when {
                    plHeRatio >= 0.72f -> if (isHe) 14f else -14f
                    plHeRatio <= 0.22f -> if (!isHe) 14f else -14f
                    else -> 4f
                }
                val cleanArt = lyricsEngine.cleanArtist(t.artist).lowercase()
                val sameSceneBonus = if (cleanArt in plArtistSet) 4f else 7f
                val sourceBonus = if (bIdx < seedTracks.size) 5f else 2f

                scoreMap[sig] = prev + coOccur + rankScore + langFit + sameSceneBonus + sourceBonus
                if (!trackMap.containsKey(sig)) trackMap[sig] = t
            }
        }

        val ranked = scoreMap.entries
            .sortedByDescending { it.value }
            .mapNotNull { trackMap[it.key] }

        interleaveTracksByArtist(ranked, maxPerArtist = 2, topWindowSinglePerArtist = 6).take(maxResults)
    }

    suspend fun fetchCommunityTasteRecommendations(
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        followedArtists: Set<String>,
        stats: ListeningStats,
        excludedArtists: Set<String>,
        hiddenTrackIds: Set<String>,
        settings: AppSettings,
        maxResults: Int = 20
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode || settings.streamSource != StreamSource.YOUTUBE) return@withContext emptyList()

        val likedIdSet = likedTracks.map { it.id }.toSet()
        val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(context, likedIdSet)
        val demotedArtists = PersonalTasteAiEngine.getDemotedArtistsToAvoid(context, followedArtists)
        val knownIds = (likedIdSet + recentTracks.take(20).map { it.id } + hiddenTrackIds + skippedIds).toSet()
        val knownSigs = (likedTracks + recentTracks.take(25)).map { canonicalTrackSignature(it) }.toSet()
        val topArtists = computeWeightedTasteArtists(likedTracks, recentTracks, followedArtists, stats, excludedArtists)
        val userHeRatio = computeUserHebrewRatio(likedTracks, recentTracks)

        // Seed ONLY from truly loved / repeatedly listened tracks (up to 4 diverse seeds!)
        val seedTracks = PersonalTasteAiEngine.pickBestRadioSeedTracks(
            context = context,
            likedTracks = likedTracks,
            recentTracks = recentTracks,
            stats = stats,
            limit = 4
        ).ifEmpty {
            likedTracks.filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 && !it.isPodcastOrAudiobook }
                .distinctBy { lyricsEngine.cleanArtist(it.artist).lowercase() }
                .take(4)
        }

        if (seedTracks.isEmpty() && topArtists.isEmpty()) return@withContext emptyList()

        // Run 3 independent collaborative engines in parallel (ZERO AI required for bullseye accuracy!):
        //   1) 4 YouTube Music RDAMVM Radio graphs from core favorite songs
        //   2) Deezer Related-Artists + Top Tracks graph for top 2 core artists
        //   3) YouTube Music Community Playlists combining top artist pairs
        val (radioBuckets, deezerBucket, communityBuckets, deezerRelatedNamesLower) = coroutineScope {
            val radioJobs = seedTracks.map { seed ->
                async { runCatching { fetchYtMusicRadioTracks(seed.id, limit = 16) }.getOrDefault(emptyList()) }
            }

            val deezerGraphJob = async {
                val relatedArtists = topArtists.take(2).flatMap { a ->
                    runCatching { fetchDeezerRelatedArtists(a, maxRelated = 4) }.getOrDefault(emptyList())
                }.distinctBy { it.first.lowercase() }
                    .filterNot { (name, _) ->
                        excludedArtists.any { ex -> name.contains(ex, true) } ||
                            demotedArtists.any { da -> name.contains(da, true) }
                    }
                    .take(5)

                val songQueries = relatedArtists.flatMap { (name, id) ->
                    runCatching { fetchDeezerArtistTopSongQueries(name, id, limit = 2) }.getOrDefault(emptyList())
                }.distinct().take(8)

                val resolved = if (songQueries.isNotEmpty()) {
                    resolveSongQueriesParallel(songQueries, settings)
                } else emptyList()
                resolved to relatedArtists.map { lyricsEngine.cleanArtist(it.first).lowercase() }.toSet()
            }

            val communityPlJob = async {
                val anchor1 = topArtists.getOrNull(0)
                val anchor2 = topArtists.getOrNull(1)
                val anchor3 = topArtists.getOrNull(2)
                val queries = buildList {
                    if (anchor1 != null && anchor2 != null) add("$anchor1 $anchor2")
                    if (anchor2 != null && anchor3 != null) add("$anchor2 $anchor3")
                    if (anchor1 != null) add("$anchor1 mix")
                }.take(3)
                if (queries.isEmpty()) return@async emptyList<List<Track>>()
                val commPls = queries.flatMap { q ->
                    runCatching { searchYtMusicPlaylistsByParam(q, "EgeKAQQoAEABagoQAxAEEAkQChAF").take(2) }.getOrDefault(emptyList())
                }.distinctBy { it.id.removePrefix("VL") }.take(3)
                commPls.map { rp ->
                    async { runCatching { fetchPlaylistTracks(rp.id, maxTracks = 24) }.getOrDefault(emptyList()) }
                }.awaitAll()
            }

            val rRes = radioJobs.awaitAll()
            val (dTracks, dNames) = deezerGraphJob.await()
            val cRes = communityPlJob.await()
            Quad(rRes, dTracks, cRes, dNames)
        }

        val scoreMap = LinkedHashMap<String, Float>()
        val sourceHitsMap = HashMap<String, Int>()
        val trackMap = LinkedHashMap<String, Track>()
        val seedArtistsLower = (seedTracks.map { lyricsEngine.cleanArtist(it.artist).lowercase() } + topArtists.take(4).map { it.lowercase() }).toSet()
        val topTasteArtistsLower = topArtists.take(12).map { it.lowercase() }.toSet()

        fun ingestBucket(bucket: List<Track>, weight: Float) {
            val seenInBucket = HashSet<String>()
            bucket.forEachIndexed { idx, t ->
                if (t.id in knownIds) return@forEachIndexed
                if (!isLikelySingleSong(t) || t.isPodcastOrAudiobook) return@forEachIndexed
                if (excludedArtists.any { ex -> t.artist.contains(ex, true) }) return@forEachIndexed
                if (demotedArtists.any { da -> t.artist.contains(da, true) }) return@forEachIndexed
                if (!settings.allowExplicit && t.isExplicit) return@forEachIndexed
                val sig = canonicalTrackSignature(t)
                if (sig in knownSigs || !seenInBucket.add(sig)) return@forEachIndexed

                val hitsBefore = sourceHitsMap.getOrDefault(sig, 0)
                sourceHitsMap[sig] = hitsBefore + 1

                val coOccurrenceBoost = when (hitsBefore) {
                    0 -> 10f * weight
                    1 -> 30f * weight // Appeared in 2 independent collaborative sources -> strong match!
                    else -> 22f * weight
                }
                val rankBonus = ((15 - idx).coerceAtLeast(1) * 0.9f) * weight
                val cleanArt = lyricsEngine.cleanArtist(t.artist).lowercase()
                val relatedGraphBonus = if (cleanArt in deezerRelatedNamesLower) 14f else 0f
                val familiarTasteBonus = if (cleanArt in topTasteArtistsLower && cleanArt !in seedArtistsLower) 8f else 0f
                val discoveryBonus = if (cleanArt.isNotBlank() && cleanArt !in seedArtistsLower) 7f else 0f

                // Match listener's real language balance (without blocking bilingual listeners)
                val isHe = hasHebrewChars(t.title) || hasHebrewChars(t.artist)
                val langAffinity = when {
                    userHeRatio >= 0.78f -> if (isHe) 12f else -10f
                    userHeRatio <= 0.18f -> if (!isHe) 12f else -10f
                    else -> 3f
                }

                val prev = scoreMap[sig] ?: 0f
                scoreMap[sig] = prev + coOccurrenceBoost + rankBonus + relatedGraphBonus + familiarTasteBonus + discoveryBonus + (if (hitsBefore == 0) langAffinity else 0f)
                if (!trackMap.containsKey(sig)) trackMap[sig] = t
            }
        }

        radioBuckets.forEach { ingestBucket(it, weight = 1.15f) }
        ingestBucket(deezerBucket, weight = 1.10f)
        communityBuckets.forEach { ingestBucket(it, weight = 0.95f) }

        val rankedPool = scoreMap.entries
            .sortedByDescending { it.value }
            .mapNotNull { trackMap[it.key] }
            .take(40)

        if (rankedPool.isEmpty()) return@withContext emptyList()

        val aiRefined = if (
            aiClient.hasValidConfig(settings) &&
            rankedPool.size >= 8 &&
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.BACKGROUND_OPTIONAL, AiQuotaFeature.COMMUNITY_TASTE)
        ) {
            runCatching { refineCommunityPoolWithAi(rankedPool, topArtists.take(8), likedTracks.take(10), maxResults, settings) }.getOrNull()
        } else null

        val ordered = if (!aiRefined.isNullOrEmpty()) aiRefined else rankedPool
        interleaveTracksByArtist(ordered, maxPerArtist = 2, topWindowSinglePerArtist = 8).take(maxResults)
    }

    /**
     * Pulls real YouTube Music Community Playlists created & loved by listeners with the user's taste,
     * scores them deterministically (accurate even with AI OFF!), and optionally refines via AI API.
     */
    suspend fun fetchCommunityTastePlaylists(
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        followedArtists: Set<String>,
        stats: ListeningStats,
        excludedArtists: Set<String>,
        settings: AppSettings,
        maxResults: Int = 14
    ): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        if (settings.offlineMode || settings.streamSource != StreamSource.YOUTUBE) return@withContext emptyList()

        val topArtists = computeWeightedTasteArtists(likedTracks, recentTracks, followedArtists, stats, excludedArtists)
        val demotedArtists = PersonalTasteAiEngine.getDemotedArtistsToAvoid(context, followedArtists)
        val userHeRatio = computeUserHebrewRatio(likedTracks, recentTracks)
        val a1 = topArtists.getOrNull(0)
        val a2 = topArtists.getOrNull(1)
        val a3 = topArtists.getOrNull(2)
        val a4 = topArtists.getOrNull(3)

        val queries = buildList {
            if (a1 != null && a2 != null) add("$a1 $a2")
            if (a1 != null) add("$a1 vibes playlist")
            if (a2 != null && a3 != null) add("$a2 $a3")
            if (a3 != null) add("$a3 mix")
            if (a1 != null && a4 != null) add("$a1 $a4")
            if (isEmpty()) {
                add("להיטים ישראליים 2026")
                add("top hits vibes 2026")
                add("best chill mix")
            }
        }.distinct().take(4)

        val rawPool = coroutineScope {
            queries.flatMap { q ->
                listOf(
                    async { runCatching { searchYtMusicPlaylistsByParam(q, "EgeKAQQoAEABagoQAxAEEAkQChAF").take(6) }.getOrDefault(emptyList()) },
                    async { runCatching { searchYtMusicPlaylistsByParam(q, "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ=").take(3) }.getOrDefault(emptyList()) }
                )
            }.awaitAll().flatten()
        }

        val badPlWords = listOf("karaoke", "קריוקי", "8d", "slowed", "nightcore", "lullaby", "ringtone", "instrumental only")
        val topArtistsLower = topArtists.take(10).map { it.lowercase() }

        val scoredPool = rawPool
            .filter { rp ->
                rp.title.isNotBlank() &&
                    rp.artworkUrl.isNotBlank() &&
                    excludedArtists.none { ex -> rp.title.contains(ex, true) } &&
                    demotedArtists.none { da -> rp.title.contains(da, true) } &&
                    badPlWords.none { bw -> rp.title.lowercase().contains(bw) }
            }
            .distinctBy { it.id.removePrefix("VL") }
            .sortedByDescending { rp ->
                val combined = "${rp.title} ${rp.subtitle}".lowercase()
                var sc = 0f
                topArtistsLower.forEachIndexed { idx, a ->
                    if (a.length >= 2 && combined.contains(a)) {
                        sc += (16f - idx).coerceAtLeast(5f)
                    }
                }
                val isHe = hasHebrewChars(rp.title) || hasHebrewChars(rp.subtitle)
                sc += when {
                    userHeRatio >= 0.72f -> if (isHe) 10f else -4f
                    userHeRatio <= 0.22f -> if (!isHe) 10f else -4f
                    else -> 2f
                }
                if (rp.subtitle.contains("YouTube Music", true)) sc += 3f
                sc
            }
            .take(28)

        if (scoredPool.isEmpty()) return@withContext emptyList()

        val aiRanked = if (
            aiClient.hasValidConfig(settings) &&
            scoredPool.size >= 6 &&
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.BACKGROUND_OPTIONAL, AiQuotaFeature.COMMUNITY_TASTE)
        ) {
            runCatching { refineCommunityPlaylistsWithAi(scoredPool, topArtists.take(8), likedTracks.take(8), maxResults, settings) }.getOrNull()
        } else null

        (aiRanked?.takeIf { it.size >= 4 } ?: scoredPool).take(maxResults)
    }

    private suspend fun refineCommunityPlaylistsWithAi(
        candidates: List<RemotePlaylist>,
        topArtists: List<String>,
        likedSample: List<Track>,
        targetCount: Int,
        settings: AppSettings
    ): List<RemotePlaylist> {
        val numbered = candidates.mapIndexed { idx, p -> "$idx: ${p.title} (${p.subtitle})" }.joinToString("\n")
        val likedStr = likedSample.joinToString(", ") { "${it.artist} - ${it.title}" }
        val prompt = """
            You are a music discovery curator.
            User's favorite artists: ${topArtists.joinToString(", ")}.
            Liked songs: $likedStr.
            Below are real YouTube Music community playlists loved by similar listeners.
            Pick the best $targetCount diverse indices that best fit the user's musical taste.
            Return ONLY JSON: {"indices": [0, 2, 4, ...]}
            
            Playlists:
            $numbered
        """.trimIndent()

        val (raw, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 320)
        AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
        if (raw.isNullOrBlank()) return emptyList()
        val jsonStr = AiPlaylistPrompts.extractJsonObject(raw) ?: return emptyList()
        val arr = runCatching { JSONObject(jsonStr).optJSONArray("indices") }.getOrNull() ?: return emptyList()
        val picked = mutableListOf<RemotePlaylist>()
        for (i in 0 until arr.length()) {
            val idx = arr.optInt(i, -1)
            if (idx in candidates.indices) {
                val p = candidates[idx]
                if (picked.none { it.id == p.id }) picked.add(p)
            }
        }
        return picked
    }

    private suspend fun refineCommunityPoolWithAi(
        candidates: List<Track>,
        topArtists: List<String>,
        likedSample: List<Track>,
        targetCount: Int,
        settings: AppSettings
    ): List<Track> {
        val numberedCandidates = candidates.mapIndexed { idx, t -> "$idx: ${t.artist} - ${t.title}" }.joinToString("\n")
        val likedStr = likedSample.joinToString(", ") { "${it.artist} - ${it.title}" }
        val prompt = """
            You are an expert music recommender.
            User's true core favorite artists (weighted by repeat listens & likes, quick-skips excluded): ${topArtists.joinToString(", ")}.
            Recent liked songs: $likedStr.
            Artists user often skips (AVOID): ${PersonalTasteAiEngine.getDemotedArtistsToAvoid(context).joinToString(", ").ifBlank { "none" }}.
            Below is a pool of real songs that YouTube Music listeners with similar taste love.
            Pick the best $targetCount indices that match this user's vibe and taste with good variety.
            Return ONLY JSON: {"indices": [0, 3, 5, ...]}
            
            Candidates:
            $numberedCandidates
        """.trimIndent()

        val (raw, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 450)
        AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
        if (raw.isNullOrBlank()) return emptyList()
        val jsonStr = AiPlaylistPrompts.extractJsonObject(raw) ?: return emptyList()
        val arr = runCatching { JSONObject(jsonStr).optJSONArray("indices") }.getOrNull() ?: return emptyList()
        val picked = mutableListOf<Track>()
        for (i in 0 until arr.length()) {
            val idx = arr.optInt(i, -1)
            if (idx in candidates.indices) {
                val t = candidates[idx]
                if (picked.none { it.id == t.id }) picked.add(t)
            }
        }
        return if (picked.size >= 6) picked else emptyList()
    }

    private fun fetchYtMusicRadioTracks(seedVideoId: String, limit: Int = 16): List<Track> {
        val bodyJson = JSONObject().apply {
            put("videoId", seedVideoId)
            put("playlistId", "RDAMVM$seedVideoId")
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val out = mutableListOf<Track>()
            extractPlaylistPanelVideos(JSONObject(resp.body?.string() ?: return emptyList()), out, limit, skipVideoId = seedVideoId)
            out.distinctBy { it.id }
        }
    }

    private fun extractPlaylistPanelVideos(node: Any?, out: MutableList<Track>, maxLimit: Int, skipVideoId: String) {
        if (out.size >= maxLimit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("playlistPanelVideoRenderer")) {
                    val v = node.optJSONObject("playlistPanelVideoRenderer") ?: return
                    if (isSponsoredOrAdRenderer(v)) return
                    val vid = v.optString("videoId")
                    if (vid.length == 11 && vid != skipVideoId) {
                        val title = extractRunsText(v.optJSONObject("title"))
                        val bylineRuns = v.optJSONObject("longBylineText")?.optJSONArray("runs")
                            ?: v.optJSONObject("shortBylineText")?.optJSONArray("runs")
                        val artist = bylineRuns?.optJSONObject(0)?.optString("text")?.trim().orEmpty().ifBlank { "אמן" }
                        val durText = extractRunsText(v.optJSONObject("lengthText"))
                        val art = extractBestThumbnailUrl(v).ifBlank { "https://i.ytimg.com/vi/$vid/maxresdefault.jpg" }
                        if (title.isNotBlank()) {
                            out.add(
                                Track(
                                    id = vid,
                                    title = title,
                                    artist = artist,
                                    artworkUrl = art,
                                    durationMs = parseDurationText(durText),
                                    source = StreamSource.YOUTUBE,
                                    isExplicit = detectExplicit(title)
                                )
                            )
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractPlaylistPanelVideos(node.opt(k), out, maxLimit, skipVideoId) }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractPlaylistPanelVideos(node.opt(i), out, maxLimit, skipVideoId)
            }
        }
    }

    // ---------- 1D. Real Artist Photo + Full Now Playing / Podcast Extras ----------
    private fun artworkIdentityKey(url: String): String {
        val trimmed = url.trim().lowercase()
        if (trimmed.isBlank()) return ""
        return trimmed.substringBefore("=w").substringBefore("=s").substringBefore("?")
    }

    private fun isLikelyVideoOrSongCoverUrl(url: String, forbiddenCoverUrls: Set<String> = emptySet()): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isBlank()) return true
        // Never use a YouTube video frame (i.ytimg.com/vi/...) as an artist profile portrait!
        if (lower.contains("ytimg.com/vi/") || lower.contains("ytimg.com/vi_webp/")) return true
        if (forbiddenCoverUrls.isNotEmpty()) {
            val key = artworkIdentityKey(lower)
            if (key.isNotBlank() && forbiddenCoverUrls.any { artworkIdentityKey(it) == key }) return true
        }
        return false
    }

    private fun upgradeArtistPortraitUrl(url: String): String {
        val norm = normalizeThumbUrl(url)
        if (norm.isBlank()) return ""
        if (norm.contains("googleusercontent.com") || norm.contains("ggpht.com")) {
            return when {
                Regex("=w\\d+-h\\d+").containsMatchIn(norm) ->
                    norm.replace(Regex("=w\\d+-h\\d+.*"), "=w1080-h1080-p-l95-rj")
                Regex("=s\\d+").containsMatchIn(norm) ->
                    norm.replace(Regex("=s\\d+.*"), "=s1080-c-k-c0x00ffffff-no-rj")
                else -> norm
            }
        }
        return norm
    }

    /**
     * Fetches a clean, text-free 1000x1000 studio artist portrait from Deezer's public artist API
     * (never returns a song/single cover or a YouTube channel promo banner!).
     */
    private fun fetchDeezerArtistPortraitUrl(artistName: String): String {
        val clean = artistName.trim()
        if (clean.length < 2) return ""
        val normClean = clean.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        return runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val req = Request.Builder()
                .url("https://api.deezer.com/search/artist?q=$enc&limit=6")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val data = JSONObject(resp.body?.string() ?: return@use "").optJSONArray("data") ?: return@use ""
                val targetTokens = tokenizeMatchText(clean)
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val candName = item.optString("name").trim()
                    val normCand = candName.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
                    val exactMatch = candName.equals(clean, ignoreCase = true) ||
                        (normClean.length >= 2 && normCand == normClean)
                    val candTokens = tokenizeMatchText(candName)
                    val tokenMatch = targetTokens.isNotEmpty() && candTokens.isNotEmpty() && (
                        targetTokens.all { t -> candTokens.any { c -> c == t } } ||
                            candTokens.all { c -> targetTokens.any { t -> t == c } }
                        )
                    if (!exactMatch && !tokenMatch) continue
                    val pic = item.optString("picture_xl")
                        .ifBlank { item.optString("picture_big") }
                        .ifBlank { item.optString("picture_medium") }
                        .trim()
                    val isPlaceholder = pic.contains("images/artist//", true) ||
                        pic.contains("d41d8cd98f00b204e9800998ecf8427e", true)
                    if (pic.startsWith("http") && !isPlaceholder) {
                        return@use pic
                    }
                }
                ""
            }
        }.getOrDefault("")
    }

    /**
     * Fetches the TRUE circular YouTube Channel Avatar (never the channel banner / latest single promo!)
     * from YouTube WEB browse metadata.
     */
    private fun fetchYouTubeChannelAvatarUrl(channelId: String): String {
        if (!channelId.startsWith("UC")) return ""
        return runCatching {
            val bodyJson = JSONObject().apply {
                put("browseId", channelId)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260401.01.00")
                        put("hl", "he")
                        put("gl", "IL")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val root = JSONObject(resp.body?.string() ?: return@use "")
                val metaAvatar = root.optJSONObject("metadata")
                    ?.optJSONObject("channelMetadataRenderer")
                    ?.optJSONObject("avatar")
                val fromMeta = extractBestThumbnailUrl(metaAvatar)
                if (fromMeta.isNotBlank() && !isLikelyVideoOrSongCoverUrl(fromMeta)) {
                    return@use upgradeArtistPortraitUrl(fromMeta)
                }
                val header = root.optJSONObject("header")
                val c4Avatar = header?.optJSONObject("c4TabbedHeaderRenderer")?.optJSONObject("avatar")
                val fromC4 = extractBestThumbnailUrl(c4Avatar)
                if (fromC4.isNotBlank() && !isLikelyVideoOrSongCoverUrl(fromC4)) {
                    return@use upgradeArtistPortraitUrl(fromC4)
                }
                val sources = header?.optJSONObject("pageHeaderRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("pageHeaderViewModel")
                    ?.optJSONObject("image")
                    ?.optJSONObject("decoratedAvatarViewModel")
                    ?.optJSONObject("avatar")
                    ?.optJSONObject("avatarViewModel")
                    ?.optJSONObject("image")
                    ?.optJSONArray("sources")
                if (sources != null && sources.length() > 0) {
                    val lastUrl = sources.optJSONObject(sources.length() - 1)?.optString("url").orEmpty()
                    if (lastUrl.isNotBlank() && !isLikelyVideoOrSongCoverUrl(lastUrl)) {
                        return@use upgradeArtistPortraitUrl(lastUrl)
                    }
                }
                ""
            }
        }.getOrDefault("")
    }

    /**
     * Resolves a verified, clean artist portrait photo that NEVER displays a song cover or a
     * YouTube channel promotional banner of the artist's latest single!
     */
    private fun resolveCleanArtistPortrait(
        artistName: String,
        channelId: String,
        ytmForegroundAvatar: String = "",
        ytmSearchAvatar: String = "",
        ytmHeaderBanner: String = "",
        forbiddenCoverUrls: Set<String> = emptySet()
    ): String {
        // 1. Clean studio artist portrait from Deezer (zero promo text, zero song covers!)
        val deezer = fetchDeezerArtistPortraitUrl(artistName)
        if (deezer.isNotBlank()) return deezer

        // 2. YouTube Music header foreground avatar (explicit portrait, NOT the wide promo banner)
        if (ytmForegroundAvatar.isNotBlank() && !isLikelyVideoOrSongCoverUrl(ytmForegroundAvatar, forbiddenCoverUrls)) {
            return upgradeArtistPortraitUrl(ytmForegroundAvatar)
        }

        // 3. YouTube WEB channel profile picture (the true circular channel avatar, NOT the channel banner!)
        if (channelId.startsWith("UC")) {
            val ytChannelAvatar = fetchYouTubeChannelAvatarUrl(channelId)
            if (ytChannelAvatar.isNotBlank() && !isLikelyVideoOrSongCoverUrl(ytChannelAvatar, forbiddenCoverUrls)) {
                return ytChannelAvatar
            }
        }

        // 4. YouTube Music artist search item avatar (upgraded to crisp 1080px portrait)
        if (ytmSearchAvatar.isNotBlank() && !isLikelyVideoOrSongCoverUrl(ytmSearchAvatar, forbiddenCoverUrls)) {
            return upgradeArtistPortraitUrl(ytmSearchAvatar)
        }

        // 5. Last resort: YouTube Music header thumbnail ONLY if it doesn't match any song/release cover
        if (ytmHeaderBanner.isNotBlank() && !isLikelyVideoOrSongCoverUrl(ytmHeaderBanner, forbiddenCoverUrls)) {
            return upgradeWideBannerUrl(ytmHeaderBanner)
        }
        return ""
    }

    suspend fun fetchArtistPhotoUrl(artistName: String): String = withContext(Dispatchers.IO) {
        ensureArtistPhotoCacheLoaded()
        val clean = lyricsEngine.cleanArtist(artistName).ifBlank { artistName.trim() }
        if (clean.isBlank() || clean.equals("YouTube", true) || clean.equals("אמן", true) ||
            clean.equals("Various Artists", true) || clean.contains("unknown", true)
        ) return@withContext ""
        val key = clean.lowercase()
        artistPhotoCache[key]?.takeIf { it.isNotBlank() && !isLikelyVideoOrSongCoverUrl(it) }?.let { return@withContext it }

        // Fast Path 1: Clean 1000x1000 studio artist portrait from Deezer (~150ms, never a song cover!)
        val fastDeezer = fetchDeezerArtistPortraitUrl(clean)
        if (fastDeezer.isNotBlank()) {
            rememberArtistPhoto(clean, fastDeezer)
            return@withContext fastDeezer
        }

        // Path 2: Official YouTube Music Artist Channel -> Foreground Portrait -> YouTube Channel Avatar
        val ch = findYtMusicArtistChannel(clean)
        var fgAvatar = ""
        var headerBanner = ""
        if (ch != null && ch.browseId.startsWith("UC")) {
            val root = runCatching { fetchYtMusicBrowseJson(ch.browseId) }.getOrNull()
            val header = root?.optJSONObject("header")
            val visual = header?.optJSONObject("musicVisualHeaderRenderer")
            val immersive = header?.optJSONObject("musicImmersiveHeaderRenderer") ?: visual
            fgAvatar = extractBestThumbnailUrl(visual?.optJSONObject("foregroundThumbnail"))
            headerBanner = extractBestThumbnailUrl(immersive?.optJSONObject("thumbnail"))
        }
        val resolvedName = ch?.name?.takeIf { it.isNotBlank() } ?: clean
        val url = resolveCleanArtistPortrait(
            artistName = resolvedName,
            channelId = ch?.browseId.orEmpty(),
            ytmForegroundAvatar = fgAvatar,
            ytmSearchAvatar = ch?.artworkUrl.orEmpty(),
            ytmHeaderBanner = headerBanner
        )
        if (url.isNotBlank()) {
            rememberArtistPhoto(clean, url)
            if (!resolvedName.equals(clean, ignoreCase = true)) rememberArtistPhoto(resolvedName, url)
        }
        url
    }

    suspend fun fetchNowPlayingExtras(track: Track, settings: AppSettings): NowPlayingExtras = withContext(Dispatchers.IO) {
        val mainArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val isEn = settings.language == AppLanguage.ENGLISH
        if (settings.offlineMode || track.source == StreamSource.LOCAL) {
            return@withContext NowPlayingExtras(
                trackId = track.id,
                artistPhotoUrl = artistPhotoCache[mainArtist.lowercase()].orEmpty(),
                credits = buildFallbackCredits(track, isEn)
            )
        }

        coroutineScope {
            val artistJob = async {
                runCatching {
                    val ch = artistInfoCache[mainArtist.lowercase()] ?: findYtMusicArtistChannel(mainArtist)?.also {
                        artistInfoCache[mainArtist.lowercase()] = it
                    }
                    var bio = ""
                    var subs = ch?.subscribers.orEmpty()
                    var fgAvatar = ""
                    var headerBanner = ""
                    val topList = mutableListOf<Track>()
                    if (ch != null && ch.browseId.startsWith("UC")) {
                        val root = fetchYtMusicBrowseJson(ch.browseId)
                        if (root != null) {
                            val header = root.optJSONObject("header")
                            val visual = header?.optJSONObject("musicVisualHeaderRenderer")
                            val imm = header?.optJSONObject("musicImmersiveHeaderRenderer") ?: visual
                            if (imm != null) {
                                bio = extractRunsText(imm.optJSONObject("description"))
                                val subBtn = imm.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")
                                val subTxt = extractRunsText(subBtn?.optJSONObject("longSubscriberCountText"))
                                    .ifBlank { extractRunsText(subBtn?.optJSONObject("shortSubscriberCountText")) }
                                    .ifBlank { extractRunsText(subBtn?.optJSONObject("subscriberCountText")) }
                                if (subTxt.isNotBlank()) subs = subTxt
                                fgAvatar = extractBestThumbnailUrl(visual?.optJSONObject("foregroundThumbnail"))
                                headerBanner = extractBestThumbnailUrl(imm.optJSONObject("thumbnail"))
                            }
                            extractYtMusicSongs(root, topList, 10, fallbackArtist = mainArtist)
                        }
                    }
                    val forbiddenCovers = (listOf(track.artworkUrl) + topList.map { it.artworkUrl }).filter { it.isNotBlank() }.toSet()
                    val photo = artistPhotoCache[mainArtist.lowercase()]?.takeIf { !isLikelyVideoOrSongCoverUrl(it, forbiddenCovers) }
                        ?: resolveCleanArtistPortrait(
                            artistName = ch?.name?.takeIf { it.isNotBlank() } ?: mainArtist,
                            channelId = ch?.browseId.orEmpty(),
                            ytmForegroundAvatar = fgAvatar,
                            ytmSearchAvatar = ch?.artworkUrl.orEmpty(),
                            ytmHeaderBanner = headerBanner,
                            forbiddenCoverUrls = forbiddenCovers
                        )
                    if (photo.isNotBlank()) rememberArtistPhoto(mainArtist, photo)
                    Quad(photo, bio, subs, topList.firstOrNull { it.id != track.id })
                }.getOrDefault(Quad("", "", "", null))
            }

            val videoMetaJob = async {
                runCatching { fetchYouTubeVideoMetaAndCredits(track, isEn) }
                    .getOrDefault(Triple(buildFallbackCredits(track, isEn), "", ""))
            }

            val episodesJob = async {
                runCatching {
                    if (track.isPodcastOrAudiobook) {
                        fetchRelatedPodcastEpisodes(track, settings).take(6)
                    } else {
                        val q = if (!isEn && hasHebrewChars(mainArtist)) "$mainArtist ראיון פודקאסט" else "$mainArtist interview podcast"
                        searchYouTubeWeb(q, isPodcast = true, isAudiobook = false, maxLimit = 5)
                            .filter { it.id != track.id }
                            .take(3)
                    }
                }.getOrDefault(emptyList())
            }

            val similarJob = async {
                if (track.isPodcastOrAudiobook) null to null
                else runCatching {
                    val simA = searchTracks("$mainArtist similar artists", settings, maxResults = 6)
                        .firstOrNull { it.id != track.id && !it.artist.contains(mainArtist, true) }
                    val simS = searchTracks("${lyricsEngine.cleanTitle(track.title)} $mainArtist similar songs", settings, maxResults = 6)
                        .firstOrNull { it.id != track.id && it.id != simA?.id }
                    simA to simS
                }.getOrDefault(null to null)
            }

            val (photo, bio, subs, topTrack) = artistJob.await()
            val (credits, epDesc, epDate) = videoMetaJob.await()
            val episodes = episodesJob.await()
            val (simArtistTrack, simSongTrack) = similarJob.await()

            NowPlayingExtras(
                trackId = track.id,
                artistPhotoUrl = photo,
                artistBio = bio,
                artistSubscribers = subs,
                episodeDescription = epDesc,
                episodePublishDate = epDate,
                credits = credits,
                artistEpisodes = episodes,
                artistTopTrack = topTrack,
                similarArtistTrack = simArtistTrack,
                similarSongTrack = simSongTrack
            )
        }
    }

    private fun buildFallbackCredits(track: Track, isEn: Boolean): List<TrackCreditEntry> {
        val rawArtists = track.artist.split(",", "&", "feat.", "ft.", " x ", " X ")
            .map { lyricsEngine.cleanArtist(it) }
            .filter { it.length >= 2 }
            .distinct()
        if (rawArtists.isEmpty()) {
            return listOf(TrackCreditEntry(track.artist, if (isEn) "Main Artist" else "האמן/ית הראשי/ת", true))
        }
        return rawArtists.mapIndexed { idx, name ->
            if (idx == 0) TrackCreditEntry(name, if (isEn) "Main Artist" else "האמן/ית הראשי/ת", true)
            else TrackCreditEntry(name, if (isEn) "Featured Artist" else "אמן/ית אורח/ת", false)
        }
    }

    private fun fetchYouTubeVideoMetaAndCredits(track: Track, isEn: Boolean): Triple<List<TrackCreditEntry>, String, String> {
        val base = buildFallbackCredits(track, isEn).toMutableList()
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return Triple(base, "", "")

        var desc = ""
        var publishDate = ""

        runCatching {
            val bodyJson = JSONObject().apply {
                put("videoId", track.id)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB"); put("clientVersion", "2.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val root = JSONObject(resp.body?.string() ?: return@use)
                desc = root.optJSONObject("videoDetails")?.optString("shortDescription").orEmpty()
                publishDate = root.optJSONObject("microformat")
                    ?.optJSONObject("playerMicroformatRenderer")
                    ?.optString("publishDate")
                    .orEmpty()
                    .take(10)
            }
        }

        if (desc.isBlank()) return Triple(base, "", publishDate)

        val roleMap = LinkedHashMap<String, MutableSet<String>>()
        val roleRegex = Regex("^(Composer|Lyricist|Writer|Producer|Associated Performer|Vocals|Mixer|Mastering Engineer|Engineer|Arranger|Music Publisher|Composer, Lyricist|Written by|Produced by)\\s*:\\s*(.+)$", RegexOption.IGNORE_CASE)

        desc.lines().forEach { rawLine ->
            val m = roleRegex.find(rawLine.trim()) ?: return@forEach
            val rawRole = m.groupValues[1].trim()
            val names = m.groupValues[2].split(",", "&", ";").map { it.trim() }.filter { it.length in 2..42 && !it.startsWith("http") }
            val label = translateCreditRole(rawRole, isEn)
            names.forEach { person -> roleMap.getOrPut(person) { LinkedHashSet() }.add(label) }
        }

        roleMap.entries.take(8).forEach { (person, roles) ->
            val existingIdx = base.indexOfFirst { it.name.equals(person, true) }
            if (existingIdx >= 0) {
                val cur = base[existingIdx]
                val mergedRoles = (listOf(cur.roles) + roles).distinct().joinToString(" • ")
                base[existingIdx] = cur.copy(roles = mergedRoles)
            } else {
                base.add(TrackCreditEntry(person, roles.joinToString(" • "), false))
            }
        }
        return Triple(base.take(10), desc.trim().take(4000), publishDate)
    }

    private fun translateCreditRole(role: String, isEn: Boolean): String {
        val l = role.lowercase()
        if (isEn) return role.replaceFirstChar { it.uppercase() }
        return when {
            l.contains("composer") && l.contains("lyricist") -> "מלחין/ה • כותב/ת המילים"
            l.contains("composer") -> "מלחין/ה"
            l.contains("lyricist") || l.contains("written") || l.contains("writer") -> "כותב/ת המילים"
            l.contains("producer") || l.contains("produced") -> "מפיק/ה"
            l.contains("engineer") || l.contains("mixer") -> "טכנאי/ת הקלטות ומיקס"
            l.contains("vocal") || l.contains("performer") -> "מבצע/ת"
            l.contains("arranger") -> "מעבד/ת"
            l.contains("publisher") -> "הוצאה לאור"
            else -> role
        }
    }

    // ---------- 1E. Full Spotify-Style Artist Profile ----------
    suspend fun fetchFullArtistProfile(
        artistName: String,
        settings: AppSettings,
        knownBrowseId: String = ""
    ): ArtistProfileDetails = withContext(Dispatchers.IO) {
        val cleanName = lyricsEngine.cleanArtist(artistName).ifBlank { artistName.trim() }
        if (settings.offlineMode || settings.streamSource != StreamSource.YOUTUBE) {
            val tracks = searchArtistTracks(cleanName, settings)
            return@withContext ArtistProfileDetails(
                artistName = cleanName,
                bannerUrl = artistPhotoCache[cleanName.lowercase()].orEmpty().ifBlank { tracks.firstOrNull()?.artworkUrl ?: "" },
                avatarUrl = artistPhotoCache[cleanName.lowercase()].orEmpty().ifBlank { tracks.firstOrNull()?.artworkUrl ?: "" },
                topTracks = tracks
            )
        }

        val cacheKey = "${cleanName.lowercase()}|${knownBrowseId.trim()}"
        val nowMs = System.currentTimeMillis()
        artistProfileCache[cacheKey]?.let { (cached, ts) ->
            if (cached.topTracks.isNotEmpty() && (nowMs - ts) < 20L * 60_000L) {
                return@withContext cached
            }
        }

        // Launch channel resolution + immediate song search in parallel with hard timeouts so artist pages never hang
        val (foundArtist, parallelFallbackSongs) = coroutineScope {
            val chJob = async {
                if (knownBrowseId.startsWith("UC")) {
                    SimilarArtist(cleanName, knownBrowseId, "", "")
                } else {
                    withTimeoutOrNull(4_500L) {
                        runCatching { findYtMusicArtistChannel(cleanName) }.getOrNull()
                    }
                }
            }
            val songsJob = async {
                withTimeoutOrNull(5_500L) {
                    runCatching { searchYouTubeMusicSongs(cleanName, 25) }.getOrDefault(emptyList())
                        .ifEmpty { runCatching { searchYouTubeWeb("$cleanName songs", false, false, 20) }.getOrDefault(emptyList()) }
                }.orEmpty()
            }
            chJob.await() to songsJob.await()
        }

        var headerBannerCandidate = ""
        var headerFgAvatar = ""
        var avatarUrl = foundArtist?.artworkUrl.orEmpty()
        var subscribersLabel = foundArtist?.subscribers.orEmpty()
        var bio = ""
        val topTracks = mutableListOf<Track>()
        val albums = mutableListOf<ArtistRelease>()
        val singles = mutableListOf<ArtistRelease>()
        val featuredPlaylists = mutableListOf<RemotePlaylist>()
        val similarArtists = mutableListOf<SimilarArtist>()

        if (foundArtist != null && foundArtist.browseId.startsWith("UC")) {
            val root = withTimeoutOrNull(5_500L) {
                runCatching { fetchYtMusicBrowseJson(foundArtist.browseId) }.getOrNull()
            }
            if (root != null) {
                val header = root.optJSONObject("header")
                val visual = header?.optJSONObject("musicVisualHeaderRenderer")
                val immersive = header?.optJSONObject("musicImmersiveHeaderRenderer") ?: visual
                if (immersive != null) {
                    val desc = extractRunsText(immersive.optJSONObject("description"))
                    if (desc.isNotBlank()) bio = desc

                    val subBtn = immersive.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")
                    val subTxt = extractRunsText(subBtn?.optJSONObject("longSubscriberCountText"))
                        .ifBlank { extractRunsText(subBtn?.optJSONObject("shortSubscriberCountText")) }
                        .ifBlank { extractRunsText(subBtn?.optJSONObject("subscriberCountText")) }
                    if (subTxt.isNotBlank()) subscribersLabel = subTxt

                    headerFgAvatar = extractBestThumbnailUrl(visual?.optJSONObject("foregroundThumbnail"))
                    headerBannerCandidate = extractBestThumbnailUrl(immersive.optJSONObject("thumbnail"))
                }

                val sectionContents = root.optJSONObject("contents")
                    ?.optJSONObject("singleColumnBrowseResultsRenderer")
                    ?.optJSONArray("tabs")?.optJSONObject(0)
                    ?.optJSONObject("tabRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("sectionListRenderer")
                    ?.optJSONArray("contents")

                if (sectionContents != null) {
                    for (i in 0 until sectionContents.length()) {
                        val sec = sectionContents.optJSONObject(i) ?: continue
                        sec.optJSONObject("musicShelfRenderer")?.let { shelf ->
                            extractYtMusicSongs(shelf, topTracks, 35, fallbackArtist = cleanName)
                        }
                        sec.optJSONObject("musicCarouselShelfRenderer")?.let { carousel ->
                            val headerTitle = extractRunsText(
                                carousel.optJSONObject("header")
                                    ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                                    ?.optJSONObject("title")
                            ).lowercase()
                            val items = carousel.optJSONArray("contents") ?: return@let
                            for (j in 0 until items.length()) {
                                val twoRow = items.optJSONObject(j)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                                val title = extractRunsText(twoRow.optJSONObject("title"))
                                val subtitle = extractRunsText(twoRow.optJSONObject("subtitle"))
                                val bId = twoRow.optJSONObject("navigationEndpoint")
                                    ?.optJSONObject("browseEndpoint")
                                    ?.optString("browseId").orEmpty()
                                val art = extractBestThumbnailUrl(twoRow)
                                if (title.isBlank() || bId.isBlank()) continue

                                val yearMatch = Regex("(19|20)\\d{2}").find(subtitle)?.value?.toIntOrNull() ?: 0
                                val subLower = subtitle.lowercase()

                                when {
                                    bId.startsWith("UC") -> {
                                        if (similarArtists.none { it.name.equals(title, true) }) {
                                            similarArtists.add(SimilarArtist(title, bId, art, subtitle))
                                        }
                                    }
                                    bId.startsWith("MPRE") || bId.startsWith("OLAK") -> {
                                        val isSingle = headerTitle.contains("single") || headerTitle.contains("סינגל") ||
                                            subLower.contains("single") || subLower.contains("ep") || subLower.contains("סינגל")
                                        val rel = ArtistRelease(bId, title, subtitle.ifBlank { if (isSingle) "Single" else "Album" }, art, isSingle, yearMatch)
                                        if (isSingle) {
                                            if (singles.none { it.id == bId }) singles.add(rel)
                                        } else {
                                            if (albums.none { it.id == bId }) albums.add(rel)
                                        }
                                    }
                                    bId.startsWith("VL") || bId.startsWith("PL") || bId.startsWith("RDCLAK") -> {
                                        if (featuredPlaylists.none { it.id == bId }) {
                                            featuredPlaylists.add(RemotePlaylist(bId, title, subtitle.ifBlank { "Playlist" }, art))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Merge songs already found in parallel before deciding if extra network queries are needed
        parallelFallbackSongs.forEach { t ->
            if (topTracks.none { it.id == t.id }) topTracks.add(t)
        }

        coroutineScope {
            val extraTracksJob = if (topTracks.size < 10) {
                async {
                    withTimeoutOrNull(4_500L) { searchArtistTracks(cleanName, settings) }.orEmpty()
                }
            } else null
            val extraAlbumsJob = if (albums.isEmpty() && singles.isEmpty()) {
                async {
                    withTimeoutOrNull(4_000L) { searchYtMusicAlbums(cleanName) }.orEmpty()
                }
            } else null
            val extraPlaylistsJob = if (featuredPlaylists.isEmpty()) {
                async {
                    withTimeoutOrNull(4_000L) { searchPlaylists(cleanName).take(8) }.orEmpty()
                }
            } else null

            extraTracksJob?.await()?.forEach { t -> if (topTracks.none { it.id == t.id }) topTracks.add(t) }
            extraAlbumsJob?.await()?.forEach { rel ->
                if (rel.isSingle) { if (singles.none { it.id == rel.id }) singles.add(rel) }
                else { if (albums.none { it.id == rel.id }) albums.add(rel) }
            }
            extraPlaylistsJob?.await()?.forEach { pl -> if (featuredPlaylists.none { it.id == pl.id }) featuredPlaylists.add(pl) }
        }

        val allReleases = (singles + albums).distinctBy { it.id }
        val latestRelease = allReleases.sortedWith(
            compareByDescending<ArtistRelease> { it.year }.thenByDescending { it.isSingle }
        ).firstOrNull()

        val releaseCovers = buildSet {
            latestRelease?.artworkUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            singles.forEach { if (it.artworkUrl.isNotBlank()) add(it.artworkUrl) }
            albums.forEach { if (it.artworkUrl.isNotBlank()) add(it.artworkUrl) }
            topTracks.take(10).forEach { if (it.artworkUrl.isNotBlank()) add(it.artworkUrl) }
        }
        val cachedPhoto = getCachedArtistPhotoUrl(cleanName)
        val cleanPortrait = if (cachedPhoto.isNotBlank() && !isLikelyVideoOrSongCoverUrl(cachedPhoto, releaseCovers)) {
            cachedPhoto
        } else {
            withTimeoutOrNull(3_000L) {
                resolveCleanArtistPortrait(
                    artistName = foundArtist?.name?.takeIf { it.isNotBlank() } ?: cleanName,
                    channelId = foundArtist?.browseId.orEmpty(),
                    ytmForegroundAvatar = headerFgAvatar,
                    ytmSearchAvatar = avatarUrl,
                    ytmHeaderBanner = headerBannerCandidate,
                    forbiddenCoverUrls = releaseCovers
                )
            }.orEmpty()
        }
        val finalPortrait = cleanPortrait.ifBlank { avatarUrl.takeIf { !isLikelyVideoOrSongCoverUrl(it, releaseCovers) }.orEmpty() }
            .ifBlank { headerBannerCandidate }
            .ifBlank { topTracks.firstOrNull()?.artworkUrl.orEmpty() }
        if (finalPortrait.isNotBlank()) rememberArtistPhoto(cleanName, finalPortrait)

        val result = ArtistProfileDetails(
            artistName = foundArtist?.name?.takeIf { it.isNotBlank() } ?: cleanName,
            browseId = foundArtist?.browseId.orEmpty(),
            bannerUrl = finalPortrait,
            avatarUrl = finalPortrait,
            subscribersLabel = subscribersLabel,
            bio = bio,
            topTracks = topTracks.distinctBy { it.id }.take(35),
            latestRelease = latestRelease,
            albums = albums.sortedByDescending { it.year },
            singles = singles.sortedByDescending { it.year },
            featuredPlaylists = featuredPlaylists.take(10),
            similarArtists = similarArtists.take(12)
        )
        if (result.topTracks.isNotEmpty()) {
            artistProfileCache[cacheKey] = result to System.currentTimeMillis()
        }
        result
    }

    private fun upgradeWideBannerUrl(url: String): String {
        if (url.isBlank()) return ""
        val norm = normalizeThumbUrl(url)
        if (norm.contains("googleusercontent.com") || norm.contains("ggpht.com")) {
            return when {
                Regex("=w\\d+-h\\d+").containsMatchIn(norm) ->
                    norm.replace(Regex("=w\\d+-h\\d+.*"), "=w1440-h900-p-l95-rj")
                Regex("=s\\d+").containsMatchIn(norm) ->
                    norm.replace(Regex("=s\\d+.*"), "=w1440-h900-p-l95-rj")
                else -> norm
            }
        }
        return norm
    }

    private fun findYtMusicArtistChannel(artistName: String): SimilarArtist? {
        val paramOptions = listOf("EgWKAQIgAWoKEAkQBRAKEAMQBA==", null)
        for (param in paramOptions) {
            val found = runCatching {
                val bodyJson = JSONObject().apply {
                    put("query", artistName)
                    if (param != null) put("params", param)
                    put("context", ytMusicContext())
                }
                val req = Request.Builder()
                    .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .header("Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .build()
                fastProxyClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val out = mutableListOf<SimilarArtist>()
                    extractYtMusicArtists(JSONObject(resp.body?.string() ?: return@use null), out)
                    out.firstOrNull { it.name.equals(artistName, true) } ?: out.firstOrNull()
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun extractYtMusicArtists(node: Any?, out: MutableList<SimilarArtist>) {
        if (out.size >= 10 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicCardShelfRenderer")) {
                    val card = node.optJSONObject("musicCardShelfRenderer")
                    val bId = card?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                        ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (bId.startsWith("UC")) {
                        val name = extractRunsText(card?.optJSONObject("title"))
                        val sub = extractRunsText(card?.optJSONObject("subtitle"))
                        val art = extractBestThumbnailUrl(card)
                        if (name.isNotBlank()) out.add(SimilarArtist(name, bId, art, sub))
                    }
                }
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    val bId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (bId.startsWith("UC")) {
                        val cols = item.optJSONArray("flexColumns")
                        val name = cols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val sub = cols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val art = extractBestThumbnailUrl(item)
                        if (name.isNotBlank()) out.add(SimilarArtist(name, bId, art, sub))
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) extractYtMusicArtists(node.opt(keys.next()), out)
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractYtMusicArtists(node.opt(i), out) }
        }
    }

    private fun fetchYtMusicBrowseJson(browseId: String): JSONObject? {
        val bodyJson = JSONObject().apply {
            put("browseId", browseId)
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20260401.01.00")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()
        return searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else JSONObject(resp.body?.string() ?: return null)
        }
    }

    private fun searchYtMusicAlbums(artistName: String): List<ArtistRelease> {
        val bodyJson = JSONObject().apply {
            put("query", artistName)
            put("params", "EgWKAQIYAWoKEAkQBRAKEAMQBA==")
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20260401.01.00")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()
        return runCatching {
            searchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val out = mutableListOf<ArtistRelease>()
                extractYtMusicAlbums(JSONObject(resp.body?.string() ?: return@use emptyList()), out)
                out.distinctBy { it.id }
            }
        }.getOrDefault(emptyList())
    }

    private fun extractYtMusicAlbums(node: Any?, out: MutableList<ArtistRelease>) {
        if (out.size >= 16 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    val bId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (bId.startsWith("MPRE") || bId.startsWith("OLAK")) {
                        val cols = item.optJSONArray("flexColumns")
                        val title = cols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val sub = cols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val art = extractBestThumbnailUrl(item)
                        val yr = Regex("(19|20)\\d{2}").find(sub)?.value?.toIntOrNull() ?: 0
                        val isSingle = sub.contains("Single", true) || sub.contains("EP", true) || sub.contains("סינגל")
                        if (title.isNotBlank()) out.add(ArtistRelease(bId, title, sub, art, isSingle, yr))
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) extractYtMusicAlbums(node.opt(keys.next()), out)
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractYtMusicAlbums(node.opt(i), out) }
        }
    }

    // ---------- Shared Track Metadata Fetcher ----------
    suspend fun fetchTrackMetadataById(videoId: String): Track = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim().take(11)
        val defaultArt = "https://i.ytimg.com/vi/$cleanId/maxresdefault.jpg"

        val fromPlayer = runCatching {
            val bodyJson = JSONObject().apply {
                put("videoId", cleanId)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB"); put("clientVersion", "2.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val vd = JSONObject(resp.body?.string() ?: return@use null).optJSONObject("videoDetails") ?: return@use null
                val rawTitle = vd.optString("title").trim()
                val rawAuthor = lyricsEngine.cleanArtist(vd.optString("author").trim())
                val durMs = vd.optString("lengthSeconds").toLongOrNull()?.times(1000L) ?: 0L
                val art = extractBestThumbnailUrl(vd).ifBlank { defaultArt }
                if (rawTitle.isBlank()) return@use null
                val (parsedArtist, parsedTitle) = splitArtistAndTitle(rawTitle, rawAuthor)
                Track(cleanId, parsedTitle, parsedArtist, artworkUrl = art, durationMs = durMs, source = StreamSource.YOUTUBE, isExplicit = detectExplicit(rawTitle))
            }
        }.getOrNull()
        if (fromPlayer != null) return@withContext fromPlayer

        val fromOembed = runCatching {
            val url = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$cleanId&format=json"
            val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
            fastProxyClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val o = JSONObject(resp.body?.string() ?: return@use null)
                val rawTitle = o.optString("title").trim()
                val rawAuthor = lyricsEngine.cleanArtist(o.optString("author_name").trim())
                val art = normalizeThumbUrl(o.optString("thumbnail_url")).ifBlank { defaultArt }
                if (rawTitle.isBlank()) return@use null
                val (parsedArtist, parsedTitle) = splitArtistAndTitle(rawTitle, rawAuthor)
                Track(cleanId, parsedTitle, parsedArtist, artworkUrl = art, source = StreamSource.YOUTUBE, isExplicit = detectExplicit(rawTitle))
            }
        }.getOrNull()
        if (fromOembed != null) return@withContext fromOembed

        Track(cleanId, "YouTube Track", "YouTube", artworkUrl = defaultArt)
    }

    private fun splitArtistAndTitle(rawTitle: String, rawAuthor: String): Pair<String, String> {
        val cleanedTitle = lyricsEngine.cleanTitle(rawTitle).ifBlank { rawTitle.trim() }
        val sep = listOf(" - ", " – ", " — ").firstOrNull { cleanedTitle.contains(it) }
        if (sep != null) {
            val left = cleanedTitle.substringBefore(sep).trim()
            val right = cleanedTitle.substringAfter(sep).trim()
            if (left.length in 2..40 && right.length >= 2) {
                return left to right
            }
        }
        return rawAuthor.ifBlank { "YouTube" } to cleanedTitle
    }

    // ---------- Official Music Video Finder (Finds Official Clips Even Without "Official Video" Tag, Blocks Alternate Versions!) ----------
    private val bannedVideoVersionWords = listOf(
        "cover", "karaoke", "reaction", "tutorial", "piano", "guitar lesson",
        "sped up", "speed up", "slowed", "reverb", "nightcore", "8d audio", "parody",
        "fan made", "fan video", "amv", "gacha", "roblox", "minecraft",
        "remix", "mashup", "live", "concert", "acoustic", "unplugged", "stripped",
        "session", "sessions", "performance", "tiny desk", "vevo ctrl", "colors show",
        "visualizer", "visualiser", "lyrics", "lyric video", "audio only", "official audio",
        "instrumental", "extended", "radio edit", "alternative version", "alternate version",
        "shorts", "#shorts", "tiktok", "trailer", "teaser", "behind the scenes",
        "making of", "interview", "podcast", "episode", "ringtone", "bass boosted",
        "קאבר", "קריוקי", "תגובה", "רמיקס", "לייב", "אקוסטי", "הופעה", "מילים", "מחרוזת",
        "טריילר", "ראיון", "מאחורי הקלעים", "פלייבק", "אינסטרומנטלי", "מעריצים", "גרסה"
    )

    suspend fun findOfficialMusicVideoId(
        track: Track,
        settings: AppSettings = AppSettings()
    ): String? = withContext(Dispatchers.IO) {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return@withContext null

        // Primary: Multi-API Official Music Video Resolver (AI API + Apple iTunes Music Video API + YTM OMV + Persistent Cache)
        val apiResolved = runCatching {
            OfficialVideoResolver.resolveOfficialMusicVideoId(
                context = context,
                track = track,
                settings = settings,
                aiClient = aiClient,
                lyricsEngine = lyricsEngine,
                fetchOmvCounterpart = { id -> fetchYtMusicOmvCounterpartId(id) },
                fetchMetadataById = { id -> fetchTrackMetadataById(id) },
                searchYtmVideos = { q, lim -> searchYouTubeMusicVideos(q, lim) },
                searchYtWeb = { q, lim -> searchYouTubeWeb(q, false, false, lim) }
            )
        }.getOrNull()
        if (!apiResolved.isNullOrBlank()) return@withContext apiResolved

        val cleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }
        val cleanArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val titleTokens = tokenizeMatchText(cleanTitle)
        val artistTokens = tokenizeMatchText(cleanArtist)
        val origLower = track.title.lowercase()

        // 1. Official YouTube Music Direct OMV Counterpart
        val ytmCounterpart = runCatching { fetchYtMusicOmvCounterpartId(track.id) }.getOrNull()
        if (!ytmCounterpart.isNullOrBlank()) {
            if (ytmCounterpart == track.id) return@withContext ytmCounterpart
            val meta = runCatching { fetchTrackMetadataById(ytmCounterpart) }.getOrNull()
            if (meta != null) {
                val candLower = meta.title.lowercase()
                val hasVersionMismatch = bannedVideoVersionWords.any { w -> candLower.contains(w) && !origLower.contains(w) }
                if (!hasVersionMismatch && isStrictVideoCandidateMatch(track, meta, titleTokens, artistTokens, maxDiffSec = 95L)) {
                    return@withContext ytmCounterpart
                }
            }
        }

        if (titleTokens.isEmpty() || artistTokens.isEmpty()) return@withContext null

        val hasHebrew = hasHebrewChars(cleanTitle) || hasHebrewChars(cleanArtist)

        val (ytmVideos, webVideos) = coroutineScope {
            val ytmVidJob = async {
                runCatching { searchYouTubeMusicVideos("$cleanArtist $cleanTitle", limit = 8) }.getOrDefault(emptyList())
            }
            val webJob1 = async {
                val q = if (hasHebrew) "$cleanArtist $cleanTitle קליפ רשמי" else "$cleanArtist $cleanTitle official music video"
                runCatching { searchYouTubeWeb(q, false, false, 8) }.getOrDefault(emptyList())
            }
            val webJob2 = async {
                runCatching { searchYouTubeWeb("$cleanArtist $cleanTitle", false, false, 6) }.getOrDefault(emptyList())
            }
            ytmVidJob.await() to (webJob1.await() + webJob2.await())
        }

        val ytmVideoIds = ytmVideos.map { it.id }.toSet()
        val candidates = (ytmVideos + webVideos).distinctBy { it.id }

        var bestId: String? = null
        var bestScore = Int.MIN_VALUE

        for (cand in candidates) {
            if (cand.id == track.id) continue
            if (cand.artist.endsWith("- Topic", true)) continue
            if (cand.durationMs > 0L && (cand.durationMs < 75_000L || cand.durationMs > 540_000L)) continue

            // Allow up to 95s difference for cinematic intros/outros in official music videos
            if (track.durationMs > 0L && cand.durationMs > 0L) {
                val diffSec = abs(track.durationMs - cand.durationMs) / 1000L
                if (diffSec > 95L) continue
            }

            val candTitleLower = cand.title.lowercase()
            val candArtistLower = cand.artist.lowercase()

            // Strictly block alternate artist versions (Live, Acoustic, Remix, Slowed, Lyric Video, etc.)
            val hasBanned = bannedVideoVersionWords.any { w -> candTitleLower.contains(w) && !origLower.contains(w) }
            if (hasBanned) continue

            if (!isStrictVideoCandidateMatch(track, cand, titleTokens, artistTokens, maxDiffSec = 95L)) continue

            val channelMatchesArtist = artistTokens.any { candArtistLower.contains(it) }
            val isOfficialChannel = channelMatchesArtist ||
                candArtistLower.contains("vevo") ||
                candArtistLower.contains("official") ||
                candArtistLower.contains("records") ||
                candArtistLower.contains("music")

            val hasOfficialTag = candTitleLower.contains("official music video") ||
                candTitleLower.contains("קליפ רשמי") ||
                candTitleLower.contains("הקליפ הרשמי")
            val hasVideoTag = candTitleLower.contains("official video") ||
                candTitleLower.contains("music video") ||
                candTitleLower.contains("קליפ")

            val fromYtmVideos = cand.id in ytmVideoIds

            // Require either artist/VEVO/label channel OR explicit official video tag / YTM Videos tab match
            if (!isOfficialChannel && !hasOfficialTag && !fromYtmVideos) continue

            val candTitleTokens = tokenizeMatchText(cand.title)
            val matchedTitleCount = titleTokens.count { t ->
                candTitleTokens.contains(t) || candTitleLower.contains(t)
            }
            val titleRatio = matchedTitleCount.toFloat() / titleTokens.size.toFloat()

            var score = (titleRatio * 44f).toInt()
            if (channelMatchesArtist) score += 36
            else if (candArtistLower.contains("vevo")) score += 26
            else if (isOfficialChannel) score += 14

            if (fromYtmVideos) score += 22
            if (hasOfficialTag) score += 26
            else if (hasVideoTag) score += 16

            if (track.durationMs > 0L && cand.durationMs > 0L) {
                val diffSec = abs(track.durationMs - cand.durationMs) / 1000L
                when {
                    diffSec <= 25L -> score += 20
                    diffSec <= 55L -> score += 12
                    else -> score += 4
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestId = cand.id
            }
        }

        if (bestScore >= 78) bestId else null
    }

    private fun isStrictVideoCandidateMatch(
        original: Track,
        cand: Track,
        titleTokens: List<String>,
        artistTokens: List<String>,
        maxDiffSec: Long = 95L
    ): Boolean {
        if (titleTokens.isEmpty()) return false
        val candTitleLower = cand.title.lowercase()
        val candArtistLower = cand.artist.lowercase()
        val candCombinedLower = "$candTitleLower $candArtistLower"
        val candTitleTokens = tokenizeMatchText(cand.title)

        val matchedTitleCount = titleTokens.count { t ->
            candTitleTokens.contains(t) || candTitleLower.contains(t)
        }
        val titleRatio = matchedTitleCount.toFloat() / titleTokens.size.toFloat()
        val titlePass = when (titleTokens.size) {
            1 -> matchedTitleCount == 1
            2 -> matchedTitleCount == 2
            else -> titleRatio >= 0.80f
        }
        if (!titlePass) return false

        if (artistTokens.isNotEmpty()) {
            val matchedArtistTokens = artistTokens.count { a -> candCombinedLower.contains(a) }
            val artistPass = if (artistTokens.size == 1) matchedArtistTokens == 1 else matchedArtistTokens >= 1
            if (!artistPass) return false
        }

        if (original.durationMs > 30_000L && cand.durationMs > 30_000L) {
            val diffSec = abs(original.durationMs - cand.durationMs) / 1000L
            if (diffSec > maxDiffSec) return false
        }
        return true
    }

    private fun tokenizeMatchText(raw: String): List<String> {
        return raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in setOf("the", "and", "feat", "ft", "official", "video", "music", "audio", "hd", "4k", "קליפ", "רשמי") }
            .distinct()
    }

    private fun fetchYtMusicOmvCounterpartId(videoId: String): String? {
        val bodyJson = JSONObject().apply {
            put("videoId", videoId)
            put("isAudioOnly", false)
            put("enablePersistentPlaylistPanel", true)
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        return fastProxyClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            extractOmvCounterpartFromNext(root, videoId)
        }
    }

    private fun extractOmvCounterpartFromNext(node: Any?, currentId: String): String? {
        if (node == null) return null
        when (node) {
            is JSONObject -> {
                if (node.has("playlistPanelVideoWrapperRenderer")) {
                    val wrap = node.optJSONObject("playlistPanelVideoWrapperRenderer")
                    val primary = wrap?.optJSONObject("primaryRenderer")?.optJSONObject("playlistPanelVideoRenderer")
                    val primaryId = primary?.optString("videoId").orEmpty()
                    if (wrap != null && primary != null && primaryId == currentId) {
                        val primaryType = primary.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("watchEndpoint")
                            ?.optJSONObject("watchEndpointMusicSupportedConfigs")
                            ?.optJSONObject("watchEndpointMusicConfig")
                            ?.optString("musicVideoType").orEmpty()
                        if (primaryType == "MUSIC_VIDEO_TYPE_OMV") return currentId

                        val counterparts = wrap.optJSONArray("counterpart")
                        if (counterparts != null) {
                            for (i in 0 until counterparts.length()) {
                                val cp = counterparts.optJSONObject(i)
                                    ?.optJSONObject("counterpartRenderer")
                                    ?.optJSONObject("playlistPanelVideoRenderer") ?: continue
                                val cpId = cp.optString("videoId")
                                val cpType = cp.optJSONObject("navigationEndpoint")
                                    ?.optJSONObject("watchEndpoint")
                                    ?.optJSONObject("watchEndpointMusicSupportedConfigs")
                                    ?.optJSONObject("watchEndpointMusicConfig")
                                    ?.optString("musicVideoType").orEmpty()
                                if (cpId.length == 11 && cpId != currentId && cpType == "MUSIC_VIDEO_TYPE_OMV") {
                                    return cpId
                                }
                            }
                        }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = extractOmvCounterpartFromNext(node.opt(keys.next()), currentId)
                    if (!found.isNullOrBlank()) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = extractOmvCounterpartFromNext(node.opt(i), currentId)
                    if (!found.isNullOrBlank()) return found
                }
            }
        }
        return null
    }

    private fun searchYouTubeMusicVideos(query: String, limit: Int): List<Track> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIQAWoKEAkQBRAKEAMQBA==")
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val out = mutableListOf<Track>()
            extractYtMusicSongs(JSONObject(resp.body?.string() ?: return emptyList()), out, limit)
            out.distinctBy { it.id }
        }
    }

    private fun searchYouTubeStrict(query: String, isPodcast: Boolean, isAudiobook: Boolean, maxResults: Int): List<Track> {
        val longForm = isPodcast || isAudiobook
        val raw = if (!longForm) {
            runCatching { searchYouTubeMusicSongs(query, maxResults) }.getOrDefault(emptyList())
                .ifEmpty { runCatching { searchYouTubeWeb(query, false, false, maxResults) }.getOrDefault(emptyList()) }
                .ifEmpty { searchPiped(query, false, false) }
                .ifEmpty { searchInvidious(query, false, false) }
        } else {
            runCatching { searchYouTubeWeb(query, isPodcast, isAudiobook, maxResults) }.getOrDefault(emptyList())
                .ifEmpty { searchPiped(query, isPodcast, isAudiobook) }
        }
        if (longForm) return raw.distinctBy { it.id }.take(maxResults)
        val clean = raw.filter { isLikelySingleSong(it, query) }.distinctBy { it.id }
        return (if (clean.isNotEmpty()) clean else raw.distinctBy { it.id }).take(maxResults)
    }

    private fun isLikelySingleSong(t: Track, query: String = ""): Boolean {
        if (t.durationMs > 570_000L || (t.durationMs in 1L..35_000L)) return false
        val lower = t.title.lowercase()
        val qLower = query.lowercase()
        val bannedCompilations = listOf(
            "1 hour", "2 hour", "3 hour", "hour playlist", "hour mix",
            "full album", "nonstop", "non-stop", "compilation", "megamix",
            "best songs of", "top 50", "top 100", "playlist 202", "music 2024",
            "music 2025", "music 2026", "פלייליסט", "מיקס", "מחרוזת", "שעה של", "שעתיים"
        )
        if (bannedCompilations.any { lower.contains(it) }) return false

        // Filter out slowed / reverb / sped-up / remix / nightcore edits unless the user explicitly searched for them
        val editVariants = listOf(
            "slowed", "reverb", "sped up", "speed up", "nightcore", "8d audio",
            "bass boosted", "remix", "mashup", "karaoke", "קריוקי", "רמיקס"
        )
        if (editVariants.any { v -> lower.contains(v) && !qLower.contains(v) }) return false

        return true
    }

    private fun detectExplicit(title: String): Boolean {
        val l = title.lowercase()
        return l.contains("explicit") || l.contains("(e)") || l.contains("uncensored") || l.contains("fuck") || l.contains("bitch")
    }

    private fun searchYouTubeMusicSongs(query: String, limit: Int): List<Track> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA==")
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20260401.01.00")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        return searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val out = mutableListOf<Track>()
            extractYtMusicSongs(JSONObject(resp.body?.string() ?: return emptyList()), out, limit)
            out.distinctBy { it.id }
        }
    }

    // ---------- 2. Playlists & Albums Search, Browse & Complete Multi-Source Import ----------
    suspend fun searchPlaylists(query: String): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        val cleanKey = query.trim().lowercase()
        val nowMs = System.currentTimeMillis()
        searchPlaylistsCache[cleanKey]?.let { (cached, ts) ->
            if (cached.isNotEmpty() && (nowMs - ts) < 3L * 60_000L) return@withContext cached
        }

        val combined = mutableListOf<RemotePlaylist>()
        // Run Featured Playlists, Community Playlists, Albums, and YouTube WEB Playlists in ONE parallel RTT!
        val parallelHits = withTimeoutOrNull(4_800L) {
            kotlinx.coroutines.supervisorScope {
                val d1 = async { runCatching { searchYtMusicPlaylistsByParam(query, "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ=") }.getOrDefault(emptyList()) }
                val d2 = async { runCatching { searchYtMusicPlaylistsByParam(query, "EgeKAQQoAEABagoQAxAEEAkQChAF") }.getOrDefault(emptyList()) }
                val d3 = async {
                    runCatching {
                        searchYtMusicAlbums(query).map { alb ->
                            RemotePlaylist(alb.id, alb.title, alb.subtitle.ifBlank { "אלבום" }, alb.artworkUrl)
                        }
                    }.getOrDefault(emptyList())
                }
                val d4 = async { runCatching { searchYouTubeWebPlaylists(query) }.getOrDefault(emptyList()) }
                d1.await() + d2.await() + d3.await() + d4.await()
            }
        }.orEmpty()
        combined.addAll(parallelHits)

        if (combined.isEmpty()) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            for (base in healthiestServers(pipedInstances, 2)) {
                val res = runCatching {
                    fastProxyClient.newCall(Request.Builder().url("$base/search?q=$encoded&filter=music_playlists").build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        val items = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("items") ?: return@use emptyList()
                        buildList {
                            for (i in 0 until items.length()) {
                                val o = items.optJSONObject(i) ?: continue
                                val id = o.optString("url").substringAfter("list=", "")
                                if (id.isBlank()) continue
                                add(RemotePlaylist(if (id.startsWith("VL")) id else "VL$id", o.optString("name", "פלייליסט"), o.optString("uploaderName", "YouTube Music"), normalizeThumbUrl(o.optString("thumbnail"))))
                            }
                        }
                    }
                }.getOrDefault(emptyList())
                if (res.isNotEmpty()) { combined.addAll(res); break }
            }
        }
        val deduped = combined.distinctBy { it.id.removePrefix("VL") }
        val withArt = deduped.filter { it.artworkUrl.isNotBlank() }
        val ordered = (if (withArt.size >= 4) withArt else (withArt + deduped.filter { it.artworkUrl.isBlank() })).take(30)
        if (ordered.isNotEmpty()) {
            if (searchPlaylistsCache.size > 100) searchPlaylistsCache.clear()
            searchPlaylistsCache[cleanKey] = ordered to nowMs
        }
        ordered
    }

    private fun searchYtMusicPlaylistsByParam(query: String, param: String): List<RemotePlaylist> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", param)
            put("context", ytMusicContext())
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", "1.20260401.01.00")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()
        return runCatching {
            searchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val out = mutableListOf<RemotePlaylist>()
                extractYtMusicPlaylists(JSONObject(resp.body?.string() ?: return@use emptyList()), out)
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun searchYouTubeWebPlaylists(query: String): List<RemotePlaylist> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgIQAw==")
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB"); put("clientVersion", "2.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()
        return searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val out = mutableListOf<RemotePlaylist>()
            extractWebPlaylistRenderers(JSONObject(resp.body?.string() ?: return emptyList()), out)
            out
        }
    }

    private fun extractWebPlaylistRenderers(node: Any?, out: MutableList<RemotePlaylist>) {
        if (out.size >= 24 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("playlistRenderer")) {
                    val p = node.optJSONObject("playlistRenderer")
                    val id = p?.optString("playlistId").orEmpty()
                    if (id.isNotBlank()) {
                        val title = extractRunsText(p?.optJSONObject("title"))
                        val count = p?.optString("videoCount").orEmpty()
                        val by = extractRunsText(p?.optJSONObject("shortBylineText")).ifBlank { "YouTube" }
                        val art = extractBestThumbnailUrl(p)
                        if (title.isNotBlank()) {
                            val sub = if (count.isNotBlank()) "$by • $count שירים" else by
                            out.add(RemotePlaylist("VL$id", title, sub, art))
                        }
                    }
                } else if (node.has("lockupViewModel")) {
                    val lvm = node.optJSONObject("lockupViewModel")
                    val cType = lvm?.optString("contentType").orEmpty()
                    val cid = lvm?.optString("contentId").orEmpty()
                    if (cid.isNotBlank() && (cType.contains("PLAYLIST", true) || cType.contains("ALBUM", true) || cid.startsWith("PL") || cid.startsWith("OLAK") || cid.startsWith("RDCLAK"))) {
                        val meta = lvm?.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                        val title = meta?.optJSONObject("title")?.optString("content").orEmpty().trim()
                        val metaRow = meta?.optJSONObject("metadata")
                            ?.optJSONObject("contentMetadataViewModel")
                            ?.optJSONArray("metadataRows")
                            ?.optJSONObject(0)
                            ?.optJSONArray("metadataParts")
                            ?.optJSONObject(0)
                            ?.optJSONObject("text")
                            ?.optString("content").orEmpty().trim()
                        val art = extractBestThumbnailUrl(lvm)
                        if (title.isNotBlank()) {
                            val fullId = if (cid.startsWith("VL") || cid.startsWith("MPRE")) cid else "VL$cid"
                            out.add(RemotePlaylist(fullId, title, metaRow.ifBlank { "YouTube" }, art))
                        }
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractWebPlaylistRenderers(node.opt(k), out) }
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractWebPlaylistRenderers(node.opt(i), out) }
        }
    }

    suspend fun fetchReadyYoutubePlaylists(queries: List<String>, maxTotal: Int = 12): List<RemotePlaylist> = withContext(Dispatchers.IO) {
        val all = coroutineScope {
            queries.take(4).map { q -> async { runCatching { searchPlaylists(q).take(5) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
        }
        all.filter { it.artworkUrl.isNotBlank() }.distinctBy { it.id.removePrefix("VL") }.take(maxTotal)
    }

    suspend fun fetchPlaylistTracks(
        playlistId: String,
        maxTracks: Int = 100,
        fallbackCoverUrl: String = "",
        fallbackArtist: String = ""
    ): List<Track> = withContext(Dispatchers.IO) {
        if (SonifyEducationalHub.isEducationalPlaylistId(playlistId)) {
            return@withContext SonifyEducationalHub.fetchEducationalPlaylistTracks(
                playlistId = playlistId,
                fallbackCoverUrl = fallbackCoverUrl,
                fallbackArtist = fallbackArtist,
                ytSearchFallback = { q, lim -> searchYouTubeWeb(q, isPodcast = true, isAudiobook = false, maxLimit = lim) }
            )
        }
        if (SonifyWorkoutHub.isWorkoutPlaylistId(playlistId)) {
            return@withContext SonifyWorkoutHub.fetchWorkoutPlaylistTracks(
                playlistId = playlistId,
                fallbackCoverUrl = fallbackCoverUrl,
                fallbackArtist = fallbackArtist,
                ytSearchTrack = { q, lim -> searchYouTubeWeb(q, isPodcast = false, isAudiobook = false, maxLimit = lim) }
            )
        }
        if (SonifyComedyHub.isComedyPlaylistId(playlistId)) {
            return@withContext SonifyComedyHub.fetchComedyPlaylistTracks(
                playlistId = playlistId,
                fallbackCoverUrl = fallbackCoverUrl,
                fallbackArtist = fallbackArtist,
                ytSearchTrack = { q, lim -> searchYouTubeWeb(q, isPodcast = false, isAudiobook = false, maxLimit = lim) }
            )
        }
        if (playlistId.startsWith("VL_") && playlistId.length == 14) {
            val single = fetchTrackMetadataById(playlistId.removePrefix("VL_"))
            return@withContext listOf(single)
        }
        val browseId = if (playlistId.startsWith("VL") || playlistId.startsWith("MPRE")) playlistId else "VL$playlistId"
        val rawId = playlistId.removePrefix("VL")

        val isExplicitAlbum = playlistId.startsWith("MPRE") || playlistId.startsWith("OLAK") || rawId.startsWith("OLAK")
        val ytMusicTracks = runCatching {
            val root = fetchYtMusicBrowseJson(browseId) ?: return@runCatching emptyList()
            val headerObj = root.optJSONObject("header")
                ?.let { h -> h.optJSONObject("musicDetailHeaderRenderer") ?: h.optJSONObject("musicResponsiveHeaderRenderer") }
            val headerThumb = extractBestThumbnailUrl(headerObj)
            val headerArtist = extractRunsText(headerObj?.optJSONObject("straplineTextOne"))
                .ifBlank { extractRunsText(headerObj?.optJSONObject("subtitle")).substringAfter("•", "").substringBefore("•").trim() }
            val effectiveCover = normalizeThumbUrl(fallbackCoverUrl.ifBlank { headerThumb })
            val effectiveArtist = fallbackArtist.ifBlank { headerArtist }

            val out = mutableListOf<Track>()
            extractYtMusicSongs(root, out, maxTracks, fallbackCover = effectiveCover, fallbackArtist = effectiveArtist)
            val cleaned = if (isExplicitAlbum) out.distinctBy { it.id } else out.filter { isLikelySingleSong(it) }.ifEmpty { out }.distinctBy { it.id }
            if (cleaned.isNotEmpty()) return@runCatching cleaned

            // Many MPREb_ album responses link to their playable OLAK5uy_ playlistId in the header/buttons!
            val embeddedOlak = Regex("\"(OLAK5uy_[a-zA-Z0-9_-]+)\"").find(root.toString())?.groupValues?.get(1)
            if (!embeddedOlak.isNullOrBlank() && embeddedOlak != rawId) {
                val olakRoot = fetchYtMusicBrowseJson("VL$embeddedOlak")
                if (olakRoot != null) {
                    val olakOut = mutableListOf<Track>()
                    extractYtMusicSongs(olakRoot, olakOut, maxTracks, fallbackCover = effectiveCover, fallbackArtist = effectiveArtist)
                    val olakClean = olakOut.distinctBy { it.id }
                    if (olakClean.isNotEmpty()) return@runCatching olakClean
                }
            }
            emptyList()
        }.getOrDefault(emptyList())
        if (ytMusicTracks.isNotEmpty()) {
            if (SonifyWorkoutHub.isRegisteredWorkoutPlaylist(playlistId)) {
                ytMusicTracks.forEach { SonifyWorkoutHub.registerWorkoutTrack(it, sourceBadge = "YouTube Workout") }
            }
            return@withContext ytMusicTracks
        }

        // Secondary direct YouTube WEB playlist/album browse fallback (works even when Piped is down!)
        if (!rawId.startsWith("MPRE_wn_")) {
            val webPlTracks = runCatching {
                val bodyJson = JSONObject().apply {
                    put("browseId", if (rawId.startsWith("VL")) rawId else "VL$rawId")
                    put("context", JSONObject().apply {
                        put("client", JSONObject().apply {
                            put("clientName", "WEB"); put("clientVersion", "2.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                        })
                    })
                }
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val out = mutableListOf<Track>()
                    extractPlaylistVideoRenderers(
                        JSONObject(resp.body?.string() ?: return@use emptyList()),
                        out,
                        maxTracks,
                        fallbackCover = normalizeThumbUrl(fallbackCoverUrl),
                        fallbackArtist = fallbackArtist
                    )
                    out.distinctBy { it.id }
                }
            }.getOrDefault(emptyList())
            if (webPlTracks.isNotEmpty()) {
                if (SonifyWorkoutHub.isRegisteredWorkoutPlaylist(playlistId)) {
                    webPlTracks.forEach { SonifyWorkoutHub.registerWorkoutTrack(it, sourceBadge = "YouTube Workout") }
                }
                return@withContext webPlTracks
            }
        }

        for (base in healthiestServers(pipedInstances, 2)) {
            val res = runCatching {
                fastProxyClient.newCall(Request.Builder().url("$base/playlists/$rawId").build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("relatedStreams") ?: return@use emptyList()
                    buildList {
                        for (i in 0 until arr.length().coerceAtMost(maxTracks)) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = o.optString("url").substringAfter("v=", "").substringBefore("&")
                            if (id.length != 11) continue
                            val title = o.optString("title", "ללא שם")
                            val thumb = o.optString("thumbnail").ifBlank { fallbackCoverUrl }.ifBlank { "https://i.ytimg.com/vi/$id/maxresdefault.jpg" }
                            val uploader = o.optString("uploaderName").ifBlank { fallbackArtist }.ifBlank { "אמן" }
                            add(Track(id, title, uploader, artworkUrl = normalizeThumbUrl(thumb), durationMs = o.optLong("duration", 0L) * 1000L, source = StreamSource.YOUTUBE, isExplicit = detectExplicit(title)))
                        }
                    }.filter { isLikelySingleSong(it) }
                }
            }.getOrDefault(emptyList())
            if (res.isNotEmpty()) return@withContext res
        }
        emptyList()
    }

    private fun extractPlaylistVideoRenderers(
        node: Any?,
        out: MutableList<Track>,
        maxLimit: Int,
        fallbackCover: String = "",
        fallbackArtist: String = ""
    ) {
        if (out.size >= maxLimit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("playlistVideoRenderer")) {
                    val v = node.optJSONObject("playlistVideoRenderer") ?: return
                    if (isSponsoredOrAdRenderer(v)) return
                    val vid = v.optString("videoId")
                    if (vid.length == 11) {
                        val title = extractRunsText(v.optJSONObject("title"))
                        val artist = extractRunsText(v.optJSONObject("shortBylineText"))
                            .ifBlank { fallbackArtist }
                            .ifBlank { "אמן" }
                        val durSec = v.optString("lengthSeconds").toLongOrNull() ?: 0L
                        val durMs = if (durSec > 0L) durSec * 1000L else parseDurationText(extractRunsText(v.optJSONObject("lengthText")))
                        val art = extractBestThumbnailUrl(v)
                            .ifBlank { fallbackCover }
                            .ifBlank { "https://i.ytimg.com/vi/$vid/maxresdefault.jpg" }
                        if (title.isNotBlank()) {
                            out.add(Track(vid, title, artist, artworkUrl = art, durationMs = durMs, source = StreamSource.YOUTUBE, isExplicit = detectExplicit(title)))
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractPlaylistVideoRenderers(node.opt(k), out, maxLimit, fallbackCover, fallbackArtist) }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractPlaylistVideoRenderers(node.opt(i), out, maxLimit, fallbackCover, fallbackArtist)
            }
        }
    }

    /**
     * Multi-Source Album/Compilation Track Resolver (guarantees albums like Various Artists / Deluxe Editions
     * NEVER open with "0 שירים • לא נמצאו רצועות באלבום זה"):
     * 1) YouTube Music Album search (`MPREb_...`)
     * 2) iTunes Official Album Tracklist Lookup -> parallel YouTube Music song resolution
     * 3) YouTube Music Playlist search matching the album title
     * 4) Direct YouTube Music song search for the album's tracks
     */
    suspend fun fetchAlbumTracksByTitleAndArtist(
        albumTitle: String,
        artistName: String,
        settings: AppSettings,
        fallbackCoverUrl: String = ""
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext emptyList()
        val rawTitle = albumTitle.trim()
        if (rawTitle.isBlank()) return@withContext emptyList()

        val cleanTitle = rawTitle
            .replace(Regex("\\s*[(\\[](?:deluxe|expanded|complete|special|collector'?s|anniversary|explicit|clean|remastered|soundtrack|edition)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { rawTitle }

        val rawArtist = artistName.trim()
        val genericArtist = rawArtist.isBlank() ||
            rawArtist.equals("Various Artists", true) ||
            rawArtist.equals("אמנים שונים", true) ||
            rawArtist.equals("YouTube Music", true) ||
            rawArtist.equals("OmniBeat", true) ||
            rawArtist.equals("פלייליסט", true) ||
            rawArtist.contains("•") ||
            rawArtist.contains("צפיות")
        val cleanArtist = if (genericArtist) "" else lyricsEngine.cleanArtist(rawArtist).ifBlank { rawArtist }
        val primaryQuery = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ").trim()
        val normCover = normalizeThumbUrl(fallbackCoverUrl)

        // 1. Try YouTube Music Album search (exact MPREb_ album)
        val ytmAlbumTracks = runCatching {
            val queries = listOf(primaryQuery, cleanTitle).distinct()
            for (q in queries) {
                val albums = searchYtMusicAlbums(q)
                val targetTokens = tokenizeMatchText(cleanTitle)
                val bestAlbum = albums.firstOrNull { alb ->
                    val albTokens = tokenizeMatchText(alb.title)
                    alb.title.equals(rawTitle, true) ||
                        alb.title.equals(cleanTitle, true) ||
                        (targetTokens.isNotEmpty() && targetTokens.count { t -> albTokens.any { it == t || it.contains(t) } } * 2 >= targetTokens.size)
                } ?: albums.firstOrNull()
                if (bestAlbum != null) {
                    val found = fetchPlaylistTracks(
                        playlistId = bestAlbum.id,
                        maxTracks = 60,
                        fallbackCoverUrl = normCover.ifBlank { bestAlbum.artworkUrl },
                        fallbackArtist = cleanArtist
                    )
                    if (found.isNotEmpty()) return@runCatching found
                }
            }
            emptyList()
        }.getOrDefault(emptyList())
        if (ytmAlbumTracks.isNotEmpty()) return@withContext ytmAlbumTracks

        // 2. Try iTunes Album Lookup (exact official tracklist — especially great for Various Artists & Deluxe albums!)
        val itunesResolved = runCatching {
            val enc = URLEncoder.encode(primaryQuery, "UTF-8")
            val searchReq = Request.Builder()
                .url("https://itunes.apple.com/search?term=$enc&media=music&entity=album&limit=5")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val colId = fastProxyClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use 0L
                val results = JSONObject(resp.body?.string() ?: return@use 0L).optJSONArray("results") ?: return@use 0L
                val targetTokens = tokenizeMatchText(cleanTitle)
                var bestId = 0L
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val cName = item.optString("collectionName").trim()
                    val cId = item.optLong("collectionId", 0L)
                    if (cId <= 0L) continue
                    val cTokens = tokenizeMatchText(cName)
                    val matched = cName.equals(rawTitle, true) || cName.equals(cleanTitle, true) ||
                        (targetTokens.isNotEmpty() && targetTokens.count { t -> cTokens.any { it == t || it.contains(t) } } * 2 >= targetTokens.size)
                    if (matched) { bestId = cId; break }
                }
                bestId
            }
            if (colId <= 0L) return@runCatching emptyList()
            val lookupReq = Request.Builder()
                .url("https://itunes.apple.com/lookup?id=$colId&entity=song")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val songQueries = fastProxyClient.newCall(lookupReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("results") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        if (o.optString("wrapperType") != "track") continue
                        val tName = o.optString("trackName").trim()
                        val aName = o.optString("artistName").trim()
                        if (tName.isNotBlank()) add(Triple(tName, aName, o.optLong("trackTimeMillis", 0L)))
                    }
                }
            }
            if (songQueries.isEmpty()) return@runCatching emptyList()
            val resolved = mutableListOf<Track>()
            for (batch in songQueries.take(18).chunked(4)) {
                val hits = coroutineScope {
                    batch.map { (tName, aName, durMs) ->
                        async {
                            val q = "$aName $tName".trim()
                            searchTracks(q, settings, maxResults = 3).firstOrNull()?.let { found ->
                                found.copy(
                                    album = rawTitle,
                                    artworkUrl = found.artworkUrl.ifBlank { normCover },
                                    durationMs = if (found.durationMs > 0L) found.durationMs else durMs
                                )
                            }
                        }
                    }.awaitAll()
                }
                hits.filterNotNull().forEach { h ->
                    if (resolved.none { it.id == h.id }) resolved.add(h)
                }
            }
            resolved
        }.getOrDefault(emptyList())
        if (itunesResolved.isNotEmpty()) return@withContext itunesResolved

        // 3. Try YouTube Music Playlist matching this album / soundtrack name
        val plTracks = runCatching {
            val pls = searchPlaylists(primaryQuery).take(6)
            val targetTokens = tokenizeMatchText(cleanTitle)
            val bestPl = pls.firstOrNull { rp ->
                val pTokens = tokenizeMatchText(rp.title)
                targetTokens.isNotEmpty() && targetTokens.count { t -> pTokens.any { it == t || it.contains(t) } } * 2 >= targetTokens.size
            } ?: pls.firstOrNull()
            if (bestPl != null) {
                fetchPlaylistTracks(bestPl.id, maxTracks = 40, fallbackCoverUrl = normCover.ifBlank { bestPl.artworkUrl }, fallbackArtist = cleanArtist)
            } else emptyList()
        }.getOrDefault(emptyList())
        if (plTracks.isNotEmpty()) return@withContext plTracks

        // 4. Final guaranteed fallback: direct song search for album/soundtrack tracks
        val direct = runCatching {
            searchTracks("$primaryQuery soundtrack songs".trim(), settings, maxResults = 16)
                .ifEmpty { searchTracks(cleanTitle, settings, maxResults = 16) }
        }.getOrDefault(emptyList())
        direct.map { t ->
            t.copy(
                album = t.album.ifBlank { rawTitle },
                artworkUrl = t.artworkUrl.ifBlank { normCover }
            )
        }
    }

    suspend fun importPlaylistFromTextOrUrl(rawInput: String, settings: AppSettings): Pair<String?, List<Track>> = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()

        if (trimmed.contains("list=", ignoreCase = true)) {
            val listId = trimmed.substringAfter("list=").substringBefore("&").substringBefore("\n").substringBefore(" ").trim()
            if (listId.isNotBlank()) {
                val tracks = fetchPlaylistTracks(listId, maxTracks = 100)
                if (tracks.isNotEmpty()) return@withContext null to tracks
            }
        }

        val spotifyMatch = Regex("open\\.spotify\\.com/(playlist|album|track)/([a-zA-Z0-9]+)", RegexOption.IGNORE_CASE).find(trimmed)
        if (spotifyMatch != null) {
            val spType = spotifyMatch.groupValues[1].lowercase()
            val spId = spotifyMatch.groupValues[2]
            val (spName, spQueries) = fetchSpotifyEmbedQueries(spType, spId)
            if (spQueries.isNotEmpty()) {
                val tracks = resolveSongQueriesParallel(spQueries.take(50), settings)
                if (tracks.isNotEmpty()) return@withContext spName to tracks
            }
        }

        val ytVidMatches = Regex("(?:youtu\\.be/|watch\\?v=)([a-zA-Z0-9_-]{11})").findAll(trimmed).map { it.groupValues[1] }.distinct().toList()
        if (ytVidMatches.isNotEmpty() && trimmed.lines().all { it.contains("http", true) || it.isBlank() }) {
            val tracks = coroutineScope {
                ytVidMatches.take(50).map { vid -> async { fetchTrackMetadataById(vid) } }.awaitAll()
            }
            if (tracks.isNotEmpty()) return@withContext null to tracks
        }

        val lines = trimmed.lines()
            .map { it.replace(Regex("^\\d+[.)\\s-]+"), "").trim() }
            .filter { it.length >= 2 && !it.startsWith("http", true) }
            .take(60)
        if (lines.isEmpty()) return@withContext null to emptyList()
        null to resolveSongQueriesParallel(lines, settings)
    }

    private suspend fun resolveSongQueriesParallel(queries: List<String>, settings: AppSettings): List<Track> {
        val imported = mutableListOf<Track>()
        for (batch in queries.chunked(4)) {
            val foundBatch = coroutineScope {
                batch.map { q -> async { searchTracks(q, settings, maxResults = 3).firstOrNull() } }.awaitAll()
            }
            foundBatch.filterNotNull().forEach { cand ->
                if (imported.none { it.id == cand.id }) imported.add(cand)
            }
        }
        return imported
    }

    private fun fetchSpotifyEmbedQueries(type: String, id: String): Pair<String?, List<String>> {
        return runCatching {
            val url = "https://open.spotify.com/embed/$type/$id"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            val html = client.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
            val nextData = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
                .find(html)?.groupValues?.get(1) ?: return null to emptyList()
            val root = JSONObject(nextData)
            val entity = root.optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("state")
                ?.optJSONObject("data")
                ?.optJSONObject("entity") ?: return null to emptyList()

            val title = entity.optString("name").ifBlank { entity.optString("title") }.takeIf { it.isNotBlank() }
            val list = mutableListOf<String>()
            val trackList = entity.optJSONArray("trackList")
            if (trackList != null && trackList.length() > 0) {
                for (i in 0 until trackList.length()) {
                    val item = trackList.optJSONObject(i) ?: continue
                    val t = item.optString("title")
                    val a = item.optString("subtitle")
                    if (t.isNotBlank()) list.add("$a $t".trim())
                }
            } else if (type == "track" && !title.isNullOrBlank()) {
                val artistsArr = entity.optJSONArray("artists")
                val artist = artistsArr?.optJSONObject(0)?.optString("name").orEmpty()
                list.add("$artist $title".trim())
            }
            title to list
        }.getOrDefault(null to emptyList())
    }

    private fun ytMusicContext(): JSONObject = JSONObject().apply {
        put("client", JSONObject().apply {
            put("clientName", "WEB_REMIX"); put("clientVersion", "1.20260401.01.00"); put("hl", "he"); put("gl", "IL")
        })
    }

    private fun extractYtMusicSongs(
        node: Any?,
        out: MutableList<Track>,
        maxLimit: Int = 100,
        fallbackCover: String = "",
        fallbackArtist: String = ""
    ) {
        if (out.size >= maxLimit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    if (isSponsoredOrAdRenderer(item)) return
                    val videoId = item.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                        .ifBlank {
                            item.optJSONObject("overlay")
                                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                ?.optJSONObject("content")
                                ?.optJSONObject("musicPlayButtonRenderer")
                                ?.optJSONObject("playNavigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId").orEmpty()
                        }
                        .ifBlank {
                            item.optJSONArray("flexColumns")
                                ?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")
                                ?.optJSONArray("runs")
                                ?.optJSONObject(0)
                                ?.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId").orEmpty()
                        }
                        .ifBlank {
                            val menuItems = item.optJSONObject("menu")?.optJSONObject("menuRenderer")?.optJSONArray("items")
                            var fromMenu = ""
                            if (menuItems != null) {
                                for (mi in 0 until menuItems.length()) {
                                    val mObj = menuItems.optJSONObject(mi) ?: continue
                                    val candidate = mObj.optJSONObject("menuNavigationItemRenderer")
                                        ?.optJSONObject("navigationEndpoint")
                                        ?.optJSONObject("watchEndpoint")
                                        ?.optString("videoId").orEmpty()
                                        .ifBlank {
                                            mObj.optJSONObject("menuServiceItemRenderer")
                                                ?.optJSONObject("serviceEndpoint")
                                                ?.optJSONObject("queueAddEndpoint")
                                                ?.optJSONObject("queueTarget")
                                                ?.optString("videoId").orEmpty()
                                        }
                                    if (candidate.length == 11) { fromMenu = candidate; break }
                                }
                            }
                            fromMenu
                        }
                    if (videoId.length == 11) {
                        val flexCols = item.optJSONArray("flexColumns")
                        val title = flexCols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val metaRuns = flexCols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.optJSONArray("runs")
                        val parts = mutableListOf<String>()
                        if (metaRuns != null) {
                            for (i in 0 until metaRuns.length()) {
                                val t = metaRuns.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                                if (t.isNotBlank() && t != "•" && t != "·" && t != "שיר" && !t.equals("Song", true) && !t.equals("Video", true)) parts.add(t)
                            }
                        }
                        var durationMs = 0L
                        val fixedDur = item.optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        if (fixedDur.contains(":")) durationMs = parseDurationText(fixedDur)
                        if (durationMs == 0L) {
                            val durPart = parts.lastOrNull { it.matches(Regex("\\d{1,2}:\\d{2}(:\\d{2})?")) }
                            if (durPart != null) { durationMs = parseDurationText(durPart); parts.remove(durPart) }
                        }
                        val artist = parts.firstOrNull {
                            !it.contains("צפיות") && !it.contains("השמעות") && !it.contains("plays", true) && !it.contains("views", true)
                        }?.takeIf { it.isNotBlank() } ?: fallbackArtist.ifBlank { "אמן" }
                        val album = parts.getOrNull(1)?.takeIf {
                            !it.contains("צפיות") && !it.contains("השמעות") && !it.contains("plays", true)
                        } ?: ""
                        val art = extractBestThumbnailUrl(item)
                            .ifBlank { normalizeThumbUrl(fallbackCover) }
                            .ifBlank { "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg" }
                        val hasExplicitBadge = item.optJSONArray("badges")?.toString()?.contains("MUSIC_EXPLICIT_BADGE", true) == true
                        if (title.isNotBlank()) {
                            out.add(Track(videoId, title, artist, album, art, durationMs, StreamSource.YOUTUBE, isExplicit = hasExplicitBadge || detectExplicit(title)))
                        }
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractYtMusicSongs(node.opt(k), out, maxLimit, fallbackCover, fallbackArtist) }
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractYtMusicSongs(node.opt(i), out, maxLimit, fallbackCover, fallbackArtist) }
        }
    }

    private fun extractYtMusicPlaylists(node: Any?, out: MutableList<RemotePlaylist>) {
        if (out.size >= 30 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicCardShelfRenderer")) {
                    val card = node.optJSONObject("musicCardShelfRenderer")
                    val browseId = card?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                        ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RDCLAK") || browseId.startsWith("MPRE") || browseId.startsWith("OLAK")) {
                        val title = extractRunsText(card?.optJSONObject("title"))
                        val subtitle = extractRunsText(card?.optJSONObject("subtitle"))
                        val art = extractBestThumbnailUrl(card)
                        if (title.isNotBlank()) out.add(RemotePlaylist(browseId, title, subtitle.ifBlank { "פלייליסט" }, art))
                    }
                }
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    val browseId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                        .ifBlank {
                            item.optJSONArray("flexColumns")?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)
                                ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                        }
                    if (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RDCLAK") || browseId.startsWith("MPRE") || browseId.startsWith("OLAK")) {
                        val flexCols = item.optJSONArray("flexColumns")
                        val title = flexCols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val subtitle = flexCols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.let { extractRunsText(it) }.orEmpty()
                        val art = extractBestThumbnailUrl(item)
                        if (title.isNotBlank()) out.add(RemotePlaylist(browseId, title, subtitle.ifBlank { "פלייליסט" }, art))
                    }
                } else if (node.has("musicTwoRowItemRenderer")) {
                    val item = node.optJSONObject("musicTwoRowItemRenderer") ?: return
                    val browseId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("RDCLAK") || browseId.startsWith("MPRE") || browseId.startsWith("OLAK")) {
                        val title = extractRunsText(item.optJSONObject("title"))
                        val subtitle = extractRunsText(item.optJSONObject("subtitle"))
                        val art = extractBestThumbnailUrl(item)
                        if (title.isNotBlank()) out.add(RemotePlaylist(browseId, title, subtitle.ifBlank { "פלייליסט" }, art))
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractYtMusicPlaylists(node.opt(k), out) }
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractYtMusicPlaylists(node.opt(i), out) }
        }
    }

    private fun searchYouTubeWeb(query: String, isPodcast: Boolean, isAudiobook: Boolean, maxLimit: Int = 30): List<Track> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB"); put("clientVersion", "2.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()
        return searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val out = mutableListOf<Track>()
            extractVideoRenderers(JSONObject(resp.body?.string() ?: return emptyList()), out, isPodcast, isAudiobook, maxLimit)
            out.distinctBy { it.id }
        }
    }

    private fun searchPiped(query: String, isPodcast: Boolean, isAudiobook: Boolean): List<Track> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (base in healthiestServers(pipedInstances, 2)) {
            val res = runCatching {
                fastProxyClient.newCall(Request.Builder().url("$base/search?q=$encoded&filter=music_songs").header("User-Agent", "Mozilla/5.0").build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val items = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("items") ?: return@use emptyList()
                    buildList {
                        for (i in 0 until items.length()) {
                            val o = items.optJSONObject(i) ?: continue
                            val id = o.optString("url").substringAfter("v=", "").substringBefore("&")
                            if (id.length != 11) continue
                            val title = o.optString("title", "ללא שם")
                            add(Track(id, title, o.optString("uploaderName", "אמן"), artworkUrl = normalizeThumbUrl(o.optString("thumbnail").ifBlank { "https://i.ytimg.com/vi/$id/maxresdefault.jpg" }), durationMs = o.optLong("duration", 0L) * 1000L, source = StreamSource.YOUTUBE, isPodcast = isPodcast, isAudiobook = isAudiobook, isExplicit = detectExplicit(title)))
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (res.isNotEmpty()) return res
        }
        return emptyList()
    }

    private fun searchInvidious(query: String, isPodcast: Boolean, isAudiobook: Boolean): List<Track> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (base in healthiestServers(invidiousInstances, 2)) {
            val res = runCatching {
                fastProxyClient.newCall(Request.Builder().url("$base/api/v1/search?q=$encoded&type=video").header("User-Agent", "Mozilla/5.0").build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
                    buildList {
                        for (i in 0 until arr.length().coerceAtMost(25)) {
                            val o = arr.optJSONObject(i) ?: continue
                            val id = o.optString("videoId")
                            if (id.length != 11) continue
                            val title = o.optString("title", "ללא שם")
                            add(Track(id, title, o.optString("author", "YouTube"), artworkUrl = "https://i.ytimg.com/vi/$id/maxresdefault.jpg", durationMs = o.optLong("lengthSeconds", 0L) * 1000L, source = StreamSource.YOUTUBE, isPodcast = isPodcast, isAudiobook = isAudiobook, isExplicit = detectExplicit(title)))
                        }
                    }
                }
            }.getOrDefault(emptyList())
            if (res.isNotEmpty()) return res
        }
        return emptyList()
    }

    private fun extractVideoRenderers(node: Any?, out: MutableList<Track>, isPodcast: Boolean, isAudiobook: Boolean, maxLimit: Int) {
        if (out.size >= maxLimit || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val v = node.optJSONObject("videoRenderer")
                    if (isSponsoredOrAdRenderer(v)) return
                    val id = v?.optString("videoId").orEmpty()
                    if (id.length == 11) {
                        val title = extractRunsText(v?.optJSONObject("title"))
                        val artist = extractRunsText(v?.optJSONObject("ownerText")).ifBlank { extractRunsText(v?.optJSONObject("shortBylineText")) }.ifBlank { "YouTube" }
                        val durText = v?.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
                        if (title.isNotBlank()) {
                            out.add(Track(id, title, artist, artworkUrl = "https://i.ytimg.com/vi/$id/maxresdefault.jpg", durationMs = parseDurationText(durText), source = StreamSource.YOUTUBE, isPodcast = isPodcast, isAudiobook = isAudiobook, isExplicit = detectExplicit(title)))
                        }
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) { val k = keys.next(); if (!isAdJsonKey(k)) extractVideoRenderers(node.opt(k), out, isPodcast, isAudiobook, maxLimit) }
                }
            }
            is JSONArray -> { for (i in 0 until node.length()) extractVideoRenderers(node.opt(i), out, isPodcast, isAudiobook, maxLimit) }
        }
    }

    private fun extractRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun parseDurationText(text: String): Long {
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> 0L
        }
    }

    // ---------- 3. Ultra-Fast 3-Client Parallel Stream Resolution + yt-dlp Direct Audio & Verified HD Video ----------
    suspend fun resolveStreams(track: Track, settings: AppSettings, attemptIndex: Int = 0, forDownload: Boolean = false): ResolvedStreams? = withContext(Dispatchers.IO) {
        val offlineFile = getOfflineFile(track.id)
        if (!forDownload && offlineFile.exists() && offlineFile.length() > 4096) {
            return@withContext ResolvedStreams(audioUrl = offlineFile.toURI().toString(), isLossless = track.source != StreamSource.YOUTUBE, isOffline = true, codecLabel = "OFFLINE")
        }
        val precacheFile = getPrecachedAudioFile(track.id)
        if (!forDownload && attemptIndex == 0 && precacheFile.exists() && precacheFile.length() > 48_000) {
            precacheFile.setLastModified(System.currentTimeMillis())
            return@withContext ResolvedStreams(audioUrl = precacheFile.toURI().toString(), isOffline = true, codecLabel = "DISK CACHE")
        }
        if (track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank()) {
            val isFlac = track.title.endsWith(".flac", true) || track.album.contains("FLAC", true)
            return@withContext ResolvedStreams(audioUrl = track.localUri, isLossless = isFlac, codecLabel = if (isFlac) "FLAC Lossless" else "LOCAL")
        }
        if (settings.offlineMode) return@withContext null

        if (SonifyEducationalHub.isDirectEducationalTrack(track)) {
            val qualityForFallback = effectiveQuality(settings, forDownload)
            val resolvedEdu = SonifyEducationalHub.resolveDirectEducationalStreamSuspend(
                track = track,
                attemptIndex = attemptIndex,
                ytAudioFallback = { q ->
                    val hit = runCatching { searchYouTubeWeb(q, isPodcast = true, isAudiobook = false, maxLimit = 4) }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id.length == 11 }
                    if (hit != null) resolveYouTubeNonWrapping(hit.id, qualityForFallback, 0, strictAudioOnly = true)
                    else null
                }
            )
            if (resolvedEdu != null) return@withContext resolvedEdu
        }
        if (SonifyWorkoutHub.isDirectWorkoutTrack(track)) {
            val qualityForFallback = effectiveQuality(settings, forDownload)
            val resolvedWrk = SonifyWorkoutHub.resolveDirectWorkoutStreamSuspend(
                track = track,
                attemptIndex = attemptIndex,
                ytAudioFallback = { q ->
                    val hit = runCatching { searchYouTubeWeb(q, isPodcast = false, isAudiobook = false, maxLimit = 4) }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id.length == 11 }
                    if (hit != null) resolveYouTubeNonWrapping(hit.id, qualityForFallback, 0, strictAudioOnly = true)
                    else null
                }
            )
            if (resolvedWrk != null) return@withContext resolvedWrk
        }
        if (SonifyComedyHub.isDirectComedyTrack(track)) {
            val qualityForFallback = effectiveQuality(settings, forDownload)
            val resolvedCmd = SonifyComedyHub.resolveDirectComedyStreamSuspend(
                track = track,
                attemptIndex = attemptIndex,
                ytAudioFallback = { q ->
                    val hit = runCatching { searchYouTubeWeb(q, isPodcast = false, isAudiobook = false, maxLimit = 4) }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id.length == 11 }
                    if (hit != null) resolveYouTubeNonWrapping(hit.id, qualityForFallback, 0, strictAudioOnly = true)
                    else null
                }
            )
            if (resolvedCmd != null) return@withContext resolvedCmd
        }

        val quality = effectiveQuality(settings, forDownload)
        if (track.source == StreamSource.OPENSUBSONIC && settings.subsonicUrl.isNotBlank()) {
            val auth = buildSubsonicAuth(settings.subsonicUser, settings.subsonicPass)
            val formatParam = if (quality == AudioQuality.LOSSLESS) "format=raw" else "maxBitRate=${quality.kbps}"
            val base = settings.subsonicUrl.trimEnd('/')
            val encId = URLEncoder.encode(track.id, "UTF-8")
            val url = "$base/rest/stream.view?id=$encId&$formatParam&$auth"
            return@withContext ResolvedStreams(audioUrl = url, isLossless = quality == AudioQuality.LOSSLESS, codecLabel = if (quality == AudioQuality.LOSSLESS) "FLAC Lossless" else "${quality.kbps}kbps")
        }
        val wantLossless = isLosslessRequested(settings, forDownload)
        val want320 = is320KbpsRequested(settings, forDownload) ||
            (wantLossless && VerifiedStreamingServersStore.ensureLoaded(context).enable320KbpsServers)
        val effectiveYtQuality = if ((wantLossless || want320) && quality.kbps < 256) AudioQuality.VERY_HIGH else quality

        // Parallel Smart Race: run YouTube InnerTube simultaneously with Lossless FLAC & 320kbps!
        // If FLAC or 320kbps wins within a short grace cap (~2.4s), return it; otherwise YouTube is ALREADY ready in 0ms!
        val tryLossless = wantLossless && attemptIndex == 0 && !track.isPodcastOrAudiobook && track.title.isNotBlank()
        val try320 = want320 && attemptIndex <= 1 && !track.isPodcastOrAudiobook && track.title.isNotBlank()
        if ((tryLossless || try320) && !forDownload) {
            val srvCfgRace = VerifiedStreamingServersStore.ensureLoaded(context)
            val racedResult = kotlinx.coroutines.supervisorScope {
                val ytDeferred = async {
                    runCatching {
                        resolveYouTubeNonWrapping(track.id, effectiveYtQuality, attemptIndex, strictAudioOnly = false)
                    }.getOrNull()
                }
                val flacDeferred = if (tryLossless) async {
                    runCatching { resolveLosslessVerifiedStream(track, forDownload = false) }.getOrNull()
                } else null
                val kbps320Deferred = if (try320) async {
                    runCatching { resolve320KbpsVerifiedStream(track, forDownload = false) }.getOrNull()
                } else null

                val flacHit = if (flacDeferred != null) {
                    val capMs = srvCfgRace.timeoutLosslessMs.coerceIn(1600, 2400).toLong()
                    withTimeoutOrNull(capMs) { flacDeferred.await() }
                } else null
                if (flacHit != null) {
                    kbps320Deferred?.cancel()
                    ytDeferred.cancel()
                    return@supervisorScope flacHit
                }
                flacDeferred?.cancel()

                val hit320 = if (kbps320Deferred != null) {
                    val cap320Ms = if (tryLossless) 300L else srvCfgRace.timeout320Ms.coerceIn(1400, 2000).toLong()
                    withTimeoutOrNull(cap320Ms) { kbps320Deferred.await() }
                } else null
                if (hit320 != null) {
                    ytDeferred.cancel()
                    return@supervisorScope hit320
                }
                kbps320Deferred?.cancel()

                ytDeferred.await()
            }
            if (racedResult != null) return@withContext racedResult
            return@withContext if (!track.isPodcastOrAudiobook && track.title.isNotBlank()) {
                resolveOpenMusicBackupStream(track, preferHighBitrate = want320)
            } else null
        }

        if (tryLossless) {
            val verifiedFlac = runCatching { resolveLosslessVerifiedStream(track, forDownload = forDownload) }.getOrNull()
            if (verifiedFlac != null) return@withContext verifiedFlac
        }
        if (try320) {
            val verified320 = runCatching { resolve320KbpsVerifiedStream(track, forDownload = forDownload) }.getOrNull()
            if (verified320 != null) return@withContext verified320
        }
        resolveYouTubeNonWrapping(track.id, effectiveYtQuality, attemptIndex, strictAudioOnly = forDownload)
            ?: if (!track.isPodcastOrAudiobook && track.title.isNotBlank()) {
                resolveOpenMusicBackupStream(track, preferHighBitrate = want320)
            } else null
    }

    /**
     * Ultra-fast verified video clip resolver dedicated to the Spotify-style Samples Feed.
     * Verifies video URLs before returning so ExoPlayer NEVER stalls on a 403 black screen!
     */
    suspend fun resolveFastSampleVideoStreams(videoId: String): ResolvedStreams? = withContext(Dispatchers.IO) {
        val winner = CompletableDeferred<ResolvedStreams?>()
        val finished = AtomicBoolean(false)
        val remaining = AtomicInteger(2)

        fun launchFast(clientType: String, preferHls: Boolean) {
            raceScope.launch {
                val res = runCatching {
                    fetchInnerTubeClient(
                        videoId = videoId,
                        clientType = clientType,
                        quality = AudioQuality.HIGH,
                        preferHls = preferHls,
                        strictAudioOnly = false,
                        abortFlag = finished,
                        maxVideoHeight = 720,
                        verifyVideo = true
                    )
                }.getOrNull()
                if (res != null && res.hasVideoClip && finished.compareAndSet(false, true)) {
                    winner.complete(res)
                } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                    winner.complete(null)
                }
            }
        }

        launchFast("ANDROID_VR", preferHls = false)
        launchFast("IOS", preferHls = true)

        val fast = withTimeoutOrNull(4_500L) { winner.await() }
        finished.set(true)
        fast
    }

    fun recommendedMaxVideoHeight(settings: AppSettings = AppSettings()): Int {
        val power = SonifyPowerPrefsStore.ensureLoaded(context)
        return when {
            settings.dataSaver -> 360
            power.weakSignalProfileEnabled -> if (isOnWifi()) minOf(power.wifiMaxVideoHeight, 480) else 360
            isWeakNetwork() -> 360
            !isOnWifi() -> power.cellularMaxVideoHeight.coerceIn(360, 480)
            else -> power.wifiMaxVideoHeight.coerceIn(360, 720)
        }
    }

    /**
     * Resolves smooth, unthrottled video + clip audio:
     * Prioritizes Apple IOS ABR HLS (.m3u8) FIRST (5-second unthrottled segments + automatic bitrate adaptation on 4G+/Wi-Fi),
     * falling back to hardware-decoded H.264 (avc1) on ANDROID_VR (720p Wi-Fi / 480p Cellular / 360p Weak)!
     */
    suspend fun resolveHdVideoStreams(
        videoId: String,
        preferLowBitrateFallback: Boolean = false,
        maxHeightOverride: Int = 0
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        val baseMaxH = if (maxHeightOverride in 360..720) maxHeightOverride else recommendedMaxVideoHeight()
        val maxH = if (preferLowBitrateFallback) {
            if (isOnWifi()) minOf(baseMaxH, 480) else 360
        } else baseMaxH
        val audioQ = when {
            maxH <= 360 -> AudioQuality.NORMAL
            maxH <= 480 -> AudioQuality.HIGH
            else -> AudioQuality.VERY_HIGH
        }
        val innerTubeClients = if (preferLowBitrateFallback) {
            listOf("ANDROID_VR" to false, "IOS" to true)
        } else {
            listOf("IOS" to true, "ANDROID_VR" to false)
        }
        for ((cType, preferHls) in innerTubeClients) {
            val res = runCatching {
                fetchInnerTubeClient(
                    videoId = videoId,
                    clientType = cType,
                    quality = audioQ,
                    preferHls = preferHls,
                    strictAudioOnly = false,
                    maxVideoHeight = maxH,
                    verifyVideo = true
                )
            }.getOrNull()
            if (res != null && res.hasVideoClip) {
                return@withContext res
            }
        }
        fetchYtDlpHdVideoStream(videoId, maxHeight = maxH)
    }

    private suspend fun fetchYtDlpHdVideoStream(videoId: String, maxHeight: Int = 1080): ResolvedStreams? = withContext(Dispatchers.IO) {
        runCatching { downloadEngine.prewarmYtDlp() }
        val fmt = "bestvideo[height<=$maxHeight][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=$maxHeight]+bestaudio/best[height<=$maxHeight][ext=mp4]/best"
        val pkgCandidates = listOf(
            "com.yausername.youtubedl_android",
            "io.github.junkfood02.youtubedl_android"
        )
        for (pkg in pkgCandidates) {
            val resolved = withTimeoutOrNull(16_000L) {
                runCatching {
                    val ytdlClass = Class.forName("$pkg.YoutubeDL")
                    val reqClass = Class.forName("$pkg.YoutubeDLRequest")
                    val ytdl = ytdlClass.getMethod("getInstance").invoke(null) ?: return@runCatching null
                    val req = reqClass.getConstructor(String::class.java)
                        .newInstance("https://www.youtube.com/watch?v=$videoId")
                    val addOpt2 = reqClass.getMethod("addOption", String::class.java, String::class.java)
                    val addOpt1 = reqClass.getMethod("addOption", String::class.java)
                    addOpt2.invoke(req, "-f", fmt)
                    addOpt1.invoke(req, "--no-playlist")
                    addOpt1.invoke(req, "--no-warnings")
                    addOpt1.invoke(req, "-J")

                    val resp = ytdlClass.getMethod("execute", reqClass).invoke(ytdl, req) ?: return@runCatching null
                    val rawOut = (resp.javaClass.getMethod("getOut").invoke(resp) as? String)?.trim().orEmpty()
                    if (!rawOut.startsWith("{")) return@runCatching null

                    val json = JSONObject(rawOut)
                    val reqFormats = json.optJSONArray("requested_formats")
                    var videoOnlyUrl: String? = null
                    var audioUrl: String? = null
                    var muxedUrl: String? = null
                    var chosenHeight = json.optInt("height", 0)
                    var headersObj = json.optJSONObject("http_headers")

                    if (reqFormats != null && reqFormats.length() >= 2) {
                        for (i in 0 until reqFormats.length()) {
                            val f = reqFormats.optJSONObject(i) ?: continue
                            val u = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                            val vcodec = f.optString("vcodec", "none")
                            val acodec = f.optString("acodec", "none")
                            if (vcodec != "none" && acodec == "none") {
                                videoOnlyUrl = u
                                val h = f.optInt("height", 0)
                                if (h > 0) chosenHeight = h
                                if (headersObj == null) headersObj = f.optJSONObject("http_headers")
                            } else if (acodec != "none" && vcodec == "none") {
                                audioUrl = u
                                if (headersObj == null) headersObj = f.optJSONObject("http_headers")
                            } else if (vcodec != "none" && acodec != "none") {
                                muxedUrl = u
                                val h = f.optInt("height", 0)
                                if (h > 0) chosenHeight = h
                            }
                        }
                    } else {
                        val single = json.optString("url").takeIf { it.startsWith("http") }
                        if (!single.isNullOrBlank()) {
                            muxedUrl = single
                            audioUrl = single
                        }
                    }

                    val finalAudio = audioUrl ?: muxedUrl ?: return@runCatching null
                    if (videoOnlyUrl.isNullOrBlank() && muxedUrl.isNullOrBlank()) return@runCatching null

                    val ua = headersObj?.optString("User-Agent")?.takeIf { it.isNotBlank() }
                        ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    val cookie = headersObj?.optString("Cookie")?.takeIf { it.isNotBlank() }
                    val label = if (chosenHeight >= 720) "${chosenHeight}p HD" else if (chosenHeight > 0) "${chosenHeight}p Video" else "HD Video"

                    ResolvedStreams(
                        audioUrl = finalAudio,
                        videoUrl = muxedUrl,
                        videoOnlyUrl = videoOnlyUrl,
                        userAgent = ua,
                        cookie = cookie,
                        codecLabel = label
                    )
                }.getOrNull()
            }
            if (resolved != null && resolved.hasVideoClip) return@withContext resolved
        }
        null
    }

    private fun verifyMediaStreamDeep(
        url: String,
        userAgent: String,
        cookie: String? = null,
        depth: Int = 0,
        strictAudioOnly: Boolean = false
    ): Boolean {
        if (depth > 2 || isAdStreamUrl(url)) return false
        return runCatching {
            if (url.contains(".m3u8", true) || url.contains("manifest/hls", true)) {
                val rb = Request.Builder().url(url).header("User-Agent", userAgent)
                if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
                val text = probeClient.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return false
                    resp.body?.string().orEmpty()
                }
                val firstSubUrl = extractFirstHlsTarget(text, strictAudioOnly) ?: return false
                return verifyMediaStreamDeep(firstSubUrl, userAgent, cookie, depth + 1, strictAudioOnly)
            }
            val probeUrl = if (url.contains("googlevideo.com") && !url.contains("range=")) {
                val sep = if (url.contains("?")) "&" else "?"
                "${url}${sep}range=0-2047"
            } else url
            val rb = Request.Builder().url(probeUrl).header("User-Agent", userAgent)
            if (!probeUrl.contains("range=")) rb.header("Range", "bytes=0-2047")
            if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
            probeClient.newCall(rb.build()).execute().use { resp ->
                if (resp.code !in listOf(200, 206)) return false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("yt-ump")) return false
                if (strictAudioOnly && ct.startsWith("video/")) return false
                val buf = ByteArray(256)
                (resp.body?.byteStream()?.read(buf) ?: 0) > 32
            }
        }.getOrDefault(false)
    }

    private fun extractFirstHlsTarget(manifest: String, strictAudioOnly: Boolean = false): String? {
        val mediaAudio = Regex("TYPE=AUDIO.*?URI=\"(https?://[^\"]+)\"").find(manifest)?.groupValues?.get(1)
        if (!mediaAudio.isNullOrBlank()) return mediaAudio
        if (strictAudioOnly && (manifest.contains("#EXT-X-STREAM-INF") || manifest.contains("#EXT-X-MEDIA"))) return null
        return manifest.lines().map { it.trim() }.firstOrNull { it.startsWith("http") }
    }

    private fun youtubeStrategies(videoId: String, quality: AudioQuality, strictAudioOnly: Boolean = false): List<suspend () -> ResolvedStreams?> = listOf(
        { fetchInnerTubeClient(videoId, "ANDROID_VR", quality, preferHls = false, strictAudioOnly = strictAudioOnly) },
        { fetchInnerTubeClient(videoId, "IOS", quality, preferHls = true, strictAudioOnly = strictAudioOnly) },
        { fetchInnerTubeClient(videoId, "TV_SIMPLY", quality, preferHls = false, strictAudioOnly = strictAudioOnly) },
        { fetchInnerTubeClient(videoId, "ANDROID_VR_LEGACY", quality, preferHls = false, strictAudioOnly = strictAudioOnly) },
        { fetchYtDlpDirectStream(videoId, quality) },
        { fetchCobaltAudio(videoId, quality) },
        { fetchPipedStream(videoId, quality, strictAudioOnly = strictAudioOnly) },
        { fetchInvidiousProxiedStream(videoId, strictAudioOnly = strictAudioOnly) }
    )

    private suspend fun resolveYouTubeNonWrapping(
        videoId: String,
        quality: AudioQuality,
        startAttempt: Int,
        strictAudioOnly: Boolean = false
    ): ResolvedStreams? {
        // Fast Path: User-configured InnerTube Turbo Clients (Android VR, visionOS, TVHTML5, WEB_REMIX, WEB_CREATOR)
        // Always pass needVideo = false for audio-only streaming so direct unthrottled audio wins in ~0.3-0.7s!
        var turboAttempted = false
        if (startAttempt <= 1) {
            turboAttempted = true
            val turboStream = runCatching {
                InnerTubeTurboStreamEngine.resolveTrackFast(
                    context = context,
                    videoId = videoId,
                    preferredKbps = quality.kbps.coerceIn(48, 320),
                    needVideo = false,
                    forceRefresh = startAttempt > 0,
                    forDownload = strictAudioOnly
                )
            }.getOrNull()

            if (turboStream != null && !isAdStreamUrl(turboStream.audioUrl)) {
                return ResolvedStreams(
                    audioUrl = turboStream.audioUrl,
                    videoUrl = if (strictAudioOnly) null else turboStream.videoUrl,
                    userAgent = turboStream.sourceClient.userAgent,
                    codecLabel = turboStream.codecLabel
                )
            }
        }

        // Skip duplicate 7.2s legacy InnerTube race if InnerTubeTurboStreamEngine already raced all clients!
        if (startAttempt == 0 && !turboAttempted) {
            val preferHighOpus = quality == AudioQuality.VERY_HIGH ||
                quality == AudioQuality.LOSSLESS ||
                quality == AudioQuality.HIGH
            val winner = CompletableDeferred<ResolvedStreams?>()
            val finished = AtomicBoolean(false)
            val remaining = AtomicInteger(3)
            val opusCapableRemaining = AtomicInteger(2) // ANDROID_VR + TV_SIMPLY
            val aacFallback = AtomicReference<ResolvedStreams?>(null)
            val fallbackGraceStarted = AtomicBoolean(false)

            fun isPreferredHighBitrate(res: ResolvedStreams): Boolean =
                res.codecLabel.contains("Opus", ignoreCase = true) ||
                    (Regex("(\\d+)kbps").find(res.codecLabel)?.groupValues?.get(1)?.toIntOrNull() ?: 0) >= 136

            fun launchRacer(clientType: String, preferHls: Boolean, opusCapable: Boolean) {
                raceScope.launch {
                    val res = runCatching {
                        fetchInnerTubeClient(
                            videoId = videoId,
                            clientType = clientType,
                            quality = quality,
                            preferHls = preferHls,
                            strictAudioOnly = strictAudioOnly,
                            abortFlag = finished
                        )
                    }.getOrNull()

                    val opusLeft = if (opusCapable) opusCapableRemaining.decrementAndGet() else opusCapableRemaining.get()

                    if (res != null) {
                        val acceptImmediately = !preferHighOpus || isPreferredHighBitrate(res) || opusLeft <= 0
                        if (acceptImmediately) {
                            if (finished.compareAndSet(false, true)) {
                                winner.complete(res)
                            }
                        } else {
                            // Hold lower-bitrate AAC/HLS briefly (~950ms) so ANDROID_VR/TV_SIMPLY can return ~145-160kbps Opus
                            aacFallback.compareAndSet(null, res)
                            if (fallbackGraceStarted.compareAndSet(false, true)) {
                                raceScope.launch {
                                    delay(950L)
                                    val fb = aacFallback.get()
                                    if (fb != null && finished.compareAndSet(false, true)) {
                                        winner.complete(fb)
                                    }
                                }
                            }
                        }
                    } else if (opusCapable && opusLeft <= 0) {
                        val fb = aacFallback.get()
                        if (fb != null && finished.compareAndSet(false, true)) {
                            winner.complete(fb)
                        }
                    }

                    if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                        val fb = aacFallback.get()
                        finished.set(true)
                        winner.complete(fb)
                    }
                }
            }

            launchRacer("ANDROID_VR", preferHls = false, opusCapable = true)
            launchRacer("TV_SIMPLY", preferHls = false, opusCapable = true)
            launchRacer("IOS", preferHls = !preferHighOpus, opusCapable = false)

            val fastWinner = withTimeoutOrNull(7_200L) { winner.await() }
            if (fastWinner != null) {
                finished.set(true)
                return fastWinner
            }
            finished.set(true)
            aacFallback.get()?.let { return it }
        }

        // Ultra-Fast Parallel Proxy Race (3 Piped + 2 Invidious + 2 Cobalt servers simultaneously, 3.5s cap!)
        val parallelProxyHit = runCatching {
            raceParallelFallbackServers(videoId, quality, strictAudioOnly)
        }.getOrNull()
        if (parallelProxyHit != null) return parallelProxyHit

        // Heavy 9s yt-dlp extraction: only run for downloads or explicit retry attempts (never stall initial foreground tap!)
        if (strictAudioOnly || startAttempt >= 1) {
            val ytDlpRes = runCatching { fetchYtDlpDirectStream(videoId, quality) }.getOrNull()
            if (ytDlpRes != null) return ytDlpRes
        }

        // Only run sequential fallback strategies if InnerTubeTurboStreamEngine wasn't used
        if (!turboAttempted) {
            val strategies = youtubeStrategies(videoId, quality, strictAudioOnly)
            val fallbackStart = if (startAttempt == 0) 3 else startAttempt
            for (i in fallbackStart until strategies.size) {
                val res = runCatching { strategies[i]() }.getOrNull()
                if (res != null) return res
            }
        }
        return null
    }

    private suspend fun fetchYtDlpDirectStream(videoId: String, quality: AudioQuality): ResolvedStreams? = withContext(Dispatchers.IO) {
        runCatching { downloadEngine.prewarmYtDlp() }
        val fmt = when (quality) {
            AudioQuality.LOW -> "bestaudio[abr<=64]/bestaudio/best"
            AudioQuality.NORMAL -> "bestaudio[abr<=105]/bestaudio/best"
            AudioQuality.HIGH -> "bestaudio[acodec^=opus][abr<=165]/bestaudio[abr<=165]/bestaudio/best"
            AudioQuality.VERY_HIGH, AudioQuality.LOSSLESS -> "bestaudio[acodec^=opus]/bestaudio/best"
        }
        val pkgCandidates = listOf(
            "com.yausername.youtubedl_android",
            "io.github.junkfood02.youtubedl_android"
        )
        for (pkg in pkgCandidates) {
            val resolved = withTimeoutOrNull(9_000L) {
                runCatching {
                    val ytdlClass = Class.forName("$pkg.YoutubeDL")
                    val reqClass = Class.forName("$pkg.YoutubeDLRequest")
                    val ytdl = ytdlClass.getMethod("getInstance").invoke(null) ?: return@runCatching null
                    val req = reqClass.getConstructor(String::class.java)
                        .newInstance("https://www.youtube.com/watch?v=$videoId")
                    val addOpt2 = reqClass.getMethod("addOption", String::class.java, String::class.java)
                    val addOpt1 = reqClass.getMethod("addOption", String::class.java)
                    addOpt2.invoke(req, "-f", fmt)
                    addOpt1.invoke(req, "--no-playlist")
                    addOpt1.invoke(req, "--no-warnings")
                    addOpt1.invoke(req, "-J")

                    val resp = ytdlClass.getMethod("execute", reqClass).invoke(ytdl, req) ?: return@runCatching null
                    val rawOut = (resp.javaClass.getMethod("getOut").invoke(resp) as? String)?.trim().orEmpty()
                    if (!rawOut.startsWith("{")) return@runCatching null

                    val json = JSONObject(rawOut)
                    val directUrl = json.optString("url").takeIf { it.startsWith("http") }
                        ?: json.optJSONArray("requested_formats")?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
                        ?: return@runCatching null

                    val headersObj = json.optJSONObject("http_headers")
                        ?: json.optJSONArray("requested_formats")?.optJSONObject(0)?.optJSONObject("http_headers")
                    val ua = headersObj?.optString("User-Agent")?.takeIf { it.isNotBlank() }
                        ?: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    val cookie = headersObj?.optString("Cookie")?.takeIf { it.isNotBlank() }
                    val abr = json.optDouble("abr", 0.0).toInt().takeIf { it > 0 } ?: quality.kbps.coerceAtMost(160)
                    val acodec = json.optString("acodec").lowercase()
                    val fmtLabel = when {
                        acodec.contains("opus") -> "${abr}kbps Opus"
                        acodec.contains("mp4a") || acodec.contains("aac") -> "${abr}kbps AAC"
                        else -> "${abr}kbps Audio"
                    }

                    ResolvedStreams(
                        audioUrl = directUrl,
                        userAgent = ua,
                        cookie = cookie,
                        codecLabel = fmtLabel
                    )
                }.getOrNull()
            }
            if (resolved != null) return@withContext resolved
        }
        null
    }

    private fun fetchInnerTubeClient(
        videoId: String,
        clientType: String,
        quality: AudioQuality,
        preferHls: Boolean,
        strictAudioOnly: Boolean = false,
        abortFlag: AtomicBoolean? = null,
        maxVideoHeight: Int = 1080,
        verifyVideo: Boolean = false
    ): ResolvedStreams? {
        if (abortFlag?.get() == true) return null
        val (clientObj, ua, idHeader, verHeader) = when (clientType) {
            "ANDROID_VR" -> Quad(
                JSONObject().apply {
                    put("clientName", "ANDROID_VR"); put("clientVersion", "1.65.10")
                    put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
                    put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
                },
                "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                "28", "1.65.10"
            )
            "IOS" -> Quad(
                JSONObject().apply {
                    put("clientName", "IOS"); put("clientVersion", "20.14.2")
                    put("deviceMake", "Apple"); put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone"); put("osVersion", "18.4.0.22E240"); put("hl", "he"); put("gl", "IL")
                },
                "com.google.ios.youtube/20.14.2 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
                "5", "20.14.2"
            )
            "TV_SIMPLY" -> Quad(
                JSONObject().apply {
                    put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"); put("clientVersion", "2.0")
                    put("hl", "he"); put("gl", "IL")
                },
                "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                "85", "2.0"
            )
            else -> Quad(
                JSONObject().apply {
                    put("clientName", "ANDROID_VR"); put("clientVersion", "1.62.27")
                    put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
                    put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
                },
                "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                "28", "1.62.27"
            )
        }
        val bodyJson = JSONObject().apply {
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true)
            put("context", JSONObject().apply { put("client", clientObj) })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", idHeader)
            .header("X-YouTube-Client-Version", verHeader)
            .build()

        return fastProxyClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful || abortFlag?.get() == true) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
            val sd = root.optJSONObject("streamingData") ?: return null
            val hls = sd.optString("hlsManifestUrl").takeIf { it.startsWith("http") }

            val audioCandidates = mutableListOf<AudioCandidate>()
            val videoCandidates = mutableListOf<Pair<Int, String>>()
            var muxedVideoUrl: String? = null

            sd.optJSONArray("formats")?.let { formats ->
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val u = f.optString("url")
                    if (u.startsWith("http")) muxedVideoUrl = u
                }
            }
            sd.optJSONArray("adaptiveFormats")?.let { adaptive ->
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val mime = f.optString("mimeType").lowercase()
                    val u = f.optString("url")
                    if (!u.startsWith("http") || isAdStreamUrl(u)) continue
                    if (mime.startsWith("audio/")) {
                        val rawBitrate = f.optInt("averageBitrate", 0).takeIf { it > 0 } ?: f.optInt("bitrate", 128000)
                        val kbps = (rawBitrate / 1000).coerceAtLeast(16)
                        val isOpus = mime.contains("opus") || mime.contains("webm")
                        val isAac = mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac")
                        audioCandidates.add(AudioCandidate(kbps = kbps, isOpus = isOpus, isAac = isAac, url = u))
                    } else if (mime.startsWith("video/mp4")) {
                        val h = f.optInt("height", 360)
                        val fps = f.optInt("fps", 30)
                        // Strongly prefer hardware-decoded H.264 (avc1) at <=30fps over 60fps / software AV1/VP9!
                        val isAvc1 = mime.contains("avc1")
                        val isHeavyAv1 = mime.contains("av01")
                        if (h in 360..maxVideoHeight && !isHeavyAv1) {
                            val codecBonus = if (isAvc1) 20000 else 0
                            val fpsBonus = if (fps <= 35) 5000 else 0
                            val rankHeight = codecBonus + fpsBonus + h
                            videoCandidates.add(rankHeight to u)
                        }
                    }
                }
            }

            val preferCleanAudio = AiSoundLabStore.ensureLoaded(context).cleanestAudioStreamPriority
            val preferHighOpus = quality == AudioQuality.VERY_HIGH ||
                quality == AudioQuality.LOSSLESS ||
                quality == AudioQuality.HIGH
            val rankedAudios = rankAudioCandidates(audioCandidates, quality)
            val preferredAudio = rankedAudios.firstOrNull()?.url
            val altAudios = rankedAudios.drop(1).map { it.url }.take(2)
            val candidateList = when {
                strictAudioOnly -> if (preferHls && !preferCleanAudio && !preferHighOpus) (listOfNotNull(hls, preferredAudio) + altAudios).distinct()
                else (listOfNotNull(preferredAudio) + altAudios + listOfNotNull(hls)).distinct()
                preferCleanAudio || preferHighOpus -> (listOfNotNull(preferredAudio) + altAudios.take(2) + listOfNotNull(hls, muxedVideoUrl)).distinct()
                preferHls -> (listOfNotNull(hls, preferredAudio) + altAudios.take(1) + listOfNotNull(muxedVideoUrl)).distinct()
                else -> (listOfNotNull(preferredAudio) + altAudios.take(1) + listOfNotNull(hls, muxedVideoUrl)).distinct()
            }

            val verifiedAudio = candidateList.firstOrNull {
                if (abortFlag?.get() == true) return null
                verifyMediaStreamDeep(it, ua, strictAudioOnly = strictAudioOnly)
            } ?: return null

            val bestVideoPair: Pair<Int, String>?
            val finalVideoUrl: String?
            if (strictAudioOnly) {
                bestVideoPair = null
                finalVideoUrl = null
            } else if (verifyVideo) {
                // For IOS / HLS clients, prefer verified ABR HLS (.m3u8) FIRST (zero YouTube throttle + adaptive 4G+ smoothness!)
                val verifiedHls = if (preferHls && !hls.isNullOrBlank() && verifyMediaStreamDeep(hls, ua, strictAudioOnly = false)) hls else null
                if (verifiedHls != null) {
                    bestVideoPair = null
                    finalVideoUrl = verifiedHls
                } else {
                    // Fallback: probe hardware-decoded H.264 (avc1) video streams before handing to ExoPlayer
                    bestVideoPair = videoCandidates.sortedByDescending { it.first }
                        .take(3)
                        .firstOrNull { (_, vUrl) ->
                            if (abortFlag?.get() == true) return null
                            verifyMediaStreamDeep(vUrl, ua, strictAudioOnly = false)
                        }?.let { (rk, u) -> (rk % 5000) to u }
                    finalVideoUrl = if (bestVideoPair != null) {
                        hls ?: muxedVideoUrl
                    } else {
                        listOfNotNull(hls, muxedVideoUrl)
                            .distinct()
                            .firstOrNull { u ->
                                if (abortFlag?.get() == true) return null
                                verifyMediaStreamDeep(u, ua, strictAudioOnly = false)
                            }
                    }
                }
            } else {
                bestVideoPair = videoCandidates.sortedBy { it.first }.lastOrNull()?.let { (rk, u) -> (rk % 5000) to u }
                finalVideoUrl = hls ?: muxedVideoUrl
            }

            val chosenCand = audioCandidates.firstOrNull { it.url == verifiedAudio }
            val chosenKbps = chosenCand?.kbps ?: quality.kbps.coerceAtMost(160)
            ResolvedStreams(
                audioUrl = verifiedAudio,
                videoUrl = finalVideoUrl,
                videoOnlyUrl = bestVideoPair?.second,
                userAgent = ua,
                codecLabel = when {
                    verifyVideo && !strictAudioOnly && bestVideoPair != null && bestVideoPair.first >= 720 -> "${bestVideoPair.first}p HD"
                    verifiedAudio == hls -> "HLS Audio"
                    chosenCand?.isOpus == true -> "${chosenKbps}kbps Opus"
                    chosenCand?.isAac == true -> "${chosenKbps}kbps AAC"
                    else -> "${chosenKbps}kbps Audio"
                }
            )
        }
    }

    private suspend fun raceParallelFallbackServers(
        videoId: String,
        quality: AudioQuality,
        strictAudioOnly: Boolean
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        if (!VerifiedStreamingServersStore.ensureLoaded(context).enableBackupProxyMirrors) return@withContext null
        val pipedTop = healthiestServers(pipedInstances, 4)
        val invTop = healthiestServers(invidiousInstances, 3)
        val cobTop = healthiestServers(cobaltInstances, 2)
        val total = pipedTop.size + invTop.size + cobTop.size
        if (total == 0) return@withContext null

        val winner = CompletableDeferred<ResolvedStreams?>()
        val doneFlag = AtomicBoolean(false)
        val remaining = AtomicInteger(total)
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()

        fun cancelAllLosers() {
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
        }

        fun launchProbe(block: () -> ResolvedStreams?) {
            raceScope.launch {
                val res = if (!doneFlag.get()) runCatching { block() }.getOrNull() else null
                if (res != null && doneFlag.compareAndSet(false, true)) {
                    winner.complete(res)
                    cancelAllLosers()
                } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                    winner.complete(null)
                }
            }
        }

        pipedTop.forEach { base -> launchProbe { fetchSinglePipedInstance(base, videoId, quality, strictAudioOnly, raceCalls, doneFlag) } }
        invTop.forEach { base -> launchProbe { fetchSingleInvidiousInstance(base, videoId, quality, strictAudioOnly, raceCalls, doneFlag) } }
        cobTop.forEach { base -> launchProbe { fetchSingleCobaltInstance(base, videoId, quality, raceCalls, doneFlag) } }

        val best = withTimeoutOrNull(2_400L) { winner.await() }
        doneFlag.set(true)
        cancelAllLosers()
        best
    }

    private fun fetchSingleCobaltInstance(
        base: String,
        videoId: String,
        quality: AudioQuality = AudioQuality.HIGH,
        raceCalls: MutableSet<Call>? = null,
        doneFlag: AtomicBoolean? = null
    ): ResolvedStreams? {
        if (doneFlag?.get() == true) return null
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        val serverCfg = VerifiedStreamingServersStore.ensureLoaded(context)
        val want320 = serverCfg.enable320KbpsServers && serverCfg.enableCobalt320 && (quality == AudioQuality.VERY_HIGH || quality == AudioQuality.LOSSLESS || quality.kbps >= 256)
        val bitrateStr = when {
            want320 -> "320"
            quality == AudioQuality.HIGH -> "256"
            quality == AudioQuality.LOW -> "64"
            else -> "128"
        }
        val body = JSONObject().apply {
            put("url", "https://www.youtube.com/watch?v=$videoId")
            put("downloadMode", "audio")
            put("audioFormat", "mp3")
            put("audioBitrate", bitrateStr)
        }.toString()
        val t0 = System.currentTimeMillis()
        var activeCall: Call? = null
        val hit = runCatching {
            val req = Request.Builder().url("$base/").post(body.toRequestBody("application/json".toMediaType()))
                .header("Accept", "application/json").header("User-Agent", ua).build()
            val call = fastProxyClient.newCall(req)
            activeCall = call
            raceCalls?.add(call)
            if (doneFlag?.get() == true) { runCatching { call.cancel() }; return@runCatching null }
            call.execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val u = JSONObject(resp.body?.string() ?: return@use null).optString("url")
                if (u.startsWith("http") && doneFlag?.get() != true && verifyMediaStreamDeep(u, ua, strictAudioOnly = true)) {
                    ResolvedStreams(u, userAgent = ua, codecLabel = "${bitrateStr}kbps Cobalt MP3")
                } else null
            }
        }.getOrNull()
        val wasCanceled = activeCall?.isCanceled() == true || doneFlag?.get() == true
        activeCall?.let { raceCalls?.remove(it) }
        if (hit != null) markProxySuccess(base, System.currentTimeMillis() - t0)
        else if (!wasCanceled) markProxyFailure(base)
        return hit
    }

    private fun fetchSinglePipedInstance(
        base: String,
        videoId: String,
        quality: AudioQuality,
        strictAudioOnly: Boolean,
        raceCalls: MutableSet<Call>? = null,
        doneFlag: AtomicBoolean? = null
    ): ResolvedStreams? {
        if (doneFlag?.get() == true) return null
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        val t0 = System.currentTimeMillis()
        var activeCall: Call? = null
        val hit = runCatching {
            val call = fastProxyClient.newCall(Request.Builder().url("$base/streams/$videoId").header("User-Agent", ua).build())
            activeCall = call
            raceCalls?.add(call)
            if (doneFlag?.get() == true) { runCatching { call.cancel() }; return@runCatching null }
            call.execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                val audioStreams = mutableListOf<AudioCandidate>()
                json.optJSONArray("audioStreams")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val a = arr.optJSONObject(i) ?: continue
                        val u = a.optString("url")
                        val mime = a.optString("mimeType").lowercase()
                        val codec = a.optString("codec").lowercase()
                        if (u.startsWith("http") && !mime.startsWith("video/")) {
                            val kbps = (a.optInt("bitrate", 128000) / 1000).coerceAtLeast(16)
                            val isOpus = mime.contains("opus") || mime.contains("webm") || codec.contains("opus")
                            val isAac = mime.contains("mp4") || mime.contains("m4a") || codec.contains("mp4a")
                            audioStreams.add(AudioCandidate(kbps = kbps, isOpus = isOpus, isAac = isAac, url = u))
                        }
                    }
                }
                val hls = if (strictAudioOnly) null else json.optString("hls").takeIf { it.startsWith("http") }
                val rankedPiped = rankAudioCandidates(audioStreams, quality).map { it.url }
                val validAudio = (rankedPiped.take(2) + listOfNotNull(hls)).distinct()
                    .firstOrNull { doneFlag?.get() != true && verifyMediaStreamDeep(it, ua, strictAudioOnly = strictAudioOnly) } ?: return@use null
                var muxedVideo: String? = hls; var videoOnly: String? = null
                if (!strictAudioOnly) {
                    json.optJSONArray("videoStreams")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val v = arr.optJSONObject(i) ?: continue
                            val u = v.optString("url")
                            if (!u.startsWith("http")) continue
                            if (!v.optBoolean("videoOnly", true)) { muxedVideo = u; break } else if (videoOnly == null) videoOnly = u
                        }
                    }
                }
                val pickedPiped = audioStreams.firstOrNull { it.url == validAudio }
                val pipedLabel = when {
                    pickedPiped?.isOpus == true -> "${pickedPiped.kbps}kbps Piped Opus"
                    pickedPiped?.isAac == true -> "${pickedPiped.kbps}kbps Piped AAC"
                    else -> "Piped Audio"
                }
                ResolvedStreams(validAudio, if (strictAudioOnly) null else muxedVideo, videoOnly, ua, codecLabel = pipedLabel)
            }
        }.getOrNull()
        val wasCanceled = activeCall?.isCanceled() == true || doneFlag?.get() == true
        activeCall?.let { raceCalls?.remove(it) }
        if (hit != null) markProxySuccess(base, System.currentTimeMillis() - t0)
        else if (!wasCanceled) markProxyFailure(base)
        return hit
    }

    private fun fetchSingleInvidiousInstance(
        base: String,
        videoId: String,
        quality: AudioQuality,
        strictAudioOnly: Boolean,
        raceCalls: MutableSet<Call>? = null,
        doneFlag: AtomicBoolean? = null
    ): ResolvedStreams? {
        if (doneFlag?.get() == true) return null
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        val t0 = System.currentTimeMillis()
        var activeCall: Call? = null
        // 1. Official Invidious JSON API (/api/v1/videos/{id}) for direct highest-quality Opus/M4A
        val apiHit = runCatching {
            val req = Request.Builder()
                .url("$base/api/v1/videos/$videoId?fields=adaptiveFormats,formatStreams")
                .header("User-Agent", ua)
                .build()
            val call = fastProxyClient.newCall(req)
            activeCall = call
            raceCalls?.add(call)
            if (doneFlag?.get() == true) { runCatching { call.cancel() }; return@runCatching null }
            call.execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                val audioCandidates = mutableListOf<AudioCandidate>()
                json.optJSONArray("adaptiveFormats")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val type = f.optString("type").lowercase()
                        val rawUrl = f.optString("url").trim()
                        val url = when {
                            rawUrl.startsWith("http") -> rawUrl
                            rawUrl.startsWith("/") -> "$base$rawUrl"
                            else -> ""
                        }
                        if (url.startsWith("http") && type.startsWith("audio/")) {
                            val kbps = (f.optString("bitrate").toIntOrNull()?.div(1000) ?: 128).coerceAtLeast(16)
                            val isOpus = type.contains("opus") || type.contains("webm")
                            val isAac = type.contains("mp4") || type.contains("m4a") || type.contains("mp4a")
                            audioCandidates.add(AudioCandidate(kbps = kbps, isOpus = isOpus, isAac = isAac, url = url))
                        }
                    }
                }
                val ranked = rankAudioCandidates(audioCandidates, quality)
                val valid = ranked.take(2).firstOrNull { cand ->
                    doneFlag?.get() != true && verifyMediaStreamDeep(cand.url, ua, strictAudioOnly = strictAudioOnly)
                } ?: return@use null
                val lbl = when {
                    valid.isOpus -> "${valid.kbps}kbps Invidious Opus"
                    valid.isAac -> "${valid.kbps}kbps Invidious AAC"
                    else -> "Invidious Audio"
                }
                ResolvedStreams(valid.url, userAgent = ua, codecLabel = lbl)
            }
        }.getOrNull()
        val wasCanceled = activeCall?.isCanceled() == true || doneFlag?.get() == true
        activeCall?.let { raceCalls?.remove(it) }
        if (apiHit != null) {
            markProxySuccess(base, System.currentTimeMillis() - t0)
            return apiHit
        }
        if (wasCanceled) return null

        // 2. Fallback: Invidious local proxy endpoint (/latest_version?local=true)
        val audioProxy = "$base/latest_version?id=$videoId&itag=140&local=true"
        val videoProxy = "$base/latest_version?id=$videoId&itag=18&local=true"
        if (verifyMediaStreamDeep(audioProxy, ua, strictAudioOnly = strictAudioOnly)) {
            markProxySuccess(base, System.currentTimeMillis() - t0)
            return ResolvedStreams(audioProxy, if (strictAudioOnly) null else videoProxy, userAgent = ua, codecLabel = "Invidious AAC")
        }
        if (!strictAudioOnly && verifyMediaStreamDeep(videoProxy, ua)) {
            markProxySuccess(base, System.currentTimeMillis() - t0)
            return ResolvedStreams(videoProxy, videoProxy, userAgent = ua, codecLabel = "Invidious MP4")
        }
        markProxyFailure(base)
        return null
    }

    /**
     * Cross-Catalog Official Open-Music Backup Resolver (Audius Open Audio Protocol + Internet Archive Audio):
     * Only invoked when ALL YouTube InnerTube clients, ALL Piped/Invidious/Cobalt mirrors, AND yt-dlp fail.
     * Enforces strict normalized title + artist token matching so it NEVER plays an unrelated song!
     */
    private fun isAllowed320StreamHost(rawUrl: String): Boolean {
        if (!isSafePublicHttpsHost(rawUrl, maxUrlLength = 1200)) return false
        val host = rawUrl.trim().removePrefix("https://").substringBefore("/").substringBefore(":").lowercase()
        return host == "aac.saavncdn.com" ||
            host.endsWith(".saavncdn.com") ||
            host.endsWith(".jiosaavn.com") ||
            host == "api.audius.co" ||
            host.endsWith(".audius.co") ||
            host == "archive.org" ||
            host.endsWith(".archive.org")
    }

    private fun decryptJioSaavnMediaUrl320(encryptedBase64: String): String? {
        if (encryptedBase64.isBlank()) return null
        return runCatching {
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            val keySpec = SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val decoded = Base64.decode(encryptedBase64.trim(), Base64.DEFAULT)
            val rawUrl = String(cipher.doFinal(decoded), Charsets.UTF_8).trim()
                .replaceFirst("http://", "https://")
            val upgraded = rawUrl
                .replace("_96.mp4", "_320.mp4")
                .replace("_160.mp4", "_320.mp4")
                .replace("_48.mp4", "_320.mp4")
            if (isAllowed320StreamHost(upgraded)) upgraded else null
        }.getOrNull()
    }

    private fun parseDurationSecondsFlexible(raw: String?): Long {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return 0L
        s.toDoubleOrNull()?.let { if (it > 0.0) return it.toLong() }
        val parts = s.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }

    private fun isStrict320SongMatch(
        track: Track,
        titleTokens: List<String>,
        artistTokens: List<String>,
        candTitle: String,
        candArtist: String,
        candDurationSec: Long = 0L,
        requireDuration: Boolean = false
    ): Boolean {
        if (titleTokens.isEmpty()) return false
        val origLow = track.title.lowercase()
        val ct = candTitle.lowercase()
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#039;", "'")
        val ca = candArtist.lowercase()
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#039;", "'")
        val combined = "$ct $ca"

        // Block mismatched covers/remixes/karaoke/slowed AND audiobooks/podcasts/lectures/compilations!
        val variantBlock = listOf(
            "remix", "cover", "karaoke", "slowed", "sped up", "speed up", "lofi", "lo-fi", "8d",
            "instrumental", "unplugged", "live", "mashup", "tribute", "parody",
            "audiobook", "chapter", "fanfic", "podcast", "lecture", "interview", "speech",
            "reading", "story", "radio show", "episode", "full album", "compilation", "mixtape", "megamix"
        )
        if (variantBlock.any { w -> combined.contains(w) && !origLow.contains(w) }) return false

        // Whole-word token matching (never allow substring false matches like "teeth" inside "seventeenth"!)
        val candTitleTokens = tokenizeMatchText(ct).toSet()
        val candArtistTokens = tokenizeMatchText(ca).toSet()
        if (candTitleTokens.isEmpty()) return false

        val titleHits = titleTokens.count { tok -> tok in candTitleTokens }
        val titleOk = if (titleTokens.size <= 3) titleHits == titleTokens.size
        else (titleHits.toFloat() / titleTokens.size.toFloat()) >= 0.85f
        if (!titleOk) return false

        // Reject wildly unrelated long titles (e.g. audiobook chapter titles that happen to contain a 1-word song title)
        if (candTitleTokens.size > titleTokens.size + 4) return false

        val genericArtist = artistTokens.isEmpty() || track.artist.equals("YouTube", true) || track.artist == "אמן"
        if (!genericArtist) {
            val artistPool = if (candArtistTokens.isNotEmpty()) candArtistTokens else candTitleTokens
            val artistHits = artistTokens.count { tok -> tok in artistPool }
            val artistOk = if (artistTokens.size <= 2) artistHits == artistTokens.size
            else (artistHits.toFloat() / artistTokens.size.toFloat()) >= 0.75f
            if (!artistOk) return false
        }

        // Reject obvious audiobooks / multi-track mixes when playing a normal song
        val trackDurSec = track.durationMs / 1000L
        if (!track.isPodcastOrAudiobook && candDurationSec > 900L && (trackDurSec <= 0L || trackDurSec < 600L)) {
            return false
        }
        val maxToleranceSec = VerifiedStreamingServersStore.ensureLoaded(context).durationTolerance320Sec.coerceIn(10, 45).toLong()
        if (trackDurSec > 20L) {
            if (candDurationSec > 15L) {
                val diffSec = abs(trackDurSec - candDurationSec)
                if (diffSec > maxToleranceSec) return false
            } else if (requireDuration) {
                return false
            }
        }
        return true
    }

    private fun extractStreamUrlFromHiFiResponse(rawBody: String): Pair<String?, Boolean> {
        val trimmed = rawBody.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null to false
        val rootObj = runCatching {
            if (trimmed.startsWith("[")) JSONArray(trimmed).optJSONObject(0) else JSONObject(trimmed)
        }.getOrNull() ?: return null to false
        val dataObj = rootObj.optJSONObject("data") ?: rootObj

        val bitDepth = dataObj.optInt("bitDepth", rootObj.optInt("bitDepth", 16))
        val qualityStr = dataObj.optString("audioQuality", rootObj.optString("audioQuality", "")).uppercase()
        val isHiRes = bitDepth >= 24 || qualityStr.contains("HI_RES")

        // Direct URL fields supported across HiFi-API / Monochrome versions
        val directCandidates = listOf(
            dataObj.optString("OriginalTrackUrl"),
            rootObj.optString("OriginalTrackUrl"),
            dataObj.optString("streamUrl"),
            dataObj.optString("url"),
            rootObj.optString("url"),
            dataObj.optJSONArray("urls")?.optString(0).orEmpty()
        )
        for (cand in directCandidates) {
            val clean = cand.trim()
            if (clean.startsWith("https://") && !clean.contains(" ", true)) {
                return clean to isHiRes
            }
        }

        // Base64-encoded Tidal manifest (JSON {urls:[...]} OR MPEG-DASH XML <BaseURL>...</BaseURL>)
        val manifestB64 = dataObj.optString("manifest").ifBlank { rootObj.optString("manifest") }.trim()
        if (manifestB64.length >= 16) {
            val decoded = runCatching {
                String(Base64.decode(manifestB64, Base64.DEFAULT), Charsets.UTF_8).trim()
            }.getOrNull().orEmpty()
            if (decoded.startsWith("{")) {
                val mObj = runCatching { JSONObject(decoded) }.getOrNull()
                val mime = mObj?.optString("mimeType").orEmpty().lowercase()
                val firstUrl = mObj?.optJSONArray("urls")?.optString(0)?.trim().orEmpty()
                if (firstUrl.startsWith("https://") && (!mime.contains("video"))) {
                    return firstUrl to (isHiRes || mime.contains("flac"))
                }
            } else if (decoded.contains("<BaseURL>", ignoreCase = true)) {
                val baseUrl = Regex("<BaseURL>\\s*(https://[^<\\s]+)\\s*</BaseURL>", RegexOption.IGNORE_CASE)
                    .find(decoded)?.groupValues?.get(1)
                    ?.replace("&amp;", "&")
                    ?.trim()
                if (!baseUrl.isNullOrBlank() && baseUrl.startsWith("https://")) {
                    return baseUrl to isHiRes
                }
            }
        }
        return null to false
    }

    private fun probeHiFiApiLosslessInstance(
        base: String,
        track: Track,
        encQ: String,
        titleTokens: List<String>,
        artistTokens: List<String>,
        wantHiRes: Boolean,
        raceCalls: MutableSet<Call>,
        doneFlag: AtomicBoolean
    ): ResolvedStreams? {
        if (doneFlag.get() || !isSafePublicHttpsHost(base)) return null
        val ua = "OmniBeat/12.6 (Android)"
        val t0 = System.currentTimeMillis()
        var activeCall: Call? = null
        val hit = runCatching {
            val searchReq = Request.Builder()
                .url("$base/search/?s=$encQ")
                .header("User-Agent", ua)
                .header("Accept", "application/json")
                .build()
            val sCall = fastProxyClient.newCall(searchReq)
            activeCall = sCall
            raceCalls.add(sCall)
            if (doneFlag.get()) { runCatching { sCall.cancel() }; return@runCatching null }

            val matchedTrackId = sCall.execute().use { resp ->
                if (!resp.isSuccessful || doneFlag.get()) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html")) return@use null
                val body = resp.body?.string()?.trim().orEmpty()
                if (!body.startsWith("{") && !body.startsWith("[")) return@use null
                val items = when {
                    body.startsWith("[") -> JSONArray(body)
                    else -> {
                        val root = JSONObject(body)
                        val data = root.optJSONObject("data")
                        data?.optJSONArray("items")
                            ?: data?.optJSONObject("tracks")?.optJSONArray("items")
                            ?: root.optJSONArray("items")
                            ?: root.optJSONObject("tracks")?.optJSONArray("items")
                            ?: return@use null
                    }
                }
                var bestId: String? = null
                for (i in 0 until items.length().coerceAtMost(8)) {
                    val item = items.optJSONObject(i) ?: continue
                    val idStr = item.optString("id").trim()
                    if (idStr.isBlank()) continue
                    val cTitle = item.optString("title").trim()
                    val cArtist = item.optJSONObject("artist")?.optString("name").orEmpty().ifBlank {
                        item.optJSONArray("artists")?.optJSONObject(0)?.optString("name").orEmpty()
                    }.trim()
                    val cDurSec = item.optLong("duration", 0L)
                    if (isStrict320SongMatch(track, titleTokens, artistTokens, cTitle, cArtist, cDurSec)) {
                        bestId = idStr
                        break
                    }
                }
                bestId
            }
            raceCalls.remove(sCall)
            activeCall = null
            if (matchedTrackId.isNullOrBlank() || doneFlag.get()) return@runCatching null

            val qualitiesToTry = if (wantHiRes) listOf("HI_RES_LOSSLESS", "LOSSLESS") else listOf("LOSSLESS")
            for (qParam in qualitiesToTry) {
                if (doneFlag.get()) return@runCatching null
                val trReq = Request.Builder()
                    .url("$base/track/?id=$matchedTrackId&quality=$qParam")
                    .header("User-Agent", ua)
                    .header("Accept", "application/json")
                    .build()
                val tCall = fastProxyClient.newCall(trReq)
                activeCall = tCall
                raceCalls.add(tCall)
                val resolvedPair = tCall.execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (ct.contains("text/html")) return@use null
                    val body = resp.body?.string().orEmpty()
                    extractStreamUrlFromHiFiResponse(body)
                }
                raceCalls.remove(tCall)
                activeCall = null
                val streamUrl = resolvedPair?.first
                val isHiRes = resolvedPair?.second == true || qParam == "HI_RES_LOSSLESS"
                if (!streamUrl.isNullOrBlank() && !doneFlag.get() && verifyMediaStreamDeep(streamUrl, ua, strictAudioOnly = true)) {
                    return@runCatching ResolvedStreams(
                        audioUrl = streamUrl,
                        isLossless = true,
                        userAgent = ua,
                        codecLabel = if (isHiRes && wantHiRes) "FLAC 24-bit Hi-Res" else "FLAC Lossless"
                    )
                }
            }
            null
        }.getOrNull()
        val wasCanceled = activeCall?.isCanceled() == true || doneFlag.get()
        activeCall?.let { raceCalls.remove(it) }
        if (hit != null) markProxySuccess(base, System.currentTimeMillis() - t0)
        else if (!wasCanceled) markProxyFailure(base)
        return hit
    }

    private fun probeQobuzProxyLosslessInstance(
        base: String,
        track: Track,
        encQ: String,
        titleTokens: List<String>,
        artistTokens: List<String>,
        wantHiRes: Boolean,
        raceCalls: MutableSet<Call>,
        doneFlag: AtomicBoolean
    ): ResolvedStreams? {
        if (doneFlag.get() || !isSafePublicHttpsHost(base)) return null
        val ua = "OmniBeat/12.6 (Android)"
        val t0 = System.currentTimeMillis()
        var activeCall: Call? = null
        val hit = runCatching {
            val searchUrl = if (base.contains("dab.", ignoreCase = true)) {
                "$base/api/search?q=$encQ&type=track"
            } else {
                "$base/api/get-music?q=$encQ&offset=0"
            }
            val sCall = fastProxyClient.newCall(
                Request.Builder().url(searchUrl).header("User-Agent", ua).header("Accept", "application/json").build()
            )
            activeCall = sCall
            raceCalls.add(sCall)
            if (doneFlag.get()) { runCatching { sCall.cancel() }; return@runCatching null }

            val matchedTrackId = sCall.execute().use { resp ->
                if (!resp.isSuccessful || doneFlag.get()) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html")) return@use null
                val body = resp.body?.string()?.trim().orEmpty()
                if (!body.startsWith("{")) return@use null
                val root = JSONObject(body)
                val data = root.optJSONObject("data") ?: root
                val items = data.optJSONObject("tracks")?.optJSONArray("items")
                    ?: data.optJSONArray("tracks")
                    ?: data.optJSONArray("items")
                    ?: return@use null
                var bestId: String? = null
                for (i in 0 until items.length().coerceAtMost(8)) {
                    val item = items.optJSONObject(i) ?: continue
                    val idStr = item.optString("id").trim()
                    if (idStr.isBlank()) continue
                    val cTitle = item.optString("title").trim()
                    val cArtist = item.optJSONObject("performer")?.optString("name").orEmpty()
                        .ifBlank { item.optString("artist") }
                        .ifBlank { item.optJSONObject("artist")?.optString("name").orEmpty() }
                        .trim()
                    val cDurSec = item.optLong("duration", 0L)
                    if (isStrict320SongMatch(track, titleTokens, artistTokens, cTitle, cArtist, cDurSec)) {
                        bestId = idStr
                        break
                    }
                }
                bestId
            }
            raceCalls.remove(sCall)
            activeCall = null
            if (matchedTrackId.isNullOrBlank() || doneFlag.get()) return@runCatching null

            val qCode = if (wantHiRes) "27" else "6"
            val dlUrl = if (base.contains("dab.", ignoreCase = true)) {
                "$base/api/stream?trackId=$matchedTrackId&quality=$qCode"
            } else {
                "$base/api/download-music?track_id=$matchedTrackId&quality=$qCode"
            }
            val dCall = fastProxyClient.newCall(
                Request.Builder().url(dlUrl).header("User-Agent", ua).header("Accept", "application/json").build()
            )
            activeCall = dCall
            raceCalls.add(dCall)
            val streamUrl = dCall.execute().use { resp ->
                if (!resp.isSuccessful || doneFlag.get()) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html")) return@use null
                val body = resp.body?.string()?.trim().orEmpty()
                if (!body.startsWith("{")) return@use null
                val root = JSONObject(body)
                val data = root.optJSONObject("data") ?: root
                data.optString("url").ifBlank { root.optString("url") }.trim()
            }
            raceCalls.remove(dCall)
            activeCall = null
            if (!streamUrl.isNullOrBlank() && streamUrl.startsWith("https://") && !doneFlag.get() &&
                verifyMediaStreamDeep(streamUrl, ua, strictAudioOnly = true)
            ) {
                ResolvedStreams(
                    audioUrl = streamUrl,
                    isLossless = true,
                    userAgent = ua,
                    codecLabel = if (wantHiRes) "Qobuz FLAC Hi-Res" else "Qobuz FLAC Lossless"
                )
            } else null
        }.getOrNull()
        val wasCanceled = activeCall?.isCanceled() == true || doneFlag.get()
        activeCall?.let { raceCalls.remove(it) }
        if (hit != null) markProxySuccess(base, System.currentTimeMillis() - t0)
        else if (!wasCanceled) markProxyFailure(base)
        return hit
    }

    private fun probeArchiveOrgFlacOnly(
        track: Track,
        cleanTitle: String,
        titleTokens: List<String>,
        artistTokens: List<String>,
        raceCalls: MutableSet<Call>,
        doneFlag: AtomicBoolean
    ): ResolvedStreams? {
        if (doneFlag.get() || titleTokens.isEmpty() || artistTokens.isEmpty()) return null
        val ua = "OmniBeat/12.6 (Android)"
        var activeCall: Call? = null
        return runCatching {
            val safeTitle = cleanTitle.filter { it != '"' && it != '(' && it != ')' }.trim()
            val safeArtist = (lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist }).filter { it != '"' && it != '(' && it != ')' }.trim()
            if (safeTitle.length < 2 || safeArtist.length < 2) return@runCatching null
            val rawQ = "title:($safeTitle) AND creator:($safeArtist) AND mediatype:(audio) AND format:(Flac)"
            val encQ = URLEncoder.encode(rawQ, "UTF-8")
            val sCall = fastProxyClient.newCall(
                Request.Builder()
                    .url("https://archive.org/advancedsearch.php?q=$encQ&fl[]=identifier&fl[]=title&fl[]=creator&rows=5&output=json")
                    .header("User-Agent", ua)
                    .build()
            )
            activeCall = sCall
            raceCalls.add(sCall)
            if (doneFlag.get()) { runCatching { sCall.cancel() }; return@runCatching null }
            val matchedDoc = sCall.execute().use { resp ->
                if (!resp.isSuccessful || doneFlag.get()) return@use null
                val docs = JSONObject(resp.body?.string() ?: return@use null)
                    .optJSONObject("response")?.optJSONArray("docs") ?: return@use null
                var picked: Pair<String, String>? = null
                for (i in 0 until docs.length()) {
                    val d = docs.optJSONObject(i) ?: continue
                    val id = d.optString("identifier").trim()
                    val dTitle = d.optString("title").trim()
                    val dCreator = d.optString("creator").trim()
                    if (id.isNotBlank() && isStrict320SongMatch(track, titleTokens, artistTokens, dTitle, dCreator, 0L, requireDuration = false)) {
                        picked = id to dCreator
                        break
                    }
                }
                picked
            }
            raceCalls.remove(sCall)
            activeCall = null
            if (matchedDoc == null || doneFlag.get()) return@runCatching null
            val (matchedId, docCreator) = matchedDoc

            val mCall = fastProxyClient.newCall(
                Request.Builder().url("https://archive.org/metadata/$matchedId/files").header("User-Agent", ua).build()
            )
            activeCall = mCall
            raceCalls.add(mCall)
            val flacFile = mCall.execute().use { resp ->
                if (!resp.isSuccessful || doneFlag.get()) return@use null
                val files = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("result") ?: return@use null
                var picked: String? = null
                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name").trim()
                    if (!name.endsWith(".flac", ignoreCase = true)) continue
                    val fileTitle = f.optString("title").trim().ifBlank { name.substringAfterLast('/').substringBeforeLast('.') }
                    val fileArtist = f.optString("artist").trim().ifBlank { f.optString("creator").trim() }.ifBlank { docCreator }
                    val fileDurSec = parseDurationSecondsFlexible(f.optString("length"))
                    if (isStrict320SongMatch(track, titleTokens, artistTokens, fileTitle, fileArtist, fileDurSec, requireDuration = true)) {
                        picked = name
                        break
                    }
                }
                picked
            }
            raceCalls.remove(mCall)
            activeCall = null
            if (flacFile.isNullOrBlank() || doneFlag.get()) return@runCatching null
            val encFile = URLEncoder.encode(flacFile, "UTF-8").replace("+", "%20")
            val streamUrl = "https://archive.org/download/$matchedId/$encFile"
            if (verifyMediaStreamDeep(streamUrl, ua, strictAudioOnly = true)) {
                ResolvedStreams(audioUrl = streamUrl, isLossless = true, userAgent = ua, codecLabel = "Archive FLAC Lossless")
            } else null
        }.getOrNull().also {
            activeCall?.let { raceCalls.remove(it) }
        }
    }

    /**
     * Verified Lossless FLAC Streaming Resolver:
     * Races Custom Self-Hosted Lossless Server (if configured), vetted HiFi-API (Tidal 16/24-bit FLAC),
     * Qobuz Lossless proxies, and official Internet Archive FLAC in parallel, cancelling losing sockets
     * immediately as soon as a verified FLAC stream wins!
     */
    private suspend fun resolveLosslessVerifiedStream(
        track: Track,
        forDownload: Boolean = false
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        val srvCfg = VerifiedStreamingServersStore.ensureLoaded(context)
        val cleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }
        val cleanArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val titleTokens = tokenizeMatchText(cleanTitle)
        val artistTokens = tokenizeMatchText(cleanArtist)
        if (titleTokens.isEmpty()) return@withContext null

        val queryText = "$cleanTitle $cleanArtist".trim()
        val encQ = URLEncoder.encode(queryText, "UTF-8")
        val wantHiRes = srvCfg.preferHiRes24BitLossless

        val customUrl = srvCfg.customLosslessServerUrl.trim().trimEnd('/').takeIf { isSafePublicHttpsHost(it) }
        val hifiPool = if (srvCfg.enableHiFiApiLossless) healthiestServers(hifiApiInstances, 4) else emptyList()
        val qobuzPool = if (srvCfg.enableQobuzProxyLossless) healthiestServers(qobuzProxyInstances, 2) else emptyList()
        val useArchiveFlac = srvCfg.enableArchiveFlacLossless

        val totalProbes = (if (customUrl != null) 1 else 0) + hifiPool.size + qobuzPool.size + (if (useArchiveFlac) 1 else 0)
        if (totalProbes == 0) return@withContext null

        val winner = CompletableDeferred<ResolvedStreams?>()
        val doneFlag = AtomicBoolean(false)
        val remaining = AtomicInteger(totalProbes)
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()

        fun cancelLosers() {
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
        }

        fun submitLossless(block: () -> ResolvedStreams?) {
            raceScope.launch {
                val res = if (!doneFlag.get()) runCatching { block() }.getOrNull() else null
                if (res != null && doneFlag.compareAndSet(false, true)) {
                    winner.complete(res)
                    cancelLosers()
                } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                    winner.complete(null)
                }
            }
        }

        if (customUrl != null) {
            submitLossless {
                probeHiFiApiLosslessInstance(customUrl, track, encQ, titleTokens, artistTokens, wantHiRes, raceCalls, doneFlag)
                    ?: probeQobuzProxyLosslessInstance(customUrl, track, encQ, titleTokens, artistTokens, wantHiRes, raceCalls, doneFlag)
            }
        }
        hifiPool.forEach { base ->
            submitLossless {
                probeHiFiApiLosslessInstance(base, track, encQ, titleTokens, artistTokens, wantHiRes, raceCalls, doneFlag)
            }
        }
        qobuzPool.forEach { base ->
            submitLossless {
                probeQobuzProxyLosslessInstance(base, track, encQ, titleTokens, artistTokens, wantHiRes, raceCalls, doneFlag)
            }
        }
        if (useArchiveFlac) {
            submitLossless {
                probeArchiveOrgFlacOnly(track, cleanTitle, titleTokens, artistTokens, raceCalls, doneFlag)
            }
        }

        val baseTimeout = srvCfg.timeoutLosslessMs.coerceIn(3000, 10000).toLong()
        val timeoutMs = if (forDownload) (baseTimeout + 2_000L) else baseTimeout
        val best = withTimeoutOrNull(timeoutMs) { winner.await() }
        doneFlag.set(true)
        cancelLosers()
        best
    }

    /**
     * Verified Non-Malicious 320kbps High-Bitrate Stream Resolver:
     * Runs ONLY when the user explicitly selects 320kbps (VERY_HIGH / LOSSLESS) in Settings.
     * Races official JioSaavn Direct API (320kbps AAC), vetted FOSS JioSaavn mirror (saavn.sumit.co),
     * and official Audius Decentralized Open Audio Protocol (up to 320kbps MP3) in parallel (2.0s cap),
     * cancelling losing sockets immediately and verifying exact title + artist + duration + audio bytes.
     */
    private suspend fun resolve320KbpsVerifiedStream(
        track: Track,
        forDownload: Boolean = false
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        val cleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }
        val cleanArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val titleTokens = tokenizeMatchText(cleanTitle)
        val artistTokens = tokenizeMatchText(cleanArtist)

        val queryText = "$cleanTitle $cleanArtist".trim()
        val encQ = URLEncoder.encode(queryText, "UTF-8")
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"

        val serverCfg = VerifiedStreamingServersStore.ensureLoaded(context)
        if (!serverCfg.enable320KbpsServers) return@withContext null
        val useSaavn = serverCfg.enableJioSaavn320 && titleTokens.isNotEmpty()
        val useAudius = serverCfg.enableAudius320 && titleTokens.isNotEmpty()
        val cobaltPool = if (serverCfg.enableCobalt320 && track.id.length == 11) {
            healthiestServers(cobaltInstances, 3)
        } else emptyList()

        val nativeProbeCount = (if (useSaavn) 1 + jiosaavn320ApiMirrors.size else 0) + (if (useAudius) 1 else 0)
        val totalProbes = nativeProbeCount + cobaltPool.size
        if (totalProbes == 0) return@withContext null

        val winner = CompletableDeferred<ResolvedStreams?>()
        val doneFlag = AtomicBoolean(false)
        val remaining = AtomicInteger(totalProbes)
        val nativeRemaining = AtomicInteger(nativeProbeCount)
        val cobaltFallback = AtomicReference<ResolvedStreams?>(null)
        val cobaltGraceStarted = AtomicBoolean(false)
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()

        fun cancelLosers() {
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
        }

        fun submitProbe(isNativeCatalog: Boolean, block: () -> ResolvedStreams?) {
            raceScope.launch {
                val res = if (!doneFlag.get()) runCatching { block() }.getOrNull() else null
                val nativeLeft = if (isNativeCatalog) nativeRemaining.decrementAndGet() else nativeRemaining.get()

                if (res != null) {
                    if (isNativeCatalog || nativeLeft <= 0) {
                        if (doneFlag.compareAndSet(false, true)) {
                            winner.complete(res)
                            cancelLosers()
                        }
                    } else {
                        // Hold Cobalt 320kbps briefly (650ms) so native JioSaavn/Audius 320kbps AAC/MP3 wins if available
                        cobaltFallback.compareAndSet(null, res)
                        if (cobaltGraceStarted.compareAndSet(false, true)) {
                            raceScope.launch {
                                delay(650L)
                                val fb = cobaltFallback.get()
                                if (fb != null && doneFlag.compareAndSet(false, true)) {
                                    winner.complete(fb)
                                    cancelLosers()
                                }
                            }
                        }
                    }
                } else if (isNativeCatalog && nativeLeft <= 0) {
                    val fb = cobaltFallback.get()
                    if (fb != null && doneFlag.compareAndSet(false, true)) {
                        winner.complete(fb)
                        cancelLosers()
                    }
                }

                if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                    val fb = cobaltFallback.get()
                    doneFlag.set(true)
                    winner.complete(fb)
                }
            }
        }

        // 1. Official JioSaavn Direct API (https://www.jiosaavn.com/api.php -> aac.saavncdn.com 320kbps AAC)
        if (useSaavn) submitProbe(isNativeCatalog = true) {
            val req = Request.Builder()
                .url("https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&ctx=web6dot0&api_version=4&q=$encQ&n=6&p=1")
                .header("User-Agent", ua)
                .header("Accept", "application/json")
                .header("Referer", "https://www.jiosaavn.com/")
                .header("Origin", "https://www.jiosaavn.com")
                .build()
            val call = fastProxyClient.newCall(req)
            raceCalls.add(call)
            if (doneFlag.get()) { runCatching { call.cancel() }; return@submitProbe null }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val results = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("results") ?: return@use null
                    for (i in 0 until results.length().coerceAtMost(6)) {
                        if (doneFlag.get()) return@use null
                        val item = results.optJSONObject(i) ?: continue
                        val more = item.optJSONObject("more_info")
                        val raw320 = more?.optString("320kbps", "")?.ifBlank { item.optString("320kbps", "") }.orEmpty()
                        val explicitlyNot320 = raw320.equals("false", ignoreCase = true) || raw320 == "0"
                        if (explicitlyNot320) continue
                        val candTitle = item.optString("title").ifBlank { item.optString("song") }.trim()
                        val candArtist = more?.optJSONObject("artistMap")
                            ?.optJSONArray("primary_artists")
                            ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }.joinToString(", ") }
                            .orEmpty()
                            .ifBlank { item.optString("subtitle").trim() }
                        val candDurSec = more?.optString("duration")?.toLongOrNull() ?: item.optString("duration").toLongOrNull() ?: 0L
                        if (!isStrict320SongMatch(track, titleTokens, artistTokens, candTitle, candArtist, candDurSec)) continue
                        val encUrl = more?.optString("encrypted_media_url")?.trim().orEmpty()
                            .ifBlank { item.optString("encrypted_media_url").trim() }
                        val stream320 = decryptJioSaavnMediaUrl320(encUrl) ?: continue
                        if (!doneFlag.get() && verifyMediaStreamDeep(stream320, ua, strictAudioOnly = true)) {
                            return@use ResolvedStreams(
                                audioUrl = stream320,
                                userAgent = ua,
                                codecLabel = "320kbps JioSaavn AAC"
                            )
                        }
                    }
                    null
                }
            } finally {
                raceCalls.remove(call)
            }
        }

        // 2. Vetted Open-Source JioSaavn API Mirror (saavn.sumit.co -> verified official aac.saavncdn.com 320kbps)
        if (useSaavn) jiosaavn320ApiMirrors.forEach { mirrorBase ->
            submitProbe(isNativeCatalog = true) {
                if (!isSafePublicHttpsHost(mirrorBase)) return@submitProbe null
                val searchPath = if (mirrorBase.contains("privatecvc2")) {
                    "$mirrorBase/search/songs?query=$encQ&limit=6"
                } else {
                    "$mirrorBase/api/search/songs?query=$encQ&limit=6"
                }
                val req = Request.Builder()
                    .url(searchPath)
                    .header("User-Agent", ua)
                    .header("Accept", "application/json")
                    .build()
                val call = fastProxyClient.newCall(req)
                raceCalls.add(call)
                if (doneFlag.get()) { runCatching { call.cancel() }; return@submitProbe null }
                try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful || doneFlag.get()) return@use null
                        val results = JSONObject(resp.body?.string() ?: return@use null)
                            .optJSONObject("data")?.optJSONArray("results") ?: return@use null
                        for (i in 0 until results.length().coerceAtMost(6)) {
                            if (doneFlag.get()) return@use null
                            val item = results.optJSONObject(i) ?: continue
                            val candTitle = item.optString("name").ifBlank { item.optString("title") }.trim()
                            val candArtist = item.optJSONObject("artists")
                                ?.optJSONArray("primary")
                                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }.joinToString(", ") }
                                .orEmpty()
                                .ifBlank { item.optString("primaryArtists").trim() }
                            val candDurSec = item.optLong("duration", 0L)
                            if (!isStrict320SongMatch(track, titleTokens, artistTokens, candTitle, candArtist, candDurSec)) continue
                            val dlArr = item.optJSONArray("downloadUrl") ?: continue
                            var url320 = ""
                            for (j in 0 until dlArr.length()) {
                                val d = dlArr.optJSONObject(j) ?: continue
                                if (d.optString("quality").contains("320")) {
                                    url320 = d.optString("url").ifBlank { d.optString("link") }.trim()
                                    break
                                }
                            }
                            if (url320.isNotBlank() && isAllowed320StreamHost(url320) &&
                                !doneFlag.get() && verifyMediaStreamDeep(url320, ua, strictAudioOnly = true)
                            ) {
                                return@use ResolvedStreams(
                                    audioUrl = url320,
                                    userAgent = ua,
                                    codecLabel = "320kbps Saavn AAC"
                                )
                            }
                        }
                        null
                    }
                } finally {
                    raceCalls.remove(call)
                }
            }
        }

        // 3. Official Audius Decentralized Open Audio Protocol (https://api.audius.co/v1 — up to 320kbps MP3)
        if (useAudius) submitProbe(isNativeCatalog = true) {
            val audiusUa = "OmniBeat/12.5 (Android)"
            val req = Request.Builder()
                .url("https://api.audius.co/v1/tracks/search?query=$encQ&app_name=OmniBeat")
                .header("Accept", "application/json")
                .header("User-Agent", audiusUa)
                .build()
            val call = fastProxyClient.newCall(req)
            raceCalls.add(call)
            if (doneFlag.get()) { runCatching { call.cancel() }; return@submitProbe null }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val data = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("data") ?: return@use null
                    for (i in 0 until data.length().coerceAtMost(6)) {
                        if (doneFlag.get()) return@use null
                        val item = data.optJSONObject(i) ?: continue
                        val tId = item.optString("id").trim()
                        val tTitle = item.optString("title").trim()
                        val tArtist = item.optJSONObject("user")?.optString("name").orEmpty().trim()
                        val tDurSec = item.optLong("duration", 0L)
                        val isStreamable = item.optBoolean("is_streamable", true)
                        if (tId.isBlank() || !isStreamable) continue
                        if (!isStrict320SongMatch(track, titleTokens, artistTokens, tTitle, tArtist, tDurSec)) continue
                        val streamUrl = "https://api.audius.co/v1/tracks/$tId/stream?app_name=OmniBeat"
                        if (!doneFlag.get() && verifyMediaStreamDeep(streamUrl, audiusUa, strictAudioOnly = true)) {
                            return@use ResolvedStreams(
                                audioUrl = streamUrl,
                                userAgent = audiusUa,
                                codecLabel = "320kbps Audius"
                            )
                        }
                    }
                    null
                }
            } finally {
                raceCalls.remove(call)
            }
        }

        // 4. Vetted Cobalt 320kbps Instances (universal exact-videoId 320kbps MP3 for Hebrew/niche/musical tracks)
        cobaltPool.forEach { base ->
            submitProbe(isNativeCatalog = false) {
                fetchSingleCobaltInstance(base, track.id, AudioQuality.VERY_HIGH, raceCalls, doneFlag)
            }
        }

        val base320Timeout = serverCfg.timeout320Ms.coerceIn(2000, 8000).toLong()
        val timeoutMs = if (forDownload) (base320Timeout + 1_200L) else base320Timeout
        val best = withTimeoutOrNull(timeoutMs) { winner.await() } ?: cobaltFallback.get()
        doneFlag.set(true)
        cancelLosers()
        best
    }

    private suspend fun resolveOpenMusicBackupStream(track: Track, preferHighBitrate: Boolean = false): ResolvedStreams? = withContext(Dispatchers.IO) {
        if (!VerifiedStreamingServersStore.ensureLoaded(context).enableOpenMusicFallback) return@withContext null
        val cleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }
        val cleanArtist = lyricsEngine.cleanArtist(track.artist).ifBlank { track.artist.trim() }
        val titleTokens = tokenizeMatchText(cleanTitle)
        val artistTokens = tokenizeMatchText(cleanArtist)
        if (titleTokens.isEmpty()) return@withContext null

        val winner = CompletableDeferred<ResolvedStreams?>()
        val doneFlag = AtomicBoolean(false)
        val remaining = AtomicInteger(2)

        fun isStrictSongMatch(candTitle: String, candArtist: String, candDurSec: Long = 0L, requireDur: Boolean = true): Boolean {
            return isStrict320SongMatch(track, titleTokens, artistTokens, candTitle, candArtist, candDurSec, requireDuration = requireDur)
        }

        // 1. Audius Official Open Audio Protocol API (https://api.audius.co/v1 — free, open-source, no key)
        raceScope.launch {
            val res = runCatching {
                val q = URLEncoder.encode("$cleanArtist $cleanTitle".trim(), "UTF-8")
                val ua = "OmniBeat/12.5 (Android)"
                val req = Request.Builder()
                    .url("https://api.audius.co/v1/tracks/search?query=$q&app_name=OmniBeat")
                    .header("Accept", "application/json")
                    .header("User-Agent", ua)
                    .build()
                fastProxyClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val data = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("data") ?: return@use null
                    for (i in 0 until data.length().coerceAtMost(8)) {
                        val item = data.optJSONObject(i) ?: continue
                        val tId = item.optString("id").trim()
                        val tTitle = item.optString("title").trim()
                        val tArtist = item.optJSONObject("user")?.optString("name").orEmpty().trim()
                        val tDurSec = item.optLong("duration", 0L)
                        val isStreamable = item.optBoolean("is_streamable", true)
                        if (tId.isBlank() || !isStreamable) continue
                        if (!isStrictSongMatch(tTitle, tArtist, tDurSec, requireDur = true)) continue
                        val streamUrl = "https://api.audius.co/v1/tracks/$tId/stream?app_name=OmniBeat"
                        if (!doneFlag.get() && verifyMediaStreamDeep(streamUrl, ua, strictAudioOnly = true)) {
                            return@use ResolvedStreams(audioUrl = streamUrl, userAgent = ua, codecLabel = "Audius Open Audio")
                        }
                    }
                    null
                }
            }.getOrNull()
            if (res != null && doneFlag.compareAndSet(false, true)) {
                winner.complete(res)
            } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                winner.complete(null)
            }
        }

        // 2. Internet Archive Official Audio API (https://archive.org — open public audio archive)
        raceScope.launch {
            val res = runCatching {
                val safeTitle = cleanTitle.filter { it != '"' && it != '(' && it != ')' }.trim()
                val safeArtist = cleanArtist.filter { it != '"' && it != '(' && it != ')' }.trim()
                if (safeTitle.length < 2 || safeArtist.length < 2) return@runCatching null
                val rawQ = "title:($safeTitle) AND creator:($safeArtist) AND mediatype:(audio)"
                val encQ = URLEncoder.encode(rawQ, "UTF-8")
                val ua = "OmniBeat/12.5 (Android)"
                val searchReq = Request.Builder()
                    .url("https://archive.org/advancedsearch.php?q=$encQ&fl[]=identifier&fl[]=title&fl[]=creator&rows=5&output=json")
                    .header("User-Agent", ua)
                    .build()
                val matchedId = fastProxyClient.newCall(searchReq).execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val docs = JSONObject(resp.body?.string() ?: return@use null)
                        .optJSONObject("response")?.optJSONArray("docs") ?: return@use null
                    var picked: String? = null
                    for (i in 0 until docs.length()) {
                        val d = docs.optJSONObject(i) ?: continue
                        val id = d.optString("identifier").trim()
                        val dTitle = d.optString("title").trim()
                        val dCreator = d.optString("creator").trim()
                        if (id.isNotBlank() && isStrictSongMatch(dTitle, dCreator, 0L, requireDur = false)) {
                            picked = id
                            break
                        }
                    }
                    picked
                } ?: return@runCatching null

                val metaReq = Request.Builder()
                    .url("https://archive.org/metadata/$matchedId/files")
                    .header("User-Agent", ua)
                    .build()
                fastProxyClient.newCall(metaReq).execute().use { resp ->
                    if (!resp.isSuccessful || doneFlag.get()) return@use null
                    val files = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("result") ?: return@use null
                    val candidates = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until files.length()) {
                        val f = files.optJSONObject(i) ?: continue
                        val name = f.optString("name").trim()
                        val fileTitle = f.optString("title").trim().ifBlank { name.substringAfterLast('/').substringBeforeLast('.') }
                        val fileArtist = f.optString("artist").trim().ifBlank { f.optString("creator").trim() }.ifBlank { cleanArtist }
                        val fileDurSec = parseDurationSecondsFlexible(f.optString("length"))
                        if (!isStrictSongMatch(fileTitle, fileArtist, fileDurSec, requireDur = true)) continue
                        val lower = name.lowercase()
                        val fmt = f.optString("format").lowercase()
                        val score = when {
                            preferHighBitrate && lower.endsWith(".flac") -> 100
                            preferHighBitrate && (lower.contains("320") || fmt.contains("320")) && lower.endsWith(".mp3") -> 95
                            lower.endsWith(".opus") || lower.endsWith(".m4a") -> 80
                            lower.endsWith(".mp3") -> 70
                            lower.endsWith(".ogg") -> 60
                            else -> 0
                        }
                        if (score > 0) candidates.add(score to name)
                    }
                    val bestFile = candidates.maxByOrNull { it.first }?.second
                    if (bestFile.isNullOrBlank()) return@use null
                    val encFile = URLEncoder.encode(bestFile, "UTF-8").replace("+", "%20")
                    val streamUrl = "https://archive.org/download/$matchedId/$encFile"
                    if (!doneFlag.get() && verifyMediaStreamDeep(streamUrl, ua, strictAudioOnly = true)) {
                        ResolvedStreams(audioUrl = streamUrl, userAgent = ua, codecLabel = "Archive.org Audio")
                    } else null
                }
            }.getOrNull()
            if (res != null && doneFlag.compareAndSet(false, true)) {
                winner.complete(res)
            } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                winner.complete(null)
            }
        }

        val hit = withTimeoutOrNull(4_000L) { winner.await() }
        doneFlag.set(true)
        hit
    }

    private fun fetchCobaltAudio(videoId: String, quality: AudioQuality = AudioQuality.HIGH): ResolvedStreams? {
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        val serverCfg = VerifiedStreamingServersStore.ensureLoaded(context)
        val want320 = serverCfg.enable320KbpsServers && serverCfg.enableCobalt320 && (quality == AudioQuality.VERY_HIGH || quality == AudioQuality.LOSSLESS || quality.kbps >= 256)
        val bitrateStr = when {
            want320 -> "320"
            quality == AudioQuality.HIGH -> "256"
            quality == AudioQuality.LOW -> "64"
            else -> "128"
        }
        val body = JSONObject().apply {
            put("url", "https://www.youtube.com/watch?v=$videoId")
            put("downloadMode", "audio")
            put("audioFormat", "mp3")
            put("audioBitrate", bitrateStr)
        }.toString()
        for (base in healthiestServers(cobaltInstances, 4)) {
            val res = runCatching {
                val req = Request.Builder().url("$base/").post(body.toRequestBody("application/json".toMediaType()))
                    .header("Accept", "application/json").header("User-Agent", ua).build()
                fastProxyClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val u = JSONObject(resp.body?.string() ?: return@use null).optString("url")
                    if (u.startsWith("http") && verifyMediaStreamDeep(u, ua, strictAudioOnly = true)) ResolvedStreams(u, userAgent = ua, codecLabel = "${bitrateStr}kbps Cobalt MP3") else null
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private fun fetchPipedStream(videoId: String, quality: AudioQuality, strictAudioOnly: Boolean = false): ResolvedStreams? {
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        for (base in healthiestServers(pipedInstances, 5)) {
            val res = runCatching {
                fastProxyClient.newCall(Request.Builder().url("$base/streams/$videoId").header("User-Agent", ua).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val json = JSONObject(resp.body?.string() ?: return@use null)
                    val audioStreams = mutableListOf<AudioCandidate>()
                    json.optJSONArray("audioStreams")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val a = arr.optJSONObject(i) ?: continue
                            val u = a.optString("url")
                            val mime = a.optString("mimeType").lowercase()
                            val codec = a.optString("codec").lowercase()
                            if (u.startsWith("http") && !mime.startsWith("video/")) {
                                val kbps = (a.optInt("bitrate", 128000) / 1000).coerceAtLeast(16)
                                val isOpus = mime.contains("opus") || mime.contains("webm") || codec.contains("opus")
                                val isAac = mime.contains("mp4") || mime.contains("m4a") || codec.contains("mp4a")
                                audioStreams.add(AudioCandidate(kbps = kbps, isOpus = isOpus, isAac = isAac, url = u))
                            }
                        }
                    }
                    val hls = if (strictAudioOnly) null else json.optString("hls").takeIf { it.startsWith("http") }
                    val rankedPiped = rankAudioCandidates(audioStreams, quality).map { it.url }
                    val validAudio = (rankedPiped.take(3) + listOfNotNull(hls)).distinct()
                        .firstOrNull { verifyMediaStreamDeep(it, ua, strictAudioOnly = strictAudioOnly) } ?: return@use null
                    var muxedVideo: String? = hls; var videoOnly: String? = null
                    if (!strictAudioOnly) {
                        json.optJSONArray("videoStreams")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val v = arr.optJSONObject(i) ?: continue
                                val u = v.optString("url")
                                if (!u.startsWith("http")) continue
                                if (!v.optBoolean("videoOnly", true)) { muxedVideo = u; break } else if (videoOnly == null) videoOnly = u
                            }
                        }
                    }
                    val pickedPiped = audioStreams.firstOrNull { it.url == validAudio }
                    val pipedLabel = when {
                        pickedPiped?.isOpus == true -> "${pickedPiped.kbps}kbps Opus"
                        pickedPiped?.isAac == true -> "${pickedPiped.kbps}kbps AAC"
                        else -> "Piped Audio"
                    }
                    ResolvedStreams(validAudio, if (strictAudioOnly) null else muxedVideo, videoOnly, ua, codecLabel = pipedLabel)
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private fun fetchInvidiousProxiedStream(videoId: String, strictAudioOnly: Boolean = false): ResolvedStreams? {
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        for (base in healthiestServers(invidiousInstances, 4)) {
            val audioProxy = "$base/latest_version?id=$videoId&itag=140&local=true"
            val videoProxy = "$base/latest_version?id=$videoId&itag=18&local=true"
            if (verifyMediaStreamDeep(audioProxy, ua, strictAudioOnly = strictAudioOnly)) {
                return ResolvedStreams(audioProxy, if (strictAudioOnly) null else videoProxy, userAgent = ua, codecLabel = "Proxy AAC")
            }
            if (!strictAudioOnly && verifyMediaStreamDeep(videoProxy, ua)) {
                return ResolvedStreams(videoProxy, videoProxy, userAgent = ua, codecLabel = "Proxy MP4")
            }
        }
        return null
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private data class AudioCandidate(
        val kbps: Int,
        val isOpus: Boolean,
        val isAac: Boolean,
        val url: String
    )

    private fun rankAudioCandidates(list: List<AudioCandidate>, quality: AudioQuality): List<AudioCandidate> {
        if (list.isEmpty()) return emptyList()
        val codecPref = VerifiedStreamingServersStore.ensureLoaded(context).preferredAudioCodec
        if (codecPref == PreferredAudioCodec.AAC_M4A) {
            val aacList = list.filter { it.isAac }
            val otherList = list.filterNot { it.isAac }
            val targetK = when (quality) {
                AudioQuality.LOW -> 64
                AudioQuality.NORMAL -> 96
                AudioQuality.HIGH -> 128
                AudioQuality.VERY_HIGH, AudioQuality.LOSSLESS -> 256
            }
            return aacList.sortedBy { abs(it.kbps - targetK) } + otherList.sortedBy { abs(it.kbps - targetK) }
        }
        if (codecPref == PreferredAudioCodec.OPUS) {
            val opusList = list.filter { it.isOpus }
            val otherList = list.filterNot { it.isOpus }
            val targetK = when (quality) {
                AudioQuality.LOW -> 64
                AudioQuality.NORMAL -> 96
                AudioQuality.HIGH -> 140
                AudioQuality.VERY_HIGH, AudioQuality.LOSSLESS -> 256
            }
            return opusList.sortedBy { abs(it.kbps - targetK) } + otherList.sortedBy { abs(it.kbps - targetK) }
        }
        return when (quality) {
            AudioQuality.LOW -> list.sortedBy { it.kbps }
            AudioQuality.NORMAL -> list.sortedWith(
                compareBy<AudioCandidate> { abs(it.kbps - 96) }
                    .thenByDescending { it.isOpus }
            )
            AudioQuality.HIGH -> {
                val highOpus = list.filter { it.isOpus && it.kbps >= 115 }.sortedByDescending { it.kbps }
                val rest = list.filterNot { it in highOpus }.sortedBy { abs(it.kbps - 140) }
                highOpus + rest
            }
            AudioQuality.VERY_HIGH, AudioQuality.LOSSLESS -> {
                // Prioritize highest-bitrate Opus (itag 251, ~135-165kbps) over 129kbps AAC
                val topOpus = list.filter { it.isOpus && it.kbps >= 115 }.sortedByDescending { it.kbps }
                val rest = list.filterNot { it in topOpus }.sortedByDescending { it.kbps }
                topOpus + rest
            }
        }
    }

    // ---------- 4. Upgraded Multi-Provider AI Engine (Clean Naming + Strict DJ Style Mode) ----------
    private fun computeWeightedTasteArtists(
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        followedArtists: Set<String>,
        stats: ListeningStats,
        excludedArtists: Set<String>
    ): List<String> {
        return PersonalTasteAiEngine.computeRankedTasteArtists(
            context = context,
            likedTracks = likedTracks,
            recentTracks = recentTracks,
            followedArtists = followedArtists,
            stats = stats,
            excludedArtists = excludedArtists
        ).map { it.name }
    }

    suspend fun buildSmartAiHomeBatch(
        pageIndex: Int,
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        followedArtists: Set<String>,
        stats: ListeningStats,
        excludedArtists: Set<String>,
        homeFilter: HomeFilter,
        existingTitles: Set<String>,
        settings: AppSettings
    ): HomeFeedSection? = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext null
        val isEn = settings.language == AppLanguage.ENGLISH
        val isPod = homeFilter == HomeFilter.PODCASTS
        val isBook = homeFilter == HomeFilter.AUDIOBOOKS

        val tasteArtists = computeWeightedTasteArtists(likedTracks, recentTracks, followedArtists, stats, excludedArtists)
        val demotedArtists = PersonalTasteAiEngine.getDemotedArtistsToAvoid(context, followedArtists)
        val likedIdSet = likedTracks.map { it.id }.toSet()
        val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(context, likedIdSet)
        val userHeRatio = computeUserHebrewRatio(likedTracks, recentTracks)

        if (!isPod && !isBook && settings.showYoutubePlaylistsHome && pageIndex % 2 == 1) {
            val idxA = (pageIndex / 2) % tasteArtists.size.coerceAtLeast(1)
            val a1 = tasteArtists.getOrNull(idxA)
            val a2 = tasteArtists.getOrNull((idxA + 1) % tasteArtists.size.coerceAtLeast(1))
            val ytQueries = if (a1 != null) {
                buildList {
                    add("$a1 mix playlist")
                    if (a2 != null && a2 != a1) add("$a1 $a2 playlist")
                    add("$a1 similar artists best playlist")
                }
            } else {
                if (userHeRatio >= 0.5f) listOf("להיטים ישראליים 2026 playlist", "מזרחית 2026 playlist", "top hits 2026 playlist")
                else listOf("top hits 2026 playlist", "workout energy hits playlist", "chill lofi beats playlist")
            }
            val remotePls = fetchReadyYoutubePlaylists(ytQueries, maxTotal = 12)
                .filterNot { rp -> excludedArtists.any { rp.title.contains(it, true) } || demotedArtists.any { rp.title.contains(it, true) } }
            if (remotePls.isNotEmpty()) {
                val secTitle = if (a1 != null) {
                    if (isEn) "YouTube Playlists • $a1" else "פלייליסטים מיוטיוב • $a1"
                } else {
                    if (isEn) "Ready YouTube Playlists" else "פלייליסטים מוכנים מיוטיוב"
                }
                return@withContext HomeFeedSection(
                    id = "inf_yt_$pageIndex",
                    title = secTitle,
                    subtitle = if (isEn) "Matched to your taste from YouTube Music" else "נבחר מ-YouTube Music לפי ההאזנות שלך",
                    remotePlaylists = remotePls
                )
            }
        }

        val aiConcepts = if (
            !isPod && !isBook &&
            aiClient.hasValidConfig(settings) &&
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.BACKGROUND_OPTIONAL, AiQuotaFeature.HOME_FEED)
        ) {
            runCatching { requestAiInfiniteBatch(tasteArtists.take(10), likedTracks.take(12), existingTitles, isEn, settings) }.getOrNull()
        } else null

        val (sectionTitle, sectionSub, cardsPlan) = aiConcepts ?: buildLocalInfinitePlan(pageIndex, tasteArtists, homeFilter, isEn, userHeRatio)

        val playlists = coroutineScope {
            cardsPlan.mapIndexed { idx, (title, rawQuery, styleTag) ->
                async {
                    val isRadioCard = rawQuery.startsWith("__RADIO__:")
                    val query = rawQuery.removePrefix("__RADIO__:")
                    var found = if (isRadioCard && !isPod && !isBook) {
                        val seedForArtist = likedTracks.firstOrNull { it.artist.contains(query, true) && it.id.length == 11 }?.id
                        fetchArtistRadioMixTracks(
                            artistName = query,
                            seedTrackId = seedForArtist,
                            settings = settings,
                            excludedArtists = excludedArtists,
                            hiddenTrackIds = skippedIds,
                            maxResults = 18
                        )
                    } else {
                        runCatching { searchTracks(query, settings, isPod, isBook, maxResults = 18) }
                            .getOrDefault(emptyList())
                            .filterNot { t ->
                                t.id in skippedIds ||
                                    excludedArtists.any { ex -> t.artist.contains(ex, true) } ||
                                    demotedArtists.any { da -> t.artist.contains(da, true) }
                            }
                    }

                    if (found.size < 5 && !isPod && !isBook) {
                        val fallbackSeed = tasteArtists.getOrNull((pageIndex + idx) % tasteArtists.size.coerceAtLeast(1))
                            ?: query.split(" ").firstOrNull().orEmpty()
                        if (fallbackSeed.isNotBlank()) {
                            val extra = runCatching { searchTracks("$fallbackSeed hits", settings, maxResults = 16) }
                                .getOrDefault(emptyList())
                                .filterNot { t ->
                                    t.id in skippedIds ||
                                        excludedArtists.any { ex -> t.artist.contains(ex, true) } ||
                                        demotedArtists.any { da -> t.artist.contains(da, true) }
                                }
                            found = (found + extra).distinctBy { it.id }.take(18)
                        }
                    }
                    if (!isPod && !isBook && found.size > 3) {
                        found = interleaveTracksByArtist(found, maxPerArtist = 3, topWindowSinglePerArtist = 4)
                    }
                    if (found.size < 4) null
                    else {
                        val mainArt = found.firstOrNull()?.artist.orEmpty()
                        val artPhoto = if (!isPod && !isBook && mainArt.isNotBlank()) runCatching { fetchArtistPhotoUrl(mainArt) }.getOrDefault("") else ""
                        Playlist(
                            id = when {
                                isBook -> "book_inf_${pageIndex}_$idx"
                                isPod -> "pod_inf_${pageIndex}_$idx"
                                else -> "ai_inf_${pageIndex}_$idx"
                            },
                            name = title,
                            creator = when {
                                isBook -> "Audiobooks"
                                isPod -> "Podcasts"
                                else -> "OmniBeat"
                            },
                            description = query,
                            coverUrl = found.first().artworkUrl,
                            coverMode = "AUTO",
                            artistCoverUrl = artPhoto,
                            tracks = found,
                            isRemote = true,
                            aiSeedPrompt = query,
                            aiStyleTag = styleTag
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val bonusTracks = if (playlists.isNotEmpty()) {
            interleaveTracksByArtist(
                playlists.flatMap { it.tracks.take(4) }.distinctBy { it.id }.shuffled(),
                maxPerArtist = 2,
                topWindowSinglePerArtist = 6
            ).take(12)
        } else emptyList()

        // Never return an empty section header with nothing underneath it!
        if (playlists.isEmpty() && bonusTracks.isEmpty()) return@withContext null

        HomeFeedSection(
            id = "ai_sec_$pageIndex",
            title = sectionTitle,
            subtitle = sectionSub,
            playlists = playlists,
            tracks = if (pageIndex % 2 == 0) bonusTracks else emptyList()
        )
    }

    private fun buildLocalInfinitePlan(
        pageIndex: Int,
        tasteArtists: List<String>,
        homeFilter: HomeFilter,
        isEn: Boolean,
        userHeRatio: Float = 0.5f
    ): Triple<String, String, List<Triple<String, String, String>>> {
        if (homeFilter == HomeFilter.PODCASTS) {
            val podThemes = listOf(
                Triple(if (isEn) "Deep Dive Podcasts" else "פודקאסטים להעמקה", if (isEn) "Curated Picks" else "מומלצים להיום", listOf(
                    Triple(if (isEn) "True Crime" else "פשע אמיתי", if (isEn) "true crime podcast" else "פודקאסט ישראלי פשע אמיתי חקירה", "POD"),
                    Triple(if (isEn) "Tech & AI" else "טכנולוגיה ו-AI", if (isEn) "AI technology podcast" else "פודקאסט ישראלי הייטק טכנולוגיה בינה מלאכותית", "POD"),
                    Triple(if (isEn) "Mind & Psychology" else "פסיכולוגיה ומוח", if (isEn) "psychology mind podcast" else "פודקאסט ישראלי עושים פסיכולוגיה נפש", "POD")
                )),
                Triple(if (isEn) "Stories & Culture" else "סיפורים ותרבות", if (isEn) "For You" else "בשבילך", listOf(
                    Triple(if (isEn) "World History" else "היסטוריה", if (isEn) "history stories podcast" else "פודקאסט ישראלי עושים היסטוריה קטעים בהיסטוריה", "POD"),
                    Triple(if (isEn) "Sports & Fitness" else "ספורט וכושר", if (isEn) "fitness sports podcast" else "פודקאסט ישראלי ספורט כושר תזונה", "POD"),
                    Triple(if (isEn) "Israeli Talks" else "ראיונות בישראל", if (isEn) "interview podcast" else "פודקאסט ישראלי ראיונות שיחות", "POD")
                ))
            )
            return podThemes[pageIndex % podThemes.size]
        }

        if (homeFilter == HomeFilter.AUDIOBOOKS) {
            val bookThemes = listOf(
                Triple(if (isEn) "More Audiobooks" else "עוד ספרי אודיו בעברית", "OmniBeat", listOf(
                    Triple(if (isEn) "Habits & Growth" else "התפתחות אישית", if (isEn) "atomic habits productivity audiobook" else "ספר שמע מלא בעברית התפתחות אישית", "BOOK"),
                    Triple(if (isEn) "Classic Novels" else "רומנים וסיפורת", if (isEn) "classic novel full audiobook" else "ספר מוקלט מלא בעברית סיפורת רומן", "BOOK"),
                    Triple(if (isEn) "Sci-Fi Worlds" else "מדע בדיוני ופנטזיה", if (isEn) "sci fi space full audiobook" else "ספר שמע בעברית פנטזיה מדע בדיוני", "BOOK")
                ))
            )
            return bookThemes[pageIndex % bookThemes.size]
        }

        // Personalized Taste-First Shelves (100% accurate even when AI is completely OFF!)
        if (tasteArtists.isNotEmpty()) {
            val slot = pageIndex / 2
            val anchor = tasteArtists[slot % tasteArtists.size]
            val second = tasteArtists[(slot + 1) % tasteArtists.size]
            val third = tasteArtists[(slot + 2) % tasteArtists.size]

            return when (slot % 3) {
                0 -> {
                    val title = if (isEn) "More like $anchor" else "בסגנון של $anchor"
                    val sub = if (isEn) "Matched to your top listening" else "מבוסס על ההאזנות שלך"
                    val cards = listOf(
                        Triple(if (isEn) "$anchor Radio" else "רדיו $anchor", "__RADIO__:$anchor", "RADIO"),
                        Triple(if (isEn) "This Is $anchor" else "המיטב של $anchor", "$anchor top hits", "ARTIST"),
                        Triple(if (isEn) "$anchor & $second" else "$anchor ו-$second", "$anchor $second hits", "MIX"),
                        Triple(if (isEn) "Chill $anchor" else "$anchor רגוע", "$anchor acoustic chill", "CHILL")
                    )
                    Triple(title, sub, cards)
                }
                1 -> {
                    val title = if (isEn) "Made for Your Taste" else "מותאם בול לטעם שלך"
                    val sub = if (isEn) "Artists & vibes you repeat" else "אמנים ושירים בסגנון שלך"
                    val cards = listOf(
                        Triple(if (isEn) "$second Radio" else "רדיו $second", "__RADIO__:$second", "RADIO"),
                        Triple(if (isEn) "$anchor & $third" else "$anchor ו-$third", "$anchor $third songs", "MIX"),
                        Triple(if (isEn) "New from $anchor" else "חדש מ-$anchor", "$anchor 2025 2026", "NEW"),
                        Triple(if (isEn) "Late Night $second" else "לילה עם $second", "$second night vibe", "NIGHT")
                    )
                    Triple(title, sub, cards)
                }
                else -> {
                    val isHePref = userHeRatio >= 0.55f
                    val title = if (isEn) "Moods Matched to You" else "אווירה ומצב רוח בשבילך"
                    val sub = if (isEn) "Tailored by your listening profile" else "מותאם לפרופיל ההאזנה שלך"
                    val cards = if (isHePref) {
                        listOf(
                            Triple(if (isEn) "$third Radio" else "רדיו $third", "__RADIO__:$third", "RADIO"),
                            Triple(if (isEn) "Israeli Energy" else "אנרגיה ואימון", "$anchor קצבי להיטים", "GYM"),
                            Triple(if (isEn) "Night Drive IL" else "נסיעת לילה", "ישראלי לילה שקט $second", "DRIVE"),
                            Triple(if (isEn) "Fresh Israeli" else "ישראלי חדש", "להיטים ישראליים חדשים 2026", "NEW")
                        )
                    } else {
                        listOf(
                            Triple(if (isEn) "$third Radio" else "רדיו $third", "__RADIO__:$third", "RADIO"),
                            Triple(if (isEn) "Workout Mix" else "אימון ואנרגיה", "$anchor workout energy", "GYM"),
                            Triple(if (isEn) "Late Night Drive" else "דרייב לילה", "$second late night drive", "DRIVE"),
                            Triple(if (isEn) "Deep Focus" else "פוקוס וריכוז", "lofi chill focus beats", "FOCUS")
                        )
                    }
                    Triple(title, sub, cards)
                }
            }
        }

        // Cold-start fallback (only when user has zero listening history yet)
        val discoveryPool = listOf(
            Triple(if (isEn) "Energy & Focus" else "אנרגיה וריכוז", if (isEn) "For your day" else "לשגרה שלך", listOf(
                Triple(if (isEn) "Gym Energy" else "אימון כוח", "gym workout hip hop energy", "GYM"),
                Triple(if (isEn) "Focus Flow" else "פוקוס ולימודים", "lofi synthwave focus", "FOCUS"),
                Triple(if (isEn) "Night Drive" else "דרייב לילה", "night drive electronic bass", "DRIVE")
            )),
            Triple(if (isEn) "Israeli & Global" else "ישראלי ועולמי", if (isEn) "Picked for you" else "נבחר בשבילך", listOf(
                Triple(if (isEn) "Israeli Hits" else "להיטים ישראליים", "להיטים ישראליים 2026", "IL"),
                Triple(if (isEn) "Israeli Sunset" else "ישראלי שקט", "עידן רייכל נתן גושן", "CHILL"),
                Triple(if (isEn) "Global Pop" else "פופ עולמי", "top pop hits 2026", "POP")
            ))
        )
        return discoveryPool[pageIndex % discoveryPool.size]
    }

    private suspend fun requestAiInfiniteBatch(
        topArtists: List<String>,
        likedTracks: List<Track>,
        existingTitles: Set<String>,
        isEn: Boolean,
        settings: AppSettings
    ): Triple<String, String, List<Triple<String, String, String>>>? {
        val prompt = AiPlaylistPrompts.buildHomeShelfPrompt(topArtists, likedTracks, existingTitles, isEn)
        val (text, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 850, temperature = 0.50)
        AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
        if (text.isNullOrBlank()) return null
        return runCatching {
            val jsonStr = AiPlaylistPrompts.extractJsonObject(text) ?: return null
            val parsed = JSONObject(jsonStr)
            val defaultSecTitle = if (isEn) "Made For Your Mood" else "מותאם לאווירה שלך"
            val defaultSub = if (isEn) "Curated for your taste" else "מבוסס על ההאזנות שלך"
            val secTitle = AiPlaylistPrompts.sanitizeTitle(parsed.optString("sectionTitle"), defaultSecTitle)
            val secSub = AiPlaylistPrompts.sanitizeSubtitle(parsed.optString("subtitle"), defaultSub)
            val cardsArr = parsed.optJSONArray("cards") ?: return null
            val cards = buildList {
                for (i in 0 until cardsArr.length().coerceAtMost(4)) {
                    val c = cardsArr.optJSONObject(i) ?: continue
                    val rawT = c.optString("title")
                    val q = c.optString("searchQuery").trim()
                    val tag = AiPlaylistPrompts.sanitizeTag(c.optString("styleTag", "MIX"))
                    val fallbackCardTitle = if (isEn) "Mix #${i + 1}" else "מיקס אישי ${i + 1}"
                    val t = AiPlaylistPrompts.sanitizeTitle(rawT, fallbackCardTitle)
                    if (q.isNotBlank()) add(Triple(t, q, tag))
                }
            }
            if (cards.isEmpty()) null else Triple(secTitle, secSub, cards)
        }.getOrNull()
    }

    private data class AiPlaylistPlanData(
        val title: String,
        val subtitle: String,
        val styleTag: String,
        val searchQueries: List<String>,
        val songs: List<String>
    )

    suspend fun buildAiPlaylist(
        config: AiPlaylistConfig,
        settings: AppSettings,
        likedContext: List<Track> = emptyList(),
        strictStyle: Boolean = false,
        excludeTrackIds: Set<String> = emptySet(),
        excludedArtists: Set<String> = emptySet()
    ): Pair<String, List<Track>> {
        val rich = buildAiPlaylistRich(
            config = config,
            settings = settings,
            likedContext = likedContext,
            strictStyle = strictStyle,
            excludeTrackIds = excludeTrackIds,
            excludedArtists = excludedArtists
        )
        return rich.title to rich.tracks
    }

    /**
     * Full Studio-Grade AI + Non-AI Playlist Builder:
     * - Parses user intent (effective language, single-artist mode, activity BPM, exclusions, fresh discovery, studio-only).
     * - With AI ON: requests curated songs + backup queries, recovers even truncated JSON, cleans/dedupes before searching,
     *   verifies EVERY song strictly against YouTube Music (with early exit as soon as targetCount is reached!),
     *   enforces exclusions / blocked artists / explicit / studio-only / language, and tops up cleanly via backup queries & RDAMVM radio.
     * - With AI OFF / quota cooldown / API error: seamlessly runs the smart non-AI engine with clear status reporting!
     */
    suspend fun buildAiPlaylistRich(
        config: AiPlaylistConfig,
        settings: AppSettings,
        likedContext: List<Track> = emptyList(),
        strictStyle: Boolean = false,
        excludeTrackIds: Set<String> = emptySet(),
        excludedArtists: Set<String> = emptySet()
    ): AiPlaylistBuildResult = withContext(Dispatchers.IO) {
        val isEn = settings.language == AppLanguage.ENGLISH
        val intent = AiPlaylistPrompts.analyzeIntent(config, isEn)
        val effectiveStrictStyle = strictStyle || intent.strictVibeOnly || intent.isSingleArtistRequest
        val targetCount = if (config.autoCountByAi) inferAutoTrackCount(intent.coreSearchPrompt) else config.targetCount.coerceIn(10, 50)
        val effectiveLikedContext = if (effectiveStrictStyle) emptyList() else likedContext
        val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(context)
        val freshExcludedIds = if (intent.freshDiscoveryOnly) likedContext.map { it.id }.toSet() else emptySet()
        val freshExcludedSigs = if (intent.freshDiscoveryOnly) likedContext.map { canonicalTrackSignature(it) }.toSet() else emptySet()
        val allExcludedIds = excludeTrackIds + skippedIds + freshExcludedIds
        val maxPerArtist = if (intent.isSingleArtistRequest) targetCount.coerceAtLeast(35) else 2
        val topSingleArtistWindow = if (intent.isSingleArtistRequest) 0 else 6

        fun matchesLanguagePref(t: Track): Boolean {
            return when (intent.effectiveLang) {
                "עברית" -> hasHebrewChars(t.title) || hasHebrewChars(t.artist)
                "אנגלית" -> !hasHebrewChars(t.title) && !hasHebrewChars(t.artist)
                else -> true
            }
        }

        fun isTrackAllowed(t: Track): Boolean {
            if (t.id in allExcludedIds) return false
            if (t.isPodcastOrAudiobook) return false
            if (!settings.allowExplicit && t.isExplicit) return false
            if (BlockedArtistsStore.isTrackBlocked(t)) return false
            if (excludedArtists.any { ex -> ex.isNotBlank() && t.artist.contains(ex, ignoreCase = true) }) return false
            if (AiPlaylistPrompts.matchesAnyExclusion(t.title, t.artist, intent.exclusions)) return false
            if (AiPlaylistPrompts.isUnwantedVersion(t.title, intent.coreSearchPrompt, intent.studioVersionsOnly)) return false
            if (freshExcludedSigs.isNotEmpty() && canonicalTrackSignature(t) in freshExcludedSigs) return false
            return true
        }

        var fallbackNote: String? = null

        // 1. Primary Cloud AI Studio Path
        if (aiClient.hasValidConfig(settings)) {
            val cooldownSec = AiQuotaSaverStore.ensureLoaded(context).cooldownSecondsRemaining()
            val quotaAllows = AiQuotaSaverStore.shouldCallAiApi(
                context,
                AiCallPriority.USER_EXPLICIT_WITH_FALLBACK,
                AiQuotaFeature.EXPLICIT_PLAYLIST
            )
            if (!quotaAllows) {
                fallbackNote = if (cooldownSec > 0) {
                    if (isEn) "API cooldown (${cooldownSec}s) • Smart Engine used" else "הגנת 429 (${cooldownSec}ש׳) • מנוע חכם"
                } else null
            } else {
                val bypassCache = strictStyle || excludeTrackIds.isNotEmpty() || intent.freshDiscoveryOnly
                val (aiPlan, aiErr) = runCatching {
                    requestAiSongPlan(
                        config = config,
                        intent = intent,
                        likedContext = effectiveLikedContext,
                        settings = settings,
                        strictStyle = effectiveStrictStyle,
                        bypassCache = bypassCache
                    )
                }.getOrElse { null to (it.message ?: "AI error") }

                if (aiPlan != null && aiPlan.songs.isNotEmpty()) {
                    val desiredCount = if (config.autoCountByAi) aiPlan.songs.size.coerceIn(15, 36) else targetCount
                    val verified = resolveVerifiedSongQueriesParallel(
                        songSpecs = aiPlan.songs.take((desiredCount + 14).coerceAtMost(60)),
                        desiredCount = desiredCount,
                        settings = settings,
                        intent = intent,
                        excludeTrackIds = allExcludedIds,
                        excludedArtists = excludedArtists,
                        excludedSigs = freshExcludedSigs
                    ).toMutableList()

                    // Auto top-up if strict verification filtered out unavailable/excluded tracks
                    if (verified.size < desiredCount) {
                        val seenIds = verified.map { it.id }.toMutableSet()
                        val seenSigs = verified.map { canonicalTrackSignature(it) }.toMutableSet()
                        val topUpBuckets = coroutineScope {
                            val qJobs = aiPlan.searchQueries.take(3).map { q ->
                                async { runCatching { searchTracks(q, settings, maxResults = 14) }.getOrDefault(emptyList()) }
                            }
                            val radJobs = verified.take(2).filter { it.id.length == 11 }.map { seed ->
                                async { runCatching { fetchYtMusicRadioTracks(seed.id, limit = 16) }.getOrDefault(emptyList()) }
                            }
                            qJobs.awaitAll().flatten() + radJobs.awaitAll().flatten()
                        }
                        for (cand in topUpBuckets) {
                            if (verified.size >= desiredCount) break
                            if (cand.id in seenIds || !isTrackAllowed(cand)) continue
                            if (!isLikelySingleSong(cand, intent.coreSearchPrompt)) continue
                            if (!matchesLanguagePref(cand)) continue
                            val sig = canonicalTrackSignature(cand)
                            if (!seenSigs.add(sig)) continue
                            seenIds.add(cand.id)
                            verified.add(cand)
                        }
                    }

                    if (verified.size >= 5) {
                        val orderedBase = if (strictStyle && !intent.isSingleArtistRequest) verified.shuffled() else verified
                        val sequenced = if (intent.isSingleArtistRequest) {
                            orderedBase.distinctBy { canonicalTrackSignature(it) }.take(desiredCount)
                        } else {
                            interleaveTracksByArtist(
                                orderedBase,
                                maxPerArtist = maxPerArtist,
                                topWindowSinglePerArtist = topSingleArtistWindow
                            ).take(desiredCount)
                        }

                        return@withContext AiPlaylistBuildResult(
                            title = aiPlan.title,
                            subtitle = aiPlan.subtitle.ifBlank { "${intent.coreSearchPrompt} • ${config.energyPref}" },
                            styleTag = aiPlan.styleTag,
                            tracks = sequenced,
                            poweredByAi = true,
                            fallbackNote = null
                        )
                    } else {
                        fallbackNote = if (isEn) "AI songs unavailable • Smart Engine used" else "חלק מהשירים לא נמצאו • הופעל מנוע חכם"
                    }
                } else if (!aiErr.isNullOrBlank()) {
                    fallbackNote = aiErr
                }
            }
        }

        // 2. Smart Non-AI Playlist Studio Engine (Respects intent, language, single-artist, exclusions & studio-only!)
        val (playlistTitle, styleTag, queries) = expandConfigIntoSmartQueries(
            config = config,
            intent = intent,
            likedContext = effectiveLikedContext,
            strictStyle = effectiveStrictStyle
        )
        val promptClean = intent.coreSearchPrompt
        val curated = mutableListOf<Track>()
        val seenIds = HashSet<String>()
        val seenSigs = HashSet<String>()

        fun addCandidate(t: Track, enforceLang: Boolean): Boolean {
            if (curated.size >= targetCount) return false
            if (t.id in seenIds || !isTrackAllowed(t)) return false
            if (!isLikelySingleSong(t, promptClean)) return false
            if (enforceLang && !matchesLanguagePref(t)) return false
            val sig = canonicalTrackSignature(t)
            if (!seenSigs.add(sig)) return false
            seenIds.add(t.id)
            curated.add(t)
            return true
        }

        // Phase A: Mine matching YouTube Music community playlists + parallel smart queries
        val (communityTracks, queryTracks) = coroutineScope {
            val plJob = async {
                if (intent.isSingleArtistRequest && intent.singleArtistName.isNotBlank()) {
                    return@async emptyList<Track>()
                }
                val plQuery = listOf(promptClean, if (intent.effectiveLang == "עברית") "ישראלי" else "").filter { it.isNotBlank() }.joinToString(" ")
                val commPls = runCatching { searchYtMusicPlaylistsByParam(plQuery, "EgeKAQQoAEABagoQAxAEEAkQChAF").take(2) }.getOrDefault(emptyList())
                commPls.map { rp ->
                    async { runCatching { fetchPlaylistTracks(rp.id, maxTracks = 24) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            val qJobs = queries.take(8).map { q ->
                async { runCatching { searchTracks(q, settings, maxResults = 14) }.getOrDefault(emptyList()) }
            }
            plJob.await() to qJobs.awaitAll().flatten()
        }

        val combinedPool = if (intent.isSingleArtistRequest) {
            queryTracks.distinctBy { it.id }
        } else {
            (queryTracks.shuffled() + communityTracks.shuffled()).distinctBy { it.id }
        }
        for (t in combinedPool) {
            if (curated.size >= targetCount) break
            addCandidate(t, enforceLang = true)
        }

        // Phase B: Expand via real RDAMVM radio seeded from the top 2 matched tracks
        if (curated.size < targetCount && curated.isNotEmpty() && !intent.isSingleArtistRequest) {
            val radioExtra = coroutineScope {
                curated.take(2).filter { it.id.length == 11 }.map { seed ->
                    async { runCatching { fetchYtMusicRadioTracks(seed.id, limit = 18) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            for (t in radioExtra) {
                if (curated.size >= targetCount) break
                addCandidate(t, enforceLang = true)
            }
        }

        // Phase C: Relax language filter ONLY if strict language yielded too few results
        if (curated.size < (targetCount / 2).coerceAtLeast(6)) {
            for (t in combinedPool) {
                if (curated.size >= targetCount) break
                addCandidate(t, enforceLang = false)
            }
        }

        val finalSequenced = if (intent.isSingleArtistRequest) {
            curated.take(targetCount)
        } else {
            interleaveTracksByArtist(curated, maxPerArtist = maxPerArtist, topWindowSinglePerArtist = topSingleArtistWindow).take(targetCount)
        }
        val fallbackSub = if (isEn) "${intent.coreSearchPrompt} • ${config.energyPref}" else "${intent.coreSearchPrompt} • ${config.energyPref} • ${config.eraPref}"
        AiPlaylistBuildResult(
            title = playlistTitle,
            subtitle = fallbackSub,
            styleTag = styleTag,
            tracks = finalSequenced,
            poweredByAi = false,
            fallbackNote = fallbackNote
        )
    }

    /**
     * Resolves AI-curated "Artist - Song" entries in parallel batches with strict title/artist verification,
     * early exit once desiredCount is met, and full respect for exclusions, blocked artists & studio-only mode!
     */
    private suspend fun resolveVerifiedSongQueriesParallel(
        songSpecs: List<String>,
        desiredCount: Int,
        settings: AppSettings,
        intent: AiPlaylistIntent,
        excludeTrackIds: Set<String>,
        excludedArtists: Set<String>,
        excludedSigs: Set<String>
    ): List<Track> {
        val verified = mutableListOf<Track>()
        val seenIds = HashSet<String>()
        val seenSigs = HashSet<String>(excludedSigs)

        for (batch in songSpecs.chunked(5)) {
            if (verified.size >= desiredCount) break
            val picks = coroutineScope {
                batch.map { rawSpec ->
                    async {
                        val cleaned = AiPlaylistPrompts.cleanSongEntry(rawSpec)
                            ?: rawSpec.replace(Regex("^\\d+[.)\\s-]+"), "").trim()
                        if (cleaned.length < 3) return@async null
                        val sep = listOf(" - ", " – ", " — ").firstOrNull { cleaned.contains(it) }
                        val wantArtist = if (sep != null) cleaned.substringBefore(sep).trim() else ""
                        val wantTitleRaw = if (sep != null) cleaned.substringAfter(sep).trim() else cleaned
                        // Strip "(feat. ...)" / "(ft. ...)" so featured-artist formatting differences never cause false rejections
                        val wantTitleClean = wantTitleRaw
                            .replace(Regex("\\s*[\\(\\[](?:feat\\.?|ft\\.?|with|prod\\.?)[^)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE), "")
                            .trim()
                            .ifBlank { wantTitleRaw }
                        val primaryArtist = wantArtist.split(",", "&", "feat.", "ft.", " x ", ignoreCase = true).first().trim()
                        val query = "$primaryArtist $wantTitleClean".trim()

                        val candidates = runCatching { searchTracks(query, settings, maxResults = 5) }.getOrDefault(emptyList())
                        if (candidates.isEmpty()) return@async null

                        val wantTitleTokens = tokenizeMatchText(wantTitleClean)
                        val wantArtistTokens = tokenizeMatchText(primaryArtist.ifBlank { wantArtist })

                        candidates.mapNotNull { cand ->
                            if (cand.id in excludeTrackIds || cand.isPodcastOrAudiobook) return@mapNotNull null
                            if (!settings.allowExplicit && cand.isExplicit) return@mapNotNull null
                            if (BlockedArtistsStore.isTrackBlocked(cand)) return@mapNotNull null
                            if (excludedArtists.any { ex -> ex.isNotBlank() && cand.artist.contains(ex, ignoreCase = true) }) return@mapNotNull null
                            if (AiPlaylistPrompts.matchesAnyExclusion(cand.title, cand.artist, intent.exclusions)) return@mapNotNull null
                            if (AiPlaylistPrompts.isUnwantedVersion(cand.title, intent.coreSearchPrompt, intent.studioVersionsOnly)) return@mapNotNull null
                            if (!isLikelySingleSong(cand, query)) return@mapNotNull null

                            val cTitleLow = cand.title.lowercase()
                            val cArtistLow = cand.artist.lowercase()
                            val cCombined = "$cTitleLow $cArtistLow"

                            // Match title primarily against cand.title (preventing unrelated songs by same artist hijacking score)
                            val tDirectHits = wantTitleTokens.count { tok -> cTitleLow.contains(tok) }
                            val tCombinedHits = wantTitleTokens.count { tok -> cCombined.contains(tok) }
                            val tDirectRatio = if (wantTitleTokens.isEmpty()) 0.7f else tDirectHits.toFloat() / wantTitleTokens.size.toFloat()
                            val tCombinedRatio = if (wantTitleTokens.isEmpty()) 0.7f else tCombinedHits.toFloat() / wantTitleTokens.size.toFloat()
                            val tScore = (tDirectRatio * 0.75f + tCombinedRatio * 0.25f)
                            if (wantTitleTokens.isNotEmpty() && tCombinedRatio < 0.45f) return@mapNotNull null

                            val aDirectHits = wantArtistTokens.count { tok -> cArtistLow.contains(tok) }
                            val aCombinedHits = wantArtistTokens.count { tok -> cCombined.contains(tok) }
                            val aDirectRatio = if (wantArtistTokens.isEmpty()) 0.8f else aDirectHits.toFloat() / wantArtistTokens.size.toFloat()
                            val aCombinedRatio = if (wantArtistTokens.isEmpty()) 0.8f else aCombinedHits.toFloat() / wantArtistTokens.size.toFloat()
                            val aScore = (aDirectRatio * 0.70f + aCombinedRatio * 0.30f)
                            if (wantArtistTokens.isNotEmpty() && aCombinedRatio == 0f && tDirectRatio < 0.85f) return@mapNotNull null

                            val langBonus = when (intent.effectiveLang) {
                                "עברית" -> if (hasHebrewChars(cand.title) || hasHebrewChars(cand.artist)) 0.16f else -0.14f
                                "אנגלית" -> if (!hasHebrewChars(cand.title) && !hasHebrewChars(cand.artist)) 0.16f else -0.22f
                                else -> 0f
                            }
                            cand to (tScore * 0.62f + aScore * 0.38f + langBonus)
                        }.maxByOrNull { it.second }?.takeIf { it.second >= 0.44f }?.first
                    }
                }.awaitAll()
            }

            picks.filterNotNull().forEach { trk ->
                if (verified.size >= desiredCount) return@forEach
                val sig = canonicalTrackSignature(trk)
                if (seenIds.add(trk.id) && seenSigs.add(sig)) {
                    verified.add(trk)
                }
            }
        }
        return verified
    }

    private fun inferAutoTrackCount(prompt: String): Int {
        val l = prompt.lowercase()
        val explicitNum = Regex("\\b([1-4]\\d|50|[6-9])\\b").find(l)?.value?.toIntOrNull()
        if (explicitNum != null) return explicitNum.coerceIn(8, 50)
        return when {
            l.contains("נסיעה") || l.contains("road") || l.contains("מסיבה") || l.contains("party") || l.contains("לימודים") || l.contains("study") -> 30
            l.contains("אימון") || l.contains("workout") || l.contains("gym") || l.contains("ריצה") -> 24
            l.contains("שינה") || l.contains("sleep") || l.contains("שבת") || l.contains("רגוע") -> 20
            else -> 22
        }
    }

    private fun expandConfigIntoSmartQueries(
        config: AiPlaylistConfig,
        intent: AiPlaylistIntent,
        likedContext: List<Track>,
        strictStyle: Boolean = false
    ): Triple<String, String, List<String>> {
        val prompt = intent.coreSearchPrompt.trim()
        val lower = prompt.lowercase()
        val isHeb = intent.effectiveLang == "עברית" || (intent.effectiveLang == "משולב" && prompt.any { it in '\u0590'..'\u05FF' })
        val isEng = intent.effectiveLang == "אנגלית" || intent.effectiveLang == "משולב"
        val eraSuffix = when (config.eraPref) {
            "חדש (2024+)" -> " 2025 2026"
            "2010s" -> " 2010s hits"
            "קלאסיקות" -> " classic hits"
            else -> ""
        }
        val energySuffix = when (config.energyPref) {
            "אנרגטי" -> " upbeat energy"
            "רגוע" -> " chill acoustic"
            else -> ""
        }

        val queries = mutableListOf<String>()
        var styleTag = "MIX"

        if (intent.isSingleArtistRequest && intent.singleArtistName.isNotBlank()) {
            val a = intent.singleArtistName
            styleTag = if (hasHebrewChars(a)) "IL" else "HITS"
            queries += listOf(
                "$a top songs$eraSuffix".trim(),
                "$a greatest hits",
                "$a official audio",
                "$a best tracks",
                "$a album songs"
            )
        } else when {
            lower.contains("פוקוס") || lower.contains("לימודים") || lower.contains("ריכוז") || lower.contains("focus") || lower.contains("study") || lower.contains("lofi") || lower.contains("synthwave") -> {
                styleTag = "FOCUS"
                queries += listOf("lofi hip hop chill beats", "synthwave chill instrumental", "ambient study music", "Tycho Bonobo instrumental", "calm piano focus beats")
            }
            lower.contains("אימון") || lower.contains("כושר") || lower.contains("ריצה") || lower.contains("חדר כושר") || lower.contains("workout") || lower.contains("gym") -> {
                styleTag = "GYM"
                if (isHeb) queries += listOf("נועה קירל קצבי", "טונה", "סטטיק", "אודיה", "רביד פלוטניק", "עומר אדם קצבי", "פול טראנק")
                if (isEng) queries += listOf("Eminem workout", "Kanye West Stronger", "Travis Scott FEIN", "The Weeknd Blinding Lights", "Imagine Dragons Believer", "David Guetta workout", "Linkin Park workout")
            }
            lower.contains("נסיעה") || lower.contains("כביש") || lower.contains("אוטו") || lower.contains("דרייב") || lower.contains("drive") || lower.contains("road") -> {
                styleTag = "DRIVE"
                if (isHeb) queries += listOf("עומר אדם נסיעה", "עדן חסון", "עידן רייכל", "טונה", "חנן בן ארי", "אושר כהן")
                if (isEng) queries += listOf("The Weeknd night drive", "Arctic Monkeys", "Kavinsky synthwave", "Calvin Harris", "Coldplay drive", "Post Malone hits")
            }
            lower.contains("לילה") || lower.contains("רגוע") || lower.contains("שינה") || lower.contains("שקט") || lower.contains("צ'יל") || lower.contains("chill") || lower.contains("r&b") || lower.contains("acoustic") -> {
                styleTag = "CHILL"
                if (isHeb) queries += listOf("עידן רייכל", "ישי ריבו", "נתן גושן", "אביתר בנאי", "יסמין מועלם", "אמיר דדון")
                if (isEng) queries += listOf("Frank Ocean chill", "Billie Eilish slow", "Lana Del Rey", "Cigarettes After Sex", "Daniel Caesar R&B", "SZA chill", "Khalid chill")
            }
            lower.contains("מסיבה") || lower.contains("קלאב") || lower.contains("ריקוד") || lower.contains("party") || lower.contains("dance") || lower.contains("club") -> {
                styleTag = "EDM"
                if (isHeb) queries += listOf("עומר אדם מסיבה", "עדן בן זקן", "אנה זק", "אושר כהן", "פאר טסי", "איתי לוי")
                if (isEng) queries += listOf("Dua Lipa dance", "Calvin Harris hits", "David Guetta hits", "Pitbull party", "Rihanna club", "Lady Gaga dance")
            }
            lower.contains("עצוב") || lower.contains("שבור") || lower.contains("בלד") || lower.contains("געגוע") || lower.contains("sad") -> {
                styleTag = "DEEP"
                if (isHeb) queries += listOf("אביב גפן", "חנן בן ארי", "עדן חסון בלדות", "אייל גולן בלדות", "שלמה ארצי", "נתן גושן")
                if (isEng) queries += listOf("Adele ballads", "Lewis Capaldi", "Olivia Rodrigo sad", "Coldplay Fix You", "Sam Smith sad", "Billie Eilish sad")
            }
            lower.contains("רוק") || lower.contains("rock") || lower.contains("מטאל") -> {
                styleTag = "ROCK"
                if (isHeb) queries += listOf("היהודים", "משינה", "מרסדס בנד", "מוניקה סקס", "ברי סחרוף", "איפה הילד")
                if (isEng) queries += listOf("Linkin Park", "Arctic Monkeys", "Queen greatest hits", "Nirvana", "Red Hot Chili Peppers", "Green Day", "Foo Fighters")
            }
            lower.contains("ראפ") || lower.contains("היפ") || lower.contains("rap") || lower.contains("hip hop") || lower.contains("טראפ") -> {
                styleTag = "RAP"
                if (isHeb) queries += listOf("רביד פלוטניק", "טונה", "ג'ימבו ג'יי", "שחר סאול", "נורוז", "פלד", "יסמין מועלם")
                if (isEng) queries += listOf("Kendrick Lamar", "Drake hits", "Travis Scott", "21 Savage", "Metro Boomin", "Future rap", "Eminem")
            }
            lower.contains("מזרחית") || lower.contains("ים תיכוני") || lower.contains("חפלה") || lower.contains("שמח") -> {
                styleTag = "IL"
                queries += listOf("אייל גולן$eraSuffix", "עומר אדם$eraSuffix", "פאר טסי$eraSuffix", "אושר כהן$eraSuffix", "עדן חסון$eraSuffix", "איתי לוי$eraSuffix", "משה פרץ", "עדן בן זקן")
            }
            lower.contains("ישראלי") || lower.contains("שבת") || lower.contains("נוסטלגיה") || lower.contains("israeli") -> {
                styleTag = "IL"
                queries += listOf("עומר אדם$eraSuffix", "עדן חסון$eraSuffix", "פאר טסי$eraSuffix", "אושר כהן$eraSuffix", "אודיה$eraSuffix", "איתי לוי", "עידן רייכל", "שלמה ארצי")
            }
            lower.contains("אנימה") || lower.contains("anime") || lower.contains("גיימינג") || lower.contains("gaming") || lower.contains("phonk") -> {
                styleTag = "OST"
                queries += listOf("Arcane soundtrack", "YOASOBI anime", "LiSA anime", "Cyberpunk Edgerunners soundtrack", "Imagine Dragons Enemy", "phonk gaming")
            }
            else -> {
                queries += listOf(
                    "$prompt$eraSuffix$energySuffix".trim(),
                    "$prompt top songs",
                    "$prompt hits$eraSuffix".trim(),
                    "$prompt similar artists",
                    "$prompt best tracks"
                )
            }
        }
        if (!strictStyle && !intent.isSingleArtistRequest) {
            likedContext
                .filter { t ->
                    when (intent.effectiveLang) {
                        "עברית" -> hasHebrewChars(t.title) || hasHebrewChars(t.artist)
                        "אנגלית" -> !hasHebrewChars(t.title) && !hasHebrewChars(t.artist)
                        else -> true
                    }
                }
                .map { lyricsEngine.cleanArtist(it.artist) }
                .filter { it.length >= 2 && !AiPlaylistPrompts.matchesAnyExclusion("", it, intent.exclusions) }
                .distinct()
                .take(2)
                .forEach { fav -> queries.add("$fav$energySuffix".trim()) }
        }
        val cleanTitle = AiPlaylistPrompts.sanitizeTitle(
            if (intent.isSingleArtistRequest && intent.singleArtistName.isNotBlank()) intent.singleArtistName else prompt,
            if (intent.effectiveLang == "אנגלית") "Personal Mix" else "מיקס אישי"
        )
        return Triple(cleanTitle, styleTag, queries.distinct())
    }

    private suspend fun requestAiSongPlan(
        config: AiPlaylistConfig,
        intent: AiPlaylistIntent,
        likedContext: List<Track>,
        settings: AppSettings,
        strictStyle: Boolean = false,
        bypassCache: Boolean = false
    ): Pair<AiPlaylistPlanData?, String?> {
        val isEn = settings.language == AppLanguage.ENGLISH
        val countKey = if (config.autoCountByAi) "auto" else config.targetCount.toString()
        val tasteSig = if (strictStyle) "strict" else likedContext.take(4).joinToString(",") { it.id }.hashCode().toString()
        val cacheKey = "ai_pl_v3_${intent.cleanPrompt.lowercase()}_${countKey}_${intent.effectiveLang}_${config.energyPref}_${config.eraPref}_${tasteSig}_$isEn"

        val cachedJson = if (bypassCache) null else AiQuotaSaverStore.readDiskCache(context, cacheKey, maxAgeHours = 6L)
        var apiError: String? = null
        val text = if (!cachedJson.isNullOrBlank()) {
            cachedJson
        } else {
            val sysPrompt = AiPlaylistPrompts.buildCustomPlaylistPrompt(config, likedContext, isEn, strictStyle = strictStyle)
            val (rawResp, err) = aiClient.generateText(sysPrompt, settings, expectJson = true, maxTokens = 3200, temperature = 0.55)
            apiError = err
            AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
            rawResp
        }
        if (text.isNullOrBlank()) return null to apiError

        val parsed = AiPlaylistPrompts.parseOrRecoverPlaylistJson(text)
            ?: return null to (if (isEn) "AI response was malformed" else "תשובת ה-AI לא הייתה תקינה")

        val fallbackTitle = intent.coreSearchPrompt.split(" ").take(3).joinToString(" ")
            .ifBlank { if (isEn) "Personal Mix" else "מיקס אישי" }
        val title = AiPlaylistPrompts.sanitizeTitle(parsed.optString("title"), fallbackTitle)
        val subtitle = AiPlaylistPrompts.sanitizeSubtitle(parsed.optString("subtitle"), "")
        val styleTag = AiPlaylistPrompts.sanitizeTag(parsed.optString("styleTag", "MIX"))

        val rawQueries = mutableListOf<String>()
        parsed.optJSONArray("searchQueries")?.let { qArr ->
            for (i in 0 until qArr.length().coerceAtMost(5)) {
                rawQueries.add(qArr.optString(i))
            }
        }
        val backupQueries = AiPlaylistPrompts.sanitizeSearchQueries(rawQueries, intent.coreSearchPrompt)

        val songsArr = parsed.optJSONArray("songs") ?: return null to apiError
        val rawSongs = buildList {
            for (i in 0 until songsArr.length()) {
                val rawEl = songsArr.opt(i) ?: continue
                val formatted = when (rawEl) {
                    is JSONObject -> {
                        val a = rawEl.optString("artist").trim()
                        val t = rawEl.optString("title").ifBlank { rawEl.optString("song") }.trim()
                        if (a.isNotBlank() && t.isNotBlank()) "$a - $t" else t.ifBlank { a }
                    }
                    else -> rawEl.toString().trim()
                }
                if (formatted.length >= 3) add(formatted)
            }
        }
        val cleanedSongs = AiPlaylistPrompts.dedupeAndSpaceSongs(
            rawSongs = rawSongs,
            maxPerArtist = if (intent.isSingleArtistRequest) 60 else 2,
            targetCount = 60
        )
        if (cleanedSongs.isEmpty()) return null to apiError

        // ONLY cache valid, parsed plans with >= 5 real songs (fixes caching malformed/empty responses for 72h!)
        if (cachedJson.isNullOrBlank() && !bypassCache && cleanedSongs.size >= 5) {
            AiQuotaSaverStore.writeDiskCache(context, cacheKey, parsed.toString())
        }
        return AiPlaylistPlanData(title, subtitle, styleTag, backupQueries, cleanedSongs) to null
    }

    // ---------- 5. Multi-Provider AI Lyrics Translation ----------
    suspend fun translateLyrics(
        lines: List<LyricLine>,
        targetLanguage: LyricsLanguage,
        settings: AppSettings
    ): Pair<List<LyricLine>?, String?> = withContext(Dispatchers.IO) {
        if (!aiClient.hasValidConfig(settings)) {
            return@withContext null to "הזן מפתח API בהגדרות ← בינה מלאכותית"
        }
        if (lines.isEmpty()) return@withContext null to "אין מילים לתרגום"

        val result = lines.toMutableList()
        val batchSize = 75
        var offset = 0
        var translatedCount = 0

        while (offset < lines.size) {
            val end = (offset + batchSize).coerceAtMost(lines.size)
            val slice = lines.subList(offset, end)
            val numberedInput = slice.mapIndexed { idx, l -> "$idx|${l.text.replace("\n", " ")}" }.joinToString("\n")
            val batchCacheKey = "tr_lyr_${targetLanguage.name}_$numberedInput"
            val cachedOutput = AiQuotaSaverStore.readDiskCache(context, batchCacheKey, maxAgeHours = 720L)

            val rawOutput: String?
            if (!cachedOutput.isNullOrBlank()) {
                rawOutput = cachedOutput
            } else {
                val prompt = """
                    Translate each numbered song lyric line naturally into ${targetLanguage.apiName}.
                    Keep the exact line index and pipe format: INDEX|TRANSLATED_LINE
                    Do not add explanations, markdown, or extra lines.
                    
                    $numberedInput
                """.trimIndent()

                val (apiOutput, err) = aiClient.generateText(prompt, settings, expectJson = false, maxTokens = 2600)
                AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
                if (apiOutput.isNullOrBlank()) {
                    return@withContext null to (err ?: "שגיאה בתרגום המילים")
                }
                AiQuotaSaverStore.writeDiskCache(context, batchCacheKey, apiOutput)
                rawOutput = apiOutput
            }

            val cleanedLines = rawOutput
                .replace("```", "")
                .lines()
                .map { it.trim() }
                .filter { it.isNotBlank() }

            val parsedMap = mutableMapOf<Int, String>()
            val numRegex = Regex("^(\\d+)\\s*[|:\\-]\\s*(.+)$")
            cleanedLines.forEach { l ->
                val m = numRegex.find(l)
                if (m != null) {
                    val idx = m.groupValues[1].toIntOrNull()
                    val txt = m.groupValues[2].trim()
                    if (idx != null && idx in slice.indices && txt.isNotBlank()) {
                        parsedMap[idx] = txt
                    }
                }
            }

            for (i in slice.indices) {
                val tr = parsedMap[i] ?: cleanedLines.getOrNull(i)?.substringAfter("|", "")?.trim()?.takeIf { it.isNotBlank() }
                if (!tr.isNullOrBlank()) {
                    result[offset + i] = result[offset + i].copy(translatedText = tr)
                    translatedCount++
                }
            }
            offset = end
        }

        if (translatedCount == 0) null to "לא הצלחנו לפענח את התרגום — נסה שוב"
        else result.toList() to null
    }

    // ---------- 6. Delegated 8-Source + Verified YouTube Music Original-Language & Mixed-Script Lyrics Engine ----------
    suspend fun fetchSyncedLyrics(
        track: Track,
        manualOverrideQuery: String? = null,
        offlineOnly: Boolean = false,
        settings: AppSettings? = null,
        forceRefresh: Boolean = false,
        excludedProviders: Set<LyricsSourceProvider> = emptySet()
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        val raw = lyricsEngine.fetchSongLyrics(track, manualOverrideQuery, offlineOnly, forceRefresh, excludedProviders)
        if (raw.isEmpty()) return@withContext raw
        ensureOriginalNativeScripts(track, raw, offlineOnly, settings)
    }

    private fun hasNonLatinNativeScript(text: String): Boolean = text.any { ch ->
        ch in '\u0590'..'\u05FF' || // Hebrew
            ch in '\u0600'..'\u06FF' || // Arabic
            ch in '\u0400'..'\u04FF' || // Cyrillic
            ch in '\u0370'..'\u03FF' || // Greek
            ch in '\u3040'..'\u30FF' || // Hiragana / Katakana
            ch in '\u4E00'..'\u9FFF' || // CJK
            ch in '\uAC00'..'\uD7AF'    // Hangul
    }

    private fun hasBilingualSlashFormat(lines: List<LyricLine>): Boolean {
        val nonEmpty = lines.filter { it.text.trim().length >= 8 }
        if (nonEmpty.size < 3) return false
        val slashCount = nonEmpty.count { l ->
            val t = l.text
            val sep = when {
                t.contains(" / ") -> " / "
                t.contains(" | ") -> " | "
                else -> null
            }
            if (sep == null) false
            else {
                val left = t.substringBefore(sep).trim()
                val right = t.substringAfter(sep).trim()
                left.length >= 4 && right.length >= 4 && !left.equals(right, ignoreCase = true)
            }
        }
        return slashCount >= 2 && (slashCount.toFloat() / nonEmpty.size.toFloat()) >= 0.16f
    }

    private fun hasRomanizedHebrewLines(lines: List<LyricLine>): Boolean {
        val latinLines = lines.map { it.text.trim() }.filter { it.length >= 6 && !hasNonLatinNativeScript(it) }
        if (latinLines.size < 3) return false
        val combined = latinLines.joinToString(" ").lowercase()
        val markers = listOf(
            Regex("\\bani\\s+(lo|ba|be|me|ro|yo|oh|sh|ze|zo|po|sham|rak|kol)"),
            Regex("\\b(ahava|sheli|shelach|shelcha|otach|otcha|oti|batzel|ba'afela|halev|balev|laila|yom|achshav|tamid|rak\\s+at|eich\\s+|ech\\s+)\\b"),
            Regex("\\b(hish'art|re'ila|ze\\s+lo|zo\\s+ahava|lo\\s+yodea|lo\\s+yodaat|kol\\s+halaila|im\\s+at|im\\s+ata|al\\s+tich)\\b"),
            Regex("\\b[a-z]{2,5}'[a-z]{2,6}\\b")
        )
        var score = 0
        for (idx in markers.indices) {
            val hits = markers[idx].findAll(combined).count()
            score += if (idx < 3) hits * 2 else (hits / 3)
        }
        return score >= 4
    }

    private fun stripInlineSlashTranslationsKeepingNative(lines: List<LyricLine>): Pair<List<LyricLine>, Boolean> {
        var strippedPureLatinSlash = false
        val cleaned = lines.map { line ->
            val raw = line.text.trim()
            val sep = when {
                raw.contains(" / ") -> " / "
                raw.contains(" | ") -> " | "
                else -> null
            } ?: return@map line
            val left = raw.substringBefore(sep).trim()
            val right = raw.substringAfter(sep).trim()
            if (left.length < 3 || right.length < 3) return@map line

            val leftNative = hasNonLatinNativeScript(left)
            val rightNative = hasNonLatinNativeScript(right)
            when {
                leftNative && !rightNative -> line.copy(text = left)
                rightNative && !leftNative -> line.copy(text = right)
                else -> {
                    // Both sides are Latin (e.g. "Michelle zo ahava re'ila / Michelle, it's a toxic love") -> keep originally sung left side
                    strippedPureLatinSlash = true
                    line.copy(text = left)
                }
            }
        }
        return cleaned to strippedPureLatinSlash
    }

    private suspend fun ensureOriginalNativeScripts(
        track: Track,
        rawLines: List<LyricLine>,
        offlineOnly: Boolean,
        settings: AppSettings?
    ): List<LyricLine> {
        val hadSlash = hasBilingualSlashFormat(rawLines)
        val (preCleaned, hadLatinSlash) = if (hadSlash) {
            stripInlineSlashTranslationsKeepingNative(rawLines)
        } else {
            rawLines to false
        }

        val needsRestore = hadLatinSlash || hasRomanizedHebrewLines(preCleaned)
        if (!needsRestore) return preCleaned

        val cacheKey = "native_script_lyr_v1_${track.id}_${preCleaned.size}"
        val cachedNative = AiQuotaSaverStore.readDiskCache(context, cacheKey, maxAgeHours = 720L)
        if (!cachedNative.isNullOrBlank()) {
            val restoredFromDisk = applyIndexedLineMapping(preCleaned, cachedNative)
            if (restoredFromDisk != null && restoredFromDisk.any { hasNonLatinNativeScript(it.text) }) {
                return restoredFromDisk
            }
        }

        if (offlineOnly) return preCleaned

        // 1. If configured AI API is available, restore every romanized language 1:1 while preserving 100% of exact LRC timestamps!
        if (settings != null && aiClient.hasValidConfig(settings) &&
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.USER_EXPLICIT_WITH_FALLBACK, AiQuotaFeature.EXPLICIT_PLAYLIST)
        ) {
            val aiRestored = runCatching { restoreMixedLanguageScriptsWithAi(track, rawLines, preCleaned, settings, cacheKey) }.getOrNull()
            if (!aiRestored.isNullOrEmpty() && aiRestored.any { hasNonLatinNativeScript(it.text) }) {
                return aiRestored
            }
        }

        // 2. YouTube Music native lyrics are STRICTLY LAST RESORT and NEVER overwrite real synced LRC timestamps
        //    (only used when base lyrics are unsynced plain lines OR exact 1:1 line count match)!
        val baseHasRealSync = preCleaned.size >= 3 && run {
            val d1 = preCleaned[1].timeMs - preCleaned[0].timeMs
            val d2 = preCleaned[2].timeMs - preCleaned[1].timeMs
            !(d1 == d2 && d1 in listOf(3200L, 3400L, 3500L))
        }
        if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
            val ytmNativeLines = runCatching { fetchYouTubeMusicOfficialNativeLyrics(track.id) }.getOrDefault(emptyList())
            if (ytmNativeLines.size >= 4 && ytmNativeLines.any { hasNonLatinNativeScript(it) }) {
                if (!baseHasRealSync || ytmNativeLines.size == preCleaned.size) {
                    val aligned = alignNativeLinesToSyncedTimestamps(preCleaned, ytmNativeLines)
                    if (aligned.isNotEmpty()) return aligned
                }
            }
        }

        return preCleaned
    }

    private fun fetchYouTubeMusicOfficialNativeLyrics(videoId: String): List<String> {
        val nextBody = JSONObject().apply {
            put("videoId", videoId)
            put("isAudioOnly", true)
            put("context", ytMusicContext())
        }
        val nextReq = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(nextBody.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        val lyricsBrowseId = fastProxyClient.newCall(nextReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val raw = resp.body?.string() ?: return emptyList()
            Regex("\"browseId\"\\s*:\\s*\"(MPLYt[^\"]+)\"").find(raw)?.groupValues?.get(1)
        } ?: return emptyList()

        val browseRoot = fetchYtMusicBrowseJson(lyricsBrowseId) ?: return emptyList()
        val foundTexts = mutableListOf<String>()
        fun scanLyricsText(node: Any?) {
            if (node == null) return
            when (node) {
                is JSONObject -> {
                    if (node.has("musicDescriptionShelfRenderer")) {
                        val desc = extractRunsText(node.optJSONObject("musicDescriptionShelfRenderer")?.optJSONObject("description"))
                        if (desc.length >= 40) foundTexts.add(desc)
                        return
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) scanLyricsText(node.opt(keys.next()))
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) scanLyricsText(node.opt(i))
                }
            }
        }
        scanLyricsText(browseRoot)
        val full = foundTexts.maxByOrNull { it.length } ?: return emptyList()
        return full.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("[") && !it.endsWith("]") }
    }

    private fun alignNativeLinesToSyncedTimestamps(
        syncedBase: List<LyricLine>,
        nativeLines: List<String>
    ): List<LyricLine> {
        if (syncedBase.isEmpty() || nativeLines.isEmpty()) return emptyList()
        val template = syncedBase.first()
        val hasRealTimestamps = syncedBase.last().timeMs > syncedBase.first().timeMs + 2_000L

        if (nativeLines.size == syncedBase.size) {
            return syncedBase.mapIndexed { idx, base ->
                base.copy(text = nativeLines[idx], translatedText = null)
            }
        }
        if (!hasRealTimestamps) {
            return nativeLines.mapIndexed { idx, txt ->
                template.copy(timeMs = idx * 3_500L, text = txt, translatedText = null)
            }
        }

        // Proportionally map synced timeline across official native lines so every language displays in its native script
        val firstMs = syncedBase.first().timeMs.coerceAtLeast(0L)
        val lastMs = syncedBase.last().timeMs.coerceAtLeast(firstMs + 10_000L)
        val span = (lastMs - firstMs).coerceAtLeast(1_000L)
        val denom = (nativeLines.size - 1).coerceAtLeast(1)
        return nativeLines.mapIndexed { idx, txt ->
            val mappedTime = firstMs + (span * idx) / denom
            template.copy(timeMs = mappedTime, text = txt, translatedText = null)
        }
    }

    private suspend fun restoreMixedLanguageScriptsWithAi(
        track: Track,
        originalWithSlash: List<LyricLine>,
        preCleaned: List<LyricLine>,
        settings: AppSettings,
        cacheKey: String
    ): List<LyricLine>? {
        val result = preCleaned.toMutableList()
        val fullSerialized = StringBuilder()
        val batchSize = 65
        var offset = 0
        var restoredAny = false

        while (offset < originalWithSlash.size) {
            val end = (offset + batchSize).coerceAtMost(originalWithSlash.size)
            val slice = originalWithSlash.subList(offset, end)
            val numberedInput = slice.mapIndexed { idx, l -> "$idx|${l.text.replace("\n", " ")}" }.joinToString("\n")

            val prompt = """
                You are a multilingual song lyrics script restorer for "${track.title}" by "${track.artist}".
                Each numbered line below may contain romanized/transliterated text AND/OR an inline English translation after " / " or " | ".
                Restore EVERY line to the EXACT originally sung words, writing EACH language in its OWN native script:
                - Hebrew words -> Hebrew alphabet (עברית), e.g. "Michelle zo ahava re'ila / Michelle, it's a toxic love" -> "Michelle זו אהבה רעילה" or "מישל זו אהבה רעילה"
                - French words -> French with proper accents (Français)
                - English words -> English
                - Arabic words -> Arabic script (العربية), Russian -> Кириллица, Japanese -> 日本語, Korean -> 한국어
                STRICT RULES:
                1. NEVER translate a language into another language! Keep every language as originally sung in the song, just in its proper native alphabet.
                2. REMOVE all inline translations (after " / " or " | ").
                3. Output ONLY lines in exact format: INDEX|RESTORED_LINE (no markdown, no explanations).

                $numberedInput
            """.trimIndent()

            val (apiOut, err) = aiClient.generateText(prompt, settings, expectJson = false, maxTokens = 2600)
            AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
            if (apiOut.isNullOrBlank()) return null

            val parsed = parseIndexedLines(apiOut, slice.size)
            for (i in slice.indices) {
                val restored = parsed[i]?.takeIf { it.isNotBlank() } ?: preCleaned[offset + i].text
                result[offset + i] = result[offset + i].copy(text = restored, translatedText = null)
                if (hasNonLatinNativeScript(restored)) restoredAny = true
                fullSerialized.append(offset + i).append('|').append(restored).append('\n')
            }
            offset = end
        }

        if (restoredAny) {
            AiQuotaSaverStore.writeDiskCache(context, cacheKey, fullSerialized.toString())
            return result.toList()
        }
        return null
    }

    private fun parseIndexedLines(rawOutput: String, expectedSize: Int): Map<Int, String> {
        val cleanedLines = rawOutput.replace("```", "").lines().map { it.trim() }.filter { it.isNotBlank() }
        val map = mutableMapOf<Int, String>()
        val numRegex = Regex("^(\\d+)\\s*[|:\\-]\\s*(.+)$")
        cleanedLines.forEach { l ->
            val m = numRegex.find(l)
            if (m != null) {
                val idx = m.groupValues[1].toIntOrNull()
                val txt = m.groupValues[2].trim()
                if (idx != null && idx in 0 until expectedSize && txt.isNotBlank()) {
                    map[idx] = txt
                }
            }
        }
        return map
    }

    private fun applyIndexedLineMapping(base: List<LyricLine>, serialized: String): List<LyricLine>? {
        val map = parseIndexedLines(serialized, base.size)
        if (map.isEmpty()) return null
        return base.mapIndexed { idx, line ->
            val txt = map[idx]?.takeIf { it.isNotBlank() } ?: line.text
            line.copy(text = txt, translatedText = null)
        }
    }

    suspend fun fetchPodcastTranscript(
        track: Track,
        offlineOnly: Boolean = false
    ): List<LyricLine> = lyricsEngine.fetchPodcastTranscript(track, offlineOnly)

    // ---------- 7. OpenSubsonic & Clean Local Audio ----------
    suspend fun testSubsonicConnection(settings: AppSettings): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (settings.subsonicUrl.isBlank()) return@withContext false to "יש להזין כתובת שרת"
        runCatching {
            val base = settings.subsonicUrl.trimEnd('/')
            val auth = buildSubsonicAuth(settings.subsonicUser, settings.subsonicPass)
            fastProxyClient.newCall(Request.Builder().url("$base/rest/ping.view?$auth").build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false to "שגיאת HTTP ${resp.code}"
                val ok = JSONObject(resp.body?.string() ?: "").optJSONObject("subsonic-response")?.optString("status") == "ok"
                if (ok) true to "חיבור לשרת Lossless הצליח!" else false to "שם משתמש או סיסמה שגויים"
            }
        }.getOrElse { false to "לא ניתן להתחבר לשרת: ${it.message}" }
    }

    private fun searchSubsonic(query: String, settings: AppSettings): List<Track> {
        if (settings.subsonicUrl.isBlank()) return emptyList()
        return runCatching {
            val base = settings.subsonicUrl.trimEnd('/')
            val auth = buildSubsonicAuth(settings.subsonicUser, settings.subsonicPass)
            val q = URLEncoder.encode(query.ifBlank { "" }, "UTF-8")
            client.newCall(Request.Builder().url("$base/rest/search3.view?query=$q&songCount=40&$auth").build()).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val songs = JSONObject(resp.body?.string() ?: return emptyList()).optJSONObject("subsonic-response")?.optJSONObject("searchResult3")?.optJSONArray("song") ?: return emptyList()
                buildList {
                    for (i in 0 until songs.length()) {
                        val s = songs.optJSONObject(i) ?: continue
                        val coverId = s.optString("coverArt")
                        add(Track(s.optString("id"), s.optString("title", "ללא שם"), s.optString("artist", "אמן"), s.optString("album", ""), if (coverId.isNotBlank()) "$base/rest/getCoverArt.view?id=$coverId&$auth" else "", s.optLong("duration", 0L) * 1000L, StreamSource.OPENSUBSONIC))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun buildSubsonicAuth(user: String, pass: String): String {
        val salt = "sonify26"
        val digest = MessageDigest.getInstance("MD5").digest((pass + salt).toByteArray()).joinToString("") { "%02x".format(it) }
        val encUser = URLEncoder.encode(user, "UTF-8")
        return "u=$encUser&t=$digest&s=$salt&v=1.16.1&c=OmniBeat&f=json"
    }

    fun searchLocalAudio(query: String): List<Track> {
        val list = mutableListOf<Track>()
        runCatching {
            val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID)
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                while (c.moveToNext()) {
                    val dur = c.getLong(durCol)
                    // Skip broken / 0:00 system sound files
                    if (dur < 3_000L) continue
                    val id = c.getLong(idCol)
                    val title = c.getString(titleCol)?.trim()?.takeIf { it.isNotBlank() } ?: "קובץ שמע"
                    val rawArtist = c.getString(artistCol)?.trim().orEmpty()
                    val cleanArtist = if (rawArtist.isBlank() || rawArtist.equals("<unknown>", true) || rawArtist.equals("unknown", true)) {
                        "אמן לא ידוע"
                    } else rawArtist
                    val rawAlbum = c.getString(albumCol)?.trim().orEmpty()
                    val cleanAlbum = if (rawAlbum.equals("<unknown>", true) || rawAlbum.equals("unknown", true)) "" else rawAlbum
                    if (query.isNotBlank() && !title.contains(query, true) && !cleanArtist.contains(query, true)) continue
                    list.add(
                        Track(
                            id = "local_$id",
                            title = title,
                            artist = cleanArtist,
                            album = cleanAlbum,
                            artworkUrl = ContentUris.withAppendedId(android.net.Uri.parse("content://media/external/audio/albumart"), c.getLong(albIdCol)).toString(),
                            durationMs = dur,
                            source = StreamSource.LOCAL,
                            localUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                        )
                    )
                }
            }
        }
        return list
    }
}
