package com.versa.files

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

object ShareNotifier {
    private const val CHANNEL = "wifi_share"
    const val ID = 4103
    const val ACTION_STOP = "com.versa.files.STOP_SHARE"

    fun build(ctx: Context): Notification {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "Wi-Fi share", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val stop = PendingIntent.getService(
            ctx, 2,
            Intent(ctx, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val folder = ShareManager.folder?.name?.ifEmpty { "storage" } ?: "storage"
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Wi-Fi share is on")
            .setContentText(ShareManager.url + "  ·  " + folder)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "Stop", stop)
        if (launch != null) {
            b.setContentIntent(
                PendingIntent.getActivity(
                    ctx, 0, launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        return b.build()
    }
}

/**
 * Keeps the Wi-Fi share server alive while the screen is off or the app is not on screen.
 * The server itself lives in ShareManager; this service only holds the notification and the
 * foreground status, and ends together with the server.
 */
class ShareService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ShareNotifier.ACTION_STOP) {
            ShareManager.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!ShareManager.running) {
            // Restarted by Android after the app was killed: the server is gone, so there is nothing to keep
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val n = ShareNotifier.build(this)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ShareNotifier.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(ShareNotifier.ID, n)
            }
        } catch (e: Throwable) {
            ShareManager.stop()
            stopSelf()
        }
        return START_STICKY
    }

    /** Android 15 limits how long a data-sync service may run in a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ShareManager.stop()
        stopSelf()
    }

    override fun onDestroy() {
        ShareManager.stop()
        super.onDestroy()
    }
}
