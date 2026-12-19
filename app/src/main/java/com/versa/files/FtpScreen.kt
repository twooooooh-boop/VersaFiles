package com.versa.files

import android.content.Context
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun ftpChild(dir: String, name: String): String =
    if (dir.endsWith("/")) dir + name else "$dir/$name"

private fun ftpParent(dir: String): String =
    dir.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FtpScreen(vm: FileManagerViewModel) {
    val context = LocalContext.current
    val binary = LocalSettings.current.binaryUnits
    val scope = rememberCoroutineScope()
    val client = remember { FtpClient() }
    val prefs = remember { context.getSharedPreferences("ftp", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var port by remember { mutableStateOf(prefs.getString("port", "21") ?: "21") }
    var user by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var pass by remember { mutableStateOf("") }
    var path by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<FtpEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var downBytes by remember { mutableLongStateOf(0L) }
    var ask by remember { mutableStateOf<FtpEntry?>(null) }

    DisposableEffect(Unit) {
        onDispose { Thread { client.close() }.start() }
    }

    fun load(p: String) {
        scope.launch {
            busy = true
            error = null
            try {
                val list = withContext(Dispatchers.IO) { client.list(p) }
                entries = list
                path = p
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            busy = false
        }
    }

    fun connect() {
        if (host.isBlank()) {
            error = "Type the server address first"
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                val start = withContext(Dispatchers.IO) {
                    client.connect(host.trim(), port.trim().toIntOrNull() ?: 21, user.trim(), pass)
                    client.pwd()
                }
                prefs.edit().putString("host", host.trim()).putString("port", port.trim())
                    .putString("user", user.trim()).apply()
                val list = withContext(Dispatchers.IO) { client.list(start) }
                entries = list
                path = start
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            busy = false
        }
    }

    fun disconnect() {
        Thread { client.close() }.start()
        path = null
        entries = emptyList()
    }

    fun goUp() {
        val p = path
        if (p == null) vm.closePage()
        else if (p == "/" || p.isEmpty()) disconnect()
        else load(ftpParent(p))
    }

    fun download(e: FtpEntry) {
        val p = path ?: return
        val remote = ftpChild(p, e.name)
        val outDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "VersaFiles FTP"
        )
        scope.launch {
            downloading = e.name
            downBytes = 0L
            try {
                val target = withContext(Dispatchers.IO) {
                    outDir.mkdirs()
                    val safe = e.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    val t = FileOps.uniqueFile(outDir, safe)
                    client.download(remote, t) { downBytes = it }
                    t
                }
                vm.showMessage("Saved ${target.name} to Downloads/VersaFiles FTP", "Open") {
                    vm.openFileFlow(toItem(target))
                }
            } catch (ex: Exception) {
                val msg = ex.message ?: ex.javaClass.simpleName
                vm.showMessage(if (msg == "Cancelled") "Download cancelled" else "Download failed: $msg")
                if (!client.connected) {
                    path = null
                    entries = emptyList()
                }
            }
            downloading = null
        }
    }

    BackHandler { goUp() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(path ?: "FTP server", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { goUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val p = path
                    if (p != null) {
                        IconButton(onClick = { load(p) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload")
                        }
                        IconButton(onClick = { disconnect() }) {
                            Icon(Icons.Default.Close, contentDescription = "Disconnect")
                        }
                    }
                }
            )
        }
    ) { padding0 ->
        PullRefresh(
            busy = busy,
            onRefresh = { path?.let { load(it) } },
            modifier = Modifier.padding(padding0).fillMaxSize()
        ) {
        val padding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val dl = downloading
            if (dl != null) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        "Downloading $dl  ·  ${formatSize(downBytes, binary)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    TextButton(onClick = { client.cancel() }) { Text("Cancel") }
                }
            }
            val err = error
            if (err != null) {
                Text(
                    err,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            if (path == null) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Server address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter { c -> c.isDigit() } },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it },
                        label = { Text("User (empty = anonymous)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { connect() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Connect")
                    }
                    Text(
                        "Plain FTP: the password is sent without encryption, so use it on your own network. " +
                            "The password is not saved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.name }) { e ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = downloading == null && !busy) {
                                    val p = path ?: return@clickable
                                    if (e.isDir) load(ftpChild(p, e.name)) else ask = e
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (e.isDir) Icons.Default.Folder else Icons.Default.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!e.isDir) {
                                    Text(
                                        formatSize(e.size, binary),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (entries.isEmpty()) {
                        item {
                            Text("This folder is empty", modifier = Modifier.padding(16.dp))
                        }
                    }
                }
            }
        }
        }
}

    ask?.let { e ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Download file?") },
            text = { Text("${e.name}\n${formatSize(e.size, binary)}\n\nIt is saved to Downloads/VersaFiles FTP.") },
            confirmButton = {
                TextButton(onClick = {
                    ask = null
                    download(e)
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Cancel") } }
        )
    }
}
