package com.versa.files

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * One place for every short message the app shows. Messages go to the in-app snackbar
 * (which can be swiped away). Only when no screen is showing it falls back to a system toast.
 */
object AppToast {
    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val messages: SharedFlow<String> = _messages

    @Volatile
    var hostActive: Boolean = false

    fun show(context: Context, text: String) {
        if (hostActive && _messages.tryEmit(text)) return
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
        }
    }
}
