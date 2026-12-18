package com.versa.files

import android.content.ComponentName
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object TargetIcons {
    val cache = LruCache<String, Bitmap>(200)
}

private fun builtinIcon(id: String): ImageVector = when (id.removePrefix("b:")) {
    "image" -> Icons.Default.Image
    "media" -> Icons.Default.Movie
    "pdf" -> Icons.Default.PictureAsPdf
    "text" -> Icons.Default.Edit
    "archive" -> Icons.Default.FolderZip
    "hex" -> Icons.Default.Memory
    "web" -> Icons.Default.Language
    "sqlite" -> Icons.Default.Storage
    else -> Icons.Default.Description
}

@Composable
internal fun TargetIcon(t: OpenTarget, size: Dp = 40.dp) {
    val context = LocalContext.current
    if (t.builtin) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                builtinIcon(t.id),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.6f)
            )
        }
    } else {
        val bmp by produceState<Bitmap?>(TargetIcons.cache.get(t.id), t.id) {
            if (value == null) {
                value = withContext(Dispatchers.IO) {
                    try {
                        val d = context.packageManager.getActivityIcon(ComponentName(t.pkg, t.cls))
                        val b = d.toBitmap(96, 96)
                        TargetIcons.cache.put(t.id, b)
                        b
                    } catch (e: Throwable) {
                        null
                    }
                }
            }
        }
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            val b = bmp
            if (b != null) {
                val image = remember(b) { b.asImageBitmap() }
                Image(bitmap = image, contentDescription = null, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun TargetList(
    targets: List<OpenTarget>,
    selectedId: String?,
    defaultId: String?,
    onSelect: (String) -> Unit
) {
    var q by remember { mutableStateOf("") }
    val shown = remember(targets, q) {
        val n = q.trim()
        if (n.isEmpty()) targets
        else targets.filter { it.label.contains(n, ignoreCase = true) || it.pkg.contains(n, ignoreCase = true) }
    }
    Column {
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            singleLine = true,
            placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (q.isNotEmpty()) {
                    IconButton(onClick = { q = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            Text(
                "No apps match \u201c${q.trim()}\u201d",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(shown, key = { it.id }) { t ->
                    val isSel = t.id == selectedId
                    WithDivider(start = 68.dp) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSel) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    else Color.Transparent
                                )
                                .clickable { onSelect(t.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TargetIcon(t)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (t.id == defaultId) {
                                    Text(
                                        "Current default",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        if (t.builtin) "Built in" else t.pkg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (isSel) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The "Open with" list with JUST ONCE / ALWAYS, styled after the Android system chooser. */
@Composable
fun OpenWithDialog(
    request: OpenRequest,
    onDismiss: () -> Unit,
    onChoose: (OpenTarget, Boolean) -> Unit,
    onClearDefault: () -> Unit
) {
    var selectedId by remember(request) { mutableStateOf<String?>(null) }
    var defaultCleared by remember(request) { mutableStateOf(false) }
    val selected = request.targets.firstOrNull { it.id == selectedId }
    val defaultId = if (defaultCleared) null else request.currentDefault
    val defaultLabel = request.targets.firstOrNull { it.id == defaultId }?.label
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open with") },
        text = {
            Column {
                Text(
                    if (request.batch.size > 1) "${request.batch.size} APK files" else request.item.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (defaultLabel != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Default for these files: $defaultLabel",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            defaultCleared = true
                            onClearDefault()
                        }) { Text("CLEAR") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TargetList(request.targets, selectedId, defaultId) { selectedId = it }
            }
        },
        dismissButton = {
            TextButton(
                enabled = selected != null,
                onClick = { if (selected != null) onChoose(selected, false) }
            ) { Text("JUST ONCE") }
        },
        confirmButton = {
            if (request.batch.isEmpty()) {
                TextButton(
                    enabled = selected != null,
                    onClick = { if (selected != null) onChoose(selected, true) }
                ) { Text("ALWAYS") }
            }
        }
    )
}

/** Choose (or clear) the default app for a whole file type from Settings. */
@Composable
fun AssociationDialog(
    editor: AssocEditor,
    onSet: (String) -> Unit,
    onAsk: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedId by remember(editor) { mutableStateOf(editor.current) }
    val title = when {
        editor.ext == "(none)" -> "Files without extension"
        editor.ext.startsWith("*") -> OpenWith.categoryLabel(editor.ext) + " open with"
        else -> "Open .${editor.ext} files with"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    if (editor.current == null) "Currently: ask every time"
                    else "Currently: ${OpenWith.describe(editor.current)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                TargetList(editor.targets, selectedId, editor.current) { selectedId = it }
            }
        },
        dismissButton = {
            TextButton(onClick = onAsk) { Text("ASK EVERY TIME") }
        },
        confirmButton = {
            TextButton(
                enabled = selectedId != null,
                onClick = { selectedId?.let { onSet(it) } }
            ) { Text("SET DEFAULT") }
        }
    )
}
