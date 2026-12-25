package eu.kanade.tachiyomi.data.api

import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.history.manga.interactor.GetMangaHistory
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.source.manga.service.MangaSourceManager
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class LocalApiServer(
    private val portNumber: Int,
    private val authTokenProvider: () -> String,
    private val allowWriteProvider: () -> Boolean,
    private val getLibraryManga: GetLibraryManga,
    private val getManga: GetManga,
    private val getMangaCategories: GetMangaCategories,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getMangaHistory: GetMangaHistory,
    private val getMangaExtensionRepo: GetMangaExtensionRepo,
    private val mangaSourceManager: MangaSourceManager,
    private val getReadLists: tachiyomi.domain.readlist.interactor.GetReadLists,
    private val createReadList: tachiyomi.domain.readlist.interactor.CreateReadList,
    private val addMangasToReadList: tachiyomi.domain.readlist.interactor.AddMangasToReadList,
    private val removeMangaFromReadList: tachiyomi.domain.readlist.interactor.RemoveMangaFromReadList,
    private val reorderReadListItems: tachiyomi.domain.readlist.interactor.ReorderReadListItems,
    private val updateReadList: tachiyomi.domain.readlist.interactor.UpdateReadList,
    private val deleteReadList: tachiyomi.domain.readlist.interactor.DeleteReadList,
    private val setMangaCategories: tachiyomi.domain.category.manga.interactor.SetMangaCategories,
    private val networkToLocalManga: tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga,
    private val updateManga: eu.kanade.domain.entries.manga.interactor.UpdateManga,
    private val syncChaptersWithSource: eu.kanade.domain.items.chapter.interactor.SyncChaptersWithSource,
    private val pairCodeExchanger: (String) -> String? = { null },
) : NanoHTTPD("0.0.0.0", portNumber) {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val executor: ExecutorService = Executors.newFixedThreadPool(MAX_WORKERS) { runnable ->
        Thread(runnable, "LocalApiServer-Worker").apply { isDaemon = true }
    }

    init {
        setAsyncRunner(BoundedAsyncRunner(executor))
    }

    override fun stop() {
        super.stop()
        executor.shutdownNow()
    }

    override fun serve(session: IHTTPSession): Response {
        val method = session.method
        if (method != Method.GET && method != Method.POST && method != Method.PUT && method != Method.DELETE) {
            return errorResponse(Response.Status.METHOD_NOT_ALLOWED, "Method $method is not supported")
        }

        val path = session.uri.trimEnd('/').ifEmpty { "/" }

        if (method == Method.POST && path == "/api/pair") {
            return try {
                val req = decodeJsonBody<ApiPairRequest>(session, MAX_PAIR_BODY_BYTES)
                val token = pairCodeExchanger(req.code)
                if (token != null) {
                    jsonResponse(ApiPairResponse(token = token, port = portNumber))
                } else {
                    errorResponse(Response.Status.UNAUTHORIZED, "Invalid or expired pairing code")
                }
            } catch (e: PayloadTooLargeException) {
                errorResponse(STATUS_PAYLOAD_TOO_LARGE, e.message ?: "Payload too large")
            } catch (e: IllegalArgumentException) {
                errorResponse(Response.Status.BAD_REQUEST, e.message ?: "Invalid pairing request")
            } catch (e: Exception) {
                errorResponse(Response.Status.INTERNAL_ERROR, e.message ?: "Pairing error")
            }
        }

        val expectedToken = authTokenProvider().trim()
        if (expectedToken.isEmpty() || !isAuthorized(session, expectedToken)) {
            return errorResponse(Response.Status.UNAUTHORIZED, "Invalid or missing API token")
        }

        val params = session.parameters

        if (method != Method.GET && !allowWriteProvider()) {
            return errorResponse(
                Response.Status.FORBIDDEN,
                "Write API is disabled. Enable 'Allow write API (MCP)' in Aniyomi Advanced Settings.",
            )
        }

        return try {
            runBlocking(Dispatchers.IO) {
                if (method == Method.GET) {
                    route(path, params)
                } else {
                    routeWrite(method, path, session)
                }
            }
        } catch (e: TimeoutCancellationException) {
            errorResponse(Response.Status.INTERNAL_ERROR, "Upstream source request timed out")
        } catch (e: PayloadTooLargeException) {
            errorResponse(STATUS_PAYLOAD_TOO_LARGE, e.message ?: "Payload too large")
        } catch (e: IllegalArgumentException) {
            errorResponse(Response.Status.BAD_REQUEST, e.message ?: "Invalid request parameter")
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "LocalApiServer error handling $method $path" }
            errorResponse(Response.Status.INTERNAL_ERROR, e.message ?: "Internal server error")
        }
    }

    private suspend fun route(path: String, params: Map<String, List<String>>): Response {
        if (path == "/" || path == "/api/health") {
            val libraryCount = getLibraryManga.await().map { it.id }.distinct().size
            val sourceCount = mangaSourceManager.getCatalogueSources().size
            val repoCount = getMangaExtensionRepo.getAll().size
            return jsonResponse(
                ApiHealthResponse(
                    status = "ok",
                    app = "Aniyomi",
                    version = BuildConfig.VERSION_NAME,
                    port = portNumber,
                    libraryCount = libraryCount,
                    sourceCount = sourceCount,
                    repoCount = repoCount,
                ),
            )
        }

        if (path == "/api/categories") {
            val categories = getMangaCategories.await().map {
                ApiCategory(
                    id = it.id.toString(),
                    name = it.name,
                    order = it.order,
                    hidden = it.hidden,
                )
            }
            return jsonResponse(categories)
        }

        if (path == "/api/library/taste-profile") {
            val topLimit = params.parseIntParam("limit", defaultValue = 30, min = 1, max = 100)
            val merged = buildMergedLibrary(getLibraryManga.await())
            return jsonResponse(buildTasteProfile(merged, topLimit))
        }

        if (path == "/api/library") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val categoryId = params.parseOptionalLongParam("categoryId")?.toString()
            val sourceId = params.parseOptionalLongParam("sourceId")?.toString()
            val unreadOnly = params.parseOptionalBooleanParam("unreadOnly") == true
            val offset = params.parseIntParam("offset", defaultValue = 0, min = 0, max = Int.MAX_VALUE)
            val limit = params.parseIntParam("limit", defaultValue = 200, min = 1, max = 1000)

            var items = buildMergedLibrary(getLibraryManga.await())
            if (query.isNotEmpty()) {
                items = items.filter { item ->
                    item.title.contains(query, ignoreCase = true) ||
                        (item.author?.contains(query, ignoreCase = true) == true) ||
                        (item.artist?.contains(query, ignoreCase = true) == true) ||
                        item.genres.any { it.contains(query, ignoreCase = true) }
                }
            }
            if (categoryId != null) {
                items = items.filter { categoryId in it.categoryIds }
            }
            if (sourceId != null) {
                items = items.filter { it.sourceId == sourceId }
            }
            if (unreadOnly) {
                items = items.filter { it.unreadCount > 0 }
            }

            val total = items.size
            val paged = items.drop(offset).take(limit)
            return jsonResponse(ApiLibraryResponse(total = total, items = paged))
        }

        val libraryDetailMatch = LIBRARY_DETAIL_REGEX.matchEntire(path)
        if (libraryDetailMatch != null) {
            val mangaId = libraryDetailMatch.groupValues[1].toLongOrNull()
                ?: return errorResponse(Response.Status.BAD_REQUEST, "Invalid mangaId")
            val isChaptersOnly = libraryDetailMatch.groupValues[2] == "/chapters"

            val manga = getManga.await(mangaId)?.takeIf { it.favorite }
                ?: return errorResponse(Response.Status.NOT_FOUND, "Manga not found in library")

            val chapters = getChaptersByMangaId.await(mangaId)
            val apiChapters = chapters.map {
                ApiChapter(
                    id = it.id.toString(),
                    mangaId = it.mangaId.toString(),
                    name = it.name,
                    url = it.url,
                    chapterNumber = it.chapterNumber,
                    scanlator = it.scanlator,
                    read = it.read,
                    bookmark = it.bookmark,
                    lastPageRead = it.lastPageRead,
                    dateUpload = it.dateUpload,
                    dateFetch = it.dateFetch,
                    sourceOrder = it.sourceOrder,
                )
            }

            if (isChaptersOnly) {
                return jsonResponse(apiChapters)
            }

            val categoryIds = getMangaCategories.await(mangaId).map { it.id.toString() }.ifEmpty { listOf("0") }
            val history = getMangaHistory.await(mangaId)
            val lastRead = history.mapNotNull { it.readAt?.time }.maxOrNull() ?: 0L
            val readCount = chapters.count { it.read }.toLong()
            val totalChapters = chapters.size.toLong()
            val bookmarkCount = chapters.count { it.bookmark }.toLong()
            val latestUpload = chapters.maxOfOrNull { it.dateUpload } ?: 0L
            val sourceName = mangaSourceManager.getOrStub(manga.source).name

            val apiManga = ApiLibraryManga(
                id = manga.id.toString(),
                sourceId = manga.source.toString(),
                sourceName = sourceName,
                title = manga.title,
                url = manga.url,
                author = manga.author,
                artist = manga.artist,
                description = manga.description,
                genres = manga.genre.orEmpty(),
                status = manga.status,
                thumbnailUrl = manga.thumbnailUrl,
                categoryIds = categoryIds,
                totalChapters = totalChapters,
                readCount = readCount,
                unreadCount = (totalChapters - readCount).coerceAtLeast(0L),
                bookmarkCount = bookmarkCount,
                lastRead = lastRead,
                latestUpload = latestUpload,
                dateAdded = manga.dateAdded,
                favorite = manga.favorite,
            )

            return jsonResponse(ApiMangaDetailResponse(manga = apiManga, chapters = apiChapters))
        }

        if (path == "/api/history") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val limit = params.parseIntParam("limit", defaultValue = 50, min = 1, max = 500)
            val history = getMangaHistory.subscribe(query).first().take(limit).map {
                ApiHistoryItem(
                    id = it.id.toString(),
                    mangaId = it.mangaId.toString(),
                    chapterId = it.chapterId.toString(),
                    title = it.title,
                    chapterNumber = it.chapterNumber,
                    readAt = it.readAt?.time,
                    readDuration = it.readDuration,
                    thumbnailUrl = it.coverData.url,
                )
            }
            return jsonResponse(history)
        }

        if (path == "/api/repos") {
            val repos = getMangaExtensionRepo.getAll().map {
                ApiExtensionRepo(
                    baseUrl = it.baseUrl,
                    name = it.name,
                    shortName = it.shortName,
                    website = it.website,
                    signingKeyFingerprint = it.signingKeyFingerprint,
                )
            }
            return jsonResponse(repos)
        }

        if (path == "/api/readlists") {
            val lists = getReadLists.awaitAll().map { rl ->
                ApiReadList(
                    id = rl.id.toString(),
                    name = rl.name,
                    color = rl.color,
                    itemCount = rl.items.size,
                    totalUnreadCount = rl.totalUnreadCount,
                    categoryIds = rl.categoryIds.sorted().map { it.toString() },
                    items = rl.items.mapIndexed { idx, item ->
                        ApiReadListItem(
                            mangaId = item.id.toString(),
                            sourceId = item.manga.source.toString(),
                            title = item.manga.title,
                            position = idx,
                            unreadCount = item.unreadCount,
                            totalChapters = item.totalChapters,
                        )
                    },
                )
            }
            return jsonResponse(lists)
        }

        val readListDetailMatch = READ_LIST_DETAIL_REGEX.matchEntire(path)
        if (readListDetailMatch != null) {
            val readListId = readListDetailMatch.groupValues[1].toLongOrNull()
                ?: return errorResponse(Response.Status.BAD_REQUEST, "Invalid readListId")
            val rl = getReadLists.awaitById(readListId)
                ?: return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
            return jsonResponse(
                ApiReadList(
                    id = rl.id.toString(),
                    name = rl.name,
                    color = rl.color,
                    itemCount = rl.items.size,
                    totalUnreadCount = rl.totalUnreadCount,
                    categoryIds = rl.categoryIds.sorted().map { it.toString() },
                    items = rl.items.mapIndexed { idx, item ->
                        ApiReadListItem(
                            mangaId = item.id.toString(),
                            sourceId = item.manga.source.toString(),
                            title = item.manga.title,
                            position = idx,
                            unreadCount = item.unreadCount,
                            totalChapters = item.totalChapters,
                        )
                    },
                ),
            )
        }

        if (path == "/api/sources") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val lang = params.firstParam("lang")?.trim().orEmpty()
            var sources = mangaSourceManager.getCatalogueSources().map { source ->
                ApiMangaSource(
                    id = source.id.toString(),
                    name = source.name,
                    lang = source.lang,
                    supportsLatest = source.supportsLatest,
                    isOnline = source is HttpSource,
                )
            }
            if (query.isNotEmpty()) {
                sources = sources.filter { it.name.contains(query, ignoreCase = true) }
            }
            if (lang.isNotEmpty()) {
                sources = sources.filter { it.lang.equals(lang, ignoreCase = true) }
            }
            return jsonResponse(sources.sortedBy { it.name.lowercase() })
        }

        val sourceActionMatch = SOURCE_ACTION_REGEX.matchEntire(path)
        if (sourceActionMatch != null) {
            val sourceId = sourceActionMatch.groupValues[1].toLongOrNull()
                ?: return errorResponse(Response.Status.BAD_REQUEST, "Invalid sourceId")
            val action = sourceActionMatch.groupValues[2]

            val source = mangaSourceManager.get(sourceId) as? CatalogueSource
                ?: return errorResponse(Response.Status.NOT_FOUND, "Catalogue manga source not found: $sourceId")

            if (action == "filters") {
                val filterList = withTimeout(SOURCE_TIMEOUT_MS) { source.getFilterList() }
                return jsonResponse(
                    ApiSourceFiltersResponse(
                        sourceId = source.id.toString(),
                        sourceName = source.name,
                        filters = serializeFilters(filterList),
                    ),
                )
            }

            if (action == "manga") {
                val rawUrl = params.firstParam("url")?.trim().orEmpty()
                if (rawUrl.isEmpty()) {
                    return errorResponse(Response.Status.BAD_REQUEST, "Missing required query parameter 'url'")
                }
                val normalizedUrl = normalizeMangaUrlForSource(source, rawUrl)
                val inputManga = SManga.create().apply {
                    url = normalizedUrl
                    title = ""
                }
                val details = withTimeout(SOURCE_TIMEOUT_MS) {
                    source.getMangaDetails(inputManga)
                }
                return jsonResponse(
                    ApiSourceMangaDetailResponse(
                        sourceId = source.id.toString(),
                        sourceName = source.name,
                        manga = details.toApiSourceManga(fallbackUrl = normalizedUrl),
                    ),
                )
            }

            val page = params.parseIntParam("page", defaultValue = 1, min = 1, max = 500)
            var appliedInclude: List<String> = emptyList()
            var appliedExclude: List<String> = emptyList()

            val mangasPage = when (action) {
                "search" -> {
                    val query = params.firstParam("q")?.trim().orEmpty()
                    val includeTags = params.parseCsvParam("includeTags")
                    val excludeTags = params.parseCsvParam("excludeTags")
                    if (query.isEmpty() && includeTags.isEmpty() && excludeTags.isEmpty()) {
                        return errorResponse(
                            Response.Status.BAD_REQUEST,
                            "At least one of 'q', 'includeTags', or 'excludeTags' is required",
                        )
                    }
                    withTimeout(SOURCE_TIMEOUT_MS) {
                        val filters = source.getFilterList()
                        val matched = applyTagFilters(filters, includeTags, excludeTags)
                        appliedInclude = matched.first
                        appliedExclude = matched.second
                        source.getSearchManga(page, query, filters)
                    }
                }
                "popular" -> withTimeout(SOURCE_TIMEOUT_MS) { source.getPopularManga(page) }
                "latest" -> {
                    if (!source.supportsLatest) {
                        return errorResponse(Response.Status.BAD_REQUEST, "Source does not support latest updates")
                    }
                    withTimeout(SOURCE_TIMEOUT_MS) { source.getLatestUpdates(page) }
                }
                else -> return errorResponse(Response.Status.NOT_FOUND, "Unknown source action: $action")
            }

            return jsonResponse(
                ApiSourceSearchResponse(
                    sourceId = source.id.toString(),
                    sourceName = source.name,
                    page = page,
                    hasNextPage = mangasPage.hasNextPage,
                    appliedIncludeTags = appliedInclude,
                    appliedExcludeTags = appliedExclude,
                    results = mangasPage.mangas.map { it.toApiSourceManga() },
                ),
            )
        }

        return errorResponse(Response.Status.NOT_FOUND, "Endpoint not found: $path")
    }

    private fun normalizeMangaUrlForSource(source: CatalogueSource, rawUrl: String): String {
        if (!rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true)) {
            return rawUrl
        }
        val httpSource = source as? HttpSource
            ?: throw IllegalArgumentException("Absolute URL is only supported for HTTP sources")
        val targetUri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("Malformed manga url")
        }
        val baseUri = try {
            URI(httpSource.baseUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("Source baseUrl is invalid")
        }
        val sameOrigin = targetUri.scheme.equals(baseUri.scheme, ignoreCase = true) &&
            targetUri.host.equals(baseUri.host, ignoreCase = true) &&
            targetUri.port == baseUri.port
        if (!sameOrigin) {
            throw IllegalArgumentException("Manga URL origin does not match source baseUrl (${httpSource.baseUrl})")
        }
        val baseClean = httpSource.baseUrl.trimEnd('/')
        return rawUrl.removePrefix(baseClean).ifEmpty { "/" }
    }

    private fun serializeFilters(filters: List<*>): List<ApiSourceFilter> {
        return filters.mapNotNull { item ->
            when (item) {
                is Filter.CheckBox -> ApiSourceFilter(
                    type = "checkbox",
                    name = item.name,
                    state = item.state.toString(),
                )
                is Filter.TriState -> ApiSourceFilter(
                    type = "tristate",
                    name = item.name,
                    state = when (item.state) {
                        Filter.TriState.STATE_INCLUDE -> "include"
                        Filter.TriState.STATE_EXCLUDE -> "exclude"
                        else -> "ignore"
                    },
                )
                is Filter.Select<*> -> ApiSourceFilter(
                    type = "select",
                    name = item.name,
                    state = item.values.getOrNull(item.state)?.toString(),
                    options = item.values.map { it.toString() },
                )
                is Filter.Sort -> ApiSourceFilter(
                    type = "sort",
                    name = item.name,
                    state = item.state?.let { "${item.values.getOrNull(it.index) ?: it.index}:${if (it.ascending) "asc" else "desc"}" },
                    options = item.values.toList(),
                )
                is Filter.Text -> ApiSourceFilter(
                    type = "text",
                    name = item.name,
                    state = item.state,
                )
                is Filter.Group<*> -> ApiSourceFilter(
                    type = "group",
                    name = item.name,
                    children = serializeFilters(item.state),
                )
                is Filter.Header -> ApiSourceFilter(type = "header", name = item.name)
                else -> null
            }
        }
    }

    private fun applyTagFilters(
        filterList: FilterList,
        includeTags: List<String>,
        excludeTags: List<String>,
    ): Pair<List<String>, List<String>> {
        if (includeTags.isEmpty() && excludeTags.isEmpty()) {
            return emptyList<String>() to emptyList()
        }
        val includeSet = includeTags.map { it.lowercase() }.toSet()
        val excludeSet = excludeTags.map { it.lowercase() }.toSet()
        val matchedInclude = mutableListOf<String>()
        val matchedExclude = mutableListOf<String>()

        fun visit(items: List<*>) {
            for (item in items) {
                when (item) {
                    is Filter.CheckBox -> {
                        val key = item.name.trim().lowercase()
                        if (key in includeSet) {
                            item.state = true
                            matchedInclude.add(item.name)
                        }
                    }
                    is Filter.TriState -> {
                        val key = item.name.trim().lowercase()
                        when {
                            key in includeSet -> {
                                item.state = Filter.TriState.STATE_INCLUDE
                                matchedInclude.add(item.name)
                            }
                            key in excludeSet -> {
                                item.state = Filter.TriState.STATE_EXCLUDE
                                matchedExclude.add(item.name)
                            }
                        }
                    }
                    is Filter.Group<*> -> visit(item.state)
                }
            }
        }

        visit(filterList)
        return matchedInclude.distinct() to matchedExclude.distinct()
    }

    private fun buildTasteProfile(library: List<ApiLibraryManga>, topLimit: Int): ApiTasteProfileResponse {
        val tagCounts = mutableMapOf<String, Int>()
        val tagReadChapters = mutableMapOf<String, Long>()
        val tagScores = mutableMapOf<String, Double>()
        val authorCounts = mutableMapOf<String, Int>()
        val authorReadChapters = mutableMapOf<String, Long>()
        val sourceCounts = mutableMapOf<String, Int>()

        var startedCount = 0
        var completedReadCount = 0
        var totalReadChapters = 0L

        for (item in library) {
            if (item.readCount > 0) startedCount++
            if (item.totalChapters > 0 && item.unreadCount == 0L) completedReadCount++
            totalReadChapters += item.readCount

            sourceCounts[item.sourceName] = (sourceCounts[item.sourceName] ?: 0) + 1

            val completionRatio = if (item.totalChapters > 0) {
                item.readCount.toDouble() / item.totalChapters.toDouble()
            } else {
                0.0
            }
            val weight = 1.0 + completionRatio + (item.readCount.coerceAtMost(100).toDouble() / 50.0)

            for (rawGenre in item.genres) {
                val tag = rawGenre.trim()
                if (tag.isEmpty()) continue
                tagCounts[tag] = (tagCounts[tag] ?: 0) + 1
                tagReadChapters[tag] = (tagReadChapters[tag] ?: 0L) + item.readCount
                tagScores[tag] = (tagScores[tag] ?: 0.0) + weight
            }

            val author = item.author?.trim().orEmpty()
            if (author.isNotEmpty()) {
                authorCounts[author] = (authorCounts[author] ?: 0) + 1
                authorReadChapters[author] = (authorReadChapters[author] ?: 0L) + item.readCount
            }
        }

        val topTags = tagCounts.keys
            .map { tag ->
                val rawScore = tagScores[tag] ?: 0.0
                ApiTagStat(
                    tag = tag,
                    mangaCount = tagCounts[tag] ?: 0,
                    totalReadChapters = tagReadChapters[tag] ?: 0L,
                    score = (rawScore * 100.0).roundToInt() / 100.0,
                )
            }
            .sortedByDescending { it.score }
            .take(topLimit)

        val topAuthors = authorCounts.keys
            .map { author ->
                ApiAuthorStat(
                    name = author,
                    mangaCount = authorCounts[author] ?: 0,
                    totalReadChapters = authorReadChapters[author] ?: 0L,
                )
            }
            .sortedWith(compareByDescending<ApiAuthorStat> { it.mangaCount }.thenByDescending { it.totalReadChapters })
            .take(20)

        return ApiTasteProfileResponse(
            totalLibraryManga = library.size,
            startedMangaCount = startedCount,
            completedReadMangaCount = completedReadCount,
            totalReadChapters = totalReadChapters,
            topTags = topTags,
            topAuthors = topAuthors,
            topSources = sourceCounts.entries.sortedByDescending { it.value }.associate { it.key to it.value },
        )
    }

    private fun buildMergedLibrary(entries: List<LibraryManga>): List<ApiLibraryManga> {
        return entries
            .groupBy { it.id }
            .values
            .map { group ->
                val first = group.first()
                val manga = first.manga
                val sourceName = mangaSourceManager.getOrStub(manga.source).name
                ApiLibraryManga(
                    id = manga.id.toString(),
                    sourceId = manga.source.toString(),
                    sourceName = sourceName,
                    title = manga.title,
                    url = manga.url,
                    author = manga.author,
                    artist = manga.artist,
                    description = manga.description,
                    genres = manga.genre.orEmpty(),
                    status = manga.status,
                    thumbnailUrl = manga.thumbnailUrl,
                    categoryIds = group.map { it.category }.distinct().sorted().map { it.toString() },
                    totalChapters = first.totalChapters,
                    readCount = first.readCount,
                    unreadCount = first.unreadCount,
                    bookmarkCount = first.bookmarkCount,
                    lastRead = first.lastRead,
                    latestUpload = first.latestUpload,
                    dateAdded = manga.dateAdded,
                    favorite = manga.favorite,
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    private fun SManga.toApiSourceManga(fallbackUrl: String = ""): ApiSourceManga {
        val safeUrl = runCatching { url }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallbackUrl
        val safeTitle = runCatching { title }.getOrNull().orEmpty()
        return ApiSourceManga(
            title = safeTitle,
            url = safeUrl,
            author = author,
            artist = artist,
            description = description,
            genres = getGenres().orEmpty(),
            status = status,
            thumbnailUrl = thumbnail_url,
            initialized = initialized,
        )
    }

    private fun isAuthorized(session: IHTTPSession, expectedToken: String): Boolean {
        val authHeader = session.headers["authorization"] ?: session.headers["Authorization"]
        if (authHeader == null || !authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return false
        }
        val candidate = authHeader.substring(7).trim()
        return MessageDigest.isEqual(
            candidate.toByteArray(StandardCharsets.UTF_8),
            expectedToken.toByteArray(StandardCharsets.UTF_8),
        )
    }

    private fun Map<String, List<String>>.firstParam(key: String): String? = this[key]?.firstOrNull()

    private fun Map<String, List<String>>.parseOptionalLongParam(key: String): Long? {
        val raw = firstParam(key)?.trim() ?: return null
        if (raw.isEmpty()) return null
        return raw.toLongOrNull() ?: throw IllegalArgumentException("Invalid integer parameter '$key': $raw")
    }

    private fun Map<String, List<String>>.parseOptionalBooleanParam(key: String): Boolean? {
        val raw = firstParam(key)?.trim() ?: return null
        if (raw.isEmpty()) return null
        return raw.toBooleanStrictOrNull() ?: throw IllegalArgumentException("Invalid boolean parameter '$key': $raw")
    }

    private fun Map<String, List<String>>.parseIntParam(key: String, defaultValue: Int, min: Int, max: Int): Int {
        val raw = firstParam(key)?.trim() ?: return defaultValue
        if (raw.isEmpty()) return defaultValue
        val parsed = raw.toIntOrNull() ?: throw IllegalArgumentException("Invalid integer parameter '$key': $raw")
        return parsed.coerceIn(min, max)
    }

    private fun Map<String, List<String>>.parseCsvParam(key: String): List<String> {
        val raw = firstParam(key)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    private inline fun <reified T> jsonResponse(payload: T, status: Response.IStatus = Response.Status.OK): Response {
        val body = json.encodeToString(payload)
        return newFixedLengthResponse(status, "application/json; charset=utf-8", body)
    }

    private fun errorResponse(status: Response.IStatus, message: String): Response {
        return jsonResponse(ApiErrorResponse(error = message), status)
    }

    private class BoundedAsyncRunner(
        private val executor: ExecutorService,
    ) : AsyncRunner {
        private val running = Collections.synchronizedList(mutableListOf<ClientHandler>())

        override fun closeAll() {
            for (clientHandler in ArrayList(running)) {
                clientHandler.close()
            }
        }

        override fun closed(clientHandler: ClientHandler) {
            running.remove(clientHandler)
        }

        override fun exec(code: ClientHandler) {
            running.add(code)
            try {
                executor.execute(code)
            } catch (_: Exception) {
                running.remove(code)
                code.close()
            }
        }
    }

    private suspend fun routeWrite(method: Method, path: String, session: IHTTPSession): Response {
        if (method == Method.POST && path == "/api/library") {
            val req = decodeJsonBody<ApiAddLibraryMangaRequest>(session)
            val sourceId = req.sourceId.trim().toLongOrNull()
                ?: throw IllegalArgumentException("Invalid sourceId")
            val source = mangaSourceManager.get(sourceId) as? CatalogueSource
                ?: return errorResponse(Response.Status.NOT_FOUND, "Manga source not found: $sourceId")
            val rawUrl = req.mangaUrl.trim()
            if (rawUrl.isEmpty()) throw IllegalArgumentException("mangaUrl cannot be empty")
            val normalizedUrl = normalizeMangaUrlForSource(source, rawUrl)

            val validatedCategoryIds = req.categoryIds?.let { rawIds ->
                val filtered = parseIdList(rawIds, "categoryIds").filter { it != 0L }
                val existingCategoryIds = getMangaCategories.await().map { it.id }.toSet()
                val unknownIds = filtered.filter { it !in existingCategoryIds }
                if (unknownIds.isNotEmpty()) {
                    throw IllegalArgumentException("Unknown category ID(s): ${unknownIds.joinToString(", ")}")
                }
                filtered
            }

            val validatedReadListId = req.readListId?.trim()?.takeIf { it.isNotEmpty() }?.let { rawId ->
                val parsedId = rawId.toLongOrNull() ?: throw IllegalArgumentException("Invalid readListId")
                if (getReadLists.awaitById(parsedId) == null) {
                    return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
                }
                parsedId
            }

            val inputManga = SManga.create().apply {
                url = normalizedUrl
                title = req.title?.trim().orEmpty()
            }
            val fetched = withTimeout(SOURCE_TIMEOUT_MS) {
                source.getMangaDetails(inputManga)
            }
            val resolvedTitle = runCatching { fetched.title }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: req.title?.trim()?.takeIf { it.isNotBlank() }
                ?: normalizedUrl
            fetched.url = normalizedUrl
            fetched.title = resolvedTitle

            val localManga = networkToLocalManga.await(fetched.toDomainManga(source.id))
            updateManga.awaitUpdateFromSource(localManga, fetched, manualFetch = true)
            if (!localManga.favorite) {
                updateManga.awaitUpdateFavorite(localManga.id, true)
            }

            val chapterCount = runCatching {
                withTimeout(SOURCE_TIMEOUT_MS) {
                    val freshManga = getManga.await(localManga.id) ?: localManga
                    val rawChapters = source.getChapterList(fetched)
                    if (rawChapters.isNotEmpty()) {
                        syncChaptersWithSource.await(rawChapters, freshManga, source, manualFetch = true)
                    }
                    getChaptersByMangaId.await(localManga.id).size
                }
            }.getOrElse { getChaptersByMangaId.await(localManga.id).size }

            if (validatedCategoryIds != null) {
                setMangaCategories.await(localManga.id, validatedCategoryIds)
            }
            if (validatedReadListId != null) {
                addMangasToReadList.await(validatedReadListId, listOf(localManga.id))
            }

            return jsonResponse(
                ApiWriteSuccessResponse(
                    ok = true,
                    id = localManga.id.toString(),
                    message = "Added '$resolvedTitle' to library ($chapterCount chapters)",
                ),
                Response.Status.CREATED,
            )
        }

        if (method == Method.POST && path == "/api/readlists") {
            val req = decodeJsonBody<ApiCreateReadListRequest>(session)
            val name = req.name.trim()
            if (name.isEmpty()) throw IllegalArgumentException("Read list name cannot be empty")
            val mangaIds = parseIdList(req.mangaIds, "mangaIds")
            if (mangaIds.isEmpty()) throw IllegalArgumentException("mangaIds cannot be empty")
            validateLibraryMangaIds(mangaIds)
            val id = createReadList.await(
                name = name,
                color = req.color ?: tachiyomi.domain.readlist.model.ReadList.DEFAULT_COLOR,
                mangaIds = mangaIds,
            )
            return jsonResponse(
                ApiWriteSuccessResponse(ok = true, id = id.toString(), message = "Read list created"),
                Response.Status.CREATED,
            )
        }

        val addItemsMatch = READ_LIST_ITEMS_REGEX.matchEntire(path)
        if (method == Method.POST && addItemsMatch != null) {
            val readListId = addItemsMatch.groupValues[1].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid readListId")
            val req = decodeJsonBody<ApiAddReadListItemsRequest>(session)
            val mangaIds = parseIdList(req.mangaIds, "mangaIds")
            if (mangaIds.isEmpty()) throw IllegalArgumentException("mangaIds cannot be empty")
            if (getReadLists.awaitById(readListId) == null) {
                return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
            }
            validateLibraryMangaIds(mangaIds)
            addMangasToReadList.await(readListId, mangaIds)
            return jsonResponse(ApiWriteSuccessResponse(ok = true, id = readListId.toString(), message = "Items added"))
        }

        val reorderMatch = READ_LIST_ORDER_REGEX.matchEntire(path)
        if (method == Method.PUT && reorderMatch != null) {
            val readListId = reorderMatch.groupValues[1].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid readListId")
            val req = decodeJsonBody<ApiReorderReadListRequest>(session)
            val orderedIds = parseIdList(req.orderedMangaIds, "orderedMangaIds")
            if (orderedIds.isEmpty()) throw IllegalArgumentException("orderedMangaIds cannot be empty")
            val existing = getReadLists.awaitById(readListId)
                ?: return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
            val existingItemIds = existing.items.map { it.id }
            val existingSet = existingItemIds.toSet()
            val foreign = orderedIds.filter { it !in existingSet }
            if (foreign.isNotEmpty()) {
                throw IllegalArgumentException("Manga ID(s) not in this read list: ${foreign.joinToString(", ")}")
            }
            val orderedSet = orderedIds.toSet()
            val fullOrder = orderedIds + existingItemIds.filter { it !in orderedSet }
            reorderReadListItems.await(readListId, fullOrder)
            return jsonResponse(ApiWriteSuccessResponse(ok = true, id = readListId.toString(), message = "Order updated"))
        }

        val readListDetailMatch = READ_LIST_DETAIL_REGEX.matchEntire(path)
        if (readListDetailMatch != null) {
            val readListId = readListDetailMatch.groupValues[1].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid readListId")
            if (getReadLists.awaitById(readListId) == null) {
                return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
            }
            if (method == Method.PUT) {
                val req = decodeJsonBody<ApiUpdateReadListRequest>(session)
                if (req.name == null && req.color == null) {
                    throw IllegalArgumentException("At least one of 'name' or 'color' must be provided")
                }
                if (req.name != null && req.name.trim().isEmpty()) {
                    throw IllegalArgumentException("Read list name cannot be empty")
                }
                updateReadList.await(id = readListId, name = req.name, color = req.color)
                return jsonResponse(ApiWriteSuccessResponse(ok = true, id = readListId.toString(), message = "Read list updated"))
            }
            if (method == Method.DELETE) {
                deleteReadList.await(readListId)
                return jsonResponse(ApiWriteSuccessResponse(ok = true, id = readListId.toString(), message = "Read list deleted"))
            }
        }

        val removeItemMatch = READ_LIST_SINGLE_ITEM_REGEX.matchEntire(path)
        if (method == Method.DELETE && removeItemMatch != null) {
            val readListId = removeItemMatch.groupValues[1].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid readListId")
            val mangaId = removeItemMatch.groupValues[2].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid mangaId")
            val readList = getReadLists.awaitById(readListId)
                ?: return errorResponse(Response.Status.NOT_FOUND, "Read list not found")
            if (readList.items.none { it.id == mangaId }) {
                return errorResponse(Response.Status.NOT_FOUND, "Manga not found in this read list")
            }
            removeMangaFromReadList.await(mangaId)
            return jsonResponse(ApiWriteSuccessResponse(ok = true, id = mangaId.toString(), message = "Manga removed from read list"))
        }

        val categoriesMatch = LIBRARY_CATEGORIES_REGEX.matchEntire(path)
        if (method == Method.PUT && categoriesMatch != null) {
            val mangaId = categoriesMatch.groupValues[1].toLongOrNull()
                ?: throw IllegalArgumentException("Invalid mangaId")
            val manga = getManga.await(mangaId)?.takeIf { it.favorite }
                ?: return errorResponse(Response.Status.NOT_FOUND, "Manga not found in library")
            val req = decodeJsonBody<ApiSetMangaCategoriesRequest>(session)
            val categoryIds = parseIdList(req.categoryIds, "categoryIds").filter { it != 0L }
            val existingCategoryIds = getMangaCategories.await().map { it.id }.toSet()
            val unknownIds = categoryIds.filter { it !in existingCategoryIds }
            if (unknownIds.isNotEmpty()) {
                throw IllegalArgumentException("Unknown category ID(s): ${unknownIds.joinToString(", ")}")
            }
            setMangaCategories.await(manga.id, categoryIds)
            return jsonResponse(ApiWriteSuccessResponse(ok = true, id = manga.id.toString(), message = "Categories updated"))
        }

        return errorResponse(Response.Status.NOT_FOUND, "Write endpoint not found: $method $path")
    }

    private suspend fun validateLibraryMangaIds(mangaIds: List<Long>) {
        val libraryIds = getLibraryManga.await().map { it.id }.toSet()
        val missing = mangaIds.filter { it !in libraryIds }
        if (missing.isNotEmpty()) {
            throw IllegalArgumentException("Manga ID(s) not found in library: ${missing.joinToString(", ")}")
        }
    }

    private inline fun <reified T> decodeJsonBody(
        session: IHTTPSession,
        maxBytes: Long = MAX_WRITE_BODY_BYTES,
    ): T {
        val contentLength = session.headers["content-length"]?.trim()?.toLongOrNull()
            ?: throw IllegalArgumentException("Missing or invalid Content-Length header")
        if (contentLength <= 0L) {
            throw IllegalArgumentException("Missing JSON request body")
        }
        if (contentLength > maxBytes) {
            throw PayloadTooLargeException("Request body exceeds maximum size of $maxBytes bytes")
        }
        val expected = contentLength.toInt()
        val buffer = ByteArray(expected)
        val stream = session.inputStream
        var offset = 0
        while (offset < expected) {
            val read = stream.read(buffer, offset, expected - offset)
            if (read == -1) break
            offset += read
        }
        val rawBody = String(buffer, 0, offset, Charsets.UTF_8)
        return try {
            json.decodeFromString<T>(rawBody)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid JSON body: ${e.message}")
        }
    }

    private fun parseIdList(ids: List<String>, fieldName: String): List<Long> {
        return ids.map { raw ->
            raw.trim().toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer ID in '$fieldName': $raw")
        }.distinct()
    }

    private class PayloadTooLargeException(message: String) : Exception(message)

    companion object {
        private const val MAX_WORKERS = 8
        private const val SOURCE_TIMEOUT_MS = 20_000L
        private const val MAX_PAIR_BODY_BYTES = 4_096L
        private const val MAX_WRITE_BODY_BYTES = 1_048_576L
        private val STATUS_PAYLOAD_TOO_LARGE = object : Response.IStatus {
            override fun getDescription(): String = "413 Payload Too Large"
            override fun getRequestStatus(): Int = 413
        }
        private val LIBRARY_DETAIL_REGEX = Regex("^/api/library/(\\d+)(/chapters)?$")
        private val LIBRARY_CATEGORIES_REGEX = Regex("^/api/library/(\\d+)/categories$")
        private val READ_LIST_DETAIL_REGEX = Regex("^/api/readlists/(\\d+)$")
        private val READ_LIST_ITEMS_REGEX = Regex("^/api/readlists/(\\d+)/items$")
        private val READ_LIST_SINGLE_ITEM_REGEX = Regex("^/api/readlists/(\\d+)/items/(\\d+)$")
        private val READ_LIST_ORDER_REGEX = Regex("^/api/readlists/(\\d+)/order$")
        private val SOURCE_ACTION_REGEX = Regex("^/api/sources/(-?\\d+)/(search|popular|latest|filters|manga)$")
    }
}
