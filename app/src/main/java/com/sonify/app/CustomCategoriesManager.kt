@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class CustomCategoryFilterPlan(
    val labelHe: String,
    val labelEn: String,
    val query: String
) {
    fun label(isEn: Boolean) = if (isEn) labelEn.ifBlank { labelHe } else labelHe.ifBlank { labelEn }
}

data class CustomCategoryShelfPlan(
    val titleHe: String,
    val titleEn: String,
    val query: String,
    val playlistsMode: Boolean = true
) {
    fun title(isEn: Boolean) = if (isEn) titleEn.ifBlank { titleHe } else titleHe.ifBlank { titleEn }
}

data class CustomCategorySpec(
    val id: String = "custom_${UUID.randomUUID().toString().take(8)}",
    val titleHe: String,
    val titleEn: String,
    val aiDescription: String,
    val primaryQuery: String,
    val colorHex: Long = 0xFF7B5EA7,
    val iconKey: String = "sparkles",
    val searchMode: SearchMode = SearchMode.SONGS,
    val subFilters: List<CustomCategoryFilterPlan> = emptyList(),
    val shelves: List<CustomCategoryShelfPlan> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun displayTitle(isEn: Boolean) = if (isEn) titleEn.ifBlank { titleHe } else titleHe.ifBlank { titleEn }

    fun toBrowseCategory(): BrowseCategory = BrowseCategory(
        title = titleHe.ifBlank { titleEn },
        titleEn = "CUSTOM_AI::$id",
        query = primaryQuery.ifBlank { titleHe },
        colorHex = colorHex,
        group = "קטגוריות מותאמות אישית (AI)",
        groupEn = "My Custom AI Categories",
        searchMode = searchMode
    )
}

/**
 * Persistent Storage for User-Created Custom AI Category Hubs.
 */
object CustomCategoriesStore {
    private const val PREF_NAME = "sonify_custom_ai_categories_v1"
    private const val KEY_JSON = "categories_json"
    const val CUSTOM_PREFIX = "CUSTOM_AI::"

    private val _categories = MutableStateFlow<List<CustomCategorySpec>>(emptyList())
    val categories: StateFlow<List<CustomCategorySpec>> = _categories.asStateFlow()

    @Volatile private var loaded = false

    fun isCustomCategory(cat: BrowseCategory): Boolean = cat.titleEn.startsWith(CUSTOM_PREFIX)

    fun extractCustomId(cat: BrowseCategory): String? =
        if (cat.titleEn.startsWith(CUSTOM_PREFIX)) cat.titleEn.removePrefix(CUSTOM_PREFIX) else null

    fun ensureLoaded(context: Context): List<CustomCategorySpec> {
        if (loaded) return _categories.value
        synchronized(this) {
            if (loaded) return _categories.value
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, "[]") ?: "[]"
            val parsed = decode(raw)
            _categories.value = parsed
            loaded = true
            return parsed
        }
    }

    fun findById(context: Context, id: String): CustomCategorySpec? =
        ensureLoaded(context).firstOrNull { it.id == id }

    fun upsert(context: Context, spec: CustomCategorySpec) {
        val current = ensureLoaded(context)
        val updated = listOf(spec) + current.filterNot { it.id == spec.id }
        _categories.value = updated
        persist(context, updated)
    }

    fun delete(context: Context, id: String) {
        val updated = ensureLoaded(context).filterNot { it.id == id }
        _categories.value = updated
        persist(context, updated)
    }

    private fun persist(context: Context, list: List<CustomCategorySpec>) {
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, encode(list))
            .apply()
    }

    private fun encode(list: List<CustomCategorySpec>): String {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("tHe", c.titleHe)
                put("tEn", c.titleEn)
                put("desc", c.aiDescription)
                put("pq", c.primaryQuery)
                put("col", c.colorHex)
                put("ico", c.iconKey)
                put("mode", c.searchMode.name)
                put("ts", c.createdAtMs)
                put("filters", JSONArray().apply {
                    c.subFilters.forEach { f ->
                        put(JSONObject().apply {
                            put("h", f.labelHe); put("e", f.labelEn); put("q", f.query)
                        })
                    }
                })
                put("shelves", JSONArray().apply {
                    c.shelves.forEach { s ->
                        put(JSONObject().apply {
                            put("h", s.titleHe); put("e", s.titleEn); put("q", s.query); put("pl", s.playlistsMode)
                        })
                    }
                })
            })
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<CustomCategorySpec> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { "custom_$i" }
                val mode = runCatching { SearchMode.valueOf(o.optString("mode", SearchMode.SONGS.name)) }
                    .getOrDefault(SearchMode.SONGS)
                val fArr = o.optJSONArray("filters")
                val filters = buildList {
                    if (fArr != null) {
                        for (j in 0 until fArr.length()) {
                            val f = fArr.optJSONObject(j) ?: continue
                            add(CustomCategoryFilterPlan(f.optString("h"), f.optString("e"), f.optString("q")))
                        }
                    }
                }
                val sArr = o.optJSONArray("shelves")
                val shelves = buildList {
                    if (sArr != null) {
                        for (j in 0 until sArr.length()) {
                            val s = sArr.optJSONObject(j) ?: continue
                            add(CustomCategoryShelfPlan(s.optString("h"), s.optString("e"), s.optString("q"), s.optBoolean("pl", true)))
                        }
                    }
                }
                add(
                    CustomCategorySpec(
                        id = id,
                        titleHe = o.optString("tHe"),
                        titleEn = o.optString("tEn"),
                        aiDescription = o.optString("desc"),
                        primaryQuery = o.optString("pq"),
                        colorHex = o.optLong("col", 0xFF7B5EA7),
                        iconKey = o.optString("ico", "sparkles"),
                        searchMode = mode,
                        subFilters = filters,
                        shelves = shelves,
                        createdAtMs = o.optLong("ts", System.currentTimeMillis())
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

/**
 * AI Category Blueprint Architect:
 * Takes the user's exact explanation of what the category should contain and generates
 * precise sub-filters, playlist shelf queries, and top-tracks queries via the configured AI API
 * (with an intelligent zero-API local fallback so it always succeeds).
 */
object CustomCategoryAiArchitect {

    suspend fun buildBlueprint(
        name: String,
        aiDescription: String,
        searchMode: SearchMode,
        colorHex: Long,
        iconKey: String,
        settings: AppSettings,
        aiClient: AiApiClient,
        existingId: String? = null,
        context: Context? = null
    ): CustomCategorySpec = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifBlank { "הקטגוריה שלי" }
        val cleanDesc = aiDescription.trim().ifBlank { cleanName }

        val allowAi = !settings.offlineMode &&
            aiClient.hasValidConfig(settings) &&
            (context == null || AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.USER_EXPLICIT_WITH_FALLBACK, AiQuotaFeature.EXPLICIT_CUSTOM_CATEGORY))

        val aiBuilt = if (allowAi) {
            runCatching {
                val modeText = when (searchMode) {
                    SearchMode.PODCASTS -> "Podcasts & spoken episodes"
                    SearchMode.AUDIOBOOKS -> "Audiobooks & narrated books"
                    else -> "Music songs & curated playlists"
                }
                val prompt = """
                    You are designing a dedicated Spotify-style Category Hub screen inside a music app.
                    Category Name: "$cleanName"
                    Content Type: $modeText
                    User's EXACT instructions on what this category should include:
                    "$cleanDesc"

                    Create a structured blueprint with:
                    1. primaryQuery: best YouTube Music search query matching the user's exact instructions.
                    2. subFilters: 4 distinct filter chips (labelHe, labelEn, query) covering sub-vibes/sub-topics mentioned by the user.
                    3. shelves: 3 distinct horizontal shelves (titleHe, titleEn, query, playlistsMode: true for first 2 shelves, false for the 3rd shelf of top tracks/episodes).

                    Return ONLY valid JSON:
                    {
                      "titleEn": "Short English title",
                      "primaryQuery": "...",
                      "subFilters": [
                        {"labelHe": "...", "labelEn": "...", "query": "..."}
                      ],
                      "shelves": [
                        {"titleHe": "...", "titleEn": "...", "query": "...", "playlistsMode": true}
                      ]
                    }
                """.trimIndent()

                val cacheKey = "ai_cat_${cleanName.lowercase()}_${cleanDesc.lowercase()}_${searchMode.name}"
                val cachedRaw = context?.let { AiQuotaSaverStore.readDiskCache(it, cacheKey, maxAgeHours = 336L) }
                val raw = if (!cachedRaw.isNullOrBlank()) {
                    cachedRaw
                } else {
                    val (resp, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 700)
                    if (context != null) AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
                    if (!resp.isNullOrBlank() && context != null) AiQuotaSaverStore.writeDiskCache(context, cacheKey, resp)
                    resp
                }
                if (raw.isNullOrBlank()) return@runCatching null
                val body = raw.substringAfter("{").substringBeforeLast("}")
                val j = JSONObject("{$body}")
                val titleEn = j.optString("titleEn", cleanName).ifBlank { cleanName }
                val primaryQ = j.optString("primaryQuery", "$cleanName $cleanDesc").trim()

                val filtersArr = j.optJSONArray("subFilters")
                val filters = buildList {
                    if (filtersArr != null) {
                        for (i in 0 until filtersArr.length().coerceAtMost(5)) {
                            val f = filtersArr.optJSONObject(i) ?: continue
                            val lh = f.optString("labelHe").trim()
                            val le = f.optString("labelEn", lh).trim()
                            val q = f.optString("query").trim()
                            if (lh.isNotBlank() && q.isNotBlank()) add(CustomCategoryFilterPlan(lh, le, q))
                        }
                    }
                }

                val shelvesArr = j.optJSONArray("shelves")
                val shelves = buildList {
                    if (shelvesArr != null) {
                        for (i in 0 until shelvesArr.length().coerceAtMost(4)) {
                            val s = shelvesArr.optJSONObject(i) ?: continue
                            val th = s.optString("titleHe").trim()
                            val te = s.optString("titleEn", th).trim()
                            val q = s.optString("query").trim()
                            val plMode = s.optBoolean("playlistsMode", i < 2)
                            if (th.isNotBlank() && q.isNotBlank()) add(CustomCategoryShelfPlan(th, te, q, plMode))
                        }
                    }
                }

                if (shelves.isEmpty()) return@runCatching null
                CustomCategorySpec(
                    id = existingId ?: "custom_${UUID.randomUUID().toString().take(8)}",
                    titleHe = cleanName,
                    titleEn = titleEn,
                    aiDescription = cleanDesc,
                    primaryQuery = primaryQ,
                    colorHex = colorHex,
                    iconKey = iconKey,
                    searchMode = searchMode,
                    subFilters = filters,
                    shelves = shelves
                )
            }.getOrNull()
        } else null

        aiBuilt ?: buildSmartLocalFallback(cleanName, cleanDesc, searchMode, colorHex, iconKey, existingId)
    }

    private fun buildSmartLocalFallback(
        name: String,
        desc: String,
        searchMode: SearchMode,
        colorHex: Long,
        iconKey: String,
        existingId: String?
    ): CustomCategorySpec {
        val keywords = desc.split(",", "•", "\n", " ו", " and ")
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(4)

        val suffix = when (searchMode) {
            SearchMode.PODCASTS -> "פודקאסט"
            SearchMode.AUDIOBOOKS -> "ספר שמע"
            else -> "playlist"
        }

        val filters = if (keywords.size >= 2) {
            keywords.map { kw -> CustomCategoryFilterPlan(kw.take(22), kw.take(22), "$name $kw $suffix") }
        } else {
            listOf(
                CustomCategoryFilterPlan("הכי פופולרי", "Most Popular", "$name $desc top hits"),
                CustomCategoryFilterPlan("חדש ומעודכן", "Fresh & New", "$name $desc 2026"),
                CustomCategoryFilterPlan("קלאסיקות", "Classics", "$name $desc classics best"),
                CustomCategoryFilterPlan("מיקס אישי", "Curated Mix", "$name $desc mix")
            )
        }

        val shelves = listOf(
            CustomCategoryShelfPlan("פלייליסטים נבחרים • $name", "Featured $name Playlists", "$name $desc $suffix", playlistsMode = true),
            CustomCategoryShelfPlan("עוד בסגנון שביקשת", "More Matching Your Brief", "${keywords.firstOrNull() ?: name} $desc $suffix", playlistsMode = true),
            CustomCategoryShelfPlan("מובילים להאזנה עכשיו", "Top Picks Right Now", "$name $desc", playlistsMode = false)
        )

        return CustomCategorySpec(
            id = existingId ?: "custom_${UUID.randomUUID().toString().take(8)}",
            titleHe = name,
            titleEn = name,
            aiDescription = desc,
            primaryQuery = "$name $desc".take(90),
            colorHex = colorHex,
            iconKey = iconKey,
            searchMode = searchMode,
            subFilters = filters,
            shelves = shelves
        )
    }
}

/**
 * Interactive Modal Sheet to Create or Edit a Custom AI Category Screen
 * with detailed instructions to the AI on exactly what the category should contain.
 */
@Composable
fun CreateCustomCategorySheet(
    state: UiState,
    vm: AppViewModel,
    editingSpec: CustomCategorySpec? = null,
    onCreatedAndOpen: (CustomCategorySpec) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    var titleInput by remember(editingSpec?.id) { mutableStateOf(editingSpec?.titleHe.orEmpty()) }
    var aiPromptInput by remember(editingSpec?.id) { mutableStateOf(editingSpec?.aiDescription.orEmpty()) }
    var selectedMode by remember(editingSpec?.id) { mutableStateOf(editingSpec?.searchMode ?: SearchMode.SONGS) }
    var selectedColor by remember(editingSpec?.id) { mutableLongStateOf(editingSpec?.colorHex ?: 0xFF8B3DFF) }
    var selectedIconKey by remember(editingSpec?.id) { mutableStateOf(editingSpec?.iconKey ?: "sparkles") }
    var isBuilding by remember { mutableStateOf(false) }

    val colorChoices = remember {
        listOf(
            0xFF8B3DFF, 0xFFE8115B, 0xFF1DB954, 0xFF0D73EC,
            0xFFFF6A3D, 0xFF007A5E, 0xFFE8B948, 0xFFAF2896,
            0xFF1E448A, 0xFF6BA600, 0xFFC26D19, 0xFF5E3F73
        )
    }

    val quickExamples = remember(isEn) {
        if (isEn) listOf(
            "Night Drive Synth" to "Dark synthwave, cyberpunk OSTs, kavinsky & Arcane vibes for late-night driving without loud pop",
            "Heavy Lifting Gym" to "Hard phonk, aggressive hip-hop, Eminem, Linkin Park and high-BPM rock for strength workouts",
            "Israeli Classics" to "Golden 90s and 2000s Israeli rock, acoustic ballads, Idan Raichel and Mashina"
        ) else listOf(
            "נסיעת לילה סייבר" to "סינת'ווייב אפל, פסקולי ארקיין וסייברפאנק, אלקטרוני רגוע לנסיעת לילה ללא פופ רועש",
            "אימון כוח עצים" to "פונק כבד, היפ-הופ אנרגטי, אמינם, אימג'ין דרגונס ורוק קצבי להרמת משקולות",
            "ישראלי איכותי לשבת" to "קלאסיקות רוק ישראלי, עידן רייכל, אביתר בנאי, ישי ריבו ובלדות אקוסטיות רגועות"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .imePadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (editingSpec != null) str.t("עריכת מסך קטגוריה (AI)", "Edit Custom AI Category")
                    else str.t("יצירת מסך קטגוריה חדש עם AI", "Create Custom AI Category Hub"),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = str.t(
                    "תאר ל-AI בדיוק מה הקטגוריה צריכה לכלול — האפליקציה תבנה עבורה מסך ייעודי עם סינונים, מדפי פלייליסטים ושירים מדויקים.",
                    "Explain to the AI exactly what this category should include — OmniBeat will build a dedicated hub with filters, shelves & tracks."
                ),
                color = SpotifySubtle,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(12.dp))

            // Live Designed Card Preview
            val previewCat = BrowseCategory(
                title = titleInput.ifBlank { str.t("שם הקטגוריה שלך", "Your Category Name") },
                titleEn = "CUSTOM_AI::preview",
                query = aiPromptInput,
                colorHex = selectedColor,
                group = "מותאם אישית",
                groupEn = "Custom",
                searchMode = selectedMode
            )
            DesignedCategoryCard(
                category = previewCat,
                isEn = isEn,
                onClick = {},
                customIconKey = selectedIconKey,
                isCustomAiCategory = true,
                modifier = Modifier.fillMaxWidth(0.65f).align(Alignment.CenterHorizontally)
            )

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                label = { Text(str.t("שם הקטגוריה", "Category Name")) },
                placeholder = { Text(str.t("למשל: דרייב סייברפאנק, אימון בוקר, פודקאסטים למדע...", "e.g. Cyberpunk Drive, Morning Gym...")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = aiPromptInput,
                onValueChange = { aiPromptInput = it },
                label = { Text(str.t("הסבר ל-AI בדיוק מה תכלול הקטגוריה", "Explain to the AI exactly what to include")) },
                placeholder = {
                    Text(
                        str.t(
                            "פרט אמנים, אווירה, שפה, קצב, ז'אנרים ומה לא לכלול...",
                            "Specify artists, mood, language, tempo, genres & what to avoid..."
                        ),
                        fontSize = 12.sp
                    )
                },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            Text(str.t("רעיונות מהירים למילוי:", "Quick templates:"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(quickExamples) { (exTitle, exDesc) ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            titleInput = exTitle
                            aiPromptInput = exDesc
                        },
                        label = { Text(exTitle, fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("סוג תוכן בקטגוריה:", "Content type:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val modes = listOf(
                    SearchMode.SONGS to str.t("מוזיקה", "Music"),
                    SearchMode.PODCASTS to str.t("פודקאסטים", "Podcasts"),
                    SearchMode.AUDIOBOOKS to str.t("ספרי אודיו", "Audiobooks")
                )
                modes.forEach { (m, lbl) ->
                    FilterChip(
                        selected = selectedMode == m,
                        onClick = { selectedMode = m },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("צבע עיצוב הכרטיס והמסך:", "Card & Screen Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(colorChoices) { hex ->
                    val sel = selectedColor == hex
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .then(if (sel) Modifier.border(2.5.dp, SpotifyWhite, CircleShape) else Modifier)
                            .clickable { selectedColor = hex }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("סמל הקטגוריה:", "Category Emblem:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CategoryDesignRegistry.customIconChoices) { (key, vec) ->
                    val sel = selectedIconKey == key
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (sel) SpotifyGreen else SpotifyCard)
                            .clickable { selectedIconKey = key },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(vec, key, tint = if (sel) lgOnAccent() else SpotifyWhite, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    if (isBuilding || titleInput.isBlank()) return@Button
                    isBuilding = true
                    scope.launch {
                        val spec = CustomCategoryAiArchitect.buildBlueprint(
                            name = titleInput,
                            aiDescription = aiPromptInput,
                            searchMode = selectedMode,
                            colorHex = selectedColor,
                            iconKey = selectedIconKey,
                            settings = state.settings,
                            aiClient = vm.repo.aiClient,
                            existingId = editingSpec?.id,
                            context = context
                        )
                        CustomCategoriesStore.upsert(context, spec)
                        isBuilding = false
                        vm.notifyStatus(str.t("מסך הקטגוריה \"${spec.titleHe}\" נוצר!", "Custom category \"${spec.displayTitle(isEn)}\" ready!"))
                        onCreatedAndOpen(spec)
                    }
                },
                enabled = !isBuilding && titleInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                if (isBuilding) {
                    CircularProgressIndicator(color = lgOnAccent(), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("ה-AI בונה את מדפי הקטגוריה...", "AI is designing your category hub..."), fontWeight = FontWeight.ExtraBold)
                } else {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (editingSpec != null) str.t("עדכן מסך קטגוריה עם AI", "Update Category Hub with AI")
                        else str.t("צור ופתח מסך קטגוריה", "Create & Open Category Hub"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

/**
 * Dedicated Live Hub Screen for any User-Created Custom AI Category.
 */
@Composable
fun CustomAiCategoryHubScreen(
    customId: String,
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    val allCustom by CustomCategoriesStore.categories.collectAsState()
    LaunchedEffect(Unit) { CustomCategoriesStore.ensureLoaded(context) }

    val spec = remember(allCustom, customId) {
        allCustom.firstOrNull { it.id == customId } ?: CustomCategoriesStore.findById(context, customId)
    }

    if (spec == null) {
        Box(Modifier.fillMaxSize().background(SpotifyBlack), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(str.t("הקטגוריה לא נמצאה", "Category not found"), color = SpotifySubtle)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { vm.closeCategoryHub() }) { Text(str.back, color = SpotifyWhite) }
            }
        }
        return
    }

    var selectedFilterIdx by remember(spec.id) { mutableIntStateOf(-1) }
    var loadedShelves by remember(spec.id) { mutableStateOf<List<CategoryHubShelfData>>(emptyList()) }
    var topTracks by remember(spec.id) { mutableStateOf<List<Track>>(emptyList()) }
    var isLoading by remember(spec.id) { mutableStateOf(true) }
    var showEditSheet by remember { mutableStateOf(false) }

    fun loadContent(filterIndex: Int) {
        if (state.settings.offlineMode) {
            isLoading = false
            return
        }
        isLoading = true
        scope.launch {
            val isPod = spec.searchMode == SearchMode.PODCASTS
            val isBook = spec.searchMode == SearchMode.AUDIOBOOKS
            val activeFilter = spec.subFilters.getOrNull(filterIndex)

            val plans = if (activeFilter != null) {
                listOf(
                    CustomCategoryShelfPlan(activeFilter.labelHe, activeFilter.labelEn, "${activeFilter.query} playlist", playlistsMode = true),
                    CustomCategoryShelfPlan("מובילים • ${activeFilter.labelHe}", "Top • ${activeFilter.labelEn}", activeFilter.query, playlistsMode = false)
                )
            } else {
                spec.shelves.ifEmpty {
                    listOf(
                        CustomCategoryShelfPlan(spec.titleHe, spec.titleEn, "${spec.primaryQuery} playlist", true),
                        CustomCategoryShelfPlan("שירים מובילים", "Top Tracks", spec.primaryQuery, false)
                    )
                }
            }

            val shelfResults = coroutineScope {
                plans.mapIndexed { idx, plan ->
                    async {
                        if (plan.playlistsMode) {
                            val pls = runCatching { vm.repo.searchPlaylists(plan.query).take(12) }.getOrDefault(emptyList())
                            CategoryHubShelfData(
                                id = "cai_${spec.id}_${filterIndex}_$idx",
                                title = plan.title(isEn),
                                remotePlaylists = pls
                            ) to emptyList<Track>()
                        } else {
                            val trks = runCatching {
                                vm.repo.searchTracks(plan.query, state.settings, podcastsOnly = isPod, audiobooksOnly = isBook, maxResults = 22)
                            }.getOrDefault(emptyList())
                            null to trks
                        }
                    }
                }.awaitAll()
            }

            loadedShelves = shelfResults.mapNotNull { it.first }.filter { it.remotePlaylists.isNotEmpty() }
            val mergedTracks = shelfResults.flatMap { it.second }.distinctBy { it.id }
            topTracks = if (mergedTracks.isNotEmpty()) mergedTracks else {
                runCatching {
                    vm.repo.searchTracks(activeFilter?.query ?: spec.primaryQuery, state.settings, podcastsOnly = isPod, audiobooksOnly = isBook, maxResults = 20)
                }.getOrDefault(emptyList())
            }
            isLoading = false
        }
    }

    LaunchedEffect(spec.id, spec.createdAtMs, selectedFilterIdx, state.settings.offlineMode) {
        loadContent(selectedFilterIdx)
    }

    val lg = LocalLiquidGlass.current
    val accent = Color(0xFF000000L or (spec.colorHex and 0x00FFFFFFL))
    val iconVec = CategoryDesignRegistry.iconForKey(spec.iconKey)

    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = accent)
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 170.dp)
    ) {
        // 1. Custom Gradient Hero Header with AI Brief & Edit Action
        item(key = "cai_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to accent.copy(alpha = 0.92f),
                            0.65f to accent.copy(alpha = 0.30f),
                            1f to if (lg.isActive) Color.Transparent else SpotifyBlack
                        )
                    )
                    .statusBarsPadding()
                    .padding(bottom = 14.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { vm.closeCategoryHub() },
                            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.38f))
                        ) {
                            Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { showEditSheet = true },
                                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.38f))
                            ) {
                                Icon(Icons.Rounded.Edit, "Edit", tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = { loadContent(selectedFilterIdx) },
                                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.38f))
                            ) {
                                Icon(Icons.Rounded.Refresh, "Refresh", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${spec.displayTitle(isEn)} • OmniBeat AI Category\n${spec.aiDescription}")
                                    }, str.t("שתף", "Share")))
                                },
                                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.38f))
                            ) {
                                Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(iconVec, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = str.t("קטגוריה מותאמת אישית • AI", "Custom AI Category Hub"),
                                color = SpotifyGreen,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(spec.displayTitle(isEn), color = SpotifyWhite, fontSize = 30.sp, fontWeight = FontWeight.Black)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = spec.aiDescription,
                            color = SpotifyWhite.copy(alpha = 0.84f),
                            fontSize = 12.5.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 2. AI-Generated Sub-Filter Chips
        if (spec.subFilters.isNotEmpty()) {
            item(key = "cai_filters") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "cai_f_all") {
                        val sel = selectedFilterIdx < 0
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                )
                                .clickable { selectedFilterIdx = -1 }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(str.t("הכל", "All"), color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    itemsIndexed(spec.subFilters) { idx, f ->
                        val sel = selectedFilterIdx == idx
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                )
                                .clickable { selectedFilterIdx = idx }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(f.label(isEn), color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (isLoading && loadedShelves.isEmpty() && topTracks.isEmpty()) {
            item(key = "cai_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                }
            }
        }

        // 3. Horizontal Curated Playlist Shelves
        items(loadedShelves, key = { it.id }) { shelf ->
            Spacer(Modifier.height(18.dp))
            Text(shelf.title, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(shelf.remotePlaylists, key = { "cairp_${shelf.id}_${it.id}" }) { rp ->
                    Column(
                        modifier = Modifier.width(152.dp).spotifyPressClickable { vm.openRemotePlaylist(rp) }
                    ) {
                        ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(152.dp), targetSizePx = 240)
                        Spacer(Modifier.height(7.dp))
                        Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 4. Top Tracks / Episodes + Play All / Save as Playlist
        if (topTracks.isNotEmpty()) {
            item(key = "cai_tracks_hdr") {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(str.t("נבחר במיוחד לקטגוריה", "Curated For This Category"), color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    TextButton(onClick = { vm.playTrack(topTracks.first(), topTracks) }) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                        Text(str.t("הפעל הכל", "Play All"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            items(topTracks, key = { "cait_${it.id}" }) { trk ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = trk,
                        isOffline = trk.id in state.offlineTrackIds,
                        isDownloading = trk.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[trk.id],
                        isPlayingCurrent = state.currentTrack?.id == trk.id,
                        isAudioPlaying = state.isPlaying,
                        onClick = { vm.playTrack(trk, topTracks) },
                        onDownloadClick = { vm.downloadOffline(trk) },
                        onMoreClick = { vm.openTrackOptions(trk) }
                    )
                }
            }
        }
    }
    }

    if (showEditSheet) {
        CreateCustomCategorySheet(
            state = state,
            vm = vm,
            editingSpec = spec,
            onCreatedAndOpen = { showEditSheet = false },
            onDismiss = { showEditSheet = false }
        )
    }
}
