package com.versa.files

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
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

/**
 * The one place every in-app message is drawn. Any message, whatever created it (deleted, created,
 * compressed, extracted, copied...), can be flicked or dragged sideways, left or right, to remove it.
 */
@Composable
fun SwipeSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        key(data) { SwipeAwayMessage(data) }
    }
}

@Composable
private fun SwipeAwayMessage(data: SnackbarData) {
    var x by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    Box(
        Modifier
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationX = x
                alpha = (1f - Math.abs(x) / width).coerceIn(0f, 1f)
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta -> x += delta },
                onDragStopped = { velocity ->
                    val far = Math.abs(x) > width * 0.25f || Math.abs(velocity) > 1000f
                    if (far) {
                        val dir = if (Math.abs(x) > 1f) Math.signum(x) else Math.signum(velocity)
                        animate(x, dir * width, animationSpec = tween(140)) { v, _ -> x = v }
                        data.dismiss()
                    } else {
                        animate(x, 0f, animationSpec = tween(140)) { v, _ -> x = v }
                    }
                }
            )
    ) {
        Snackbar(data)
    }
}
