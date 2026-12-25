package eu.kanade.presentation.readlist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import tachiyomi.domain.readlist.model.ReadList
import tachiyomi.domain.readlist.model.ReadListWithItems

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddToReadListDialog(
    existingLists: List<ReadListWithItems>,
    selectedCount: Int,
    onDismissRequest: () -> Unit,
    onSelectExisting: (Long) -> Unit,
    onCreateNew: (name: String, color: Int) -> Unit,
) {
    var showCreateForm by remember { mutableStateOf(existingLists.isEmpty()) }
    var newName by remember { mutableStateOf("") }
    var selectedColor by remember { mutableIntStateOf(ReadList.DEFAULT_COLOR) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                if (showCreateForm) {
                    "New read list"
                } else {
                    "Add $selectedCount manga to read list"
                },
            )
        },
        text = {
            if (showCreateForm) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Read list name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Stripe color", style = MaterialTheme.typography.labelMedium)
                    ColorPickerRow(
                        selectedColor = selectedColor,
                        onSelectColor = { selectedColor = it },
                    )
                }
            } else {
                Column {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(existingLists, key = { it.id }) { rl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectExisting(rl.id)
                                        onDismissRequest()
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(rl.color)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rl.name, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "${rl.items.size} books",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { showCreateForm = true }) {
                        Text("+ Create new read list")
                    }
                }
            }
        },
        confirmButton = {
            if (showCreateForm) {
                TextButton(
                    enabled = newName.isNotBlank(),
                    onClick = {
                        onCreateNew(newName.trim(), selectedColor)
                        onDismissRequest()
                    },
                ) {
                    Text("Create")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerRow(
    selectedColor: Int,
    onSelectColor: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        READ_LIST_PRESET_COLORS.forEach { argb ->
            val isSelected = argb == selectedColor
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .then(
                        if (isSelected) {
                            Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelectColor(argb) },
            )
        }
    }
}
