@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.arrcontrol.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.arrcontrol.app.data.*
import com.arrcontrol.app.ui.*
import com.arrcontrol.app.ui.theme.C
import com.arrcontrol.app.ui.theme.Grotesk
import com.arrcontrol.app.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Period

// ======================================================================= platforms & sources
/** Streaming platform, filtered by TMDB watch-provider ids available in Italy. */
data class Platform(val name: String, val providers: String, val logoId: Int, val color: Long)

val PLATFORMS = listOf(
    Platform("Netflix", "8|1796", 8, 0xFFE50914),
    Platform("Prime Video", "119|9", 119, 0xFF1A98FF),
    Platform("Disney+", "337", 337, 0xFF1B3FD6),
    Platform("Apple TV+", "350", 350, 0xFF8E8E93),
    Platform("NOW", "39", 39, 0xFF00B39B),
    Platform("Paramount+", "531", 531, 0xFF0064FF),
)
private val ALL_PROVIDERS = PLATFORMS.joinToString("|") { it.providers }

private data class Source(val title: String, val path: String, val tv: Boolean?)

private fun providerPath(tv: Boolean, providers: String, recent: Boolean): String {
    val base = "/discover/${if (tv) "tv" else "movies"}?watchRegion=IT&watchProviders=${providers.replace("|", "%7C")}"
    if (!recent) return base
    val today = LocalDate.now()
    val from = today.minusDays(if (tv) 90 else 150)
    return if (tv) "$base&firstAirDateGte=$from&firstAirDateLte=$today&sortBy=popularity.desc"
    else "$base&primaryReleaseDateGte=$from&primaryReleaseDateLte=$today&sortBy=popularity.desc"
}

/**
 * Route key → Seerr endpoint. Keys: trending, movies, tv, movies_up, tv_up,
 * p:<platform>:<tv|movie>[:new], new:<tv|movie>, g:<tv|movie>:<genreId>:<name>, rec:<tv|movie>:<tmdbId>.
 */
private fun sourceFor(key: String): Source {
    val parts = key.split(":")
    return when (parts[0]) {
        "movies" -> Source("Film popolari", "/discover/movies", false)
        "tv" -> Source("Serie popolari", "/discover/tv", true)
        "movies_up" -> Source("Prossimamente al cinema", "/discover/movies/upcoming", false)
        "tv_up" -> Source("Serie in arrivo", "/discover/tv/upcoming", true)
        "p" -> {
            val p = PLATFORMS[parts[1].toInt()]
            val tv = parts[2] == "tv"
            val recent = parts.getOrNull(3) == "new"
            Source(if (recent) "Novità su ${p.name}" else p.name, providerPath(tv, p.providers, recent), tv)
        }
        "new" -> {
            val tv = parts[1] == "tv"
            Source(if (tv) "Serie appena arrivate in streaming" else "Film appena arrivati in streaming", providerPath(tv, ALL_PROVIDERS, true), tv)
        }
        "g" -> {
            val tv = parts[1] == "tv"
            Source(parts.drop(3).joinToString(":") + if (tv) " · Serie" else " · Film", "/discover/${if (tv) "tv" else "movies"}/genre/${parts[2]}", tv)
        }
        "rec" -> {
            val tv = parts[1] == "tv"
            Source("Potrebbe piacerti anche", "/${if (tv) "tv" else "movie"}/${parts[2]}/recommendations", tv)
        }
        else -> Source("Di tendenza", "/discover/trending", null)
    }
}

fun seerrStatusStyle(status: Int?): Triple<String, Color, Color>? = when (status) {
    2 -> Triple("Richiesto · in attesa", C.Warn, C.WarnBg)
    3 -> Triple("Richiesto · in lavorazione", C.Info, C.InfoBg)
    4 -> Triple("Parzialmente disponibile", C.Ok, C.OkBg)
    5 -> Triple("Disponibile", C.Ok, C.OkBg)
    6 -> Triple("In blacklist", C.Err, C.ErrBg)
    else -> null
}

private fun statusIcon(status: Int?): Pair<ImageVector, Color>? = when (status) {
    2 -> Icons.Rounded.Schedule to C.Warn
    3 -> Icons.Rounded.Download to C.Info
    4 -> Icons.Rounded.Check to C.Warn
    5 -> Icons.Rounded.Check to C.Ok
    6 -> Icons.Rounded.Block to C.Err
    else -> null
}

private fun itemKey(i: DiscoverItem) = "${if (i.tv) "tv" else "mv"}/${i.tmdbId}"

private fun NavController.openItem(i: DiscoverItem, from: String?) = navigate(Routes.discoverItem(i.tv, i.tmdbId, from))

// ======================================================================= "Guarda in salotto"
/** Returns an action that turns on the LG TV and opens Plex/Jellyfin, or null if no TV is configured. */
@Composable
fun rememberWatchOnTv(vm: AppViewModel): ((String, String?) -> Unit)? {
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    if (!vm.settings.tvConfigured) return null
    return { title, mediaUrl ->
        val s = vm.settings
        val (app, name) = LgTv.appFor(s, mediaUrl)
        toast("Collego la TV del salotto…")
        scope.launch {
            runCatching { LgTv.watch(s, app, title) { k -> vm.update { it.copy(tvKey = k) } } }
                .onSuccess { toast("$name aperto sulla TV · cerca \"$title\"") }
                .onFailure { toast(friendlyError(it)) }
        }
    }
}

// ======================================================================= Scopri (home)
@Composable
fun DiscoverScreen(vm: AppViewModel, nav: NavController) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Scopri", ServiceType.SEERR, nav)
    var platTv by rememberSaveable { mutableStateOf(true) }
    var genreTv by rememberSaveable { mutableStateOf(false) }
    val logos = rememberLoader(api) { api.providerLogos() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp).padding(top = 12.dp)) {
                ScreenTitle("Scopri", "Seerr · novità, tendenze e piattaforme", C.Purple) {
                    IconBtn(Icons.Rounded.Search, "Cerca", { nav.navigate(Routes.discoverSearch("")) })
                }
            }
        }
        item { FeaturedRow(api, nav) }
        item { PlatformStrip(logos.data.orEmpty()) { i -> nav.navigate(Routes.discoverList("p:$i:${if (platTv) "tv" else "movie"}")) } }
        item { DiscoverRow(api, nav, "trending") }
        item { DiscoverRow(api, nav, "movies") }
        item { DiscoverRow(api, nav, "tv") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Generi", style = T.h3.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                    Chip("Film", !genreTv) { genreTv = false }
                    Chip("Serie", genreTv) { genreTv = true }
                }
                GenreStrip(api, genreTv) { g -> nav.navigate(Routes.discoverList("g:${if (genreTv) "tv" else "movie"}:${g.id}:${g.name}")) }
            }
        }
        item { DiscoverRow(api, nav, "movies_up") }
        item { DiscoverRow(api, nav, "tv_up") }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sulle piattaforme", style = T.h2.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Serie TV", platTv) { platTv = true }
                    Chip("Film", !platTv) { platTv = false }
                }
            }
        }
        item(key = "new-$platTv") { DiscoverRow(api, nav, "new:${if (platTv) "tv" else "movie"}") }
        PLATFORMS.forEachIndexed { i, p ->
            item(key = "plat$i-$platTv") {
                DiscoverRow(api, nav, "p:$i:${if (platTv) "tv" else "movie"}", platform = p, logo = logos.data?.get(p.logoId))
            }
        }
    }
}

@Composable
private fun FeaturedRow(api: SeerrApi, nav: NavController) {
    val data = rememberLoader(api, "featured") { api.discover("/discover/trending", null) }
    val list = data.data?.items.orEmpty().filter { it.backdrop != null }.take(10)
    if (data.data == null) {
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(20.dp)).shimmer())
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { itemKey(it) }) { it ->
            Box(
                Modifier.width(310.dp).height(180.dp).clip(RoundedCornerShape(20.dp)).background(C.Surface)
                    .clickable { nav.openItem(it, null) },
            ) {
                Poster(it.backdrop, it.title, Modifier.fillMaxSize(), radius = 0.dp)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x0007080B), 0.45f to Color(0x3307080B), 1f to Color(0xEE07080B))))
                Column(Modifier.align(Alignment.BottomStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(if (it.tv) "SERIE" else "FILM", C.Text, Color(0x99000000))
                        it.rating?.let { r -> Pill("★ ${"%.1f".format(r)}", C.Gold, Color(0x99000000)) }
                        seerrStatusStyle(it.status)?.let { (t, fg, bg) -> Pill(t, fg, bg) }
                    }
                    Text(it.title, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 24.sp, color = C.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PlatformLogo(p: Platform, logo: String?, size: Int) {
    val shape = RoundedCornerShape((size / 4).dp)
    Box(
        Modifier.size(size.dp).clip(shape).background(Color(p.color)).border(1.dp, C.Border, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(p.name.take(1), color = Color.White, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = (size / 2).sp)
        if (logo != null) AsyncImage(logo, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun PlatformStrip(logos: Map<Int, String>, onClick: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(PLATFORMS) { i, p ->
            Column(
                Modifier.width(72.dp).clip(RoundedCornerShape(12.dp)).clickable { onClick(i) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlatformLogo(p, logos[p.logoId], 64)
                Text(p.name, style = T.tiny.copy(color = C.Text2, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val genreColors = listOf(0xFF7A2E3A, 0xFF2E4A7A, 0xFF2E7A5E, 0xFF6A4A1E, 0xFF5A2E7A, 0xFF1E5A6A, 0xFF7A5A2E, 0xFF3A3A6A)

@Composable
private fun GenreStrip(api: SeerrApi, tv: Boolean, onClick: (Genre) -> Unit) {
    val genres = rememberLoader(api, "genres", tv) { api.genres(tv) }
    val list = genres.data
    if (list == null) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { Box(Modifier.width(150.dp).height(84.dp).clip(RoundedCornerShape(16.dp)).shimmer()) }
        }
        return
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(list, key = { _, g -> g.id }) { i, g ->
            Box(
                Modifier.width(150.dp).height(84.dp).clip(RoundedCornerShape(16.dp)).background(Color(genreColors[i % genreColors.size]))
                    .clickable { onClick(g) },
            ) {
                if (g.backdrop != null) AsyncImage(g.backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.55f)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(genreColors[i % genreColors.size]).copy(alpha = 0.85f), Color.Transparent))))
                Text(g.name, color = Color.White, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp), maxLines = 2)
            }
        }
    }
}

@Composable
private fun RowSkeleton() {
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(4) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.width(116.dp).height(174.dp).clip(RoundedCornerShape(12.dp)).shimmer())
                Box(Modifier.width(90.dp).height(10.dp).clip(RoundedCornerShape(4.dp)).shimmer())
            }
        }
    }
}

@Composable
private fun DiscoverRow(api: SeerrApi, nav: NavController, key: String, platform: Platform? = null, logo: String? = null, titleOverride: String? = null) {
    val src = remember(key) { sourceFor(key) }
    val data = rememberLoader(api, key) { api.discover(src.path, src.tv) }
    if (data.data?.items?.isEmpty() == true) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { nav.navigate(Routes.discoverList(key)) }.padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (platform != null) PlatformLogo(platform, logo, 28)
            Text(titleOverride ?: src.title, style = T.h3.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Vedi tutti", color = C.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Rounded.ArrowForwardIos, null, tint = C.Accent, modifier = Modifier.size(11.dp))
        }
        val items = data.data?.items
        when {
            items == null && data.error != null ->
                Text(data.error!!, style = T.small, modifier = Modifier.padding(horizontal = 16.dp).clickable { data.refresh() })
            items == null -> RowSkeleton()
            else -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { itemKey(it) }) { it ->
                    val from = "$key|${itemKey(it)}"
                    PosterCard(it, Modifier.width(116.dp), showType = src.tv == null, sharedKey = from) { nav.openItem(it, from) }
                }
            }
        }
    }
}

@Composable
private fun PosterCard(it: DiscoverItem, modifier: Modifier, showType: Boolean, sharedKey: String? = null, sub: String? = null, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Poster(it.poster, it.title, Modifier.fillMaxSize().sharedPoster(sharedKey), radius = 12.dp, titleSize = 11)
            if (showType) Pill(if (it.tv) "SERIE" else "FILM", C.Text, Color(0xAA000000), Modifier.align(Alignment.TopStart).padding(6.dp))
            statusIcon(it.status)?.let { (icon, color) ->
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Color(0xCC000000)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = color, modifier = Modifier.size(15.dp)) }
            }
        }
        Text(it.title, style = T.small.copy(color = C.Text, fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
        Text(
            sub ?: listOfNotNull(it.year.takeIf { y -> y > 0 }?.toString(), it.rating?.let { r -> "★ ${"%.1f".format(r)}" }).joinToString(" · ").ifBlank { " " },
            style = T.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// ======================================================================= full list (infinite grid)
@Composable
fun DiscoverListScreen(vm: AppViewModel, nav: NavController, initialKey: String) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Scopri", ServiceType.SEERR, nav)
    var key by rememberSaveable { mutableStateOf(initialKey) }
    val parts = key.split(":")
    val platform = if (parts[0] == "p") PLATFORMS.getOrNull(parts[1].toIntOrNull() ?: -1) else null
    val src = remember(key) { sourceFor(key) }
    val logos = rememberLoader(api) { api.providerLogos() }

    val items = remember(key) { mutableStateListOf<DiscoverItem>() }
    var page by remember(key) { mutableIntStateOf(0) }
    var total by remember(key) { mutableIntStateOf(1) }
    var loading by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val grid = remember(key) { LazyGridState() }

    fun loadMore() {
        if (loading || page >= total) return
        loading = true
        scope.launch {
            runCatching { api.discover(src.path, src.tv, page + 1) }
                .onSuccess { p ->
                    val seen = items.map { itemKey(it) }.toHashSet()
                    items.addAll(p.items.filter { itemKey(it) !in seen })
                    page++
                    total = p.totalPages.coerceAtMost(100)
                    error = null
                }
                .onFailure { error = friendlyError(it) }
            loading = false
        }
    }
    LaunchedEffect(key) { loadMore() }
    val nearEnd by remember(grid) {
        derivedStateOf { val l = grid.layoutInfo; l.totalItemsCount > 0 && (l.visibleItemsInfo.lastOrNull()?.index ?: 0) >= l.totalItemsCount - 10 }
    }
    LaunchedEffect(nearEnd, page) { if (nearEnd && page > 0 && error == null) loadMore() }

    LazyVerticalGrid(
        GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), state = grid,
        contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BackHeader(src.title, if (platform != null || parts[0] == "new") "Disponibili in Italia" else "Scopri · Seerr", { nav.popBackStack() }, C.Purple) {
                    if (platform != null) PlatformLogo(platform, logos.data?.get(platform.logoId), 40)
                }
                if (platform != null) {
                    val recent = parts.getOrNull(3) == "new"
                    val suffix = if (recent) ":new" else ""
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Serie TV", parts[2] == "tv") { key = "p:${parts[1]}:tv$suffix" }
                        Chip("Film", parts[2] != "tv") { key = "p:${parts[1]}:movie$suffix" }
                        Spacer(Modifier.width(6.dp))
                        Chip("Popolari", !recent) { key = "p:${parts[1]}:${parts[2]}" }
                        Chip("Novità", recent) { key = "p:${parts[1]}:${parts[2]}:new" }
                    }
                }
            }
        }
        items(items, key = { itemKey(it) }) { it ->
            val from = "list|${itemKey(it)}"
            PosterCard(it, Modifier.fillMaxWidth(), showType = src.tv == null, sharedKey = from) { nav.openItem(it, from) }
        }
        if (loading && items.isEmpty()) items(9) { Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).shimmer()) }
        else if (loading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
        error?.let { e -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(e) { error = null; loadMore() } } }
        if (!loading && error == null && page > 0 && items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Nessun titolo trovato.", style = T.small, modifier = Modifier.padding(vertical = 24.dp))
        }
    }
}

// ======================================================================= shared bits
@Composable
private fun LoadingPage(title: String, nav: NavController, error: String?, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BackHeader(title, "Scopri", { nav.popBackStack() }, C.Purple)
        if (error != null) ErrorBox(error, retry)
        else {
            Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(20.dp)).shimmer())
            repeat(3) { Box(Modifier.fillMaxWidth(if (it == 2) 0.6f else 1f).height(14.dp).clip(RoundedCornerShape(6.dp)).shimmer()) }
        }
    }
}

@Composable
private fun PersonBubble(name: String, photo: String?, sub: String?, onClick: () -> Unit) {
    Column(Modifier.width(84.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(C.Surface2), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Person, null, tint = C.Dim, modifier = Modifier.size(32.dp))
            if (photo != null) AsyncImage(photo, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(name, style = T.tiny.copy(color = C.Text, fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
        sub?.let { r -> Text(r, style = T.tiny.copy(fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

// ======================================================================= detail
@Composable
fun DiscoverDetailScreen(vm: AppViewModel, nav: NavController, tv: Boolean, tmdbId: Int, from: String?) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Scopri", ServiceType.SEERR, nav)
    val d = rememberLoader(api, tv, tmdbId) { api.details(tv, tmdbId) }
    val uri = LocalUriHandler.current
    val watchTv = rememberWatchOnTv(vm)
    var showReq by remember { mutableStateOf(false) }
    var seasonsOpen by remember { mutableStateOf(false) }
    val x = d.data ?: return LoadingPage(if (tv) "Serie" else "Film", nav, d.error) { d.refresh() }
    val it = x.item
    val art = rememberArtColors(it.poster)
    val accent by animateColorAsState(art?.accent ?: C.Purple, tween(500), label = "accent")
    val tint by animateColorAsState(art?.tint ?: C.Bg, tween(700), label = "tint")
    val onAccent = art?.onAccent ?: C.OnAccent
    val canOpen = it.arrId != null && it.status in 3..5 && (if (tv) vm.services.sonarr != null else vm.services.radarr != null)
    val canRequest = it.status == null || (tv && it.status == 4)
    val available = it.status == 4 || it.status == 5
    val openLib = { nav.navigate(if (tv) Routes.show(it.arrId!!) else Routes.movie(it.arrId!!)) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tint, 0.55f to C.Bg))) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(390.dp)) {
                    Poster(it.backdrop ?: it.poster, "", Modifier.fillMaxWidth().height(290.dp), radius = 0.dp)
                    Box(Modifier.fillMaxWidth().height(291.dp).background(Brush.verticalGradient(0f to Color(0x8807080B), 0.4f to Color(0x2207080B), 1f to tint)))
                    Box(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Indietro", { nav.popBackStack() }, bg = Color(0x88000000))
                    }
                    Row(
                        Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Poster(it.poster, it.title, Modifier.width(116.dp).height(174.dp).sharedPoster(from ?: "x|${itemKey(it)}"), radius = 14.dp)
                        Column(Modifier.weight(1f).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                listOfNotNull(if (tv) "Serie" else "Film", it.year.takeIf { y -> y > 0 }?.toString()).joinToString(" · ").uppercase(),
                                style = T.label.copy(color = accent),
                            )
                            Text(it.title, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 28.sp, color = C.Text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            if (x.genres.isNotEmpty()) Text(x.genres.take(3).joinToString(" · "), style = T.small.copy(color = C.Text2), maxLines = 1)
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        seerrStatusStyle(it.status)?.let { (t, fg, bg) -> Pill("● $t", fg, bg) }
                        it.rating?.let { r -> Pill("★ ${"%.1f".format(r)}", C.Gold, C.Surface) }
                        if (tv) x.seasons?.let { s -> Pill(if (s == 1) "1 stagione" else "$s stagioni", C.Text, C.Surface) }
                        x.runtime?.takeIf { r -> r > 0 }?.let { r -> Pill(if (tv) "~$r min/ep" else Fmt.runtime(r), C.Text, C.Surface) }
                        x.network?.let { n -> Pill(n, C.Text2, C.Surface) }
                        x.releaseDate?.let { r -> Pill(Fmt.date(r), C.Text2, C.Surface) }
                    }
                    // main actions
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        when {
                            canRequest -> PrimaryButton(if (it.status == 4) "Richiedi il resto" else "Richiedi", { showReq = true }, Modifier.weight(1f), icon = Icons.Rounded.Add, color = accent, fg = onAccent)
                            canOpen -> PrimaryButton("Apri in libreria", openLib, Modifier.weight(1f), icon = Icons.Rounded.FolderOpen, color = accent, fg = onAccent)
                            else -> PrimaryButton(seerrStatusStyle(it.status)?.first ?: "Richiesto", {}, Modifier.weight(1f), enabled = false)
                        }
                        x.trailer?.let { t -> SecondaryButton("Trailer", { runCatching { uri.openUri(t) } }, Modifier.weight(1f), icon = Icons.Rounded.PlayArrow) }
                    }
                    if (available && (x.mediaUrl != null || watchTv != null)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        x.mediaUrl?.let { u -> SecondaryButton("Guarda ora", { runCatching { uri.openUri(u) } }, Modifier.weight(1f), icon = Icons.Rounded.PlayCircle) }
                        watchTv?.let { w -> SecondaryButton("Guarda in salotto", { w(it.title, x.mediaUrl) }, Modifier.weight(1f), icon = Icons.Rounded.Tv) }
                    }
                    if (canRequest && canOpen) SecondaryButton("Apri in libreria", openLib, Modifier.fillMaxWidth(), icon = Icons.Rounded.FolderOpen)
                    x.tagline?.let { t -> Text("“$t”", style = T.body.copy(color = C.Text, fontStyle = FontStyle.Italic)) }
                    if (it.overview.isNotBlank()) Text(it.overview, style = T.body.copy(color = C.Text2, lineHeight = 21.sp))
                    if (x.directors.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (tv) "Ideata da" else "Regia", style = T.small, modifier = Modifier.align(Alignment.CenterVertically))
                        x.directors.forEach { p -> Chip(p.name, false) { nav.navigate(Routes.discoverPerson(p.id)) } }
                    }
                    if (x.providers.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("In streaming in Italia", style = T.h3)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            x.providers.forEach { p ->
                                Row(
                                    Modifier.clip(RoundedCornerShape(12.dp)).background(C.Surface).border(1.dp, C.Border, RoundedCornerShape(12.dp)).padding(6.dp).padding(end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(C.Surface2)) {
                                        if (p.logo != null) AsyncImage(p.logo, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    }
                                    Text(p.name, style = T.small.copy(color = C.Text, fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                    }
                    x.collection?.let { c ->
                        Box(
                            Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(18.dp)).background(C.Surface)
                                .clickable { nav.navigate(Routes.discoverCollection(c.id)) },
                        ) {
                            Poster(c.backdrop ?: c.poster, "", Modifier.fillMaxSize(), radius = 0.dp)
                            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xEE07080B), Color(0x5507080B)))))
                            Column(Modifier.align(Alignment.CenterStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("FA PARTE DI", style = T.label.copy(color = accent))
                                Text(c.name, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = C.Text, maxLines = 2)
                                Text("Vedi la saga →", style = T.small.copy(color = C.Text2))
                            }
                        }
                    }
                    if (tv && x.seasonList.isNotEmpty()) Panel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { seasonsOpen = !seasonsOpen }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Stagioni", style = T.bodyStrong, modifier = Modifier.weight(1f))
                            Text("${x.seasonList.count { s -> s.status == 5 }}/${x.seasonList.size} disponibili", style = T.small)
                            Icon(if (seasonsOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = C.Muted)
                        }
                        if (seasonsOpen) x.seasonList.forEach { s ->
                            HorizontalDivider(color = C.Divider)
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(s.name, style = T.body.copy(fontSize = 13.sp))
                                    Text(listOfNotNull("${s.episodes} episodi", s.year).joinToString(" · "), style = T.tiny)
                                }
                                seerrStatusStyle(s.status)?.let { (t, fg, bg) -> Pill(t.substringBefore(" ·"), fg, bg) }
                            }
                        }
                    }
                }
            }
            if (x.cast.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cast", style = T.h3, modifier = Modifier.padding(horizontal = 16.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(x.cast) { c -> PersonBubble(c.name, c.photo, c.role) { nav.navigate(Routes.discoverPerson(c.id)) } }
                    }
                }
            }
            item { DiscoverRow(api, nav, "rec:${if (tv) "tv" else "movie"}:$tmdbId") }
        }
    }

    if (showReq) SeerrRequestSheet(api, tv, it.tmdbId, it.title, it.year, onDismiss = { showReq = false }) { showReq = false; d.refresh() }
}

// ======================================================================= person
private fun departmentLabel(d: String?) = when (d) {
    "Acting" -> "Recitazione"; "Directing" -> "Regia"; "Writing" -> "Sceneggiatura"; "Production" -> "Produzione"
    "Sound" -> "Musica e suono"; "Camera" -> "Fotografia"; "Editing" -> "Montaggio"; null -> null; else -> d
}

@Composable
fun PersonScreen(vm: AppViewModel, nav: NavController, id: Int) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Scopri", ServiceType.SEERR, nav)
    val d = rememberLoader(api, "person", id) { api.person(id) }
    val p = d.data ?: return LoadingPage("Persona", nav, d.error) { d.refresh() }
    var bioOpen by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(if (p.cast.isEmpty()) 1 else 0) }
    val list = if (tab == 0) p.cast else p.crew
    val cols = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 125).coerceIn(3, 8)
    val knownFor = remember(p) { (p.cast + p.crew).distinctBy { itemKey(it) }.sortedByDescending { it.popularity }.take(12) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { Box(Modifier.statusBarsPadding().padding(top = 12.dp)) { BackHeader(p.name, departmentLabel(p.department) ?: "Persona", { nav.popBackStack() }, C.Purple) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.width(120.dp).height(170.dp).clip(RoundedCornerShape(16.dp)).background(C.Surface2), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Person, null, tint = C.Dim, modifier = Modifier.size(48.dp))
                    if (p.photo != null) AsyncImage(p.photo, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.birthday?.let { b ->
                        val age = runCatching { Period.between(LocalDate.parse(b), p.deathday?.let { LocalDate.parse(it) } ?: LocalDate.now()).years }.getOrNull()
                        InfoLine("Nascita", Fmt.date(b) + (if (p.deathday == null && age != null) " · $age anni" else ""))
                    }
                    p.deathday?.let { InfoLine("Morte", Fmt.date(it)) }
                    p.place?.let { InfoLine("Luogo", it) }
                    InfoLine("Titoli", "${p.cast.size} come interprete" + if (p.crew.isNotEmpty()) " · ${p.crew.size} dietro le quinte" else "")
                }
            }
        }
        if (p.bio.isNotBlank()) item {
            Column(Modifier.clickable { bioOpen = !bioOpen }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.bio, style = T.body.copy(color = C.Text2, lineHeight = 21.sp), maxLines = if (bioOpen) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
                Text(if (bioOpen) "Mostra meno" else "Mostra tutto", color = C.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (knownFor.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Noto per", style = T.h3)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(knownFor, key = { itemKey(it) }) { it ->
                        val from = "known|${itemKey(it)}"
                        PosterCard(it, Modifier.width(110.dp), showType = true, sharedKey = from) { nav.openItem(it, from) }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Filmografia", style = T.h3, modifier = Modifier.weight(1f))
                if (p.cast.isNotEmpty() && p.crew.isNotEmpty()) {
                    Chip("Interprete", tab == 0) { tab = 0 }
                    Chip("Dietro le quinte", tab == 1) { tab = 1 }
                }
            }
        }
        list.take(90).chunked(cols).forEach { row ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { it ->
                        val from = "pf|${itemKey(it)}"
                        PosterCard(it, Modifier.weight(1f), showType = true, sharedKey = from,
                            sub = listOfNotNull(it.year.takeIf { y -> y > 0 }?.toString(), it.role).joinToString(" · ").ifBlank { null }) { nav.openItem(it, from) }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Column {
        Text(k.uppercase(), style = T.label.copy(fontSize = 10.sp))
        Text(v, style = T.body.copy(fontSize = 13.sp))
    }
}

// ======================================================================= collection (saga)
@Composable
fun CollectionScreen(vm: AppViewModel, nav: NavController, id: Int) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Scopri", ServiceType.SEERR, nav)
    val d = rememberLoader(api, "coll", id) { api.collection(id) }
    val c = d.data ?: return LoadingPage("Saga", nav, d.error) { d.refresh() }
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<String?>(null) }
    val missing = c.parts.filter { it.status == null }
    val have = c.parts.count { it.status == 5 }
    val art = rememberArtColors(c.poster)
    val accent = art?.accent ?: C.Purple

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Hero(c.backdrop ?: c.poster, c.name, 300.dp, { nav.popBackStack() }) {
                Text("SAGA · ${c.parts.size} FILM", style = T.label.copy(color = accent))
                Text(c.name, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 30.sp, color = C.Text)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("$have disponibili", C.Ok, C.OkBg)
                    if (missing.isNotEmpty()) Pill("${missing.size} da richiedere", C.Warn, C.WarnBg)
                    val pending = c.parts.size - have - missing.size
                    if (pending > 0) Pill("$pending in corso", C.Info, C.InfoBg)
                }
                if (c.overview.isNotBlank()) Text(c.overview, style = T.body.copy(color = C.Text2, lineHeight = 21.sp))
                if (missing.isNotEmpty()) PrimaryButton(progress ?: "Richiedi tutta la saga (${missing.size})", {
                    scope.launch {
                        var ok = 0
                        missing.forEachIndexed { i, m ->
                            progress = "Richiedo ${i + 1}/${missing.size}…"
                            if (runCatching { api.request(m.tmdbId, false, null, null, null) }.isSuccess) ok++
                        }
                        progress = null
                        toast(if (ok == missing.size) "Richiesti $ok film di ${c.name}" else "Richiesti $ok film su ${missing.size}")
                        d.refresh()
                    }
                }, Modifier.fillMaxWidth(), icon = Icons.Rounded.LibraryAdd, enabled = progress == null, color = accent, fg = art?.onAccent ?: C.OnAccent)
            }
        }
        items(c.parts, key = { itemKey(it) }) { m ->
            Panel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), onClick = { nav.openItem(m, "coll|${itemKey(m)}") }, padding = PaddingValues(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Poster(m.poster, m.title, Modifier.width(64.dp).height(96.dp).sharedPoster("coll|${itemKey(m)}"), radius = 12.dp, titleSize = 10)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(m.title, style = T.bodyStrong.copy(fontSize = 15.sp))
                        Text(listOfNotNull(m.year.takeIf { it > 0 }?.toString() ?: "Inedito", m.rating?.let { "★ ${"%.1f".format(it)}" }).joinToString(" · "), style = T.small)
                        seerrStatusStyle(m.status)?.let { (t, fg, bg) -> Pill(t, fg, bg) } ?: Pill("Non richiesto", C.Muted, C.Surface2)
                    }
                }
            }
        }
    }
}

// ======================================================================= unified search
@Composable
fun DiscoverSearchScreen(vm: AppViewModel, nav: NavController, initial: String) {
    val api = vm.services.seerr ?: return NotConfiguredScreen("Cerca", ServiceType.SEERR, nav)
    var term by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf(initial.trim()) }
    LaunchedEffect(term) { delay(450); query = term.trim() }
    val res = rememberLoader(api, query) { if (query.length < 2) null else api.searchAll(query) }

    LazyVerticalGrid(
        GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BackHeader("Cerca", "Film, serie e persone · Seerr", { nav.popBackStack() }, C.Purple)
                SearchField(term, { term = it }, "Titolo, attore, regista…", onSearch = { query = term.trim() })
            }
        }
        val r = res.data
        if (r != null && r.people.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Persone", style = T.h3)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(r.people, key = { it.id }) { p -> PersonBubble(p.name, p.photo, p.knownFor) { nav.navigate(Routes.discoverPerson(p.id)) } }
                }
            }
        }
        if (r != null && r.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Titoli", style = T.h3) }
        if (r == null && res.loading && query.length >= 2) items(6) { Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).shimmer()) }
        res.error?.let { e -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(e) { res.refresh() } } }
        items(r?.items.orEmpty(), key = { itemKey(it) }) { it ->
            val from = "search|${itemKey(it)}"
            PosterCard(it, Modifier.fillMaxWidth(), showType = true, sharedKey = from) { nav.openItem(it, from) }
        }
        if (r != null && r.items.isEmpty() && r.people.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Nessun risultato per \"$query\".", style = T.small, modifier = Modifier.padding(vertical = 24.dp))
        }
    }
}

// ======================================================================= share → title
private val NOISE = listOf(
    "official trailer", "trailer ufficiale", "trailer italiano", "official teaser", "teaser trailer", "final trailer",
    "trailer", "teaser", "official", "ufficiale", "sub ita", "ita", "hd", "4k", "on letterboxd", "letterboxd", "check out", "watch",
)

private fun cleanShare(raw: String): String {
    var t = raw.replace(Regex("""https?://\S+"""), " ").substringBefore("|")
    t = t.replace(Regex("""\[[^\]]*]|\([^)]*\)"""), " ")
    NOISE.forEach { n -> t = t.replace(Regex("""(?i)(?<![\p{L}\d])${Regex.escape(n)}(?![\p{L}\d])"""), " ") }
    return t.replace(Regex("""\s+"""), " ").trim().trim(':', '-', '–', '—', '·', ',', '.', ' ')
}

private suspend fun resolveShare(svc: Services, text: String): String {
    val api = svc.seerr
    Regex("""themoviedb\.org/(movie|tv)/(\d+)""").find(text)?.let { m ->
        return if (api != null) Routes.discoverItem(m.groupValues[1] == "tv", m.groupValues[2].toInt(), null) else Routes.add("movie", cleanShare(text))
    }
    Regex("""\b(tt\d{6,9})\b""").find(text)?.let { m ->
        val id = m.groupValues[1]
        api?.let { a -> runCatching { a.findImdb(id) }.getOrNull()?.let { return Routes.discoverItem(it.tv, it.tmdbId, null) } }
        runCatching { svc.radarr?.lookup("imdb:$id")?.firstOrNull()?.raw?.i("tmdbId") }.getOrNull()?.takeIf { it > 0 }?.let {
            return if (api != null) Routes.discoverItem(false, it, null) else Routes.add("movie", "tmdb:$it")
        }
        runCatching { svc.sonarr?.lookup("imdb:$id")?.firstOrNull()?.raw?.i("tmdbId") }.getOrNull()?.takeIf { it > 0 }?.let {
            if (api != null) return Routes.discoverItem(true, it, null)
        }
    }
    var q = cleanShare(text)
    // Letterboxd: the title is in the url slug (boxd.it short links redirect there)
    val lb = Regex("""https?://(boxd\.it|(?:www\.)?letterboxd\.com)/\S+""").find(text)?.value
    if (lb != null && (q.isBlank() || "letterboxd" in text.lowercase())) {
        val finalUrl = if ("boxd.it" in lb) runCatching {
            withContext(Dispatchers.IO) { Http.base.newCall(okhttp3.Request.Builder().url(lb).head().build()).execute().use { it.request.url.toString() } }
        }.getOrNull() else lb
        Regex("""/film/([^/?#]+)""").find(finalUrl.orEmpty())?.groupValues?.get(1)?.let { slug ->
            q = slug.replace(Regex("""-\d{4}$"""), "").replace('-', ' ')
        }
    }
    return if (api != null) Routes.discoverSearch(q) else Routes.add("movie", q)
}

@Composable
fun ShareScreen(vm: AppViewModel, nav: NavController, text: String) {
    LaunchedEffect(text) {
        val target = runCatching { resolveShare(vm.services, text) }.getOrElse { Routes.discoverSearch(cleanShare(text)) }
        nav.navigate(target) { popUpTo(Routes.SHARE_PATTERN) { inclusive = true } }
    }
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = C.Purple, strokeWidth = 3.dp)
        Spacer(Modifier.height(16.dp))
        Text("Cerco il titolo condiviso…", style = T.h3)
        Text(text.take(140), style = T.small, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

// ======================================================================= request sheet (shared)
@Composable
fun SeerrRequestSheet(api: SeerrApi, tv: Boolean, tmdbId: Int, title: String, year: Int, onDismiss: () -> Unit, onDone: () -> Unit) {
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val target = rememberLoader(api, tv) { runCatching { api.target(tv) }.getOrNull() }
    val seasons = rememberLoader(api, "req-seasons", tv, tmdbId) { if (tv) runCatching { api.details(true, tmdbId).seasonList }.getOrDefault(emptyList()) else emptyList() }
    val chosen = remember { mutableStateListOf<Int>() }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(seasons.data) {
        val l = seasons.data ?: return@LaunchedEffect
        if (!initialized) { chosen.addAll(l.filter { it.status == null }.map { it.number }); initialized = true }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Surface) {
        val tg = target.data
        var profile by remember(tg) { mutableStateOf(tg?.profiles?.firstOrNull { it.id == tg.defProfile } ?: tg?.profiles?.firstOrNull()) }
        var root by remember(tg) { mutableStateOf(tg?.roots?.firstOrNull { it.path == tg.defRoot } ?: tg?.roots?.firstOrNull()) }
        var sending by remember { mutableStateOf(false) }
        val seasonList = seasons.data.orEmpty()
        val requestable = seasonList.filter { it.status == null }
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title + if (year > 0) " ($year)" else "", style = T.h2)
            if (tv && seasonList.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Stagioni", style = T.small, modifier = Modifier.weight(1f))
                    val all = requestable.isNotEmpty() && chosen.size == requestable.size
                    Text(if (all) "Nessuna" else "Tutte", color = C.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { chosen.clear(); if (!all) chosen.addAll(requestable.map { it.number }) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    seasonList.forEach { s ->
                        val st = seerrStatusStyle(s.status)
                        if (st != null) Pill("S${s.number} · ${st.first.substringBefore(" ·")}", st.second, st.third, Modifier.height(36.dp).wrapContentHeight())
                        else Chip("S${s.number}" + if (s.number in chosen) " ✓" else "", s.number in chosen) {
                            if (s.number in chosen) chosen.remove(s.number) else chosen.add(s.number)
                        }
                    }
                }
            } else if (tv && seasons.loading) {
                Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(18.dp)).shimmer())
            }
            if (tg != null) {
                Text("Profilo qualità · ${tg.serverName}", style = T.small)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tg.profiles.forEach { p -> Chip(p.name, profile?.id == p.id) { profile = p } }
                }
                Text("Cartella", style = T.small)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tg.roots.forEach { r -> Chip(r.path + (r.free?.let { " · ${Fmt.bytes(it)} liberi" } ?: ""), root?.path == r.path) { root = r } }
                }
            } else if (!target.loading) {
                Text("Verranno usati profilo e cartella predefiniti di Seerr.", style = T.small)
            }
            val seasonsOk = !tv || seasonList.isEmpty() || chosen.isNotEmpty()
            PrimaryButton(if (sending) "Invio…" else if (tv && chosen.isNotEmpty()) "Richiedi ${chosen.size} stagion${if (chosen.size == 1) "e" else "i"}" else "Richiedi su Seerr", {
                sending = true
                scope.launch {
                    runCatching {
                        api.request(tmdbId, tv = tv, target = tg, profileId = profile?.id, root = root?.path,
                            seasons = if (tv && seasonList.isNotEmpty()) chosen.sorted() else null)
                    }.onSuccess { st ->
                        toast(if (st == 2) "$title richiesto e approvato" else "$title richiesto · in attesa di approvazione")
                        onDone()
                    }.onFailure { toast(friendlyError(it)) }
                    sending = false
                }
            }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, color = C.Purple, enabled = !sending && tmdbId > 0 && seasonsOk)
        }
    }
}
