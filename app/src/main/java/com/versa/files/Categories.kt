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
    ARCHIVES("Archives")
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
        }
    }

    private fun badgeKind(c: Category): FileKind? = when (c) {
        Category.IMAGES -> FileKind.IMAGE
        Category.VIDEOS -> FileKind.VIDEO
        Category.AUDIO -> FileKind.AUDIO
        Category.DOCUMENTS -> FileKind.TEXT
        else -> null
    }

    /** Total size and number of files in a category. */
    @Suppress("DEPRECATION")
    fun stats(context: Context, c: Category, showHidden: Boolean): Pair<Long, Int> {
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
            while (it.moveToNext()) {
                val path = it.getString(di) ?: continue
                if (!showHidden && isHiddenPath(path)) continue
                if (!File(path).isFile) continue
                total += it.getLong(si)
                count++
            }
        }
        return total to count
    }

    @Suppress("DEPRECATION")
    fun query(context: Context, c: Category, showHidden: Boolean, limit: Int = 3000): List<FileItem> {
        val uri = MediaStore.Files.getContentUri("external")
        val data = MediaStore.Files.FileColumns.DATA
        val (selection, args) = selectionFor(c)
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
            while (it.moveToNext() && out.size < limit) {
                val path = it.getString(idx) ?: continue
                val f = File(path)
                if (!f.isFile) continue
                if (!showHidden && isHiddenPath(path)) continue
                out.add(toItem(f))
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
        else -> null
    }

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
                if (!showHidden && d.name.startsWith(".")) continue
                out.add(toItem(d).copy(mediaCount = 0, badge = badgeKind(c)))
            }
        }
        return out
    }

    /** Sub-folders of dir, then the files of this category that sit directly in dir. */
    fun inFolder(context: Context, c: Category, dir: File, showHidden: Boolean): List<FileItem> {
        val path = dir.absolutePath
        val subs = (dir.listFiles() ?: emptyArray<File>())
            .filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) }
            .sortedBy { it.name.lowercase() }
            .map { toItem(it) }
        val files = query(context, c, showHidden, 200000).filter { it.file.parent == path }
        return subs + files
    }

    @Suppress("DEPRECATION")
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
