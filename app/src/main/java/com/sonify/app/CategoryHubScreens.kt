@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

enum class CategoryHubLayout {
    STANDARD,
    GAMING_HERO,
    ANIME_HERO,
    WORKOUT_CHIPS,
    GRID_SHOWS,
    LIVE_EVENTS,
    MADE_FOR_YOU
}

data class CategorySubFilter(
    val labelHe: String,
    val labelEn: String,
    val query: String
) {
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class CategoryShelfSpec(
    val titleHe: String,
    val titleEn: String,
    val query: String,
    val playlistsMode: Boolean = true,
    val podcastsOnly: Boolean = false,
    val audiobooksOnly: Boolean = false
) {
    fun title(isEn: Boolean) = if (isEn) titleEn else titleHe
}

data class CategoryHubSpec(
    val layout: CategoryHubLayout,
    val heroAccentHex: Long,
    val subFilters: List<CategorySubFilter>,
    val shelves: List<CategoryShelfSpec>
)

data class CategoryHubShelfData(
    val id: String,
    val title: String,
    val remotePlaylists: List<RemotePlaylist> = emptyList(),
    val localPlaylists: List<Playlist> = emptyList(),
    val tracks: List<Track> = emptyList()
)

data class LiveEventItem(
    val id: String,
    val artistName: String,
    val title: String,
    val venue: String,
    val city: String,
    val monthShort: String,
    val dayNumber: String,
    val dateLine: String,
    val genre: String,
    val artworkUrl: String,
    val isWeekend: Boolean = false
)

data class CategoryHubState(
    val category: BrowseCategory,
    val layout: CategoryHubLayout = CategoryHubLayout.STANDARD,
    val subFilters: List<CategorySubFilter> = emptyList(),
    val selectedSubFilterIndex: Int = -1,
    val heroArtworkUrl: String = "",
    val shelves: List<CategoryHubShelfData> = emptyList(),
    val gridShows: List<RemotePlaylist> = emptyList(),
    val topTracks: List<Track> = emptyList(),
    val liveEvents: List<LiveEventItem> = emptyList(),
    val isLoading: Boolean = true
)

data class DiscoverHashtagCard(
    val id: String,
    val tagLabel: String,
    val query: String,
    val colorHex: Long,
    val fallbackArtworkUrl: String = ""
)

object CategoryHubBlueprints {

    val defaultDiscoverTags: List<DiscoverHashtagCard> = listOf(
        DiscoverHashtagCard("tag_mizrahit", "#מזרחית", "להיטים מזרחית ישראלי", 0xFF8C3B00),
        DiscoverHashtagCard("tag_zemer", "#zemer ivri", "זמר עברי קלאסיקות ישראלי", 0xFF1F5D63),
        DiscoverHashtagCard("tag_rock90", "#רוק ישראלי 90", "רוק ישראלי שנות ה 90", 0xFF5A2A4A),
        DiscoverHashtagCard("tag_gaming", "#גיימינג", "gaming phonk soundtrack", 0xFF4D6B00),
        DiscoverHashtagCard("tag_anime", "#אנימה", "anime opening ost hits", 0xFF9E1F35),
        DiscoverHashtagCard("tag_workout", "#אימון", "workout gym hip hop energy", 0xFF283593)
    )

    fun specFor(category: BrowseCategory): CategoryHubSpec {
        val key = category.titleEn.lowercase()
        val baseAccent = category.colorHex

        return when {
            key.contains("live events") -> CategoryHubSpec(
                layout = CategoryHubLayout.LIVE_EVENTS,
                heroAccentHex = 0xFF6A1B9A,
                subFilters = emptyList(),
                shelves = listOf(
                    CategoryShelfSpec("הופעות חיות מוקלטות", "Recorded Live Concerts", "live concert full performance", playlistsMode = false)
                )
            )

            key.contains("made for you") -> CategoryHubSpec(
                layout = CategoryHubLayout.MADE_FOR_YOU,
                heroAccentHex = 0xFF1DB954,
                subFilters = emptyList(),
                shelves = listOf(
                    CategoryShelfSpec("מיקסים של ז'אנרים לטעמכם", "Genre Mixes For You", "personalized hits mix", playlistsMode = true),
                    CategoryShelfSpec("תגליות חדשות בשבילכם", "Fresh Discoveries", "indie pop discovery mix", playlistsMode = true)
                )
            )

            key.contains("gaming") -> CategoryHubSpec(
                layout = CategoryHubLayout.GAMING_HERO,
                heroAccentHex = 0xFFC6FF00,
                subFilters = listOf(
                    CategorySubFilter("Phonk ואינטנסיבי", "Phonk & Drift", "gaming phonk playlist"),
                    CategorySubFilter("פסקולי משחקים", "Game OSTs", "video game official soundtrack playlist"),
                    CategorySubFilter("אלקטרוני ו-EDM", "Gaming EDM", "gaming edm bass playlist"),
                    CategorySubFilter("היפ-הופ לגיימינג", "Gaming Hip-Hop", "gaming hip hop rap playlist")
                ),
                shelves = listOf(
                    CategoryShelfSpec("פלייליסטים פופולריים לגיימינג", "Popular Gaming Playlists", "gaming phonk official playlist", playlistsMode = true),
                    CategoryShelfSpec("מיועד לגיימינג", "Made for Gaming", "video game official soundtrack playlist", playlistsMode = true),
                    CategoryShelfSpec("פסקולים אגדיים", "Iconic Game Soundtracks", "epic gaming ost music", playlistsMode = false)
                )
            )

            key.contains("anime") -> CategoryHubSpec(
                layout = CategoryHubLayout.ANIME_HERO,
                heroAccentHex = 0xFFE91429,
                subFilters = listOf(
                    CategorySubFilter("פתיחים אגדיים", "Anime Openings", "anime openings playlist"),
                    CategorySubFilter("J-Pop ו-J-Rock", "J-Pop & J-Rock", "jpop jrock anime playlist"),
                    CategorySubFilter("פסקולי אנימה", "Anime OST", "anime emotional ost soundtrack"),
                    CategorySubFilter("אנימה צ'יל ולופי", "Anime Lo-Fi", "anime lofi chill beats")
                ),
                shelves = listOf(
                    CategoryShelfSpec("פלייליסטים פופולריים של אנימה", "Popular Anime Playlists", "anime openings hits playlist", playlistsMode = true),
                    CategoryShelfSpec("פלייליסטים חדשים של אנימה", "New Anime Playlists", "new anime soundtrack 2025 2026 playlist", playlistsMode = true),
                    CategoryShelfSpec("שירי אנימה מובילים", "Top Anime Tracks", "best anime opening songs", playlistsMode = false)
                )
            )

            key.contains("workout") -> CategoryHubSpec(
                layout = CategoryHubLayout.WORKOUT_CHIPS,
                heroAccentHex = 0xFF6B162C,
                subFilters = listOf(
                    CategorySubFilter("מוזיקת היפ-הופ לאימון כושר", "Workout Hip-Hop", "workout hip hop gym playlist"),
                    CategorySubFilter("דאנס לאימון כושר", "Workout Dance", "cardio dance house workout playlist"),
                    CategorySubFilter("קלאסיקות לאימון", "Workout Classics", "rock gym classics workout playlist"),
                    CategorySubFilter("ריצה וקרדיו", "Running & Cardio", "running tempo high bpm playlist"),
                    CategorySubFilter("יוגה ורוגע", "Yoga & Recovery", "yoga meditation calm music playlist")
                ),
                shelves = listOf(
                    CategoryShelfSpec("מוזיקה פופולרית לאימון כושר", "Popular Workout Music", "beast mode gym workout playlist", playlistsMode = true),
                    CategoryShelfSpec("דאנס לאימון כושר", "Dance Workout", "cardio house electronic workout playlist", playlistsMode = true),
                    CategoryShelfSpec("להיטים שמרימים את הדופק", "High-BPM Tracks", "gym workout high energy hits", playlistsMode = false)
                )
            )

            key.contains("comedy") -> CategoryHubSpec(
                layout = CategoryHubLayout.GRID_SHOWS,
                heroAccentHex = 0xFFA6268B,
                subFilters = listOf(
                    CategorySubFilter("פודקאסטים ישראליים", "Israeli Comedy", "פודקאסט קומדיה ישראלי"),
                    CategorySubFilter("סטנדאפ", "Stand-Up", "סטנדאפ ישראלי מערכונים"),
                    CategorySubFilter("תוכניות בוקר ושיחות", "Morning Shows", "תוכנית בוקר רדיו קומדיה")
                ),
                shelves = listOf(
                    CategoryShelfSpec("קומדיה", "Comedy", "פודקאסט קומדיה ישראלי מצחיק", playlistsMode = true, podcastsOnly = true),
                    CategoryShelfSpec("פרקים מצחיקים להאזנה עכשיו", "Funny Episodes Now", "פודקאסט קומדיה ישראלי פרק", playlistsMode = false, podcastsOnly = true)
                )
            )

            key.contains("documentary") || key.contains("educational") || key.contains("podcasts") -> CategoryHubSpec(
                layout = CategoryHubLayout.GRID_SHOWS,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("מומלצים בישראל", "Top in Israel", "${category.query} ישראלי"),
                    CategorySubFilter("מדע והיסטוריה", "Science & History", "פודקאסט מדע היסטוריה"),
                    CategorySubFilter("פשע אמיתי ומסתורין", "True Crime", "true crime documentary podcast")
                ),
                shelves = listOf(
                    CategoryShelfSpec(category.title, category.titleEn, "${category.query} podcast", playlistsMode = true, podcastsOnly = true),
                    CategoryShelfSpec("פרקים מובילים", "Top Episodes", "${category.query} פרק", playlistsMode = false, podcastsOnly = true)
                )
            )

            key.contains("audiobooks") -> CategoryHubSpec(
                layout = CategoryHubLayout.GRID_SHOWS,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("התפתחות אישית", "Self-Growth", "self improvement audiobook"),
                    CategorySubFilter("מדע בדיוני ופנטזיה", "Sci-Fi & Fantasy", "sci fi fantasy full audiobook"),
                    CategorySubFilter("קלאסיקות", "Classics", "classic literature full audiobook")
                ),
                shelves = listOf(
                    CategoryShelfSpec("ספרי שמע פופולריים", "Popular Audiobooks", "full audiobook english", playlistsMode = true, audiobooksOnly = true),
                    CategoryShelfSpec("ספרים מלאים להאזנה", "Full Books", "best full audiobook", playlistsMode = false, audiobooksOnly = true)
                )
            )

            key.contains("what's new") || key.contains("new releases") || key.contains("upcoming") -> CategoryHubSpec(
                layout = CategoryHubLayout.STANDARD,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("חדש בישראל", "New in Israel", "שירים ישראליים חדשים 2026"),
                    CategorySubFilter("פופ עולמי חדש", "New Global Pop", "new music friday 2026 playlist"),
                    CategorySubFilter("היפ-הופ חדש", "New Hip-Hop", "new hip hop releases 2026")
                ),
                shelves = listOf(
                    CategoryShelfSpec("שחרורים חמים השבוע", "Hot Releases This Week", "new music friday 2026 playlist", playlistsMode = true),
                    CategoryShelfSpec("חדש במוזיקה הישראלית", "New Israeli Music", "מוזיקה ישראלית חדשה 2026 פלייליסט", playlistsMode = true),
                    CategoryShelfSpec("סינגלים חדשים להשמעה", "Fresh Singles", "new music releases 2026", playlistsMode = false)
                )
            )

            key.contains("charts") -> CategoryHubSpec(
                layout = CategoryHubLayout.STANDARD,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("טופ ישראל", "Top Israel", "מצעד הלהיטים ישראל 2026"),
                    CategorySubFilter("טופ 50 עולמי", "Top 50 Global", "top 50 global hits playlist"),
                    CategorySubFilter("ויראלי עכשיו", "Viral Now", "viral hits tik tok 2026 playlist")
                ),
                shelves = listOf(
                    CategoryShelfSpec("מצעדים מובילים בעולם ובישראל", "Top Global & Israel Charts", "top 50 global hits playlist", playlistsMode = true),
                    CategoryShelfSpec("השירים הכי מושמעים עכשיו", "Most Played Right Now", "top charts global hits 2026", playlistsMode = false)
                )
            )

            else -> CategoryHubSpec(
                layout = CategoryHubLayout.STANDARD,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("הכי פופולרי", "Most Popular", "${category.query} top hits playlist"),
                    CategorySubFilter("חדש ב${category.title}", "New in ${category.titleEn}", "${category.query} new 2026 playlist"),
                    CategorySubFilter("קלאסיקות", "Classics", "${category.query} classics best playlist")
                ),
                shelves = listOf(
                    CategoryShelfSpec("פלייליסטים פופולריים • ${category.title}", "Popular ${category.titleEn} Playlists", "${category.query} playlist", playlistsMode = true),
                    CategoryShelfSpec("מיועד לאוהבי ${category.title}", "Made for ${category.titleEn} Fans", "${category.query} mix best playlist", playlistsMode = true),
                    CategoryShelfSpec("שירים מובילים ב${category.title}", "Top ${category.titleEn} Songs", category.query, playlistsMode = false)
                )
            )
        }
    }
}

// =====================================================================
// DISCOVER SOMETHING NEW (#HASHTAG) VERTICAL CARDS SHELF FOR SEARCH SCREEN
// =====================================================================
@Composable
fun DiscoverSomethingNewShelf(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val fallbackArts = remember(state.recentTracks, state.trendingSongs) {
        (state.trendingSongs + state.recentTracks).map { it.artworkUrl }.filter { it.isNotBlank() }.distinct()
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Text(
            text = str.t("רוצים לגלות משהו חדש?", "Discover something new"),
            color = SpotifyWhite,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(CategoryHubBlueprints.defaultDiscoverTags, key = { _, t -> t.id }) { idx, tag ->
                val art = tag.fallbackArtworkUrl.ifBlank { fallbackArts.getOrNull(idx) ?: "" }
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .height(188.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF000000L or (tag.colorHex and 0x00FFFFFFL)), Color(0xFF141414))
                            )
                        )
                        .spotifyPressClickable(pressedScale = 0.96f) {
                            vm.openSamplesFeedForTag(tag.tagLabel, tag.query)
                        }
                ) {
                    if (art.isNotBlank()) {
                        ArtworkImage(art, tag.tagLabel, Modifier.fillMaxSize())
                    }
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.52f to Color.Black.copy(alpha = 0.28f),
                                1f to Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
                    Text(
                        text = tag.tagLabel,
                        color = SpotifyWhite,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                    )
                }
            }
        }
    }
}

// =====================================================================
// FULL DEDICATED CATEGORY HUB SCREEN (Replaces Raw Search On Category Tap)
// =====================================================================
@Composable
fun CategoryHubScreen(
    hub: CategoryHubState,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val accentColor = Color(0xFF000000L or (hub.category.colorHex and 0x00FFFFFFL))
    val title = hub.category.displayTitle(isEn)

    when (hub.layout) {
        CategoryHubLayout.LIVE_EVENTS -> {
            LiveEventsHubView(hub = hub, state = state, vm = vm)
            return
        }
        CategoryHubLayout.MADE_FOR_YOU -> {
            MadeForYouHubView(hub = hub, state = state, vm = vm)
            return
        }
        else -> Unit
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(SpotifyBlack),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        // 1. Dynamic Hero Header (Gaming Graphic / Anime Banner / Workout / Grid Header / Standard)
        item(key = "hub_hero") {
            when (hub.layout) {
                CategoryHubLayout.GAMING_HERO -> {
                    GamingHeroHeader(
                        title = title,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title) }
                    )
                }
                CategoryHubLayout.ANIME_HERO -> {
                    PhotoBannerHeroHeader(
                        title = title,
                        accentColor = accentColor,
                        bannerUrl = hub.heroArtworkUrl,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title) }
                    )
                }
                CategoryHubLayout.GRID_SHOWS -> {
                    CleanDarkHubHeader(
                        title = title,
                        accentColor = accentColor,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title) }
                    )
                }
                else -> {
                    GradientTitleHubHeader(
                        title = title,
                        accentColor = accentColor,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title) }
                    )
                }
            }
        }

        // 2. Interactive Sub-Filter Chips (like Workout "מוזיקת היפ-הופ לאימון כושר", "דאנס לאימון כושר"...)
        if (hub.subFilters.isNotEmpty()) {
            item(key = "hub_sub_filters") {
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "sub_all") {
                        val sel = hub.selectedSubFilterIndex < 0
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) SpotifyGreen else SpotifyCard)
                                .clickable { vm.selectCategorySubFilter(-1) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                str.t("הכל", "All"),
                                color = if (sel) Color.Black else SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    itemsIndexed(hub.subFilters, key = { idx, _ -> "sf_$idx" }) { idx, sf ->
                        val sel = hub.selectedSubFilterIndex == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) SpotifyGreen else SpotifyCard)
                                .clickable { vm.selectCategorySubFilter(idx) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                sf.label(isEn),
                                color = if (sel) Color.Black else SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (hub.isLoading && hub.shelves.isEmpty() && hub.gridShows.isEmpty() && hub.topTracks.isEmpty()) {
            item(key = "hub_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                }
            }
        }

        // 3. 3-Column Spotify Comedy/Podcasts/Audiobooks Grid Layout
        if (hub.layout == CategoryHubLayout.GRID_SHOWS && hub.gridShows.isNotEmpty()) {
            item(key = "grid_title") {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = title,
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            items(hub.gridShows.chunked(3), key = { row -> "g3_${row.first().id}" }) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { rp ->
                        Column(
                            modifier = Modifier.weight(1f).spotifyPressClickable { vm.openRemotePlaylist(rp) }
                        ) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.fillMaxWidth().aspectRatio(1f))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = rp.title,
                                color = SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                lineHeight = 15.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rp.subtitle,
                                color = SpotifySubtle,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // 4. Horizontal Playlist & Mix Shelves (Gaming, Anime, Workout, Pop, Rock, Hip-Hop, etc.)
        items(hub.shelves, key = { it.id }) { shelf ->
            if (shelf.remotePlaylists.isNotEmpty() || shelf.localPlaylists.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Text(
                    text = shelf.title,
                    color = SpotifyWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(shelf.remotePlaylists, key = { "hrp_${shelf.id}_${it.id}" }) { rp ->
                        Column(
                            modifier = Modifier.width(152.dp).spotifyPressClickable { vm.openRemotePlaylist(rp) }
                        ) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(152.dp))
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = rp.title,
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = rp.subtitle,
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                lineHeight = 14.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    items(shelf.localPlaylists, key = { "hlp_${shelf.id}_${it.id}" }) { pl ->
                        Column(
                            modifier = Modifier.width(152.dp).spotifyPressClickable { vm.openPlaylist(pl) }
                        ) {
                            EnhancedPlaylistCoverArt(
                                playlist = pl,
                                useAiCovers = state.settings.aiUniqueCovers,
                                modifier = Modifier.size(152.dp),
                                coverRefreshKey = state.coverRefreshKey,
                                settings = state.settings
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(pl.name, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // 5. Top Tracks / Episodes in this Category
        if (hub.topTracks.isNotEmpty()) {
            item(key = "hub_tracks_hdr") {
                Spacer(Modifier.height(22.dp))
                val label = when (hub.category.searchMode) {
                    SearchMode.PODCASTS -> str.t("פרקים מובילים ב$title", "Top $title Episodes")
                    SearchMode.AUDIOBOOKS -> str.t("ספרי שמע מובילים", "Top Audiobooks")
                    else -> str.t("שירים פופולריים • $title", "Popular $title Tracks")
                }
                Text(label, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
            }
            items(hub.topTracks.take(15), key = { "htrk_${it.id}" }) { trk ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = trk,
                        isOffline = trk.id in state.offlineTrackIds,
                        isDownloading = trk.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[trk.id],
                        isPlayingCurrent = state.currentTrack?.id == trk.id,
                        isAudioPlaying = state.isPlaying,
                        onClick = { vm.playTrack(trk, hub.topTracks) },
                        onDownloadClick = { vm.downloadOffline(trk) },
                        onMoreClick = { vm.openTrackOptions(trk) }
                    )
                }
            }
        }
    }
}

// =====================================================================
// MADE FOR YOU ("במיוחד בשבילכם") HUB VIEW
// =====================================================================
@Composable
private fun MadeForYouHubView(hub: CategoryHubState, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current

    val onRepeatPl = state.homeMixPlaylists.firstOrNull { it.id == "on_repeat" }
        ?: Playlist(
            id = "on_repeat_fallback",
            name = str.t("חוזר חלילה", "On Repeat"),
            creator = "Sonify",
            tracks = (state.recentTracks + state.likedTracks).distinctBy { it.id }.take(25),
            isRemote = true
        )
    val rewindPl = state.homeMixPlaylists.firstOrNull { it.id == "repeat_rewind" }
        ?: Playlist(
            id = "rewind_fallback",
            name = str.t("בשידור חוזר", "Repeat Rewind"),
            creator = "Sonify",
            tracks = state.likedTracks.reversed().take(25),
            isRemote = true
        )
    val genreMixes = state.homeMixPlaylists.filterNot { it.id == "on_repeat" || it.id == "repeat_rewind" }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(SpotifyBlack),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "mfy_top") {
            CleanDarkHubHeader(
                title = str.t("במיוחד בשבילכם", "Made For You"),
                accentColor = SpotifyGreen,
                isEn = isEn,
                onBack = { vm.closeCategoryHub() },
                onShare = { shareCategoryHub(context, str.t("במיוחד בשבילכם", "Made For You")) }
            )
        }

        // Section 1: "תפור עליכם" (On Repeat + Repeat Rewind bold Spotify graphic cards)
        item(key = "mfy_tailored") {
            Spacer(Modifier.height(10.dp))
            Text(
                str.t("תפור עליכם", "Uniquely Yours"),
                color = SpotifyWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f).spotifyPressClickable {
                        if (onRepeatPl.tracks.isNotEmpty()) vm.openPlaylist(onRepeatPl)
                        else vm.openLikedSongsPlaylist()
                    }
                ) {
                    SpotifySpecialRepeatCard(
                        title = str.t("חוזר חלילה", "On Repeat"),
                        isRewind = false,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("שירים שאהובים עליכם עכשיו", "Songs you love right now"), color = SpotifySubtle, fontSize = 12.sp, maxLines = 2)
                }
                Column(
                    modifier = Modifier.weight(1f).spotifyPressClickable {
                        if (rewindPl.tracks.isNotEmpty()) vm.openPlaylist(rewindPl)
                        else vm.openLikedSongsPlaylist()
                    }
                ) {
                    SpotifySpecialRepeatCard(
                        title = str.t("בשידור חוזר", "Repeat Rewind"),
                        isRewind = true,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("מועדפים מהעבר", "Your past favorites"), color = SpotifySubtle, fontSize = 12.sp, maxLines = 2)
                }
            }
        }

        // Section 2: "במיוחד בשבילנו" (Green + Create Blend Card)
        item(key = "mfy_blend") {
            Spacer(Modifier.height(24.dp))
            Text(
                str.t("במיוחד בשבילנו", "Made For Us"),
                color = SpotifyWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .width(164.dp)
                    .spotifyPressClickable {
                        vm.closeCategoryHub()
                        vm.setShowCreateSheet(true)
                    }
            ) {
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF9EE09E), Color(0xFF6CC070)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Add, "Create Blend", tint = SpotifyWhite, modifier = Modifier.size(64.dp))
                }
                Spacer(Modifier.height(7.dp))
                Text(str.t("יצירת Blend", "Create a Blend"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(str.t("פלייליסט בשבילך ובשביל חבר", "A playlist for you and a friend"), color = SpotifySubtle, fontSize = 12.sp, maxLines = 2)
            }
        }

        // Section 3: Community Taste Picks ("אנשים בטעם שלך אהבו")
        if (state.communityTasteTracks.isNotEmpty()) {
            item(key = "mfy_community") {
                Spacer(Modifier.height(24.dp))
                Text(
                    str.t("אנשים בטעם שלך אהבו", "Listeners With Your Taste Loved"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                state.communityTasteTracks.take(6).forEach { trk ->
                    Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                        TrackRowItem(
                            track = trk,
                            isOffline = trk.id in state.offlineTrackIds,
                            isDownloading = trk.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[trk.id],
                            isPlayingCurrent = state.currentTrack?.id == trk.id,
                            isAudioPlaying = state.isPlaying,
                            onClick = { vm.playTrack(trk, state.communityTasteTracks) },
                            onDownloadClick = { vm.downloadOffline(trk) },
                            onMoreClick = { vm.openTrackOptions(trk) }
                        )
                    }
                }
            }
        }

        // Section 4: "מיקסים של ז'אנרים לטעמכם"
        if (genreMixes.isNotEmpty()) {
            item(key = "mfy_genre_mixes") {
                Spacer(Modifier.height(24.dp))
                Text(
                    str.t("מיקסים של ז'אנרים לטעמכם", "Your Top Genre Mixes"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(12.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(genreMixes, key = { "mfyg_${it.id}" }) { pl ->
                        Column(modifier = Modifier.width(152.dp).spotifyPressClickable { vm.openPlaylist(pl) }) {
                            EnhancedPlaylistCoverArt(
                                playlist = pl,
                                useAiCovers = state.settings.aiUniqueCovers,
                                modifier = Modifier.size(152.dp),
                                coverRefreshKey = state.coverRefreshKey,
                                settings = state.settings
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(pl.name, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Extra remote personalized shelves if loaded
        items(hub.shelves, key = { "mfys_${it.id}" }) { shelf ->
            if (shelf.remotePlaylists.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                Text(shelf.title, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shelf.remotePlaylists, key = { "mfyrp_${it.id}" }) { rp ->
                        Column(modifier = Modifier.width(148.dp).spotifyPressClickable { vm.openRemotePlaylist(rp) }) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(148.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifySpecialRepeatCard(title: String, isRewind: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF282B8A), Color(0xFF1F2366))))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(22.dp)) {
            val w = size.width
            val h = size.height
            val pink = Color(0xFFE93E9D)
            val stroke = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            if (!isRewind) {
                // Bold Spotify On Repeat infinity-loop icon
                val r = w * 0.19f
                drawCircle(color = pink, radius = r, center = Offset(w * 0.33f, h * 0.40f), style = stroke)
                drawCircle(color = pink, radius = r, center = Offset(w * 0.67f, h * 0.40f), style = stroke)
            } else {
                // Bold Spotify Repeat Rewind double-arrow cycle
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.36f)
                    lineTo(w * 0.78f, h * 0.36f)
                    moveTo(w * 0.62f, h * 0.22f)
                    lineTo(w * 0.78f, h * 0.36f)
                    lineTo(w * 0.62f, h * 0.50f)
                }
                drawPath(p, color = pink, style = stroke)
                val p2 = Path().apply {
                    moveTo(w * 0.80f, h * 0.56f)
                    lineTo(w * 0.22f, h * 0.56f)
                    moveTo(w * 0.38f, h * 0.44f)
                    lineTo(w * 0.22f, h * 0.56f)
                    lineTo(w * 0.38f, h * 0.68f)
                }
                drawPath(p2, color = pink, style = stroke)
            }
        }
        Text(
            text = title,
            color = SpotifyWhite,
            fontWeight = FontWeight.Black,
            fontSize = 16.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
        )
    }
}

// =====================================================================
// LIVE EVENTS ("אירועים חיים") HUB VIEW
// =====================================================================
@Composable
private fun LiveEventsHubView(hub: CategoryHubState, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current

    val cities = remember { listOf("Tel Aviv", "Jerusalem", "Haifa", "Beer Sheva", "All Israel") }
    var selectedCity by remember { mutableStateOf("Tel Aviv") }
    var weekendOnly by remember { mutableStateOf(false) }
    var savedOnly by remember { mutableStateOf(false) }
    var showCityMenu by remember { mutableStateOf(false) }

    val events = remember(hub.liveEvents, state.followedArtists, state.likedTracks, state.recentTracks, selectedCity) {
        if (hub.liveEvents.isNotEmpty()) hub.liveEvents
        else buildDynamicLiveEvents(state, selectedCity)
    }
    val filteredEvents = remember(events, selectedCity, weekendOnly, savedOnly, state.savedLiveEventIds) {
        events.filter { ev ->
            (selectedCity == "All Israel" || ev.city.equals(selectedCity, true)) &&
                (!weekendOnly || ev.isWeekend) &&
                (!savedOnly || ev.id in state.savedLiveEventIds)
        }.ifEmpty { events }
    }

    fun openTicketSearch(ev: LiveEventItem) {
        val q = Uri.encode("${ev.artistName} ${ev.city} concert tickets הופעה כרטיסים")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q"))) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(SpotifyBlack),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "le_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF4A146B), Color(0xFF1A0E24), SpotifyBlack)))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.closeCategoryHub() }) {
                            Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                        }
                        Row {
                            IconButton(onClick = { savedOnly = !savedOnly }) {
                                Icon(
                                    if (savedOnly) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    "Saved Events",
                                    tint = if (savedOnly) SpotifyGreen else SpotifyWhite
                                )
                            }
                            IconButton(onClick = {
                                val next = !state.settings.notifyConcerts
                                vm.updateSettings(state.settings.copy(notifyConcerts = next))
                                vm.notifyStatus(if (next) str.t("התראות הופעות הופעלו", "Concert alerts ON") else str.t("התראות הופעות כובו", "Concert alerts OFF"))
                            }) {
                                Icon(
                                    if (state.settings.notifyConcerts) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                    "Alerts",
                                    tint = if (state.settings.notifyConcerts) SpotifyGreen else SpotifyWhite
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = str.t("אירועים חיים", "Live Events"),
                        color = SpotifyWhite,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    Spacer(Modifier.height(12.dp))

                    // City + Date + Saved Filter Chips
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Box {
                                OutlinedButton(
                                    onClick = { showCityMenu = true },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.2.dp, Color(0xFFE0B04B)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Icon(Icons.Rounded.LocationOn, null, tint = Color(0xFFE0B04B), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(selectedCity, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                                DropdownMenu(expanded = showCityMenu, onDismissRequest = { showCityMenu = false }) {
                                    cities.forEach { c ->
                                        DropdownMenuItem(
                                            text = { Text(c) },
                                            onClick = { selectedCity = c; showCityMenu = false }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            FilterChip(
                                selected = weekendOnly,
                                onClick = { weekendOnly = !weekendOnly },
                                label = { Text(if (weekendOnly) str.t("סוף השבוע הקרוב", "This Weekend") else str.t("כל התאריכים", "All Dates"), fontSize = 12.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = savedOnly,
                                onClick = { savedOnly = !savedOnly },
                                label = { Text("${str.t("שמורים", "Saved")} (${state.savedLiveEventIds.size})", fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }

        // Featured Weekend Event Card
        filteredEvents.firstOrNull()?.let { featured ->
            item(key = "le_featured") {
                Spacer(Modifier.height(14.dp))
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(str.t("הרשימה מתעדכנת לפי האמנים והאזור שלך", "Updated for your artists & area"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text(str.t("בסוף השבוע הקרוב", "This Weekend"), color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(10.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth().spotifyPressClickable { openTicketSearch(featured) },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(106.dp)) {
                                ArtworkImage(featured.artworkUrl, featured.artistName, Modifier.fillMaxSize())
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.80f))
                                        .padding(horizontal = 7.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(featured.monthShort, color = SpotifyWhite, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Text(featured.dayNumber, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(featured.dateLine, color = SpotifySubtle, fontSize = 11.5.sp)
                                Spacer(Modifier.height(3.dp))
                                Text(featured.title, color = SpotifyWhite, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text("${featured.venue}, ${featured.city}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(50)).background(SpotifyGreen).padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Text(str.t("מצא כרטיסים", "Find Tickets"), color = Color.Black, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    val saved = featured.id in state.savedLiveEventIds
                                    IconButton(onClick = { vm.toggleSavedLiveEvent(featured.id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(
                                            if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            "Save",
                                            tint = if (saved) SpotifyGreen else SpotifySubtle,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Popular in Selected City Horizontal Event Cards with Date Badges
        item(key = "le_popular_city") {
            Spacer(Modifier.height(22.dp))
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(str.t("מה פופולרי עכשיו", "Popular right now"), color = SpotifySubtle, fontSize = 11.5.sp)
                Text("${str.t("פופולרי בקטגוריה", "Popular in")} $selectedCity", color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(12.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredEvents, key = { "lev_${it.id}" }) { ev ->
                    val saved = ev.id in state.savedLiveEventIds
                    Column(
                        modifier = Modifier.width(148.dp).spotifyPressClickable { openTicketSearch(ev) }
                    ) {
                        Box(modifier = Modifier.size(148.dp)) {
                            ArtworkImage(ev.artworkUrl, ev.artistName, Modifier.fillMaxSize())
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.80f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(ev.monthShort, color = SpotifyWhite, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                    Text(ev.dayNumber, color = SpotifyWhite, fontSize = 15.sp, fontWeight = FontWeight.Black)
                                }
                            }
                            IconButton(
                                onClick = { vm.toggleSavedLiveEvent(ev.id) },
                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    "Save",
                                    tint = if (saved) SpotifyGreen else SpotifyWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(ev.artistName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${ev.venue} • ${ev.city}", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Recorded Live Performances Tracks
        if (hub.topTracks.isNotEmpty()) {
            item(key = "le_live_tracks_hdr") {
                Spacer(Modifier.height(24.dp))
                Text(str.t("הופעות חיות להאזנה עכשיו", "Live Performances to Stream"), color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
            }
            items(hub.topTracks.take(10), key = { "letrk_${it.id}" }) { trk ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = trk,
                        isOffline = trk.id in state.offlineTrackIds,
                        isDownloading = trk.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[trk.id],
                        isPlayingCurrent = state.currentTrack?.id == trk.id,
                        isAudioPlaying = state.isPlaying,
                        onClick = { vm.playTrack(trk, hub.topTracks) },
                        onDownloadClick = { vm.downloadOffline(trk) },
                        onMoreClick = { vm.openTrackOptions(trk) }
                    )
                }
            }
        }
    }
}

private fun buildDynamicLiveEvents(state: UiState, selectedCity: String): List<LiveEventItem> {
    val cal = Calendar.getInstance()
    val monthNames = listOf("ינו'", "פבר'", "מרץ", "אפר'", "מאי", "יוני", "יולי", "אוג'", "ספט'", "אוק'", "נוב'", "דצמ'")
    val venuesByCity = mapOf(
        "Tel Aviv" to listOf("Menora Mivtachim Arena", "Barby Tel Aviv", "Tel Aviv Performing Arts Center", "Park HaYarkon"),
        "Jerusalem" to listOf("Pais Arena", "Sultan's Pool", "Yellow Submarine", "Jerusalem Theatre"),
        "Haifa" to listOf("Haifa Congress Center", "Zappa Haifa", "Rappaport Hall"),
        "Beer Sheva" to listOf("Mishkan Arts Center", "Forum Live Hall", "Amphi Park")
    )

    val artistSeeds = (
        state.followedArtists.map { a ->
            val art = (state.likedTracks + state.recentTracks).firstOrNull { it.artist.contains(a, true) }?.artworkUrl.orEmpty()
            a to art
        } +
        (state.likedTracks + state.recentTracks + state.trendingSongs)
            .filter { !it.isPodcastOrAudiobook && it.artist.length >= 2 }
            .map { it.artist to it.artworkUrl }
    ).distinctBy { it.first.lowercase().trim() }.take(8).ifEmpty {
        listOf("Omer Adam" to "", "Idan Raichel" to "", "Imagine Dragons" to "", "Tuna" to "")
    }

    val cityPool = if (selectedCity == "All Israel") listOf("Tel Aviv", "Jerusalem", "Haifa", "Beer Sheva") else listOf(selectedCity)
    return artistSeeds.mapIndexed { idx, (artist, art) ->
        val c = Calendar.getInstance().apply { timeInMillis = cal.timeInMillis; add(Calendar.DAY_OF_YEAR, 3 + idx * 4) }
        val mShort = monthNames[c.get(Calendar.MONTH)]
        val dayNum = c.get(Calendar.DAY_OF_MONTH).toString()
        val city = cityPool[idx % cityPool.size]
        val venues = venuesByCity[city] ?: listOf("Live Concert Hall")
        val venue = venues[idx % venues.size]
        LiveEventItem(
            id = "ev_${artist.hashCode()}_$idx",
            artistName = artist,
            title = "$artist • Live Tour",
            venue = venue,
            city = city,
            monthShort = mShort,
            dayNumber = dayNum,
            dateLine = "$dayNum $mShort • 20:30",
            genre = "Live",
            artworkUrl = art,
            isWeekend = idx < 3
        )
    }
}

// =====================================================================
// HERO HEADER COMPOSABLES FOR CATEGORY HUBS
// =====================================================================
@Composable
private fun GamingHeroHeader(
    title: String,
    isEn: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(215.dp)
            .background(Color(0xFF141812))
    ) {
        // Bold Spotify Gaming-style Neon Lime geometric graphic backdrop
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val lime = Color(0xFFC8F542)
            drawPath(
                path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w * 0.42f, 0f)
                    lineTo(w * 0.14f, h * 0.78f)
                    lineTo(0f, h * 0.78f)
                    close()
                },
                color = lime
            )
            drawPath(
                path = Path().apply {
                    moveTo(w * 0.56f, 0f)
                    lineTo(w * 0.92f, 0f)
                    lineTo(w * 0.58f, h)
                    lineTo(w * 0.28f, h)
                    close()
                },
                color = lime.copy(alpha = 0.85f)
            )
            drawPath(
                path = Path().apply {
                    moveTo(w * 0.88f, h * 0.35f)
                    lineTo(w, h * 0.12f)
                    lineTo(w, h)
                    lineTo(w * 0.68f, h)
                    close()
                },
                color = Color(0xFF7CA820)
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.55f to Color.Black.copy(alpha = 0.25f),
                    1f to SpotifyBlack
                )
            )
        )
        HubTopBarRow(isEn = isEn, onBack = onBack, onShare = onShare)
        Text(
            text = title,
            color = SpotifyWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 14.dp)
        )
    }
}

@Composable
private fun PhotoBannerHeroHeader(
    title: String,
    accentColor: Color,
    bannerUrl: String,
    isEn: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(215.dp)
            .background(Brush.linearGradient(listOf(accentColor, Color(0xFF181214))))
    ) {
        if (bannerUrl.isNotBlank()) {
            ArtworkImage(bannerUrl, title, Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)))
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.42f),
                    0.52f to accentColor.copy(alpha = 0.22f),
                    1f to SpotifyBlack
                )
            )
        )
        HubTopBarRow(isEn = isEn, onBack = onBack, onShare = onShare)
        Text(
            text = title,
            color = SpotifyWhite,
            fontSize = 32.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 14.dp)
        )
    }
}

@Composable
private fun GradientTitleHubHeader(
    title: String,
    accentColor: Color,
    isEn: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(172.dp)
            .background(
                Brush.verticalGradient(
                    listOf(accentColor.copy(alpha = 0.90f), accentColor.copy(alpha = 0.35f), SpotifyBlack)
                )
            )
    ) {
        HubTopBarRow(isEn = isEn, onBack = onBack, onShare = onShare)
        Text(
            text = title,
            color = SpotifyWhite,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun CleanDarkHubHeader(
    title: String,
    accentColor: Color,
    isEn: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.22f), SpotifyBlack)))
    ) {
        HubTopBarRow(isEn = isEn, onBack = onBack, onShare = onShare)
        Text(
            text = title,
            color = SpotifyWhite,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun HubTopBarRow(
    isEn: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.42f))
        ) {
            Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, "Back", tint = SpotifyWhite)
        }
        IconButton(
            onClick = onShare,
            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.42f))
        ) {
            Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
        }
    }
}

private fun shareCategoryHub(context: android.content.Context, title: String) {
    val link = "sonify://category/${Uri.encode(title)}"
    runCatching {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "בוא לגלות מוזיקה בקטגוריית $title ב-Sonify:\n$link")
        }, title))
    }
}
