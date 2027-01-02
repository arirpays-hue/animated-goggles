@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class InnerTubeClientCategory(val titleHe: String, val titleEn: String) {
    NATIVE("לקוחות מערכת (Native clients)", "Native clients"),
    WEB("לקוחות דפדפן וטלוויזיה (Web clients)", "Web clients"),
    CREATOR("לקוחות יוצרים (Creator clients)", "Creator clients");

    fun title(isEn: Boolean): String = if (isEn) titleEn else titleHe
}

/**
 * Supported YouTube / YouTube Music InnerTube stream clients:
 * - visionOS (Apple Vision Pro — bypasses standard throttle gate, fastest & most reliable)
 * - Android VR (Quest / VR client — direct adaptive URLs without JS signature decryption)
 * - WEB_REMIX (YouTube Music primary client — widest catalog coverage)
 * - TVHTML5 (Smart TV embedded client — rock-solid fallback)
 * - WEB_CREATOR (YouTube Studio creator client — extra fallback for restricted audio)
 */
enum class InnerTubeClientProfile(
    val displayName: String,
    val category: InnerTubeClientCategory,
    val descHe: String,
    val descEn: String,
    val apiClientName: String,
    val apiClientVersion: String,
    val clientHeaderId: String,
    val userAgent: String,
    val endpointUrl: String,
    val originHeader: String,
    val sendWebHeaders: Boolean = false,
    val preferHlsPlayback: Boolean = false,
    val isDirectFastClient: Boolean = false,
    val osName: String? = null,
    val osVersion: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val androidSdkVersion: Int? = null,
    val requiresEmbedThirdParty: Boolean = false
) {
    ANDROID_VR(
        displayName = "Android VR",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "לקוח Android VR • מהיר ביותר ללא הגבלת מהירות (Opus/M4A ישיר)",
        descEn = "Android VR client. Fastest unthrottled direct Opus/M4A.",
        apiClientName = "ANDROID_VR",
        apiClientVersion = "1.65.10",
        clientHeaderId = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = false,
        isDirectFastClient = false,
        osName = "Android",
        osVersion = "12L",
        deviceMake = "Oculus",
        deviceModel = "Quest 3",
        androidSdkVersion = 32
    ),
    ANDROID_VR_LEGACY(
        displayName = "Android VR 1.62",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "שרת Android VR משני • עוקף עומס וחסימות A/B במהירות מלאה",
        descEn = "Secondary Android VR node. Bypasses A/B rate limits at full speed.",
        apiClientName = "ANDROID_VR",
        apiClientVersion = "1.62.27",
        clientHeaderId = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 11; eureka-user Build/SQ3A.220605.009.A1) gzip",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = false,
        isDirectFastClient = false,
        osName = "Android",
        osVersion = "11",
        deviceMake = "Oculus",
        deviceModel = "Quest 2",
        androidSdkVersion = 30
    ),
    ANDROID_MUSIC(
        displayName = "Android Music",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "שרת YouTube Music Android • כיסוי שירים רחב וזרמי אודיו ישירים",
        descEn = "Native Android YouTube Music client. Wide music catalog & fast direct audio.",
        apiClientName = "ANDROID_MUSIC",
        apiClientVersion = "8.10.52",
        clientHeaderId = "21",
        userAgent = "com.google.android.apps.youtube.music/8.10.52 (Linux; U; Android 14) gzip",
        endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = false,
        isDirectFastClient = false,
        osName = "Android",
        osVersion = "14",
        deviceMake = "Google",
        deviceModel = "Pixel 8",
        androidSdkVersion = 34
    ),
    ANDROID_EMBEDDED(
        displayName = "Android Embed",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "נגן Android מוטמע קל במיוחד • תגובה מהירה במינימום נתונים",
        descEn = "Ultra-light Android Embedded player. Minimal latency & payload.",
        apiClientName = "ANDROID_EMBEDDED_PLAYER",
        apiClientVersion = "20.10.38",
        clientHeaderId = "55",
        userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = false,
        isDirectFastClient = false,
        osName = "Android",
        osVersion = "14",
        deviceMake = "Google",
        deviceModel = "Pixel 8",
        androidSdkVersion = 34,
        requiresEmbedThirdParty = true
    ),
    TVHTML5(
        displayName = "TVHTML5 Embed",
        category = InnerTubeClientCategory.WEB,
        descHe = "לקוח טלוויזיה חכמה מוטמע • גיבוי אמין ומהיר ללא חסימות",
        descEn = "Embedded TV client. Reliable unthrottled fallback.",
        apiClientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        apiClientVersion = "2.0",
        clientHeaderId = "85",
        userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://www.youtube.com",
        sendWebHeaders = true,
        isDirectFastClient = true,
        requiresEmbedThirdParty = true
    ),
    TV_CLIENT(
        displayName = "Smart TV",
        category = InnerTubeClientCategory.WEB,
        descHe = "שרת Smart TV מלא (Cobalt) • פותח גם שירים שמוגבלים להטמעה",
        descEn = "Full Smart TV (Cobalt) client. Works even on embed-restricted tracks.",
        apiClientName = "TVHTML5",
        apiClientVersion = "7.20260707.07.00",
        clientHeaderId = "7",
        userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://www.youtube.com",
        sendWebHeaders = true,
        isDirectFastClient = false
    ),
    VISION_OS(
        displayName = "visionOS",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "Apple Vision / iOS • הזרמת HLS מיידית ללא תקיעות",
        descEn = "Apple Vision / iOS. Instant HLS playback with no throttle.",
        apiClientName = "IOS",
        apiClientVersion = "20.14.2",
        clientHeaderId = "5",
        userAgent = "com.google.ios.youtube/20.14.2 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = true,
        osName = "iPhone",
        osVersion = "18.4.0.22E240",
        deviceMake = "Apple",
        deviceModel = "iPhone16,2"
    ),
    IOS_MUSIC(
        displayName = "iOS Music",
        category = InnerTubeClientCategory.NATIVE,
        descHe = "Apple YouTube Music • הזרמת HLS מהירה ישירות משרתי המוזיקה",
        descEn = "Native iOS YouTube Music client. High-speed music HLS streams.",
        apiClientName = "IOS_MUSIC",
        apiClientVersion = "8.10.3",
        clientHeaderId = "26",
        userAgent = "com.google.ios.youtubemusic/8.10.3 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
        endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = true,
        osName = "iPhone",
        osVersion = "18.4.0.22E240",
        deviceMake = "Apple",
        deviceModel = "iPhone16,2"
    ),
    WEB_REMIX(
        displayName = "WEB_REMIX",
        category = InnerTubeClientCategory.WEB,
        descHe = "לקוח YouTube Music ראשי • מכסה את רוב השירים והאלבומים",
        descEn = "Primary client. Covers most music tracks.",
        apiClientName = "WEB_REMIX",
        apiClientVersion = "1.20260401.01.00",
        clientHeaderId = "67",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
        endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://music.youtube.com",
        sendWebHeaders = true
    ),
    WEB_CREATOR(
        displayName = "WEB_CREATOR",
        category = InnerTubeClientCategory.CREATOR,
        descHe = "לקוח יוצרים (Studio) • גיבוי נוסף לשירים מוגבלים",
        descEn = "Creator web client.",
        apiClientName = "WEB_CREATOR",
        apiClientVersion = "1.20260401.01.00",
        clientHeaderId = "62",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://www.youtube.com",
        sendWebHeaders = true
    ),
    IOS_PRODUCER(
        displayName = "iOS Producer",
        category = InnerTubeClientCategory.CREATOR,
        descHe = "שרת YouTube Studio iOS • גיבוי רשמי מואץ (HLS/M4A)",
        descEn = "Official YouTube Studio iOS client. Clean HLS/M4A fallback.",
        apiClientName = "IOS_PRODUCER",
        apiClientVersion = "0.147.945",
        clientHeaderId = "88",
        userAgent = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = true,
        isDirectFastClient = false,
        osName = "iPhone",
        osVersion = "18.4.0.22E240",
        deviceMake = "Apple",
        deviceModel = "iPhone16,2"
    ),
    ANDROID_CREATOR(
        displayName = "Android Studio",
        category = InnerTubeClientCategory.CREATOR,
        descHe = "שרת YouTube Studio Android • גיבוי רשמי לשירים מוגבלים",
        descEn = "Official Android Creator Studio client for restricted tracks.",
        apiClientName = "ANDROID_CREATOR",
        apiClientVersion = "24.30.100",
        clientHeaderId = "14",
        userAgent = "com.google.android.apps.youtube.creator/24.30.100 (Linux; U; Android 14) gzip",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "",
        sendWebHeaders = false,
        preferHlsPlayback = false,
        isDirectFastClient = false,
        osName = "Android",
        osVersion = "14",
        deviceMake = "Google",
        deviceModel = "Pixel 8",
        androidSdkVersion = 34
    ),
    MWEB(
        displayName = "Mobile Web",
        category = InnerTubeClientCategory.WEB,
        descHe = "שרת YouTube מובייל (m.youtube.com) • גיבוי דפדפן אמין",
        descEn = "Official mobile web client (m.youtube.com).",
        apiClientName = "MWEB",
        apiClientVersion = "2.20260401.01.00",
        clientHeaderId = "2",
        userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36",
        endpointUrl = "https://m.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://m.youtube.com",
        sendWebHeaders = true,
        isDirectFastClient = false
    ),
    WEB_EMBEDDED(
        displayName = "Web Embed",
        category = InnerTubeClientCategory.WEB,
        descHe = "נגן YouTube מוטמע לדפדפן • גיבוי נוסף ללא תלות באפליקציה",
        descEn = "Official embedded web player fallback.",
        apiClientName = "WEB_EMBEDDED_PLAYER",
        apiClientVersion = "1.20260401.01.00",
        clientHeaderId = "56",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
        endpointUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
        originHeader = "https://www.youtube.com",
        sendWebHeaders = true,
        isDirectFastClient = false,
        requiresEmbedThirdParty = true
    );

    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class InnerTubeStreamSettings(
    val streamOrder: List<InnerTubeClientProfile> = listOf(
        InnerTubeClientProfile.ANDROID_VR,
        InnerTubeClientProfile.ANDROID_VR_LEGACY,
        InnerTubeClientProfile.ANDROID_MUSIC,
        InnerTubeClientProfile.TVHTML5,
        InnerTubeClientProfile.TV_CLIENT,
        InnerTubeClientProfile.ANDROID_EMBEDDED,
        InnerTubeClientProfile.VISION_OS,
        InnerTubeClientProfile.IOS_MUSIC,
        InnerTubeClientProfile.WEB_REMIX,
        InnerTubeClientProfile.ANDROID_CREATOR,
        InnerTubeClientProfile.IOS_PRODUCER,
        InnerTubeClientProfile.MWEB,
        InnerTubeClientProfile.WEB_EMBEDDED,
        InnerTubeClientProfile.WEB_CREATOR
    ),
    val enabledClients: Set<InnerTubeClientProfile> = InnerTubeClientProfile.entries.toSet(),
    val parallelRaceMode: Boolean = true,
    val turboParallelDownloads: Boolean = true,
    val downloadThreads: Int = 6, // 4, 6, or 8 parallel HTTP Range chunks
    val autoPrefetchQueue: Boolean = true,
    val autoPrewarmPlaylist: Boolean = true,
    val autoPrewarmSearchAndBrowse: Boolean = true
) {
    fun orderedEnabledClients(): List<InnerTubeClientProfile> {
        val active = streamOrder.filter { it in enabledClients }
        return active.ifEmpty { listOf(InnerTubeClientProfile.ANDROID_VR, InnerTubeClientProfile.VISION_OS) }
    }
}

object InnerTubeStreamPrefsStore {
    private const val PREF_NAME = "sonify_innertube_turbo_v2"

    private val _settings = MutableStateFlow(InnerTubeStreamSettings())
    val settings: StateFlow<InnerTubeStreamSettings> = _settings.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): InnerTubeStreamSettings {
        if (loaded) return _settings.value
        synchronized(this) {
            if (loaded) return _settings.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedOrder = runCatching {
                val arr = JSONArray(p.getString("stream_order", "[]") ?: "[]")
                val parsed = mutableListOf<InnerTubeClientProfile>()
                for (i in 0 until arr.length()) {
                    runCatching { InnerTubeClientProfile.valueOf(arr.optString(i)) }
                        .getOrNull()
                        ?.let { if (it !in parsed) parsed.add(it) }
                }
                InnerTubeClientProfile.entries.forEach { if (it !in parsed) parsed.add(it) }
                parsed
            }.getOrDefault(InnerTubeStreamSettings().streamOrder)

            val newV3Clients = setOf(
                InnerTubeClientProfile.ANDROID_VR_LEGACY,
                InnerTubeClientProfile.ANDROID_MUSIC,
                InnerTubeClientProfile.ANDROID_EMBEDDED,
                InnerTubeClientProfile.TV_CLIENT,
                InnerTubeClientProfile.IOS_MUSIC
            )
            val newV4Clients = setOf(
                InnerTubeClientProfile.IOS_PRODUCER,
                InnerTubeClientProfile.ANDROID_CREATOR,
                InnerTubeClientProfile.MWEB,
                InnerTubeClientProfile.WEB_EMBEDDED
            )
            val needsV3Migration = !p.getBoolean("migrated_10_servers_v3", false)
            val needsV4Migration = !p.getBoolean("migrated_14_servers_v4", false)
            val savedEnabled = runCatching {
                val raw = p.getString("enabled_clients", null)
                if (raw == null) InnerTubeClientProfile.entries.toSet()
                else {
                    val arr = JSONArray(raw)
                    val base = buildSet {
                        for (i in 0 until arr.length()) {
                            runCatching { InnerTubeClientProfile.valueOf(arr.optString(i)) }.getOrNull()?.let { add(it) }
                        }
                    }.ifEmpty { setOf(InnerTubeClientProfile.ANDROID_VR, InnerTubeClientProfile.VISION_OS) }
                    var migrated = base
                    if (needsV3Migration) migrated = migrated + newV3Clients
                    if (needsV4Migration) migrated = migrated + newV4Clients
                    migrated
                }
            }.getOrDefault(InnerTubeClientProfile.entries.toSet())
            if (needsV3Migration || needsV4Migration) {
                p.edit()
                    .putBoolean("migrated_10_servers_v3", true)
                    .putBoolean("migrated_14_servers_v4", true)
                    .apply()
            }

            val threads = p.getInt("download_threads", 6).let { if (it in listOf(4, 6, 8)) it else 6 }
            val loadedCfg = InnerTubeStreamSettings(
                streamOrder = savedOrder,
                enabledClients = savedEnabled,
                parallelRaceMode = p.getBoolean("parallel_race", true),
                turboParallelDownloads = p.getBoolean("turbo_dl", true),
                downloadThreads = threads,
                autoPrefetchQueue = p.getBoolean("auto_prefetch", true),
                autoPrewarmPlaylist = p.getBoolean("auto_prewarm_playlist", true),
                autoPrewarmSearchAndBrowse = p.getBoolean("auto_prewarm_search_browse", true)
            )
            _settings.value = loadedCfg
            loaded = true
            return loadedCfg
        }
    }

    fun update(context: Context, transform: (InnerTubeStreamSettings) -> InnerTubeStreamSettings): InnerTubeStreamSettings {
        val next = transform(ensureLoaded(context))
        val safeEnabled = next.enabledClients.ifEmpty { setOf(InnerTubeClientProfile.ANDROID_VR) }
        val sanitized = next.copy(
            enabledClients = safeEnabled,
            downloadThreads = next.downloadThreads.coerceIn(2, 8)
        )
        _settings.value = sanitized
        persist(context, sanitized)
        return sanitized
    }

    fun toggleClient(context: Context, client: InnerTubeClientProfile, enabled: Boolean): Boolean {
        val cur = ensureLoaded(context)
        if (!enabled && cur.enabledClients.size <= 1 && client in cur.enabledClients) {
            return false // Always keep at least 1 active stream client
        }
        update(context) { s ->
            val nextSet = if (enabled) s.enabledClients + client else s.enabledClients - client
            s.copy(enabledClients = nextSet)
        }
        return true
    }

    fun moveClientOrder(context: Context, client: InnerTubeClientProfile, delta: Int) {
        update(context) { s ->
            val list = s.streamOrder.toMutableList()
            val idx = list.indexOf(client)
            if (idx < 0) return@update s
            val target = (idx + delta).coerceIn(0, list.lastIndex)
            if (target == idx) return@update s
            list.removeAt(idx)
            list.add(target, client)
            s.copy(streamOrder = list)
        }
    }

    fun applyAutoSortedOrder(context: Context, results: Map<InnerTubeClientProfile, InnerTubeClientProbeResult>) {
        if (results.isEmpty()) return
        update(context) { s ->
            val sorted = s.streamOrder.sortedWith(
                compareBy<InnerTubeClientProfile> { c -> if (results[c]?.ok == true) 0 else 1 }
                    .thenBy { c -> if (results[c]?.ok == true) (results[c]?.latencyMs ?: Long.MAX_VALUE) else Long.MAX_VALUE }
            )
            s.copy(streamOrder = sorted)
        }
    }

    fun resetDefaults(context: Context) {
        val def = InnerTubeStreamSettings()
        _settings.value = def
        persist(context, def)
    }

    private fun persist(context: Context, s: InnerTubeStreamSettings) {
        val orderArr = JSONArray().apply { s.streamOrder.forEach { put(it.name) } }
        val enabledArr = JSONArray().apply { s.enabledClients.forEach { put(it.name) } }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("stream_order", orderArr.toString())
            .putString("enabled_clients", enabledArr.toString())
            .putBoolean("parallel_race", s.parallelRaceMode)
            .putBoolean("turbo_dl", s.turboParallelDownloads)
            .putInt("download_threads", s.downloadThreads)
            .putBoolean("auto_prefetch", s.autoPrefetchQueue)
            .putBoolean("auto_prewarm_playlist", s.autoPrewarmPlaylist)
            .putBoolean("auto_prewarm_search_browse", s.autoPrewarmSearchAndBrowse)
            .apply()
    }
}

data class InnerTubeResolvedStream(
    val videoId: String,
    val audioUrl: String,
    val videoUrl: String? = null,
    val audioMimeType: String = "audio/mp4",
    val audioBitrateKbps: Int = 128,
    val contentLengthBytes: Long = -1L,
    val durationMs: Long = 0L,
    val sourceClient: InnerTubeClientProfile,
    val latencyMs: Long = 0L,
    val resolvedAtMs: Long = System.currentTimeMillis()
) {
    val codecLabel: String
        get() {
            if (audioUrl.contains(".m3u8", true) || audioUrl.contains("manifest/hls", true)) {
                return "${sourceClient.displayName} • HLS"
            }
            val codec = when {
                audioMimeType.contains("opus", true) || audioMimeType.contains("webm", true) -> "OPUS"
                audioMimeType.contains("mp4", true) || audioMimeType.contains("aac", true) -> "M4A"
                else -> "AUDIO"
            }
            return "${sourceClient.displayName} • $codec ${audioBitrateKbps}k"
        }

    fun isFresh(): Boolean = (System.currentTimeMillis() - resolvedAtMs) < 25L * 60_000L
}

data class InnerTubeClientProbeResult(
    val client: InnerTubeClientProfile,
    val ok: Boolean,
    val latencyMs: Long,
    val bitrateKbps: Int = 0,
    val detail: String = ""
)

data class PlaylistPrewarmStatus(
    val playlistId: String,
    val readyCount: Int,
    val totalCount: Int,
    val isRunning: Boolean
)

/**
 * High-Speed InnerTube Multi-Client Resolver & Parallel Multi-Range Downloader:
 * - Races the top 2 enabled clients simultaneously (visionOS + Android VR by default) so songs resolve in ~0.4–1.2s
 * - Automatic health penalty & instant fallback across WEB_REMIX -> TVHTML5 -> WEB_CREATOR
 * - 25-minute hot stream URL cache + background queue prefetcher (0ms start on next track)
 * - Multi-Range HTTP/2 parallel chunk downloader (4 / 6 / 8 concurrent threads) to bypass single-stream throttle
 */
object InnerTubeTurboStreamEngine {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // Dedicated API dispatcher: foreground song loads & search suggestions are NEVER queued behind downloads!
    private val apiDispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 20
    }

    // Dedicated Download dispatcher: high-throughput parallel chunk transfers
    private val downloadDispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 24
    }

    private val apiHttpClient = OkHttpClient.Builder()
        .dispatcher(apiDispatcher)
        .connectionPool(ConnectionPool(20, 5, TimeUnit.MINUTES))
        .connectTimeout(3000, TimeUnit.MILLISECONDS)
        .readTimeout(3500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .callTimeout(4500, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // HTTP/1.1 gives each parallel range chunk its own independent TCP stream on 4G+/Wi-Fi
    // (avoiding HTTP/2 single-socket throttling) + strict 14s callTimeout kills stalled stragglers!
    private val downloadHttpClient = OkHttpClient.Builder()
        .dispatcher(downloadDispatcher)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Strict fast throughput probe client (catches throttled/403 IOS/Web edge nodes in <1.1s!)
    private val streamProbeClient = OkHttpClient.Builder()
        .dispatcher(apiDispatcher)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(16, 4, TimeUnit.MINUTES))
        .connectTimeout(2000, TimeUnit.MILLISECONDS)
        .readTimeout(1800, TimeUnit.MILLISECONDS)
        .callTimeout(2500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val bgPrewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var activePlaylistPrewarmJob: Job? = null
    @Volatile private var activeBrowsePrewarmJob: Job? = null

    // Foreground priority gate: background pre-warming automatically yields while a song is loading or downloading!
    private val activeForegroundOps = AtomicInteger(0)

    // Active background (prefetch/precache) OkHttp calls — hard-aborted at socket level the instant user switches songs!
    private val activeBackgroundCalls = ConcurrentHashMap.newKeySet<Call>()
    private val backgroundGeneration = AtomicLong(0L)

    fun beginForegroundOperation() {
        activeForegroundOps.incrementAndGet()
    }

    fun endForegroundOperation() {
        val next = activeForegroundOps.decrementAndGet()
        if (next < 0) activeForegroundOps.set(0)
    }

    // Key = "$videoId|$preferredKbps|$needVideo"
    private val hotCache = ConcurrentHashMap<String, InnerTubeResolvedStream>()
    // 5-minute autocomplete cache so backspacing / retyping suggestions is 0ms
    private val searchSuggestionsCache = ConcurrentHashMap<String, Pair<List<String>, Long>>()
    private val failCooldownUntil = ConcurrentHashMap<InnerTubeClientProfile, Long>()
    private val consecutiveClientFails = ConcurrentHashMap<InnerTubeClientProfile, AtomicInteger>()
    // Live Exponential Moving Average latency (ms) per server so the empirically fastest server wins Wave 1!
    private val clientAvgLatencyMs = ConcurrentHashMap<InnerTubeClientProfile, Long>()
    private val connectionWarmed = AtomicBoolean(false)

    /**
     * Pre-warms DNS + TLS/HTTP2 sockets to YouTube & YouTube Music on app startup
     * so the very first song skips the 150–300ms TLS handshake!
     */
    fun warmUpConnectionsAsync() {
        if (!connectionWarmed.compareAndSet(false, true)) return
        runCatching {
            bgPrewarmScope.launch {
                runCatching {
                    listOf(
                        "https://www.youtube.com/generate_204",
                        "https://music.youtube.com/generate_204"
                    ).map { url ->
                        async {
                            runCatching {
                                val req = Request.Builder()
                                    .url(url)
                                    .head()
                                    .header("User-Agent", InnerTubeClientProfile.ANDROID_VR.userAgent)
                                    .build()
                                apiHttpClient.newCall(req).execute().close()
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    private val _lastProbeResults = MutableStateFlow<Map<InnerTubeClientProfile, InnerTubeClientProbeResult>>(emptyMap())
    val lastProbeResults: StateFlow<Map<InnerTubeClientProfile, InnerTubeClientProbeResult>> = _lastProbeResults.asStateFlow()

    private val _playlistPrewarmStatus = MutableStateFlow<PlaylistPrewarmStatus?>(null)
    val playlistPrewarmStatus: StateFlow<PlaylistPrewarmStatus?> = _playlistPrewarmStatus.asStateFlow()

    private fun isHlsUrl(url: String): Boolean =
        url.contains(".m3u8", ignoreCase = true) || url.contains("manifest/hls", ignoreCase = true)

    fun getCachedStream(
        videoId: String,
        preferredKbps: Int = 160,
        needVideo: Boolean = false,
        directNonHlsOnly: Boolean = false
    ): InnerTubeResolvedStream? {
        fun acceptable(s: InnerTubeResolvedStream?): Boolean =
            s != null && s.isFresh() && (!directNonHlsOnly || !isHlsUrl(s.audioUrl))

        val exact = hotCache["$videoId|$preferredKbps|$needVideo"]
        if (acceptable(exact)) return exact
        val anyAudio = if (!needVideo) {
            hotCache.values.firstOrNull { it.videoId == videoId && acceptable(it) }
        } else null
        return anyAudio
    }

    /**
     * Synchronous 0ms cache lookup converting an already pre-warmed InnerTube stream directly
     * into a ready-to-play ResolvedStreams object for PlaybackController.playTrack().
     */
    fun getCachedResolvedStreams(videoId: String, preferredKbps: Int = 160): ResolvedStreams? {
        val hit = getCachedStream(videoId, preferredKbps, needVideo = false) ?: return null
        return ResolvedStreams(
            audioUrl = hit.audioUrl,
            videoUrl = hit.videoUrl,
            userAgent = hit.sourceClient.userAgent,
            codecLabel = hit.codecLabel
        )
    }

    fun isTrackPrewarmed(videoId: String): Boolean = getCachedStream(videoId, needVideo = false) != null

    fun clearCache() {
        hotCache.clear()
        failCooldownUntil.clear()
        consecutiveClientFails.clear()
        _playlistPrewarmStatus.value = null
    }

    /**
     * Removes expired entries from hotCache without evicting active fresh tracks (used by RAM Relief).
     */
    fun pruneExpiredCache(): Int {
        var removed = 0
        val it = hotCache.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!e.value.isFresh()) {
                it.remove()
                removed++
            }
        }
        return removed
    }

    /**
     * Evicts a stalled track from hotCache and temporarily cools down the offending client
     * so the next retry immediately uses a healthy unthrottled client!
     */
    fun markStreamSlowAndEvict(videoId: String, codecLabel: String? = null) {
        hotCache.entries.removeIf { it.value.videoId == videoId }
        if (!codecLabel.isNullOrBlank()) {
            InnerTubeClientProfile.entries.firstOrNull {
                codecLabel.startsWith(it.displayName, ignoreCase = true)
            }?.let { badClient ->
                failCooldownUntil[badClient] = System.currentTimeMillis() + 5L * 60_000L
            }
        }
    }

    /**
     * Immediately aborts ALL in-flight background prefetch & precache TCP sockets so a newly
     * selected song (e.g. from Search) gets 100% of the network bandwidth with 0ms delay!
     */
    fun cancelAllBackgroundWork() {
        backgroundGeneration.incrementAndGet()
        activePlaylistPrewarmJob?.cancel()
        activePlaylistPrewarmJob = null
        activeBrowsePrewarmJob?.cancel()
        activeBrowsePrewarmJob = null
        _playlistPrewarmStatus.value?.let { cur ->
            if (cur.isRunning) _playlistPrewarmStatus.value = cur.copy(isRunning = false)
        }
        val snapshot = activeBackgroundCalls.toList()
        activeBackgroundCalls.clear()
        snapshot.forEach { call -> runCatching { call.cancel() } }
    }

    private fun newTrackedCall(
        httpClient: OkHttpClient,
        req: Request,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>? = null
    ): Call? {
        if (isBackground && backgroundGeneration.get() != bgGen) return null
        val call = httpClient.newCall(req)
        if (isBackground) {
            activeBackgroundCalls.add(call)
            if (backgroundGeneration.get() != bgGen) {
                activeBackgroundCalls.remove(call)
                runCatching { call.cancel() }
                return null
            }
        }
        raceCalls?.add(call)
        return call
    }

    private fun releaseTrackedCall(call: Call, isBackground: Boolean, raceCalls: MutableSet<Call>? = null) {
        if (isBackground) activeBackgroundCalls.remove(call)
        raceCalls?.remove(call)
    }

    /**
     * Resolves a YouTube videoId into a direct playable stream in ~0.4–1.4 seconds using the user's
     * configured InnerTube clients (visionOS, Android VR, WEB_REMIX, TVHTML5, WEB_CREATOR).
     */
    suspend fun resolveTrackFast(
        context: Context,
        videoId: String,
        preferredKbps: Int = 160,
        needVideo: Boolean = false,
        forceRefresh: Boolean = false,
        isBackground: Boolean = false,
        forDownload: Boolean = false
    ): InnerTubeResolvedStream? = withContext(Dispatchers.IO) {
        if (videoId.length != 11) return@withContext null
        val bgGen = backgroundGeneration.get()
        val cacheKey = "$videoId|$preferredKbps|$needVideo"
        if (!forceRefresh) {
            getCachedStream(videoId, preferredKbps, needVideo, directNonHlsOnly = forDownload)?.let { return@withContext it }
        }

        val cfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        VerifiedStreamingServersStore.ensureLoaded(context)
        val now = System.currentTimeMillis()
        val ordered = cfg.orderedEnabledClients()
        // For downloads, prioritize direct non-HLS clients (ANDROID_VR, TVHTML5, etc.) ahead of HLS-preferring VISION_OS
        val userRank = ordered.withIndex().associate { it.value to it.index }
        val prioritized = ordered.sortedWith(
            compareBy<InnerTubeClientProfile> { c ->
                val until = failCooldownUntil[c] ?: 0L
                if (until > now) 1 else 0
            }.thenBy { c ->
                if (forDownload && c.preferHlsPlayback) 1 else 0
            }.thenBy { c ->
                // Adaptive latency boost: proven fast servers (<650ms) bubble up; proven sluggish (>1400ms) drop behind
                val ema = clientAvgLatencyMs[c]
                when {
                    ema != null && ema <= 650L -> 0
                    ema == null -> 1
                    ema <= 1_400L -> 2
                    else -> 3
                }
            }.thenBy { c ->
                clientAvgLatencyMs[c]?.let { it / 150L } ?: ((userRank[c] ?: 99).toLong())
            }.thenBy { c ->
                userRank[c] ?: 99
            }
        )

        // Background pre-warming NEVER races multiple clients (saves data & prevents rate limits);
        // it quietly uses the single fastest healthy direct client.
        val result: InnerTubeResolvedStream? = if (isBackground) {
            val bgCandidates = prioritized.filter { !it.preferHlsPlayback }.ifEmpty { prioritized }.take(2)
            var bgHit: InnerTubeResolvedStream? = null
            for (c in bgCandidates) {
                currentCoroutineContext().ensureActive()
                if (backgroundGeneration.get() != bgGen) break
                val res = querySingleClient(c, videoId, preferredKbps, needVideo = false, isBackground = true, bgGen = bgGen, forDownload = forDownload)
                if (res != null) {
                    bgHit = res
                    break
                }
            }
            bgHit
        } else if (cfg.parallelRaceMode && prioritized.size >= 2) {
            // Wave 1: 4-way parallel race (returns immediately in ~350-800ms on first winner; 3.2s cap prevents false cellular aborts!)
            val wave1 = prioritized.take(4)
            var raced = raceClients(wave1, videoId, preferredKbps, needVideo, false, bgGen, forDownload, timeoutMs = 3_200L)
            if (raced == null && prioritized.size > 4) {
                val wave2 = prioritized.drop(4).take(4)
                raced = if (wave2.size >= 2) {
                    raceClients(wave2, videoId, preferredKbps, needVideo, false, bgGen, forDownload, timeoutMs = 2_600L)
                } else {
                    wave2.firstOrNull()?.let { c ->
                        querySingleClient(c, videoId, preferredKbps, needVideo, false, bgGen, forDownload = forDownload)
                    }
                }
            }
            if (raced == null && prioritized.size > 8) {
                val wave3 = prioritized.drop(8).take(4)
                raced = if (wave3.size >= 2) {
                    raceClients(wave3, videoId, preferredKbps, needVideo, false, bgGen, forDownload, timeoutMs = 2_200L)
                } else {
                    wave3.firstOrNull()?.let { c ->
                        querySingleClient(c, videoId, preferredKbps, needVideo, false, bgGen, forDownload = forDownload)
                    }
                }
            }
            if (raced == null && prioritized.size > 12) {
                val wave4 = prioritized.drop(12)
                raced = if (wave4.size >= 2) {
                    raceClients(wave4, videoId, preferredKbps, needVideo, false, bgGen, forDownload, timeoutMs = 1_800L)
                } else {
                    wave4.firstOrNull()?.let { c ->
                        querySingleClient(c, videoId, preferredKbps, needVideo, false, bgGen, forDownload = forDownload)
                    }
                }
            }
            raced
        } else {
            var seqHit: InnerTubeResolvedStream? = null
            for (c in prioritized) {
                currentCoroutineContext().ensureActive()
                val res = querySingleClient(c, videoId, preferredKbps, needVideo, false, bgGen, forDownload = forDownload)
                if (res != null) {
                    seqHit = res
                    break
                }
            }
            seqHit
        }

        if (result != null) {
            hotCache[cacheKey] = result
            if (!needVideo && preferredKbps >= 120 && !isHlsUrl(result.audioUrl)) {
                hotCache["$videoId|160|false"] = result
            }
        }
        result
    }

    /**
     * Background pre-resolver for upcoming queue tracks so tapping Next starts instantaneously!
     */
    suspend fun prefetchQueueTracks(
        context: Context,
        videoIds: List<String>,
        preferredKbps: Int = 160
    ) = withContext(Dispatchers.IO) {
        val cfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        if (!cfg.autoPrefetchQueue) return@withContext
        val targets = videoIds
            .filter { it.length == 11 && getCachedStream(it, preferredKbps, false) == null }
            .distinct()
            .take(4)
        if (targets.isEmpty()) return@withContext
        supervisorScope {
            targets.chunked(2).forEach { wave ->
                wave.map { vid ->
                    async {
                        runCatching { resolveTrackFast(context, vid, preferredKbps, needVideo = false, isBackground = true) }
                    }
                }.awaitAll()
            }
        }
    }

    /**
     * Automatically pre-streams (pre-warms direct InnerTube URLs) for an ENTIRE opened playlist
     * in fast parallel waves of 3 tracks, updating live readyCount/totalCount so tapping ANY song
     * inside the playlist starts in ~0ms without competing with active playback!
     */
    fun prewarmPlaylistTracks(
        context: Context,
        playlistId: String,
        videoIds: List<String>,
        preferredKbps: Int = 160,
        offlineIds: Set<String> = emptySet(),
        dataSaver: Boolean = false
    ) {
        val cfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        if (!cfg.autoPrewarmPlaylist || dataSaver) {
            _playlistPrewarmStatus.value = null
            return
        }
        val turboPol = LowEndDeviceTurboBooster.ensureLoaded(context)
        val cleanIds = videoIds
            .filter { it.length == 11 && it !in offlineIds }
            .distinct()
            .take(turboPol.maxPlaylistPrewarmCount.coerceIn(6, 30))
        if (cleanIds.isEmpty()) {
            _playlistPrewarmStatus.value = null
            return
        }

        val alreadyReady = cleanIds.count { getCachedStream(it, preferredKbps, false) != null }
        if (alreadyReady >= cleanIds.size) {
            _playlistPrewarmStatus.value = PlaylistPrewarmStatus(playlistId, cleanIds.size, cleanIds.size, isRunning = false)
            return
        }

        activePlaylistPrewarmJob?.cancel()
        val bgGen = backgroundGeneration.get()
        val readyCounter = AtomicInteger(alreadyReady)
        _playlistPrewarmStatus.value = PlaylistPrewarmStatus(playlistId, alreadyReady, cleanIds.size, isRunning = true)

        activePlaylistPrewarmJob = bgPrewarmScope.launch {
            try {
                val missing = cleanIds.filter { getCachedStream(it, preferredKbps, false) == null }
                val waves = missing.chunked(turboPol.maxPrewarmWaveSize.coerceIn(1, 2))
                for ((waveIdx, wave) in waves.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    if (backgroundGeneration.get() != bgGen) break
                    // Yield completely while any foreground song load or download is active!
                    while (activeForegroundOps.get() > 0 && backgroundGeneration.get() == bgGen) {
                        delay(180L)
                    }
                    if (backgroundGeneration.get() != bgGen) break
                    supervisorScope {
                        wave.map { vid ->
                            async {
                                if (backgroundGeneration.get() != bgGen || activeForegroundOps.get() > 0) return@async
                                val hit = runCatching {
                                    resolveTrackFast(
                                        context = context,
                                        videoId = vid,
                                        preferredKbps = preferredKbps,
                                        needVideo = false,
                                        isBackground = true
                                    )
                                }.getOrNull()
                                if (hit != null) {
                                    val doneNow = readyCounter.incrementAndGet().coerceAtMost(cleanIds.size)
                                    _playlistPrewarmStatus.value = PlaylistPrewarmStatus(
                                        playlistId = playlistId,
                                        readyCount = doneNow,
                                        totalCount = cleanIds.size,
                                        isRunning = doneNow < cleanIds.size
                                    )
                                }
                            }
                        }.awaitAll()
                    }
                    if (waveIdx + 1 < waves.size) {
                        delay(90L)
                    }
                }
            } finally {
                val finalDone = cleanIds.count { getCachedStream(it, preferredKbps, false) != null }
                if (_playlistPrewarmStatus.value?.playlistId == playlistId) {
                    _playlistPrewarmStatus.value = PlaylistPrewarmStatus(
                        playlistId = playlistId,
                        readyCount = finalDone,
                        totalCount = cleanIds.size,
                        isRunning = false
                    )
                }
            }
        }
    }

    /**
     * Pre-warms stream URLs for live search suggestions/results, Home recommendations, and Artist pages
     * so tapping any visible track starts with 0ms stream resolution delay!
     */
    fun prewarmBrowseTracks(
        context: Context,
        videoIds: List<String>,
        preferredKbps: Int = 160,
        offlineIds: Set<String> = emptySet(),
        maxTracks: Int = 8,
        dataSaver: Boolean = false
    ) {
        val cfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        if (!cfg.autoPrewarmSearchAndBrowse || dataSaver) return
        val turboPol = LowEndDeviceTurboBooster.ensureLoaded(context)
        val cappedMax = minOf(maxTracks, turboPol.maxBrowsePrewarmCount).coerceAtLeast(2)
        val targets = videoIds
            .filter { it.length == 11 && it !in offlineIds && getCachedStream(it, preferredKbps, false) == null }
            .distinct()
            .take(cappedMax)
        if (targets.isEmpty()) return

        activeBrowsePrewarmJob?.cancel()
        val bgGen = backgroundGeneration.get()
        activeBrowsePrewarmJob = bgPrewarmScope.launch {
            for ((idx, wave) in targets.chunked(turboPol.maxPrewarmWaveSize.coerceIn(1, 2)).withIndex()) {
                currentCoroutineContext().ensureActive()
                if (backgroundGeneration.get() != bgGen) break
                while (activeForegroundOps.get() > 0 && backgroundGeneration.get() == bgGen) {
                    delay(180L)
                }
                if (backgroundGeneration.get() != bgGen) break
                supervisorScope {
                    wave.map { vid ->
                        async {
                            if (backgroundGeneration.get() != bgGen || activeForegroundOps.get() > 0) return@async
                            runCatching {
                                resolveTrackFast(
                                    context = context,
                                    videoId = vid,
                                    preferredKbps = preferredKbps,
                                    needVideo = false,
                                    isBackground = true
                                )
                            }
                        }
                    }.awaitAll()
                }
                if (idx == 0 && targets.size > 2) delay(80L)
            }
        }
    }

    /**
     * Fast YouTube Music InnerTube Search Suggestions (music/get_search_suggestions) over our warm HTTP/2 pool.
     * Returns clean music-specific query suggestions in ~120-250ms.
     */
    suspend fun fetchFastSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val cacheKey = clean.lowercase()
        val now = System.currentTimeMillis()
        searchSuggestionsCache[cacheKey]?.let { (cached, ts) ->
            if (cached.isNotEmpty() && (now - ts) < 5L * 60_000L) return@withContext cached
        }

        // Race ultra-fast YouTube Suggest API (~40-90ms) + YouTube Music InnerTube Suggestions in parallel (1.4s cap)!
        val merged = withTimeoutOrNull(1_500L) {
            supervisorScope {
                val googleSuggestJob = async {
                    runCatching {
                        val enc = java.net.URLEncoder.encode(clean, "UTF-8")
                        val req = Request.Builder()
                            .url("https://suggestqueries-clients6.youtube.com/complete/search?client=firefox&ds=yt&hl=he&gl=IL&q=$enc")
                            .header("User-Agent", InnerTubeClientProfile.WEB_REMIX.userAgent)
                            .header("Accept", "application/json")
                            .build()
                        apiHttpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList()
                            val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
                            val sugArr = arr.optJSONArray(1) ?: return@use emptyList()
                            buildList {
                                for (i in 0 until sugArr.length().coerceAtMost(10)) {
                                    val txt = sugArr.optString(i).trim()
                                    if (txt.isNotBlank() && txt !in this) add(txt)
                                }
                            }
                        }
                    }.getOrDefault(emptyList())
                }

                val ytmSuggestJob = async {
                    runCatching {
                        val payload = JSONObject().apply {
                            put("input", clean)
                            put("context", JSONObject().apply {
                                put("client", JSONObject().apply {
                                    put("clientName", "WEB_REMIX")
                                    put("clientVersion", "1.20260401.01.00")
                                    put("hl", "he")
                                    put("gl", "IL")
                                })
                            })
                        }
                        val req = Request.Builder()
                            .url("https://music.youtube.com/youtubei/v1/music/get_search_suggestions?prettyPrint=false")
                            .post(payload.toString().toRequestBody(jsonMediaType))
                            .header("User-Agent", InnerTubeClientProfile.WEB_REMIX.userAgent)
                            .header("X-YouTube-Client-Name", "67")
                            .header("X-YouTube-Client-Version", "1.20260401.01.00")
                            .header("Origin", "https://music.youtube.com")
                            .header("Referer", "https://music.youtube.com/")
                            .build()
                        apiHttpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList()
                            val root = JSONObject(resp.body?.string() ?: return@use emptyList())
                            val out = mutableListOf<String>()
                            fun collectRuns(runs: JSONArray?): String {
                                if (runs == null) return ""
                                val sb = StringBuilder()
                                for (i in 0 until runs.length()) {
                                    sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
                                }
                                return sb.toString().trim()
                            }
                            fun scanSuggestions(node: Any?) {
                                if (out.size >= 10 || node == null) return
                                when (node) {
                                    is JSONObject -> {
                                        if (node.has("searchSuggestionRenderer")) {
                                            val txt = collectRuns(
                                                node.optJSONObject("searchSuggestionRenderer")
                                                    ?.optJSONObject("suggestion")
                                                    ?.optJSONArray("runs")
                                            )
                                            if (txt.isNotBlank() && txt !in out) out.add(txt)
                                            return
                                        }
                                        if (node.has("historySuggestionRenderer")) {
                                            val txt = collectRuns(
                                                node.optJSONObject("historySuggestionRenderer")
                                                    ?.optJSONObject("suggestion")
                                                    ?.optJSONArray("runs")
                                            )
                                            if (txt.isNotBlank() && txt !in out) out.add(txt)
                                            return
                                        }
                                        if (node.has("musicResponsiveListItemRenderer")) {
                                            val txt = collectRuns(
                                                node.optJSONObject("musicResponsiveListItemRenderer")
                                                    ?.optJSONArray("flexColumns")
                                                    ?.optJSONObject(0)
                                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                                    ?.optJSONObject("text")
                                                    ?.optJSONArray("runs")
                                            )
                                            if (txt.isNotBlank() && txt !in out) out.add(txt)
                                            return
                                        }
                                        val keys = node.keys()
                                        while (keys.hasNext()) scanSuggestions(node.opt(keys.next()))
                                    }
                                    is JSONArray -> {
                                        for (i in 0 until node.length()) scanSuggestions(node.opt(i))
                                    }
                                }
                            }
                            scanSuggestions(root)
                            out
                        }
                    }.getOrDefault(emptyList())
                }

                val ytFast = googleSuggestJob.await()
                val ytmRes = withTimeoutOrNull(450L) { ytmSuggestJob.await() }.orEmpty()
                (ytmRes + ytFast).distinctBy { it.lowercase() }.take(10)
            }
        }.orEmpty()

        if (merged.isNotEmpty()) {
            if (searchSuggestionsCache.size > 120) searchSuggestionsCache.clear()
            searchSuggestionsCache[cacheKey] = merged to now
        }
        merged
    }

    /**
     * Live Speed & Reliability Probe for all 5 InnerTube clients (shown in Settings UI).
     */
    suspend fun probeAllClients(
        context: Context,
        testVideoId: String = "dQw4w9WgXcQ"
    ): Map<InnerTubeClientProfile, InnerTubeClientProbeResult> = withContext(Dispatchers.IO) {
        VerifiedStreamingServersStore.ensureLoaded(context)
        val results = supervisorScope {
            InnerTubeClientProfile.entries.map { client ->
                async {
                    val t0 = System.currentTimeMillis()
                    val res = querySingleClient(client, testVideoId, preferredKbps = 160, needVideo = false)
                    val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    if (res != null) {
                        client to InnerTubeClientProbeResult(
                            client = client,
                            ok = true,
                            latencyMs = dt,
                            bitrateKbps = res.audioBitrateKbps,
                            detail = "${dt}ms • ${res.audioBitrateKbps}k"
                        )
                    } else {
                        client to InnerTubeClientProbeResult(
                            client = client,
                            ok = false,
                            latencyMs = dt,
                            detail = "Unavailable"
                        )
                    }
                }
            }.awaitAll().toMap()
        }
        _lastProbeResults.value = results
        results
    }

    /**
     * Turbo Multi-Range Parallel Audio Downloader:
     * Splits the file into N concurrent HTTP Range chunks (4 / 6 / 8) and writes them in parallel
     * into a temporary file, bypassing single-connection throttling for 4x-8x faster downloads!
     */
    private fun sanitizePlaybackUrlForRange(url: String): String {
        return url
            .replace(Regex("[?&]range=[^&]*"), "")
            .replace(Regex("[?&]rn=[^&]*"), "")
            .replace(Regex("[?&]rbuf=[^&]*"), "")
            .replace("&&", "&")
            .replace("?&", "?")
            .trimEnd('&', '?')
    }

    suspend fun downloadFileTurbo(
        context: Context,
        streamUrl: String,
        targetFile: File,
        expectedSizeBytes: Long = -1L,
        userAgent: String = InnerTubeClientProfile.ANDROID_VR.userAgent,
        isBackground: Boolean = false,
        maxThreadsOverride: Int = 0,
        onProgress: (percent: Int, speedMbps: Float) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        val cfg = InnerTubeStreamPrefsStore.ensureLoaded(context)
        val bgGen = backgroundGeneration.get()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.part")
        targetFile.parentFile?.mkdirs()
        if (tmpFile.exists()) tmpFile.delete()

        val startTimeMs = System.currentTimeMillis()
        try {
            if (isBackground && backgroundGeneration.get() != bgGen) return@withContext false

            val isGoogleVideo = streamUrl.contains("googlevideo.com", ignoreCase = true)
            // Extract clen= directly from googlevideo URL when JSON contentLength is absent (0ms, zero HTTP probe!)
            val clenFromUrl = Regex("[?&]clen=(\\d+)").find(streamUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            var totalBytes = if (expectedSizeBytes > 0L) expectedSizeBytes else clenFromUrl
            // googlevideo.com ALWAYS supports native &range=start-end — skip the extra 0-1 probe round-trip when size is known!
            var supportsRange = isGoogleVideo && totalBytes >= 200_000L

            if (!supportsRange) {
                // Only probe when contentLength is missing or host is non-googlevideo
                val probeReq = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=0-1")
                    .build()

                val probeCall = newTrackedCall(downloadHttpClient, probeReq, isBackground, bgGen) ?: return@withContext false
                try {
                    probeCall.execute().use { resp ->
                        if (resp.code == 206) {
                            supportsRange = true
                            val cr = resp.header("Content-Range").orEmpty()
                            val slashIdx = cr.lastIndexOf('/')
                            if (slashIdx > 0) {
                                val parsed = cr.substring(slashIdx + 1).trim().toLongOrNull()
                                if (parsed != null && parsed > 0L) totalBytes = parsed
                            }
                        } else if (resp.isSuccessful) {
                            val cl = resp.body?.contentLength() ?: -1L
                            if (cl > 0L) totalBytes = cl
                            if (isGoogleVideo && totalBytes >= 400_000L) supportsRange = true
                        }
                    }
                } finally {
                    releaseTrackedCall(probeCall, isBackground)
                }
            }

            if (isBackground && backgroundGeneration.get() != bgGen) return@withContext false
            if (!isBackground) onProgress(1, 0f)

            // 2. Parallel Multi-Range Download with Adaptive Anti-Throttle Concurrency + CDN Redirect Handling
            val cleanBaseUrl = if (isGoogleVideo) sanitizePlaybackUrlForRange(streamUrl) else streamUrl
            val turboMaxThr = LowEndDeviceTurboBooster.ensureLoaded(context).maxDownloadThreads.coerceIn(2, 6)
            val configuredMax = minOf(turboMaxThr, if (maxThreadsOverride > 0) maxThreadsOverride.coerceIn(2, 6) else cfg.downloadThreads.coerceIn(2, 6))
            val idealBySize = (totalBytes / 750_000L).toInt().coerceIn(2, configuredMax)
            val threads = if (isBackground) 2 else minOf(configuredMax, idealBySize)
            val sharedUrlRef = AtomicReference(cleanBaseUrl)
            val hardRejected = AtomicBoolean(false)
            if (cfg.turboParallelDownloads && supportsRange && totalBytes >= 200_000L) {
                RandomAccessFile(tmpFile, "rw").use { it.setLength(totalBytes) }

                val chunkSize = (totalBytes + threads - 1) / threads
                val downloaded = AtomicLong(0L)
                val lastReportMs = AtomicLong(0L)
                val abortDownload = AtomicBoolean(false)
                val chunkCalls = ConcurrentHashMap.newKeySet<Call>()

                val allOk = try {
                    coroutineScope {
                        (0 until threads).map { idx ->
                            val start = idx * chunkSize
                            val end = minOf(totalBytes - 1, start + chunkSize - 1)
                            async(Dispatchers.IO) {
                                if (start > end) return@async true
                                val ok = downloadSingleChunkWithRetry(
                                    urlRef = sharedUrlRef,
                                    userAgent = userAgent,
                                    tmpFile = tmpFile,
                                    startByte = start,
                                    endByte = end,
                                    totalBytes = totalBytes,
                                    downloadedCounter = downloaded,
                                    startTimeMs = startTimeMs,
                                    lastReportMs = lastReportMs,
                                    isBackground = isBackground,
                                    bgGen = bgGen,
                                    abortFlag = abortDownload,
                                    hardRejectedFlag = hardRejected,
                                    chunkCalls = chunkCalls,
                                    onProgress = onProgress
                                )
                                if (!ok && abortDownload.compareAndSet(false, true)) {
                                    // Immediately abort all sibling sockets instead of waiting for timeouts!
                                    chunkCalls.toList().forEach { runCatching { it.cancel() } }
                                }
                                ok
                            }
                        }.awaitAll().all { it }
                    }
                } finally {
                    chunkCalls.toList().forEach { runCatching { it.cancel() } }
                    chunkCalls.clear()
                }

                if (allOk && (!isBackground || backgroundGeneration.get() == bgGen) && tmpFile.length() == totalBytes) {
                    if (targetFile.exists()) targetFile.delete()
                    val renamed = tmpFile.renameTo(targetFile)
                    if (renamed) {
                        val elapsedSec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
                        val mbps = (totalBytes / (1024f * 1024f)) / elapsedSec
                        onProgress(100, mbps)
                        return@withContext true
                    }
                }
                if (tmpFile.exists()) tmpFile.delete()
                if (isBackground && backgroundGeneration.get() != bgGen) return@withContext false
                // If googlevideo returned 403/404/410, skip dead-URL single-stream fallback and switch clients immediately!
                if (hardRejected.get()) return@withContext false
            }

            // 3. Fast 128KB-buffered single-stream fallback
            val singleReq = Request.Builder()
                .url(sharedUrlRef.get())
                .header("User-Agent", userAgent)
                .build()
            val singleCall = newTrackedCall(downloadHttpClient, singleReq, isBackground, bgGen) ?: return@withContext false
            try {
                singleCall.execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext false
                    val body = resp.body ?: return@withContext false
                    val cl = body.contentLength().takeIf { it > 0L } ?: totalBytes
                    var done = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        tmpFile.outputStream().use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                if (isBackground && backgroundGeneration.get() != bgGen) return@withContext false
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (cl > 0L) {
                                    val pct = ((done * 100L) / cl).toInt().coerceIn(1, 99)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        val sec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
                                        onProgress(pct, (done / (1024f * 1024f)) / sec)
                                    }
                                }
                            }
                        }
                    }
                    if (done > 10_000L && (!isBackground || backgroundGeneration.get() == bgGen)) {
                        if (targetFile.exists()) targetFile.delete()
                        val ok = tmpFile.renameTo(targetFile)
                        if (ok) {
                            val sec = ((System.currentTimeMillis() - startTimeMs).coerceAtLeast(1L)) / 1000f
                            onProgress(100, (done / (1024f * 1024f)) / sec)
                            return@withContext true
                        }
                    }
                }
            } finally {
                releaseTrackedCall(singleCall, isBackground)
            }
            false
        } catch (ce: CancellationException) {
            runCatching { if (tmpFile.exists()) tmpFile.delete() }
            throw ce
        } catch (_: Throwable) {
            runCatching { if (tmpFile.exists()) tmpFile.delete() }
            false
        }
    }

    private fun downloadSingleChunkWithRetry(
        urlRef: AtomicReference<String>,
        userAgent: String,
        tmpFile: File,
        startByte: Long,
        endByte: Long,
        totalBytes: Long,
        downloadedCounter: AtomicLong,
        startTimeMs: Long,
        lastReportMs: AtomicLong,
        isBackground: Boolean,
        bgGen: Long,
        abortFlag: AtomicBoolean,
        hardRejectedFlag: AtomicBoolean,
        chunkCalls: MutableSet<Call>,
        onProgress: (Int, Float) -> Unit
    ): Boolean {
        for (attempt in 0 until 3) {
            if (abortFlag.get() || (isBackground && backgroundGeneration.get() != bgGen)) return false
            val activeUrl = urlRef.get()
            var writtenThisAttempt = 0L
            var activeCall: Call? = null
            try {
                val useYtRangeParam = activeUrl.contains("googlevideo.com", ignoreCase = true) && !activeUrl.contains("range=", ignoreCase = true)
                val reqBuilder = Request.Builder()
                    .header("User-Agent", userAgent)
                if (useYtRangeParam) {
                    val sep = if (activeUrl.contains("?")) "&" else "?"
                    reqBuilder.url("${activeUrl}${sep}range=$startByte-$endByte")
                } else {
                    reqBuilder.url(activeUrl).header("Range", "bytes=$startByte-$endByte")
                }
                activeCall = newTrackedCall(downloadHttpClient, reqBuilder.build(), isBackground, bgGen, chunkCalls) ?: return false
                if (abortFlag.get()) {
                    runCatching { activeCall.cancel() }
                    return false
                }
                activeCall.execute().use { resp ->
                    // Hard-abort ALL sibling chunks immediately on 403/404/410 (URL expired/rejected)!
                    if (resp.code in listOf(403, 404, 410)) {
                        hardRejectedFlag.set(true)
                        abortFlag.set(true)
                        return false
                    }
                    if (resp.code !in listOf(200, 206)) return@use
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("yt-ump")) {
                        hardRejectedFlag.set(true)
                        abortFlag.set(true)
                        return false
                    }
                    val body = resp.body ?: return@use
                    // Handle YouTube googlevideo text/plain edge-node redirect (very common on 4G+ carriers!)
                    if (ct.contains("text/plain")) {
                        val redirectUrl = body.string().trim()
                        if (redirectUrl.startsWith("https://")) {
                            urlRef.set(sanitizePlaybackUrlForRange(redirectUrl))
                            return@use
                        }
                        hardRejectedFlag.set(true)
                        abortFlag.set(true)
                        return false
                    }
                    RandomAccessFile(tmpFile, "rw").use { raf ->
                        raf.seek(startByte)
                        val buf = ByteArray(128 * 1024)
                        val expectedLen = (endByte - startByte + 1L)
                        body.byteStream().use { input ->
                            while (writtenThisAttempt < expectedLen) {
                                if (abortFlag.get() || (isBackground && backgroundGeneration.get() != bgGen)) return false
                                val toRead = minOf(buf.size.toLong(), expectedLen - writtenThisAttempt).toInt()
                                val n = input.read(buf, 0, toRead)
                                if (n <= 0) break
                                raf.write(buf, 0, n)
                                writtenThisAttempt += n
                                val curTotal = downloadedCounter.addAndGet(n.toLong())
                                val now = System.currentTimeMillis()
                                val prev = lastReportMs.get()
                                if (now - prev >= 120L && lastReportMs.compareAndSet(prev, now)) {
                                    val pct = ((curTotal * 100L) / totalBytes).toInt().coerceIn(1, 99)
                                    val sec = ((now - startTimeMs).coerceAtLeast(1L)) / 1000f
                                    onProgress(pct, (curTotal / (1024f * 1024f)) / sec)
                                }
                            }
                        }
                        if (writtenThisAttempt == expectedLen) return true
                    }
                }
            } catch (_: Throwable) {
                if (writtenThisAttempt > 0L) downloadedCounter.addAndGet(-writtenThisAttempt)
                if (abortFlag.get() || (isBackground && backgroundGeneration.get() != bgGen)) return false
            } finally {
                activeCall?.let { releaseTrackedCall(it, isBackground, chunkCalls) }
            }
        }
        return false
    }

    private suspend fun raceClients(
        clients: List<InnerTubeClientProfile>,
        videoId: String,
        preferredKbps: Int,
        needVideo: Boolean,
        isBackground: Boolean = false,
        bgGen: Long = 0L,
        forDownload: Boolean = false,
        timeoutMs: Long = 2_800L
    ): InnerTubeResolvedStream? = supervisorScope {
        val winner = CompletableDeferred<InnerTubeResolvedStream?>()
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()
        val hasDirectFast = clients.any { it.isDirectFastClient }
        val fallbackSecondary = AtomicReference<InnerTubeResolvedStream?>(null)
        val jobs = clients.map { client ->
            launch {
                val res = querySingleClient(client, videoId, preferredKbps, needVideo, isBackground, bgGen, raceCalls, forDownload)
                if (res != null && !winner.isCompleted) {
                    val isDirectPreferred = client.isDirectFastClient && !isHlsUrl(res.audioUrl)
                    if (isDirectPreferred || !hasDirectFast) {
                        if (winner.complete(res)) {
                            raceCalls.toList().forEach { runCatching { it.cancel() } }
                        }
                    } else {
                        // Keep HLS / Web winner ready; wait max 90ms for ANDROID_VR/TVHTML5 direct stream first
                        fallbackSecondary.compareAndSet(null, res)
                        delay(90L)
                        if (winner.complete(res)) {
                            raceCalls.toList().forEach { runCatching { it.cancel() } }
                        }
                    }
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            if (!winner.isCompleted) winner.complete(fallbackSecondary.get())
        }
        val best = withTimeoutOrNull(timeoutMs) { winner.await() } ?: fallbackSecondary.get()
        raceCalls.toList().forEach { runCatching { it.cancel() } }
        raceCalls.clear()
        jobs.forEach { it.cancel() }
        best
    }

    private fun probeSingleByteWindow(
        reqUrl: String,
        userAgent: String,
        rangeHeader: String?,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?,
        minBytes: Int = 4_096
    ): Boolean {
        val reqBuilder = Request.Builder().url(reqUrl).header("User-Agent", userAgent)
        if (!rangeHeader.isNullOrBlank()) reqBuilder.header("Range", rangeHeader)
        val call = newTrackedCall(streamProbeClient, reqBuilder.build(), isBackground, bgGen, raceCalls) ?: return false
        val tStart = System.currentTimeMillis()
        return try {
            call.execute().use { resp ->
                if (resp.code !in listOf(200, 206)) return false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("yt-ump")) return false
                val input = resp.body?.byteStream() ?: return false
                val buf = ByteArray(4 * 1024)
                var totalRead = 0
                while (totalRead < 8_192) {
                    if (isBackground && backgroundGeneration.get() != bgGen) return false
                    val n = input.read(buf)
                    if (n <= 0) break
                    totalRead += n
                    if (System.currentTimeMillis() - tStart > 1_900L) return false
                }
                totalRead >= minBytes
            }
        } finally {
            releaseTrackedCall(call, isBackground, raceCalls)
        }
    }

    private fun verifyStreamUnthrottled(
        url: String,
        userAgent: String,
        depth: Int = 0,
        isBackground: Boolean = false,
        bgGen: Long = 0L,
        raceCalls: MutableSet<Call>? = null,
        fromHlsManifest: Boolean = false
    ): Boolean {
        if (depth > 2) return false
        if (isBackground && backgroundGeneration.get() != bgGen) return false
        return runCatching {
            if (url.contains(".m3u8", true) || url.contains("manifest/hls", true)) {
                val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
                val call = newTrackedCall(streamProbeClient, req, isBackground, bgGen, raceCalls) ?: return false
                val text = try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) return false
                        resp.body?.string().orEmpty()
                    }
                } finally {
                    releaseTrackedCall(call, isBackground, raceCalls)
                }
                val sub = Regex("TYPE=AUDIO.*?URI=\"(https?://[^\"]+)\"").find(text)?.groupValues?.get(1)
                    ?: text.lines().map { it.trim() }.firstOrNull { it.startsWith("http") }
                    ?: return false
                return verifyStreamUnthrottled(sub, userAgent, depth + 1, isBackground, bgGen, raceCalls, fromHlsManifest = true)
            }

            // HLS segments reject Range headers on many YouTube edge servers -> plain GET first 4KB and close!
            if (fromHlsManifest) {
                return probeSingleByteWindow(url, userAgent, rangeHeader = null, isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls, minBytes = 2_048)
            }

            val isGvs = url.contains("googlevideo.com", ignoreCase = true) && !url.contains("range=", ignoreCase = true)
            if (isGvs) {
                val sep = if (url.contains("?")) "&" else "?"
                val clen = Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                // PO-Token 15-Second Freeze Guard:
                // YouTube's PO-Token-gated IOS/ANDROID_VR URLs allow bytes 0..256KB (~15s) then throw HTTP 403!
                // Probe byte 320KB FIRST (past the 15s cutoff) so any 403-gated stream is rejected in <300ms BEFORE playing!
                val enablePoProbe = VerifiedStreamingServersStore.prefs.value.enablePoToken320KbProbe
                if (enablePoProbe && clen > 360_000L) {
                    // Single-RTT 320KB probe proves BOTH reachability AND no 15-second PO-Token 403 cutoff!
                    return probeSingleByteWindow(
                        reqUrl = "${url}${sep}range=327680-335871",
                        userAgent = userAgent,
                        rangeHeader = null,
                        isBackground = isBackground,
                        bgGen = bgGen,
                        raceCalls = raceCalls
                    )
                }
                return probeSingleByteWindow(
                    reqUrl = "${url}${sep}range=0-8191",
                    userAgent = userAgent,
                    rangeHeader = null,
                    isBackground = isBackground,
                    bgGen = bgGen,
                    raceCalls = raceCalls
                )
            }

            probeSingleByteWindow(url, userAgent, rangeHeader = "bytes=0-8191", isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls)
        }.getOrDefault(false)
    }

    private fun querySingleClient(
        client: InnerTubeClientProfile,
        videoId: String,
        preferredKbps: Int,
        needVideo: Boolean,
        isBackground: Boolean = false,
        bgGen: Long = 0L,
        raceCalls: MutableSet<Call>? = null,
        forDownload: Boolean = false
    ): InnerTubeResolvedStream? {
        if (isBackground && backgroundGeneration.get() != bgGen) return null
        val t0 = System.currentTimeMillis()
        var apiCall: Call? = null
        return try {
            val clientJson = JSONObject().apply {
                put("clientName", client.apiClientName)
                put("clientVersion", client.apiClientVersion)
                put("hl", "he")
                put("gl", "IL")
                client.osName?.let { put("osName", it) }
                client.osVersion?.let { put("osVersion", it) }
                client.deviceMake?.let { put("deviceMake", it) }
                client.deviceModel?.let { put("deviceModel", it) }
                client.androidSdkVersion?.let { put("androidSdkVersion", it) }
            }
            val contextJson = JSONObject().apply {
                put("client", clientJson)
                if (client.requiresEmbedThirdParty) {
                    put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
                }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", contextJson)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val reqBuilder = Request.Builder()
                .url(client.endpointUrl)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("User-Agent", client.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", client.clientHeaderId)
                .header("X-YouTube-Client-Version", client.apiClientVersion)
            if (client.sendWebHeaders && client.originHeader.isNotBlank()) {
                reqBuilder.header("Origin", client.originHeader)
                reqBuilder.header("Referer", "${client.originHeader}/")
            }

            apiCall = newTrackedCall(apiHttpClient, reqBuilder.build(), isBackground, bgGen, raceCalls) ?: return null
            val raw = apiCall.execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (!apiCall.isCanceled()) markClientFail(client)
                    return null
                }
                resp.body?.string() ?: return null
            }
            releaseTrackedCall(apiCall, isBackground, raceCalls)
            apiCall = null

            if (isBackground && backgroundGeneration.get() != bgGen) return null
            val root = JSONObject(raw)
            val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
            if (!status.equals("OK", ignoreCase = true)) {
                // Only penalize client on systemic blocks, NOT per-video UNPLAYABLE/AGE_RESTRICTED!
                if (status.equals("LOGIN_REQUIRED", ignoreCase = true) || status.equals("ERROR", ignoreCase = true)) {
                    markClientFail(client)
                }
                return null
            }
            val streamingData = root.optJSONObject("streamingData") ?: run {
                markClientFail(client)
                return null
            }

            val hlsUrl = streamingData.optString("hlsManifestUrl").trim().takeIf { it.startsWith("http") }
            val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
            val muxed = streamingData.optJSONArray("formats") ?: JSONArray()

            val audioCandidates = mutableListOf<JSONObject>()
            val videoCandidates = mutableListOf<JSONObject>()

            fun isBlockedAdUrl(url: String): Boolean {
                val l = url.lowercase()
                return l.contains("adformat=") || l.contains("&oad=") || l.contains("?oad=") ||
                    l.contains("doubleclick.net") || l.contains("googlesyndication.com") || l.contains("dai.google.com")
            }

            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val u = f.optString("url").trim()
                if (u.isBlank() || isBlockedAdUrl(u)) continue
                val mime = f.optString("mimeType").lowercase()
                if (mime.startsWith("audio/")) audioCandidates.add(f)
                else if (mime.startsWith("video/")) videoCandidates.add(f)
            }
            for (i in 0 until muxed.length()) {
                val f = muxed.optJSONObject(i) ?: continue
                val u = f.optString("url").trim()
                if (u.isBlank() || isBlockedAdUrl(u)) continue
                if (audioCandidates.isEmpty()) audioCandidates.add(f)
                videoCandidates.add(f)
            }

            val durMs = root.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toLongOrNull()?.times(1000L) ?: 0L

            val bestVideoUrl = if (needVideo && videoCandidates.isNotEmpty()) {
                videoCandidates
                    .filter { it.optInt("height", 0) in 360..1080 }
                    .maxByOrNull { it.optInt("height", 0) }
                    ?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: videoCandidates.firstOrNull()?.optString("url")?.takeIf { it.isNotBlank() }
            } else null

            // For visionOS / IOS / IOS_MUSIC / IOS_PRODUCER playback, ONLY use unthrottled HLS manifest!
            // Direct iOS adaptiveFormats URLs without a PO Token pass the 8KB probe and then return HTTP 403 at ~12-15s!
            if (client.preferHlsPlayback) {
                if (!forDownload && !hlsUrl.isNullOrBlank()) {
                    if (verifyStreamUnthrottled(hlsUrl, client.userAgent, 0, isBackground, bgGen, raceCalls)) {
                        markClientSuccess(client, (System.currentTimeMillis() - t0).coerceAtLeast(1L))
                        return InnerTubeResolvedStream(
                            videoId = videoId,
                            audioUrl = hlsUrl,
                            videoUrl = if (needVideo) (bestVideoUrl ?: hlsUrl) else null,
                            audioMimeType = "application/x-mpegURL",
                            audioBitrateKbps = 128,
                            contentLengthBytes = -1L,
                            durationMs = durMs,
                            sourceClient = client,
                            latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        )
                    }
                }
                // Reject falling through to PO-token-gated iOS progressive URLs so ANDROID_VR / TVHTML5 win cleanly!
                if (!(isBackground && backgroundGeneration.get() != bgGen)) {
                    markClientFail(client)
                }
                return null
            }

            if (audioCandidates.isEmpty()) {
                markClientFail(client)
                return null
            }

            // Rank audio candidates:
            // - Data-Saver / Low quality (<= 80 kbps): prefer ultra-efficient 48-64k M4A/Opus (itag 139/249/250 -> ~60% less data!)
            // - Normal / High quality: prefer fast-start M4A (itag 140 has moov+sidx at byte 0 -> 1-shot start & seek!)
            val targetBps = preferredKbps.coerceIn(48, 320) * 1000
            val dataSavingMode = preferredKbps <= 80
            val highBitrateMode = preferredKbps >= 256
            val codecPref = VerifiedStreamingServersStore.prefs.value.preferredAudioCodec
            val rankedAudios = audioCandidates.sortedBy { f ->
                val bps = f.optInt("averageBitrate", f.optInt("bitrate", 128_000))
                val mime = f.optString("mimeType").lowercase()
                val itag = f.optInt("itag", 0)
                val codecPenalty = when {
                    codecPref == PreferredAudioCodec.OPUS -> when {
                        itag == 774 || (mime.contains("opus") && bps >= 120_000) -> 0
                        mime.contains("opus") -> 8_000
                        itag == 141 || itag == 140 -> 55_000
                        else -> 80_000
                    }
                    codecPref == PreferredAudioCodec.AAC_M4A -> when {
                        itag == 141 -> 0
                        itag == 140 || itag == 139 -> 4_000
                        mime.contains("mp4a") || mime.contains("mp4") -> 10_000
                        mime.contains("opus") -> 55_000
                        else -> 80_000
                    }
                    dataSavingMode -> when {
                        itag == 139 || itag == 249 || itag == 250 -> 0
                        mime.contains("opus") && bps <= 85_000 -> 4_000
                        mime.contains("mp4a") && bps <= 85_000 -> 6_000
                        else -> 45_000
                    }
                    highBitrateMode -> when {
                        itag == 141 || itag == 774 || bps >= 220_000 -> 0
                        itag == 251 || (mime.contains("opus") && bps >= 120_000) -> 8_000
                        itag == 140 -> 26_000
                        mime.contains("mp4a") || mime.contains("mp4") -> 32_000
                        else -> 65_000
                    }
                    else -> when {
                        itag == 140 || itag == 139 -> 0
                        mime.contains("mp4a") || mime.contains("mp4") -> 6_000
                        mime.contains("opus") -> 22_000
                        else -> 60_000
                    }
                }
                val audioTrackObj = f.optJSONObject("audioTrack")
                val dubPenalty = if (audioTrackObj != null && !audioTrackObj.optBoolean("audioIsDefault", true)) 500_000 else 0
                kotlin.math.abs(bps - targetBps) + codecPenalty + dubPenalty
            }

            // ANDROID_VR & TVHTML5 return direct unthrottled GVS URLs — skip probe for instant 1-RTT start.
            // VISION_OS / WEB_REMIX / WEB_CREATOR MUST pass the fast 8KB throughput probe so throttled URLs never win!
            val skipProbe = forDownload || client.isDirectFastClient
            val verifiedAudioObj = if (skipProbe) {
                rankedAudios.firstOrNull { cand ->
                    val u = cand.optString("url").trim()
                    u.startsWith("http") && (!forDownload || !isHlsUrl(u))
                }
            } else {
                rankedAudios.take(2).firstOrNull { cand ->
                    val u = cand.optString("url").trim()
                    u.isNotBlank() && (!forDownload || !isHlsUrl(u)) &&
                        verifyStreamUnthrottled(u, client.userAgent, 0, isBackground, bgGen, raceCalls)
                }
            }

            if (verifiedAudioObj == null) {
                if (!forDownload && !hlsUrl.isNullOrBlank() && needVideo && verifyStreamUnthrottled(hlsUrl, client.userAgent, 0, isBackground, bgGen, raceCalls)) {
                    failCooldownUntil.remove(client)
                    return InnerTubeResolvedStream(
                        videoId = videoId,
                        audioUrl = hlsUrl,
                        videoUrl = bestVideoUrl ?: hlsUrl,
                        audioMimeType = "application/x-mpegURL",
                        audioBitrateKbps = 128,
                        contentLengthBytes = -1L,
                        durationMs = durMs,
                        sourceClient = client,
                        latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    )
                }
                if (!(isBackground && backgroundGeneration.get() != bgGen)) {
                    markClientFail(client)
                }
                return null
            }

            markClientSuccess(client, (System.currentTimeMillis() - t0).coerceAtLeast(1L))
            val audioUrl = verifiedAudioObj.optString("url").trim()
            val bps = verifiedAudioObj.optInt("averageBitrate", verifiedAudioObj.optInt("bitrate", 128_000))
            val contentLen = verifiedAudioObj.optString("contentLength").toLongOrNull()
                ?: Regex("[?&]clen=(\\d+)").find(audioUrl)?.groupValues?.get(1)?.toLongOrNull()
                ?: -1L
            val finalDurMs = verifiedAudioObj.optString("approxDurationMs").toLongOrNull() ?: durMs

            InnerTubeResolvedStream(
                videoId = videoId,
                audioUrl = audioUrl,
                videoUrl = bestVideoUrl,
                audioMimeType = verifiedAudioObj.optString("mimeType", "audio/mp4"),
                audioBitrateKbps = (bps / 1000).coerceAtLeast(48),
                contentLengthBytes = contentLen,
                durationMs = finalDurMs,
                sourceClient = client,
                latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            )
        } catch (_: Throwable) {
            if (apiCall?.isCanceled() != true && !(isBackground && backgroundGeneration.get() != bgGen)) {
                markClientFail(client)
            }
            null
        } finally {
            apiCall?.let { releaseTrackedCall(it, isBackground, raceCalls) }
        }
    }

    private fun markClientSuccess(client: InnerTubeClientProfile, latencyMs: Long = 0L) {
        consecutiveClientFails[client]?.set(0)
        failCooldownUntil.remove(client)
        if (latencyMs > 0L) {
            val prev = clientAvgLatencyMs[client]
            val nextEma = if (prev == null) latencyMs else ((prev * 7L + latencyMs * 3L) / 10L)
            clientAvgLatencyMs[client] = nextEma.coerceIn(20L, 6_000L)
        }
    }

    private fun markClientFail(client: InnerTubeClientProfile) {
        val count = consecutiveClientFails.getOrPut(client) { AtomicInteger(0) }.incrementAndGet()
        if (count >= 3) {
            failCooldownUntil[client] = System.currentTimeMillis() + 45_000L
            consecutiveClientFails[client]?.set(0)
        }
    }
}

/**
 * Settings UI Card for InnerTube Multi-Client Stream Sources & Turbo Download Accelerator:
 * - Visual "Stream order" priority pills (1. visionOS, 2. Android VR, 3. WEB_REMIX, 4. TVHTML5, 5. WEB_CREATOR)
 * - Grouped toggles for Native clients, Web clients, and Creator clients + Up/Down priority controls
 * - Parallel Client Race (instant track loading) & Multi-Range Parallel Download Speed controls (4x / 6x / 8x)
 * - Live Client Speed Test showing exact millisecond latency per server
 */
@Composable
fun InnerTubeStreamSourcesCard(
    str: AppStrings,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    val cfg by InnerTubeStreamPrefsStore.settings.collectAsState()
    val probeResults by InnerTubeTurboStreamEngine.lastProbeResults.collectAsState()
    LaunchedEffect(Unit) { InnerTubeStreamPrefsStore.ensureLoaded(context) }

    var isProbing by remember { mutableStateOf(false) }
    var showAllServersDrawer by remember { mutableStateOf(false) }
    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 14.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("שרתי הזרמה מהירים (InnerTube Turbo)", "Fast Stream Servers (InnerTube Turbo)"),
                        color = lgAccent(),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        str.t(
                            "${cfg.enabledClients.size}/${InnerTubeClientProfile.entries.size} שרתי YouTube פעילים • טעינה מקבילית והאצת הורדות",
                            "${cfg.enabledClients.size}/${InnerTubeClientProfile.entries.size} YouTube clients active • parallel race & turbo downloads"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = {
                        InnerTubeStreamPrefsStore.resetDefaults(context)
                        InnerTubeTurboStreamEngine.clearCache()
                        vm.notifyStatus(str.t("סדר המקורות אופס לברירת מחדל מהירה", "Stream sources reset to fast defaults"))
                    }
                ) {
                    Text(str.t("אפס", "Reset"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // 1. Live Stream Order Priority Chips (matches screenshots!)
            Text(
                str.t("סדר עדיפות משיכת שירים (Stream order):", "Stream order:"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            val activeOrdered = cfg.orderedEnabledClients()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(activeOrdered, key = { _, c -> "ord_${c.name}" }) { idx, client ->
                    val probe = probeResults[client]
                    Row(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = idx == 0)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (idx == 0) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                            )
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}. ${client.displayName}",
                            color = if (idx == 0) SpotifyGreen else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (probe != null && probe.ok) {
                            Spacer(Modifier.width(5.dp))
                            Text("${probe.latencyMs}ms", color = SpotifyGreen, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. Turbo Speed & Parallel Download Controls
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("מרוץ לקוחות מקבילי (משיכה בשניות)", "Parallel Client Race (Instant Load)"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("פונה במקביל ל-4 השרתים המהירים ביותר ומפעיל מיד את המנצח", "Races top 4 fastest servers in parallel — fastest wins immediately"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.parallelRaceMode,
                            onCheckedChange = { v -> InnerTubeStreamPrefsStore.update(context) { it.copy(parallelRaceMode = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("הורדה מואצת במקביל (Turbo Multi-Range)", "Turbo Multi-Range Downloads"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("מפצל כל שיר לחיבורים מקבילים לעקיפת הגבלת מהירות ההורדה", "Splits downloads into parallel chunks to bypass throttling"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.turboParallelDownloads,
                            onCheckedChange = { v -> InnerTubeStreamPrefsStore.update(context) { it.copy(turboParallelDownloads = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }

                    AnimatedVisibility(visible = cfg.turboParallelDownloads) {
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
                            Text(
                                str.t("ערוצי הורדה מקבילים לשיר:", "Parallel download connections:"),
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    4 to "4x",
                                    6 to str.t("6x (מומלץ)", "6x (Best)"),
                                    8 to str.t("8x (טורבו)", "8x (Max)")
                                ).forEach { (threads, lbl) ->
                                    val sel = cfg.downloadThreads == threads
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                            )
                                            .clickable { InnerTubeStreamPrefsStore.update(context) { it.copy(downloadThreads = threads) } }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(lbl, color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("טעינה מוקדמת אוטומטית לשירים הבאים", "Auto-Prefetch Next 2 Queue Tracks"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("מושך קישורי סטרים מראש כדי שהשיר הבא יתחיל ב-0 שניות", "Pre-resolves upcoming tracks for zero-wait playback"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.autoPrefetchQueue,
                            onCheckedChange = { v -> InnerTubeStreamPrefsStore.update(context) { it.copy(autoPrefetchQueue = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("הזרמה מוקדמת לפלייליסט שלם בכניסה", "Auto Pre-Stream Entire Opened Playlist"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("מכין את כל שירי הפלייליסט ברקע מיד כשנכנסים אליו להפעלה מיידית", "Pre-resolves every song in any playlist you open for 0ms start"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.autoPrewarmPlaylist,
                            onCheckedChange = { v -> InnerTubeStreamPrefsStore.update(context) { it.copy(autoPrewarmPlaylist = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("הזרמה מוקדמת להצעות חיפוש, בית ואמנים", "Pre-Stream Search, Home & Artist Tracks"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("מושך מראש קישורי סטרים גם להצעות בחיפוש, תוצאות חיפוש ודפי אמנים", "Pre-warms live search suggestions, search results & artist songs"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.autoPrewarmSearchAndBrowse,
                            onCheckedChange = { v -> InnerTubeStreamPrefsStore.update(context) { it.copy(autoPrewarmSearchAndBrowse = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3. Live Speed Benchmark Button (always accessible without expanding all 14 servers)
            OutlinedButton(
                onClick = {
                    if (!isProbing) {
                        isProbing = true
                        scope.launch {
                            val res = InnerTubeTurboStreamEngine.probeAllClients(context)
                            isProbing = false
                            val working = res.values.filter { it.ok }.sortedBy { it.latencyMs }
                            if (working.isNotEmpty()) {
                                InnerTubeStreamPrefsStore.applyAutoSortedOrder(context, res)
                                showAllServersDrawer = true
                                val best = working.first()
                                vm.notifyStatus(
                                    str.t(
                                        "${working.size}/${res.size} שרתים פעילים (מוינו אוטומטית) • המהיר ביותר: ${best.client.displayName} (${best.latencyMs}ms)",
                                        "${working.size}/${res.size} servers live (auto-sorted) • Fastest: ${best.client.displayName} (${best.latencyMs}ms)"
                                    )
                                )
                            } else {
                                vm.notifyStatus(str.t("לא נמצאו מקורות זמינים כרגע — בדוק חיבור אינטרנט", "No clients reachable right now — check internet"))
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isProbing) {
                    CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("בודק מהירות של ${InnerTubeClientProfile.entries.size} שרתי InnerTube...", "Testing all ${InnerTubeClientProfile.entries.size} InnerTube servers..."), color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.Speed, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("בדוק ודרג אוטומטית ${InnerTubeClientProfile.entries.size} שרתים (Speed Test)", "Benchmark & Auto-Sort ${InnerTubeClientProfile.entries.size} Servers"), color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(8.dp))

            // 4. Collapsible 14-Server Priority & Toggle Drawer (keeps settings clean while preserving every single server!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (lg.isActive) Color.White.copy(alpha = 0.08f) else SpotifyCard)
                    .clickable { showAllServersDrawer = !showAllServersDrawer }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t(
                            "נהל ${InnerTubeClientProfile.entries.size} שרתי InnerTube (עדיפות והפעלה)",
                            "Manage ${InnerTubeClientProfile.entries.size} InnerTube Servers (Order & Toggles)"
                        ),
                        color = SpotifyWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (showAllServersDrawer) str.t("לחץ לכיווץ הרשימה", "Tap to collapse server list")
                        else str.t("${cfg.enabledClients.size} פעילים • לחץ לעריכת סדר ידני וכיבוי/הדלקה", "${cfg.enabledClients.size} active • tap for manual ordering & toggles"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Icon(
                    if (showAllServersDrawer) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = lgAccent(),
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = showAllServersDrawer) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    InnerTubeClientCategory.entries.forEach { category ->
                        val clientsInCat = cfg.streamOrder.filter { it.category == category }
                        if (clientsInCat.isNotEmpty()) {
                            Text(
                                text = category.title(isEn),
                                color = SpotifySubtle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp)
                            )
                            clientsInCat.forEach { client ->
                                val enabled = client in cfg.enabledClients
                                val orderIdx = cfg.streamOrder.indexOf(client)
                                val probe = probeResults[client]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .then(
                                            if (lg.isActive) {
                                                Modifier.liquidGlassCard(
                                                    cornerRadius = 16.dp,
                                                    tintColor = if (enabled) lgAccent() else Color.White,
                                                    tintStrength = if (enabled) 0.22f else 0.08f
                                                )
                                            } else {
                                                Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(if (enabled) omniBeatGlassSafeColor(Color(0xFF1A2A22)) else SpotifyCard)
                                            }
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Reorder priority arrows
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = "Up",
                                            tint = if (orderIdx > 0) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clickable(enabled = orderIdx > 0) {
                                                    InnerTubeStreamPrefsStore.moveClientOrder(context, client, -1)
                                                }
                                        )
                                        Icon(
                                            Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = "Down",
                                            tint = if (orderIdx < cfg.streamOrder.lastIndex) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clickable(enabled = orderIdx < cfg.streamOrder.lastIndex) {
                                                    InnerTubeStreamPrefsStore.moveClientOrder(context, client, +1)
                                                }
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(client.displayName, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                            if (probe != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .background(if (probe.ok) lgAccent().copy(alpha = 0.20f) else Color(0xFF4A2222))
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = if (probe.ok) probe.detail else str.t("לא זמין", "Blocked"),
                                                        color = if (probe.ok) lgAccent() else Color(0xFFFF8A80),
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                        Text(client.desc(isEn), color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.sp)
                                    }
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { checked ->
                                            val changed = InnerTubeStreamPrefsStore.toggleClient(context, client, checked)
                                            if (!changed) {
                                                vm.notifyStatus(str.t("חובה להשאיר לפחות מקור סטרים פעיל אחד", "At least one stream source must remain enabled"))
                                            }
                                        },
                                        colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
