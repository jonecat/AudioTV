package com.audiotv.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.audiotv.data.db.TrackEntity
import com.audiotv.smb.SmbShareConfig
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val activeSampleRateHz: Int = 0,
    val activeBitrateKbps: Int = 0,
    val errorMessage: String? = null,
)

class PlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var positionTickerJob: Job? = null
    private var queueAppendJob: Job? = null

    private var trackQueue: List<TrackEntity> = emptyList()
    private var pendingPlayRequest: Pair<List<TrackEntity>, Int>? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromPlayer()
            if (isPlaying) startPositionTicker() else stopPositionTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromPlayer()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromPlayer()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncFromPlayer()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncFromPlayer()
        }

        override fun onTracksChanged(tracks: Tracks) {
            syncFromPlayer()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = error.localizedMessage ?: "Playback error (${error.errorCodeName})"
                )
            }
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, AudioPlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    pendingPlayRequest?.let { (tracks, index) ->
                        pendingPlayRequest = null
                        playTracksInternal(controller, tracks, index)
                    } ?: syncFromPlayer()
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val clampedIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val controller = mediaController
        if (controller == null) {
            pendingPlayRequest = tracks to clampedIndex
            connect()
            return
        }
        playTracksInternal(controller, tracks, clampedIndex)
    }

    private fun TrackEntity.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist)

        if (!artworkPath.isNullOrBlank()) {
            metadataBuilder.setArtworkUri(Uri.fromFile(File(artworkPath)))
        }

        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(SmbShareConfig.toMediaUri(smbPath))
            .apply {
                mimeTypeForFormat(format)?.let { setMimeType(it) }
            }
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun playTracksInternal(controller: MediaController, tracks: List<TrackEntity>, startIndex: Int) {
        queueAppendJob?.cancel()
        trackQueue = tracks

        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = startIndex,
                currentTrack = tracks[startIndex],
                positionMs = 0L,
                durationMs = tracks[startIndex].durationMs,
                errorMessage = null,
            )
        }

        if (tracks.size <= 100) {
            val mediaItems = tracks.map { it.toMediaItem() }
            controller.setMediaItems(mediaItems, startIndex, 0L)
            controller.prepare()
            controller.play()
        } else {
            // Start the chosen track immediately with zero IPC/serialization lag,
            // then splice the rest of the large queue in the background.
            controller.setMediaItem(tracks[startIndex].toMediaItem(), 0L)
            controller.prepare()
            controller.play()

            val expectedQueue = tracks
            queueAppendJob = scope.launch(Dispatchers.Default) {
                val beforeItems = if (startIndex > 0) {
                    expectedQueue.subList(0, startIndex).map { it.toMediaItem() }
                } else {
                    emptyList()
                }
                val afterItems = if (startIndex + 1 < expectedQueue.size) {
                    expectedQueue.subList(startIndex + 1, expectedQueue.size).map { it.toMediaItem() }
                } else {
                    emptyList()
                }
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    if (trackQueue !== expectedQueue) return@withContext
                    if (afterItems.isNotEmpty()) {
                        controller.addMediaItems(afterItems)
                    }
                    if (beforeItems.isNotEmpty()) {
                        controller.addMediaItems(0, beforeItems)
                    }
                }
            }
        }
        startPositionTicker()
    }

    /**
     * Appends one or more tracks to the end of the active Up Next queue.
     * If nothing is currently playing, starts playing the provided tracks immediately.
     */
    fun addToQueue(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        val controller = mediaController
        if (controller == null || trackQueue.isEmpty() || controller.mediaItemCount == 0) {
            playTracks(tracks, 0)
            return
        }

        val updatedQueue = trackQueue + tracks
        trackQueue = updatedQueue
        _state.update { it.copy(queue = updatedQueue) }

        val pendingJob = queueAppendJob
        val mediaItems = tracks.map { it.toMediaItem() }
        if (pendingJob != null && pendingJob.isActive) {
            scope.launch {
                pendingJob.join()
                if (mediaController === controller) {
                    controller.addMediaItems(mediaItems)
                }
            }
        } else {
            controller.addMediaItems(mediaItems)
        }
    }

    fun playQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index in trackQueue.indices) {
            controller.seekToDefaultPosition(index)
            controller.play()
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            controller.play()
        }
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3_500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        } else {
            controller.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val maxDur = controller.duration.takeIf { it > 0 } ?: _state.value.durationMs
        val clamped = positionMs.coerceIn(0L, maxDur.coerceAtLeast(0L))
        controller.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val controller = mediaController ?: return
        seekTo(controller.currentPosition + deltaMs)
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        controller.repeatMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun syncFromPlayer() {
        val controller = mediaController ?: return
        val index = controller.currentMediaItemIndex
        val currentTrack = trackQueue.getOrNull(index)
        val playerDuration = controller.duration.takeIf { it > 0 } ?: currentTrack?.durationMs ?: 0L

        var liveSampleRate = 0
        var liveBitrateKbps = 0
        for (group in controller.currentTracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) {
                val fmt = group.getTrackFormat(0)
                if (fmt.sampleRate > 0) liveSampleRate = fmt.sampleRate
                val br = fmt.bitrate.takeIf { it > 0 } ?: fmt.averageBitrate.takeIf { it > 0 } ?: 0
                if (br > 0) liveBitrateKbps = br / 1000
                break
            }
        }
        val finalSampleRate = liveSampleRate.takeIf { it > 0 } ?: currentTrack?.sampleRateHz ?: 0
        val finalBitrateKbps = liveBitrateKbps.takeIf { it > 0 }
            ?: if (currentTrack != null && currentTrack.fileSizeBytes > 0L && playerDuration > 0L) {
                ((currentTrack.fileSizeBytes * 8L) / playerDuration).toInt()
            } else 0

        _state.update {
            it.copy(
                currentTrack = currentTrack,
                queue = trackQueue,
                currentIndex = index,
                isPlaying = controller.isPlaying,
                isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = playerDuration,
                shuffleEnabled = controller.shuffleModeEnabled,
                repeatMode = controller.repeatMode,
                activeSampleRateHz = finalSampleRate,
                activeBitrateKbps = finalBitrateKbps,
                errorMessage = if (controller.playerError == null) null else it.errorMessage,
            )
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && controller.isPlaying) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0 } ?: _state.value.durationMs
                    SpectrumAnalyzerStore.updatePlaybackClock(pos, isPlaying = true)
                    _state.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(100L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun mimeTypeForFormat(format: String): String? = when (format.lowercase()) {
        "mp3" -> MimeTypes.AUDIO_MPEG
        "flac" -> MimeTypes.AUDIO_FLAC
        "m4a", "mp4", "alac", "aac" -> MimeTypes.AUDIO_MP4
        "wav" -> MimeTypes.AUDIO_WAV
        "opus" -> MimeTypes.AUDIO_OPUS
        "ogg", "oga" -> MimeTypes.AUDIO_OGG
        else -> null
    }
}
