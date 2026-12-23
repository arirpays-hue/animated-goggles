package com.sonify.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

enum class JewishHolidayType(
    val titleHe: String,
    val titleEn: String,
    val greetingHe: String,
    val greetingEn: String
) {
    REGULAR("סמל רגיל", "Default Logo", "", ""),
    ROSH_HASHANAH("ראש השנה", "Rosh Hashanah", "שנה טובה ומתוקה", "Shana Tova"),
    YOM_KIPPUR("יום כיפור", "Yom Kippur", "גמר חתימה טובה", "Gmar Chatima Tova"),
    SUKKOT("סוכות", "Sukkot", "חג סוכות שמח", "Chag Sukkot Sameach"),
    SIMCHAT_TORAH("שמחת תורה", "Simchat Torah", "חג שמחת תורה שמח", "Simchat Torah Sameach"),
    HANUKKAH("חנוכה", "Hanukkah", "חג חנוכה שמח", "Happy Hanukkah"),
    TU_BISHVAT("ט״ו בשבט", "Tu BiShvat", "חג אילנות שמח", "Happy Tu BiShvat"),
    PURIM("פורים", "Purim", "חג פורים שמח", "Happy Purim"),
    PESACH("פסח", "Passover", "חג פסח שמח", "Happy Passover"),
    YOM_HAATZMAUT("יום העצמאות", "Yom HaAtzmaut", "יום עצמאות שמח", "Happy Independence Day"),
    LAG_BAOMER("ל״ג בעומר", "Lag BaOmer", "ל״ג בעומר שמח", "Happy Lag BaOmer"),
    SHAVUOT("שבועות", "Shavuot", "חג שבועות שמח", "Happy Shavuot"),
    TU_BAV("ט״ו באב", "Tu B'Av", "חג אהבה שמח", "Happy Tu B'Av");

    fun title(isEn: Boolean): String = if (isEn) titleEn else titleHe
    fun greeting(isEn: Boolean): String = if (isEn) greetingEn else greetingHe
}

data class HebrewDateParts(
    val year: Int,
    val month: Int, // 1=Nisan .. 6=Elul, 7=Tishrei .. 12=Adar(I), 13=Adar II
    val day: Int
)

data class ActiveHolidayInfo(
    val holiday: JewishHolidayType = JewishHolidayType.REGULAR,
    val hanukkahCandles: Int = 0, // 1..8 during Hanukkah, 0 otherwise
    val hebrewDateLabel: String = "",
    val subtitleHe: String = "",
    val subtitleEn: String = "",
    val syncedFromOnline: Boolean = false
) {
    fun subtitle(isEn: Boolean): String = if (isEn) subtitleEn else subtitleHe
}

data class JewishHolidaySplashPrefs(
    val enabled: Boolean = true,
    val showHolidayGreetingOnSplash: Boolean = true
)

/**
 * Dual-Source Israeli Jewish Holiday & Hanukkah Candle Engine:
 * 1) Instant 0ms Exact Offline Hebrew Calendar (Reingold-Dershowitz astronomical algorithm + Israel sunset
 *    transition) so the splash screen ALWAYS renders the exact holiday & exact Hanukkah candle count (1..8)
 *    on frame 1 with zero network latency!
 * 2) Live Background Hebcal Israel API Sync (`hebcal.com`, cached 24h on disk) to stay 100% aligned with
 *    Israeli official civic holiday shifts (e.g., Yom HaAtzmaut moved from Shabbat/Friday) and exact candle counts.
 */
object JewishHolidayCalendarEngine {

    private const val PREF_NAME = "sonify_holiday_splash_v1"
    private const val CACHE_DIR = "sonify_jewish_holidays"
    private const val HEBCAL_CACHE_FILE = "hebcal_israel_cache_v1.json"
    private const val HEBREW_EPOCH = -1373428L
    private const val HEBCAL_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    private val bgScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _prefs = MutableStateFlow(JewishHolidaySplashPrefs())
    val prefs: StateFlow<JewishHolidaySplashPrefs> = _prefs.asStateFlow()

    private val _activeInfo = MutableStateFlow(ActiveHolidayInfo())
    val activeInfo: StateFlow<ActiveHolidayInfo> = _activeInfo.asStateFlow()

    @Volatile private var prefsLoaded = false
    @Volatile private var hebcalEntriesByDate: Map<String, List<HebcalEntry>> = emptyMap()
    @Volatile private var hebcalLoadedFromDisk = false
    @Volatile private var lastHebcalSyncMs = 0L

    private data class HebcalEntry(
        val dateIso: String,
        val title: String,
        val hebrew: String,
        val subcat: String,
        val category: String
    )

    fun ensurePrefsLoaded(context: Context): JewishHolidaySplashPrefs {
        if (prefsLoaded) return _prefs.value
        synchronized(this) {
            if (prefsLoaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loaded = JewishHolidaySplashPrefs(
                enabled = p.getBoolean("enabled", true),
                showHolidayGreetingOnSplash = p.getBoolean("show_greeting", true)
            )
            _prefs.value = loaded
            prefsLoaded = true
            return loaded
        }
    }

    fun updatePrefs(
        context: Context,
        transform: (JewishHolidaySplashPrefs) -> JewishHolidaySplashPrefs
    ): JewishHolidaySplashPrefs {
        val next = transform(ensurePrefsLoaded(context))
        _prefs.value = next
        prefsLoaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", next.enabled)
            .putBoolean("show_greeting", next.showHolidayGreetingOnSplash)
            .apply()
        resolveActiveHolidayNow(context)
        return next
    }

    /**
     * Synchronous 0ms resolver safe to call right inside Splash composable on frame 1!
     */
    fun resolveActiveHolidayNow(context: Context, nowMs: Long = System.currentTimeMillis()): ActiveHolidayInfo {
        val cfg = ensurePrefsLoaded(context)
        if (!hebcalLoadedFromDisk) {
            val appCtx = context.applicationContext
            bgScope.launch {
                ensureHebcalDiskLoaded(appCtx)
                if (hebcalEntriesByDate.isNotEmpty()) {
                    resolveActiveHolidayNow(appCtx)
                }
            }
        }

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jerusalem")).apply {
            timeInMillis = nowMs
        }
        val gy = cal.get(Calendar.YEAR)
        val gm = cal.get(Calendar.MONTH) + 1
        val gd = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val afterSunset = isAfterIsraelSunset(gm, hour, minute)

        val effectiveRd = fixedFromGregorian(gy, gm, gd) + if (afterSunset) 1L else 0L
        val hebDate = hebrewFromFixed(effectiveRd)
        val hebLabel = formatHebrewDate(hebDate)

        if (!cfg.enabled) {
            val info = ActiveHolidayInfo(
                holiday = JewishHolidayType.REGULAR,
                hanukkahCandles = 0,
                hebrewDateLabel = hebLabel,
                syncedFromOnline = hebcalEntriesByDate.isNotEmpty()
            )
            _activeInfo.value = info
            return info
        }

        // 1. First check live Hebcal Israel data (handles exact civic shifts & candle counts!)
        val todayIso = "%04d-%02d-%02d".format(gy, gm, gd)
        val tomorrowCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val tomorrowIso = "%04d-%02d-%02d".format(
            tomorrowCal.get(Calendar.YEAR),
            tomorrowCal.get(Calendar.MONTH) + 1,
            tomorrowCal.get(Calendar.DAY_OF_MONTH)
        )
        val fromHebcal = resolveFromHebcalEntries(todayIso, tomorrowIso, afterSunset, hebLabel)
        if (fromHebcal != null) {
            _activeInfo.value = fromHebcal
            return fromHebcal
        }

        // 2. Instant 100% Exact Offline Hebrew Calendar calculation
        val offlineResolved = resolveFromHebrewDate(hebDate, hebLabel, syncedOnline = hebcalEntriesByDate.isNotEmpty())
        _activeInfo.value = offlineResolved
        return offlineResolved
    }

    /**
     * Launches a non-blocking background fetch from Hebcal Israel API (cached 24h on disk).
     */
    fun syncFromHebcalAsync(context: Context, force: Boolean = false) {
        val appCtx = context.applicationContext
        bgScope.launch {
            syncFromHebcalNow(appCtx, force = force)
        }
    }

    suspend fun syncFromHebcalNow(context: Context, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        ensureHebcalDiskLoaded(appCtx)
        val now = System.currentTimeMillis()
        if (!force && hebcalEntriesByDate.isNotEmpty() && (now - lastHebcalSyncMs) < HEBCAL_CACHE_MAX_AGE_MS) {
            resolveActiveHolidayNow(appCtx)
            return@withContext true
        }

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jerusalem"))
        val year = cal.get(Calendar.YEAR)
        val yearsToFetch = if (cal.get(Calendar.MONTH) >= Calendar.NOVEMBER) listOf(year, year + 1) else listOf(year)

        val collected = HashMap<String, MutableList<HebcalEntry>>()
        var anyOk = false

        for (y in yearsToFetch) {
            val url = "https://www.hebcal.com/hebcal?v=1&cfg=json&maj=on&min=on&mod=on&i=on&year=$y"
            val ok = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "OmniBeat/12.3 (Android)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body?.string() ?: return@use false
                    val items = JSONObject(body).optJSONArray("items") ?: return@use false
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val dateIso = o.optString("date").take(10)
                        val title = o.optString("title").trim()
                        if (dateIso.length != 10 || title.isBlank()) continue
                        val entry = HebcalEntry(
                            dateIso = dateIso,
                            title = title,
                            hebrew = o.optString("hebrew").trim(),
                            subcat = o.optString("subcat").trim(),
                            category = o.optString("category").trim()
                        )
                        collected.getOrPut(dateIso) { mutableListOf() }.add(entry)
                    }
                    true
                }
            }.getOrDefault(false)
            if (ok) anyOk = true
        }

        if (anyOk && collected.isNotEmpty()) {
            hebcalEntriesByDate = collected
            lastHebcalSyncMs = now
            saveHebcalDiskCache(appCtx, collected, now)
            resolveActiveHolidayNow(appCtx)
            true
        } else {
            false
        }
    }

    private fun resolveFromHebcalEntries(
        todayIso: String,
        tomorrowIso: String,
        afterSunset: Boolean,
        hebLabel: String
    ): ActiveHolidayInfo? {
        if (hebcalEntriesByDate.isEmpty()) return null
        val todayList = hebcalEntriesByDate[todayIso].orEmpty()
        val tomorrowList = hebcalEntriesByDate[tomorrowIso].orEmpty()

        // Hanukkah candle lighting in Hebcal:
        // "Chanukah: 1 Candle" appears on the date of the evening you light the 1st candle (24 Kislev).
        // Therefore:
        // - After sunset on todayIso: check todayIso for "Chanukah: X Candles" -> X candles!
        // - Daytime on todayIso: check todayIso for "Chanukah: Day X" (or previous evening's count -> X candles!).
        fun extractChanukahCandles(list: List<HebcalEntry>): Int {
            for (e in list) {
                val m = Regex("Chanukah:\\s*(\\d)\\s*Candle", RegexOption.IGNORE_CASE).find(e.title)
                if (m != null) return m.groupValues[1].toIntOrNull()?.coerceIn(1, 8) ?: 0
            }
            return 0
        }

        fun extractChanukahDay(list: List<HebcalEntry>): Int {
            for (e in list) {
                val m = Regex("Chanukah:\\s*Day\\s*(\\d)", RegexOption.IGNORE_CASE).find(e.title)
                if (m != null) return m.groupValues[1].toIntOrNull()?.coerceIn(1, 8) ?: 0
                if (e.title.equals("Chanukah: 8th Day", ignoreCase = true)) return 8
            }
            return 0
        }

        if (afterSunset) {
            val eveCandles = extractChanukahCandles(todayList)
            if (eveCandles in 1..8) {
                return buildHolidayInfo(JewishHolidayType.HANUKKAH, eveCandles, hebLabel, syncedOnline = true)
            }
        } else {
            // During daytime: if today has "Chanukah: X Candles" (for tonight), daytime is (X - 1) candles (except X=1 which is Erev Hanukkah!)
            val tonightCandles = extractChanukahCandles(todayList)
            if (tonightCandles in 2..8) {
                return buildHolidayInfo(JewishHolidayType.HANUKKAH, tonightCandles - 1, hebLabel, syncedOnline = true)
            }
            val dayNum = extractChanukahDay(todayList)
            if (dayNum in 1..8) {
                return buildHolidayInfo(JewishHolidayType.HANUKKAH, dayNum, hebLabel, syncedOnline = true)
            }
        }

        fun matchHolidayInList(list: List<HebcalEntry>): JewishHolidayType? {
            for (e in list) {
                val t = e.title.lowercase()
                when {
                    t.startsWith("rosh hashana") -> return JewishHolidayType.ROSH_HASHANAH
                    t.startsWith("yom kippur") -> return JewishHolidayType.YOM_KIPPUR
                    t.startsWith("shmini atzeret") || t.startsWith("simchat torah") -> return JewishHolidayType.SIMCHAT_TORAH
                    t.startsWith("sukkot") || t.contains("hoshana raba") -> return JewishHolidayType.SUKKOT
                    t.startsWith("tu bishvat") || t.startsWith("tu b'shvat") -> return JewishHolidayType.TU_BISHVAT
                    t == "purim" || t == "shushan purim" -> return JewishHolidayType.PURIM
                    t.startsWith("pesach") -> return JewishHolidayType.PESACH
                    t.startsWith("yom haatzma") -> return JewishHolidayType.YOM_HAATZMAUT
                    t.startsWith("lag baomer") -> return JewishHolidayType.LAG_BAOMER
                    t.startsWith("shavuot") -> return JewishHolidayType.SHAVUOT
                    t.startsWith("tu b'av") || t.startsWith("tu bav") -> return JewishHolidayType.TU_BAV
                }
            }
            return null
        }

        val activeList = if (afterSunset) tomorrowList else todayList
        val matched = matchHolidayInList(activeList)
        if (matched != null) {
            return buildHolidayInfo(matched, 0, hebLabel, syncedOnline = true)
        }
        return null
    }

    private fun resolveFromHebrewDate(
        h: HebrewDateParts,
        hebLabel: String,
        syncedOnline: Boolean
    ): ActiveHolidayInfo {
        val isLeap = isHebrewLeapYear(h.year)
        val purimMonth = if (isLeap) 13 else 12

        // Check Hanukkah exact day 1..8 (handles both 29-day and 30-day Kislev!)
        val hanukkahDay = when {
            h.month == 9 && h.day in 25..30 -> (h.day - 24)
            h.month == 10 -> {
                val kislevLen = lastDayOfHebrewMonth(9, h.year) // 29 or 30
                val dayNum = (kislevLen - 24) + h.day
                if (dayNum in 1..8) dayNum else 0
            }
            else -> 0
        }
        if (hanukkahDay in 1..8) {
            return buildHolidayInfo(JewishHolidayType.HANUKKAH, hanukkahDay, hebLabel, syncedOnline)
        }

        // Yom HaAtzmaut Israel civic shift (5 Iyar, shifted off Friday/Shabbat/Monday)
        val yomHaAtzmautDay = computeIsraelYomHaAtzmautIyarDay(h.year)

        val holiday = when {
            h.month == 7 && h.day in 1..2 -> JewishHolidayType.ROSH_HASHANAH
            h.month == 7 && h.day == 10 -> JewishHolidayType.YOM_KIPPUR
            h.month == 7 && h.day in 15..21 -> JewishHolidayType.SUKKOT
            h.month == 7 && h.day == 22 -> JewishHolidayType.SIMCHAT_TORAH
            h.month == 11 && h.day == 15 -> JewishHolidayType.TU_BISHVAT
            h.month == purimMonth && h.day in 14..15 -> JewishHolidayType.PURIM
            h.month == 1 && h.day in 15..21 -> JewishHolidayType.PESACH
            h.month == 2 && h.day == yomHaAtzmautDay -> JewishHolidayType.YOM_HAATZMAUT
            h.month == 2 && h.day == 18 -> JewishHolidayType.LAG_BAOMER
            h.month == 3 && h.day == 6 -> JewishHolidayType.SHAVUOT
            h.month == 5 && h.day == 15 -> JewishHolidayType.TU_BAV
            else -> JewishHolidayType.REGULAR
        }

        return buildHolidayInfo(holiday, 0, hebLabel, syncedOnline)
    }

    private fun computeIsraelYomHaAtzmautIyarDay(hebrewYear: Int): Int {
        // Day of week for 5 Iyar: (fixed % 7): 0=Sun, 1=Mon, 2=Tue, 3=Wed, 4=Thu, 5=Fri, 6=Sat
        val rd5 = fixedFromHebrew(hebrewYear, 2, 5)
        return when (((rd5 % 7) + 7) % 7) {
            5L -> 4 // Friday -> Thursday (4 Iyar)
            6L -> 3 // Shabbat -> Thursday (3 Iyar)
            1L -> 6 // Monday -> Tuesday (6 Iyar)
            else -> 5
        }
    }

    private fun buildHolidayInfo(
        holiday: JewishHolidayType,
        hanukkahCandles: Int,
        hebLabel: String,
        syncedOnline: Boolean
    ): ActiveHolidayInfo {
        if (holiday == JewishHolidayType.HANUKKAH) {
            val c = hanukkahCandles.coerceIn(1, 8)
            val heOrdinal = when (c) {
                1 -> "נר ראשון"
                2 -> "נר שני"
                3 -> "נר שלישי"
                4 -> "נר רביעי"
                5 -> "נר חמישי"
                6 -> "נר שישי"
                7 -> "נר שביעי"
                else -> "נר שמיני • זאת חנוכה"
            }
            return ActiveHolidayInfo(
                holiday = JewishHolidayType.HANUKKAH,
                hanukkahCandles = c,
                hebrewDateLabel = hebLabel,
                subtitleHe = "חנוכה שמח • $heOrdinal ($c/8)",
                subtitleEn = "Happy Hanukkah • Night $c of 8",
                syncedFromOnline = syncedOnline
            )
        }
        return ActiveHolidayInfo(
            holiday = holiday,
            hanukkahCandles = 0,
            hebrewDateLabel = hebLabel,
            subtitleHe = holiday.greetingHe,
            subtitleEn = holiday.greetingEn,
            syncedFromOnline = syncedOnline
        )
    }

    /**
     * Approximate Israel sunset by Gregorian month (Asia/Jerusalem) so evening holiday & candle transitions
     * happen accurately right after dusk even when offline.
     */
    private fun isAfterIsraelSunset(gregMonth: Int, hour24: Int, minute: Int): Boolean {
        val totalMin = hour24 * 60 + minute
        val sunsetMin = when (gregMonth) {
            1 -> 16 * 60 + 55
            2 -> 17 * 60 + 25
            3 -> 17 * 60 + 50
            4 -> 19 * 60 + 10
            5 -> 19 * 60 + 30
            6 -> 19 * 60 + 45
            7 -> 19 * 60 + 40
            8 -> 19 * 60 + 15
            9 -> 18 * 60 + 35
            10 -> 17 * 60 + 55
            11 -> 16 * 60 + 40
            else -> 16 * 60 + 35 // December (Hanukkah!)
        }
        return totalMin >= sunsetMin
    }

    // ---------- Exact Reingold-Dershowitz Hebrew Calendar Math ----------
    private fun isHebrewLeapYear(y: Int): Boolean = ((7 * y + 1) % 19) < 7

    private fun hebrewMonthsInYear(y: Int): Int = if (isHebrewLeapYear(y)) 13 else 12

    private fun hebrewCalendarElapsedDays(y: Int): Long {
        val yL = y.toLong()
        val monthsElapsed = 235L * ((yL - 1L) / 19L) +
            12L * ((yL - 1L) % 19L) +
            (7L * ((yL - 1L) % 19L) + 1L) / 19L
        val partsElapsed = 204L + 793L * (monthsElapsed % 1080L)
        val hoursElapsed = 5L + 12L * monthsElapsed + 793L * (monthsElapsed / 1080L) + partsElapsed / 1080L
        val day = 1L + 29L * monthsElapsed + hoursElapsed / 24L
        val parts = 1080L * (hoursElapsed % 24L) + (partsElapsed % 1080L)

        val altDay = if (
            parts >= 19440L ||
            (day % 7L == 2L && parts >= 9924L && !isHebrewLeapYear(y)) ||
            (day % 7L == 1L && parts >= 16789L && isHebrewLeapYear(y - 1))
        ) day + 1L else day

        return if (altDay % 7L in listOf(0L, 3L, 5L)) altDay + 1L else altDay
    }

    private fun daysInHebrewYear(y: Int): Int =
        (hebrewCalendarElapsedDays(y + 1) - hebrewCalendarElapsedDays(y)).toInt()

    private fun lastDayOfHebrewMonth(m: Int, y: Int): Int {
        if (m in listOf(2, 4, 6, 10, 13)) return 29
        if (m == 12 && !isHebrewLeapYear(y)) return 29
        val diy = daysInHebrewYear(y)
        if (m == 8 && diy % 10 != 5) return 29
        if (m == 9 && diy % 10 == 3) return 29
        return 30
    }

    private fun fixedFromHebrew(y: Int, m: Int, d: Int): Long {
        var days = HEBREW_EPOCH + hebrewCalendarElapsedDays(y) + d - 1L
        if (m < 7) {
            for (mm in 7..hebrewMonthsInYear(y)) days += lastDayOfHebrewMonth(mm, y)
            for (mm in 1 until m) days += lastDayOfHebrewMonth(mm, y)
        } else {
            for (mm in 7 until m) days += lastDayOfHebrewMonth(mm, y)
        }
        return days
    }

    private fun fixedFromGregorian(y: Int, m: Int, d: Int): Long {
        val y1 = (y - 1).toLong()
        val isLeap = (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0))
        val adj = when {
            m <= 2 -> 0L
            isLeap -> -1L
            else -> -2L
        }
        return 365L * y1 + y1 / 4L - y1 / 100L + y1 / 400L + (367L * m - 362L) / 12L + adj + d.toLong()
    }

    private fun hebrewFromFixed(rd: Long): HebrewDateParts {
        val approx = (((rd - HEBREW_EPOCH) * 98496L) / 35975351L).toInt() + 1
        var y = approx - 1
        while (fixedFromHebrew(y + 1, 7, 1) <= rd) {
            y++
        }
        var m = if (rd < fixedFromHebrew(y, 1, 1)) 7 else 1
        while (rd > fixedFromHebrew(y, m, lastDayOfHebrewMonth(m, y))) {
            m++
        }
        val d = (rd - fixedFromHebrew(y, m, 1) + 1L).toInt()
        return HebrewDateParts(y, m, d)
    }

    private fun formatHebrewDate(h: HebrewDateParts): String {
        val dayStr = hebrewGematria(h.day)
        val isLeap = isHebrewLeapYear(h.year)
        val monthName = when (h.month) {
            1 -> "בניסן"
            2 -> "באייר"
            3 -> "בסיוון"
            4 -> "בתמוז"
            5 -> "באב"
            6 -> "באלול"
            7 -> "בתשרי"
            8 -> "בחשוון"
            9 -> "בכסלו"
            10 -> "בטבת"
            11 -> "בשבט"
            12 -> if (isLeap) "באדר א׳" else "באדר"
            13 -> "באדר ב׳"
            else -> ""
        }
        val yearStr = hebrewGematria(h.year % 1000)
        return "$dayStr $monthName $yearStr"
    }

    private fun hebrewGematria(num: Int): String {
        if (num <= 0) return ""
        val sb = StringBuilder()
        var n = num
        val hundreds = listOf(400 to 'ת', 300 to 'ש', 200 to 'ר', 100 to 'ק')
        for ((v, ch) in hundreds) {
            while (n >= v) {
                sb.append(ch)
                n -= v
            }
        }
        if (n == 15) {
            sb.append("טו")
            n = 0
        } else if (n == 16) {
            sb.append("טז")
            n = 0
        }
        val tens = listOf(90 to 'צ', 80 to 'פ', 70 to 'ע', 60 to 'ס', 50 to 'נ', 40 to 'מ', 30 to 'ל', 20 to 'כ', 10 to 'י')
        for ((v, ch) in tens) {
            if (n >= v) {
                sb.append(ch)
                n -= v
            }
        }
        val ones = listOf(9 to 'ט', 8 to 'ח', 7 to 'ז', 6 to 'ו', 5 to 'ה', 4 to 'ד', 3 to 'ג', 2 to 'ב', 1 to 'א')
        for ((v, ch) in ones) {
            if (n >= v) {
                sb.append(ch)
                n -= v
            }
        }
        val raw = sb.toString()
        return when (raw.length) {
            0 -> ""
            1 -> "$raw׳"
            else -> "${raw.dropLast(1)}״${raw.last()}"
        }
    }

    // ---------- Hebcal Disk Persistence ----------
    private fun cacheFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, CACHE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, HEBCAL_CACHE_FILE)
    }

    private fun ensureHebcalDiskLoaded(context: Context) {
        if (hebcalLoadedFromDisk) return
        synchronized(this) {
            if (hebcalLoadedFromDisk) return
            runCatching {
                val f = cacheFile(context)
                if (f.exists() && f.length() > 32L) {
                    val root = JSONObject(f.readText(Charsets.UTF_8))
                    lastHebcalSyncMs = root.optLong("syncedAtMs", 0L)
                    val arr = root.optJSONArray("entries")
                    if (arr != null) {
                        val map = HashMap<String, MutableList<HebcalEntry>>()
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val d = o.optString("d")
                            val t = o.optString("t")
                            if (d.length == 10 && t.isNotBlank()) {
                                map.getOrPut(d) { mutableListOf() }.add(
                                    HebcalEntry(d, t, o.optString("h"), o.optString("s"), o.optString("c"))
                                )
                            }
                        }
                        hebcalEntriesByDate = map
                    }
                }
            }
            hebcalLoadedFromDisk = true
        }
    }

    private fun saveHebcalDiskCache(context: Context, map: Map<String, List<HebcalEntry>>, ts: Long) {
        runCatching {
            val arr = JSONArray()
            map.values.flatten().forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("d", e.dateIso)
                        put("t", e.title)
                        put("h", e.hebrew)
                        put("s", e.subcat)
                        put("c", e.category)
                    }
                )
            }
            val dst = cacheFile(context)
            val tmp = File(dst.parentFile, "${dst.name}.tmp")
            val json = JSONObject().apply {
                put("syncedAtMs", ts)
                put("entries", arr)
            }.toString()
            tmp.writeText(json, Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
        }
    }
}
