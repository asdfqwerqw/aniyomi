package eu.kanade.tachiyomi.data.api

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.history.manga.interactor.GetMangaHistory
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.source.manga.service.MangaSourceManager

class LocalApiServer(
    private val portNumber: Int,
    private val authTokenProvider: () -> String,
    private val getLibraryManga: GetLibraryManga,
    private val getMangaCategories: GetMangaCategories,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getMangaHistory: GetMangaHistory,
    private val getMangaExtensionRepo: GetMangaExtensionRepo,
    private val mangaSourceManager: MangaSourceManager,
) : NanoHTTPD("0.0.0.0", portNumber) {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    override fun serve(session: IHTTPSession): Response {
        if (session.method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""))
        }

        if (session.method != Method.GET) {
            return errorResponse(Response.Status.METHOD_NOT_ALLOWED, "Only GET requests are supported")
        }

        val expectedToken = authTokenProvider().trim()
        if (expectedToken.isNotEmpty() && !isAuthorized(session, expectedToken)) {
            return errorResponse(Response.Status.UNAUTHORIZED, "Invalid or missing API token")
        }

        val path = session.uri.trimEnd('/').ifEmpty { "/" }
        val params = session.parameters

        return try {
            runBlocking(Dispatchers.IO) {
                route(path, params)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "LocalApiServer error handling $path" }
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
                    id = it.id,
                    name = it.name,
                    order = it.order,
                    hidden = it.hidden,
                )
            }
            return jsonResponse(categories)
        }

        if (path == "/api/library") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val categoryId = params.firstParam("categoryId")?.toLongOrNull()
            val sourceId = params.firstParam("sourceId")?.toLongOrNull()
            val unreadOnly = params.firstParam("unreadOnly")?.toBooleanStrictOrNull() == true
            val offset = (params.firstParam("offset")?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val limit = (params.firstParam("limit")?.toIntOrNull() ?: 200).coerceIn(1, 1000)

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

            val manga = buildMergedLibrary(getLibraryManga.await()).firstOrNull { it.id == mangaId }
                ?: return errorResponse(Response.Status.NOT_FOUND, "Manga not found in library")

            val chapters = getChaptersByMangaId.await(mangaId).map {
                ApiChapter(
                    id = it.id,
                    mangaId = it.mangaId,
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

            return if (isChaptersOnly) {
                jsonResponse(chapters)
            } else {
                jsonResponse(ApiMangaDetailResponse(manga = manga, chapters = chapters))
            }
        }

        if (path == "/api/history") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val limit = (params.firstParam("limit")?.toIntOrNull() ?: 50).coerceIn(1, 500)
            val history = getMangaHistory.subscribe(query).first().take(limit).map {
                ApiHistoryItem(
                    id = it.id,
                    mangaId = it.mangaId,
                    chapterId = it.chapterId,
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

        if (path == "/api/sources") {
            val query = params.firstParam("q")?.trim().orEmpty()
            val lang = params.firstParam("lang")?.trim().orEmpty()
            var sources = mangaSourceManager.getCatalogueSources().map { source ->
                ApiMangaSource(
                    id = source.id,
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
            val page = (params.firstParam("page")?.toIntOrNull() ?: 1).coerceAtLeast(1)

            val source = mangaSourceManager.get(sourceId) as? CatalogueSource
                ?: return errorResponse(Response.Status.NOT_FOUND, "Catalogue manga source not found: $sourceId")

            val mangasPage = when (action) {
                "search" -> {
                    val query = params.firstParam("q")?.trim().orEmpty()
                    if (query.isEmpty()) {
                        return errorResponse(Response.Status.BAD_REQUEST, "Missing required query parameter 'q'")
                    }
                    source.getSearchManga(page, query, source.getFilterList())
                }
                "popular" -> source.getPopularManga(page)
                "latest" -> {
                    if (!source.supportsLatest) {
                        return errorResponse(Response.Status.BAD_REQUEST, "Source does not support latest updates")
                    }
                    source.getLatestUpdates(page)
                }
                else -> return errorResponse(Response.Status.NOT_FOUND, "Unknown source action: $action")
            }

            return jsonResponse(
                ApiSourceSearchResponse(
                    sourceId = source.id,
                    sourceName = source.name,
                    page = page,
                    hasNextPage = mangasPage.hasNextPage,
                    results = mangasPage.mangas.map { it.toApiSourceManga() },
                ),
            )
        }

        return errorResponse(Response.Status.NOT_FOUND, "Endpoint not found: $path")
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
                    id = manga.id,
                    sourceId = manga.source,
                    sourceName = sourceName,
                    title = manga.title,
                    url = manga.url,
                    author = manga.author,
                    artist = manga.artist,
                    description = manga.description,
                    genres = manga.genre.orEmpty(),
                    status = manga.status,
                    thumbnailUrl = manga.thumbnailUrl,
                    categoryIds = group.map { it.category }.distinct().sorted(),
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

    private fun SManga.toApiSourceManga(): ApiSourceManga {
        return ApiSourceManga(
            title = title,
            url = url,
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
        if (authHeader != null && authHeader.equals("Bearer $expectedToken", ignoreCase = false)) {
            return true
        }
        val queryToken = session.parameters.firstParam("token")
        return queryToken == expectedToken
    }

    private fun Map<String, List<String>>.firstParam(key: String): String? = this[key]?.firstOrNull()

    private inline fun <reified T> jsonResponse(payload: T, status: Response.Status = Response.Status.OK): Response {
        val body = json.encodeToString(payload)
        return withCors(newFixedLengthResponse(status, "application/json; charset=utf-8", body))
    }

    private fun errorResponse(status: Response.Status, message: String): Response {
        return jsonResponse(ApiErrorResponse(error = message), status)
    }

    private fun withCors(response: Response): Response {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Access-Control-Allow-Methods", "GET, OPTIONS")
        response.addHeader("Access-Control-Allow-Headers", "Authorization, Content-Type")
        return response
    }

    companion object {
        private val LIBRARY_DETAIL_REGEX = Regex("^/api/library/(\\d+)(/chapters)?$")
        private val SOURCE_ACTION_REGEX = Regex("^/api/sources/(-?\\d+)/(search|popular|latest)$")
    }
}
