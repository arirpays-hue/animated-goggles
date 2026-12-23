package com.sonify.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Classifies every AI API call by necessity so Quota Saver Mode
 * ONLY spends API calls when there is truly no local/free alternative.
 */
enum class AiCallPriority {
    /** Background enhancements that already have strong local/free engines (home shelves, community ranking, auto EQ, clip title lookup). */
    BACKGROUND_OPTIONAL,
    /** Explicit user-triggered generation where local fallback exists if 429 cooldown is active (AI playlist, custom AI category). */
    USER_EXPLICIT_WITH_FALLBACK,
    /** Strictly user-triggered AI-only features (lyrics translation, API connection test, AI cover image generation). */
    STRICTLY_REQUIRED
}

enum class AiQuotaFeature {
    HOME_FEED,
    COMMUNITY_TASTE,
    AUTO_SOUND_EQ,
    OFFICIAL_CLIP_LOOKUP,
    EXPLICIT_PLAYLIST,
    EXPLICIT_CUSTOM_CATEGORY,
    EXPLICIT_LYRICS_TRANSLATE,
    EXPLICIT_COVER_IMAGE,
    API_TEST
}

data class AiQuotaSaverSettings(
    // ON by default: prevents unnecessary API calls & HTTP 429 errors
    val enabled: Boolean = true,
    val allowBackgroundFeedAi: Boolean = false,
    val allowAutoSoundAi: Boolean = false,
    val allowAutoClipAi: Boolean = false,
    val persistentDiskCacheEnabled: Boolean = true,
    val cooldownUntilMs: Long = 0L,
    val savedCallsCount: Int = 0
) {
    fun cooldownSecondsRemaining(nowMs: Long = System.currentTimeMillis()): Int =
        ((cooldownUntilMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
}

/**
 * Persistent AI API Quota Saver, Disk Response Cache & Automatic 429 Cooldown Shield.
 * Enabled by default so Sonify NEVER burns your API quota in the background.
 */
object AiQuotaSaverStore {
    private const val PREF_NAME = "sonify_ai_quota_saver_v1"
    private const val CACHE_PREF_NAME = "sonify_ai_response_cache_v1"

    private val _state = MutableStateFlow(AiQuotaSaverSettings())
    val state: StateFlow<AiQuotaSaverSettings> = _state.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): AiQuotaSaverSettings {
        if (loaded) return _state.value
        synchronized(this) {
            if (loaded) return _state.value
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val parsed = AiQuotaSaverSettings(
                enabled = prefs.getBoolean("quota_saver_enabled", true),
                allowBackgroundFeedAi = prefs.getBoolean("allow_bg_feed_ai", false),
                allowAutoSoundAi = prefs.getBoolean("allow_auto_sound_ai", false),
                allowAutoClipAi = prefs.getBoolean("allow_auto_clip_ai", false),
                persistentDiskCacheEnabled = prefs.getBoolean("disk_cache_enabled", true),
                cooldownUntilMs = prefs.getLong("cooldown_until_ms", 0L),
                savedCallsCount = prefs.getInt("saved_calls_count", 0)
            )
            _state.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (AiQuotaSaverSettings) -> AiQuotaSaverSettings): AiQuotaSaverSettings {
        synchronized(this) {
            val current = ensureLoaded(context)
            val updated = transform(current)
            _state.value = updated
            persist(context, updated)
            return updated
        }
    }

    /**
     * Master gate before any AI API request.
     * When Quota Saver is ON (default), background calls are skipped and redirected to instant local/free engines.
     */
    fun shouldCallAiApi(
        context: Context,
        priority: AiCallPriority,
        feature: AiQuotaFeature
    ): Boolean {
        val st = ensureLoaded(context)
        val now = System.currentTimeMillis()
        val inCooldown = st.cooldownUntilMs > now

        if (priority == AiCallPriority.STRICTLY_REQUIRED) {
            return true
        }

        if (inCooldown) {
            incrementSavedCount(context)
            return false
        }

        if (!st.enabled) {
            return true
        }

        val allowed = when (priority) {
            AiCallPriority.STRICTLY_REQUIRED -> true
            AiCallPriority.USER_EXPLICIT_WITH_FALLBACK -> true
            AiCallPriority.BACKGROUND_OPTIONAL -> when (feature) {
                AiQuotaFeature.HOME_FEED, AiQuotaFeature.COMMUNITY_TASTE -> st.allowBackgroundFeedAi
                AiQuotaFeature.AUTO_SOUND_EQ -> st.allowAutoSoundAi
                AiQuotaFeature.OFFICIAL_CLIP_LOOKUP -> st.allowAutoClipAi
                else -> false
            }
        }

        if (!allowed) {
            incrementSavedCount(context)
        }
        return allowed
    }

    /**
     * Call when an AI API returns HTTP 429 or quota-exceeded error.
     * Automatically protects the key for 65 seconds so background jobs stop hammering the server.
     */
    fun recordRateLimitErrorIfNeeded(context: Context, errorMsg: String?) {
        if (errorMsg.isNullOrBlank()) return
        val low = errorMsg.lowercase()
        if (low.contains("429") || low.contains("quota") || low.contains("rate") || low.contains("מכסת")) {
            val until = System.currentTimeMillis() + 65_000L
            update(context) { it.copy(cooldownUntilMs = until) }
        }
    }

    fun clearCooldown(context: Context) {
        update(context) { it.copy(cooldownUntilMs = 0L) }
    }

    fun readDiskCache(context: Context, rawKey: String, maxAgeHours: Long = 168L): String? {
        val st = ensureLoaded(context)
        if (!st.persistentDiskCacheEnabled) return null
        val key = hashKey(rawKey)
        val raw = context.applicationContext
            .getSharedPreferences(CACHE_PREF_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val ts = o.optLong("ts", 0L)
            val maxAgeMs = maxAgeHours * 3_600_000L
            if (System.currentTimeMillis() - ts > maxAgeMs) return@runCatching null
            o.optString("v").takeIf { it.isNotBlank() }?.also { incrementSavedCount(context) }
        }.getOrNull()
    }

    fun writeDiskCache(context: Context, rawKey: String, value: String) {
        if (value.isBlank()) return
        val st = ensureLoaded(context)
        if (!st.persistentDiskCacheEnabled) return
        val key = hashKey(rawKey)
        synchronized(this) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(CACHE_PREF_NAME, Context.MODE_PRIVATE)
                val ed = prefs.edit()
                val allEntries = prefs.all
                if (allEntries.size > 140) {
                    // True oldest-first eviction based on stored JSON timestamp
                    allEntries.entries
                        .map { (k, v) ->
                            val ts = runCatching { JSONObject(v?.toString() ?: "{}").optLong("ts", 0L) }.getOrDefault(0L)
                            k to ts
                        }
                        .sortedBy { it.second }
                        .take(35)
                        .forEach { (k, _) -> ed.remove(k) }
                }
                val payload = JSONObject().apply {
                    put("ts", System.currentTimeMillis())
                    put("v", value)
                }.toString()
                ed.putString(key, payload).apply()
            }
        }
    }

    fun clearDiskCache(context: Context) {
        synchronized(this) {
            runCatching {
                context.applicationContext.getSharedPreferences(CACHE_PREF_NAME, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
        }
    }

    private fun incrementSavedCount(context: Context) {
        synchronized(this) {
            val cur = ensureLoaded(context)
            val next = cur.copy(savedCallsCount = cur.savedCallsCount + 1)
            _state.value = next
            if (next.savedCallsCount % 3 == 0 || next.savedCallsCount <= 5) {
                persist(context, next)
            }
        }
    }

    private fun hashKey(raw: String): String =
        MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun persist(context: Context, s: AiQuotaSaverSettings) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("quota_saver_enabled", s.enabled)
            .putBoolean("allow_bg_feed_ai", s.allowBackgroundFeedAi)
            .putBoolean("allow_auto_sound_ai", s.allowAutoSoundAi)
            .putBoolean("allow_auto_clip_ai", s.allowAutoClipAi)
            .putBoolean("disk_cache_enabled", s.persistentDiskCacheEnabled)
            .putLong("cooldown_until_ms", s.cooldownUntilMs)
            .putInt("saved_calls_count", s.savedCallsCount)
            .apply()
    }
}

/**
 * Dedicated Settings Card for API Quota Saver Mode (ON by default) with live 429 countdown & granular controls.
 */
@Composable
fun AiQuotaSaverSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val quota by AiQuotaSaverStore.state.collectAsState()
    LaunchedEffect(Unit) { AiQuotaSaverStore.ensureLoaded(context) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showAdvancedRules by remember { mutableStateOf(false) }

    LaunchedEffect(quota.cooldownUntilMs) {
        nowMs = System.currentTimeMillis()
        while (quota.cooldownUntilMs > nowMs) {
            delay(1_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val cooldownLeft = quota.cooldownSecondsRemaining(nowMs)
    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (quota.enabled) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = if (quota.enabled) SpotifyGreen else SpotifySubtle,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = str.t("מצב צמצום קריאות API (מונע 429)", "API Quota Saver Mode (Prevents 429)"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            text = str.t(
                                "דלוק כברירת מחדל • לא קורא ל-API אלא כשאין חלופה מקומית",
                                "ON by default • Calls AI API only when strictly required"
                            ),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Switch(
                    checked = quota.enabled,
                    onCheckedChange = { v ->
                        AiQuotaSaverStore.update(context) { it.copy(enabled = v) }
                        vm.notifyStatus(
                            if (v) str.t("מצב חיסכון API הופעל — רק פעולות הכרחיות ישתמשו ב-API", "API Quota Saver ON")
                            else str.t("מצב חיסכון API כובה — קריאות רקע מאופשרות", "API Quota Saver OFF")
                        )
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Spacer(Modifier.height(10.dp))

            // Status summary pill with live 1s countdown when 429 shield is active
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (lg.isActive) {
                            Modifier.liquidGlassCard(
                                cornerRadius = 14.dp,
                                tintColor = if (cooldownLeft > 0) Color(0xFFFFB74D) else lgAccent(),
                                tintStrength = 0.22f
                            )
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (cooldownLeft > 0) Color(0xFF3E2715) else omniBeatGlassSafeColor(Color(0xFF172D23)))
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        if (cooldownLeft > 0) Icons.Rounded.HourglassTop else Icons.Rounded.CheckCircle,
                        null,
                        tint = if (cooldownLeft > 0) Color(0xFFFFB74D) else SpotifyGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (cooldownLeft > 0) {
                            str.t("הגנת 429 פעילה לעוד ${cooldownLeft} שניות", "429 Cooldown Shield active (${cooldownLeft}s)")
                        } else {
                            str.t(
                                "נחסכו עד כה ${quota.savedCallsCount} קריאות API • מטמון דיסק ${if (quota.persistentDiskCacheEnabled) "פעיל" else "כבוי"}",
                                "${quota.savedCallsCount} API calls saved • Disk cache ${if (quota.persistentDiskCacheEnabled) "ON" else "OFF"}"
                            )
                        },
                        color = if (cooldownLeft > 0) Color(0xFFFFCC80) else SpotifyGreen,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (cooldownLeft > 0) {
                    TextButton(
                        onClick = { AiQuotaSaverStore.clearCooldown(context) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(str.t("אפס", "Reset"), color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (quota.enabled) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = str.t(
                        "מה עדיין משתמש ב-API: תרגום מילים בלחיצה, יצירת פלייליסט AI, יצירת קטגוריית AI ועטיפות AI. פיד הבית, המלצות הקהילה, שיפור הסאונד ואיתור הקליפים עוברים למנועים המקומיים/חינמיים ללא בזבוז מכסה.",
                        "Still uses API when requested: Lyrics Translation, AI Playlist Builder, Custom AI Categories & AI Covers. Home feed, community picks, per-track EQ & clip lookup use fast zero-quota engines."
                    ),
                    color = SpotifySubtle,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAdvancedRules = !showAdvancedRules }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        str.t("חריגים מתקדמים ומטמון דיסק", "Advanced Exceptions & Disk Cache"),
                        color = SpotifyGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        if (showAdvancedRules) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showAdvancedRules) {
                    QuotaRuleSwitchRow(
                        title = str.t("מטמון תשובות AI בדיסק (חוסך קריאות חוזרות)", "Persistent AI Disk Cache"),
                        checked = quota.persistentDiskCacheEnabled,
                        onCheckedChange = { v -> AiQuotaSaverStore.update(context) { it.copy(persistentDiskCacheEnabled = v) } }
                    )
                    QuotaRuleSwitchRow(
                        title = str.t("אפשר AI לפיד הבית והמלצות קהילה ברקע", "Allow Background Home & Community AI"),
                        checked = quota.allowBackgroundFeedAi,
                        onCheckedChange = { v -> AiQuotaSaverStore.update(context) { it.copy(allowBackgroundFeedAi = v) } }
                    )
                    QuotaRuleSwitchRow(
                        title = str.t("אפשר AI בענן לאקולייזר אוטומטי לכל שיר", "Allow Cloud AI Per-Track Sound EQ"),
                        checked = quota.allowAutoSoundAi,
                        onCheckedChange = { v -> AiQuotaSaverStore.update(context) { it.copy(allowAutoSoundAi = v) } }
                    )
                    QuotaRuleSwitchRow(
                        title = str.t("אפשר AI לזיהוי קליפ רשמי ברקע", "Allow Background Official Clip AI"),
                        checked = quota.allowAutoClipAi,
                        onCheckedChange = { v -> AiQuotaSaverStore.update(context) { it.copy(allowAutoClipAi = v) } }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        AiQuotaSaverStore.clearDiskCache(context)
                        vm.notifyStatus(str.t("מטמון תשובות ה-AI נוקה", "AI disk cache cleared"))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyCard),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("נקה מטמון AI", "Clear AI Cache"), color = SpotifyWhite, fontSize = 11.5.sp)
                }
                if (quota.enabled) {
                    OutlinedButton(
                        onClick = {
                            AiQuotaSaverStore.update(context) {
                                it.copy(
                                    allowBackgroundFeedAi = false,
                                    allowAutoSoundAi = false,
                                    allowAutoClipAi = false,
                                    persistentDiskCacheEnabled = true
                                )
                            }
                            vm.notifyStatus(str.t("מצב חיסכון מקסימלי פעיל", "Max Quota Saver active"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Bolt, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("חיסכון מרבי", "Max Saver"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaRuleSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = SpotifyWhite, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
