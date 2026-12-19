package com.versa.files

import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.filled.ContentCopy
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vm: FileManagerViewModel) {
    val st = LocalSettings.current
    var confirmEmpty by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    BackHandler { vm.closePage() }

    val sorted = remember(vm.trashEntries, vm.trashSizes, vm.trashSort, vm.trashSortAsc) {
        val sizes = vm.trashSizes
        val byName = Comparator<TrashEntry> { a, b ->
            naturalCompare(a.item.name.lowercase(), b.item.name.lowercase())
        }
        val cmp: Comparator<TrashEntry> = when (vm.trashSort) {
            TrashSort.DELETED -> compareBy<TrashEntry> { it.deletedAt }.then(byName)
            TrashSort.NAME -> byName
            TrashSort.SIZE -> compareBy<TrashEntry> { sizes[it.folder.absolutePath] ?: 0L }.then(byName)
            TrashSort.TYPE -> compareBy<TrashEntry> { it.item.extension.lowercase() }.then(byName)
            TrashSort.LOCATION -> compareBy<TrashEntry> { (File(it.original).parent ?: "").lowercase() }.then(byName)
        }
        vm.trashEntries.sortedWith(if (vm.trashSortAsc) cmp else cmp.reversed())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trash") },
                navigationIcon = {
                    IconButton(onClick = vm::closePage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (vm.trashEntries.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { sortOpen = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                            }
                            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                TrashSort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text("Sort by ${s.label.lowercase()}") },
                                        trailingIcon = { if (vm.trashSort == s) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = {
                                            sortOpen = false
                                            vm.changeTrashSort(s)
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Ascending") },
                                    leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                                    trailingIcon = { if (vm.trashSortAsc) Icon(Icons.Default.Check, contentDescription = null) },
                                    onClick = {
                                        sortOpen = false
                                        vm.changeTrashOrder(true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Descending") },
                                    leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                                    trailingIcon = { if (!(vm.trashSortAsc)) Icon(Icons.Default.Check, contentDescription = null) },
                                    onClick = {
                                        sortOpen = false
                                        vm.changeTrashOrder(false)
                                    }
                                )
                            }
                        }
                        IconButton(onClick = {
                            vm.ask(
                                "Restore everything?",
                                "All ${vm.trashEntries.size} item(s) go back to where they were deleted from.",
                                "Restore all",
                                destructive = false
                            ) { vm.restoreAllTrash() }
                        }) {
                            Icon(Icons.Default.RestoreFromTrash, contentDescription = "Restore all")
                        }
                        IconButton(onClick = { confirmEmpty = true }) {
                            Icon(Icons.Default.DeleteForever, contentDescription = "Empty trash")
                        }
                    }
                }
            )
        }
    ) { padding0 ->
        PullRefresh(
            busy = false,
            onRefresh = { vm.loadTrash() },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!st.trashEnabled) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Trash is turned off, so new deletions are permanent. Items already here can still be restored.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.updateSettings { it.copy(trashEnabled = true) } }) {
                        Text("Turn on")
                    }
                }
            }
            if (vm.trashEntries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Trash is empty", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Text(
                    "${vm.trashEntries.size} item(s)  ·  ${formatSize(vm.trashSize, st.binaryUnits)}" +
                        if (st.trashAutoEmptyDays > 0) "  ·  auto-empties after ${st.trashAutoEmptyDays} days" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                val lazyState1 = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().thumbFor(lazyState1), state = lazyState1) {
                    items(sorted, key = { it.folder.absolutePath }) { e ->
                        val item = remember(e.item) { toItem(e.item) }
                        WithDivider(start = 76.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumb(item, false, 44.dp)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    e.original,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Deleted ${formatDate(e.deletedAt, st.dateStyle)}" +
                                        (vm.trashSizes[e.folder.absolutePath]?.let { "  ·  " + formatSize(it, st.binaryUnits) } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { vm.restoreTrash(e) }) {
                                Icon(Icons.Default.Restore, contentDescription = "Restore")
                            }
                            IconButton(onClick = {
                                vm.ask(
                                    "Delete forever?",
                                    "${item.name} will be removed from the trash.",
                                    "Delete forever"
                                ) { vm.purgeTrash(e) }
                            }) {
                                Icon(Icons.Default.DeleteForever, contentDescription = "Delete forever")
                            }
                        }
}
                    }
                }
            }
        }
        }
}

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty trash") },
            text = { Text("Permanently delete everything in the trash? This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    vm.emptyTrash()
                }) { Text("Empty") }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
        )
    }
}

private fun kindLabel(kind: FileKind): String = when (kind) {
    FileKind.IMAGE -> "Images"
    FileKind.VIDEO -> "Videos"
    FileKind.AUDIO -> "Audio"
    FileKind.ARCHIVE -> "Archives"
    FileKind.TEXT -> "Text & code"
    FileKind.APK -> "APKs"
    FileKind.PDF -> "PDF"
    FileKind.OTHER -> "Other"
    FileKind.FOLDER -> "Folders"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyzerScreen(vm: FileManagerViewModel) {
    val binary = LocalSettings.current.binaryUnits
    BackHandler { vm.closePage() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(vm.analysisRoot?.let { "Biggest in " + it.name.ifEmpty { it.path } } ?: "Storage analyzer") },
                navigationIcon = {
                    IconButton(onClick = vm::closePage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = vm::startAnalysis) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan")
                    }
                }
            )
        }
    ) { padding0 ->
        PullRefresh(
            busy = vm.analyzing,
            onRefresh = { vm.startAnalysis() },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        val result = vm.analysis
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (vm.analyzing || result == null) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Scanning… ${vm.scannedCount} files")
                }
            } else {
                val lazyState2 = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().thumbFor(lazyState2), state = lazyState2) {
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                formatSize(result.total, binary),
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text(
                                "in ${result.files} files " + (vm.analysisRoot?.let { "in " + it.name.ifEmpty { it.path } } ?: "on internal storage"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(result.byKind) { pair ->
                        val kind = pair.first
                        val size = pair.second
                        WithDivider(start = 16.dp) {
Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Row {
                                Text(kindLabel(kind), modifier = Modifier.weight(1f))
                                Text(formatSize(size, binary), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(4.dp))
                            val fraction = if (result.total > 0) size.toFloat() / result.total.toFloat() else 0f
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
}
                    }
                    item { SectionTitle("Largest files (tap to show in folder)") }
                    items(result.largest, key = { it.path }) { f ->
                        WithDivider(start = 76.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.showInFolder(f.file) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumb(f, false, 44.dp)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    f.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    f.file.parent ?: "",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(formatSize(f.size, binary))
                        }
}
                    }
                }
            }
        }
        }
}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(vm: FileManagerViewModel) {
    val binary = LocalSettings.current.binaryUnits
    val clipboard = LocalClipboardManager.current
    val copyPaths: (List<String>) -> Unit = { paths ->
        if (paths.isNotEmpty()) {
            clipboard.setText(AnnotatedString(paths.joinToString("\n")))
            vm.showMessage("Copied ${paths.size} path(s)")
        }
    }
    BackHandler { vm.closePage() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Duplicate finder") },
                navigationIcon = {
                    IconButton(onClick = vm::closePage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!vm.dupScanning && vm.dupGroups.isNotEmpty()) {
                        TextButton(onClick = vm::autoSelectDuplicates) { Text("Auto-select") }
                        IconButton(
                            enabled = vm.dupSelected.isNotEmpty(),
                            onClick = { copyPaths(vm.dupSelected.toList()) }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy paths of selected files")
                        }
                        IconButton(
                            enabled = vm.dupSelected.isNotEmpty(),
                            onClick = {
                                vm.ask(
                                    "Delete ${vm.dupSelected.size} duplicate file(s)?",
                                    "They move to trash (or are deleted if trash is off). One copy of each file stays.",
                                    "Delete"
                                ) { vm.deleteSelectedDuplicates() }
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Move selected to trash")
                        }
                    }
                    IconButton(onClick = vm::startDuplicateScan) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan")
                    }
                }
            )
        }
    ) { padding0 ->
        PullRefresh(
            busy = vm.dupScanning,
            onRefresh = { vm.startDuplicateScan() },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (vm.dupScanning) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Scanning… ${vm.dupProgress} files")
                    Text(
                        "Looks for identical files of 64 KB or more",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (vm.dupGroups.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No duplicates found", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val lazyState3 = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().thumbFor(lazyState3), state = lazyState3) {
                    vm.dupGroups.forEach { g ->
                        item(key = "h:${g.key}") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 4.dp, top = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${g.files.size} copies  ·  ${formatSize(g.size, binary)} each",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { copyPaths(g.files.map { it.absolutePath }) }) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy paths of this group",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        items(g.files, key = { it.absolutePath }) { f ->
                            val item = remember(f) { toItem(f) }
                            WithDivider(start = 112.dp) {
Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.toggleDup(f.absolutePath) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = f.absolutePath in vm.dupSelected,
                                    onCheckedChange = { vm.toggleDup(f.absolutePath) }
                                )
                                FileThumb(item, false, 44.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        f.parent ?: "",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
}
                        }
                    }
                }
            }
        }
        }
}
}

private object AppIcons {
    val cache = LruCache<String, Bitmap>(300)
}

@Composable
private fun AppIcon(pkg: String, size: Dp = 44.dp) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(AppIcons.cache.get(pkg), pkg) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                try {
                    val d = context.packageManager.getApplicationIcon(pkg)
                    val b = d.toBitmap(96, 96)
                    AppIcons.cache.put(pkg, b)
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

@Composable
private fun AppActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    WithDivider(start = 40.dp) {
Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
}

private fun appDetail(app: AppInfo, sort: AppSort, st: AppStats?, binary: Boolean): String {
    fun date(t: Long) = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(t))
    fun size(v: Long?) = if (v == null) "…" else formatSize(v, binary)
    return when (sort) {
        AppSort.NAME, AppSort.SIZE -> formatSize(app.size, binary)
        AppSort.INSTALLED -> "Installed " + date(app.installTime)
        AppSort.UPDATED -> "Updated " + date(app.updateTime)
        AppSort.DATA -> "Data " + size(st?.data)
        AppSort.CACHE -> "Cache " + size(st?.cache)
        AppSort.TOTAL -> "Total " + size(st?.total)
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AppsScreen(vm: FileManagerViewModel) {
    val context = LocalContext.current
    val binary = LocalSettings.current.binaryUnits
    var chosen by remember { mutableStateOf<AppInfo?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    var selMenu by remember { mutableStateOf(false) }
    // Changing the sort hides the list, shows a spinner and fades a fresh list in from the top
    var appsResetting by remember { mutableStateOf(false) }
    var appsEpoch by remember { mutableStateOf(0) }
    var appsSortSeen by remember { mutableStateOf(false) }
    LaunchedEffect(vm.appSort, vm.appSortAsc) {
        if (!appsSortSeen) {
            appsSortSeen = true
            return@LaunchedEffect
        }
        appsResetting = true
        appsEpoch += 1
        kotlinx.coroutines.delay(350)
        var waited = 0
        while (vm.appStatsLoading && vm.appSort.needsStats && waited < 50) {
            kotlinx.coroutines.delay(100)
            waited++
        }
        appsResetting = false
    }
    val appsFade by androidx.compose.animation.core.animateFloatAsState(
        if (appsResetting) 0f else 1f,
        androidx.compose.animation.core.tween(Motion.SMALL),
        label = "appsFade"
    )
    val clipboard = LocalClipboardManager.current
    BackHandler { vm.closePage() }
    BackHandler(enabled = vm.appSelected.isNotEmpty()) { vm.clearAppSelection() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { vm.clearAppSelection() }
    }

    val filtered = remember(vm.apps, vm.appQuery, vm.showSystemApps, vm.appSort, vm.appSortAsc, vm.appStats) {
        val q = vm.appQuery.trim().lowercase()
        val list = vm.apps.filter {
            (vm.showSystemApps || !it.system) &&
                (q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q))
        }
        val stats = vm.appStats
        val byName = compareBy<AppInfo> { it.label.lowercase() }
        val cmp: Comparator<AppInfo> = when (vm.appSort) {
            AppSort.NAME -> byName
            AppSort.INSTALLED -> compareBy<AppInfo> { it.installTime }.then(byName)
            AppSort.UPDATED -> compareBy<AppInfo> { it.updateTime }.then(byName)
            AppSort.SIZE -> compareBy<AppInfo> { it.size }.then(byName)
            AppSort.DATA -> compareBy<AppInfo> { stats[it.pkg]?.data ?: -1L }.then(byName)
            AppSort.CACHE -> compareBy<AppInfo> { stats[it.pkg]?.cache ?: -1L }.then(byName)
            AppSort.TOTAL -> compareBy<AppInfo> { stats[it.pkg]?.total ?: -1L }.then(byName)
        }
        list.sortedWith(if (vm.appSortAsc) cmp else cmp.reversed())
    }

    Scaffold(
        topBar = {
            val selectedApps = filtered.filter { it.pkg in vm.appSelected }
            if (selectedApps.isNotEmpty()) {
                TopAppBar(
                    title = {
                        Column {
                            Text("${selectedApps.size} selected")
                            Text(
                                formatSize(selectedApps.sumOf { it.size }, binary),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { vm.clearAppSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.selectApps(filtered.map { it.pkg }) }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                        }
                        Box {
                            IconButton(onClick = { selMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = selMenu, onDismissRequest = { selMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Extract APKs to Downloads") },
                                    leadingIcon = { Icon(Icons.Default.Android, contentDescription = null) },
                                    onClick = {
                                        selMenu = false
                                        vm.clearAppSelection()
                                        vm.backupApps(selectedApps)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share APKs") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = {
                                        selMenu = false
                                        shareFiles(context, selectedApps.map { File(it.apkPath) })
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Uninstall") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    onClick = {
                                        selMenu = false
                                        vm.clearAppSelection()
                                        vm.uninstallApps(selectedApps)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Copy package names") },
                                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        selMenu = false
                                        clipboard.setText(AnnotatedString(selectedApps.joinToString("\n") { it.pkg }))
                                        vm.showMessage("Package names copied")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Invert selection") },
                                    leadingIcon = { Icon(Icons.Default.FlipToBack, contentDescription = null) },
                                    onClick = {
                                        selMenu = false
                                        vm.selectApps(filtered.map { it.pkg }.filter { it !in vm.appSelected })
                                    }
                                )
                            }
                        }
                    }
                )
            } else
            TopAppBar(
                title = {
                    Column {
                        Text("Apps (${filtered.size})")
                        Text(
                            formatSize(filtered.sumOf { it.size }, binary) + " total",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = vm::closePage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortOpen = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                            val access = AppsRepo.hasUsageAccess(context)
                            AppSort.entries.forEach { s ->
                                val needs = s.needsStats && !access
                                DropdownMenuItem(
                                    text = { Text(s.label + if (needs) "  (needs usage access)" else "") },
                                    trailingIcon = { if (vm.appSort == s) Icon(Icons.Default.Check, contentDescription = null) },
                                    onClick = {
                                        sortOpen = false
                                        if (needs) {
                                            vm.showMessage("Allow usage access for VersaFiles, then pick this sort again")
                                            try {
                                                context.startActivity(
                                                    Intent(
                                                        AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS,
                                                        Uri.parse("package:" + context.packageName)
                                                    )
                                                )
                                            } catch (e: Exception) {
                                                try {
                                                    context.startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS))
                                                } catch (e2: Exception) {
                                                    vm.showMessage("Can't open usage access settings")
                                                }
                                            }
                                        } else {
                                            vm.changeAppSort(s)
                                        }
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Ascending") },
                                leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                                trailingIcon = { if (vm.appSortAsc) Icon(Icons.Default.Check, contentDescription = null) },
                                onClick = {
                                    sortOpen = false
                                    vm.changeAppOrder(true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Descending") },
                                leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                                trailingIcon = { if (!(vm.appSortAsc)) Icon(Icons.Default.Check, contentDescription = null) },
                                onClick = {
                                    sortOpen = false
                                    vm.changeAppOrder(false)
                                }
                            )
                        }
                    }
                    IconButton(onClick = { vm.toggleSystemApps() }) {
                        Icon(
                            if (vm.showSystemApps) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Show system apps"
                        )
                    }
                    IconButton(onClick = { vm.loadApps() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload")
                    }
                }
            )
        }
    ) { padding0 ->
        PullRefresh(
            busy = vm.appsLoading,
            onRefresh = { vm.loadApps() },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            OutlinedTextField(
                value = vm.appQuery,
                onValueChange = { vm.updateAppQuery(it) },
                singleLine = true,
                placeholder = { Text("Search apps") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (vm.appStatsLoading && vm.appSort.needsStats) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (vm.appsLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                if (!appsResetting) androidx.compose.runtime.key(appsEpoch) {
                val appsState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(
                    Modifier.fillMaxSize().thumbFor(appsState).alpha(appsFade),
                    state = appsState
                ) {
                    items(filtered, key = { it.pkg }) { app ->
                        val isSel = app.pkg in vm.appSelected
                        val bg = if (isSel) MaterialTheme.colorScheme.secondaryContainer
                        else androidx.compose.ui.graphics.Color.Transparent
                        WithDivider(start = 76.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .combinedClickable(
                                    onClick = {
                                        if (vm.appSelected.isNotEmpty()) vm.toggleAppSelected(app.pkg)
                                        else chosen = app
                                    },
                                    onLongClick = { vm.toggleAppSelected(app.pkg) }
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (vm.appSelected.isNotEmpty()) {
                                Checkbox(checked = isSel, onCheckedChange = null)
                                Spacer(Modifier.width(12.dp))
                            }
                            AppIcon(app.pkg)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    app.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    app.pkg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    appDetail(app, vm.appSort, vm.appStats[app.pkg], binary),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
}
                    }
                }
                }
                if (appsResetting) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                }
            }
        }
        }
}

    chosen?.let { app ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Text(
                        "Version ${app.version.ifEmpty { "?" }}" +
                            if (app.splits.isNotEmpty()) "  ·  ${app.splits.size + 1} APK files" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AppActionRow(Icons.Default.Android, "Extract APK to Downloads") {
                        chosen = null
                        vm.backupApp(app)
                    }
                    AppActionRow(Icons.Default.Share, "Share APK") {
                        chosen = null
                        shareFiles(context, listOf(File(app.apkPath)))
                    }
                    AppActionRow(Icons.Default.OpenInNew, "Open app") {
                        chosen = null
                        val launch = context.packageManager.getLaunchIntentForPackage(app.pkg)
                        if (launch != null) {
                            try {
                                context.startActivity(launch)
                            } catch (e: Exception) {
                                vm.showMessage("Can't open this app")
                            }
                        } else {
                            vm.showMessage("This app has no launcher")
                        }
                    }
                    AppActionRow(Icons.Default.Info, "App info") {
                        chosen = null
                        try {
                            context.startActivity(
                                Intent(
                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${app.pkg}")
                                )
                            )
                        } catch (e: Exception) {
                            vm.showMessage("Can't open app info")
                        }
                    }
                    if (!app.system) {
                        AppActionRow(Icons.Default.Delete, "Uninstall") {
                            chosen = null
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}"))
                                )
                            } catch (e: Exception) {
                                vm.showMessage("Can't uninstall this app")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chosen = null }) { Text("Close") } }
        )
    }
}
