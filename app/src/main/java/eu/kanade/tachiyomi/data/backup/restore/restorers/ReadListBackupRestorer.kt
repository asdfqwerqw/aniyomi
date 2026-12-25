package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupReadList
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.readlist.interactor.CreateReadList
import tachiyomi.domain.readlist.interactor.GetReadLists
import tachiyomi.domain.readlist.interactor.UpdateReadList
import tachiyomi.domain.readlist.interactor.AddMangasToReadList
import tachiyomi.domain.readlist.interactor.ReorderReadListItems
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReadListBackupRestorer(
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val getReadLists: GetReadLists = Injekt.get(),
    private val createReadList: CreateReadList = Injekt.get(),
    private val addMangasToReadList: AddMangasToReadList = Injekt.get(),
    private val reorderReadListItems: ReorderReadListItems = Injekt.get(),
    private val updateReadList: UpdateReadList = Injekt.get(),
) {
    suspend operator fun invoke(backupReadLists: List<BackupReadList>) {
        if (backupReadLists.isEmpty()) return

        val existingByName = getReadLists.awaitAll().associateBy { it.name.lowercase() }

        for (backupList in backupReadLists) {
            val resolvedMangaIds = backupList.items
                .sortedBy { it.position }
                .mapNotNull { item ->
                    mangaRepository.getMangaByUrlAndSourceId(item.mangaUrl, item.source)
                        ?.takeIf { it.favorite }
                        ?.id
                }
                .distinct()

            if (resolvedMangaIds.isEmpty()) continue

            val existing = existingByName[backupList.name.trim().lowercase()]
            if (existing != null) {
                updateReadList.await(id = existing.id, color = backupList.color)
                addMangasToReadList.await(existing.id, resolvedMangaIds)
                reorderReadListItems.await(existing.id, resolvedMangaIds)
            } else {
                createReadList.await(
                    name = backupList.name,
                    color = backupList.color,
                    mangaIds = resolvedMangaIds,
                )
            }
        }
    }
}
