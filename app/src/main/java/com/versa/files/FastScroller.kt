package com.versa.files

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How big the thumb is (share of the track) and where it sits (0 = top, 1 = bottom). */
class ThumbMetrics(val sizeFrac: Float, val posFrac: Float)

/**
 * The shared part: fades the thumb in and out, draws it over the content and handles touches
 * in a thin zone on the right edge. Taps anywhere else pass through to the list.
 */
@Composable
private fun thumbModifier(
    scrolling: Boolean,
    metrics: (Float) -> ThumbMetrics?,
    jump: (Float) -> Unit
): Modifier {
    val alpha = remember { Animatable(0f) }
    val dragging = remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onSurface
    val metricsNow = rememberUpdatedState(metrics)
    val jumpNow = rememberUpdatedState(jump)

    LaunchedEffect(scrolling, dragging.value) {
        if (scrolling || dragging.value) {
            alpha.animateTo(1f, tween(150))
        } else {
            delay(700)
            alpha.animateTo(0f, tween(900))
        }
    }

    return Modifier
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val zone = 36.dp.toPx()
                val height = size.height.toFloat()
                val active = alpha.value >= 0.3f &&
                    down.position.x >= size.width - zone &&
                    metricsNow.value(height) != null
                if (!active) return@awaitEachGesture
                down.consume()
                dragging.value = true
                jumpNow.value((down.position.y / height).coerceIn(0f, 1f))
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    jumpNow.value((change.position.y / height).coerceIn(0f, 1f))
                }
                dragging.value = false
            }
        }
        .drawWithContent {
            drawContent()
            val a = alpha.value
            if (a > 0.01f) {
                val m = metricsNow.value(size.height)
                if (m != null) {
                    val w = 4.dp.toPx()
                    val inset = 3.dp.toPx()
                    val h = (m.sizeFrac * size.height).coerceAtLeast(32.dp.toPx()).coerceAtMost(size.height)
                    val top = m.posFrac.coerceIn(0f, 1f) * (size.height - h)
                    drawRoundRect(
                        color = color.copy(alpha = 0.38f * a),
                        topLeft = Offset(size.width - inset - w, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(w / 2f, w / 2f)
                    )
                }
            }
        }
}

/** For columns that use verticalScroll. Put this before verticalScroll and padding after it. */
fun Modifier.thumbFor(state: ScrollState): Modifier = composed {
    thumbModifier(
        scrolling = state.isScrollInProgress,
        metrics = { viewport ->
            if (state.maxValue <= 0 || viewport <= 0f) {
                null
            } else {
                val content = viewport + state.maxValue
                ThumbMetrics(viewport / content, state.value.toFloat() / state.maxValue.toFloat())
            }
        },
        jump = { f -> state.dispatchRawDelta(f * state.maxValue - state.value) }
    )
}

/** verticalScroll with the thumb. */
fun Modifier.thumbScroll(): Modifier = composed {
    val s = rememberScrollState()
    Modifier.thumbFor(s).verticalScroll(s)
}

/** For LazyColumn. The length is estimated from the average size of the visible items. */
fun Modifier.thumbFor(state: LazyListState): Modifier = composed {
    val scope = rememberCoroutineScope()
    val job = remember { arrayOfNulls<Job>(1) }
    thumbModifier(
        scrolling = state.isScrollInProgress,
        metrics = { _ ->
            val info = state.layoutInfo
            val total = info.totalItemsCount
            val vis = info.visibleItemsInfo
            if (total == 0 || vis.isEmpty() || (!state.canScrollForward && !state.canScrollBackward)) {
                null
            } else {
                val avg = vis.sumOf { it.size }.toFloat() / vis.size
                val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
                val content = (avg * total).coerceAtLeast(viewport)
                val scrolled = state.firstVisibleItemIndex * avg + state.firstVisibleItemScrollOffset
                ThumbMetrics(
                    viewport / content,
                    scrolled / (content - viewport).coerceAtLeast(1f)
                )
            }
        },
        jump = { f ->
            val n = state.layoutInfo.totalItemsCount
            if (n > 0) {
                job[0]?.cancel()
                job[0] = scope.launch { state.scrollToItem((f * (n - 1)).toInt().coerceIn(0, n - 1)) }
            }
        }
    )
}

/** For LazyVerticalGrid: works in rows, so the thumb follows rows and not single items. */
fun Modifier.thumbFor(state: LazyGridState): Modifier = composed {
    val scope = rememberCoroutineScope()
    val job = remember { arrayOfNulls<Job>(1) }
    thumbModifier(
        scrolling = state.isScrollInProgress,
        metrics = { _ ->
            val info = state.layoutInfo
            val total = info.totalItemsCount
            val vis = info.visibleItemsInfo
            if (total == 0 || vis.isEmpty() || (!state.canScrollForward && !state.canScrollBackward)) {
                null
            } else {
                val cols = (vis.maxOf { it.column } + 1).coerceAtLeast(1)
                val rows = (total + cols - 1) / cols
                val avg = vis.sumOf { it.size.height }.toFloat() / vis.size
                val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
                val content = (avg * rows).coerceAtLeast(viewport)
                val scrolled = (state.firstVisibleItemIndex / cols) * avg + state.firstVisibleItemScrollOffset
                ThumbMetrics(
                    viewport / content,
                    scrolled / (content - viewport).coerceAtLeast(1f)
                )
            }
        },
        jump = { f ->
            val n = state.layoutInfo.totalItemsCount
            val cols = (state.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
            if (n > 0) {
                val rows = (n + cols - 1) / cols
                job[0]?.cancel()
                job[0] = scope.launch {
                    state.scrollToItem(((f * (rows - 1)).toInt() * cols).coerceIn(0, n - 1))
                }
            }
        }
    )
}
