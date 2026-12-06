package com.sonify.app

/**
 * Editorial Prompt & Naming Guidelines for Sonify AI Playlists & AI DJ.
 * Keeps AI-generated playlist names natural, modern, short (2–4 words), and Spotify-like,
 * prevents hallucinations/duplicates, enforces language/era/energy accuracy, and ensures
 * authentic sequencing and artist diversity.
 */
object AiPlaylistPrompts {

    private val bannedTitlePhrases = listOf(
        "מבית יוצר הסאונד",
        "הקצב האפל והאפי",
        "אפל ואפי",
        "סימפוניה של",
        "מסע מוזיקלי",
        "ומה שביניהם",
        "פלייליסט מיוחד",
        "חוויית סאונד",
        "האפי שלך",
        "sonic journey",
        "dark epic",
        "audio odyssey",
        "symphony of"
    )

    private val allowedStyleTags = setOf(
        "MIX", "CHILL", "HITS", "NIGHT", "ROCK", "POP",
        "INDIE", "FOCUS", "GYM", "DRIVE", "VIBE", "DEEP",
        "RAP", "LIVE", "IL", "OST", "NEW", "MOOD", "EDM"
    )

    fun buildHomeShelfPrompt(
        topArtists: List<String>,
        likedTracks: List<Track>,
        existingTitles: Set<String>,
        isEn: Boolean
    ): String {
        val topStr = topArtists.take(8).joinToString(", ")
        val likedStr = likedTracks.take(8).joinToString(", ") { "${it.artist} - ${it.title}" }
        val avoidStr = existingTitles.take(15).joinToString(", ")
        val targetLang = if (isEn) "English" else "natural everyday Israeli Hebrew"

        return """
            You are a senior Spotify editorial curator naming playlists for a listener.
            Listener's top artists: [$topStr].
            Recent liked tracks: [$likedStr].
            Do NOT repeat these existing titles: [$avoidStr].

            STRICT NAMING & CURATION RULES (FOLLOW EXACTLY):
            1. Write sectionTitle, subtitle, and card titles in $targetLang.
            2. Titles MUST be short, clean, modern, and natural: 2 to 4 words MAX (under 24 characters).
            3. NEVER use cheesy, dramatic, robotic, or poetic clichés.
               - BAD Hebrew examples (FORBIDDEN): "הקצב האפל והאפי שלך", "מבית יוצר הסאונד של...", "גרוב ים תיכוני ומזרחי חם", "מסע מוזיקלי מהפנט", "רוק אלטרנטיבי ומועדונים".
               - GOOD Hebrew examples (USE THIS STYLE): "דרייב לילה", "וייב שקט", "פופ ואינדי", "רוק לאימון", "אווירת ערב", "ישראלי חדש", "לילה רגוע", "היפ הופ נקי".
               - GOOD English examples: "Late Night Drive", "Indie Chill", "Alt Rock Mix", "Deep Focus", "Night Vibes", "Energy Hits".
            4. Subtitle must be 1 short natural phrase (max 6 words), e.g. "מבוסס על האמנים שלך" or "שירים בסגנון שאתה אוהב".
            5. Keep each card focused on ONE cohesive scene/language from the listener's real taste — NEVER mix unrelated genres in one searchQuery.
            6. searchQuery MUST be simple and high-recall (2 to 4 words: 2 closely related artists or 1 artist + genre) so YouTube Music returns 15+ accurate songs.
            7. styleTag MUST be ONE short English word (3–6 uppercase letters) from: MIX, CHILL, HITS, NIGHT, ROCK, POP, INDIE, FOCUS, GYM, DRIVE, VIBE, RAP, IL, OST, MOOD, EDM.

            Design ONE fresh shelf with 3 distinct playlist cards tailored to the user's taste.
            Return ONLY valid JSON:
            {"sectionTitle": "...", "subtitle": "...", "cards": [{"title": "...", "searchQuery": "...", "styleTag": "..."}]}
        """.trimIndent()
    }

    fun buildCustomPlaylistPrompt(
        config: AiPlaylistConfig,
        likedContext: List<Track>,
        isEn: Boolean,
        strictStyle: Boolean = false
    ): String {
        val baseCount = if (config.autoCountByAi) 24 else config.targetCount.coerceIn(10, 50)
        // Request ~25% extra real tracks so strict YouTube verification always hits the exact target count
        val requestedBuffer = (baseCount + (baseCount / 4).coerceAtLeast(4)).coerceAtMost(60)
        val countRule = if (config.autoCountByAi) {
            "Choose the ideal number of songs yourself (between 20 and 38 real songs) for this vibe."
        } else {
            "Return $requestedBuffer real, verified, well-known songs (target playlist length is ${config.targetCount} after verification)."
        }

        val titleLang = when {
            config.languagePref == "עברית" -> "natural modern Hebrew"
            config.languagePref == "אנגלית" -> "natural modern English"
            isEn -> "natural modern English"
            else -> "natural modern Hebrew (matching the user's prompt language)"
        }

        val languageRule = when (config.languagePref) {
            "עברית" -> "LANGUAGE (STRICT): 100% Hebrew / Israeli songs only. Write Israeli artist & song names in Hebrew as officially released."
            "אנגלית" -> "LANGUAGE (STRICT): 100% English / international songs only."
            else -> "LANGUAGE: Match the prompt's natural language mix; if Hebrew + global vibe, blend seamlessly without jarring shifts."
        }

        val energyRule = when (config.energyPref) {
            "אנרגטי" -> "ENERGY: High-tempo, upbeat, motivating tracks (110–150 BPM). NO slow ballads."
            "רגוע" -> "ENERGY: Calm, smooth, warm, relaxed tracks (65–100 BPM). NO aggressive shouting or club drops."
            else -> "ENERGY: Balanced flow that fits the requested mood naturally."
        }

        val eraRule = when (config.eraPref) {
            "חדש (2024+)" -> "ERA (STRICT): Focus primarily on 2023–2026 releases and current hits."
            "2010s" -> "ERA (STRICT): Focus on iconic 2010–2019 tracks."
            "קלאסיקות" -> "ERA (STRICT): Focus on timeless classics (1980s–2000s evergreens)."
            else -> "ERA: Mix timeless favorites and recent releases that fit the vibe."
        }

        val tasteBlock = if (strictStyle || likedContext.isEmpty()) {
            """
            STYLE ADHERENCE (STRICT):
            - Match the requested style, genre, activity, and mood 100% accurately.
            - NEVER insert unrelated songs or generic filler hits that clash with the prompt.
            - Open with an iconic, immediately recognizable track that sets the exact tone.
            """.trimIndent()
        } else {
            val favs = likedContext.take(8).joinToString(", ") { "${it.artist} - ${it.title}" }
            val favArtists = likedContext.map { it.artist }.distinct().take(6).joinToString(", ")
            """
            LISTENER TASTE CONTEXT:
            - Favorite artists: [$favArtists].
            - Recent liked songs (DO NOT copy more than 1–2 of these exact songs, NEVER put any of them #1 — use them to understand taste level and discover fresh matching tracks): [$favs].
            - If the user's prompt asks for a specific mood/genre different from their likes, ALWAYS prioritize the user's prompt over their history!
            """.trimIndent()
        }

        return """
            You are an elite Spotify editorial curator & DJ building a hand-crafted playlist.
            $countRule
            User request: "${config.prompt}".
            $languageRule
            $energyRule
            $eraRule
            $tasteBlock

            CURATION & ACCURACY RULES (CRITICAL):
            1. EVERY song MUST be a 100% real, officially released song with the EXACT real artist and real song title — NEVER invent titles or swap artists!
            2. ARTIST DIVERSITY: Maximum 2 songs per artist (unless the user explicitly requested a single artist), and NEVER place the same artist back-to-back.
            3. SEQUENCING ARC: Track 1–3 strong hook openers -> middle momentum & discovery -> peak energy/emotion -> memorable closer.
            4. NO karaoke, NO slowed+reverb, NO nightcore, NO fan covers, NO duplicate songs or live/remix duplicates of the same song.
            5. Include 3 short, clean YouTube Music backup search queries in `searchQueries` matching this exact playlist (for automatic top-up if any track is unavailable).

            TITLE & METADATA RULES:
            - `title`: Clean, stylish, natural title in $titleLang (2 to 4 words MAX, under 24 characters).
            - NO prefixes like "AI •", NO emojis, NO quotation marks, NO clichés like "אפי", "מהפנט", "מסע מוזיקלי", "גרוב חם", or "פלייליסט".
            - `subtitle`: 1 crisp natural line (max 8 words) in $titleLang describing the vibe.
            - `styleTag`: ONE short uppercase English tag from: MIX, CHILL, HITS, NIGHT, ROCK, POP, INDIE, FOCUS, GYM, DRIVE, VIBE, DEEP, RAP, LIVE, IL, OST, NEW, MOOD, EDM.

            Reply ONLY with valid JSON:
            {
              "title": "Short clean title",
              "subtitle": "Short natural vibe description",
              "styleTag": "MIX",
              "searchQueries": ["Artist1 Artist2 hits", "Genre mood songs"],
              "songs": ["Artist - Exact Song Title", "..."]
            }
        """.trimIndent()
    }

    fun sanitizeTitle(raw: String, fallback: String): String {
        var cleaned = raw
            .replace(Regex("[\\r\\n]+"), " ")
            .replace("\"", "")
            .replace("“", "")
            .replace("”", "")
            .trim('\'', '’', ' ')
            .replace(Regex("^(?:AI\\s*[•\\-:]\\s*|פלייליסט\\s+)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim('\'', '’', ' ')

        if (cleaned.isBlank() || bannedTitlePhrases.any { cleaned.contains(it, ignoreCase = true) }) {
            return fallback
        }

        val words = cleaned.split(" ").filter { it.isNotBlank() }
        if (words.size > 4) {
            cleaned = words.take(4).joinToString(" ")
        }
        return cleaned.take(26).trim().ifBlank { fallback }
    }

    fun sanitizeSubtitle(raw: String, fallback: String): String {
        val cleaned = raw
            .replace(Regex("[\\r\\n]+"), " ")
            .replace("\"", "")
            .replace("“", "")
            .replace("”", "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank() || bannedTitlePhrases.any { cleaned.contains(it, ignoreCase = true) }) {
            return fallback
        }
        return cleaned.take(48).trim()
    }

    fun sanitizeTag(raw: String): String {
        val firstWord = raw.trim().uppercase().replace(Regex("[^A-Z]"), "").take(6)
        if (firstWord in allowedStyleTags) return firstWord
        return when {
            firstWord.startsWith("IND") -> "INDIE"
            firstWord.startsWith("MED") || firstWord.startsWith("ISR") || firstWord.startsWith("MIZ") || firstWord.startsWith("HEB") -> "IL"
            firstWord.startsWith("ROC") || firstWord.startsWith("ALT") -> "ROCK"
            firstWord.startsWith("CHI") || firstWord.startsWith("LOF") || firstWord.startsWith("SLE") || firstWord.startsWith("CAL") || firstWord.startsWith("ACO") -> "CHILL"
            firstWord.startsWith("WOR") || firstWord.startsWith("ENE") -> "GYM"
            firstWord.startsWith("NIG") || firstWord.startsWith("DAR") -> "NIGHT"
            firstWord.startsWith("HIP") || firstWord.startsWith("RAP") -> "RAP"
            firstWord.startsWith("FOC") || firstWord.startsWith("STU") -> "FOCUS"
            firstWord.startsWith("DRI") -> "DRIVE"
            firstWord.startsWith("ELE") || firstWord.startsWith("DAN") || firstWord.startsWith("SYN") -> "EDM"
            firstWord.startsWith("PAR") || firstWord.startsWith("CLU") -> "HITS"
            firstWord.length in 2..6 -> firstWord
            else -> "MIX"
        }
    }
}
