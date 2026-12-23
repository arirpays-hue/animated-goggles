package com.sonify.app

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.Inflater

fun upgradeArtworkUrlGlobal(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isBlank()) return ""
    val normalized = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://") -> trimmed.replaceFirst("http://", "https://")
        else -> trimmed
    }
    if (normalized.startsWith("/") || normalized.startsWith("file://") || normalized.startsWith("content://")) {
        return normalized
    }
    if (normalized.contains("googleusercontent.com") || normalized.contains("ggpht.com")) {
        return when {
            Regex("=w\\d+-h\\d+").containsMatchIn(normalized) ->
                normalized.replace(Regex("=w\\d+-h\\d+.*"), "=w1080-h1080-l95-rj")
            Regex("=s\\d+").containsMatchIn(normalized) ->
                normalized.replace(Regex("=s\\d+.*"), "=s1080-c-k-c0x00ffffff-no-rj")
            else -> normalized
        }
    }
    val ytMarker = when {
        normalized.contains("i.ytimg.com/vi/") -> "i.ytimg.com/vi/"
        normalized.contains("i.ytimg.com/vi_webp/") -> "i.ytimg.com/vi_webp/"
        else -> null
    }
    if (ytMarker != null) {
        val clean = normalized.substringBefore("?")
        val vid = clean.substringAfter(ytMarker).substringBefore("/")
        if (vid.length == 11) return "https://i.ytimg.com/vi/$vid/maxresdefault.jpg"
    }
    return normalized
}

enum class MainTab { HOME, SEARCH, LIBRARY }
enum class AppLanguage(val label: String, val code: String) {
    HEBREW("עברית", "he"),
    ENGLISH("English", "en")
}

enum class PlaylistCoverStyleMode(
    val labelHe: String,
    val labelEn: String,
    val subHe: String,
    val subEn: String
) {
    CLASSIC(
        "סגנון קלאסי (ישן)",
        "Classic Style (Old)",
        "העיצוב המקורי של האפליקציה עם רקע צבעוני, תמונה מרכזית ותגית",
        "Original app card design with colored backdrop, framed artwork & badge"
    ),
    SPOTIFY_CLEAN(
        "ספוטיפיי נקי (מומלץ)",
        "Spotify Clean (Recommended)",
        "תמונת אמן/אלבום מלאה וחדה עם פס צבעוני נקי — בלי חיתוך אגרסיבי",
        "Crisp full artist/album photo with clean Spotify color accent — no harsh cutout"
    ),
    ARTIST_CUTOUT(
        "חיתוך דמות אמן",
        "Artist Cutout",
        "מפריד את דמות האמן מהרקע ומדביק על רקע גרפי עם באנר",
        "Separates the artist figure onto a graphic background with title banner"
    ),
    ORIGINAL_ART(
        "תמונה מקורית נקייה",
        "Plain Artwork Only",
        "מציג את תמונת העטיפה המקורית בלבד בלי טקסט או תגיות מעל",
        "Shows clean raw artwork with zero text or overlays"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun sub(isEn: Boolean) = if (isEn) subEn else subHe
}

enum class LyricsLanguage(val apiName: String, val labelHe: String, val labelEn: String) {
    HEBREW("Hebrew", "עברית", "Hebrew"),
    ENGLISH("English", "אנגלית", "English"),
    SPANISH("Spanish", "ספרדית", "Spanish"),
    FRENCH("French", "צרפתית", "French"),
    RUSSIAN("Russian", "רוסית", "Russian"),
    ARABIC("Arabic", "ערבית", "Arabic");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class DownloadSpeedMode(val parallelChunks: Int, val concurrentSongs: Int, val labelHe: String, val labelEn: String) {
    BALANCED(4, 1, "מאוזן (4 חיבורים)", "Balanced (4x)"),
    TURBO(8, 2, "טורבו (8 חיבורים)", "Turbo (8x)"),
    MAX(12, 2, "מקסימום (12 חיבורים)", "Max (12x)");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class DownloadMethod(
    val labelHe: String,
    val labelEn: String,
    val subHe: String,
    val subEn: String
) {
    AUTO_SMART(
        "אוטומטי חכם (הכי מהיר)",
        "Auto Smart (Fastest)",
        "משלב HLS Turbo + מיקרו-פיצול 256KB + גיבוי yt-dlp אוטומטי",
        "Combines HLS Turbo + 256KB Micro-Burst + yt-dlp fallback"
    ),
    HLS_TURBO(
        "HLS Turbo (מקטעי iOS ×10)",
        "HLS Turbo (iOS 10x)",
        "מוריד מקטעי אודיו במקביל — עוקף האטת רוחב פס של יוטיוב",
        "Parallel iOS audio segments — bypasses YouTube bandwidth throttling"
    ),
    MICRO_BURST(
        "מיקרו-פיצול (256KB ×10)",
        "Micro-Burst (256KB x10)",
        "מפצל את קובץ האודיו לבלוקים קטנים של 256KB להורדה תוך 1–2 שניות",
        "Splits audio into 256KB burst chunks to beat per-connection limits"
    ),
    INNERTUBE_DIRECT(
        "זרם ישיר (ANDROID_VR / TV)",
        "Direct Stream (VR / TV)",
        "הורדה ישירה בחיבור נקי משרת האודיו של יוטיוב",
        "Clean direct adaptive audio download"
    ),
    YTDLP_ENGINE(
        "מנוע yt-dlp (אודיו נקי)",
        "yt-dlp Pure Audio",
        "מנוע חיצוני חזק לשירים מוגנים (אודיו בלבד vcodec=none)",
        "High-compatibility pure audio extractor (vcodec=none)"
    ),
    PROXY_FAST(
        "שרתי מראה (Cobalt / Piped)",
        "Fast Mirrors (Cobalt / Piped)",
        "מוריד דרך שרתי פרוקסי חיצוניים לעקיפת חסימות ספק",
        "Downloads through external audio mirrors"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun sub(isEn: Boolean) = if (isEn) subEn else subHe
}

enum class AudioBufferProfile(val minMs: Int, val maxMs: Int, val playMs: Int, val rebufferMs: Int, val labelHe: String, val labelEn: String) {
    STANDARD(30_000, 90_000, 500, 1_500, "רגיל (30s)", "Standard (30s)"),
    HIGH_STABILITY(60_000, 180_000, 650, 2_000, "יציב לרשת חלשה (60s)", "Weak-Network Shield (60s)");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class SettingsSection {
    ROOT,
    UI_LANGUAGE,
    STREAM_QUALITY,
    PLAYBACK_AUDIO,
    EQUALIZER,
    PRIVACY_TASTE,
    STORAGE_OFFLINE,
    AI_NOTIFICATIONS,
    JAM_SOCIAL
}

enum class HomeFilter(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    MUSIC("מוזיקה", "Music"),
    PODCASTS("פודקאסטים", "Podcasts"),
    AUDIOBOOKS("ספרי שמע", "Audiobooks");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class SearchMode(val labelHe: String, val labelEn: String) {
    SONGS("שירים", "Songs"),
    PLAYLISTS("פלייליסטים", "Playlists"),
    PODCASTS("פודקאסטים", "Podcasts"),
    AUDIOBOOKS("ספרי שמע", "Audiobooks");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class LibraryFilter(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    PLAYLISTS("פלייליסטים", "Playlists"),
    FOLDERS("תיקיות", "Folders"),
    OFFLINE("הורדות אופליין", "Downloaded"),
    ARTISTS("אמנים", "Artists"),
    ALBUMS("אלבומים", "Albums"),
    PODCASTS("פודקאסטים", "Podcasts");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class LibrarySort(val labelHe: String, val labelEn: String) {
    RECENT("אחרונים", "Recents"),
    DATE_ADDED("תאריך הוספה", "Recently Added"),
    ALPHA("א'-ב'", "Alphabetical"),
    CREATOR("יוצר", "Creator"),
    CUSTOM("סדר מותאם", "Custom");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class StreamSource(val labelHe: String, val labelEn: String, val subHe: String, val subEn: String) {
    YOUTUBE("YouTube Music (ברירת מחדל)", "YouTube Music (Default)", "שירים, פלייליסטים, פודקאסטים + קליפים רשמיים (עד 256kbps)", "Songs, playlists, podcasts + official videos (up to 256kbps)"),
    OPENSUBSONIC("שרת פרטי (OpenSubsonic / Navidrome)", "Private Server (OpenSubsonic / Navidrome)", "הזרמת Lossless FLAC ישירה מהשרת שלך", "True Lossless FLAC streaming from your server"),
    LOCAL("קובצי המכשיר (FLAC / MP3)", "Local Device Files (FLAC / MP3)", "ניגון ישיר באיכות מקורית ללא אינטרנט", "Direct native-quality playback from local storage");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun sub(isEn: Boolean) = if (isEn) subEn else subHe

    fun supportedQualities(): List<AudioQuality> = when (this) {
        YOUTUBE -> listOf(AudioQuality.LOW, AudioQuality.NORMAL, AudioQuality.HIGH, AudioQuality.VERY_HIGH)
        OPENSUBSONIC -> AudioQuality.entries
        LOCAL -> emptyList()
    }

    fun clampQuality(q: AudioQuality): AudioQuality {
        val list = supportedQualities()
        return if (list.isEmpty() || q in list) q else list.last()
    }
}

enum class YouTubeEngineMode(val labelHe: String, val labelEn: String, val subHe: String, val subEn: String) {
    AUTO("אוטומטי (ExoPlayer + גיבוי Web)", "Auto (ExoPlayer + Web Fallback)", "מנסה אודיו ישיר עם התאמת מכשיר, אקולייזר ומטמון דיסק ועובר לגיבוי בעת חסימה", "Direct audio with Adaptive Sound, EQ & disk cache, auto web fallback if blocked"),
    WEB_DIRECT("נגן YouTube מובנה (מהיר וללא 403)", "Built-in YouTube Engine (Fast, No 403)", "ניגון מיידי ללא חסימות סלולר + מעבר לקליפ רשמי", "Instant playback on cellular + official video switch"),
    EXOPLAYER_ONLY("ExoPlayer בלבד", "ExoPlayer Only", "הזרמה ישירה בלבד (התאמת סאונד למכשיר, אקולייזר 10 ערוצים, מונו ואיזון)", "Direct stream only (Adaptive Sound, 10-band EQ, Mono & Balance)");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun sub(isEn: Boolean) = if (isEn) subEn else subHe
}

enum class AudioQuality(val labelHe: String, val labelEn: String, val shortHe: String, val shortEn: String, val kbps: Int) {
    LOW("נמוכה (24kbps)", "Low (24kbps)", "נמוכה", "Low", 24),
    NORMAL("רגילה (96kbps)", "Normal (96kbps)", "רגילה", "Normal", 96),
    HIGH("גבוהה (160kbps)", "High (160kbps)", "גבוהה", "High", 160),
    VERY_HIGH("גבוהה מאוד (320kbps)", "Very High (320kbps)", "גבוהה מאוד", "Very High", 320),
    LOSSLESS("Lossless (FLAC 24-bit/44.1kHz)", "Lossless (FLAC 24-bit/44.1kHz)", "Lossless", "Lossless", 1411);

    fun shortLabel(isEn: Boolean, source: StreamSource = StreamSource.OPENSUBSONIC): String {
        if (source == StreamSource.YOUTUBE) {
            return when (this) {
                LOW -> if (isEn) "Low (48k)" else "נמוכה (48k)"
                NORMAL -> if (isEn) "Normal (96k)" else "רגילה (96k)"
                HIGH -> if (isEn) "High (128k)" else "גבוהה (128k)"
                VERY_HIGH, LOSSLESS -> if (isEn) "Max (~256k)" else "מקסימלית (~256k)"
            }
        }
        return if (isEn) shortEn else shortHe
    }
}

enum class NormalizationLevel(val labelHe: String, val labelEn: String, val gainMb: Int) {
    QUIET("שקט", "Quiet", 0),
    NORMAL("רגיל", "Normal", 250),
    LOUD("חזק", "Loud", 550);
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class RepeatMode { OFF, ALL, ONE }

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val source: StreamSource = StreamSource.YOUTUBE,
    val localUri: String? = null,
    val isPodcast: Boolean = false,
    val isAudiobook: Boolean = false,
    val isExplicit: Boolean = false,
    val isSmartInjected: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
) {
    val isPodcastOrAudiobook: Boolean
        get() {
            if (isPodcast || isAudiobook || durationMs >= 15L * 60_000L) return true
            if (title.contains("פודקאסט") || title.contains("podcast", ignoreCase = true)) return true
            // Guard against short songs like "The Next Episode" or soundtrack titles being misclassified as podcasts
            val longEnoughForTalk = durationMs == 0L || durationMs >= 7L * 60_000L
            return longEnoughForTalk && (
                title.contains("פרק ") ||
                    title.contains("episode", ignoreCase = true) ||
                    title.contains("interview", ignoreCase = true) ||
                    title.contains("ראיון")
                )
        }
}

data class RemotePlaylist(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String
)

data class RecentPlaylistEntry(
    val playlistId: String,
    val name: String,
    val creator: String = "",
    val coverUrl: String = "",
    val isRemote: Boolean = false,
    val totalTracks: Int = 0,
    val listenedTrackIds: List<String> = emptyList(),
    val lastTrackIndex: Int = 0,
    val lastPlayedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = when {
            totalTracks <= 0 -> 0f
            listenedTrackIds.isNotEmpty() -> (listenedTrackIds.size.toFloat() / totalTracks.toFloat()).coerceIn(0.06f, 1f)
            else -> ((lastTrackIndex + 1).toFloat() / totalTracks.toFloat()).coerceIn(0.06f, 1f)
        }
}

data class SearchArtistResult(
    val name: String,
    val browseId: String = "",
    val artworkUrl: String = "",
    val subscribers: String = ""
)

data class TrackCreditEntry(
    val name: String,
    val roles: String,
    val isMainArtist: Boolean = false
)

data class PodcastComment(
    val id: String = UUID.randomUUID().toString(),
    val author: String,
    val text: String,
    val timeAgo: String,
    val likes: Int = 0,
    val timestampSec: Int? = null
)

data class NowPlayingExtras(
    val trackId: String,
    val artistPhotoUrl: String = "",
    val artistBio: String = "",
    val artistSubscribers: String = "",
    val episodeDescription: String = "",
    val episodePublishDate: String = "",
    val credits: List<TrackCreditEntry> = emptyList(),
    val artistEpisodes: List<Track> = emptyList(),
    val artistTopTrack: Track? = null,
    val similarArtistTrack: Track? = null,
    val similarSongTrack: Track? = null
)

data class SamplesFeedState(
    val title: String,
    val subtitle: String = "",
    val sourceArtist: String = "",
    val tracks: List<Track> = emptyList(),
    val tags: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val isMuted: Boolean = false
)

data class WidgetQuickTile(
    val id: String,
    val label: String,
    val artworkUrl: String,
    val isLikedTile: Boolean = false,
    val playlistId: String? = null,
    val trackId: String? = null
)

data class CapturedMediaStream(
    val videoId: String,
    val url: String,
    val userAgent: String,
    val cookie: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isAudioOnly: Boolean = true,
    val capturedAt: Long = System.currentTimeMillis()
)

data class ResolvedStreams(
    val audioUrl: String,
    val videoUrl: String? = null,
    val videoOnlyUrl: String? = null,
    val userAgent: String = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
    val cookie: String? = null,
    val isLossless: Boolean = false,
    val isOffline: Boolean = false,
    val codecLabel: String = "AAC"
) {
    val hasVideoClip: Boolean
        get() = !videoUrl.isNullOrBlank() || !videoOnlyUrl.isNullOrBlank()
}

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translatedText: String? = null
)

data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val creator: String = "שלך",
    val description: String = "",
    val coverUrl: String = "",
    val customCoverBgHex: Long? = null,
    val customCoverText: String = "",
    val customCoverSticker: String = "",
    val coverMode: String = "AUTO", // AUTO, ARTIST_ONLY, COLLAGE, MINIMAL, CUTOUT_MIX, AI_API
    val artistCoverUrl: String = "",
    val renderedCoverPath: String = "",
    val coverStyleId: String = SpotifyCoverStyle.CUTOUT_MIX.id,
    val tracks: List<Track> = emptyList(),
    val isBlend: Boolean = false,
    val blendMatchPercent: Int? = null,
    val isRemote: Boolean = false,
    val isPublic: Boolean = true,
    val isCollaborative: Boolean = false,
    val collaborators: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val excludeFromTaste: Boolean = false,
    val isMixedMode: Boolean = false,
    val folderId: String? = null,
    val aiSeedPrompt: String = "",
    val aiStyleTag: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val hasRenderedCoverFile: Boolean
        get() = renderedCoverPath.isNotBlank() && runCatching { File(renderedCoverPath).let { it.exists() && it.length() > 1024 } }.getOrDefault(false)

    val effectiveCoverUri: String
        get() = when {
            hasRenderedCoverFile -> Uri.fromFile(File(renderedCoverPath)).toString()
            coverMode == "ARTIST_ONLY" && artistCoverUrl.isNotBlank() -> artistCoverUrl
            coverUrl.isNotBlank() -> coverUrl
            else -> tracks.firstOrNull()?.artworkUrl.orEmpty()
        }

    val isAudiobookPlaylist: Boolean
        get() = id.startsWith("book_") ||
            id.contains("AUDIOBOOKS", true) ||
            aiStyleTag.equals("AUDIOBOOK", true) ||
            creator.contains("Audiobook", true) ||
            (tracks.isNotEmpty() && tracks.all { it.isAudiobook })

    val isPodcastPlaylist: Boolean
        get() = !isAudiobookPlaylist && (
            id.startsWith("pod_") ||
                id.contains("PODCASTS", true) ||
                aiStyleTag.equals("PODCAST", true) ||
                creator.contains("Podcast", true) ||
                (tracks.isNotEmpty() && tracks.all { it.isPodcast })
            )

    fun countLabel(str: AppStrings): String = when {
        isAudiobookPlaylist -> "${tracks.size} ${str.books}"
        isPodcastPlaylist -> "${tracks.size} ${str.episodes}"
        else -> "${tracks.size} ${str.songs}"
    }
}

data class HomeFeedSection(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val playlists: List<Playlist> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val remotePlaylists: List<RemotePlaylist> = emptyList()
)

data class PlaylistFolder(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentFolderId: String? = null,
    val colorHex: Long = 0xFF1DB954L,
    val iconKey: String = "FOLDER",
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class DeletedPlaylistRecord(
    val playlist: Playlist,
    val deletedAt: Long = System.currentTimeMillis()
)

data class FriendProfile(
    val name: String,
    val currentActivity: String = "",
    val isOnline: Boolean = true,
    val roomCode: String = ""
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val friendThread: String = "כללי",
    val sender: String,
    val text: String,
    val sharedTrack: Track? = null,
    val sharedPlaylistName: String? = null,
    val sharedPlaylistCode: String? = null,
    val sharedJamCode: String? = null,
    val trackTimestampSec: Int? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val isFromMe: Boolean = false,
    val sharedBlendCode: String? = null,
    val deliveryFailed: Boolean = false,
    val deliveryStatus: String = "SENT", // SENDING, SENT, DELIVERED, FAILED
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToPreview: String? = null,
    val reactions: Map<String, Int> = emptyMap()
)

data class ListeningStats(
    val totalListeningMs: Long = 0L,
    val trackPlayCounts: Map<String, Int> = emptyMap(),
    val artistPlayCounts: Map<String, Int> = emptyMap()
)

data class ArtistPageState(
    val artistName: String,
    val artworkUrl: String = "",
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false
)

data class AiPlaylistConfig(
    val prompt: String,
    val targetCount: Int = 25,
    val autoCountByAi: Boolean = false,
    val languagePref: String = "משולב",
    val energyPref: String = "מאוזן",
    val eraPref: String = "הכל"
)

data class AiDjConfig(
    val styleName: String = "",
    val customPrompt: String = "",
    val speakAtStart: Boolean = true,
    val speakBetweenTracks: Boolean = true
)

data class FriendTasteProfile(
    val name: String,
    val artists: List<String>,
    val trackIds: List<String> = emptyList()
)

data class SharedPlaylistTrackStub(
    val id: String,
    val title: String = "",
    val artist: String = "",
    val durationMs: Long = 0L
) {
    fun toTrack(): Track = Track(
        id = id,
        title = title.ifBlank { "Track $id" },
        artist = artist.ifBlank { "OmniBeat" },
        artworkUrl = if (id.length == 11) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else "",
        durationMs = durationMs.coerceAtLeast(0L),
        source = StreamSource.YOUTUBE
    )
}

data class SharedPlaylistToken(
    val name: String,
    val creator: String,
    val trackIds: List<String>,
    val trackStubs: List<SharedPlaylistTrackStub> = emptyList()
)

data class PlaylistBundlePointer(
    val shareId: String,
    val name: String,
    val totalTracks: Int,
    val chunkCount: Int
)

data class MultiPartQrFrame(
    val bundleId: String,
    val partIndex: Int, // 1-based
    val totalParts: Int,
    val dataChunk: String
)

object BlendTasteCodec {
    private val BLEND_TOKEN_REGEX = Regex("(?:sonify:blend:|sonify://blend/|/blend/)([A-Za-z0-9_\\-+=]{8,})", RegexOption.IGNORE_CASE)
    private val PLSHARE_TOKEN_REGEX = Regex("(?:sonify:plshare:|sonify://plshare/|/plshare/)([A-Za-z0-9_\\-+=]{8,})", RegexOption.IGNORE_CASE)

    fun compressDeflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream((bytes.size / 2).coerceAtLeast(64))
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count <= 0) break
                out.write(buf, 0, count)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun decompressDeflate(bytes: ByteArray): ByteArray? {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream((bytes.size * 3).coerceAtLeast(128))
            val buf = ByteArray(2048)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count > 0) out.write(buf, 0, count)
                else if (inflater.needsInput() || inflater.needsDictionary()) break
            }
            out.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun sanitizeTsvField(raw: String, maxLen: Int): String =
        raw.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim().take(maxLen)

    fun encodeTaste(name: String, artists: List<String>, trackIds: List<String>): String {
        val obj = JSONObject().apply {
            put("n", name.trim().ifBlank { "חבר" }.take(24))
            put("a", JSONArray().apply { artists.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10).forEach { put(it.take(32)) } })
            put("t", JSONArray().apply { trackIds.filter { it.length == 11 }.distinct().take(8).forEach { put(it) } })
        }
        val b64 = Base64.encodeToString(obj.toString().toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return "sonify:blend:$b64"
    }

    fun decodeTaste(raw: String): FriendTasteProfile? {
        val b64 = BLEND_TOKEN_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return runCatching {
            val json = JSONObject(String(Base64.decode(b64, Base64.URL_SAFE), Charsets.UTF_8))
            val name = json.optString("n", "חבר").trim().ifBlank { "חבר" }
            val artistsArr = json.optJSONArray("a") ?: JSONArray()
            val tracksArr = json.optJSONArray("t") ?: JSONArray()
            val artists = List(artistsArr.length()) { artistsArr.optString(it).trim() }.filter { it.isNotBlank() }
            val tracks = List(tracksArr.length()) { tracksArr.optString(it).trim() }.filter { it.length == 11 }
            FriendTasteProfile(name, artists, tracks)
        }.getOrNull()
    }

    /**
     * Unlimited shareable track extractor (NO artificial 25/45 song cap!).
     */
    fun shareableTrackStubs(pl: Playlist): List<SharedPlaylistTrackStub> =
        pl.tracks
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
            .distinctBy { it.id }
            .map { trk ->
                SharedPlaylistTrackStub(
                    id = trk.id,
                    title = sanitizeTsvField(trk.title, 68),
                    artist = sanitizeTsvField(trk.artist, 44),
                    durationMs = trk.durationMs.coerceAtLeast(0L)
                )
            }

    fun shareableTrackIds(pl: Playlist): List<String> =
        shareableTrackStubs(pl).map { it.id }

    fun canSharePlaylist(pl: Playlist): Boolean =
        (pl.isRemote && SonifyShareLinks.isRealRemotePlaylistId(pl.id)) || shareableTrackStubs(pl).isNotEmpty()

    fun encodeTrackStubsTsv(stubs: List<SharedPlaylistTrackStub>): String {
        val sb = StringBuilder(stubs.size * 48)
        stubs.forEachIndexed { idx, s ->
            if (idx > 0) sb.append('\n')
            sb.append(s.id)
                .append('\t').append(sanitizeTsvField(s.title, 68))
                .append('\t').append(sanitizeTsvField(s.artist, 44))
                .append('\t').append((s.durationMs / 1000L).coerceAtLeast(0L))
        }
        return sb.toString()
    }

    fun decodeTrackStubsTsv(tsv: String): List<SharedPlaylistTrackStub> {
        if (tsv.isBlank()) return emptyList()
        return tsv.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            val id = parts.getOrNull(0)?.trim().orEmpty()
            if (id.length != 11) null
            else SharedPlaylistTrackStub(
                id = id,
                title = parts.getOrNull(1)?.trim().orEmpty(),
                artist = parts.getOrNull(2)?.trim().orEmpty(),
                durationMs = (parts.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1000L
            )
        }.distinctBy { it.id }.toList()
    }

    /**
     * Compact DEFLATE-compressed full-playlist payload (`z<base64>`), supporting unlimited songs
     * with embedded title/artist/duration for instant zero-rate-limit import!
     */
    fun encodeSharedPlaylistPayloadB64(pl: Playlist, creatorOverride: String = ""): String {
        val stubs = shareableTrackStubs(pl)
        val safeName = sanitizeTsvField(pl.name.ifBlank { "פלייליסט משותף" }, 48)
        val safeCreator = sanitizeTsvField(creatorOverride.ifBlank { pl.creator }.ifBlank { "חבר" }, 28)
        val raw = buildString(stubs.size * 52 + 64) {
            append("V2\n")
            append(safeName).append('\t').append(safeCreator).append('\n')
            append(encodeTrackStubsTsv(stubs))
        }
        val compressed = compressDeflate(raw.toByteArray(Charsets.UTF_8))
        return "z" + Base64.encodeToString(compressed, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun decodeSharedPlaylistPayloadB64(b64Token: String): SharedPlaylistToken? {
        val clean = b64Token.trim()
        if (clean.isBlank()) return null
        if (clean.startsWith("z")) {
            val compBytes = runCatching { Base64.decode(clean.substring(1), Base64.URL_SAFE) }.getOrNull() ?: return null
            val plainBytes = decompressDeflate(compBytes) ?: return null
            val text = String(plainBytes, Charsets.UTF_8)
            val lines = text.lines()
            if (lines.size >= 3 && lines[0].trim() == "V2") {
                val meta = lines[1].split('\t')
                val name = meta.getOrNull(0)?.trim().orEmpty().ifBlank { "פלייליסט משותף" }
                val creator = meta.getOrNull(1)?.trim().orEmpty().ifBlank { "חבר" }
                val stubs = decodeTrackStubsTsv(lines.drop(2).joinToString("\n"))
                if (stubs.isEmpty()) return null
                return SharedPlaylistToken(name = name, creator = creator, trackIds = stubs.map { it.id }, trackStubs = stubs)
            }
        }
        // Backwards compatibility with legacy uncompressed JSON tokens
        return runCatching {
            val json = JSONObject(String(Base64.decode(clean, Base64.URL_SAFE), Charsets.UTF_8))
            val name = json.optString("n", "פלייליסט משותף").trim().ifBlank { "פלייליסט משותף" }
            val creator = json.optString("c", "חבר").trim().ifBlank { "חבר" }
            val arr = json.optJSONArray("t") ?: JSONArray()
            val ids = List(arr.length()) { arr.optString(it).trim() }.filter { it.length == 11 }.distinct()
            if (ids.isEmpty()) null else SharedPlaylistToken(name, creator, ids)
        }.getOrNull()
    }

    fun encodeSharedPlaylist(pl: Playlist): String {
        val payload = encodeSharedPlaylistPayloadB64(pl)
        return "sonify:plshare:$payload"
    }

    fun decodeSharedPlaylist(raw: String): SharedPlaylistToken? {
        val b64 = PLSHARE_TOKEN_REGEX.find(raw)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return decodeSharedPlaylistPayloadB64(b64)
    }
}

/**
 * Direct App Deep Links using the registered `sonify://` custom scheme + safe query parsing
 * for tracks, Jam, Blend, Chat, unlimited Playlist Bundles (`plbundle`), and Offline Multi-Part QRs (`plpart`).
 */
object SonifyShareLinks {
    const val INLINE_PLAYLIST_SOFT_LIMIT = 25

    fun trackUrl(track: Track, posMs: Long = 0L): String {
        val sec = (posMs / 1000L).toInt().coerceAtLeast(0)
        val q = if (sec > 3) "?t=$sec" else ""
        return "sonify://track/${track.id}$q"
    }

    fun clickableYoutubeTrackUrl(track: Track, posMs: Long = 0L): String {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return ""
        val sec = (posMs / 1000L).toInt().coerceAtLeast(0)
        return if (sec > 3) "https://youtu.be/${track.id}?t=$sec" else "https://youtu.be/${track.id}"
    }

    fun isRealRemotePlaylistId(id: String): Boolean {
        val clean = id.trim()
        return clean.startsWith("PL") ||
            clean.startsWith("OLAK") ||
            clean.startsWith("RDCLAK") ||
            clean.startsWith("VL") ||
            clean.startsWith("UU") ||
            clean.startsWith("LL") ||
            clean.startsWith("MPREb_")
    }

    fun playlistUrl(pl: Playlist): String {
        return when {
            pl.isRemote && isRealRemotePlaylistId(pl.id) -> "sonify://playlist/${pl.id.trim()}"
            BlendTasteCodec.shareableTrackStubs(pl).isNotEmpty() -> {
                val token = BlendTasteCodec.encodeSharedPlaylistPayloadB64(pl)
                "sonify://plshare/$token"
            }
            else -> ""
        }
    }

    fun playlistBundleUrl(shareId: String, name: String, totalTracks: Int, chunkCount: Int): String {
        val cleanId = shareId.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        val encName = Uri.encode(name.trim().ifBlank { "פלייליסט משותף" }.take(32))
        return "sonify://plbundle/$cleanId?c=${chunkCount.coerceAtLeast(1)}&t=${totalTracks.coerceAtLeast(1)}&n=$encName"
    }

    fun parsePlaylistBundleUrl(raw: String): PlaylistBundlePointer? {
        val m = Regex("(?:sonify://plbundle/|sonify:plbundle:|sonify\\.link/plbundle/)([A-Za-z0-9]{6,16})", RegexOption.IGNORE_CASE).find(raw)
            ?: return null
        val shareId = m.groupValues[1].uppercase()
        val chunks = extractQueryParam(raw, "c")?.toIntOrNull()?.coerceIn(1, 500) ?: 1
        val total = extractQueryParam(raw, "t")?.toIntOrNull()?.coerceAtLeast(1) ?: 0
        val name = extractQueryParam(raw, "n")?.takeIf { it.isNotBlank() } ?: "פלייליסט משותף"
        return PlaylistBundlePointer(shareId = shareId, name = name, totalTracks = total, chunkCount = chunks)
    }

    /**
     * Splits ANY unlimited playlist into ultra-crisp scannable offline QR frames (`sonify://plpart/<id>/<idx>/<total>/<chunk>`).
     */
    fun buildMultiPartQrFrames(pl: Playlist, creatorOverride: String = "", maxCharsPerFrame: Int = 420): List<String> {
        val stubs = BlendTasteCodec.shareableTrackStubs(pl)
        if (stubs.isEmpty()) return emptyList()
        val payload = BlendTasteCodec.encodeSharedPlaylistPayloadB64(pl, creatorOverride)
        val bundleId = UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
        val slices = payload.chunked(maxCharsPerFrame.coerceIn(220, 700))
        val total = slices.size
        return slices.mapIndexed { idx, slice ->
            "sonify://plpart/$bundleId/${idx + 1}/$total/$slice"
        }
    }

    fun parseMultiPartQrFrame(raw: String): MultiPartQrFrame? {
        val m = Regex("(?:sonify://plpart/|sonify:plpart:)([A-Za-z0-9]{4,12})/(\\d+)/(\\d+)/([A-Za-z0-9_\\-+=]+)", RegexOption.IGNORE_CASE).find(raw.trim())
            ?: return null
        val bundleId = m.groupValues[1].uppercase()
        val partIdx = m.groupValues[2].toIntOrNull() ?: return null
        val total = m.groupValues[3].toIntOrNull() ?: return null
        val chunk = m.groupValues[4].trim()
        if (partIdx < 1 || total < 1 || partIdx > total || chunk.isBlank()) return null
        return MultiPartQrFrame(bundleId, partIdx, total, chunk)
    }

    fun jamUrl(code: String, track: Track? = null, posMs: Long = 0L): String {
        val cleanCode = code.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        val sec = (posMs / 1000L).toInt().coerceAtLeast(0)
        val params = buildList {
            if (track != null && track.source == StreamSource.YOUTUBE && track.id.length == 11) add("v=${track.id}")
            if (sec > 3) add("t=$sec")
        }.joinToString("&")
        return if (params.isNotBlank()) "sonify://jam/$cleanCode?$params" else "sonify://jam/$cleanCode"
    }

    fun blendUrl(tasteCode: String): String {
        val b64 = tasteCode.trim()
            .removePrefix("sonify:blend:")
            .removePrefix("sonify://blend/")
            .trim()
        return "sonify://blend/$b64"
    }

    fun chatRoomUrl(roomCode: String, hostName: String): String {
        val cleanCode = roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        val encName = Uri.encode(hostName.trim().ifBlank { "חבר" })
        return "sonify://chat/$cleanCode?name=$encName"
    }

    fun extractQueryParam(rawUrl: String, key: String): String? {
        val query = rawUrl.substringAfter("?", "").substringBefore("#")
        if (query.isBlank()) return null
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val k = pair.substring(0, eq).trim()
            if (k.equals(key, ignoreCase = true)) {
                val rawVal = pair.substring(eq + 1).trim()
                return runCatching { Uri.decode(rawVal) }.getOrDefault(rawVal).takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    fun parseTimeSeconds(raw: String?): Int {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return 0
        clean.trimEnd('s', 'S').toIntOrNull()?.let { return it.coerceAtLeast(0) }
        val h = Regex("(\\d+)h", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("(\\d+)m", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val s = Regex("(\\d+)s", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return (h * 3600 + m * 60 + s).coerceAtLeast(0)
    }

    fun extractFirstLinkFromSharedText(rawText: String): String {
        val sonifyMatch = Regex("(sonify://[^\\s]+|sonify:(?:track|jam|blend|chat|plshare|plbundle|plpart|playlist):[^\\s]+)", RegexOption.IGNORE_CASE).find(rawText)
        val urlMatch = sonifyMatch ?: Regex("(https?://[^\\s]+)", RegexOption.IGNORE_CASE).find(rawText)
        val raw = urlMatch?.value?.trim() ?: rawText.trim()
        return raw.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '>')
    }
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.HEBREW,
    val showCreateNavButton: Boolean = true,
    val showUnplayableSongs: Boolean = true,
    val enableTopMediaPill: Boolean = true,
    val playlistCoverStyle: PlaylistCoverStyleMode = PlaylistCoverStyleMode.SPOTIFY_CLEAN,
    val streamSource: StreamSource = StreamSource.YOUTUBE,
    val ytEngineMode: YouTubeEngineMode = YouTubeEngineMode.AUTO,
    val wifiQuality: AudioQuality = AudioQuality.VERY_HIGH,
    val cellularQuality: AudioQuality = AudioQuality.HIGH,
    val downloadQuality: AudioQuality = AudioQuality.HIGH,
    val downloadMethod: DownloadMethod = DownloadMethod.AUTO_SMART,
    val autoAdjustQuality: Boolean = true,
    val subsonicUrl: String = "",
    val subsonicUser: String = "",
    val subsonicPass: String = "",
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val aiModelId: String = "",
    val aiImageModelId: String = "",
    val aiGenerateCoversApi: Boolean = false,
    val aiCustomEndpoint: String = "",
    val geminiApiKey: String = "",
    val djVoiceEnabled: Boolean = true,
    val djIntroVoice: Boolean = true,
    val djBetweenTracksVoice: Boolean = true,
    val normalizeVolume: Boolean = true,
    val normalizationLevel: NormalizationLevel = NormalizationLevel.NORMAL,
    val gaplessPlayback: Boolean = true,
    val automixEnabled: Boolean = false,
    val crossfadeSeconds: Int = 0,
    val monoAudio: Boolean = false,
    val audioBalance: Float = 0f,
    val autoplayEnabled: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    val audioOnlyPodcasts: Boolean = true,
    val eqEnabled: Boolean = false,
    val eqPresetIndex: Int = 0,
    val eqBands: List<Int> = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
    // Adaptive Device-Aware Audio Mastering (fixes flat sound on Bluetooth / Wired / Speaker / USB DAC)
    val adaptiveAudioEnabled: Boolean = true,
    val audioOutputProfile: AudioOutputProfileMode = AudioOutputProfileMode.AUTO,
    val adaptiveBassDepth: Float = 0.62f,
    val adaptiveClarity: Float = 0.58f,
    val adaptiveSpatialWidth: Float = 0.38f,
    val canvasEnabled: Boolean = true,
    val autoVideoOnWifi: Boolean = false,
    val dataSaver: Boolean = false,
    val downloadUsingCellular: Boolean = true,
    val offlineMode: Boolean = false,
    val allowExplicit: Boolean = true,
    val privateSession: Boolean = false,
    val shareListeningActivity: Boolean = true,
    val showRecentlyPlayedArtists: Boolean = true,
    val notifyNewReleases: Boolean = true,
    val notifyConcerts: Boolean = true,
    val notifyPodcasts: Boolean = true,
    val carModeOptimized: Boolean = false,
    val infiniteAiHome: Boolean = true,
    val showYoutubePlaylistsHome: Boolean = true,
    val aiUniqueCovers: Boolean = true,
    val downloadSpeedMode: DownloadSpeedMode = DownloadSpeedMode.TURBO,
    val audioBufferProfile: AudioBufferProfile = AudioBufferProfile.HIGH_STABILITY,
    val playbackDiskLimitMb: Int = PlaybackDiskManager.DEFAULT_LIMIT_MB,
    val keepWakeLockAudio: Boolean = true,
    val jamLiveSyncEnabled: Boolean = true,
    val jamSyncServerUrl: String = "https://ntfy.sh",
    val jamUserDisplayName: String = "",
    val jamSyncToleranceSec: Int = 3,
    val lyricsTargetLanguage: LyricsLanguage = LyricsLanguage.HEBREW,
    val autoTranslateLyrics: Boolean = false
)

data class AudioOutputItem(
    val id: Int,
    val name: String,
    val typeLabelHe: String,
    val typeLabelEn: String,
    val isLosslessCapable: Boolean,
    val isActive: Boolean
) {
    fun typeLabel(isEn: Boolean) = if (isEn) typeLabelEn else typeLabelHe
}

data class JamState(
    val active: Boolean = false,
    val code: String = "",
    val joinUrl: String = "",
    val isHost: Boolean = true,
    val guestsCanControlQueue: Boolean = true,
    val guestsCanControlVolume: Boolean = false,
    val participants: List<String> = emptyList(),
    val liveConnected: Boolean = false,
    val syncStatus: String = ""
)

data class BrowseCategory(
    val title: String,
    val titleEn: String,
    val query: String,
    val colorHex: Long,
    val group: String,
    val groupEn: String,
    val searchMode: SearchMode = SearchMode.SONGS
) {
    fun displayTitle(isEn: Boolean) = if (isEn) titleEn else title
    fun displayGroup(isEn: Boolean) = if (isEn) groupEn else group
}
