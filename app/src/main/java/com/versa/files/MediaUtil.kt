package com.versa.files

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import java.util.Locale

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

fun setImmersive(activity: Activity?, view: View, immersive: Boolean) {
    val window = activity?.window ?: return
    try {
        val controller = WindowCompat.getInsetsController(window, view)
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    } catch (e: Throwable) {
        // ignore
    }
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/** Remembers where you stopped watching a video. */
object PositionStore {
    private fun sp(c: Context) = c.getSharedPreferences("versa_positions", Context.MODE_PRIVATE)

    private fun key(f: File) = "p_" + f.absolutePath.hashCode() + "_" + f.length()

    fun get(c: Context, f: File): Long = sp(c).getLong(key(f), 0L)

    fun put(c: Context, f: File, pos: Long, duration: Long) {
        val editor = sp(c).edit()
        if (pos < 5_000L || (duration > 0 && pos > duration - 5_000L)) editor.remove(key(f))
        else editor.putLong(key(f), pos)
        editor.apply()
    }
}
