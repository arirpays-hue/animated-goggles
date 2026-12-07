package com.sonify.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class AiSettingCatalogItem(
    val index: Int,
    val titleHe: String,
    val titleEn: String,
    val keywords: String
)

data class AiSettingMatchItem(
    val index: Int,
    val reason: String
)

data class AiSettingsSearchOutcome(
    val query: String,
    val summary: String,
    val matches: List<AiSettingMatchItem>,
    val poweredByCloudAi: Boolean,
    val providerLabel: String = "",
    val errorNote: String? = null
)

/**
 * Natural-Language Free-Text Settings Finder for Sonify:
 * - Supports ALL configured Cloud AI Providers (Gemini, OpenAI, OpenRouter, Groq, DeepSeek, Claude, Custom).
 * - Includes an instant zero-latency Local Semantic Intent Engine for Hebrew & English natural language
 *   so free-form questions ("הסאונד נתקע במנהרה", "ווליום חלש באוזניות", "מסך שחור ללילה") work
 *   even offline, without an API key, or if the API hits rate limits (429).
 * - Caches cloud results in memory to save API quota on repeated queries.
 */
object AiSettingsSearchEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    private val responseCache = ConcurrentHashMap<String, AiSettingsSearchOutcome>()

    fun quickExamplePrompts(isEn: Boolean): List<String> = if (isEn) {
        listOf(
            "Audio stutters on weak signal",
            "Headphones sound too quiet",
            "Dark screen & eye comfort at night",
            "Lyrics are out of sync",
            "Skip songs without touching screen",
            "Save battery and mobile data"
        )
    } else {
        listOf(
            "הסאונד נתקע ברשת חלשה",
            "הווליום חלש מדי באוזניות",
            "מסך שחור ונוח לעיניים בלילה",
            "המילים לא מסונכרנות לשיר",
            "להעביר שירים בלי לגעת במסך",
            "לחסוך בסוללה ובחבילת גלישה"
        )
    }

    fun looksLikeNaturalSentence(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.length < 7) return false
        val words = clean.split(Regex("\\s+")).filter { it.length >= 2 }
        return words.size >= 2 || clean.contains("?") || clean.length >= 16
    }

    suspend fun searchNaturalLanguage(
        query: String,
        catalog: List<AiSettingCatalogItem>,
        settings: AppSettings,
        activeModel: String,
        isEn: Boolean
    ): AiSettingsSearchOutcome = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() || catalog.isEmpty()) {
            return@withContext AiSettingsSearchOutcome(
                query = cleanQuery,
                summary = "",
                matches = emptyList(),
                poweredByCloudAi = false
            )
        }

        val hasApiKey = settings.geminiApiKey.trim().isNotBlank()
        val canUseCloud = !settings.offlineMode && hasApiKey
        val cacheKey = "${cleanQuery.lowercase()}|$isEn|${settings.aiProvider.name}|$activeModel|$canUseCloud"
        responseCache[cacheKey]?.let { return@withContext it }

        if (canUseCloud) {
            val (cloudOutcome, cloudErr) = queryCloudAi(
                query = cleanQuery,
                catalog = catalog,
                settings = settings,
                activeModel = activeModel,
                isEn = isEn
            )
            if (cloudOutcome != null && cloudOutcome.matches.isNotEmpty()) {
                if (responseCache.size > 60) responseCache.clear()
                responseCache[cacheKey] = cloudOutcome
                return@withContext cloudOutcome
            }
            val localFallback = searchLocallyBySemanticIntent(cleanQuery, catalog, isEn)
            val fallbackOutcome = localFallback.copy(
                errorNote = cloudErr
            )
            return@withContext fallbackOutcome
        }

        val localOutcome = searchLocallyBySemanticIntent(cleanQuery, catalog, isEn)
        if (responseCache.size > 60) responseCache.clear()
        responseCache[cacheKey] = localOutcome
        localOutcome
    }

    // =====================================================================
    // CLOUD AI QUERY (Gemini / Claude / OpenAI-Compatible)
    // =====================================================================

    private fun queryCloudAi(
        query: String,
        catalog: List<AiSettingCatalogItem>,
        settings: AppSettings,
        activeModel: String,
        isEn: Boolean
    ): Pair<AiSettingsSearchOutcome?, String?> {
        val apiKey = settings.geminiApiKey.trim()
        val model = activeModel.trim().ifBlank { settings.aiProvider.defaultModel }
        val langInstruction = if (isEn) "Respond strictly in English." else "ענה בעברית טבעית, קצרה וברורה."
        val catalogText = buildString {
            catalog.forEach { item ->
                val title = if (isEn) item.titleEn else item.titleHe
                append(item.index).append(". ").append(title)
                val shortKw = item.keywords.take(90)
                if (shortKw.isNotBlank()) append(" [").append(shortKw).append("]")
                append('\n')
            }
        }

        val prompt = """
You are the built-in Settings Assistant inside the Sonify music player app.
The user described in free natural language what they want to change, fix, or find in Settings.
Pick the 1 to 5 MOST relevant settings from the numbered catalog below.
$langInstruction
Return ONLY valid JSON with no markdown or extra text:
{"summary":"One concise helpful sentence answering the user","matches":[{"id":0,"reason":"Short 4-10 word explanation of why this setting helps"}]}

User request: "$query"

Settings Catalog:
$catalogText
        """.trimIndent()

        val provName = settings.aiProvider.name.uppercase()
        val (rawText, err) = try {
            when {
                settings.aiProvider == AiProvider.GEMINI -> callGemini(apiKey, model, prompt)
                provName.contains("CLAUDE") || provName.contains("ANTHROPIC") -> callAnthropic(apiKey, model, prompt)
                else -> callOpenAiCompatible(
                    apiKey = apiKey,
                    model = model,
                    endpoint = settings.aiCustomEndpoint.trim().ifBlank { settings.aiProvider.defaultEndpoint },
                    prompt = prompt
                )
            }
        } catch (t: Throwable) {
            null to (t.message ?: "AI network error")
        }

        if (rawText.isNullOrBlank()) {
            return null to err
        }

        val parsed = parseAiJsonResponse(
            rawText = rawText,
            query = query,
            catalogSize = catalog.size,
            providerLabel = "${settings.aiProvider.label(isEn)} • $model",
            isEn = isEn
        )
        return if (parsed != null && parsed.matches.isNotEmpty()) {
            parsed to null
        } else {
            null to (if (isEn) "AI returned an unreadable format — showing smart local matches" else "התקבלה תשובה לא תקינה מה-AI — מוצגות התאמות מקומיות חכמות")
        }
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): Pair<String?, String?> {
        val cleanModel = model.removePrefix("models/").ifBlank { "gemini-2.0-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(cleanModel, "UTF-8")}:generateContent?key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("maxOutputTokens", 520)
                put("responseMimeType", "application/json")
            })
        }.toString()
        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@use null to "HTTP ${resp.code}"
            }
            val root = JSONObject(str)
            val text = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
            text to null
        }
    }

    private fun callAnthropic(apiKey: String, model: String, prompt: String): Pair<String?, String?> {
        val bodyJson = JSONObject().apply {
            put("model", model.ifBlank { "claude-3-5-haiku-latest" })
            put("max_tokens", 520)
            put("temperature", 0.2)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }.toString()
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null to "HTTP ${resp.code}"
            val root = JSONObject(str)
            val text = root.optJSONArray("content")?.optJSONObject(0)?.optString("text")
            text to null
        }
    }

    private fun callOpenAiCompatible(
        apiKey: String,
        model: String,
        endpoint: String,
        prompt: String
    ): Pair<String?, String?> {
        val safeUrl = endpoint.trim().ifBlank { "https://api.openai.com/v1/chat/completions" }
        val bodyJson = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put("max_tokens", 520)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", "You return only compact valid JSON matching the requested schema.")
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }.toString()
        val req = Request.Builder()
            .url(safeUrl)
            .header("Authorization", "Bearer $apiKey")
            .header("HTTP-Referer", "https://sonify.app")
            .header("X-Title", "Sonify")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null to "HTTP ${resp.code}"
            val root = JSONObject(str)
            val text = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
            text to null
        }
    }

    private fun parseAiJsonResponse(
        rawText: String,
        query: String,
        catalogSize: Int,
        providerLabel: String,
        isEn: Boolean
    ): AiSettingsSearchOutcome? {
        val trimmed = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val obj = JSONObject(trimmed.substring(start, end + 1))
            val summary = obj.optString("summary").trim()
            val arr = obj.optJSONArray("matches") ?: JSONArray()
            val seen = HashSet<Int>()
            val items = mutableListOf<AiSettingMatchItem>()
            for (i in 0 until arr.length()) {
                val mObj = arr.optJSONObject(i) ?: continue
                val id = mObj.optInt("id", -1)
                if (id in 0 until catalogSize && seen.add(id)) {
                    val reason = mObj.optString("reason").trim()
                    items.add(AiSettingMatchItem(index = id, reason = reason))
                }
            }
            if (items.isEmpty()) return@runCatching null
            AiSettingsSearchOutcome(
                query = query,
                summary = summary.ifBlank {
                    if (isEn) "Found ${items.size} matching settings for your request:"
                    else "מצאתי ${items.size} הגדרות שמתאימות בדיוק למה שתיארת:"
                },
                matches = items.take(5),
                poweredByCloudAi = true,
                providerLabel = providerLabel
            )
        }.getOrNull()
    }

    // =====================================================================
    // LOCAL SEMANTIC NATURAL-LANGUAGE INTENT ENGINE (Works 0ms Offline / No Key!)
    // =====================================================================

    private data class IntentRule(
        val triggers: List<String>,
        val targetKeywords: List<String>,
        val summaryHe: String,
        val summaryEn: String,
        val reasonHe: String,
        val reasonEn: String
    )

    private val semanticRules = listOf(
        IntentRule(
            triggers = listOf("נתקע", "קטיעות", "מקרטע", "מנהרה", "אוטובוס", "קליטה חלשה", "מתנתק", "עוצר לבד", "stutter", "buffer", "cuts out", "weak signal", "tunnel", "disconnect"),
            targetKeywords = listOf("buffer", "יציבות", "קליטה חלשה", "wakelock", "התאוששות"),
            summaryHe = "למניעת קטיעות וניתוקים ברשת חלשה או בכיבוי מסך, אלה ההגדרות הכי חשובות:",
            summaryEn = "To fix audio stutters, buffering, or weak-signal dropouts, check these settings:",
            reasonHe = "מגדיל את המאגר ומתאושש אוטומטית מהפסקות קליטה",
            reasonEn = "Increases buffer stability and auto-recovers on reconnect"
        ),
        IntentRule(
            triggers = listOf("חלש מדי", "להגביר", "ווליום חזק", "שקט מדי", "עוצמה", "רמקול", "באס", "צליל שטוח", "אוזניות", "בלוטוס", "bluetooth", "quiet", "louder", "loudness", "boost", "flat", "bass", "headphones"),
            targetKeywords = listOf("מאיץ עוצמה", "אקולייזר", "התאמת סאונד", "שיפור מוזיקה", "autoeq", "reverb"),
            summaryHe = "לחיזוק עוצמת הקול ושיפור איכות הסאונד באוזניות או ברמקול:",
            summaryEn = "To boost volume cleanly and improve headphone or speaker sound quality:",
            reasonHe = "מגביר עוצמה או מכויל את הסאונד במיוחד להתקן השמע שלך",
            reasonEn = "Boosts clean gain or tailors mastering to your audio output"
        ),
        IntentRule(
            triggers = listOf("לילה", "חושך", "עיניים", "שחור", "לפני שינה", "להירדם", "שעון שולחן", "מיטה", "night", "dark", "amoled", "eyes", "bedtime", "sleep", "standby", "clock", "dim"),
            targetKeywords = listOf("amoled", "שעון שולחן", "wind down", "עמעום", "צלילי רקע"),
            summaryHe = "להאזנה נעימה בחושך ולפני שינה עם מסך שחור ועמעום עדין:",
            summaryEn = "For comfortable night listening, pure black AMOLED display, and bedside sleep tools:",
            reasonHe = "מפחית בוהק מסך, מפעיל שחור מוחלט או שעון לילה",
            reasonEn = "Reduces screen glare, enables AMOLED black or bedside clock"
        ),
        IntentRule(
            triggers = listOf("בלי לגעת", "לנער", "ניעור", "כפתור ווליום", "כפתורי ווליום", "להפוך טלפון", "פנים למטה", "כיס", "אימון", "כושר", "ריצה", "נהיגה", "רכב", "וויז", "waze", "shake", "volume key", "hands free", "pocket", "workout", "drive", "car"),
            targetKeywords = listOf("ניעור", "ווליום", "נהיגה", "אימון", "android auto", "waze"),
            summaryHe = "לשליטה נוחה בשירים בלי להסתכל על המסך — בנסיעה, אימון או כיס:",
            summaryEn = "For hands-free track controls while driving, working out, or in your pocket:",
            reasonHe = "מאפשר שליטה דרך ניעור, כפתורי ווליום או ממשק כפתורים גדולים",
            reasonEn = "Controls playback via shake, volume buttons, or large touch controls"
        ),
        IntentRule(
            triggers = listOf("מילים", "ליריקס", "תרגום", "עברית", "לא מסונכרן", "מאחר", "מקדים", "לא מוצא מילים", "lyrics", "translate", "sync", "offset", "delay", "subtitles"),
            targetKeywords = listOf("סנכרון מילים", "תרגום מילים", "עדיפות לספק מילות"),
            summaryHe = "לתיקון תזמון מילות השיר, החלפת ספק מילים או תרגום אוטומטי:",
            summaryEn = "To fix synced lyrics timing, switch lyric sources, or enable auto-translation:",
            reasonHe = "שולט בדיוק התזמון, בספקי המילים או בשפת התרגום",
            reasonEn = "Controls sync offset, lyrics providers, or automatic translation"
        ),
        IntentRule(
            triggers = listOf("סוללה", "איטי", "לאג", "כבד", "מכשיר חלש", "זיכרון", "אחסון", "מקום בטלפון", "חבילת גלישה", "אינטרנט", "נתונים", "battery", "slow", "lag", "ram", "storage", "data saver", "cellular"),
            targetKeywords = listOf("מכשיר חלש", "חיסכון בנתונים", "אחסון", "דיסק השמעה", "קליטה חלשה"),
            summaryHe = "להאצת האפליקציה, פינוי מקום באחסון וחיסכון בסוללה ובנתונים:",
            summaryEn = "To speed up performance, free storage space, and reduce battery or data usage:",
            reasonHe = "מצמצם שימוש ב-RAM, מנתב נתונים חכם או מנקה מטמון",
            reasonEn = "Reduces RAM/battery load, saves mobile data, or clears cache"
        ),
        IntentRule(
            triggers = listOf("אופליין", "בלי אינטרנט", "להוריד", "הורדה", "הורדות", "לא יורד", "מטען", "איכות הורדה", "offline", "download", "no internet", "stuck download"),
            targetKeywords = listOf("אופליין", "שיטת הורדת", "דיאגנוסטיקת הורדות", "איכות שמע והורדות"),
            summaryHe = "לניהול הורדות אופליין, שינוי מהירות/שיטת הורדה ובדיקת קבצים:",
            summaryEn = "To manage offline downloads, speed up download methods, or fix stuck files:",
            reasonHe = "מגדיר הורדות אופליין, ערוצים מקבילים או בדיקת תקינות",
            reasonEn = "Configures offline mode, parallel downloads, or file diagnostics"
        ),
        IntentRule(
            triggers = listOf("פרטיות", "היסטוריה", "לא לשמור", "בוטה", "גס", "קללות", "דילוג", "טעם", "המלצות", "מוסתר", "privacy", "history", "explicit", "private", "recommendations", "taste", "hidden", "snooze"),
            targetKeywords = listOf("פרטיות", "טעם אישי", "היסטוריה", "explicit"),
            summaryHe = "לשליטה בפרטיות, סינון תוכן בוטה וניקוי היסטוריה או המלצות:",
            summaryEn = "To control privacy, filter explicit songs, or fine-tune recommendations:",
            reasonHe = "מנהל סשן פרטי, שירים מוסתרים ולמידת טעם חכמה",
            reasonEn = "Manages Private Session, hidden tracks, and smart taste filtering"
        ),
        IntentRule(
            triggers = listOf("מפתח", "api", "גמיני", "gemini", "openai", "429", "מכסה", "קרדיט", "עטיפות ai", "מודל", "quota", "credits", "ai key"),
            targetKeywords = listOf("ספק ai", "צמצום קריאות", "שמירת מסך הבית", "עטיפות פלייליסטים מה-ai"),
            summaryHe = "להגדרת מפתח API, בחירת מודל AI וחיסכון בקרדיטים/מכסה:",
            summaryEn = "To configure your AI API key, choose models, and prevent quota/429 limits:",
            reasonHe = "מגדיר ספק/מודל AI או מצמצם קריאות למניעת שגיאות 429",
            reasonEn = "Configures AI provider/model or reduces API usage to prevent 429"
        ),
        IntentRule(
            triggers = listOf("פלייליסט", "גיבוי", "שחזור", "ייבוא", "נמחק", "עטיפה", "תמונה", "backup", "restore", "import", "deleted", "cover", "playlist"),
            targetKeywords = listOf("גיבוי ושחזור", "שחזור וייבוא", "סגנון תמונות פלייליסטים"),
            summaryHe = "לגיבוי מלא, ייבוא/שחזור פלייליסטים שנמחקו או עיצוב עטיפות:",
            summaryEn = "For full JSON backup/restore, playlist import/recovery, or cover styling:",
            reasonHe = "שומר, משחזר או מעצב את הפלייליסטים והנתונים שלך",
            reasonEn = "Backs up, imports, restores, or styles your playlists"
        ),
        IntentRule(
            triggers = listOf("חבר", "חברים", "צ'אט", "לשתף", "קישור", "jam", "יחד", "שם שלי", "chat", "friend", "share", "link", "together"),
            targetKeywords = listOf("jam", "קישורי שיתוף"),
            summaryHe = "להגדרות Jam חי, שם תצוגה בצ'אט ופתיחת קישורי שיתוף ישירות באפליקציה:",
            summaryEn = "For Live Jam, chat display name, and direct share-link handling:",
            reasonHe = "מגדיר שם תצוגה, סנכרון חדר חי או פתיחת קישורים באפליקציה",
            reasonEn = "Sets display name, live room sync, or direct link opening"
        ),
        IntentRule(
            triggers = listOf("עברית", "אנגלית", "שפה", "כפתור", "להסתיר", "להסיר", "מסך שיר", "לייק", "לב", "פס עליון", "חגים", "חנוכה", "language", "english", "hebrew", "hide", "button", "like", "interface", "ui", "holiday"),
            targetKeywords = listOf("שפת האפליקציה", "רשימת סימון למסך השיר", "עיצוב כפתור לייק", "פס שליטה עליון", "חגים יהודיים", "התאמת ממשק"),
            summaryHe = "להתאמת השפה, עיצוב הממשק והסתרה/הצגה של כפתורים וכרטיסים:",
            summaryEn = "To customize language, UI layout, like button style, and visible controls:",
            reasonHe = "מתאים אישית את מראה האפליקציה, השפה או הכפתורים הגלויים",
            reasonEn = "Customizes language, visual style, or visible player controls"
        ),
        IntentRule(
            triggers = listOf("עדכון", "גרסה", "באג", "בעיה", "תקלה", "מייל", "צור קשר", "פודקאסט", "מהירות", "לימודים", "פוקוס", "טיימר", "קצב", "bpm", "update", "version", "bug", "contact", "podcast", "speed", "focus", "study", "timer"),
            targetKeywords = listOf("עדכונים", "אודות", "דברו עם המפתח", "פודקאסט", "מהירות ניגון", "טיימר פוקוס", "יעד האזנה"),
            summaryHe = "הנה ההגדרות והכלים שהכי קרובים למה שחיפשת:",
            summaryEn = "Here are the tools and settings closest to your request:",
            reasonHe = "תואם ישירות לפעולה או לכלי שתיארת",
            reasonEn = "Directly matches the tool or action you described"
        )
    )

    private fun searchLocallyBySemanticIntent(
        query: String,
        catalog: List<AiSettingCatalogItem>,
        isEn: Boolean
    ): AiSettingsSearchOutcome {
        val norm = query.lowercase()
        val queryTokens = norm.split(Regex("[\\s,.;:!?()\\-_/\"']+")).filter { it.length >= 2 }

        // 1. Score semantic intent rules
        val matchedRule = semanticRules
            .map { rule ->
                val score = rule.triggers.count { trig -> norm.contains(trig.lowercase()) }
                rule to score
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first

        // 2. Score every catalog entry by both direct token hits AND semantic rule target keywords
        val scoredCatalog = catalog.map { item ->
            val hay = "${item.titleHe} ${item.titleEn} ${item.keywords}".lowercase()
            var score = 0
            queryTokens.forEach { tok ->
                if (hay.contains(tok)) score += 3
                else if (tok.length >= 4 && hay.contains(tok.drop(1))) score += 1
            }
            if (matchedRule != null) {
                matchedRule.targetKeywords.forEach { tk ->
                    if (hay.contains(tk.lowercase())) score += 5
                }
            }
            item to score
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(5)

        val finalMatches = scoredCatalog.map { (item, _) ->
            val reason = when {
                matchedRule != null -> if (isEn) matchedRule.reasonEn else matchedRule.reasonHe
                else -> if (isEn) "Matches your description" else "תואם לתיאור שכתבת"
            }
            AiSettingMatchItem(index = item.index, reason = reason)
        }

        val summary = when {
            finalMatches.isEmpty() -> if (isEn) {
                "No direct match found — try rephrasing or add an AI API key for deeper understanding."
            } else {
                "לא נמצאה התאמה ישירה — נסה לנסח אחרת או לחבר מפתח AI API להבנה עמוקה יותר."
            }
            matchedRule != null -> if (isEn) matchedRule.summaryEn else matchedRule.summaryHe
            else -> if (isEn) {
                "Found ${finalMatches.size} settings matching your description:"
            } else {
                "מצאתי ${finalMatches.size} הגדרות שמתאימות למה שכתבת:"
            }
        }

        return AiSettingsSearchOutcome(
            query = query,
            summary = summary,
            matches = finalMatches,
            poweredByCloudAi = false,
            providerLabel = if (isEn) "Smart Local Intent" else "מנוע הבנה מקומי"
        )
    }
}
