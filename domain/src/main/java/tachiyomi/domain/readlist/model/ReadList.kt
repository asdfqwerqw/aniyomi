package tachiyomi.domain.readlist.model

import androidx.compose.runtime.Immutable
import tachiyomi.domain.library.manga.LibraryManga

@Immutable
data class ReadList(
    val id: Long,
    val name: String,
    val color: Int,
    val customCoverPath: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        const val DEFAULT_COLOR: Int = -11751600 // 0xFF4CAF50
    }
}

@Immutable
data class ReadListItem(
    val id: Long,
    val readListId: Long,
    val mangaId: Long,
    val position: Int,
)

@Immutable
data class ReadListWithItems(
    val readList: ReadList,
    val items: List<LibraryManga>,
    val categoryIds: Set<Long>,
) {
    val id: Long get() = readList.id
    val name: String get() = readList.name
    val color: Int get() = readList.color
    val customCoverPath: String? get() = readList.customCoverPath
    val firstManga: LibraryManga? get() = items.firstOrNull()
    val totalUnreadCount: Long get() = items.sumOf { it.unreadCount }
    val totalChapters: Long get() = items.sumOf { it.totalChapters }
    val totalReadCount: Long get() = items.sumOf { it.readCount }
    val lastRead: Long get() = items.maxOfOrNull { it.lastRead } ?: 0L
    val latestUpload: Long get() = items.maxOfOrNull { it.latestUpload } ?: 0L
}
