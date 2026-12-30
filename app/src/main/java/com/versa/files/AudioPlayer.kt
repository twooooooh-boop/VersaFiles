package com.versa.files

import android.media.MediaMetadataRetriever
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private val audioSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private fun folderCover(f: File): Bitmap? {
    val dir = f.parentFile ?: return null
    val names = listOf("cover", "folder", "album", "front", "albumart", "artwork")
    val exts = listOf("jpg", "jpeg", "png", "webp")
    for (n in names) {
        for (e in exts) {
            val c = File(dir, "$n.$e")
            if (c.exists()) return try {
                Thumbs.decodeImage(c, 1024)
            } catch (t: Throwable) {
                null
            }
        }
    }
    return null
}

/** Album art from the file's tags, or a cover image in the same folder. */
@Composable
fun rememberAlbumArt(): State<Bitmap?> {
    val bytes = MediaEngine.artwork
    val file = MediaEngine.currentFile
    return produceState<Bitmap?>(null, bytes, file) {
        value = withContext(Dispatchers.IO) {
            try {
                val fromTags = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                fromTags ?: file?.let { folderCover(it) }
            } catch (t: Throwable) {
                null
            }
        }
    }
}

private fun speedLabel(s: Float): String =
    (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "×"

@Composable
private fun EqualizerDialog(onDismiss: () -> Unit) {
    val eq = remember { MediaEngine.equalizer() }
    if (eq == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Equalizer") },
            text = { Text("The equalizer isn't available yet. Start a song first, or this device doesn't support it.") },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
        return
    }
    var enabled by remember { mutableStateOf(eq.getEnabled()) }
    val bands = eq.numberOfBands.toInt()
    val range = eq.bandLevelRange
    val levels = remember {
        mutableStateListOf<Float>().also { list ->
            for (b in 0 until bands) list.add(eq.getBandLevel(b.toShort()).toFloat())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Equalizer") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Enabled", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = {
                        enabled = it
                        eq.setEnabled(it)
                    })
                }
                Row(Modifier.fillMaxWidth()) {
                    for (p in 0 until eq.numberOfPresets.toInt()) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                eq.usePreset(p.toShort())
                                enabled = true
                                eq.setEnabled(true)
                                for (b in 0 until bands) levels[b] = eq.getBandLevel(b.toShort()).toFloat()
                            },
                            label = { Text(eq.getPresetName(p.toShort()), maxLines = 1) },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                        if (p >= 2) break
                    }
                }
                for (b in 0 until bands) {
                    val hz = eq.getCenterFreq(b.toShort()) / 1000
                    Text(
                        if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = levels[b],
                        onValueChange = {
                            levels[b] = it
                            eq.setBandLevel(b.toShort(), it.toInt().toShort())
                        },
                        valueRange = range[0].toFloat()..range[1].toFloat()
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

private fun readDuration(file: File): Long {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(file.absolutePath)
        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (e: Throwable) {
        0L
    } finally {
        try {
            r.release()
        } catch (e: Throwable) {
            // nothing to free
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(onClose: () -> Unit, onStop: () -> Unit) {
    val context = LocalContext.current
    val player = remember { MediaEngine.player(context) }
    BackHandler(onBack = onClose)

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var seekingPos by remember { mutableStateOf<Long?>(null) }
    var seekable by remember { mutableStateOf(true) }
    var hasPrevious by remember { mutableStateOf(false) }
    var hasNext by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var speedMenu by remember { mutableStateOf(false) }
    var sleepMenu by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(player.playbackParameters.speed) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Some files (raw AAC, some MP3) give the player no length at first, so read it from the file too
    var fileDuration by remember { mutableLongStateOf(0L) }
    val playingFile = MediaEngine.currentFile
    LaunchedEffect(playingFile) {
        fileDuration = 0L
        duration = 0L
        val f = playingFile ?: return@LaunchedEffect
        fileDuration = withContext(Dispatchers.IO) { readDuration(f) }
        duration = fileDuration
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            hasPrevious = player.hasPreviousMediaItem()
            hasNext = player.hasNextMediaItem()
            // Only call it unseekable once the file has actually been read
            seekable = player.playbackState != Player.STATE_READY || player.isCurrentMediaItemSeekable
            val d = player.duration
            duration = if (d > 0L) d else fileDuration
            now = System.currentTimeMillis()
            delay(50)
        }
    }

    val art by rememberAlbumArt()
    val isPlaying = MediaEngine.isPlaying

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surface)
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Minimize")
                }
                Text(
                    "Now playing",
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showQueue = true }) {
                    Icon(Icons.Default.QueueMusic, contentDescription = "Queue")
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, contentDescription = "Stop and close")
                }
            }

            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val side = minOf(maxWidth, maxHeight) - 16.dp
                Box(
                    Modifier
                        .size(side)
                        .shadow(16.dp, RoundedCornerShape(28.dp))
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val a = art
                    if (a != null) {
                        val image = remember(a) { a.asImageBitmap() }
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(side / 3)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                MediaEngine.title,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            val sub = listOf(MediaEngine.artist, MediaEngine.album).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (MediaEngine.queue.size > 1) {
                Text(
                    "${MediaEngine.currentIndex + 1} of ${MediaEngine.queue.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Slider(
                value = if (duration > 0L) (seekingPos ?: position).toFloat() else 0f,
                onValueChange = { seekingPos = it.toLong() },
                onValueChangeFinished = {
                    // Keep the thumb where it was let go; the next position reading is a moment away
                    seekingPos?.let {
                        player.seekTo(it)
                        position = it
                    }
                    seekingPos = null
                },
                valueRange = 0f..maxOf(1f, duration.toFloat()),
                enabled = seekable && duration > 0L
            )
            if (!seekable) {
                Text(
                    "This file can\u2019t be skipped through",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(seekingPos ?: position), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(if (duration > 0L) formatTime(duration) else "--:--", style = MaterialTheme.typography.labelMedium)
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { player.shuffleModeEnabled = !MediaEngine.shuffle }) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (MediaEngine.shuffle) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { player.seekToPreviousMediaItem() }, enabled = hasPrevious) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                    modifier = Modifier.size(72.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or pause",
                        modifier = Modifier.size(40.dp)
                    )
                }
                IconButton(onClick = { player.seekToNextMediaItem() }, enabled = hasNext) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = {
                    player.repeatMode = when (MediaEngine.repeat) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }) {
                    Icon(
                        if (MediaEngine.repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (MediaEngine.repeat != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    TextButton(onClick = { speedMenu = true }) { Text(speedLabel(speed)) }
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        audioSpeeds.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(speedLabel(s)) },
                                onClick = {
                                    speed = s
                                    player.setPlaybackSpeed(s)
                                    speedMenu = false
                                }
                            )
                        }
                    }
                }
                Box {
                    val remaining = if (MediaEngine.sleepEndsAt > 0L)
                        ((MediaEngine.sleepEndsAt - now) / 60_000L + 1).coerceAtLeast(1L) else 0L
                    TextButton(onClick = { sleepMenu = true }) {
                        Icon(Icons.Default.Bedtime, contentDescription = "Sleep timer", modifier = Modifier.size(20.dp))
                        if (remaining > 0L) {
                            Spacer(Modifier.width(4.dp))
                            Text("$remaining min")
                        }
                    }
                    DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                        listOf(0, 15, 30, 45, 60).forEach { m ->
                            DropdownMenuItem(
                                text = { Text(if (m == 0) "Sleep timer off" else "Stop after $m min") },
                                onClick = {
                                    MediaEngine.setSleepTimer(m)
                                    sleepMenu = false
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = { showEq = true }) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Equalizer")
                }
            }
        }
    }

    if (showEq) EqualizerDialog { showEq = false }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) {
            LazyColumn(Modifier.padding(bottom = 24.dp)) {
                itemsIndexed(MediaEngine.queue) { i, f ->
                    val current = i == MediaEngine.currentIndex
                    WithDivider(start = 56.dp) {
Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable {
                                player.seekToDefaultPosition(i)
                                player.play()
                                showQueue = false
                            }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${i + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(32.dp)
                        )
                        Text(
                            f.nameWithoutExtension,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (current) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
}
                }
            }
        }
    }
}

/** Compact player bar shown while music keeps playing and the full player is closed. */
@Composable
fun MiniPlayer(onOpen: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember { MediaEngine.player(context) }
    val art by rememberAlbumArt()
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            val d = player.duration
            progress = if (d > 0L) (player.currentPosition.toFloat() / d.toFloat()).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp)
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp
    ) {
        Column {
            Row(
                Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    val a = art
                    if (a != null) {
                        val image = remember(a) { a.asImageBitmap() }
                        Image(
                            bitmap = image,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Default.MusicNote, contentDescription = null)
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        MediaEngine.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (MediaEngine.artist.isNotBlank()) {
                        Text(
                            MediaEngine.artist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                    Icon(
                        if (MediaEngine.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or pause"
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Default.Close, contentDescription = "Stop")
                }
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
