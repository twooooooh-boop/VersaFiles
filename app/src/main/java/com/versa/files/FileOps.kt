package com.versa.files

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.webkit.MimeTypeMap

import androidx.core.content.FileProvider
import java.io.File

data class StorageRoot(val name: String, val dir: File)

fun storageRoots(context: Context): List<StorageRoot> {
    val list = ArrayList<StorageRoot>()
    val primary = Environment.getExternalStorageDirectory()
    list.add(StorageRoot("Internal storage", primary))
    context.getExternalFilesDirs(null).filterNotNull().forEach {
        val root = File(it.absolutePath.substringBefore("/Android/data"))
        if (root.absolutePath != primary.absolutePath && root.exists()) {
            list.add(StorageRoot("SD card / USB (${root.name})", root))
        }
    }
    return list
}

/** Whole-folder sizes for "sort by size". Results are kept for a minute so going back is instant. */
object FolderSizes {
    private class Entry(val size: Long, val at: Long)

    private val cache = HashMap<String, Entry>()

    fun of(dir: File, active: () -> Boolean): Long {
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val hit = cache[dir.absolutePath]
            if (hit != null && now - hit.at < 60_000L) return hit.size
        }
        var total = 0L
        val pending = ArrayList<File>()
        pending.add(dir)
        while (pending.isNotEmpty()) {
            if (!active()) return total
            val d = pending.removeAt(pending.lastIndex)
            val children = d.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) {
                    if (!java.nio.file.Files.isSymbolicLink(c.toPath())) pending.add(c)
                } else {
                    total += c.length()
                }
            }
        }
        synchronized(cache) {
            if (cache.size > 2000) cache.clear()
            cache[dir.absolutePath] = Entry(total, now)
        }
        return total
    }
}

object FileOps {

    fun cleanName(name: String): String = name.replace('/', '_').trim()

    fun list(
        dir: File,
        showHidden: Boolean,
        sort: SortBy,
        ascending: Boolean,
        foldersFirst: Boolean = true
    ): List<FileItem> {
        val children = dir.listFiles() ?: return emptyList()
        val items = ArrayList<FileItem>(children.size)
        for (c in children) {
            if (!showHidden && c.name.startsWith(".")) continue
            items.add(toItem(c))
        }
        val base = Comparator<FileItem> { a, b -> naturalCompare(a.nameKey, b.nameKey) }
        val cmp: Comparator<FileItem> = when (sort) {
            SortBy.NAME -> base
            SortBy.SIZE -> compareBy<FileItem> { it.sortSize }.then(base)
            SortBy.COUNT -> compareBy<FileItem> { it.sortCount }.then(base)
            SortBy.DATE -> compareBy<FileItem> { it.modified }.then(base)
            SortBy.TYPE -> compareBy<FileItem> { it.nameKey.substringAfterLast('.', "") }.then(base)
        }
        val ordered = if (ascending) cmp else cmp.reversed()
        return if (foldersFirst) {
            items.sortedWith(compareByDescending<FileItem> { it.isDir }.then(ordered))
        } else {
            items.sortedWith(ordered)
        }
    }

    /** Sorts an already loaded list, for screens that do not list a folder (the categories). */
    fun sortItems(
        items: List<FileItem>,
        sort: SortBy,
        ascending: Boolean,
        foldersFirst: Boolean = true
    ): List<FileItem> {
        val base = Comparator<FileItem> { a, b -> naturalCompare(a.nameKey, b.nameKey) }
        val cmp: Comparator<FileItem> = when (sort) {
            SortBy.NAME -> base
            SortBy.SIZE -> compareBy<FileItem> { it.sortSize }.then(base)
            SortBy.COUNT -> compareBy<FileItem> { it.sortCount }.then(base)
            SortBy.DATE -> compareBy<FileItem> { it.modified }.then(base)
            SortBy.TYPE -> compareBy<FileItem> { it.nameKey.substringAfterLast('.', "") }.then(base)
        }
        val ordered = if (ascending) cmp else cmp.reversed()
        return if (foldersFirst) {
            items.sortedWith(compareByDescending<FileItem> { it.isDir }.then(ordered))
        } else {
            items.sortedWith(ordered)
        }
    }

    fun search(
        root: File,
        query: String,
        showHidden: Boolean,
        kinds: Set<FileKind>,
        limit: Int = 500,
        active: () -> Boolean = { true }
    ): List<FileItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty() && kinds.isEmpty()) return emptyList()
        val out = ArrayList<FileItem>()
        root.walkTopDown()
            .maxDepth(12)
            .onEnter { f -> f == root || showHidden || !f.name.startsWith(".") }
            .forEach { f ->
                if (!active()) return out
                if (f == root) return@forEach
                if (!showHidden && f.name.startsWith(".")) return@forEach
                val name = f.name.lowercase()
                if (q.isNotEmpty() && !name.contains(q)) return@forEach
                if (kinds.isNotEmpty()) {
                    val k = if (f.isDirectory) FileKind.FOLDER
                    else kindOfExt(name.substringAfterLast('.', ""))
                    if (k !in kinds) return@forEach
                }
                out.add(toItem(f))
                if (out.size >= limit) return out
            }
        return out
    }

    fun uniqueFile(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val hasExt = dot > 0
        val base = if (hasExt) name.substring(0, dot) else name
        val ext = if (hasExt) name.substring(dot) else ""
        var i = 1
        while (target.exists()) {
            target = File(dir, "$base ($i)$ext")
            i++
        }
        return target
    }

    private fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath + File.separator
        val p = parent.canonicalPath + File.separator
        return c.startsWith(p)
    }

    /** mode: 0 = keep both, 1 = replace, 2 = skip (returns null) */
    private fun resolveTarget(src: File, destDir: File, mode: Int): File? {
        val t = File(destDir, src.name)
        if (!t.exists()) return t
        if (t.canonicalPath == src.canonicalPath) return uniqueFile(destDir, src.name)
        return when (mode) {
            1 -> {
                t.deleteRecursively()
                t
            }
            2 -> null
            else -> uniqueFile(destDir, src.name)
        }
    }

    fun copyFileTo(src: File, target: File, p: TaskProgress?) {
        p?.current = src.name
        try {
            src.inputStream().use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        p?.check()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        p?.add(n.toLong())
                    }
                }
            }
            target.setLastModified(src.lastModified())
            p?.itemDone()
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    fun copy(src: File, destDir: File, p: TaskProgress? = null, mode: Int = 0): File? {
        if (src.isDirectory && isInside(destDir, src)) {
            throw IllegalArgumentException("Cannot copy a folder into itself")
        }
        val target = resolveTarget(src, destDir, mode)
        if (target == null) {
            p?.add(totalSize(src))
            p?.items(countFiles(src))
            return null
        }
        if (src.isDirectory) {
            target.mkdirs()
            try {
                src.listFiles()?.forEach { copy(it, target, p, 0) }
            } catch (e: Throwable) {
                target.deleteRecursively()
                throw e
            }
        } else {
            copyFileTo(src, target, p)
        }
        return target
    }

    fun move(src: File, destDir: File, p: TaskProgress? = null, mode: Int = 0): File? {
        if (src.parentFile?.canonicalPath == destDir.canonicalPath) {
            p?.add(totalSize(src))
            p?.items(countFiles(src))
            return src
        }
        if (src.isDirectory && isInside(destDir, src)) {
            throw IllegalArgumentException("Cannot move a folder into itself")
        }
        val target = resolveTarget(src, destDir, mode)
        if (target == null) {
            p?.add(totalSize(src))
            p?.items(countFiles(src))
            return null
        }
        val bytes = if (p != null) totalSize(src) else 0L
        val files = if (p != null) countFiles(src) else 0
        if (src.renameTo(target)) {
            p?.add(bytes)
            p?.items(files)
            return target
        }
        val copied = copy(src, destDir, p, 0)
        src.deleteRecursively()
        return copied
    }

    private val strayNumber = Regex("""^(.+)\.([A-Za-z0-9]{1,8}) ?\((\d+)\)$""")

    /** "a.zip (2)" -> "a (2).zip". Null when the name is fine. */
    fun fixedName(file: File): String? {
        // The name is tested first: asking the disk about every file made big folders stutter
        val m = strayNumber.matchEntire(file.name) ?: return null
        if (file.isDirectory) return null
        val (base, ext, num) = m.destructured
        // Only real file types, so a name like "notes.draft (1)" is left alone.
        val e = ext.lowercase()
        if (ext.none { it.isLetter() } ||
            (e !in setOf("love", "vfenc", "kt", "kts", "lua", "json", "7z", "rar", "gz", "xz") &&
                !MimeTypeMap.getSingleton().hasExtension(e))
        ) return null
        return "$base ($num).$ext"
    }

    /** Splits into name and extension (no dot). Folders and dot-files have no extension. */
    fun splitName(file: File): Pair<String, String> {
        if (file.isDirectory) return file.name to ""
        val n = fixedName(file) ?: file.name
        val lower = n.lowercase()
        val tar = listOf(".tar.gz", ".tar.bz2", ".tar.xz")
            .firstOrNull { lower.endsWith(it) && n.length > it.length }
        val dot = if (tar != null) n.length - tar.length else n.lastIndexOf('.')
        return if (dot > 0) n.substring(0, dot) to n.substring(dot + 1) else n to ""
    }

    fun joinName(name: String, ext: String): String {
        val e = ext.trim().trimStart('.')
        return if (e.isEmpty()) name.trim() else "${name.trim()}.$e"
    }

    fun rename(file: File, newName: String) {
        val name = cleanName(newName)
        if (name.isEmpty() || name == "." || name == "..") throw IllegalArgumentException("Invalid name")
        if (name == file.name) return
        val target = File(file.parentFile, name)
        // Phone storage ignores case, so "a.PNG" -> "a.png" has to go through a temp name.
        if (name.equals(file.name, ignoreCase = true)) {
            val tmp = File(file.parentFile, ".versa_tmp_${System.nanoTime()}")
            if (!file.renameTo(tmp)) throw IllegalStateException("Rename failed")
            if (!tmp.renameTo(target)) {
                tmp.renameTo(file)
                throw IllegalStateException("Rename failed")
            }
            return
        }
        if (target.exists()) throw IllegalArgumentException("Name already exists")
        if (!file.renameTo(target)) throw IllegalStateException("Rename failed")
    }

    fun countFiles(f: File): Int =
        if (f.isDirectory) f.walkTopDown().count { it.isFile } else 1

    fun totalSize(f: File): Long =
        if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()
}

fun mimeOf(file: File): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"

fun openFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeOf(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, "Open with")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    } catch (e: Exception) {
        AppToast.show(context, "No app can open this file")
    }
}

fun shareFiles(context: Context, files: List<File>) {
    val list = files.filter { it.isFile }
    if (list.isEmpty()) {
        AppToast.show(context, "Folders can't be shared. Compress them first.")
        return
    }
    try {
        val uris = ArrayList(list.map {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
        })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_STREAM, uris[0])
                .setType(mimeOf(list[0]))
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .setType("*/*")
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, "Share")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(chooser)
    } catch (e: Exception) {
        AppToast.show(context, "Could not share: ${e.message}")
    }
}

/** The new path of each file in a batch rename. A number whose name is [taken] is skipped. */
fun batchTargets(
    files: List<File>,
    base: String,
    exts: List<String>,
    start: Int,
    taken: (File) -> Boolean
): List<File> {
    var num = start
    return files.mapIndexed { i, f ->
        var target: File
        do {
            target = File(f.parentFile, FileOps.cleanName(FileOps.joinName("$base ($num)", exts[i])))
            num++
        } while (taken(target))
        target
    }
}
