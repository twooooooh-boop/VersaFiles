package com.versa.files

import androidx.compose.foundation.layout.Column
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
