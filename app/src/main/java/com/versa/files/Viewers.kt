package com.versa.files

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

private class PdfHolder(private val file: File) {
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val mutex = Mutex()

    suspend fun open(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val d = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd = d
                val r = PdfRenderer(d)
                renderer = r
                r.pageCount
            } catch (e: Throwable) {
                0
            }
        }
    }

    suspend fun render(index: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = renderer
            if (r == null || index >= r.pageCount) {
                null
            } else {
                try {
                    val page = r.openPage(index)
                    try {
                        // Very tall pages are rendered narrower, to stay within 16 million pixels
                        val ratio = page.height.toDouble() / page.width
                        val w = minOf(width.toDouble(), sqrt(16_000_000 / ratio)).toInt().coerceAtLeast(1)
                        val h = (w * ratio).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    } finally {
                        page.close()
                    }
                } catch (e: Throwable) {
                    null
                }
            }
        }
    }

    fun close() {
        try {
            renderer?.close()
            pfd?.close()
        } catch (e: Throwable) {
            // ignore
        }
        renderer = null
        pfd = null
    }
}

private val invertFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

@Composable
private fun PdfPageView(holder: PdfHolder, index: Int, renderW: Int, dark: Boolean) {
    val bmp by produceState<Bitmap?>(null, holder, index, renderW) {
        delay(80)
        val r = holder.render(index, renderW)
        if (r != null) value = r
    }
    val b = bmp
    if (b == null) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.707f)
                .padding(vertical = 4.dp)
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
    } else {
        val image = remember(b) { b.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            colorFilter = if (dark) invertFilter else null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        )
    }
}

@Composable
fun PdfViewerScreen(file: File, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val holder = remember(file) { PdfHolder(file) }
    DisposableEffect(holder) { onDispose { holder.close() } }
    val pageCount by produceState(-1, holder) { value = holder.open() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var dark by remember { mutableStateOf(false) }
    var showJump by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val hs = rememberScrollState()
    val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF424242))
    ) {
        val viewW = constraints.maxWidth
        if (pageCount < 0) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else if (pageCount == 0) {
            Text("Can't open this PDF", color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else {
            val renderW = (((viewW * zoom * 1.4f).toInt() / 128) * 128).coerceIn(256, 3000)
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { zoom = if (zoom > 1.1f) 1f else 2f })
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    val z = event.calculateZoom()
                                    if (z != 1f) {
                                        zoom = (zoom * z).coerceIn(1f, 4f)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                    .horizontalScroll(hs)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .width(with(density) { (viewW * zoom).toDp() })
                        .fillMaxHeight()
                ) {
                    item { androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 64.dp)) }
                    items(pageCount) { index -> PdfPageView(holder, index, renderW, dark) }
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .clickable {
                        jumpText = ""
                        showJump = true
                    },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xCC000000)
            ) {
                Text(
                    "$currentPage / $pageCount",
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0x88000000))
                .statusBarsPadding()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                file.name,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { dark = !dark }) {
                Icon(
                    Icons.Default.DarkMode,
                    contentDescription = "Dark pages",
                    tint = if (dark) MaterialTheme.colorScheme.primary else Color.White
                )
            }
        }
    }

    if (showJump) {
        AlertDialog(
            onDismissRequest = { showJump = false },
            title = { Text("Go to page") },
            text = {
                OutlinedTextField(
                    value = jumpText,
                    onValueChange = { jumpText = it.filter { c -> c.isDigit() }.take(5) },
                    singleLine = true,
                    label = { Text("Page 1 to $pageCount") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = jumpText.toIntOrNull()
                    if (n != null && pageCount > 0) {
                        scope.launch { listState.scrollToItem(n.coerceIn(1, pageCount)) }
                    }
                    showJump = false
                }) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showJump = false }) { Text("Cancel") } }
        )
    }
}
