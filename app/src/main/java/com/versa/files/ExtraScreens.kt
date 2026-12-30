package com.versa.files

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(vm: FileManagerViewModel) {
    val st = LocalSettings.current
    val file = vm.archiveFile
    val query = vm.archiveQuery
    var readingNested by remember { mutableStateOf(false) }
    LaunchedEffect(file, query != null, vm.archiveLoading) {
        if (query != null && !vm.archiveLoading) {
            readingNested = true
            vm.indexArchive()
            readingNested = false
        }
    }
    val shown = if (query.isNullOrBlank()) vm.archiveItems
    else remember(query, vm.archiveLoading, readingNested) { vm.archiveSearchResults(query) }
    val listState = remember(query) { androidx.compose.foundation.lazy.LazyListState() }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    // Each folder inside the archive remembers where it was scrolled, so Back returns to the same spot
    val scrolls = remember(file) { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    fun goBack() {
        if (vm.archiveQuery != null) vm.setArchiveSearch(null)
        else if (!vm.archiveUp()) vm.closeArchive()
    }
    BackHandler {
        if (vm.archiveSelected.isNotEmpty()) vm.clearArchiveSelection()
        else goBack()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (query != null) {
                        TextField(
                            value = query,
                            onValueChange = { vm.setArchiveSearch(it) },
                            placeholder = { Text("Search archive") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                                unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent
                            ),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus)
                        )
                        // A search that opens already filled in should not cover the result with the keyboard
                        LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
                    } else {
                        Text(file?.name ?: "Archive", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (vm.archiveSelected.isNotEmpty()) {
                        TextButton(onClick = { vm.extractArchive(true) }) {
                            Text("Extract ${vm.archiveSelected.size}")
                        }
                    } else if (query == null) {
                        IconButton(onClick = { vm.setArchiveSearch("") }) {
                            Icon(Icons.Default.Search, contentDescription = "Search archive")
                        }
                        TextButton(onClick = { vm.extractArchive(false) }) { Text("Extract all") }
                    } else if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.setArchiveSearch("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                }
            )
        }
    ) { padding ->
        val place = vm.archivePrefix to (query != null)
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
        PathRow(onHome = { vm.leaveArchive(null) }) {
            ArchiveCrumbs(
                archive = file,
                prefix = vm.archivePrefix,
                onFolder = { vm.leaveArchive(it) },
                onInside = {
                    if (it != vm.archivePrefix || vm.archiveQuery != null) vm.archiveOpenDir(it)
                }
            )
        }
        HorizontalDivider()
        AnimatedContent(
            targetState = place,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                // Deeper slides in from the right, Back from the left
                val side = if (targetState.first.length >= initialState.first.length) 1 else -1
                (slideInHorizontally(tween(Motion.ENTER)) { side * it / 5 } +
                    fadeIn(tween(Motion.FADE_IN, delayMillis = Motion.FADE_IN_DELAY))) togetherWith
                    fadeOut(tween(Motion.FADE_OUT))
            },
            label = "archive"
        ) { target ->
        // The page that is fading out keeps the list it had
        val kept = remember { arrayOf(shown) }
        if (target == place) kept[0] = shown
        val rows = kept[0]
        val state = if (target.second) listState
        else scrolls.getOrPut(target.first) { androidx.compose.foundation.lazy.LazyListState() }
        Box(Modifier.fillMaxSize()) {
            if (vm.archiveLoading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else if (rows.isEmpty()) {
                Text(
                    if (query.isNullOrBlank()) "This folder is empty"
                    else if (readingNested) "Looking inside the zips\u2026"
                    else "No matches",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = state) {
                    items(rows, key = { it.path }) { e ->
                        val isSel = e.path in vm.archiveSelected
                        val bg = if (isSel) MaterialTheme.colorScheme.secondaryContainer
                        else androidx.compose.ui.graphics.Color.Transparent
                        WithDivider(start = 68.dp) {
Row(
                            Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .combinedClickable(
                                    onClick = {
                                        if (vm.archiveSelected.isNotEmpty()) vm.toggleArchiveSelect(e.path)
                                        else if (e.isDir && !e.path.contains("!/")) {
                                            scrolls.remove(e.path + "/")
                                            vm.archiveOpenDir(e.path + "/")
                                        }
                                        else vm.openArchiveEntry(e)
                                    },
                                    onLongClick = { vm.toggleArchiveSelect(e.path) }
                                )
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileIcon(
                                if (e.isDir) FileKind.FOLDER
                                else kindOfExt(e.name.substringAfterLast('.', "").lowercase()),
                                36.dp
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                if (!query.isNullOrBlank()) {
                                    Text(
                                        "/" + e.path.substringBeforeLast('/', "").replace("!/", "/"),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!e.isDir) {
                                    Text(
                                        formatSize(e.size, st.binaryUnits),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSel) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanerScreen(vm: FileManagerViewModel) {
    val st = LocalSettings.current
    val clipboard = LocalClipboardManager.current
    val copyPaths: (List<String>) -> Unit = { paths ->
        if (paths.isNotEmpty()) {
            clipboard.setText(AnnotatedString(paths.joinToString("\n")))
            vm.showMessage("Copied ${paths.size} path(s)")
        }
    }
    BackHandler { vm.closePage() }
    val selectedSize = remember(vm.cleanSelected, vm.cleanGroups) {
        vm.cleanGroups.sumOf { g ->
            g.files.filter { it.file.absolutePath in vm.cleanSelected }.sumOf { it.size }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cleaner") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePage() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.startCleanScan() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Rescan")
                    }
                }
            )
        },
        bottomBar = {
            if (vm.cleanSelected.isNotEmpty()) {
                BottomAppBar {
                    Text(
                        "${vm.cleanSelected.size} selected  ·  ${formatSize(selectedSize, st.binaryUnits)}",
                        modifier = Modifier
                            .padding(start = 16.dp)
                            .weight(1f)
                    )
                    IconButton(onClick = { copyPaths(vm.cleanSelected.toList()) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy paths of selected files")
                    }
                    Button(
                        onClick = {
                            vm.ask(
                                "Clean ${vm.cleanSelected.size} item(s)?",
                                "${formatSize(selectedSize, st.binaryUnits)} will move to trash (or be deleted if trash is off).",
                                "Clean"
                            ) { vm.cleanSelectedNow() }
                        },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) { Text("Clean") }
                }
            }
        }
    ) { padding0 ->
        PullRefresh(
            busy = vm.cleanScanning,
            onRefresh = { vm.startCleanScan() },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (vm.cleanScanning) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Scanning… ${vm.cleanProgress} files")
                }
            } else if (vm.cleanGroups.isEmpty()) {
                Text(
                    "Nothing to clean. Your storage looks tidy.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    vm.cleanGroups.forEach { g ->
                        item(key = "g:${g.title}") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        g.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        "${g.files.size} item(s)  ·  ${formatSize(g.totalSize, st.binaryUnits)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { copyPaths(g.files.map { it.file.absolutePath }) }) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy paths of this group",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                TextButton(onClick = { vm.toggleCleanGroup(g) }) { Text("Select all") }
                            }
                        }
                        items(g.files, key = { "${g.title}:${it.file.absolutePath}" }) { jf ->
                            val path = jf.file.absolutePath
                            WithDivider(start = 56.dp) {
Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.toggleClean(path) }
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = path in vm.cleanSelected,
                                    onCheckedChange = { vm.toggleClean(path) }
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        jf.file.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        jf.file.parent ?: "",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (jf.size > 0) {
                                    Text(
                                        formatSize(jf.size, st.binaryUnits),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(end = 8.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareScreen(vm: FileManagerViewModel) {
    BackHandler { vm.closePage() }
    val shareContext = androidx.compose.ui.platform.LocalContext.current
    val notifPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    var port by remember { mutableStateOf("8080") }
    var pass by remember { mutableStateOf((100000..999999).random().toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    val running = ShareManager.running

    DisposableEffect(running) {
        view.keepScreenOn = running
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wi-Fi share") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePage() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text("Share a folder over Wi-Fi", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Anyone on the same Wi-Fi who knows the address and password can open the folder in a browser. " +
                    "Keep VersaFiles open while sharing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Folder: ${(ShareManager.folder ?: vm.shareTarget)?.absolutePath ?: ""}",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            if (!running) {
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                    singleLine = true,
                    label = { Text("Port (1024 to 65535)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it.take(32) },
                    singleLine = true,
                    label = { Text("Password") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Allow uploads", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Lets the browser add files to the folder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = ShareManager.allowUploads,
                    onCheckedChange = { ShareManager.allowUploads = it }
                )
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = {
                    if (running) {
                        ShareManager.stop()
                        vm.showMessage("Sharing stopped")
                    } else {
                        val portNum = port.toIntOrNull() ?: 0
                        if (portNum !in 1024..65535) {
                            error = "Choose a port between 1024 and 65535"
                        } else {
                            val root = vm.shareTarget ?: Environment.getExternalStorageDirectory()
                            vm.ask(
                                "Share this folder over Wi-Fi?",
                                "Anyone on this Wi-Fi who knows the address and password can open " +
                                    root.name.ifEmpty { "this folder" } +
                                    (if (ShareManager.allowUploads) " and add files to it." else "."),
                                "Start sharing",
                                destructive = false
                            ) {
                                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        shareContext, android.Manifest.permission.POST_NOTIFICATIONS
                                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    // Sharing works without it, but then there is no notification to see or stop it
                                    notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                }
                                error = ShareManager.start(
                                    shareContext, root, portNum, pass, ShareManager.allowUploads
                                )
                                if (error == null) vm.showMessage("Sharing started")
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (running) "Stop sharing" else "Start sharing") }

            if (running) {
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Open this address on your computer", style = MaterialTheme.typography.labelMedium)
                        Text(ShareManager.url, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text("Password (user name can be anything)", style = MaterialTheme.typography.labelMedium)
                        Text(ShareManager.password, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(ShareManager.url))
                                vm.showMessage("Address copied")
                            }) { Text("Copy address") }
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(ShareManager.password))
                                vm.showMessage("Password copied")
                            }) { Text("Copy password") }
                        }
                    }
                }
            }
        }
    }
}

private val assocCategories = listOf("*image", "*video", "*audio", "*pdf", "*text", "*archive", "*apk")

private val assocGroups = listOf(
    "Images" to listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "svg"),
    "Video" to listOf("mp4", "mkv", "webm", "avi", "mov", "3gp"),
    "Audio" to listOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus"),
    "Documents" to listOf("pdf", "docx", "xlsx", "pptx", "odt", "epub", "rtf", "txt", "md", "csv"),
    "Code and data" to listOf("json", "xml", "html", "css", "js", "kt", "java", "py", "lua", "log", "sql", "yml"),
    "Archives" to listOf("zip", "7z", "rar", "tar", "gz", "iso", "love", "jar"),
    "Apps" to listOf("apk", "apks", "xapk"),
    "Databases" to listOf("db", "sqlite")
)

private fun assocKind(ext: String): FileKind = when {
    ext == "(none)" -> FileKind.OTHER
    ext.startsWith("*") -> when (ext) {
        "*image" -> FileKind.IMAGE
        "*video" -> FileKind.VIDEO
        "*audio" -> FileKind.AUDIO
        "*pdf" -> FileKind.PDF
        "*text" -> FileKind.TEXT
        "*archive" -> FileKind.ARCHIVE
        "*apk" -> FileKind.APK
        else -> FileKind.OTHER
    }
    else -> kindOfExt(ext)
}

/** The app's logo when a default is set, otherwise the icon for that type of file. */
@Composable
internal fun AssocTile(ext: String, current: String?) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        if (current != null) {
            TargetIcon(assocTargetOf(current), 40.dp)
        } else {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) { FileIcon(assocKind(ext), 24.dp) }
        }
    }
}

internal fun assocTitle(ext: String): String =
    if (ext == "(none)") "Files without extension"
    else if (ext.startsWith("*")) OpenWith.categoryLabel(ext)
    else ".$ext"

@Composable
private fun AssocRow(ext: String, current: String?, first: Boolean, last: Boolean, onClick: () -> Unit) {
    GroupedRow(first, last, onClick, 72.dp) {
        AssocTile(ext, current)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(assocTitle(ext), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                if (current == null) "Ask every time" else OpenWith.describe(current),
                style = MaterialTheme.typography.bodySmall,
                color = if (current == null) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.primary
            )
        }
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssociationsScreen(vm: FileManagerViewModel) {
    BackHandler { vm.closePage() }
    val defaults = SharedState.defaults
    var query by remember { mutableStateOf("") }
    var custom by remember { mutableStateOf("") }
    val q = query.trim().trimStart('.').lowercase()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("File associations") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePage() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        vm.ask(
                            "Reset all file associations?",
                            "Every file type will ask which app to use again.",
                            "Reset all"
                        ) { vm.clearAllDefaults() }
                    }) { Text("Reset all") }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            item {
                Text(
                    "Choose which app opens each type of file. Types set to \"Ask every time\" show the Open with list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search file types") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(14.dp)
                ) {
                    Text("Add a custom type", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Write the extension, like .example, then pick the app that opens it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = custom,
                            onValueChange = { v -> custom = v.filter { it.isLetterOrDigit() || it in "._-+" }.take(24) },
                            singleLine = true,
                            placeholder = { Text(".example") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = custom.trim().trimStart('.').isNotEmpty(),
                            onClick = {
                                val e = custom.trim().trimStart('.').substringAfterLast('.').lowercase()
                                if (e.isNotEmpty()) {
                                    vm.editAssociation(e)
                                    custom = ""
                                }
                            }
                        ) { Text("Choose app") }
                    }
                }
            }
            if (q.isEmpty()) {
                item(key = "t:cats") { SectionTitle("By category (covers every type in it)") }
                items(assocCategories.size, key = { "cat:" + assocCategories[it] }) { i ->
                    val key = assocCategories[i]
                    AssocRow(key, defaults[key], i == 0, i == assocCategories.lastIndex) { vm.editAssociation(key) }
                }
            }
            assocGroups.forEach { (title, exts) ->
                val shown = exts.filter { q.isEmpty() || it.contains(q) }
                if (shown.isNotEmpty()) {
                    item(key = "t:$title") { SectionTitle(title) }
                    items(shown.size, key = { "$title:" + shown[it] }) { i ->
                        val ext = shown[i]
                        AssocRow(ext, defaults[ext], i == 0, i == shown.lastIndex) { vm.editAssociation(ext) }
                    }
                }
            }
            val known = assocGroups.flatMap { it.second }.toSet()
            val others = defaults.keys.filter { it !in known && !it.startsWith("*") && (q.isEmpty() || it.contains(q)) }.sorted()
            if (others.isNotEmpty()) {
                item(key = "t:others") { SectionTitle("Your other types") }
                items(others.size, key = { "o:" + others[it] }) { i ->
                    val ext = others[i]
                    AssocRow(ext, defaults[ext], i == 0, i == others.lastIndex) { vm.editAssociation(ext) }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
