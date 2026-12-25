package eu.kanade.tachiyomi.ui.readlist

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.readlist.ColorPickerRow
import eu.kanade.presentation.readlist.ReadListColorStripe
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.readlist.model.ReadListWithItems
import tachiyomi.presentation.core.screens.LoadingScreen
import java.io.File

class ReadListScreen(
    val readListId: Long,
) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { ReadListScreenModel(readListId) }
        val state by screenModel.state.collectAsState()

        var menuExpanded by remember { mutableStateOf(false) }
        var showRenameDialog by remember { mutableStateOf(false) }
        var showColorDialog by remember { mutableStateOf(false) }
        var showCoverDialog by remember { mutableStateOf(false) }
        var showAddDialog by remember { mutableStateOf(false) }
        var showDeleteConfirm by remember { mutableStateOf(false) }

        val pickCoverLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) {
                screenModel.setCustomCover(context, uri)
                context.toast("Read list cover updated")
            }
        }

        val readList = state.readList

        androidx.compose.runtime.LaunchedEffect(state.isLoading, readList) {
            if (!state.isLoading && readList == null) {
                navigator.pop()
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Read List") },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Reload") },
                                    onClick = {
                                        menuExpanded = false
                                        screenModel.reloadLibrary(context)
                                        context.toast("Updating library")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Add to list") },
                                    onClick = {
                                        menuExpanded = false
                                        showAddDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Change name") },
                                    onClick = {
                                        menuExpanded = false
                                        showRenameDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Change color") },
                                    onClick = {
                                        menuExpanded = false
                                        showColorDialog = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete list") },
                                    onClick = {
                                        menuExpanded = false
                                        showDeleteConfirm = true
                                    },
                                )
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                if (readList != null && readList.items.isNotEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            scope.launchIO {
                                val target = screenModel.getResumeTarget()
                                withUIContext {
                                    if (target != null) {
                                        context.startActivity(
                                            ReaderActivity.newIntent(context, target.first, target.second),
                                        )
                                    } else {
                                        context.toast("No chapters available")
                                    }
                                }
                            }
                        },
                        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                        text = { Text("Read") },
                    )
                }
            },
        ) { contentPadding ->
            if (state.isLoading) {
                LoadingScreen(Modifier.padding(contentPadding))
                return@Scaffold
            }

            if (readList == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Read list not found")
                }
                return@Scaffold
            }

            val coverModel: Any? = readList.customCoverPath?.let { path ->
                coil3.request.ImageRequest.Builder(context)
                    .data(File(path))
                    .memoryCacheKey("readlist_${readList.id}_${readList.readList.updatedAt}")
                    .diskCacheKey("readlist_${readList.id}_${readList.readList.updatedAt}")
                    .build()
            } ?: readList.firstManga?.manga?.asMangaCover()

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                item(key = "header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(116.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { showCoverDialog = true },
                        ) {
                            if (coverModel != null) {
                                AsyncImage(
                                    model = coverModel,
                                    contentDescription = readList.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            ReadListColorStripe(
                                colorArgb = readList.color,
                                stripeWidth = 12.dp,
                                startOffset = 6.dp,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { showRenameDialog = true },
                                ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = readList.name,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Long-press name to edit · Tap cover for color & image",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Unread chapters: ${readList.totalUnreadCount}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                item(key = "count") {
                    Text(
                        text = "Total ${readList.items.size} books",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                itemsIndexed(
                    items = readList.items,
                    key = { _, item -> item.id },
                ) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { navigator.push(MangaScreen(item.id)) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DragHandle,
                            contentDescription = "Order",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${index + 1}. ${item.manga.title}",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.unreadCount} unread / ${item.totalChapters} chapters",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            enabled = index > 0,
                            onClick = { screenModel.moveItem(index, index - 1) },
                        ) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
                        }
                        IconButton(
                            enabled = index < readList.items.lastIndex,
                            onClick = { screenModel.moveItem(index, index + 1) },
                        ) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
                        }
                        IconButton(
                            onClick = { screenModel.removeManga(item.id) },
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove from list")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }

        if (showRenameDialog && readList != null) {
            var nameText by remember(readList.name) { mutableStateOf(readList.name) }
            AlertDialog(
                onDismissRequest = { showRenameDialog = false },
                title = { Text("Change read list name") },
                text = {
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { nameText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = nameText.isNotBlank(),
                        onClick = {
                            screenModel.rename(nameText)
                            showRenameDialog = false
                        },
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRenameDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        if (showColorDialog && readList != null) {
            var pickedColor by remember(readList.color) { mutableIntStateOf(readList.color) }
            AlertDialog(
                onDismissRequest = { showColorDialog = false },
                title = { Text("Read List color") },
                text = {
                    ColorPickerRow(
                        selectedColor = pickedColor,
                        onSelectColor = { pickedColor = it },
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            screenModel.changeColor(pickedColor)
                            showColorDialog = false
                        },
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showColorDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        if (showCoverDialog && readList != null) {
            ReadListCoverDialog(
                readList = readList,
                onDismiss = { showCoverDialog = false },
                onColorSelected = { screenModel.changeColor(it) },
                onEditCover = {
                    showCoverDialog = false
                    pickCoverLauncher.launch("image/*")
                },
                onResetCover = {
                    screenModel.clearCustomCover()
                    context.toast("Reset to Book 1 cover")
                },
                onShare = {
                    val shareText = buildString {
                        appendLine(readList.name)
                        readList.items.forEachIndexed { idx, item ->
                            appendLine("${idx + 1}. ${item.manga.title}")
                        }
                    }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share read list"))
                },
            )
        }

        if (showAddDialog && readList != null) {
            val selectedIds = remember { mutableStateListOf<Long>() }
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Add manga to ${readList.name}") },
                text = {
                    if (state.addableLibraryManga.isEmpty()) {
                        Text("All library manga are already in this list.")
                    } else {
                        LazyColumn(modifier = Modifier.height(320.dp)) {
                            itemsIndexed(state.addableLibraryManga, key = { _, m -> m.id }) { _, m ->
                                val checked = m.id in selectedIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (checked) selectedIds.remove(m.id) else selectedIds.add(m.id)
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            if (it) selectedIds.add(m.id) else selectedIds.remove(m.id)
                                        },
                                    )
                                    Text(
                                        text = m.manga.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = selectedIds.isNotEmpty(),
                        onClick = {
                            screenModel.addMangas(selectedIds.toList())
                            showAddDialog = false
                        },
                    ) {
                        Text("Add (${selectedIds.size})")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        if (showDeleteConfirm && readList != null) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text("Delete '${readList.name}'?") },
                text = { Text("All books inside will remain in your library as individual entries.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            screenModel.deleteList {
                                scope.launch { navigator.pop() }
                            }
                        },
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

@Composable
private fun ReadListCoverDialog(
    readList: ReadListWithItems,
    onDismiss: () -> Unit,
    onColorSelected: (Int) -> Unit,
    onEditCover: () -> Unit,
    onResetCover: () -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    val coverModel: Any? = readList.customCoverPath?.let { path ->
        coil3.request.ImageRequest.Builder(context)
            .data(File(path))
            .memoryCacheKey("readlist_${readList.id}_${readList.readList.updatedAt}")
            .diskCacheKey("readlist_${readList.id}_${readList.readList.updatedAt}")
            .build()
    } ?: readList.firstManga?.manga?.asMangaCover()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (coverModel != null) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = readList.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    ReadListColorStripe(
                        colorArgb = readList.color,
                        stripeWidth = 14.dp,
                        startOffset = 8.dp,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Read List color:", style = MaterialTheme.typography.titleSmall)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(readList.color)),
                    )
                }

                ColorPickerRow(
                    selectedColor = readList.color,
                    onSelectColor = onColorSelected,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onShare) { Text("Share") }
                        if (readList.customCoverPath != null) {
                            TextButton(onClick = onResetCover) { Text("Reset") }
                        }
                        TextButton(onClick = onEditCover) { Text("Edit") }
                    }
                }
            }
        }
    }
}
