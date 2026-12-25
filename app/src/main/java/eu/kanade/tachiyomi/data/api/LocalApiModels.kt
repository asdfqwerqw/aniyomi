package eu.kanade.tachiyomi.data.api

import kotlinx.serialization.Serializable

@Serializable
data class ApiHealthResponse(
    val status: String,
    val app: String,
    val version: String,
    val port: Int,
    val libraryCount: Int,
    val sourceCount: Int,
    val repoCount: Int,
)

@Serializable
data class ApiCategory(
    val id: String,
    val name: String,
    val order: Long,
    val hidden: Boolean,
)

@Serializable
data class ApiLibraryManga(
    val id: String,
    val sourceId: String,
    val sourceName: String,
    val title: String,
    val url: String,
    val author: String?,
    val artist: String?,
    val description: String?,
    val genres: List<String>,
    val status: Long,
    val thumbnailUrl: String?,
    val categoryIds: List<String>,
    val totalChapters: Long,
    val readCount: Long,
    val unreadCount: Long,
    val bookmarkCount: Long,
    val lastRead: Long,
    val latestUpload: Long,
    val dateAdded: Long,
    val favorite: Boolean,
)

@Serializable
data class ApiLibraryResponse(
    val total: Int,
    val items: List<ApiLibraryManga>,
)

@Serializable
data class ApiChapter(
    val id: String,
    val mangaId: String,
    val name: String,
    val url: String,
    val chapterNumber: Double,
    val scanlator: String?,
    val read: Boolean,
    val bookmark: Boolean,
    val lastPageRead: Long,
    val dateUpload: Long,
    val dateFetch: Long,
    val sourceOrder: Long,
)

@Serializable
data class ApiMangaDetailResponse(
    val manga: ApiLibraryManga,
    val chapters: List<ApiChapter>,
)

@Serializable
data class ApiHistoryItem(
    val id: String,
    val mangaId: String,
    val chapterId: String,
    val title: String,
    val chapterNumber: Double,
    val readAt: Long?,
    val readDuration: Long,
    val thumbnailUrl: String?,
)

@Serializable
data class ApiExtensionRepo(
    val baseUrl: String,
    val name: String,
    val shortName: String?,
    val website: String,
    val signingKeyFingerprint: String,
)

@Serializable
data class ApiMangaSource(
    val id: String,
    val name: String,
    val lang: String,
    val supportsLatest: Boolean,
    val isOnline: Boolean,
)

@Serializable
data class ApiSourceManga(
    val title: String,
    val url: String,
    val author: String?,
    val artist: String?,
    val description: String?,
    val genres: List<String>,
    val status: Int,
    val thumbnailUrl: String?,
    val initialized: Boolean,
)

@Serializable
data class ApiSourceSearchResponse(
    val sourceId: String,
    val sourceName: String,
    val page: Int,
    val hasNextPage: Boolean,
    val appliedIncludeTags: List<String> = emptyList(),
    val appliedExcludeTags: List<String> = emptyList(),
    val results: List<ApiSourceManga>,
)

@Serializable
data class ApiSourceFilter(
    val type: String,
    val name: String,
    val state: String? = null,
    val options: List<String> = emptyList(),
    val children: List<ApiSourceFilter> = emptyList(),
)

@Serializable
data class ApiSourceFiltersResponse(
    val sourceId: String,
    val sourceName: String,
    val filters: List<ApiSourceFilter>,
)

@Serializable
data class ApiSourceMangaDetailResponse(
    val sourceId: String,
    val sourceName: String,
    val manga: ApiSourceManga,
)

@Serializable
data class ApiTagStat(
    val tag: String,
    val mangaCount: Int,
    val totalReadChapters: Long,
    val score: Double,
)

@Serializable
data class ApiAuthorStat(
    val name: String,
    val mangaCount: Int,
    val totalReadChapters: Long,
)

@Serializable
data class ApiTasteProfileResponse(
    val totalLibraryManga: Int,
    val startedMangaCount: Int,
    val completedReadMangaCount: Int,
    val totalReadChapters: Long,
    val topTags: List<ApiTagStat>,
    val topAuthors: List<ApiAuthorStat>,
    val topSources: Map<String, Int>,
)

@Serializable
data class ApiReadListItem(
    val mangaId: String,
    val sourceId: String,
    val title: String,
    val position: Int,
    val unreadCount: Long,
    val totalChapters: Long,
)

@Serializable
data class ApiReadList(
    val id: String,
    val name: String,
    val color: Int,
    val itemCount: Int,
    val totalUnreadCount: Long,
    val categoryIds: List<String>,
    val items: List<ApiReadListItem> = emptyList(),
)

@Serializable
data class ApiCreateReadListRequest(
    val name: String,
    val mangaIds: List<String>,
    val color: Int? = null,
)

@Serializable
data class ApiAddReadListItemsRequest(
    val mangaIds: List<String>,
)

@Serializable
data class ApiReorderReadListRequest(
    val orderedMangaIds: List<String>,
)

@Serializable
data class ApiUpdateReadListRequest(
    val name: String? = null,
    val color: Int? = null,
)

@Serializable
data class ApiSetMangaCategoriesRequest(
    val categoryIds: List<String>,
)

@Serializable
data class ApiAddLibraryMangaRequest(
    val sourceId: String,
    val mangaUrl: String,
    val title: String? = null,
    val categoryIds: List<String>? = null,
    val readListId: String? = null,
)

@Serializable
data class ApiWriteSuccessResponse(
    val ok: Boolean,
    val id: String? = null,
    val message: String? = null,
)

@Serializable
data class ApiPairRequest(
    val code: String,
)

@Serializable
data class ApiPairResponse(
    val token: String,
    val port: Int,
)

@Serializable
data class ApiErrorResponse(
    val error: String,
)
