package eu.kanade.presentation.library.manga

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import eu.kanade.presentation.library.components.DownloadsBadge
import eu.kanade.presentation.library.components.EntryCompactGridItem
import eu.kanade.presentation.library.components.LanguageBadge
import eu.kanade.presentation.library.components.LazyLibraryGrid
import eu.kanade.presentation.library.components.UnviewedBadge
import eu.kanade.presentation.library.components.globalSearchItem
import eu.kanade.presentation.readlist.ReadListColorStripe
import eu.kanade.tachiyomi.ui.library.manga.MangaLibraryItem
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.library.manga.LibraryManga

@Composable
internal fun MangaLibraryCompactGrid(
    items: List<MangaLibraryItem>,
    showTitle: Boolean,
    columns: Int,
    contentPadding: PaddingValues,
    selection: List<LibraryManga>,
    onClick: (MangaLibraryItem) -> Unit,
    onLongClick: (MangaLibraryItem) -> Unit,
    onClickContinueReading: ((MangaLibraryItem) -> Unit)?,
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
) {
    LazyLibraryGrid(
        modifier = Modifier.fillMaxSize(),
        columns = columns,
        contentPadding = contentPadding,
    ) {
        globalSearchItem(searchQuery, onGlobalSearchClicked)

        items(
            items = items,
            contentType = { "manga_library_compact_grid_item" },
        ) { libraryItem ->
            val manga = libraryItem.libraryManga.manga
            val readList = libraryItem.readList
            val customCover = readList?.customCoverPath
            EntryCompactGridItem(
                isSelected = !libraryItem.isReadList && selection.fastAny { it.id == libraryItem.libraryManga.id },
                title = libraryItem.displayTitle.takeIf { showTitle },
                coverData = MangaCover(
                    mangaId = if (customCover != null) -readList.id else manga.id,
                    sourceId = manga.source,
                    isMangaFavorite = manga.favorite,
                    url = customCover?.let { "file://$it" } ?: manga.thumbnailUrl,
                    lastModified = if (customCover != null) readList.readList.updatedAt else manga.coverLastModified,
                ),
                coverBadgeStart = {
                    DownloadsBadge(count = libraryItem.downloadCount)
                    UnviewedBadge(count = libraryItem.unreadCount)
                },
                coverBadgeEnd = {
                    LanguageBadge(
                        isLocal = libraryItem.isLocal,
                        sourceLanguage = libraryItem.sourceLanguage,
                    )
                },
                coverOverlay = if (readList != null) {
                    {
                        ReadListColorStripe(
                            colorArgb = readList.color,
                            stripeWidth = 8.dp,
                            startOffset = 6.dp,
                        )
                    }
                } else {
                    null
                },
                onLongClick = { onLongClick(libraryItem) },
                onClick = { onClick(libraryItem) },
                onClickContinueViewing = if (onClickContinueReading != null && libraryItem.unreadCount > 0) {
                    { onClickContinueReading(libraryItem) }
                } else {
                    null
                },
            )
        }
    }
}
