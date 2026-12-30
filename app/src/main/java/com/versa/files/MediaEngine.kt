package com.versa.files

import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** One shared ExoPlayer for video and audio. Audio keeps playing in the background through PlaybackService. */
object MediaEngine {
    private var exo: ExoPlayer? = null
    private var appCtx: Context? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var sleepJob: Job? = null
    private var equalizerFx: Equalizer? = null
    private var equalizerSession = 0

    var isPlaying by mutableStateOf(false)
        private set
    var audioActive by mutableStateOf(false)
        private set
    var queue by mutableStateOf<List<File>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var currentFile by mutableStateOf<File?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var album by mutableStateOf("")
        private set
    var artwork by mutableStateOf<ByteArray?>(null)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var sessionId by mutableIntStateOf(0)
        private set
    var sleepEndsAt by mutableLongStateOf(0L)
        private set

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            MediaEngine.isPlaying = isPlaying
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncCurrent()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            syncMetadata(mediaMetadata)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            shuffle = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            repeat = repeatMode
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            sessionId = audioSessionId
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (!audioActive) return
            val p = exo ?: return
            appCtx?.let {
                AppToast.show(it, "Can't play this file")
            }
            if (p.hasNextMediaItem()) {
                p.seekToNextMediaItem()
                p.prepare()
                p.play()
            }
        }
    }

    fun player(context: Context): ExoPlayer {
        exo?.let { return it }
        appCtx = context.applicationContext
        // Decoder fallback lets playback continue on phones whose preferred decoder fails
        val renderers = DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)
            .forceEnableMediaCodecAsynchronousQueueing()
        // Raw AAC, AMR and some MP3 files carry no seek table; this lets the player work out where to jump
        val sources = DefaultMediaSourceFactory(
            context.applicationContext,
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        )
        val p = ExoPlayer.Builder(context.applicationContext, renderers)
            .setMediaSourceFactory(sources)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        p.addListener(listener)
        exo = p
        return p
    }

    private fun syncCurrent() {
        val p = exo ?: return
        currentIndex = p.currentMediaItemIndex
        currentFile = queue.getOrNull(currentIndex)
        syncMetadata(p.mediaMetadata)
    }

    private fun syncMetadata(md: MediaMetadata) {
        val f = queue.getOrNull(currentIndex)
        val t = md.title?.toString()
        title = if (!t.isNullOrBlank()) t else f?.nameWithoutExtension ?: ""
        artist = md.artist?.toString() ?: md.albumArtist?.toString() ?: ""
        album = md.albumTitle?.toString() ?: ""
        artwork = md.artworkData
    }

    fun playAudio(context: Context, files: List<File>, start: Int) {
        if (files.isEmpty()) return
        val p = player(context)
        p.stop()
        val items = files.map { f ->
            MediaItem.Builder()
                .setUri(Uri.fromFile(f))
                .setMediaId(f.absolutePath)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(f.nameWithoutExtension).build())
                .build()
        }
        queue = files
        val idx = start.coerceIn(0, items.lastIndex)
        p.setMediaItems(items, idx, 0L)
        p.prepare()
        p.play()
        audioActive = true
        currentIndex = idx
        currentFile = files[idx]
        title = files[idx].nameWithoutExtension
        artist = ""
        album = ""
        artwork = null
        try {
            context.startService(Intent(context, PlaybackService::class.java))
        } catch (e: Throwable) {
            // playback still works without the notification service
        }
    }

    fun stopAudio(context: Context) {
        val p = exo
        if (p != null) {
            p.stop()
            p.clearMediaItems()
        }
        audioActive = false
        isPlaying = false
        queue = emptyList()
        currentFile = null
        setSleepTimer(0)
        try {
            context.stopService(Intent(context, PlaybackService::class.java))
        } catch (e: Throwable) {
            // ignore
        }
    }

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            sleepEndsAt = 0L
            return
        }
        val ms = minutes * 60_000L
        sleepEndsAt = System.currentTimeMillis() + ms
        sleepJob = scope.launch {
            delay(ms)
            exo?.pause()
            sleepEndsAt = 0L
        }
    }

    fun equalizer(): Equalizer? {
        val id = sessionId
        if (id == 0) return null
        if (equalizerFx != null && equalizerSession == id) return equalizerFx
        return try {
            equalizerFx?.release()
            val e = Equalizer(0, id)
            equalizerFx = e
            equalizerSession = id
            e
        } catch (t: Throwable) {
            null
        }
    }
}
