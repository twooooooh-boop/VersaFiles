package com.versa.files

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import java.io.File

/**
 * A folder as readable names: "Internal storage, Download, assets" instead of /storage/emulated/0/...
 * With a base folder, the names start at that folder.
 */
fun pathParts(dir: File?, roots: List<StorageRoot>, base: File?): List<String> {
    if (dir == null) return emptyList()
    fun isUnder(top: File) =
        dir.absolutePath == top.absolutePath || dir.absolutePath.startsWith(top.absolutePath + "/")

    val root = roots.filter { isUnder(it.dir) }.maxByOrNull { it.dir.absolutePath.length }
    val top = base?.takeIf { isUnder(it) } ?: root?.dir
    if (top == null) return dir.absolutePath.split('/').filter { it.isNotEmpty() }
    val first = if (root != null && top.absolutePath == root.dir.absolutePath) root.name else top.name
    return listOf(first) + dir.absolutePath.removePrefix(top.absolutePath).split('/').filter { it.isNotEmpty() }
}

/** One line of path. When it is too long, middle folders give way so the nearest ones stay readable. */
@Composable
fun PathLine(parts: List<String>) {
    val style = MaterialTheme.typography.bodySmall
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val text = remember(parts, width, style) {
            fun join(list: List<String>) = list.joinToString(" › ")
            fun fits(s: String) =
                measurer.measure(s, style, softWrap = false, maxLines = 1).size.width <= width

            val full = join(parts)
            if (parts.size < 2 || fits(full)) {
                full
            } else {
                // Keep the first name and as many of the last ones as there is room for
                (parts.size - 2 downTo 1)
                    .map { join(listOf(parts.first(), "…") + parts.takeLast(it)) }
                    .firstOrNull { fits(it) }
                    ?: join(listOf("…", parts.last()))
            }
        }
        Text(
            text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
