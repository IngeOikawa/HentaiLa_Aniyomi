package eu.kanade.tachiyomi.animeextension.es.hentaila

import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import aniyomi.lib.burstcloudextractor.BurstCloudExtractor
import aniyomi.lib.mp4uploadextractor.Mp4uploadExtractor
import aniyomi.lib.sendvidextractor.SendvidExtractor
import aniyomi.lib.streamwishextractor.StreamWishExtractor
import aniyomi.lib.universalextractor.UniversalExtractor
import aniyomi.lib.vidhideextractor.VidHideExtractor
import aniyomi.lib.voeextractor.VoeExtractor
import aniyomi.lib.youruploadextractor.YourUploadExtractor
import eu.kanade.tachiyomi.animeextension.es.hentaila.extractors.FireLoadExtractor
import eu.kanade.tachiyomi.animeextension.es.hentaila.extractors.MediaFireExtractor
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeUpdateStrategy
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.annotation.Source
import keiyoushi.utils.AnimeHttpLegacySource
import keiyoushi.utils.catchingFlatMapBlocking
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parallelCatchingFlatMapBlocking
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

@Source
abstract class Hentaila :
    AnimeHttpLegacySource(),
    ConfigurableAnimeSource {

    override val supportsLatest = true

    private val preferences by getPreferencesLazy {
        val server = getString(PREF_SERVER_KEY, PREF_SERVER_DEFAULT)

        if (server !in SERVER_LIST) {
            edit().also { editor ->
                editor.putString(PREF_SERVER_KEY, PREF_SERVER_DEFAULT)
            }.apply()
        }
    }

    companion object {
        private const val CDN_BASE_URL = "https://cdn.hentaila.com"
        private const val CATALOG_PAGE_SIZE = 20
        private const val MAX_CONCURRENT_REQUESTS = 5
        private const val MAX_SORTED_CACHE_ENTRIES = 10
        private const val MAX_SERIE_META_CACHE_ENTRIES = 1500
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        private const val ORDER_EPISODES_DESC = "episodes_desc"
        private const val ORDER_EPISODES_ASC = "episodes_asc"

        private const val PREF_QUALITY_KEY = "preferred_quality"
        private const val PREF_QUALITY_DEFAULT = "1080"
        private val QUALITY_LIST = arrayOf("1080", "720", "480", "360")

        private const val PREF_SERVER_KEY = "preferred_server"
        private val SERVER_LIST = arrayOf(
            "VidHide",
            "YourUpload",
            "Mp4Upload",
            "Voe",
            "StreamWish",
            "Arc",
            "BurstCloud",
            "Sendvid",
            "MediaFire",
            "FireLoad",
            "VIP",
        )
        private val PREF_SERVER_DEFAULT = SERVER_LIST.first()

        private val GENRES = arrayOf(
            "3D" to "3d",
            "Ahegao" to "ahegao",
            "Anal" to "anal",
            "Casadas" to "casadas",
            "Chikan" to "chikan",
            "Ecchi" to "ecchi",
            "Enfermeras" to "enfermeras",
            "Escolares" to "escolares",
            "Futanari" to "futanari",
            "Gore" to "gore",
            "Hardcore" to "hardcore",
            "Harem" to "harem",
            "Incesto" to "incesto",
            "Juegos Sexuales" to "juegos-sexuales",
            "Suspenso" to "suspenso",
            "Milfs" to "milfs",
            "Maids" to "maids",
            "Netorare" to "netorare",
            "Ninfomanía" to "ninfomania",
            "Ninjas" to "ninjas",
            "Orgías" to "orgias",
            "Romance" to "romance",
            "Shota" to "shota",
            "Softcore" to "softcore",
            "Succubus" to "succubus",
            "Teacher" to "teacher",
            "Tentáculos" to "tentaculos",
            "Tetonas" to "tetonas",
            "Vanilla" to "vanilla",
            "Violación" to "violacion",
            "Vírgenes" to "virgenes",
            "Yaoi" to "yaoi",
            "Yuri" to "yuri",
            "Bondage" to "bondage",
            "Elfas" to "elfas",
            "Petit" to "petit",
            "Threesome" to "threesome",
            "Paizuri" to "paizuri",
            "Gal" to "gal",
            "Oyakodon" to "oyakodon",
        )
    }

    private data class CatalogPageData(
        val animes: List<SAnime>,
        val currentPage: Int,
        val totalPages: Int,
        val totalRecords: Int,
    )

    private data class SerieMetadata(
        val genres: Set<String>,
        val episodesCount: Int,
    )

    private data class SortedFilterKey(
        val genreMode: String,
        val genres: List<String>,
        val order: String,
        val statusOngoing: Boolean,
        val statusCompleted: Boolean,
        val uncensored: Boolean,
    )

    private data class CachedSearchResults(
        val animes: List<SAnime>,
        val timestampMs: Long,
    )

    private val fetchSemaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
    private val cacheMutex = Mutex()
    private val sortedResultsCache = object : LinkedHashMap<SortedFilterKey, CachedSearchResults>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SortedFilterKey, CachedSearchResults>?): Boolean = size > MAX_SORTED_CACHE_ENTRIES
    }
    private val serieMetadataCache = object : LinkedHashMap<String, SerieMetadata>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SerieMetadata>?): Boolean = size > MAX_SERIE_META_CACHE_ENTRIES
    }

    override fun popularAnimeRequest(page: Int) = GET(
        "$baseUrl/catalogo/__data.json?order=popular&page=$page",
        headers,
    )

    override fun popularAnimeParse(response: Response) = getAnimes(response)

    override fun latestUpdatesRequest(page: Int) = GET(
        "$baseUrl/catalogo/__data.json?order=latest_released&page=$page",
        headers,
    )

    override fun latestUpdatesParse(response: Response) = getAnimes(response)

    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request {
        val urlBuilder = "$baseUrl/catalogo/__data.json".toHttpUrl().newBuilder()
        urlBuilder.addQueryParameter("page", page.toString())

        if (query.isNotEmpty()) {
            urlBuilder.addQueryParameter("search", query)
        } else {
            val filterList = if (filters.isEmpty()) getFilterList() else filters

            filterList.forEach { filter ->
                when (filter) {
                    is GenreFilter -> filter.state.forEach { genre ->
                        if (genre.state) {
                            urlBuilder.addQueryParameter("genre", genre.uriPart)
                        }
                    }

                    is OrderFilter -> {
                        val order = filter.toUriPart()
                        if (order.isNotEmpty() && !isEpisodeCountOrder(order)) {
                            urlBuilder.addQueryParameter("order", order)
                        }
                    }

                    is StatusOngoingFilter -> if (filter.state) {
                        urlBuilder.addQueryParameter("status", "emision")
                    }

                    is StatusCompletedFilter -> if (filter.state) {
                        urlBuilder.addQueryParameter("status", "finalizado")
                    }

                    is UncensoredFilter -> if (filter.state) {
                        urlBuilder.addQueryParameter("uncensored", "")
                    }

                    else -> {}
                }
            }
        }
        return GET(urlBuilder.build().toString(), headers)
    }

    private fun isEpisodeCountOrder(order: String): Boolean = order == ORDER_EPISODES_DESC || order == ORDER_EPISODES_ASC

    override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList): AnimesPage {
        if (query.isNotEmpty()) {
            return super.getSearchAnime(page, query, filters)
        }

        val filterList = if (filters.isEmpty()) getFilterList() else filters
        val genreMode = filterList.firstInstanceOrNull<GenreModeFilter>()?.toUriPart() ?: "or"
        val selectedGenres = filterList.firstInstanceOrNull<GenreFilter>()
            ?.state
            ?.filter { it.state }
            ?.map { it.uriPart }
            ?.distinct()
            .orEmpty()

        val order = filterList.firstInstanceOrNull<OrderFilter>()?.toUriPart().orEmpty()
        val needsAndFiltering = genreMode == "and" && selectedGenres.size > 1
        val needsEpisodeCountSort = isEpisodeCountOrder(order)

        // Native backend handles OR (or 0/1 genre) with native order values directly.
        if (!needsAndFiltering && !needsEpisodeCountSort) {
            return super.getSearchAnime(page, query, filters)
        }

        val statusOngoing = filterList.firstInstanceOrNull<StatusOngoingFilter>()?.state ?: false
        val statusCompleted = filterList.firstInstanceOrNull<StatusCompletedFilter>()?.state ?: false
        val uncensored = filterList.firstInstanceOrNull<UncensoredFilter>()?.state ?: false

        val effectiveMode = if (needsAndFiltering) "and" else "or"
        val cacheKey = SortedFilterKey(
            genreMode = effectiveMode,
            genres = selectedGenres.sorted(),
            order = order,
            statusOngoing = statusOngoing,
            statusCompleted = statusCompleted,
            uncensored = uncensored,
        )

        val now = System.currentTimeMillis()
        val cached = cacheMutex.withLock {
            sortedResultsCache[cacheKey]?.takeIf { now - it.timestampMs < CACHE_TTL_MS }
        }

        val fullResults = cached?.animes ?: buildFilteredAndSortedAnimes(
            needsAndFiltering = needsAndFiltering,
            selectedGenres = selectedGenres,
            order = order,
            statusOngoing = statusOngoing,
            statusCompleted = statusCompleted,
            uncensored = uncensored,
        ).also { results ->
            cacheMutex.withLock {
                sortedResultsCache[cacheKey] = CachedSearchResults(results, System.currentTimeMillis())
            }
        }

        val fromIndex = (page - 1) * CATALOG_PAGE_SIZE
        if (fromIndex >= fullResults.size) {
            return AnimesPage(emptyList(), false)
        }
        val toIndex = minOf(fromIndex + CATALOG_PAGE_SIZE, fullResults.size)
        return AnimesPage(fullResults.subList(fromIndex, toIndex), toIndex < fullResults.size)
    }

    private suspend fun buildFilteredAndSortedAnimes(
        needsAndFiltering: Boolean,
        selectedGenres: List<String>,
        order: String,
        statusOngoing: Boolean,
        statusCompleted: Boolean,
        uncensored: Boolean,
    ): List<SAnime> {
        val nativeOrder = if (isEpisodeCountOrder(order)) "" else order
        val filtered = if (needsAndFiltering) {
            fetchAndFilteredAnimes(
                selectedGenres = selectedGenres,
                order = nativeOrder,
                statusOngoing = statusOngoing,
                statusCompleted = statusCompleted,
                uncensored = uncensored,
            )
        } else {
            fetchAllOrCatalogAnimes(
                selectedGenres = selectedGenres,
                order = nativeOrder,
                statusOngoing = statusOngoing,
                statusCompleted = statusCompleted,
                uncensored = uncensored,
            )
        }

        if (!isEpisodeCountOrder(order) || filtered.isEmpty()) {
            return filtered
        }

        return sortByEpisodeCount(filtered, descending = order == ORDER_EPISODES_DESC)
    }

    private suspend fun fetchAllOrCatalogAnimes(
        selectedGenres: List<String>,
        order: String,
        statusOngoing: Boolean,
        statusCompleted: Boolean,
        uncensored: Boolean,
    ): List<SAnime> = coroutineScope {
        val firstPage = fetchCatalogPage(
            page = 1,
            genres = selectedGenres,
            order = order,
            statusOngoing = statusOngoing,
            statusCompleted = statusCompleted,
            uncensored = uncensored,
        )
        if (firstPage.animes.isEmpty() || firstPage.totalRecords == 0) {
            return@coroutineScope emptyList()
        }
        val remainingPages = if (firstPage.totalPages > 1) {
            (2..firstPage.totalPages).map { p ->
                async {
                    fetchCatalogPage(
                        page = p,
                        genres = selectedGenres,
                        order = order,
                        statusOngoing = statusOngoing,
                        statusCompleted = statusCompleted,
                        uncensored = uncensored,
                    ).animes
                }
            }.awaitAll().flatten()
        } else {
            emptyList()
        }
        (firstPage.animes + remainingPages).distinctBy { it.url }
    }

    private suspend fun sortByEpisodeCount(
        animes: List<SAnime>,
        descending: Boolean,
    ): List<SAnime> = coroutineScope {
        ensureMetadataCached(animes)
        val countsByUrl = cacheMutex.withLock {
            animes.associate { it.url to (serieMetadataCache[it.url]?.episodesCount ?: 0) }
        }
        val indexed = animes.withIndex()
        val sorted = if (descending) {
            indexed.sortedWith(
                compareByDescending<IndexedValue<SAnime>> { countsByUrl[it.value.url] ?: 0 }
                    .thenBy { it.index },
            )
        } else {
            indexed.sortedWith(
                compareBy<IndexedValue<SAnime>> { countsByUrl[it.value.url] ?: 0 }
                    .thenBy { it.index },
            )
        }
        sorted.map { it.value }
    }

    private suspend fun ensureMetadataCached(animes: List<SAnime>) = coroutineScope {
        val toFetch = cacheMutex.withLock {
            animes.filter { it.url !in serieMetadataCache }
        }
        toFetch.map { anime ->
            async {
                val metadata = fetchSerieMetadata(anime.url)
                if (metadata != null) {
                    cacheMutex.withLock {
                        serieMetadataCache[anime.url] = metadata
                    }
                }
            }
        }.awaitAll()
    }

    private suspend fun fetchAndFilteredAnimes(
        selectedGenres: List<String>,
        order: String,
        statusOngoing: Boolean,
        statusCompleted: Boolean,
        uncensored: Boolean,
    ): List<SAnime> = coroutineScope {
        // Fetch page 1 of each selected genre in parallel to obtain totalPages & totalRecords.
        val firstPages = selectedGenres.map { genre ->
            async {
                genre to fetchCatalogPage(
                    page = 1,
                    genres = listOf(genre),
                    order = order,
                    statusOngoing = statusOngoing,
                    statusCompleted = statusCompleted,
                    uncensored = uncensored,
                )
            }
        }.awaitAll()

        // If any selected genre yields 0 results, the AND intersection is empty.
        if (firstPages.any { (_, pageData) -> pageData.animes.isEmpty() || pageData.totalRecords == 0 }) {
            return@coroutineScope emptyList()
        }

        // Start from the genre with the fewest total records to minimize network requests.
        val (minGenre, minFirstPage) = firstPages.minBy { (_, pageData) -> pageData.totalRecords }
        val minRemainingPages = if (minFirstPage.totalPages > 1) {
            (2..minFirstPage.totalPages).map { p ->
                async {
                    fetchCatalogPage(
                        page = p,
                        genres = listOf(minGenre),
                        order = order,
                        statusOngoing = statusOngoing,
                        statusCompleted = statusCompleted,
                        uncensored = uncensored,
                    ).animes
                }
            }.awaitAll().flatten()
        } else {
            emptyList()
        }

        val candidates = (minFirstPage.animes + minRemainingPages).distinctBy { it.url }
        val otherFirstPages = firstPages.filter { (genre, _) -> genre != minGenre }

        val remainingGenrePages = otherFirstPages.sumOf { (_, pageData) ->
            (pageData.totalPages - 1).coerceAtLeast(0)
        }
        val uncachedCandidates = cacheMutex.withLock {
            candidates.count { it.url !in serieMetadataCache }
        }

        // Choose the cheaper verification path:
        // - Path A: intersect catalog pages of the remaining genres when fewer requests are needed.
        // - Path B: fetch individual /media/<slug>/__data.json metadata when fewer uncached candidates exist.
        if (remainingGenrePages <= uncachedCandidates) {
            val allowedUrls = candidates.map { it.url }.toMutableSet()

            for ((genre, firstPage) in otherFirstPages) {
                if (allowedUrls.isEmpty()) break

                val genreUrls = firstPage.animes.map { it.url }.toMutableSet()
                if (firstPage.totalPages > 1) {
                    val moreUrls = (2..firstPage.totalPages).map { p ->
                        async {
                            fetchCatalogPage(
                                page = p,
                                genres = listOf(genre),
                                order = order,
                                statusOngoing = statusOngoing,
                                statusCompleted = statusCompleted,
                                uncensored = uncensored,
                            ).animes.map { it.url }
                        }
                    }.awaitAll().flatten()
                    genreUrls.addAll(moreUrls)
                }
                allowedUrls.retainAll(genreUrls)
            }

            candidates.filter { it.url in allowedUrls }
        } else {
            val requiredGenres = selectedGenres.toSet()
            ensureMetadataCached(candidates)

            cacheMutex.withLock {
                candidates.filter { anime ->
                    val genres = serieMetadataCache[anime.url]?.genres
                    genres != null && genres.containsAll(requiredGenres)
                }
            }
        }
    }

    private suspend fun fetchCatalogPage(
        page: Int,
        genres: List<String>,
        order: String,
        statusOngoing: Boolean,
        statusCompleted: Boolean,
        uncensored: Boolean,
    ): CatalogPageData {
        val urlBuilder = "$baseUrl/catalogo/__data.json".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())

        genres.forEach { genre ->
            urlBuilder.addQueryParameter("genre", genre)
        }
        if (order.isNotEmpty()) {
            urlBuilder.addQueryParameter("order", order)
        }
        if (statusOngoing) {
            urlBuilder.addQueryParameter("status", "emision")
        }
        if (statusCompleted) {
            urlBuilder.addQueryParameter("status", "finalizado")
        }
        if (uncensored) {
            urlBuilder.addQueryParameter("uncensored", "")
        }

        return fetchSemaphore.withPermit {
            client.newCall(GET(urlBuilder.build().toString(), headers))
                .awaitSuccess()
                .use(::parseCatalogPage)
        }
    }

    private suspend fun fetchSerieMetadata(animePath: String): SerieMetadata? {
        val url = "$baseUrl$animePath/__data.json"
        return try {
            fetchSemaphore.withPermit {
                client.newCall(GET(url, headers))
                    .awaitSuccess()
                    .use(::parseSerieMetadata)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSerieMetadata(response: Response): SerieMetadata? {
        val document = response.parseAs<HentailaJsonDto>()
        for (node in document.nodes) {
            if (node?.uses?.params?.contains("slug") == true) {
                val data = node.data ?: continue
                val root = data.getOrNull(0)?.jsonObject ?: continue
                val mediaCode = root["media"]?.jsonPrimitive?.intOrNull ?: continue
                val media = data.getOrNull(mediaCode)?.jsonObject ?: continue

                val genres = media["genres"]?.jsonPrimitive?.intOrNull?.let { genresCode ->
                    data.getOrNull(genresCode)?.jsonArray?.mapNotNull { idElem ->
                        val genreIdx = idElem.jsonPrimitive.intOrNull ?: return@mapNotNull null
                        val genreObj = data.getOrNull(genreIdx)?.jsonObject ?: return@mapNotNull null
                        data.getString(genreObj, "slug")?.lowercase()
                    }?.toSet()
                }.orEmpty()

                val episodesCount = media["episodesCount"]?.jsonPrimitive?.intOrNull
                    ?.let { idx -> data.getOrNull(idx)?.jsonPrimitive?.intOrNull }
                    ?: media["episodes"]?.jsonPrimitive?.intOrNull
                        ?.let { idx -> data.getOrNull(idx)?.jsonArray?.size }
                    ?: 0

                return SerieMetadata(
                    genres = genres,
                    episodesCount = episodesCount,
                )
            }
        }
        return null
    }

    override fun searchAnimeParse(response: Response) = getAnimes(response)

    private fun getAnimes(response: Response): AnimesPage {
        val pageData = parseCatalogPage(response)
        val hasNextPage = pageData.currentPage < pageData.totalPages
        return AnimesPage(pageData.animes.distinctBy { it.url }, hasNextPage)
    }

    private fun parseCatalogPage(response: Response): CatalogPageData {
        val document = response.parseAs<HentailaJsonDto>()

        for (doc in document.nodes) {
            if (doc?.uses?.searchParams != null) {
                val data = doc.data ?: continue
                val result = data.getOrNull(0)?.jsonObject ?: continue

                val resultsCode = result["results"]?.jsonPrimitive?.intOrNull ?: continue
                val animeIdJson = data.getOrNull(resultsCode)?.jsonArray ?: continue
                val animeIds = animeIdJson.map { it.jsonPrimitive.int }

                val paginationCode = result["pagination"]?.jsonPrimitive?.intOrNull ?: -1
                val pagination = data.getOrNull(paginationCode)?.jsonObject

                val currentPageCode = pagination?.get("currentPage")?.jsonPrimitive?.intOrNull ?: -1
                val currentPage = data.getOrNull(currentPageCode)?.jsonPrimitive?.intOrNull ?: -1

                val totalPageCode = pagination?.get("totalPages")?.jsonPrimitive?.intOrNull ?: -1
                val totalPage = data.getOrNull(totalPageCode)?.jsonPrimitive?.intOrNull ?: -1

                val totalRecordsCode = pagination?.get("totalRecords")?.jsonPrimitive?.intOrNull ?: -1
                val totalRecords = data.getOrNull(totalRecordsCode)?.jsonPrimitive?.intOrNull ?: 0

                val animes = animeIds.mapNotNull { id ->
                    val currentAnimeDetails = data.getOrNull(id)?.jsonObject ?: return@mapNotNull null
                    val animeId = data.getString(currentAnimeDetails, "id")
                    val animeTitle = data.getString(currentAnimeDetails, "title") ?: return@mapNotNull null
                    val animeSynopsis = data.getString(currentAnimeDetails, "synopsis")
                    val animeSlug = data.getString(currentAnimeDetails, "slug") ?: return@mapNotNull null

                    SAnime.create().apply {
                        title = animeTitle
                        url = "/media/$animeSlug"
                        description = animeSynopsis
                        animeId?.let {
                            thumbnail_url = "$CDN_BASE_URL/covers/$it.jpg"
                        }
                        update_strategy = AnimeUpdateStrategy.ONLY_FETCH_ONCE
                    }
                }

                return CatalogPageData(
                    animes = animes,
                    currentPage = currentPage,
                    totalPages = totalPage,
                    totalRecords = totalRecords,
                )
            }
        }
        return CatalogPageData(emptyList(), -1, -1, 0)
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val document = response.asJsoup()
        val statusData = document.select("div.flex.flex-wrap.items-center.text-sm span")

        val currentStatus = if (statusData.any { it.text() == "En emisión" }) {
            SAnime.ONGOING
        } else {
            SAnime.COMPLETED
        }

        return SAnime.create().apply {
            thumbnail_url = document.selectFirst("img.object-cover.w-full.aspect-poster")?.attr("src")
            title = document.selectFirst(".grid.items-start h1.text-lead")?.text()!!
            description = document.select(".entry.text-lead.text-sm p").text()
            genre = document.select(".flex-wrap.items-center .btn.btn-xs.rounded-full:not(.sm\\:w-auto)")
                .joinToString { it.text() }
            status = currentStatus
        }
    }

    override fun episodeListParse(response: Response): List<SEpisode> {
        val episodes = mutableListOf<SEpisode>()
        val animeId = Regex("""media/([^/?#]+)""")
            .find(response.request.url.toString())?.groupValues?.get(1)?.lowercase() ?: ""
        val jsoup = response.asJsoup()

        jsoup.select("article.group\\/item").forEach {
            val epNum = it.select("div.bg-line.text-subs span").text()
            val episode = SEpisode.create().apply {
                episode_number = epNum.toFloatOrNull() ?: return@forEach
                name = "Episodio $epNum"
                url = "/media/$animeId/$epNum"
            }
            episodes.add(episode)
        }
        return episodes.reversed()
    }

    private fun JsonArray.getString(obj: JsonObject, key: String): String? {
        val code = obj[key]?.jsonPrimitive?.intOrNull ?: return null
        return this.getOrNull(code)?.jsonPrimitive?.content
    }

    /*--------------------------------Video extractors------------------------------------*/
    private val streamWishExtractor by lazy { StreamWishExtractor(client, headers) }
    private val mp4uploadExtractor by lazy { Mp4uploadExtractor(client) }
    private val voeExtractor by lazy { VoeExtractor(client, headers) }
    private val yourUploadExtractor by lazy { YourUploadExtractor(client) }
    private val burstCloudExtractor by lazy { BurstCloudExtractor(client) }
    private val sendvidExtractor by lazy { SendvidExtractor(client, headers) }
    private val mediaFireExtractor by lazy { MediaFireExtractor(client) }
    private val fireLoadExtractor by lazy { FireLoadExtractor(client) }
    private val vidhideExtractor by lazy { VidHideExtractor(client, headers) }
    private val universalExtractor by lazy { UniversalExtractor(client) }

    override fun videoListRequest(episode: SEpisode): Request {
        val url = "$baseUrl${episode.url}/__data.json"
        return GET(url, headers)
    }

    override fun videoListParse(response: Response): List<Video> {
        val document = response.parseAs<HentailaJsonDto>()
        val serverList = mutableListOf<VideoData>()

        for (each in document.nodes) {
            if (each?.uses?.params != null && each.uses.params.firstOrNull() == "number") {
                val data = each.data ?: continue
                val result = data.getOrNull(0)?.jsonObject ?: continue

                val embedsCode = result["embeds"]?.jsonPrimitive?.intOrNull ?: continue
                val embedData = data.getOrNull(embedsCode)?.jsonObject ?: continue

                val subEmbedDataCode = embedData["SUB"]?.jsonPrimitive?.intOrNull ?: continue
                val subEmbedVideoArray = data.getOrNull(subEmbedDataCode)?.jsonArray ?: continue

                val subEmbedVideoArrayList = subEmbedVideoArray.mapNotNull {
                    it.jsonPrimitive.intOrNull
                }

                for (sourceCode in subEmbedVideoArrayList) {
                    val currentSourceData = data.getOrNull(sourceCode)?.jsonObject ?: continue

                    val serverNameCode = currentSourceData["server"]?.jsonPrimitive?.intOrNull ?: continue
                    val serverUrlCode = currentSourceData["url"]?.jsonPrimitive?.intOrNull ?: continue

                    val serverName = data.getOrNull(serverNameCode)?.jsonPrimitive?.content ?: continue
                    val serverUrl = data.getOrNull(serverUrlCode)?.jsonPrimitive?.content ?: continue

                    serverList.add(VideoData(serverName, serverUrl))
                }
            }
        }

        return serverList
            .partition { it.name.lowercase() == "vip" }
            .let { (vips, others) ->
                val vipVideos = vips.catchingFlatMapBlocking { vip ->
                    universalExtractor.videosFromUrl(
                        vip.url.replace("/play/", "/m3u8/"),
                        origRequestHeader = headers,
                        prefix = "VIP",
                    )
                }
                val otherVideos = others.parallelCatchingFlatMapBlocking { each ->
                    when (each.name.lowercase()) {
                        "streamwish" -> streamWishExtractor.videosFromUrl(each.url, videoNameGen = { "StreamWish:$it" })

                        "mp4upload" -> mp4uploadExtractor.videosFromUrl(each.url, headers = headers, prefix = "Mp4Upload")

                        "voe" -> voeExtractor.videosFromUrl(each.url)

                        "arc" -> listOf(Video(videoUrl = each.url.substringAfter("#"), videoTitle = "Arc"))

                        "yupi", "yourupload" -> yourUploadExtractor.videoFromUrl(each.url, headers = headers)

                        "burst" -> burstCloudExtractor.videoFromUrl(each.url, headers = headers)

                        "sendvid" -> sendvidExtractor.videosFromUrl(each.url)

                        "mediafire" -> mediaFireExtractor.getVideoFromUrl(each.url)

                        "fireload" -> fireLoadExtractor.getVideoFromUrl(each.url)

                        "vidhide" -> vidhideExtractor.videosFromUrl(each.url)

                        else -> emptyList()
                    }
                }
                vipVideos + otherVideos
            }
    }

    override fun List<Video>.sortVideos(): List<Video> {
        val quality = preferences.getString(PREF_QUALITY_KEY, PREF_QUALITY_DEFAULT).orEmpty()
        val server = preferences.getString(PREF_SERVER_KEY, PREF_SERVER_DEFAULT).orEmpty()

        return sortedWith(
            compareBy<Video> { it.videoTitle.contains(server, ignoreCase = true) }
                .thenBy { it.videoTitle.contains(quality) }
                .thenBy { Regex("""(\d+)p""").find(it.videoTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 0 },
        ).reversed()
    }

    override fun getFilterList(): AnimeFilterList = AnimeFilterList(
        AnimeFilter.Header("La búsqueda por texto ignora el filtro"),
        GenreModeFilter(),
        GenreFilter(),
        AnimeFilter.Separator(),
        OrderFilter(),
        AnimeFilter.Separator(),
        StatusOngoingFilter(),
        StatusCompletedFilter(),
        AnimeFilter.Separator(),
        UncensoredFilter(),
    )

    private class StatusOngoingFilter : AnimeFilter.CheckBox("En Emisión")
    private class StatusCompletedFilter : AnimeFilter.CheckBox("Finalizado")
    private class UncensoredFilter : AnimeFilter.CheckBox("Sin Censura")

    private class GenreModeFilter :
        UriPartFilter(
            "Combinar géneros",
            arrayOf(
                "OR (O)" to "or",
                "AND (Y)" to "and",
            ),
        )

    private class OrderFilter :
        UriPartFilter(
            "Ordenar por",
            arrayOf(
                "<Seleccionar>" to "",
                "Populares" to "popular",
                "Agregados recientemente" to "latest_added",
                "Capítulos recientes" to "latest_released",
                "Más capítulos (Desc)" to ORDER_EPISODES_DESC,
                "Menos capítulos (Asc)" to ORDER_EPISODES_ASC,
            ),
        )

    private class GenreCheckBox(
        name: String,
        val uriPart: String,
    ) : AnimeFilter.CheckBox(name, false)

    private class GenreFilter :
        AnimeFilter.Group<GenreCheckBox>(
            "Géneros",
            GENRES.map { GenreCheckBox(it.first, it.second) },
        )

    private open class UriPartFilter(
        displayName: String,
        private val vals: Array<Pair<String, String>>,
    ) : AnimeFilter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
        fun toUriPart() = vals[state].second
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PREF_SERVER_KEY
            title = "Preferred server"
            entries = SERVER_LIST
            entryValues = SERVER_LIST
            setDefaultValue(PREF_SERVER_DEFAULT)
            summary = "%s"
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PREF_QUALITY_KEY
            title = "Preferred quality"
            entries = QUALITY_LIST
            entryValues = QUALITY_LIST
            setDefaultValue(PREF_QUALITY_DEFAULT)
            summary = "%s"
        }.also(screen::addPreference)
    }
}
