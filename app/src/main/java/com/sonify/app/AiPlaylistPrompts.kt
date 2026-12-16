package com.sonify.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class AiPlaylistIntent(
    val cleanPrompt: String,
    val coreSearchPrompt: String,
    val effectiveLang: String, // "עברית" | "אנגלית" | "משולב"
    val isSingleArtistRequest: Boolean,
    val singleArtistName: String,
    val exclusions: List<String>,
    val activityHint: String,
    val freshDiscoveryOnly: Boolean,
    val studioVersionsOnly: Boolean,
    val strictVibeOnly: Boolean
)

/**
 * Editorial Prompt, Intent Analyzer, Sanitizer, Truncated-JSON Recovery & Post-Processing Engine
 * for Sonify AI Playlists & AI DJ.
 */
object AiPlaylistPrompts {

    private val bannedTitlePhrases = listOf(
        "מבית יוצר הסאונד",
        "הקצב האפל והאפי",
        "אפל ואפי",
        "סימפוניה של",
        "מסע מוזיקלי",
        "מסע צלילי",
        "עולם של צלילים",
        "ומה שביניהם",
        "פלייליסט מיוחד",
        "חוויית סאונד",
        "חווית סאונד",
        "האפי שלך",
        "מהפנט",
        "גרוב חם",
        "אולטימטיבי",
        "sonic journey",
        "musical journey",
        "dark epic",
        "audio odyssey",
        "symphony of",
        "ultimate playlist",
        "curated mix",
        "personalized mix"
    )

    private val allowedStyleTags = setOf(
        "MIX", "CHILL", "HITS", "NIGHT", "ROCK", "POP",
        "INDIE", "FOCUS", "GYM", "DRIVE", "VIBE", "DEEP",
        "RAP", "LIVE", "IL", "OST", "NEW", "MOOD", "EDM"
    )

    private val hebrewCharRegex = Regex("[\\u0590-\\u05FF]")
    private val latinCharRegex = Regex("[A-Za-z]")
    private val emojiAndSymbolRegex = Regex("[\\p{So}\\p{Cn}\\uFE0F\\u200D]")
    private val junkTrackSuffixRegex = Regex(
        "\\s*[\\(\\[](?:official\\s*(?:music\\s*)?(?:video|audio|lyric(?:s)?\\s*video|visualizer)|lyrics?|hd|4k|hq|audio|video|קליפ\\s*רשמי|אודיו\\s*רשמי|מילים)[\\)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val alwaysBannedVersionWords = listOf(
        "karaoke", "קריוקי", "slowed", "reverb", "nightcore", "sped up", "speed up",
        "8d audio", "bass boosted", "tribute", "fan cover", "ringtone", "1 hour", "hour loop"
    )
    private val studioOnlyBannedWords = listOf(
        "remix", "רמיקס", "live", "לייב", "הופעה", "concert", "acoustic", "אקוסטי",
        "unplugged", "mashup", "cover", "קאבר", "instrumental", "אינסטרומנטלי", "פלייבק"
    )

    private fun cleanUserText(raw: String, maxLen: Int = 360): String {
        return raw
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace("\"", "'")
            .replace("“", "'")
            .replace("”", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxLen)
    }

    fun analyzeIntent(config: AiPlaylistConfig, isEn: Boolean): AiPlaylistIntent {
        val rawClean = cleanUserText(config.prompt)
        val low = rawClean.lowercase(Locale.ROOT)

        // Strip UI-injected quality modifiers & parenthetical exclusions to get a clean core search/title prompt
        val coreStripped = rawClean
            .replace(Regex("\\s*\\((?:החרגות|exclude)\\s*:[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(
                Regex(
                    "\\s*•\\s*(?:אולפן בלבד|בלי רימיקסים|גילוי שירים חדשים לי|היצמדות קפדנית לסגנון|studio only|no remixes|fresh discovery|strict vibe)[\\s,•א-תA-Za-z-]*$",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            .replace(Regex("\\s+"), " ")
            .trim(' ', '•', ',', '-', '|')

        val fallbackPrompt = if (isEn) "Curated modern hits & discovery mix" else "מיקס להיטים ושירים מומלצים"
        val corePrompt = coreStripped.ifBlank { rawClean.ifBlank { fallbackPrompt } }
        val coreLow = corePrompt.lowercase(Locale.ROOT)

        val hebCount = hebrewCharRegex.findAll(corePrompt).count()
        val latCount = latinCharRegex.findAll(corePrompt).count()

        val explicitHeb = coreLow.contains("רק עברית") || coreLow.contains("בעברית בלבד") ||
            coreLow.contains("שירים בעברית") || coreLow.contains("ישראלי") || coreLow.contains("מזרחית") ||
            coreLow.contains("ים תיכוני") || coreLow.contains("עברית בלבד") || coreLow.contains("hebrew only") ||
            coreLow.contains("israeli")
        val explicitEng = coreLow.contains("רק אנגלית") || coreLow.contains("באנגלית בלבד") ||
            coreLow.contains("שירים באנגלית") || coreLow.contains("לועזי") || coreLow.contains("לועזית") ||
            coreLow.contains("english only") || coreLow.contains("only english") || coreLow.contains("international only")

        val effectiveLang = when {
            config.languagePref == "עברית" -> "עברית"
            config.languagePref == "אנגלית" -> "אנגלית"
            explicitHeb && !explicitEng -> "עברית"
            explicitEng && !explicitHeb -> "אנגלית"
            latCount >= 4 && hebCount == 0 -> "אנגלית"
            else -> "משולב"
        }

        val singleArtistMatch = Regex(
            "(?:^|\\s)(?:רק\\s+(?:שירים\\s+)?של|100%\\s+|רק\\s+האמן|הכי\\s+טובים\\s+של|only\\s+songs\\s+by|only\\s+by|best\\s+of|all\\s+songs\\s+by)\\s+([^,.;()•]{2,36})",
            RegexOption.IGNORE_CASE
        ).find(corePrompt)
        val extractedArtist = singleArtistMatch?.groupValues?.getOrNull(1)
            ?.replace(Regex("\\s+(?:בלי|ללא|without|no|with|ואווירה|קצבי|רגוע|שקט).*$", RegexOption.IGNORE_CASE), "")
            ?.trim()
            .orEmpty()
        val isSingleArtist = singleArtistMatch != null && extractedArtist.length >= 2 &&
            !extractedArtist.contains(" ו") && !extractedArtist.contains(" and ", ignoreCase = true)

        val exclusions = mutableListOf<String>()
        Regex("\\((?:החרגות|exclude)\\s*:\\s*([^)]+)\\)", RegexOption.IGNORE_CASE)
            .findAll(rawClean)
            .forEach { m ->
                m.groupValues[1].split(",", ";", "|", " ו")
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                    .forEach { exclusions.add(it) }
            }
        Regex("(?:^|[\\s,.])(?:בלי|ללא|without|no\\s+)(?!\\s*(?:רימיקסים|remixes|לייב|live|הפרעות|distractions))([^,.;()•]{2,34})", RegexOption.IGNORE_CASE)
            .findAll(corePrompt)
            .forEach { m ->
                val ex = m.groupValues[1].trim()
                if (ex.length >= 2 && ex.lowercase(Locale.ROOT) !in setOf("מילים", "vocals", "lyrics", "הפרעות")) {
                    exclusions.add(ex)
                }
            }

        val activityHint = when {
            listOf("אימון", "כושר", "ריצה", "חדר כושר", "ג'ים", "gym", "workout", "running", "cardio", "beast", "pump").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (WORKOUT/GYM): High-adrenaline, punchy rhythm, 122–150 BPM, strong drops & hooks. Avoid slow intros or sleepy ballads."
            listOf("לימודים", "ריכוז", "עבודה", "קריאה", "קוד", "תכנות", "study", "focus", "coding", "deep work", "lofi", "lo-fi").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (FOCUS/STUDY): Smooth, steady, non-distracting flow (75–105 BPM). Prefer lo-fi, ambient, neo-classical, or subtle soft vocals; avoid jarring shouting."
            listOf("שינה", "לישון", "לילה רגוע", "הירגעות", "מדיטציה", "sleep", "calm", "relax", "bedtime", "ambient").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (SLEEP/CALM): Gentle, warm, low-dynamic tracks (60–85 BPM). Soft acoustic, piano, or mellow indie/ambient. Zero loud drums."
            listOf("נסיעה", "דרייב", "כביש", "לילה", "אוטו", "drive", "night drive", "road trip", "highway", "cruising").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (NIGHT DRIVE): Atmospheric, sleek, cinematic grooves (95–122 BPM) with rich basslines and memorable choruses."
            listOf("מסיבה", "מועדון", "חברים", "קריוקי", "ריקודים", "party", "club", "dance", "pregame", "bangers").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (PARTY/CLUB): Instant crowd-pleasers, high danceability, unmistakable hooks, upbeat momentum from track #1."
            listOf("עצוב", "פרידה", "לב שבור", "גשם", "נוסטלגיה", "sad", "heartbreak", "rainy", "melancholy", "crying").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (EMOTIONAL/MELANCHOLY): Deeply expressive vocals, heartfelt lyrics, cohesive moody atmosphere."
            listOf("גיימינג", "משחקים", "gaming", "esports", "phonk", "cyberpunk", "arcade").any { coreLow.contains(it) } ->
                "ACTIVITY CONTEXT (GAMING): Driving electronic, phonk, alt-rock, or hip-hop momentum with relentless energy."
            else -> ""
        }

        val freshOnly = low.contains("גילוי") || low.contains("חדשים לי") || low.contains("fresh discovery") || low.contains("songs i don't know")
        val studioOnly = low.contains("אולפן בלבד") || low.contains("בלי רימיקסים") || low.contains("ללא לייב") || low.contains("studio only") || low.contains("no remixes")
        val strictVibe = low.contains("היצמדות קפדנית") || low.contains("strict vibe")

        return AiPlaylistIntent(
            cleanPrompt = rawClean.ifBlank { fallbackPrompt },
            coreSearchPrompt = corePrompt,
            effectiveLang = effectiveLang,
            isSingleArtistRequest = isSingleArtist,
            singleArtistName = extractedArtist,
            exclusions = exclusions.distinctBy { it.lowercase(Locale.ROOT) }.take(8),
            activityHint = activityHint,
            freshDiscoveryOnly = freshOnly,
            studioVersionsOnly = studioOnly,
            strictVibeOnly = strictVibe
        )
    }

    fun matchesAnyExclusion(trackTitle: String, trackArtist: String, exclusions: List<String>): Boolean {
        if (exclusions.isEmpty()) return false
        val hay = "$trackTitle $trackArtist".lowercase(Locale.ROOT)
        return exclusions.any { ex ->
            val clean = ex.trim().lowercase(Locale.ROOT)
            clean.length >= 2 && hay.contains(clean)
        }
    }

    fun isUnwantedVersion(trackTitle: String, userPrompt: String, studioOnly: Boolean): Boolean {
        val tLow = trackTitle.lowercase(Locale.ROOT)
        val pLow = userPrompt.lowercase(Locale.ROOT)
        if (alwaysBannedVersionWords.any { w -> tLow.contains(w) && !pLow.contains(w) }) return true
        if (studioOnly && studioOnlyBannedWords.any { w -> tLow.contains(w) && !pLow.contains(w) }) return true
        return false
    }

    private fun isMostlyHebrew(text: String): Boolean {
        val h = hebrewCharRegex.findAll(text).count()
        val l = latinCharRegex.findAll(text).count()
        return h > 0 && h >= l
    }

    fun buildHomeShelfPrompt(
        topArtists: List<String>,
        likedTracks: List<Track>,
        existingTitles: Set<String>,
        isEn: Boolean
    ): String {
        val cleanTop = topArtists
            .map { cleanUserText(it, 48) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
        val cleanLiked = likedTracks
            .map { "${cleanUserText(it.artist, 40)} - ${cleanUserText(it.title, 48)}" }
            .filter { it.length > 4 }
            .distinct()
            .take(8)
        val avoidStr = existingTitles
            .map { cleanUserText(it, 32) }
            .filter { it.isNotBlank() }
            .take(18)
            .joinToString(", ")

        val targetLang = if (isEn) "English" else "natural everyday Israeli Hebrew"
        val tasteLine = if (cleanTop.isEmpty() && cleanLiked.isEmpty()) {
            if (isEn) {
                "Listener is new (no history yet). Curate 3 broadly appealing, modern editorial mixes (e.g., Global Pop/R&B, Chill Indie, High-Energy Hits)."
            } else {
                "Listener is new (no history yet). Curate 3 broadly appealing modern mixes relevant to Israel (e.g., Israeli Pop Hits, Late Night Chill, Global Top Hits)."
            }
        } else {
            """
            Listener's top artists: [${cleanTop.joinToString(", ")}].
            Recent liked tracks: [${cleanLiked.joinToString(", ")}].
            """.trimIndent()
        }

        return """
            You are a senior Spotify editorial curator designing a personalized Home shelf.
            $tasteLine
            Do NOT repeat or closely paraphrase these existing titles: [$avoidStr].

            STRICT NAMING & CURATION RULES (FOLLOW EXACTLY):
            1. Write `sectionTitle`, `subtitle`, and card `title` in $targetLang.
            2. Every title MUST be short, clean, modern, and natural: 2 to 4 words MAX (under 24 characters).
            3. NEVER use emojis, quotes, markdown, or robotic/poetic clichés.
               - FORBIDDEN Hebrew: "הקצב האפל והאפי שלך", "מבית יוצר הסאונד", "גרוב חם", "מסע מוזיקלי מהפנט", "פלייליסט מיוחד".
               - GOOD Hebrew: "דרייב לילה", "וייב שקט", "פופ ואינדי", "רוק לאימון", "אווירת ערב", "ישראלי חדש", "לילה רגוע", "היפ הופ נקי".
               - GOOD English: "Late Night Drive", "Indie Chill", "Alt Rock Mix", "Deep Focus", "Night Vibes", "Energy Hits".
            4. `subtitle`: 1 short natural phrase (max 6 words), e.g. "מבוסס על האמנים שלך" or "שירים בסגנון שאתה אוהב".
            5. Each card must focus on ONE cohesive scene & language from the listener's real taste — NEVER mix unrelated genres or languages in one `searchQuery`.
            6. `searchQuery` MUST be clean and high-recall (2 to 4 words: 2 closely related real artists OR 1 artist + genre, NO quotes/operators) so YouTube Music returns 15+ real songs.
            7. `styleTag` MUST be ONE uppercase word from: MIX, CHILL, HITS, NIGHT, ROCK, POP, INDIE, FOCUS, GYM, DRIVE, VIBE, DEEP, RAP, LIVE, IL, OST, NEW, MOOD, EDM.

            Design ONE fresh shelf with exactly 3 distinct playlist cards tailored to the listener.
            Return ONLY raw valid JSON (NO markdown fences, NO extra prose):
            {"sectionTitle": "...", "subtitle": "...", "cards": [{"title": "...", "searchQuery": "...", "styleTag": "..."}]}
        """.trimIndent()
    }

    fun buildCustomPlaylistPrompt(
        config: AiPlaylistConfig,
        likedContext: List<Track>,
        isEn: Boolean,
        strictStyle: Boolean = false
    ): String {
        val intent = analyzeIntent(config, isEn)
        val useStrictStyle = strictStyle || intent.strictVibeOnly || intent.isSingleArtistRequest

        val baseCount = if (config.autoCountByAi) {
            when {
                intent.activityHint.contains("WORKOUT") || intent.activityHint.contains("DRIVE") -> 28
                intent.activityHint.contains("FOCUS") || intent.activityHint.contains("SLEEP") -> 26
                else -> 24
            }
        } else {
            config.targetCount.coerceIn(10, 50)
        }

        val requestedBuffer = (baseCount + (baseCount * 0.28f).toInt().coerceAtLeast(5)).coerceAtMost(60)
        val countRule = if (config.autoCountByAi) {
            "Return $requestedBuffer real, officially released songs (ideal playlist length is $baseCount–35 verified songs for this vibe)."
        } else {
            "Return $requestedBuffer real, officially released, well-known songs (target playlist length is ${config.targetCount} after verification)."
        }

        val titleLang = when {
            intent.effectiveLang == "עברית" -> "natural modern Israeli Hebrew"
            intent.effectiveLang == "אנגלית" -> "natural modern English"
            isEn -> "natural modern English"
            else -> "natural modern Hebrew"
        }

        val languageRule = when (intent.effectiveLang) {
            "עברית" -> "LANGUAGE (STRICT 100%): Hebrew / Israeli songs ONLY. Write Israeli artist & song names in exact official Hebrew spelling (e.g. \"עומר אדם - תל אביב\"). ZERO English-only tracks."
            "אנגלית" -> "LANGUAGE (STRICT 100%): English / international songs ONLY. Write exact official English artist & song titles. ZERO Hebrew/Israeli tracks."
            else -> "LANGUAGE: Match the prompt's natural language mix; blend seamlessly without jarring genre or language clashes."
        }

        val energyRule = when (config.energyPref) {
            "אנרגטי" -> "ENERGY (STRICT): High-tempo, upbeat, motivating tracks (112–150 BPM). NO slow ballads or sleepy tracks."
            "רגוע" -> "ENERGY (STRICT): Calm, smooth, warm, relaxed tracks (62–100 BPM). NO aggressive shouting, hard club drops, or harsh distortion."
            else -> "ENERGY: Cohesive balanced flow tailored naturally to the requested mood."
        }

        val eraRule = when (config.eraPref) {
            "חדש (2024+)" -> "ERA (STRICT): Focus primarily on 2024–2026 releases and current chart hits (plus standout late-2023 hits)."
            "2010s" -> "ERA (STRICT): Focus on iconic 2010–2019 tracks only."
            "קלאסיקות" -> "ERA (STRICT): Focus on timeless classics (1975–2009 evergreens & legends)."
            else -> "ERA: Balanced mix of standout modern tracks and timeless favorites that fit the exact vibe."
        }

        val artistRule = if (intent.isSingleArtistRequest) {
            "ARTIST FOCUS: The user explicitly asked for ${intent.singleArtistName.ifBlank { "a single artist" }} — focus heavily on that artist's official catalog & major collaborations (still ZERO duplicate songs or live/remix duplicates)."
        } else {
            "ARTIST DIVERSITY (STRICT): Maximum 2 songs per artist across the entire list, and NEVER place the same artist back-to-back."
        }

        val exclusionsBlock = if (intent.exclusions.isNotEmpty()) {
            "EXCLUSIONS (HARD CONSTRAINT — NEVER INCLUDE): Do NOT include any songs, artists, or styles related to: [${intent.exclusions.joinToString(", ")}]."
        } else ""

        val relevantLikes = likedContext.filter { trk ->
            val combined = "${trk.artist} ${trk.title}"
            when (intent.effectiveLang) {
                "עברית" -> isMostlyHebrew(combined)
                "אנגלית" -> !isMostlyHebrew(combined)
                else -> true
            }
        }

        val tasteBlock = when {
            useStrictStyle || relevantLikes.isEmpty() -> """
                STYLE ADHERENCE (STRICT):
                - Match the user's requested genre, artists, activity, and mood 100% faithfully.
                - NEVER insert unrelated mainstream filler tracks that clash with the prompt.
                - Open Track #1 with an iconic, immediately recognizable song that nails the exact mood.
            """.trimIndent()
            intent.freshDiscoveryOnly -> {
                val avoidLikes = relevantLikes.take(12).joinToString(", ") { "${cleanUserText(it.artist, 32)} - ${cleanUserText(it.title, 36)}" }
                """
                FRESH DISCOVERY MODE:
                - Use the listener's taste level as inspiration ONLY — do NOT include these already-liked songs: [$avoidLikes].
                - Prioritize fresh discoveries, deep cuts, and closely related artists that fit the user's prompt.
                """.trimIndent()
            }
            else -> {
                val favs = relevantLikes.take(6).joinToString(", ") { "${cleanUserText(it.artist, 32)} - ${cleanUserText(it.title, 36)}" }
                val favArtists = relevantLikes.map { cleanUserText(it.artist, 32) }.filter { it.isNotBlank() }.distinct().take(5).joinToString(", ")
                """
                LISTENER TASTE CONTEXT (SECONDARY TO PROMPT):
                - Matching favorite artists: [$favArtists].
                - Matching liked tracks (include AT MOST 1–2 of these, NEVER as Track #1 — use them only to calibrate taste): [$favs].
                - CRITICAL: If the user's prompt asks for a specific genre/mood that differs from these likes, IGNORE the likes and follow the user's prompt 100%!
                """.trimIndent()
            }
        }

        val versionRule = if (intent.studioVersionsOnly) {
            "VERSIONS (STRICT): Original studio album/single versions ONLY — NO live recordings, NO remixes, NO acoustic covers, NO karaoke, NO slowed/nightcore."
        } else {
            "VERSIONS: Official studio releases ONLY — NO karaoke, NO slowed+reverb, NO nightcore, NO sped-up edits, NO fan covers, NO 1-hour loops, NO duplicate songs or live/remix duplicates."
        }

        return """
            You are an elite Spotify editorial curator & DJ crafting a cohesive, authentic playlist.
            $countRule
            User request: "${intent.coreSearchPrompt}".
            $languageRule
            $energyRule
            $eraRule
            ${intent.activityHint}
            $exclusionsBlock
            $tasteBlock

            CURATION, ACCURACY & MATCHABILITY RULES (CRITICAL):
            1. 100% REAL SONGS ONLY: Every single item in `songs` MUST be a real, officially released song by that exact artist. NEVER hallucinate titles, NEVER guess collaborations, NEVER swap artist and title.
            2. EXACT FORMAT FOR YOUTUBE MUSIC SEARCH: Format EVERY entry in `songs` strictly as `"Primary Artist - Exact Song Title"` using standard ASCII `" - "`.
               - NO track numbers (`"1. ..."`), NO bullet symbols, NO quotes, NO `(Official Video)` / `[Lyrics]` / `(Audio)` suffixes.
            3. $artistRule
            4. SEQUENCING ARC: Tracks 1–3 strong hook openers -> smooth middle progression & discovery -> peak energy/emotion -> memorable closer.
            5. $versionRule
            6. `searchQueries`: Provide 3 to 4 clean, high-recall YouTube Music search queries (2 to 4 words each, NO quotes or boolean symbols) matching this exact playlist & language for automatic backup top-up.

            TITLE & METADATA RULES:
            - `title`: Clean, modern, natural playlist title in $titleLang (2 to 4 words MAX, under 24 characters).
            - NO prefixes like "AI •" or "Playlist:", NO emojis, NO quotation marks, NO clichés ("אפי", "מהפנט", "מסע מוזיקלי", "גרוב חם", "פלייליסט", "אולטימטיבי").
            - `subtitle`: 1 crisp natural phrase (max 8 words) in $titleLang describing the vibe.
            - `styleTag`: ONE uppercase English tag strictly from: MIX, CHILL, HITS, NIGHT, ROCK, POP, INDIE, FOCUS, GYM, DRIVE, VIBE, DEEP, RAP, LIVE, IL, OST, NEW, MOOD, EDM.

            Reply ONLY with raw valid JSON (NO markdown code fences, NO text before or after JSON):
            {
              "title": "Short clean title",
              "subtitle": "Short natural vibe description",
              "styleTag": "MIX",
              "searchQueries": ["Artist1 Artist2 hits", "Genre mood songs", "Related artist mix"],
              "songs": ["Artist - Exact Song Title", "..."]
            }
        """.trimIndent().replace(Regex("\\n{3,}"), "\n\n")
    }

    private fun truncateAtWordBoundary(text: String, maxChars: Int): String {
        val t = text.trim()
        if (t.length <= maxChars) return t
        val cut = t.substring(0, maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace >= (maxChars * 0.45f).toInt()) {
            cut.substring(0, lastSpace).trimEnd(' ', '-', '–', '—', ':', '•', ',', '|')
        } else {
            cut.trimEnd(' ', '-', '–', '—', ':', '•', ',', '|')
        }
    }

    fun sanitizeTitle(raw: String, fallback: String): String {
        val cleanFallback = fallback
            .replace(emojiAndSymbolRegex, "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "My Mix" }

        var cleaned = raw
            .replace(emojiAndSymbolRegex, "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("[*_`~#\\[\\]{}]"), "")
            .replace("\"", "")
            .replace("“", "")
            .replace("”", "")
            .trim('\'', '’', ' ', '-', '–', '—', ':', '•', '|')
            .replace(
                Regex("^(?:AI\\s*[•\\-:]\\s*|Playlist\\s*[:\\-]\\s*|Mix\\s*[:\\-]\\s*|פלייליסט\\s*[:\\-]?\\s*)", RegexOption.IGNORE_CASE),
                ""
            )
            .replace(Regex("\\s+"), " ")
            .trim('\'', '’', ' ', '-', '–', '—', ':', '•', '|', ',')

        if (cleaned.isBlank() || bannedTitlePhrases.any { cleaned.contains(it, ignoreCase = true) }) {
            return truncateAtWordBoundary(cleanFallback, 26)
        }

        val words = cleaned.split(" ").filter { it.isNotBlank() }
        if (words.size > 4) {
            cleaned = words.take(4).joinToString(" ")
        }
        return truncateAtWordBoundary(cleaned, 26).ifBlank { truncateAtWordBoundary(cleanFallback, 26) }
    }

    fun sanitizeSubtitle(raw: String, fallback: String): String {
        val cleaned = raw
            .replace(emojiAndSymbolRegex, "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("[*_`~#]"), "")
            .replace("\"", "")
            .replace("“", "")
            .replace("”", "")
            .replace(Regex("\\s+"), " ")
            .trim('\'', '’', ' ', '-', '–', '—', ':')
        if (cleaned.isBlank() || bannedTitlePhrases.any { cleaned.contains(it, ignoreCase = true) }) {
            return truncateAtWordBoundary(fallback, 48)
        }
        return truncateAtWordBoundary(cleaned, 48)
    }

    fun sanitizeTag(raw: String): String {
        val tokens = raw
            .trim()
            .uppercase(Locale.ROOT)
            .split(Regex("[\\s/\\-_&,+|•]+"))
            .map { it.replace(Regex("[^A-Z0-9]"), "") }
            .filter { it.isNotBlank() }

        tokens.firstOrNull { it in allowedStyleTags }?.let { return it }

        for (tok in tokens) {
            when {
                tok.startsWith("IND") || tok == "ALT" || tok == "ALTERNATIVE" -> return "INDIE"
                tok.startsWith("ISR") || tok.startsWith("MIZ") || tok.startsWith("HEB") || tok.startsWith("MED") -> return "IL"
                tok.startsWith("ROC") || tok.startsWith("MET") || tok.startsWith("PUN") || tok.startsWith("GRU") -> return "ROCK"
                tok.startsWith("CHI") || tok.startsWith("LOF") || tok.startsWith("SLE") || tok.startsWith("CAL") ||
                    tok.startsWith("ACO") || tok.startsWith("AMB") || tok.startsWith("REL") || tok.startsWith("SOF") -> return "CHILL"
                tok.startsWith("GYM") || tok.startsWith("WOR") || tok.startsWith("FIT") || tok.startsWith("RUN") ||
                    tok.startsWith("ENE") || tok.startsWith("SPO") || tok.startsWith("PUM") -> return "GYM"
                tok.startsWith("NIG") || tok.startsWith("DAR") || tok.startsWith("LATE") || tok.startsWith("MIDN") -> return "NIGHT"
                tok.startsWith("HIP") || tok.startsWith("RAP") || tok == "TRAP" || tok == "DRILL" -> return "RAP"
                tok.startsWith("FOC") || tok.startsWith("STU") || tok.startsWith("COD") || tok.startsWith("INS") -> return "FOCUS"
                tok.startsWith("DRI") || tok.startsWith("ROA") || tok.startsWith("CAR") -> return "DRIVE"
                tok.startsWith("EDM") || tok.startsWith("ELE") || tok.startsWith("DAN") || tok.startsWith("SYN") ||
                    tok.startsWith("HOU") || tok.startsWith("TEC") || tok.startsWith("TRAN") || tok.startsWith("CLU") || tok.startsWith("PHO") -> return "EDM"
                tok.startsWith("DEE") -> return "DEEP"
                tok.startsWith("OST") || tok.startsWith("SOUNDT") || tok.startsWith("ANI") ||
                    tok.startsWith("GAM") || tok.startsWith("CIN") || tok.startsWith("MOV") -> return "OST"
                tok.startsWith("LIV") || tok.startsWith("CON") -> return "LIVE"
                tok.startsWith("SAD") || tok.startsWith("MOO") || tok.startsWith("SOU") || tok.startsWith("RNB") ||
                    tok.startsWith("JAZ") || tok.startsWith("BLU") || tok.startsWith("ROM") -> return "MOOD"
                tok.startsWith("POP") || tok.startsWith("KPO") -> return "POP"
                tok.startsWith("NEW") || tok.startsWith("FRE") || tok == "2024" || tok == "2025" || tok == "2026" -> return "NEW"
                tok.startsWith("PAR") || tok.startsWith("HIT") || tok.startsWith("TOP") || tok.startsWith("CLA") ||
                    tok.startsWith("RET") || tok.startsWith("OLD") || tok == "80S" || tok == "90S" || tok == "2000S" ||
                    tok == "2010S" || tok.startsWith("LAT") -> return "HITS"
                tok.startsWith("VIB") || tok.startsWith("GRO") -> return "VIBE"
            }
        }
        return "MIX"
    }

    // =========================================================================
    // JSON Extraction, Truncation Recovery, Song Cleaning & Artist Spacing
    // =========================================================================

    fun extractJsonObject(rawResponse: String): String? {
        val stripped = rawResponse
            .trim()
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        val start = stripped.indexOf('{')
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until stripped.length) {
            val ch = stripped[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return stripped.substring(start, i + 1)
                }
            }
        }
        return null
    }

    /**
     * Parses a playlist JSON response even if the LLM hit maxOutputTokens mid-array and cut off the closing `]}`.
     * Rescues `title`, `subtitle`, `styleTag`, `searchQueries`, and all complete `"Artist - Song"` entries!
     */
    fun parseOrRecoverPlaylistJson(rawResponse: String): JSONObject? {
        extractJsonObject(rawResponse)?.let { balanced ->
            runCatching { JSONObject(balanced) }.getOrNull()?.let { return it }
        }
        val stripped = rawResponse
            .trim()
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        if (!stripped.contains("{")) return null

        fun grabStringField(key: String): String {
            val m = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(stripped) ?: return ""
            return m.groupValues[1].replace("\\\"", "\"").replace("\\n", " ").trim()
        }

        fun grabQuotedArrayItems(key: String): List<String> {
            val keyMatch = Regex("\"$key\"\\s*:\\s*\\[").find(stripped) ?: return emptyList()
            val afterBracket = stripped.substring(keyMatch.range.last + 1)
            val endBracket = afterBracket.indexOf(']')
            val slice = if (endBracket >= 0) afterBracket.substring(0, endBracket) else afterBracket
            return Regex("\"((?:\\\\.|[^\"\\\\])*)\"").findAll(slice)
                .map { it.groupValues[1].replace("\\\"", "\"").trim() }
                .filter { it.length >= 3 }
                .toList()
        }

        val recoveredSongs = grabQuotedArrayItems("songs")
        if (recoveredSongs.isEmpty()) return null

        return JSONObject().apply {
            put("title", grabStringField("title"))
            put("subtitle", grabStringField("subtitle"))
            put("styleTag", grabStringField("styleTag").ifBlank { "MIX" })
            put("searchQueries", JSONArray(grabQuotedArrayItems("searchQueries")))
            put("songs", JSONArray(recoveredSongs))
        }
    }

    fun cleanSongEntry(rawLine: String): String? {
        val s = rawLine
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("^\\s*(?:\\d+[.)\\-:]|[-•*▪]+)\\s*"), "")
            .replace("\"", "")
            .replace("“", "")
            .replace("”", "")
            .replace(junkTrackSuffixRegex, "")
            .replace(Regex("\\s+[–—|]\\s+"), " - ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '-', '.', ',')

        if (s.length < 4 || !s.contains(" - ")) return null
        val parts = s.split(" - ", limit = 2)
        val artist = parts[0].trim()
        val title = parts[1].trim()
        if (artist.isBlank() || title.isBlank()) return null
        return "$artist - $title"
    }

    fun dedupeAndSpaceSongs(
        rawSongs: List<String>,
        maxPerArtist: Int = 2,
        targetCount: Int = 50
    ): List<String> {
        fun normKey(s: String): String = s
            .lowercase(Locale.ROOT)
            .replace(Regex("\\((?:feat\\.?|ft\\.?|with|remix|live|radio\\s*edit)[^)]*\\)"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")

        val seenSongs = HashSet<String>()
        val artistCounts = HashMap<String, Int>()
        val pool = mutableListOf<Pair<String, String>>()

        for (raw in rawSongs) {
            val clean = cleanSongEntry(raw) ?: continue
            val parts = clean.split(" - ", limit = 2)
            val artistKey = normKey(parts[0].split(",", "&", "feat.", "ft.", " x ", ignoreCase = true).first())
            val titleKey = normKey(parts[1])
            val songKey = "$artistKey::$titleKey"
            if (titleKey.length < 2 || !seenSongs.add(songKey)) continue

            val curCount = artistCounts[artistKey] ?: 0
            if (maxPerArtist > 0 && curCount >= maxPerArtist) continue
            artistCounts[artistKey] = curCount + 1
            pool.add(artistKey to clean)
        }

        val remaining = pool.toMutableList()
        val ordered = mutableListOf<String>()
        var lastArtist = ""
        while (remaining.isNotEmpty() && ordered.size < targetCount) {
            val nextIdx = remaining.indexOfFirst { it.first != lastArtist }.let { if (it >= 0) it else 0 }
            val picked = remaining.removeAt(nextIdx)
            ordered.add(picked.second)
            lastArtist = picked.first
        }
        return ordered
    }

    fun sanitizeSearchQueries(rawQueries: List<String>, fallbackQuery: String): List<String> {
        val cleaned = rawQueries
            .map { q ->
                q.replace(emojiAndSymbolRegex, "")
                    .replace(Regex("[\"'“”()\\[\\]{}|*+]"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(48)
            }
            .filter { it.length >= 3 }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(4)
        return cleaned.ifEmpty {
            listOf(cleanUserText(fallbackQuery, 48).ifBlank { "popular music hits" })
        }
    }
}
