package com.versa.files

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private class LoadedImage(val bitmap: Bitmap?, val drawable: Drawable?, val width: Int, val height: Int)

private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
    val m = Matrix()
    m.postRotate(degrees.toFloat())
    return try {
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    } catch (e: Throwable) {
        src
    }
}

private fun loadImage(file: File, maxPx: Int, rotation: Int): LoadedImage? {
    val ext = file.extension.lowercase()
    if (Build.VERSION.SDK_INT >= 28 && rotation == 0 && (ext == "gif" || ext == "webp" || ext == "avif")) {
        try {
            val src = ImageDecoder.createSource(file)
            val d = ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > maxPx) {
                    val f = maxPx.toFloat() / longest
                    decoder.setTargetSize(
                        maxOf(1, (info.size.width * f).toInt()),
                        maxOf(1, (info.size.height * f).toInt())
                    )
                }
            }
            if (d is AnimatedImageDrawable) {
                return LoadedImage(null, d, d.intrinsicWidth, d.intrinsicHeight)
            }
        } catch (e: Throwable) {
            // fall back to a still image
        }
    }
    val bmp = Thumbs.decodeImage(file, maxPx) ?: return null
    val out = if (rotation % 360 != 0) rotateBitmap(bmp, rotation) else bmp
    return LoadedImage(out, null, out.width, out.height)
}

private fun clampAxis(off: Float, scale: Float, box: Float, disp: Float): Float {
    val l0 = (box - disp) / 2f
    val scaled = scale * disp
    return if (scaled <= box) (box - scaled) / 2f - scale * l0
    else off.coerceIn(box - scale * (l0 + disp), -scale * l0)
}

private class ImageInfo(val rows: List<Pair<String, String>>, val lat: Float?, val lon: Float?)

private fun readInfo(file: File, binary: Boolean): ImageInfo {
    val rows = ArrayList<Pair<String, String>>()
    rows.add("Name" to file.name)
    rows.add("Path" to file.absolutePath)
    rows.add("Size" to formatSize(file.length(), binary))
    rows.add("Modified" to formatDate(file.lastModified()))
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, o)
    if (o.outWidth > 0) {
        val mp = o.outWidth.toDouble() * o.outHeight / 1_000_000.0
        rows.add("Dimensions" to "${o.outWidth} × ${o.outHeight}  (${"%.1f".format(mp)} MP)")
    }
    o.outMimeType?.let { rows.add("Type" to it) }
    var lat: Float? = null
    var lon: Float? = null
    try {
        val e = ExifInterface(file.absolutePath)
        val camera = listOfNotNull(
            e.getAttribute(ExifInterface.TAG_MAKE),
            e.getAttribute(ExifInterface.TAG_MODEL)
        ).joinToString(" ")
        if (camera.isNotBlank()) rows.add("Camera" to camera)
        e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { rows.add("Taken" to it) }
        e.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let {
            rows.add("Exposure" to if (it in 0.0..0.99) "1/${Math.round(1.0 / it)} s" else "$it s")
        }
        e.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { rows.add("Aperture" to "f/$it") }
        e.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { rows.add("ISO" to it) }
        e.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { rows.add("Focal length" to it) }
        e.getAttribute(ExifInterface.TAG_SOFTWARE)?.let { rows.add("Software" to it) }
        val ll = FloatArray(2)
        if (e.getLatLong(ll)) {
            lat = ll[0]
            lon = ll[1]
            rows.add("Location" to "%.5f, %.5f".format(ll[0], ll[1]))
        }
    } catch (t: Throwable) {
        // no EXIF data
    }
    return ImageInfo(rows, lat, lon)
}

@Composable
private fun ImagePage(
    file: File,
    rotation: Int,
    isCurrent: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onTap: () -> Unit,
    onDismissProgress: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var box by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(file) { mutableFloatStateOf(1f) }
    var offX by remember(file) { mutableFloatStateOf(0f) }
    var offY by remember(file) { mutableFloatStateOf(0f) }
    var dismissY by remember(file) { mutableFloatStateOf(0f) }
    var failed by remember(file) { mutableStateOf(false) }
    var wantDetail by remember(file) { mutableStateOf(false) }

    val base by produceState<LoadedImage?>(null, file, rotation) {
        val r = withContext(Dispatchers.IO) {
            try {
                loadImage(file, 2560, rotation)
            } catch (e: Throwable) {
                null
            }
        }
        value = r
        if (r == null) failed = true
    }
    val detail by produceState<Bitmap?>(null, file, rotation, wantDetail) {
        value = if (wantDetail) {
            withContext(Dispatchers.IO) {
                try {
                    val b = Thumbs.decodeImage(file, 4096)
                    if (b != null && rotation % 360 != 0) rotateBitmap(b, rotation) else b
                } catch (e: Throwable) {
                    null
                }
            }
        } else {
            null
        }
    }

    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            scale = 1f
            offX = 0f
            offY = 0f
            dismissY = 0f
        }
    }

    val img = base
    val bw = box.width.toFloat()
    val bh = box.height.toFloat()
    val fit = if (img != null && img.width > 0 && img.height > 0 && bw > 0f && bh > 0f) {
        minOf(bw / img.width, bh / img.height)
    } else {
        1f
    }
    val dispW = (img?.width ?: 0) * fit
    val dispH = (img?.height ?: 0) * fit

    fun transform(cx: Float, cy: Float, z: Float, dx: Float, dy: Float) {
        val ns = (scale * z).coerceIn(1f, 8f)
        val ratio = ns / scale
        scale = ns
        offX = clampAxis((offX - cx) * ratio + cx + dx, ns, bw, dispW)
        offY = clampAxis((offY - cy) * ratio + cy + dy, ns, bh, dispH)
        if (ns > 2f) wantDetail = true
        onZoomChanged(ns > 1.02f)
    }

    fun toggleZoom(c: Offset) {
        scope.launch {
            val s0 = scale
            val x0 = offX
            val y0 = offY
            val fill = if (dispW > 0f && dispH > 0f) maxOf(bw / dispW, bh / dispH) else 2f
            val target = if (s0 > 1.05f) 1f else minOf(3f, maxOf(2f, fill))
            val ratio = target / s0
            val x1 = clampAxis((x0 - c.x) * ratio + c.x, target, bw, dispW)
            val y1 = clampAxis((y0 - c.y) * ratio + c.y, target, bh, dispH)
            if (target > 2f) wantDetail = true
            animate(0f, 1f, animationSpec = tween(250)) { t, _ ->
                scale = s0 + (target - s0) * t
                offX = x0 + (x1 - x0) * t
                offY = y0 + (y1 - y0) * t
            }
            onZoomChanged(target > 1.02f)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(box, dispW, dispH) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = { toggleZoom(it) })
            }
            .pointerInput(box, dispW, dispH) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var mode = 0
                    var tdx = 0f
                    var tdy = 0f
                    val slop = viewConfiguration.touchSlop
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            mode = 1
                            val z = event.calculateZoom()
                            val pan = event.calculatePan()
                            val c = event.calculateCentroid(useCurrent = true)
                            transform(c.x, c.y, z, pan.x, pan.y)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (pressed.size == 1) {
                            val ch = pressed[0]
                            val d = ch.positionChange()
                            if (mode == 0) {
                                tdx += d.x
                                tdy += d.y
                                if (abs(tdx) > slop || abs(tdy) > slop) {
                                    mode = if (scale > 1.02f) 1 else if (abs(tdy) > abs(tdx) * 1.3f) 2 else 3
                                }
                            } else if (mode == 1) {
                                transform(ch.position.x, ch.position.y, 1f, d.x, d.y)
                                ch.consume()
                            } else if (mode == 2) {
                                dismissY += d.y
                                ch.consume()
                                onDismissProgress((abs(dismissY) / (bh / 3f)).coerceIn(0f, 1f))
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (mode == 2) {
                        val progress = abs(dismissY) / (bh / 3f)
                        if (progress > 0.35f) {
                            onDismiss()
                        } else {
                            scope.launch {
                                animate(dismissY, 0f, animationSpec = tween(180)) { v, _ ->
                                    dismissY = v
                                    onDismissProgress((abs(v) / (bh / 3f)).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val bitmap = detail ?: img?.bitmap
        val drawable = img?.drawable
        val layerMod = Modifier
            .fillMaxSize()
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = offX
                translationY = offY + dismissY
            }
        if (bitmap != null) {
            val ib = remember(bitmap) { bitmap.asImageBitmap() }
            Image(bitmap = ib, contentDescription = null, contentScale = ContentScale.Fit, modifier = layerMod)
        } else if (drawable != null) {
            AndroidView(
                factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                update = { iv ->
                    iv.setImageDrawable(drawable)
                    if (drawable is AnimatedImageDrawable) drawable.start()
                },
                modifier = layerMod
            )
        } else if (failed) {
            Text("Can't display this image", color = Color.White)
        } else {
            CircularProgressIndicator(color = Color.White)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ImageViewer(
    state: ViewerState,
    trashEnabled: Boolean,
    onClose: () -> Unit,
    onShare: (File) -> Unit,
    onDelete: (File) -> Unit,
    onOpenWith: (File) -> Unit,
    onEdit: (File) -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember { context.findActivity() }
    val scope = rememberCoroutineScope()
    val binary = LocalSettings.current.binaryUnits
    val pager = rememberPagerState(initialPage = state.index) { state.files.size }
    var uiVisible by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var showInfo by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var slideshow by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val rotations = remember { mutableStateMapOf<String, Int>() }
    val filmState = rememberLazyListState()
    BackHandler(onBack = onClose)
    val current = state.files.getOrNull(pager.currentPage)

    LaunchedEffect(uiVisible) { setImmersive(activity, view, !uiVisible) }
    DisposableEffect(Unit) { onDispose { setImmersive(activity, view, false) } }
    LaunchedEffect(pager.currentPage) {
        if (state.files.size > 1) filmState.animateScrollToItem(pager.currentPage)
    }
    LaunchedEffect(slideshow, pager.currentPage) {
        if (slideshow && state.files.size > 1) {
            delay(4000)
            pager.animateScrollToPage((pager.currentPage + 1) % state.files.size)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 1f - dragProgress * 0.85f))
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val f = state.files[page]
            ImagePage(
                file = f,
                rotation = rotations[f.absolutePath] ?: 0,
                isCurrent = page == pager.currentPage,
                onZoomChanged = { zoomed = it },
                onTap = { uiVisible = !uiVisible },
                onDismissProgress = { dragProgress = it },
                onDismiss = onClose
            )
        }

        AnimatedVisibility(
            visible = uiVisible && dragProgress == 0f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        current?.name ?: "",
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "${pager.currentPage + 1} / ${state.files.size}" + if (slideshow) "  ·  slideshow" else "",
                        color = Color(0xCCFFFFFF),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (current != null && current.extension.lowercase() != "gif") {
                    IconButton(onClick = { onEdit(current) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = Color.White)
                    }
                }
                IconButton(onClick = { if (current != null) onShare(current) }) {
                    Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Rotate left") },
                            onClick = {
                                menuOpen = false
                                current?.let { rotations[it.absolutePath] = ((rotations[it.absolutePath] ?: 0) + 270) % 360 }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Rotate right") },
                            onClick = {
                                menuOpen = false
                                current?.let { rotations[it.absolutePath] = ((rotations[it.absolutePath] ?: 0) + 90) % 360 }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (slideshow) "Stop slideshow" else "Start slideshow") },
                            onClick = {
                                menuOpen = false
                                slideshow = !slideshow
                                if (slideshow) uiVisible = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Open with…") },
                            onClick = {
                                menuOpen = false
                                current?.let { onOpenWith(it) }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Details") },
                            onClick = {
                                menuOpen = false
                                showInfo = true
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = uiVisible && dragProgress == 0f && state.files.size > 1,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            LazyRow(
                state = filmState,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .navigationBarsPadding()
                    .padding(vertical = 8.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)
            ) {
                itemsIndexed(state.files, key = { _, f -> f.absolutePath }) { i, f ->
                    val item = remember(f) { toItem(f) }
                    val isCur = i == pager.currentPage
                    Box(
                        Modifier
                            .then(
                                if (isCur) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                else Modifier
                            )
                            .padding(2.dp)
                            .clickable { scope.launch { pager.animateScrollToPage(i) } }
                    ) {
                        FileThumb(item, false, 56.dp)
                    }
                }
            }
        }
    }

    if (showInfo && current != null) {
        val info by produceState<ImageInfo?>(null, current) {
            value = withContext(Dispatchers.IO) { readInfo(current, binary) }
        }
        ModalBottomSheet(onDismissRequest = { showInfo = false }) {
            val i = info
            if (i == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(Modifier.padding(bottom = 24.dp)) {
                    itemsIndexed(i.rows) { _, row ->
                        WithDivider(start = 24.dp) {
Column(Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) {
                            Text(row.first, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(row.second, style = MaterialTheme.typography.bodyMedium)
                        }
}
                    }
                    if (i.lat != null && i.lon != null) {
                        item {
                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("geo:${i.lat},${i.lon}?q=${i.lat},${i.lon}"))
                                        )
                                    } catch (e: Exception) {
                                        // no maps app
                                    }
                                },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) { Text("Open location in Maps") }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && current != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (trashEnabled) "Move to trash" else "Delete permanently") },
            text = {
                Text(
                    if (trashEnabled) "Move ${current.name} to trash?"
                    else "Permanently delete ${current.name}? You can still undo for a few seconds."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(current)
                }) { Text(if (trashEnabled) "Move to trash" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}
