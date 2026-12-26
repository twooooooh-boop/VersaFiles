package com.versa.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Picks what to leave out of the search: the direct children of the place being searched. */
@Composable
fun ExcludeDialog(vm: FileManagerViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val type = vm.settings.excludeType
    var picked by remember { mutableStateOf(vm.gExcluded) }
    var children by remember { mutableStateOf<List<File>?>(null) }

    LaunchedEffect(Unit) {
        val scope = vm.gScope
        val folder = vm.gFolder
        val hidden = vm.showHidden
        children = withContext(Dispatchers.IO) {
            val all = storageRoots(context).map { it.dir }
            val roots = when (scope) {
                3 -> listOfNotNull(folder)
                1 -> all.take(1)
                2 -> all.drop(1)
                else -> all
            }
            roots.flatMap { root ->
                root.listFiles().orEmpty()
                    .filter { hidden || !it.name.startsWith(".") }
                    .filter { type == 2 || (type == 0) == it.isDirectory }
                    .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exclude from search") },
        text = {
            val list = children
            if (list == null) {
                CircularProgressIndicator()
            } else if (list.isEmpty()) {
                Text(
                    when (type) {
                        0 -> "No folders here"
                        1 -> "No files here"
                        else -> "Nothing here"
                    }
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(list, key = { it.absolutePath }) { f ->
                        val path = f.absolutePath
                        val checked = path in picked
                        fun flip() {
                            picked = if (path in picked) picked - path else picked + path
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { flip() }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { flip() })
                            FileIcon(
                                if (f.isDirectory) FileKind.FOLDER else kindOfExt(f.extension.lowercase()),
                                28.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // More than one storage is listed, so say which one this is from
                                if (vm.gScope == 0 || vm.gScope == 2) {
                                    Text(
                                        f.parent ?: "",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.setSearchExcluded(picked)
                onDismiss()
            }) { Text("Done") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { picked = emptySet() }) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun ArchiveHitRow(hit: ArchiveHit, onClick: () -> Unit) {
    val st = LocalSettings.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileIcon(
            if (hit.isDir) FileKind.FOLDER
            else kindOfExt(hit.name.substringAfterLast('.', "").lowercase()),
            36.dp
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                hit.archive.name + "/" + hit.path.substringBeforeLast('/', ""),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!hit.isDir) {
                Text(
                    formatSize(hit.size, st.binaryUnits),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}
