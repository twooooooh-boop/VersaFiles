package com.versa.files

import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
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
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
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

private fun fmtSpeed(s: Float): String =
    (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "×"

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

/** Thin seek bar with a buffered strip. The thumb grows while you drag. */
@Composable
private fun SeekBar(
    position: State<Long>,
    buffered: State<Long>,
    duration: Long,
    onScrubbing: (Boolean) -> Unit,
    onSeek: (Long) -> Unit
) {
    var scrub by remember { mutableStateOf<Long?>(null) }
    val pos = scrub ?: position.value
    val primary = MaterialTheme.colorScheme.primary
    val dragging = scrub != null
    val thumbR by animateDpAsState(if (dragging) 10.dp else 6.dp, label = "thumb")
    val trackH by animateDpAsState(if (dragging) 6.dp else 4.dp, label = "track")
    val numStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatTime(pos), color = Color.White, style = numStyle)
        Box(
            Modifier
                .weight(1f)
                .height(44.dp)
                .pointerInput(duration) {
                    if (duration <= 0L) return@pointerInput
                    val pad = 12.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val trackW = (size.width - 2f * pad).coerceAtLeast(1f)
                        var target = (((down.position.x - pad) / trackW).coerceIn(0f, 1f) * duration).toLong()
                        scrub = target
                        onScrubbing(true)
                        down.consume()
                        do {
                            val event = awaitPointerEvent()
                            val ch = event.changes.firstOrNull() ?: break
                            target = (((ch.position.x - pad) / trackW).coerceIn(0f, 1f) * duration).toLong()
                            scrub = target
                            ch.consume()
                        } while (event.changes.any { it.pressed })
                        onSeek(target)
                        scrub = null
                        onScrubbing(false)
                    }
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val pad = 12.dp.toPx()
                val w = size.width - 2f * pad
                val cy = size.height / 2f
                val th = trackH.toPx()
                val frac = if (duration > 0L) (pos.toFloat() / duration).coerceIn(0f, 1f) else 0f
                val bufFrac = if (duration > 0L) (buffered.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
                val radius = CornerRadius(th / 2f, th / 2f)
                val top = cy - th / 2f
                drawRoundRect(Color(0x40FFFFFF), Offset(pad, top), Size(w, th), radius)
                drawRoundRect(Color(0x66FFFFFF), Offset(pad, top), Size(w * bufFrac, th), radius)
                drawRoundRect(primary, Offset(pad, top), Size(w * frac, th), radius)
                val cx = pad + w * frac
                if (dragging) drawCircle(Color(0x33FFFFFF), thumbR.toPx() * 1.9f, Offset(cx, cy))
                drawCircle(Color.White, thumbR.toPx(), Offset(cx, cy))
            }
        }
        Text(formatTime(duration), color = Color.White, style = numStyle)
    }
}

@Composable
private fun SpeedChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun LevelIndicator(icon: ImageVector, level: Float) {
    Column(
        Modifier
            .background(Color(0x99000000), RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            (level * 100).toInt().toString(),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .width(6.dp)
                .height(120.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x44FFFFFF)),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(level.coerceIn(0f, 1f))
                    .background(Color.White)
            )
        }
        Spacer(Modifier.height(8.dp))
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    WithDivider(start = 48.dp) {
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
}

@Composable
fun VideoPlayerScreen(
    state: ViewerState,
    onClose: () -> Unit,
    onFallback: (File) -> Unit,
    external: Uri? = null // a video handed over by another app; state.files then only carries its name
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember { context.findActivity() }
    // Another app's video gets its own player, so it can't disturb one already open in VersaFiles
    val exo = remember {
        if (external == null) MediaEngine.player(context)
        else ExoPlayer.Builder(
            context.applicationContext,
            DefaultRenderersFactory(context.applicationContext)
                .setEnableDecoderFallback(true)
                .forceEnableMediaCodecAsynchronousQueueing()
        ).setMediaSourceFactory(
            DefaultMediaSourceFactory(
                context.applicationContext,
                DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
            )
        ).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build()
    }
    if (external != null) (activity as? VideoViewActivity)?.player = exo
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    BackHandler(onBack = onClose)

    var controlsVisible by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    // Read only by the seek bar, so the rest of the screen is not redrawn on every tick
    val posState = remember { mutableLongStateOf(0L) }
    val bufState = remember { mutableLongStateOf(0L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var duration by remember { mutableLongStateOf(0L) }
    var currentIndex by remember { mutableIntStateOf(state.index) }
    var speed by remember { mutableFloatStateOf(1f) }
    var boosted by remember { mutableStateOf(false) }
    var resize by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var repeatOne by remember { mutableStateOf(false) }
    var orient by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf<String?>(null) }
    var hintSub by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var showTracks by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var videoRes by remember { mutableStateOf("") }
    // Side indicator for brightness (2) and volume (3), 0 = hidden
    var levelKind by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(0f) }
    // Double tap seek feedback
    var tapVisible by remember { mutableStateOf(false) }
    var tapLeft by remember { mutableStateOf(true) }
    var tapTotal by remember { mutableIntStateOf(0) }

    fun showHint(main: String, sub: String? = null) {
        hint = main
        hintSub = sub
    }

    fun savePosition() {
        if (external != null) return
        val f = state.files.getOrNull(currentIndex) ?: return
        PositionStore.put(context, f, exo.currentPosition, exo.duration)
    }

    fun seekBy(deltaMs: Long) {
        val dur = exo.duration
        var target = (exo.currentPosition + deltaMs).coerceAtLeast(0L)
        if (dur > 0L) target = target.coerceAtMost(dur)
        exo.seekTo(target)
        posState.longValue = target
    }

    fun tapSeek(left: Boolean) {
        if (!tapVisible || tapLeft != left) tapTotal = 0
        tapTotal += 10
        tapLeft = left
        tapVisible = true
        seekBy(if (left) -10_000L else 10_000L)
    }

    fun currentBrightness(): Float {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        if (cur >= 0f) return cur
        // No override yet: start from the brightness the phone is really at
        val sys = try {
            android.provider.Settings.System.getInt(
                context.contentResolver,
                android.provider.Settings.System.SCREEN_BRIGHTNESS
            )
        } catch (e: Exception) {
            128
        }
        return (sys / 255f).coerceIn(0f, 1f)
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
                zoom = 1f
                pan = Offset.Zero
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoRes = if (videoSize.width > 0 && videoSize.height > 0) {
                    "${videoSize.width}×${videoSize.height}"
                } else ""
            }

            override fun onPlayerError(error: PlaybackException) {
                // Stay in the player and explain, instead of jumping to another app
                errorMsg = error.errorCodeName
                buffering = false
            }
        }
        exo.addListener(listener)
        // Land exactly where asked. Snapping to the nearest keyframe made the bar jump after letting go
        exo.setSeekParameters(SeekParameters.DEFAULT)
        view.keepScreenOn = true
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        onDispose {
            savePosition()
            exo.removeListener(listener)
            exo.setSeekParameters(SeekParameters.DEFAULT)
            exo.stop()
            exo.clearMediaItems()
            exo.setPlaybackSpeed(1f)
            // The player is shared with music, so the quiet-volume gain must not outlive the video
            exo.volume = 1f
            exo.repeatMode = Player.REPEAT_MODE_OFF
            if (external != null) exo.release()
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
        if (external != null) {
            exo.setMediaItem(MediaItem.fromUri(external))
            exo.prepare()
            exo.playWhenReady = true
            return@LaunchedEffect
        }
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
            bufState.longValue = exo.bufferedPosition
            val d = exo.duration
            if (d > 0L && d != duration) duration = d
            delay(50)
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
    LaunchedEffect(controlsVisible) {
        setImmersive(activity, view, !controlsVisible)
        if (!controlsVisible) speedMenu = false
    }
    LaunchedEffect(controlsVisible, isPlaying, showTracks, speedMenu, hint, scrubbing) {
        if (controlsVisible && isPlaying && !showTracks && !speedMenu && !scrubbing) {
            delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(hint, hintSub) {
        if (hint != null) {
            delay(900)
            hint = null
            hintSub = null
        }
    }
    LaunchedEffect(levelKind, level) {
        if (levelKind != 0) {
            delay(900)
            levelKind = 0
        }
    }
    LaunchedEffect(tapVisible, tapTotal, tapLeft) {
        if (tapVisible) {
            delay(700)
            tapVisible = false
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
                    }
                },
                onLongPress = {
                    if (!locked) {
                        boosted = true
                        exo.setPlaybackSpeed(2f)
                    }
                },
                onTap = { o ->
                    val w = size.width
                    if (!locked && tapVisible && o.x < w * 0.35f) {
                        tapSeek(true)
                    } else if (!locked && tapVisible && o.x > w * 0.65f) {
                        tapSeek(false)
                    } else {
                        controlsVisible = !controlsVisible
                    }
                },
                onDoubleTap = { o ->
                    if (!locked) {
                        val w = size.width
                        if (o.x < w * 0.35f) {
                            tapSeek(true)
                        } else if (o.x > w * 0.65f) {
                            tapSeek(false)
                        } else if (exo.isPlaying) {
                            exo.pause()
                            showHint("Paused")
                        } else {
                            exo.play()
                            showHint("Playing")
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
                // A full-width swipe covers a quarter of the video, between 1 and 10 minutes
                val span = if (total > 0L) (total / 4).coerceIn(60_000L, 600_000L).toFloat() else 120_000f
                var mode = 0
                var tdx = 0f
                var tdy = 0f
                var seekTarget = startPos
                // Brightness is swiped on a curve (squared) so the dark end gets as much room as the bright end
                var bright = kotlin.math.sqrt(currentBrightness())
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                // Below the phone's first volume step the player's own gain is used, so start from that if it is set
                var vol = if (exo.volume < 1f) {
                    exo.volume / maxVol
                } else {
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                }
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.size > 1) mode = -1
                    // Two fingers: pinch to zoom, move them to pan
                    if (event.changes.count { it.pressed } >= 2) {
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                        val moved = pan + event.calculatePan()
                        val maxX = w * (zoom - 1f) / 2f
                        val maxY = h * (zoom - 1f) / 2f
                        pan = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
                        showHint("${(zoom * 100).toInt()}%")
                        event.changes.forEach { it.consume() }
                        continue
                    }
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
                                seekTarget = (startPos + (tdx / w * span).toLong())
                                    .coerceIn(0L, if (total > 0L) total else Long.MAX_VALUE)
                                val delta = seekTarget - startPos
                                showHint(
                                    formatTime(seekTarget) + " / " + formatTime(total),
                                    (if (delta < 0L) "−" else "+") + formatTime(abs(delta))
                                )
                            }
                            2 -> {
                                bright = (bright - d.y / h * 1.4f).coerceIn(0f, 1f)
                                setBrightness(bright * bright)
                                level = bright
                                levelKind = 2
                            }
                            3 -> {
                                vol = (vol - d.y / h * 1.4f).coerceIn(0f, 1f)
                                // The phone only has whole volume steps (often 15). Between steps the bar would
                                // lie, so it snaps to the real step, and below the first step the player's own
                                // gain takes over, which gives quieter levels than the phone itself allows.
                                val raw = vol * maxVol
                                if (raw >= 1f) {
                                    val step = Math.round(raw).coerceIn(1, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
                                    exo.volume = 1f
                                    level = step.toFloat() / maxVol
                                } else {
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 1, 0)
                                    exo.volume = raw
                                    level = raw / maxVol
                                }
                                levelKind = 3
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })
                if (mode == 1) {
                    exo.seekTo(seekTarget)
                    posState.longValue = seekTarget
                }
            }
        }

    val showUi = controlsVisible && !locked
    val multi = state.files.size > 1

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
            update = {
                it.resizeMode = resize
                // Only the picture is scaled; subtitles stay where they are
                it.videoSurfaceView?.let { surface ->
                    surface.scaleX = zoom
                    surface.scaleY = zoom
                    surface.translationX = pan.x
                    surface.translationY = pan.y
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .then(gestures)
        )

        // Double tap seek feedback on the tapped side
        AnimatedVisibility(
            visible = tapVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(if (tapLeft) Alignment.CenterStart else Alignment.CenterEnd)
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.4f)
                    .background(
                        Color(0x33FFFFFF),
                        if (tapLeft) RoundedCornerShape(topEnd = 160.dp, bottomEnd = 160.dp)
                        else RoundedCornerShape(topStart = 160.dp, bottomStart = 160.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (tapLeft) Icons.Default.FastRewind else Icons.Default.FastForward,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        "$tapTotal seconds",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Brightness (left) and volume (right) indicators
        AnimatedVisibility(
            visible = levelKind == 2,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 28.dp)
        ) { LevelIndicator(Icons.Default.BrightnessMedium, level) }
        AnimatedVisibility(
            visible = levelKind == 3,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 28.dp)
        ) { LevelIndicator(if (level <= 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp, level) }

        // Hold to speed up indicator
        AnimatedVisibility(
            visible = boosted,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 16.dp)
        ) {
            Row(
                Modifier
                    .background(Color(0x99000000), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("2× speed", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }

        hint?.let { main ->
            val place = if (hintSub != null) {
                Modifier.align(Alignment.Center)
            } else {
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
            }
            Column(
                place
                    .background(Color(0xB3000000), RoundedCornerShape(16.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    main,
                    color = Color.White,
                    style = if (hintSub != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium
                )
                hintSub?.let {
                    Text(it, color = Color(0xCCFFFFFF), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        // With the controls hidden the spinner stands alone; otherwise it sits in the play button
        if (buffering && errorMsg == null && !showUi) {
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
                    if (multi) {
                        TextButton(onClick = {
                            errorMsg = null
                            exo.seekToNextMediaItem()
                            exo.prepare()
                            exo.play()
                        }) { Text("Skip") }
                    }
                    if (external == null) {
                        TextButton(onClick = {
                            state.files.getOrNull(currentIndex)?.let { onFallback(it) }
                        }) { Text("Open with\u2026") }
                    }
                    TextButton(onClick = onClose) { Text("Close") }
                }
            }
        }

        AnimatedVisibility(
            visible = showUi,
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
                        .background(Brush.verticalGradient(listOf(Color(0xE6000000), Color.Transparent)))
                        .statusBarsPadding()
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 20.dp),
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
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val sub = listOfNotNull(
                            if (multi) "${currentIndex + 1} / ${state.files.size}" else null,
                            videoRes.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        if (sub.isNotEmpty()) {
                            Text(
                                sub,
                                color = Color(0xCCFFFFFF),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    IconButton(onClick = { showTracks = true }) {
                        Icon(Icons.Default.ClosedCaption, contentDescription = "Audio and subtitles", tint = Color.White)
                    }
                }

                // center controls
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { exo.seekToPreviousMediaItem() }, enabled = multi) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "Previous",
                            tint = if (multi) Color.White else Color(0x55FFFFFF),
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    IconButton(onClick = { seekBy(-10_000L) }) {
                        Icon(Icons.Default.Replay10, contentDescription = "Back 10 seconds", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    Box(
                        Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Color(0x73000000))
                            .clickable { if (exo.isPlaying) exo.pause() else exo.play() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (buffering && errorMsg == null) {
                            CircularProgressIndicator(Modifier.size(38.dp), color = Color.White, strokeWidth = 3.dp)
                        } else {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play or pause",
                                tint = Color.White,
                                modifier = Modifier.size(46.dp)
                            )
                        }
                    }
                    IconButton(onClick = { seekBy(10_000L) }) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = { exo.seekToNextMediaItem() }, enabled = multi) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "Next",
                            tint = if (multi) Color.White else Color(0x55FFFFFF),
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                // bottom bar
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 6.dp)
                ) {
                    AnimatedVisibility(visible = speedMenu) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            speeds.forEach { s ->
                                SpeedChip(fmtSpeed(s), s == speed) {
                                    speed = s
                                    exo.setPlaybackSpeed(s)
                                    speedMenu = false
                                    showHint(fmtSpeed(s) + " speed")
                                }
                            }
                        }
                    }
                    SeekBar(
                        position = posState,
                        buffered = bufState,
                        duration = duration,
                        onScrubbing = { scrubbing = it },
                        onSeek = {
                            exo.seekTo(it)
                            posState.longValue = it
                        }
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SpeedChip(fmtSpeed(speed), speedMenu) { speedMenu = !speedMenu }
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = {
                                repeatOne = !repeatOne
                                showHint(if (repeatOne) "Repeat this video" else "Repeat off")
                            }) {
                                Icon(
                                    if (repeatOne) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                    contentDescription = "Repeat",
                                    tint = if (repeatOne) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                resize = when (resize) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                                zoom = 1f
                                pan = Offset.Zero
                                showHint(
                                    when (resize) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom to fill"
                                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Stretch"
                                        else -> "Fit"
                                    }
                                )
                            }) {
                                Icon(Icons.Default.AspectRatio, contentDescription = "Aspect ratio", tint = Color.White)
                            }
                            IconButton(onClick = {
                                orient = (orient + 1) % 3
                                showHint(
                                    when (orient) {
                                        1 -> "Landscape"
                                        2 -> "Portrait"
                                        else -> "Auto rotate"
                                    }
                                )
                            }) {
                                Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate", tint = Color.White)
                            }
                            IconButton(onClick = {
                                locked = true
                                showHint("Controls locked")
                            }) {
                                Icon(Icons.Default.Lock, contentDescription = "Lock controls", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }

        if (locked && controlsVisible) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x99000000))
                    .clickable {
                        locked = false
                        showHint("Unlocked")
                    }
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = "Unlock", tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Tap to unlock", color = Color.White, style = MaterialTheme.typography.labelLarge)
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
