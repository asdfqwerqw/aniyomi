package tachiyomi.domain.readlist.interactor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.readlist.model.ReadList
import tachiyomi.domain.readlist.model.ReadListWithItems
import tachiyomi.domain.readlist.repository.ReadListRepository

class GetReadLists(
    private val readListRepository: ReadListRepository,
    private val getLibraryManga: GetLibraryManga,
) {
    fun subscribeAll(): Flow<List<ReadListWithItems>> {
        return combine(
            readListRepository.subscribeAll(),
            readListRepository.subscribeAllItems(),
            getLibraryManga.subscribe(),
        ) { lists, items, library ->
            assemble(lists, items, library)
        }
    }

    suspend fun awaitAll(): List<ReadListWithItems> {
        val lists = readListRepository.awaitAll()
        val items = readListRepository.awaitAllItems()
        val library = getLibraryManga.await()
        return assemble(lists, items, library)
    }

    fun subscribeById(readListId: Long): Flow<ReadListWithItems?> {
        return combine(
            readListRepository.subscribeById(readListId),
            readListRepository.subscribeItemsByReadListId(readListId),
            getLibraryManga.subscribe(),
        ) { list, items, library ->
            if (list == null) null else assemble(listOf(list), items, library).firstOrNull()
        }
    }

    suspend fun awaitById(readListId: Long): ReadListWithItems? {
        val list = readListRepository.awaitById(readListId) ?: return null
        val items = readListRepository.awaitItemsByReadListId(readListId)
        val library = getLibraryManga.await()
        return assemble(listOf(list), items, library).firstOrNull()
    }

    private fun assemble(
        lists: List<ReadList>,
        items: List<tachiyomi.domain.readlist.model.ReadListItem>,
        library: List<LibraryManga>,
    ): List<ReadListWithItems> {
        val libraryByMangaId = library.groupBy { it.id }
        val itemsByListId = items.groupBy { it.readListId }
        return lists.map { readList ->
            val rawItems = itemsByListId[readList.id].orEmpty().sortedBy { it.position }
            val resolved = mutableListOf<LibraryManga>()
            val categoryIds = mutableSetOf<Long>()
            for (item in rawItems) {
                val entries = libraryByMangaId[item.mangaId].orEmpty()
                if (entries.isNotEmpty()) {
                    resolved.add(entries.first())
                    entries.forEach { categoryIds.add(it.category) }
                }
            }
            if (categoryIds.isEmpty() && resolved.isNotEmpty()) {
                categoryIds.add(0L)
            }
            ReadListWithItems(
                readList = readList,
                items = resolved,
                categoryIds = categoryIds,
            )
        }
    }
}

class GetReadListByMangaId(
    private val readListRepository: ReadListRepository,
    private val getReadLists: GetReadLists,
) {
    fun subscribe(mangaId: Long): Flow<ReadListWithItems?> {
        return combine(
            readListRepository.subscribeByMangaId(mangaId),
            getReadLists.subscribeAll(),
        ) { list, all ->
            if (list == null) null else all.firstOrNull { it.id == list.id }
        }
    }

    suspend fun await(mangaId: Long): ReadListWithItems? {
        val list = readListRepository.awaitByMangaId(mangaId) ?: return null
        return getReadLists.awaitById(list.id)
    }
}

class CreateReadList(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(
        name: String,
        color: Int = ReadList.DEFAULT_COLOR,
        mangaIds: List<Long>,
    ): Long {
        return readListRepository.create(name.trim(), color, mangaIds.distinct())
    }
}

class AddMangasToReadList(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(readListId: Long, mangaIds: List<Long>) {
        if (mangaIds.isEmpty()) return
        readListRepository.addMangas(readListId, mangaIds.distinct())
    }
}

class RemoveMangaFromReadList(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(mangaId: Long) {
        readListRepository.removeManga(mangaId)
    }
}

class ReorderReadListItems(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(readListId: Long, orderedMangaIds: List<Long>) {
        readListRepository.reorderItems(readListId, orderedMangaIds)
    }
}

class UpdateReadList(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(
        id: Long,
        name: String? = null,
        color: Int? = null,
        updateCustomCoverPath: Boolean = false,
        customCoverPath: String? = null,
    ) {
        readListRepository.update(
            id = id,
            name = name?.trim(),
            color = color,
            updateCustomCoverPath = updateCustomCoverPath,
            customCoverPath = customCoverPath,
        )
    }
}

class DeleteReadList(
    private val readListRepository: ReadListRepository,
) {
    suspend fun await(id: Long) {
        readListRepository.delete(id)
    }
}
