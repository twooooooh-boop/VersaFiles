package com.versa.files

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import java.io.File

/**
 * Whole-device file search.
 * Phase 1 asks MediaStore (instant, knows every indexed file on internal storage and SD cards).
 * Phase 2 walks the folders to find everything MediaStore doesn't know (folders, unindexed files)
 * and streams results as they are found.
 */
/** A file or folder found inside an archive. */
data class ArchiveHit(val archive: File, val path: String, val name: String, val isDir: Boolean, val size: Long)

object GlobalSearch {
    private const val MAX_RESULTS = 3000
    private const val MAX_ARCHIVE_HITS = 500

    private fun isExcluded(path: String, excluded: Set<String>): Boolean =
        excluded.any { path == it || path.startsWith("$it/") }

    private fun isAppData(f: File): Boolean {
        val parent = f.parentFile ?: return false
        return parent.name == "Android" && (f.name == "data" || f.name == "obb")
    }

    private fun hasHiddenPart(path: String): Boolean =
        path.split('/').any { it.length > 1 && it.startsWith(".") }

    private fun inRoots(path: String, roots: List<String>): Boolean =
        roots.any { path == it || path.startsWith("$it/") }

    private fun kindFor(f: File, nameLower: String): FileKind =
        if (f.isDirectory) FileKind.FOLDER else kindOfExt(nameLower.substringAfterLast('.', ""))

    private fun rank(item: FileItem, q: String): Int = when {
        q.isEmpty() -> 3
        item.nameKey == q -> 0
        item.nameKey.startsWith(q) -> 1
        else -> 2
    }

    private fun sortResults(list: List<FileItem>, q: String): List<FileItem> =
        list.sortedWith(
            compareBy<FileItem> { rank(it, q) }.thenByDescending { it.modified }
        )

    private fun escapeLike(s: String): String =
        s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    @Suppress("DEPRECATION")
    private fun mediaStorePaths(context: Context, q: String, limit: Int): List<String> {
        val out = ArrayList<String>()
        val volumes: List<String> = try {
            if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(context).toList()
            else listOf("external")
        } catch (e: Throwable) {
            listOf("external")
        }
        val data = MediaStore.Files.FileColumns.DATA
        for (v in volumes) {
            try {
                val uri = MediaStore.Files.getContentUri(v)
                val cursor = context.contentResolver.query(
                    uri,
                    arrayOf(data),
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'",
                    arrayOf("%" + escapeLike(q) + "%"),
                    "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                ) ?: continue
                cursor.use {
                    val idx = it.getColumnIndexOrThrow(data)
                    while (it.moveToNext() && out.size < limit) {
                        it.getString(idx)?.let { p -> out.add(p) }
                    }
                }
            } catch (e: Throwable) {
                // this volume can't be queried, the folder walk will still find its files
            }
        }
        return out
    }

    fun run(
        context: Context,
        query: String,
        kinds: Set<FileKind>,
        roots: List<File>,
        showHidden: Boolean,
        onResults: (List<FileItem>) -> Unit,
        onProgress: (Long) -> Unit,
        active: () -> Boolean,
        excluded: Set<String> = emptySet(),
        inArchives: Boolean = false,
        onArchiveHits: (List<ArchiveHit>) -> Unit = {}
    ) {
        val q = query.trim().lowercase()
        if (q.isEmpty() && kinds.isEmpty()) return
        val rootPaths = roots.map { it.absolutePath }
        val seen = HashSet<String>()
        val results = ArrayList<FileItem>()
        // Only a typed name is looked up inside archives; a type alone would list nearly every entry
        val lookInside = inArchives && q.isNotEmpty()
        val archives = LinkedHashSet<File>()

        fun accept(f: File): Boolean {
            if (results.size >= MAX_RESULTS) return false
            val path = f.absolutePath
            if (!seen.add(path)) return true
            val nameLower = f.name.lowercase()
            if (q.isNotEmpty() && !nameLower.contains(q)) return true
            if (kinds.isNotEmpty() && kindFor(f, nameLower) !in kinds) return true
            results.add(toItem(f))
            return true
        }

        // phase 1: MediaStore
        if (q.isNotEmpty()) {
            for (p in mediaStorePaths(context, q, MAX_RESULTS * 2)) {
                if (!active()) return
                if (!inRoots(p, rootPaths)) continue
                if (!showHidden && hasHiddenPart(p)) continue
                if (isExcluded(p, excluded)) continue
                if (p.contains("/Android/data/") || p.contains("/Android/obb/")) continue
                val f = File(p)
                if (!f.exists()) continue
                if (!accept(f)) break
            }
            onResults(sortResults(results, q))
        }

        // phase 2: walk the folders and stream what we find
        var scanned = 0L
        var lastPublish = SystemClock.elapsedRealtime()
        var publishedCount = results.size
        for (root in roots) {
            if (!active()) return
            val walk = root.walkTopDown().maxDepth(25).onEnter { d ->
                if (d == root) true
                else if (!showHidden && d.name.startsWith(".")) false
                else !isAppData(d) && d.absolutePath !in excluded
            }
            for (f in walk) {
                if (!active()) return
                scanned++
                if (scanned % 400L == 0L) {
                    onProgress(scanned)
                    val now = SystemClock.elapsedRealtime()
                    if (results.size != publishedCount && now - lastPublish > 250L) {
                        onResults(sortResults(results, q))
                        publishedCount = results.size
                        lastPublish = now
                    }
                }
                if (f == root) continue
                if (!showHidden && f.name.startsWith(".")) continue
                if (f.absolutePath in excluded) continue
                if (lookInside && kindOfExt(f.extension.lowercase()) == FileKind.ARCHIVE && f.isFile) archives.add(f)
                if (!accept(f)) break
            }
        }
        onProgress(scanned)
        onResults(sortResults(results, q))

        // phase 3: names inside the archives found on the way (slow, so it comes last)
        val hits = ArrayList<ArchiveHit>()
        for (archive in archives) {
            if (!active() || hits.size >= MAX_ARCHIVE_HITS) break
            val found = try {
                ArchiveSession(archive).apply {
                    load()
                    indexNested(File(context.cacheDir, "archive_tmp"))
                }.search(q)
            } catch (e: Throwable) {
                emptyList() // password protected or damaged
            }
            var added = false
            for (e in found) {
                if (hits.size >= MAX_ARCHIVE_HITS) break
                val kind = if (e.isDir) FileKind.FOLDER else kindOfExt(e.name.substringAfterLast('.', "").lowercase())
                if (kinds.isNotEmpty() && kind !in kinds) continue
                hits.add(ArchiveHit(archive, e.path, e.name, e.isDir, e.size))
                added = true
            }
            if (added && active()) onArchiveHits(hits.toList())
        }
    }
}
