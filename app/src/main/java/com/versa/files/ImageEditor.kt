package com.versa.files

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private enum class EditTool { NONE, CROP, DRAW, TEXT, ADJUST }

private data class CropRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w: Float get() = r - l
    val h: Float get() = b - t
}

private data class EditText(
    val id: Int,
    val text: String,
    val x: Float,
    val y: Float,
    val size: Float,
    val color: Int
)

private val editPalette = listOf(
    Color.White, Color.Black, Color(0xFFF44336), Color(0xFFFF9800), Color(0xFFFFEB3B),
    Color(0xFF4CAF50), Color(0xFF00BCD4), Color(0xFF2196F3), Color(0xFFE91E63)
)

private const val MAX_EDGE = 3000

private fun fitMax(src: Bitmap, maxEdge: Int): Bitmap {
    val longest = max(src.width, src.height)
    if (longest <= maxEdge) return src
    val f = maxEdge.toFloat() / longest.toFloat()
    return Bitmap.createScaledBitmap(
        src,
        max(1, (src.width * f).toInt()),
        max(1, (src.height * f).toInt()),
        true
    )
}

private fun editable(src: Bitmap): Bitmap = src.copy(Bitmap.Config.ARGB_8888, true)

private fun adjustMatrix(brightness: Float, contrast: Float, saturation: Float): android.graphics.ColorMatrix {
    val cm = android.graphics.ColorMatrix()
    cm.setSaturation(saturation)
    val t = 128f * (1f - contrast) + brightness
    cm.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, t,
                0f, contrast, 0f, 0f, t,
                0f, 0f, contrast, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return cm
}

private fun textPaint(item: EditText, scale: Float): Paint {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = item.color
    p.textSize = item.size * scale
    p.typeface = Typeface.DEFAULT_BOLD
    p.setShadowLayer(item.size * scale * 0.06f + 0.5f, 0f, 0f, 0xCC000000.toInt())
    return p
}

private fun fitRatio(w: Float, h: Float, ratio: Float): CropRect {
    var cw = w
    var ch = cw / ratio
    if (ch > h) {
        ch = h
        cw = ch * ratio
    }
    val l = (w - cw) / 2f
    val t = (h - ch) / 2f
    return CropRect(l, t, l + cw, t + ch)
}

/**
 * 1..4 corners (TL, TR, BL, BR), 5..8 edges (L, R, T, B), 9 = move, 0 = nothing.
 * The nearest corner wins. The reach shrinks on a small box so its middle can still be dragged.
 */
private fun hitCrop(c: CropRect, p: Offset, reach: Float, lockRatio: Boolean): Int {
    val r = min(reach, max(min(c.w, c.h) / 3f, reach / 2f))
    val corners = listOf(Offset(c.l, c.t), Offset(c.r, c.t), Offset(c.l, c.b), Offset(c.r, c.b))
    val nearest = corners.indices.minByOrNull { (corners[it] - p).getDistance() } ?: 0
    if ((corners[nearest] - p).getDistance() <= r * 1.4f) return nearest + 1
    if (!lockRatio) {
        val inX = p.x > c.l && p.x < c.r
        val inY = p.y > c.t && p.y < c.b
        if (inY && abs(p.x - c.l) <= r) return 5
        if (inY && abs(p.x - c.r) <= r) return 6
        if (inX && abs(p.y - c.t) <= r) return 7
        if (inX && abs(p.y - c.b) <= r) return 8
    }
    if (p.x > c.l && p.x < c.r && p.y > c.t && p.y < c.b) return 9
    return 0
}

private fun dragCrop(
    c: CropRect,
    handle: Int,
    dx: Float,
    dy: Float,
    maxW: Float,
    maxH: Float,
    ratio: Float
): CropRect {
    val minS = min(32f, min(maxW, maxH))
    if (handle == 9) {
        val l = (c.l + dx).coerceIn(0f, max(0f, maxW - c.w))
        val t = (c.t + dy).coerceIn(0f, max(0f, maxH - c.h))
        return CropRect(l, t, l + c.w, t + c.h)
    }
    var l = c.l
    var t = c.t
    var r = c.r
    var b = c.b
    when (handle) {
        1 -> { l += dx; t += dy }
        2 -> { r += dx; t += dy }
        3 -> { l += dx; b += dy }
        4 -> { r += dx; b += dy }
        5 -> l += dx
        6 -> r += dx
        7 -> t += dy
        8 -> b += dy
    }
    if (ratio > 0f && handle in 1..4) {
        val left = handle == 1 || handle == 3
        val top = handle == 1 || handle == 2
        val ax = if (left) c.r else c.l
        val ay = if (top) c.b else c.t
        // Follow whichever direction the finger moved more, so vertical drags work too
        val growX = if (left) -dx else dx
        val growY = (if (top) -dy else dy) * ratio
        var nw = (c.w + if (abs(growX) > abs(growY)) growX else growY).coerceAtLeast(minS)
        var nh = nw / ratio
        val limW = if (left) ax else maxW - ax
        val limH = if (top) ay else maxH - ay
        if (nw > limW) {
            nw = limW
            nh = nw / ratio
        }
        if (nh > limH) {
            nh = limH
            nw = nh * ratio
        }
        val nl = if (left) ax - nw else ax
        val nt = if (top) ay - nh else ay
        return CropRect(nl, nt, nl + nw, nt + nh)
    }
    l = l.coerceIn(0f, max(0f, r - minS))
    r = r.coerceIn(l + minS, maxW)
    t = t.coerceIn(0f, max(0f, b - minS))
    b = b.coerceIn(t + minS, maxH)
    return CropRect(l, t, r, b)
}

@Suppress("DEPRECATION")
private fun writeEdited(bmp: Bitmap, src: File, overwrite: Boolean): File {
    val ext = src.extension.lowercase()
    val keep = ext == "jpg" || ext == "jpeg" || ext == "png" || ext == "webp"
    val outExt = if (keep) ext else "jpg"
    val dir = src.parentFile ?: throw IllegalStateException("No folder")
    val target = if (overwrite && keep) src
    else FileOps.uniqueFile(dir, src.nameWithoutExtension + "_edited." + outExt)
    val format = when (outExt) {
        "png" -> Bitmap.CompressFormat.PNG
        "webp" -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.JPEG
    }
    var data = bmp
    if (format == Bitmap.CompressFormat.JPEG && bmp.hasAlpha()) {
        data = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(data)
        c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(bmp, 0f, 0f, null)
    }
    val tmp = File(dir, ".edit_" + System.currentTimeMillis() + "." + outExt)
    FileOutputStream(tmp).use { out ->
        if (!data.compress(format, 95, out)) throw IllegalStateException("Could not encode image")
    }
    if (target.exists() && !target.delete()) {
        tmp.delete()
        throw IllegalStateException("Could not replace the original")
    }
    if (!tmp.renameTo(target)) {
        tmp.delete()
        throw IllegalStateException("Could not write the file")
    }
    return target
}

@Composable
private fun EditColorRow(selected: Color, onPick: (Color) -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        editPalette.forEach { c ->
            val on = c == selected
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(
                        if (on) 3.dp else 1.dp,
                        if (on) Color(0xFF90CAF9) else Color(0x66FFFFFF),
                        CircleShape
                    )
                    .clickable { onPick(c) }
            )
        }
    }
}

@Composable
private fun EditToolButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else Color.White
    Column(
        Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(84.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(file: File, onClose: () -> Unit, onSaved: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var base by remember { mutableStateOf<Bitmap?>(null) }
    val undo = remember { ArrayList<Bitmap>() }
    val redo = remember { ArrayList<Bitmap>() }
    var version by remember { mutableIntStateOf(0) }
    var dirty by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf(EditTool.NONE) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    var discardDialog by remember { mutableStateOf(false) }

    var cropWarning by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf<CropRect?>(null) }
    var ratio by remember { mutableFloatStateOf(0f) }

    var brushColor by remember { mutableStateOf(Color(0xFFF44336)) }
    var brush by remember { mutableFloatStateOf(8f) }
    val live = remember { mutableStateListOf<Offset>() }

    val texts = remember { mutableStateListOf<EditText>() }
    var selectedText by remember { mutableIntStateOf(-1) }
    var nextId by remember { mutableIntStateOf(1) }
    var textColor by remember { mutableStateOf(Color.White) }
    var textDialog by remember { mutableStateOf(false) }
    var textEditing by remember { mutableIntStateOf(-1) }
    var textDraft by remember { mutableStateOf("") }

    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(file) {
        val loaded = withContext(Dispatchers.IO) {
            try {
                Thumbs.decodeImage(file, MAX_EDGE)?.let { fitMax(it, MAX_EDGE) }
            } catch (e: Throwable) {
                null
            }
        }
        if (loaded == null) failed = true else base = loaded
    }

    fun push(nb: Bitmap) {
        base?.let { undo.add(it) }
        // Each step is a full copy of the picture, so limit the memory as well as the count
        while (undo.size > 1 && (undo.size > 6 || undo.sumOf { it.allocationByteCount.toLong() } > 96L * 1024 * 1024)) {
            undo.removeAt(0)
        }
        redo.clear()
        base = nb
        dirty = true
        version++
    }

    fun doUndo() {
        if (undo.isEmpty()) return
        base?.let { redo.add(it) }
        base = undo.removeAt(undo.lastIndex)
        dirty = true
        version++
    }

    fun doRedo() {
        if (redo.isEmpty()) return
        base?.let { undo.add(it) }
        base = redo.removeAt(redo.lastIndex)
        dirty = true
        version++
    }

    fun applyTexts() {
        val src = base ?: return
        if (texts.isEmpty()) return
        val out = editable(src)
        val c = android.graphics.Canvas(out)
        for (t in texts) c.drawText(t.text, t.x, t.y, textPaint(t, 1f))
        texts.clear()
        selectedText = -1
        push(out)
    }

    fun applyAdjust() {
        val src = base ?: return
        if (brightness == 0f && contrast == 1f && saturation == 1f) return
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = ColorMatrixColorFilter(adjustMatrix(brightness, contrast, saturation))
        android.graphics.Canvas(out).drawBitmap(src, 0f, 0f, p)
        brightness = 0f
        contrast = 1f
        saturation = 1f
        push(out)
    }

    fun commitPending() {
        applyTexts()
        applyAdjust()
    }

    fun applyCrop() {
        val src = base ?: return
        val c = crop ?: return
        val l = c.l.toInt().coerceIn(0, src.width - 1)
        val t = c.t.toInt().coerceIn(0, src.height - 1)
        val w = c.w.toInt().coerceIn(1, src.width - l)
        val h = c.h.toInt().coerceIn(1, src.height - t)
        tool = EditTool.NONE
        if (l == 0 && t == 0 && w == src.width && h == src.height) return
        push(Bitmap.createBitmap(src, l, t, w, h))
    }

    /** True when the crop box was changed but "Apply crop" wasn't pressed. */
    fun cropPending(): Boolean {
        val src = base ?: return false
        val c = crop ?: return false
        if (tool != EditTool.CROP) return false
        return c.l.toInt() > 0 || c.t.toInt() > 0 || c.w.toInt() < src.width || c.h.toInt() < src.height
    }

    fun transform(m: Matrix) {
        commitPending()
        val src = base ?: return
        push(Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true))
    }

    fun selectTool(t: EditTool) {
        if (tool != t) commitPending()
        tool = if (tool == t) EditTool.NONE else t
    }

    fun commitStroke() {
        val src = base
        if (src == null || live.isEmpty()) {
            live.clear()
            return
        }
        val out = editable(src)
        val c = android.graphics.Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = brushColor.toArgb()
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        val width = brush * max(src.width, src.height) / 800f
        if (live.size == 1) {
            p.style = Paint.Style.FILL
            c.drawCircle(live[0].x, live[0].y, width / 2f, p)
        } else {
            p.style = Paint.Style.STROKE
            p.strokeWidth = width
            val path = android.graphics.Path()
            path.moveTo(live[0].x, live[0].y)
            for (i in 1 until live.size) {
                val a = live[i - 1]
                val b = live[i]
                path.quadTo(a.x, a.y, (a.x + b.x) / 2f, (a.y + b.y) / 2f)
            }
            path.lineTo(live[live.size - 1].x, live[live.size - 1].y)
            c.drawPath(path, p)
        }
        live.clear()
        push(out)
    }

    fun doSave(overwrite: Boolean) {
        val bmpNow = base ?: return
        saving = true
        saveDialog = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    writeEdited(bmpNow, file, overwrite)
                } catch (e: Throwable) {
                    null
                }
            }
            saving = false
            if (result != null) {
                MediaScannerConnection.scanFile(context, arrayOf(result.absolutePath), null, null)
                onSaved(result)
            } else {
                saveError = true
            }
        }
    }

    fun leave() {
        if (dirty) discardDialog = true else onClose()
    }

    BackHandler {
        if (tool != EditTool.NONE) {
            texts.clear()
            selectedText = -1
            brightness = 0f
            contrast = 1f
            saturation = 1f
            live.clear()
            tool = EditTool.NONE
        } else {
            leave()
        }
    }

    LaunchedEffect(tool, version) {
        if (tool == EditTool.CROP) {
            base?.let {
                val full = CropRect(0f, 0f, it.width.toFloat(), it.height.toFloat())
                crop = if (ratio > 0f) fitRatio(full.w, full.h, ratio) else full
            }
        }
    }

    val canUndo = version.let { undo.isNotEmpty() }
    val canRedo = version.let { redo.isNotEmpty() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF101010))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { leave() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { doUndo() }, enabled = canUndo) {
                    Icon(
                        Icons.Default.Undo, contentDescription = "Undo",
                        tint = if (canUndo) Color.White else Color(0x55FFFFFF)
                    )
                }
                IconButton(onClick = { doRedo() }, enabled = canRedo) {
                    Icon(
                        Icons.Default.Redo, contentDescription = "Redo",
                        tint = if (canRedo) Color.White else Color(0x55FFFFFF)
                    )
                }
                Button(
                    onClick = {
                        if (cropPending()) {
                            cropWarning = true
                        } else {
                            commitPending()
                            saveDialog = true
                        }
                    },
                    enabled = (dirty || tool != EditTool.NONE) && !saving && base != null
                ) { Text("Save") }
                Spacer(Modifier.width(8.dp))
            }

            val bmp = base
            val density = LocalDensity.current
            // Room around the picture while cropping, so corners stay clear of the screen edges
            val inset = if (tool == EditTool.CROP) with(density) { 28.dp.toPx() } else 0f
            val reach = with(density) { 32.dp.toPx() }
            val scale = if (bmp != null && box.width > 0 && box.height > 0) {
                min(
                    (box.width - inset * 2f).coerceAtLeast(1f) / bmp.width,
                    (box.height - inset * 2f).coerceAtLeast(1f) / bmp.height
                )
            } else {
                1f
            }
            val ox = if (bmp != null) (box.width - bmp.width * scale) / 2f else 0f
            val oy = if (bmp != null) (box.height - bmp.height * scale) / 2f else 0f

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { box = it }
            ) {
                if (bmp != null && box.width > 0 && box.height > 0) {
                    val img = remember(bmp, version) { bmp.asImageBitmap() }
                    val filter = if (tool == EditTool.ADJUST) {
                        ColorFilter.colorMatrix(ColorMatrix(adjustMatrix(brightness, contrast, saturation).array))
                    } else {
                        null
                    }
                    fun toImg(p: Offset) = Offset((p.x - ox) / scale, (p.y - oy) / scale)
                    fun textAt(p: Offset): EditText? {
                        for (i in texts.indices.reversed()) {
                            val t = texts[i]
                            val w = textPaint(t, 1f).measureText(t.text)
                            val pad = 16f / scale
                            if (p.x >= t.x - pad && p.x <= t.x + w + pad &&
                                p.y >= t.y - t.size - pad && p.y <= t.y + t.size * 0.3f + pad
                            ) return t
                        }
                        return null
                    }

                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(tool, box, bmp) {
                                if (tool == EditTool.DRAW) {
                                    detectDragGestures(
                                        onDragStart = { p ->
                                            live.clear()
                                            live.add(toImg(p))
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            live.add(toImg(change.position))
                                        },
                                        onDragEnd = { commitStroke() },
                                        onDragCancel = { live.clear() }
                                    )
                                } else if (tool == EditTool.TEXT) {
                                    var moving = false
                                    detectDragGestures(
                                        onDragStart = { p ->
                                            val hit = textAt(toImg(p))
                                            moving = hit != null
                                            if (hit != null) selectedText = hit.id
                                        },
                                        onDrag = { change, drag ->
                                            change.consume()
                                            if (moving) {
                                                val idx = texts.indexOfFirst { it.id == selectedText }
                                                if (idx >= 0) {
                                                    val t = texts[idx]
                                                    texts[idx] = t.copy(
                                                        x = t.x + drag.x / scale,
                                                        y = t.y + drag.y / scale
                                                    )
                                                }
                                            }
                                        }
                                    )
                                } else if (tool == EditTool.CROP) {
                                    awaitEachGesture {
                                        // Picked from where the finger lands, not from where the drag is noticed
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val start = crop ?: return@awaitEachGesture
                                        val handle = hitCrop(start, toImg(down.position), reach / scale, ratio > 0f)
                                        if (handle == 0) return@awaitEachGesture
                                        down.consume()
                                        drag(down.id) { change ->
                                            change.consume()
                                            val moved = (change.position - down.position) / scale
                                            crop = dragCrop(
                                                start, handle, moved.x, moved.y,
                                                bmp.width.toFloat(), bmp.height.toFloat(), ratio
                                            )
                                        }
                                    }
                                }
                            }
                            .pointerInput(tool, box, bmp) {
                                if (tool == EditTool.DRAW) {
                                    detectTapGestures(onTap = { p ->
                                        live.clear()
                                        live.add(toImg(p))
                                        commitStroke()
                                    })
                                } else if (tool == EditTool.TEXT) {
                                    detectTapGestures(onTap = { p ->
                                        selectedText = textAt(toImg(p))?.id ?: -1
                                    })
                                }
                            }
                    ) {
                        val dw = bmp.width * scale
                        val dh = bmp.height * scale
                        drawImage(
                            img,
                            dstOffset = IntOffset(ox.toInt(), oy.toInt()),
                            dstSize = IntSize(dw.toInt(), dh.toInt()),
                            colorFilter = filter
                        )

                        if (tool == EditTool.DRAW && live.isNotEmpty()) {
                            val w = brush * max(bmp.width, bmp.height) / 800f * scale
                            if (live.size == 1) {
                                drawCircle(
                                    brushColor,
                                    radius = w / 2f,
                                    center = Offset(ox + live[0].x * scale, oy + live[0].y * scale)
                                )
                            } else {
                                val path = Path()
                                path.moveTo(ox + live[0].x * scale, oy + live[0].y * scale)
                                for (i in 1 until live.size) {
                                    path.lineTo(ox + live[i].x * scale, oy + live[i].y * scale)
                                }
                                drawPath(
                                    path, brushColor,
                                    style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }

                        if (texts.isNotEmpty()) {
                            drawIntoCanvas { canvas ->
                                for (t in texts) {
                                    canvas.nativeCanvas.drawText(
                                        t.text, ox + t.x * scale, oy + t.y * scale, textPaint(t, scale)
                                    )
                                }
                            }
                            val sel = texts.firstOrNull { it.id == selectedText }
                            if (sel != null && tool == EditTool.TEXT) {
                                val w = textPaint(sel, scale).measureText(sel.text)
                                drawRect(
                                    Color(0xFF90CAF9),
                                    topLeft = Offset(ox + sel.x * scale - 6f, oy + (sel.y - sel.size) * scale - 6f),
                                    size = Size(w + 12f, sel.size * 1.3f * scale + 12f),
                                    style = Stroke(width = 2f)
                                )
                            }
                        }

                        val c = crop
                        if (tool == EditTool.CROP && c != null) {
                            val l = ox + c.l * scale
                            val t = oy + c.t * scale
                            val r = ox + c.r * scale
                            val b = oy + c.b * scale
                            val dim = Color(0x99000000)
                            drawRect(dim, Offset(ox, oy), Size(dw, t - oy))
                            drawRect(dim, Offset(ox, b), Size(dw, oy + dh - b))
                            drawRect(dim, Offset(ox, t), Size(l - ox, b - t))
                            drawRect(dim, Offset(r, t), Size(ox + dw - r, b - t))
                            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 3f))
                            val gridColor = Color(0x88FFFFFF)
                            for (i in 1..2) {
                                val gx = l + (r - l) * i / 3f
                                val gy = t + (b - t) * i / 3f
                                drawLine(gridColor, Offset(gx, t), Offset(gx, b), strokeWidth = 1f)
                                drawLine(gridColor, Offset(l, gy), Offset(r, gy), strokeWidth = 1f)
                            }
                            // Thick L-shaped corners, plus a bar on each side when the shape is free
                            val thick = 5.dp.toPx()
                            val half = thick / 2f
                            val lx = min(24.dp.toPx(), (r - l) / 3f)
                            val ly = min(24.dp.toPx(), (b - t) / 3f)
                            fun mark(x1: Float, y1: Float, x2: Float, y2: Float) =
                                drawLine(Color.White, Offset(x1, y1), Offset(x2, y2), strokeWidth = thick)
                            mark(l - thick, t - half, l + lx, t - half)
                            mark(l - half, t - thick, l - half, t + ly)
                            mark(r - lx, t - half, r + thick, t - half)
                            mark(r + half, t - thick, r + half, t + ly)
                            mark(l - thick, b + half, l + lx, b + half)
                            mark(l - half, b - ly, l - half, b + thick)
                            mark(r - lx, b + half, r + thick, b + half)
                            mark(r + half, b - ly, r + half, b + thick)
                            if (ratio <= 0f) {
                                val mx = (l + r) / 2f
                                val my = (t + b) / 2f
                                mark(mx - lx / 2f, t - half, mx + lx / 2f, t - half)
                                mark(mx - lx / 2f, b + half, mx + lx / 2f, b + half)
                                mark(l - half, my - ly / 2f, l - half, my + ly / 2f)
                                mark(r + half, my - ly / 2f, r + half, my + ly / 2f)
                            }
                        }
                    }
                } else if (failed) {
                    Text(
                        "Can't open this image for editing",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                }
                if (saving) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(0x88000000)),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(color = Color.White) }
                }
            }

            // options for the active tool
            when (tool) {
                EditTool.CROP -> {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val options = listOf(
                                "Free" to 0f, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f,
                                "16:9" to 16f / 9f, "9:16" to 9f / 16f
                            )
                            options.forEach { (label, r) ->
                                FilterChip(
                                    selected = ratio == r,
                                    onClick = {
                                        ratio = r
                                        val b = base
                                        if (b != null) {
                                            crop = if (r > 0f) fitRatio(b.width.toFloat(), b.height.toFloat(), r)
                                            else CropRect(0f, 0f, b.width.toFloat(), b.height.toFloat())
                                        }
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { tool = EditTool.NONE }) { Text("Cancel") }
                            TextButton(onClick = { applyCrop() }) { Text("Apply crop") }
                        }
                    }
                }
                EditTool.DRAW -> {
                    Column(Modifier.fillMaxWidth()) {
                        EditColorRow(brushColor) { brushColor = it }
                        LabeledSlider("Brush size", brush, 1f..40f) { brush = it }
                    }
                }
                EditTool.TEXT -> {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = {
                                textEditing = -1
                                textDraft = ""
                                textDialog = true
                            }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Add text")
                            }
                            val sel = texts.firstOrNull { it.id == selectedText }
                            if (sel != null) {
                                TextButton(onClick = {
                                    textEditing = sel.id
                                    textDraft = sel.text
                                    textDialog = true
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit")
                                }
                                TextButton(onClick = {
                                    texts.removeAll { it.id == sel.id }
                                    selectedText = -1
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = {
                                applyTexts()
                                tool = EditTool.NONE
                            }, enabled = texts.isNotEmpty()) { Text("Apply") }
                        }
                        val sel = texts.firstOrNull { it.id == selectedText }
                        val longest = bmp?.let { max(it.width, it.height) } ?: 1000
                        EditColorRow(if (sel != null) Color(sel.color) else textColor) { c ->
                            textColor = c
                            val idx = texts.indexOfFirst { it.id == selectedText }
                            if (idx >= 0) texts[idx] = texts[idx].copy(color = c.toArgb())
                        }
                        LabeledSlider(
                            "Text size",
                            if (sel != null) sel.size / longest else 0.08f,
                            0.02f..0.30f
                        ) { v ->
                            val idx = texts.indexOfFirst { it.id == selectedText }
                            if (idx >= 0) texts[idx] = texts[idx].copy(size = v * longest)
                        }
                        if (texts.isEmpty()) {
                            Text(
                                "Tap Add text, then drag it where you want it.",
                                color = Color(0xCCFFFFFF),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                EditTool.ADJUST -> {
                    Column(Modifier.fillMaxWidth()) {
                        LabeledSlider("Brightness", brightness, -100f..100f) { brightness = it }
                        LabeledSlider("Contrast", contrast, 0.5f..1.5f) { contrast = it }
                        LabeledSlider("Saturation", saturation, 0f..2f) { saturation = it }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                brightness = 0f
                                contrast = 1f
                                saturation = 1f
                            }) { Text("Reset") }
                            TextButton(onClick = {
                                applyAdjust()
                                tool = EditTool.NONE
                            }) { Text("Apply") }
                        }
                    }
                }
                EditTool.NONE -> {}
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.Center
            ) {
                EditToolButton(Icons.Default.Crop, "Crop", tool == EditTool.CROP) { selectTool(EditTool.CROP) }
                EditToolButton(Icons.Default.Brush, "Draw", tool == EditTool.DRAW) { selectTool(EditTool.DRAW) }
                EditToolButton(Icons.Default.TextFields, "Text", tool == EditTool.TEXT) { selectTool(EditTool.TEXT) }
                EditToolButton(Icons.Default.Tune, "Adjust", tool == EditTool.ADJUST) { selectTool(EditTool.ADJUST) }
                EditToolButton(Icons.Default.RotateLeft, "Rotate L", false) {
                    transform(Matrix().apply { postRotate(-90f) })
                }
                EditToolButton(Icons.Default.RotateRight, "Rotate R", false) {
                    transform(Matrix().apply { postRotate(90f) })
                }
                EditToolButton(Icons.Default.Flip, "Flip", false) {
                    transform(Matrix().apply { postScale(-1f, 1f) })
                }
            }
        }
    }

    if (textDialog) {
        AlertDialog(
            onDismissRequest = { textDialog = false },
            title = { Text(if (textEditing >= 0) "Edit text" else "Add text") },
            text = {
                OutlinedTextField(
                    value = textDraft,
                    onValueChange = { textDraft = it },
                    singleLine = true,
                    label = { Text("Text") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = textDraft.isNotBlank(),
                    onClick = {
                        val b = base
                        if (textEditing >= 0) {
                            val idx = texts.indexOfFirst { it.id == textEditing }
                            if (idx >= 0) texts[idx] = texts[idx].copy(text = textDraft)
                        } else if (b != null) {
                            val size = max(b.width, b.height) / 12f
                            val item = EditText(nextId++, textDraft, 0f, b.height / 2f, size, textColor.toArgb())
                            val w = textPaint(item, 1f).measureText(item.text)
                            val placed = item.copy(x = ((b.width - w) / 2f).coerceAtLeast(0f))
                            texts.add(placed)
                            selectedText = placed.id
                        }
                        textDialog = false
                    }
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { textDialog = false }) { Text("Cancel") } }
        )
    }

    if (cropWarning) {
        AlertDialog(
            onDismissRequest = { cropWarning = false },
            title = { Text("Crop not applied") },
            text = { Text("You moved the crop box but didn't apply it. Apply it before saving?") },
            confirmButton = {
                TextButton(onClick = {
                    cropWarning = false
                    applyCrop()
                    saveDialog = true
                }) { Text("Apply crop") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        cropWarning = false
                        tool = EditTool.NONE
                        saveDialog = true
                    }) { Text("Save uncropped") }
                    TextButton(onClick = { cropWarning = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (saveDialog) {
        val ext = file.extension.lowercase()
        val canReplace = ext == "jpg" || ext == "jpeg" || ext == "png" || ext == "webp"
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Save image") },
            text = {
                Text(
                    if (canReplace) "Save as a new copy, or replace the original file?"
                    else "Save as a new JPEG copy. The original stays untouched."
                )
            },
            confirmButton = {
                TextButton(onClick = { doSave(false) }) { Text("Save copy") }
            },
            dismissButton = {
                Row {
                    if (canReplace) {
                        TextButton(onClick = { doSave(true) }) { Text("Replace original") }
                    }
                    TextButton(onClick = { saveDialog = false }) { Text("Cancel") }
                }
            }
        )
    }

    if (discardDialog) {
        AlertDialog(
            onDismissRequest = { discardDialog = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits have not been saved.") },
            confirmButton = {
                TextButton(onClick = {
                    discardDialog = false
                    onClose()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { discardDialog = false }) { Text("Keep editing") } }
        )
    }

    if (saveError) {
        AlertDialog(
            onDismissRequest = { saveError = false },
            title = { Text("Could not save") },
            text = { Text("The image could not be written. Check the folder is writable and there is free space.") },
            confirmButton = { TextButton(onClick = { saveError = false }) { Text("OK") } }
        )
    }
}
