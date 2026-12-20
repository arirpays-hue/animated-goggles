package com.sonify.app

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class EduChapterMarker(
    val timeMs: Long,
    val label: String
)

data class EduEpisodeDetails(
    val trackId: String,
    val showTitle: String,
    val author: String,
    val sourceBadge: String,
    val description: String = "",
    val publishDate: String = "",
    val episodeNumber: String = "",
    val seasonNumber: String = "",
    val transcriptUrl: String = "",
    val chapters: List<EduChapterMarker> = emptyList(),
    val directAudioUrl: String = ""
)

data class PodcastDownloadProgress(
    val trackId: String,
    val percent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val isActive: Boolean = true,
    val statusText: String = "",
    val errorMessage: String? = null
)

object DirectPodcastDownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _progressMap = MutableStateFlow<Map<String, PodcastDownloadProgress>>(emptyMap())
    val progressMap: StateFlow<Map<String, PodcastDownloadProgress>> = _progressMap.asStateFlow()

    fun isDownloading(trackId: String): Boolean = _progressMap.value[trackId]?.isActive == true

    fun cancelDownload(trackId: String) {
        activeJobs.remove(trackId)?.cancel()
        _progressMap.update { it - trackId }
    }

    fun clearError(trackId: String) {
        _progressMap.update { cur ->
            val entry = cur[trackId] ?: return@update cur
            if (entry.isActive) cur else cur - trackId
        }
    }

    fun deleteDownloadedEpisode(context: Context, track: Track, vm: AppViewModel) {
        cancelDownload(track.id)
        scope.launch {
            runCatching {
                vm.repo.deleteOfflineTrack(track.id)
                vm.offlineCatalog.remove(track.id)
                vm.prefs.edit()
                    .putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(vm.offlineCatalog.values.toList()))
                    .apply()
            }
            SavedPodcastsStore.removeDownloadedMetadata(context, track.id)
            withContext(Dispatchers.Main) {
                vm.refreshOfflineStorageState()
                val isEn = vm.uiState.value.strings.isEn
                vm.notifyStatus(
                    if (isEn) "Removed offline episode: ${track.title}"
                    else "הורדת הפרק הוסרה מהמכשיר: ${track.title}"
                )
            }
        }
    }

    fun startOrCancelDownload(
        context: Context,
        track: Track,
        vm: AppViewModel,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val isEn = vm.uiState.value.strings.isEn
        if (isDownloading(track.id)) {
            cancelDownload(track.id)
            val msg = if (isEn) "Download cancelled" else "ההורדה בוטלה"
            onResult?.invoke(false, msg)
            vm.notifyStatus(msg)
            return
        }

        val targetFile = vm.repo.getOfflineFile(track.id)
        if (targetFile.exists() && targetFile.length() > 8_192L) {
            SavedPodcastsStore.recordDownloadedMetadata(appCtx, track)
            vm.refreshOfflineStorageState()
            val msg = if (isEn) "Already downloaded offline" else "הפרק כבר שמור באופליין"
            onResult?.invoke(true, msg)
            return
        }

        if (vm.uiState.value.settings.offlineMode) {
            val msg = if (isEn) "Turn off Offline Mode to download" else "כבה מצב אופליין כדי להוריד פרקים"
            _progressMap.update {
                it + (track.id to PodcastDownloadProgress(track.id, isActive = false, errorMessage = msg))
            }
            onResult?.invoke(false, msg)
            return
        }

        _progressMap.update {
            it + (track.id to PodcastDownloadProgress(
                trackId = track.id,
                percent = 1,
                isActive = true,
                statusText = if (isEn) "Connecting..." else "מתחבר לשרת..."
            ))
        }

        val job = scope.launch {
            try {
                SonifyEducationalHub.registerDirectStreamIfMissing(track)
                var result: Pair<Boolean, String> = if (SonifyEducationalHub.isDirectEducationalTrack(track)) {
                    SonifyEducationalHub.downloadDirectEducationalAudioDetailed(
                        track = track,
                        targetFile = targetFile,
                        onProgressBytes = { pct, dlBytes, totalBytes ->
                            _progressMap.update { cur ->
                                cur + (track.id to PodcastDownloadProgress(
                                    trackId = track.id,
                                    percent = pct.coerceIn(1, 99),
                                    downloadedBytes = dlBytes,
                                    totalBytes = totalBytes,
                                    isActive = true,
                                    statusText = if (isEn) "Downloading..." else "מוריד פרק..."
                                ))
                            }
                        }
                    )
                } else {
                    vm.repo.downloadTrackOffline(
                        track = track,
                        settings = vm.uiState.value.settings,
                        onProgress = { pct ->
                            _progressMap.update { cur ->
                                cur + (track.id to PodcastDownloadProgress(
                                    trackId = track.id,
                                    percent = pct.coerceIn(1, 99),
                                    isActive = true,
                                    statusText = if (isEn) "Downloading..." else "מוריד פרק..."
                                ))
                            }
                        }
                    )
                }

                // Fallback: if direct RSS CDN failed, automatically download episode audio from YouTube!
                if (!result.first && isActive && SonifyEducationalHub.isDirectEducationalTrack(track)) {
                    _progressMap.update { cur ->
                        cur + (track.id to PodcastDownloadProgress(
                            trackId = track.id,
                            percent = 5,
                            isActive = true,
                            statusText = if (isEn) "Switching to backup source..." else "עובר למקור גיבוי..."
                        ))
                    }
                    val fallbackStream = runCatching {
                        vm.repo.resolveStreams(track, vm.uiState.value.settings, attemptIndex = 1, forDownload = true)
                    }.getOrNull()
                    if (fallbackStream != null && fallbackStream.audioUrl.startsWith("http")) {
                        result = SonifyEducationalHub.downloadUrlToFile(
                            audioUrl = fallbackStream.audioUrl,
                            userAgent = fallbackStream.userAgent,
                            cookie = fallbackStream.cookie,
                            codecLabel = fallbackStream.codecLabel,
                            targetFile = targetFile,
                            onProgressBytes = { pct, dlBytes, totalBytes ->
                                _progressMap.update { cur ->
                                    cur + (track.id to PodcastDownloadProgress(
                                        trackId = track.id,
                                        percent = pct.coerceIn(1, 99),
                                        downloadedBytes = dlBytes,
                                        totalBytes = totalBytes,
                                        isActive = true,
                                        statusText = if (isEn) "Downloading backup..." else "מוריד ממקור גיבוי..."
                                    ))
                                }
                            }
                        )
                    }
                }

                if (result.first && targetFile.exists() && targetFile.length() > 8_192L) {
                    runCatching { OfflineArtworkStore.downloadArtworkForTrack(appCtx, track) }
                    vm.offlineCatalog[track.id] = track
                    runCatching {
                        vm.prefs.edit()
                            .putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(vm.offlineCatalog.values.toList()))
                            .apply()
                    }
                    SavedPodcastsStore.recordDownloadedMetadata(appCtx, track)
                    _progressMap.update { it - track.id }
                    val sizeMb = String.format(Locale.US, "%.1f", targetFile.length() / (1024f * 1024f))
                    val okMsg = if (isEn) "Downloaded offline ($sizeMb MB) ✓" else "הפרק הורד לאופליין ($sizeMb MB) ✓"
                    withContext(Dispatchers.Main) {
                        vm.refreshOfflineStorageState()
                        vm.notifyStatus(okMsg)
                        onResult?.invoke(true, okMsg)
                    }
                } else {
                    val errText = result.second.ifBlank {
                        if (isEn) "Download failed" else "ההורדה נכשלה"
                    }
                    _progressMap.update { cur ->
                        cur + (track.id to PodcastDownloadProgress(
                            trackId = track.id,
                            percent = 0,
                            isActive = false,
                            errorMessage = errText
                        ))
                    }
                    withContext(Dispatchers.Main) {
                        vm.notifyStatus(errText)
                        onResult?.invoke(false, errText)
                    }
                }
            } catch (_: CancellationException) {
                runCatching { File(targetFile.parentFile, "${targetFile.name}.part").delete() }
                _progressMap.update { it - track.id }
            } catch (ex: Throwable) {
                runCatching { File(targetFile.parentFile, "${targetFile.name}.part").delete() }
                val errText = ex.message?.take(60) ?: if (isEn) "Download error" else "שגיאה בהורדה"
                _progressMap.update { cur ->
                    cur + (track.id to PodcastDownloadProgress(
                        trackId = track.id,
                        percent = 0,
                        isActive = false,
                        errorMessage = errText
                    ))
                }
                withContext(Dispatchers.Main) {
                    vm.notifyStatus(errText)
                    onResult?.invoke(false, errText)
                }
            } finally {
                activeJobs.remove(track.id)
            }
        }
        activeJobs[track.id] = job
    }
}

object SonifyEducationalHub {

    // Standard Android Chrome UA — never blocked with 403 by Podbean / Omny / Megaphone / Cloudflare!
    private const val EDU_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val PREFIX_RSS_PLAYLIST = "EDU_RSS_"
    private const val PREFIX_IA_PLAYLIST = "EDU_IA_"
    private const val PREFIX_LV_PLAYLIST = "EDU_LV_"
    private const val PREFIX_YT_PLAYLIST = "EDU_YT_"
    private const val PREFIX_EDU_TRACK = "edu_"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(16, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // Dedicated Download Client with ZERO callTimeout so large 30-120 minute podcast MP3s NEVER abort at 16s!
    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class EduShowMeta(
        val playlistId: String,
        val title: String,
        val author: String,
        val artworkUrl: String,
        val feedOrResourceUrl: String,
        val sourceBadge: String,
        val isAudiobook: Boolean = false,
        val ytQuery: String = ""
    )

    private data class EduSubCategorySpec(
        val key: String,
        val labelHe: String,
        val labelEn: String,
        val hebrewPodcastSeeds: List<String>,
        val globalPodcastSeeds: List<String>,
        val itunesTermHe: String,
        val itunesTermEn: String,
        val archiveLucene: String,
        val librivoxGenre: String,
        val ytLectureQueryHe: String,
        val ytLectureQueryEn: String
    )

    private val showRegistry = ConcurrentHashMap<String, EduShowMeta>()
    private val directTrackStreamUrls = ConcurrentHashMap<String, Pair<String, String>>()
    private val resolvedFinalUrlCache = ConcurrentHashMap<String, Triple<String, String?, Long>>() // trackId -> (finalUrl, cookie, ts)
    private val episodeDetailsCache = ConcurrentHashMap<String, EduEpisodeDetails>()
    private val rssEpisodesCache = ConcurrentHashMap<String, Pair<List<Track>, Long>>()
    private val transcriptCache = ConcurrentHashMap<String, List<Pair<Long, String>>>()

    private val subCategories: List<EduSubCategorySpec> = listOf(
        EduSubCategorySpec(
            key = "edu_science",
            labelHe = "מדע וטכנולוגיה",
            labelEn = "Science & Tech",
            hebrewPodcastSeeds = listOf("מדע גדול בקטנה", "המעבדה כאן", "עושים טכנולוגיה", "גיקונומי"),
            globalPodcastSeeds = listOf("Science Vs", "Ologies with Alie Ward", "Radiolab", "Huberman Lab"),
            itunesTermHe = "מדע טכנולוגיה",
            itunesTermEn = "science physics technology education",
            archiveLucene = "mediatype:audio AND (MIT OpenCourseWare OR physics lecture OR computer science lecture OR astronomy lecture)",
            librivoxGenre = "Science",
            ytLectureQueryHe = "מכון דוידסון מדע הרצאה",
            ytLectureQueryEn = "MIT OpenCourseWare Veritasium Kurzgesagt science lecture"
        ),
        EduSubCategorySpec(
            key = "edu_history",
            labelHe = "היסטוריה ותרבות",
            labelEn = "History & Culture",
            hebrewPodcastSeeds = listOf("עושים היסטוריה", "התשובה דורון פישלר", "קטעים בהיסטוריה", "היסטוריה גדולה בקטנה"),
            globalPodcastSeeds = listOf("Dan Carlin Hardcore History", "Throughline NPR", "You're Dead To Me BBC", "Stuff You Missed in History Class"),
            itunesTermHe = "היסטוריה",
            itunesTermEn = "world history documentary education",
            archiveLucene = "mediatype:audio AND (history lecture OR Yale Courses history OR ancient history lecture)",
            librivoxGenre = "History",
            ytLectureQueryHe = "עושים היסטוריה הרצאה אקדמית",
            ytLectureQueryEn = "Yale Open Courses CrashCourse world history lecture"
        ),
        EduSubCategorySpec(
            key = "edu_academic",
            labelHe = "הרצאות אקדמיות",
            labelEn = "Academic Courses",
            hebrewPodcastSeeds = listOf("האוניברסיטה המשודרת", "המעבדה כאן", "כאן הסכתים המנגנון", "שעה היסטורית"),
            globalPodcastSeeds = listOf("TED Talks Daily", "In Our Time BBC", "Sean Carroll Mindscape", "Lex Fridman Podcast"),
            itunesTermHe = "האוניברסיטה המשודרת",
            itunesTermEn = "university lecture course education",
            archiveLucene = "mediatype:audio AND (OpenCourseWare OR Stanford lecture OR Harvard lecture OR Yale lecture)",
            librivoxGenre = "Philosophy",
            ytLectureQueryHe = "האוניברסיטה הפתוחה הרצאה",
            ytLectureQueryEn = "MIT Stanford Harvard full university lecture"
        ),
        EduSubCategorySpec(
            key = "edu_mind_econ",
            labelHe = "כלכלה ופסיכולוגיה",
            labelEn = "Economy & Mind",
            hebrewPodcastSeeds = listOf("חיות כיס", "עושים פסיכולוגיה", "חושבים טוב יהודית כץ", "מחוץ לקופסה"),
            globalPodcastSeeds = listOf("Freakonomics Radio", "Hidden Brain", "Planet Money NPR", "The Happiness Lab"),
            itunesTermHe = "כלכלה פסיכולוגיה",
            itunesTermEn = "economics psychology cognitive science",
            archiveLucene = "mediatype:audio AND (economics lecture OR psychology lecture OR behavioral science)",
            librivoxGenre = "Psychology",
            ytLectureQueryHe = "חיות כיס פסיכולוגיה הרצאה",
            ytLectureQueryEn = "Stanford psychology economics lecture explained"
        ),
        EduSubCategorySpec(
            key = "edu_study_lang",
            labelHe = "לימודים ושפות",
            labelEn = "Study & Languages",
            hebrewPodcastSeeds = listOf("התשובה דורון פישלר", "לדעת יותר", "איך עושים את זה"),
            globalPodcastSeeds = listOf("6 Minute English BBC", "All Ears English", "Stuff You Should Know", "The English We Speak BBC"),
            itunesTermHe = "לימוד אנגלית",
            itunesTermEn = "learn english math study education",
            archiveLucene = "mediatype:audio AND (mathematics lecture OR calculus lecture OR English learning lesson)",
            librivoxGenre = "Education",
            ytLectureQueryHe = "הסבר מתמטיקה פיזיקה בגרות",
            ytLectureQueryEn = "Khan Academy 3Blue1Brown BBC Learning English lesson"
        ),
        EduSubCategorySpec(
            key = "edu_books",
            labelHe = "ספרי עיון והשכלה",
            labelEn = "Educational Books",
            hebrewPodcastSeeds = listOf("מה שכרוך כאן", "עושים תנך", "עושים היסטוריה"),
            globalPodcastSeeds = listOf("Philosophize This", "Literature and History", "The History of Philosophy"),
            itunesTermHe = "ספרים תרבות היסטוריה",
            itunesTermEn = "philosophy science books education",
            archiveLucene = "mediatype:audio AND (collection:librivoxaudio) AND (science OR history OR philosophy OR biography)",
            librivoxGenre = "Non-fiction",
            ytLectureQueryHe = "סיכום ספר עיון מדע פילוסופיה",
            ytLectureQueryEn = "science philosophy history non fiction audiobook"
        )
    )

    private val bannedJunkTerms = listOf(
        "מקהלת", "מלכות", "זאנוויל", "ויינברגר", "כפרות", "יום כיפור", "ראש השנה",
        "שנה טובה", "שבת קודש", "לכבוד שבת", "שמע ישראל", "shema", "yemenite",
        "ילדים שרים", "שירי ילדים", "חומר לימודי", "מדריך טיולים", "טיולים בחו",
        "קליפ רשמי", "official video", "official music", "official audio", "music video",
        "lyrics", "lyric video", "karaoke", "קריוקי", "מחרוזת", "רמיקס", "remix",
        "פלייבק", "אקורדים", "קאבר", "cover", "זמר", "אלבום חדש", "להיטים",
        "טראמפ", "trump", "נתניהו", "ביבי", "חדשות 12", "חדשות 13", "חדשות 14",
        "breaking news", "prank", "tik tok", "tiktok", "shorts", "#shorts",
        "funny fail", "gaming montage", "fortnite", "minecraft", "roblox", "gacha",
        "lofi hip hop", "chill beats", "study music", "relaxing music", "מוזיקה ללימודים",
        "מוזיקה לריכוז", "background music", "sleep music"
    )

    private val verifiedEduSignals = listOf(
        "היסטוריה", "מדע", "פיזיקה", "כימיה", "ביולוגיה", "מתמטיקה", "פסיכולוגיה",
        "כלכלה", "פילוסופיה", "טכנולוגיה", "אסטרונומיה", "רפואה", "הרצאה", "קורס",
        "אוניברסיט", "מכון דוידסון", "כאן הסכתים", "המעבדה", "חיות כיס", "התשובה",
        "עושים היסטוריה", "עושים טכנולוגיה", "עושים פסיכולוגיה", "גיקונומי", "בגרות",
        "שיעור", "הסבר", "מחקר", "אקדמ", "תאוריה", "איך עובד", "למה",
        "science", "history", "physics", "biology", "chemistry", "math", "calculus",
        "algebra", "psychology", "economics", "philosophy", "astronomy", "lecture",
        "course", "university", "mit", "stanford", "harvard", "yale", "oxford",
        "khan academy", "ted", "kurzgesagt", "veritasium", "3blue1brown", "crashcourse",
        "bbc", "radiolab", "ologies", "freakonomics", "huberman", "explained",
        "documentary", "educational", "learning", "lesson", "english"
    )

    fun isEducationalCategory(category: BrowseCategory): Boolean {
        return category.title.trim() == "לימודי" ||
            category.titleEn.equals("Educational", ignoreCase = true)
    }

    fun isEducationalPlaylistId(playlistId: String): Boolean {
        return playlistId.startsWith(PREFIX_RSS_PLAYLIST) ||
            playlistId.startsWith(PREFIX_IA_PLAYLIST) ||
            playlistId.startsWith(PREFIX_LV_PLAYLIST) ||
            playlistId.startsWith(PREFIX_YT_PLAYLIST)
    }

    fun isDirectEducationalTrack(track: Track): Boolean {
        return track.id.startsWith(PREFIX_EDU_TRACK) || directTrackStreamUrls.containsKey(track.id)
    }

    fun registerDirectStreamIfMissing(
        track: Track,
        description: String = "",
        publishDate: String = "",
        sourceBadge: String = ""
    ) {
        val url = track.localUri?.trim().orEmpty()
        val label = sourceBadge.ifBlank {
            when {
                track.id.startsWith("edu_rss_") -> "RSS Direct • MP3"
                track.id.startsWith("edu_ia_") -> "Archive.org • MP3"
                track.id.startsWith("edu_lv_") -> "LibriVox • MP3"
                else -> "Educational Audio"
            }
        }
        if (url.startsWith("http") && !directTrackStreamUrls.containsKey(track.id)) {
            directTrackStreamUrls[track.id] = url to label
        }
        if (!episodeDetailsCache.containsKey(track.id) && (description.isNotBlank() || publishDate.isNotBlank() || url.startsWith("http"))) {
            episodeDetailsCache[track.id] = EduEpisodeDetails(
                trackId = track.id,
                showTitle = track.artist,
                author = track.album,
                sourceBadge = label,
                description = description,
                publishDate = publishDate,
                chapters = extractChaptersFromDescription(description),
                directAudioUrl = url
            )
        }
    }

    fun getEpisodeDetails(track: Track): EduEpisodeDetails {
        episodeDetailsCache[track.id]?.let { return it }
        val badge = when {
            track.id.startsWith("edu_rss_") -> "RSS Direct • MP3"
            track.id.startsWith("edu_ia_") -> "Archive.org Academic"
            track.id.startsWith("edu_lv_") -> "LibriVox Audiobook"
            else -> "Educational Audio"
        }
        return EduEpisodeDetails(
            trackId = track.id,
            showTitle = track.artist,
            author = track.album,
            sourceBadge = badge,
            directAudioUrl = directTrackStreamUrls[track.id]?.first ?: track.localUri.orEmpty()
        )
    }

    fun clearCachedStreamForTrack(trackId: String) {
        resolvedFinalUrlCache.remove(trackId)
    }

    private fun rawDirectUrlAndLabel(track: Track): Pair<String, String>? {
        directTrackStreamUrls[track.id]?.let { (url, label) ->
            if (url.startsWith("http")) return url to label
        }
        if (track.id.startsWith(PREFIX_EDU_TRACK) && !track.localUri.isNullOrBlank() && track.localUri.startsWith("http")) {
            val label = when {
                track.id.startsWith("edu_rss_") -> "RSS Podcast Audio"
                track.id.startsWith("edu_ia_") -> "Academic Lecture MP3"
                track.id.startsWith("edu_lv_") -> "LibriVox Audiobook MP3"
                else -> "Educational Audio"
            }
            return track.localUri to label
        }
        return null
    }

    fun resolveDirectEducationalStream(track: Track): ResolvedStreams? {
        val (rawUrl, label) = rawDirectUrlAndLabel(track) ?: return null
        val cached = resolvedFinalUrlCache[track.id]
        val finalUrl = if (cached != null && (System.currentTimeMillis() - cached.third) < 20L * 60_000L) cached.first else rawUrl
        return ResolvedStreams(
            audioUrl = finalUrl,
            userAgent = EDU_UA,
            cookie = cached?.second,
            codecLabel = label
        )
    }

    /**
     * Bulletproof 2-Layer Stream Resolver for RSS / Archive / LibriVox episodes:
     * - Attempt 0: Follows ALL HTTP/HTTPS tracking redirects (Podtrac, Megaphone, Omny, Podbean, Spreaker)
     *   via OkHttp with standard Chrome UA + Range probe, returning the verified final direct CDN MP3/M4A URL!
     * - Attempt >= 1 (or if RSS CDN is unreachable/403): Automatically searches & resolves the same episode
     *   from YouTube audio so playback NEVER hangs forever at 0:00!
     */
    suspend fun resolveDirectEducationalStreamSuspend(
        track: Track,
        attemptIndex: Int = 0,
        ytAudioFallback: (suspend (String) -> ResolvedStreams?)? = null
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        val pair = rawDirectUrlAndLabel(track)
        if (pair != null && attemptIndex == 0) {
            val (rawUrl, label) = pair
            val cached = resolvedFinalUrlCache[track.id]
            if (cached != null && (System.currentTimeMillis() - cached.third) < 20L * 60_000L) {
                return@withContext ResolvedStreams(
                    audioUrl = cached.first,
                    userAgent = EDU_UA,
                    cookie = cached.second,
                    codecLabel = label
                )
            }
            val probed = probeAndResolveRedirectedAudioUrl(rawUrl)
            if (probed != null) {
                resolvedFinalUrlCache[track.id] = Triple(probed.first, probed.second, System.currentTimeMillis())
                return@withContext ResolvedStreams(
                    audioUrl = probed.first,
                    userAgent = EDU_UA,
                    cookie = probed.second,
                    codecLabel = label
                )
            }
        }

        // Layer 2: Automatic fallback to YouTube episode audio if RSS CDN failed or ExoPlayer retried!
        if (ytAudioFallback != null) {
            val cleanTitle = track.title.replace(Regex("\\[[^\\]]*\\]"), "").trim()
            val query = "${track.artist} $cleanTitle".trim()
            val ytStream = runCatching { ytAudioFallback(query) }.getOrNull()
            if (ytStream != null) {
                return@withContext ytStream.copy(codecLabel = "YouTube Fallback • ${ytStream.codecLabel}")
            }
        }

        // Last resort: return normalized HTTPS direct URL with Chrome UA
        pair?.let { (rawUrl, label) ->
            val safeUrl = if (rawUrl.startsWith("http://")) rawUrl.replaceFirst("http://", "https://") else rawUrl
            ResolvedStreams(audioUrl = safeUrl, userAgent = EDU_UA, codecLabel = label)
        }
    }

    private fun unwrapChainedAdTrackingPrefix(rawUrl: String): String? {
        val low = rawUrl.lowercase(Locale.ROOT)
        val isKnownWrapper = listOf(
            "chtbl.com/track/",
            "dts.podtrac.com/redirect.",
            "pdst.fm/e/",
            "pscrb.fm/rss/p/",
            "claritaspod.com/measure/",
            "op3.dev/e/",
            "prfx.byspotify.com/e/",
            "pfx.vpixl.com/",
            "pdcn.co/e/"
        ).any { low.contains(it) }
        if (!isKnownWrapper) return null
        val nestedIdx = rawUrl.indexOf("https://", startIndex = 10).takeIf { it > 0 }
            ?: rawUrl.indexOf("http://", startIndex = 10).takeIf { it > 0 }
        if (nestedIdx != null) {
            return rawUrl.substring(nestedIdx).replaceFirst("http://", "https://")
        }
        val afterMarker = listOf("/redirect.mp3/", "/redirect.m4a/", "/e/", "/measure/", "/rss/p/")
            .firstNotNullOfOrNull { marker ->
                val idx = low.indexOf(marker)
                if (idx > 0) rawUrl.substring(idx + marker.length).trimStart('/') else null
            }
        if (!afterMarker.isNullOrBlank() && afterMarker.contains(".") && !afterMarker.startsWith("http")) {
            return "https://$afterMarker"
        }
        return null
    }

    private fun probeAndResolveRedirectedAudioUrl(rawUrl: String): Pair<String, String?>? {
        val unwrapped = unwrapChainedAdTrackingPrefix(rawUrl)
        val candidates = buildList {
            if (!unwrapped.isNullOrBlank() && unwrapped.startsWith("http")) add(unwrapped)
            if (rawUrl.startsWith("http://")) add(rawUrl.replaceFirst("http://", "https://"))
            add(rawUrl)
        }.distinct()

        for (candidate in candidates) {
            val res = runCatching {
                val req = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", EDU_UA)
                    .header("Accept", "audio/*, */*;q=0.8")
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=0-1023")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code !in listOf(200, 206)) return@use null
                    val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                    if (ct.contains("text/html") || ct.contains("application/xml")) return@use null
                    val finalUrl = resp.request.url.toString()
                    val cookies = resp.headers("Set-Cookie")
                        .map { it.substringBefore(";").trim() }
                        .filter { it.isNotBlank() }
                        .joinToString("; ")
                        .takeIf { it.isNotBlank() }
                    finalUrl to cookies
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    suspend fun fetchRssTranscriptLines(track: Track): List<Pair<Long, String>> = withContext(Dispatchers.IO) {
        transcriptCache[track.id]?.let { return@withContext it }
        val url = episodeDetailsCache[track.id]?.transcriptUrl.orEmpty()
        if (!url.startsWith("http")) return@withContext emptyList()
        val raw = httpGetString(url) ?: return@withContext emptyList()
        val parsed = parseTranscriptText(raw)
        if (parsed.isNotEmpty()) transcriptCache[track.id] = parsed
        parsed
    }

    private fun parseTranscriptText(raw: String): List<Pair<Long, String>> {
        val out = mutableListOf<Pair<Long, String>>()
        val timeRegex = Regex("""(\d{1,2}:)?(\d{2}):(\d{2})[.,]\d{3}\s*-->""")
        val lines = raw.replace("\r\n", "\n").lines()
        var i = 0
        while (i < lines.size) {
            val ln = lines[i].trim()
            val m = timeRegex.find(ln)
            if (m != null) {
                val hrs = m.groupValues[1].removeSuffix(":").toLongOrNull() ?: 0L
                val min = m.groupValues[2].toLongOrNull() ?: 0L
                val sec = m.groupValues[3].toLongOrNull() ?: 0L
                val tsMs = (hrs * 3600L + min * 60L + sec) * 1000L
                val sb = StringBuilder()
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(stripHtmlTags(lines[i]))
                    i++
                }
                val text = sb.toString().trim()
                if (text.isNotBlank()) out.add(tsMs to text)
            } else {
                i++
            }
        }
        if (out.isEmpty()) {
            lines.map { stripHtmlTags(it) }.filter { it.length >= 6 }.take(200).forEachIndexed { idx, txt ->
                out.add((idx * 8_000L) to txt)
            }
        }
        return out
    }

    suspend fun downloadDirectEducationalAudio(
        track: Track,
        targetFile: File,
        onProgress: (Int) -> Unit = {}
    ): Pair<Boolean, String> = downloadDirectEducationalAudioDetailed(
        track = track,
        targetFile = targetFile,
        onProgressBytes = { pct, _, _ -> onProgress(pct) }
    )

    suspend fun downloadDirectEducationalAudioDetailed(
        track: Track,
        targetFile: File,
        onProgressBytes: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val stream = resolveDirectEducationalStreamSuspend(track, attemptIndex = 0)
            ?: return@withContext false to "לא נמצא קישור אודיו ישיר לפרק"
        downloadUrlToFile(
            audioUrl = stream.audioUrl,
            userAgent = stream.userAgent.ifBlank { EDU_UA },
            cookie = stream.cookie,
            codecLabel = stream.codecLabel,
            targetFile = targetFile,
            onProgressBytes = onProgressBytes
        )
    }

    internal suspend fun downloadUrlToFile(
        audioUrl: String,
        userAgent: String,
        cookie: String?,
        codecLabel: String,
        targetFile: File,
        onProgressBytes: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val rb = Request.Builder()
            .url(audioUrl)
            .header("User-Agent", userAgent.ifBlank { EDU_UA })
            .header("Accept", "audio/*, */*;q=0.8")
            .header("Accept-Encoding", "identity")
            .header("Connection", "keep-alive")
        if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)

        targetFile.parentFile?.mkdirs()
        val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            downloadHttpClient.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    return@withContext false to "שגיאת שרת (HTTP ${resp.code})"
                }
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (ct.contains("text/html") || ct.contains("application/xml")) {
                    return@withContext false to "השרת החזיר דף שגיאה במקום קובץ שמע"
                }
                val body = resp.body ?: return@withContext false to "תגובה ריקה מהשרת"
                val total = body.contentLength()
                var copied = 0L
                var lastPct = -1
                var lastNotifyMs = 0L
                body.byteStream().use { inp ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(32_768)
                        while (isActive) {
                            val r = inp.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            copied += r
                            val now = System.currentTimeMillis()
                            if (total > 0L) {
                                val pct = ((copied * 100L) / total).toInt().coerceIn(1, 99)
                                if (pct != lastPct || (now - lastNotifyMs) >= 350L) {
                                    lastPct = pct
                                    lastNotifyMs = now
                                    onProgressBytes(pct, copied, total)
                                }
                            } else if ((now - lastNotifyMs) >= 400L) {
                                lastNotifyMs = now
                                val estPct = ((copied / (1024L * 1024L)).toInt() * 3).coerceIn(5, 92)
                                onProgressBytes(estPct, copied, -1L)
                            }
                        }
                        out.flush()
                    }
                }
                if (!isActive) {
                    tmp.delete()
                    return@withContext false to "ההורדה בוטלה"
                }
                if (tmp.exists() && tmp.length() > 8_192L) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!tmp.renameTo(targetFile)) {
                        tmp.copyTo(targetFile, overwrite = true)
                        tmp.delete()
                    }
                    onProgressBytes(100, targetFile.length(), targetFile.length())
                    true to codecLabel
                } else {
                    tmp.delete()
                    false to "קובץ האודיו שהורד ריק"
                }
            }
        } catch (ce: CancellationException) {
            runCatching { tmp.delete() }
            throw ce
        } catch (ex: Throwable) {
            runCatching { tmp.delete() }
            false to (ex.message?.take(60) ?: "שגיאה בהורדת הפרק")
        }
    }

    fun buildEducationalSubFilters(category: BrowseCategory) =
        CategoryHubBlueprints.specFor(category).subFilters.let { existing ->
            val template = existing.firstOrNull() ?: return@let existing
            subCategories.map { sub ->
                template.copy(labelHe = sub.labelHe, labelEn = sub.labelEn, query = sub.key)
            }
        }

    fun isStrictlyEducationalTrack(track: Track): Boolean {
        val combined = "${track.title} ${track.artist} ${track.album}".lowercase(Locale.ROOT)
        if (bannedJunkTerms.any { combined.contains(it) }) return false
        if (track.durationMs in 1L..210_000L && !combined.contains("ted") && !combined.contains("khan") && !combined.contains("הסבר")) {
            return false
        }
        return verifiedEduSignals.any { combined.contains(it) }
    }

    suspend fun loadEducationalHub(
        category: BrowseCategory,
        subFilterIndex: Int,
        settings: AppSettings,
        ytSearchFallback: suspend (String, Int) -> List<Track>
    ): CategoryHubState = withContext(Dispatchers.IO) {
        val isEn = settings.language == AppLanguage.ENGLISH
        val eduFilters = buildEducationalSubFilters(category)

        if (settings.offlineMode) {
            return@withContext CategoryHubState(
                category = category,
                layout = CategoryHubLayout.GRID_SHOWS,
                subFilters = eduFilters,
                selectedSubFilterIndex = subFilterIndex,
                isLoading = false
            )
        }

        val activeSub = subCategories.getOrNull(subFilterIndex)

        val bundle = coroutineScope {
            val hePodJob = async {
                val seeds = activeSub?.hebrewPodcastSeeds ?: listOf(
                    "עושים היסטוריה", "התשובה דורון פישלר", "חיות כיס", "המעבדה כאן",
                    "מדע גדול בקטנה", "גיקונומי", "עושים טכנולוגיה", "עושים פסיכולוגיה", "קטעים בהיסטוריה"
                )
                fetchItunesEducationalShows(seeds, activeSub?.itunesTermHe ?: "מדע היסטוריה", country = "IL", requireHebrew = true, limitTotal = 12)
            }
            val globalPodJob = async {
                val seeds = activeSub?.globalPodcastSeeds ?: listOf(
                    "TED Talks Daily", "Stuff You Should Know", "Science Vs", "Ologies with Alie Ward",
                    "Radiolab", "6 Minute English BBC", "Huberman Lab", "Freakonomics Radio"
                )
                fetchItunesEducationalShows(seeds, activeSub?.itunesTermEn ?: "science history education", country = "US", requireHebrew = false, limitTotal = 10)
            }
            val archiveJob = async {
                val lucene = activeSub?.archiveLucene
                    ?: "mediatype:audio AND (MIT OpenCourseWare OR Stanford lecture OR Yale lecture OR physics lecture OR history lecture)"
                fetchInternetArchiveCourses(lucene, maxShows = 8)
            }
            val librivoxJob = async {
                fetchLibriVoxEducationalBooks(activeSub?.librivoxGenre ?: "Science", maxBooks = 8)
            }
            val ytJob = async {
                val q = if (isEn) activeSub?.ytLectureQueryEn ?: "MIT OpenCourseWare TED-Ed Veritasium Kurzgesagt science lecture"
                else activeSub?.ytLectureQueryHe ?: "האוניברסיטה הפתוחה מכון דוידסון עושים היסטוריה הרצאה"
                runCatching { ytSearchFallback(q, 14) }
                    .getOrDefault(emptyList())
                    .filter { isStrictlyEducationalTrack(it) }
                    .map { it.copy(isPodcast = true) }
                    .take(8)
            }
            EduFetchBundle(hePodJob.await(), globalPodJob.await(), archiveJob.await(), librivoxJob.await(), ytJob.await())
        }

        val featuredEpisodes = coroutineScope {
            val topShows = (if (isEn) bundle.globalPodcasts.take(2) + bundle.hePodcasts.take(1)
            else bundle.hePodcasts.take(3) + bundle.globalPodcasts.take(1))
                .distinctBy { it.playlistId }
                .take(3)
            val rssJobs = topShows.map { show -> async { fetchRssFeedEpisodes(show, maxEpisodes = 5) } }
            val iaJob = async {
                bundle.archiveCourses.firstOrNull()?.let { fetchInternetArchiveCourseTracks(it, maxTracks = 4) } ?: emptyList()
            }
            (rssJobs.awaitAll().flatten() + iaJob.await()).distinctBy { it.id }
        }

        val primaryGrid = when {
            activeSub?.key == "edu_academic" -> (bundle.archiveCourses + bundle.hePodcasts + bundle.globalPodcasts)
            activeSub?.key == "edu_books" -> (bundle.librivoxBooks + bundle.hePodcasts + bundle.globalPodcasts)
            isEn -> (bundle.globalPodcasts + bundle.archiveCourses + bundle.librivoxBooks)
            else -> (bundle.hePodcasts + bundle.globalPodcasts.take(4) + bundle.archiveCourses.take(3))
        }.distinctBy { it.playlistId }.take(12).map { it.toRemotePlaylist() }

        val shelves = mutableListOf<CategoryHubShelfData>()
        if (bundle.hePodcasts.isNotEmpty() && (!isEn || activeSub == null)) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_il_$subFilterIndex",
                    title = if (isEn) "Israeli Educational Podcasts (Direct RSS)" else "פודקאסטים לימודיים מובילים בישראל (RSS)",
                    remotePlaylists = bundle.hePodcasts.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.archiveCourses.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_archive_$subFilterIndex",
                    title = if (isEn) "University Lectures & OpenCourseWare (Archive.org)" else "הרצאות אקדמיות ואוניברסיטאות (MIT / Archive.org)",
                    remotePlaylists = bundle.archiveCourses.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.globalPodcasts.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_global_$subFilterIndex",
                    title = if (isEn) "Top Global Knowledge Shows (TED / BBC / Science)" else "מדע, היסטוריה וידע מהעולם (TED / BBC / Science)",
                    remotePlaylists = bundle.globalPodcasts.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.librivoxBooks.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_librivox_$subFilterIndex",
                    title = if (isEn) "Free Educational Audiobooks (LibriVox)" else "ספרי עיון, מדע ופילוסופיה חינמיים (LibriVox)",
                    remotePlaylists = bundle.librivoxBooks.map { it.toRemotePlaylist() }
                )
            )
        }

        val topTracks = (featuredEpisodes + bundle.ytLectures).distinctBy { it.id }.take(20)
        val heroArt = primaryGrid.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: shelves.firstOrNull()?.remotePlaylists?.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: topTracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: ""

        CategoryHubState(
            category = category,
            layout = CategoryHubLayout.GRID_SHOWS,
            subFilters = eduFilters,
            selectedSubFilterIndex = subFilterIndex,
            heroArtworkUrl = heroArt,
            shelves = shelves,
            gridShows = primaryGrid,
            topTracks = topTracks,
            isLoading = false
        )
    }

    suspend fun fetchEducationalPlaylistTracks(
        playlistId: String,
        fallbackCoverUrl: String = "",
        fallbackArtist: String = "",
        ytSearchFallback: suspend (String, Int) -> List<Track>
    ): List<Track> = withContext(Dispatchers.IO) {
        val meta = showRegistry[playlistId]
        when {
            playlistId.startsWith(PREFIX_RSS_PLAYLIST) -> {
                if (meta != null) {
                    val eps = fetchRssFeedEpisodes(meta, maxEpisodes = 40)
                    if (eps.isNotEmpty()) return@withContext eps
                    val fallbackQ = "${meta.title} ${meta.author} פודקאסט".trim()
                    return@withContext runCatching { ytSearchFallback(fallbackQ, 18) }
                        .getOrDefault(emptyList())
                        .filter { isStrictlyEducationalTrack(it) }
                        .map { it.copy(isPodcast = true) }
                }
                emptyList()
            }
            playlistId.startsWith(PREFIX_IA_PLAYLIST) -> {
                val identifier = playlistId.removePrefix(PREFIX_IA_PLAYLIST)
                val effMeta = meta ?: EduShowMeta(
                    playlistId = playlistId,
                    title = fallbackArtist.ifBlank { identifier },
                    author = "Internet Archive",
                    artworkUrl = fallbackCoverUrl.ifBlank { "https://archive.org/services/img/$identifier" },
                    feedOrResourceUrl = identifier,
                    sourceBadge = "Archive.org"
                )
                fetchInternetArchiveCourseTracks(effMeta, maxTracks = 45)
            }
            playlistId.startsWith(PREFIX_LV_PLAYLIST) -> {
                if (meta != null) fetchRssFeedEpisodes(meta, maxEpisodes = 50) else emptyList()
            }
            playlistId.startsWith(PREFIX_YT_PLAYLIST) -> {
                val q = meta?.ytQuery?.takeIf { it.isNotBlank() } ?: fallbackArtist.ifBlank { "הרצאה מדעית" }
                runCatching { ytSearchFallback(q, 24) }
                    .getOrDefault(emptyList())
                    .filter { isStrictlyEducationalTrack(it) }
                    .map { it.copy(isPodcast = true) }
            }
            else -> emptyList()
        }
    }

    private suspend fun fetchItunesEducationalShows(
        seedNames: List<String>,
        extraTerm: String,
        country: String,
        requireHebrew: Boolean,
        limitTotal: Int
    ): List<EduShowMeta> = coroutineScope {
        val seedJobs = seedNames.take(6).map { name ->
            async { queryItunesPodcasts(term = name, country = country, limit = 2, requireEduGenre = false) }
        }
        val genreJob = async {
            queryItunesPodcasts(term = extraTerm, country = country, limit = 10, requireEduGenre = true)
        }
        val combined = (seedJobs.awaitAll().flatten() + genreJob.await())
            .distinctBy { it.feedOrResourceUrl.lowercase(Locale.ROOT) }
            .filter { show ->
                val txt = "${show.title} ${show.author}".lowercase(Locale.ROOT)
                val notBanned = bannedJunkTerms.none { txt.contains(it) }
                val langOk = !requireHebrew || show.title.any { it in '\u0590'..'\u05FF' } || show.author.any { it in '\u0590'..'\u05FF' }
                notBanned && langOk && show.feedOrResourceUrl.startsWith("http")
            }
            .take(limitTotal)

        combined.forEach { showRegistry[it.playlistId] = it }
        combined
    }

    private fun queryItunesPodcasts(
        term: String,
        country: String,
        limit: Int,
        requireEduGenre: Boolean
    ): List<EduShowMeta> {
        val enc = URLEncoder.encode(term.trim(), "UTF-8")
        val genreParam = if (requireEduGenre) "&genreId=1304" else ""
        val url = "https://itunes.apple.com/search?term=$enc&media=podcast&entity=podcast&country=$country&limit=$limit$genreParam"
        val body = httpGetString(url) ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()

        val allowedGenreHints = setOf(
            "education", "science", "history", "technology", "business", "society & culture",
            "language learning", "courses", "how to", "self-improvement", "philosophy", "documentary",
            "natural sciences", "physics", "social sciences", "health & fitness", "books"
        )

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val feedUrl = obj.optString("feedUrl").trim()
            if (!feedUrl.startsWith("http")) continue
            val title = obj.optString("collectionName").ifBlank { obj.optString("trackName") }.trim()
            if (title.isBlank()) continue
            val author = obj.optString("artistName").trim().ifBlank { "Educational Podcast" }
            val art = obj.optString("artworkUrl600").ifBlank { obj.optString("artworkUrl100") }.trim()
            val primaryGenre = obj.optString("primaryGenreName").lowercase(Locale.ROOT)
            val genresArr = obj.optJSONArray("genres")
            val allGenres = buildString {
                append(primaryGenre).append(' ')
                if (genresArr != null) {
                    for (g in 0 until genresArr.length()) append(genresArr.optString(g).lowercase(Locale.ROOT)).append(' ')
                }
            }
            if (primaryGenre == "music" || primaryGenre == "true crime" || primaryGenre == "sports") continue
            if (requireEduGenre && allowedGenreHints.none { allGenres.contains(it) }) continue

            val idHash = feedUrl.hashCode().toUInt().toString(16)
            val pid = "${PREFIX_RSS_PLAYLIST}$idHash"
            val badge = obj.optString("primaryGenreName").ifBlank { "Podcast" }
            out.add(EduShowMeta(pid, title, author, art, feedUrl, badge))
        }
        return out
    }

    private fun fetchRssFeedEpisodes(show: EduShowMeta, maxEpisodes: Int): List<Track> {
        val cacheKey = "${show.playlistId}_$maxEpisodes"
        rssEpisodesCache[cacheKey]?.let { (cached, ts) ->
            if ((System.currentTimeMillis() - ts) < 30L * 60_000L && cached.isNotEmpty()) return cached
        }
        val xml = httpGetString(show.feedOrResourceUrl) ?: return emptyList()
        val parsed = parseRssXmlEpisodes(xml, show, maxEpisodes)
        if (parsed.isNotEmpty()) rssEpisodesCache[cacheKey] = parsed to System.currentTimeMillis()
        return parsed
    }

    private fun parseRssXmlEpisodes(xml: String, show: EduShowMeta, maxEpisodes: Int): List<Track> {
        val out = mutableListOf<Track>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var inItem = false
            var epTitle = ""
            var epAudioUrl = ""
            var epDurationMs = 0L
            var epImage = ""
            var epDesc = ""
            var epPubDate = ""
            var epNum = ""
            var epSeason = ""
            var epTranscriptUrl = ""
            var epType = ""
            var eventType = parser.eventType

            while (eventType != XmlPullParser.END_DOCUMENT && out.size < maxEpisodes) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.orEmpty().lowercase(Locale.ROOT)
                        when {
                            tag == "item" -> {
                                inItem = true
                                epTitle = ""; epAudioUrl = ""; epDurationMs = 0L; epImage = ""
                                epDesc = ""; epPubDate = ""; epNum = ""; epSeason = ""; epTranscriptUrl = ""; epType = ""
                            }
                            inItem && tag == "title" -> {
                                epTitle = runCatching { parser.nextText() }.getOrDefault("").trim()
                            }
                            inItem && (tag == "description" || tag == "itunes:summary" || tag == "content:encoded") -> {
                                val candidate = stripHtmlTags(runCatching { parser.nextText() }.getOrDefault(""))
                                if (candidate.length > epDesc.length) epDesc = candidate
                            }
                            inItem && tag == "pubdate" -> {
                                epPubDate = runCatching { parser.nextText() }.getOrDefault("").trim().take(16)
                            }
                            inItem && tag == "itunes:episode" -> {
                                epNum = runCatching { parser.nextText() }.getOrDefault("").trim()
                            }
                            inItem && tag == "itunes:season" -> {
                                epSeason = runCatching { parser.nextText() }.getOrDefault("").trim()
                            }
                            inItem && tag == "itunes:episodetype" -> {
                                epType = runCatching { parser.nextText() }.getOrDefault("").trim().lowercase(Locale.ROOT)
                            }
                            inItem && tag == "podcast:transcript" -> {
                                val u = parser.getAttributeValue(null, "url").orEmpty().trim()
                                if (u.startsWith("http") && epTranscriptUrl.isBlank()) epTranscriptUrl = u
                            }
                            inItem && (tag == "enclosure" || tag == "media:content") -> {
                                val u = parser.getAttributeValue(null, "url").orEmpty().trim()
                                val type = parser.getAttributeValue(null, "type").orEmpty().lowercase(Locale.ROOT)
                                if (u.startsWith("http") && (type.isBlank() || type.startsWith("audio/") || u.contains(".mp3", true) || u.contains(".m4a", true) || u.contains(".ogg", true))) {
                                    epAudioUrl = u
                                }
                            }
                            inItem && (tag == "itunes:duration" || tag == "duration") -> {
                                epDurationMs = parseRssDurationMs(runCatching { parser.nextText() }.getOrDefault("").trim())
                            }
                            inItem && (tag == "itunes:image" || tag == "media:thumbnail") -> {
                                val href = parser.getAttributeValue(null, "href") ?: parser.getAttributeValue(null, "url")
                                if (!href.isNullOrBlank() && href.startsWith("http")) epImage = href.trim()
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("item", ignoreCase = true) && inItem) {
                            inItem = false
                            val titleLow = epTitle.lowercase(Locale.ROOT)
                            val isPromoOrAdItem = epType == "trailer" ||
                                (epDurationMs in 1L..95_000L && listOf("פרסומת", "פרומו", "טריילר", "תוכן שיווקי", "בחסות", "sponsored", "trailer", "promo:", "ad:").any { titleLow.contains(it) })
                            if (!isPromoOrAdItem && epTitle.isNotBlank() && epAudioUrl.startsWith("http")) {
                                val prefix = if (show.isAudiobook) "edu_lv_" else "edu_rss_"
                                val id = "${prefix}${epAudioUrl.hashCode().toUInt().toString(16)}"
                                val codecLbl = if (show.isAudiobook) "LibriVox MP3" else "RSS Direct • MP3"
                                directTrackStreamUrls[id] = epAudioUrl to codecLbl
                                episodeDetailsCache[id] = EduEpisodeDetails(
                                    trackId = id,
                                    showTitle = show.title,
                                    author = show.author,
                                    sourceBadge = codecLbl,
                                    description = epDesc.take(3500),
                                    publishDate = epPubDate,
                                    episodeNumber = epNum,
                                    seasonNumber = epSeason,
                                    transcriptUrl = epTranscriptUrl,
                                    chapters = extractChaptersFromDescription(epDesc),
                                    directAudioUrl = epAudioUrl
                                )
                                out.add(
                                    Track(
                                        id = id,
                                        title = stripHtmlTags(epTitle),
                                        artist = show.title,
                                        album = show.author,
                                        artworkUrl = epImage.ifBlank { show.artworkUrl },
                                        durationMs = epDurationMs,
                                        source = StreamSource.YOUTUBE,
                                        localUri = epAudioUrl,
                                        isPodcast = !show.isAudiobook,
                                        isAudiobook = show.isAudiobook,
                                        isExplicit = false
                                    )
                                )
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        }
        return out.distinctBy { it.id }
    }

    private fun extractChaptersFromDescription(desc: String): List<EduChapterMarker> {
        if (desc.isBlank()) return emptyList()
        val rx = Regex("""(?:^|\n)\s*[\[(]?(\d{1,2}:\d{2}(?::\d{2})?)[\])]?\s*[-–—:]*\s*([^\n]{3,90})""")
        return rx.findAll(desc)
            .mapNotNull { m ->
                val ms = parseRssDurationMs(m.groupValues[1])
                val lbl = m.groupValues[2].trim()
                if (lbl.isNotBlank()) EduChapterMarker(ms, lbl) else null
            }
            .distinctBy { it.timeMs }
            .take(25)
            .toList()
    }

    private fun fetchInternetArchiveCourses(luceneQuery: String, maxShows: Int): List<EduShowMeta> {
        val enc = URLEncoder.encode(luceneQuery, "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$enc&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=${maxShows + 4}&page=1&output=json"
        val body = httpGetString(url) ?: return emptyList()
        val docs = runCatching { JSONObject(body).optJSONObject("response")?.optJSONArray("docs") }.getOrNull() ?: return emptyList()

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val identifier = doc.optString("identifier").trim()
            if (identifier.isBlank()) continue
            val title = doc.optString("title").trim().ifBlank { identifier }
            val creator = when (val c = doc.opt("creator")) {
                is JSONArray -> c.optString(0)
                is String -> c
                else -> "University Archive"
            }.ifBlank { "University Archive" }

            val combined = "$title $creator".lowercase(Locale.ROOT)
            if (bannedJunkTerms.any { combined.contains(it) }) continue

            val pid = "${PREFIX_IA_PLAYLIST}$identifier"
            val meta = EduShowMeta(
                playlistId = pid,
                title = title.take(64),
                author = creator.take(42),
                artworkUrl = "https://archive.org/services/img/${encodePathSeg(identifier)}",
                feedOrResourceUrl = identifier,
                sourceBadge = "Archive.org Academic"
            )
            showRegistry[pid] = meta
            out.add(meta)
            if (out.size >= maxShows) break
        }
        return out
    }

    private fun fetchInternetArchiveCourseTracks(show: EduShowMeta, maxTracks: Int): List<Track> {
        val identifier = show.feedOrResourceUrl.trim()
        if (identifier.isBlank()) return emptyList()
        val cacheKey = "${show.playlistId}_$maxTracks"
        rssEpisodesCache[cacheKey]?.let { (cached, ts) ->
            if ((System.currentTimeMillis() - ts) < 45L * 60_000L && cached.isNotEmpty()) return cached
        }

        val body = httpGetString("https://archive.org/metadata/${encodePathSeg(identifier)}") ?: return emptyList()
        val rootObj = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val courseDesc = stripHtmlTags(rootObj.optJSONObject("metadata")?.optString("description").orEmpty())
        val files = rootObj.optJSONArray("files") ?: return emptyList()
        val out = mutableListOf<Track>()

        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name").trim()
            val low = name.lowercase(Locale.ROOT)
            if (!low.endsWith(".mp3") && !low.endsWith(".ogg") && !low.endsWith(".m4a")) continue
            if (low.contains("_64kb.mp3") && files.length() > 12) continue
            val rawTitle = f.optString("title").trim().ifBlank {
                name.substringAfterLast("/").substringBeforeLast(".").replace("_", " ").replace("-", " ")
            }
            val lenSec = f.optString("length").toDoubleOrNull() ?: parseRssDurationMs(f.optString("length")) / 1000.0
            val durMs = (lenSec * 1000.0).toLong().coerceAtLeast(0L)
            val encodedPath = name.split("/").joinToString("/") { encodePathSeg(it) }
            val dlUrl = "https://archive.org/download/${encodePathSeg(identifier)}/$encodedPath"
            val tid = "edu_ia_${dlUrl.hashCode().toUInt().toString(16)}"
            directTrackStreamUrls[tid] = dlUrl to "Archive.org • MP3"
            episodeDetailsCache[tid] = EduEpisodeDetails(
                trackId = tid,
                showTitle = show.title,
                author = show.author,
                sourceBadge = "Archive.org • MP3",
                description = courseDesc.take(2500),
                directAudioUrl = dlUrl
            )
            out.add(
                Track(
                    id = tid,
                    title = rawTitle.take(80),
                    artist = show.title,
                    album = show.author,
                    artworkUrl = show.artworkUrl,
                    durationMs = durMs,
                    source = StreamSource.YOUTUBE,
                    localUri = dlUrl,
                    isPodcast = true,
                    isAudiobook = false,
                    isExplicit = false
                )
            )
            if (out.size >= maxTracks) break
        }

        val distinct = out.distinctBy { it.id }
        if (distinct.isNotEmpty()) rssEpisodesCache[cacheKey] = distinct to System.currentTimeMillis()
        return distinct
    }

    private fun fetchLibriVoxEducationalBooks(genre: String, maxBooks: Int): List<EduShowMeta> {
        val enc = URLEncoder.encode(genre.trim(), "UTF-8")
        val url = "https://librivox.org/api/feed/audiobooks/?genre=$enc&format=json&limit=${maxBooks + 4}"
        val body = httpGetString(url) ?: return emptyList()
        val books = runCatching { JSONObject(body).optJSONArray("books") }.getOrNull() ?: return emptyList()

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until books.length()) {
            val b = books.optJSONObject(i) ?: continue
            val rssUrl = b.optString("url_rss").trim()
            if (!rssUrl.startsWith("http")) continue
            val title = b.optString("title").trim()
            if (title.isBlank()) continue
            val authorsArr = b.optJSONArray("authors")
            val author = if (authorsArr != null && authorsArr.length() > 0) {
                val a0 = authorsArr.optJSONObject(0)
                "${a0?.optString("first_name").orEmpty()} ${a0?.optString("last_name").orEmpty()}".trim()
            } else ""
            val archiveUrl = b.optString("url_iarchive").trim()
            val iaId = archiveUrl.substringAfter("/details/", "").substringBefore("/").substringBefore("?")
            val cover = if (iaId.isNotBlank()) "https://archive.org/services/img/${encodePathSeg(iaId)}" else ""
            val pid = "${PREFIX_LV_PLAYLIST}${rssUrl.hashCode().toUInt().toString(16)}"
            val meta = EduShowMeta(
                playlistId = pid,
                title = title.take(64),
                author = author.ifBlank { "LibriVox" },
                artworkUrl = cover,
                feedOrResourceUrl = rssUrl,
                sourceBadge = "LibriVox",
                isAudiobook = true
            )
            showRegistry[pid] = meta
            out.add(meta)
            if (out.size >= maxBooks) break
        }
        return out
    }

    private data class EduFetchBundle(
        val hePodcasts: List<EduShowMeta>,
        val globalPodcasts: List<EduShowMeta>,
        val archiveCourses: List<EduShowMeta>,
        val librivoxBooks: List<EduShowMeta>,
        val ytLectures: List<Track>
    )

    private fun EduShowMeta.toRemotePlaylist(): RemotePlaylist {
        val sub = listOf(author, sourceBadge).filter { it.isNotBlank() }.distinct().joinToString(" • ")
        return RemotePlaylist(id = playlistId, title = title, subtitle = sub.ifBlank { "לימודי" }, artworkUrl = artworkUrl)
    }

    private fun encodePathSeg(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun httpGetString(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", EDU_UA)
            .header("Accept", "application/json, application/rss+xml, application/xml, text/xml, */*")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun parseRssDurationMs(raw: String): Long {
        val s = raw.trim()
        if (s.isBlank()) return 0L
        s.toLongOrNull()?.let { return it * 1000L }
        val parts = s.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            else -> 0L
        }
    }

    private fun stripHtmlTags(raw: String): String {
        return raw.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
