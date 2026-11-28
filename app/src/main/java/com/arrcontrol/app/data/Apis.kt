package com.arrcontrol.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*

private fun images(o: JsonObject?, type: String, base: String): String? {
    val img = o.arr("images").map { it.o() }.firstOrNull { it.s("coverType") == type } ?: return null
    return img.s("remoteUrl")?.takeIf { it.startsWith("http") } ?: img.s("url")?.let { if (it.startsWith("http")) it else null }
}

private fun qualityName(o: JsonObject?): String? = o.obj("quality").obj("quality").s("name")

private fun parseRelease(r: JsonObject?): Release {
    val q = r.obj("quality").obj("quality")
    return Release(
        guid = r.s("guid").orEmpty(), title = r.s("title").orEmpty(), size = r.l("size") ?: 0,
        indexer = r.s("indexer").orEmpty(), indexerId = r.i("indexerId") ?: 0,
        seeders = r.i("seeders"), leechers = r.i("leechers"),
        ageHours = r.d("ageHours") ?: r.i("age")?.times(24.0),
        quality = q.s("name") ?: "?",
        languages = r.arr("languages").mapNotNull { it.o().s("name") }.joinToString(" "),
        score = r.i("customFormatScore") ?: 0, rejected = r.b("rejected") ?: false,
        rejections = r.arr("rejections").mapNotNull { (it as? JsonPrimitive)?.contentOrNull ?: it.o().s("reason") },
        protocol = r.s("protocol").orEmpty(),
        qualityWeight = r.i("qualityWeight") ?: q.i("resolution") ?: 0,
    )
}

private fun parseQueue(r: JsonObject?) = QueueItem(
    movieId = r.i("movieId"), seriesId = r.i("seriesId"), episodeId = r.i("episodeId"),
    title = r.s("title").orEmpty(), size = r.l("size") ?: 0, sizeLeft = r.l("sizeleft") ?: 0,
    status = r.s("status").orEmpty(), timeLeft = r.s("timeleft"), trackedState = r.s("trackedDownloadState"),
)

private fun profiles(e: JsonElement) = e.a().map { Profile(it.o().i("id") ?: 0, it.o().s("name").orEmpty()) }
private fun roots(e: JsonElement) = e.a().map { RootFolder(it.o().s("path").orEmpty(), it.o().l("freeSpace")) }
private fun grabBody(r: Release) = buildJsonObject { put("guid", r.guid); put("indexerId", r.indexerId) }

class RadarrApi(cfg: ServiceConfig) : KeyedApi(cfg, "/api/v3") {
    suspend fun version(): String = get("/system/status").o().s("version") ?: "?"
    suspend fun missingCount(): Int = get("/wanted/missing?page=1&pageSize=1&monitored=true").o().i("totalRecords") ?: 0

    fun parseMovie(m: JsonObject?): Movie {
        val f = m.obj("movieFile")
        val mi = f.obj("mediaInfo")
        val r = m.obj("ratings")
        return Movie(
            id = m.i("id") ?: 0, title = m.s("title").orEmpty(), year = m.i("year") ?: 0,
            runtime = m.i("runtime") ?: 0, overview = m.s("overview").orEmpty(),
            genres = m.arr("genres").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            hasFile = m.b("hasFile") ?: (f != null), monitored = m.b("monitored") ?: false,
            sizeOnDisk = m.l("sizeOnDisk") ?: f.l("size") ?: 0, path = m.s("path").orEmpty(),
            poster = images(m, "poster", cfg.base), fanart = images(m, "fanart", cfg.base),
            rating = r.obj("tmdb").d("value") ?: r.obj("imdb").d("value") ?: r.d("value"),
            quality = qualityName(f), videoCodec = mi.s("videoCodec"), dynamicRange = mi.s("videoDynamicRangeType")?.takeIf { it.isNotBlank() },
            audio = listOfNotNull(mi.s("audioCodec"), mi.d("audioChannels")?.toString()).joinToString(" ").ifBlank { null },
            audioLangs = mi.s("audioLanguages")?.replace("/", ", "), subs = mi.s("subtitles")?.replace("/", ", "),
            fileName = f.s("relativePath"), added = m.s("added"), isAvailable = m.b("isAvailable") ?: true,
            status = m.s("status").orEmpty(), qualityProfileId = m.i("qualityProfileId") ?: 0,
            tmdbId = m.i("tmdbId") ?: 0, raw = m ?: JsonObject(emptyMap()),
        )
    }

    suspend fun movies(): List<Movie> = get("/movie").a().map { parseMovie(it.o()) }.sortedBy { it.title.lowercase() }
    suspend fun movie(id: Int): Movie = parseMovie(get("/movie/$id").o())
    suspend fun queue(): List<QueueItem> = get("/queue?page=1&pageSize=200").o().arr("records").map { parseQueue(it.o()) }
    suspend fun releases(movieId: Int): List<Release> = get("/release?movieId=$movieId", long = true).a().map { parseRelease(it.o()) }
    suspend fun grab(r: Release) { post("/release", grabBody(r), long = true) }
    suspend fun autoSearch(movieId: Int) {
        post("/command", buildJsonObject { put("name", "MoviesSearch"); putJsonArray("movieIds") { add(movieId) } })
    }
    suspend fun setMonitored(m: Movie, v: Boolean) {
        put("/movie/${m.id}", JsonObject(m.raw + ("monitored" to JsonPrimitive(v))))
    }
    suspend fun disks(): List<DiskInfo> = get("/diskspace").a().map {
        DiskInfo(it.o().s("path").orEmpty(), it.o().l("freeSpace") ?: 0, it.o().l("totalSpace") ?: 0)
    }
    suspend fun calendar(start: String, end: String): List<CalendarItem> =
        get("/calendar?start=$start&end=$end").a().map {
            val m = it.o()
            val date = m.s("digitalRelease") ?: m.s("physicalRelease") ?: m.s("inCinemas")
            CalendarItem(m.s("title").orEmpty(), "Movie", date, images(m, "poster", cfg.base), true)
        }
    suspend fun history(movieId: Int): List<HistoryItem> = get("/history/movie?movieId=$movieId").a().map {
        val h = it.o()
        HistoryItem(h.s("eventType").orEmpty(), h.s("date"), h.s("sourceTitle").orEmpty(), h.obj("data").s("indexer"))
    }.sortedByDescending { it.date }
    suspend fun profiles(): List<Profile> = profiles(get("/qualityprofile"))
    suspend fun rootFolders(): List<RootFolder> = roots(get("/rootfolder"))
    suspend fun lookup(term: String): List<LookupResult> = get("/movie/lookup?term=${enc(term)}", long = true).a().map {
        val m = it.o()
        val id = m.i("id")?.takeIf { x -> x > 0 }
        LookupResult(m.s("title").orEmpty(), m.i("year") ?: 0, m.s("overview").orEmpty(), images(m, "poster", cfg.base), id != null, id, m ?: JsonObject(emptyMap()))
    }
    suspend fun add(l: LookupResult, profileId: Int, root: String, search: Boolean): Int {
        val body = JsonObject(l.raw + mapOf(
            "qualityProfileId" to JsonPrimitive(profileId),
            "rootFolderPath" to JsonPrimitive(root),
            "monitored" to JsonPrimitive(true),
            "minimumAvailability" to JsonPrimitive("released"),
            "addOptions" to buildJsonObject { put("searchForMovie", search) },
        ))
        return post("/movie", body).o().i("id") ?: 0
    }
}

class SonarrApi(cfg: ServiceConfig) : KeyedApi(cfg, "/api/v3") {
    suspend fun version(): String = get("/system/status").o().s("version") ?: "?"
    suspend fun missingCount(): Int = get("/wanted/missing?page=1&pageSize=1&monitored=true").o().i("totalRecords") ?: 0

    private fun parseSeries(x: JsonObject?): Series {
        val st = x.obj("statistics")
        return Series(
            id = x.i("id") ?: 0, title = x.s("title").orEmpty(), year = x.i("year") ?: 0,
            network = x.s("network").orEmpty(), status = x.s("status").orEmpty(), overview = x.s("overview").orEmpty(),
            poster = images(x, "poster", cfg.base), fanart = images(x, "fanart", cfg.base),
            seasons = x.arr("seasons").map {
                val s = it.o(); val ss = s.obj("statistics")
                SeasonInfo(s.i("seasonNumber") ?: 0, s.b("monitored") ?: false, ss.i("episodeFileCount") ?: 0, ss.i("episodeCount") ?: 0, ss.i("totalEpisodeCount") ?: 0)
            }.filter { it.number > 0 }.sortedBy { it.number },
            have = st.i("episodeFileCount") ?: 0, count = st.i("episodeCount") ?: 0, total = st.i("totalEpisodeCount") ?: 0,
            sizeOnDisk = st.l("sizeOnDisk") ?: 0, nextAiring = x.s("nextAiring"), monitored = x.b("monitored") ?: false,
            rating = x.obj("ratings").d("value"), raw = x ?: JsonObject(emptyMap()),
        )
    }

    suspend fun series(): List<Series> = get("/series").a().map { parseSeries(it.o()) }.sortedBy { it.title.lowercase() }
    suspend fun seriesById(id: Int): Series = parseSeries(get("/series/$id").o())
    suspend fun episodes(seriesId: Int): List<Episode> = get("/episode?seriesId=$seriesId").a().map {
        val e = it.o()
        Episode(e.i("id") ?: 0, e.i("seasonNumber") ?: 0, e.i("episodeNumber") ?: 0, e.s("title").orEmpty(), e.s("airDateUtc"),
            e.b("hasFile") ?: false, e.b("monitored") ?: false, e.i("episodeFileId") ?: 0)
    }
    suspend fun episodeLabel(id: Int): String {
        val e = get("/episode/$id").o()
        val code = "S%02dE%02d".format(e.i("seasonNumber") ?: 0, e.i("episodeNumber") ?: 0)
        return listOfNotNull(e.obj("series").s("title"), code, e.s("title")).joinToString(" · ")
    }
    suspend fun episodeFiles(seriesId: Int): List<EpisodeFile> = get("/episodefile?seriesId=$seriesId").a().map {
        EpisodeFile(it.o().i("id") ?: 0, qualityName(it.o()) ?: "?", it.o().l("size") ?: 0)
    }
    suspend fun queue(): List<QueueItem> = get("/queue?page=1&pageSize=200").o().arr("records").map { parseQueue(it.o()) }
    suspend fun calendar(start: String, end: String): List<CalendarItem> =
        get("/calendar?start=$start&end=$end&includeSeries=true").a().map {
            val e = it.o(); val s = e.obj("series")
            val code = "S%02dE%02d".format(e.i("seasonNumber") ?: 0, e.i("episodeNumber") ?: 0)
            CalendarItem(s.s("title") ?: e.s("title").orEmpty(), code, e.s("airDateUtc"), images(s, "poster", cfg.base), false)
        }
    suspend fun releasesEpisode(episodeId: Int) = get("/release?episodeId=$episodeId", long = true).a().map { parseRelease(it.o()) }
    suspend fun releasesSeason(seriesId: Int, season: Int) =
        get("/release?seriesId=$seriesId&seasonNumber=$season", long = true).a().map { parseRelease(it.o()) }
    suspend fun grab(r: Release) { post("/release", grabBody(r), long = true) }
    suspend fun searchSeries(id: Int) { post("/command", buildJsonObject { put("name", "SeriesSearch"); put("seriesId", id) }) }
    suspend fun searchSeason(id: Int, season: Int) {
        post("/command", buildJsonObject { put("name", "SeasonSearch"); put("seriesId", id); put("seasonNumber", season) })
    }
    suspend fun searchEpisodes(ids: List<Int>) {
        post("/command", buildJsonObject { put("name", "EpisodeSearch"); putJsonArray("episodeIds") { ids.forEach { add(it) } } })
    }
    suspend fun setMonitored(s: Series, v: Boolean) {
        put("/series/${s.id}", JsonObject(s.raw + ("monitored" to JsonPrimitive(v))))
    }
    suspend fun disks(): List<DiskInfo> = get("/diskspace").a().map {
        DiskInfo(it.o().s("path").orEmpty(), it.o().l("freeSpace") ?: 0, it.o().l("totalSpace") ?: 0)
    }
    suspend fun profiles(): List<Profile> = profiles(get("/qualityprofile"))
    suspend fun rootFolders(): List<RootFolder> = roots(get("/rootfolder"))
    suspend fun lookup(term: String): List<LookupResult> = get("/series/lookup?term=${enc(term)}", long = true).a().map {
        val m = it.o()
        val id = m.i("id")?.takeIf { x -> x > 0 }
        LookupResult(m.s("title").orEmpty(), m.i("year") ?: 0, m.s("overview").orEmpty(), images(m, "poster", cfg.base), id != null, id, m ?: JsonObject(emptyMap()))
    }
    suspend fun add(l: LookupResult, profileId: Int, root: String, search: Boolean): Int {
        val extra = mutableMapOf<String, JsonElement>(
            "qualityProfileId" to JsonPrimitive(profileId),
            "rootFolderPath" to JsonPrimitive(root),
            "monitored" to JsonPrimitive(true),
            "seasonFolder" to JsonPrimitive(true),
            "addOptions" to buildJsonObject { put("searchForMissingEpisodes", search); put("monitor", "all") },
        )
        // Sonarr v3 still requires a language profile
        runCatching { get("/languageprofile").a().firstOrNull().o().i("id") }.getOrNull()?.let {
            extra["languageProfileId"] = JsonPrimitive(it)
        }
        return post("/series", JsonObject(l.raw + extra)).o().i("id") ?: 0
    }
}

class ProwlarrApi(cfg: ServiceConfig) : KeyedApi(cfg, "/api/v1") {
    suspend fun version(): String = get("/system/status").o().s("version") ?: "?"

    suspend fun stats(): IndexerStats = coroutineScope {
        val idx = async { get("/indexer").a() }
        val status = async { runCatching { get("/indexerstatus").a() }.getOrDefault(emptyList()) }
        val stats = async { runCatching { get("/indexerstats").o().arr("indexers") }.getOrDefault(emptyList()) }
        val failing = status.await().mapNotNull { it.o().i("indexerId") }.toSet()
        val st = stats.await().associateBy { it.o().i("indexerId") }
        val list = idx.await().map {
            val o = it.o(); val id = o.i("id") ?: 0; val s = st[id].o()
            Indexer(id, o.s("name").orEmpty(), o.b("enable") ?: false, o.s("protocol").orEmpty(), o.s("privacy").orEmpty(),
                s.i("averageResponseTime"), s.i("numberOfQueries") ?: 0, s.i("numberOfGrabs") ?: 0,
                (s.i("numberOfFailedQueries") ?: 0) + (s.i("numberOfFailedGrabs") ?: 0), id in failing)
        }.sortedWith(compareByDescending<Indexer> { it.enabled }.thenBy { it.name.lowercase() })
        IndexerStats(list, list.sumOf { it.queries }, list.sumOf { it.grabs }, list.sumOf { it.failures })
    }

    /** returns number of failing indexers */
    suspend fun testAll(): Int = post("/indexer/testall", long = true).a().count { it.o().b("isValid") == false }

    suspend fun search(q: String): List<SearchResult> = get("/search?query=${enc(q)}&type=search&limit=100", long = true).a().map {
        val r = it.o()
        SearchResult(r.s("guid").orEmpty(), r.s("title").orEmpty(), r.l("size") ?: 0, r.s("indexer").orEmpty(), r.i("indexerId") ?: 0,
            r.i("seeders"), r.i("leechers"), r.s("publishDate"),
            r.arr("categories").mapNotNull { c -> c.o().s("name") }.take(2).joinToString(" · "))
    }.sortedByDescending { it.seeders ?: 0 }

    suspend fun grab(r: SearchResult) {
        post("/search", buildJsonObject { put("guid", r.guid); put("indexerId", r.indexerId) }, long = true)
    }
}

class SeerrApi(cfg: ServiceConfig) : KeyedApi(cfg, "/api/v1") {
    private val details = HashMap<String, Triple<String, String?, String?>>()

    suspend fun version(): String = get("/status").o().s("version") ?: "?"
    suspend fun pendingCount(): Int = get("/request/count").o().i("pending") ?: 0

    private suspend fun detail(type: String, tmdbId: Int): Triple<String, String?, String?> {
        val key = "$type/$tmdbId"
        details[key]?.let { return it }
        val d = runCatching { get("/${if (type == "tv") "tv" else "movie"}/$tmdbId").o() }.getOrNull()
        val t = Triple(
            d.s("title") ?: d.s("name") ?: "TMDB $tmdbId",
            d.s("posterPath")?.let { "https://image.tmdb.org/t/p/w342$it" },
            (d.s("releaseDate") ?: d.s("firstAirDate"))?.take(4),
        )
        details[key] = t
        return t
    }

    suspend fun requests(filter: String): List<MediaRequest> = coroutineScope {
        val list = get("/request?take=40&skip=0&filter=$filter&sort=added").o().arr("results").map { it.o() }
        list.map { r ->
            async {
                val media = r.obj("media")
                val type = r.s("type") ?: media.s("mediaType") ?: "movie"
                val tmdb = media.i("tmdbId") ?: 0
                val (title, poster, year) = detail(type, tmdb)
                MediaRequest(
                    id = r.i("id") ?: 0, status = r.i("status") ?: 1, type = type, tmdbId = tmdb,
                    requestedBy = r.obj("requestedBy").let { u -> u.s("displayName") ?: u.s("username") ?: u.s("plexUsername") ?: u.s("jellyfinUsername") ?: u.s("email") ?: "?" },
                    createdAt = r.s("createdAt"), mediaStatus = media.i("status") ?: 1, title = title, poster = poster, year = year,
                    seasons = r.arr("seasons").mapNotNull { s -> s.o().i("seasonNumber") }.takeIf { it.isNotEmpty() }?.joinToString(", ") { "S$it" },
                )
            }
        }.map { it.await() }
    }

    suspend fun search(term: String, tv: Boolean): List<LookupResult> = coroutineScope {
        // Seerr rejects '+' for spaces: it wants RFC 3986 encoding
        val q = enc(term).replace("+", "%20")
        val type = if (tv) "tv" else "movie"
        val pages = (1..2).map { p ->
            async {
                runCatching { get("/search?query=$q&page=$p").o().arr("results") }
                    .getOrElse { if (p == 1) throw it else emptyList() }
            }
        }.flatMap { it.await() }
        pages.mapNotNull { it.o() }.filter { it.s("mediaType") == type }.distinctBy { it.i("id") }.map { m ->
            val info = m.obj("mediaInfo")
            val status = info.i("status")?.takeIf { it in 2..6 }
            val arrId = info.i("externalServiceId")
            LookupResult(
                title = m.s("title") ?: m.s("name").orEmpty(),
                year = (m.s("releaseDate") ?: m.s("firstAirDate"))?.take(4)?.toIntOrNull() ?: 0,
                overview = m.s("overview").orEmpty(),
                poster = m.s("posterPath")?.let { "https://image.tmdb.org/t/p/w342$it" },
                inLibrary = status != null && status in 3..5 && arrId != null,
                libraryId = arrId,
                raw = m,
                tmdbId = m.i("id") ?: 0,
                seerrStatus = status,
            )
        }
    }

    // ---------------------------------------------------------------- discover
    private val pageCache = HashMap<String, DiscoverPage>()
    private var logoCache: Map<Int, String>? = null

    private fun tmdbImg(p: String?, size: String) = p?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/$size$it" }

    private fun parseItem(m: JsonObject, fallbackTv: Boolean?): DiscoverItem? {
        val type = m.s("mediaType") ?: when (fallbackTv) { true -> "tv"; false -> "movie"; null -> return null }
        if (type != "movie" && type != "tv") return null
        val info = m.obj("mediaInfo")
        return DiscoverItem(
            tmdbId = m.i("id") ?: return null, tv = type == "tv",
            title = m.s("title") ?: m.s("name").orEmpty(),
            year = (m.s("releaseDate") ?: m.s("firstAirDate"))?.take(4)?.toIntOrNull() ?: 0,
            poster = tmdbImg(m.s("posterPath"), "w342"), backdrop = tmdbImg(m.s("backdropPath"), "w780"),
            rating = m.d("voteAverage")?.takeIf { it > 0 }, overview = m.s("overview").orEmpty(),
            popularity = m.d("popularity") ?: 0.0,
            role = m.s("character")?.takeIf { it.isNotBlank() } ?: m.s("job"),
            status = info.i("status")?.takeIf { it in 2..6 }, arrId = info.i("externalServiceId"),
        )
    }

    /** One page of a discover list. [path] may already contain a query string. */
    suspend fun discover(path: String, tv: Boolean?, page: Int = 1): DiscoverPage {
        val key = "$path#$page"
        pageCache[key]?.let { return it }
        val sep = if ('?' in path) '&' else '?'
        val o = get("$path${sep}page=$page&language=${Fmt.contentLang}").o()
        val res = DiscoverPage(
            o.arr("results").mapNotNull { it.o()?.let { m -> parseItem(m, tv) } }.distinctBy { "${it.tv}/${it.tmdbId}" },
            o.i("totalPages") ?: 1,
        )
        pageCache[key] = res
        return res
    }

    /** TMDB provider id → logo url (Italy). */
    suspend fun providerLogos(): Map<Int, String> = logoCache ?: coroutineScope {
        listOf("movies", "tv").map { t -> async { runCatching { get("/watchproviders/$t?watchRegion=${Fmt.region}").a() }.getOrDefault(emptyList()) } }
            .flatMap { it.await() }.mapNotNull { it.o() }
            .mapNotNull { p -> val id = p.i("id"); val logo = tmdbImg(p.s("logoPath"), "w154"); if (id != null && logo != null) id to logo else null }
            .toMap().also { if (it.isNotEmpty()) logoCache = it }
    }

    private val genreCache = HashMap<Boolean, List<Genre>>()
    suspend fun genres(tv: Boolean): List<Genre> = genreCache[tv] ?: get("/discover/genreslider/${if (tv) "tv" else "movie"}?language=${Fmt.contentLang}").a()
        .mapNotNull { it.o() }
        .map { g -> Genre(g.i("id") ?: 0, g.s("name").orEmpty(), g.arr("backdrops").firstOrNull()?.let { b -> tmdbImg((b as? JsonPrimitive)?.contentOrNull, "w780") }) }
        .filter { it.id > 0 }.also { genreCache[tv] = it }

    private fun castMember(o: JsonObject, role: String?) =
        CastMember(o.i("id") ?: 0, o.s("name").orEmpty(), role?.takeIf { it.isNotBlank() }, tmdbImg(o.s("profilePath"), "w185"))

    suspend fun details(tv: Boolean, id: Int): SeerrDetail {
        val kind = if (tv) "tv" else "movie"
        val m = get("/$kind/$id?language=${Fmt.contentLang}").o() ?: throw ApiException("Title not found")
        // no Italian synopsis on TMDB → fall back to the default language
        val overview = m.s("overview")?.takeIf { it.isNotBlank() }
            ?: runCatching { get("/$kind/$id").o().s("overview") }.getOrNull().orEmpty()
        val item = parseItem(m, tv)!!.copy(overview = overview)
        val videos = m.arr("relatedVideos").mapNotNull { it.o() }.filter { it.s("site") == "YouTube" }
        val trailer = (videos.firstOrNull { it.s("type") == "Trailer" } ?: videos.firstOrNull { it.s("type") == "Teaser" })
            ?.let { it.s("url") ?: it.s("key")?.let { k -> "https://www.youtube.com/watch?v=$k" } }
        val itProv = m.arr("watchProviders").mapNotNull { it.o() }.firstOrNull { it.s("iso_3166_1") == Fmt.region }
        val info = m.obj("mediaInfo")
        // season status: from media seasons, or pending requests
        val seasonStatus = HashMap<Int, Int>()
        info.arr("requests").mapNotNull { it.o() }.filter { it.i("status") == 1 }.forEach { r ->
            r.arr("seasons").mapNotNull { it.o().i("seasonNumber") }.forEach { n -> seasonStatus[n] = 2 }
        }
        info.arr("seasons").mapNotNull { it.o() }.forEach { s ->
            val n = s.i("seasonNumber") ?: return@forEach
            val st = s.i("status") ?: 1
            if (st in 2..6) seasonStatus[n] = st
        }
        val coll = m.obj("collection")
        return SeerrDetail(
            item = item, tagline = m.s("tagline")?.takeIf { it.isNotBlank() },
            genres = m.arr("genres").mapNotNull { it.o().s("name") },
            runtime = m.i("runtime") ?: m.arr("episodeRunTime").firstOrNull()?.let { (it as? JsonPrimitive)?.intOrNull },
            seasons = m.i("numberOfSeasons"),
            network = m.arr("networks").firstOrNull()?.o().s("name"),
            releaseDate = m.s("releaseDate") ?: m.s("firstAirDate"),
            cast = m.obj("credits").arr("cast").mapNotNull { it.o() }.take(20).map { castMember(it, it.s("character")) },
            trailer = trailer,
            providers = itProv.arr("flatrate").mapNotNull { it.o() }.map { p -> WatchProvider(p.i("id") ?: 0, p.s("name").orEmpty(), tmdbImg(p.s("logoPath"), "w154")) },
            directors = (if (tv) m.arr("createdBy").mapNotNull { it.o() }.map { castMember(it, "Creator") }
                else m.obj("credits").arr("crew").mapNotNull { it.o() }.filter { it.s("job") == "Director" }.map { castMember(it, "Director") })
                .distinctBy { it.id }.take(3),
            collection = coll?.i("id")?.let { cid ->
                CollectionRef(cid, coll.s("name").orEmpty(), tmdbImg(coll.s("posterPath"), "w342"), tmdbImg(coll.s("backdropPath"), "w780"))
            },
            seasonList = m.arr("seasons").mapNotNull { it.o() }.mapNotNull { s ->
                val n = s.i("seasonNumber") ?: return@mapNotNull null
                if (n == 0) null else SeasonEntry(n, s.s("name") ?: "Season $n", s.i("episodeCount") ?: 0, s.s("airDate")?.take(4), seasonStatus[n])
            }.sortedBy { it.number },
            mediaUrl = info.s("mediaUrl")?.takeIf { it.startsWith("http") } ?: info.s("mediaUrl4k")?.takeIf { it.startsWith("http") },
        )
    }

    suspend fun person(id: Int): PersonDetail = coroutineScope {
        val pa = async { get("/person/$id?language=${Fmt.contentLang}").o() }
        val ca = async { runCatching { get("/person/$id/combined_credits?language=${Fmt.contentLang}").o() }.getOrNull() }
        val p = pa.await()
        val credits = ca.await()
        val bio = p.s("biography")?.takeIf { it.isNotBlank() }
            ?: runCatching { get("/person/$id").o().s("biography") }.getOrNull().orEmpty()
        fun list(k: String) = credits.arr(k).mapNotNull { it.o()?.let { m -> parseItem(m, null) } }
            .groupBy { "${it.tv}/${it.tmdbId}" }.map { (_, v) -> v.first().copy(role = v.mapNotNull { x -> x.role }.distinct().joinToString(", ").ifBlank { null }) }
            .sortedByDescending { it.year }
        PersonDetail(
            id = id, name = p.s("name").orEmpty(), bio = bio, birthday = p.s("birthday"), deathday = p.s("deathday"),
            place = p.s("placeOfBirth"), department = p.s("knownForDepartment"), photo = tmdbImg(p.s("profilePath"), "h632"),
            cast = list("cast"), crew = list("crew"),
        )
    }

    suspend fun collection(id: Int): CollectionDetail {
        val c = get("/collection/$id?language=${Fmt.contentLang}").o() ?: throw ApiException("Collection not found")
        return CollectionDetail(
            id = id, name = c.s("name").orEmpty(), overview = c.s("overview").orEmpty(),
            poster = tmdbImg(c.s("posterPath"), "w342"), backdrop = tmdbImg(c.s("backdropPath"), "w780"),
            parts = c.arr("parts").mapNotNull { it.o()?.let { m -> parseItem(m, false) } }.sortedBy { if (it.year > 0) it.year else 9999 },
        )
    }

    /** Movies, series and people for a query. */
    suspend fun searchAll(term: String): SearchAll = coroutineScope {
        val q = enc(term).replace("+", "%20")
        val pages = (1..2).map { p ->
            async { runCatching { get("/search?query=$q&page=$p&language=${Fmt.contentLang}").o().arr("results") }.getOrElse { if (p == 1) throw it else emptyList() } }
        }.flatMap { it.await() }.mapNotNull { it.o() }
        SearchAll(
            items = pages.mapNotNull { parseItem(it, null) }.distinctBy { "${it.tv}/${it.tmdbId}" },
            people = pages.filter { it.s("mediaType") == "person" }.map { p ->
                PersonHit(p.i("id") ?: 0, p.s("name").orEmpty(), tmdbImg(p.s("profilePath"), "w185"),
                    p.arr("knownFor").mapNotNull { k -> k.o().let { o -> o.s("title") ?: o.s("name") } }.take(2).joinToString(", ").ifBlank { null })
            }.distinctBy { it.id },
        )
    }

    /** Resolves an IMDb id (tt…) to a TMDB item through Seerr's id search. */
    suspend fun findImdb(imdbId: String): DiscoverItem? =
        runCatching { get("/search?query=${enc("imdb:$imdbId")}&page=1").o().arr("results") }.getOrNull()
            ?.mapNotNull { it.o()?.let { m -> parseItem(m, null) } }?.firstOrNull()

    /** Default (non-4K) server Seerr sends requests to; null if not readable. */
    suspend fun target(tv: Boolean): SeerrTarget? {
        val svc = if (tv) "sonarr" else "radarr"
        val servers = get("/service/$svc").a().mapNotNull { it.o() }
        val s = servers.firstOrNull { it.b("isDefault") == true && it.b("is4k") != true } ?: servers.firstOrNull() ?: return null
        val id = s.i("id") ?: return null
        val d = get("/service/$svc/$id").o()
        return SeerrTarget(
            serverId = id, serverName = s.s("name") ?: svc,
            profiles = d.arr("profiles").mapNotNull { it.o() }.map { Profile(it.i("id") ?: 0, it.s("name").orEmpty()) },
            roots = d.arr("rootFolders").mapNotNull { it.o() }.map { RootFolder(it.s("path").orEmpty(), it.l("freeSpace")) },
            defProfile = s.i("activeProfileId"), defRoot = s.s("activeDirectory"),
        )
    }

    /** Creates a request; returns the request status (1 pending, 2 approved). */
    suspend fun request(tmdbId: Int, tv: Boolean, target: SeerrTarget?, profileId: Int?, root: String?, seasons: List<Int>? = null): Int {
        val body = buildJsonObject {
            put("mediaType", if (tv) "tv" else "movie")
            put("mediaId", tmdbId)
            if (tv) { if (seasons.isNullOrEmpty()) put("seasons", "all") else putJsonArray("seasons") { seasons.forEach { add(it) } } }
            if (target != null) {
                put("serverId", target.serverId)
                profileId?.let { put("profileId", it) }
                root?.let { put("rootFolder", it) }
            }
        }
        val st = post("/request", body).o().i("status") ?: 1
        pageCache.clear()  // statuses changed
        return st
    }

    suspend fun approve(id: Int) { post("/request/$id/approve") }
    suspend fun decline(id: Int) { post("/request/$id/decline") }
}

class Services(val settings: AppSettings) {
    private fun cfgIf(t: ServiceType) = settings.of(t).takeIf { it.configured }
    val radarr = cfgIf(ServiceType.RADARR)?.let { RadarrApi(it) }
    val sonarr = cfgIf(ServiceType.SONARR)?.let { SonarrApi(it) }
    val prowlarr = cfgIf(ServiceType.PROWLARR)?.let { ProwlarrApi(it) }
    val qbit = cfgIf(ServiceType.QBIT)?.let { QbitApi(it) }
    val seerr = cfgIf(ServiceType.SEERR)?.let { SeerrApi(it) }

    suspend fun check(t: ServiceType, cfg: ServiceConfig = settings.of(t)): ServiceStatus {
        if (!cfg.configured) return ServiceStatus(t, false, false, null, null, null)
        val start = System.nanoTime()
        return try {
            val v = when (t) {
                ServiceType.RADARR -> RadarrApi(cfg).version()
                ServiceType.SONARR -> SonarrApi(cfg).version()
                ServiceType.PROWLARR -> ProwlarrApi(cfg).version()
                ServiceType.QBIT -> (if (cfg == settings.of(t) && qbit != null) qbit else QbitApi(cfg)).version()
                ServiceType.SEERR -> SeerrApi(cfg).version()
            }
            ServiceStatus(t, true, true, if (v.startsWith("v")) v else "v$v", (System.nanoTime() - start) / 1_000_000, null)
        } catch (e: Exception) {
            ServiceStatus(t, true, false, null, null, friendlyError(e))
        }
    }

    suspend fun checkAll(): List<ServiceStatus> = coroutineScope {
        ServiceType.entries.map { async { check(it) } }.map { it.await() }
    }
}
