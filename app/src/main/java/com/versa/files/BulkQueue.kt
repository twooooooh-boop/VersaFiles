package com.versa.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.concurrent.thread

enum class InstallState(val label: String) {
    WAITING("Waiting"),
    OPEN("Installer open"),
    DONE("Installed"),
    FAILED("Not installed"),
    STOPPED("Stopped")
}

class InstallEntry(val file: File, val state: InstallState)

/** What the install queue window shows. */
class InstallSession(val entries: List<InstallEntry>, val running: Boolean)

/**
 * Android's installer and uninstaller handle one app at a time. This keeps a list of APKs (or apps)
 * and opens the next one each time VersaFiles comes back to the front after the previous one is done.
 */
object BulkQueue {
    /** The install queue window; null when there is none. */
    var session by mutableStateOf<InstallSession?>(null)
        private set

    private var installTarget: OpenTarget? = null

    private val removals = java.util.ArrayDeque<String>()
    private var removalTotal = 0
    private var removing = false

    private val main = Handler(Looper.getMainLooper())

    fun startInstalls(context: Context, files: List<File>, target: OpenTarget) {
        stop()
        installTarget = target
        session = InstallSession(files.map { InstallEntry(it, InstallState.WAITING) }, true)
        launchNextInstall(context.applicationContext)
    }

    fun startRemovals(context: Context, packages: List<String>) {
        stop()
        removals.addAll(packages)
        removalTotal = packages.size
        removing = true
        launchNextRemoval(context.applicationContext)
    }

    /** Stops whatever is queued. Entries not reached yet are marked Stopped. */
    fun stop() {
        main.removeCallbacksAndMessages(null)
        removals.clear()
        val s = session
        if (s != null && s.running) {
            session = InstallSession(
                s.entries.map {
                    if (it.state == InstallState.WAITING) InstallEntry(it.file, InstallState.STOPPED) else it
                },
                false
            )
        }
    }

    fun closeSession() {
        session = null
    }

    /** Called every time the app comes back to the front. */
    fun onResume(
        context: Context,
        say: (String, String?, (() -> Unit)?) -> Unit,
        reload: () -> Unit
    ) {
        val app = context.applicationContext
        ApkStatus.tick++
        val s = session
        if (s != null && s.running) {
            // Find out whether the APK that was just open is now installed, then go on to the next one.
            val idx = s.entries.indexOfFirst { it.state == InstallState.OPEN }
            val file = if (idx >= 0) s.entries[idx].file else null
            main.removeCallbacksAndMessages(null)
            thread {
                val ok = file != null && ApkStatus.isInstalled(app, file)
                main.post { afterInstaller(app, idx, ok) }
            }
        } else if (removals.isNotEmpty()) {
            val n = removalTotal - removals.size + 1
            say("Next uninstall: $n of $removalTotal", "Stop") { stop() }
            main.removeCallbacksAndMessages(null)
            main.postDelayed({ launchNextRemoval(app) }, 1500L)
        } else if (removing) {
            removing = false
            reload()
        }
    }

    private fun afterInstaller(app: Context, idx: Int, ok: Boolean) {
        val s = session ?: return
        if (!s.running) return
        val list = s.entries.mapIndexed { i, e ->
            if (i == idx) InstallEntry(e.file, if (ok) InstallState.DONE else InstallState.FAILED) else e
        }
        val more = list.any { it.state == InstallState.WAITING }
        session = InstallSession(list, more)
        if (more) main.postDelayed({ launchNextInstall(app) }, 1500L)
    }

    private fun launchNextInstall(context: Context) {
        val target = installTarget ?: return
        val s = session ?: return
        if (!s.running) return
        val idx = s.entries.indexOfFirst { it.state == InstallState.WAITING }
        if (idx < 0) {
            session = InstallSession(s.entries, false)
            return
        }
        session = InstallSession(
            s.entries.mapIndexed { i, e -> if (i == idx) InstallEntry(e.file, InstallState.OPEN) else e },
            true
        )
        OpenWith.launchExternal(context, s.entries[idx].file, target)
    }

    private fun launchNextRemoval(context: Context) {
        val pkg = removals.pollFirst() ?: return
        try {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            AppToast.show(context, "Can't uninstall $pkg")
            launchNextRemoval(context)
        }
    }
}
