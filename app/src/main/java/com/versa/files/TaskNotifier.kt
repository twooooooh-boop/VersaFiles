package com.versa.files

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Progress notification for tasks the user hid, plus a finished notification. */
object TaskNotifier {
    private const val CHANNEL = "file_tasks"
    const val ONGOING_ID = 4101
    private const val DONE_ID = 4102
    const val ACTION_CANCEL = "com.versa.files.CANCEL_TASK"

    /** Set while a hidden task runs so the notification's Cancel button can stop it. */
    @Volatile
    var cancelHook: (() -> Unit)? = null

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "File tasks", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun build(
        ctx: Context,
        title: String,
        text: String,
        progress: Float?,
        ongoing: Boolean,
        cancellable: Boolean = false
    ): Notification {
        ensureChannel(ctx)
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val open = if (launch != null) {
            PendingIntent.getActivity(
                ctx, 0, launch,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else {
            null
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setCategory(if (ongoing) NotificationCompat.CATEGORY_PROGRESS else NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (open != null) b.setContentIntent(open)
        if (ongoing) {
            if (progress != null) b.setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
            else b.setProgress(0, 0, true)
            if (cancellable) {
                val cancel = PendingIntent.getService(
                    ctx, 1,
                    Intent(ctx, TaskService::class.java).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                b.addAction(0, "Cancel", cancel)
            }
        }
        return b.build()
    }

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: Throwable) {
            // notifications blocked, ignore
        }
    }

    /** Starts the foreground service so a hidden task keeps running if the app is left. */
    fun start(ctx: Context, title: String) {
        try {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, TaskService::class.java).putExtra("title", title)
            )
        } catch (e: Throwable) {
            // not allowed right now, the task still runs
        }
    }

    fun update(ctx: Context, title: String, progress: Float?, detail: String, cancellable: Boolean) {
        val pct = if (progress != null) "${(progress * 100).toInt()}%" else ""
        val text = listOf(pct, detail).filter { it.isNotEmpty() }.joinToString(" · ")
        post(ctx, ONGOING_ID, build(ctx, title, text, progress, true, cancellable))
    }

    /** Removes the ongoing notification without a "done" message, when the card comes back. */
    fun stop(ctx: Context) {
        cancelHook = null
        try {
            ctx.stopService(Intent(ctx, TaskService::class.java))
        } catch (e: Throwable) {
            // ignore
        }
        try {
            NotificationManagerCompat.from(ctx).cancel(ONGOING_ID)
        } catch (e: Throwable) {
            // ignore
        }
    }

    fun finish(ctx: Context, text: String) {
        cancelHook = null
        try {
            ctx.stopService(Intent(ctx, TaskService::class.java))
        } catch (e: Throwable) {
            // ignore
        }
        try {
            NotificationManagerCompat.from(ctx).cancel(ONGOING_ID)
        } catch (e: Throwable) {
            // ignore
        }
        done(ctx, text)
    }

    /** Only the "done" message; the ongoing notification stays for the tasks still running. */
    fun done(ctx: Context, text: String) {
        post(ctx, DONE_ID, build(ctx, "VersaFiles", text, null, false))
    }
}

class TaskService : Service() {
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TaskNotifier.ACTION_CANCEL) {
            TaskNotifier.cancelHook?.invoke()
            if (!foreground) stopSelf()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra("title") ?: "Working…"
        val n = TaskNotifier.build(this, title, "", null, true)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(TaskNotifier.ONGOING_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(TaskNotifier.ONGOING_ID, n)
            }
            foreground = true
        } catch (e: Throwable) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15 limits how long a data-sync service may run in a day. Stop the task cleanly when it is reached. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        TaskNotifier.cancelHook?.invoke()
        stopSelf()
    }
}
