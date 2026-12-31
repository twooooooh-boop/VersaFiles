package com.versa.files

import androidx.lifecycle.repeatOnLifecycle
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface UiDialog {
    data class Delete(val files: List<File>, val trash: Boolean) : UiDialog
    data class BatchRename(val files: List<File>) : UiDialog
    data class Encrypt(val files: List<File>) : UiDialog
    data class Decrypt(val file: File) : UiDialog
    data class Rename(val file: File) : UiDialog
    data object NewFolder : UiDialog
    data object NewFile : UiDialog
    data object GoTo : UiDialog
    data object Filter : UiDialog
    data class Compress(val files: List<File>) : UiDialog
    data class Info(val files: List<File>) : UiDialog
    data class ExtractTo(val file: File) : UiDialog
}

private data class Quick(val id: String, val name: String, val dir: File, val icon: ImageVector)

private data class QuickEntry(val q: Quick, val on: Boolean)

/** Folder sizes shown under each quick access entry; kept so they show instantly next time. */
private val quickStats = mutableStateMapOf<String, Pair<Long, Int>>()

private suspend fun folderStats(dir: File): Pair<Long, Int> = withContext(Dispatchers.IO) {
    var size = 0L
    var files = 0
    var n = 0
    for (f in dir.walkTopDown()) {
        if ((n++ and 255) == 0) ensureActive()
        if (f.isFile) {
            size += f.length()
            files++
        }
    }
    size to files
}

private fun builtinQuick(): List<Quick> {
    val pub = { d: String -> Environment.getExternalStoragePublicDirectory(d) }
    val root = Environment.getExternalStorageDirectory()
    return listOf(
        Quick("downloads", "Downloads", pub(Environment.DIRECTORY_DOWNLOADS), Icons.Default.Download),
        Quick("dcim", "Camera (DCIM)", pub(Environment.DIRECTORY_DCIM), Icons.Default.CameraAlt),
        Quick("pictures", "Pictures", pub(Environment.DIRECTORY_PICTURES), Icons.Default.Image),
        Quick("movies", "Movies", pub(Environment.DIRECTORY_MOVIES), Icons.Default.Movie),
        Quick("music", "Music", pub(Environment.DIRECTORY_MUSIC), Icons.Default.MusicNote),
        Quick("documents", "Documents", pub(Environment.DIRECTORY_DOCUMENTS), Icons.Default.Description),
        Quick("screenshots", "Screenshots", File(pub(Environment.DIRECTORY_PICTURES), "Screenshots"), Icons.Default.Image),
        Quick("whatsapp", "WhatsApp media", File(root, "Android/media/com.whatsapp/WhatsApp/Media"), Icons.Default.Chat),
        Quick("telegram", "Telegram", File(root, "Android/media/org.telegram.messenger/Telegram"), Icons.Default.Chat)
    ).filter { it.dir.exists() }
}

/** Turns the saved setup into the full ordered list (shown and hidden). */
private fun resolveQuick(cfg: List<String>?): List<QuickEntry> {
    val builtin = builtinQuick()
    val byId = builtin.associateBy { it.id }
    val out = ArrayList<QuickEntry>()
    val seen = HashSet<String>()
    for (line in cfg ?: emptyList()) {
        val i = line.indexOf('|')
        if (i < 1) continue
        val on = line.substring(0, i) == "1"
        val id = line.substring(i + 1)
        if (!seen.add(id)) continue
        if (id.startsWith("dir:")) {
            val f = File(id.removePrefix("dir:"))
            out.add(QuickEntry(Quick(id, f.name.ifEmpty { "/" }, f, Icons.Default.Folder), on))
        } else {
            byId[id]?.let { out.add(QuickEntry(it, on)) }
        }
    }
    for (b in builtin) if (b.id !in seen) out.add(QuickEntry(b, true))
    return out
}

private fun encodeQuick(list: List<QuickEntry>): List<String> =
    list.map { (if (it.on) "1|" else "0|") + it.q.id }

private data class StorageInfo(val root: StorageRoot, val total: Long, val free: Long)

private fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.IMAGES -> Icons.Default.Image
    Category.VIDEOS -> Icons.Default.Movie
    Category.AUDIO -> Icons.Default.MusicNote
    Category.DOCUMENTS -> Icons.Default.Description
    Category.APKS -> Icons.Default.Android
    Category.ARCHIVES -> Icons.Default.FolderZip
    Category.OTHERS -> Icons.Default.MoreHoriz
}

private val appsColor = Color(0xFF00ACC1)

private fun categoryColor(c: Category): Color = when (c) {
    Category.IMAGES -> Color(0xFF43A047)
    Category.VIDEOS -> Color(0xFFE53935)
    Category.AUDIO -> Color(0xFF8E24AA)
    Category.DOCUMENTS -> Color(0xFF1E88E5)
    Category.APKS -> Color(0xFF3DDC84)
    Category.ARCHIVES -> Color(0xFFF9A825)
    Category.OTHERS -> Color(0xFF78909C)
}

/** Identifies one folder/category/home view for the slide transition; depth tells forward from backward. */
private data class NavFrame(val key: String, val depth: Int)

/** What a view showed, kept so it can slide out with its own content instead of the new folder's. */
private class NavSnap(val dir: File?, val cat: Category?, val items: List<FileItem>, val loading: Boolean)

@Composable
fun FileManagerScreen(vm0: FileManagerViewModel, tabs: TabsViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val vms = tabs.ids.map { id ->
        if (id == 0) vm0 else viewModel<FileManagerViewModel>(key = "tab$id")
    }
    tabs.ids.forEachIndexed { i, id ->
        val v = vms[i]
        remember(v) {
            v.attach(context, applyStart = false)
            tabs.consumeStart(id)?.let { v.open(it) }
            true
        }
    }
    val active = vms.getOrNull(tabs.ids.indexOf(tabs.active)) ?: vm0
    val multi = tabs.ids.size > 1
    val shown = remember { HashSet<Long>() }
    val miniVisible = MediaEngine.audioActive && !active.audioOpen && active.playing == null && active.viewer == null

    LaunchedEffect(active, active.message) {
        val m = active.message ?: return@LaunchedEffect
        if (!shown.add(m.id)) return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = m.text,
            actionLabel = m.actionLabel,
            duration = if (m.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) m.action?.invoke()
    }
    DisposableEffect(Unit) {
        AppToast.hostActive = true
        onDispose { AppToast.hostActive = false }
    }
    LaunchedEffect(Unit) {
        AppToast.messages.collect { text ->
            snackbar.currentSnackbarData?.dismiss()
            launch { snackbar.showSnackbar(message = text, duration = SnackbarDuration.Short) }
        }
    }
    BackHandler(enabled = multi) { tabs.closeTab(tabs.active) }
    // A request from another app waits while an editor is open, so unsaved work is never dropped
    LaunchedEffect(tabs.reveal, active, active.editing, active.editingImage) {
        val path = tabs.reveal ?: return@LaunchedEffect
        if (active.editing != null || active.editingImage != null) return@LaunchedEffect
        tabs.reveal = null
        active.revealFromOutside(java.io.File(path))
    }
    // Leaving a screen drops focus so the keyboard never hangs over the next one
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(active.page) { focusMgr.clearFocus() }
    val watchOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(active, watchOwner) {
        // Runs only while the app is on screen, and checks at once on coming back.
        watchOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                val started = android.os.SystemClock.uptimeMillis()
                active.checkFolderChanged()
                // A huge or slow folder is checked less often, so the check never crowds out browsing
                val took = android.os.SystemClock.uptimeMillis() - started
                kotlinx.coroutines.delay(maxOf(3000L, took * 20))
            }
        }
    }
    AutoReload(active)
    val activeNow = androidx.compose.runtime.rememberUpdatedState(active)
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        // Catches downloads that arrived while the app was in the background
        val a = activeNow.value
        a.sweepBrokenNames()
        BulkQueue.onResume(
            context,
            say = { t, label, act -> a.showMessage(t, label, act) },
            reload = { a.loadApps() }
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (multi) TabStrip(tabs, vms)
            Box(
                Modifier
                    .weight(1f)
                    .then(if (multi) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)
            ) {
                key(tabs.active) { FilesContent(active, tabs) }
            }
        }
        AnimatedContent(
            targetState = if (active.page == Page.SEARCH) Page.FILES else active.page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val pop = targetState == Page.FILES ||
                    (targetState == Page.SETTINGS && initialState != Page.FILES)
                val ease = FastOutSlowInEasing
                val t = if (pop) {
                    // The page underneath is already solid; the leaving page sinks and fades away
                    EnterTransition.None togetherWith
                        (slideOutVertically(tween(Motion.EXIT, easing = ease)) { it / 5 } + fadeOut(tween(Motion.EXIT)))
                } else {
                    // The old page must stay on screen while the new one rises and fades in. With no exit
                    // animation Compose drops it instantly, so it gets one that is visually opaque (0.999 alpha).
                    (slideInVertically(tween(Motion.ENTER, easing = ease)) { it / 5 } + fadeIn(tween(Motion.FADE_IN, delayMillis = Motion.FADE_IN_DELAY))) togetherWith
                        fadeOut(tween(Motion.ENTER), targetAlpha = 0.999f)
                }
                t.apply { targetContentZIndex = if (pop) 0f else 1f }
            },
            label = "page"
        ) { page ->
            when (page) {
                Page.TRASH -> TrashScreen(active)
                Page.ANALYZER -> AnalyzerScreen(active)
                Page.DUPLICATES -> DuplicatesScreen(active)
                Page.CLEANER -> CleanerScreen(active)
                Page.CACHE -> CacheScreen(active)
                Page.APPS -> AppsScreen(active)
                Page.SHARE -> ShareScreen(active)
                Page.ARCHIVE -> ArchiveScreen(active)
                Page.ASSOCIATIONS -> AssociationsScreen(active)
                Page.SETTINGS -> SettingsScreen(active)
                Page.FTP -> FtpScreen(active)
                Page.BACKUP -> BackupScreen(active)
                Page.SEARCH, Page.FILES -> Box(Modifier.fillMaxSize())
            }
        }
        Appear(active.editing) { f ->
            TextEditor(
                file = f,
                fontSize = active.settings.editorFontSize,
                onClose = { active.closeEditor() },
                onNotify = { active.showMessage(it) }
            )
        }
        Appear(active.pdfFile) { f -> PdfViewerScreen(f) { active.closePdf() } }
        Appear(active.hexFile) { f -> HexViewerScreen(f) { active.closeHex() } }
        Appear(active.bigText) { f -> LargeTextScreen(f) { active.closeBigText() } }
        Appear(active.webFile) { f -> WebViewerScreen(f) { active.closeWeb() } }
        Appear(active.dbFile) { f -> SqliteViewerScreen(f) { active.closeDb() } }
        Appear(active.docFile) { f -> DocViewerScreen(f) { active.closeDoc() } }
        Appear(active.axmlDoc) { d ->
            TextViewerScreen(d.title, "decoded binary XML (read only)", d.text) { active.closeAxml() }
        }
        active.assocEditor?.let { e ->
            AssociationDialog(
                editor = e,
                onSet = { id -> active.setAssociation(e.ext, id) },
                onAsk = {
                    active.clearDefault(e.ext)
                    active.closeAssocEditor()
                },
                onDismiss = { active.closeAssocEditor() }
            )
        }
        InstallQueueDialog()
        active.openRequest?.let { r ->
            OpenWithDialog(
                request = r,
                onDismiss = { active.dismissOpenRequest() },
                onChoose = { t, always -> active.chooseTarget(t, always) },
                onClearDefault = { active.clearDefault(r.key) }
            )
        }
        active.playing?.let { s ->
            VideoPlayerScreen(
                state = s,
                onClose = { active.closePlayer() },
                onFallback = { active.playerFallback(it) }
            )
        }
        Appear(if (active.audioOpen && MediaEngine.audioActive) Unit else null) {
            AudioPlayerScreen(
                onClose = { active.closeAudioScreen() },
                onStop = { active.stopAudio() }
            )
        }
        if (miniVisible) {
            MiniPlayer(
                onOpen = { active.openAudioScreen() },
                onStop = { active.stopAudio() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
        Appear(active.viewer) { s ->
            ImageViewer(
                state = s,
                trashEnabled = active.settings.trashEnabled,
                onClose = { active.closeViewer() },
                onShare = { shareFiles(context, listOf(it)) },
                onDelete = { active.deleteFromViewer(it) },
                onOpenWith = { active.openFileFlow(toItem(it), forceAsk = true) },
                onEdit = { active.editImage(it) }
            )
        }
        Appear(active.editingImage) { f ->
            ImageEditorScreen(
                file = f,
                onClose = { active.closeImageEditor() },
                onSaved = { out -> active.imageSaved(out, out.absolutePath == f.absolutePath) }
            )
        }
        active.confirmRequest?.let { r ->
            AlertDialog(
                onDismissRequest = { active.answerConfirm(false) },
                title = { Text(r.title) },
                text = { Text(r.message) },
                confirmButton = {
                    TextButton(
                        onClick = { active.answerConfirm(true) },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = if (r.destructive) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary
                        )
                    ) { Text(r.confirmLabel) }
                },
                dismissButton = { TextButton(onClick = { active.answerConfirm(false) }) { Text("Cancel") } }
            )
        }
        val notifPermission = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { }
        if (TaskCenter.tasks.isNotEmpty()) {
            if (TaskCenter.hidden) {
                TaskPill(
                    TaskCenter.title(), TaskCenter.overall(),
                    TaskCenter.tasks.singleOrNull()?.count.orEmpty(),
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 88.dp)
                ) { active.showTask() }
            } else {
                BusyOverlay(
                    TaskCenter.tasks,
                    onHide = {
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                context, android.Manifest.permission.POST_NOTIFICATIONS
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        active.hideTask()
                    },
                    onCancel = { active.requestCancelTask(it) }
                )
            }
        }
        active.busy?.let { OpeningOverlay(it) }
        SwipeSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = if (miniVisible) 156.dp else 80.dp)
        )
    }
}

/** Single-line text that shrinks to fit its width instead of wrapping or getting cut off. */
@Composable
private fun FitText(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified
) {
    val v = style.fontSize.value
    val start = if (v.isNaN()) 20f else v
    val size = remember(text, start) { mutableStateOf(start) }
    Text(
        text,
        style = style.copy(
            fontSize = androidx.compose.ui.unit.TextUnit(size.value, androidx.compose.ui.unit.TextUnitType.Sp)
        ),
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier,
        onTextLayout = { r ->
            if (r.didOverflowWidth && size.value > 9f) size.value = size.value * 0.9f
        }
    )
}

private fun tabTitle(v: FileManagerViewModel): String {
    val d = v.currentDir
    val c = v.category
    return when {
        c != null -> c.label
        d == null -> "Home"
        d.absolutePath == Environment.getExternalStorageDirectory().absolutePath -> "Internal"
        else -> d.name.ifEmpty { "/" }
    }
}

@Composable
private fun TabStrip(tabs: TabsViewModel, vms: List<FileManagerViewModel>) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .statusBarsPadding()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.ids.forEachIndexed { i, id ->
            val v = vms.getOrNull(i)
            FilterChip(
                selected = id == tabs.active,
                onClick = { tabs.selectTab(id) },
                label = {
                    Text(
                        if (v != null) tabTitle(v) else "Tab",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp)
                    )
                },
                trailingIcon = {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close tab",
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { tabs.closeTab(id) }
                    )
                }
            )
        }
        IconButton(onClick = {
            tabs.addTab(vms.getOrNull(tabs.ids.indexOf(tabs.active))?.currentDir)
        }) {
            Icon(Icons.Default.Add, contentDescription = "New tab")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilesContent(vm: FileManagerViewModel, tabs: TabsViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    // Re-read on reload so an SD card or USB drive that was just plugged in shows up
    val roots = remember(vm.reloadTick) { storageRoots(context) }
    var dialog by remember { mutableStateOf<UiDialog?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val selectedFiles = remember(vm.selected, vm.items, vm.recent, vm.gResults) { vm.selectedFiles() }
    val picked = remember(vm.selected, vm.items, vm.recent, vm.gResults) { vm.selectedItems() }
    val selectedSize = selectionSize(picked)
    val cat = vm.category
    val inFolder = vm.currentDir != null
    val atHome = !inFolder && cat == null
    val showPath = (cat != null && !cat.byFolder) || vm.searchActive
    val settings = vm.settings

    LaunchedEffect(roots) { vm.setRoots(roots.map { it.dir.absolutePath }) }
    BackHandler(
        enabled = vm.selected.isNotEmpty() || vm.searching || vm.currentDir != null || cat != null
    ) {
        vm.back()
    }
    // Declared after the one above so it wins: leaves the search page when nothing is selected
    BackHandler(enabled = vm.page == Page.SEARCH && vm.selected.isEmpty()) { vm.closePage() }

    val dirNow = vm.currentDir
    val title = when {
        cat != null -> vm.categoryDir?.name ?: cat.label
        dirNow == null -> "VersaFiles"
        else -> roots.firstOrNull { it.dir.absolutePath == dirNow.absolutePath }?.name
            ?: dirNow.name.ifEmpty { "/" }
    }

    val onItemClick: (FileItem) -> Unit = { item ->
        when {
            vm.selected.isNotEmpty() -> vm.toggleSelect(item.path)
            item.isDir && cat != null && cat.byFolder -> vm.openCategoryFolder(item.file)
            item.isDir -> vm.openTapped(item.file)
            item.nameKey.endsWith(".vfenc") -> dialog = UiDialog.Decrypt(item.file)
            else -> vm.openFileFlow(item)
        }
    }

    val requestDelete: () -> Unit = {
        if (!settings.trashEnabled) dialog = UiDialog.Delete(selectedFiles, false)
        else if (settings.confirmDelete) dialog = UiDialog.Delete(selectedFiles, true)
        else vm.delete(selectedFiles, false)
    }

    Scaffold(
        topBar = {
            if (vm.selected.isNotEmpty()) {
                TopAppBar(
                    title = {
                        Column {
                            FitText("${vm.selected.size} selected", MaterialTheme.typography.titleLarge)
                            if (selectedSize != 0L) {
                                FitText(
                                    if (selectedSize < 0) "Calculating size…"
                                    else formatSize(selectedSize, settings.binaryUnits),
                                    MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { vm.clearSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { vm.selectAll() }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = { vm.copySelected(false) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy")
                        }
                        IconButton(onClick = { vm.copySelected(true) }) {
                            Icon(Icons.Default.ContentCut, contentDescription = "Cut")
                        }
                        IconButton(onClick = requestDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                        Box {
                            IconButton(onClick = { moreOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                                val single = selectedFiles.singleOrNull()
                                DropdownMenuItem(
                                    text = { Text("Compress…") },
                                    leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null) },
                                    onClick = {
                                        moreOpen = false
                                        dialog = UiDialog.Compress(selectedFiles)
                                    }
                                )
                                if (single != null && isExtractable(single)) {
                                    DropdownMenuItem(
                                        text = { Text("Extract here") },
                                        leadingIcon = { Icon(Icons.Default.Unarchive, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.extract(single, intoFolder = false)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Extract to \u201c${single.nameWithoutExtension}\u201d") },
                                        leadingIcon = { Icon(Icons.Default.Unarchive, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.extract(single, intoFolder = true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Extract to\u2026") },
                                        leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.ExtractTo(single)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = {
                                        moreOpen = false
                                        shareFiles(context, selectedFiles)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Invert selection") },
                                    leadingIcon = { Icon(Icons.Default.FlipToBack, contentDescription = null) },
                                    onClick = {
                                        moreOpen = false
                                        vm.invertSelection()
                                    }
                                )
                                if (selectedFiles.isNotEmpty() && selectedFiles.all { it.isFile }) {
                                    DropdownMenuItem(
                                        text = { Text("Encrypt…") },
                                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.Encrypt(selectedFiles)
                                        }
                                    )
                                }
                                if (single != null && single.isFile && single.name.endsWith(".vfenc")) {
                                    DropdownMenuItem(
                                        text = { Text("Decrypt…") },
                                        leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.Decrypt(single)
                                        }
                                    )
                                }
                                if (single != null && single.isFile &&
                                    (isExtractable(single) || single.extension.equals("apk", ignoreCase = true))
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Browse archive") },
                                        leadingIcon = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.openArchive(single)
                                        }
                                    )
                                }
                                if (selectedFiles.any { FileOps.fixedName(it) != null }) {
                                    DropdownMenuItem(
                                        text = { Text("Fix broken extension") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.fixExtensions(selectedFiles)
                                        }
                                    )
                                }
                                if (selectedFiles.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("Batch rename…") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.BatchRename(vm.inSelectionOrder(selectedFiles))
                                        }
                                    )
                                }
                                if (single != null && single.isFile) {
                                    DropdownMenuItem(
                                        text = { Text("Open with…") },
                                        leadingIcon = { Icon(Icons.Default.OpenInNew, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.openFileFlow(toItem(single), forceAsk = true)
                                        }
                                    )
                                }
                                if (selectedFiles.size > 1 &&
                                    selectedFiles.all { it.isFile && it.extension.equals("apk", ignoreCase = true) }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Open with… (install all)") },
                                        leadingIcon = { Icon(Icons.Default.OpenInNew, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.openApkBatch(selectedFiles.map { toItem(it) })
                                        }
                                    )
                                }
                                if (selectedFiles.size > 1 && selectedFiles.all { it.isDirectory }) {
                                    val allFav = selectedFiles.all { it.absolutePath in vm.favorites }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (allFav) "Remove ${selectedFiles.size} folders from favorites"
                                                else "Add ${selectedFiles.size} folders to favorites"
                                            )
                                        },
                                        leadingIcon = { Icon(Icons.Default.Star, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.toggleFavorites(selectedFiles)
                                            vm.clearSelection()
                                        }
                                    )
                                }
                                if (single != null && single.isDirectory) {
                                    DropdownMenuItem(
                                        text = { Text("Biggest items inside") },
                                        leadingIcon = { Icon(Icons.Default.PieChart, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.openAnalyzer(single)
                                            vm.clearSelection()
                                        }
                                    )
                                }
                                if (single != null && single.isDirectory) {
                                    val isFav = single.absolutePath in vm.favorites
                                    DropdownMenuItem(
                                        text = { Text(if (isFav) "Remove from favorites" else "Add to favorites") },
                                        leadingIcon = {
                                            Icon(
                                                if (isFav) Icons.Default.StarBorder else Icons.Default.Star,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            moreOpen = false
                                            vm.toggleFavorite(single)
                                            vm.clearSelection()
                                        }
                                    )
                                }
                                if (single != null && showPath) {
                                    DropdownMenuItem(
                                        text = { Text("Show in folder") },
                                        leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            vm.showInFolder(single)
                                        }
                                    )
                                }
                                if (selectedFiles.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text(if (single != null) "Copy path" else "Copy paths") },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            try {
                                                // One path per line
                                                clipboard.setText(
                                                    AnnotatedString(selectedFiles.joinToString("\n") { it.absolutePath })
                                                )
                                                vm.showMessage(
                                                    if (single != null) "Path copied"
                                                    else "Copied ${selectedFiles.size} paths"
                                                )
                                            } catch (e: Exception) {
                                                vm.showMessage("Too many paths for the clipboard")
                                            }
                                        }
                                    )
                                }
                                if (single != null) {
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.Rename(single)
                                        }
                                    )
                                    if (vm.showsSearch && single != null) {
                                        DropdownMenuItem(
                                            text = { Text("Show in folder") },
                                            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                                            onClick = {
                                                moreOpen = false
                                                vm.showInFolder(single)
                                            }
                                        )
                                    }
                                }
                                if (selectedFiles.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Properties") },
                                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                        onClick = {
                                            moreOpen = false
                                            dialog = UiDialog.Info(selectedFiles)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            } else if (vm.showsSearch) {
                SearchTopBar(vm)
            } else {
                TopAppBar(
                    title = {
                        if (vm.searching) {
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            TextField(
                                value = vm.query,
                                onValueChange = { vm.updateQuery(it) },
                                placeholder = { Text("Search in this folder") },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focus)
                            )
                        } else {
                            Crossfade(targetState = title, animationSpec = tween(Motion.TITLE), label = "title") { t ->
                                Text(t, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                    navigationIcon = {
                        if (vm.searching || inFolder || cat != null) {
                            IconButton(onClick = { vm.back() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (atHome) {
                            IconButton(onClick = { tabs.addTab(null) }) {
                                Icon(Icons.Default.Tab, contentDescription = "New tab")
                            }
                            IconButton(onClick = { vm.openTrash() }) {
                                Icon(Icons.Default.Delete, contentDescription = "Trash")
                            }
                            IconButton(onClick = { vm.openSettings() }) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings")
                            }
                        }
                        if (inFolder && !vm.searching) {
                            IconButton(onClick = { vm.openSearch(vm.currentDir) }) {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                        }
                        if (inFolder || cat != null) {
                            IconButton(onClick = { vm.toggleView() }) {
                                Icon(
                                    if (vm.activeViewMode == ViewMode.LIST) Icons.Default.GridView
                                    else Icons.AutoMirrored.Filled.ViewList,
                                    contentDescription = "Switch view"
                                )
                            }
                        }
                        if (cat != null) {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    val catFolder = vm.categoryDir
                                    if (cat.byFolder) {
                                        DropdownMenuItem(
                                            text = { Text("New folder") },
                                            leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                dialog = UiDialog.NewFolder
                                            }
                                        )
                                    }
                                    // Only inside a real folder; the category's folder list has no single folder to open or share
                                    if (cat.byFolder && catFolder != null) {
                                        DropdownMenuItem(
                                            text = { Text("New tab here") },
                                            leadingIcon = { Icon(Icons.Default.Tab, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                tabs.addTab(catFolder)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Share folder over Wi-Fi") },
                                            leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                vm.openShare(catFolder)
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Refresh") },
                                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.refresh()
                                        }
                                    )
                                    if (vm.filterApplicable) {
                                        DropdownMenuItem(
                                            text = { Text(if (vm.filterActive) "Filter (on)" else "Filter") },
                                            leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = null) },
                                            trailingIcon = { if (vm.filterActive) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                dialog = UiDialog.Filter
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    // A folder card has no type; its size is that of the category's files inside it
                                    val sortOptions =
                                        if (cat.byFolder && catFolder == null) {
                                            listOf(SortBy.NAME, SortBy.SIZE, SortBy.DATE, SortBy.COUNT)
                                        } else {
                                            SortBy.entries.filter { it != SortBy.COUNT }
                                        }
                                    val catSpec = vm.locationSortSpec
                                    val curSort = catSpec?.sort ?: SortBy.DATE
                                    val curAsc = catSpec?.asc ?: false
                                    sortOptions.forEach { s ->
                                        DropdownMenuItem(
                                            text = { Text("Sort by ${s.label}") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null) },
                                            trailingIcon = { if (curSort == s) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                vm.changeLocationSort(s)
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Ascending") },
                                        leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                                        trailingIcon = { if (curAsc) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.changeLocationOrder(true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Descending") },
                                        leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                                        trailingIcon = { if (!(curAsc)) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.changeLocationOrder(false)
                                        }
                                    )
                                    if (vm.hasOwnSort) {
                                        DropdownMenuItem(
                                            text = { Text("Use default sort here") },
                                            onClick = {
                                                menuOpen = false
                                                vm.clearLocationSort()
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (vm.showHidden) "Hide hidden files" else "Show hidden files") },
                                        onClick = {
                                            menuOpen = false
                                            vm.toggleHidden()
                                        }
                                    )
                                }
                            }
                        }
                        if (inFolder) {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("New folder") },
                                        leadingIcon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            dialog = UiDialog.NewFolder
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New file") },
                                        leadingIcon = { Icon(Icons.Default.NoteAdd, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            dialog = UiDialog.NewFile
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Go to path…") },
                                        leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            dialog = UiDialog.GoTo
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New tab here") },
                                        leadingIcon = { Icon(Icons.Default.Tab, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            tabs.addTab(vm.currentDir)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share folder over Wi-Fi") },
                                        leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.openShare(vm.currentDir)
                                        }
                                    )
                                    vm.currentDir?.let { cd ->
                                        val pinned = cd.absolutePath in vm.favorites
                                        DropdownMenuItem(
                                            text = { Text(if (pinned) "Unpin from home" else "Pin to home") },
                                            leadingIcon = { Icon(Icons.Default.Star, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                vm.toggleFavorite(cd)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Biggest items here") },
                                            leadingIcon = { Icon(Icons.Default.PieChart, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                vm.openAnalyzer(cd)
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Refresh") },
                                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.refresh()
                                        }
                                    )
                                    if (vm.filterApplicable) {
                                        DropdownMenuItem(
                                            text = { Text(if (vm.filterActive) "Filter (on)" else "Filter") },
                                            leadingIcon = { Icon(Icons.Default.FilterList, contentDescription = null) },
                                            trailingIcon = { if (vm.filterActive) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                dialog = UiDialog.Filter
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    val spec = vm.locationSortSpec
                                    SortBy.entries.filter { it != SortBy.COUNT || vm.items.any { f -> f.isDir } }.forEach { s ->
                                        DropdownMenuItem(
                                            text = { Text("Sort by ${s.label}") },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null) },
                                            trailingIcon = { if (spec?.sort == s) Icon(Icons.Default.Check, contentDescription = null) },
                                            onClick = {
                                                menuOpen = false
                                                vm.changeLocationSort(s)
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Ascending") },
                                        leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                                        trailingIcon = { if (spec?.asc == true) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.changeLocationOrder(true)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Descending") },
                                        leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                                        trailingIcon = { if (!(spec?.asc == true)) Icon(Icons.Default.Check, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            vm.changeLocationOrder(false)
                                        }
                                    )
                                    if (vm.hasOwnSort) {
                                        DropdownMenuItem(
                                            text = { Text("Use default sort here") },
                                            onClick = {
                                                menuOpen = false
                                                vm.clearLocationSort()
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (vm.showHidden) "Hide hidden files" else "Show hidden files") },
                                        onClick = {
                                            menuOpen = false
                                            vm.toggleHidden()
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            val cb = vm.clipboard
            if (cb != null && !vm.showsSearch && cb.lowered) {
                LoweredPasteBar(cb) { cb.lowered = false }
            } else if (cb != null && !vm.showsSearch) {
                val target = vm.pasteTarget()
                val faded = target == null || vm.pasteMismatch() != null
                BottomAppBar {
                    IconButton(onClick = { cb.lowered = true }) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Lower this bar")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${cb.files.size} item(s) to ${if (cb.move) "move" else "copy"}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (target != null) "Into ${target.name}" else "Open a folder or category to paste",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = { vm.cancelClipboard() }) { Text("Cancel") }
                    Button(
                        onClick = { vm.paste() },
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .alpha(if (faded) 0.4f else 1f)
                    ) { Text("Paste here") }
                }
            }
        }
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            val dir = vm.currentDir
            val locKey = when {
                cat != null -> "cat:" + cat.name + "|" + (vm.categoryDir?.absolutePath ?: "")
                dir != null -> dir.absolutePath
                else -> "home"
            } + (if (vm.searching) "|search" else "")
            if (vm.showsSearch) {
                SearchBody(vm)
            } else {
            val liveKey = locKey
            val liveDir = dir
            val liveCat = cat
            val liveDepth = when {
                liveCat != null -> 1 + (vm.categoryDir?.absolutePath?.count { it == '/' } ?: 0)
                liveDir != null -> 1 + liveDir.absolutePath.count { it == '/' }
                else -> 0
            } + (if (vm.searching) 1 else 0)
            val frozen = remember { LinkedHashMap<String, NavSnap>(8, 0.75f, true) }
            AnimatedContent(
                targetState = NavFrame(liveKey, liveDepth),
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val enter = slideInVertically(tween(Motion.ENTER, easing = FastOutSlowInEasing)) { it / 12 } +
                        fadeIn(tween(Motion.FADE_IN, delayMillis = Motion.FADE_IN_DELAY))
                    enter togetherWith fadeOut(tween(Motion.FADE_OUT))
                },
                label = "folder"
            ) { frame ->
            val snap = if (frame.key == liveKey) {
                NavSnap(liveDir, liveCat, vm.items, vm.loading).also { frozen[frame.key] = it }
            } else {
                frozen[frame.key] ?: NavSnap(liveDir, liveCat, vm.items, vm.loading)
            }
            val dir = snap.dir
            val cat = snap.cat
            val locKey = frame.key
            if (dir == null && cat == null) {
                HomeContent(vm, roots) { item ->
                    if (vm.selected.isNotEmpty()) vm.toggleSelect(item.path)
                    else vm.openFileFlow(item, vm.recent)
                }
            } else {
                var pulling by remember { mutableStateOf(false) }
                LaunchedEffect(vm.loading) { if (!vm.loading) pulling = false }
                val epoch0 = remember(locKey) { vm.sortEpoch }
                val sortFade by androidx.compose.animation.core.animateFloatAsState(
                    if (vm.sortBusy) 0f else 1f,
                    tween(Motion.SMALL),
                    label = "sortFade"
                )
                PullToRefreshBox(
                    isRefreshing = pulling,
                    onRefresh = {
                        pulling = true
                        vm.refresh()
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                Column(Modifier.fillMaxSize()) {
                    if (dir != null) {
                        PathRow(onHome = { vm.open(null) }) {
                            Breadcrumbs(dir, roots) { vm.open(it) }
                        }
                        HorizontalDivider()
                    } else if (cat != null) {
                        // Read from the frame's key, so a page that is fading out keeps its own path
                        val folder = locKey.substringAfter('|').removeSuffix("|search")
                        PathRow(onHome = { vm.open(null) }) {
                            CategoryCrumbs(
                                cat.label,
                                folder.substringAfterLast('/'),
                                onCategory = { vm.openCategoryFolder(null) }
                            )
                        }
                        HorizontalDivider()
                    }
                    if (vm.searching) {
                        SearchFilters(vm)
                    }
                    if (vm.filterApplicable) {
                        QuickChips(vm)
                    }
                    if (vm.filterActive) {
                        FilterBar(vm)
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    Box(Modifier.fillMaxSize().alpha(sortFade)) {
                    // The list is not even built while the new order loads, so it starts at the top
                    if (!vm.sortBusy) {
                    if (snap.items.isEmpty()) {
Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.TopCenter) {
                            if (snap.loading) {
                                CircularProgressIndicator()
                            } else {
                                Text(
                                    when {
                                        vm.searchActive -> "No results"
                                        vm.filterActive -> "Nothing matches this filter"
                                        cat != null -> "Nothing found"
                                        else -> "This folder is empty"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
}
                    } else if (vm.activeViewMode == ViewMode.LIST) {
                        val listState = remember(locKey, vm.sortEpoch) {
                            val saved = if (vm.sortEpoch != epoch0) 0 to 0 else vm.savedScroll(locKey)
                            androidx.compose.foundation.lazy.LazyListState(saved.first, saved.second)
                        }
                        LaunchedEffect(listState, locKey) {
                            androidx.compose.runtime.snapshotFlow {
                                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                            }.collect { vm.saveScroll(locKey, it.first, it.second) }
                        }
                        val focusTarget = vm.focusPath
                        LaunchedEffect(focusTarget, vm.items.size, vm.loading) {
                            if (focusTarget != null) {
                                val idx = vm.items.indexOfFirst { it.path == focusTarget }
                                if (idx >= 0) listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
                            }
                        }
                        LazyColumn(Modifier.fillMaxSize().thumbFor(listState), state = listState) {
                            items(snap.items, key = { it.path }) { item ->
                                WithDivider(Modifier.animateItem(), start = (when (settings.thumbSize) { 0 -> 36.dp; 2 -> 56.dp; else -> 44.dp } + 32.dp)) {
FileRow(
                                    item = item,
                                    selected = item.path in vm.selected,
                                    highlighted = item.path == vm.focusPath,
                                    
                                    showPath = showPath,
                                    folderSize = vm.locationSortSpec?.sort == SortBy.SIZE && !vm.searchActive,
                                    onClick = { onItemClick(item) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.toggleSelect(item.path)
                                    }
                                )
}
                            }
                        }
                    } else {
                        val cell = when (settings.thumbSize) {
                            0 -> 88.dp
                            2 -> 136.dp
                            else -> 108.dp
                        }
                        val gridState = remember(locKey, vm.sortEpoch) {
                            val saved = if (vm.sortEpoch != epoch0) 0 to 0 else vm.savedScroll(locKey)
                            androidx.compose.foundation.lazy.grid.LazyGridState(saved.first, saved.second)
                        }
                        LaunchedEffect(gridState, locKey) {
                            androidx.compose.runtime.snapshotFlow {
                                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                            }.collect { vm.saveScroll(locKey, it.first, it.second) }
                        }
                        val focusTarget = vm.focusPath
                        LaunchedEffect(focusTarget, vm.items.size, vm.loading) {
                            if (focusTarget != null) {
                                val idx = vm.items.indexOfFirst { it.path == focusTarget }
                                if (idx >= 0) gridState.animateScrollToItem((idx - 3).coerceAtLeast(0))
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(cell),
                            state = gridState,
                            modifier = Modifier.fillMaxSize().thumbFor(gridState),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            gridItems(snap.items, key = { it.path }) { item ->
                                FileCell(
                                    item = item,
                                    selected = item.path in vm.selected,
                                    highlighted = item.path == vm.focusPath,
                                    folderSize = vm.locationSortSpec?.sort == SortBy.SIZE && !vm.searchActive,
                                    modifier = Modifier.animateItem(),
                                    onClick = { onItemClick(item) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.toggleSelect(item.path)
                                    }
                                )
                            }
                        }
                    }
                    }
                    }
                    if (vm.sortBusy) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                    }
                }
                }
            }
            }
            }
        }
    }

    if (vm.brokenNames.isNotEmpty() && dialog == null && vm.page == Page.FILES) {
        AlertDialog(
            onDismissRequest = { vm.answerBrokenNames(fix = false, always = false) },
            title = { Text("Fix ${vm.brokenNames.size} broken name(s)?") },
            text = {
                val f = vm.brokenNames.first()
                Column {
                    Text("${f.name}  →  ${FileOps.fixedName(f) ?: f.name}")
                    TextButton(onClick = { vm.answerBrokenNames(fix = true, always = true) }) {
                        Text("Always fix without asking")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.answerBrokenNames(fix = true, always = false) }) { Text("Fix") }
            },
            dismissButton = {
                TextButton(onClick = { vm.answerBrokenNames(fix = false, always = false) }) { Text("Not now") }
            }
        )
    }

    when (val d = dialog) {
        null -> {}
        is UiDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(if (d.trash) "Move to trash" else "Delete permanently") },
            text = {
                Text(
                    if (d.trash) "Move ${d.files.size} item(s) to trash? You can restore them later."
                    else "Permanently delete ${d.files.size} item(s)? Trash is turned off, so this can't be undone."
                )
            },
            confirmButton = {
                Row {
                    if (d.trash) {
                        TextButton(onClick = {
                            vm.delete(d.files, true)
                            dialog = null
                        }) { Text("Delete forever") }
                        TextButton(onClick = {
                            vm.delete(d.files, false)
                            dialog = null
                        }) { Text("Move to trash") }
                    } else {
                        TextButton(onClick = {
                            vm.delete(d.files, true)
                            dialog = null
                        }) { Text("Delete") }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } }
        )
        is UiDialog.BatchRename -> RenameDialog(
            files = d.files,
            batch = true,
            onConfirm = { name, ext, start ->
                vm.batchRename(d.files, name, ext, start)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is UiDialog.Rename -> RenameDialog(
            files = listOf(d.file),
            batch = false,
            onConfirm = { name, ext, _ ->
                vm.rename(d.file, FileOps.joinName(name, ext))
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        UiDialog.NewFolder -> TextInputDialog(
            title = "New folder",
            initial = "",
            confirm = "Create",
            onConfirm = {
                vm.newFolder(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        UiDialog.NewFile -> TextInputDialog(
            title = "New file",
            initial = "",
            confirm = "Create",
            onConfirm = {
                vm.newFile(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        UiDialog.Filter -> FilterDialog(vm) { dialog = null }
        UiDialog.GoTo -> TextInputDialog(
            title = "Go to path",
            initial = vm.currentDir?.absolutePath ?: "",
            confirm = "Go",
            onConfirm = {
                vm.goTo(it)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is UiDialog.Encrypt -> PasswordDialog(
            title = "Encrypt ${d.files.size} file(s)",
            confirmPassword = true,
            extraLabel = "Move the originals to trash",
            confirm = "Encrypt",
            onConfirm = { pass, trashOriginals ->
                vm.encryptFiles(d.files, pass, trashOriginals)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is UiDialog.Decrypt -> PasswordDialog(
            title = "Decrypt ${d.file.name}",
            confirmPassword = false,
            extraLabel = null,
            confirm = "Decrypt",
            onConfirm = { pass, _ ->
                vm.decryptFile(d.file, pass)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is UiDialog.Compress -> CompressDialog(
            files = d.files,
            defaultName = remember(d) { vm.archiveName(d.files) },
            onConfirm = { name, format ->
                vm.compress(d.files, name, format)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        is UiDialog.Info -> InfoDialog(d.files, settings, onCopied = { vm.showMessage("Copied") }) { dialog = null }
        is UiDialog.ExtractTo -> FolderPickerDialog(
            start = vm.currentDir ?: d.file.parentFile ?: roots.first().dir,
            roots = roots,
            title = "Extract \u201c${d.file.name}\u201d to",
            confirmLabel = "Extract here",
            onPick = { picked ->
                dialog = null
                vm.extract(d.file, intoFolder = false, destDir = picked)
            },
            onDismiss = { dialog = null }
        )
    }
}

@Composable
private fun PasswordDialog(
    title: String,
    confirmPassword: Boolean,
    extraLabel: String?,
    confirm: String,
    onConfirm: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var extra by remember { mutableStateOf(false) }
    val mismatch = confirmPassword && pass2.isNotEmpty() && pass != pass2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    singleLine = true,
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation()
                )
                if (confirmPassword) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pass2,
                        onValueChange = { pass2 = it },
                        singleLine = true,
                        isError = mismatch,
                        label = { Text("Repeat password") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
                if (extraLabel != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { extra = !extra },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = extra, onCheckedChange = { extra = it })
                        Text(extraLabel)
                    }
                }
                if (confirmPassword) {
                    Text(
                        "If you forget the password the files can't be recovered.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (pass.isNotEmpty() && (!confirmPassword || pass == pass2)) onConfirm(pass, extra)
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun RenameDialog(
    files: List<File>,
    batch: Boolean,
    onConfirm: (String, String, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val parts = remember { files.map { FileOps.splitName(it) } }
    val hasFiles = remember { files.any { !it.isDirectory } }
    val oldExt = remember { parts.map { it.second }.distinct().singleOrNull() ?: "" }
    // Opens with the whole name selected, so typing replaces it. The extension has its own field.
    var field by remember {
        val start = if (batch) "File" else parts.first().first
        mutableStateOf(TextFieldValue(start, selection = TextRange(0, start.length)))
    }
    val name = field.text
    var ext by remember { mutableStateOf(oldExt) }
    var startText by remember { mutableStateOf("1") }
    val start = startText.toIntOrNull() ?: 1
    val valid = name.isNotBlank() && name.trim() != "." && name.trim() != ".."
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (batch) "Batch rename ${files.size} items" else "Rename") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = field,
                        onValueChange = { field = it },
                        singleLine = true,
                        label = { Text("Name") },
                        modifier = Modifier.weight(1f).focusRequester(focus)
                    )
                    if (hasFiles) {
                        OutlinedTextField(
                            value = ext,
                            onValueChange = { ext = it },
                            singleLine = true,
                            label = { Text("Ext") },
                            placeholder = { if (batch) Text("keep") },
                            modifier = Modifier.width(96.dp)
                        )
                    }
                }
                if (batch) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { v -> startText = v.filter { it.isDigit() }.take(6) },
                        singleLine = true,
                        label = { Text("Start number") },
                        modifier = Modifier.width(140.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                val preview = if (batch) {
                    val shown = files.take(3)
                    val exts = shown.map { f ->
                        if (f.isDirectory) "" else ext.trim().trimStart('.').ifBlank { FileOps.splitName(f).second }
                    }
                    // Names held by the selected files are free, because they are all being renamed.
                    val own = files.map { it.absolutePath.lowercase() }.toSet()
                    val targets = batchTargets(shown, FileOps.cleanName(name), exts, start) {
                        it.exists() && it.absolutePath.lowercase() !in own
                    }
                    val lines = shown.mapIndexed { i, f -> "${f.name}  →  ${targets[i].name}" }
                    lines.joinToString("\n") + if (files.size > 3) "\n… ${files.size - 3} more" else ""
                } else {
                    "New name: ${FileOps.joinName(name, if (hasFiles) ext else "")}"
                }
                Text(
                    preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val changed = hasFiles && ext.trim().trimStart('.') != oldExt && !(batch && ext.isBlank())
                if (changed) {
                    Text(
                        "Changing the extension may stop a file from opening.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(name.trim(), ext.trim().trimStart('.'), start) }
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CompressDialog(
    files: List<File>,
    defaultName: String,
    onConfirm: (String, ArchiveFormat) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress ${files.size} item(s)") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Archive name") }
                )
                Spacer(Modifier.height(8.dp))
                ArchiveFormat.entries.forEach { f ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { format = f },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = format == f, onClick = { format = f })
                        Text("${f.label}  (.${f.ext})")
                    }
                }
                if (format == ArchiveFormat.LOVE) {
                    Text(
                        "A single folder's contents go to the archive root, so main.lua ends up at the top.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim(), format) }) {
                Text("Compress")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun InfoDialog(files: List<File>, settings: Settings, onCopied: () -> Unit, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val single = files.singleOrNull()
    val file = single ?: files.first()
    val container = single == null || single.isDirectory
    var more by remember(files) { mutableStateOf(false) }
    val stats by produceState<FolderStats?>(null, files) {
        withContext(Dispatchers.IO) { scanStats(files) { value = it } }
    }
    fun sizeText(bytes: Long) = formatSize(bytes, settings.binaryUnits)
    fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
    // A trailing … means the count is still running
    val dots = if (stats?.done == true) "" else "…"
    var md5 by remember(file) { mutableStateOf<String?>(null) }
    var sha by remember(file) { mutableStateOf<String?>(null) }
    var hashing by remember(file) { mutableStateOf(false) }
    LaunchedEffect(hashing) {
        if (hashing) {
            val r = withContext(Dispatchers.IO) {
                try {
                    Hashes.hash(file, "MD5") to Hashes.hash(file, "SHA-256")
                } catch (e: Exception) {
                    null
                }
            }
            md5 = r?.first ?: "error"
            sha = r?.second ?: "error"
            hashing = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(single?.name ?: "${files.size} items", maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(Modifier.verticalScrollCompat()) {
                if (single != null) {
                    InfoLine("Path", single.absolutePath)
                } else {
                    val parent = files.map { it.parent }.distinct().singleOrNull()
                    InfoLine("Location", parent ?: "Several folders")
                }
                InfoLine("Size", stats?.let { sizeText(it.bytes) + dots } ?: "Calculating…")
                if (container) {
                    InfoLine(
                        "Contains",
                        stats?.let { plural(it.files, "file") + ", " + plural(it.folders, "folder") + dots }
                            ?: "Counting…"
                    )
                }
                if (single != null) {
                    InfoLine("Modified", formatDate(single.lastModified(), settings.dateStyle))
                    InfoLine("Type", if (single.isDirectory) "Folder" else mimeOf(single))
                }
                val info = stats
                if (more && info != null) {
                    fun row(t: TypeStat): String {
                        val percent = if (info.bytes > 0L) (t.bytes * 100 / info.bytes).toInt() else 0
                        val share = if (percent == 0 && t.bytes > 0L) "<1" else "$percent"
                        return plural(t.count, "file") + " · " + sizeText(t.bytes) + " · " + share + "%"
                    }
                    if (info.files == 0) {
                        Text("No files inside", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            "By category$dots",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        info.categories.forEach { InfoLine(it.label, row(it)) }
                        Text(
                            "By file type",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        info.extensions.take(15).forEach { InfoLine(it.label, row(it)) }
                        val rest = info.extensions.drop(15)
                        if (rest.isNotEmpty()) {
                            InfoLine(
                                "${rest.size} other types",
                                row(TypeStat("", rest.sumOf { it.count }, rest.sumOf { it.bytes }))
                            )
                        }
                        info.largest?.let { InfoLine("Largest file", it + " · " + sizeText(info.largestBytes)) }
                    }
                }
                if (single != null && single.isFile) {
                    if (md5 == null && !hashing) {
                        TextButton(onClick = { hashing = true }) { Text("Calculate checksums") }
                    } else if (hashing) {
                        Text("Calculating…", style = MaterialTheme.typography.bodySmall)
                    } else {
                        val m = md5 ?: ""
                        val s = sha ?: ""
                        InfoLine("MD5 (tap to copy)", m, onClick = {
                            clipboard.setText(AnnotatedString(m))
                            onCopied()
                        })
                        InfoLine("SHA-256 (tap to copy)", s, onClick = {
                            clipboard.setText(AnnotatedString(s))
                            onCopied()
                        })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = {
            if (container) {
                TextButton(onClick = { more = !more }) { Text(if (more) "Less info" else "More info") }
            }
        }
    )
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier =
    this.then(Modifier.verticalScroll(rememberScrollState()))

@Composable
private fun InfoLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** The small chip shown while the progress card is hidden. Tap it to bring the card back. */
@Composable
private fun TaskPill(
    label: String,
    progress: Float?,
    count: String,
    modifier: Modifier,
    onShow: () -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    Surface(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .clip(shape)
            .clickable(onClick = onShow),
        shape = shape,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (progress != null) {
                CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
            } else {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                val info = listOfNotNull(
                    progress?.let { "${(it * 100).toInt()}%" },
                    count.takeIf { it.isNotEmpty() }
                ).joinToString(" · ")
                if (info.isNotEmpty()) {
                    Text(
                        info,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text("Show", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun DimmedCard(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x66000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {},
        contentAlignment = Alignment.Center
    ) {
        Card(Modifier.padding(32.dp)) {
            Column(
                Modifier
                    .padding(24.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content
            )
        }
    }
}

/** Short spinner for opening a file from inside an archive. */
@Composable
private fun OpeningOverlay(text: String) {
    DimmedCard {
        Text(text, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        CircularProgressIndicator()
    }
}

/** One card for all running tasks, each with its own bar, so they never overwrite each other. */
@Composable
private fun BusyOverlay(
    tasks: List<RunningTask>,
    onHide: () -> Unit,
    onCancel: (RunningTask) -> Unit
) {
    val single = tasks.singleOrNull()
    DimmedCard {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            tasks.forEach { task ->
                key(task) {
                    TaskBlock(task, if (single == null && task.progress != null) ({ onCancel(task) }) else null)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onHide) { Text("Hide") }
            if (single?.progress != null) {
                TextButton(onClick = { onCancel(single) }) { Text("Cancel") }
            }
        }
    }
}

/** Every line is always laid out, so the card keeps its height while the values change. */
@Composable
private fun TaskBlock(task: RunningTask, onCancel: (() -> Unit)?) {
    val progress = task.fraction
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                task.label,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium
            )
            if (onCancel != null) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel")
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (progress != null) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                if (progress != null) "${(progress * 100).toInt()}%" else " ",
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                task.count,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            task.detail.ifEmpty { " " },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun kindLabel(k: FileKind): String = when (k) {
    FileKind.FOLDER -> "Folders"
    FileKind.IMAGE -> "Images"
    FileKind.VIDEO -> "Videos"
    FileKind.AUDIO -> "Audio"
    FileKind.TEXT -> "Documents & text"
    FileKind.PDF -> "PDF"
    FileKind.ARCHIVE -> "Archives"
    FileKind.APK -> "APKs"
    FileKind.OTHER -> "Other"
}

/** One-tap filters above the list: today, this week, big files and a few types. */
@Composable
private fun QuickChips(vm: FileManagerViewModel) {
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
    ) {
        items(QuickFilter.entries.toList(), key = { it.name }) { q ->
            FilterChip(
                selected = q in vm.quick,
                onClick = { vm.toggleQuick(q) },
                label = { Text(q.label) }
            )
        }
    }
}

/** One line under the path showing what the filter keeps, with a quick way to switch it off. */
@Composable
private fun FilterBar(vm: FileManagerViewModel) {
    val label = (vm.viewKinds.sortedBy { it.ordinal }.map { kindLabel(it) } +
        vm.viewExts.sorted().map { "." + it }).joinToString(", ")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.FilterList,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "$label  \u00B7  ${vm.items.size} of ${vm.allItems.size}",
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { vm.clearViewFilter() }) { Text("Clear") }
    }
    HorizontalDivider()
}

/** Tick the types and extensions to keep; only the ones that exist in this location are offered. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterDialog(vm: FileManagerViewModel, onClose: () -> Unit) {
    val kindCounts = vm.filterKindCounts
    val kinds = FileKind.entries.filter { (kindCounts[it] ?: 0) > 0 }
    val exts = vm.filterExtCounts
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Filter") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (kinds.isEmpty()) {
                    Text("Nothing to filter here", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        "Show only the ticked items",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Type", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    kinds.forEach { k ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleViewKind(k) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = k in vm.viewKinds, onCheckedChange = { vm.toggleViewKind(k) })
                            Text(kindLabel(k), modifier = Modifier.weight(1f))
                            Text(
                                "${kindCounts[k] ?: 0}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                    }
                    if (exts.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Extension", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            exts.forEach { (e, n) ->
                                FilterChip(
                                    selected = e in vm.viewExts,
                                    onClick = { vm.toggleViewExt(e) },
                                    label = { Text(".$e  $n") },
                                    leadingIcon = if (e in vm.viewExts) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = { vm.clearViewFilter() }, enabled = vm.filterActive) { Text("Clear") }
        }
    )
}

@Composable
private fun SearchFilters(vm: FileManagerViewModel) {
    val groups = listOf(
        "Images" to setOf(FileKind.IMAGE),
        "Videos" to setOf(FileKind.VIDEO),
        "Audio" to setOf(FileKind.AUDIO),
        "Docs" to setOf(FileKind.TEXT, FileKind.PDF),
        "Archives" to setOf(FileKind.ARCHIVE),
        "APKs" to setOf(FileKind.APK),
        "Folders" to setOf(FileKind.FOLDER)
    )
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = vm.searchEverywhere,
            onClick = { vm.toggleSearchEverywhere() },
            label = { Text("Everywhere") }
        )
        groups.forEach { (label, kinds) ->
            FilterChip(
                selected = kinds.all { it in vm.searchKinds },
                onClick = { vm.toggleSearchKinds(kinds) },
                label = { Text(label) }
            )
        }
    }
}

/** Fades a full-screen viewer in and out instead of letting it pop. It keeps its content while leaving. */
@Composable
private fun <T : Any> Appear(value: T?, content: @Composable (T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    AnimatedVisibility(
        visible = value != null,
        enter = fadeIn(tween(Motion.FADE_IN)) +
            slideInVertically(tween(Motion.ENTER, easing = FastOutSlowInEasing)) { it / 12 },
        exit = fadeOut(tween(Motion.EXIT))
    ) {
        @Suppress("UNCHECKED_CAST")
        val shown = last[0] as T?
        if (shown != null) content(shown)
    }
}

/** The paste bar pushed down to a thin strip; tapping it brings the buttons back. */
@Composable
private fun LoweredPasteBar(cb: PasteBuffer, onRaise: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onRaise)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Raise paste bar")
        Spacer(Modifier.width(12.dp))
        Text(
            "${cb.files.size} item(s) to ${if (cb.move) "move" else "copy"}",
            style = MaterialTheme.typography.labelMedium
        )
    }
}

/** The path bar. Home stays pinned at the left however deep the path gets. */
@Composable
internal fun PathRow(onHome: () -> Unit, path: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .clickable(onClick = onHome),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Home,
                contentDescription = "Home",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        VerticalDivider(Modifier.height(20.dp))
        Box(Modifier.weight(1f)) { path() }
    }
}

@Composable
private fun CategoryCrumbs(category: String, folder: String, onCategory: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val last = MaterialTheme.colorScheme.primary
        Text(
            category,
            maxLines = 1,
            color = if (folder.isEmpty()) last else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = folder.isNotEmpty(), onClick = onCategory)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        )
        if (folder.isNotEmpty()) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                folder,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = last,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
internal fun Breadcrumbs(dir: File, roots: List<StorageRoot>, onNavigate: (File) -> Unit) {
    val crumbs = remember(dir, roots) {
        val root = roots
            .filter {
                dir.absolutePath == it.dir.absolutePath ||
                    dir.absolutePath.startsWith(it.dir.absolutePath + "/")
            }
            .maxByOrNull { it.dir.absolutePath.length }
        val list = ArrayList<Pair<String, File>>()
        var cur: File? = dir
        while (cur != null) {
            if (root != null && cur.absolutePath == root.dir.absolutePath) {
                list.add(0, root.name to cur)
                break
            }
            list.add(0, cur.name.ifEmpty { "/" } to cur)
            cur = cur.parentFile
        }
        list
    }
    val scroll = rememberScrollState()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll, reverseScrolling = true)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        crumbs.forEachIndexed { i, (name, f) ->
            if (i > 0) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                name,
                maxLines = 1,
                color = if (i == crumbs.lastIndex) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onNavigate(f) }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchPill(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Text(
                "Search your whole device",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
private fun CategoryGrid(
    stats: Map<Category, Pair<Long, Int>>,
    loading: Set<Category>,
    binary: Boolean,
    appCount: Int,
    appBytes: Long,
    appsBusy: Boolean,
    onOpenApps: () -> Unit,
    onOpen: (Category) -> Unit
) {
    // Apps sit right after APKs; a null tile is the Apps tile
    val tiles = ArrayList<Category?>()
    Category.entries.forEach {
        tiles.add(it)
        if (it == Category.APKS) tiles.add(null)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        tiles.chunked(3).forEach { rowItems ->
            Row(Modifier.fillMaxWidth()) {
                rowItems.forEach { c ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { if (c != null) onOpen(c) else onOpenApps() }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background((if (c != null) categoryColor(c) else appsColor).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (c != null) {
                                Icon(categoryIcon(c), contentDescription = null, tint = categoryColor(c))
                            } else {
                                Icon(Icons.Default.Apps, contentDescription = null, tint = appsColor)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(c?.label ?: "Apps", style = MaterialTheme.typography.labelMedium)
                        val s = if (c != null) stats[c] else if (appCount > 0) appBytes to appCount else null
                        val busy = if (c != null) c in loading else appsBusy && appCount == 0
                        if (s != null || busy) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(10.dp),
                                        strokeWidth = 1.5.dp
                                    )
                                }
                                if (s != null) {
                                    if (busy) Spacer(Modifier.width(4.dp))
                                    FitText(
                                        "${formatSize(s.first, binary)} (${s.second})",
                                        MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f, fill = false),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private class ToolDef(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun ToolRow(tool: ToolDef, first: Boolean, last: Boolean) {
    GroupedRow(first, last, tool.onClick, 54.dp) {
        Icon(tool.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(tool.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun HomeContent(
    vm: FileManagerViewModel,
    roots: List<StorageRoot>,
    onOpenRecent: (FileItem) -> Unit
) {
    val st = vm.settings
    val appCtx = LocalContext.current
    val quickPrefs = remember { Prefs(appCtx) }
    remember {
        if (!SharedState.quickLoaded) {
            SharedState.quickCfg = quickPrefs.quickConfig
            SharedState.quickLoaded = true
        }
        0
    }
    val quickAll = remember(SharedState.quickCfg, vm.reloadTick) { resolveQuick(SharedState.quickCfg) }
    val quick = quickAll.filter { it.on && it.q.dir.exists() }
    var editQuick by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(quick.map { it.q.id }, refreshTick, vm.reloadTick) {
        for (e in quick) quickStats[e.q.id] = folderStats(e.q.dir)
    }
    val primaryPath = remember { Environment.getExternalStorageDirectory().absolutePath }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            kotlinx.coroutines.delay(900)
            refreshing = false
        }
    }
    val spaces = remember(roots, refreshTick, vm.reloadTick) { roots.map { StorageInfo(it, it.dir.totalSpace, it.dir.freeSpace) } }

    val tools = listOf(
        ToolDef(Icons.Default.Delete, if (vm.trashCount > 0) "Trash (${vm.trashCount})" else "Trash") { vm.openTrash() },
        ToolDef(Icons.Default.PieChart, "Storage analyzer") { vm.openAnalyzer() },
        ToolDef(Icons.Default.ContentCopy, "Duplicate finder") { vm.openDuplicates() },
        ToolDef(Icons.Default.CleaningServices, "Cleaner") { vm.openCleaner() },
        ToolDef(Icons.Default.Cached, "Cache cleaner") { vm.openCache() },
        ToolDef(Icons.Default.Wifi, if (ShareManager.running) "Wi-Fi share (on)" else "Wi-Fi share") { vm.openShare(null) },
        ToolDef(Icons.Default.Cloud, "FTP server") { vm.openFtp() },
        ToolDef(Icons.Default.Settings, "Settings") { vm.openSettings() }
    )
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            refreshTick++
            vm.refresh()
        },
        modifier = Modifier.fillMaxSize()
    ) {
    val homeState = remember {
        val saved = vm.savedScroll("home")
        androidx.compose.foundation.lazy.LazyListState(saved.first, saved.second)
    }
    LaunchedEffect(homeState) {
        androidx.compose.runtime.snapshotFlow {
            homeState.firstVisibleItemIndex to homeState.firstVisibleItemScrollOffset
        }.collect { vm.saveScroll("home", it.first, it.second) }
    }
    LazyColumn(Modifier.fillMaxSize().thumbFor(homeState), state = homeState) {
        item { SearchPill(onClick = { vm.openSearch(null) }) }
        item { SectionTitle("Storage") }
        items(spaces) { info ->
            val used = if (info.total > 0) (info.total - info.free).toFloat() / info.total.toFloat() else 0f
            Card(
                onClick = { vm.openTapped(info.root.dir) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (info.root.dir.absolutePath == primaryPath) Icons.Default.PhoneAndroid else Icons.Default.SdCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(info.root.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${formatSize(info.free, st.binaryUnits)} free of ${formatSize(info.total, st.binaryUnits)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (info.root.dir.absolutePath == primaryPath && vm.categoryStats.isNotEmpty()) {
                        StorageBar(info, vm.categoryStats, st.binaryUnits)
                    } else {
                        LinearProgressIndicator(progress = { used }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (st.showRecent && vm.recent.isNotEmpty()) {
            item { SectionTitle("Recent") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(vm.recent, key = { it.path }) { item ->
                        val isSel = item.path in vm.selected
                        Column(
                            Modifier
                                .width(88.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = { onOpenRecent(item) },
                                    onLongClick = { vm.toggleSelect(item.path) }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FileThumb(item, isSel, 88.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
        if (st.showCategories) {
            item { SectionTitle("Categories") }
            item {
                CategoryGrid(
                    stats = vm.categoryStats,
                    loading = vm.categoryLoading,
                    binary = st.binaryUnits,
                    appCount = vm.apps.count { !it.system },
                    appBytes = vm.apps.filter { !it.system }.sumOf { it.size },
                    appsBusy = vm.appsLoading,
                    onOpenApps = { vm.openApps() },
                    onOpen = { vm.openCategory(it) }
                )
            }
        }
        if (vm.favorites.isNotEmpty()) {
            item { SectionTitle("Favorites") }
            items(vm.favorites.size, key = { "fav:" + vm.favorites[it] }) { i ->
                val path = vm.favorites[i]
                val f = File(path)
                GroupedRow(i == 0, i == vm.favorites.lastIndex, { vm.openTapped(f) }, 54.dp) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name.ifEmpty { "/" }, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            path,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { vm.toggleFavorite(f) }) {
                        Icon(Icons.Default.Star, contentDescription = "Remove favorite", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (st.showQuickAccess) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle("Quick access") }
                    IconButton(onClick = { editQuick = true }) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Customize quick access",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            items(quick.size, key = { "quick:" + quick[it].q.id }) { i ->
                val e = quick[i]
                QuickRow(e.q, quickStats[e.q.id], st.binaryUnits, i == 0, i == quick.lastIndex) { vm.openQuick(e.q.dir) }
            }
        }
        item { SectionTitle("Tools") }
        items(tools.size, key = { "tool$it" }) { i -> ToolRow(tools[i], i == 0, i == tools.lastIndex) }
        item { Spacer(Modifier.height(24.dp)) }
    }
    }
    if (editQuick) {
        QuickEditDialog(
            initial = quickAll,
            roots = roots,
            onSave = { list ->
                val enc = encodeQuick(list)
                SharedState.quickCfg = enc
                quickPrefs.quickConfig = enc
                editQuick = false
            },
            onReset = {
                SharedState.quickCfg = null
                quickPrefs.quickConfig = null
                editQuick = false
            },
            onDismiss = { editQuick = false }
        )
    }
}

@Composable
private fun QuickRow(
    q: Quick,
    stats: Pair<Long, Int>?,
    binary: Boolean,
    first: Boolean,
    last: Boolean,
    onClick: () -> Unit
) {
    GroupedRow(first, last, onClick, 54.dp) {
        Icon(q.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(q.name, style = MaterialTheme.typography.bodyLarge)
            if (stats == null) {
                CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp)
            } else {
                Text(
                    "${formatSize(stats.first, binary)} (${stats.second})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QuickEditDialog(
    initial: List<QuickEntry>,
    roots: List<StorageRoot>,
    onSave: (List<QuickEntry>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val items = remember { mutableStateListOf<QuickEntry>().apply { addAll(initial) } }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Customize quick access") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEachIndexed { i, e ->
                    val custom = e.q.id.startsWith("dir:")
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = e.on, onCheckedChange = { items[i] = e.copy(on = it) })
                        Column(Modifier.weight(1f)) {
                            Text(e.q.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (custom) {
                                Text(
                                    e.q.dir.absolutePath,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val t = items[i]
                                items[i] = items[i - 1]
                                items[i - 1] = t
                            },
                            enabled = i > 0,
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up") }
                        IconButton(
                            onClick = {
                                val t = items[i]
                                items[i] = items[i + 1]
                                items[i + 1] = t
                            },
                            enabled = i < items.lastIndex,
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down") }
                        if (custom) {
                            IconButton(onClick = { items.removeAt(i) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove")
                            }
                        }
                    }
                }
                TextButton(onClick = { picking = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add folder")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(items.toList()) }) { Text("Done") } },
        dismissButton = {
            Row {
                TextButton(onClick = onReset) { Text("Reset") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
    if (picking) {
        FolderPickerDialog(
            start = Environment.getExternalStorageDirectory(),
            roots = roots,
            title = "Add to quick access",
            confirmLabel = "Add",
            onPick = { f ->
                picking = false
                val id = "dir:" + f.absolutePath
                if (items.none { it.q.id == id }) {
                    items.add(QuickEntry(Quick(id, f.name.ifEmpty { "/" }, f, Icons.Default.Folder), true))
                }
            },
            onDismiss = { picking = false }
        )
    }
}

/** Storage usage split by file type, like the usage views in the best file managers. */
@Composable
private fun StorageBar(info: StorageInfo, stats: Map<Category, Pair<Long, Int>>, binary: Boolean) {
    val used = (info.total - info.free).coerceAtLeast(0L)
    val raw = Category.entries.mapNotNull { c -> stats[c]?.first?.takeIf { it > 0L }?.let { c to it } }
    val rawSum = raw.sumOf { it.second }
    // the media index covers every volume, so never let the parts exceed what is used here
    val factor = if (rawSum > used && rawSum > 0L) used.toDouble() / rawSum.toDouble() else 1.0
    val parts = raw.map { (c, b) -> c to (b * factor).toLong() }
    val other = (used - parts.sumOf { it.second }).coerceAtLeast(0L)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val otherColor = MaterialTheme.colorScheme.outline
    androidx.compose.foundation.Canvas(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
    ) {
        drawRect(track)
        if (info.total > 0L) {
            var x = 0f
            for ((c, bytes) in parts) {
                val seg = size.width * bytes.toFloat() / info.total.toFloat()
                drawRect(
                    categoryColor(c),
                    androidx.compose.ui.geometry.Offset(x, 0f),
                    androidx.compose.ui.geometry.Size(seg, size.height)
                )
                x += seg
            }
            val seg = size.width * other.toFloat() / info.total.toFloat()
            drawRect(
                otherColor,
                androidx.compose.ui.geometry.Offset(x, 0f),
                androidx.compose.ui.geometry.Size(seg, size.height)
            )
        }
    }
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        parts.forEach { (c, bytes) -> LegendDot(categoryColor(c), "${c.label} ${formatSize(bytes, binary)}") }
        if (other > 0L) LegendDot(otherColor, "System & apps ${formatSize(other, binary)}")
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    item: FileItem,
    selected: Boolean,
    showPath: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    highlighted: Boolean = false,
    folderSize: Boolean = false,
    modifier: Modifier = Modifier
) {
    val st = LocalSettings.current
    val vpad = when (st.density) {
        0 -> 4.dp
        2 -> 12.dp
        else -> 8.dp
    }
    val thumb = when (st.thumbSize) {
        0 -> 36.dp
        2 -> 56.dp
        else -> 44.dp
    }
    val count by produceState<Int?>(
        if (item.mediaCount >= 0) item.mediaCount else if (item.isDir) Counts.peek(item) else null,
        item.path, item.modified, item.mediaCount
    ) {
        if (item.mediaCount >= 0) value = item.mediaCount
        else if (item.isDir) value = Counts.peek(item) ?: Counts.count(item)
    }
    val sub = remember(item, count, folderSize, st.showSizes, st.showDates, st.binaryUnits, st.dateStyle) {
        val parts = ArrayList<String>(2)
        if (st.showSizes) {
            parts.add(
                if (item.isDir) {
                    val c = count?.let { "$it items" } ?: "Folder"
                    if (folderSize) {
                        c + "  ·  " + (if (item.dirSize >= 0L) formatSize(item.dirSize, st.binaryUnits) else "…")
                    } else {
                        c
                    }
                } else {
                    formatSize(item.size, st.binaryUnits)
                }
            )
        }
        if (st.showDates) parts.add(formatDate(item.modified, st.dateStyle))
        parts.joinToString("  ·  ")
    }
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer
    else if (highlighted) MaterialTheme.colorScheme.tertiaryContainer
    else Color.Transparent
    Row(
        modifier
            .fillMaxWidth()
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = vpad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileThumb(
            item.cover ?: item, selected, thumb,
            folderFallback = item.badge != null, badgeKind = item.badge,
            assoc = item.cover == null
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge
            )
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.kind == FileKind.APK && !item.isDir) {
                val apkCtx = androidx.compose.ui.platform.LocalContext.current
                val apk by produceState<ApkCheck?>(null, item.path, item.modified, ApkStatus.tick) {
                    value = withContext(Dispatchers.IO) { ApkStatus.check(apkCtx, item.file) }
                }
                val c = apk
                if (c != null && c.state != ApkState.UNKNOWN) {
                    Text(
                        c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (c.state == ApkState.UPDATE) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (showPath) {
                Text(
                    item.file.parent ?: "",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileCell(
    item: FileItem,
    selected: Boolean,
    folderSize: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    val st = LocalSettings.current
    val thumb = when (st.thumbSize) {
        0 -> 72.dp
        2 -> 112.dp
        else -> 88.dp
    }
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer
    else if (highlighted) MaterialTheme.colorScheme.tertiaryContainer
    else Color.Transparent
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FileThumb(
            item.cover ?: item, selected, thumb,
            folderFallback = item.badge != null, badgeKind = item.badge,
            assoc = item.cover == null
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (item.mediaCount >= 0) "${item.name} (${item.mediaCount})" else item.name,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall
        )
        if (folderSize && item.isDir) {
            Text(
                if (item.dirSize >= 0L) formatSize(item.dirSize, st.binaryUnits) else "…",
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

/**
 * Total size of the selection, folders counted with everything inside them.
 * Returns -1 while a folder is still being measured.
 */
@Composable
private fun selectionSize(items: List<FileItem>): Long {
    // Folder sizes already measured for this selection
    val measured = remember { java.util.concurrent.ConcurrentHashMap<String, Long>() }
    val size by produceState(0L, items) {
        if (items.isEmpty()) {
            measured.clear()
            value = 0L
            return@produceState
        }
        fun known(i: FileItem): Long? = when {
            !i.isDir -> i.size
            i.dirSize >= 0 -> i.dirSize
            else -> measured[i.path]
        }
        if (items.all { known(it) != null }) {
            value = items.sumOf { known(it) ?: 0L }
            return@produceState
        }
        value = -1L
        value = withContext(Dispatchers.IO) {
            var sum = 0L
            for (i in items) {
                val ready = known(i)
                if (ready != null) {
                    sum += ready
                } else {
                    var folder = 0L
                    for (f in i.file.walkTopDown()) {
                        ensureActive()
                        if (f.isFile) folder += f.length()
                    }
                    measured[i.path] = folder
                    sum += folder
                }
            }
            sum
        }
    }
    return size
}
