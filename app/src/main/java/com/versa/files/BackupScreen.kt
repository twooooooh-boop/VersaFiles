package com.versa.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class ImportState(val name: String, val parsed: ParsedBackup)

private class ExportOptions(val parts: Set<BackupPart>, val readable: Boolean, val password: String?)

private fun displayName(context: Context, uri: Uri): String = try {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "backup"
} catch (e: Exception) {
    "backup"
}

private fun versionName(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}

private fun partNote(part: BackupPart, count: Int): String = when (part) {
    BackupPart.FAVORITES -> if (count == 0) "None yet" else if (count == 1) "1 folder" else "$count folders"
    BackupPart.OPEN_WITH -> if (count == 0) "None yet" else if (count == 1) "1 rule" else "$count rules"
    BackupPart.FOLDER_SORTS -> if (count == 0) "None yet" else if (count == 1) "1 folder" else "$count folders"
    BackupPart.QUICK -> if (count == 0) "Default layout" else "Your layout"
    BackupPart.SETTINGS -> if (count == 0) "None" else "Theme, lists, sorting and more"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(vm: FileManagerViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(context) }
    val roots = remember { storageRoots(context) }
    val appVersion = remember { versionName(context) }

    var showExport by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<File?>(null) }
    var pendingWasBackup by remember { mutableStateOf(false) }
    var pendingSummary by remember { mutableStateOf("") }
    var imp by remember { mutableStateOf<ImportState?>(null) }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lastText by remember { mutableStateOf(Backup.lastText(prefs)) }
    var autoMode by remember { mutableStateOf(prefs.autoMode) }
    var autoKeep by remember { mutableStateOf(prefs.autoKeep) }
    var autoDir by remember { mutableStateOf(prefs.autoDir) }
    var autoFail by remember { mutableStateOf(prefs.autoFail) }
    var pickFolder by remember { mutableStateOf(false) }

    BackHandler { vm.closePage() }

    fun openImport(uri: Uri, password: String?) {
        scope.launch {
            busy = true
            val r: Any = withContext(Dispatchers.IO) {
                try {
                    Backup.load(context, uri, password)
                } catch (e: BackupError) {
                    e
                } catch (e: Exception) {
                    BackupError("The file can't be read.")
                }
            }
            busy = false
            when (r) {
                is ParsedBackup -> {
                    askPassword = false
                    passwordError = null
                    imp = ImportState(displayName(context, uri), r)
                }
                is Backup.NeedsPassword -> {
                    pickedUri = uri
                    askPassword = true
                }
                is BackupError -> {
                    if (askPassword) passwordError = r.message
                    else vm.showMessage(r.message ?: "The file can't be read.")
                }
            }
        }
    }

    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openImport(uri, null)
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val f = pendingSave
        pendingSave = null
        if (uri != null && f != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val out = context.contentResolver.openOutputStream(uri)
                        if (out == null) {
                            false
                        } else {
                            out.use { o -> f.inputStream().use { it.copyTo(o) } }
                            true
                        }
                    } catch (e: Exception) {
                        false
                    } finally {
                        f.delete()
                    }
                }
                if (ok) {
                    if (pendingWasBackup) {
                        prefs.lastBackup = System.currentTimeMillis()
                        lastText = Backup.lastText(prefs)
                    }
                    vm.showMessage(if (pendingWasBackup) "Backup saved" else "Export saved: $pendingSummary")
                } else {
                    vm.showMessage("Saving failed. Pick another location.")
                }
            }
        } else {
            f?.delete()
        }
    }

    fun doExport(o: ExportOptions, share: Boolean) {
        scope.launch {
            busy = true
            val file = withContext(Dispatchers.IO) {
                try {
                    Backup.exportFile(context, prefs, o.parts, o.readable, o.password, appVersion)
                } catch (e: Exception) {
                    null
                }
            }
            busy = false
            if (file == null) {
                vm.showMessage("Export failed. Try again.")
                return@launch
            }
            showExport = false
            pendingWasBackup = !o.readable
            pendingSummary = Backup.summary(Backup.read(prefs, o.parts))
            if (share) {
                shareFiles(context, listOf(file))
                if (!o.readable) {
                    prefs.lastBackup = System.currentTimeMillis()
                    lastText = Backup.lastText(prefs)
                }
                vm.showMessage("Exported $pendingSummary")
            } else {
                pendingSave = file
                saveLauncher.launch(file.name)
            }
        }
    }

    fun doRestore(st: ImportState, parts: Set<BackupPart>, replace: Boolean, changes: Int) {
        scope.launch {
            busy = true
            val r: Any = withContext(Dispatchers.IO) {
                try {
                    Backup.restore(context, prefs, st.parsed.data, parts, replace, appVersion)
                } catch (e: BackupError) {
                    e
                } catch (e: Exception) {
                    BackupError("Restore failed. Nothing was changed.")
                }
            }
            busy = false
            if (r is BackupData) {
                imp = null
                vm.afterRestore()
                vm.showMessage(
                    "Restored " + (if (changes == 1) "1 item" else "$changes items"),
                    "Undo"
                ) {
                    scope.launch {
                        withContext(Dispatchers.IO) { Backup.undo(prefs, r) }
                        vm.afterRestore()
                        vm.showMessage("Restore undone")
                    }
                }
            } else if (r is BackupError) {
                vm.showMessage(r.message ?: "Restore failed. Nothing was changed.")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Backup & restore") },
                navigationIcon = {
                    IconButton(onClick = { vm.closePage() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            BackupCard(
                Icons.Default.Upload,
                "Export",
                "Save a copy of your settings and folders",
                "Back up / Export",
                !busy
            ) { showExport = true }
            BackupCard(
                Icons.Default.Download,
                "Import",
                "Restore a backup or merge it into what you have",
                "Restore from file",
                !busy
            ) { pickLauncher.launch(arrayOf("*/*")) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text("Automatic backups", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Saved to a folder you pick. They run when you open the app, and only if something changed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Off", "Daily", "Weekly").forEachIndexed { i, label ->
                            FilterChip(
                                selected = autoMode == i,
                                onClick = {
                                    autoMode = i
                                    prefs.autoMode = i
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    if (autoMode != 0) {
                        Text(
                            "Folder: $autoDir",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { pickFolder = true }) { Text("Change folder") }
                        Text("Keep the last", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3, 5, 10).forEach { n ->
                                FilterChip(
                                    selected = autoKeep == n,
                                    onClick = {
                                        autoKeep = n
                                        prefs.autoKeep = n
                                    },
                                    label = { Text("$n files") }
                                )
                            }
                        }
                    }
                    Text(lastText, style = MaterialTheme.typography.bodyMedium)
                    if (autoFail.isNotEmpty()) {
                        Text(autoFail, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                withContext(Dispatchers.IO) {
                                    Backup.runAutoIfDue(context, prefs, appVersion, force = true)
                                }
                                busy = false
                                lastText = Backup.lastText(prefs)
                                autoFail = prefs.autoFail
                                if (autoFail.isEmpty()) vm.showMessage("Backup saved")
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Back up now to this folder") }
                }
            }
        }
    }

    if (showExport) {
        ExportSheet(prefs, busy, onDismiss = { showExport = false }) { o, share -> doExport(o, share) }
    }

    imp?.let { st ->
        ImportSheet(st, prefs, busy, onCancel = { imp = null }) { parts, replace, changes ->
            doRestore(st, parts, replace, changes)
        }
    }

    if (askPassword) {
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                askPassword = false
                passwordError = null
            },
            title = { Text("Password needed") },
            text = {
                Column {
                    Text("This backup is protected. Type its password.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions.Default
                    )
                    passwordError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pass.isNotEmpty() && !busy,
                    onClick = { pickedUri?.let { openImport(it, pass) } }
                ) { Text("Open") }
            },
            dismissButton = {
                TextButton(onClick = {
                    askPassword = false
                    passwordError = null
                }) { Text("Cancel") }
            }
        )
    }

    if (pickFolder) {
        val start = File(autoDir).takeIf { it.exists() } ?: roots.first().dir
        FolderPickerDialog(
            start = start,
            roots = roots,
            title = "Folder for automatic backups",
            confirmLabel = "Use this folder",
            onPick = { f ->
                pickFolder = false
                prefs.autoDir = f.absolutePath
                autoDir = f.absolutePath
            },
            onDismiss = { pickFolder = false }
        )
    }
}

@Composable
private fun BackupCard(
    icon: ImageVector,
    title: String,
    description: String,
    button: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(button) }
        }
    }
}

@Composable
private fun PartRow(label: String, note: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onToggle() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportSheet(
    prefs: Prefs,
    busy: Boolean,
    onDismiss: () -> Unit,
    onGo: (ExportOptions, Boolean) -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val all = remember { Backup.read(prefs, Backup.allParts) }
    var readable by remember { mutableStateOf(false) }
    var parts by remember { mutableStateOf(BackupPart.entries.filter { all.count(it) > 0 }.toSet()) }
    var usePass by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    val chosen = remember(parts) { Backup.read(prefs, parts) }
    val summary = Backup.summary(chosen)
    val passMissing = usePass && pass.isEmpty()
    val canGo = summary.isNotEmpty() && !passMissing && !busy
    val opts = ExportOptions(parts, readable, if (usePass) pass else null)

    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Text("Export", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Text("Format", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !readable, onClick = { readable = false }, label = { Text("Backup (JSON)") })
                    FilterChip(selected = readable, onClick = { readable = true }, label = { Text("Readable (Markdown)") })
                }
                Text(
                    if (readable) "A text file for reading. It can't be restored."
                    else "One file that restores everything perfectly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text("What to include", style = MaterialTheme.typography.labelLarge)
                BackupPart.entries.forEach { part ->
                    val n = all.count(part)
                    PartRow(part.label, partNote(part, n), part in parts, n > 0) {
                        parts = if (part in parts) parts - part else parts + part
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Protect with a password", style = MaterialTheme.typography.bodyLarge)
                    }
                    Switch(checked = usePass, onCheckedChange = { usePass = it })
                }
                if (usePass) {
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "If you lose this password, the file can't be opened. It can't be recovered.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            HorizontalDivider()
            Column(Modifier.padding(16.dp)) {
                Text(
                    if (summary.isEmpty()) "Nothing to export. Pick a part that has something in it." else summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (summary.isEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { onGo(opts, true) },
                        enabled = canGo,
                        modifier = Modifier.weight(1f)
                    ) { Text("Share") }
                    Button(
                        onClick = { onGo(opts, false) },
                        enabled = canGo,
                        modifier = Modifier.weight(1f)
                    ) { Text("Save") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportSheet(
    state: ImportState,
    prefs: Prefs,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: (Set<BackupPart>, Boolean, Int) -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val inc = state.parsed.data
    val available = remember { BackupPart.entries.filter { inc.has(it) } }
    var parts by remember { mutableStateOf(available.toSet()) }
    var replace by remember { mutableStateOf(false) }
    var confirmReplace by remember { mutableStateOf(false) }
    val cur = remember { Backup.read(prefs, Backup.allParts) }
    val plan = remember(parts, replace) { Backup.plan(cur, inc, parts, replace) }
    val canGo = plan.changes > 0 && parts.isNotEmpty() && !busy
    val dateText = if (state.parsed.exportedAt > 0L) {
        " · exported " + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(state.parsed.exportedAt))
    } else ""
    val confirmText = if (replace) "Replace and restore ${plan.changes} items"
    else if (plan.changes == 1) "Restore 1 item" else "Restore ${plan.changes} items"

    ModalBottomSheet(onDismissRequest = { if (!busy) onCancel() }, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Text("Restore from backup", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.name + dateText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text("What to restore", style = MaterialTheme.typography.labelLarge)
                available.forEach { part ->
                    PartRow(part.label, partNote(part, inc.count(part)), part in parts, true) {
                        parts = if (part in parts) parts - part else parts + part
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("What will happen", style = MaterialTheme.typography.labelLarge)
                plan.lines.forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (line.firstOrNull()) {
                            '+' -> MaterialTheme.colorScheme.primary
                            '!' -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { replace = false },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = !replace, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Merge (recommended)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Adds what is missing and keeps what you have.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { replace = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = replace, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Replace everything",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            "Swaps what you have for the backup. A safety copy is saved first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            HorizontalDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onCancel, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    onClick = {
                        if (replace) confirmReplace = true else onConfirm(parts, false, plan.changes)
                    },
                    enabled = canGo,
                    modifier = Modifier.weight(2f)
                ) { Text(confirmText) }
            }
        }
    }

    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("Replace everything?") },
            text = { Text("What you have now is replaced by the backup. A safety copy is saved first, and Undo is available right after.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    onConfirm(parts, true, plan.changes)
                }) { Text("Replace", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Cancel") } }
        )
    }
}
