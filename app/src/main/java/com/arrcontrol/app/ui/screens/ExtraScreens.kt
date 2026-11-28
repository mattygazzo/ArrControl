@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.arrcontrol.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.arrcontrol.app.data.*
import com.arrcontrol.app.ui.*
import com.arrcontrol.app.ui.theme.C
import com.arrcontrol.app.ui.theme.Grotesk
import com.arrcontrol.app.ui.theme.T
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ======================================================================= "Stasera cosa guardo?"
@Composable
fun TonightScreen(vm: AppViewModel, nav: NavController) {
    val api = vm.services.radarr ?: return NotConfiguredScreen("Stasera", ServiceType.RADARR, nav)
    val movies = rememberLoader(api, "tonight") { api.movies().filter { it.hasFile } }
    var maxRuntime by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    var seed by rememberSaveable { mutableIntStateOf((0..100_000).random()) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val watchTv = rememberWatchOnTv(vm)
    val scope = rememberCoroutineScope()

    val all = movies.data.orEmpty()
    val genres = remember(all) { all.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(10).map { it.key } }
    val pool = remember(all, maxRuntime, genre, seed) {
        all.filter { (maxRuntime == 0 || (it.runtime in 1..maxRuntime)) && (genre == null || genre in it.genres) }.shuffled(kotlin.random.Random(seed))
    }
    val current = pool.getOrNull(index % pool.size.coerceAtLeast(1))
    val offset = remember { Animatable(0f) }

    fun next(dir: Int) = scope.launch {
        offset.animateTo(dir * 1400f, tween(220))
        index++
        offset.snapTo(-dir * 300f)
        offset.animateTo(0f, tween(260))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BackHeader("Stasera cosa guardo?", "Dalla tua libreria · ${pool.size} film", { nav.popBackStack() }, C.Gold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Qualsiasi durata", 100 to "< 1h 40", 120 to "< 2 ore").forEach { (v, l) -> Chip(l, maxRuntime == v) { maxRuntime = v; index = 0 } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Tutti i generi", genre == null) { genre = null; index = 0 }
            genres.forEach { g -> Chip(g, genre == g) { genre = if (genre == g) null else g; index = 0 } }
        }
        when {
            movies.data == null && movies.error != null -> ErrorBox(movies.error!!) { movies.refresh() }
            movies.data == null -> Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 340.dp).fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(24.dp)).shimmer())
            current == null -> Panel(Modifier.fillMaxWidth()) { Text("Nessun film con questi filtri.", style = T.small) }
            else -> {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = 340.dp).fillMaxWidth().aspectRatio(0.72f)
                        .offset { IntOffset(offset.value.roundToInt(), 0) }
                        .graphicsLayer { rotationZ = offset.value / 45f; alpha = 1f - (abs(offset.value) / 1600f).coerceIn(0f, 0.6f) }
                        .clip(RoundedCornerShape(26.dp))
                        .pointerInput(current.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (abs(offset.value) > 260f) next(if (offset.value > 0) 1 else -1)
                                    else scope.launch { offset.animateTo(0f, tween(200)) }
                                },
                            ) { change, drag -> change.consume(); scope.launch { offset.snapTo(offset.value + drag) } }
                        }
                        .clickable { nav.navigate(Routes.movie(current.id)) },
                ) {
                    Poster(current.poster, "", Modifier.fillMaxSize(), radius = 0.dp)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xF207080B))))
                    Column(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (current.runtime > 0) Pill(Fmt.runtime(current.runtime), C.Text, Color(0x99000000))
                            current.rating?.let { Pill("★ ${"%.1f".format(it)}", C.Gold, Color(0x99000000)) }
                            current.quality?.let { Pill(it, C.Text2, Color(0x99000000)) }
                        }
                        Text(current.title, fontFamily = Grotesk, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 30.sp, color = C.Text)
                        Text(listOfNotNull(current.year.takeIf { it > 0 }?.toString(), current.genres.take(3).joinToString(", ").ifBlank { null }).joinToString(" · "), style = T.small.copy(color = C.Text2))
                        if (current.overview.isNotBlank()) Text(current.overview, style = T.small.copy(color = C.Text2), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text("Scorri per scartare · tocca per i dettagli", style = T.tiny.copy(color = C.Dim), modifier = Modifier.align(Alignment.CenterHorizontally))
                Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Un altro", { next(-1) }, Modifier.weight(1f), icon = Icons.Rounded.Shuffle)
                    if (watchTv != null) PrimaryButton("Guarda in salotto", { watchTv(current.title, null) }, Modifier.weight(1.4f), icon = Icons.Rounded.Tv, color = C.Gold)
                    else PrimaryButton("Questo!", { nav.navigate(Routes.movie(current.id)) }, Modifier.weight(1f), icon = Icons.Rounded.Check, color = C.Gold)
                }
                if (pool.size > 1 && index >= pool.size) TextLink("Hai visto tutto · rimescola") { seed = (0..100_000).random(); index = 0 }
            }
        }
    }
}

@Composable
private fun TextLink(text: String, onClick: () -> Unit) {
    Text(text, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClick).padding(vertical = 6.dp))
}

// ======================================================================= statistics
private data class Stats(
    val movies: List<Movie>, val series: List<Series>, val disks: List<DiskInfo>,
)

@Composable
fun StatsScreen(vm: AppViewModel, nav: NavController) {
    val svc = vm.services
    val data = rememberLoader(svc, "stats") {
        coroutineScope {
            val m = async { runCatching { svc.radarr?.movies() }.getOrNull().orEmpty() }
            val s = async { runCatching { svc.sonarr?.series() }.getOrNull().orEmpty() }
            val d1 = async { runCatching { svc.radarr?.disks() }.getOrNull().orEmpty() }
            val d2 = async { runCatching { svc.sonarr?.disks() }.getOrNull().orEmpty() }
            Stats(m.await(), s.await(), (d1.await() + d2.await()).distinctBy { it.path }.filter { it.total > 0 })
        }
    }
    val st = data.data
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Box(Modifier.statusBarsPadding()) { BackHeader("Statistiche", "La tua libreria in numeri", { nav.popBackStack() }, C.Accent) } }
        if (st == null) {
            item { data.error?.let { ErrorBox(it) { data.refresh() } } ?: LoadingBox() }
            return@LazyColumn
        }
        val owned = st.movies.filter { it.hasFile }
        val movieMinutes = owned.sumOf { it.runtime.toLong() }
        val epMinutes = st.series.sumOf { s -> s.have.toLong() * (s.raw.i("runtime") ?: 40) }
        val totalSize = st.movies.sumOf { it.sizeOnDisk } + st.series.sumOf { it.sizeOnDisk }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Film", "${owned.size}", Modifier.weight(1f), C.Gold)
                    StatTile("Serie", "${st.series.size}", Modifier.weight(1f), Color(0xFF35C5F4))
                    StatTile("Episodi", "${st.series.sumOf { it.have }}", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Spazio usato", Fmt.bytes(totalSize), Modifier.weight(1f), C.Accent)
                    StatTile("Tempo di visione", watchTime(movieMinutes + epMinutes), Modifier.weight(1f), C.Purple)
                }
                Text("Per guardare tutto senza mai fermarti servirebbero ${watchTime(movieMinutes + epMinutes)}: ${watchTime(movieMinutes)} di film e ${watchTime(epMinutes)} di serie.", style = T.small)
            }
        }
        // added per month
        val zone = ZoneId.systemDefault()
        val months = (11 downTo 0).map { YearMonth.now().minusMonths(it.toLong()) }
        val added = (st.movies.mapNotNull { it.added } + st.series.mapNotNull { it.raw.s("added") })
            .mapNotNull { Fmt.parse(it)?.atZone(zone)?.let { z -> YearMonth.from(z) } }.groupingBy { it }.eachCount()
        item {
            ChartPanel("Aggiunti negli ultimi 12 mesi", "${months.sumOf { added[it] ?: 0 }} titoli") {
                val max = months.maxOf { added[it] ?: 0 }.coerceAtLeast(1)
                val fmt = DateTimeFormatter.ofPattern("MMM", Locale.ITALIAN)
                Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                    months.forEach { m ->
                        val v = added[m] ?: 0
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                            if (v > 0) Text("$v", style = T.tiny.copy(fontSize = 9.sp, color = C.Text2))
                            Box(Modifier.fillMaxWidth().fillMaxHeight(0.78f * v / max + 0.01f).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (m == months.last()) C.Accent else C.Accent.copy(alpha = 0.55f)))
                            Text(m.format(fmt).take(3), style = T.tiny.copy(fontSize = 9.sp), maxLines = 1)
                        }
                    }
                }
            }
        }
        val genres = (st.movies.flatMap { it.genres } + st.series.flatMap { s -> s.raw.arr("genres").mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } })
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8)
        if (genres.isNotEmpty()) item { ChartPanel("Generi più presenti", null) { HBars(genres.map { it.key to it.value.toLong() }, C.Purple) { "$it" } } }
        val qualities = owned.mapNotNull { it.quality }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)
        if (qualities.isNotEmpty()) item { ChartPanel("Qualità dei film", null) { HBars(qualities.map { it.key to it.value.toLong() }, C.Gold) { "$it" } } }
        val decades = owned.filter { it.year > 1900 }.groupingBy { it.year / 10 * 10 }.eachCount().entries.sortedBy { it.key }
        if (decades.isNotEmpty()) item { ChartPanel("Film per decennio", null) { HBars(decades.map { "Anni ${if (it.key >= 2000) it.key else it.key % 100}" to it.value.toLong() }, Color(0xFF35C5F4)) { "$it" } } }
        if (st.disks.isNotEmpty()) item {
            ChartPanel("Dischi", null) {
                st.disks.forEach { d ->
                    val used = d.total - d.free
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row { Text(d.path, style = T.small.copy(color = C.Text), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${Fmt.bytes(d.free)} liberi", style = T.small) }
                        Bar(used.toFloat() / d.total, if (used.toFloat() / d.total > 0.9f) C.Err else C.Ok, height = 8.dp)
                    }
                }
            }
        }
        val biggest = st.movies.sortedByDescending { it.sizeOnDisk }.take(5).filter { it.sizeOnDisk > 0 }
        if (biggest.isNotEmpty()) item {
            ChartPanel("I più pesanti", null) {
                HBars(biggest.map { it.title to it.sizeOnDisk }, C.Warn, onClick = { i -> nav.navigate(Routes.movie(biggest[i].id)) }) { Fmt.bytes(it) }
            }
        }
    }
}

private fun watchTime(min: Long): String {
    val d = min / 1440; val h = (min % 1440) / 60
    return when { d > 0 -> "${d}g ${h}h"; h > 0 -> "${h}h ${min % 60}m"; else -> "${min}m" }
}

@Composable
private fun ChartPanel(title: String, sub: String?, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth(), gap = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = T.h3, modifier = Modifier.weight(1f))
            sub?.let { Text(it, style = T.small) }
        }
        content()
    }
}

@Composable
private fun HBars(rows: List<Pair<String, Long>>, color: Color, onClick: ((Int) -> Unit)? = null, label: (Long) -> String) {
    val max = rows.maxOf { it.second }.coerceAtLeast(1)
    rows.forEachIndexed { i, (k, v) ->
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick(i) } else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(k, style = T.small.copy(color = C.Text), modifier = Modifier.width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).height(14.dp)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(v.toFloat() / max).clip(RoundedCornerShape(4.dp)).background(color))
            }
            Text(label(v), style = T.small, modifier = Modifier.widthIn(min = 36.dp), maxLines = 1)
        }
    }
}

// ======================================================================= home shortcuts
@Composable
fun HomeExtras(nav: NavController) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ExtraTile("Stasera cosa guardo?", "Un film a caso dalla libreria", Icons.Rounded.Casino, C.Gold, Modifier.weight(1f)) { nav.navigate(Routes.TONIGHT) }
        ExtraTile("Statistiche", "La libreria in numeri", Icons.Rounded.Insights, C.Accent, Modifier.weight(1f)) { nav.navigate(Routes.STATS) }
    }
}

@Composable
private fun ExtraTile(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Panel(modifier, onClick = onClick, padding = PaddingValues(14.dp), gap = 10.dp) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        }
        Text(title, style = T.bodyStrong.copy(fontSize = 13.sp), maxLines = 2)
        Text(sub, style = T.tiny, maxLines = 2)
    }
}
