package com.versa.files

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

const val MAX_EDIT_BYTES = 200L * 1024

enum class QuickFilter(val label: String, val kind: FileKind? = null) {
    TODAY("Today"),
    WEEK("This week"),
    BIG("Over 100 MB"),
    APK("APKs", FileKind.APK),
    IMAGE("Images", FileKind.IMAGE),
    VIDEO("Videos", FileKind.VIDEO)
}

enum class Page { FILES, TRASH, ANALYZER, DUPLICATES, CLEANER, CACHE, APPS, SHARE, ARCHIVE, ASSOCIATIONS, SEARCH, SETTINGS, FTP, BACKUP }

data class PasteBuffer(val files: List<File>, val move: Boolean) {
    /** The paste bar was pushed down out of the way. A new copy or cut shows it in full again. */
    var lowered by mutableStateOf(false)
}

data class UiMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null
)

data class ViewerState(val files: List<File>, val index: Int)

data class DecodedDoc(val title: String, val text: String)

data class ConfirmRequest(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val destructive: Boolean,
    val action: () -> Unit
)

private class PendingDelete(val restore: () -> Unit, val commit: () -> Unit)

class FileManagerViewModel : ViewModel() {

    var currentDir by mutableStateOf<File?>(null)
        private set
    var category by mutableStateOf<Category?>(null)
        private set
    var categoryDir by mutableStateOf<File?>(null)
        private set
    private var catTrail: List<File> = emptyList()
    /** Everything the current folder or category holds, before the view filter is applied. */
    var allItems by mutableStateOf<List<FileItem>>(emptyList())
        private set
    /** Types and extensions ticked in the Filter dialog; both empty means no filter. */
    var viewKinds by mutableStateOf<Set<FileKind>>(emptySet())
        private set
    var viewExts by mutableStateOf<Set<String>>(emptySet())
        private set
    /** What the list shows: everything, or only the ticked types and extensions. */
    /** Chips above the list (today, big files, APKs...). Date and size chips combine; type chips are alternatives. */
    var quick by mutableStateOf<Set<QuickFilter>>(emptySet())
        private set

    fun toggleQuick(q: QuickFilter) {
        quick = if (q in quick) quick - q else quick + q
        selected = emptySet()
    }

    val items: List<FileItem> by derivedStateOf {
        if (searching) {
            allItems
        } else {
            var list = allItems
            if (viewKinds.isNotEmpty() || viewExts.isNotEmpty()) {
                list = list.filter { it.kind in viewKinds || (!it.isDir && extOf(it) in viewExts) }
            }
            if (quick.isNotEmpty()) {
                val now = System.currentTimeMillis()
                val cal = java.util.Calendar.getInstance()
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                val startOfToday = cal.timeInMillis
                val types = quick.filter { it.kind != null }
                list = list.filter { i ->
                    (QuickFilter.TODAY !in quick || i.modified >= startOfToday) &&
                        (QuickFilter.WEEK !in quick || i.modified >= now - 7L * 24 * 3600 * 1000) &&
                        (QuickFilter.BIG !in quick || i.sortSize >= 100L * 1024 * 1024) &&
                        (types.isEmpty() || (!i.isDir && types.any { t -> t.kind == i.kind }))
                }
            }
            list
        }
    }
    /** How many of each type the current location holds, for the Filter dialog. */
    val filterKindCounts: Map<FileKind, Int> by derivedStateOf {
        allItems.groupingBy { it.kind }.eachCount()
    }
    /** File extensions in the current location with their counts, most common first. */
    val filterExtCounts: List<Pair<String, Int>> by derivedStateOf {
        allItems.asSequence().filter { !it.isDir }.map { extOf(it) }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().toList()
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            .take(40)
    }
    val filterActive: Boolean
        get() = !searching && (viewKinds.isNotEmpty() || viewExts.isNotEmpty())
    /**
     * What the screen underneath is showing. Full-screen pages are drawn on top of it, so it must not
     * rearrange itself when one opens, or the list visibly jumps as the page slides in.
     */
    val showsSearch: Boolean
        get() = page == Page.SEARCH || (page == Page.ARCHIVE && archiveFromSearch)

    /** The filter makes sense for file lists only, not for Home, the category overview or search. */
    val filterApplicable: Boolean
        get() {
            if (searching || showsSearch) return false
            val c = category
            return if (c != null) (!c.byFolder || categoryDir != null) else currentDir != null
        }

    private fun extOf(item: FileItem): String = item.name.substringAfterLast('.', "").lowercase()

    fun toggleViewKind(k: FileKind) {
        viewKinds = if (k in viewKinds) viewKinds - k else viewKinds + k
        selected = emptySet()
    }

    fun toggleViewExt(e: String) {
        viewExts = if (e in viewExts) viewExts - e else viewExts + e
        selected = emptySet()
    }

    fun clearViewFilter() {
        viewKinds = emptySet()
        viewExts = emptySet()
        quick = emptySet()
        selected = emptySet()
    }
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var sortBy by mutableStateOf(SortBy.NAME)
        private set
    var ascending by mutableStateOf(true)
        private set
    var showHidden by mutableStateOf(false)
        private set
    var viewMode by mutableStateOf(ViewMode.LIST)
        private set
    /** Every category (Images, Videos, ...) keeps its own list or grid choice, separate from folders. */
    var catViewModes by mutableStateOf<Map<Category, ViewMode>>(emptyMap())
        private set

    fun viewModeOf(c: Category): ViewMode = catViewModes[c] ?: ViewMode.GRID

    /** The mode every category uses, or null when they differ. */
    val catViewModeAll: ViewMode?
        get() = Category.entries.map { viewModeOf(it) }.distinct().singleOrNull()

    val activeViewMode: ViewMode get() = category?.let { viewModeOf(it) } ?: viewMode
    var busy by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    var searchKinds by mutableStateOf<Set<FileKind>>(emptySet())
        private set
    var searchEverywhere by mutableStateOf(false)
        private set
    var message by mutableStateOf<UiMessage?>(null)
        private set
    var page by mutableStateOf(Page.FILES)

    /** Where the Settings page was scrolled to, kept here so opening a sub page and coming back lands on the same spot. */
    var settingsScroll = androidx.compose.foundation.ScrollState(0)
        private set
    private var returnToSettings = false
        private set
    var viewer by mutableStateOf<ViewerState?>(null)
        private set
    var editing by mutableStateOf<File?>(null)
        private set
    var editingImage by mutableStateOf<File?>(null)
        private set
    var playing by mutableStateOf<ViewerState?>(null)
        private set
    var audioOpen by mutableStateOf(false)
        private set
    var pdfFile by mutableStateOf<File?>(null)
        private set
    var trashEntries by mutableStateOf<List<TrashEntry>>(emptyList())
        private set
    var trashCount by mutableStateOf(0)
        private set
    var trashSize by mutableStateOf(0L)
        private set
    /** Size of each trashed item (whole folder for folders), keyed by its trash folder path. */
    var trashSizes by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    var trashSort by mutableStateOf(TrashSort.DELETED)
        private set
    var trashSortAsc by mutableStateOf(false)
        private set
    var analysis by mutableStateOf<AnalyzerResult?>(null)
        private set
    var analyzing by mutableStateOf(false)
        private set
    var scannedCount by mutableStateOf(0L)
        private set
    var recent by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var categoryStats by mutableStateOf<Map<Category, Pair<Long, Int>>>(emptyMap())
        private set
    var categoryLoading by mutableStateOf<Set<Category>>(emptySet())
        private set
    var focusPath by mutableStateOf<String?>(null)
        private set
    private val statsAcc = java.util.concurrent.ConcurrentHashMap<Category, Pair<Long, Int>>()
    private var statsGen = 0
    private var statsJob: Job? = null
    var dupGroups by mutableStateOf<List<DupGroup>>(emptyList())
        private set
    var dupScanning by mutableStateOf(false)
        private set
    var dupProgress by mutableStateOf(0L)
        private set
    var dupSelected by mutableStateOf<Set<String>>(emptySet())
        private set
    var cleanGroups by mutableStateOf<List<JunkGroup>>(emptyList())
        private set
    var cleanScanning by mutableStateOf(false)
        private set
    var cleanProgress by mutableStateOf(0L)
        private set
    var cleanSelected by mutableStateOf<Set<String>>(emptySet())
        private set
    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var appsLoading by mutableStateOf(false)
        private set
    var showSystemApps by mutableStateOf(false)
        private set
    var appQuery by mutableStateOf("")
        private set
    var appSort by mutableStateOf(AppSort.NAME)
        private set
    var appSortAsc by mutableStateOf(true)
        private set
    var appStats by mutableStateOf<Map<String, AppStats>>(emptyMap())
        private set
    var appStatsLoading by mutableStateOf(false)
        private set
    var archiveFile by mutableStateOf<File?>(null)
        private set
    var archivePrefix by mutableStateOf("")
        private set
    var archiveItems by mutableStateOf<List<ArchiveEntryItem>>(emptyList())
        private set
    var archiveSelected by mutableStateOf<Set<String>>(emptySet())
        private set
    var archiveLoading by mutableStateOf(false)
        private set
    var shareTarget by mutableStateOf<File?>(null)
        private set
    var openRequest by mutableStateOf<OpenRequest?>(null)
        private set
    var hexFile by mutableStateOf<File?>(null)
        private set
    var bigText by mutableStateOf<File?>(null)
        private set
    var webFile by mutableStateOf<File?>(null)
        private set
    var dbFile by mutableStateOf<File?>(null)
        private set
    var docFile by mutableStateOf<File?>(null)
        private set
    var axmlDoc by mutableStateOf<DecodedDoc?>(null)
        private set
    var assocEditor by mutableStateOf<AssocEditor?>(null)
        private set
    var confirmRequest by mutableStateOf<ConfirmRequest?>(null)
        private set
    var gQuery by mutableStateOf("")
        private set
    var gScope by mutableStateOf(0)
        private set
    var gKinds by mutableStateOf<Set<FileKind>>(emptySet())
        private set
    var gResults by mutableStateOf<List<FileItem>>(emptyList())
        private set
    var gRunning by mutableStateOf(false)
        private set
    var gScanned by mutableStateOf(0L)
        private set
    var gFolder by mutableStateOf<File?>(null)
        private set
    var gExcluded by mutableStateOf<Set<String>>(emptySet())
        private set
    var gInArchives by mutableStateOf(false)
        private set
    var gArchiveHits by mutableStateOf<List<ArchiveHit>>(emptyList())
        private set
    private var archiveFromSearch = false
    var recentSearches by mutableStateOf<List<String>>(emptyList())
        private set

    /** Search text inside the open archive; null while the search bar is closed. */
    var archiveQuery by mutableStateOf<String?>(null)
        private set

    // shared between all tabs
    var settings: Settings
        get() = SharedState.settings
        private set(value) {
            SharedState.settings = value
        }
    var favorites: List<String>
        get() = SharedState.favorites
        private set(value) {
            SharedState.favorites = value
        }
    var clipboard: PasteBuffer?
        get() = SharedState.clipboard
        private set(value) {
            SharedState.clipboard = value
        }

    val searchActive: Boolean
        get() = query.isNotBlank() || searchKinds.isNotEmpty()

    private var rootPaths: Set<String> = emptySet()
    private var loadJob: Job? = null

    /** Lists already loaded, so going back to a place shows it at once while it is read again. */
    private val listCache = object : LinkedHashMap<String, List<FileItem>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>?) = size > 30
    }

    private fun listKey(): String {
        val spec = locationSortSpec
        val place = category?.let { "cat:" + it.name + "|" + categoryDir?.absolutePath }
            ?: currentDir?.absolutePath
        return "$place|${spec?.sort ?: sortBy}|${spec?.asc ?: ascending}|$showHidden|${settings.foldersFirst}"
    }

    /** Shows the remembered list straight away when there is one, then refreshes it without a spinner. */
    private fun showPlace() {
        val sort = locationSortSpec?.sort ?: sortBy
        // Folder sizes and counts are filled in bit by bit, so those orders would jump around if reused
        val cached = if (sort == SortBy.SIZE || sort == SortBy.COUNT) null else listCache[listKey()]
        if (cached == null) {
            refresh()
        } else {
            allItems = cached
            loading = false
            refresh(quiet = true)
        }
    }
    private var analyzerJob: Job? = null
    private var dupJob: Job? = null
    private var cleanJob: Job? = null
    private var appContext: Context? = null
    private var prefs: Prefs? = null
    private var trash: TrashManager? = null
    private var staging: TrashManager? = null
    private var stagingDir: File? = null
    /** Each task runs on its own thread, so two tasks can never take each other's Undo. */
    private val undoSlot = ThreadLocal<() -> Unit>()
    private var pending: PendingDelete? = null
    private var pendingJob: Job? = null
    private var archiveSession: ArchiveSession? = null
    private var gJob: Job? = null

    /** Any unexpected error inside a background job becomes a message instead of a crash. */
    private val safeHandler = CoroutineExceptionHandler { _, e ->
        if (e !is CancellationException) {
            showMessage("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun launchSafe(block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(safeHandler, block = block)

    fun attach(context: Context, applyStart: Boolean = true) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        Thumbs.init(app)
        val p = Prefs(app)
        prefs = p
        sortBy = p.sortBy
        ascending = p.ascending
        showHidden = p.showHidden
        viewMode = if (p.gridView) ViewMode.GRID else ViewMode.LIST
        catViewModes = Category.entries.associateWith { if (p.catGrid(it)) ViewMode.GRID else ViewMode.LIST }
        recentSearches = p.recentSearches
        if (!SharedState.loaded) {
            SharedState.loaded = true
            settings = p.loadSettings()
            favorites = p.favorites
            SharedState.defaults = p.openDefaults
            SharedState.locationSorts = parseSortSpecs(p.locationSorts)
        }
        val tm = TrashManager(app.getExternalFilesDir("trash") ?: File(app.filesDir, "trash"))
        trash = tm
        val sd = app.getExternalFilesDir("staging") ?: File(app.filesDir, "staging")
        sd.mkdirs()
        stagingDir = sd
        staging = TrashManager(sd)
        if (!SharedState.started) {
            SharedState.started = true
            // A scheduled backup, if one is due
            launchSafe {
                withContext(Dispatchers.IO) {
                    val v = try {
                        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: ""
                    } catch (e: Exception) {
                        ""
                    }
                    Backup.runAutoIfDue(app, p, v)
                }
            }
            val days = settings.trashAutoEmptyDays
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    sd.listFiles()?.forEach { it.deleteRecursively() }
                    File(app.cacheDir, "archive_tmp").deleteRecursively()
                    if (days > 0) tm.purgeOlderThan(days)
                } catch (e: Throwable) {
                    // ignore
                }
            }
        }
        if (applyStart) {
            when (settings.startLocation) {
                StartLocation.INTERNAL -> open(Environment.getExternalStorageDirectory())
                StartLocation.DOWNLOADS ->
                    open(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                StartLocation.HOME -> loadRecent()
            }
        }
    }

    override fun onCleared() {
        val p = pending
        pending = null
        if (p != null) {
            thread(isDaemon = false) {
                try {
                    p.commit()
                } catch (e: Throwable) {
                    // ignore
                }
            }
        }
    }

    fun onPermissionGranted() {
        refresh()
    }

    fun setRoots(paths: List<String>) {
        rootPaths = paths.toSet()
    }

    fun selectedItems(): List<FileItem> =
        (items + recent + gResults).distinctBy { it.path }.filter { it.path in selected }

    fun selectedFiles(): List<File> = selectedItems().map { it.file }

    /** What is on screen to select: the Recent row on Home, otherwise the folder list. */
    fun selectableItems(): List<FileItem> =
        if (page == Page.SEARCH) gResults
        else if (currentDir == null && category == null && !searching) recent else items

    /** Shows a confirmation panel, then runs action. Skipped when confirmations are turned off in Settings. */
    fun ask(
        title: String,
        message: String,
        confirmLabel: String = "Confirm",
        destructive: Boolean = true,
        action: () -> Unit
    ) {
        if (!settings.confirmDangerous) {
            action()
            return
        }
        confirmRequest = ConfirmRequest(title, message, confirmLabel, destructive, action)
    }

    fun answerConfirm(yes: Boolean) {
        val r = confirmRequest
        confirmRequest = null
        if (yes && r != null) r.action()
    }

    /** Asks before stopping one task, or every running task when none is given. */
    fun requestCancelTask(task: RunningTask? = null) {
        val targets = if (task != null) listOf(task) else TaskCenter.tasks.toList()
        if (targets.isEmpty()) return
        ask(
            if (targets.size > 1) "Stop ${targets.size} operations?" else "Stop this operation?",
            "Files that were already processed stay as they are.",
            "Stop"
        ) { targets.forEach { it.progress?.cancelled = true } }
    }

    fun showMessage(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        message = UiMessage(System.nanoTime(), text, actionLabel, action)
    }

    // ---------- settings ----------

    fun updateSettings(refreshList: Boolean = false, transform: (Settings) -> Settings) {
        val s = transform(settings)
        settings = s
        prefs?.saveSettings(s)
        sweepBrokenNames()
        if (refreshList) refresh()
    }

    fun resetSettings() {
        val p = prefs
        val old = settings
        val s = Settings(palette = p?.defaultPalette() ?: 0)
        settings = s
        p?.saveSettings(s)
        refresh()
        showMessage("Settings reset to defaults", "Undo") {
            settings = old
            p?.saveSettings(old)
            refresh()
        }
    }

    fun clearThumbCache() {
        launchSafe {
            withContext(Dispatchers.IO) { Thumbs.clear() }
            showMessage("Thumbnail cache cleared")
        }
    }

    // ---------- navigation ----------

    /** Where each folder, category and Home was scrolled to, so going back lands on the same spot. */
    private val scrollMemory = HashMap<String, Pair<Int, Int>>()

    fun savedScroll(key: String): Pair<Int, Int> = scrollMemory[key] ?: (0 to 0)

    fun saveScroll(key: String, index: Int, offset: Int) {
        scrollMemory[key] = index to offset
    }

    /** The Quick access folder we came in through. Back from it leads Home, not to its parent. */
    private var quickRoot: File? = null

    private fun isInside(child: File, root: File): Boolean {
        val c = child.absolutePath
        val r = root.absolutePath
        return c == r || c.startsWith(r + File.separator)
    }

    private var lastNavAt = 0L

    /** False for a second tap within 300 ms of the last page or category opening. */
    private fun navReady(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastNavAt < 300L) return false
        lastNavAt = now
        return true
    }

    /** A folder tapped in a list or on home: a second tap in quick succession is ignored. */
    fun openTapped(dir: File) {
        if (navReady()) open(dir)
    }

    fun openQuick(dir: File) {
        open(dir)
        quickRoot = dir
    }

    fun open(dir: File?) {
        val qr = quickRoot
        if (qr != null && (dir == null || !isInside(dir, qr))) quickRoot = null
        // Going back (or reloading) keeps the old scroll; walking into a folder starts at the top
        val prev = currentDir
        if (dir != null && !(prev != null && isInside(prev, dir))) scrollMemory.remove(dir.absolutePath)
        loadJob?.cancel()
        currentDir = dir
        category = null
        categoryDir = null
        catTrail = emptyList()
        selected = emptySet()
        query = ""
        searching = false
        searchKinds = emptySet()
        searchEverywhere = false
        allItems = emptyList()
        viewKinds = emptySet()
        viewExts = emptySet()
        quick = emptySet()
        if (dir != null) {
            showPlace()
        } else {
            loading = false
            loadRecent()
        }
    }

    fun goTo(path: String) {
        val f = File(path.trim())
        if (f.isDirectory) open(f) else showMessage("Folder not found: $path")
    }

    fun openCategory(c: Category) {
        if (!navReady()) return
        quickRoot = null
        scrollMemory.keys.removeAll { it.startsWith("cat:" + c.name + "|") }
        loadJob?.cancel()
        currentDir = null
        category = c
        categoryDir = null
        catTrail = emptyList()
        selected = emptySet()
        query = ""
        searching = false
        searchKinds = emptySet()
        searchEverywhere = false
        allItems = emptyList()
        viewKinds = emptySet()
        viewExts = emptySet()
        quick = emptySet()
        showPlace()
    }

    fun openCategoryFolder(dir: File?) {
        val cn = category?.name
        if (dir != null && cn != null) scrollMemory.remove("cat:" + cn + "|" + dir.absolutePath)
        catTrail = if (dir == null) emptyList() else catTrail + dir
        categoryDir = dir
        selected = emptySet()
        allItems = emptyList()
        viewKinds = emptySet()
        viewExts = emptySet()
        quick = emptySet()
        showPlace()
    }

    /** Back inside a category folder goes up one step, not straight to the category list. */
    private fun categoryUp() {
        catTrail = catTrail.dropLast(1)
        categoryDir = catTrail.lastOrNull()
        selected = emptySet()
        allItems = emptyList()
        viewKinds = emptySet()
        viewExts = emptySet()
        quick = emptySet()
        showPlace()
    }

    private fun categoryTargetDir(): File? {
        val c = category ?: return null
        return categoryDir ?: Categories.baseDir(c)
    }

    /** Set when files changed while the category sizes were still being added up. */
    private var statsStale = false

    private fun loadCategoryStats(auto: Boolean = false) {
        val ctx = appContext ?: return
        if (auto && statsJob?.isActive == true) {
            statsStale = true
            return
        }
        // The Apps tile on the home screen shows how many apps there are and how much space they take
        if (!auto) loadApps()
        val hidden = showHidden
        statsJob?.cancel()
        statsStale = false
        val gen = ++statsGen
        // Once every size is known, later reloads swap the numbers in without spinners or counting up
        val silent = synchronized(statsAcc) { statsAcc.size == Category.entries.size }
        categoryLoading = if (silent) emptySet() else Category.entries.toSet()
        statsJob = launchSafe {
            coroutineScope {
                for (c in Category.entries) {
                    launch(Dispatchers.IO) {
                        try {
                            val r = Categories.stats(ctx, c, hidden, { !isActive }) { s, n ->
                                synchronized(statsAcc) {
                                    if (!silent && gen == statsGen) {
                                        statsAcc[c] = s to n
                                        categoryStats = HashMap(statsAcc)
                                    }
                                }
                            }
                            synchronized(statsAcc) {
                                if (gen == statsGen) {
                                    statsAcc[c] = r
                                    categoryStats = HashMap(statsAcc)
                                }
                            }
                        } catch (e: Throwable) {
                        }
                        synchronized(statsAcc) {
                            if (gen == statsGen) categoryLoading = categoryLoading - c
                        }
                    }
                }
            }
            if (statsStale) {
                statsJob = null
                loadCategoryStats(auto = true)
            }
        }
    }

    fun loadRecent(auto: Boolean = false) {
        val ctx = appContext ?: return
        sweepBrokenNames()
        val hidden = showHidden
        val t = trash
        launchSafe {
            val result = withContext(Dispatchers.IO) {
                val list: List<FileItem> = try {
                    Categories.recent(ctx, 15, hidden)
                } catch (e: Throwable) {
                    emptyList()
                }
                list to (t?.count() ?: 0)
            }
            recent = result.first
            trashCount = result.second
            loadCategoryStats(auto)
        }
    }

    /** Goes up on every automatic reload so the home screen re-reads storage and quick access. */
    var reloadTick by mutableStateOf(0)
        private set

    /**
     * Quietly reloads whatever is on screen: no spinners, and scroll and selection stay.
     * The open folder is left to checkFolderChanged.
     */
    fun autoReload(appsToo: Boolean) {
        if (appContext == null) return
        reloadTick++
        if (appsToo) loadApps()
        when (page) {
            Page.TRASH -> loadTrash()
            Page.SEARCH -> reloadSearch()
            Page.FILES -> {
                if (category != null || (currentDir != null && searching)) {
                    if (!loading) refresh(quiet = true)
                } else if (currentDir == null) {
                    loadRecent(auto = true)
                }
            }
            else -> {}
        }
    }

    /** Runs the same search again and swaps the list in only when it is complete. */
    private fun reloadSearch() {
        val ctx = appContext ?: return
        val q = gQuery
        val kinds = gKinds
        if (gRunning || (q.isBlank() && kinds.isEmpty())) return
        val all = storageRoots(ctx).map { it.dir }
        val roots: List<File> = when (gScope) {
            3 -> listOfNotNull(gFolder)
            1 -> all.take(1)
            2 -> all.drop(1)
            else -> all
        }
        val hidden = showHidden
        val excluded = gExcluded
        val inArchives = gInArchives
        gJob?.cancel()
        gJob = launchSafe {
            var hits: List<ArchiveHit> = emptyList()
            val found = withContext(Dispatchers.IO) {
                var latest: List<FileItem>? = null
                GlobalSearch.run(
                    ctx, q, kinds, roots, hidden, { latest = it.toList() }, {}, { isActive },
                    excluded, inArchives, { hits = it }
                )
                latest
            }
            if (found != null) {
                gResults = found
                gArchiveHits = hits
            }
        }
    }

    /** Broken names found in the open folder, waiting for the user's answer. */
    var brokenNames by mutableStateOf<List<File>>(emptyList())
    private val extFixSeen = HashSet<String>()

    private fun checkBrokenNames(items: List<FileItem>) {
        brokenNames = emptyList()
        if (settings.extFix == 2) return
        val found = items.map { it.file }.filter { FileOps.fixedName(it) != null }
        if (found.isEmpty()) return
        if (settings.extFix == 1) {
            // Each path is tried once, so a failed rename can't loop.
            val fresh = found.filter { extFixSeen.add(it.absolutePath) }
            if (fresh.isNotEmpty()) fixExtensions(fresh)
        } else if (found.any { it.absolutePath !in extFixSeen }) {
            brokenNames = found
        }
    }

    fun answerBrokenNames(fix: Boolean, always: Boolean) {
        val files = brokenNames
        brokenNames = emptyList()
        files.forEach { extFixSeen.add(it.absolutePath) }
        if (always) updateSettings { it.copy(extFix = 1) }
        if (fix) fixExtensions(files)
    }

    private var sweeping = false

    /**
     * With automatic fixing on, renames broken names everywhere on the device, so the files turn up
     * in Recents and the categories without their folder ever being opened.
     */
    fun sweepBrokenNames() {
        val ctx = appContext ?: return
        if (settings.extFix != 1 || sweeping) return
        sweeping = true
        val failedBefore = HashSet(extFixSeen)
        launchSafe {
            try {
                val failed = ArrayList<String>()
                val done = withContext(Dispatchers.IO) {
                    val touched = ArrayList<File>()
                    var count = 0
                    for (f in Categories.strayNamed(ctx)) {
                        if (f.absolutePath in failedBefore) continue
                        // A file written a moment ago may still be downloading; it is picked up next time
                        if (System.currentTimeMillis() - f.lastModified() < 10_000L) continue
                        val name = FileOps.fixedName(f) ?: continue
                        val parent = f.parentFile ?: continue
                        val target = FileOps.uniqueFile(parent, name)
                        if (f.renameTo(target)) {
                            count++
                            touched.add(f)
                            touched.add(target)
                        } else {
                            failed.add(f.absolutePath)
                        }
                    }
                    scanFiles(touched)
                    count
                }
                extFixSeen.addAll(failed)
                if (done > 0) {
                    showMessage("Fixed $done file names")
                    autoReload(false)
                }
            } finally {
                sweeping = false
            }
        }
    }

    private var watchPath = ""
    private var watchStamp = 0L

    /** Reloads the open folder if anything in it changed (a download, another app, and so on). */
    suspend fun checkFolderChanged() {
        val dir = currentDir ?: return
        if (page != Page.FILES || category != null || searching || loading) return
        val stamp = withContext(Dispatchers.IO) {
            var sum = 0L
            dir.listFiles()?.forEach {
                sum += 31L * it.name.hashCode() + it.length() * 17L + it.lastModified()
            }
            sum
        }
        if (dir != currentDir) return
        val changed = dir.path == watchPath && stamp != watchStamp
        watchPath = dir.path
        watchStamp = stamp
        if (changed) refresh(quiet = true)
    }

    fun refresh(quiet: Boolean = false) {
        val dir = currentDir
        val cat = category
        val catDir = categoryDir
        if (dir == null && cat == null) {
            loadRecent()
            return
        }
        loadJob?.cancel()
        val q = query
        val kinds = searchKinds
        val everywhere = searchEverywhere
        val spec = locationSortSpec
        val sort = spec?.sort ?: sortBy
        val asc = spec?.asc ?: ascending
        val hidden = showHidden
        val first = settings.foldersFirst
        val cSort: SortBy? = if (cat != null) spec?.sort else null
        val cAsc = spec?.asc ?: false
        val ctx = appContext
        val key = listKey()
        loadJob = launchSafe {
            if (!quiet) loading = true
            if (q.isNotBlank()) delay(250)
            val searchOn = q.isNotBlank() || kinds.isNotEmpty()
            val result: List<FileItem> = withContext(Dispatchers.IO) {
                if (cat != null) {
                    if (ctx == null) {
                        emptyList()
                    } else {
                        val raw =
                            if (cat.byFolder && catDir == null) Categories.folders(ctx, cat, hidden)
                            else if (cat.byFolder && catDir != null) Categories.inFolder(ctx, cat, catDir, hidden)
                            else Categories.query(ctx, cat, hidden)
                        if (cSort == null) raw else FileOps.sortItems(raw, cSort, cAsc, first)
                    }
                } else if (dir == null) {
                    emptyList()
                } else if (!searchOn) {
                    FileOps.list(dir, hidden, sort, asc, first)
                } else {
                    val root = if (everywhere) Environment.getExternalStorageDirectory() else dir
                    FileOps.search(root, q, hidden, kinds) { isActive }
                }
            }
            allItems = result
            if (!searchOn) listCache[key] = result
            if (cat == null && dir != null && !searchOn) checkBrokenNames(result) else brokenNames = emptyList()
            if (!searchOn && (viewKinds.isNotEmpty() || viewExts.isNotEmpty())) {
                val kindsNow = result.map { it.kind }.toSet()
                val extsNow = result.filter { !it.isDir }.map { extOf(it) }.toSet()
                viewKinds = viewKinds.filter { it in kindsNow }.toSet()
                viewExts = viewExts.filter { it in extsNow }.toSet()
            }
            loading = false
            if (cat == null && dir != null && !searchOn && (sort == SortBy.SIZE || sort == SortBy.COUNT)) {
                enrichFolders(result, sort, asc, first)
            }
        }
    }

    /**
     * The folder list shows straight away; then folder sizes (or counts) are worked out one folder at a time
     * and the list is sorted again as they come in.
     */
    private suspend fun enrichFolders(base: List<FileItem>, sort: SortBy, asc: Boolean, first: Boolean) {
        if (base.none { it.isDir }) return
        val done = HashMap<String, FileItem>()
        var lastPush = System.currentTimeMillis()
        for (f in base) {
            if (!f.isDir) continue
            val updated = withContext(Dispatchers.IO) {
                val n = f.file.list()?.size ?: 0
                if (sort == SortBy.SIZE) f.copy(childCount = n, dirSize = FolderSizes.of(f.file) { isActive })
                else f.copy(childCount = n)
            }
            done[f.path] = updated
            val now = System.currentTimeMillis()
            if (now - lastPush > 400L) {
                lastPush = now
                allItems = FileOps.sortItems(base.map { done[it.path] ?: it }, sort, asc, first)
            }
        }
        allItems = FileOps.sortItems(base.map { done[it.path] ?: it }, sort, asc, first)
    }

    fun back() {
        when {
            selected.isNotEmpty() -> selected = emptySet()
            searching -> closeSearch()
            category != null && categoryDir != null -> categoryUp()
            category != null -> open(null)
            else -> {
                val dir = currentDir ?: return
                if (dir.absolutePath in rootPaths || dir.absolutePath == quickRoot?.absolutePath) open(null)
                else open(dir.parentFile)
            }
        }
    }

    /** Another app asked for a file or folder: clear whatever covers the list, then go there. */
    fun revealFromOutside(target: File) {
        viewer = null
        playing = null
        audioOpen = false
        pdfFile = null
        hexFile = null
        bigText = null
        webFile = null
        dbFile = null
        docFile = null
        axmlDoc = null
        assocEditor = null
        openRequest = null
        returnToSettings = false
        archiveFromSearch = false
        when {
            target.isDirectory -> {
                closePage()
                open(target)
            }
            target.isFile -> showInFolder(target)
            else -> showMessage("File not found: ${target.name}")
        }
    }

    fun showInFolder(file: File) {
        val parent = file.parentFile ?: return
        archiveFromSearch = false
        closePage()
        open(parent)
        // The list scrolls to this file and highlights it for a few seconds
        val path = file.absolutePath
        focusPath = path
        launchSafe {
            delay(4000)
            if (focusPath == path) focusPath = null
        }
    }

    // ---------- search / selection / view ----------

    fun startSearch() {
        searching = true
    }

    fun closeSearch() {
        searching = false
        query = ""
        searchKinds = emptySet()
        searchEverywhere = false
        refresh()
    }

    fun updateQuery(q: String) {
        query = q
        refresh()
    }

    fun toggleSearchKinds(kinds: Set<FileKind>) {
        searchKinds = if (kinds.all { it in searchKinds }) searchKinds - kinds else searchKinds + kinds
        refresh()
    }

    fun toggleSearchEverywhere() {
        searchEverywhere = !searchEverywhere
        refresh()
    }

    fun toggleSelect(path: String) {
        if (path !in selected) bulkSelected = false
        selected = if (path in selected) selected - path else selected + path
    }

    /** True when the selection came from Select all or Invert, so no item was tapped last. */
    private var bulkSelected = false

    /**
     * Default name for a new archive. Like Windows, which uses the item you right-clicked, it takes
     * the item selected last. After Select all it takes the folder's name, as 7-Zip does.
     */
    fun archiveName(files: List<File>): String {
        fun nameOf(f: File): String {
            val base = if (f.isDirectory) f.name else f.nameWithoutExtension
            return base.ifBlank { f.name }.trimStart('.').ifBlank { "Archive" }
        }
        files.singleOrNull()?.let { return nameOf(it) }
        if (!bulkSelected) {
            val last = selected.lastOrNull()
            val f = files.firstOrNull { it.absolutePath == last } ?: files.lastOrNull()
            return f?.let { nameOf(it) } ?: "Archive"
        }
        val parent = files.mapNotNull { it.parentFile }.distinct().singleOrNull()
        return if (parent == null || parent.absolutePath in rootPaths) "Archive" else parent.name
    }

    fun selectAll() {
        bulkSelected = true
        selected = selectableItems().map { it.path }.toSet()
    }

    fun invertSelection() {
        bulkSelected = true
        selected = selectableItems().map { it.path }.filter { it !in selected }.toSet()
    }

    fun clearSelection() {
        selected = emptySet()
    }

    /** Goes up on every sort change; lists are rebuilt from the top when it does. */
    var sortEpoch by mutableStateOf(0)
        private set

    /** True from a sort change until the new order has loaded and the list fades back in. */
    var sortBusy by mutableStateOf(false)
        private set

    private var sortJob: Job? = null

    /** Hides the list until the new order is fully loaded, then shows it again from the top. */
    private fun sortStarted() {
        sortEpoch += 1
        sortBusy = true
        sortJob?.cancel()
        sortJob = launchSafe {
            delay(150)
            var waited = 0
            while (loading && waited < 200) {
                delay(50)
                waited++
            }
            delay(300)
            sortBusy = false
        }
    }

    fun setSort(s: SortBy) {
        sortStarted()
        if (sortBy == s) {
            ascending = !ascending
        } else {
            sortBy = s
            ascending = true
        }
        prefs?.sortBy = sortBy
        prefs?.ascending = ascending
        refresh()
    }

    fun setSortOrder(s: SortBy, asc: Boolean) {
        sortStarted()
        sortBy = s
        ascending = asc
        prefs?.sortBy = s
        prefs?.ascending = asc
        refresh()
    }

    /** Key of the folder or category on screen; null on the home screen. */
    private fun sortKey(): String? {
        val d = currentDir
        val c = category
        return when {
            d != null -> "d:" + d.absolutePath
            c != null -> "c:" + c.name + "|" + (categoryDir?.absolutePath ?: "")
            else -> null
        }
    }

    /**
     * The sort of the folder or category on screen. Every folder keeps its own choice, nested ones too;
     * without one it follows the default from Settings. Null for a category with no choice (newest first).
     */
    val locationSortSpec: SortSpec?
        get() {
            val key = sortKey()
            val own = if (key != null) SharedState.locationSorts[key] else null
            if (own != null) return own
            return if (category != null) null else SortSpec(sortBy, ascending)
        }

    /** True when this folder has a sort of its own instead of the default. */
    val hasOwnSort: Boolean
        get() {
            val key = sortKey() ?: return false
            return SharedState.locationSorts.containsKey(key)
        }

    fun changeLocationSort(s: SortBy) {
        val key = sortKey() ?: return
        val cur = locationSortSpec ?: SortSpec(SortBy.DATE, false)
        // A new sort starts A to Z for names and types, biggest, newest and fullest first for the rest
        if (cur.sort == s) return
        storeLocationSort(key, SortSpec(s, s == SortBy.NAME || s == SortBy.TYPE))
    }

    /** Ascending or descending for the sort this folder already uses. */
    fun changeLocationOrder(asc: Boolean) {
        val key = sortKey() ?: return
        val cur = locationSortSpec ?: SortSpec(SortBy.DATE, false)
        if (cur.asc == asc) return
        storeLocationSort(key, SortSpec(cur.sort, asc))
    }

    private fun storeLocationSort(key: String, spec: SortSpec) {
        sortStarted()
        val m = LinkedHashMap(SharedState.locationSorts)
        m.remove(key)
        m[key] = spec
        // Keep the list from growing without end: the oldest choices go first
        while (m.size > 300) m.remove(m.keys.first())
        SharedState.locationSorts = m
        prefs?.locationSorts = sortSpecsToText(m)
        refresh()
    }

    fun clearLocationSort() {
        val key = sortKey() ?: return
        sortStarted()
        val m = LinkedHashMap(SharedState.locationSorts)
        m.remove(key)
        SharedState.locationSorts = m
        prefs?.locationSorts = sortSpecsToText(m)
        refresh()
    }

    fun toggleHidden() {
        showHidden = !showHidden
        prefs?.showHidden = showHidden
        refresh()
    }

    fun toggleView() {
        val c = category
        if (c != null) {
            changeCatViewMode(c, if (viewModeOf(c) == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
        } else {
            changeViewMode(if (viewMode == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST)
        }
    }

    fun changeCatViewMode(c: Category, mode: ViewMode) {
        catViewModes = catViewModes + (c to mode)
        prefs?.setCatGrid(c, mode == ViewMode.GRID)
    }

    /** Settings: one choice for every category at once. */
    fun changeAllCatViewMode(mode: ViewMode) {
        catViewModes = Category.entries.associateWith { mode }
        Category.entries.forEach { prefs?.setCatGrid(it, mode == ViewMode.GRID) }
    }

    fun changeViewMode(mode: ViewMode) {
        viewMode = mode
        prefs?.gridView = mode == ViewMode.GRID
    }

    // ---------- built-in viewers ----------

    /** Starts "open a file": uses the saved ALWAYS choice, or shows the Open with list. */
    fun openFileFlow(item: FileItem, pool: List<FileItem> = items, forceAsk: Boolean = false) {
        val ctx = appContext ?: return
        val raw = item.nameKey.substringAfterLast('.', "")
        val key = if (raw.isEmpty()) "(none)" else raw
        launchSafe {
            val maxEdit = settings.editorMaxKb * 1024L
            val targets = withContext(Dispatchers.IO) { OpenWith.targets(ctx, item, maxEdit) }
            if (!forceAsk) {
                val saved = SharedState.defaults[key]
                    ?: OpenWith.kindKey(item.kind)?.let { SharedState.defaults["*$it"] }
                val savedTarget = if (saved != null) targets.firstOrNull { it.id == saved } else null
                if (savedTarget != null) {
                    launchTarget(savedTarget, item, pool)
                    return@launchSafe
                }
                if (!settings.askOpenWith) {
                    targets.firstOrNull()?.let { launchTarget(it, item, pool) }
                    return@launchSafe
                }
            }
            openRequest = OpenRequest(item, pool, targets, key, SharedState.defaults[key])
        }
    }

    /** Several APKs picked at once: choose an installer once, then they open one after another. */
    fun openApkBatch(items: List<FileItem>) {
        val ctx = appContext ?: return
        val apks = items.filter { it.kind == FileKind.APK }
        if (apks.isEmpty()) return
        launchSafe {
            val maxEdit = settings.editorMaxKb * 1024L
            val targets = withContext(Dispatchers.IO) { OpenWith.targets(ctx, apks[0], maxEdit) }
                .filter { !it.builtin }
            if (targets.isEmpty()) {
                showMessage("No app found to open these APKs")
                return@launchSafe
            }
            openRequest = OpenRequest(apks[0], apks, targets, "apk", null, apks)
        }
    }

    fun chooseTarget(t: OpenTarget, always: Boolean) {
        val r = openRequest ?: return
        openRequest = null
        if (r.batch.isNotEmpty()) {
            appContext?.let { BulkQueue.startInstalls(it, r.batch.map { b -> b.file }, t) }
            clearSelection()
            return
        }
        if (always) {
            val map = SharedState.defaults + (r.key to t.id)
            SharedState.defaults = map
            prefs?.openDefaults = map
            val what = if (r.key == "(none)") "these files" else ".${r.key} files"
            showMessage("Always open $what with ${t.label}")
        }
        launchTarget(t, r.item, r.pool)
    }

    fun dismissOpenRequest() {
        openRequest = null
    }

    fun clearDefault(key: String) {
        val old = SharedState.defaults
        val map = old - key
        SharedState.defaults = map
        prefs?.openDefaults = map
        showMessage("Default cleared. You will be asked next time", "Undo") {
            SharedState.defaults = old
            prefs?.openDefaults = old
        }
    }

    fun clearAllDefaults() {
        val old = SharedState.defaults
        SharedState.defaults = emptyMap()
        prefs?.openDefaults = emptyMap()
        showMessage("All default apps cleared", "Undo") {
            SharedState.defaults = old
            prefs?.openDefaults = old
        }
    }

    private fun launchTarget(t: OpenTarget, item: FileItem, pool: List<FileItem>) {
        if (!t.builtin) {
            appContext?.let { OpenWith.launchExternal(it, item.file, t) }
            return
        }
        launchBuiltin(t.id.removePrefix("b:"), item, pool)
    }

    private fun launchBuiltin(id: String, item: FileItem, pool: List<FileItem>) {
        when (id) {
            "image" -> {
                val images = pool.filter { it.kind == FileKind.IMAGE }.map { it.file }
                val list = if (item.file in images) images else listOf(item.file)
                viewer = ViewerState(list, list.indexOf(item.file).coerceAtLeast(0))
            }
            "media" -> openMedia(item, pool)
            "pdf" -> pdfFile = item.file
            "text" -> openText(item)
            "axml" -> openAxml(item)
            "archive" -> openArchive(item.file)
            "hex" -> hexFile = item.file
            "web" -> webFile = item.file
            "sqlite" -> dbFile = item.file
            "doc" -> docFile = item.file
        }
    }

    /** Never opens binary or monster-line files in the editor: they go to a safe viewer instead. */
    private fun openText(item: FileItem) {
        val maxEdit = settings.editorMaxKb * 1024L
        launchSafe {
            val mode = withContext(Dispatchers.IO) {
                try {
                    when {
                        Sniffer.isAxml(item.file) -> 1
                        Sniffer.isBinary(item.file) -> 2
                        item.size > maxEdit || Sniffer.hasHugeLine(item.file, 20_000) -> 3
                        else -> 0
                    }
                } catch (e: Throwable) {
                    2
                }
            }
            when (mode) {
                1 -> openAxml(item)
                2 -> {
                    showMessage("This is a binary file, so it opened in the hex viewer")
                    hexFile = item.file
                }
                3 -> bigText = item.file
                else -> editing = item.file
            }
        }
    }

    private fun openAxml(item: FileItem) {
        launchSafe {
            val text = withContext(Dispatchers.IO) { Axml.decodeFile(item.file) }
            if (text != null) {
                axmlDoc = DecodedDoc(item.name, text)
            } else {
                showMessage("Can't decode this file, so it opened in the hex viewer")
                hexFile = item.file
            }
        }
    }

    fun closeAxml() {
        axmlDoc = null
    }

    // ---------- file associations ----------

    fun openAssociations() {
        if (!navReady()) return
        returnToSettings = page == Page.SETTINGS
        page = Page.ASSOCIATIONS
    }

    fun editAssociation(ext: String) {
        val ctx = appContext ?: return
        launchSafe {
            val targets = withContext(Dispatchers.IO) { OpenWith.targetsForExt(ctx, OpenWith.categoryRepExt(ext) ?: ext) }
            assocEditor = AssocEditor(ext, targets, SharedState.defaults[ext])
        }
    }

    fun setAssociation(ext: String, id: String) {
        val map = SharedState.defaults + (ext to id)
        SharedState.defaults = map
        prefs?.openDefaults = map
        assocEditor = null
        val what = if (ext.startsWith("*")) OpenWith.categoryLabel(ext).lowercase() else ".$ext files"
        showMessage("Always open $what with ${OpenWith.describe(id)}")
    }

    fun closeAssocEditor() {
        assocEditor = null
    }

    private fun openMedia(item: FileItem, pool: List<FileItem>) {
        val ctx = appContext ?: return
        val kind = if (item.kind == FileKind.OTHER) Sniffer.kind(item.file) ?: item.kind else item.kind
        val same = pool.filter { it.kind == kind }.map { it.file }
        val list = if (item.file in same) same else listOf(item.file)
        val idx = list.indexOf(item.file).coerceAtLeast(0)
        if (kind == FileKind.AUDIO) {
            MediaEngine.playAudio(ctx, list, idx)
            audioOpen = true
        } else {
            playing = ViewerState(list, idx)
        }
    }

    fun openAudioScreen() {
        if (!navReady()) return
        audioOpen = true
    }

    fun closeAudioScreen() {
        audioOpen = false
    }

    fun stopAudio() {
        audioOpen = false
        appContext?.let { MediaEngine.stopAudio(it) }
    }

    // ---------- whole-device search ----------

    fun openSearch(folder: File?) {
        gFolder = folder
        gScope = if (folder != null) 3 else 0
        gExcluded = emptySet()
        page = Page.SEARCH
        restartSearch(0L)
    }

    fun setSearchQuery(q: String) {
        gQuery = q
        restartSearch(300L)
    }

    fun setSearchScope(s: Int) {
        if (s != gScope) gExcluded = emptySet()
        gScope = s
        restartSearch(0L)
    }

    fun toggleSearchKind(kinds: Set<FileKind>) {
        gKinds = if (kinds.all { it in gKinds }) gKinds - kinds else gKinds + kinds
        restartSearch(0L)
    }

    fun setSearchExcluded(paths: Set<String>) {
        gExcluded = paths
        restartSearch(0L)
    }

    fun toggleSearchInArchives() {
        gInArchives = !gInArchives
        restartSearch(0L)
    }

    /** Opens the archive with its own search filled in, so the found entry is right there. */
    fun openSearchHit(hit: ArchiveHit) {
        openArchive(hit.archive)
        archiveQuery = hit.name
    }

    fun rememberSearch() {
        val q = gQuery.trim()
        if (q.length < 2) return
        val list = (listOf(q) + recentSearches.filter { !it.equals(q, ignoreCase = true) }).take(10)
        recentSearches = list
        prefs?.recentSearches = list
    }

    fun clearRecentSearches() {
        val old = recentSearches
        recentSearches = emptyList()
        prefs?.recentSearches = emptyList()
        if (old.isNotEmpty()) {
            showMessage("Recent searches cleared", "Undo") {
                recentSearches = old
                prefs?.recentSearches = old
            }
        }
    }

    private fun restartSearch(delayMs: Long) {
        gJob?.cancel()
        val ctx = appContext ?: return
        val q = gQuery
        val kinds = gKinds
        gArchiveHits = emptyList()
        if (q.isBlank() && kinds.isEmpty()) {
            gResults = emptyList()
            gRunning = false
            gScanned = 0L
            return
        }
        val all = storageRoots(ctx).map { it.dir }
        val roots: List<File> = when (gScope) {
            3 -> listOfNotNull(gFolder)
            1 -> all.take(1)
            2 -> all.drop(1)
            else -> all
        }
        val hidden = showHidden
        val excluded = gExcluded
        val inArchives = gInArchives
        gRunning = true
        gScanned = 0L
        gJob = launchSafe {
            if (delayMs > 0L) delay(delayMs)
            withContext(Dispatchers.IO) {
                GlobalSearch.run(
                    ctx, q, kinds, roots, hidden,
                    { list -> gResults = list },
                    { n -> gScanned = n },
                    { isActive },
                    excluded,
                    inArchives,
                    { list -> gArchiveHits = list }
                )
            }
            gRunning = false
        }
    }

    fun closeHex() {
        hexFile = null
    }

    fun closeBigText() {
        bigText = null
    }

    fun closeWeb() {
        webFile = null
    }

    fun closeDb() {
        dbFile = null
    }

    fun closeDoc() {
        docFile = null
    }

    fun closeViewer() {
        viewer = null
    }

    fun editImage(file: File) {
        editingImage = file
    }

    fun closeImageEditor() {
        editingImage = null
    }

    /** Called after the image editor saved. A new copy is added to the viewer; a replaced file is reloaded. */
    fun imageSaved(out: File, replaced: Boolean) {
        editingImage = null
        val v = viewer
        refresh()
        loadRecent()
        if (v != null) {
            val files = if (replaced || out in v.files) v.files else {
                val at = (v.index + 1).coerceAtMost(v.files.size)
                v.files.toMutableList().also { it.add(at, out) }
            }
            val idx = files.indexOf(out).coerceAtLeast(0)
            viewer = null
            launchSafe {
                delay(60)
                viewer = ViewerState(files, idx)
            }
        }
        showMessage(if (replaced) "Image replaced" else "Saved ${out.name}")
    }

    fun closePlayer() {
        playing = null
    }

    fun closePdf() {
        pdfFile = null
    }

    fun playerFallback(file: File) {
        playing = null
        appContext?.let { openFile(it, file) }
    }

    fun deleteFromViewer(file: File) {
        val v = viewer ?: return
        val remaining = v.files.filter { it != file }
        viewer = if (remaining.isEmpty()) null
        else ViewerState(remaining, v.index.coerceAtMost(remaining.size - 1))
        delete(listOf(file), permanent = false)
    }

    fun closeEditor() {
        editing = null
        refresh()
    }

    // ---------- favorites ----------

    /** Several folders at once: removes them all when every one is already a favorite, otherwise adds the rest. */
    fun toggleFavorites(dirs: List<File>) {
        val paths = dirs.filter { it.isDirectory }.map { it.absolutePath }.distinct()
        if (paths.isEmpty()) return
        val allIn = paths.all { it in favorites }
        favorites = if (allIn) favorites - paths.toSet() else favorites + paths.filter { it !in favorites }
        prefs?.favorites = favorites
        val n = paths.size
        showMessage(
            if (allIn) "Removed $n " + (if (n == 1) "folder" else "folders") + " from favorites"
            else "Added $n " + (if (n == 1) "folder" else "folders") + " to favorites"
        )
    }

    fun toggleFavorite(dir: File) {
        val p = dir.absolutePath
        val adding = p !in favorites
        favorites = if (adding) favorites + p else favorites - p
        prefs?.favorites = favorites
        showMessage(if (adding) "Added to favorites" else "Removed from favorites")
    }

    // ---------- clipboard & file tasks ----------

    fun copySelected(move: Boolean) {
        val files = selectedFiles()
        clipboard = PasteBuffer(files, move)
        selected = emptySet()
        showMessage(
            (if (move) "Cut " else "Copied ") + "${files.size} item(s). Open the destination and tap Paste"
        )
    }

    fun cancelClipboard() {
        clipboard = null
        showMessage("Cancelled")
    }

    /** Where Paste would put the files on this screen, or null when there is no place for them. */
    fun pasteTarget(): File? {
        currentDir?.let { return it }
        val c = category ?: return null
        return categoryDir ?: Categories.baseDir(c)
    }

    /** Null when the copied files fit this screen; otherwise the name of where they belong. */
    fun pasteMismatch(): String? {
        val cb = clipboard ?: return null
        val c = category ?: return null
        val wrong = cb.files.filter {
            it.isFile && Categories.categoryOf(it) != c &&
                !(c == Category.OTHERS && Categories.categoryOf(it) == null)
        }
        if (wrong.isEmpty()) return null
        return wrong.map { Categories.categoryOf(it)?.label ?: "a regular folder" }.distinct().joinToString(", ")
    }

    /** Tells Android's media index about new files so category lists show them straight away. */
    private fun scanFiles(files: List<File>) {
        val ctx = appContext ?: return
        val paths = ArrayList<String>()
        for (f in files) {
            if (f.isDirectory) {
                f.walkTopDown().filter { it.isFile }.take(5000).forEach { paths.add(it.absolutePath) }
            } else {
                paths.add(f.absolutePath)
            }
        }
        if (paths.isEmpty()) return
        try {
            val latch = java.util.concurrent.CountDownLatch(paths.size)
            android.media.MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ -> latch.countDown() }
            latch.await(4, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Throwable) {
            // the lists still refresh on their own later
        }
    }

    private fun runTask(
        label: String,
        progress: TaskProgress? = null,
        work: () -> String
    ) {
        launchSafe {
            val task = TaskCenter.add(appContext, label, progress)
            try {
                val poller = launch {
                    var tick = 0
                    while (isActive) {
                        task.refresh()
                        // Only the oldest task writes the shared notification
                        if (TaskCenter.hidden && tick % 5 == 0 && TaskCenter.tasks.firstOrNull() === task) {
                            appContext?.let { TaskCenter.notify(it) }
                        }
                        tick++
                        delay(100)
                    }
                }
                val (result, undo) = withContext(Dispatchers.IO) {
                    undoSlot.remove()
                    val r = runCatching { work() }
                    val u = undoSlot.get()
                    undoSlot.remove()
                    r to u
                }
                poller.cancel()
                val err = result.exceptionOrNull()
                val text = when {
                    err == null -> result.getOrDefault("")
                    err is CancellationException -> "Cancelled"
                    else -> "Error: ${err.message ?: err.javaClass.simpleName}"
                }
                TaskCenter.finish(appContext, task, text)
                if (err == null && undo != null) {
                    showMessage(text, "Undo") { undo() }
                } else {
                    showMessage(text)
                }
                refresh()
                if (page == Page.TRASH) loadTrash()
                if (page == Page.SEARCH) restartSearch(0L)
            } finally {
                TaskCenter.drop(appContext, task)
            }
        }
    }

    // ----- undo support for deletes -----

    private fun commitPending() {
        val p = pending ?: return
        pending = null
        pendingJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                p.commit()
            } catch (e: Throwable) {
                // ignore
            }
        }
    }

    private fun registerPending(p: PendingDelete) {
        commitPending()
        pending = p
        pendingJob = launchSafe {
            delay(15_000)
            if (pending === p) {
                pending = null
                withContext(Dispatchers.IO) {
                    try {
                        p.commit()
                    } catch (e: Throwable) {
                        // ignore
                    }
                }
            }
        }
    }

    private fun undoPending(p: PendingDelete) {
        if (pending !== p) {
            showMessage("Too late to undo")
            return
        }
        pending = null
        pendingJob?.cancel()
        runTask("Restoring…") {
            p.restore()
            "Restored"
        }
    }

    private fun restoreEntries(t: TrashManager, entries: List<TrashEntry>) {
        runTask("Restoring…") {
            entries.forEach { t.restore(it) }
            "Restored ${entries.size} item(s)"
        }
    }

    /** Runs on a background thread. Sets undoSlot when the delete can be undone. */
    private fun deleteWork(files: List<File>, permanent: Boolean, p: TaskProgress? = null): String {
        val t = trash
        val sm = staging
        if (p != null) {
            p.total = files.size.toLong()
            p.itemsTotal = files.size
            p.unit = "items"
        }
        fun live() = p == null || !p.cancelled
        fun step(f: File) {
            p?.current = f.name
            p?.add(1)
            p?.itemDone()
        }
        if (!permanent && settings.trashEnabled && t != null) {
            val entries = files.asSequence()
                .takeWhile { live() }
                .map { f ->
                    val r = t.trash(listOf(f))
                    step(f)
                    r
                }
                .toList().flatten()
            undoSlot.set { restoreEntries(t, entries) }
            return "Moved ${if (p != null) p.itemsDone else files.size} item(s) to trash"
        }
        val primary = Environment.getExternalStorageDirectory().absolutePath
        val stageable = if (sm != null) files.filter { it.absolutePath.startsWith(primary) } else emptyList()
        val direct = files.filter { it !in stageable }
        val entries = if (sm != null && stageable.isNotEmpty()) {
            stageable.asSequence()
                .takeWhile { live() }
                .map { f ->
                    val r = sm.trash(listOf(f))
                    step(f)
                    r
                }
                .toList().flatten()
        } else {
            emptyList()
        }
        direct.asSequence().takeWhile { live() }.forEach { f ->
            f.deleteRecursively()
            step(f)
        }
        val n = if (p != null) p.itemsDone else files.size
        if (sm != null && entries.isNotEmpty()) {
            val pending = PendingDelete(
                restore = { entries.forEach { sm.restore(it) } },
                commit = { entries.forEach { sm.purge(it) } }
            )
            registerPending(pending)
            undoSlot.set { undoPending(pending) }
            return "Deleted $n item(s)"
        }
        return "Deleted $n item(s) permanently"
    }

    /** Removes trash entries but keeps them aside for a few seconds so Undo works. */
    private fun stashTrash(entries: List<TrashEntry>): String {
        val dir = stagingDir
        if (dir == null) {
            entries.forEach { trash?.purge(it) }
            return "Deleted ${entries.size} item(s) from trash"
        }
        val moved = ArrayList<Pair<File, File>>()
        for (e in entries) {
            val target = File(dir, "p_" + e.folder.name)
            if (e.folder.renameTo(target)) moved.add(e.folder to target) else e.folder.deleteRecursively()
        }
        if (moved.isNotEmpty()) {
            val p = PendingDelete(
                restore = { moved.forEach { (orig, staged) -> staged.renameTo(orig) } },
                commit = { moved.forEach { it.second.deleteRecursively() } }
            )
            registerPending(p)
            undoSlot.set { undoPending(p) }
        }
        return "Deleted ${entries.size} item(s) from trash"
    }

    fun paste() {
        val cb = clipboard ?: return
        val dir = pasteTarget()
        if (dir == null) {
            showMessage("Open a folder or a category to paste here")
            return
        }
        val wrong = pasteMismatch()
        if (wrong != null) {
            showMessage("This is supposed to be in $wrong")
            return
        }
        if (settings.conflictMode == 1) {
            val clash = cb.files.count {
                File(dir, it.name).exists() && it.parentFile?.canonicalPath != dir.canonicalPath
            }
            if (clash > 0) {
                ask(
                    "Replace existing files?",
                    "$clash item(s) with the same name already exist in this folder and will be replaced.",
                    "Replace"
                ) { doPaste(cb, dir) }
                return
            }
        }
        doPaste(cb, dir)
    }

    private fun doPaste(cb: PasteBuffer, dir: File) {
        if (cb.move) clipboard = null
        val mode = settings.conflictMode
        val p = TaskProgress()
        runTask(if (cb.move) "Moving…" else "Copying…", progress = p) {
            p.total = cb.files.sumOf { FileOps.totalSize(it) }
            p.itemsTotal = cb.files.sumOf { FileOps.countFiles(it) }
            var done = 0
            var skipped = 0
            val created = ArrayList<File>()
            cb.files.forEach {
                val r = if (cb.move) FileOps.move(it, dir, p, mode) else FileOps.copy(it, dir, p, mode)
                if (r == null) {
                    skipped++
                } else {
                    done++
                    created.add(r)
                }
            }
            scanFiles(created)
            val verb = if (cb.move) "Moved" else "Copied"
            if (skipped > 0) "$verb $done item(s), skipped $skipped" else "$verb $done item(s)"
        }
    }

    fun delete(files: List<File>, permanent: Boolean) {
        selected = emptySet()
        val toTrash = !permanent && settings.trashEnabled
        val p = TaskProgress()
        runTask(if (toTrash) "Moving to trash…" else "Deleting…", progress = p) { deleteWork(files, permanent, p) }
    }

    fun rename(file: File, newName: String) {
        selected = emptySet()
        runTask("Renaming…") {
            FileOps.rename(file, newName)
            "Renamed to ${FileOps.cleanName(newName)}"
        }
    }

    fun fixExtensions(files: List<File>) {
        selected = emptySet()
        runTask("Renaming…") {
            var done = 0
            files.forEach { f ->
                val name = FileOps.fixedName(f) ?: return@forEach
                val parent = f.parentFile ?: return@forEach
                if (f.renameTo(FileOps.uniqueFile(parent, name))) done++
            }
            "Renamed $done items"
        }
    }

    /** [files] in the order they were tapped. After Select all or Invert that is the on-screen order. */
    fun inSelectionOrder(files: List<File>): List<File> {
        val order = selected.withIndex().associate { it.value to it.index }
        return files.sortedBy { order[it.absolutePath] ?: Int.MAX_VALUE }
    }

    /** Numbers follow the order of [files]. */
    fun batchRename(files: List<File>, base: String, newExt: String, start: Int) {
        selected = emptySet()
        runTask("Renaming…") {
            val b = FileOps.cleanName(base)
            if (b.isEmpty()) throw IllegalArgumentException("Invalid name")
            // Read extensions before the temp rename, while folders are still recognisable.
            val exts = files.map { f ->
                if (f.isDirectory) "" else newExt.ifBlank { FileOps.splitName(f).second }
            }
            val temps = ArrayList<File>()
            val done = ArrayList<File>()
            try {
                files.forEachIndexed { i, f ->
                    val tmp = File(f.parentFile, ".versa_tmp_${System.nanoTime()}_$i")
                    if (!f.renameTo(tmp)) throw IllegalStateException("Rename failed: ${f.name}")
                    temps.add(tmp)
                }
                val targets = batchTargets(files, b, exts, start) { it.exists() }
                temps.forEachIndexed { i, tmp ->
                    if (!tmp.renameTo(targets[i])) throw IllegalStateException("Rename failed: ${files[i].name}")
                    done.add(targets[i])
                }
            } catch (e: Exception) {
                // Put everything back, so nothing is left hidden under a temp name.
                done.indices.reversed().forEach { done[it].renameTo(temps[it]) }
                temps.indices.reversed().forEach { temps[it].renameTo(files[it]) }
                throw e
            }
            "Renamed ${files.size} items"
        }
    }

    fun newFolder(name: String) {
        val inCategory = currentDir == null
        val dir = currentDir ?: categoryTargetDir() ?: return
        runTask("Creating…") {
            val target = File(dir, FileOps.cleanName(name))
            if (target.exists()) throw IllegalArgumentException("Name already exists")
            if (!target.mkdirs()) throw IllegalStateException("Could not create folder")
            if (inCategory) "Folder created in ${dir.name}" else "Folder created"
        }
    }

    fun newFile(name: String) {
        val dir = currentDir ?: return
        runTask("Creating…") {
            val target = File(dir, FileOps.cleanName(name))
            if (target.exists()) throw IllegalArgumentException("Name already exists")
            if (!target.createNewFile()) throw IllegalStateException("Could not create file")
            "File created"
        }
    }

    fun compress(files: List<File>, name: String, format: ArchiveFormat) {
        val dir = currentDir ?: files.firstOrNull()?.parentFile ?: return
        selected = emptySet()
        val p = TaskProgress()
        runTask("Compressing ${FileOps.cleanName(name)}.${format.ext}", progress = p) {
            val out = FileOps.uniqueFile(dir, "${FileOps.cleanName(name)}.${format.ext}")
            try {
                Archiver.compress(files, out, format, p)
            } catch (e: Throwable) {
                out.delete()
                throw e
            }
            "Created ${out.name}"
        }
    }

    /**
     * intoFolder = true: extract into a new folder named after the archive.
     * intoFolder = false: extract straight into destDir (or the current folder); files that
     * already exist are kept and the new ones get a number.
     */
    fun extract(file: File, intoFolder: Boolean = true, destDir: File? = null) {
        val dir = destDir ?: currentDir ?: file.parentFile ?: return
        selected = emptySet()
        val p = TaskProgress()
        runTask("Extracting ${file.name}", progress = p) {
            if (intoFolder) {
                val dest = FileOps.uniqueFile(dir, file.nameWithoutExtension)
                try {
                    Archiver.extract(file, dest, p)
                } catch (e: Throwable) {
                    dest.deleteRecursively()
                    throw e
                }
                scanFiles(listOf(dest))
                "Extracted to ${dest.name}"
            } else {
                dir.mkdirs()
                Archiver.extract(file, dir, p, keepBoth = true)
                scanFiles(listOf(dir))
                "Extracted to ${dir.name}"
            }
        }
    }

    /** Hides the progress card; a notification keeps showing the progress. */
    fun hideTask() {
        val ctx = appContext ?: return
        TaskCenter.hide(ctx) { requestCancelTask() }
    }

    /** Brings the progress card back after it was hidden. */
    fun showTask() {
        TaskCenter.show(appContext)
    }

    // ---------- encryption ----------

    fun encryptFiles(files: List<File>, password: String, trashOriginals: Boolean) {
        selected = emptySet()
        val p = TaskProgress()
        runTask("Encrypting…", progress = p) {
            val list = files.filter { it.isFile }
            if (list.isEmpty()) throw IllegalArgumentException("Select files (compress folders first)")
            p.total = list.sumOf { it.length() }
            p.itemsTotal = list.size
            for (f in list) {
                val parent = f.parentFile ?: throw IllegalStateException("No parent folder")
                val out = FileOps.uniqueFile(parent, f.name + ".vfenc")
                try {
                    Crypto.encrypt(f, out, password, p)
                    p.itemDone()
                } catch (e: Throwable) {
                    out.delete()
                    throw e
                }
            }
            if (trashOriginals) {
                deleteWork(list, false)
                "Encrypted ${list.size} file(s). Originals moved to trash"
            } else {
                "Encrypted ${list.size} file(s). The originals are still there"
            }
        }
    }

    fun decryptFile(file: File, password: String) {
        val p = TaskProgress()
        runTask("Decrypting…", progress = p) {
            val parent = file.parentFile ?: throw IllegalStateException("No parent folder")
            val base = if (file.name.endsWith(".vfenc")) file.name.removeSuffix(".vfenc") else file.name + ".decrypted"
            val out = FileOps.uniqueFile(parent, base)
            try {
                p.itemsTotal = 1
                Crypto.decrypt(file, out, password, p)
                p.itemDone()
            } catch (e: Throwable) {
                out.delete()
                throw e
            }
            "Decrypted to ${out.name}"
        }
    }

    // ---------- archive browser ----------

    fun openArchive(file: File) {
        // An archive opened from inside another one keeps the same way back
        if (page != Page.ARCHIVE) archiveFromSearch = page == Page.SEARCH
        page = Page.ARCHIVE
        archiveFile = file
        archivePrefix = ""
        archiveQuery = null
        archiveSelected = emptySet()
        archiveItems = emptyList()
        archiveLoading = true
        archiveSession = null
        launchSafe {
            val s = ArchiveSession(file)
            val ok = withContext(Dispatchers.IO) {
                try {
                    s.load()
                    true
                } catch (e: Throwable) {
                    false
                }
            }
            if (ok) {
                archiveSession = s
                archiveItems = s.list("")
            } else {
                showMessage("Can't read this archive")
                closeArchive()
            }
            archiveLoading = false
        }
    }

    /** A new search or closing it drops the selection, so nothing hidden gets extracted. */
    fun setArchiveSearch(query: String?) {
        archiveQuery = query
        archiveSelected = emptySet()
    }

    fun archiveSearchResults(query: String): List<ArchiveEntryItem> =
        archiveSession?.search(query) ?: emptyList()

    /** Reads the archives inside the open one, so its search covers them too. */
    suspend fun indexArchive() {
        val s = archiveSession ?: return
        val ctx = appContext ?: return
        withContext(Dispatchers.IO) { s.indexNested(File(ctx.cacheDir, "archive_tmp")) }
    }

    fun archiveOpenDir(path: String) {
        archiveQuery = null
        archivePrefix = path
        archiveSelected = emptySet()
        archiveItems = archiveSession?.list(path) ?: emptyList()
    }

    /** Returns false when already at the archive root. */
    fun archiveUp(): Boolean {
        if (archivePrefix.isEmpty()) return false
        val parent = archivePrefix.trimEnd('/').substringBeforeLast('/', "")
        archiveOpenDir(if (parent.isEmpty()) "" else "$parent/")
        return true
    }

    fun toggleArchiveSelect(path: String) {
        archiveSelected = if (path in archiveSelected) archiveSelected - path else archiveSelected + path
    }

    fun clearArchiveSelection() {
        archiveSelected = emptySet()
    }

    /** Leaves the archive viewer for a folder (null is Home), even when it was opened from search. */
    fun leaveArchive(dir: File?) {
        archiveFromSearch = false
        closePage()
        open(dir)
    }

    fun closeArchive() {
        page = if (archiveFromSearch) Page.SEARCH else Page.FILES
        archiveFromSearch = false
        archiveFile = null
        archiveSession = null
        archiveItems = emptyList()
        archiveSelected = emptySet()
        archivePrefix = ""
        archiveQuery = null
        refresh()
    }

    fun extractArchive(selectedOnly: Boolean) {
        val file = archiveFile ?: return
        val s = archiveSession ?: return
        val sel = if (selectedOnly) archiveSelected else null
        // Search results come from any folder, so they keep their full paths
        val base = if (selectedOnly && archiveQuery == null) archivePrefix else ""
        archiveSelected = emptySet()
        val p = TaskProgress()
        val cache = appContext?.cacheDir
        runTask("Extracting…", progress = p) {
            // A zip opened from inside a zip sits in temporary storage, so its files go to Download
            val temporary = cache != null && file.absolutePath.startsWith(cache.absolutePath)
            val parent = (if (temporary) {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            } else file.parentFile) ?: throw IllegalStateException("No parent folder")
            val dest = FileOps.uniqueFile(parent, file.nameWithoutExtension)
            try {
                val nestedPicks = sel?.filter { it.contains("!/") }.orEmpty()
                val plain = sel?.minus(nestedPicks.toSet())
                if (plain == null || plain.isNotEmpty()) s.extract(plain, base, dest, p)
                for (pick in nestedPicks) {
                    val (holder, inner) = s.resolve(pick, File(cache, "archive_tmp"))
                    val up = inner.substringBeforeLast('/', "")
                    holder.extract(setOf(inner), if (up.isEmpty()) "" else "$up/", dest, p, keepBoth = true)
                }
            } catch (e: Throwable) {
                dest.deleteRecursively()
                throw e
            }
            "Extracted to ${dest.name}"
        }
    }

    fun openArchiveEntry(entry: ArchiveEntryItem) {
        val s = archiveSession ?: return
        val ctx = appContext ?: return
        launchSafe {
            busy = "Opening ${entry.name}\u2026"
            val tmp = File(ctx.cacheDir, "archive_tmp")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (holder, inner) = s.resolve(entry.path, tmp)
                    // A folder inside a nested archive is shown by opening that archive
                    if (entry.isDir) holder.archive else holder.extractToCache(tmp, inner)
                }
            }
            busy = null
            val f = result.getOrNull()
            if (f == null) {
                showMessage("Can't open this file")
            } else if (entry.isDir) {
                openArchive(f)
                archiveQuery = entry.name
            } else {
                val item = toItem(f)
                openFileFlow(item, listOf(item))
            }
        }
    }

    // ---------- tool pages ----------

    fun closePage() {
        if (page == Page.ARCHIVE) {
            closeArchive()
            return
        }
        // A page opened from Settings goes back to Settings first
        val back = if (returnToSettings && page != Page.SETTINGS) Page.SETTINGS else Page.FILES
        returnToSettings = false
        page = back
        analyzerJob?.cancel()
        dupJob?.cancel()
        cleanJob?.cancel()
        gJob?.cancel()
        gRunning = false
        analyzing = false
        dupScanning = false
        cleanScanning = false
        loadRecent()
    }

    fun openSettings() {
        if (!navReady()) return
        settingsScroll = androidx.compose.foundation.ScrollState(0)
        page = Page.SETTINGS
    }

    fun openTrash() {
        if (!navReady()) return
        returnToSettings = page == Page.SETTINGS
        page = Page.TRASH
        loadTrash()
    }

    fun loadTrash() {
        val t = trash ?: return
        launchSafe {
            val r = withContext(Dispatchers.IO) {
                val list = t.list()
                list to list.associate { it.folder.absolutePath to FileOps.totalSize(it.item) }
            }
            trashEntries = r.first
            trashCount = r.first.size
            trashSizes = r.second
            trashSize = r.second.values.sum()
        }
    }

    fun changeTrashSort(s: TrashSort) {
        if (trashSort == s) return
        trashSort = s
        // Newest and biggest first; names, types and locations A to Z
        trashSortAsc = s == TrashSort.NAME || s == TrashSort.TYPE || s == TrashSort.LOCATION
    }

    fun changeTrashOrder(asc: Boolean) {
        trashSortAsc = asc
    }

    fun restoreTrash(e: TrashEntry) {
        val t = trash ?: return
        runTask("Restoring…") {
            t.restore(e)
            "Restored ${e.item.name}"
        }
    }

    fun restoreAllTrash() {
        val t = trash ?: return
        val all = trashEntries
        runTask("Restoring…") {
            all.forEach { t.restore(it) }
            "Restored ${all.size} item(s)"
        }
    }

    fun purgeTrash(e: TrashEntry) {
        runTask("Deleting…") { stashTrash(listOf(e)) }
    }

    fun emptyTrash() {
        val t = trash ?: return
        runTask("Emptying trash…") { stashTrash(t.list()) }
    }

    /** The folder the analyzer scans; null means all internal storage. */
    var analysisRoot by mutableStateOf<File?>(null)

    fun openAnalyzer(root: File? = null) {
        if (!navReady()) return
        analysisRoot = root
        analysis = null
        page = Page.ANALYZER
        startAnalysis()
    }

    fun openBackup() {
        if (!navReady()) return
        returnToSettings = page == Page.SETTINGS
        page = Page.BACKUP
    }

    /** Reads everything a restore may have changed back from storage into the running app. */
    fun afterRestore() {
        val p = prefs ?: return
        settings = p.loadSettings()
        favorites = p.favorites
        SharedState.defaults = p.openDefaults
        SharedState.locationSorts = parseSortSpecs(p.locationSorts)
        SharedState.quickCfg = p.quickConfig
        sortBy = p.sortBy
        ascending = p.ascending
        showHidden = p.showHidden
        viewMode = if (p.gridView) ViewMode.GRID else ViewMode.LIST
        catViewModes = Category.entries.associateWith { if (p.catGrid(it)) ViewMode.GRID else ViewMode.LIST }
        refresh()
    }

    /**
     * An FTP download runs as a normal task: it shows progress, can be hidden to the notification and
     * cancelled, and goes on when the screen is left or turned off.
     */
    fun ftpDownload(remote: String, name: String, size: Long) {
        if (FtpSession.busy) return
        FtpSession.busy = true
        val client = FtpSession.client
        val p = TaskProgress()
        p.total = size
        p.current = name
        runTask("Downloading $name", progress = p) {
            try {
                val outDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "VersaFiles FTP"
                )
                outDir.mkdirs()
                val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                val target = FileOps.uniqueFile(outDir, safe)
                try {
                    client.download(remote, target) { got ->
                        p.done = got
                        p.check()
                    }
                } catch (e: CancellationException) {
                    client.close()
                    throw e
                }
                "Saved ${target.name} to Downloads/VersaFiles FTP"
            } finally {
                FtpSession.busy = false
                if (page != Page.FTP) client.close()
            }
        }
    }

    fun openFtp() {
        if (!navReady()) return
        page = Page.FTP
    }

    fun startAnalysis() {
        analyzerJob?.cancel()
        analyzing = true
        scannedCount = 0L
        analyzerJob = launchSafe {
            val result = withContext(Dispatchers.IO) {
                Analyzer.scan(
                    analysisRoot ?: Environment.getExternalStorageDirectory(),
                    { n -> scannedCount = n },
                    { isActive }
                )
            }
            analysis = result
            analyzing = false
        }
    }

    fun openDuplicates() {
        if (!navReady()) return
        page = Page.DUPLICATES
        startDuplicateScan()
    }

    fun startDuplicateScan() {
        dupJob?.cancel()
        dupScanning = true
        dupProgress = 0L
        dupSelected = emptySet()
        dupGroups = emptyList()
        dupJob = launchSafe {
            val result = withContext(Dispatchers.IO) {
                Duplicates.scan(
                    Environment.getExternalStorageDirectory(),
                    { n -> dupProgress = n },
                    { isActive }
                )
            }
            dupGroups = result
            dupScanning = false
        }
    }

    fun toggleDup(path: String) {
        dupSelected = if (path in dupSelected) dupSelected - path else dupSelected + path
    }

    fun autoSelectDuplicates() {
        dupSelected = dupGroups.flatMap { g -> g.files.drop(1).map { it.absolutePath } }.toSet()
    }

    fun deleteSelectedDuplicates() {
        val victims = dupSelected.map { File(it) }
        if (victims.isEmpty()) return
        dupSelected = emptySet()
        val p = TaskProgress()
        runTask("Deleting duplicates…", progress = p) {
            val msg = deleteWork(victims, false, p)
            val gone = victims.filter { !it.exists() }.map { it.absolutePath }.toSet()
            dupGroups = dupGroups
                .map { g -> g.copy(files = g.files.filter { it.absolutePath !in gone }) }
                .filter { it.files.size > 1 }
            msg
        }
    }

    // ---------- cleaner ----------

    fun openCache() {
        if (!navReady()) return
        page = Page.CACHE
    }

    fun openCleaner() {
        if (!navReady()) return
        page = Page.CLEANER
        startCleanScan()
    }

    fun startCleanScan() {
        cleanJob?.cancel()
        cleanScanning = true
        cleanProgress = 0L
        cleanSelected = emptySet()
        cleanGroups = emptyList()
        cleanJob = launchSafe {
            val result = withContext(Dispatchers.IO) {
                Cleaner.scan(
                    Environment.getExternalStorageDirectory(),
                    { n -> cleanProgress = n },
                    { isActive }
                )
            }
            cleanGroups = result
            cleanScanning = false
        }
    }

    fun toggleClean(path: String) {
        cleanSelected = if (path in cleanSelected) cleanSelected - path else cleanSelected + path
    }

    fun toggleCleanGroup(group: JunkGroup) {
        val paths = group.files.map { it.file.absolutePath }
        cleanSelected = if (paths.all { it in cleanSelected }) cleanSelected - paths.toSet()
        else cleanSelected + paths
    }

    fun cleanSelectedNow() {
        val victims = cleanSelected.map { File(it) }
        if (victims.isEmpty()) return
        cleanSelected = emptySet()
        val p = TaskProgress()
        runTask("Cleaning…", progress = p) {
            val msg = deleteWork(victims, false, p)
            val gone = victims.filter { !it.exists() }.map { it.absolutePath }.toSet()
            cleanGroups = cleanGroups
                .map { g -> g.copy(files = g.files.filter { it.file.absolutePath !in gone }) }
                .filter { it.files.isNotEmpty() }
            msg
        }
    }

    // ---------- Wi-Fi share ----------

    fun openShare(folder: File?) {
        if (!navReady()) return
        shareTarget = folder ?: Environment.getExternalStorageDirectory()
        page = Page.SHARE
    }

    // ---------- apps ----------

    fun openApps() {
        if (!navReady()) return
        page = Page.APPS
        if (apps.isEmpty()) loadApps()
    }

    fun loadApps() {
        val ctx = appContext ?: return
        appsLoading = true
        launchSafe {
            apps = withContext(Dispatchers.IO) {
                try {
                    AppsRepo.list(ctx)
                } catch (e: Throwable) {
                    emptyList()
                }
            }
            appsLoading = false
            if (appSort.needsStats) loadAppStats()
        }
    }

    fun changeAppSort(s: AppSort) {
        if (appSort != s) {
            appSort = s
            // Names read best A to Z, everything else biggest or newest first
            appSortAsc = s == AppSort.NAME
        }
        if (s.needsStats && appStats.isEmpty()) loadAppStats()
    }

    fun changeAppOrder(asc: Boolean) {
        appSortAsc = asc
    }

    fun loadAppStats() {
        val ctx = appContext ?: return
        if (appStatsLoading || !AppsRepo.hasUsageAccess(ctx)) return
        val pkgs = apps.map { it.pkg }
        if (pkgs.isEmpty()) return
        appStatsLoading = true
        launchSafe {
            appStats = withContext(Dispatchers.IO) { AppsRepo.stats(ctx, pkgs) }
            appStatsLoading = false
        }
    }

    var appSelected by mutableStateOf<Set<String>>(emptySet())

    fun toggleAppSelected(pkg: String) {
        appSelected = if (pkg in appSelected) appSelected - pkg else appSelected + pkg
    }

    fun selectApps(pkgs: Collection<String>) {
        appSelected = pkgs.toSet()
    }

    fun clearAppSelection() {
        appSelected = emptySet()
    }

    /** Extracts several apps in one task. Apps with split APKs get their own folder. */
    fun backupApps(list: List<AppInfo>) {
        if (list.size == 1) {
            backupApp(list[0])
            return
        }
        val p = TaskProgress()
        runTask("Extracting ${list.size} APKs…", progress = p) {
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "VersaFiles Apps"
            )
            outDir.mkdirs()
            val all = list.flatMap { a -> listOf(File(a.apkPath)) + a.splits.map { File(it) } }
            p.total = all.sumOf { it.length() }
            p.itemsTotal = all.size
            for (app in list) {
                val safe = (app.label + "_" + app.version).replace(Regex("[^A-Za-z0-9._-]"), "_")
                val sources = listOf(File(app.apkPath)) + app.splits.map { File(it) }
                if (sources.size == 1) {
                    FileOps.copyFileTo(sources[0], FileOps.uniqueFile(outDir, "$safe.apk"), p)
                } else {
                    val dir = FileOps.uniqueFile(outDir, safe)
                    dir.mkdirs()
                    sources.forEach { FileOps.copyFileTo(it, File(dir, it.name), p) }
                }
            }
            "Saved ${list.size} apps to Downloads/VersaFiles Apps"
        }
    }

    fun uninstallApps(list: List<AppInfo>) {
        val ctx = appContext ?: return
        val pkgs = list.filter { !it.system }.map { it.pkg }
        if (pkgs.isEmpty()) {
            showMessage("System apps can't be uninstalled here")
            return
        }
        BulkQueue.startRemovals(ctx, pkgs)
    }

    fun toggleSystemApps() {
        showSystemApps = !showSystemApps
    }

    fun updateAppQuery(q: String) {
        appQuery = q
    }

    fun backupApp(app: AppInfo) {
        val p = TaskProgress()
        runTask("Extracting APK…", progress = p) {
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "VersaFiles Apps"
            )
            outDir.mkdirs()
            val safe = (app.label + "_" + app.version).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val sources = listOf(File(app.apkPath)) + app.splits.map { File(it) }
            p.total = sources.sumOf { it.length() }
            p.itemsTotal = sources.size
            if (sources.size == 1) {
                val target = FileOps.uniqueFile(outDir, "$safe.apk")
                FileOps.copyFileTo(sources[0], target, p)
                "Saved ${target.name} to Downloads/VersaFiles Apps"
            } else {
                val dir = FileOps.uniqueFile(outDir, safe)
                dir.mkdirs()
                sources.forEach { FileOps.copyFileTo(it, File(dir, it.name), p) }
                "Saved ${sources.size} APK files to Downloads/VersaFiles Apps/${dir.name}"
            }
        }
    }
}
