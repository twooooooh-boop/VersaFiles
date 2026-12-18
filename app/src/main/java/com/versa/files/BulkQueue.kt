package com.versa.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Android's installer and uninstaller handle one app at a time. This keeps a list of APKs (or apps)
 * and opens the next one each time VersaFiles comes back to the front after the previous one is done.
 */
object BulkQueue {
    private val installs = java.util.ArrayDeque<File>()
    private var installTarget: OpenTarget? = null
    private var installTotal = 0

    private val removals = java.util.ArrayDeque<String>()
    private var removalTotal = 0
    private var removing = false

    private val main = Handler(Looper.getMainLooper())

    fun startInstalls(context: Context, files: List<File>, target: OpenTarget) {
        stop()
        installs.addAll(files)
        installTarget = target
        installTotal = files.size
        launchNextInstall(context.applicationContext)
    }

    fun startRemovals(context: Context, packages: List<String>) {
        stop()
        removals.addAll(packages)
        removalTotal = packages.size
        removing = true
        launchNextRemoval(context.applicationContext)
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        installs.clear()
        installTarget = null
        removals.clear()
    }

    /** Called every time the app comes back to the front. */
    fun onResume(
        context: Context,
        say: (String, String?, (() -> Unit)?) -> Unit,
        reload: () -> Unit
    ) {
        val app = context.applicationContext
        if (installs.isNotEmpty()) {
            val n = installTotal - installs.size + 1
            say("Next APK: ${installs.peekFirst()?.name ?: ""} ($n of $installTotal)", "Stop") { stop() }
            main.removeCallbacksAndMessages(null)
            main.postDelayed({ launchNextInstall(app) }, 1500L)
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

    private fun launchNextInstall(context: Context) {
        val target = installTarget ?: return
        val file = installs.pollFirst() ?: return
        OpenWith.launchExternal(context, file, target)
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
