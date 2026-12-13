package com.versa.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One place that holds clearable cache. [paths] are what gets cleaned: with [contentsOnly] the
 * files inside each folder are removed and the folder stays, otherwise each path is removed.
 */
private class CacheTarget(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val paths: List<File>,
    val contentsOnly: Boolean,
    val size: Long,
    val files: Int
)

private fun statsOf(paths: List<File>): Pair<Long, Int> {
    var size = 0L
    var files = 0
    for (p in paths) {
        for (f in p.walkTopDown()) {
            if (f.isFile) {
                size += f.length()
                files++
            }
        }
    }
    return size to files
}

private suspend fun scanCaches(context: Context): List<CacheTarget> = withContext(Dispatchers.IO) {
    val out = ArrayList<CacheTarget>()
    fun add(
        id: String,
        title: String,
        subtitle: String,
        icon: ImageVector,
        paths: List<File>,
        contentsOnly: Boolean
    ) {
        val existing = paths.filter { it.exists() }
        val (size, files) = statsOf(existing)
        out.add(CacheTarget(id, title, subtitle, icon, existing, contentsOnly, size, files))
    }

    val internal = context.cacheDir
    add(
        "thumbs", "Thumbnails", "Previews VersaFiles drew for your files",
        Icons.Default.Image, listOf(File(internal, "thumbs")), true
    )
    add(
        "temp", "Temporary files", "Leftovers from opening, editing and archive work",
        Icons.Default.Storage,
        internal.listFiles()?.filter { it.name != "thumbs" } ?: emptyList(), false
    )
    val external = context.externalCacheDir
    if (external != null) {
        add(
            "shared", "Shared and extracted files", "Copies made when sharing or previewing files",
            Icons.Default.Share, listOf(external), true
        )
    }
    val root = Environment.getExternalStorageDirectory()
    val gallery = listOf(
        File(root, "DCIM/.thumbnails"),
        File(root, "Pictures/.thumbnails"),
        File(root, ".thumbnails")
    )
    if (gallery.any { it.exists() }) {
        add(
            "gallery", "Gallery thumbnails", "Hidden .thumbnails folders that other apps made",
            Icons.Default.Folder, gallery, true
        )
    }
    // Android only lets an app read other apps' folders on older versions, so this is often empty
    val appData = File(root, "Android/data").listFiles()
    if (appData != null) {
        val caches = appData.map { File(it, "cache") }.filter { it.isDirectory }
        if (caches.isNotEmpty()) {
            add(
                "apps", "Other apps' cache", "${caches.size} apps",
                Icons.Default.Android, caches, true
            )
        }
    }
    out
}

private suspend fun clearTargets(targets: List<CacheTarget>): Long = withContext(Dispatchers.IO) {
    var freed = 0L
    for (t in targets) {
        freed += t.size
        if (t.id == "thumbs") Thumbs.clear()
        for (p in t.paths) {
            if (t.contentsOnly) p.listFiles()?.forEach { it.deleteRecursively() }
            else p.deleteRecursively()
        }
    }
    freed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CacheScreen(vm: FileManagerViewModel) {
    val context = LocalContext.current
    val binary = LocalSettings.current.binaryUnits
    val scope = rememberCoroutineScope()
    BackHandler { vm.closePage() }

    var targets by remember { mutableStateOf<List<CacheTarget>?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        targets = null
        targets = scanCaches(context)
    }

    val list = targets
    val total = list?.sumOf { it.size } ?: 0L

    fun clear(selected: List<CacheTarget>) {
        scope.launch {
            val freed = clearTargets(selected)
            vm.showMessage("Freed ${formatSize(freed, binary)}")
            tick++
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cache cleaner") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePage() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { tick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Scan again")
                    }
                }
            )
        }
    ) { padding ->
        if (list == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(20.dp)
                    ) {
                        Text(
                            "Can be cleared",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            formatSize(total, binary),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "Clearing cache never deletes your own files. Apps rebuild what they need.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            enabled = total > 0L,
                            onClick = {
                                vm.ask(
                                    "Clear all cache?",
                                    "${formatSize(total, binary)} will be removed. Your files are not touched.",
                                    "Clear all"
                                ) { clear(list.filter { it.size > 0L }) }
                            }
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Clear all")
                        }
                    }
                }
                item { SectionTitle("Cache locations") }
                items(list.size, key = { "cache:" + list[it].id }) { i ->
                    val t = list[i]
                    GroupedRow(i == 0, i == list.lastIndex, null, 72.dp) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(t.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                t.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                t.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                formatSize(t.size, binary),
                                style = MaterialTheme.typography.labelLarge
                            )
                            TextButton(enabled = t.size > 0L, onClick = { clear(listOf(t)) }) {
                                Text("Clear")
                            }
                        }
                    }
                }
                if (list.none { it.id == "apps" }) {
                    item {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    "Android keeps other apps' cache private, so VersaFiles cannot clear it. " +
                                        "Open an app's storage page in system settings to clear its cache.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(AndroidSettings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (e: ActivityNotFoundException) {
                                        vm.showMessage("Could not open system settings")
                                    }
                                }
                            ) { Text("Open app storage settings") }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
