package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupReadList
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.readlist.interactor.AddMangasToReadList
import tachiyomi.domain.readlist.interactor.CreateReadList
import tachiyomi.domain.readlist.interactor.GetReadLists
import tachiyomi.domain.readlist.interactor.ReorderReadListItems
import tachiyomi.domain.readlist.interactor.UpdateReadList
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

            // Re-query latest DB state on every iteration so lists deleted by deleteEmptyReadLists()
            // during earlier iterations never cause stale FOREIGN KEY constraint failures.
            val normalizedName = backupList.name.trim().lowercase()
            val existing = getReadLists.awaitAll()
                .firstOrNull { it.name.trim().lowercase() == normalizedName }

            if (existing != null) {
                updateReadList.await(id = existing.id, color = backupList.color)
                addMangasToReadList.await(existing.id, resolvedMangaIds)
                // Preserve backup order first, followed by any remaining local items so positions stay unique
                val updated = getReadLists.awaitById(existing.id)
                val remainingIds = updated?.items
                    ?.map { it.id }
                    ?.filterNot { it in resolvedMangaIds }
                    .orEmpty()
                reorderReadListItems.await(existing.id, resolvedMangaIds + remainingIds)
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
