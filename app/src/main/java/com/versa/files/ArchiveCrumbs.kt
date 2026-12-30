package com.versa.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.io.File

/** Path of an archive: the folder it sits in, the archive itself, then the folders inside it. */
@Composable
fun ArchiveCrumbs(
    archive: File?,
    prefix: String,
    onFolder: (File) -> Unit,
    onInside: (String) -> Unit
) {
    if (archive == null) return
    val crumbs = ArrayList<Pair<String, () -> Unit>>()
    // An archive taken out of another archive lives in a temporary folder that is not worth showing
    val folder = archive.parentFile
    if (folder != null && !folder.absolutePath.contains("/archive_tmp")) {
        val label = if (folder.name == "0") "Internal storage" else folder.name
        crumbs.add(label to { onFolder(folder) })
    }
    crumbs.add(archive.name to { onInside("") })
    var path = ""
    for (part in prefix.split('/').filter { it.isNotEmpty() }) {
        path = "$path$part/"
        val target = path
        crumbs.add(part to { onInside(target) })
    }

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState(), reverseScrolling = true)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        crumbs.forEachIndexed { i, crumb ->
            if (i > 0) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                crumb.first,
                maxLines = 1,
                color = if (i == crumbs.lastIndex) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = crumb.second)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}
