package com.versa.files

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

private val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private data class TrackOpt(val label: String, val group: Tracks.Group, val index: Int, val selected: Boolean)

private fun trackOptions(tracks: Tracks, type: Int): List<TrackOpt> {
    val out = ArrayList<TrackOpt>()
    var n = 1
    for (g in tracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            val f = g.getTrackFormat(i)
            val lang = f.language?.takeIf { it != "und" }?.let { Locale(it).displayLanguage }
            val extra = if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) "${f.channelCount} ch" else null
            val label = listOfNotNull(f.label, lang, extra).distinct().joinToString(" · ")
                .ifEmpty { "Track $n" }
            out.add(TrackOpt(label, g, i, g.isTrackSelected(i)))
            n++
        }
    }
    return out
}

private fun subtitleConfigs(f: File): List<MediaItem.SubtitleConfiguration> {
    val dir = f.parentFile ?: return emptyList()
    val base = f.nameWithoutExtension
    val files = dir.listFiles() ?: return emptyList()
    val out = ArrayList<MediaItem.SubtitleConfiguration>()
    for (s in files.sortedBy { it.name }) {
        val ext = s.extension.lowercase()
        val mime = when (ext) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> null
        } ?: continue
        if (!s.nameWithoutExtension.startsWith(base)) continue
        val tag = s.nameWithoutExtension.removePrefix(base).trim('.', ' ', '_', '-')
        val lang = if (tag.length in 2..3) tag else null
        out.add(
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(s))
                .setMimeType(mime)
                .setLanguage(lang)
                .setLabel(s.name)
                .setSelectionFlags(if (out.isEmpty()) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        )
    }
    return out
}

private fun videoItem(f: File): MediaItem =
    MediaItem.Builder()
        .setUri(Uri.fromFile(f))
        .setMediaId(f.absolutePath)
        .setSubtitleConfigurations(subtitleConfigs(f))
        .build()

@Composable
private fun SeekBar(position: androidx.compose.runtime.State<Long>, duration: Long, onSeek: (Long) -> Unit) {
    var seeking by remember { mutableStateOf<Long?>(null) }
    val pos = seeking ?: position.value
    val max = maxOf(1f, duration.toFloat())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(pos), color = Color.White, style = MaterialTheme.typography.labelMedium)
        Slider(
            value = pos.toFloat().coerceIn(0f, max),
            onValueChange = { seeking = it.toLong() },
            onValueChangeFinished = {
                seeking?.let(onSeek)
                seeking = null
            },
            valueRange = 0f..max,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
        )
        Text(formatTime(duration), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun VideoPlayerScreen(state: ViewerState, onClose: () -> Unit, onFallback: (File) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember { context.findActivity() }
    val exo = remember { MediaEngine.player(context) }
    BackHandler(onBack = onClose)

    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    // Read only by the seek bar, so the rest of the screen is not redrawn on every tick
    val posState = remember { mutableLongStateOf(0L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var duration by remember { mutableLongStateOf(0L) }
    var currentIndex by remember { mutableIntStateOf(state.index) }
    var speed by remember { mutableFloatStateOf(1f) }
    var boosted by remember { mutableStateOf(false) }
    var resize by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var repeatOne by remember { mutableStateOf(false) }
    var orient by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var showTracks by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var seekingPos by remember { mutableStateOf<Long?>(null) }

    fun savePosition() {
        val f = state.files.getOrNull(currentIndex) ?: return
        PositionStore.put(context, f, exo.currentPosition, exo.duration)
    }

    fun currentBrightness(): Float {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        return if (cur < 0f) 0.5f else cur
    }

    fun setBrightness(v: Float) {
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = v
        w.attributes = lp
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    DisposableEffect(state) {
        MediaEngine.stopAudio(context)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    duration = exo.duration.coerceAtLeast(0L)
                    errorMsg = null
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentIndex = exo.currentMediaItemIndex
                duration = exo.duration.coerceAtLeast(0L)
                errorMsg = null
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onPlayerError(error: PlaybackException) {
                // Stay in the player and explain, instead of jumping to another app
                errorMsg = error.errorCodeName
                buffering = false
            }
        }
        exo.addListener(listener)
        // Jumping by 10 s or dragging the bar lands on the nearest keyframe, which is much faster
        exo.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        view.keepScreenOn = true
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        onDispose {
            savePosition()
            exo.removeListener(listener)
            exo.setSeekParameters(SeekParameters.DEFAULT)
            exo.stop()
            exo.clearMediaItems()
            exo.setPlaybackSpeed(1f)
            exo.repeatMode = Player.REPEAT_MODE_OFF
            view.keepScreenOn = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            setImmersive(activity, view, false)
            val w = activity?.window
            if (w != null) {
                val lp = w.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = lp
            }
        }
    }

    LaunchedEffect(state) {
        val items = withContext(Dispatchers.IO) { state.files.map { videoItem(it) } }
        val start = state.index.coerceIn(0, items.lastIndex)
        val resume = PositionStore.get(context, state.files[start])
        exo.setMediaItems(items, start, if (resume > 0L) resume else C.TIME_UNSET)
        exo.prepare()
        exo.playWhenReady = true
    }

    // The position is only polled while the controls are on screen
    LaunchedEffect(exo, controlsVisible) {
        while (controlsVisible) {
            posState.longValue = exo.currentPosition
            val d = exo.duration
            if (d > 0L && d != duration) duration = d
            delay(250)
        }
    }
    LaunchedEffect(exo) {
        while (true) {
            delay(5000)
            if (exo.isPlaying) savePosition()
        }
    }

    LaunchedEffect(repeatOne) {
        exo.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }
    LaunchedEffect(orient) {
        activity?.requestedOrientation = when (orient) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
        }
    }
    LaunchedEffect(controlsVisible) { setImmersive(activity, view, !controlsVisible) }
    LaunchedEffect(controlsVisible, isPlaying, showTracks, speedMenu, hint) {
        if (controlsVisible && isPlaying && !showTracks && !speedMenu) {
            delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(hint) {
        if (hint != null && !boosted) {
            delay(900)
            hint = null
        }
    }

    val gestures = Modifier
        .pointerInput(locked) {
            detectTapGestures(
                onPress = {
                    tryAwaitRelease()
                    if (boosted) {
                        exo.setPlaybackSpeed(speed)
                        boosted = false
                        hint = null
                    }
                },
                onLongPress = {
                    if (!locked) {
                        boosted = true
                        exo.setPlaybackSpeed(2f)
                        hint = "2× speed"
                    }
                },
                onTap = { controlsVisible = !controlsVisible },
                onDoubleTap = { o ->
                    if (!locked) {
                        val w = size.width
                        if (o.x < w * 0.35f) {
                            exo.seekTo((exo.currentPosition - 10_000L).coerceAtLeast(0L))
                            hint = "−10 s"
                        } else if (o.x > w * 0.65f) {
                            exo.seekTo(exo.currentPosition + 10_000L)
                            hint = "+10 s"
                        } else if (exo.isPlaying) {
                            exo.pause()
                        } else {
                            exo.play()
                        }
                    }
                }
            )
        }
        .pointerInput(locked) {
            if (locked) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                val slop = viewConfiguration.touchSlop
                val leftSide = down.position.x < w / 2f
                val startPos = exo.currentPosition
                val total = exo.duration.coerceAtLeast(0L)
                var mode = 0
                var tdx = 0f
                var tdy = 0f
                var seekTarget = startPos
                var bright = currentBrightness()
                var vol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                    audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.size > 1) mode = -1
                    val ch = event.changes.firstOrNull() ?: break
                    val d = ch.positionChange()
                    tdx += d.x
                    tdy += d.y
                    if (mode == 0 && (abs(tdx) > slop || abs(tdy) > slop)) {
                        mode = if (abs(tdx) > abs(tdy)) 1 else if (leftSide) 2 else 3
                    }
                    if (mode > 0) {
                        ch.consume()
                        when (mode) {
                            1 -> {
                                seekTarget = (startPos + (tdx / w * 120_000f).toLong())
                                    .coerceIn(0L, if (total > 0L) total else Long.MAX_VALUE)
                                hint = formatTime(seekTarget) + " / " + formatTime(total)
                            }
                            2 -> {
                                bright = (bright - d.y / h * 1.4f).coerceIn(0.02f, 1f)
                                setBrightness(bright)
                                hint = "Brightness " + (bright * 100).toInt() + "%"
                            }
                            3 -> {
                                vol = (vol - d.y / h * 1.4f).coerceIn(0f, 1f)
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (vol * max).toInt(), 0)
                                hint = "Volume " + (vol * 100).toInt() + "%"
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })
                if (mode == 1) exo.seekTo(seekTarget)
            }
        }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exo
                    resizeMode = resize
                }
            },
            update = { it.resizeMode = resize },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .then(gestures)
        )

        hint?.let {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .background(Color(0xAA000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        if (buffering && errorMsg == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        }
        errorMsg?.let { code ->
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(Color(0xDD000000), RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Can't play this video", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    code,
                    color = Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                )
                Row {
                    TextButton(onClick = {
                        errorMsg = null
                        exo.prepare()
                        exo.play()
                    }) { Text("Retry") }
                    if (state.files.size > 1) {
                        TextButton(onClick = {
                            errorMsg = null
                            exo.seekToNextMediaItem()
                            exo.prepare()
                            exo.play()
                        }) { Text("Skip") }
                    }
                    TextButton(onClick = {
                        state.files.getOrNull(currentIndex)?.let { onFallback(it) }
                    }) { Text("Open with\u2026") }
                    TextButton(onClick = onClose) { Text("Close") }
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                // top bar
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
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
                            state.files.getOrNull(currentIndex)?.name ?: "",
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (state.files.size > 1) {
                            Text(
                                "${currentIndex + 1} / ${state.files.size}",
                                color = Color(0xCCFFFFFF),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    IconButton(onClick = { showTracks = true }) {
                        Icon(Icons.Default.ClosedCaption, contentDescription = "Audio and subtitles", tint = Color.White)
                    }
                    IconButton(onClick = {
                        resize = when (resize) {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                        hint = when (resize) {
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom to fill"
                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Stretch"
                            else -> "Fit"
                        }
                    }) {
                        Icon(Icons.Default.AspectRatio, contentDescription = "Aspect ratio", tint = Color.White)
                    }
                    IconButton(onClick = {
                        orient = (orient + 1) % 3
                        hint = when (orient) {
                            1 -> "Landscape"
                            2 -> "Portrait"
                            else -> "Auto rotate"
                        }
                    }) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                    }
                }

                // center controls
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { exo.seekToPreviousMediaItem() }, enabled = state.files.size > 1) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { exo.seekTo((exo.currentPosition - 10_000L).coerceAtLeast(0L)) }) {
                        Icon(Icons.Default.Replay10, contentDescription = "Back 10 seconds", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(
                        onClick = { if (exo.isPlaying) exo.pause() else exo.play() },
                        modifier = Modifier.size(72.dp)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play or pause",
                            tint = Color.White,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                    IconButton(onClick = { exo.seekTo(exo.currentPosition + 10_000L) }) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(onClick = { exo.seekToNextMediaItem() }, enabled = state.files.size > 1) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }

                // bottom bar
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    SeekBar(posState, duration) { exo.seekTo(it) }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            TextButton(onClick = { speedMenu = true }) {
                                Text(
                                    (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()) + "×",
                                    color = Color.White
                                )
                            }
                            DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                                speeds.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.toString() + "×") },
                                        onClick = {
                                            speed = s
                                            exo.setPlaybackSpeed(s)
                                            speedMenu = false
                                            hint = s.toString() + "× speed"
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = {
                            repeatOne = !repeatOne
                            hint = if (repeatOne) "Repeat this video" else "Repeat off"
                        }) {
                            Icon(
                                if (repeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                contentDescription = "Repeat",
                                tint = if (repeatOne) MaterialTheme.colorScheme.primary else Color.White
                            )
                        }
                        IconButton(onClick = {
                            locked = true
                            hint = "Controls locked"
                        }) {
                            Icon(Icons.Default.Lock, contentDescription = "Lock controls", tint = Color.White)
                        }
                    }
                }
            }
        }

        if (locked && controlsVisible) {
            IconButton(
                onClick = {
                    locked = false
                    hint = "Unlocked"
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(24.dp)
                    .background(Color(0x99000000), RoundedCornerShape(50))
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = "Unlock", tint = Color.White)
            }
        }
    }

    if (showTracks) {
        val audio = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
        val text = trackOptions(tracks, C.TRACK_TYPE_TEXT)
        AlertDialog(
            onDismissRequest = { showTracks = false },
            title = { Text("Audio and subtitles") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Audio", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (audio.isEmpty()) Text("No audio tracks", style = MaterialTheme.typography.bodySmall)
                    audio.forEach { opt ->
                        TrackRow(opt.label, opt.selected) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setOverrideForType(TrackSelectionOverride(opt.group.mediaTrackGroup, opt.index))
                                .build()
                        }
                    }
                    Spacer(Modifier.size(12.dp))
                    Text("Subtitles", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TrackRow("Off", text.none { it.selected }) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .build()
                    }
                    text.forEach { opt ->
                        TrackRow(opt.label, opt.selected) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(TrackSelectionOverride(opt.group.mediaTrackGroup, opt.index))
                                .build()
                        }
                    }
                    if (text.isEmpty()) {
                        Text(
                            "No subtitles found. Put a .srt, .vtt or .ass file with the same name next to the video.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTracks = false }) { Text("Done") } }
        )
    }
}
