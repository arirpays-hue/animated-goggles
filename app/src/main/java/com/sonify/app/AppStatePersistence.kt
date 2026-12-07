package com.sonify.app

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Centralized SharedPreferences & JSON serialization helper extracted from AppViewModel
 * to keep ViewModel files lean, modular, and maintainable.
 */
object AppStatePersistence {

    fun loadSettings(prefs: SharedPreferences): AppSettings {
        val lang = runCatching { AppLanguage.valueOf(prefs.getString("lang", AppLanguage.HEBREW.name) ?: AppLanguage.HEBREW.name) }.getOrDefault(AppLanguage.HEBREW)
        val coverStyle = runCatching { PlaylistCoverStyleMode.valueOf(prefs.getString("playlist_cover_style", PlaylistCoverStyleMode.SPOTIFY_CLEAN.name) ?: PlaylistCoverStyleMode.SPOTIFY_CLEAN.name) }.getOrDefault(PlaylistCoverStyleMode.SPOTIFY_CLEAN)
        val source = runCatching { StreamSource.valueOf(prefs.getString("stream_source", StreamSource.YOUTUBE.name) ?: StreamSource.YOUTUBE.name) }.getOrDefault(StreamSource.YOUTUBE)
        val ytMode = runCatching { YouTubeEngineMode.valueOf(prefs.getString("yt_engine_mode", YouTubeEngineMode.AUTO.name) ?: YouTubeEngineMode.AUTO.name) }.getOrDefault(YouTubeEngineMode.AUTO)
        val wifiQ = source.clampQuality(runCatching { AudioQuality.valueOf(prefs.getString("wifi_q", AudioQuality.VERY_HIGH.name) ?: AudioQuality.VERY_HIGH.name) }.getOrDefault(AudioQuality.VERY_HIGH))
        val cellQ = source.clampQuality(runCatching { AudioQuality.valueOf(prefs.getString("cell_q", AudioQuality.HIGH.name) ?: AudioQuality.HIGH.name) }.getOrDefault(AudioQuality.HIGH))
        val dlQ = source.clampQuality(runCatching { AudioQuality.valueOf(prefs.getString("dl_q", AudioQuality.HIGH.name) ?: AudioQuality.HIGH.name) }.getOrDefault(AudioQuality.HIGH))
        val dlMethod = runCatching { DownloadMethod.valueOf(prefs.getString("dl_method", DownloadMethod.AUTO_SMART.name) ?: DownloadMethod.AUTO_SMART.name) }.getOrDefault(DownloadMethod.AUTO_SMART)
        val normLvl = runCatching { NormalizationLevel.valueOf(prefs.getString("norm_lvl", NormalizationLevel.NORMAL.name) ?: NormalizationLevel.NORMAL.name) }.getOrDefault(NormalizationLevel.NORMAL)
        val dlSpeed = runCatching { DownloadSpeedMode.valueOf(prefs.getString("dl_speed", DownloadSpeedMode.TURBO.name) ?: DownloadSpeedMode.TURBO.name) }.getOrDefault(DownloadSpeedMode.TURBO)
        val bufProf = runCatching { AudioBufferProfile.valueOf(prefs.getString("buffer_profile", AudioBufferProfile.HIGH_STABILITY.name) ?: AudioBufferProfile.HIGH_STABILITY.name) }.getOrDefault(AudioBufferProfile.HIGH_STABILITY)
        val lyricsLang = runCatching { LyricsLanguage.valueOf(prefs.getString("lyrics_lang", LyricsLanguage.HEBREW.name) ?: LyricsLanguage.HEBREW.name) }.getOrDefault(LyricsLanguage.HEBREW)
        val aiProvider = runCatching { AiProvider.valueOf(prefs.getString("ai_provider", AiProvider.GEMINI.name) ?: AiProvider.GEMINI.name) }.getOrDefault(AiProvider.GEMINI)
        val outputProfile = runCatching { AudioOutputProfileMode.valueOf(prefs.getString("audio_output_profile", AudioOutputProfileMode.AUTO.name) ?: AudioOutputProfileMode.AUTO.name) }.getOrDefault(AudioOutputProfileMode.AUTO)
        val diskLimitMb = prefs.getInt("playback_disk_limit_mb", PlaybackDiskManager.DEFAULT_LIMIT_MB)
            .coerceIn(PlaybackDiskManager.MIN_LIMIT_MB, PlaybackDiskManager.MAX_LIMIT_MB)

        val eqStr = prefs.getString("eq_bands_10", "0,0,0,0,0,0,0,0,0,0") ?: "0,0,0,0,0,0,0,0,0,0"
        val eqBands = eqStr.split(",").mapNotNull { it.toIntOrNull() }.let { if (it.size == 10) it else List(10) { 0 } }

        return AppSettings(
            language = lang,
            showCreateNavButton = prefs.getBoolean("show_create_nav", true),
            showUnplayableSongs = prefs.getBoolean("show_unplayable", true),
            enableTopMediaPill = prefs.getBoolean("enable_top_media_pill", true),
            playlistCoverStyle = coverStyle,
            streamSource = source,
            ytEngineMode = ytMode,
            wifiQuality = wifiQ,
            cellularQuality = cellQ,
            downloadQuality = dlQ,
            downloadMethod = dlMethod,
            autoAdjustQuality = prefs.getBoolean("auto_adj_q", true),
            subsonicUrl = prefs.getString("subsonic_url", "") ?: "",
            subsonicUser = prefs.getString("subsonic_user", "") ?: "",
            subsonicPass = prefs.getString("subsonic_pass", "") ?: "",
            aiProvider = aiProvider,
            aiModelId = prefs.getString("ai_model_id", "") ?: "",
            aiImageModelId = prefs.getString("ai_image_model_id", "") ?: "",
            aiGenerateCoversApi = prefs.getBoolean("ai_generate_covers_api", false),
            aiCustomEndpoint = prefs.getString("ai_custom_endpoint", "") ?: "",
            geminiApiKey = prefs.getString("gemini_key", "") ?: "",
            djVoiceEnabled = prefs.getBoolean("dj_voice", true),
            djIntroVoice = prefs.getBoolean("dj_intro_voice", true),
            djBetweenTracksVoice = prefs.getBoolean("dj_between_voice", true),
            normalizeVolume = prefs.getBoolean("norm_vol", true),
            normalizationLevel = normLvl,
            gaplessPlayback = prefs.getBoolean("gapless", true),
            automixEnabled = prefs.getBoolean("automix", false),
            crossfadeSeconds = prefs.getInt("crossfade", 0).coerceIn(0, 12),
            monoAudio = prefs.getBoolean("mono_audio", false),
            audioBalance = prefs.getFloat("audio_balance", 0f).coerceIn(-1f, 1f),
            autoplayEnabled = prefs.getBoolean("autoplay", true),
            playbackSpeed = prefs.getFloat("playback_speed", 1.0f).coerceIn(0.5f, 3.5f),
            audioOnlyPodcasts = prefs.getBoolean("audio_only_pod", true),
            eqEnabled = prefs.getBoolean("eq_enabled", false),
            eqPresetIndex = prefs.getInt("eq_preset", 0),
            eqBands = eqBands,
            adaptiveAudioEnabled = prefs.getBoolean("adaptive_audio_enabled", true),
            audioOutputProfile = outputProfile,
            adaptiveBassDepth = prefs.getFloat("adaptive_bass_depth", 0.62f).coerceIn(0f, 1f),
            adaptiveClarity = prefs.getFloat("adaptive_clarity", 0.58f).coerceIn(0f, 1f),
            adaptiveSpatialWidth = prefs.getFloat("adaptive_spatial_width", 0.38f).coerceIn(0f, 1f),
            canvasEnabled = prefs.getBoolean("canvas", true),
            autoVideoOnWifi = prefs.getBoolean("auto_video", false),
            dataSaver = prefs.getBoolean("data_saver", false),
            downloadUsingCellular = prefs.getBoolean("dl_cellular", true),
            offlineMode = prefs.getBoolean("offline_mode", false),
            allowExplicit = prefs.getBoolean("allow_explicit", true),
            privateSession = prefs.getBoolean("private_session", false),
            shareListeningActivity = prefs.getBoolean("share_activity", true),
            showRecentlyPlayedArtists = prefs.getBoolean("show_recent_artists", true),
            notifyNewReleases = prefs.getBoolean("notify_rel", true),
            notifyConcerts = prefs.getBoolean("notify_conc", true),
            notifyPodcasts = prefs.getBoolean("notify_pod", true),
            carModeOptimized = prefs.getBoolean("car_mode", false),
            infiniteAiHome = prefs.getBoolean("infinite_ai_home", true),
            showYoutubePlaylistsHome = prefs.getBoolean("show_yt_playlists_home", true),
            aiUniqueCovers = prefs.getBoolean("ai_unique_covers", true),
            downloadSpeedMode = dlSpeed,
            audioBufferProfile = bufProf,
            playbackDiskLimitMb = diskLimitMb,
            keepWakeLockAudio = prefs.getBoolean("keep_wake_lock", true),
            jamLiveSyncEnabled = prefs.getBoolean("jam_live_sync", true),
            jamSyncServerUrl = prefs.getString("jam_server_url", "https://ntfy.sh") ?: "https://ntfy.sh",
            jamUserDisplayName = prefs.getString("jam_display_name", "") ?: "",
            jamSyncToleranceSec = prefs.getInt("jam_tolerance_sec", 3).coerceIn(1, 8),
            lyricsTargetLanguage = lyricsLang,
            autoTranslateLyrics = prefs.getBoolean("auto_translate_lyrics", false)
        )
    }

    fun saveSettings(prefs: SharedPreferences, newSettings: AppSettings) {
        prefs.edit()
            .putString("lang", newSettings.language.name)
            .putBoolean("show_create_nav", newSettings.showCreateNavButton)
            .putBoolean("show_unplayable", newSettings.showUnplayableSongs)
            .putBoolean("enable_top_media_pill", newSettings.enableTopMediaPill)
            .putString("playlist_cover_style", newSettings.playlistCoverStyle.name)
            .putString("stream_source", newSettings.streamSource.name)
            .putString("yt_engine_mode", newSettings.ytEngineMode.name)
            .putString("wifi_q", newSettings.wifiQuality.name)
            .putString("cell_q", newSettings.cellularQuality.name)
            .putString("dl_q", newSettings.downloadQuality.name)
            .putString("dl_method", newSettings.downloadMethod.name)
            .putBoolean("auto_adj_q", newSettings.autoAdjustQuality)
            .putString("subsonic_url", newSettings.subsonicUrl)
            .putString("subsonic_user", newSettings.subsonicUser)
            .putString("subsonic_pass", newSettings.subsonicPass)
            .putString("ai_provider", newSettings.aiProvider.name)
            .putString("ai_model_id", newSettings.aiModelId)
            .putString("ai_image_model_id", newSettings.aiImageModelId)
            .putBoolean("ai_generate_covers_api", newSettings.aiGenerateCoversApi)
            .putString("ai_custom_endpoint", newSettings.aiCustomEndpoint)
            .putString("gemini_key", newSettings.geminiApiKey)
            .putBoolean("dj_voice", newSettings.djVoiceEnabled)
            .putBoolean("dj_intro_voice", newSettings.djIntroVoice)
            .putBoolean("dj_between_voice", newSettings.djBetweenTracksVoice)
            .putBoolean("norm_vol", newSettings.normalizeVolume)
            .putString("norm_lvl", newSettings.normalizationLevel.name)
            .putBoolean("gapless", newSettings.gaplessPlayback)
            .putBoolean("automix", newSettings.automixEnabled)
            .putInt("crossfade", newSettings.crossfadeSeconds)
            .putBoolean("mono_audio", newSettings.monoAudio)
            .putFloat("audio_balance", newSettings.audioBalance)
            .putBoolean("autoplay", newSettings.autoplayEnabled)
            .putFloat("playback_speed", newSettings.playbackSpeed)
            .putBoolean("audio_only_pod", newSettings.audioOnlyPodcasts)
            .putBoolean("eq_enabled", newSettings.eqEnabled)
            .putInt("eq_preset", newSettings.eqPresetIndex)
            .putString("eq_bands_10", newSettings.eqBands.joinToString(","))
            .putBoolean("adaptive_audio_enabled", newSettings.adaptiveAudioEnabled)
            .putString("audio_output_profile", newSettings.audioOutputProfile.name)
            .putFloat("adaptive_bass_depth", newSettings.adaptiveBassDepth)
            .putFloat("adaptive_clarity", newSettings.adaptiveClarity)
            .putFloat("adaptive_spatial_width", newSettings.adaptiveSpatialWidth)
            .putBoolean("canvas", newSettings.canvasEnabled)
            .putBoolean("auto_video", newSettings.autoVideoOnWifi)
            .putBoolean("data_saver", newSettings.dataSaver)
            .putBoolean("dl_cellular", newSettings.downloadUsingCellular)
            .putBoolean("offline_mode", newSettings.offlineMode)
            .putBoolean("allow_explicit", newSettings.allowExplicit)
            .putBoolean("private_session", newSettings.privateSession)
            .putBoolean("share_activity", newSettings.shareListeningActivity)
            .putBoolean("show_recent_artists", newSettings.showRecentlyPlayedArtists)
            .putBoolean("notify_rel", newSettings.notifyNewReleases)
            .putBoolean("notify_conc", newSettings.notifyConcerts)
            .putBoolean("notify_pod", newSettings.notifyPodcasts)
            .putBoolean("car_mode", newSettings.carModeOptimized)
            .putBoolean("infinite_ai_home", newSettings.infiniteAiHome)
            .putBoolean("show_yt_playlists_home", newSettings.showYoutubePlaylistsHome)
            .putBoolean("ai_unique_covers", newSettings.aiUniqueCovers)
            .putString("dl_speed", newSettings.downloadSpeedMode.name)
            .putString("buffer_profile", newSettings.audioBufferProfile.name)
            .putInt("playback_disk_limit_mb", newSettings.playbackDiskLimitMb)
            .putBoolean("keep_wake_lock", newSettings.keepWakeLockAudio)
            .putBoolean("jam_live_sync", newSettings.jamLiveSyncEnabled)
            .putString("jam_server_url", newSettings.jamSyncServerUrl)
            .putString("jam_display_name", newSettings.jamUserDisplayName)
            .putInt("jam_tolerance_sec", newSettings.jamSyncToleranceSec)
            .putString("lyrics_lang", newSettings.lyricsTargetLanguage.name)
            .putBoolean("auto_translate_lyrics", newSettings.autoTranslateLyrics)
            .apply()
    }

    fun encodePodcastProgress(map: Map<String, Long>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> if (v > 0L) obj.put(k, v) }
        return obj.toString()
    }

    fun decodePodcastProgress(raw: String): Map<String, Long> = runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, Long>()
        obj.keys().forEach { k ->
            val v = obj.optLong(k, 0L)
            if (v > 0L) out[k] = v
        }
        out
    }.getOrDefault(emptyMap())

    fun encodeRecentPlaylists(list: List<RecentPlaylistEntry>): String = JSONArray().apply {
        list.forEach { e ->
            put(JSONObject().apply {
                put("id", e.playlistId)
                put("n", e.name)
                put("c", e.creator)
                put("cov", e.coverUrl)
                put("rem", e.isRemote)
                put("tot", e.totalTracks)
                put("idx", e.lastTrackIndex)
                put("at", e.lastPlayedAt)
                put("ids", JSONArray().apply { e.listenedTrackIds.forEach { put(it) } })
            })
        }
    }.toString()

    fun decodeRecentPlaylists(raw: String): List<RecentPlaylistEntry> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("n")
                if (id.isBlank() || name.isBlank()) continue
                val idsArr = o.optJSONArray("ids")
                val listened = if (idsArr != null) List(idsArr.length()) { idsArr.optString(it) }.filter { it.isNotBlank() } else emptyList()
                add(
                    RecentPlaylistEntry(
                        playlistId = id,
                        name = name,
                        creator = o.optString("c", ""),
                        coverUrl = upgradeArtworkUrlGlobal(o.optString("cov", "")),
                        isRemote = o.optBoolean("rem", false),
                        totalTracks = o.optInt("tot", 0),
                        listenedTrackIds = listened,
                        lastTrackIndex = o.optInt("idx", 0),
                        lastPlayedAt = o.optLong("at", System.currentTimeMillis())
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun encodePodcastComments(map: Map<String, List<PodcastComment>>): String {
        val root = JSONObject()
        map.forEach { (trackId, list) ->
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id); put("au", c.author); put("tx", c.text)
                    put("tm", c.timeAgo); put("lk", c.likes); put("ts", c.timestampSec ?: -1)
                })
            }
            root.put(trackId, arr)
        }
        return root.toString()
    }

    fun decodePodcastComments(raw: String): Map<String, List<PodcastComment>> = runCatching {
        val root = JSONObject(raw)
        val out = LinkedHashMap<String, List<PodcastComment>>()
        root.keys().forEach { trackId ->
            val arr = root.optJSONArray(trackId) ?: return@forEach
            out[trackId] = List(arr.length()) { i -> arr.optJSONObject(i) }.mapNotNull { o ->
                o?.let {
                    val ts = it.optInt("ts", -1)
                    PodcastComment(
                        id = it.optString("id", UUID.randomUUID().toString()),
                        author = it.optString("au", "מאזין"),
                        text = it.optString("tx", ""),
                        timeAgo = it.optString("tm", ""),
                        likes = it.optInt("lk", 0),
                        timestampSec = if (ts >= 0) ts else null
                    )
                }
            }.filter { it.text.isNotBlank() }
        }
        out
    }.getOrDefault(emptyMap())

    fun saveStats(prefs: SharedPreferences, st: ListeningStats) {
        val obj = JSONObject().apply {
            put("totalMs", st.totalListeningMs)
            put("tracks", JSONObject(st.trackPlayCounts))
            put("artists", JSONObject(st.artistPlayCounts))
        }
        prefs.edit().putString("stats", obj.toString()).apply()
    }

    fun decodeStats(raw: String): ListeningStats = runCatching {
        val o = JSONObject(raw)
        val tMap = mutableMapOf<String, Int>(); o.optJSONObject("tracks")?.let { jt -> jt.keys().forEach { k -> tMap[k] = jt.optInt(k) } }
        val aMap = mutableMapOf<String, Int>(); o.optJSONObject("artists")?.let { ja -> ja.keys().forEach { k -> aMap[k] = ja.optInt(k) } }
        ListeningStats(o.optLong("totalMs", 0L), tMap, aMap)
    }.getOrDefault(ListeningStats())

    fun encodeFriends(list: List<FriendProfile>): String = JSONArray().apply {
        list.forEach {
            put(JSONObject().apply {
                put("n", it.name); put("a", it.currentActivity); put("o", it.isOnline); put("r", it.roomCode)
            })
        }
    }.toString()

    fun decodeFriends(raw: String): List<FriendProfile> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            List(a.length()) { i -> a.optJSONObject(i) }.mapNotNull { o ->
                o?.let { FriendProfile(it.optString("n"), it.optString("a"), it.optBoolean("o", true), it.optString("r", "")) }
            }
        }.getOrDefault(emptyList())
    }

    fun encodeStringList(list: List<String>): String = JSONArray().apply { list.forEach { put(it) } }.toString()
    fun decodeStringList(raw: String): List<String> = runCatching { val a = JSONArray(raw); List(a.length()) { a.optString(it) }.filter { it.isNotBlank() } }.getOrDefault(emptyList())

    fun encodeFolders(list: List<PlaylistFolder>): String = JSONArray().apply {
        list.forEach {
            put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("parent", it.parentFolderId ?: "")
                put("color", it.colorHex)
                put("icon", it.iconKey)
                put("pin", it.isPinned)
                put("ts", it.createdAt)
            })
        }
    }.toString()
    fun decodeFolders(raw: String): List<PlaylistFolder> = runCatching {
        val a = JSONArray(raw)
        List(a.length()) { i -> a.optJSONObject(i) }.mapNotNull { o ->
            o?.let {
                val id = it.optString("id").trim()
                val name = it.optString("name").trim()
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                PlaylistFolder(
                    id = id,
                    name = name,
                    parentFolderId = it.optString("parent").takeIf { p -> p.isNotBlank() },
                    colorHex = it.optLong("color", 0xFF1DB954L).let { c -> if (c == 0L) 0xFF1DB954L else c },
                    iconKey = it.optString("icon", "FOLDER").ifBlank { "FOLDER" },
                    isPinned = it.optBoolean("pin", false),
                    createdAt = it.optLong("ts", System.currentTimeMillis())
                )
            }
        }
    }.getOrDefault(emptyList())

    fun encodeTracks(tracks: List<Track>): String = JSONArray().apply {
        tracks.forEach { t ->
            put(JSONObject().apply {
                put("id", t.id); put("title", t.title); put("artist", t.artist); put("album", t.album)
                put("art", t.artworkUrl); put("dur", t.durationMs); put("src", t.source.name)
                put("local", t.localUri ?: ""); put("pod", t.isPodcast); put("book", t.isAudiobook)
                put("exp", t.isExplicit); put("added", t.addedAt)
            })
        }
    }.toString()

    fun decodeTracks(raw: String): List<Track> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                add(
                    Track(
                        id = id,
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        album = o.optString("album"),
                        artworkUrl = o.optString("art"),
                        durationMs = o.optLong("dur"),
                        source = runCatching { StreamSource.valueOf(o.optString("src")) }.getOrDefault(StreamSource.YOUTUBE),
                        localUri = o.optString("local").takeIf { it.isNotBlank() },
                        isPodcast = o.optBoolean("pod"),
                        isAudiobook = o.optBoolean("book"),
                        isExplicit = o.optBoolean("exp"),
                        addedAt = o.optLong("added", System.currentTimeMillis())
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun encodePlaylistObj(p: Playlist): JSONObject = JSONObject().apply {
        put("id", p.id); put("name", p.name); put("creator", p.creator); put("desc", p.description)
        put("cover", p.coverUrl); put("bgHex", p.customCoverBgHex ?: -1L); put("covTxt", p.customCoverText)
        put("covStk", p.customCoverSticker); put("covMode", p.coverMode); put("artCov", p.artistCoverUrl)
        put("renCov", p.renderedCoverPath); put("covStyle", p.coverStyleId)
        put("blend", p.isBlend); put("match", p.blendMatchPercent ?: -1)
        put("rem", p.isRemote)
        put("pub", p.isPublic); put("col", p.isCollaborative); put("pin", p.isPinned)
        put("collabs", JSONArray().apply { p.collaborators.forEach { put(it) } })
        put("excl", p.excludeFromTaste); put("mix", p.isMixedMode); put("folder", p.folderId ?: "")
        put("seed", p.aiSeedPrompt); put("tag", p.aiStyleTag); put("created", p.createdAt)
        put("tracks", encodeTracks(p.tracks.filterNot { it.isSmartInjected }))
    }

    fun decodePlaylistObj(o: JSONObject): Playlist {
        val m = o.optInt("match", -1); val bg = o.optLong("bgHex", -1L)
        val trks = decodeTracks(o.optString("tracks", "[]"))
        val collabArr = o.optJSONArray("collabs")
        val collabs = if (collabArr != null) {
            List(collabArr.length()) { collabArr.optString(it) }.filter { it.isNotBlank() }
        } else emptyList()
        return Playlist(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name"), creator = o.optString("creator", "שלך"),
            description = o.optString("desc"), coverUrl = o.optString("cover").ifBlank { trks.firstOrNull()?.artworkUrl ?: "" },
            customCoverBgHex = if (bg != -1L) bg else null, customCoverText = o.optString("covTxt"),
            customCoverSticker = o.optString("covStk"), coverMode = o.optString("covMode", "AUTO"),
            artistCoverUrl = o.optString("artCov", ""),
            renderedCoverPath = o.optString("renCov", ""),
            coverStyleId = o.optString("covStyle", SpotifyCoverStyle.SPOTIFY_CLEAN.id),
            tracks = trks, isBlend = o.optBoolean("blend"),
            blendMatchPercent = if (m >= 0) m else null,
            isRemote = o.optBoolean("rem", false),
            isPublic = o.optBoolean("pub", true),
            isCollaborative = o.optBoolean("col"),
            collaborators = collabs,
            isPinned = o.optBoolean("pin"),
            excludeFromTaste = o.optBoolean("excl"), isMixedMode = o.optBoolean("mix"),
            folderId = o.optString("folder").takeIf { it.isNotBlank() }, aiSeedPrompt = o.optString("seed"),
            aiStyleTag = o.optString("tag"), createdAt = o.optLong("created", System.currentTimeMillis())
        )
    }

    fun encodePlaylists(list: List<Playlist>): String = JSONArray().apply { list.forEach { put(encodePlaylistObj(it)) } }.toString()
    fun decodePlaylists(raw: String): List<Playlist> = runCatching { val arr = JSONArray(raw); buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(decodePlaylistObj(it)) } } }.getOrDefault(emptyList())

    fun encodeDeletedPlaylists(list: List<DeletedPlaylistRecord>): String = JSONArray().apply { list.forEach { put(JSONObject().apply { put("pl", encodePlaylistObj(it.playlist)); put("delAt", it.deletedAt) }) } }.toString()
    fun decodeDeletedPlaylists(raw: String): List<DeletedPlaylistRecord> = runCatching {
        val arr = JSONArray(raw); buildList { for (i in 0 until arr.length()) { val o = arr.optJSONObject(i) ?: continue; o.optJSONObject("pl")?.let { add(DeletedPlaylistRecord(decodePlaylistObj(it), o.optLong("delAt"))) } } }
    }.getOrDefault(emptyList())

    fun encodeMessages(list: List<ChatMessage>): String = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().apply {
                put("id", m.id); put("th", m.friendThread); put("sender", m.sender); put("text", m.text); put("ts", m.timestampMs)
                put("tSec", m.trackTimestampSec ?: -1); put("plName", m.sharedPlaylistName ?: "")
                put("plCode", m.sharedPlaylistCode ?: ""); put("jam", m.sharedJamCode ?: "")
                put("me", m.isFromMe); put("blend", m.sharedBlendCode ?: ""); put("fail", m.deliveryFailed)
                put("dst", m.deliveryStatus)
                put("rid", m.replyToId ?: ""); put("rsnd", m.replyToSender ?: ""); put("rprv", m.replyToPreview ?: "")
                if (m.reactions.isNotEmpty()) {
                    put("rx", JSONObject().apply { m.reactions.forEach { (k, v) -> if (v > 0) put(k, v) } })
                }
                m.sharedTrack?.let { put("track", encodeTracks(listOf(it))) }
            })
        }
    }.toString()

    fun decodeMessages(raw: String): List<ChatMessage> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tSec = o.optInt("tSec", -1)
                val trk = o.optString("track").takeIf { it.isNotBlank() }?.let { decodeTracks(it).firstOrNull() }
                val sender = o.optString("sender", "אתה")
                val hasMe = o.has("me")
                val isFromMe = if (hasMe) o.optBoolean("me", false) else (sender == "אתה" || sender == "You")
                val failed = o.optBoolean("fail", false)
                val rawDst = o.optString("dst", "").ifBlank { if (failed) "FAILED" else "SENT" }
                val rxMap = LinkedHashMap<String, Int>()
                o.optJSONObject("rx")?.let { rxObj ->
                    rxObj.keys().forEach { k ->
                        val cnt = rxObj.optInt(k, 0)
                        if (cnt > 0) rxMap[k] = cnt
                    }
                }
                add(
                    ChatMessage(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        friendThread = o.optString("th", "כללי"),
                        sender = sender,
                        text = o.optString("text"),
                        sharedTrack = trk,
                        sharedPlaylistName = o.optString("plName").takeIf { it.isNotBlank() },
                        sharedPlaylistCode = o.optString("plCode").takeIf { it.isNotBlank() },
                        sharedJamCode = o.optString("jam").takeIf { it.isNotBlank() },
                        trackTimestampSec = if (tSec >= 0) tSec else null,
                        timestampMs = o.optLong("ts"),
                        isFromMe = isFromMe,
                        sharedBlendCode = o.optString("blend").takeIf { it.isNotBlank() },
                        deliveryFailed = failed,
                        deliveryStatus = if (rawDst == "SENDING") "SENT" else rawDst,
                        replyToId = o.optString("rid").takeIf { it.isNotBlank() },
                        replyToSender = o.optString("rsnd").takeIf { it.isNotBlank() },
                        replyToPreview = o.optString("rprv").takeIf { it.isNotBlank() },
                        reactions = rxMap
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}
