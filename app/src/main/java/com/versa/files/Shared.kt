package com.versa.files

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import java.io.File

/** State shared by every tab: settings, favorites and the copy/cut clipboard. */
object SharedState {
    var settings by mutableStateOf(Settings())
    var favorites by mutableStateOf<List<String>>(emptyList())
    var locationSorts by mutableStateOf<Map<String, SortSpec>>(emptyMap())
    var quickCfg by mutableStateOf<List<String>?>(null)
    var quickLoaded = false
    var clipboard by mutableStateOf<PasteBuffer?>(null)
    var defaults by mutableStateOf<Map<String, String>>(emptyMap())
    var loaded = false
    var started = false
}

class TabsViewModel : ViewModel() {
    var ids by mutableStateOf(listOf(0))
        private set
    var active by mutableStateOf(0)
        private set

    /** A file or folder another app asked to see, not yet shown. */
    var reveal by mutableStateOf<String?>(null)

    /** What to do with [reveal]: 0 show it in the list, 1 view the picture, 2 edit the picture. */
    var revealMode = 0

    private var nextId = 1
    private val starts = HashMap<Int, File?>()

    fun addTab(startDir: File?) {
        val id = nextId++
        starts[id] = startDir
        ids = ids + id
        active = id
    }

    fun closeTab(id: Int) {
        if (ids.size <= 1) return
        val idx = ids.indexOf(id)
        ids = ids - id
        if (active == id) active = ids[(idx - 1).coerceAtLeast(0)]
    }

    fun selectTab(id: Int) {
        active = id
    }

    fun consumeStart(id: Int): File? = starts.remove(id)
}

/** The thin line between list rows. [start] lines it up with the text instead of the icon. */
@Composable
fun RowDivider(start: Dp = 0.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = start),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

/** Puts [RowDivider] under a row. Wrap each list row in this. */
@Composable
fun WithDivider(modifier: Modifier = Modifier, start: Dp = 0.dp, content: @Composable () -> Unit) {
    Column(modifier) {
        content()
        RowDivider(start)
    }
}

/**
 * One row of a rounded, tinted group. The first row rounds the top corners, the last the bottom
 * ones, and an inset divider separates the rows in between.
 */
@Composable
fun GroupedRow(
    first: Boolean,
    last: Boolean,
    onClick: (() -> Unit)?,
    dividerStart: Dp,
    content: @Composable RowScope.() -> Unit
) {
    val r = 20.dp
    val shape = RoundedCornerShape(
        topStart = if (first) r else 0.dp,
        topEnd = if (first) r else 0.dp,
        bottomStart = if (last) r else 0.dp,
        bottomEnd = if (last) r else 0.dp
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
        if (!last) RowDivider(dividerStart)
    }
}
