package tachiyomi.data.readlist

import kotlinx.coroutines.flow.Flow
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.readlist.model.ReadList
import tachiyomi.domain.readlist.model.ReadListItem
import tachiyomi.domain.readlist.repository.ReadListRepository

class ReadListRepositoryImpl(
    private val handler: MangaDatabaseHandler,
) : ReadListRepository {

    override fun subscribeAll(): Flow<List<ReadList>> {
        return handler.subscribeToList { read_listsQueries.getAllReadLists(::mapReadList) }
    }

    override suspend fun awaitAll(): List<ReadList> {
        return handler.awaitList { read_listsQueries.getAllReadLists(::mapReadList) }
    }

    override fun subscribeAllItems(): Flow<List<ReadListItem>> {
        return handler.subscribeToList { read_listsQueries.getAllReadListItems(::mapReadListItem) }
    }

    override suspend fun awaitAllItems(): List<ReadListItem> {
        return handler.awaitList { read_listsQueries.getAllReadListItems(::mapReadListItem) }
    }

    override fun subscribeById(id: Long): Flow<ReadList?> {
        return handler.subscribeToOneOrNull { read_listsQueries.getReadListById(id, ::mapReadList) }
    }

    override suspend fun awaitById(id: Long): ReadList? {
        return handler.awaitOneOrNull { read_listsQueries.getReadListById(id, ::mapReadList) }
    }

    override fun subscribeItemsByReadListId(readListId: Long): Flow<List<ReadListItem>> {
        return handler.subscribeToList {
            read_listsQueries.getItemsByReadListId(readListId, ::mapReadListItem)
        }
    }

    override suspend fun awaitItemsByReadListId(readListId: Long): List<ReadListItem> {
        return handler.awaitList {
            read_listsQueries.getItemsByReadListId(readListId, ::mapReadListItem)
        }
    }

    override fun subscribeByMangaId(mangaId: Long): Flow<ReadList?> {
        return handler.subscribeToOneOrNull {
            read_listsQueries.getReadListByMangaId(mangaId, ::mapReadList)
        }
    }

    override suspend fun awaitByMangaId(mangaId: Long): ReadList? {
        return handler.awaitOneOrNull {
            read_listsQueries.getReadListByMangaId(mangaId, ::mapReadList)
        }
    }

    override suspend fun create(name: String, color: Int, mangaIds: List<Long>): Long {
        val now = System.currentTimeMillis()
        var newId = -1L
        handler.await(inTransaction = true) {
            read_listsQueries.insertReadList(
                name = name,
                color = color.toLong(),
                customCoverPath = null,
                createdAt = now,
                updatedAt = now,
            )
            newId = read_listsQueries.selectLastInsertedRowId().executeAsOne()
            mangaIds.forEachIndexed { index, mangaId ->
                read_listsQueries.deleteItemByMangaId(mangaId)
                read_listsQueries.insertOrReplaceItem(
                    readListId = newId,
                    mangaId = mangaId,
                    position = index.toLong(),
                )
            }
            read_listsQueries.deleteEmptyReadLists()
        }
        return newId
    }

    override suspend fun addMangas(readListId: Long, mangaIds: List<Long>) {
        val now = System.currentTimeMillis()
        handler.await(inTransaction = true) {
            var nextPos = read_listsQueries.getMaxPosition(readListId).executeAsOne() + 1L
            for (mangaId in mangaIds) {
                read_listsQueries.deleteItemByMangaId(mangaId)
                read_listsQueries.insertOrReplaceItem(
                    readListId = readListId,
                    mangaId = mangaId,
                    position = nextPos++,
                )
            }
            read_listsQueries.updateReadList(
                name = null,
                color = null,
                updateCustomCoverPath = 0L,
                customCoverPath = null,
                updatedAt = now,
                id = readListId,
            )
            read_listsQueries.deleteEmptyReadLists()
        }
    }

    override suspend fun removeManga(mangaId: Long) {
        handler.await(inTransaction = true) {
            read_listsQueries.deleteItemByMangaId(mangaId)
            read_listsQueries.deleteEmptyReadLists()
        }
    }

    override suspend fun reorderItems(readListId: Long, orderedMangaIds: List<Long>) {
        val now = System.currentTimeMillis()
        handler.await(inTransaction = true) {
            orderedMangaIds.forEachIndexed { index, mangaId ->
                read_listsQueries.updateItemPosition(
                    position = index.toLong(),
                    readListId = readListId,
                    mangaId = mangaId,
                )
            }
            read_listsQueries.updateReadList(
                name = null,
                color = null,
                updateCustomCoverPath = 0L,
                customCoverPath = null,
                updatedAt = now,
                id = readListId,
            )
        }
    }

    override suspend fun update(
        id: Long,
        name: String?,
        color: Int?,
        updateCustomCoverPath: Boolean,
        customCoverPath: String?,
    ) {
        val now = System.currentTimeMillis()
        handler.await {
            read_listsQueries.updateReadList(
                name = name,
                color = color?.toLong(),
                updateCustomCoverPath = if (updateCustomCoverPath) 1L else 0L,
                customCoverPath = customCoverPath,
                updatedAt = now,
                id = id,
            )
        }
    }

    override suspend fun delete(id: Long) {
        handler.await {
            read_listsQueries.deleteReadList(id)
        }
    }

    private fun mapReadList(
        id: Long,
        name: String,
        color: Long,
        customCoverPath: String?,
        createdAt: Long,
        updatedAt: Long,
    ): ReadList {
        return ReadList(
            id = id,
            name = name,
            color = color.toInt(),
            customCoverPath = customCoverPath,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    private fun mapReadListItem(
        id: Long,
        readListId: Long,
        mangaId: Long,
        position: Long,
    ): ReadListItem {
        return ReadListItem(
            id = id,
            readListId = readListId,
            mangaId = mangaId,
            position = position.toInt(),
        )
    }
}
