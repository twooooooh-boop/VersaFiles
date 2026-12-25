package com.versa.files

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ensureActive
import java.io.File

data class TypeStat(val label: String, val count: Int, val bytes: Long)

/** What a selection holds. A single folder is not counted as one of its own folders. */
data class FolderStats(
    val files: Int,
    val folders: Int,
    val bytes: Long,
    val categories: List<TypeStat>,
    val extensions: List<TypeStat>,
    val largest: String?,
    val largestBytes: Long,
    val done: Boolean
)

/** Walks the selection once, reporting running totals a few times a second. */
fun CoroutineScope.scanStats(roots: List<File>, onUpdate: (FolderStats) -> Unit) {
    var files = 0
    var folders = 0
    var bytes = 0L
    var largest: String? = null
    var largestBytes = -1L
    val cats = HashMap<String, LongArray>()
    val exts = HashMap<String, LongArray>()

    fun add(map: HashMap<String, LongArray>, key: String, size: Long) {
        val v = map.getOrPut(key) { LongArray(2) }
        v[0]++
        v[1] += size
    }

    fun sorted(map: HashMap<String, LongArray>) =
        map.map { TypeStat(it.key, it.value[0].toInt(), it.value[1]) }.sortedByDescending { it.bytes }

    fun report(done: Boolean) = onUpdate(
        FolderStats(files, folders, bytes, sorted(cats), sorted(exts), largest, largestBytes, done)
    )

    val skip = roots.singleOrNull()
    var last = SystemClock.uptimeMillis()
    for (root in roots) {
        for (f in root.walkTopDown()) {
            ensureActive()
            if (f.isDirectory) {
                if (f != skip) folders++
            } else {
                val size = f.length()
                files++
                bytes += size
                add(cats, Categories.categoryOf(f)?.label ?: Category.OTHERS.label, size)
                add(exts, f.extension.lowercase().let { if (it.isEmpty()) "No extension" else ".$it" }, size)
                if (size > largestBytes) {
                    largestBytes = size
                    largest = f.name
                }
            }
            val now = SystemClock.uptimeMillis()
            if (now - last > 300) {
                last = now
                report(false)
            }
        }
    }
    report(true)
}
