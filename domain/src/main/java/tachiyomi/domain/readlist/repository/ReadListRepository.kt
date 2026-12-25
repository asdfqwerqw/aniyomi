package tachiyomi.domain.readlist.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.readlist.model.ReadList
import tachiyomi.domain.readlist.model.ReadListItem

interface ReadListRepository {
    fun subscribeAll(): Flow<List<ReadList>>
    suspend fun awaitAll(): List<ReadList>
    fun subscribeAllItems(): Flow<List<ReadListItem>>
    suspend fun awaitAllItems(): List<ReadListItem>
    fun subscribeById(id: Long): Flow<ReadList?>
    suspend fun awaitById(id: Long): ReadList?
    fun subscribeItemsByReadListId(readListId: Long): Flow<List<ReadListItem>>
    suspend fun awaitItemsByReadListId(readListId: Long): List<ReadListItem>
    fun subscribeByMangaId(mangaId: Long): Flow<ReadList?>
    suspend fun awaitByMangaId(mangaId: Long): ReadList?
    suspend fun create(name: String, color: Int, mangaIds: List<Long>): Long
    suspend fun addMangas(readListId: Long, mangaIds: List<Long>)
    suspend fun removeManga(mangaId: Long)
    suspend fun reorderItems(readListId: Long, orderedMangaIds: List<Long>)
    suspend fun update(
        id: Long,
        name: String? = null,
        color: Int? = null,
        updateCustomCoverPath: Boolean = false,
        customCoverPath: String? = null,
    )
    suspend fun delete(id: Long)
}
