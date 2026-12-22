package com.versa.files

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/**
 * Reloads the screen on its own: on coming back to the app or switching tabs, when Android reports
 * new, changed or deleted files, and when an app is installed or removed.
 */
@Composable
fun AutoReload(vm: FileManagerViewModel) {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // true means the installed apps changed too
            val events = Channel<Boolean>(Channel.UNLIMITED)
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    events.trySend(false)
                }
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    events.trySend(true)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            try {
                context.contentResolver.registerContentObserver(
                    MediaStore.Files.getContentUri("external"), true, observer
                )
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                vm.autoReload(appsToo = true)
                for (first in events) {
                    // Changes come in bursts, so gather them into one reload
                    delay(1000)
                    var apps = first
                    while (true) {
                        val next = events.tryReceive().getOrNull() ?: break
                        apps = apps || next
                    }
                    vm.autoReload(apps)
                    delay(2000)
                }
            } finally {
                context.contentResolver.unregisterContentObserver(observer)
                try {
                    context.unregisterReceiver(receiver)
                } catch (e: IllegalArgumentException) {
                    // was never registered
                }
            }
        }
    }
}
