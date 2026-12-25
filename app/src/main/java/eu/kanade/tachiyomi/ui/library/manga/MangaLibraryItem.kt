package eu.kanade.tachiyomi.ui.library.manga

import eu.kanade.tachiyomi.source.manga.getNameForMangaInfo
import tachiyomi.domain.library.manga.LibraryManga
import tachiyomi.domain.readlist.model.ReadListWithItems
import tachiyomi.domain.source.manga.service.MangaSourceManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaLibraryItem(
    val libraryManga: LibraryManga,
    var downloadCount: Long = -1,
    var unreadCount: Long = -1,
    var isLocal: Boolean = false,
    var sourceLanguage: String = "",
    val readList: ReadListWithItems? = null,
    private val sourceManager: MangaSourceManager = Injekt.get(),
) {
    val isReadList: Boolean
        get() = readList != null

    val displayTitle: String
        get() = readList?.name ?: libraryManga.manga.title

    val effectiveUnreadCount: Long
        get() = readList?.totalUnreadCount ?: libraryManga.unreadCount

    val effectiveTotalChapters: Long
        get() = readList?.totalChapters ?: libraryManga.totalChapters

    val effectiveLastRead: Long
        get() = readList?.lastRead ?: libraryManga.lastRead

    val effectiveHasStarted: Boolean
        get() = readList?.let { it.totalReadCount > 0 } ?: libraryManga.hasStarted

    val effectiveHasBookmarks: Boolean
        get() = readList?.items?.any { it.hasBookmarks } ?: libraryManga.hasBookmarks

    /**
     * Checks if a query matches the manga (or any manga inside a Read List)
     *
     * @param constraint the query to check.
     * @return true if the item matches the query, false otherwise.
     */
    fun matches(constraint: String): Boolean {
        if (readList != null) {
            if (readList.name.contains(constraint, true)) return true
            return readList.items.any { matchesSingle(it, constraint) }
        }
        return matchesSingle(libraryManga, constraint)
    }

    private fun matchesSingle(target: LibraryManga, constraint: String): Boolean {
        val sourceName by lazy { sourceManager.getOrStub(target.manga.source).getNameForMangaInfo() }
        if (constraint.startsWith("id:", true)) {
            val id = constraint.substringAfter("id:").toLongOrNull()
            return target.id == id
        }
        return target.manga.title.contains(constraint, true) ||
            (target.manga.author?.contains(constraint, true) ?: false) ||
            (target.manga.artist?.contains(constraint, true) ?: false) ||
            (target.manga.description?.contains(constraint, true) ?: false) ||
            constraint.split(",").map { it.trim() }.all { subconstraint ->
                checkNegatableConstraint(subconstraint) {
                    sourceName.contains(it, true) ||
                        (target.manga.genre?.any { genre -> genre.equals(it, true) } ?: false)
                }
            }
    }

    private fun checkNegatableConstraint(
        constraint: String,
        predicate: (String) -> Boolean,
    ): Boolean {
        return if (constraint.startsWith("-")) {
            !predicate(constraint.substringAfter("-").trimStart())
        } else {
            predicate(constraint)
        }
    }
}
