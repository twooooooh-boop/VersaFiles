package com.versa.files

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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

private enum class ToastKind { ERROR, SUCCESS, INFO }

/** Picks the icon and colour from the wording, so callers need no changes. */
private fun toastKind(message: String): ToastKind {
    val m = message.lowercase()
    val errors = listOf("fail", "could not", "couldn't", "error", "invalid")
    val successes = listOf(
        "saved", "restored", "copied", "exported", "moved",
        "created", "extracted", "compressed", "deleted", "renamed"
    )
    return when {
        errors.any { m.contains(it) } -> ToastKind.ERROR
        successes.any { m.contains(it) } -> ToastKind.SUCCESS
        else -> ToastKind.INFO
    }
}

/**
 * The one place every in-app message is drawn. It slides up and fades in, and can be flicked or
 * dragged sideways, left or right, to remove it.
 */
@Composable
fun SwipeSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        key(data) { SwipeSnackbar(data) }
    }
}

@Composable
fun SwipeSnackbar(data: SnackbarData) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val offsetX = remember { Animatable(0f) }
    val slideY = remember { Animatable(0f) }
    val fadeIn = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(data) {
        slideY.snapTo(with(density) { 24.dp.toPx() })
        fadeIn.snapTo(0f)
        launch { fadeIn.animateTo(1f, tween(260)) }
        slideY.animateTo(0f, tween(260))
    }

    fun settle() {
        scope.launch {
            if (Math.abs(offsetX.value) > width / 3f) {
                val target = if (offsetX.value > 0f) width else -width
                offsetX.animateTo(target, tween(140))
                data.dismiss()
            } else {
                offsetX.animateTo(0f, tween(160))
            }
        }
    }

    Box(
        Modifier
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationX = offsetX.value
                translationY = slideY.value
                alpha = fadeIn.value * (1f - Math.abs(offsetX.value) / width).coerceIn(0f, 1f)
            }
            .pointerInput(data) {
                detectHorizontalDragGestures(
                    onDragEnd = { settle() },
                    onDragCancel = { settle() }
                ) { change, dragAmount ->
                    change.consume()
                    scope.launch { offsetX.snapTo(offsetX.value + dragAmount) }
                }
            }
    ) {
        ToastCard(data)
    }
}

@Composable
private fun ToastCard(data: SnackbarData) {
    val message = data.visuals.message
    val action = data.visuals.actionLabel
    val scheme = MaterialTheme.colorScheme
    val kind = toastKind(message)
    val icon = when (kind) {
        ToastKind.ERROR -> Icons.Filled.Warning
        ToastKind.SUCCESS -> Icons.Filled.CheckCircle
        ToastKind.INFO -> Icons.Filled.Info
    }
    val tint = when (kind) {
        ToastKind.ERROR -> Color(0xFFE5534B)
        ToastKind.SUCCESS -> Color(0xFF2E9E5B)
        ToastKind.INFO -> scheme.inversePrimary
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.inverseSurface.copy(alpha = 0.88f),
        contentColor = scheme.inverseOnSurface,
        shadowElevation = 4.dp,
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 420.dp)
    ) {
        Row(
            Modifier
                .padding(
                    start = 14.dp,
                    end = if (action != null) 6.dp else 16.dp,
                    top = 6.dp,
                    bottom = 6.dp
                )
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (action != null) {
                androidx.compose.material3.TextButton(onClick = { data.performAction() }) {
                    Text(action, color = scheme.inversePrimary)
                }
            }
        }
    }
}
