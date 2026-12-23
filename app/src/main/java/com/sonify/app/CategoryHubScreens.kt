@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CategoryHubLayout {
    STANDARD,
    GAMING_HERO,
    ANIME_HERO,
    WORKOUT_CHIPS,
    GRID_SHOWS,
    LIVE_EVENTS,
    MADE_FOR_YOU,
    PODCASTS_HUB,
    UPCOMING_RELEASES,
    WHATS_NEW,
    AUDIOBOOKS_HUB,
    CUSTOM_AI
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
            CustomCategoriesStore.isCustomCategory(category) -> CategoryHubSpec(
                layout = CategoryHubLayout.CUSTOM_AI,
                heroAccentHex = baseAccent,
                subFilters = emptyList(),
                shelves = emptyList()
            )

            category.titleEn.startsWith("POD_CAT::") -> CategoryHubSpec(
                layout = CategoryHubLayout.GRID_SHOWS,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("מומלצים בישראל", "Top in Israel", category.query),
                    CategorySubFilter("פרקים חדשים", "Latest Episodes", "${category.query} חדש"),
                    CategorySubFilter("ראיונות ושיחות", "Interviews & Talks", "${category.query} ראיון")
                ),
                shelves = listOf(
                    CategoryShelfSpec(category.title, category.titleEn.removePrefix("POD_CAT::"), category.query, playlistsMode = true, podcastsOnly = true),
                    CategoryShelfSpec("פרקים מובילים ב${category.title}", "Top Episodes", "${category.query} פרק", playlistsMode = false, podcastsOnly = true)
                )
            )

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
                shelves = emptyList()
            )

            key == "podcasts" -> CategoryHubSpec(
                layout = CategoryHubLayout.PODCASTS_HUB,
                heroAccentHex = 0xFF006450,
                subFilters = emptyList(),
                shelves = emptyList()
            )

            key.contains("upcoming") -> CategoryHubSpec(
                layout = CategoryHubLayout.UPCOMING_RELEASES,
                heroAccentHex = 0xFF3E132B,
                subFilters = emptyList(),
                shelves = emptyList()
            )

            key.contains("what's new") || key.contains("new releases") -> CategoryHubSpec(
                layout = CategoryHubLayout.WHATS_NEW,
                heroAccentHex = baseAccent,
                subFilters = emptyList(),
                shelves = emptyList()
            )

            key.contains("audiobooks") -> CategoryHubSpec(
                layout = CategoryHubLayout.AUDIOBOOKS_HUB,
                heroAccentHex = baseAccent,
                subFilters = emptyList(),
                shelves = emptyList()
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
                    CategoryShelfSpec("פלייליסטים חדשים של אנימה", "New Anime Playlists", "new anime soundtrack 2026 playlist", playlistsMode = true),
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
                    CategorySubFilter("סטנדאפ", "Stand-Up", "סטנדאפ ישראלי מערכונים פודקאסט"),
                    CategorySubFilter("תוכניות בוקר ושיחות", "Morning Shows", "תוכנית בוקר רדיו קומדיה פודקאסט ישראלי")
                ),
                shelves = listOf(
                    CategoryShelfSpec("קומדיה", "Comedy", "פודקאסט קומדיה ישראלי מצחיק", playlistsMode = true, podcastsOnly = true),
                    CategoryShelfSpec("פרקים מצחיקים להאזנה עכשיו", "Funny Episodes Now", "פודקאסט קומדיה ישראלי פרק", playlistsMode = false, podcastsOnly = true)
                )
            )

            key.contains("documentary") || key.contains("educational") -> CategoryHubSpec(
                layout = CategoryHubLayout.GRID_SHOWS,
                heroAccentHex = baseAccent,
                subFilters = listOf(
                    CategorySubFilter("מומלצים בישראל", "Top in Israel", "פודקאסט ישראלי ${category.title}"),
                    CategorySubFilter("מדע והיסטוריה", "Science & History", "פודקאסט ישראלי עושים היסטוריה מדע"),
                    CategorySubFilter("פשע אמיתי ומסתורין", "True Crime", "פודקאסט ישראלי פשע אמיתי דוקומנטרי")
                ),
                shelves = listOf(
                    CategoryShelfSpec(category.title, category.titleEn, "פודקאסט ישראלי ${category.title}", playlistsMode = true, podcastsOnly = true),
                    CategoryShelfSpec("פרקים מובילים", "Top Episodes", "פודקאסט ישראלי ${category.title} פרק", playlistsMode = false, podcastsOnly = true)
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
                val lg = LocalLiquidGlass.current
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .height(188.dp)
                        .clip(RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF000000L or (tag.colorHex and 0x00FFFFFFL)), Color(0xFF141414))
                            )
                        )
                        .then(if (lg.isActive) Modifier.liquidGlassTopBevel(18.dp) else Modifier)
                        .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp, pressedScale = 0.96f) {
                            vm.openSamplesFeedForTag(tag.tagLabel, tag.query)
                        }
                ) {
                    if (art.isNotBlank()) {
                        ArtworkImage(art, tag.tagLabel, Modifier.fillMaxSize(), targetSizePx = 220)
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
// FULL DEDICATED CATEGORY HUB SCREEN (Routes to All Dedicated Spotify Hubs)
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
            MadeForYouHubView(state = state, vm = vm)
            return
        }
        CategoryHubLayout.PODCASTS_HUB -> {
            PodcastsHubView(state = state, vm = vm)
            return
        }
        CategoryHubLayout.UPCOMING_RELEASES -> {
            DetailedUpcomingReleasesScreen(category = hub.category, state = state, vm = vm)
            return
        }
        CategoryHubLayout.WHATS_NEW -> {
            WhatsNewCategoryScreen(category = hub.category, state = state, vm = vm)
            return
        }
        CategoryHubLayout.AUDIOBOOKS_HUB -> {
            AudiobooksHubScreen(category = hub.category, state = state, vm = vm)
            return
        }
        CategoryHubLayout.CUSTOM_AI -> {
            val cid = CustomCategoriesStore.extractCustomId(hub.category).orEmpty()
            CustomAiCategoryHubScreen(customId = cid, state = state, vm = vm)
            return
        }
        else -> Unit
    }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = accentColor)
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        // 1. Dynamic Hero Header
        item(key = "hub_hero") {
            when (hub.layout) {
                CategoryHubLayout.GAMING_HERO -> {
                    GamingHeroHeader(
                        title = title,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title, isEn) }
                    )
                }
                CategoryHubLayout.ANIME_HERO -> {
                    PhotoBannerHeroHeader(
                        title = title,
                        accentColor = accentColor,
                        bannerUrl = hub.heroArtworkUrl,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title, isEn) }
                    )
                }
                CategoryHubLayout.GRID_SHOWS -> {
                    CleanDarkHubHeader(
                        title = title,
                        accentColor = accentColor,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title, isEn) }
                    )
                }
                else -> {
                    GradientTitleHubHeader(
                        title = title,
                        accentColor = accentColor,
                        isEn = isEn,
                        onBack = { vm.closeCategoryHub() },
                        onShare = { shareCategoryHub(context, title, isEn) }
                    )
                }
            }
        }

        // 2. Interactive Sub-Filter Chips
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
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                )
                                .clickable { vm.selectCategorySubFilter(-1) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                str.t("הכל", "All"),
                                color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    itemsIndexed(hub.subFilters, key = { idx, _ -> "sf_$idx" }) { idx, sf ->
                        val sel = hub.selectedSubFilterIndex == idx
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                )
                                .clickable { vm.selectCategorySubFilter(idx) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                sf.label(isEn),
                                color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (state.settings.offlineMode && hub.shelves.isEmpty() && hub.gridShows.isEmpty() && hub.topTracks.isEmpty()) {
            item(key = "hub_offline") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.CloudOff, null, tint = SpotifyGreen, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(str.t("מצב אופליין פעיל", "Offline Mode Active"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            str.t("כבה את מצב האופליין כדי לגלוש בקטגוריית $title.", "Turn off Offline Mode to browse $title."),
                            color = SpotifySubtle,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        } else if (hub.isLoading && hub.shelves.isEmpty() && hub.gridShows.isEmpty() && hub.topTracks.isEmpty()) {
            item(key = "hub_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                }
            }
        } else if (!hub.isLoading && hub.shelves.isEmpty() && hub.gridShows.isEmpty() && hub.topTracks.isEmpty()) {
            item(key = "hub_empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.MusicOff, null, tint = SpotifySubtle, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        str.t("לא נטען תוכן לקטגוריה זו כרגע", "Couldn't load content for this category"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { vm.openCategoryHub(hub.category) },
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("נסה שוב", "Try Again"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 3. 3-Column Spotify Comedy/Podcasts Grid Layout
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
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.fillMaxWidth().aspectRatio(1f), targetSizePx = 220)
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

        // 4. Horizontal Playlist & Mix Shelves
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
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(152.dp), targetSizePx = 260)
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
                    SearchMode.AUDIOBOOKS -> str.t("ספרי אודיו מובילים בעברית", "Top Audiobooks")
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val lime = omniBeatGlassSafeColor(Color(0xFFC8F542))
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
                color = omniBeatGlassSafeColor(Color(0xFF7CA820))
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
            ArtworkImage(bannerUrl, title, Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)), targetSizePx = 540)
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
                    listOf(accentColor.copy(alpha = 0.85f), accentColor.copy(alpha = 0.28f), if (LocalLiquidGlass.current.isActive) Color.Transparent else SpotifyBlack)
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
            .background(Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.24f), if (LocalLiquidGlass.current.isActive) Color.Transparent else SpotifyBlack)))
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
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (lg.isActive) {
            LiquidGlassCircleButton(
                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                contentDescription = "Back",
                onClick = onBack
            )
            LiquidGlassCircleButton(
                icon = Icons.Rounded.Share,
                contentDescription = "Share",
                onClick = onShare
            )
        } else {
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
}

private fun shareCategoryHub(context: android.content.Context, title: String, isEn: Boolean = false) {
    val link = "sonify://category/${Uri.encode(title)}"
    val msg = if (isEn) "Discover $title on Sonify:\n$link" else "בוא לגלות מוזיקה בקטגוריית $title ב-Sonify:\n$link"
    runCatching {
        val chooser = Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
        }, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
