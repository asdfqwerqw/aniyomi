package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.tachiyomi.data.backup.models.BackupReadList
import eu.kanade.tachiyomi.data.backup.models.BackupReadListItem
import tachiyomi.domain.readlist.interactor.GetReadLists
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReadListBackupCreator(
    private val getReadLists: GetReadLists = Injekt.get(),
) {
    suspend operator fun invoke(): List<BackupReadList> {
        return getReadLists.awaitAll()
            .filter { it.items.isNotEmpty() }
            .map { readListWithItems ->
                BackupReadList(
                    name = readListWithItems.name,
                    color = readListWithItems.color,
                    items = readListWithItems.items.mapIndexed { index, libraryManga ->
                        BackupReadListItem(
                            source = libraryManga.manga.source,
                            mangaUrl = libraryManga.manga.url,
                            position = index,
                        )
                    },
                )
            }
    }
}
