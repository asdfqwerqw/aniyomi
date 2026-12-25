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
    val id: Long,
    val name: String,
    val order: Long,
    val hidden: Boolean,
)

@Serializable
data class ApiLibraryManga(
    val id: Long,
    val sourceId: Long,
    val sourceName: String,
    val title: String,
    val url: String,
    val author: String?,
    val artist: String?,
    val description: String?,
    val genres: List<String>,
    val status: Long,
    val thumbnailUrl: String?,
    val categoryIds: List<Long>,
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
    val id: Long,
    val mangaId: Long,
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
    val id: Long,
    val mangaId: Long,
    val chapterId: Long,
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
    val id: Long,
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
    val sourceId: Long,
    val sourceName: String,
    val page: Int,
    val hasNextPage: Boolean,
    val results: List<ApiSourceManga>,
)

@Serializable
data class ApiErrorResponse(
    val error: String,
)
