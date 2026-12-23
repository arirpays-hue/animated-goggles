package com.sonify.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

enum class DidYouMeanReason(val badgeHe: String, val badgeEn: String) {
    KEYBOARD_LAYOUT("תיקון מקלדת", "Keyboard fix"),
    TYPO_FUZZY("תיקון כתיב", "Typo fix"),
    SYNONYM("מונח דומה", "Similar term"),
    TRANSLITERATION("עברית/אנגלית", "Cross-script");

    fun label(isEn: Boolean): String = if (isEn) badgeEn else badgeHe
}

data class DidYouMeanSuggestion(
    val query: String,
    val displayLabel: String,
    val reason: DidYouMeanReason
)

data class SmartOfflineSearchOutcome<T>(
    val results: List<T>,
    val didYouMean: List<DidYouMeanSuggestion>,
    val keyboardFixedQuery: String? = null,
    val usedFuzzyOrSynonymFallback: Boolean = false
)

/**
 * Unified Offline Smart Search Engine:
 * Powers Settings Search, Offline Music/Artist Search, Library Search & In-Playlist Search
 * with 2,000+ Hebrew/English synonyms, keyboard-layout auto-fix, phonetic normalization & fuzzy typo tolerance.
 */
object OfflineSmartSearchEngine {

    /**
     * Generic smart offline search over any corpus (Settings entries, Tracks, Playlists, Artists).
     * Automatically ranks:
     * 1. Exact / direct substring matches
     * 2. Wrong keyboard layout recovery (e.g. "tuekhhzr" -> "אקולייזר", "נשדד" -> "bass")
     * 3. Bilingual synonym cluster expansion (Hebrew <-> English <-> slang)
     * 4. Hebrew phonetic & Damerau-Levenshtein typo tolerance
     * And always computes crisp "האם התכוונת ל..." suggestions when direct hits are sparse or missing!
     */
    fun <T> searchSmart(
        rawQuery: String,
        items: List<T>,
        isEn: Boolean,
        primaryText: (T) -> String,
        searchableText: (T) -> String,
        suggestionPoolExtras: List<String> = emptyList()
    ): SmartOfflineSearchOutcome<T> {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) {
            return SmartOfflineSearchOutcome(items, emptyList())
        }

        val normQ = OfflineSmartSearchLexicon.normalizeText(trimmed)
        val qTokens = OfflineSmartSearchLexicon.tokenize(normQ)
        val qPhoneticTokens = qTokens.map { OfflineSmartSearchLexicon.hebrewPhoneticKey(OfflineSmartSearchLexicon.stripHebrewPrefix(it)) }
            .filter { it.length >= 2 }

        val flippedLayout = OfflineSmartSearchLexicon.convertWrongKeyboardLayout(trimmed)
        val normFlipped = flippedLayout?.let { OfflineSmartSearchLexicon.normalizeText(it) }

        val expandedTerms = OfflineSmartSearchLexicon.expandQueryTerms(normQ)
        val flippedExpanded = if (!normFlipped.isNullOrBlank()) OfflineSmartSearchLexicon.expandQueryTerms(normFlipped) else emptySet()

        var directCount = 0
        val scored = mutableListOf<Pair<T, Int>>()

        for (item in items) {
            val titleNorm = OfflineSmartSearchLexicon.normalizeText(primaryText(item))
            val fullNorm = OfflineSmartSearchLexicon.normalizeText(searchableText(item))
            val fullTokens = OfflineSmartSearchLexicon.tokenize(fullNorm)

            var score = 0
            var isDirect = false

            // 1. Direct exact / substring match
            when {
                titleNorm == normQ -> { score += 220; isDirect = true }
                titleNorm.startsWith(normQ) -> { score += 170; isDirect = true }
                titleNorm.contains(normQ) -> { score += 140; isDirect = true }
                fullNorm.contains(normQ) -> { score += 110; isDirect = true }
            }

            // 2. All query tokens match directly or via Hebrew prefix stripping
            if (qTokens.isNotEmpty()) {
                var tokenDirectHits = 0
                for (qt in qTokens) {
                    val stripped = OfflineSmartSearchLexicon.stripHebrewPrefix(qt)
                    if (fullNorm.contains(qt) || (stripped.length >= 2 && fullNorm.contains(stripped))) {
                        tokenDirectHits++
                    }
                }
                if (tokenDirectHits == qTokens.size) {
                    score += if (qTokens.size >= 2) 95 else 75
                    isDirect = true
                } else if (tokenDirectHits > 0) {
                    score += tokenDirectHits * 28
                }
            }

            // 3. Keyboard layout auto-recovery (e.g. "tuekhhzr" -> "אקולייזר")
            if (!normFlipped.isNullOrBlank() && normFlipped.length >= 2) {
                if (titleNorm.contains(normFlipped) || fullNorm.contains(normFlipped)) {
                    score += 125
                }
            }

            // 4. Bilingual Synonym & Transliteration Expansion (only meaningful tokens >= 2 chars)
            if (score < 120) {
                var synHits = 0
                for (syn in expandedTerms) {
                    if (syn.length < 2 || syn == normQ) continue
                    if (fullTokens.any { it == syn || (syn.length >= 4 && it.startsWith(syn)) } ||
                        (syn.contains(" ") && fullNorm.contains(syn))
                    ) {
                        synHits++
                        if (synHits >= 4) break
                    }
                }
                if (synHits > 0) {
                    score += 55 + (synHits * 14).coerceAtMost(45)
                }
            }

            if (score < 80 && flippedExpanded.isNotEmpty()) {
                var flipSynHits = 0
                for (syn in flippedExpanded) {
                    if (syn.length < 3) continue
                    if (fullTokens.any { it == syn } || (syn.contains(" ") && fullNorm.contains(syn))) {
                        flipSynHits++
                        if (flipSynHits >= 3) break
                    }
                }
                if (flipSynHits > 0) {
                    score += 50 + flipSynHits * 15
                }
            }

            // 5. Hebrew Phonetic & Damerau-Levenshtein Typo Tolerance
            if (score < 70 && normQ.length >= 3) {
                var bestFuzzy = 0
                for (ft in fullTokens) {
                    if (ft.length < 3) continue
                    val ftStrip = OfflineSmartSearchLexicon.stripHebrewPrefix(ft)
                    val ftPhon = OfflineSmartSearchLexicon.hebrewPhoneticKey(ftStrip)
                    if (qPhoneticTokens.any { qp -> qp == ftPhon && qp.length >= 3 }) {
                        bestFuzzy = maxOf(bestFuzzy, 66)
                        continue
                    }
                    for (qt in qTokens) {
                        if (qt.length < 3) continue
                        val maxDist = if (qt.length >= 6) 2 else 1
                        if (abs(ft.length - qt.length) <= maxDist) {
                            val dist = OfflineSmartSearchLexicon.damerauLevenshtein(qt, ft)
                            if (dist <= maxDist) {
                                val pts = if (dist == 1) 62 else 46
                                bestFuzzy = maxOf(bestFuzzy, pts)
                            }
                        }
                    }
                }
                score += bestFuzzy
            }

            if (score >= 42) {
                if (isDirect) directCount++
                scored.add(item to score)
            }
        }

        val rankedResults = scored.sortedByDescending { it.second }.map { it.first }
        val didYouMean = buildDidYouMeanSuggestions(
            rawQuery = trimmed,
            normQ = normQ,
            flippedLayout = flippedLayout,
            items = items,
            primaryText = primaryText,
            suggestionPoolExtras = suggestionPoolExtras,
            isEn = isEn
        )

        val validFlippedBanner = if (!flippedLayout.isNullOrBlank() &&
            didYouMean.any { it.reason == DidYouMeanReason.KEYBOARD_LAYOUT }
        ) {
            didYouMean.first { it.reason == DidYouMeanReason.KEYBOARD_LAYOUT }.query
        } else null

        return SmartOfflineSearchOutcome(
            results = rankedResults,
            didYouMean = didYouMean,
            keyboardFixedQuery = validFlippedBanner,
            usedFuzzyOrSynonymFallback = directCount == 0 && rankedResults.isNotEmpty()
        )
    }

    private fun <T> buildDidYouMeanSuggestions(
        rawQuery: String,
        normQ: String,
        flippedLayout: String?,
        items: List<T>,
        primaryText: (T) -> String,
        suggestionPoolExtras: List<String>,
        isEn: Boolean
    ): List<DidYouMeanSuggestion> {
        val out = mutableListOf<DidYouMeanSuggestion>()
        val seenKeys = HashSet<String>()
        seenKeys.add(normQ)

        fun addSug(query: String, label: String, reason: DidYouMeanReason) {
            val clean = query.trim()
            val key = OfflineSmartSearchLexicon.normalizeText(clean)
            if (clean.length < 2 || !seenKeys.add(key)) return
            out.add(DidYouMeanSuggestion(clean, label.ifBlank { clean }, reason))
        }

        // 1. Wrong keyboard layout check (e.g. "tuekhhzr" -> "אקולייזר")
        if (!flippedLayout.isNullOrBlank()) {
            val normFlip = OfflineSmartSearchLexicon.normalizeText(flippedLayout)
            val flipClusters = OfflineSmartSearchLexicon.findMatchingClusters(normFlip)
            if (flipClusters.isNotEmpty()) {
                val c = flipClusters.first()
                val canonical = if (isEn) c.canonicalEn else c.canonicalHe
                addSug(canonical, canonical, DidYouMeanReason.KEYBOARD_LAYOUT)
            } else {
                // Check if flipped text directly matches any item in the user's offline library/settings
                val directFlipHit = items.firstOrNull {
                    OfflineSmartSearchLexicon.normalizeText(primaryText(it)).contains(normFlip)
                }
                if (directFlipHit != null) {
                    val label = primaryText(directFlipHit).take(32)
                    addSug(flippedLayout, label, DidYouMeanReason.KEYBOARD_LAYOUT)
                }
            }
        }

        // 2. Semantic Cluster Canonical & Cross-Script Suggestions
        val matchedClusters = OfflineSmartSearchLexicon.findMatchingClusters(normQ)
        for (c in matchedClusters.take(4)) {
            val primaryLabel = if (isEn) c.canonicalEn else c.canonicalHe
            val secondaryLabel = if (isEn) c.canonicalHe else c.canonicalEn
            val queryHasHeb = rawQuery.any { it in '\u0590'..'\u05FF' }
            val reason = if (queryHasHeb && primaryLabel.none { it in '\u0590'..'\u05FF' }) {
                DidYouMeanReason.TRANSLITERATION
            } else DidYouMeanReason.SYNONYM
            addSug(primaryLabel, primaryLabel, reason)
            if (out.size < 6 && secondaryLabel != primaryLabel) {
                addSug(secondaryLabel, secondaryLabel, DidYouMeanReason.TRANSLITERATION)
            }
        }

        // 3. Fuzzy closest matches against actual items & extras (e.g. offline song titles, artists, playlists, settings)
        val candidateStrings = LinkedHashSet<String>()
        items.forEach { candidateStrings.add(primaryText(it).trim()) }
        suggestionPoolExtras.forEach { candidateStrings.add(it.trim()) }

        val fuzzyCandidates = mutableListOf<Pair<String, Int>>()
        val normPhon = OfflineSmartSearchLexicon.hebrewPhoneticKey(OfflineSmartSearchLexicon.stripHebrewPrefix(normQ))

        for (cand in candidateStrings) {
            val normC = OfflineSmartSearchLexicon.normalizeText(cand)
            if (normC.length < 2 || normC == normQ) continue
            var distScore = Int.MAX_VALUE
            val cTokens = OfflineSmartSearchLexicon.tokenize(normC)
            for (tok in cTokens) {
                if (tok.length < 2) continue
                val d = OfflineSmartSearchLexicon.damerauLevenshtein(normQ, tok)
                val maxD = if (normQ.length >= 6) 2 else 1
                if (d <= maxD) distScore = minOf(distScore, d * 10)
                val tokPhon = OfflineSmartSearchLexicon.hebrewPhoneticKey(OfflineSmartSearchLexicon.stripHebrewPrefix(tok))
                if (normPhon.length >= 3 && tokPhon == normPhon) distScore = minOf(distScore, 4)
            }
            if (abs(normC.length - normQ.length) <= 2) {
                val wholeD = OfflineSmartSearchLexicon.damerauLevenshtein(normQ, normC)
                if (wholeD <= 2) distScore = minOf(distScore, wholeD * 8)
            }
            if (distScore < Int.MAX_VALUE) {
                fuzzyCandidates.add(cand to distScore)
            }
        }

        fuzzyCandidates.sortedBy { it.second }.take(4).forEach { (cand, _) ->
            addSug(cand, cand, DidYouMeanReason.TYPO_FUZZY)
        }

        // 4. Fallback vocabulary fuzzy sweep over lexicon terms if we still have few suggestions
        if (out.size < 4 && normQ.length >= 3) {
            val lexBest = mutableListOf<Pair<String, Int>>()
            for (term in OfflineSmartSearchLexicon.allUniqueVocabularyTerms) {
                val nt = OfflineSmartSearchLexicon.normalizeText(term)
                if (abs(nt.length - normQ.length) > 2) continue
                val d = OfflineSmartSearchLexicon.damerauLevenshtein(normQ, nt)
                if (d in 1..2) lexBest.add(term to d)
                if (lexBest.size >= 12) break
            }
            lexBest.sortedBy { it.second }.take(3).forEach { (term, _) ->
                addSug(term, term, DidYouMeanReason.TYPO_FUZZY)
            }
        }

        return out.take(7)
    }

    /** Convenience wrapper for Offline Track Search (SearchScreen & performSearch). */
    fun searchOfflineTracksSmart(
        query: String,
        tracks: List<Track>,
        isEn: Boolean
    ): SmartOfflineSearchOutcome<Track> {
        val artistExtras = tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().take(60)
        return searchSmart(
            rawQuery = query,
            items = tracks,
            isEn = isEn,
            primaryText = { it.title },
            searchableText = { "${it.title} ${it.artist} ${it.album}" },
            suggestionPoolExtras = artistExtras
        )
    }

    /** Convenience wrapper for Library Playlists Search (searches names, descriptions, creators & tracks inside!). */
    fun searchPlaylistsSmart(
        query: String,
        playlists: List<Playlist>,
        isEn: Boolean
    ): SmartOfflineSearchOutcome<Playlist> {
        val artistExtras = playlists.flatMap { it.tracks.take(10).map { t -> t.artist } }.distinct().take(50)
        return searchSmart(
            rawQuery = query,
            items = playlists,
            isEn = isEn,
            primaryText = { it.name },
            searchableText = { pl ->
                val trackPreview = pl.tracks.take(20).joinToString(" ") { "${it.title} ${it.artist}" }
                "${pl.name} ${pl.creator} ${pl.description} $trackPreview"
            },
            suggestionPoolExtras = artistExtras
        )
    }
}

/**
 * Compact inline "האם התכוונת ל..." suggestion bar displayed above fuzzy/synonym results.
 */
@Composable
fun DidYouMeanInlineStrip(
    suggestions: List<DidYouMeanSuggestion>,
    isEn: Boolean,
    onSelectSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (suggestions.isEmpty()) return
    val lg = LocalLiquidGlass.current
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
            Icon(Icons.Rounded.AutoFixHigh, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isEn) "Did you mean:" else "האם התכוונת ל:",
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(4.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            items(suggestions, key = { "dym_${it.query}_${it.reason.name}" }) { sug ->
                Row(
                    modifier = Modifier
                        .then(
                            if (lg.isActive) Modifier.liquidGlassPill(selected = false).lgPress(cornerRadius = 50.dp) { onSelectSuggestion(sug.query) }
                            else Modifier.clip(RoundedCornerShape(50)).background(SpotifyCard).clickable { onSelectSuggestion(sug.query) }
                        )
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = sug.displayLabel,
                        color = SpotifyGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = sug.reason.label(isEn),
                        color = SpotifySubtle,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

/**
 * Full dedicated "האם התכוונת ל..." (Did You Mean) Screen/Card shown when an offline search
 * finds zero direct hits — with keyboard-layout auto-fix, clickable similar-term cards, and quick topics!
 */
@Composable
fun DidYouMeanOfflineScreen(
    query: String,
    suggestions: List<DidYouMeanSuggestion>,
    keyboardFixedQuery: String?,
    quickFallbackTopics: List<String>,
    isEn: Boolean,
    emptyHeadlineHe: String = "לא נמצאו תוצאות מדויקות",
    emptyHeadlineEn: String = "No exact matches found",
    onSelectSuggestion: (String) -> Unit,
    onClearQuery: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 22.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ManageSearch, null, tint = SpotifyGreen, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (isEn) "$emptyHeadlineEn for \"$query\"" else "$emptyHeadlineHe עבור \"$query\"",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.5.sp,
                textAlign = TextAlign.Center
            )

            if (!keyboardFixedQuery.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) {
                                Modifier
                                    .liquidGlassCard(cornerRadius = 16.dp, tintColor = lgAccent(), tintStrength = 0.24f, activeGlow = true)
                                    .lgPress(cornerRadius = 16.dp) { onSelectSuggestion(keyboardFixedQuery) }
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .omniBeatGlassSafeBackground(Color(0xFF1A3A2E))
                                    .clickable { onSelectSuggestion(keyboardFixedQuery) }
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Keyboard, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEn) "Wrong keyboard language detected?" else "אולי הקלדת בשפה הלא נכונה?",
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                        Text(
                            text = if (isEn) "Search \"$keyboardFixedQuery\"" else "חפש \"$keyboardFixedQuery\"",
                            color = SpotifyGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                    }
                    Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifyGreen)
                }
            }

            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (isEn) "Did you mean...?" else "האם התכוונת ל...?",
                    color = SpotifyGreen,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                suggestions.forEach { sug ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .then(
                                if (lg.isActive) {
                                    Modifier
                                        .liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f)
                                        .lgPress(cornerRadius = 16.dp) { onSelectSuggestion(sug.query) }
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SpotifyCard)
                                        .clickable { onSelectSuggestion(sug.query) }
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (sug.reason) {
                                DidYouMeanReason.KEYBOARD_LAYOUT -> Icons.Rounded.Keyboard
                                DidYouMeanReason.TYPO_FUZZY -> Icons.Rounded.Spellcheck
                                DidYouMeanReason.TRANSLITERATION -> Icons.Rounded.Translate
                                DidYouMeanReason.SYNONYM -> Icons.Rounded.AutoFixHigh
                            },
                            contentDescription = null,
                            tint = SpotifyGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = sug.displayLabel,
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SpotifyDarkSurface)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(sug.reason.label(isEn), color = SpotifySubtle, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (quickFallbackTopics.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (isEn) "Popular offline terms:" else "מונחים נפוצים לחיפוש מהיר:",
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    items(quickFallbackTopics, key = { "qf_$it" }) { topic ->
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = false).lgPress(cornerRadius = 50.dp) { onSelectSuggestion(topic) }
                                    else Modifier.clip(RoundedCornerShape(50)).background(SpotifyCard).clickable { onSelectSuggestion(topic) }
                                )
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(topic, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onClearQuery,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifySubtle.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isEn) "Clear Search" else "נקה חיפוש", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
