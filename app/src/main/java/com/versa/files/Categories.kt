package com.versa.files

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.File

enum class Category(val label: String, val byFolder: Boolean = false) {
    IMAGES("Images", true),
    VIDEOS("Videos", true),
    AUDIO("Audio", true),
    DOCUMENTS("Documents", true),
    APKS("APKs"),
    ARCHIVES("Archives"),
    OTHERS("Others")
}

object Categories {
    private val docExts = listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub", "odt", "rtf")
    private val archiveExts = listOf("zip", "7z", "love", "rar", "tar", "gz", "jar")

    private fun likeAny(column: String, exts: List<String>): Pair<String, Array<String>> =
        exts.joinToString(" OR ", "(", ")") { "$column LIKE ?" } to
            exts.map { "%.$it" }.toTypedArray()

    private fun isHiddenPath(path: String): Boolean =
        path.split('/').any { part -> part.length > 1 && part.startsWith(".") }

    @Suppress("DEPRECATION")
    private fun selectionFor(c: Category): Pair<String, Array<String>> {
        val data = MediaStore.Files.FileColumns.DATA
        val mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE
        return when (c) {
            Category.IMAGES -> "$mediaType=?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString())
            Category.VIDEOS -> "$mediaType=?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
            Category.AUDIO -> "$mediaType=?" to arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString())
            Category.DOCUMENTS -> likeAny(data, docExts)
            Category.APKS -> likeAny(data, listOf("apk"))
            Category.ARCHIVES -> likeAny(data, archiveExts)
            Category.OTHERS -> {
                // Everything that is not a picture, video or sound and fits no other category,
                // leaving out the Android/ folder where apps keep their own data
                val known = docExts + listOf("apk") + archiveExts
                val notKnown = known.joinToString(" AND ") { "$data NOT LIKE ?" }
                "$mediaType NOT IN (?,?,?) AND $data NOT LIKE ? AND $notKnown" to
                    (
                        arrayOf(
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(),
                            "%/Android/%"
                        ) + known.map { "%.$it" }
                        )
            }
        }
    }

    private fun badgeKind(c: Category): FileKind? = when (c) {
        Category.IMAGES -> FileKind.IMAGE
        Category.VIDEOS -> FileKind.VIDEO
        Category.AUDIO -> FileKind.AUDIO
        Category.DOCUMENTS -> FileKind.TEXT
        else -> null
    }

    /** Which category a file belongs to, or null when it fits none. */
    fun categoryOf(f: File): Category? {
        val ext = f.extension.lowercase()
        val kind = kindOfExt(ext)
        return when {
            kind == FileKind.IMAGE -> Category.IMAGES
            kind == FileKind.VIDEO -> Category.VIDEOS
            kind == FileKind.AUDIO -> Category.AUDIO
            ext == "apk" -> Category.APKS
            ext in docExts -> Category.DOCUMENTS
            ext in archiveExts -> Category.ARCHIVES
            else -> null
        }
    }

    /** Total size and number of files in a category. */
    @Suppress("DEPRECATION")
    fun stats(
        context: Context,
        c: Category,
        showHidden: Boolean,
        cancelled: () -> Boolean = { false },
        onProgress: (Long, Int) -> Unit = { _, _ -> }
    ): Pair<Long, Int> {
        val uri = MediaStore.Files.getContentUri("external")
        val data = MediaStore.Files.FileColumns.DATA
        val sizeCol = MediaStore.Files.FileColumns.SIZE
        val (selection, args) = selectionFor(c)
        var total = 0L
        var count = 0
        val cursor = context.contentResolver.query(uri, arrayOf(data, sizeCol), selection, args, null)
            ?: return 0L to 0
        cursor.use {
            val di = it.getColumnIndexOrThrow(data)
            val si = it.getColumnIndexOrThrow(sizeCol)
            var rows = 0
            while (it.moveToNext()) {
                if (cancelled()) break
                val path = it.getString(di) ?: continue
                if (!showHidden && isHiddenPath(path)) continue
                if (!File(path).isFile) continue
                total += it.getLong(si)
                count++
                rows++
                if (rows % 100 == 0) onProgress(total, count)
            }
        }
        return total to count
    }

    @Suppress("DEPRECATION")
    fun query(
        context: Context,
        c: Category,
        showHidden: Boolean,
        limit: Int = 3000,
        under: String? = null
    ): List<FileItem> {
        val uri = MediaStore.Files.getContentUri("external")
        val data = MediaStore.Files.FileColumns.DATA
        val (selection, args) = selectionFor(c)
        val out = ArrayList<FileItem>()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(data, MediaStore.Files.FileColumns.SIZE),
            selection,
            args,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        ) ?: return out
        // Pictures, videos and sounds are never folders, so that question can be skipped for them
        val media = c == Category.IMAGES || c == Category.VIDEOS || c == Category.AUDIO
        cursor.use {
            val idx = it.getColumnIndexOrThrow(data)
            val sizeIdx = it.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            while (it.moveToNext() && out.size < limit) {
                val path = it.getString(idx) ?: continue
                if (under != null && !path.startsWith(under)) continue
                if (!showHidden && isHiddenPath(path)) continue
                val f = File(path)
                // One look at the disk per file: 0 means it is gone. Size comes from Android's index.
                val modified = f.lastModified()
                if (modified == 0L || (!media && !f.isFile)) continue
                var size = it.getLong(sizeIdx)
                if (size <= 0L) size = f.length()
                val name = path.substringAfterLast('/')
                out.add(
                    FileItem(
                        file = f,
                        name = name,
                        nameKey = name.lowercase(),
                        path = path,
                        isDir = false,
                        size = size,
                        modified = modified,
                        kind = kindOfExt(name.substringAfterLast('.', "").lowercase())
                    )
                )
            }
        }
        return out
    }

    /** Standard folder where "New folder" creates things from a category's folder list. */
    @Suppress("DEPRECATION")
    fun baseDir(c: Category): File? = when (c) {
        Category.IMAGES -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        Category.VIDEOS -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
        Category.AUDIO -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        Category.DOCUMENTS -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        Category.APKS, Category.ARCHIVES, Category.OTHERS -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    }

    /** Empty folders only show for a week, so old leftovers made by other apps do not clutter the lists. */
    private fun isFreshEmptyFolder(d: File): Boolean =
        d.list().isNullOrEmpty() && System.currentTimeMillis() - d.lastModified() < 7L * 24 * 3600 * 1000

    /** One entry per folder that holds files of this category, newest first, with a count and cover. */
    fun folders(context: Context, c: Category, showHidden: Boolean): List<FileItem> {
        val all = query(context, c, showHidden, 200000)
        val groups = LinkedHashMap<String, MutableList<FileItem>>()
        for (entry in all) {
            val p = entry.file.parent ?: continue
            groups.getOrPut(p) { ArrayList() }.add(entry)
        }
        val out = ArrayList<FileItem>()
        for ((p, list) in groups) {
            val newest = list.first()
            out.add(
                toItem(File(p)).copy(
                    modified = newest.modified,
                    mediaCount = list.size,
                    // The size of this category's files in the folder, not of the whole folder
                    dirSize = list.sumOf { it.size },
                    cover = newest,
                    badge = badgeKind(c)
                )
            )
        }
        // Empty folders in the standard folder, so a freshly created folder shows up
        val base = baseDir(c)
        val subs = base?.listFiles()
        if (subs != null) {
            for (d in subs) {
                if (!d.isDirectory || d.absolutePath in groups) continue
                if (!isFreshEmptyFolder(d)) continue
                if (!showHidden && d.name.startsWith(".")) continue
                out.add(toItem(d).copy(mediaCount = 0, dirSize = 0L, badge = badgeKind(c)))
            }
        }
        return out
    }

    /** Sub-folders of dir, then the files of this category that sit directly in dir. */
    fun inFolder(context: Context, c: Category, dir: File, showHidden: Boolean): List<FileItem> {
        val prefix = dir.absolutePath + "/"
        val files = ArrayList<FileItem>()
        val below = LinkedHashMap<String, MutableList<FileItem>>()
        for (entry in query(context, c, showHidden, 200000, prefix)) {
            val p = entry.path
            if (!p.startsWith(prefix)) continue
            val rest = p.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash < 0) files.add(entry)
            else below.getOrPut(rest.substring(0, slash)) { ArrayList() }.add(entry)
        }
        // Folders that hold this category are listed once, on the category's folder list,
        // so in here only empty folders show up (a freshly created folder stays visible).
        val subs = ArrayList<FileItem>()
        // The standard folder's empty sub-folders are already on the category's folder list
        val atBase = dir.absolutePath == baseDir(c)?.absolutePath
        val children = if (atBase) null else dir.listFiles()
        if (children != null) {
            for (d in children) {
                if (!d.isDirectory || d.name in below) continue
                if (!showHidden && d.name.startsWith(".")) continue
                if (!isFreshEmptyFolder(d)) continue
                subs.add(toItem(d).copy(mediaCount = 0, dirSize = 0L, badge = badgeKind(c)))
            }
        }
        return subs.sortedBy { it.nameKey } + files
    }

    @Suppress("DEPRECATION")
    /** Files anywhere on the device whose name ends like "photo.jpg (1)", found through Android's index. */
    fun strayNamed(context: Context): List<File> {
        val data = MediaStore.Files.FileColumns.DATA
        val out = ArrayList<File>()
        val cursor = context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(data),
            "$data LIKE ?",
            arrayOf("%(%)"),
            null
        ) ?: return out
        cursor.use {
            val idx = it.getColumnIndexOrThrow(data)
            while (it.moveToNext()) {
                val path = it.getString(idx) ?: continue
                // App data and hidden places are left alone: they are not the person's downloads
                if (path.contains("/Android/") || path.contains("/.")) continue
                val f = File(path)
                if (FileOps.fixedName(f) != null && f.isFile) out.add(f)
            }
        }
        return out
    }

    fun recent(context: Context, limit: Int, showHidden: Boolean): List<FileItem> {
        val uri = MediaStore.Files.getContentUri("external")
        val data = MediaStore.Files.FileColumns.DATA
        val mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE
        val selection = "($mediaType IN (?,?,?) OR $data LIKE ? OR $data LIKE ? OR $data LIKE ?)"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(),
            "%.pdf", "%.apk", "%.zip"
        )
        val out = ArrayList<FileItem>()
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(data),
            selection,
            args,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        ) ?: return out
        cursor.use {
            val idx = it.getColumnIndexOrThrow(data)
            var scanned = 0
            while (it.moveToNext() && out.size < limit && scanned < 400) {
                scanned++
                val path = it.getString(idx) ?: continue
                if (path.contains("/Android/")) continue
                val f = File(path)
                if (!f.isFile) continue
                if (!showHidden && isHiddenPath(path)) continue
                out.add(toItem(f))
            }
        }
        return out
    }
}
