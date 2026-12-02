package com.sonify.app

/**
 * Editorial Prompt & Naming Guidelines for Sonify AI Playlists & AI DJ.
 * Keeps AI-generated playlist names natural, modern, short (2–4 words), and Spotify-like,
 * and prevents the AI from copying the user's #1 liked song into unrelated DJ moods.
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

            STRICT NAMING RULES (FOLLOW EXACTLY):
            1. Write sectionTitle, subtitle, and card titles in $targetLang.
            2. Titles MUST be short, clean, modern, and natural: 2 to 4 words MAX (under 24 characters).
            3. NEVER use cheesy, dramatic, robotic, or poetic clichés.
               - BAD Hebrew examples (FORBIDDEN): "הקצב האפל והאפי שלך", "מבית יוצר הסאונד של...", "גרוב ים תיכוני ומזרחי חם", "מסע מוזיקלי מהפנט", "רוק אלטרנטיבי ומועדונים".
               - GOOD Hebrew examples (USE THIS STYLE): "דרייב לילה", "וייב שקט", "פופ ואינדי", "רוק לאימון", "אווירת ערב", "ישראלי חדש", "לילה רגוע", "היפ הופ נקי".
               - GOOD English examples: "Late Night Drive", "Indie Chill", "Alt Rock Mix", "Deep Focus", "Night Vibes", "Energy Hits".
            4. Subtitle must be 1 short natural phrase (max 6 words), e.g. "מבוסס על האמנים שלך" or "שירים בסגנון שאתה אוהב".
            5. searchQuery MUST be simple and broad (2 to 4 words: main artist name + genre or 2 similar artists) so YouTube Music returns 15+ songs — NEVER combine unrelated words like "alternative rock clubs".
            6. styleTag MUST be ONE short English word (3–6 uppercase letters) from: MIX, CHILL, HITS, NIGHT, ROCK, POP, INDIE, FOCUS, GYM, DRIVE, VIBE, RAP, IL, OST, MOOD, EDM.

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
        val countRule = if (config.autoCountByAi) {
            "Choose the ideal number of songs yourself (between 15 and 32 songs) for this vibe."
        } else {
            "Return exactly ${config.targetCount} real, well-known songs."
        }
        val titleLang = when {
            config.languagePref == "עברית" -> "natural modern Hebrew"
            config.languagePref == "אנגלית" -> "natural modern English"
            isEn -> "natural modern English"
            else -> "natural modern Hebrew (matching the user's prompt language)"
        }

        val tasteBlock = if (strictStyle || likedContext.isEmpty()) {
            """
            STYLE ADHERENCE (STRICT):
            - Match the requested style/mood 100% accurately. Do NOT insert unrelated dark/rock/pop songs.
            - Pick diverse, authentic artists and open with a fresh, iconic song that truly fits the requested vibe.
            """.trimIndent()
        } else {
            val favs = likedContext.take(6).joinToString(", ") { "${it.artist} - ${it.title}" }
            """
            Listener's general taste context (DO NOT copy these exact songs into the list, and NEVER put any of them first — discover fresh songs matching the request): [$favs].
            """.trimIndent()
        }

        return """
            You are a top music curator building a Spotify-grade playlist.
            $countRule
            User request: "${config.prompt}".
            $tasteBlock
            Preferences: language=${config.languagePref}, energy=${config.energyPref}, era=${config.eraPref}.

            TITLE RULES:
            - Create a clean, stylish, natural title in $titleLang (2 to 4 words MAX, under 24 characters).
            - NO prefixes like "AI •", NO emojis, NO quotation marks, NO cheesy words like "אפי", "מהפנט", "מסע מוזיקלי", "גרוב חם", or "פלייליסט".
            - Good examples: "דרייב לילה", "אימון כוח", "שקיעה שקטה", "לילה של פופ", "Night Drive", "Pure Focus".

            Reply ONLY with valid JSON:
            {"title": "Short clean title", "songs": ["Artist - Song", ...]}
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
        return cleaned.take(42).trim()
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
