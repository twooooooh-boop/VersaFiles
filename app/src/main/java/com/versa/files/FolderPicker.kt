package com.versa.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

/** Simple in-app folder chooser: browse, make a new folder, then pick the current one. */
@Composable
fun FolderPickerDialog(
    start: File,
    roots: List<StorageRoot>,
    title: String,
    confirmLabel: String,
    onPick: (File) -> Unit,
    onDismiss: () -> Unit
) {
    var current by remember { mutableStateOf(start) }
    var showNew by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val rootPaths = remember(roots) { roots.map { it.dir.absolutePath } }
    val dirs = remember(current, reload) {
        (current.listFiles() ?: emptyArray<File>())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase() }
    }
    val canGoUp = current.absolutePath !in rootPaths && current.parentFile != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                if (roots.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        roots.forEachIndexed { i, r ->
                            TextButton(onClick = { current = r.dir }) {
                                Text(if (i == 0) "Internal" else "SD card")
                            }
                        }
                    }
                }
                Text(
                    current.absolutePath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (canGoUp) {
                        item {
                            WithDivider(start = 36.dp) {
Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { current = current.parentFile ?: current }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = null)
                                Spacer(Modifier.width(12.dp))
                                Text("Up one level")
                            }
}
                        }
                    }
                    items(dirs, key = { it.absolutePath }) { d ->
                        WithDivider(start = 36.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { current = d }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
}
                    }
                    if (dirs.isEmpty()) {
                        item {
                            Text(
                                "No folders here",
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(current) }) { Text(confirmLabel) } },
        dismissButton = {
            Row {
                TextButton(onClick = { showNew = true }) { Text("New folder") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )

    if (showNew) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("New folder") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Name") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val f = File(current, FileOps.cleanName(name))
                        if (f.exists() || f.mkdirs()) current = f
                        reload++
                        showNew = false
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } }
        )
    }
}
