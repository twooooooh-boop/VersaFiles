package com.versa.files

import android.view.KeyEvent
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: FileManagerViewModel by viewModels()
    private val tabs: TabsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(applicationContext)
        val crashReport = CrashGuard.consumeReport(applicationContext)
        vm.attach(applicationContext)
        enableEdgeToEdge()
        // Not on a restore or a reopen from Recents, where the old request would repeat
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) takeReveal(intent)
        setContent {
            VersaTheme(vm.settings) {
                Root(vm, tabs, crashReport)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeReveal(intent)
    }

    /** Keeps the file or folder another app asked for until the file screen can show it. */
    private fun takeReveal(intent: Intent) {
        val image = intent.data
        val edit = intent.action == Intent.ACTION_EDIT
        if ((edit || intent.action == Intent.ACTION_VIEW) && image != null && intent.type?.startsWith("image/") == true) {
            takeImage(image, intent.type.orEmpty(), edit)
            return
        }
        if (intent.action != Intent.ACTION_VIEW) return
        val path = intent.getStringExtra("com.forai.extra.REVEAL_PATH") ?: folderPath(intent.data) ?: return
        tabs.revealMode = 0
        tabs.reveal = path
    }

    /** Finds the file behind another app's picture. A picture with no file is copied and only viewed. */
    private fun takeImage(uri: Uri, type: String, edit: Boolean) {
        val app = applicationContext
        Thread {
            var file = mediaPath(uri)?.let { File(it) }?.takeIf { it.exists() }
            var mode = if (edit) 2 else 1
            if (file == null) {
                file = try {
                    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "png"
                    val copy = File(app.cacheDir, "opened-image.$ext")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        copy.outputStream().use { input.copyTo(it) }
                        copy
                    }
                } catch (e: Exception) {
                    null
                }
                mode = 1
            }
            val found = file
            runOnUiThread {
                if (found == null) {
                    android.widget.Toast.makeText(app, "Could not open that picture", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    tabs.revealMode = mode
                    tabs.reveal = found.path
                }
            }
        }.start()
    }

    private fun mediaPath(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        return try {
            contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { c ->
                if (c.moveToFirst() && c.columnCount > 0) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun folderPath(uri: Uri?): String? {
        if (uri == null) return null
        if (uri.scheme == "file") return uri.path
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = uri.lastPathSegment ?: return null
        if (!id.startsWith("primary:")) return null
        return File(Environment.getExternalStorageDirectory(), id.removePrefix("primary:")).path
    }

    /** The Escape key of a hardware keyboard goes back exactly like the Back button. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && onBackPressedDispatcher.hasEnabledCallbacks()) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}

private fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

@Composable
private fun Root(vm: FileManagerViewModel, tabs: TabsViewModel, crashReport: String?) {
    val context = LocalContext.current
    var report by remember { mutableStateOf(crashReport) }
    val clipboard = LocalClipboardManager.current
    report?.let { r ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("VersaFiles recovered from an error") },
            text = {
                Text(
                    "Something unexpected happened and the app restarted by itself. " +
                        "You can copy the error report and send it to get it fixed."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(r))
                    report = null
                }) { Text("Copy report") }
            },
            dismissButton = { TextButton(onClick = { report = null }) { Text("Dismiss") } }
        )
    }
    var granted by remember { mutableStateOf(hasStorageAccess(context)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = hasStorageAccess(context)
    }
    LaunchedEffect(granted) {
        if (granted) vm.onPermissionGranted()
    }

    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = hasStorageAccess(context) }

    if (granted) {
        FileManagerScreen(vm, tabs)
    } else {
        PermissionScreen(onGrant = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    context.startActivity(
                        Intent(
                            AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } catch (e: Exception) {
                    context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            } else {
                legacyLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
            }
        })
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Storage access needed", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text(
                "VersaFiles needs access to all files so it can browse, copy, move, compress and extract anywhere on your device.",
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onGrant) { Text("Grant access") }
        }
    }
}
