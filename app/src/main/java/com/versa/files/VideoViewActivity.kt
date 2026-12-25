package com.versa.files

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import java.io.File

/** Plays a video another app hands over ("Open with"). The link is enough, no storage access needed. */
class VideoViewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(applicationContext)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val state = ViewerState(listOf(File(displayName(uri))), 0)
        val settings = Prefs(applicationContext).loadSettings()
        setContent {
            VersaTheme(settings) {
                VideoPlayerScreen(state = state, onClose = { finish() }, onFallback = {}, external = uri)
            }
        }
    }

    /** Pause when the person leaves, unlike music there is nothing to keep playing. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) player?.pause()
    }

    var player: androidx.media3.common.Player? = null

    private fun displayName(uri: Uri): String {
        val name = try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
    }
}
