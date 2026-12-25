package eu.kanade.tachiyomi.ui.readlist

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.cache.ReadListCoverCache
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.readlist.interactor.AddMangasToReadList
import tachiyomi.domain.readlist.interactor.DeleteReadList
import tachiyomi.domain.readlist.interactor.GetReadLists
import tachiyomi.domain.readlist.interactor.RemoveMangaFromReadList
import tachiyomi.domain.readlist.interactor.ReorderReadListItems
import tachiyomi.domain.readlist.interactor.UpdateReadList
import tachiyomi.domain.readlist.model.ReadListWithItems
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReadListScreenModel(
    private val readListId: Long,
    private val getReadLists: GetReadLists = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val addMangasToReadList: AddMangasToReadList = Injekt.get(),
    private val removeMangaFromReadList: RemoveMangaFromReadList = Injekt.get(),
    private val reorderReadListItems: ReorderReadListItems = Injekt.get(),
    private val updateReadList: UpdateReadList = Injekt.get(),
    private val deleteReadList: DeleteReadList = Injekt.get(),
    private val coverCache: ReadListCoverCache = Injekt.get(),
) : StateScreenModel<ReadListScreenModel.State>(State()) {

    init {
        screenModelScope.launchIO {
            combine(
                getReadLists.subscribeById(readListId),
                getLibraryManga.subscribe(),
            ) { currentList, allLibrary ->
                val currentIds = currentList?.items?.map { it.id }?.toSet().orEmpty()
                val candidates = allLibrary
                    .distinctBy { it.id }
                    .filter { it.id !in currentIds }
                    .sortedBy { it.manga.title.lowercase() }
                currentList to candidates
            }.collectLatest { (currentList, candidates) ->
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        readList = currentList,
                        addableLibraryManga = candidates,
                    )
                }
            }
        }
    }

    fun rename(newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        screenModelScope.launchIO {
            updateReadList.await(id = readListId, name = trimmed)
        }
    }

    fun changeColor(color: Int) {
        screenModelScope.launchIO {
            updateReadList.await(id = readListId, color = color)
        }
    }

    fun setCustomCover(context: Context, uri: Uri) {
        screenModelScope.launchIO {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val path = coverCache.setCustomCover(readListId, stream)
                updateReadList.await(
                    id = readListId,
                    updateCustomCoverPath = true,
                    customCoverPath = path,
                )
            }
        }
    }

    fun clearCustomCover() {
        screenModelScope.launchIO {
            coverCache.deleteCustomCover(readListId)
            updateReadList.await(
                id = readListId,
                updateCustomCoverPath = true,
                customCoverPath = null,
            )
        }
    }

    fun addMangas(mangaIds: List<Long>) {
        if (mangaIds.isEmpty()) return
        screenModelScope.launchIO {
            addMangasToReadList.await(readListId, mangaIds)
        }
    }

    fun removeManga(mangaId: Long) {
        screenModelScope.launchIO {
            removeMangaFromReadList.await(mangaId)
        }
    }

    fun moveItem(fromIndex: Int, toIndex: Int) {
        val items = state.value.readList?.items ?: return
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return
        val mutable = items.map { it.id }.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        screenModelScope.launchIO {
            reorderReadListItems.await(readListId, mutable)
        }
    }

    fun deleteList(onDeleted: () -> Unit) {
        screenModelScope.launchIO {
            coverCache.deleteCustomCover(readListId)
            deleteReadList.await(readListId)
            onDeleted()
        }
    }

    fun reloadLibrary(context: Context) {
        MangaLibraryUpdateJob.startNow(context)
    }

    /**
     * Finds the first unread chapter in Book 1 -> Book N order.
     * If all chapters across all books are read, falls back to Book 1's first chapter.
     */
    suspend fun getResumeTarget(): Pair<Long, Long>? {
        val items = state.value.readList?.items.orEmpty()
        if (items.isEmpty()) return null

        var fallbackFirst: Pair<Long, Long>? = null
        for (item in items) {
            val chapters = getChaptersByMangaId.await(item.id, applyScanlatorFilter = true)
                .sortedWith(tachiyomi.domain.items.chapter.service.getChapterSort(item.manga, sortDescending = false))
            if (fallbackFirst == null && chapters.isNotEmpty()) {
                fallbackFirst = item.id to chapters.first().id
            }
            val firstUnread = chapters.firstOrNull { !it.read }
            if (firstUnread != null) {
                return item.id to firstUnread.id
            }
        }
        return fallbackFirst
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val readList: ReadListWithItems? = null,
        val addableLibraryManga: List<LibraryManga> = emptyList(),
    )
}
