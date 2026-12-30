package com.versa.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.filled.Block
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val searchKindGroups = listOf(
    "Images" to setOf(FileKind.IMAGE),
    "Videos" to setOf(FileKind.VIDEO),
    "Audio" to setOf(FileKind.AUDIO),
    "Docs" to setOf(FileKind.TEXT, FileKind.PDF),
    "Archives" to setOf(FileKind.ARCHIVE),
    "APKs" to setOf(FileKind.APK),
    "Folders" to setOf(FileKind.FOLDER)
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchResultRow(
    item: FileItem,
    query: String,
    location: List<String>,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShowInFolder: () -> Unit
) {
    val st = LocalSettings.current
    val primary = MaterialTheme.colorScheme.primary
    val title = remember(item.name, query, primary) {
        val q = query.trim()
        val idx = if (q.isEmpty()) -1 else item.name.lowercase().indexOf(q.lowercase())
        buildAnnotatedString {
            if (idx < 0) {
                append(item.name)
            } else {
                append(item.name.substring(0, idx))
                withStyle(SpanStyle(color = primary, fontWeight = FontWeight.Bold)) {
                    append(item.name.substring(idx, idx + q.length))
                }
                append(item.name.substring(idx + q.length))
            }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileThumb(item, selected, 44.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge
            )
            PathLine(location)
            val meta = if (item.isDir) formatDate(item.modified, st.dateStyle)
            else formatSize(item.size, st.binaryUnits) + "  ·  " + formatDate(item.modified, st.dateStyle)
            Text(
                meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
        IconButton(onClick = onShowInFolder) {
            Icon(Icons.Default.FolderOpen, contentDescription = "Show in folder")
        }
    }
}

/** Top bar of the search page. The page itself lives inside the normal file screen so selection works. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTopBar(vm: FileManagerViewModel) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (vm.gQuery.isBlank()) focus.requestFocus() }
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.closePage() }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        TextField(
            value = vm.gQuery,
            onValueChange = { vm.setSearchQuery(it) },
            singleLine = true,
            placeholder = { Text("Search files and folders") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (vm.gQuery.isNotEmpty()) {
                    IconButton(onClick = { vm.setSearchQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                vm.rememberSearch()
            }),
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
                .focusRequester(focus)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchBody(vm: FileManagerViewModel) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val roots = remember { storageRoots(context) }
    val hasSd = roots.size > 1
    // Inside "This folder" results, paths start at that folder; the bar above already shows the rest
    val base = if (vm.gScope == 3) vm.gFolder else null

    Column(Modifier.fillMaxSize()) {
        PathRow(onHome = {
            vm.closePage()
            vm.open(null)
        }) {
            val folder = base
            if (folder != null) {
                Breadcrumbs(folder, roots) {
                    vm.closePage()
                    vm.open(it)
                }
            } else {
                Text(
                    when (vm.gScope) {
                        1 -> "Internal storage"
                        2 -> "SD card"
                        else -> "Whole device"
                    },
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (vm.gFolder != null) {
                FilterChip(
                    selected = vm.gScope == 3,
                    onClick = { vm.setSearchScope(3) },
                    label = { Text("This folder") }
                )
            }
            FilterChip(
                selected = vm.gScope == 0,
                onClick = { vm.setSearchScope(0) },
                label = { Text("Whole device") }
            )
            FilterChip(
                selected = vm.gScope == 1,
                onClick = { vm.setSearchScope(1) },
                label = { Text("Internal") }
            )
            if (hasSd) {
                FilterChip(
                    selected = vm.gScope == 2,
                    onClick = { vm.setSearchScope(2) },
                    label = { Text("SD card") }
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            searchKindGroups.forEach { (label, kinds) ->
                FilterChip(
                    selected = kinds.all { it in vm.gKinds },
                    onClick = { vm.toggleSearchKind(kinds) },
                    label = { Text(label) }
                )
            }
        }

        var picking by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = vm.gExcluded.isNotEmpty(),
                onClick = { picking = true },
                leadingIcon = { Icon(Icons.Default.Block, contentDescription = null) },
                label = {
                    Text(if (vm.gExcluded.isEmpty()) "Exclude" else "Excluding ${vm.gExcluded.size}")
                }
            )
            FilterChip(
                selected = vm.gInArchives,
                onClick = { vm.toggleSearchInArchives() },
                label = { Text("Inside archives") }
            )
        }
        if (picking) {
            ExcludeDialog(vm, onDismiss = { picking = false })
        }

        val idle = vm.gQuery.isBlank() && vm.gKinds.isEmpty()
        if (vm.gRunning) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (idle) {
            if (vm.recentSearches.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Type to search your whole device.\nPick a type to browse files of that kind.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp)
                    )
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Recent searches",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.clearRecentSearches() }) { Text("Clear") }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(vm.recentSearches) { q ->
                        WithDivider(start = 56.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.setSearchQuery(q) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.History, contentDescription = null)
                            Spacer(Modifier.width(16.dp))
                            Text(q, style = MaterialTheme.typography.bodyLarge)
                        }
}
                    }
                }
            }
        } else {
            val hits = vm.gArchiveHits
            val count = vm.gResults.size + hits.size
            Text(
                if (vm.gRunning) "Searching\u2026 ${vm.gScanned} items checked  \u00b7  $count found"
                else if (count == 0) "No results"
                else "$count result" + (if (count == 1) "" else "s"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            LazyColumn(Modifier.fillMaxSize()) {
                items(vm.gResults, key = { it.path }) { item ->
                    WithDivider(start = 76.dp) {
SearchResultRow(
                        item = item,
                        query = vm.gQuery,
                        location = remember(item.path, base, roots) {
                            pathParts(item.file.parentFile, roots, base)
                        },
                        selected = item.path in vm.selected,
                        onClick = {
                            if (vm.selected.isNotEmpty()) {
                                vm.toggleSelect(item.path)
                            } else {
                                vm.rememberSearch()
                                if (item.isDir) {
                                    vm.closePage()
                                    vm.open(item.file)
                                } else {
                                    vm.openFileFlow(item, vm.gResults)
                                }
                            }
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.toggleSelect(item.path)
                        },
                        onShowInFolder = { vm.showInFolder(item.file) }
                    )
}
                }
                if (hits.isNotEmpty()) {
                    item {
                        Text(
                            "Inside archives",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    items(hits) { hit ->
                        WithDivider(start = 68.dp) {
                            val location = remember(hit, base, roots) {
                                pathParts(hit.archive.parentFile, roots, base) + hit.archive.name +
                                    hit.path.replace("!/", "/").split('/').dropLast(1)
                            }
                            ArchiveHitRow(hit, location) {
                                vm.rememberSearch()
                                vm.openSearchHit(hit)
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
